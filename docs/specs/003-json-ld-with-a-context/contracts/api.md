# API Contracts: Feature 003, JSON-LD that a web developer can use

What this feature adds to the contracts of [feature 001](../../001-dereference-resource-as-rdf/contracts/api.md) and [feature 002](../../002-cache-and-limits/contracts/api.md). How to use the documents is explained in [JSON-LD contexts](../../../json-ld-contexts.md).

## GET /doc/{path}

**Spec requirement:** FR-1 and FR-2, Stories 1 to 3, 5 and 6.

For a domain with a context, there is a sixth format: `application/json`, `.json` or `_format=json`. In the order of preference it comes after JSON-LD: Turtle, JSON-LD, JSON, N-Triples, RDF/XML, RDF/JSON.

| Format | Body | Extra header |
|---|---|---|
| JSON-LD | `{"@context": "https://…/context/v1.0.jsonld", "@graph": […]}` | |
| JSON | `{"@graph": […]}` | `Link: <https://…/context/v1.0.jsonld>; rel="http://www.w3.org/ns/json-ld#context"; type="application/ld+json"` |
| JSON-LD, domain without a context | `{"@context": {"id": "@id", …}, "@graph": […]}` | |

- The first object in `@graph` is the resource. The [example in the specification](../spec.md#an-example) shows a whole document.
- `@context` can also hold an object such as `{"skos": null}`, for JSON-LD next to the URL. It switches off a prefix that the data uses in the wrong way. A JSON client can ignore it.
- `Link` with `rel="alternate"` names JSON for a domain that has it.
- `.json` is a format suffix on every domain, also for the redirect from `/id/`.

| Status | Condition | Body |
|---|---|---|
| 406 | JSON asked for on a domain without a context; the description holds a statement about a statement, which JSON-LD cannot express | problem `not-acceptable` |

A `503` because others are writing large descriptions as JSON-LD no longer exists.

## GET /context/{version}.jsonld

**Purpose:** the context to which documents refer. **Spec requirement:** FR-4, Story 4.

Request: `GET` or `HEAD`, any `Accept`.

Response `200 OK`: the file as it was published; `Content-Type: application/ld+json`; `Cache-Control: public, max-age=31536000, immutable`; CORS headers. It never changes.

| Status | Condition | Body |
|---|---|---|
| 404 | no such version, or a domain without a context | problem `not-found`, `Cache-Control: no-store` |
| 405 | method other than `GET` or `HEAD`, except a CORS preflight | problem `method-not-allowed`, `Allow: GET, HEAD` |

These requests do not count for the limits per client.
