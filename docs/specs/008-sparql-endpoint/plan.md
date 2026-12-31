# Implementation plan: Feature 008

**Status:** Carried out
**Date:** 2026-12-29
**Specification:** [Query a domain with SPARQL](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `008-sparql-endpoint`, and one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

- **The stub store runs callers' queries with Jena**, as it does for descriptions. It also learns to break off halfway, to answer `206` and `400`, and to send more than was asked.
- **The queries of the trial become test data**: the 21 with a `SERVICE` and the 16 without. Whoever finds another way to write one adds it there.
- **Random results** go through every format in the build, with fixed seeds, and are read back with Jena.

## Design choices

Choices 2 to 5, 8, 10, 11, 14 and 15 rest on trials that were run on 2026-12-29. [What they showed](#what-was-tried) is below, and in the [specification](spec.md#what-was-tried). What outlives this plan is in the ADRs, as amended.

### The check

1. **The SPARQL adapter checks the query, and hands out what can be run.** The port has one method: it takes a query and gives a prepared query, with its form and a way to run it. There is no method that runs a text, so nothing gets past the check. The web adapter needs the form first, to choose a format before the data source is asked.
2. **The check has three parts:** the length, the parser, and the tokens. The parser is Jena's for SPARQL 1.1 with the prefixes of the domain set. The tokens come from the tokenizer of that same parser; one of the kind `SERVICE` is enough to refuse. The tokenizer is an internal class of Jena, so a new version can move it. The test data then shows whether the check still works.
3. **A query that does not parse is tried as an update**, only to say in the error that updates are not allowed. Jena reads an empty text as an update without operations, so it counts as one only if it has an operation.
4. **Missing declarations are put right before `SELECT`, `ASK`, `CONSTRUCT` or `DESCRIBE`,** on the same line. That is always after a `BASE`. Which prefixes are missing also follows from the tokens. A query that misses none is sent on as it came.
5. **The error has the line and the column from the parser, but not its message,** because that quotes the query. Jena gives line 0 or -1 when it knows no place, and the error then has none.

### The answer

6. **The core gets a type for a result**: rows, a truth value or a graph, with whether it is complete. It uses Jena's nodes and graphs, which the core has already ([ADR 0010](../../adr/0010-jena-graph-types-in-the-core.md)), and nothing of SPARQL.
7. **The use case is thin.** It passes the caller and the query to the port. It is there because the caller will matter once there are access levels.
8. **The data source is asked for SPARQL JSON, or for Turtle or another RDF format as for descriptions.** Jena reads the rows one by one, and reports every answer that breaks off as an error. SPieGeL stops at the first result above the limit, or when 20 MB has come in, and closes the connection.
9. **A graph has the prefixes that its query uses,** not those that the data source sends, because these differ per product.
10. **SPieGeL writes SPARQL JSON and XML itself**, with Jackson and Java's own XML writer. Jena's writers have no place for `link`, and Jena writes control characters in XML that no parser accepts. If a text cannot be in XML, the client gets the next format that it accepts, or else `406`, as with RDF/XML. CSV and TSV are written by Jena.
11. **For JSON-LD, all subjects that are an IRI are passed to the writer of feature 003 as what comes first.** Each then gets one object, others refer to it by its `id`, and blank nodes are nested. The writer does not change.
12. **Formats of rows get an enum of their own**, next to `Format`, because every `Format` is also a suffix of the URL of a description. Negotiation works for both.

### Places and limits

13. **A second pool of the same class** for callers' queries, per data source, with its own settings.
14. **SPieGeL does not notice at once that a client has gone.** Tomcat only reports it when it writes something, and nothing is written before the result is complete. Such a query keeps its place until it is done or the time-out ends. The bound of two per client keeps that from filling all places. **This changes AC-5.8.**
15. **The memory for results is bounded by the places.** A result of 20 MB takes about 25 MB as rows, with the default limit of 10,000. So the four places of a data source take at most about 100 MB. What is being sent counts for the bound on large responses of feature 002.
16. **The queries that a client has running are counted in the web adapter,** in memory, from after the check until the result is there. The address of the client is kept no longer than that. Requests with an invalid query do count for the limit per minute.

### Around it

17. **Errors on the path of a SPARQL endpoint are always JSON**, also those of Tomcat, and have no `Vary`. The class that decides whether an error is a page looks at the endpoint first.
18. **The answer to a preflight request names `POST` on every path.** The filter that gives it does not know the endpoints, and a path that does not take `POST` still answers `405`.
19. **The hash of a query is an HMAC-SHA256** with a secret from the configuration ([ADR 0018](../../adr/0018-personal-data-in-requests-and-caches.md)). Without a secret, each node makes one when it starts. Hashes can then only be compared within one node, until it restarts.
20. **A SPARQL endpoint does not change the configuration version.** Switching one on leaves the cache and the entity tags of descriptions as they are.
21. **The service description is made at the start** from the configuration. The highest number of results is in its `rdfs:comment`, because the standard has no term for it.

### Settings

```yaml
spiegel:
  query-log-secret: ${QUERY_LOG_SECRET}   # optional
  defaults:
    max-results: 10000                    # the default
    rate-limits:
      sparql:
        per-minute: 120                   # the defaults
        burst: 30
        concurrent: 2                     # per node
  data-sources:
    store:
      query-pool:                         # callers' queries; the defaults
        size: 4
        queue: 20
        max-wait: 2s
  tenants:
    example:
      endpoints:
        sparql:
          kind: sparql
          path: /sparql
          data-source: public-store       # optional
```

- `max-results` and `rate-limits.sparql` can also be set per tenant.
- An endpoint of this kind has no other settings. `location`, `resource`, `profiles`, `default-profile` and `large-properties` are refused, and so is a path with a variable.
- As with the other limits, the number per minute and the burst are divided by the number of nodes. `concurrent` is not.

## Steps

### 1. The check

The prepared query with its form, the errors with their place, the missing declarations, and the limits on length and depth. Nothing runs yet.

**Proves:** the rules behind AC-1.4, AC-1.5, AC-4.1, AC-4.2 and AC-5.1 to AC-5.3.

As built:

- **Brackets may be nested 200 deep.** Jena stops when its stack is full, which differs per machine and even per run: between 500 and 3,000 deep.
- **An update is recognised by its first word** after the declarations, instead of by parsing it (choice 3). That also works for an update with an error in it.
- **The place of an error is that of the first word that is wrong.** Jena gives the last one that is right.
- **An escape for a character of ASCII and the word `service` do not go together** in one query. An escape can stand for the end of a text or a comment. Jena does not look for `\U0000000A` there, but a data source might, and would then find a `SERVICE` that Jena takes for a part of a comment.

### 2. Running a query

The type for a result, the use case and the port; reading rows, a truth value and a graph up to the limits; `default-graph-uri` and `named-graph-uri`; the second pool; and a `400` of the data source apart from its other failures. For descriptions a `400` stays a `502`.

**Proves:** the rules behind AC-1.2, AC-1.3, AC-3.1 to AC-3.5, AC-4.3, AC-5.4 and AC-5.5.

As built:

- **A relative IRI in a graph stays relative.** By default, Jena would complete it with the folder in which SPieGeL runs.
- **A graph is read without checking its IRIs and values**, like a table. What the data source has is what the caller gets.
- A prefix in the configuration that SPARQL would not accept as one is left out for callers' queries, because no query can use it.

### 3. The endpoint, with `SELECT` and `ASK`

The settings with their checks, the route, the three ways to send a query, the four formats with their negotiation, the mark in the header and in the document, and the errors, with `invalid-query` as a new problem type.

**Proves:** AC-1.1 to AC-1.5, AC-2.1, AC-2.3 to AC-2.6, AC-2.8, AC-3.1 to AC-3.5, AC-4.1 to AC-4.6, AC-5.1 to AC-5.3, AC-6.1 to AC-6.5.

As built:

- **A `415` has a problem type of its own**, `unsupported-media-type`. Until now, such an error was an `invalid-request` with status `400`.
- **A body of more than about 3 MB closes the connection**, because Tomcat does not read it to its end. The client may then not see the `400`.
- **A triple as a value**, which some data sources have, is written in JSON and XML as SPARQL 1.2 does.
- An endpoint with a setting that does not belong to it is refused for this kind only. For the other kinds, configurations that work now could then stop working.

### 4. `CONSTRUCT` and `DESCRIBE`

The RDF formats of the domain without HTML, JSON-LD with its context, and the prefixes.

**Proves:** AC-2.2 and AC-2.7; and AC-1.2, AC-2.3 and AC-3.1 for graphs.

As built:

- **Descriptions and results share one class that writes graphs.** It came out of the controller for descriptions, which otherwise stays as it was.
- **The subjects in JSON-LD are sorted by their IRI**, because the order in which a data source sends triples can differ each time.

### 5. Limits per client, scripts and the log

The limit per minute, the number of queries at the same time, the preflight request, and the fields of the log entry.

**Proves:** AC-1.6, AC-5.4 to AC-5.10.

As built:

- **The queries that a client has running are counted per domain**, like the other limits. A query that is refused does not count, not even for a moment.
- **A query that is not valid has its hash in the log as well**, without a form or a number of results. A query that is too long for the protocol has none.

### 6. The service description

**Proves:** AC-7.1 to AC-7.3.

As built:

- **`application/json` is not among the result formats**, because the list of W3C has no name for it.
- **AC-1.6 is also tested in Chromium and Firefox**, in the browser profile: a script of another site sends a query in each way, and reads the answer, the `Link` header and an error.

### 7. Closing

- **Clients:** Jena, RDFLib, SPARQLWrapper and Comunica, each with a `SELECT` and a `CONSTRUCT` and their default settings; and the request that the predecessor's components send (AC-1.7). Jena is part of the build. The others need Python and Node, so they are run once by hand.
- **Real stores:** all stories on Fuseki and on Virtuoso, among them a missing prefix, a time-out halfway, a query that the store refuses, and a client that leaves.
- **Measure**, as in [feature 005](../005-html-pages/plan.md#measured-performance): what SPieGeL adds to a query with 100 results, a lookup of one resource, the check, a result at the limit in each format, and the memory with ten of them for slow clients.
- Run the tests on Java 21 as well.
- The development configuration gets an endpoint, and `compose.yaml` a time-out for Fuseki.
- **Documentation:** the API contract; a page on switching the endpoint on, with [what it asks of the data source](spec.md#what-it-asks-of-the-data-source); the README; `IncompleteResult` in the vocabulary; `invalid-query` among the problem types; the glossary, the module structure and the hexagonal design; feature 001 on the preflight request.
- Tick the criteria, and run a code review in a fresh session.

**Proves:** AC-1.7 and the non-functional requirements.

As built:

- **All four clients can read every answer**, on Fuseki 6.2.0 and on Virtuoso 7: Jena in the build, and RDFLib 7.6.0, SPARQLWrapper 2.0.0 and Comunica by hand. RDFLib and SPARQLWrapper also in each way to send a query, and SPARQLWrapper in each format that it knows.
- **A table that Virtuoso cut off is marked as incomplete.** With `ResultSetMaxRows` at 10,000, a common value and also the default of SPieGeL, Virtuoso sent 10,000 of 200,000 rows with status `200`, and SPieGeL called that complete. Virtuoso does say so, in the header `X-SPARQL-MaxRows`, and SPieGeL now reads it.
- **No store sent a part of a graph as if it were whole.** When its time is up, Fuseki answers a `CONSTRUCT` with `503`, and Virtuoso with `206`. Both become a `502`.
- **All tests pass on Java 21 and on Java 27**, and those in Chromium and Firefox on Java 27.
- **A relative IRI does not show where the data source is.** Fuseki makes it `http://server/unset-base/…`, and Virtuoso leaves it as it is.

### 8. After the code review

A review in a fresh session on 2026-12-31 reported six findings. All six were reproduced, and are solved with a test:

- **A relative prefix showed the folder in which SPieGeL runs.** `PREFIX : <#>` came back in a graph as `file:///…`, because Jena takes that folder as the base of a query without one. The check now has a base of its own, and a prefix that is relative to it is left out of the result.
- **Jena wrote queries in the log**, when an IRI in them is unusual, such as one with a wrong port. It does so under the name `SPARQL`, outside its packages. Everything that Jena logs is now off.
- **An `&` that is not encoded brought a part of a query into the log**, as the name of a parameter. Names that SPieGeL does not know are now `*`, on every path ([ADR 0018](../../adr/0018-personal-data-in-requests-and-caches.md)).
- **`application/sparql-results+json;q=0, */*` still gave that format**, by its other name `application/json`. Another name now only counts when the client writes it, and never for a type that the client excludes.
- **A form above the 2 MB that Tomcat reads** gave `invalid-request`, and now `invalid-query`, as a query that is too long should.
- **A column that a data source names twice**, for `SELECT ?x ?x`, gave a `500` in CSV and TSV. It is now read once.

## Measured performance

Measured on 2026-12-31 with the executable jar on Java 27, with a heap of 512 MB, on a laptop (Apple M5 Pro) that was also used for other things, with Fuseki 6.2.0 in Docker and 500,009 triples. The first six rows are 500 requests each after a warm-up, or 300 and 80 for the check; the others 20.

| Request | Median | 95th percentile | Required |
|---|---|---|---|
| 100 results, from Fuseki itself | 1.9 ms | 2.4 ms | |
| The same through SPieGeL | 3.1 ms | 4.1 ms | 50 ms more |
| Lookup of one resource, from Fuseki itself | 1.4 ms | 1.8 ms | |
| The same through SPieGeL | 2.2 ms | 3.1 ms | 300 ms |
| Only the check, of 10,000 characters | 2.6 ms | 3.5 ms | 20 ms |
| Only the check, of 99,000 characters | 20 ms | 22 ms | |
| 10,000 rows in JSON, XML, CSV or TSV | 104 to 116 ms | 111 to 129 ms | |
| 10,000 triples in any RDF format | 191 to 208 ms | 240 to 272 ms | |

- **Descriptions while eight clients keep all places for queries taken:** 4.4 ms at the median, and 3.5 ms without them.
- **Ten results of about 9 MB for clients that do not read:** six were sent and four got `503`. Together they took 62 MB of memory, which was free again when the clients left.

## What was tried

On 2026-12-29, with throwaway programs on a laptop (Apple M5 Pro), with Java 21, Jena 6.2.0 and the Tomcat of Spring Boot 4.1.3. The trials with real stores are in the [specification](spec.md#what-was-tried).

| Question | What it showed |
|---|---|
| Does Jena read rows without taking in the whole answer? | Yes. From an answer without an end, it had read less than 1 MB after 10,000 rows |
| Does it notice an answer that breaks off? | Yes, in all four places that were tried, and also with the text that Fuseki adds when its time is up. An empty answer and HTML are errors too |
| Does the tokenizer give the right place in the text? | Yes, also after a tab, `\r`, `\r\n`, an escape such as `\u00e9`, and a character outside the basic plane |
| Can Jena tell an update from a query with an error? | Yes, but an empty text and one with only prefixes also pass as an update |
| Is what Jena writes as SPARQL XML always XML? | **No.** It writes the character U+0001 as `&#x0001;`, which XML 1.0 does not allow |
| Does Tomcat say that a client has gone while a request waits? | **No**, neither for `GET` nor for `POST`, and neither with a listener on the request nor with one on its body. It took until the time-out of the test, 6 s |
| How long does it take to parse a query of 10,000 characters? | 1.2 ms; 20 ms is allowed for the whole check |

The memory that a result takes, once read:

| Result | As sent | In memory |
|---|---|---|
| 10,000 rows of 3 short texts | 2.8 MB | 7 MB |
| 10,000 rows of 3 texts of 600 characters | 19.6 MB | 23 MB |
| 250,000 rows of one very short text | 15.6 MB | 58 MB |
| 10,000 triples with short texts | 0.8 MB | 3 MB |
| 10,000 triples with texts of 1,900 characters | 19.4 MB | 21 MB |

## Known limits

- **A client that leaves keeps its place** until its query is done or the time-out ends (choice 14).
- **A high `max-results` costs memory.** Many small rows take almost four times what the data source sends, so 20 MB can become 75 MB per place.
- **A long query does not fit in a URL.** Tomcat refuses a request with more than 8 kB of URL and headers. Longer queries need `POST`, which most clients then use by themselves.
- **The number of queries at the same time holds per node,** so a client can have twice as many running with two nodes.
- **Clients behind one address share their limits,** as for descriptions. For an office or a notebook service, two queries at the same time can be few. The domain can raise the number.
- **Which results are left out is not defined** without an `ORDER BY`, and can differ between two requests.
- **A data source with a limit of its own can leave out results without anybody knowing**, except Virtuoso with a table. Other stores have not been tried.
- **A data source does not always say whose fault it is.** Virtuoso answers `500` to a function that it does not know, and to a `CONSTRUCT` above its own limit. A client then gets `502`, and not a `400`.
- **A time-out of the data source below that of SPieGeL** gives `502` instead of `504`.

## Not in this plan

What the specification lists as a non-goal.
