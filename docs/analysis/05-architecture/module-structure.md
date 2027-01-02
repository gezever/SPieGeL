# Module structure

The proposed Maven module layout follows the [hexagonal design](hexagonal-design.md). Each adapter is its own module, so that its dependencies cannot leak into the core.

```
spiegel/                                       (parent POM, packaging pom)
├── spiegel-model                              Domain model and its exceptions. No Spring.
├── spiegel-application                        Use cases (i.e. inbound ports), outbound ports, services implementing use cases and using outbound ports. No Spring.
├── spiegel-adapter                            (packaging pom)
│   ├── spiegel-adapter-in                     (packaging pom) adapters that drive the application
│   │   └── spiegel-adapter-in-rest            web adapter, Spring MVC: endpoints by kind, content negotiation,
│   │                                          rendering (Jena RIOT for RDF formats; template engine, Flux and
│   │                                          front-end build for HTML), authentication (the JWT library of
│   │                                          Spring Security: token → UserContext)
│   └── spiegel-adapter-out                    (packaging pom) adapters behind the outbound ports
│       ├── spiegel-adapter-out-sparqlendpoint ResourceRepository over SPARQL 1.1 using Apache Jena;
│       │                                      knows the queries per endpoint and profile
│       └── spiegel-adapter-out-virtuoso       ResourceRepository over SPARQL 1.1 against Virtuoso, using Apache Jena;
│                                              knows the queries per endpoint and profile
└── spiegel-bootstrap                          Spring Boot application: tenant configuration (YAML, @ConfigurationProperties),
                                               wiring, caching, versions, limits per client, health, packaging
```

Planned modules, added when they are needed:

```
spiegel-tools                            command-line tools for configuration and CI: context generator,
                                         vocabulary extractor, configuration validator
```

## Packages

All packages start with `be.vlaanderen.omgeving.spiegel`, left out below.

### `spiegel-model`

| Package | Contents |
|---|---|
| `model` | The domain model |
| `model.exception` | Exceptions of the domain model |

### `spiegel-application`

| Package | Contents |
|---|---|
| `application.port` | The ports |
| `application.port.in` | Inbound ports (interfaces): the use cases that adapters call |
| `application.port.out` | Outbound ports: the interfaces the core needs from the outside world: data sources, the cache, the versions and the limits per client |
| `application.service` | Application services: they implement the use cases and are not exposed outside the hexagon |

### `spiegel-adapter-in-rest`

| Package | Contents |
|---|---|
| `adapter.in.rest` | Inbound HTTP adapter (Spring MVC): redirecting, dereferencing, content negotiation, generating views and responses |
| `adapter.in.rest.configuration` | What the web adapter needs to know: the tenants, their endpoints and their templates |
| `adapter.in.rest.controller` | One web controller per kind of endpoint, registered as a route per configured endpoint ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md)); entity tags; the check of the limits per client, before the controllers; the SPARQL 1.1 Protocol, with its result formats and the service description |
| `adapter.in.rest.filter` | What every request needs: identifier, CORS headers and log entry; the warning about a reverse proxy that is not configured |
| `adapter.in.rest.html` | Pages in HTML: the model of a page, with its names and order, and rendering it; the stylesheet and the icon. The templates and the texts are resources of the module |
| `adapter.in.rest.jsonld` | JSON-LD and JSON: reading and checking the contexts of a tenant, and writing the documents |
| `adapter.in.rest.problem` | Errors as a page or as `application/problem+json` ([ADR 0016](../../adr/0016-problem-details-for-errors.md)) |
| `adapter.in.rest.mapper` | Mapping between requests and the domain model |
| `adapter.in.rest.model` | The REST model |
| `adapter.in.rest.model.exception` | Exceptions of the REST model |
| `adapter.in.rest.view` | RDF serialisation with Jena RIOT |

### `spiegel-adapter-out-sparqlendpoint`

`ResourceRepository` and `QueryRepository` over SPARQL 1.1.

| Package | Contents |
|---|---|
| `adapter.out.sparqlendpoint` | Generic SPARQL endpoint adapter |
| `adapter.out.sparqlendpoint.configuration` | The data source, the bounds on its use, and the queries per endpoint and profile, with SPieGeL's default queries; the prefixes and the result limit for callers' queries |
| `adapter.out.sparqlendpoint.repository` | The SPARQL endpoint's resource repository, with the ceiling and the pool of queries; reading the data version; checking callers' queries, and running them with a pool and limits of their own |

### `spiegel-adapter-out-virtuoso`

| Package | Contents |
|---|---|
| `adapter.out.virtuoso` | Virtuoso-specific adapter |
| `adapter.out.virtuoso.repository` | Virtuoso's resource repository |

### `spiegel-bootstrap`

| Package | Contents |
|---|---|
| (root) | The application class, the configuration classes, and the adapters that keep something in the memory of the node: the cache, the versions and the limits per client |

## Dependency rules

