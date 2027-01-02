# SPieGeL

**SPieGeL** is an open-source, configurable Linked Data publishing server. Every resource is served in the representation the client asks for: HTML for people, and Turtle, RDF/XML, N-Triples, JSON-LD, JSON or RDF/JSON for machines.

> *Spiegel* is Dutch for *mirror*. A mirror shows the same thing in a different form, which is what content negotiation does for a resource on `/doc/` and `/ns/`. The capitals honour the founders (**S**tijn, **Pie**ter and **Ge**ert), and the **L** stands for Linked Data.

## Status

Early development, not ready for production. SPieGeL answers the URIs of a configured domain with a description in RDF ([feature 001](docs/specs/001-dereference-resource-as-rdf/spec.md)). It keeps descriptions until the data changes, and bounds the load on itself and on the data sources ([feature 002](docs/specs/002-cache-and-limits/spec.md)). Its JSON-LD, also available as plain JSON, has a fixed shape with short names ([feature 003](docs/specs/003-json-ld-with-a-context/spec.md)). A property with thousands of values has a list in pages ([feature 004](docs/specs/004-paged-lists/spec.md)). People get a page in HTML, in Dutch or English, for every resource, list and error ([feature 005](docs/specs/005-html-pages/spec.md)). A domain can have a SPARQL endpoint ([feature 008](docs/specs/008-sparql-endpoint/spec.md)), and can send people to another application for the page of a resource ([feature 009](docs/specs/009-html-elsewhere/spec.md)). The terms of a vocabulary can be looked up at their `ns` URI ([feature 010](docs/specs/010-vocabularies/spec.md)). A domain can show more to callers with a token ([feature 011](docs/specs/011-access-levels/spec.md)). There is no house style and no login page yet.

SPieGeL is being built by the Flemish Government's Department of Environment and Spatial Development (Departement Omgeving). It will succeed a NetKernel-based Linked Open Data platform that serves several environmental data domains.

Documentation, including the full analysis and the architecture decisions, is published at <https://milieuinfo.github.io/SPieGeL/> (source in [`docs/`](docs/)).

## Goals

