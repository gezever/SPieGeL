# Feature 010: Look up the terms of a vocabulary

**Status:** Approved on 2026-12-31, with the proposed answers to the seven [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-31
**Branch:** `010-vocabularies`

---

## Problem Statement

The data of a domain uses classes and properties of its own, such as `https://data.example.org/ns/model#Installation`. Whoever finds one in the data wants to know what it means, and follows its URI. A client never sends the part after the `#`, so SPieGeL receives a request for `/ns/model`, and has to answer with all terms at once.

It cannot do that yet. A document endpoint describes one resource, and a term is another resource than the document. A domain can write a query of its own for it, but the obvious query makes the store read all its data, and nothing says so.

## Goals

- Every term of a vocabulary can be looked up at its URI, in every RDF format that SPieGeL has.
- It takes one line of configuration, and no query.
- A lookup is about as fast as that of any other resource, however much data the store holds.
- What a term says about itself comes along whole, also a class that is made of other classes.

## Non-Goals

- **Changes to the pages in HTML.** Work on HTML is on hold. See [question 6](#questions-and-answers).
- **An answer for one term.** The server never learns which term was asked for ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md)).
- **Vocabularies whose terms have no `#`**, such as `/ns/model/Installation`. Each term is then a resource with a document of its own, which works already.
- **Terms of others**, such as those of SKOS or DCAT, also when the store holds them.
- **Checking or editing a vocabulary.**

**Terms:**

- a *term* is a class, property, datatype or shape of a vocabulary;
- the *document* is what has the URL before the `#`, such as `/ns/model`;
- the *ontology* is the vocabulary as a whole, with its title and version. It can have a URI of its own, or that of the document.

## An example

```yaml
spiegel:
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      endpoints:
        vocabulary:
          kind: document
          path: /ns/{model}
          resource: "{base}/id/ontology/{model}"   # the ontology
          describes: document-and-fragments        # new: and the terms of /ns/{model}#
        ontology:
          kind: redirect
          path: /id/ontology/{model}
          location: /ns/{model}
```

```mermaid
flowchart LR
    T["/ns/model#Installation"] -->|"the client drops the fragment"| D["/ns/model"]
    O["/id/ontology/model"] -->|303| D
    D -->|200| A["the ontology<br/>and all its terms"]
```

```http
GET /ns/model HTTP/1.1
Host: data.example.org
Accept: text/turtle
```

```turtle
<https://data.example.org/id/ontology/model> a owl:Ontology ;
    rdfs:label "Model"@en ;
    owl:versionInfo "1.2" ;
    foaf:page <https://data.example.org/ns/model> .

<https://data.example.org/ns/model> foaf:primaryTopic <https://data.example.org/id/ontology/model> .

<https://data.example.org/ns/model#Installation> a owl:Class ;
    rdfs:label "Installation"@en ;
    rdfs:isDefinedBy <https://data.example.org/id/ontology/model> .

<https://data.example.org/ns/model#Source> a owl:Class ;
    owl:unionOf ( <https://data.example.org/ns/model#Installation> <https://data.example.org/ns/model#Vehicle> ) .
```

The setting and its name were decided in ADR 0031.

## What was tried

On 2026-12-31, with a made-up vocabulary of 300 terms in a store that also holds 500,000 triples of other data. The stores were Fuseki 6.2 (TDB2) and Virtuoso 7. The times are medians of five, for the query alone.

| How the terms are found | Fuseki | Virtuoso |
|---|---|---|
| By the start of their URI | 131 ms | 364 ms |
| The same, for a vocabulary that does not exist | 105 ms | 405 ms |
| By `rdfs:isDefinedBy`, then the start of their URI | 19 ms | 7 ms |
| By `rdfs:isDefinedBy` or by their class, then the start of their URI | 25 ms | 7 ms |

The first way reads every triple, so it gets slower as the store grows, and it costs the same for a URL that somebody makes up. The others do not.