```mermaid
flowchart BT
    model[spiegel-model]
    application[spiegel-application] --> model
    rest[spiegel-adapter-in-rest] --> application
    sparqlendpoint[spiegel-adapter-out-sparqlendpoint] --> application
    virtuoso[spiegel-adapter-out-virtuoso] --> sparqlendpoint
    bootstrap[spiegel-bootstrap] --> rest & virtuoso
```

- `spiegel-model` depends on nothing in this project, and only on a minimal set of libraries.
- `spiegel-application` depends on `spiegel-model` only. It holds the use cases (`port.in`), the ports to the outside world (`port.out`) and the services that implement the use cases. It has no Spring dependency: `spiegel-bootstrap` creates its services as beans.
- Adapters depend on `spiegel-application` and `spiegel-model` only, never on each other.
- `spiegel-tools` will not be part of the server. It reuses the configuration binding and validation of `spiegel-bootstrap`, so that CI and the server check the same rules ([ADR 0028](../../adr/0028-tenant-configuration-in-yaml.md)), and is delivered as a command-line tool ([ADR 0026](../../adr/0026-system-boundary.md)).
- Only `spiegel-bootstrap` knows all modules. It is the only module that depends on Spring Boot's auto-configuration.
- These rules are enforced by a test (for example with ArchUnit), not only by convention.

## Why this split

The modules are a direct consequence of the [hexagonal design](hexagonal-design.md): one module for the domain model, one for the use cases and ports, one per adapter, and one that assembles them. Separate Maven modules, rather than packages in one module, are chosen for these reasons:

1. **The compiler guards the boundaries.** A module can only use what its own POM declares. Jena's HTTP client is only in `spiegel-adapter-out-sparqlendpoint` and `spiegel-adapter-out-virtuoso`, Jena's serialisers (RIOT), the template engine, Spring MVC and Spring Security only in `spiegel-adapter-in-rest`. The model and application modules cannot import a Spring or Jena HTTP class by accident, because it would not compile. With packages in one module, such a boundary is only a convention.
2. **A test guards what the compiler cannot see.** `ArchitectureTest` (ArchUnit) checks on every build that the model and application modules stay free of frameworks and that adapters do not depend on each other.
3. **Adapters can be replaced.** A second store type is a second implementation of the same outbound port, without any change to the model or application modules. A relational source needs not even that: Ontop offers a SPARQL endpoint, so the SPARQL adapter reads it ([ADR 0009](../../adr/0009-ontop-for-relational-sources.md)). The template engine, Thymeleaf, is used only inside `spiegel-adapter-in-rest`, so replacing it changes no other module.
4. **The model and use cases can be tested without infrastructure.** The use cases and the domain model (`Resource`, `UserContext`, `Profile`, the checks on a description) are tested without a server, a store or a browser (NFR-Q-01, NFR-Q-02). Endpoints and their URI templates are tested with the web adapter, and the choice of queries with the SPARQL adapter.
5. **Each technology stays in its own module.** Rendering and authentication are part of the web adapter, not adapters of their own, so their technology stays in `spiegel-adapter-in-rest`. This matters especially for the front-end build (Node.js, pnpm, Flux; see [Design system: Flux](../03-requirements/design-system.md#consequences-for-the-design)), which runs in that module and must not leak into the rest of the build.
6. **Modules and dependencies arrive by phase.** Modules are added when they are needed ([ADR 0004](../../adr/0004-technology-baseline.md)), and so are dependencies within a module: Spring Security came to `spiegel-adapter-in-rest` with [feature 011](../../specs/011-access-levels/plan.md), and only its library for signed tokens.
7. **It prevents what the predecessor shows.** There, caching, security and domain logic are mixed in scripts, and the query catalogue lives outside any type system or test (see [Mapping from the predecessor](hexagonal-design.md#mapping-from-the-predecessor)). Module boundaries keep these concerns apart.

The split has costs:
- **More build files.** There are more POMs and some boilerplate.
- **Some concerns cross modules.** The cache lives in `spiegel-bootstrap` but must follow the application's rules (NFR-SEC-03), and logging must be consistent in every module.
- **The model depends on `jena-core`.** It uses Jena's graph types to merge descriptions without conversion, but nothing from `jena-arq`, so it has no SPARQL engine, HTTP client or serialisers ([ADR 0010](../../adr/0010-jena-graph-types-in-the-core.md)). `ArchitectureTest` enforces this.

## Phase 1 subset

Phase 1 (see [Scope](../01-context/scope.md#phasing)) needs `spiegel-model`, `spiegel-application`, `spiegel-adapter-in-rest`, `spiegel-adapter-out-sparqlendpoint`, `spiegel-adapter-out-virtuoso` and `spiegel-bootstrap`. Authentication arrives in phase 2, in `spiegel-adapter-in-rest`. `spiegel-tools` arrives with its first tool, such as the context generator of [ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md).

## Group and artefact identifiers

Decided in [ADR 0004](../../adr/0004-technology-baseline.md): group `be.vlaanderen.omgeving.spiegel`, artefacts as listed above, with `spiegel-parent` as the parent POM.
