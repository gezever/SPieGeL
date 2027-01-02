# Request flow

This chapter follows a request through SPieGeL, from arrival to response. It complements the [hexagonal design](hexagonal-design.md), which lists the parts, by fixing **the order in which they act**. For each step it says which part acts and which requirements it covers. The predecessor's flow is described in [Request flows](../02-current-platform/request-flows.md).

!!! note "Status"
    This is the flow as proposed by the analysis. Steps that depend on an open choice say so and link to the [open questions](../06-open-questions.md). Steps marked *phase 2* do not exist in phase 1, where every caller is unauthenticated and so has the *public* access level (see [Scope](../01-context/scope.md#phasing)).

## Principles behind the order

1. **Cheap decisions first.** Tenant, endpoint, redirect and content negotiation need no data, so they come before any query.
2. **Authorise before the cache.** The caller's access level is known before the cache is consulted, and it is part of the cache key (NFR-SEC-03).
3. **Data before format.** The core returns a format-independent RDF description. Media type and HTML presentation are applied after the cache, so one cached description serves every format of the same profile.
4. **Fail closed.** A resource that does not exist and one the caller may not see give the same answer (NFR-SEC-07). A description with a failed query is never cached or served. One cut off at the ceiling says so (NFR-OPS-09).

## Dereferencing a resource: `/id`, `/doc`, `/ns`, Skolem IRIs and ELI

```mermaid
sequenceDiagram
    participant C as Client
    participant P as Reverse proxy
    participant W as Web adapter (Spring MVC)
    participant U as GetResourceUseCase (core)
    participant K as Cache
    participant D as Data source
    C->>P: GET https://{host}/doc/{concept}/{id}
    Note over P: 0. TLS, HSTS, X-Forwarded-*<br/>flood protection per address
    P->>W: GET /doc/{concept}/{id} (Accept, Accept-Profile)
    W->>W: 1. receive: request id, timing, log
    W->>W: 2. find tenant, then endpoint → Resource
    W->>W: 3. authenticate caller → UserContext
    W->>W: 4. rate limit per client, tenant and kind (429)
    alt redirect endpoint
        W-->>P: 5. 303 See Other → doc URI
        P-->>C: 303
    end
    W->>W: 6–7a. negotiate media type, profile and language
    W->>U: 8. Resource, Profile, UserContext
    U->>K: 9. lookup (Resource, profile, caller's level)
    alt cache miss
        U->>D: 10–11. describe Resource for profile
        Note over D: 10. adapter selects the queries from its configuration<br/>11. and runs them
        D-->>U: 12. merged RDF description
        U->>U: 12. check: empty, moved, removed
        U->>K: 13. store
    end
    U-->>W: RDF description or not found
    W->>W: 14. render (media type, profile, presentation rules)
    W-->>P: 15. 200 with Vary, Link, Content-Location, ETag, CORS, CSP
    P-->>C: 200
    W->>W: 16. log and measure
```

The numbers in the diagram are those of the steps below.

### Steps

| # | Step | Part | Requirements |
|---|---|---|---|
| 0 | **Edge.** The reverse proxy terminates TLS, adds HSTS and passes the original host, scheme and client address in `X-Forwarded-*` headers. SPieGeL trusts those headers only from the proxy's configured addresses. The proxy also sets generic limits (sizes, connections, time-outs) and protects against floods with a generous limit per address. It may forward a tenant's requests to an internal path prefix. It does not filter on content or set CORS headers; SPieGeL sets those, and answers the `303` unless the deployment leaves it to the proxy ([ADR 0022](../../adr/0022-edge-concerns.md)). | reverse proxy | NFR-OPS-08 |
| 1 | **Receive.** Assign a request identifier, start timing, and log in a structured format, without personal data from the request (NFR-PRIV-02). | web adapter | NFR-OPS-05, NFR-PRIV-02 |
| 2 | **Find the tenant, then the endpoint**, among the tenants that `spiegel-bootstrap` gave the web adapter at start-up. The tenant is matched by its one rule: a host name, an internal path prefix to which the proxy forwards, or both; a single tenant needs none. The prefix is dropped. The rest of the path, for document and redirect endpoints without a format suffix, is matched against the URI templates of that tenant's endpoints, which are registered as Spring MVC routes. When several match, the most specific wins: the fewest variables, then the longest template, with multi-segment variables last. Variables are typed by a pattern; a value that does not match its pattern does not match the template. No match gives `404`, without a query. A value that matches is not checked against a list: the data decides whether the resource exists (step 12), and a negative result is cached per data version. The endpoint's kind decides what follows: the steps below are for `document` and `redirect` endpoints. For a document endpoint, the web adapter fills in the template for the resource's URI and creates a `Resource`: the resource's `namespace`, `pad` and `localid`, the document's URI, whether the document's fragments are included, the variables and the endpoint's key. The match needs no data, so it comes first, and the steps after it always know the tenant and the endpoint ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md)). | web adapter | FR-EP-01 to 04, FR-MT-01, FR-MT-02, FR-URI-01, FR-URI-03 to 05, FR-URI-12, FR-URI-13 |
| 3 | **Identify the caller**, in a tenant with `access`. A bearer token (OpenID Connect or client credentials) is checked on every request, with the public keys of the identity provider and no server-side session. One that is not valid gives `401`, and one that cannot be checked `503`. A caller without a token is an unauthenticated client and gets the *public* level, the lowest. The web adapter creates a `UserContext` with the caller's issuer and subject and their roles; it does not determine an access level. The core does, as the highest level that the roles give in this tenant and that the data source has ([feature 011](../../specs/011-access-levels/spec.md#questions-and-answers)). | web adapter → `GetAccessLevelUseCase` | FR-AC-01, FR-AC-02, NFR-OPS-01 |
| 4 | **Check the rate limit** for this client, tenant and kind of request, through `RateLimitPort`. Over the limit gives `429` with `Retry-After` (step E7). No query has been run yet. A limit per authenticated client can only be applied after step 3. A request that matched no tenant or template has already had its `404` in step 2; only the proxy's flood protection per address (step 0) counts it. In phase 1 each node counts up to its share of the limit ([ADR 0022](../../adr/0022-edge-concerns.md)). | web adapter → `RateLimitPort` | NFR-OPS-08 |
| 5 | **Redirect.** If the endpoint is a redirect, answer with its status, by default `303 See Other`, and its location, filled in with the variables and made absolute with the tenant's public base, for every media type. A format suffix and the query string are carried over. The data is not consulted, so the redirect reveals nothing about whether the resource exists or is visible. A deployment whose proxy answers the redirects has no such endpoint. | web adapter | FR-URI-02, FR-URI-11, NFR-SEC-07 |
| 6 | **Negotiate the media type.** A format suffix (recognised in step 2) or `_format` overrides `Accept`. Otherwise the client's quality values are weighed against SPieGeL's quality per format; no `Accept`, or only `*/*`, gives HTML. Nothing acceptable gives `406`. If the endpoint has a location for its HTML and HTML is what the client prefers, the answer is a `303` to that location, with `Vary: Accept`, and the steps below are skipped. There, no `Accept`, or only `*/*`, gives Turtle ([feature 009](../../specs/009-html-elsewhere/spec.md)). | web adapter | FR-CN-01, FR-CN-02, FR-CN-05, FR-CN-08, FR-HTML-18 |
| 7 | **Negotiate the profile.** `_profile` overrides `Accept-Profile`. If nothing is asked for, or the request cannot be met, the endpoint's default profile *for this media type* applies, for example a lighter HTML profile. The response says which profile was used. | web adapter | FR-CN-03 |
| 7a | **Choose the language** for HTML: `?lang=`, then `Accept-Language`, then the tenant's default, among the languages the tenant offers. It affects rendering only, not the queries or the cache. | web adapter | FR-HTML-12 |
| 8 | **Call the use case** `GetResourceUseCase` with the `Resource`, the `Profile` and the `UserContext`. | web adapter → core | — |
| 9 | **Look up the cache** under the `Resource` (its `namespace`, `pad` and `localid`, the URI of its document and the endpoint that describes it), the profile and the caller's access level. The media type is not part of the key, because the cache holds RDF: a read-only description that every format of the profile is serialised from ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md)). | core → `CachePort` | NFR-SEC-03, NFR-OPS-03 |
| 10 | **Select the queries** on a cache miss: those configured for the endpoint and the profile. They define what the description holds, incoming relations included ([ADR 0032](../../adr/0032-configured-queries-define-a-description.md)). An endpoint without profiles uses the default profile with its default queries. The core does not know the queries. | SPARQL adapter, from its configuration | FR-RA-01 to 03 |
| 11 | **Run the queries** on a miss, on the data source that the endpoint names ([ADR 0029](../../adr/0029-route-resources-to-repositories-outside-the-core.md)), with the credentials for the caller's access level. The resource IRI is bound as a term, not pasted into text. Queries run concurrently, within a bounded pool per data source and with a timeout. | core → `ResourceRepository` (SPARQL adapter) | FR-DS-01, FR-AC-03, NFR-SEC-02, NFR-SEC-04, NFR-OPS-02 |
| 12 | **Merge and check.** The SPARQL adapter merges the results into one RDF description, with `owl:unionOf` lists expanded for vocabularies. If a query failed or timed out, the request fails (step E2), and nothing is cached. A description that reaches the tenant's ceiling on triples is not a failure: it is served and cached, marked as incomplete in the RDF and in a header (NFR-OPS-09, [ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md)). The core leaves nothing out of it. If the queries returned no triples at all, SPieGeL looks for a recorded move or removal of this URI: a move gives `301` to the new URI, a removal gives `410` with its tombstone (FR-URI-08, FR-URI-10, FR-URI-11). Otherwise the result is *not found*: the resource does not exist, or the caller may not see it. Otherwise, add the links between the document and the thing it describes (`foaf:primaryTopic`, `foaf:page`), unless both have the same URI. | SPARQL adapter, then core | FR-RA-01, FR-RA-04 to 06, FR-URI-06 to 08, FR-URI-10, FR-URI-11, NFR-OPS-09, NFR-SEC-07 |
| 13 | **Store** the description in the cache, under the tenant's current data version, configuration version and SPieGeL version. It stays valid until one of them changes, usually because SPieGeL reads a new data version from the store ([ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md)); the tenant's fixed lifetime is only a fallback. | core → `CachePort` | NFR-OPS-03 |
| 14 | **Render.** For RDF formats, serialise with Jena RIOT, streaming where possible. For HTML, see [Rendering HTML](#rendering-html). | web adapter | FR-CN-01, FR-HTML-01 |
| 15 | **Set the headers** and send the response. See [Response headers](#response-headers). A `HEAD` request gets the same status and headers, without the body. | web adapter | FR-CN-04, FR-CN-09, NFR-OPEN-01, NFR-UI-03 |
| 16 | **Log and measure:** status, duration, and cache hit or miss, per tenant and data source. | web adapter | NFR-OPS-05 |

A conditional request (`If-None-Match`) whose `ETag` still matches gets `304 Not Modified` after step 13, without rendering. The tag is computed from the versions, the resource and the negotiated variant, so for a tenant with a data version it needs no query, even when the description is not stored.

### Rendering HTML

HTML is rendered by the web adapter from the same RDF description, after the cache. [Feature 005](../../specs/005-html-pages/spec.md) built steps 1 and 4; the others follow. The steps are:

1. **Labels.** Every IRI on the page becomes a link with its label (FR-HTML-10). The labels of the linked resources are part of the description. Those of the properties and classes are not, because no other format needs them: SPieGeL asks the data source for the ones it does not know yet, with one query, and stores each per data version (`GetLabelsUseCase`). Terms without a label there get one from the label files of the configuration (FR-HTML-11, [ADR 0021](../../adr/0021-labels-of-external-vocabularies.md)), and otherwise their prefixed name. If the query fails, the page is made without these labels, and nobody may keep it.
2. **Presentation rules.** The tenant's rules, combined with the shared defaults, choose the presentation blocks and components: by type, by predicate, by the predicate's own type and by datatype. → FR-HTML-06. How the rules are expressed is [open question 21](../06-open-questions.md#front-end).
3. **Geometries.** WKT literals are written into the page as they are, with their CRS (the GeoSPARQL CRS IRI, or WGS84 when there is none). The geometry map component reads them from the page and reprojects them in the browser. The server does no conversion, and the map needs no follow-up request. → FR-HTML-07.
4. **Template.** Java code makes a model of the page, with every name chosen and everything in order. A [Thymeleaf](https://www.thymeleaf.org/) template writes it, in memory, so that an error never leaves half a page. A template per endpoint and profile, and the markup of Flux, come later. → FR-HTML-03, NFR-UI-01, NFR-UI-04, [Design system: Flux](../03-requirements/design-system.md).
5. **Interactive parts** are placeholders that the browser fills later, with follow-up requests (see [below](#follow-up-requests-from-the-browser)): incoming relations, trees, collection tables, and the map's interaction.

### Response headers

| Header | When | Value | Requirement |
|---|---|---|---|
| `Content-Type` | always | the negotiated media type | FR-CN-01 |
| `Content-Language` | HTML | the chosen interface language | FR-HTML-12 |
| `Vary` | when the format, profile or language was negotiated from headers | `Accept`, `Accept-Profile`, `Accept-Language` (HTML, when no `?lang=` is given) and, in a tenant with `access`, always `Authorization`. The others are omitted for a suffix or `_format`, whose URL already fixes the format | FR-CN-06, NFR-SEC-03 |
| `Content-Location` | when negotiated | the format-specific URL, for example `/doc/x.ttl` | FR-CN-02, FR-CN-07 |
| `Link` | always | `rel="alternate"` per format and profile, and per other distribution with a media type; `rel="profile"` for the profile used; `rel="describedby"` to the domain's dataset description ([ADR 0019](../../adr/0019-findability.md)); `rel="collection"` to the event stream that publishes the resource, where configured ([ADR 0023](../../adr/0023-event-stream-discovery-and-versions.md)); `rel="type"` for an incomplete description ([ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md)) | FR-CN-03, FR-CN-04, FR-ES-01, FR-META-01 |
| `ETag`, `Cache-Control` | `200` and `304` a weak tag (`W/"…"`): a short hash of the tenant's data version, its configuration version, the SPieGeL version, the resource with its document, the access level if it is above public, and the variant (media type, profile, language), so that a rollout without new data still changes it ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md)); `Cache-Control` follows the fixed lifetime only as a fallback. `private` for non-public access levels; for public responses a short `max-age` of minutes, then revalidation | NFR-OPS-03, NFR-SEC-03, NFR-PRIV-03 |
| `Cache-Control` | `303` and every `404` | `public` with the same `max-age`, or the shared one for a request without a tenant. A `404` does not show in its headers why nothing was found | NFR-SEC-07 |
| `Access-Control-Allow-Origin` | every response | `*`, also with a token, which a script has to send itself. Credentials that a browser adds by itself are never allowed | NFR-OPEN-01 |
| `Content-Security-Policy` | HTML | as strict as Flux allows | NFR-UI-03 |
| `X-Robots-Tag` | responses above the public level | `noindex` | FR-HTML-16 |

### Errors

Every error is an HTML page for a browser and `application/problem+json` for any other client, with the `type` IRI named below under `https://w3id.org/spiegel/problem/` ([ADR 0016](../../adr/0016-problem-details-for-errors.md), FR-CN-10).

| Situation | Status | Note |
|---|---|---|
| E1. Unknown tenant, no matching endpoint, or a resource that does not exist or may not be seen | `404` | One answer for all of these (NFR-SEC-07). HTML through `vl-http-error-message`. Problem type `not-found`. |
| E2. Data source error | `502` | Nothing is cached. The body does not include the store's error message or the query text. Problem type `source-error`. |
| E3. Data source timeout | `504` | As E2. Problem type `source-timeout`. |
| E4. Pool or queue full for a data source | `503` with `Retry-After` | NFR-OPS-02. Concerns the service as a whole, unlike E7. Problem type `overloaded`. |
| E5. No acceptable media type | `406` | FR-CN-05. Problem type `not-acceptable`. |
| E6. Requested profile not available | `200` with the default profile | Allowed by Content Negotiation by Profile. The `Link` header names the profile actually used. |
| E7. Client over its rate limit | `429` with `Retry-After` | NFR-OPS-08. Checked at step 4, before any query. Unlike `503`, it concerns one client, not the service. Problem type `rate-limited`. |

## `/sparql`

A tenant has a `sparql` endpoint only if it configures one, usually at `/sparql`, and can have several ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md)). The steps are those of [feature 008](../../specs/008-sparql-endpoint/spec.md), without HTML for now.

1. Steps 1 to 4 as above: receive, find the tenant and the endpoint, identify the caller, and check the rate limit, which is stricter for `/sparql` (NFR-OPS-08).
2. **Read the query** from `query` (GET, or a `POST` form) or from a `POST` body of type `application/sparql-query`. A request without a query gets, by content negotiation, the SPARQL Service Description in an RDF format (FR-META-03). The HTML editor for browsers (FR-SPARQL-03, FR-SPARQL-04) comes later.
3. **Check it against the query policy.** The SPARQL adapter, not the core, parses the query with strict SPARQL 1.1 syntax, knowing the tenant's prefixes. An update fails as a parse error. Anything other than `SELECT`, `CONSTRUCT`, `ASK` or `DESCRIBE`, and any `SERVICE`, is rejected with `400`. Graphs are not checked: the store's account for the level decides what is visible. This is defence in depth: read-only access is guaranteed by the store's credentials (NFR-SEC-01). See [ADR 0011](../../adr/0011-query-policy.md). An example query that a visitor runs arrives here like any other query, and is checked in the same way; query templates (step 10 of dereferencing) are not checked. Besides any violations, the check gives the **query form**, which the next step needs.
4. **Negotiate the result format, before the query runs.** `Accept` is weighed against the formats of the query form (FR-SPARQL-02):

    | Query form | Formats | Default |
    |---|---|---|
    | `SELECT` | `application/sparql-results+json`, `application/sparql-results+xml`, `text/csv`, `text/tab-separated-values` | SPARQL JSON |
    | `ASK` | `application/sparql-results+json`, `application/sparql-results+xml` | SPARQL JSON |
    | `CONSTRUCT`, `DESCRIBE` | the RDF formats of descriptions | Turtle |

    No acceptable format for this form gives `406` (`not-acceptable`), and the store is not queried. A client that does not know the form in advance can accept both kinds, for example `application/sparql-results+json, text/turtle;q=0.9`.
5. **Run it** on the data source the endpoint names (by default the tenant's default data source; an Ontop source for a tenant whose data is only relational), with the credentials for the caller's access level, within a bounded pool for callers' queries, apart from that for descriptions, and with a timeout and a result limit (FR-AC-03, NFR-OPS-02). **The store gets the query as the caller wrote it, with at most declarations of configured prefixes added, and not the caller's `Accept`.** The SPARQL adapter asks the store for a fixed format that it reads as a stream, such as N-Triples for graphs and SPARQL JSON for results. SPieGeL therefore offers the same formats on every store, can count against the result limit, and never passes on the store's own error bodies ([ADR 0016](../../adr/0016-problem-details-for-errors.md)).
6. **Serialise and respond.** The adapter reads the result up to the limits: a table of values, a truth value or a graph. Only when it is complete, or cut off at a limit, does the web adapter write it in the negotiated media type. A failure halfway is thus still a failure, with its own status, and never a part of an answer with `200`. A result that was cut off says so in a header, and in SPARQL JSON and XML also in the document. JSON-LD from `CONSTRUCT` and `DESCRIBE` is compacted with the tenant's context ([ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md), [ADR 0024](../../adr/0024-json-ld-from-sparql-construct.md)). The response has `Vary: Accept` and CORS for public use (NFR-OPEN-01), and is not cached. A timeout gives `504` (`source-timeout`).

## Follow-up requests from the browser

The interactive components (incoming relations, the hierarchy, the collection table) request more data after the page has loaded. A map of the resource's own geometries does not: its data is already in the page.

They request **paged lists**, which are Linked Data resources in their own right ([ADR 0015](../../adr/0015-paged-lists-as-resources.md)): `?_property=…` for the values of a property of the subject, `?_inverse=…` for the resources that refer to it through one predicate, and `?_inverse` alone for the overview of incoming predicates with a bounded count each. A component asks for JSON-LD, with the names of the domain's own context; a harvester can ask for the same list in Turtle. Each page is described with Hydra and links to the next one, so no total is needed.

A list follows the same steps as dereferencing: tenant, identity, rate limit, cache under the data version with the access level in the key, and bounded queries with `LIMIT N+1`. Its queries are SPieGeL's default templates or the tenant's own queries, known to the SPARQL adapter. Nothing is queried through `/sparql` from the browser.

## Front page and keyword search

- **Front page** (FR-HTML-02, FR-HTML-09): a `page` endpoint, by default at `/`. Steps 1 and 2 find the tenant, so every tenant's public host name, such as `data.imjv.omgeving.vlaanderen.be` or `data.bodemenondergrond.vlaanderen.be`, gets its own front page. The page is built from **discovery blocks**: the tenant's block queries (by default DCAT catalogues with their datasets, SKOS concept schemes, and `rdfs:Class` and `owl:Class`) run like any other configured query, at the *public* access level, bounded, with a timeout, and cached (steps 9 to 13). The template renders the non-empty blocks after an optional configured introduction, example queries and search terms. If one block fails, the page shows the other blocks and says that one could not be loaded. Unlike a resource description, a front page is a list of independent blocks. An unknown host gets `404`, as in step 2.
- **Portal page** (FR-HTML-08): the front page of the umbrella tenant (`algemeen`) also lists every published domain and links to its front page. The list is discovered from the tenant configuration (all tenants), from the actual publication (a query on the umbrella domain's open data catalogue), or from both, merged with configured entries for domains published elsewhere. Which source is used is [open question 25](../06-open-questions.md#front-end).
- **Keyword search** (FR-SRCH-01): steps 1 to 4, then two queries through the search port (a count, then a page of results) with the same bounds and timeouts, rendered as a list. Whether it stays is [open question 4](../06-open-questions.md#product-and-scope).

## Choices this chapter makes

These follow from the requirements, but deserve confirmation in an ADR when the code is written:

- The `303` does not check whether the resource exists (step 5).
- A failed or timed-out query makes the request fail, never a partial page. A description cut off at the ceiling is served, but always marked as incomplete (step 12, NFR-OPS-09).
- Labels for HTML come from a query declared by the HTML profile (rendering step 1).

Related decisions: edge concerns ([ADR 0022](../../adr/0022-edge-concerns.md)), default and tenant queries ([ADR 0028](../../adr/0028-tenant-configuration-in-yaml.md)). Related open question: presentation rules ([21](../06-open-questions.md#front-end)).
