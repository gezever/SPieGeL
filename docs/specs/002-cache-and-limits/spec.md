# Feature 002: Cache descriptions and bound the load

**Status:** Approved on 2026-12-24, with the proposed answers to the four [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-24
**Branch:** `002-cache-and-limits`

---

## Problem Statement

Since feature 001, SPieGeL describes every resource by querying its data source again for each request. The data of most domains changes once a night or a few times a year, so most of that work repeats itself. A client that already has a description cannot ask whether it is still current, and has to download it again.

Nothing limits the load either. A single resource with a million triples is read into memory as a whole. A burst of requests starts as many queries at once, and a slow data source then holds up every request that needs it. One crawler can take the capacity of everyone else.

This feature makes SPieGeL do the work once per version of the data, and refuse work in time when there is too much of it. The decisions behind it are mostly recorded in the ADRs; this spec states what the service must do, and refers to them for how.

## Goals

- A description is fetched from the data source once per version of the data, and serves every RDF format.
- A client that has a description can check with one cheap request whether it is still current, and gets `304 Not Modified` if so.
- New data shows within a minute after the loading chain has published it, without a restart and without anyone emptying a cache.
- No single resource, client or slow data source can exhaust SPieGeL's memory or keep other clients from being served.
- Work that SPieGeL refuses is refused at once, with a status that says why and when to try again. A description that is not complete always says so.

## Non-Goals

- **A cache shared between nodes** and **counters shared between nodes** ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md), [ADR 0022](../../adr/0022-edge-concerns.md)): each node has its own. The ports for them exist after this feature.
- **A cache of serialised responses** ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md), decision 6).
- **Making the loading chain publish its data version.** That is outside SPieGeL ([ADR 0026](../../adr/0026-system-boundary.md)); this spec only states what SPieGeL needs from it.
- **Paging large properties** (FR-RA-07): feature 004. Until then, a resource above the ceiling is incomplete, and only its own queries or a higher ceiling can change that.
- **Metrics** (NFR-OPS-05) and **health checks** (NFR-OPS-04): a later feature of phase 1. Until then, what this feature would count is in the log.
- **Limits for `/sparql`** and **per authenticated client**: with the features that build those (phase 2).
- **A cache in front of SPieGeL** and how it handles negotiated responses: [open question 43](../../analysis/06-open-questions.md#architecture-and-operations).
- **`Last-Modified` and `If-Modified-Since`**: the entity tag does the same without a date that SPieGeL does not know.
- **Changes to CORS preflight requests.** Feature 001 answers them, and allows any header, so a script may send `If-None-Match`.

## Users and Context

**Primary users:** harvesters, crawlers and applications that look up many resources, often the same ones again after a while.

**Secondary users:** operators, who need the service and the data sources to stay up under a burst; the Linked Data team, who set the limits per domain; and whoever runs a domain's loading chain.

**Usage context:** the load is low on average and comes in bursts, each mostly from one domain. Requests are spread over many different resources: in the predecessor's logs, only 22 % asked for a resource that had been asked for before ([Performance and availability](../../analysis/03-requirements/performance.md#the-predecessor-today)). The cache therefore helps returning clients and repeated look-ups most; the limits matter for everyone else.

**Terms:**

- the *data version* is a value that identifies the state of a domain's data, such as a release number or the time of the last load;
- a *stored description* is one that SPieGeL keeps in its cache;
- the *ceiling* is the highest number of triples that a description may have.

## User Stories

### Story 1: Check whether my copy is still current

**As a** consumer that keeps descriptions
**I want** to ask whether my copy is still current
**So that** I only download what has changed

**Acceptance criteria:**

- [x] **AC-1.1** Given any `200` response for a description When its headers are read Then it has a weak `ETag` (`W/"…"`) and `Cache-Control: public, max-age=300, must-revalidate`, where the number of seconds is configurable per domain
- [x] **AC-1.2** Given a client got a description with an `ETag` When it repeats the request with `If-None-Match` set to that tag, and the data version has not changed Then the response is `304` with an empty body, with the same `ETag`, `Cache-Control`, `Vary` and `Content-Location` as the `200` would have
- [x] **AC-1.3** Given a domain with a data version, and a description that SPieGeL no longer has stored When a client sends its current tag in `If-None-Match` Then the response is `304`, and no description query is sent
- [x] **AC-1.4** Given the data version has changed When a client sends its old tag Then the response is `200` with the new description and another `ETag`
- [x] **AC-1.5** Given one description in two formats When their tags are compared Then they differ; and `/doc/organisatie/42.ttl` with the tag of the N-Triples response gives `200`
- [x] **AC-1.6** Given the domain's configuration changes, such as a query of an endpoint, but the data does not When SPieGeL has restarted Then the old tag gives `200` with a new `ETag`; given nothing changed, in a domain with a data version Then the tag is the same after a restart and on every node
- [x] **AC-1.7** Given `If-None-Match` with several tags, with a tag without `W/`, or with `*` When the description exists and one of them matches Then the response is `304`; given `*` for a resource that does not exist Then it is `404`
- [x] **AC-1.8** Given a description that cannot be written as RDF/XML When it is requested with `Accept: application/rdf+xml, text/turtle;q=0.5` and the tag of the Turtle response Then the response is `304`
- [x] **AC-1.9** Given a `HEAD` request When it is answered, with or without `If-None-Match` Then its status and headers are those of the same `GET`
- [x] **AC-1.10** Given a script in a browser on another host When it reads the response Then `ETag` and `Retry-After` are among the headers that `Access-Control-Expose-Headers` names

### Story 2: Get a description fast, and never an outdated one for long

**As a** consumer of Linked Data
**I want** descriptions to come quickly and to follow the data
**So that** I can rely on them without knowing when the domain is loaded

**Acceptance criteria:**

- [x] **AC-2.1** Given a description was returned in Turtle When it is requested again, in Turtle or in another format Then no query is sent to the data source, and the graph is the same
- [x] **AC-2.2** Given a domain whose data version is read every 60 seconds When the loading chain publishes a new version Then a request more than 60 seconds later returns the new data
- [x] **AC-2.3** Given a domain without a configured data version When a description has been stored for longer than the configured lifetime (10 minutes by default) Then the next request fetches it again; and `If-None-Match` gives `304` only while the same stored description is there
- [x] **AC-2.4** Given a resource about which the data source holds nothing When it is requested twice within one data version Then both responses are `404`, and the second sends no query; after a new data version it is looked up again
- [x] **AC-2.5** Given a description request that failed with `502`, `503` or `504` When it is repeated Then it is tried again: a failure is never stored
- [x] **AC-2.6** Given ten requests for the same resource at the same time, and nothing stored When they are answered Then each query of the endpoint is sent once, and all ten get the result; if it fails, all ten get the same status
- [x] **AC-2.7** Given two endpoints that describe the same resource with different queries When both are requested Then each returns its own description
- [x] **AC-2.8** Given the data version changes while a description is being fetched When that description is complete Then it is not used for requests under the new version
- [x] **AC-2.9** Given the data source is down When a stored description is requested Then the response is `200`; the data version last read stays in use until it can be read again
- [x] **AC-2.10** Given a data source that is down when SPieGeL starts, so that the data version cannot be read When requests arrive Then SPieGeL has started, and works as in AC-2.3 until the version has been read
- [x] **AC-2.11** Given more descriptions are requested than the cache may hold When it is full Then the ones that were not used recently make room, and the memory in use stays bounded; the same holds for requests for a million resources that do not exist
- [x] **AC-2.12** Given an answered request When its log entry is read Then it says whether the description came from the cache

### Story 3: Know that a description is not complete

**As a** consumer of Linked Data
**I want** to be told when a description leaves something out
**So that** I never take part of the data for all of it

**Acceptance criteria:**

- [x] **AC-3.1** Given a ceiling of 100 triples and a resource with 1,000 When its description is requested Then the response is `200` with 100 triples from the data source, plus the links between document and resource and the mark of AC-3.2
- [x] **AC-3.2** Given an incomplete description When it is returned in any RDF format Then its graph contains `<…/doc/organisatie/42> a <https://w3id.org/spiegel/ns#IncompleteDescription>`, and the response has the header `Link: <https://w3id.org/spiegel/ns#IncompleteDescription>; rel="type"`
- [x] **AC-3.3** Given a resource with exactly as many triples as the ceiling When its description is requested Then it is complete, without the mark
- [x] **AC-3.4** Given a profile with two queries that return some of the same triples When their number is compared with the ceiling Then a triple that both return counts once, and the ceiling holds for the two together
- [x] **AC-3.5** Given a data source that keeps sending triples without end When the ceiling is reached Then SPieGeL stops reading and closes the connection, and the memory in use does not depend on how much the data source would have sent
- [x] **AC-3.6** Given an incomplete description When it is requested again Then it comes from the cache, still marked, and `HEAD` and `304` have the `Link` header too when the description is stored
- [x] **AC-3.7** Given an incomplete description is fetched When the log is read Then the entry of that request names the endpoint and says that the ceiling was reached

### Story 4: Keep a slow data source from taking everything down

**As an** operator
**I want** the number of queries on a data source to be bounded
**So that** a burst or a slow store does not take the service or the store down

**Acceptance criteria:**

- [x] **AC-4.1** Given a data source with at most 10 queries at the same time When 50 different descriptions are requested at once Then the data source never has more than 10 queries running, and all 50 are answered with `200` if it is fast enough
- [x] **AC-4.2** Given all places are taken and the queue is full When another description is requested Then the response is `503` with problem type `overloaded`, `Retry-After` and `Cache-Control: no-store`, within 100 ms, and no query is sent
- [x] **AC-4.3** Given a request whose query has been in the queue for longer than the configured wait (2 seconds by default) When the wait ends Then the response is `503` as in AC-4.2, and the query leaves the queue
- [x] **AC-4.4** Given one data source that does not answer, with a full queue When a description from another data source, a stored description, a `304` or an `id` redirect is requested Then it is answered as usual
- [x] **AC-4.5** Given a profile with three queries that take 200 ms each, and free places When its description is requested Then the queries run at the same time, and the response takes well under 600 ms
- [x] **AC-4.6** Given a profile with more queries than the data source has places When its description is requested Then it is answered: the queries take turns
- [x] **AC-4.7** Given a profile with several queries of which one fails, times out or is refused When the request ends Then its other queries are cancelled and give their places back
- [x] **AC-4.8** Given a full queue When SPieGeL reads the data version Then that query is not held up by the queue

### Story 5: Get a fair share

**As a** consumer of Linked Data
**I want** other clients not to use up the capacity
**So that** I am served while someone else harvests the whole domain

**Acceptance criteria:**

- [x] **AC-5.1** Given a limit of 60 requests per minute with a burst of 10 When a client sends 11 description requests within a second Then the first 10 are answered as usual, and the 11th gets `429` with problem type `rate-limited`, `Retry-After: 1` and `Cache-Control: no-store`, and causes no query
- [x] **AC-5.2** Given a client that got `429` When it waits as long as `Retry-After` says and tries again Then it is answered as usual
- [x] **AC-5.3** Given one client is over its limit When another client sends a request Then it is answered as usual
- [x] **AC-5.4** Given a client is over its limit for descriptions When it requests an `id` URI, or a description of another domain Then it is answered as usual: each domain and each kind of endpoint has its own limit
- [x] **AC-5.5** Given requests through the configured reverse proxy When clients are told apart Then the address that the proxy reports counts, not that of the proxy; an `X-Forwarded-For` that the client sent itself does not change who it is
- [x] **AC-5.6** Given two IPv6 addresses in the same `/64` network When both send requests Then they count as one client
- [x] **AC-5.7** Given a request that matches no domain or no endpoint, or a request to the health endpoint When it is answered Then it does not count
- [x] **AC-5.8** Given a limit of 600 per minute and a deployment configured with 3 nodes When one node counts Then it allows 200 per minute
- [x] **AC-5.9** Given a request that is answered from the cache, with `304` or with `HEAD` When requests are counted Then it counts like any other
- [x] **AC-5.10** Given a request with `X-Forwarded-For` from an address that is not a configured proxy When it is the first one Then the log warns that all clients behind that address count as one, without the client's address
- [x] **AC-5.11** Given any request, refused or not When the log is read Then no counter is in it, and no full IP address

### Story 6: Set the limits by configuration

**As a** member of the Linked Data team or an operator
**I want** to set the cache and the limits per domain and per data source
**So that** they fit the domain, without a release of SPieGeL

**Acceptance criteria:**

- [x] **AC-6.1** Given a configuration of feature 001, without any of the new settings When SPieGeL starts Then it starts, with the defaults of [Settings](#settings)
- [x] **AC-6.2** Given shared defaults and a domain that sets one of the values itself When it is used Then the domain's value holds for that setting, and the shared defaults for the others
- [x] **AC-6.3** Given a setting that cannot be used, such as a ceiling of zero, a negative lifetime or a data version without a query When the service starts Then it refuses the configuration and names each violation, as in feature 001
- [x] **AC-6.4** Given a data version query that returns no row, several rows or an error When it is read Then the last known version stays in use, and the log says so once until it works again, without the query text
- [x] **AC-6.5** Given a started service, and later a new data version When the log is read Then it holds, per domain, the configuration version at the start and each change of the data version

## Functional Requirements

### FR-1: The cache

**Must:**

- store the description as the core returns it, not its serialisation, as a read-only graph that several requests can use at the same time ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md));
- store it under the domain, the endpoint, the URIs of the resource and of its document, and the profile, together with the versions of FR-2 (NFR-SEC-03). Every caller has the public access level in this phase; the key has a place for it;
- store the outcome "nothing found" in the same way, and never a failure;
- fetch a description once when several requests need it at the same time;
- bound the cache by the total number of triples it holds, counting every entry, also an empty one, so that neither large descriptions nor requests for unknown resources can fill the memory;
- keep serving stored descriptions when their data source is down.

