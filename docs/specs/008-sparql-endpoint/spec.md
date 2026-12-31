# Feature 008: Query a domain with SPARQL

**Status:** Approved on 2026-12-29, with the proposed answers to the six [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-29
**Branch:** `008-sparql-endpoint`

---

## Problem Statement

SPieGeL answers one question: what is known about this resource? Whoever wants to know which resources there are, or wants to count, filter or combine them, has nowhere to ask. The data source could answer, but it is not public, and it should not be: it does not tell a costly question from a cheap one, and its answers and errors differ per product.

This feature gives a domain a public SPARQL endpoint. It is the second half of the core of SPieGeL, next to the descriptions: with both, a program can get at all public data over HTTP.

Most decisions exist already: [ADR 0011](../../adr/0011-query-policy.md) on what a caller may ask, [ADR 0016](../../adr/0016-problem-details-for-errors.md) on errors, [ADR 0031](../../adr/0031-configure-endpoints-by-kind.md) on endpoints, and the [request flow](../../analysis/05-architecture/request-flow.md#sparql). This specification says what the service must do, and [where it departs from them](#changes-to-earlier-decisions).

## Goals

- Any SPARQL client can query a domain, with the standard protocol, formats and nothing else to learn.
- A domain gives the same formats, limits and errors whatever its data source is.
- An answer is whole, or says that it is not.
- No query of a caller can change data, reach another host through SPieGeL's data source, or keep others from getting their descriptions.

## Non-Goals

- **Anything in HTML**: an editor, results as a table, example queries (FR-SPARQL-03, FR-SPARQL-04). Work on HTML is on hold.
- **Updates**, now or later (NFR-SEC-01).
- **Access levels and logging in** (FR-AC-03): every caller is anonymous and sees what the account of the data source may read.
- **Queries over several data sources**, or federation through `SERVICE` ([ADR 0006](../../adr/0006-resources-and-event-streams.md), [ADR 0025](../../adr/0025-federated-query-in-the-portal.md)).
- **A cache of results.** Descriptions have one, because they are asked for again. Whether that holds for queries is not known.
- **Statistics about the data**, such as classes and named graphs with their sizes (FR-META-01, the rest of FR-META-03).
- **SPARQL 1.2.** ADR 0011 allows SPARQL 1.1, which every data source supports.

## Users and Context

**Primary users:** developers and data analysts who query from a script, a notebook, a spreadsheet or a web application.

**Secondary users:** the Linked Data team, who switch the endpoint on; operators, who keep the service up while strangers send it queries.

**Terms:**

- a *caller's query* is one that arrives in a request. The queries in the configuration are not callers' queries, and nothing changes for them;
- a *result* is a row of a `SELECT`, or a triple of a `CONSTRUCT` or `DESCRIBE`;
- the *result limit* is the highest number of results in one response.

## What was tried

On 2026-12-29, with Jena 6.2.0, Virtuoso 7.20 and Fuseki 6.2.0, and 500,000 triples.

| Question | What it showed |
|---|---|
| Does the check of ADR 0011 find every `SERVICE`? | **No.** Walking the algebra misses it in `ORDER BY` and inside an aggregate such as `SUM`. A search for the keyword among the *tokens* of the parsed query found it in all 21 queries that have one, and in none of the 16 that do not, such as one with the word in a comment |
| Does a `SERVICE` leave the store? | From Fuseki yes, as shipped. Virtuoso refuses it as shipped |
| Do queries work without declaring a prefix? | Virtuoso knows common ones such as `skos:`. Fuseki refuses the query. So a query that SPieGeL accepts because it knows the prefix still fails if it is sent on unchanged, as ADR 0011 has it |
| Can SPieGeL put the missing declarations before the query? | Not before a `BASE`: Virtuoso then refuses the query. After it, both accept them |
| What happens if the time is up halfway? | **Fuseki sends status `200` and ends with a broken document.** Virtuoso, asked for a time-out, sends the part that it has, with `206` |
| Does the store stop when SPieGeL closes the connection? | Virtuoso does. **Fuseki keeps computing**, unless it has a time-out of its own |
| How large is a result? | 10,000 rows of three IRIs or labels are 2.7 MB in JSON and 1.0 MB in CSV. SPieGeL reads them in 0.2 s and writes them in less than 0.1 s |
| Can a query break the parser? | A query of a few thousand nested brackets is refused, and one of 30,000 `UNION`s makes the check run out of stack |

## An example

```http
POST /sparql HTTP/1.1
Host: data.example.org
Content-Type: application/x-www-form-urlencoded
Accept: text/csv

query=SELECT+%3Fconcept+%3Flabel+%7B+%3Fconcept+skos%3AprefLabel+%3Flabel+%7D
```

```http
HTTP/1.1 200 OK
Content-Type: text/csv;charset=UTF-8
Vary: Accept
Access-Control-Allow-Origin: *
Link: <https://w3id.org/spiegel/ns#IncompleteResult>; rel="type"

concept,label
https://data.example.org/id/concept/1,Stookinstallatie
…
```

The `Link` header says that there were more results than the limit. The prefix `skos:` is not declared in the query, but the domain has it in its configuration.

A query that is not allowed:

```json
{
  "type": "https://w3id.org/spiegel/problem/invalid-query",
  "title": "The query is not valid",
  "status": 400,
  "detail": "SERVICE is not allowed",
  "line": 1,
  "column": 12,
  "instance": "urn:uuid:…"
}
```

## User Stories

### Story 1: Ask a question

**As a** developer or data analyst
**I want to** send a query with the client that I already have
**So that** I get an answer without downloading the data

**Acceptance Criteria:**

- [x] **AC-1.1** Given a query When it is sent as `GET` with `query`, as a form with `POST`, or as the body of a `POST` with the type `application/sparql-query` Then the answer is the same
- [x] **AC-1.2** Given a `SELECT`, `ASK`, `CONSTRUCT` or `DESCRIBE` When it is run Then the answer holds the results that the data source gives for that query: the rows in their order, with duplicates, and each value with its language or datatype as far as the format can express it
- [x] **AC-1.3** Given `default-graph-uri` or `named-graph-uri`, in the URL or the form When a query is run Then the data source gets them, as the protocol says
- [x] **AC-1.4** Given a prefix in the configuration of the domain When a query uses it without declaring it Then the query runs on any data source. A declaration in the query wins from that of the configuration
- [x] **AC-1.5** Given a query that declares every prefix that it uses When it is sent on Then the data source gets it unchanged
- [x] **AC-1.6** Given a script on a web page of another site When it sends a query in each of the ways of AC-1.1 Then the browser lets it, also with a preflight request, and lets it read the answer, the errors and the `Link` header
- [x] **AC-1.7** Given the clients of Jena, RDFLib, SPARQLWrapper and Comunica When each sends a `SELECT` and a `CONSTRUCT` with its default settings Then it can read the answer

### Story 2: Get the answer in my format

**As a** developer or data analyst
**I want to** choose the format
**So that** I can open the answer in what I work with

**Acceptance Criteria:**

- [x] **AC-2.1** Given a `SELECT` When `Accept` asks for SPARQL JSON, SPARQL XML, CSV or TSV Then the answer has that format. Given an `ASK` Then the choice is JSON or XML, because the standard has no CSV for it
- [x] **AC-2.2** Given a `CONSTRUCT` or `DESCRIBE` When `Accept` asks for an RDF format that the domain has for descriptions Then the answer has that format
- [x] **AC-2.3** Given no `Accept`, or `*/*` When a query is run Then the answer is SPARQL JSON, or Turtle for a graph. That also holds for a browser, because this endpoint has no HTML
- [x] **AC-2.4** Given `Accept: application/json` When a `SELECT` or `ASK` is run Then the answer is SPARQL JSON
- [x] **AC-2.5** Given `_format`, such as `csv`, `tsv`, `json`, `xml` or `ttl` When a query is run Then it wins from `Accept`, so that a link can lead to a file. A format that does not fit the query gives `406`
- [x] **AC-2.6** Given only formats that do not fit the query, such as `text/csv` for a `CONSTRUCT` When it is sent Then the response is `406` with problem type `not-acceptable`, and the data source gets no query
- [x] **AC-2.7** Given a domain with a JSON-LD context When a `CONSTRUCT` is requested as JSON-LD or JSON Then it has the short names of that context, with one object in `@graph` per subject that is an IRI, and no triple is lost
- [x] **AC-2.8** Given a result with characters that XML does not have, such as most control characters When it is requested as SPARQL XML Then the client gets the next format that it accepts, or else `406`, as for a description that RDF/XML cannot express. *Added with the [plan](plan.md#design-choices), choice 10*

### Story 3: Trust the answer

**As a** data analyst
**I want to** know whether an answer is whole
**So that** I do not draw conclusions from half of it

**Acceptance Criteria:**

- [x] **AC-3.1** Given a query with more results than the limit When it is run Then the response is `200` with as many results as the limit, and the header `Link: <https://w3id.org/spiegel/ns#IncompleteResult>; rel="type"`. SPARQL JSON and XML also name that term in the `link` of their `head`
- [x] **AC-3.2** Given a query with exactly as many results as the limit, or fewer When it is run Then the response does not have that mark
- [x] **AC-3.3** Given a result that is larger than the highest number of bytes before it reaches the result limit When it is run Then it is cut off after the last whole result, and marked
- [x] **AC-3.4** Given a data source that fails, stops or runs out of time after it has sent a part When this happens Then the response is `502` or `504`, and never a part with status `200`
- [x] **AC-3.5** Given a data source that itself says that its answer is a part, with status `206` When it answers Then the response is `502`

### Story 4: Understand what is wrong

**As a** developer
**I want to** read what is wrong with my query, and where
**So that** I can correct it

**Acceptance Criteria:**

- [x] **AC-4.1** Given a query with a syntax error or an unknown prefix When it is sent Then the response is `400` with problem type `invalid-query`, with `line` and `column` where these are known, and the data source gets nothing
- [x] **AC-4.2** Given an update, in `query`, in `update` or as `application/sparql-update` When it is sent Then the response is `400` with a `detail` that says that only queries are allowed
- [x] **AC-4.3** Given a query that is valid, but that the data source refuses with `400` When it is sent Then the response is `400` with problem type `invalid-query` and a `detail` that says that the data source cannot run it. Any other failure of the data source gives `502`
- [x] **AC-4.4** Given a query that takes longer than the time-out of the data source When the time is up Then the response is `504` with problem type `source-timeout`
- [x] **AC-4.5** Given any error on this endpoint When it is answered Then it is `application/problem+json`, also for a browser. It holds no text of the query, and no message of the data source
- [x] **AC-4.6** Given `query` more than once, or a `POST` of another type When it is sent Then the response is `400` or `415`. Given `PUT` or `DELETE` Then it is `405` with `Allow: GET, HEAD, POST`

### Story 5: Keep strangers from doing harm

**As an** operator
**I want** queries of callers to be checked and bounded
**So that** a public endpoint does not endanger the data, the network or the rest of the service

**Acceptance Criteria:**

- [x] **AC-5.1** Given a query with `SERVICE` anywhere, also in a subquery, `EXISTS`, `ORDER BY`, `HAVING` or an aggregate, in any case or written with escapes When it is sent Then the response is `400`, and the data source gets nothing
- [x] **AC-5.2** Given the word `service` in a text, a comment, a variable or a prefixed name When the query is sent Then it is run
- [x] **AC-5.3** Given a query of more than 100,000 characters, or one that is nested too deeply to check When it is sent Then the response is `400`, the data source gets nothing, and the service keeps working
- [x] **AC-5.4** Given callers' queries in all places that they may take, and a full queue When descriptions are requested from the same data source Then these are answered as usual
- [x] **AC-5.5** Given that situation When another caller's query arrives Then the response is `503` with problem type `overloaded` and `Retry-After`
- [x] **AC-5.6** Given a client that already has the highest number of queries running When it sends another one Then the response is `429` with problem type `rate-limited` and `Retry-After`, and other clients are served
- [x] **AC-5.7** Given a client over its limit per minute for SPARQL When it sends a query Then the response is `429`. Its descriptions still work, because these have their own limit
- [x] **AC-5.8** Given a client that closes the connection When its query is still running Then the place of that query is free again at the latest when the time-out ends. *Changed with the [plan](plan.md#design-choices), choice 14: SPieGeL cannot see at once that a client has gone*
- [x] **AC-5.9** Given ten results at the limit that are sent to slow clients at the same time When this happens Then the memory in use stays within the bounds of [feature 002](../002-cache-and-limits/spec.md)
- [x] **AC-5.10** Given a query When the log is read Then its entry has a keyed hash of the query, its form, its duration and its number of results, and not its text

### Story 6: Switch the endpoint on

**As a** member of the Linked Data team
**I want to** give a domain a SPARQL endpoint with a few lines
**So that** its data can be queried, on the data source that I choose

**Acceptance Criteria:**

- [x] **AC-6.1** Given an endpoint of the kind `sparql` with a path When SPieGeL starts Then queries on that path run on the default data source of the domain, or on the one that the endpoint names
- [x] **AC-6.2** Given two such endpoints in one domain When each is queried Then each uses its own data source
- [x] **AC-6.3** Given a domain without such an endpoint, or without any endpoints When `/sparql` is requested Then the response is `404`
- [x] **AC-6.4** Given a path with a variable, a setting that does not belong to this kind, or a number that cannot be used When SPieGeL starts Then it refuses the configuration and names each violation
- [x] **AC-6.5** Given a configuration of feature 005, unchanged When SPieGeL starts Then it starts, and nothing that it answers has changed

### Story 7: Find out what the endpoint can do

**As a** client
**I want to** ask the endpoint about itself
**So that** I know its formats and limits before I send a query

**Acceptance Criteria:**

- [x] **AC-7.1** Given a `GET` without `query` When it is sent Then the response is a [SPARQL 1.1 Service Description](https://www.w3.org/TR/sparql11-service-description/), in the RDF format that `Accept` asks for, or in Turtle
- [x] **AC-7.2** Given that description When it is read Then it has the public URL of the endpoint, SPARQL 1.1 as its language, its result formats, and the prefixes of the domain as `sh:declare`
- [x] **AC-7.3** Given a data source that is down When the description is requested Then the response is `200`, because nothing in it comes from the data source

## Functional Requirements

### FR-1: The protocol

**Must:**

- implement the query operation of the [SPARQL 1.1 Protocol](https://www.w3.org/TR/sparql11-protocol/), as in AC-1.1 and AC-1.3;
- answer `HEAD` as `GET` without a body;
- choose the format before the query runs, by the form of the query;
- ignore parameters that it does not know.

**Must not:**

- pass on parameters of the store's own, such as a time-out.

### FR-2: The check

**Must:**

- parse every caller's query as strict SPARQL 1.1, once, in one place that no caller's query can pass by (ADR 0011);
- refuse what is not a query, and every `SERVICE`;
- send on the text that was checked. The only change that it may make is to add declarations of prefixes, for those that the query uses and does not declare, after a `BASE` if there is one.

**Must not:**

- check graphs or functions, or rewrite a query to restrict it. What an account may read or call is for the store to decide.

### FR-3: The answer

**Must:**

- ask the data source for one fixed format, read it with the same time-out as other queries, and stop at the limits;
- have the whole result, up to the limits, before the first byte of the response is sent. This frees the data source early, and gives every failure its own status;
- write the formats itself, so that they are the same for every data source;
- send `Vary: Accept` where the format was negotiated, and `Cache-Control: no-cache` with a `200`.

### FR-4: Places and limits

**Must:**

- give callers' queries places of their own per data source, next to those for descriptions, with their own queue;
- bound how many queries of one client run at the same time, on each node;
- have a rate limit of its own, for the kind `sparql` ([ADR 0022](../../adr/0022-edge-concerns.md)).

### Settings

The defaults are estimates, to be adjusted when there are measurements.

| Setting | Set per | Default |
|---|---|---|
| Result limit | domain, and shared for all | 10,000 results |
| Limit for `sparql`: per minute, burst | domain, and shared for all | 120, 30 |
| Queries of one client at the same time | domain, and shared for all | 2 |
| Callers' queries at the same time, in the queue, longest wait | data source | 4, 20, 2 seconds |

The highest size of a result is fixed at 20 MB, as the data source sends it. The time-out is that of the data source. Whoever wants another one for callers configures the same store twice, under two names.

The plan decides the names; an example:

```yaml
spiegel:
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      prefixes:
        skos: http://www.w3.org/2004/02/skos/core#
      endpoints:
        sparql:
          kind: sparql
          path: /sparql
          data-source: public-store      # optional
```

## What it asks of the data source

SPieGeL cannot check these, so the documentation has to say them clearly:

- **An account that can only read, and only what is public.** This, and not the check, is what protects the data (NFR-SEC-01, NFR-SEC-02). A caller can query every graph that the account can read, also one that no page of SPieGeL shows.
- **A time-out of its own**, a little above that of SPieGeL. Otherwise some stores go on with a query that nobody waits for any more.
- **No limit of its own below the result limit.** Such a store leaves out results without SPieGeL knowing. *Since step 7 of the [plan](plan.md#7-closing), SPieGeL does recognise the one of Virtuoso.*
- **`SERVICE` and functions that reach outside switched off**, where the store allows that.

## Non-Functional Requirements

### Performance

- SPieGeL adds at most 50 ms at the 95th percentile to a query with up to 100 results.
- A lookup of one resource takes at most 300 ms at the 95th percentile, on a data source that answers it in 100 ms (NFR-PERF-03).
- Checking a query of 10,000 characters takes at most 20 ms.

### Security

- Nothing that a caller sends decides which host SPieGeL contacts (NFR-SEC-06).
- The account of the data source is in no response and in no log.

### Compatibility

- The predecessor's components in the browser, which send a form to `/sparql` and ask for `application/sparql-results+json`, get an answer that they can read.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Syntax error, unknown prefix, update, `SERVICE`, query too long or too deep | `400`, `invalid-query` |
| Query twice, or a parameter that cannot be read | `400`, `invalid-request` |
| `POST` without a query | `400`, `invalid-request` |
| `POST` of another type | `415` |
| No format that fits the query, or none that can express the result | `406`, `not-acceptable` |
| Client over its rate limit, or with too many queries at once | `429`, `rate-limited`, `Retry-After` |
| No place for callers' queries | `503`, `overloaded`, `Retry-After` |
| Data source refuses the query with `400` | `400`, `invalid-query`, without its message |
| Data source fails otherwise, cannot be reached, or breaks off | `502`, `source-error` |
| Data source too slow | `504`, `source-timeout` |
| Graph that the account may not read | `200`, without its data |
| More results than the limit | `200`, marked as incomplete |

## Questions and answers

Answered on 2026-12-29, all as proposed.

1. **Does every domain get a SPARQL endpoint by itself?** **No, only when it is configured.** ADR 0031 gave one to a domain that configures no endpoints. But it opens every graph that the account can read to any question. That should be a choice, made by somebody who has looked at the account. The price is three lines of configuration per domain.
2. **Does SPieGeL send results while they come in, or first collect them?** **It collects them, up to the limit.** The request flow and NFR-PERF-03 said to stream. But once the first byte is sent, the status is `200`, and a failure halfway can only be shown by breaking off. The trial shows that a store does exactly this. The price is that the first byte comes later, about 0.2 s for 10,000 rows, and that a limit of millions is not possible. Who needs that much is better served by a dump or an event stream.
3. **What happens above the result limit?** **The first results, marked as incomplete**, as for descriptions. The alternative was to refuse, which is safer for somebody who does not see the mark: a spreadsheet shows no headers, and CSV has no place for one. But it would also refuse `SELECT * { ?s ?p ?o }`, with which nearly everybody starts.
4. **May a query use the prefixes of the domain without declaring them?** **Yes**, and SPieGeL adds the declarations. ADR 0011 wants this, so that queries that work on a store with prefixes of its own keep working. It also said that queries are sent on unchanged, and both cannot be true. The alternative was to demand declarations, which is simpler and strictly by the standard, but breaks existing queries.
5. **Are there separate places for callers' queries, and at most two at once per client?** **Yes, both.** A limit per minute alone does not help: four queries that each take ten seconds fill all places, and count as four. The price is that the data source can get 14 queries at once instead of 10. A web page that sends more than two queries at the same time has to wait for its answers, or the domain raises the number.
6. **What does the endpoint answer without a query?** **A small service description**, without statistics. The standard asks for it, clients use it, and the alternative is an error. An editor for people comes when work on HTML goes on.

## Changes to earlier decisions

Recorded there on 2026-12-29, and in those of feature 001 and the vocabulary when the code changed:

- **[Scope](../../analysis/01-context/scope.md), FR-SPARQL-01 and FR-SPARQL-02:** from phase 2 to phase 1.
- **[ADR 0011](../../adr/0011-query-policy.md), decisions 3 and 8:** the check looks for the token `SERVICE`, because the algebra misses some. Declarations of prefixes may be added.
- **[ADR 0031](../../adr/0031-configure-endpoints-by-kind.md), decision 13:** no SPARQL endpoint by default (question 1).
- **[Request flow](../../analysis/05-architecture/request-flow.md#sparql) and NFR-PERF-03:** results are collected and then sent (question 2); no CSV and TSV for `ASK`; all RDF formats of descriptions; no HTML for now, also not for errors.
- **[ADR 0016](../../adr/0016-problem-details-for-errors.md), decision 1:** this endpoint has no HTML error page.
- **[ADR 0024](../../adr/0024-json-ld-from-sparql-construct.md):** `expanded` and `flattened` come later. Whoever wants the plain graph asks for another RDF format.
- **[Vocabulary](../../vocabulary.md):** the new term `IncompleteResult`.
- **[Feature 001](../001-dereference-resource-as-rdf/spec.md):** the answer to a preflight request also names `POST`, on every path. Paths that do not take it still answer `405`.

## Out of Scope (Future Considerations)

- An editor, results in HTML and example queries.
- Access levels, and limits per caller who has logged in.
- An entity tag for queries, based on the data version.
- Statistics in the service description, and `/.well-known/void`.
- Sending HTML requests for some resources to another application: a proposal for the next feature.