| Question | What it showed |
|---|---|
| Do real terms have `rdfs:isDefinedBy`? | In two published vocabularies of the predecessor, of 234 and 2 terms, **every term has it**, and also one of the classes in [FR-2](#fr-2-finding-the-terms). The larger one has 1,563 triples in all |
| Is there always an ontology? | **No.** For one of the two, the store says nothing about the ontology itself |
| Do three levels of blank nodes suffice, as in the default description? | **No.** Every member of a list is one level deeper. A real vocabulary has a class made of 31 others, of which at most three would be left. A query that follows a list to its end gave all 31, in 17 ms on Fuseki and 129 ms on Virtuoso, with everything else about the 300 terms |
| Do all stores read a query in the same way? | **No.** One form, correct SPARQL, gave the right answer on Fuseki. On Virtuoso it gave parts of *other* vocabularies for one that does not exist. Two separate queries, one for the ontology and one for the terms, were right on both |
| Do the formats keep everything? | Yes. Turtle, N-Triples, RDF/XML and JSON-LD held the same graph |
| Can a developer find a term in JSON-LD, with or without a context? | **Not always.** Nothing is lost, but a term is written out inside every term that refers to it. The 300 terms were written 816 times, one of them 18 times, and 9 had no object of their own, but were many levels deep in another |
| What is kept at the ceiling? | With room for 1,000 triples, the ontology was there each time, but only because its query was the first to finish. One term was cut in half |

## User Stories

### Story 1: Look up a term

**As a** data user, **I want** to follow the URI of a class or property, **so that** I know what it means.

**Acceptance Criteria:**

- [x] **AC-1.1** Given a vocabulary endpoint When a client follows the URI of a term Then it gets `200` with a description that holds every triple about that term
- [x] **AC-1.2** Given the same request When the description is read Then it also holds the other terms of the vocabulary, the ontology, and what the data says about the URL of the document
- [x] **AC-1.3** Given each RDF format, chosen with `Accept`, a suffix or `_format` When a client asks for the document Then it gets the same graph, and the terms have their own URIs, without a suffix
- [x] **AC-1.4** Given another vocabulary whose name begins the same, such as `/ns/model2` When a client asks for `/ns/model` Then it gets no term of the other
- [x] **AC-1.5** Given the URI of the ontology, with a redirect endpoint as in the example When a client follows it Then it reaches the same document
- [x] **AC-1.6** Given a withdrawn term that is still in the data When a client asks for the document Then the term is there with its status and its successor, like any other (FR-URI-09)

### Story 2: Understand how a term is made

**As a** data modeller, **I want** to see the full definition of a class, **so that** I can use it correctly.

**Acceptance Criteria:**

- [x] **AC-2.1** Given a class with `owl:unionOf` or `owl:intersectionOf` When a client asks for the document Then the list is whole, whatever its length
- [x] **AC-2.2** Given a restriction or a shape, with blank nodes to three levels When a client asks for the document Then all levels are there. A list counts as one level, however many members it has, and a blank node in it as the next
- [x] **AC-2.3** Given a term that refers to a resource outside the vocabulary When the store has a label or a type for that resource Then the description has them too, as for any resource
- [x] **AC-2.4** Given a resource that is itself a fragment of the document When a client asks for the document Then its blank nodes are there once, and not twice
- [x] **AC-2.5** Given a tenant with or without a JSON-LD context When a client reads the JSON-LD Then every term is an object of its own in `@graph`, after the ontology, and other terms refer to it with its `id`

### Story 3: Publish a vocabulary with one setting

**As a** member of the Linked Data team, **I want** to say that an endpoint describes a vocabulary, **so that** I need not write a query, nor know which one is slow.

**Acceptance Criteria:**

- [x] **AC-3.1** Given `describes: document-and-fragments` and no queries When a client asks for the document Then SPieGeL finds the terms as [FR-2](#fr-2-finding-the-terms) says
- [x] **AC-3.2** Given an ontology that has the URI of the document When it is configured as the resource Then everything works in the same way, without `foaf:page` and `foaf:primaryTopic`
- [x] **AC-3.3** Given an endpoint with queries of its own and this setting When a query uses `?document` Then it is filled in with the URL of the document, as a term
- [x] **AC-3.4** Given an endpoint without this setting When a query uses `?document` Then it is an ordinary variable, as before
- [x] **AC-3.5** Given another value for `describes`, or the setting on an endpoint of another kind When SPieGeL starts Then it refuses the configuration, and says which endpoint is wrong and why
- [x] **AC-3.6** Given an endpoint without this setting When a client asks for a description Then nothing has changed
- [x] **AC-3.7** Given somebody who starts SPieGeL for local development When they follow the URI of a class in the example data Then they get its description

### Story 4: Know what is missing

**As a** data user, **I want** an honest answer when something is not there, **so that** I do not draw wrong conclusions.

**Acceptance Criteria:**

- [x] **AC-4.1** Given a vocabulary of which the store knows neither the ontology nor a term When a client asks for the document Then the answer is `404`
- [x] **AC-4.2** Given terms without a described ontology, or an ontology without terms When a client asks for the document Then the answer is `200` with what there is
- [x] **AC-4.3** Given a vocabulary above the ceiling (`max-triples`) When a client asks for the document Then the description says that it is incomplete, as for any resource, and the ontology's own description is there
- [x] **AC-4.4** Given one of the queries that fails When a client asks for the document Then it gets an error, and not a part of the vocabulary

## Functional Requirements

### FR-1: What the document holds

**Must:**

- hold the triples about the resource of the endpoint, about the URL of the document, and about every term;
- take the URL of the document from the public address of the domain, without a suffix or query string;
- let `foaf:primaryTopic` lead to the resource of the endpoint only. Terms keep their own `rdfs:isDefinedBy`.

**Must not:**

- add anything to a term that the data does not say.

### FR-2: Finding the terms

A term is a resource whose URI is the URL of the document, a `#`, and something after it, and that has at least one of these:

- `rdfs:isDefinedBy`, with the resource of the endpoint or the URL of the document as its value;
- one of the classes `rdfs:Class`, `rdfs:Datatype`, `rdf:Property`, `owl:Class`, `owl:ObjectProperty`, `owl:DatatypeProperty`, `owl:AnnotationProperty`, `sh:NodeShape` and `sh:PropertyShape`.

**Must not:**

- select by the start of the URI alone.

### FR-3: Everything else stays as it is

**Must:**

- treat the description like any other for the cache, entity tags, limits, and the location of a page in [another application](../009-html-elsewhere/spec.md);
- offer [lists in pages](../004-paged-lists/spec.md) for the resource of the endpoint, and not for its terms.

## Non-Functional Requirements

- **Performance:** the targets of NFR-PERF-01 hold for a vocabulary of 300 terms, next to 500,000 triples of other data. The query for the terms took 129 ms on Virtuoso in the first trial, where 100 ms is allowed. The [plan](plan.md#measured-performance) has what the finished query takes.
- **Stores:** the default queries give the same description on Fuseki and on Virtuoso, apart from labels that a store holds of itself. They are standard SPARQL 1.1.
- **Security:** the URL of the document is filled in as a term, never as text (NFR-SEC-04).

## Error Scenarios

| Scenario | Expected Behavior |
|---|---|
| The vocabulary does not exist | `404`, `not-found` |
| The term does not exist, but the vocabulary does | `200`, with the vocabulary. The server cannot know which term was meant |
| A resource with a `#` in its URI, without a listed class or `rdfs:isDefinedBy` | It is not in the description |
| Too many triples | `200`, marked as incomplete |
| The data source fails or is too slow | As for any description |
| A wrong value for `describes` | SPieGeL does not start, and says why |

## Questions and answers

Answered on 2026-12-31, all as proposed. While the plan was written, two things turned out differently, and are corrected here: the JSON-LD of question 7 concerns every tenant, and not only those with a context; and there is a form of the query that is fast enough on Virtuoso.

1. **How are the terms found?** **By `rdfs:isDefinedBy` or by their class, and then by the start of their URI.** This is the main part of [open question 47](../../analysis/06-open-questions.md#architecture-and-operations). The predecessor asks for `rdfs:isDefinedBy` only; the class is a safety net for terms that lack it, and costs next to nothing. The price: a term with neither is silently left out. Searching by the start of the URI alone finds everything, but reads the whole store.
2. **Which classes count?** **Those of RDFS, OWL and SHACL in FR-2.** `skos:Concept` is not among them, because a store can hold hundreds of thousands of concepts, which would all be looked at. Concepts with a `#` in their URI need `rdfs:isDefinedBy`, or a query of the domain's own.
3. **How deep do the definitions go?** **Three levels of blank nodes, as elsewhere, but with every list to its end.** The alternative is three levels without an exception, which cuts off a class made of more than a few others.
4. **What does a query of the domain's own get?** **`?document`, the URL of the document, next to `?resource`,** and only with this setting. An existing query that happens to use the name `?document` keeps its meaning. The variables of the path would be possible too, but nothing needs them yet.
5. **What is kept first at the ceiling?** **The ontology's own description, and then terms in no fixed order.** A vocabulary of 300 terms took about 1,700 triples, so the default ceiling of 10,000 leaves room for some 1,700 terms like these. A fixed order would make the store sort everything for each request. The price is that the last term can be cut in half; the description does say that it is incomplete.
6. **What about HTML?** **It stays as it is, because HTML is on hold.** The page then shows the ontology with all terms below it, but a link to a term opens the top of the page: FR-URI-03 also asks for an anchor per term, and FR-RA-05 for readable lists. Until HTML resumes, a domain can send people to another application. Browsers take the fragment along.
7. **Does each term get its own object in JSON-LD?** **Yes, for these endpoints.** The rule of [feature 003](../003-json-ld-with-a-context/spec.md) writes a resource inside the first one that refers to it. That suits one resource with its details, but in a vocabulary a developer looks for a term by its `id`. The document also gets smaller, because no term is repeated. It holds for tenants with and without a context, because both get the same structure. The price is one more rule in the shape of the JSON-LD.

## Changes to earlier decisions

Recorded there on 2026-12-31. What is built follows in the requirements when the feature is finished:

- **[Open question 47](../../analysis/06-open-questions.md#architecture-and-operations)** is answered by questions 1, 4 and 5.
- **[ADR 0031](../../adr/0031-configure-endpoints-by-kind.md), decision 4:** how the terms are found, and `?document`. "Every resource whose URI is that URL followed by `#`" becomes narrower.
- **[ADR 0032](../../adr/0032-configured-queries-define-a-description.md), decision 5:** the default queries for these endpoints, next to the one that exists.
- **[ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md):** the exception of question 7.
- **[Functional requirements](../../analysis/03-requirements/functional.md):** the second form of FR-URI-12 comes with this feature, and so does FR-URI-03 for RDF. For HTML, FR-URI-03 stayed open until [feature 014](../014-anchors-for-terms/spec.md).

## Out of Scope (Future Considerations)

- An anchor for each term in HTML (FR-URI-03), which came with [feature 014](../014-anchors-for-terms/spec.md), and readable class expressions (FR-RA-05).
- Terms that moved or were removed: a single term cannot have a `301` or `410`.
- A list of the vocabularies of a domain.
- Several versions of one vocabulary next to each other.