**Must not:**

- serve a description that was fetched under another data version than the current one;
- wait for the data source, or for a place in its queue, when the answer is stored.

### FR-2: Versions

A stored description and an entity tag hold for one data version, one configuration version and one version of SPieGeL.

**Must:**

- read a domain's data version with a configured `SELECT` query on its default data source, which returns one row with one value, every 60 seconds unless configured otherwise ([ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md));
- use the text of that value as it is, without giving it a meaning: any other value is a new version;
- fall back on a fixed lifetime for a domain without such a query, or as long as its version has never been read (NFR-OPS-03);
- derive the configuration version from the domain's configuration itself, so that nobody has to raise a number, and equal configurations give equal versions on every node. Credentials are not part of it.

**What SPieGeL needs from the loading chain:** the new version must appear in the store *after* the new data, or in the same transaction. If it comes first, old data can be stored under the new version, and then stays until the next one. The version must also change with every change of the data, and never come back for other data.

### FR-3: Entity tags and freshness

**Must:**

- send with every `200` for a description a weak `ETag`: a short hash of the data version, the configuration version, the version of SPieGeL, the resource with its document, and the media type. For a domain on the fixed lifetime, the moment at which the description was fetched takes the place of the data version;
- answer a `GET` or `HEAD` whose `If-None-Match` matches with `304`, comparing weakly, before any description query where the versions and the negotiated format are enough to decide. Where they are not, because the format in the end depends on the data (AC-1.8), decide after the description is known;
- send `Cache-Control: public, max-age=…, must-revalidate` with `200` and `304`, and `public, max-age=…` with `303`, which depends on configuration only. A `404` gets the same as a `303`, whatever its cause, so that it does not show why nothing was found (NFR-SEC-07);
- keep `Cache-Control: no-store` on `429` and every `5xx` ([ADR 0016](../../adr/0016-problem-details-for-errors.md)).

