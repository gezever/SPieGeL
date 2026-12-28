package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.ParameterizedSparqlString;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;

/**
 * Describes resources with queries on one SPARQL endpoint, over the SPARQL 1.1 Protocol.
 *
 * <p>A query is sent as configured, with only {@code ?resource} filled in, so that the syntax of
 * one kind of store works too (ADR 0011). SPieGeL does not parse it.
 */
public class SparqlEndpointRepository implements ResourceRepository {

  private static final String RESOURCE = "resource";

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

  private static final Pattern VARIABLE = Pattern.compile("[?$]" + RESOURCE + "(?!\\w)");

  /** Turtle first, because N-Triples has no prefixes, and those of the query are for the client. */
  private static final String ACCEPT =
      "text/turtle, application/n-triples;q=0.8, application/rdf+xml;q=0.5";

  /** No JSON-LD: its contexts would make SPieGeL fetch URLs that the data chooses (NFR-SEC-06). */
  private static final Set<Lang> LANGUAGES = Set.of(Lang.NTRIPLES, Lang.TURTLE, Lang.RDFXML);

  private final SparqlEndpointConfiguration configuration;
  private final SparqlClient client;
  private final QueryPool pool;

  public SparqlEndpointRepository(SparqlEndpointConfiguration configuration) {
    this.configuration = configuration;
    this.client = new SparqlClient(configuration);
    this.pool = new QueryPool(configuration.name(), configuration.pool());
  }

  @Override
  public Optional<Description> findByResource(
      UserContext userContext, SpResource resource, Profile profile) {
    // All queries are filled in before the first is sent, so that a faulty one costs nothing.
    List<String> queries = queries(resource, profile);
    BoundedGraph graph =
        new BoundedGraph(configuration.queries().get(resource.endpoint()).maxTriples());
    pool.run(
        queries.stream().<Runnable>map(query -> () -> read(query, resource, graph)).toList(),
        graph::isOverflown);
    Description description = graph.toDescription();
    return description.graph().isEmpty() ? Optional.empty() : Optional.of(description);
  }

  @Override
  public Optional<Description> findPage(
      UserContext userContext, SpResource resource, ListPage page) {
    DescriptionQueries queries = configuration.queries().get(resource.endpoint());
    LargeProperty property =
        queries.largeProperties().stream()
            .filter(large -> large.iri().equals(page.list().property()))
            .findFirst()
            .orElseThrow();
    // Room for the member too many as well. What the page holds in the end is bounded below.
    BoundedGraph answer = new BoundedGraph(2 * queries.maxTriples());
    run(ListQueries.page(property, page.number()), resource, answer);
    // It is not defined what is missing above the ceiling, but a page has to hold the right members
    Graph members =
        answer.isOverflown()
            ? members(property, page.number(), property.pageSize() + 1, resource)
            : answer.graph();
    MemberSelection selection = select(members, resource, property, page.number());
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

  private MemberSelection select(
      Graph answer, SpResource resource, LargeProperty property, int page) {
    return MemberSelection.of(
        answer,
        resource.uri(),
        property,
        () -> members(property, page, property.pageSize(), resource));
  }

  private Graph members(LargeProperty property, int page, int limit, SpResource resource) {
    BoundedGraph members = new BoundedGraph(limit);
    run(ListQueries.members(property, page, limit), resource, members);
    return members.graph();
  }

  private void run(String template, SpResource resource, BoundedGraph answer) {
    String query = fillIn(template, resource.uri());
    pool.run(List.of(() -> read(query, resource, answer)), answer::isOverflown);
  }

  private List<String> queries(SpResource resource, Profile profile) {
    List<String> templates =
        configuration.queries().get(resource.endpoint()).byProfile().get(profile.name());
    List<String> queries = new ArrayList<>();
    for (String template : templates) {
      try {
        queries.add(fillIn(template, resource.uri()));
      } catch (RuntimeException e) {
        // Without the cause, because its message can hold the query.
        throw new IllegalStateException(
            "Query %d of profile '%s' of endpoint '%s' cannot be filled in: %s"
                .formatted(
                    queries.size() + 1,
                    profile.name(),
                    resource.endpoint(),
                    e.getClass().getSimpleName()));
      }
    }
    return queries;
  }

  /**
   * Fills in the resource as a term (NFR-SEC-04).
   *
   * @throws RuntimeException if {@code ?resource} is inside a quoted string. A URI with a quote
   *     could then end that string and change the query. Jena does not check this for an IRI.
   */
  private static String fillIn(String template, String uri) {
    Matcher quoted = QUOTED.matcher(template);
    while (quoted.find()) {
      if (quoted.group("string") != null && VARIABLE.matcher(quoted.group("string")).find()) {
        throw new IllegalArgumentException("?resource is inside a quoted string");
      }
    }
    ParameterizedSparqlString query = new ParameterizedSparqlString(template);
    query.setIri(RESOURCE, uri);
    return query.toString();
  }

  private void read(String query, SpResource resource, BoundedGraph description) {
    String purpose = "endpoint '" + resource.endpoint() + "'";
    client.run(
        purpose,
        query,
        ACCEPT,
        (contentType, body) -> {
          Lang language = RDFLanguages.contentTypeToLang(contentType.split(";", 2)[0].strip());
          if (language == null || !LANGUAGES.contains(language)) {
            throw client.failed(purpose, "a content type that cannot be used");
          }
          try {
            RDFParser.source(body)
                .lang(language)
                .base(resource.uri())
                .errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError())
                .parse(description);
          } catch (RuntimeException e) {
            // A parser can wrap the exception with which the graph stops it.
            if (!description.isOverflown()) {
              throw e;
            }
          }
        });
  }
}
