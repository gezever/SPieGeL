# Implementation plan: Feature 002

**Status:** Carried out
**Date:** 2026-12-24
**Specification:** [Cache descriptions and bound the load](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `002-cache-and-limits`, and at least one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

- The **stub store** learns to answer slowly, to send triples without end, to answer `SELECT`, and to report how many queries it ran at the same time and whether a connection was closed early.
- **Time** is short in tests, not faked: an interval of 1 second and a lifetime of 1 second, set in the configuration. Unit tests of the rate limit get a clock.
- A test that depends on **timing** compares with a wide margin, and counts queries rather than milliseconds where it can.

## Design choices

Choices 1, 2, 5, 8, 9, 11, 12 and 15 to 17 rest on a throwaway program that was run on 2026-12-24 with Spring Boot 4.1.3, Jena 6.2.0 and Caffeine 3.2.4, on Java 27. [What it showed](#what-was-tried) is below. What outlives this plan is in [ADR 0020](../../adr/0020-cache-key-and-entity-tag.md) (as amended) and [ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md).

### The cache

1. **The core decides, the cache only stores.** `CachePort` finds and stores a description under a key. `GetResourceService` looks there first, and fetches once when several requests need the same description: a map of fetches in progress, which others wait for. A shared cache later is then only another adapter. A failure is passed on to everyone who waits, and is never stored.
2. **The first adapter is Caffeine, in `spiegel-bootstrap`**, behind the port. Spring Boot manages its version. Spring's own cache abstraction is not used: `@Cacheable` would put the rules of the cache in annotations outside the core, and has no lifetime per entry.
3. **The key** holds the endpoint, which includes the domain; the URIs of the resource and of its document; the profile; the access level; and the version. A caller with roles does not use the cache until it is decided where the access level comes from ([open question 44](../../analysis/06-open-questions.md#architecture-and-operations)). In phase 1 there is no such caller.
4. **A stored description is a read-only wrapper** around Jena's graph in memory, made after the links and the mark have been added.
5. **An entry weighs its triples plus 5**, and a literal counts once more for every 400 characters. (After the [review](#code-review), so does every other term, and each prefix counts as a triple.) A triple takes about 400 bytes in memory and an entry without triples more than 1 kB with its key, so 500,000 triples are roughly 200 to 350 MB. Without the extra weight, a million unknown resources or a few large geometries would pass the bound unnoticed.

### Versions and entity tags

6. **`VersionPort` gives the core the version** under which a description is valid now, and its lifetime if it has one. The implementation in `spiegel-bootstrap` combines the data version, the configuration version and the version of SPieGeL. The core treats the result as opaque.
7. **The data version is read by a scheduled task per domain**, on the same HTTP client code as the descriptions but past the queue. The first reading happens before the web server accepts requests, for all domains at the same time and for at most the time-out of the data source, so that a restarted node knows its tags at once (AC-1.6). After that, SPieGeL starts anyway (AC-2.10).
8. **Spring answers the `304`.** For a `ResponseEntity` with an `ETag` it compares `If-None-Match` and keeps the other headers. Two things are added: the controller itself treats `*` as a match, which Spring does not, and it compares early.
9. **Early means: if the tag of the first acceptable format matches, the answer is `304` without asking for the description.** That is also right for RDF/XML, which may turn out to be impossible: a client can only have the tag of a format that SPieGeL has once written. In every other case the description is needed first, and Spring compares afterwards (AC-1.8).
10. **The configuration version is a hash over a text that the code composes in a fixed order**: base, endpoints, templates, queries, ceiling and the URL of the data source. Not over `toString()` of the configuration: Java's immutable maps change their order with every start, so each node would have other tags. Settings that do not change a description, such as limits, are left out.

### Limits

11. **The ceiling is checked while reading.** The answer of the data source is parsed as a stream into one graph that all queries of the description share. At one distinct triple above the ceiling, the reading stops, the connections close and the other queries are cancelled. The description then has exactly as many triples as the ceiling, and `ResourceRepository` says that it is incomplete.
12. **SPieGeL's time-out closes the stream.** That ends a parser that waits for data. It covers sending, waiting and reading, as in feature 001. A query is sent once more when the connection closes before any answer: it goes as a `POST`, which Java does not repeat by itself.
13. **A description waits for a place, not a query.** It takes one place in the data source's pool, or waits for it in the queue. Once it has one, it takes as many further places as are free for its other queries, and never waits again. A profile with more queries than places thus always finishes (AC-4.6), and a description never fails halfway for lack of a place. The queue therefore counts descriptions.
14. **The pool is a fair `Semaphore` with a count of who waits.** Spring's `@ConcurrencyLimit` either blocks without end or refuses at once; it has no queue with a length and a longest wait.
15. **Requests run on virtual threads** (`spring.threads.virtual.enabled`), as they do since feature 001. With Tomcat's 200 threads, 200 requests for one slow data source would hold up all others, which AC-4.4 forbids. Tomcat's `max-connections` then takes over as the bound on requests in progress; step 8 sets it, next to choice 20.
16. **Rate limits are checked by a Spring `HandlerInterceptor`**, which runs once the endpoint is known and only for SPieGeL's own controllers. It asks `RateLimitPort`. The adapter in `spiegel-bootstrap` keeps one number per client, domain and kind (a token bucket), in a bounded Caffeine cache that forgets clients after minutes. If it fails, the request goes through and the failure is logged.
17. **The client's address comes from Tomcat**, which already handles the headers of a trusted proxy. An IPv6 address is cut to its `/64`; no name is ever looked up. When `X-Forwarded-For` is present and Tomcat did not handle it, the proxy is not configured, and the warning of AC-5.10 follows.

### Settings

18. **The names** are below. What stands under `defaults` can also stand under a tenant, value by value. SPieGeL's own defaults are the ones shown.

```yaml
spiegel:
  nodes: 1                    # the limits per client are divided by it
  cache-size: 500000          # triples, per node
  defaults:
    max-triples: 10000        # the ceiling
    max-age: 5m               # for clients and caches outside SPieGeL
    cache-lifetime: 10m       # only without a data version
    data-version:
      interval: 60s           # and a query; without one there is no data version
    rate-limits:
      document: { per-minute: 600, burst: 100 }
      redirect: { per-minute: 1200, burst: 200 }
  data-sources:
    store:
      pool: { size: 10, queue: 50, max-wait: 2s }
```

### Large responses

Added in step 8, because the [measurements](#measured-performance) showed that the limits so far left two gaps.

19. **Large descriptions are written as JSON-LD in turn**: on half of the processors at most, for a description of more than 1,000 triples. A request waits at most 2 seconds for its turn, and then gets `503`. Other formats and smaller descriptions never wait.
20. **The large responses that are being sent together take an eighth of the memory at most.** What does not fit gets `503`. A response of less than 32 kB does not count, and one large response is always allowed. Without this, a client that reads slowly keeps its whole response in memory, and 200 of them brought down a node of 1 GB. Tomcat's `max-connections` alone cannot prevent that: it would have to be so low that one slow client could take all connections. It is 2,000.

Neither is a setting, because both follow from the machine. *[Feature 003](../003-json-ld-with-a-context/plan.md) has removed choice 19: SPieGeL now writes JSON-LD itself, as fast as the other formats.*

## Steps

The bounds come before the cache: they are what protects the service, and the cache then builds on descriptions that are bounded.

### 1. Configuration

The new settings, their defaults and `spiegel.defaults`, their validation, and the mapping to the modules that use them.

**Proves:** AC-6.1 to AC-6.3.

As built:

- `max-age` goes to the web adapter and `pool` to the SPARQL adapter. The other settings stay in `spiegel-bootstrap`, as `TenantSettings`, until the step that uses them.
- Spring reads a number without a unit as milliseconds. `max-age: 300` or `interval: 60` would thus do something very different from what was meant, so a `max-age` with a part of a second, and an interval or lifetime of less than 1 second, are refused.
- A data version query under `defaults` holds for every domain that has a default data source, and a domain cannot switch it off. It only belongs there if every loading chain meets the obligations of ADR 0033.

### 2. The ceiling

- `spiegel-model`: a `Description` holds the graph and whether it is complete, and replaces the bare `Graph` in both ports. The core adds the mark next to the links.
- `spiegel-adapter-out-sparqlendpoint`: sending a query becomes a class of its own, for the data version as well. It takes the place of Jena's `QueryExecutionHTTP`, so that answers can be read as a stream.
- `spiegel-adapter-in-rest`: the `Link` header.

**Proves:** AC-3.1 to AC-3.5, AC-3.7.

As built:

- The ceiling goes to the SPARQL adapter with the queries of each endpoint, and is no longer in `TenantSettings`.
- `BoundedGraph` counts the triples and stops the parser. Once it is full, the remaining queries are not sent.
- SPieGeL sends every query as a form (`POST`), and asks for Turtle, N-Triples or RDF/XML. Turtle comes first, because it keeps the prefixes of the query. It no longer accepts JSON-LD from a data source, because a context could make it fetch any URL (NFR-SEC-06).
- The log entry of an incomplete description has the fields `spiegel.endpoint` and `spiegel.ceiling_reached`.

### 3. Bounded queries

The pool per data source, queries of one description at the same time, cancelling, and `503`.

**Proves:** AC-4.1 to AC-4.3, AC-4.5 to AC-4.7.

As built:

- A description takes its further places when it starts. Places that come free later go to who waits.
- `Retry-After` is the longest wait of the data source, rounded up to whole seconds.
- When a query fails or the ceiling is reached, the client gets its answer at once. The other queries are being cancelled then, and their places come free a moment later.

### 4. The cache, with a fixed lifetime

`CachePort` and its adapter, one fetch for several requests, "nothing found", and the cache in the log entry.

**Proves:** AC-2.1, AC-2.5 to AC-2.7, AC-2.9, AC-2.11, AC-2.12.

As built:

- `VersionPort` is there already, because the core needs the lifetime. It gives one version for as long as SPieGeL runs; step 5 gave it its real content. Until then, a tenant with a data version query used the fixed lifetime as well.
- Only an unauthenticated caller uses the cache, which is stricter than choice 3.
- The URIs in the key also count in the weight of an entry, once per 400 characters. A client chooses their length, and 100,000 unknown resources with URLs of 8 kB would otherwise take more than 1 GB.
- An entry that weighs more than the whole cache is not kept. With a `cache-size` below the ceiling, the largest descriptions are thus fetched every time.
- The log entry has the field `spiegel.cache_hit`, also for a `404`. It is `false` for a request that waited for the fetch of another, and absent when the data source failed.

### 5. The data version

`VersionPort`, the scheduled reading, and the configuration version.

**Proves:** AC-2.2, AC-2.4, AC-2.8, AC-2.10, AC-4.8, AC-6.4, AC-6.5.

As built:

- An interval is the time between the starts of two readings. A reading that takes longer than that is not joined by a second one.
- Spring Boot's own scheduler runs the readings, each on a virtual thread, so a data source that does not answer holds up no other tenant.
- The answer may be 64 kB at most, in the JSON or XML format for SPARQL results.
- The configuration version also covers the query for the data version and where it is read: another query can give the same text for other data. It covers redirects too, because it stands for the configuration as a whole. The data source counts by its URL, not by its name.
- The build now records its version and time. `/admin/info` does not show them.
- A tenant with a data version whose `default-data-source` is not configured is refused at the start, even if no endpoint uses that data source.
- Descriptions of an old version stay in memory until others need the room. They are never found again.

### 6. Entity tags

`ETag`, `Cache-Control` for `200`, `303`, `304` and `404`, the early comparison, and the exposed headers. For a `404`, the error handler finds the domain of the request itself; without a domain, the shared `max-age` applies.

**Proves:** AC-1.1 to AC-1.10, AC-2.3, AC-3.6, AC-4.4.

As built:

- The core tells which version of a description is current without asking a data source (`findKnownDescription`), and the web adapter makes the tag. For a domain on the fixed lifetime there is only a current version while the description is stored.
- A `304` that needs no description does not look whether the resource still exists. A client only has the tag if it did exist in this version.
- For `*` the description is needed, because only then is it certain that the resource exists.
- The tag has 96 bits of a hash, which also covers the profile.
- A `304` for a description that is no longer stored has no `Link` at all, because SPieGeL does not know then whether it is complete. A cache replaces the headers of its copy by those of a `304`, so with the other links alone it would lose the mark.
- The log entry of a `304` without a stored description has no `spiegel.cache_hit`: neither the cache nor a data source gave the answer.

### 7. Limits per client

**Proves:** AC-5.1 to AC-5.11.

As built:

- What is kept per client is the moment when it has its whole burst back. Then it is as good as new, and is forgotten: with the default limits within 10 seconds, and always after 10 minutes without a request.
- At most 100,000 counters are kept, about 25 MB. Beyond that, the clients that are seen least are forgotten, and start again with a whole burst.
- The burst is divided by the number of nodes as well, and both are rounded down, with at least one left. A `document` limit of 600 with a burst of 100 on 3 nodes is 200 with a burst of 33 on each.
- A refused request does not count, so a client that keeps trying does not wait longer.
- A request with a method that is not allowed counts, because its URL is that of an endpoint. A URL that only looks like one, such as one with a semicolon, gets its `404` first and does not count.
- The warning about the proxy looks at every request, not only at those for an endpoint. Without the forwarded host name, a request through an unknown proxy often matches no domain. It comes once per start, and a client that sends the header itself can cause it too.
- A port behind the address is ignored, because some proxies report it. What a proxy reports that is no address counts as one client together, so that it cannot fill the memory.

### 8. Closing

- **Measure**, with the result in this plan: the performance requirements at 16 requests per second, and a heap of 1 GB with a full cache, full queues and slow clients that hold large responses. This settles `max-connections`, and whether the default ceiling is low enough for JSON-LD.
- Run the tests on Java 21 as well, the version that SPieGeL is built for: virtual threads and `synchronized` behave differently there.
- The test dataset gets a data version and a resource above a lowered ceiling. By hand: every story against Fuseki.
- Documentation: a page for the term `IncompleteDescription`, the README, the API contract, the glossary and the module structure.
- Tick the criteria, and run a code review in a fresh session.

**Proves:** the non-functional requirements.

As built:

- The default ceiling stays at 10,000 triples. JSON-LD is only slow for a property with thousands of values, and choice 19 bounds what that costs others. A lower ceiling would leave out data in every format.
- A client that goes away before it has its response no longer gives a warning in the log.
- The tests also pass on Java 21.

## Measured performance

Measured on 2026-12-28 with the executable jar on Java 21, limited to 2 processors and a heap of 1 GB, on a laptop (Apple M5 Pro). The data source was a stub on the same machine, and the clients ran there too. Each row is 1,040 requests, 16 per second, after a warm-up. *Added* is the time of the whole request minus the time that the stub spent on it.

| Request | Median | 95th percentile | Required |
|---|---|---|---|
| Not stored, 100 triples, added: Turtle | 4.4 ms | 5.7 ms | 50 ms |
| RDF/XML | 4.0 ms | 5.1 ms | |
| JSON-LD | 4.3 ms | 4.9 ms | |
| Stored, 1,000 triples: Turtle | 3.3 ms | 4.0 ms | 50 ms |
| N-Triples | 2.5 ms | 3.0 ms | |
| RDF/XML | 6.5 ms | 8.0 ms | |
| JSON-LD | 8.7 ms | 10.0 ms | |
| RDF/JSON | 4.5 ms | 5.4 ms | |
| `304` | 1.8 ms | 2.2 ms | 20 ms |
| `303` | 1.6 ms | 2.0 ms | 20 ms |

All requirements are met. These rows were measured before choices 19 and 20. Afterwards, the two that these could affect were measured again, with 4.8 ms for Turtle and 11.7 ms for JSON-LD at the 95th percentile of stored descriptions. The numbers say nothing about a real store or a network.

### One client that asks for much

One client asked for the same stored description of 10,000 triples as JSON-LD, 100 times at once and then 8 times per second, which its limit allows. Others meanwhile asked for small descriptions.

| Description | Others, 95th percentile, before choice 19 | After |
|---|---|---|
| 20 properties | 4.8 s | 2 ms |
| One property with 10,000 values | 175 s | 2 ms |

Writing the first takes 145 ms, and the second 1.3 s; as Turtle, 13 and 16 ms.

### Memory, with a heap of 1 GB

| Situation | Live heap |
|---|---|
| After the start | 21 MB |
| Full cache: 100 triples each | 169 MB |
| Full cache: 10 triples each | 198 MB |
| Full cache: literals of almost 400 characters, the largest that count as one triple | 352 MB |
| The last, with 200 slow clients for responses of 4 MB, before choice 20 | out of memory |
| The same, after choice 20 | 490 MB |
| With 1,900 slow clients for responses of 1.3 MB | 556 MB |
| With a full cache, 1,000 slow clients, a full queue for a data source that does not answer, and 40 clients that keep asking for new descriptions of 4 MB | up to 957 MB |

The last was run three times. SPieGeL survived, and answered a small stored description in 10 ms, but nothing was left to spare. A deployment with more than a few busy data sources, or a larger cache, needs a larger heap.

## What was tried

| Question | Result |
|---|---|
| Does Spring answer a matching `If-None-Match`? | Yes, also for several tags, for a tag without `W/` and for `HEAD`. `ETag`, `Cache-Control`, `Vary`, `Content-Location` and `Link` stay. A value that cannot be parsed is ignored. **`*` gives `200`** |
| Does an exception from an interceptor become a problem description? | Yes, through the existing `@RestControllerAdvice` |
| Are other requests served while 400 wait? | On virtual threads, in 6 ms |
| Can SPieGeL tell whether Tomcat trusted the proxy? | Yes, by a request attribute. `X-Forwarded-For` alone does not tell: what the client itself sent stays in it |
| Does the parser stop at the ceiling? | Yes, for N-Triples, Turtle and RDF/XML. The store sees the connection close after about 800 kB, whatever the ceiling |
| Does closing the stream end a parser that waits? | Yes, at once |
| Can several requests write the same graph? | Yes: 200 times on 16 threads, without an error |
| What does a graph cost in memory? | About 400 bytes per triple, and 5 kB for a graph of 10 triples |
| Can Caffeine also merge simultaneous fetches? | Yes, but it logs every failed one with a stack trace. Hence choice 1 |

## Code review

A review in a fresh session on 2026-12-28 reported three findings. All three were right, and are solved with a test:

- SPieGeL asked data sources for N-Triples first, which has no prefixes. Descriptions in Turtle and RDF/XML had lost those that they had in feature 001. The stub store always answered in N-Triples, so no test showed it. It now answers in the format that is asked for.
- A `304` for a description that was no longer stored had the links of a complete one, so that a cache could lose the mark of an incomplete description.
- The cache counted the length of literals, but not that of IRIs and datatypes.

With the prefixes back, stored descriptions of 1,000 triples were measured again: 4.8 ms in Turtle, 8.6 ms in RDF/XML and 10.3 ms in JSON-LD at the 95th percentile.

## Known limits

- **The ceiling counts triples, not bytes.** A single literal without end is stopped by the time-out only. Very large geometries weigh in the cache, but not towards the ceiling.
- **JSON-LD is slow for a property with thousands of values** ([feature 001](../001-dereference-resource-as-rdf/plan.md#known-limits)): 1.3 s for 10,000 values. The library compares each value with all earlier ones, which is never needed for a graph. Others no longer notice (choice 19), but whoever asks for such descriptions as JSON-LD can get a `503` while someone else does the same. *Solved in [feature 003](../003-json-ld-with-a-context/plan.md#measured-performance), and with it that `503`.*
- **A client that reads slowly without end** can keep others from getting large responses, though not small ones. The reverse proxy has to take the response over at once, or drop such a client (ADR 0022, decision 4).
- **Cancelling closes the connection.** Whether the store then stops the query is up to the store.
- **The loading chains have not been checked.** Each has to write its version last (ADR 0033, decision 6). A domain for which that is not certain leaves the query out.

## Not in this plan

What the specification lists as a non-goal. The modules `spiegel-adapter-out-virtuoso` and `spiegel-adapter-out-elastic` change only where the ports require it.
