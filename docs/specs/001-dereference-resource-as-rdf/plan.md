# Implementation plan: Feature 001

**Status:** Accepted
**Date:** 2026-12-17
**Specification:** [Dereference a resource as RDF](spec.md), [API contract](contracts/api.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code. Where the current code differs, the code changes: it is example code.

## Way of working

- One branch, `001-dereference-resource-as-rdf`, and one commit or more per step. A step is done when its acceptance criteria pass and `mvn verify` is green, without Docker.
- **Test first.** Each step starts with its failing tests. A criterion is proven end to end: a running SPieGeL on a random port, real HTTP requests, and a stub SPARQL endpoint. The test names the criterion in `@DisplayName`.
- The **stub** is the JDK's `HttpServer`, which runs the received query with Jena on a graph in memory. It can also fail, answer too late or return garbage, and it counts requests.
- Unit tests cover what has many cases: choosing the format, filling in templates, splitting a URI, finding overlaps.

## Design choices

Choices that outlive this plan are also recorded in [ADR 0030](../../adr/0030-coding-conventions.md) (choice 2) and [ADR 0031](../../adr/0031-configure-endpoints-by-kind.md) (choices 1, 9, 10 and 11), with when to revise them.

Choices 1 to 7 were tried on 2026-12-17 in a throwaway application on Spring Boot 4.1.3 and Jena 6.2.0, with some thirty requests for the difficult format, error and proxy cases. Not tried: a suffix after `{*path}`, and suffixes on a redirect.

1. **A format suffix is a route of its own.** Each document and redirect endpoint is registered once as configured and once per format, such as `/doc/{concept}/{id}.ttl`. Spring then prefers the route with the suffix, the pattern `{id:[0-9]+}` still holds, and other kinds of endpoint never see suffixes. Only for a template that ends in `{*path}`, where Spring allows nothing after the variable, does the controller take the suffix off itself.
2. **A `ContentNegotiationStrategy` of our own lists the acceptable formats** in order, from `_format` or `Accept`. The document controller calls it, writes the description to bytes in the first format that works, and only then builds the response with `Vary`, `Content-Location` and `Link`. The routes have no `produces`, and there is no message converter for graphs. That is an exception to [ADR 0030](../../adr/0030-coding-conventions.md), recorded there, for one reason: a converter runs after the format is chosen, so falling back from RDF/XML to the next format (AC-3.15) then needs the work-arounds of the [study](spring-content-negotiation.md).
3. **Errors** come from one `@RestControllerAdvice` that sets `application/problem+json` itself, so that Spring does not negotiate the format of an error.
4. **One servlet filter** creates the request identifier, sets the CORS headers on every response and writes the one log entry. Spring's own CORS support only answers requests with an `Origin` header, which is not enough for NFR-OPEN-01.
5. **Tomcat handles the proxy headers** (`server.forward-headers-strategy: native`), from the addresses in `server.tomcat.remoteip.internal-proxies` only.
6. **Queries are sent as text, not parsed by SPieGeL**, so that syntax of one store works (ADR 0011). `?resource` is filled in as an IRI with Jena's `ParameterizedSparqlString`. Jena's exceptions hold the query in their message, so neither the message nor the exception is logged or returned.
7. **The default description is one query**, with a branch per level of blank nodes. Two queries that return the same blank node give two different nodes after merging.
8. **Queries of one profile run one after the other.** Running them at the same time comes with the bounded pools of feature 002.
9. **A template variable takes a whole path segment.** Its raw value is then simply that segment as sent, which is what the resource's URI is built from. `/{name}-{version}` is refused at start-up.
10. **The overlap check is cautious.** Two templates of equal precedence are refused unless a literal segment tells them apart. Two different patterns in the same place count as overlapping, because SPieGeL cannot tell whether they are.
11. **Without a configured tenant, SPieGeL does not start.** The packaged `application.yml` holds no tenant and no address; local development has its own profile.

## Steps

### 1. Configuration

`spiegel-bootstrap` binds the YAML of [ADR 0031](../../adr/0031-configure-endpoints-by-kind.md) to records, validates it, applies the defaults, and maps it to configuration types of the web and the SPARQL adapter. Replaces `ApplicationProperties`, `RestAdapterConfiguration` and the values in `application.yml`.

**Proves:** AC-5.4, AC-5.5, AC-5.6, AC-5.7, AC-5.10, AC-5.11.

### 2. Routes, redirects and errors

`spiegel-adapter-in-rest` registers the routes at start-up, finds the tenant with a `RequestCondition`, and answers redirects. The filter and the error handling are complete after this step. Replaces `ResourceController` with a controller per kind.

**Proves:** AC-1.1 to AC-1.6, AC-1.9, AC-1.10, AC-2.8, AC-4.1, AC-4.6, AC-4.7, AC-4.8, AC-5.9.

### 3. Describing a resource, in Turtle

- `spiegel-model`: `SpResource` gets the fields of ADR 0031, decision 11, and one method that returns the URI. Jena's `Graph` replaces Commons RDF in every module, with its mappers, and `ArchitectureTest` checks ADR 0010.
- `spiegel-application`: `GetResourceService` gives *not found* for an empty result and adds the links of FR-URI-07. The outbound port gets exceptions for a source that fails and one that is too late.
- `spiegel-adapter-out-sparqlendpoint`: queries per endpoint and profile, the default queries as a resource file, time-out, merging. One repository per data source; the routing repository of [ADR 0029](../../adr/0029-route-resources-to-repositories-outside-the-core.md) is in `spiegel-bootstrap`.

**Proves:** AC-1.7, AC-2.1 to AC-2.4, AC-2.6, AC-2.9 to AC-2.12, AC-4.2 to AC-4.5, AC-4.9, AC-5.1, AC-5.2, AC-5.8, AC-5.12.

### 4. The five formats

The negotiation strategy, the writers, the fallback for RDF/XML, and the response headers.

**Proves:** AC-1.8, AC-2.5, AC-3.1 to AC-3.17.

### 5. Local development and closing

- Docker Compose with Fuseki and an invented dataset that covers every story, started by `mvn -pl spiegel-bootstrap -am spring-boot:run` (ADR 0030, decision 6). The image is chosen here.
- Structured logging, checked against [ADR 0018](../../adr/0018-personal-data-in-requests-and-caches.md).
- One measurement of the two performance requirements, with the result in this plan.
- README: how to run and configure SPieGeL. Tick the criteria in the specification, and run a code review in a fresh session.

**Proves:** the non-functional requirements; by hand, every story against Fuseki.

## Not in this plan

AC-2.7 is deferred and AC-5.3 withdrawn. The modules `spiegel-adapter-out-virtuoso` and `spiegel-adapter-out-elastic` change only where the move to Jena's `Graph` requires it.

## Result

*Added on 2026-12-24.* The steps are built, in another order: Jena's `Graph` in the core first, because everything else depends on it, then the configuration, the routes, the descriptions and the formats together. Every criterion that is ticked in the specification has a test that names it.

**What turned out differently:**

- **Jena does not guarantee that `?resource` stays a term** (choice 6). `ParameterizedSparqlString` replaces the variable inside a string too, and only objects when the value is a literal. The SPARQL adapter therefore refuses a query that uses `?resource` inside a string or an IRI, with `500` when it is asked for (AC-4.9, NFR-SEC-04).
- **The time-out is SPieGeL's own.** The one of Java's `HttpRequest` may end when the headers arrive, so a store that starts to answer and then stops would hold a request for ever. SPieGeL's covers the whole answer.
- **Results in JSON-LD are not accepted from a data source**, because its contexts would make SPieGeL fetch URLs that the data chooses (NFR-SEC-06).
- **Spring keeps `OPTIONS` for itself**, and Tomcat refuses an encoded slash (`%2F`) in a path. Both needed a setting: every method other than `GET` and `HEAD` gives `405`, and `%2F` reaches the data as it was sent.
- **A request that is not valid HTTP**, such as a path with `%zz`, is refused by Tomcat with a `400` that is not a problem description. SPieGeL never sees it.
- **An unknown key in the configuration is refused**, so that a misspelt one does not go unnoticed.

**Performance**, measured once on 2026-12-24, on an Apple M5 Pro with Java 27, against a data source that waits 50 ms and returns 50 triples. 1,500 requests for different resources, after 200 to warm up:

| | 1 client | 10 clients | Requirement |
|---|---|---|---|
| Time added to a description, 95th percentile | 11 ms | 11 ms | 50 ms |
| `303` for an `id` URI, 95th percentile | 0.2 ms | 1.4 ms | 20 ms |

The first 200 requests, on a cold JVM, had 13 ms added.

**Checked by hand** against Fuseki 6.2.0 with the test dataset: every story, and the loss of the data source. The start, the main requests and the stop were also checked with Docker Compose, as the README describes.

**Code review**, on 2026-12-24, with six findings, all solved with a test where one was possible. Three change what someone who configures SPieGeL can expect:

- The account of a data source is sent with every query, not only after a `401`. A store that also answers anonymous requests would otherwise never have used it.
- A path with a format suffix always leads to the same endpoint as the path without. With a pattern in a template, that was not so for every configuration.
- A query is sent a second time when the data source closes the connection before it answers.
