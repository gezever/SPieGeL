package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.Fragments;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.out.LabelRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.ParameterizedSparqlString;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;

/**
 * Describes resources with queries on one SPARQL endpoint, over the SPARQL 1.1 Protocol.
 *
 * <p>A query is sent as configured, with only {@code ?resource} filled in, and {@code ?document}
 * where a description holds the fragments of its document, so that the syntax of one kind of store
 * works too (ADR 0011). SPieGeL does not parse it. Only its own default query is changed for an
 * endpoint with large properties, whose first values then come from another query (ADR 0015).
 */
public class SparqlEndpointRepository implements ResourceRepository, LabelRepository {

  /** Room for a few labels in every language of the European Union. */
  private static final int LABELS_PER_TERM = 100;

  /** Room for labels when few terms are asked for, because one can have very many. */
  private static final int MIN_LABELS = 10_000;

  private static final String RESOURCE = "resource";
  private static final String DOCUMENT = "document";

  /**
   * The parts of a query in which a quote has a meaning of its own: IRIs, comments, escapes and the
   * four forms of a quoted string. A quote that belongs to none of them opens a string that is
   * never closed.
   */
  private static final Pattern QUOTED =
      Pattern.compile(
          """
          <[^<>"{}|^`\\\\\\x00-\\x20]*+>|\\#[^\\r\\n]*+|\\\\.\
          |(?<string>'{3}(?:[^'\\\\]++|\\\\.|'(?!''))*+'{3}\
          |"{3}(?:[^"\\\\]++|\\\\.|"(?!""))*+"{3}\
          |'(?:[^'\\\\\\r\\n]++|\\\\.)*+'\
          |"(?:[^"\\\\\\r\\n]++|\\\\.)*+"\
          |['"].*+)""",
          Pattern.DOTALL);

  private static final Pattern VARIABLE =
      Pattern.compile("[?$](" + RESOURCE + "|" + DOCUMENT + ")(?!\\w)");

  /** Turtle first, because N-Triples has no prefixes, and those of the query are for the client. */
  static final String ACCEPT =
      "text/turtle, application/n-triples;q=0.8, application/rdf+xml;q=0.5";

  /** No JSON-LD: its contexts would make SPieGeL fetch URLs that the data chooses (NFR-SEC-06). */
  static final Set<Lang> LANGUAGES = Set.of(Lang.NTRIPLES, Lang.TURTLE, Lang.RDFXML);

  private final SparqlEndpointConfiguration configuration;
  private final SparqlClients clients;
  private final QueryPool pool;

  public SparqlEndpointRepository(SparqlEndpointConfiguration configuration) {
    this.configuration = configuration;
    this.clients = new SparqlClients(configuration);
    this.pool = new QueryPool(configuration.name(), configuration.pool());
  }

  @Override
  public Optional<Description> findByResource(
      AccessLevel level, SpResource resource, Profile profile) {
    SparqlClient client = clients.at(level);
    DescriptionQueries configured = configuration.queries().get(resource.endpoint());
    List<LargeProperty> large = configured.largeProperties();
    boolean leavesOutMembers = configured.shipped() && !large.isEmpty();
    // All queries are filled in before the first is sent, so that a faulty one costs nothing.
    List<String> queries = queries(resource, profile);
    List<String> documentQueries = documentQueries(resource, profile);
    BoundedGraph graph = new BoundedGraph(configured.maxTriples());
    List<Runnable> tasks = new ArrayList<>();
    queries.forEach(query -> tasks.add(() -> read(client, query, resource, graph)));
    // Apart from the rest, to take out the members too many
    BoundedGraph first = new BoundedGraph(2 * configured.maxTriples());
    if (leavesOutMembers) {
      String query = fillIn(ListQueries.firstMembers(large), resource.uri());
      tasks.add(() -> read(client, query, resource, first));
    }
    // The document and the terms are apart too. The resource comes first when there is no room for
    // everything
    BoundedGraph document = new BoundedGraph(configured.maxTriples());
    documentQueries.forEach(query -> tasks.add(() -> read(client, query, resource, document)));
    BoundedGraph terms = new BoundedGraph(configured.maxTriples());
    if (configured.fragments() == Fragments.DEFAULT_QUERY) {
      String query =
          fillIn(DescriptionQueries.SHIPPED_FOR_TERMS, resource.uri(), resource.documentUri());
      tasks.add(() -> read(client, query, resource, terms));
    }
    pool.run(tasks, graph::isOverflown);
    Set<String> continued = Set.of();
    // If the graph has overflown, the other queries have been stopped, and can still be writing
    if (!graph.isOverflown()) {
      if (leavesOutMembers) {
        continued = addFirstMembers(client, graph, first, resource, large);
      }
      graph.addAll(document);
      graph.addAll(terms);
      if (first.isOverflown()) {
        // Only now, because nothing can be added after it
        graph.markOverflown();
      }
    }
    if (!leavesOutMembers) {
      continued = withLinks(graph.graph(), resource, large);
    }
    Description description = graph.toDescription(continued);
    return description.graph().isEmpty() ? Optional.empty() : Optional.of(description);
  }

