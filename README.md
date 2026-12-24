# SPieGeL

**SPieGeL** is an open-source, configurable Linked Data publishing server. Every resource is served in the representation the client asks for: HTML for people, and Turtle, RDF/XML, N-Triples, JSON-LD or RDF/JSON for machines.

> *Spiegel* is Dutch for *mirror*. A mirror shows the same thing in a different form, which is what content negotiation does for a resource on `/doc/` and `/ns/`. The capitals honour the founders (**S**tijn, **Pie**ter and **Ge**ert), and the **L** stands for Linked Data.

## Status

Early development. The first feature works: SPieGeL redirects from a thing to its document and describes it in five RDF formats ([feature 001](docs/specs/001-dereference-resource-as-rdf/spec.md)). There is no HTML, cache or authentication yet, and no release.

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
mvn verify                                        # build and test all modules, without Docker
mvn -pl spiegel-bootstrap -am spring-boot:run     # run locally, with Docker Compose
```

The second command also starts a local triple store (Fuseki) with invented test data. Then try:

```shell
curl -i http://localhost:8088/id/organisatie/42                                # 303 to the document
curl http://localhost:8088/doc/organisatie/42                                  # Turtle
curl -H 'Accept: application/ld+json' http://localhost:8088/doc/organisatie/42
curl http://localhost:8088/doc/emissie/5.nt                                    # with its own queries
```

With a triple store of your own on `localhost:3030`, add `-Dspring-boot.run.arguments=--spring.docker.compose.enabled=false`. The dataset is in `spiegel-bootstrap/dev/dataset.ttl`.

## Configuration

SPieGeL is configured in YAML and does not start without a tenant. This is a complete configuration:

```yaml
spiegel:
  data-sources:
    store:
      kind: sparql
      url: https://store.example.org/sparql
      timeout: 10s                      # the default
      credential-key: example-public    # optional
  tenants:
    example:
      base: https://data.example.org    # the public address
      default-data-source: store
```

```shell
java -jar spiegel-bootstrap/target/spiegel-bootstrap-*.jar \
    --spring.config.additional-location=file:/path/to/tenants.yml
```

The tenant gets the default endpoints: a redirect from `/id/{concept}/{id}` to `/doc/{concept}/{id}`, and the description there, with SPieGeL's default queries. To use other paths or queries, configure `endpoints`:

```yaml
      endpoints:
        thing:
          kind: redirect
          path: /id/{concept}/{id}
          location: /doc/{concept}/{id}
        emission:
          kind: document
          path: "/doc/emission/{id:[0-9]+}"
          resource: "{base}/id/emission/{id}"
          profiles:
            full:
              queries:                  # ?resource is the resource to describe
                - CONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }
                - CONSTRUCT { ?s ?p ?resource } WHERE { ?s ?p ?resource }
```

- **Several tenants** each need a `match`, with a `host`, a `path-prefix` or both.
- **Credentials** come from the platform's secret store, as the properties `spiegel.credentials.example-public.username` and `.password`. Keep them out of this file.
- **Behind a reverse proxy,** set `server.tomcat.remoteip.internal-proxies` to its addresses (CIDR). SPieGeL ignores `X-Forwarded-*` headers from any other address, and by default trusts none.

An invalid configuration stops the start, and every violation is named. The model is described in [ADR 0031](docs/adr/0031-configure-endpoints-by-kind.md).

## Data sources

SPieGeL only reads. Connect every data source with a **read-only account**, one per access level, that can only read what that level may see. SPieGeL's own checks on queries are defence in depth, not the security boundary. A store that cannot restrict graphs per account, such as QLever, may serve only one access level. See [ADR 0011](docs/adr/0011-query-policy.md).

## Related work

SPieGeL owes a debt to existing Linked Data front ends: [Pubby](https://github.com/cygri/pubby), [LodView](https://github.com/LodLive/LodView), [Trifid](https://github.com/zazuko/trifid), [ELDA](https://github.com/epimorphics/elda), [Prez](https://github.com/RDFLib/prez) and [grlc](https://github.com/CLARIAH/grlc). Its distinguishing features are the multi-tenant set-up, the authorisation per access level, the conformance to the URI policy, and the pluggable, hexagonal core.

## Licence

[MIT](LICENSE) © 2026 Vlaamse Overheid, Departement Omgeving.
