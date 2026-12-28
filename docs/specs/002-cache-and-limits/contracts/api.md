# API Contracts: Feature 002, Cache descriptions and bound the load

What this feature adds to the [contract of feature 001](../../001-dereference-resource-as-rdf/contracts/api.md). The URLs, the formats and the descriptions themselves do not change.

## GET /doc/{path}

**Spec requirement:** FR-1 to FR-5, Stories 1 to 4.

### Check whether a copy is still current

Request: optional `If-None-Match`, with one or more entity tags or `*`. A value that is not an entity tag is ignored.

| Status | Condition | Headers and body |
|---|---|---|
| 200 | no tag, or none that matches | as in feature 001, with `ETag: W/"…"` and `Cache-Control: public, max-age=300, must-revalidate` |
| 304 | a tag matches | no body; `ETag`, `Cache-Control`, `Vary` and `Content-Location` as the `200` would have; `Link` too, or not at all |

- Each format and each URL has a tag of its own. The tag is opaque: only compare it.
- The tag changes when the data, the configuration or SPieGeL itself changes. For a domain without a data version it also changes when SPieGeL no longer has the description stored.
- `max-age` is configured per domain.
- A `304` without `Link` says nothing about the links or about whether the description is complete. Those of the `200` that the client got the tag from still hold.

### An incomplete description

A description with more triples than the domain's ceiling has as many as the ceiling allows, and says so twice:

- in the RDF: `<…/doc/organisatie/42> a <https://w3id.org/spiegel/ns#IncompleteDescription>`;
- in a header: `Link: <https://w3id.org/spiegel/ns#IncompleteDescription>; rel="type"`.

Which triples are left out is not defined, and can differ between two requests. See the [vocabulary](../../../vocabulary.md).

## Every endpoint

**Spec requirement:** FR-3, FR-5, FR-6, Stories 4 and 5.

| Status | Condition | Headers and body |
|---|---|---|
| 303 | as in feature 001 | `Cache-Control: public` with the domain's `max-age` |
| 404 | as in feature 001 | `Cache-Control: public` with the domain's `max-age`, whatever the cause |
| 429 | this client sent more requests than the domain allows | problem `rate-limited`, `Retry-After`, `Cache-Control: no-store` |
| 503 | too many descriptions are waiting for the data source, or this one has waited too long; for a large response also: too many others are being written as JSON-LD, or being sent | problem `overloaded`, `Retry-After`, `Cache-Control: no-store` |

- `Retry-After` is a number of whole seconds. After a `429`, a request that comes after that time is answered.
- A `429` concerns one client, a `503` the service. A client is an IPv4 address or an IPv6 `/64` network. Descriptions and redirects have a limit of their own, in each domain.
- Every request for an endpoint counts, whatever its answer, except one that is refused with `429`.

## CORS

`Access-Control-Expose-Headers` also names `ETag` and `Retry-After`.
