# API Contracts: Feature 010, Look up the terms of a vocabulary

What a document endpoint with `describes: document-and-fragments` gives. Everything else is as for any description: see the contracts of [feature 001](../../001-dereference-resource-as-rdf/contracts/api.md), [feature 002](../../002-cache-and-limits/contracts/api.md) and [feature 003](../../003-json-ld-with-a-context/contracts/api.md). An endpoint without the setting has not changed.

## GET /ns/{model}

**Spec requirement:** FR-1 to FR-3, Stories 1, 2 and 4.

To look up a term, request its URI. An HTTP client leaves out the part from the `#` by itself, and gets the document. The term is the subject with that URI.

```shell
curl -L -H 'Accept: text/turtle' 'https://data.example.org/ns/model#Installation'
```

The description holds:

| About | What |
|---|---|
| the vocabulary | as for any resource: its own triples, and blank nodes to three levels |
| the URL of the document | the same, and `foaf:primaryTopic` to the vocabulary, if that has another URI |
| every term, which is a resource whose URI is the URL of the document, a `#` and something after it | its own triples, blank nodes to three levels, and every list to its end |
| resources to which these refer | their labels and types, as far as the store has them. A type that is a blank node is left out |

- **Terms have their URI in every format,** also when the document was requested with a suffix or `_format`.
- **A withdrawn term is still there,** with what the data says about its status and its successor.
- **Which subjects are terms** follows from the data, see [FR-2](../spec.md#fr-2-finding-the-terms). An endpoint with queries of its own decides for itself.

| Status | Condition |
|---|---|
| 200 | the store has something about the vocabulary, the URL of the document or a term. **Also if the term that was meant does not exist:** the server never learns which one that was |
| 303 | a client that prefers HTML, if the page is in [another application](../../009-html-elsewhere/contracts/api.md). Browsers take the part after the `#` along |
| 404 | the store has nothing about any of them |
| 502, 503, 504 | one of the queries failed. There is never a part of the vocabulary with `200` for that reason |

## An incomplete vocabulary

**Spec requirement:** AC-4.3.

Above `max-triples`, the response has the link with `rel="type"` and the triple that every [incomplete description](../../../vocabulary.md) has. The triples about the vocabulary itself are then there, unless these alone are too many. Which terms are missing is not defined, and one of them can be there in part. So do not conclude that a term does not exist.

## JSON-LD and JSON

**Spec requirement:** AC-2.5.

- The vocabulary is the first object in `@graph`.
- **Every term has one object of its own in `@graph`.** Everywhere else, it has only its `id`. In other descriptions, a resource is nested where another refers to it.
- What is not a term, such as a blank node or a class of another vocabulary, is nested as before.

```js
const response = await fetch("https://data.example.org/ns/model.jsonld");
const terms = new Map((await response.json())["@graph"].map((object) => [object.id, object]));
terms.get("https://data.example.org/ns/model#Installation");
```
