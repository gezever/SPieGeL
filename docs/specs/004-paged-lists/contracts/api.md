# API Contracts: Feature 004, page through large properties

What this feature adds to the contracts of [feature 001](../../001-dereference-resource-as-rdf/contracts/api.md), [feature 002](../../002-cache-and-limits/contracts/api.md) and [feature 003](../../003-json-ld-with-a-context/contracts/api.md). The [example in the specification](../spec.md#an-example) shows whole documents, and [JSON-LD contexts](../../../json-ld-contexts.md#go-through-a-list) has code that goes through a list.

## GET /doc/{path}

**Spec requirement:** FR-3, Story 2.

The description holds the first page of values of each large property. If there are more, it also has:

```turtle
<…/id/collectie/dossier> hydra:collection <…/doc/collectie/dossier?_property=skos:member> .

<…/doc/collectie/dossier?_property=skos:member>
  a hydra:Collection ;
  hydra:memberAssertion [ hydra:subject <…/id/collectie/dossier> ; hydra:property skos:member ] .
```

An endpoint with queries of its own returns what these select. It has the link for each large property of which it holds a value that is an IRI, also if there are no more.

## GET /doc/{path}?_property={name}&_page={number}

**Purpose:** a page of the values of one large property. **Spec requirement:** FR-1 and FR-2, Stories 1, 3 and 4.

Request: `GET` or `HEAD`. A client gets these URLs from links, and does not have to make them.

| Parameter | Value |
|---|---|
| `_property` | the prefixed name of a large property, as in the configuration |
| `_page` | optional: a whole number from 1, without a sign or leading zeros. Without it, the response is that of page 1 |
| `_format` | optional, as for a description. A suffix goes in the path: `/doc/collectie/dossier.ttl?_property=…` |

Response `200 OK`, with the formats and headers of a description, and:

| Header | Value |
|---|---|
| `Link` | `rel="first"`, `rel="prev"` and `rel="next"`, as far as the page exists. These URLs have the suffix or `_format` of the request |
| `Link` with `rel="alternate"` | the same page in the other formats |
| `Content-Location` | the same page with a suffix, if `Accept` decided on the format |
| `ETag` | of this page, in this format |
| `Link: <https://w3id.org/spiegel/ns#IncompleteDescription>; rel="type"` | labels or types of members are missing. The members are complete |

The body:

| Subject | Holds |
|---|---|
| the list, `…?_property={name}` | its type, `hydra:memberAssertion`, `hydra:member` for each member on this page, `hydra:view` with the page |
| the page, `…?_property={name}&_page={number}` | its type, `hydra:first`, `hydra:previous`, `hydra:next` |
| the resource | the property itself, with the same members |
| each member | its `rdfs:label`, `skos:prefLabel`, `dct:title` and `rdf:type` |

- The members are divided over the pages in the order of their IRIs. RDF has no order within a page; JSON-LD and JSON have them in that order.
- In JSON-LD and JSON, the list is the first object of `@graph` and the resource the second.
- There is no total and no link to the last page.
- The pages of a list fit together as long as the data does not change.

| Status | Condition | Body |
|---|---|---|
| 304 | `If-None-Match` has the current entity tag | none |
| 400 | `_property` empty or more than once; `_page` not such a number, more than once, or without `_property` | problem `invalid-request` |
| 404 | the page has no members, the property is not declared, or the resource does not exist | problem `not-found`, which does not say which |
| 429, 502, 503, 504 | as for a description. A page counts as a request for a document | problem |

## GET /id/{path}

The redirect keeps `_property` and `_page`, as it keeps every parameter.