- **Content negotiation as a first-class concern.** One URI, many representations. This includes [content negotiation by profile](https://www.w3.org/TR/dx-prof-conneg/), so a client can ask for a lighter or a richer view of the same resource.
- **Configurable endpoints.** Everything SPieGeL serves is an endpoint of a configured kind: documents that describe resources, redirects, SPARQL endpoints, pages and static files. Each has its own URI template, data source and behaviour, so that any URI policy fits without new code.
- **URI policy out of the box.** SPieGeL follows the `id` / `doc` / `ns` pattern of the Flemish URI standard for data, with `303 See Other` from `/id/` to `/doc/`. Skolem IRIs (`/.well-known/genid/…`) are dereferenceable. A dedicated path structure is planned for [ELI](https://eur-lex.europa.eu/eli-register/about.html) legislative resources.
- **Hexagonal architecture.** A plain domain core, with data sources (SPARQL endpoints: triple stores first, relational databases through Ontop later; other non-RDF sources are materialised with RML before loading), renderers and identity providers behind ports and adapters.
- **Multi-tenant.** One stateless instance can serve one or several data domains, each matched by host name or by a path prefix set by the reverse proxy.
- **Access levels.** Each access level can be mapped to its own read-only credentials on the data source, so authorisation is enforced by the store as well as by the application.
- **Open by default.** CORS is open and a public SPARQL endpoint is available, in line with an open data policy.

## Technology

Java 21, Spring Boot 4 and Apache Jena 6, built with Maven. See [ADR 0004](docs/adr/0004-technology-baseline.md).

```shell
mvn verify      # build and test all modules; does not need Docker
```

## Running SPieGeL locally

With Docker running:

```shell
mvn -pl spiegel-bootstrap -am spring-boot:run
```

This also starts an Apache Jena Fuseki on port 3030 with a small, invented dataset, and stops it together with SPieGeL. Then open <http://localhost:8080/id/organisatie/42> in a browser, or try:

```shell
curl -iL -H 'Accept: text/turtle' http://localhost:8080/id/organisatie/42   # 303 to /doc/, and the description
curl http://localhost:8080/doc/organisatie/42.json         # plain JSON, by suffix
curl http://localhost:8080/context/v1.1.jsonld             # what the names in it stand for
curl 'http://localhost:8080/doc/organisatie/42?_format=nt' # or by parameter
curl -H 'Accept: application/rdf+xml' http://localhost:8080/doc/organisatie/42
curl http://localhost:8080/doc/installatie/1.ttl           # an endpoint with queries of its own
curl http://localhost:8080/doc/collectie/emissies.ttl      # the first members of a collection, and a link to its list
curl -i 'http://localhost:8080/doc/collectie/emissies.ttl?_property=skos:member&_page=2'   # a page of that list
curl -L -H 'Accept: text/turtle' http://localhost:8080/ns/example#Bron     # a term, in the document of its vocabulary
curl -i http://localhost:8080/doc/installatie/3.ttl        # incomplete, because it has too many triples
curl -i --etag-save tag http://localhost:8080/doc/organisatie/42.ttl      # keep the entity tag in a file
curl -i --etag-compare tag http://localhost:8080/doc/organisatie/42.ttl   # 304, because nothing has changed
curl -i http://localhost:8080/doc/organisatie/999.ttl      # 404, as application/problem+json
curl -i http://localhost:8080/failing/1.ttl                # 502, because its data source fails
curl http://localhost:8080/sparql                          # what the SPARQL endpoint can do
curl http://localhost:8080/sparql -H 'Accept: text/csv' \
  --data-urlencode 'query=SELECT ?type (COUNT(*) AS ?n) { ?s a ?type } GROUP BY ?type'
```

Without a format, `curl` gets what a browser gets: a page in HTML, also for an error.

[CONTRIBUTING.md](CONTRIBUTING.md) explains the rest: setting up IntelliJ, debugging, testing, changing the data, and what to do when something goes wrong.

## Configuring SPieGeL

Everything that SPieGeL serves is configured in YAML, outside the jar:

```shell
java -jar spiegel-bootstrap-<version>.jar --spring.config.additional-location=file:/path/to/spiegel.yml
```

```yaml
spiegel:
  data-sources:
    store:
      kind: sparql
      url: https://store.example.org/sparql
      timeout: 10s                      # for the whole answer to one query; 10s is the default
      credential-key: example-public    # optional: the account to read with
  tenants:
    example:
      base: https://data.example.org    # every public URL starts with this
      match: { host: data.example.org } # or path-prefix; optional for a single tenant
      default-data-source: store
      name: Example domain              # optional, or per language: on every page in HTML
      json-ld:                          # optional: short names in JSON-LD, and plain JSON
        contexts: file:/etc/spiegel/contexts/example/
      endpoints:                        # optional: these two are the defaults
        thing:
          kind: redirect
          path: /id/{concept}/{id}
          location: /doc/{concept}/{id}
        description:
          kind: document
          path: /doc/{concept}/{id}
          resource: "{base}/id/{concept}/{id}"
          profiles:                     # optional: SPieGeL ships default queries
            full:
              queries:
                - CONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }
```

- The description of a resource is the combined result of the `CONSTRUCT` queries of its endpoint, in which SPieGeL fills in `?resource` ([ADR 0032](docs/adr/0032-configured-queries-define-a-description.md)). Endpoints are described in [ADR 0031](docs/adr/0031-configure-endpoints-by-kind.md).
- **JSON-LD contexts** give the properties of a domain short names. [How to write and extend one](docs/json-ld-contexts.md) has its own page: a published context never changes.
- **Pages in HTML** need no settings. [Names and labels](docs/names-and-labels.md) says how to give a domain, its properties and its classes good names, in the languages of its visitors.
- **A test environment with the data of production** takes one line, `data-base`, to [keep visitors there](docs/names-and-labels.md#links-in-a-test-environment).
- **A SPARQL endpoint** takes three lines, `sparql: { kind: sparql, path: /sparql }` among the endpoints. [Check a few things first](docs/sparql-endpoint.md): it opens everything that the account of the data source can read.
- **Pages in another application** take one setting: [see below](#pages-in-another-application).
- **Vocabularies** take one setting too: [see below](#vocabularies).
- **Data that is not for everybody** needs an identity provider, and an account per access level in the store. [Access levels](docs/access-levels.md) says how, with an example to run on your own machine.
- SPieGeL checks the configuration when it starts. If something is wrong, it names every problem and does not start.
- **Accounts** for data sources come from the platform's secret store, as the properties `spiegel.credentials.<key>.username` and `.password`, for example with [a file for each](docs/access-levels.md#passwords). Keep them out of this file. SPieGeL sends them with every query, as HTTP Basic authentication.
- **Behind a reverse proxy**, set `server.tomcat.remoteip.internal-proxies` to a regular expression for the addresses of the proxy. SPieGeL ignores `X-Forwarded-*` headers from any other address, and trusts none by default. Without it, all visitors count as one client for the limits, and SPieGeL logs a warning.
- The log is JSON, one object per line. Set `logging.structured.format.console` to an empty value for plain text.
- `/admin/health` reports the health of the application.

### Running SPieGeL in a container

The `Dockerfile` puts the jar that Maven has built into an image:

```shell
mvn verify
docker build -t spiegel .
docker run --rm -p 8080:8080 --read-only --tmpfs /tmp \
  -v /path/to/spiegel.yml:/config/spiegel.yml:ro \
  -e SPRING_CONFIG_ADDITIONAL_LOCATION=file:/config/spiegel.yml \
  spiegel
```

- The image holds no configuration. SPieGeL runs as user 10001, and writes only to `/tmp`.
- **Passwords** come as [a file for each](docs/access-levels.md#passwords), which that user has to be able to read.
- **Memory:** Java takes 70% of the memory of the container for its heap. Set `JDK_JAVA_OPTIONS` to change that, and give the container a limit.
- **On Kubernetes**, use `/admin/health/liveness` and `/admin/health/readiness` for the probes.

### Large properties

A resource can have thousands of values for one property, such as the members of a collection. Declare such a property, and its description holds only the first ones, with a link to a list of all values in pages:

```yaml
spiegel:
  defaults:                             # for every tenant; a tenant can set each of them itself
    page-size: 100                      # the default; at most 1,000, and below max-triples
    prefixes:
      dcat: http://www.w3.org/ns/dcat#
      skos: http://www.w3.org/2004/02/skos/core#
    large-properties:                   # none by default; these are a good start
      - property: skos:hasTopConcept
      - property: skos:narrower
      - property: skos:member
      - property: dcat:dataset
        page-size: 50                   # optional, for this property alone
```

- `GET /doc/collectie/dossier?_property=skos:member&_page=2` is the second page of a list, in the same formats as a description. Clients follow the links from the description and from page to page ([API contract](docs/specs/004-paged-lists/contracts/api.md)).
- **The most specific level that has `large-properties` replaces the others.** An endpoint can have them too, and `large-properties: []` turns them off there. The prefixes of a tenant are added to the defaults instead.
- **The names are part of public URLs.** Changing a prefix, or removing a property, breaks the links to its lists.
- Only values that are IRIs are in a list. Text, numbers and blank nodes stay in the description.
- **An endpoint with queries of its own** still returns what these queries select, and gets the link. Leave the property out of them, or limit it.
- **A store sorts the whole list for each page** that SPieGeL has not stored. That took half a second for 100,000 members on Fuseki, so give the data source a `timeout` that fits its longest list.
- **A store has to sort by character code**, as Fuseki and Virtuoso do. SPieGeL tries this when it starts, and does not start if members would be missing from lists. If the store does not answer then, SPieGeL starts with a warning.
- For a tenant with a JSON-LD context, [add the terms for lists](docs/json-ld-contexts.md#terms-for-lists).

### Pages in another application

Another application can have a better page for some resources. Give these a document endpoint of their own, and say in `html` where the page is:

```yaml
      endpoints:
        product:                        # the more specific path wins
          kind: document
          path: /doc/product/{id}
          resource: "{base}/id/product/{id}"
          html: https://products.example.org/product/{id}
        description:                    # everything else has its page in SPieGeL
          kind: document
          path: /doc/{concept}/{id}
          resource: "{base}/id/{concept}/{id}"
```

- **People are redirected, programs are not.** Who prefers `text/html` goes to the other application. All other formats still come from the same URL ([API contract](docs/specs/009-html-elsewhere/contracts/api.md)).
- **SPieGeL's own page stays** at the URL with `.html`. The other application can link to it.
- **A client that accepts everything, such as `curl`, gets Turtle here**, and HTML from other endpoints.
- `html` starts with `{base}` or an `http(s)` address, and has a path. It can have the variables of `path`, and `{resource}`, the whole URI of the resource, as in `https://viewer.example.org/?uri={resource}`.
- **A variable in the host**, as in `https://{concept}.example.org/`, has to be followed by at least two fixed names. Otherwise a link to your domain could lead to any site. Use a domain of your own: in one such as `github.io`, anyone can register a name. This also holds for the `location` of a redirect endpoint.
- **An application on the same host**, at `{base}/app/{id}`, needs a path that no endpoint of the domain answers. With an endpoint at `/{concept}/{id}`, use a pattern such as `/{concept:(?!app$).*}/{id}`.
- The address has to follow from the path or the URI. SPieGeL does not look in the data for it, nor whether the resource exists.

### Vocabularies

The classes and properties of a domain often have URIs such as `https://data.example.org/ns/model#Installation`. A client never sends the part after the `#`, so one document has to describe them all:

```yaml
      endpoints:
        vocabulary:
          kind: document
          path: /ns/{model}
          resource: "{base}/id/ontology/{model}"   # the vocabulary itself, with its title and version
          describes: document-and-fragments        # and every term of /ns/{model}#
        ontology:
          kind: redirect
          path: /id/ontology/{model}
          location: /ns/{model}
```

- If the vocabulary has the URL of the document as its URI, use `resource: "{base}/ns/{model}"` and leave the redirect out.
- **SPieGeL has to be able to recognise a term.** It needs `rdfs:isDefinedBy`, with the vocabulary or the document as its value, or one of the classes `rdfs:Class`, `rdfs:Datatype`, `rdf:Property`, `owl:Class`, `owl:ObjectProperty`, `owl:DatatypeProperty`, `owl:AnnotationProperty`, `sh:NodeShape` and `sh:PropertyShape`. **A term with neither is left out, without a warning.** This query finds them. Run it on the store, before you publish. It reads all data, so it can take a while:

    ```sparql
    PREFIX owl: <http://www.w3.org/2002/07/owl#>
    PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
    PREFIX sh: <http://www.w3.org/ns/shacl#>

    SELECT DISTINCT ?term
    WHERE {
      ?term ?property ?value .
      FILTER STRSTARTS(STR(?term), "https://data.example.org/ns/model#")
      FILTER NOT EXISTS {
        ?term rdfs:isDefinedBy ?ontology .
        FILTER (?ontology IN (<https://data.example.org/id/ontology/model>, <https://data.example.org/ns/model>))
      }
      FILTER NOT EXISTS {
        ?term a ?class .
        FILTER (?class IN (rdfs:Class, rdfs:Datatype, rdf:Property, owl:Class, owl:ObjectProperty,
          owl:DatatypeProperty, owl:AnnotationProperty, sh:NodeShape, sh:PropertyShape))
      }
    }
    ```

- **Definitions come along** to three levels of blank nodes, and lists to their end.
- **`max-triples` holds for the whole document.** The default leaves room for some 1,700 terms with labels in two languages. Above it, the description of the vocabulary is kept and terms are missing, and the answer says that it is incomplete.
- **An endpoint with queries of its own** gets nothing else, so these have to fetch the terms. In them, `?document` stands for the URL of the document, next to `?resource`; with `data-base`, for the URL that it has in the data. A default query of the tenant is used for the vocabulary itself, and SPieGeL still adds the terms.
- **The page in HTML opens at the term** that a link leads to, and marks it. Each term has an anchor with the name that follows its `#`. A term whose URI does not start with the URL of the document has none.

### The cache and the limits

All of these are optional. The values are the defaults, except the query, which has none.

```yaml
spiegel:
  nodes: 1                              # how many nodes share the limits per client
  cache-size: 500000                    # triples that a node keeps in memory
  defaults:                             # for every tenant; a tenant can set each of them itself
    data-version:
      interval: 60s
      query: |                          # returns one row with one value
        PREFIX owl: <http://www.w3.org/2002/07/owl#>
        SELECT ?version
        WHERE { <https://data.example.org/id/dataset/example> owl:versionInfo ?version }
    cache-lifetime: 10m                 # only for a tenant without a data version
    max-age: 5m                         # how long clients may use an answer without asking again
    max-triples: 10000                  # the largest description
    rate-limits:                        # per client
      document: { per-minute: 600, burst: 100 }
      redirect: { per-minute: 1200, burst: 200 }
  data-sources:
    store:
      pool: { size: 10, queue: 50, max-wait: 2s }   # queries at once, descriptions that wait
```

- **The data version** tells SPieGeL that the data has changed: a release number or the time of the last load, for example. SPieGeL then fetches every description again. Only set a query if whoever loads the data writes a new version *after* the data, each time that it changes. Otherwise clients keep getting old data ([ADR 0033](docs/adr/0033-data-version-from-the-store-and-incomplete-mark.md)).
- **A description above `max-triples`** is incomplete, and [says so](docs/vocabulary.md).
- **A client over its limit** gets `429`, and `503` means that a data source or SPieGeL itself is too busy. Both say in `Retry-After` when to try again. An application with one address is one client, however many users it has, unless it sends a token.
- **Deploy the same jar on every node.** The entity tags depend on the build, so clients would otherwise download again what they have.

## Data sources

SPieGeL only reads. Connect every data source with a **read-only account**, one per [access level](docs/access-levels.md), that can only read what that level may see. SPieGeL's own checks on queries are defence in depth, not the security boundary. A store that cannot restrict graphs per account, such as QLever, may serve only one access level at each address. See [ADR 0011](docs/adr/0011-query-policy.md).

## Related work

SPieGeL owes a debt to existing Linked Data front ends: [Pubby](https://github.com/cygri/pubby), [LodView](https://github.com/LodLive/LodView), [Trifid](https://github.com/zazuko/trifid), [ELDA](https://github.com/epimorphics/elda), [Prez](https://github.com/RDFLib/prez) and [grlc](https://github.com/CLARIAH/grlc). Its distinguishing features are the multi-tenant set-up, the authorisation per access level, the conformance to the URI policy, and the pluggable, hexagonal core.

## Licence

[EUROPEAN UNION PUBLIC LICENCE](LICENSE) © 2026 Vlaamse Overheid, Departement Omgeving.