**Must not:**

- show a version in a header: the hash hides it.

How old a response can be is the sum of its parts: with the defaults, up to 1 minute until SPieGeL sees a new version, plus up to 5 minutes in a cache outside SPieGeL. For a domain on the fixed lifetime it is 10 plus 5 minutes.

### FR-4: The ceiling on a description

**Must:**

- count the distinct triples of the merged result of all queries of the profile, and stop reading when there is one more than the ceiling (NFR-OPS-09);
- serve and store such a description with the mark of AC-3.2, in the RDF and in a header;
- add the links between document and resource, and the mark, on top of the ceiling.

**Must not:**

- cut off a description without saying so;
- promise which triples are kept: that depends on the order in which the data source sends them. Two nodes can keep different ones, each marked as incomplete.

### FR-5: Bounded queries per data source

**Must:**

- bound, per data source and per node, the number of queries that run at the same time, the number of descriptions that wait for a place, and how long they wait (NFR-OPS-02). Domains that share a data source share these bounds;
- run the queries of one description at the same time, as far as there are places;
- answer `503` with `overloaded` and `Retry-After` when the queue is full or the wait is over;
- count the time-out of a query (feature 001) from the moment it is sent, not while it waits;
- read the data version outside the queue, with the same time-out.

### FR-6: Limits per client

