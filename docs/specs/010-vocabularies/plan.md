# Implementation plan: Feature 010

**Status:** Carried out
**Date:** 2026-12-31
**Specification:** [Look up the terms of a vocabulary](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `010-vocabularies`, and one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

Most of the work is in the SPARQL adapter. The web adapter gets one rule for JSON-LD, and the configuration one setting. The core does not change.

## Design choices

Choices 2 to 4 and 8 rest on trials that were run on 2026-12-31. [What they showed](#what-was-tried) is below, and in the [specification](spec.md#what-was-tried).

### The queries

1. **A vocabulary is described with three queries, which run at the same time:** the default query for the resource of the endpoint, the same query for the URL of the document, and a new one for the terms. If the resource has the URL of the document, there are two. They use the pool as every description does, so one free place is enough.
2. **The new query first finds the terms,** by `rdfs:isDefinedBy` or by class, and then by the start of their URI. Only then does it fetch what they say. It leaves out the resource of the endpoint, which has a query of its own, so that its blank nodes do not come twice (AC-2.4).
3. **A level is "to the end of the list, and then one step that is not `rdf:rest`"**, written as the path `rdf:rest*/!rdf:rest`. The usual form, with a filter on the property, takes six times as long on Virtuoso. One path for all levels together is shorter still, but Virtuoso then leaves out parts of the answer.
4. **The query does not check that a term is an IRI.** The start of its URI already ensures that, and the check takes 55 ms on Virtuoso.
5. **Large properties are taken out of the query for the resource only.** Lists in pages are for that resource, not for the terms (FR-3).
6. **If a tenant has replaced the default queries, the terms still come from SPieGeL's query.** The tenant's queries then describe the resource and the document. They were written for one resource and know nothing of terms, so without this rule a vocabulary would have none, and nothing would say so. An endpoint with profiles of its own gets those queries, and nothing else.

### The ceiling

7. **The document and the terms are each read apart from the rest,** and added after the ontology, in that order and as far as there is room. So the ontology is there, whichever query is ready first (AC-4.3). A vocabulary that is being read can take three times the memory of the ceiling, and five times if it also has lists in pages. When there are too many terms, only their query stops. When the ontology alone is too large, all of them stop, and there are no terms.

### JSON-LD

8. **The writer is told how the URIs of the terms start.** Such a resource is never nested, just as the resource of the description is not nested in others today. The rule for "every other subject" then gives each term its own place. This holds for `application/json` too, and with and without a context.

### Configuration

9. **The setting is `describes`,** with the values `resource`, which is the default, and `document-and-fragments`. Spring reads it as one of two values, as it does `kind`, and its message names the endpoint and both values. On a redirect or SPARQL endpoint it is refused.
10. **`?document` is filled in by the same code as `?resource`,** with the same refusal inside a quoted text (NFR-SEC-04), and only on an endpoint with this setting.
11. **The setting is part of the configuration version, but only where it is used.** Entity tags of other tenants stay the same. For a tenant that starts to use it, they change once, as with any new endpoint.
12. **The core is not told.** ADR 0031 wanted the choice in the `Resource`. Both adapters know the endpoint and so the setting, and the core would only pass it on.

### Settings

```yaml
spiegel:
  tenants:
    example:
      endpoints:
        vocabulary:
          kind: document
          path: /ns/{model}
          resource: "{base}/id/ontology/{model}"
          describes: document-and-fragments    # optional; the default is resource
        ontology:
          kind: redirect
          path: /id/ontology/{model}
          location: /ns/{model}
```

## What turned out differently

- **The query has everything twice,** once for the terms with `rdfs:isDefinedBy` and once for those with a class (choice 2). The form that was planned took 22 ms on Virtuoso in the trial. With twenty more vocabularies in the store, the same query took over 200 ms: with both ways in one `SELECT`, Virtuoso seems to repeat the search for each level. Apart from each other, they take 47 ms there.
- **How long it takes depends on the terms of all vocabularies in the store,** because the classes have to be looked through. See [below](#measured-performance).
- **In JSON-LD, a linked resource outside the vocabulary has an object of its own too,** next to where it is nested. That is the present rule for whatever is not nested in the resource.
- **The core needed no change, and neither did the `Resource`,** as choice 12 says. The setting is in the configuration of both adapters.

## After the code review

A review in a fresh session found four points. All four were reproduced with a test before they were solved.

- **A URL with the text `$document` changed the query.** The resource was filled in first, and then the document, also within the URI of the resource. The answer was a `502` instead of a `404`, and a part of the URL ended up outside the IRI (NFR-SEC-04). Both are now filled in at once.
- **A list whose members have too many labels took the terms away,** although there was room for them. The description is now marked as incomplete after the terms are added.
- **A document with very many triples could push out the ontology,** because both were read into the same graph. The document now has a graph of its own (choice 7).
- **A class without a name, which is a blank node, could be there twice:** once from the query for the resource that has it, and once as the type of a linked resource. For a linked resource, such a type is now left out. This holds for every description with SPieGeL's default queries, and for the members of lists. It said nothing there, because what it stands for did not come along.

The changed queries were compared with the former ones on Fuseki and Virtuoso, with 26,000 terms in the store. Apart from those types, the answers are the same, and so is the time they take.

## Measured performance

Measured on 2026-12-31 on a laptop (Apple M5 Pro) that was also used for other things, on Fuseki 6.2 (TDB2) and Virtuoso 7, next to 500,000 triples of other data.

The query for the 300 terms of one vocabulary, by the number of terms of all vocabularies in the store. Medians:

| Terms in the store | Fuseki | Virtuoso |
|---|---|---|
| 8,000 | 27 ms | 47 ms |
| 26,000 | 39 ms | 113 ms |
| 26,000, for a vocabulary that does not exist | 14 ms | 92 ms |

NFR-PERF-01 allows 100 ms for one query at the 95th percentile. By these figures, that holds on Virtuoso up to some 20,000 terms in one store. The larger of the two published vocabularies has 234, and the twelve largest vocabularies in its store have some 800 together.

The whole request, with the executable jar on Java 27 and 26,000 terms in the store:

| Request | Fuseki, median and 95th percentile | Virtuoso, median and 95th percentile | Allowed |
|---|---|---|---|
| 300 terms, not stored | 44 and 57 ms | 135 and 182 ms | 150 and 500 ms |
| The same, from the cache, in Turtle | 1.3 and 1.6 ms | 1.0 and 1.1 ms | 95th percentile 50 ms |
| A vocabulary that does not exist | 17 and 19 ms | 106 and 108 ms | |

**The answers of the finished feature were compared with the calculation in Python once more,** through HTTP, on both stores, in Turtle, N-Triples, RDF/XML and JSON-LD, for vocabularies of 20 to 1,500 terms. All had exactly the expected graph. Virtuoso added a few labels and types of W3C terms, which it holds of itself. In JSON-LD each term had one object of its own.

## What was tried

This was tried before the plan was written.


On 2026-12-31, the query for the terms alone, on Fuseki 6.2 (TDB2) and Virtuoso 7, next to 500,000 triples of other data. The times are medians, with the labels of linked resources.

| Form of the query, for 300 terms | Fuseki | Virtuoso |
|---|---|---|
| Each level with a filter on the property | 17 ms | 130 ms |
| The levels below the second in a query within the query | 627 ms | 140 ms |
| One path for all levels | 23 ms | 248 ms, and a list of 31 was missing |
| Each level as `rdf:rest*/!rdf:rest` | 15 ms | 16 ms |
| The same, as complete as choices 2 and 3 ask, with a check for IRIs | 15 ms | 76 ms |
| **The same without that check: what this plan chooses** | **15 ms** | **22 ms** |
| What this plan chooses, for a vocabulary that does not exist | 3 ms | 8 ms |

**The answers were compared with a calculation in Python** that does not use SPARQL, for vocabularies with:

- lists in lists, blank nodes to five levels, and blank nodes that terms share;
- terms with only a class, only `rdfs:isDefinedBy`, or neither;
- `rdfs:isDefinedBy` that leads to the document instead of the ontology.

What this plan chooses gave exactly the expected graph on both stores. With the check for IRIs still in it, the query was also right for 1,500 terms, in 48 ms on Fuseki and 111 ms on Virtuoso.

## Steps

### 1. Find the terms of a vocabulary

- The new query, choices 1 to 5 and the ceiling of choice 7, in the SPARQL adapter.
- Tests: the vocabularies of the trial, as test data, with the expected graph calculated without SPARQL. One of them has random nesting with fixed seeds. A ceiling that the terms pass, and one that the ontology passes alone, with each of the queries as the slowest.

### 2. Configure it

- The setting, `?document`, and choices 6 and 9 to 12.
- Tests: every RDF format holds the same graph. An endpoint without the setting is compared with what it gave before: queries, body and entity tag.
- Criteria: Story 1, AC-2.1 to 2.4, AC-3.1 to 3.6, and Story 4.

### 3. Give each term its own object in JSON-LD

- Choice 8.
- Tests: a chain of subclasses, two classes that refer to each other, and a list of classes; a standard JSON-LD processor has to find the same triples; the present tests of the writer, unchanged.
- Criteria: AC-2.5.

### 4. Document and close

- A small vocabulary in the local example data, with a list of classes and a withdrawn term, and its two endpoints. Classes in that data get a label with it, so the other examples are looked at again: the local ceiling is 50 triples.
- The README, with the setting, what a term needs in order to be found, and `?document`. The API contract of this feature. The requirements of the specification.
- Measure with the executable jar, on Fuseki and Virtuoso, and compare with NFR-PERF-01. On both, compare the answers once more with the calculation.
- Tick the criteria, and run a code review in a fresh session.
- Criteria: AC-3.7.

## Which test proves what

| Criteria | Test |
|---|---|
| AC-1.1 to 1.6, AC-2.1 to 2.4, AC-3.1 to 3.4, AC-3.6, AC-4.1 to 4.4 | a new test over HTTP, with the stub store |
| AC-2.2, AC-2.4 and AC-4.3, in more detail | the tests of the SPARQL adapter |
| AC-2.5 | the tests of the JSON-LD writer, and once over HTTP |
| AC-3.5 | the tests of the configuration |
| AC-3.7 | by hand, with the local example data |

## Risks

- **A term without `rdfs:isDefinedBy` and without a listed class is left out,** and nothing says so. Before a vocabulary is published, somebody has to compare the number of terms. The README gives a query for it.
- **The automatic tests do not use Virtuoso,** because they run without Docker. That it gives the same answer is checked by hand in step 4. A later change to the query needs that check again, which a comment in the query says.
- **A blank node that the ontology and a term share becomes two,** because they come from two queries ([ADR 0032](../../adr/0032-configured-queries-define-a-description.md)). None was seen in the published vocabularies.
- **A document that the data describes, without an ontology or terms, gives `200`** with that description, and not `404`. That follows from FR-1.
