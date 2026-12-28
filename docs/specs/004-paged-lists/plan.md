# Implementation plan: Feature 004

**Status:** Carried out
**Date:** 2026-12-28
**Specification:** [Page through large properties](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `004-paged-lists`, and at least one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

- The **stub store** runs the queries with Jena, so it sorts and skips as a real store does. It gets a resource with 250 members, one with exactly 200, one with several large properties, and one whose large property also has texts and blank nodes.
- **What the stub cannot show is tried by hand** in step 5: Virtuoso, which has limits that Jena does not have.

## Design choices

Choices 1 to 4 rest on a trial that was run on 2026-12-28 with a list of 100,000 members, on Virtuoso 7.20.3243 and on Fuseki 6.2.0. [What it showed](#what-was-tried) is below. What outlives this plan is in [ADR 0015](../../adr/0015-paged-lists-as-resources.md), as amended.

### The queries

1. **The members are sorted in a subquery, and the limit and offset are outside it.** Virtuoso refuses to sort more than 10,000 rows for a limit with an offset, which a plain query reaches at page 100. In this form it gives every page. It costs Fuseki the advantage that it has on the first page of a plain query, 0.5 s instead of 0.06 s for 100,000 members. One form for all stores is worth that; the page is stored afterwards.
2. **They are sorted with `ORDER BY STR(?member)`.** In the trial, both stores then used the order of the code points. `ORDER BY ?member` gave the same order, but was slower on Virtuoso.
3. **One query fetches the first values of all large properties**, as a `UNION` of one such subquery per property. It runs next to the query for the description, in the pool as it is.
4. **The default query leaves the members out** with a filter on its first part: the value is not an IRI, or the property is not a large one. The other parts are about blank nodes and stay as they are. Without large properties, SPieGeL sends the query as it ships it, to the letter.
5. **The queries are made at the start**, from the configured IRIs, which are checked as IRIs there. For a request, SPieGeL only fills in the resource, as a term, and the offset, which it has calculated itself (NFR-SEC-04).
6. **The one member too many is found by SPieGeL**, as the greatest of the answer. It compares code points, because Java's own order of strings differs from that of the stores for some rare characters. It takes the member out together with its labels, unless something else in the answer refers to it. The first values are therefore read into a graph of their own, and added to the description after that.
7. **A page never loses a member to the ceiling, only labels.** The order in which a store sends triples is not defined, so an answer that is cut off says nothing about the next page. When that happens, SPieGeL asks once more, for the members alone, and fills the remaining room with the labels it already had. That needs a page size below the ceiling, which the start checks.

### The core

8. **A page is stored and fetched by the service that exists.** `GetResourceService` already fetches once, stores what was not found, and follows the version of the data. The key gets the property and the number of the page; everything else holds for a page as it does for a description.
9. **`Description` also says of which properties there is more** than its graph holds. The SPARQL adapter fills that in, because only it knows whether an endpoint has queries of its own: for the default queries and for a page it follows from choice 6, and for own queries from the presence of a value that is an IRI (AC-2.6).
10. **The web adapter makes the URIs of lists, and the core adds the triples with them.** The core knows no query parameters. `SpResource` therefore gets the lists of its endpoint: for each large property its IRI, the URI of the list, and the beginning of the URIs of its pages. The Hydra triples join the other ones that the core adds, on top of the ceiling.
11. **The core gives the graph the prefix `hydra`**, unless the answer uses that name for something else. Turtle and JSON-LD without a context need it for readable names.

### Serving

12. **The document controller answers lists too**, because they have the same path. Reading `_property` and `_page` is a class of its own, which gives a list, a problem, or nothing. After that, the format, the entity tag, `304` and the headers go the same way for both.
13. **`_page` is written as a number without a sign or leading zeros**, so that each page has one URI. A number that is too large to calculate with gives `404` without a query: no list is that long.
14. **The JSON-LD writer gets a list of objects to put first**, instead of one resource: for a page the list and then the resource. Each has only its `id` in all other places, as the resource has now. In those first objects, links are sorted by IRI, which AC-3.2 asks for.
15. **The links in the headers follow the request** (AC-3.5), and those in the RDF do not. A `304` has them only when the page is stored, as with the other links.

### Settings

```yaml
spiegel:
  defaults:
    page-size: 100                    # the default; at most 1,000
    prefixes:
      skos: http://www.w3.org/2004/02/skos/core#
    large-properties:
      - property: skos:member
  tenants:
    example:
      prefixes:
        org: http://www.w3.org/ns/org#
      large-properties:               # replaces those of the defaults
        - property: skos:member
        - property: org:hasMember
          page-size: 50
      endpoints:
        description:
          kind: document
          path: /doc/{concept}/{id}
          resource: "{base}/id/{concept}/{id}"
          large-properties: []        # none for this endpoint
```

- `page-size`, `prefixes` and `large-properties` exist under `defaults` and on a tenant; `large-properties` also on an endpoint.
- **A name has only letters, digits, `_`, `-` and `.`** after the prefix, and only letters, digits and `-` in it. It then never has to be encoded in a URL. A property with another name needs a prefix that covers more of its IRI.
- **An absent list and an empty one differ:** the first takes the list of the level above, the second turns paging off. A test holds Spring to that.

## Steps

### 1. The settings

The settings, the levels, and the checks at the start: unknown prefixes, names, IRIs, doubles, page sizes against the maximum and the ceiling, and prefixes against the JSON-LD context. The log names the terms for lists that a context lacks. The large properties become part of the configuration version. Nothing uses them yet.

**Proves:** AC-5.2, AC-5.4 to AC-5.6.

As built:

- What is wrong with an inherited list is reported for each tenant that uses it, and not under `defaults`, because the prefixes and the ceiling of the tenant decide it.
- The configuration version of a tenant without large properties stays what it was, so that its entity tags do not change by this feature alone.
- The prefixes are part of that version only as far as a large property uses them.

### 2. A page, from the data source to the core

The query for a page, the member too many, the second query at the ceiling, and the service with its key. Unit tests for what has many cases: the order of unusual characters, a list that ends exactly at a page, a member with two reasons to be there, and an answer that is cut off.

**Proves:** the rules behind Stories 1 and 4, not yet end to end.

As built:

- **Not every store sorts by code point.** Jena, and so Fuseki, compares the halves of UTF-16; the trial had no characters that show the difference. A member could then be on two pages and another on none. When the two orders disagree about which member is the one too many, SPieGeL asks for exactly the members of the page. That takes an IRI with an emoji or another character outside the basic plane, next to one from U+E000 on, so it hardly ever costs a query.
- The members too many of a page and of the first values are taken out by one class, `MemberSelection`.

### 3. Serve the pages

The parameters, the URIs, the triples in Hydra, the headers, the entity tags, and the writer with several first objects.

From here on, lists work for every declared property, while descriptions are still as they were.

**Proves:** AC-1.1 to AC-1.10, AC-3.1 to AC-3.6, AC-4.1 to AC-4.8, AC-5.7, AC-5.8.

As built:

- In JSON-LD, the links of the first objects are now in the order of their IRIs. This also holds for a description, so that its members come in the order of the list. Before, they had the order in which the data source gave them.
- The links to other pages in the `Link` header keep the format of the request. Those in the graph never have a format, because every format has the same graph.
- AC-1.7 has a test of the query against data that gives each value twice, and no end-to-end test, because the stub has no named graphs.

### 4. The description

The query for the first values, the default query without the members, and the links to the lists.

**Proves:** AC-2.1 to AC-2.7, AC-5.1, AC-5.3; and AC-5.2 again, by comparing the queries that are sent with those of feature 003.

As built:

- **The query for the first values sorts directly**, without the subquery of choice 1. It has no offset, and the trial showed that Virtuoso accepts that and that Fuseki is faster with it.
- An endpoint has SPieGeL's default queries if neither it nor its tenant has a profile that replaces them.
- For the rare characters of step 2, one more query can be needed for the first values too. That is the only exception to AC-2.7.

### 5. Closing

- **Measure**, with the result in this plan, as in [feature 002](../002-cache-and-limits/plan.md#measured-performance): a page of 100 members, stored and not stored, in Turtle, JSON-LD and JSON; a `304`; and a description with large properties. Then the first, a middle and the last page of 100,000 members on Fuseki.
- **By hand:** every story against Fuseki, and Stories 1 and 2 against Virtuoso with the list of the trial, past page 100.
- Run the tests on Java 21 as well.
- The development configuration and dataset get a collection with a large property and a small page size, and the local context a version `v1.1` with the terms for lists.
- Documentation: the fragment for lists in [JSON-LD contexts](../../json-ld-contexts.md), with how to find `member` and `next`; the recommended large properties for `spiegel.defaults`; the mark of an incomplete page in the [vocabulary](../../vocabulary.md); the API contract, the README, the glossary and the module structure.
- Tick the criteria, and run a code review in a fresh session.

**Proves:** the non-functional requirements.

As built:

- All 717 tests pass on Java 21 and on Java 27.
- Every story was followed by hand on the development dataset in Fuseki, and Stories 1 and 2 also with the list of the trial, on both stores. By following `next`, with pages of 1,000, each of its 100,000 members was found exactly once on both. The four members with the characters of step 2 were too, with pages of 2.
- What a store does with a limit on the size of a result was tried after all, and is no problem: see [the known limits](#known-limits).

### 6. After the code review

The review found four problems:

- **A `$` in the namespace of a large property** made every description with the default queries fail. It is now taken literally.
- **A copy of the shipped query as the tenant's own** gave another description under the same entity tag. Whether the query is SPieGeL's own is now part of the configuration version, for endpoints with large properties.
- **A store can lose the order of the subquery** of choice 1, **or sort in another order** than the two of step 2. Members would then be missing without an error. `ListOrderCheck` now asks each data source with large properties, at the start, for the four pages of a list of twelve IRIs. It uses the query for a page, with `VALUES` instead of the data. Fuseki 6.2.0 and Virtuoso 7 pass.

## Measured performance

Measured on 2026-12-28 with the executable jar on Java 21, limited to 2 processors and a heap of 1 GB, on a laptop (Apple M5 Pro), with a stub as data source on the same machine. Each row is 1,040 requests after a warm-up. Unlike in the earlier features, the rows of a table ran at the same time, together 160 requests per second, or 120 for the last three rows of stored pages. A page has 100 members, each with a type and two labels.

| Request | Median | 95th percentile | Required |
|---|---|---|---|
| Page, not stored: Turtle | 2.0 ms | 3.1 ms | 50 ms |
| JSON-LD | 1.8 ms | 2.8 ms | 50 ms |
| JSON | 1.8 ms | 2.6 ms | 50 ms |
| Page, stored: Turtle | 0.7 ms | 1.1 ms | 50 ms |
| JSON-LD | 0.7 ms | 1.1 ms | 50 ms |
| JSON | 0.7 ms | 1.3 ms | 50 ms |
| N-Triples | 0.9 ms | 2.0 ms | 50 ms |
| RDF/XML | 2.6 ms | 4.1 ms | 50 ms |
| RDF/JSON | 1.9 ms | 3.1 ms | 50 ms |
| `304` for a page | 0.4 ms | 0.8 ms | 20 ms |
| Description with three large properties of 100 members each, not stored: Turtle | 4.2 ms | 6.4 ms | 50 ms |
| The same, stored: Turtle | 1.4 ms | 2.3 ms | |
| JSON | 0.9 ms | 1.4 ms | |

The times of what is not stored include those of the stub, so SPieGeL adds less than this. All requirements are met.

With a real store, the time is that of the store. For the list of 100,000 members, not stored, the median of three pages:

| Pages of 100 members | Fuseki | Virtuoso |
|---|---|---|
| The first | 0.59 s | 0.16 s |
| In the middle | 0.54 s | 0.15 s |
| The last | 0.53 s | 0.15 s |
| Beyond the last (`404`), one request | 0.52 s | 0.17 s |
| The description, one request | 0.32 s | 0.08 s |

## What was tried

One resource with 100,000 IRIs as values of `skos:member`, in random order and some with unusual characters, plus one text and one blank node. Each member had two labels and a type. Both stores ran in Docker on a laptop (Apple M5 Pro), with their default settings. The times are medians of three to five requests, so they give an order of magnitude and no more.

| Question | Virtuoso | Fuseki |
|---|---|---|
| Plain query with `LIMIT 101`, first page | 0.06 s | 0.06 s |
| Plain query, page 100 and beyond | **refused**: "Sorted TOP clause specifies more then 10001 rows to sort. Only 10000 are allowed" | 0.5 s |
| Sorted in a subquery, first page, with labels | 0.13 s | 0.5 s |
| Sorted in a subquery, last page, with labels | 0.14 s | 0.6 s |
| All pages together, sorted in a subquery | each member exactly once, by code point | the same |
| First values of three properties in one query | 0.14 s | 0.5 s |
| Default query without the members | 6 ms, still with the text and the blank node | 0.14 s, the same |
| That query for a small resource, against the shipped one | 1 ms, was 1 ms | 5 ms, was 3 ms |
| A cursor instead of an offset, halfway | 0.06 s | 0.06 s |

With this query, the time hardly depends on the page: the store sorts the whole list each time. It depends on the length of the list.

**Page numbers therefore stay**, as the specification proposed. The cursor was faster, but the difference only matters for lists of this size, and it gives no way back.

## Known limits

- **The time for a page grows with the length of the list.** A list of a million members can take several seconds and reach the time-out, on every page that is not stored. A cursor is the way out, and changes only the URIs that clients follow.
- **A harvester that goes through a long list makes the store sort it once per page.** The pool and the limit per client bound that.
- **A store can have a limit on the size of a result**, such as `ResultSetMaxRows` in Virtuoso, which public endpoints often set. With that limit at 10,000, Virtuoso gave every page of the list of 100,000 members, so it does not count what a subquery sorts. A limit below the number of labels and types on one page would still cut off that page. Other stores have not been tried.
- **A description that reaches the ceiling can lack the link to a list**, because the other queries are stopped. If the labels of the first members alone take more than twice the ceiling, members can be missing as well. It has its mark, and the list can still be requested.
- **The check of the order at the start is a sample.** A store that keeps the order of twelve IRIs can still lose that of a long list. It is not repeated either: after a warning that a store could not be checked, only a restart checks it.
- **Which stores the domains use, and which properties are large in them**, has not been checked.

## Not in this plan

What the specification lists as a non-goal.
