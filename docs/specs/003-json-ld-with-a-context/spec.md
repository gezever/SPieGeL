# Feature 003: JSON-LD that a web developer can use

**Status:** Approved on 2026-12-28, with the proposed answers to the four [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-28
**Branch:** `003-json-ld-with-a-context`

---

## Problem Statement

SPieGeL's JSON-LD is correct, but only a program that knows RDF can use it. It is a flat list of nodes in an order that means nothing. A web developer has to find the resource among them, follow blank nodes by their identifier and look up the labels of linked resources by hand. A value is a string, an object or an array, depending on what the data happens to hold, so code that works for one resource fails for the next.

It is also slow for a property with thousands of values: 1.3 seconds for 10,000 ([feature 002](../002-cache-and-limits/plan.md#known-limits)). Writing large descriptions therefore happens in turn, and a client can get a `503` because of someone else.

This feature gives JSON-LD one predictable shape, with short names that keep their meaning. The decisions behind it are mostly in [ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md); this spec states what the service must do.

## Goals

- A web developer reads `data["@graph"][0].prefLabel.nl` without a JSON-LD library, for every resource of a domain.
- The shape of a key does not depend on the data, and a published key never changes its meaning or its shape.
- The JSON-LD holds exactly the same triples as every other format.
- A client that asks for `application/json` gets the same document.
- JSON-LD is no longer slower than the other formats in a way that others notice.

## Non-Goals

- **The generator that proposes a context** ([ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md), decision 2): a later feature, with `spiegel-tools`. Until then somebody writes the context, which is a short file ([question 2](#questions-and-answers)).
- **Checking that a published context file was not edited**: that needs the previous release, and so belongs in the CI of the configuration repository ([ADR 0013](../../adr/0013-tenant-configuration-delivery.md)). SPieGeL checks what it can see in the files it has (AC-4.5).
- **The endpoint kind `static`** (FR-EP-05). SPieGeL has to understand contexts, not only serve them, so they have a setting of their own.
- **Expanded or flattened JSON-LD for descriptions**, which [ADR 0024](../../adr/0024-json-ld-from-sparql-construct.md) left open. The `profile` parameter stays ignored, as in feature 001. Every extra form is one more to test, and a client that wants plain RDF has four other formats.
- **An older context version on request.** Its file stays available, but descriptions use the one in use.
- **JSON-LD from `/sparql`** (ADR 0024), **for paged lists** ([ADR 0015](../../adr/0015-paged-lists-as-resources.md)) and **embedded in HTML** (FR-HTML-04): with the features that build those.
- **A context per profile** ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md)): phase 2, when profiles are negotiated.

## Users and Context

**Primary users:** web developers who show data of a domain in a page or an application, with `fetch` and plain JSON, and who may never have heard of RDF.

**Secondary users:** clients with a JSON-LD library, which turn the document back into triples; the Linked Data team, who write and extend the contexts.

**Usage context:** a developer opens one description, sees how it looks and writes code for all of them. They will not read which values are optional or repeatable, so the first example has to be representative.

**Terms:**

- a *context* is a JSON-LD file that maps short names, its *terms*, to IRIs, and says what kind of values each has;
- the *context in use* is the one that descriptions refer to; earlier versions remain available;
- a *prefixed name* is a name such as `skos:prefLabel`, for a predicate without a suitable term.

## An example

`GET /doc/organisatie/42.jsonld`, for a domain with a context:

```json
{
  "@context": "https://data.example.org/context/v1.0.jsonld",
  "@graph": [
    {
      "id": "https://data.example.org/id/organisatie/42",
      "type": ["Organisatie"],
      "label": { "nl": ["Voorbeeldbedrijf"], "en": ["Example company"] },
      "adres": [
        { "type": ["Adres"], "postcode": ["1000"] }
      ],
      "partner": [
        {
          "id": "https://data.example.org/id/organisatie/7",
          "type": ["Organisatie"],
          "label": { "@none": ["Zeven"] }
        },
        { "id": "https://other.example/8" }
      ],
      "werknemers": ["42"],
      "ex:werknemers": ["ongeveer veertig"],
      "page": [
        {
          "id": "https://data.example.org/doc/organisatie/42",
          "primaryTopic": [{ "id": "https://data.example.org/id/organisatie/42" }]
        }
      ]
    },
    {
      "id": "https://data.example.org/id/installatie/1",
      "exploitant": [{ "id": "https://data.example.org/id/organisatie/42" }]
    }
  ]
}
```

The context that it refers to:

```json
{
  "@context": {
    "@version": 1.1,
    "id": "@id",
    "type": { "@id": "@type", "@container": "@set" },
    "ex": "https://data.example.org/ns/example#",
    "foaf": "http://xmlns.com/foaf/0.1/",
    "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
    "xsd": "http://www.w3.org/2001/XMLSchema#",
    "Adres": "ex:Adres",
    "Organisatie": "ex:Organisatie",
    "label": { "@id": "rdfs:label", "@container": ["@language", "@set"] },
    "adres": { "@id": "ex:adres", "@type": "@id", "@container": "@set" },
    "exploitant": { "@id": "ex:exploitant", "@type": "@id", "@container": "@set" },
    "partner": { "@id": "ex:partner", "@type": "@id", "@container": "@set" },
    "postcode": { "@id": "ex:postcode", "@container": "@set" },
    "werknemers": { "@id": "ex:werknemers", "@type": "xsd:integer", "@container": "@set" },
    "page": { "@id": "foaf:page", "@type": "@id", "@container": "@set" },
    "primaryTopic": { "@id": "foaf:primaryTopic", "@type": "@id", "@container": "@set" }
  }
}
```

## User Stories

### Story 1: Read a description as plain JSON

**As a** web developer
**I want** the data as a tree with short names
**So that** I can show it without knowing RDF

**Acceptance criteria:**

- [x] **AC-1.1** Given a domain with a context When a description is requested as JSON-LD Then the document is an object with `@context`, the URL of the context in use (or that URL and an exception, for the data of AC-3.6), and `@graph`, an array whose first object is the resource, also when there is only one object
- [x] **AC-1.2** Given the resource has blank nodes, up to the depth that the queries fetch When the document is read Then each is nested in place, without `id` unless AC-3.2 asks for one
- [x] **AC-1.3** Given the resource links to one that has a label and a type in the description, and to one about which the description holds nothing When the document is read Then both are objects with an `id`, the first with its label and type; a link is never a bare string
- [x] **AC-1.4** Given a description with other subjects that the resource does not lead to, such as incoming relations When the document is read Then each follows as an object of its own, ordered by IRI, and where it refers to the resource it has only the `id`
- [x] **AC-1.5** Given a description in the example's domain When it is requested Then the resource has its links to and from the document under `page` and `primaryTopic`; given it is incomplete Then the document's object also has the mark of [ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md) as its type
- [x] **AC-1.6** Given an RDF list that is complete in the description When the document is read Then it is one object with `@list` and the members in order; a list that is not complete, that several nodes share or that is itself a member of a list stays as nested objects

### Story 2: Rely on the shape

**As a** web developer
**I want** a key to look the same for every resource
**So that** code that works for one works for all

**Acceptance criteria:**

- [x] **AC-2.1** Given a term with the container `@set` When the resource has one value or several Then the value is an array
- [x] **AC-2.2** Given a term with the container `@language` When the data has texts with and without a language Then the value is an object with a key per language, and `@none` for text without one
- [x] **AC-2.3** Given a term for one kind of value and a resource with a value of another kind, such as text where a number is expected When the document is read Then that value is under the predicate's prefixed name, and the term holds only what it promises
- [x] **AC-2.4** Given a term with a datatype, such as `xsd:integer` When its values are read Then they are strings with exactly the text of the data, so that `01` and `1.10` stay as they are
- [x] **AC-2.5** Given a term without `@set`, for a property that should have one value at most When the resource has one Then it is not in an array; given it has more Then they are in an array, none is lost, and the log warns once per term
- [x] **AC-2.6** Given a predicate, class or datatype without a term When the document is read Then it is a prefixed name if the context has a prefix for it, and otherwise a full IRI; the values of such a predicate are always in an array

### Story 3: Get the same data as in every other format

**As a** client with a JSON-LD library
**I want** the document to be complete and standard
**So that** I get the same triples as from Turtle

**Acceptance criteria:**

- [x] **AC-3.1** Given any description in the tests, and its context When a standard JSON-LD 1.1 processor reads the document Then the graph is isomorphic to that of the Turtle response
- [x] **AC-3.2** Given a blank node to which two others refer, or one within a linked resource that is nested in two places When the document is read Then it has an `id`, so that it stays one node
- [x] **AC-3.3** Given resources or blank nodes that refer to each other in a circle When the description is requested Then the document ends, and AC-3.1 holds
- [x] **AC-3.4** Given a description at the ceiling in which many nodes refer to the same ones, over many levels When it is requested Then the document stays within the bounds of [FR-2](#fr-2-the-document), and AC-3.1 holds
- [x] **AC-3.5** Given a language tag, a datatype, characters outside ASCII or text that looks like a prefixed name When the document is read back Then the term is the same as in the data
- [x] **AC-3.6** Given data with an IRI that JSON-LD would take for a prefixed name, such as `<skos:Concept>` where the context has the prefix `skos` When the document is read Then `@context` switches that prefix off for this document, the names with that prefix are full IRIs, and AC-3.1 holds

### Story 4: Rely on the names

**As a** web developer, and as the Linked Data team
**I want** a published context to stay as it is
**So that** nobody's application breaks silently

**Acceptance criteria:**

- [x] **AC-4.1** Given the contexts of a domain When `GET /context/v1.0.jsonld` is requested Then the response is `200` with the file as it is, `application/ld+json`, `Access-Control-Allow-Origin: *` and `Cache-Control: public, max-age=31536000, immutable`
- [x] **AC-4.2** Given the context in use is `v1.1` When `v1.0` is requested Then it is still served; given a version that does not exist Then the response is `404` with problem type `not-found` and `Cache-Control: no-store`
- [x] **AC-4.3** Given versions `v1.0` and `v1.1` of which `v1.1` changes or removes a term When SPieGeL starts Then it refuses the configuration and names the term; the same change in `v2.0` is accepted
- [x] **AC-4.4** Given a context that is not valid, refers to another context, or uses something outside [FR-3](#fr-3-the-context) When SPieGeL starts Then it refuses the configuration, and names the file and the reason. Nothing is ever fetched from another host
- [x] **AC-4.5** Given versions with a gap, such as `v1.0` and `v1.2` without `v1.1`, or a context in use that does not exist When SPieGeL starts Then it refuses the configuration, because a published version is missing
- [x] **AC-4.6** Given a newer version than the one in use When SPieGeL has started Then it serves that file too, and descriptions refer to the one in use
- [x] **AC-4.7** Given another context comes into use When a client sends its old entity tag Then the response is `200` with the new document and another `ETag`

### Story 5: Ask for JSON

**As a** web developer
**I want** to ask for `application/json`
**So that** the tools that I already have work

**Acceptance criteria:**

- [x] **AC-5.1** Given a domain with a context When a description is requested with `Accept: application/json`, with the suffix `.json` or with `_format=json` Then the response is `200` with `Content-Type: application/json` and the document of AC-1.1 without the URL in `@context`, and with `Link: <…/context/v1.0.jsonld>; rel="http://www.w3.org/ns/json-ld#context"; type="application/ld+json"`
- [x] **AC-5.2** Given that response and its `Link` header When a JSON-LD processor reads them Then AC-3.1 holds
- [x] **AC-5.3** Given any `200` for a description of that domain When its headers are read Then the `rel="alternate"` links include `.json`; entity tags, `304`, `Vary`, `Content-Location` and `HEAD` work as for the other formats
- [x] **AC-5.4** Given `Accept: application/ld+json, application/json` with equal quality When a description is requested Then it is in JSON-LD; the order of preference is Turtle, JSON-LD, JSON, N-Triples, RDF/XML, RDF/JSON
- [x] **AC-5.5** Given a script on another host When it reads the response Then `Link` is among the headers that `Access-Control-Expose-Headers` names

### Story 6: Start without a context

**As the** Linked Data team
**I want** a domain to work before it has a context
**So that** I can write one from what I see

**Acceptance criteria:**

- [x] **AC-6.1** Given a domain without a context When a description is requested as JSON-LD Then it has the same structure, with an `@context` in the document itself that holds only `id`, `type` and the prefixes of the description; all other names are prefixed names or full IRIs, with their values in arrays
- [x] **AC-6.2** Given that domain When a description is requested as `application/json` only, or with `.json` or `_format=json` Then the response is `406`, as in feature 001, and no link names JSON
- [x] **AC-6.3** Given a configuration of feature 002, unchanged When SPieGeL starts Then it starts, and AC-6.1 holds

## Functional Requirements

### FR-1: Formats

**Must:**

- offer JSON-LD for every description, and JSON (`application/json`, `.json`, `_format=json`) for those of a domain with a context (FR-CN-01, FR-CN-11);
- give JSON-LD and JSON the same `@graph`;
- write no `profile` in `Content-Type`, and ignore the one in `Accept`.

**Must not:**

- change any other format, or what a description holds.

### FR-2: The document

**Must:**

- put the resource first, then every subject that is not nested in the resource: IRIs in order, and blank nodes after them;
- nest a linked resource or blank node wherever it is referred to, with all that the description holds about it, so that it looks the same in each place (ADR 0017);
- write only the `id` instead:
    - of the resource itself, in any other object;
    - of a node inside itself, where the data goes in a circle;
    - below ten levels of nesting;
    - from the moment that the nodes that are written more than once add more triples than the domain's ceiling, or more than 4 MB of text;
    - of a node with an RDF list in it, after the first time, because a list cannot be recognised as the same one;
- give a node that is somewhere written with only its `id`, and nowhere in full, an object of its own in `@graph`, so that nothing is lost;
- give a blank node an `id` only if it is written more than once, or somewhere with only its `id`;
- write every `id` as a full IRI, never as a prefixed name.

These bounds are for unusual data and queries. SPieGeL's default queries never reach ten levels, and repeat only labels and types.

### FR-3: The context

A context is a JSON-LD 1.1 file with one object under `@context`. It may hold:

- `@version`, which is `1.1`;
- `id` and `type` as names for `@id` and `@type`, both required and written as in the example, so that `type` is always an array;
- prefixes: a name with an IRI that ends in `/`, `#` or another character that separates;
- terms for classes and datatypes: a name with any other IRI or prefixed name;
- terms for predicates: a name with an object, each for one kind of value:

| Kind | In the context | What it looks like |
|---|---|---|
| links and nested objects | `"@type": "@id"` | `{ "id": … }`, always an object |
| values with a datatype | `"@type": "xsd:date"` | `"2026-12-28"` |
| text with languages | `"@container": "@language"` | `{ "nl": …, "@none": … }` |
| text without language | only `"@id"` | `"1000"` |

Each kind can have `"@set"` as (extra) container, and should, unless the property has one value at most.

**Must:**

- put a value under the term for its predicate and its kind, and otherwise under the prefixed name or full IRI (AC-2.3);
- refuse two terms for the same predicate and kind, because the choice would be arbitrary. A term for text with languages takes text without one too, so it excludes a term for that;
- refuse a prefix that is also a common scheme, such as `urn` or `mailto`, because it would change the meaning of every such IRI. The name `_` is refused too, because `_:` starts a blank node;
- refuse everything else that JSON-LD allows in a context, such as `@vocab`, `@base`, a default language, `@reverse` or contexts within terms. Each could change the shape or the meaning of the document in a way that this spec does not describe.

The names in the context are the contract with clients. Prefixed names and full IRIs are not: a predicate that gets a term moves to its short name.

### FR-4: Versions of the context

**Must:**

- serve the contexts of a domain at `{base}/context/v{major}.{minor}.jsonld`, from memory. This path is SPieGeL's own on every host: an endpoint whose path starts with `/context/` is refused at the start, as is one that would get these requests, such as `/{id}/v1.0`, and a wider one never gets such a request;
- treat each file as final. **Every change is a new version:** a new minor version only adds terms and prefixes, a new major version may change or remove them;
- keep all versions in the configuration, numbered without gaps from `v1.0`;
- let the configuration say which version is in use;
- make the context in use part of the configuration version, and so of the entity tags ([ADR 0020](../../adr/0020-cache-key-and-entity-tag.md));
- not count requests for a context against the limits per client: many JSON-LD libraries fetch it for every document, and it costs no query. The proxy still protects against floods ([ADR 0022](../../adr/0022-edge-concerns.md)).

**Rolling out a version** takes two steps when several nodes run: first the file on every node, then its use. Otherwise a new node can refer to a context that an old node does not have yet.

### Settings

| Setting | Set per | Default |
|---|---|---|
| Location of the context files | domain | none: no context |
| Context in use | domain | the highest version |

The names are in the [plan](plan.md#settings).

## Non-Functional Requirements

### Performance

- The requirements of [feature 002](../002-cache-and-limits/spec.md#performance) hold for JSON-LD and JSON too: 50 ms at the 95th percentile for a stored description of up to 1,000 triples.
- A stored description of 10,000 triples takes at most 100 ms at the 95th percentile for one client at a time, also with all of them in one property.
- With that, JSON-LD no longer has to be written in turn (feature 002, choice 19), and its `503` disappears. The bound on the memory of large responses (choice 20) stays.

A trial on 2026-12-28, with descriptions of 10,000 values and labels for a quarter of them, 12,500 triples in all, shows what is possible:

| Way | 20 properties | 1 property |
|---|---|---|
| Today, without a context | 123 ms | 1,067 ms |
| Framed by the library (Titanium) | 221 ms | 2,273 ms |
| Tree built by SPieGeL, names by the library | 65 ms | 61 ms |
| Written by SPieGeL as a whole, simplified | 1.2 ms | 1.0 ms |

These are medians for writing alone. Framing by the library is ruled out, and it also leaves out the other subjects. With all the rules of FR-2 and FR-3, writing by SPieGeL as a whole takes 3 ms, and that is what the [plan](plan.md) chooses.

### Security

- No context is fetched, neither at start-up nor for a request (NFR-SEC-06).
- Only the version numbers in the configuration lead to a file. Nothing from a request is used as a path.

### Reliability

- A faulty context stops the start, and never a request.
- A client can rely on the URL of a context for as long as documents that refer to it exist.

### Compatibility

- **The JSON-LD of features 001 and 002 changes its form**, for every domain. It holds the same triples, so a client with a JSON-LD library notices nothing. SPieGeL is not in production yet, so now is the time.
- `application/json` goes from `406` to `200` for a domain with a context.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Context not valid, or with something that is not supported | service refuses to start; names the file and the reason |
| Context refers to another one by URL | service refuses to start; nothing is fetched |
| Minor version that changes or removes a term | service refuses to start; names the term |
| Published version missing between two others, or the one in use missing | service refuses to start |
| Unknown context version requested | `404`, `not-found`, `Cache-Control: no-store` |
| JSON requested from a domain without a context | `406`, `not-acceptable` |
| Value of another kind than its term | under the prefixed name; nothing is lost |
| Several values for a term without `@set` | array, and one warning in the log |
| Predicate without a term | prefixed name or full IRI |
| IRI in the data that looks like a prefixed name | that prefix is switched off in the document |
| Context file that cannot be read | service refuses to start; names the file |
| Endpoint with a path under `/context/`, or one that would get the requests for a context | service refuses to start |
| Data in a circle, or very deep | `id` only, with an object of its own for what is left |

## Questions and answers

Answered on 2026-12-28, all as proposed.

1. **Is every addition to a context a new version?** Yes, numbered `v1.0`, `v1.1`, `v2.0`. ADR 0017 let a published version grow, and also let clients keep it for long. Together that loses data: a client with an older copy of the file meets a name that it does not know, and a JSON-LD processor then skips it without a warning. The trial confirmed this, and the ADR is amended.
2. **Does the generator belong to this feature?** No. Serving contexts does not depend on how they are written. The generator needs to know where each domain's SHACL shapes are, brings the new module `spiegel-tools`, and is about as large as the rest of this feature. The price is that the first contexts are written by hand.
3. **What does a domain without a context get?** The same structure with prefixed names (Story 6), and no `application/json`. The alternative is a context that SPieGeL ships for common vocabularies. That would be one more public contract, maintained by the project, with names that a domain's own context may choose differently.
4. **Are numbers and booleans strings in the JSON?** Yes (AC-2.4). It is less convenient, and has a trap: `"false"` counts as true in JavaScript. But JSON numbers lose `01` and `1.10`, and JavaScript also rounds large ones, so the alternative is a number for most values and a string for some, against the stable shape. A page can convert them, because the context says which datatype each term has.

One more change to ADR 0017 follows from its own example: a link is always an object with an `id`. The standard algorithm would turn a link without a label into a bare string where the context says `"@type": "@id"`, so that the shape depends on the data. An object is equally valid.

## Out of Scope (Future Considerations)

- The generator, and the check in CI that published files stay as they are.
- Feature 004: paged lists, with the Hydra terms that they need.
- Feature 005: HTML pages, with the JSON-LD of this feature embedded.
- Terms for RDF lists, so that a property with an ordered list gets a short name.
- Phase 2: a context per profile, and JSON-LD from `/sparql` with the domain's context.
