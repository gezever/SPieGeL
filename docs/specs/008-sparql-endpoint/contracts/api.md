# API Contracts: Feature 008, Query a domain with SPARQL

An endpoint of the kind `sparql` follows the query operation of the [SPARQL 1.1 Protocol](https://www.w3.org/TR/sparql11-protocol/). The path below is the usual one. A domain has it only if it [configures it](../../../sparql-endpoint.md), and can have several.

## Send a query to /sparql

**Spec requirement:** FR-1 to FR-4, Stories 1 to 5.

| Request | Where the query is |
|---|---|
| `GET` or `HEAD` | the parameter `query` in the URL, with at most about 8 kB of URL and headers |
| `POST` with `Content-Type: application/x-www-form-urlencoded` | `query` in the form |
| `POST` with `Content-Type: application/sparql-query` | the body, in UTF-8 |

- `default-graph-uri` and `named-graph-uri` go to the data source, from the URL or the form, each as often as it is sent. Other parameters are ignored, also those of a store, such as `timeout`.
- The prefixes of the domain need no declaration. A declaration in the query wins.
- A query has at most 100,000 characters, with brackets at most 200 deep.
- Updates and `SERVICE` are refused.

### Formats

`_format` wins from `Accept`. Without either, or with `*/*`, the first in the table is chosen, also for a browser.

| Query | Formats, with the value of `_format` |
|---|---|
| `SELECT` | `application/sparql-results+json` (`json`), `application/sparql-results+xml` (`xml`), `text/csv` (`csv`), `text/tab-separated-values` (`tsv`) |
| `ASK` | `application/sparql-results+json` (`json`), `application/sparql-results+xml` (`xml`) |
| `CONSTRUCT`, `DESCRIBE` | `text/turtle` (`ttl`), `application/ld+json` (`jsonld`), `application/json` (`json`, only for a domain with a JSON-LD context), `application/n-triples` (`nt`), `application/rdf+xml` (`rdf`), `application/rdf+json` (`rj`) |

- `Accept: application/json` also gives the JSON of a `SELECT` or `ASK`.
- In JSON-LD and JSON, every subject that is an IRI is an object in `@graph`, with the names of the [context of the domain](../../003-json-ld-with-a-context/contracts/api.md). JSON has a link to that context.

### Responses

| Status | Condition | Headers and body |
|---|---|---|
| 200 | the query ran | the result; `Cache-Control: no-cache`; `Vary: Accept` unless `_format` chose; `Content-Disposition: inline` with a file name such as `sparql.csv` |
| 400 | syntax error, unknown prefix, update, `SERVICE`, too long or too deep; or the data source cannot run it | problem `invalid-query`, with `detail`, and `line` and `column` where these are known |
| 400 | more than one query, a `POST` without one, or parameters that cannot be read | problem `invalid-request` |
| 405 | method other than `GET`, `HEAD` or `POST`, except a CORS preflight | problem `method-not-allowed`, `Allow: GET, HEAD, POST` |
| 406 | no format that fits the query, or none that can express the result | problem `not-acceptable`; `Vary: Accept` when it depends on `Accept` |
| 415 | a `POST` of another type | problem `unsupported-media-type` |
| 429 | this client sent more requests than the domain allows, or has too many queries running | problem `rate-limited`, `Retry-After`, `Cache-Control: no-store` |
| 502 | the data source failed, or its answer broke off | problem `source-error`, `Cache-Control: no-store` |
| 503 | too many queries are waiting for the data source, or too many large responses are being sent | problem `overloaded`, `Retry-After`, `Cache-Control: no-store` |
| 504 | the data source did not answer in time | problem `source-timeout`, `Cache-Control: no-store` |

- A problem is always `application/problem+json`, also for a browser.
- A `200` never holds a part of a result without saying so.

### An incomplete result

A result has at most as many rows or triples as the domain allows, 10,000 by default, and at most 20 MB as the data source sends it. If there was more, the response says so:

- in a header: `Link: <https://w3id.org/spiegel/ns#IncompleteResult>; rel="type"`;
- in SPARQL JSON and XML also in the `link` of `head`. CSV, TSV and the RDF formats have no place for it.

Which results are left out is not defined without an `ORDER BY`. To get more of them, use `ORDER BY` with `LIMIT` and `OFFSET`. See the [vocabulary](../../../vocabulary.md#incompleteresult).

## Ask /sparql about itself

**Spec requirement:** Story 7.

A `GET` without `query` returns a [SPARQL 1.1 Service Description](https://www.w3.org/TR/sparql11-service-description/), in the RDF formats of a `CONSTRUCT`: the URL of the endpoint, its language, its result formats, the prefixes of the domain as `sh:declare`, and the highest number of results as text. It also works while the data source is down.

## CORS

- `Access-Control-Allow-Origin: *` on every response, also on an error.
- The answer to a preflight request names `GET, HEAD, POST`, on every path of every domain. A path that does not take `POST` still answers `405`.