**Must:**

- count requests per client, per domain and per kind of endpoint, here `document` and `redirect`, after the endpoint is found and before the cache and any query ([request flow, step 4](../../analysis/05-architecture/request-flow.md#steps));
- allow a steady number per minute and, on top of a pause, a burst; `Retry-After` is the number of whole seconds until the next request would be allowed;
- tell clients apart by the address that a trusted proxy reports, or else the address of the connection; for IPv6 by its `/64` network, because one client usually has a whole network;
- divide the limits by the configured number of nodes, with at least one request per minute left ([ADR 0022](../../adr/0022-edge-concerns.md), decision 7);
- keep the counters in memory only, for minutes, in a bounded number, and out of the log ([ADR 0018](../../adr/0018-personal-data-in-requests-and-caches.md), decision 3).

**Must not:**

- answer `429` for what concerns the service as a whole, or `503` for what concerns one client.

### Settings

The names are in the [plan](plan.md#settings). The defaults are estimates, to be adjusted when there are measurements.

| Setting | Set per | Default |
|---|---|---|
| Data version: query, and how often it is read | domain | no query; 60 seconds |
| Lifetime without a data version | domain | 10 minutes |
| `max-age` for clients and shared caches | domain | 5 minutes |
| Ceiling | domain | 10,000 triples |
| Limit for `document`: per minute, burst | domain | 600, 100 |
| Limit for `redirect`: per minute, burst | domain | 1,200, 200 |
| Queries at the same time, descriptions in the queue, longest wait | data source | 10, 50, 2 seconds |
| Size of the cache | deployment | 500,000 triples |
| Number of nodes | deployment | 1 |

What is set per domain can also be set for all domains at once, under `spiegel.defaults` ([ADR 0028](../../adr/0028-tenant-configuration-in-yaml.md)).

```yaml
spiegel:
  defaults:
    max-triples: 20000
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      data-version:
        interval: 60s
        query: |
          PREFIX owl: <http://www.w3.org/2002/07/owl#>
          SELECT ?version
          WHERE { <https://data.example.org/id/dataset/example> owl:versionInfo ?version }
```

## Non-Functional Requirements

### Performance

- A stored description of up to 1,000 triples is answered within 50 ms at the 95th percentile, in each format, and a `304` within 20 ms (NFR-PERF-01).
- The limits of feature 001 still hold: at most 50 ms added to an uncached description, 20 ms for a `303`, at the 95th percentile.
- Both hold at 16 description requests per second, twice the peak in the predecessor's log (NFR-PERF-04), measured over at least 1,000 requests.
- With the default settings, SPieGeL runs in a heap of 1 GB, also with a full cache and full queues.

### Security

- The cache is only consulted after the domain and the endpoint are known, with a key that holds everything that determines the description (NFR-SEC-03).
- The data version query comes from the configuration, and nothing from a request enters it (NFR-SEC-04).
- Neither a tag, a header nor an error shows a version, a limit's counter or the state of a data source, other than through `Retry-After`.

### Reliability

- The cache, the counters and the reading of the data version are aids: when one of them fails, the description is fetched as in feature 001, and the failure is logged.
- A data source that is overloaded or down affects only the requests that need it.

### Compatibility

- The URLs, formats and descriptions of feature 001 do not change. What is new for a client is `ETag`, `Cache-Control`, `304`, `429`, `503`, and the mark of an incomplete description.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| `If-None-Match` matches the current description | `304`, no body |
| `If-None-Match` cannot be parsed | ignored: as without the header |
| Client over its limit | `429`, `rate-limited`, `Retry-After`, `Cache-Control: no-store`, no query |
| Queue of the data source full, or the wait is over | `503`, `overloaded`, `Retry-After`, `Cache-Control: no-store` |
| Same, but the description is stored | `200` or `304` |
| Description above the ceiling | `200`, marked as incomplete in the RDF and in `Link` |
| Data source down, description stored | `200` from the cache |
| Data source down, description not stored | `502` or `504` as in feature 001; not stored |
| Data version cannot be read | last known version, or the fixed lifetime if there is none; one warning in the log |
| Data version published before the data | old data under the new version until the next one: to be prevented in the loading chain |
| Proxy not configured as trusted | all its clients count as one; a warning in the log |
| A new setting that cannot be used | service refuses to start and names each violation |

## Questions and answers

Answered on 2026-12-24.

1. **How does SPieGeL learn that a domain has a new data version?** SPieGeL asks: a configured query reads the version from the store at an interval, and the loading chain writes it there as its last step ([ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md), with the alternative). Whether each loading chain can do that is still to be checked with whoever runs it. A domain for which it is not certain uses the fixed lifetime.
2. **How does a description say that it is incomplete?** With a term of SPieGeL's own, `https://w3id.org/spiegel/ns#IncompleteDescription`, as the type of the document and in a `Link` header with the relation `type` (ADR 0033).
3. **What are the defaults?** Those in [Settings](#settings). They are estimates. The predecessor allowed 5 queries at the same time with a queue of 500, and had up to 214 description requests per minute over all domains. Nobody has measured how many triples its largest resources have.
4. **Do SPieGeL's limits apply to the department's own applications?** Yes, without exception. The predecessor's log suggests that most requests for the domain `algemeen` come from inside, from pages that look up labels. Such an application has one address, and so one limit. The domain's limit is raised where needed, because an exception list is one more thing to keep safe. The numbers of [open question 36](../../analysis/06-open-questions.md#architecture-and-operations) can change this.

## Out of Scope (Future Considerations)

- Feature 003: JSON-LD framed with a frozen context per domain. The context then becomes part of the configuration version.
- Feature 004: paged lists of large properties, whose pages and counts are stored under the same versions. Fewer descriptions then reach the ceiling.
- Feature 005: HTML pages. The interface language becomes part of the entity tag.
- A later feature of phase 1: metrics for cache hits, refusals and incomplete descriptions, and health checks that show the configuration version.
- Phase 2: the access level in the cache key and in the entity tag, `Cache-Control: private` for what is not public, limits for `/sparql` and per authenticated client.
- Later: a cache and counters shared between nodes; serving an outdated description while a new one is being fetched.