  /**
   * Adds the first page of each list to a description.
   *
   * @return the IRIs of the properties that have more members
   */
  private Set<String> addFirstMembers(
      SparqlClient client,
      BoundedGraph description,
      BoundedGraph answer,
      SpResource resource,
      List<LargeProperty> properties) {
    Graph found = answer.graph();
    found.getPrefixMapping().getNsPrefixMap().forEach(description::prefix);
    Set<String> continued = new HashSet<>();
    List<MemberSelection> selections = new ArrayList<>();
    for (LargeProperty property : properties) {
      MemberSelection selection = select(client, found, resource, property, 1);
      selections.add(selection);
      if (selection.hasMore()) {
        continued.add(property.iri());
      }
    }
    for (MemberSelection selection : selections) {
      description.addAll(selection.links());
    }
    description.addAll(MemberSelection.labels(found, resource.uri(), properties, selections));
    if (answer.isOverflown()) {
      // It is not defined what is missing. A list that is known to exist gets its link, but another
      // query to find the rest would cost more than an incomplete description is worth
      continued.addAll(withLinks(found, resource, properties));
    }
    return continued;
  }

  /** The IRIs of the properties for which the resource has a link in a graph. */
  private static Set<String> withLinks(
      Graph graph, SpResource resource, List<LargeProperty> properties) {
    Node subject = NodeFactory.createURI(resource.uri());
    return properties.stream()
        .map(LargeProperty::iri)
        .filter(
            property ->
                graph
                    .find(subject, NodeFactory.createURI(property), Node.ANY)
                    .filterKeep(triple -> triple.getObject().isURI())
                    .hasNext())
        .collect(Collectors.toSet());
  }

  @Override
  public Optional<Description> findPage(AccessLevel level, SpResource resource, ListPage page) {
    SparqlClient client = clients.at(level);
    DescriptionQueries queries = configuration.queries().get(resource.endpoint());
    LargeProperty property =
        queries.largeProperties().stream()
            .filter(large -> large.iri().equals(page.list().property()))
            .findFirst()
            .orElseThrow();
    // Room for the member too many as well. What the page holds in the end is bounded below.
    BoundedGraph answer = new BoundedGraph(2 * queries.maxTriples());
    run(client, ListQueries.page(property, page.number()), resource, answer);
    // It is not defined what is missing above the ceiling, but a page has to hold the right members
    Graph members =
        answer.isOverflown()
            ? members(client, property, page.number(), property.pageSize() + 1, resource)
            : answer.graph();
    MemberSelection selection = select(client, members, resource, property, page.number());
    if (selection.links().isEmpty()) {
      return Optional.empty();
    }
    BoundedGraph result = new BoundedGraph(queries.maxTriples());
    answer.graph().getPrefixMapping().getNsPrefixMap().forEach(result::prefix);
    result.addAll(selection.links());
    boolean complete =
        result.addAll(
                MemberSelection.labels(
                    answer.graph(), resource.uri(), List.of(property), List.of(selection)))
            && !answer.isOverflown();
    return Optional.of(
        new Description(
            result.graph(), complete, selection.hasMore() ? Set.of(property.iri()) : Set.of()));
  }

  @Override
  public Graph findLabels(AccessLevel level, String endpoint, Collection<String> terms) {
    SparqlClient client = clients.at(level);
    List<String> usable = terms.stream().filter(LabelQuery::isUsable).toList();
    int ceiling = Math.max(MIN_LABELS, LABELS_PER_TERM * usable.size());
    BoundedGraph answer = new BoundedGraph(ceiling);
    if (!usable.isEmpty()) {
      String query = LabelQuery.of(usable);
      String purpose = "labels for endpoint '" + endpoint + "'";
      pool.run(
          List.of(() -> read(client, purpose, query, usable.getFirst(), answer)),
          answer::isOverflown);
    }
    if (answer.isOverflown()) {
      // It is not defined what is missing, so any of the terms can seem to have no label
      throw new SourceFailedException(
          "Data source '%s' has more than %d labels of %d terms for endpoint '%s'"
              .formatted(configuration.name(), ceiling, usable.size(), endpoint));
    }
    return answer.graph();
  }

  private MemberSelection select(
      SparqlClient client, Graph answer, SpResource resource, LargeProperty property, int page) {
    return MemberSelection.of(
        answer,
        resource.uri(),
        property,
        () -> members(client, property, page, property.pageSize(), resource));
  }

  private Graph members(
      SparqlClient client, LargeProperty property, int page, int limit, SpResource resource) {
    BoundedGraph members = new BoundedGraph(limit);
    run(client, ListQueries.members(property, page, limit), resource, members);
    return members.graph();
  }

  private void run(SparqlClient client, String template, SpResource resource, BoundedGraph answer) {
    String query = fillIn(template, resource.uri());
    pool.run(List.of(() -> read(client, query, resource, answer)), answer::isOverflown);
  }

  /** The queries of the configuration, filled in. */
  private List<String> queries(SpResource resource, Profile profile) {
    DescriptionQueries configured = configuration.queries().get(resource.endpoint());
    List<LargeProperty> large = configured.largeProperties();
    List<String> templates = configured.byProfile().get(profile.name());
    String document = configured.fragments() == Fragments.NONE ? null : resource.documentUri();
    List<String> queries = new ArrayList<>();
    for (String template : templates) {
      boolean leavesOutMembers = configured.shipped() && !large.isEmpty();
      String ofResource = leavesOutMembers ? ListQueries.withoutMembers(template, large) : template;
      queries.add(fillIn(ofResource, resource.uri(), document, resource, profile, queries.size()));
    }
    return queries;
  }

  /** The same queries for the URL of the document, if the terms in it are described too. */
  private List<String> documentQueries(SpResource resource, Profile profile) {
    DescriptionQueries configured = configuration.queries().get(resource.endpoint());
    String document = resource.documentUri();
    if (configured.fragments() != Fragments.DEFAULT_QUERY || document.equals(resource.uri())) {
      return List.of();
    }
    List<String> queries = new ArrayList<>();
    for (String template : configured.byProfile().get(profile.name())) {
      queries.add(fillIn(template, document, document, resource, profile, queries.size()));
    }
    return queries;
  }

  private static String fillIn(
      String template,
      String uri,
      String document,
      SpResource resource,
      Profile profile,
      int index) {
    try {
      return fillIn(template, uri, document);
    } catch (RuntimeException e) {
      // Without the cause, because its message can hold the query.
      throw new IllegalStateException(
          "Query %d of profile '%s' of endpoint '%s' cannot be filled in: %s"
              .formatted(
                  index + 1, profile.name(), resource.endpoint(), e.getClass().getSimpleName()));
    }
  }

  /** Fills in only the resource. */
  static String fillIn(String template, String uri) {
    return fillIn(template, uri, null);
  }

  /**
   * Fills in the resource and the document as terms (NFR-SEC-04). Both at once, because a URL can
   * hold the text {@code $document}, which is not a variable there.
   *
   * @param document the URL of the document, or {@code null} if {@code ?document} is a variable
   *     like any other
   * @throws RuntimeException if one of them is inside a quoted string. A URI with a quote could
   *     then end that string and change the query. Jena does not check this for an IRI.
   */
  static String fillIn(String template, String uri, String document) {
    Map<String, String> values =
        document == null
            ? Map.of(RESOURCE, iri(uri))
            : Map.of(RESOURCE, iri(uri), DOCUMENT, iri(document));
    Matcher quoted = QUOTED.matcher(template);
    while (quoted.find()) {
      String string = quoted.group("string");
      if (string != null) {
        VARIABLE
            .matcher(string)
            .results()
            .map(variable -> variable.group(1))
            .filter(values::containsKey)
            .findFirst()
            .ifPresent(
                name -> {
                  throw new IllegalArgumentException("?" + name + " is inside a quoted string");
                });
      }
    }
    return VARIABLE
        .matcher(template)
        .replaceAll(
            variable ->
                Matcher.quoteReplacement(values.getOrDefault(variable.group(1), variable.group())));
  }

  /**
   * An IRI as it is written in a query. Jena refuses one that could end before its last character.
   */
  private static String iri(String uri) {
    ParameterizedSparqlString iri = new ParameterizedSparqlString("?iri");
    iri.setIri("iri", uri);
    return iri.toString();
  }

  private void read(
      SparqlClient client, String query, SpResource resource, BoundedGraph description) {
    read(client, "endpoint '" + resource.endpoint() + "'", query, resource.uri(), description);
  }

  /**
   * Reads the answer to a {@code CONSTRUCT} query, until the graph is full.
   *
   * @param purpose what the query is for, for the log
   * @param base what relative IRIs in the answer are relative to
   */
  static void read(
      SparqlClient client, String purpose, String query, String base, BoundedGraph answer) {
    client.run(
        purpose,
        query,
        ACCEPT,
        (headers, body) -> {
          String contentType = headers.contentType();
          Lang language = RDFLanguages.contentTypeToLang(contentType.split(";", 2)[0].strip());
          if (language == null || !LANGUAGES.contains(language)) {
            throw client.failed(purpose, "a content type that cannot be used");
          }
          try {
            RDFParser.source(body)
                .lang(language)
                .base(base)
                .errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError())
                .parse(answer);
          } catch (RuntimeException e) {
            // A parser can wrap the exception with which the graph stops it.
            if (!answer.isOverflown()) {
              throw e;
            }
          }
        });
  }
}
