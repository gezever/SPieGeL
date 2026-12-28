# Feature 004: Page through large properties

**Status:** Approved on 2026-12-28, with the proposed answers to the five [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-28
**Branch:** `004-paged-lists`

---

## Problem Statement

Some resources have thousands of values for one property: the members of a collection, the datasets of a catalogue, the narrower concepts of a concept. SPieGeL puts them all in the description, up to the ceiling of [feature 002](../002-cache-and-limits/spec.md#fr-4-the-ceiling-on-a-description). Above it, the description is marked as incomplete, and the rest cannot be reached at all. Which values are missing is not defined either.

Below the ceiling it works, but not well. Whoever wants the title of a catalogue downloads its 3,000 datasets with it.

This feature gives such a property a list of its own, in pages. The description keeps the first values and links to the list. The decisions behind it are mostly in [ADR 0015](../../adr/0015-paged-lists-as-resources.md); this spec states what the service must do, and [where it departs from that ADR](#changes-to-adr-0015).

## Goals

- Every value of a large property that is a resource can be reached, whatever their number, by following links.
- A description stays small, says which values it holds, and links to the rest.
- A page is Linked Data like a description: the same formats, headers, cache, limits and errors.
- A page can be shown as it is, because each member comes with its label and type.
- A domain declares a large property in one line, without writing a query.

## Non-Goals

- **Incoming relations** (`?_inverse`) and **counts** ([ADR 0015](../../adr/0015-paged-lists-as-resources.md), decisions 3 and 8): with the exploration of FR-HTML-05, in phase 2 ([question 1](#questions-and-answers)).
- **Lists that do not belong to one subject**, the endpoint kind `collection` (FR-EP-06, [open question 45](../../analysis/06-open-questions.md#architecture-and-operations)).
- **A query of the domain's own for a list**, for example for members that are found through another resource. A list in this feature holds the values of one property of one resource.
- **Searching, filtering and sorting** a list, or choosing the page size in the request.
- **Lists of texts, numbers or blank nodes.** Hydra's members are resources, and a blank node has no identity from one query to the next. Such values stay in the description (AC-2.4).
- **HTML**, and whether search engines may crawl the pages, which [ADR 0027](../../adr/0027-html-rendered-on-the-server.md) left open: feature 005.
- **A copy of a whole domain.** That is what SPARQL, a dump or an event stream is for (FR-RA-07).

## Users and Context

**Primary users:** harvesters that need all datasets of a catalogue or all members of a collection; web developers who show such a list in a table.

**Secondary users:** the Linked Data team, who declare the large properties; the interactive components of phase 2, which will load these pages ([ADR 0014](../../adr/0014-placement-of-linked-data-components.md)).

**Usage context:** a client starts at a description, sees that there is more, and follows links until there are none left. It should never have to build a URL itself.

**Terms:**

- a *large property* is one that the configuration declares as such;
- its *list* holds all its values for one resource that are IRIs, the *members*;
- a *page* is a part of the list, of at most the *page size*.

## An example

A collection with five members and a page size of 2. Its description, `GET /doc/collectie/dossier.ttl`, holds the first two and the link:

```turtle
<https://data.example.org/id/collectie/dossier>
  a skos:Collection ;
  skos:prefLabel "Dossiers"@nl ;
  skos:member <https://data.example.org/id/dossier/1> , <https://data.example.org/id/dossier/2> ;
  hydra:collection <https://data.example.org/doc/collectie/dossier?_property=skos:member> .

<https://data.example.org/doc/collectie/dossier?_property=skos:member>
  a hydra:Collection ;
  hydra:memberAssertion [
    hydra:subject <https://data.example.org/id/collectie/dossier> ;
    hydra:property skos:member
  ] .

# and the labels and types of both members, and the links between document and resource
```

The second page, `GET /doc/collectie/dossier.ttl?_property=skos:member&_page=2`:

```turtle
<https://data.example.org/doc/collectie/dossier?_property=skos:member>
  a hydra:Collection ;
  hydra:memberAssertion [
    hydra:subject <https://data.example.org/id/collectie/dossier> ;
    hydra:property skos:member
  ] ;
  hydra:member <https://data.example.org/id/dossier/3> , <https://data.example.org/id/dossier/4> ;
  hydra:view <https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=2> .

<https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=2>
  a hydra:PartialCollectionView ;
  hydra:first <https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=1> ;
  hydra:previous <https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=1> ;
  hydra:next <https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=3> .

<https://data.example.org/id/collectie/dossier>
  skos:member <https://data.example.org/id/dossier/3> , <https://data.example.org/id/dossier/4> .

<https://data.example.org/id/dossier/3> a ex:Dossier ; rdfs:label "Dossier 3"@nl .
<https://data.example.org/id/dossier/4> a ex:Dossier ; rdfs:label "Dossier 4"@nl .
```

The same page as JSON, for a domain whose context has the [terms for lists](#fr-4-lists-in-json-ld):

```json
{
  "@graph": [
    {
      "id": "https://data.example.org/doc/collectie/dossier?_property=skos:member",
      "type": ["Collection"],
      "memberAssertion": {
        "subject": { "id": "https://data.example.org/id/collectie/dossier" },
        "property": { "id": "http://www.w3.org/2004/02/skos/core#member" }
      },
      "member": [
        {
          "id": "https://data.example.org/id/dossier/3",
          "type": ["Dossier"],
          "label": { "nl": ["Dossier 3"] }
        },
        {
          "id": "https://data.example.org/id/dossier/4",
          "type": ["Dossier"],
          "label": { "nl": ["Dossier 4"] }
        }
      ],
      "view": {
        "id": "https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=2",
        "type": ["PartialCollectionView"],
        "first": { "id": "https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=1" },
        "previous": { "id": "https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=1" },
        "next": { "id": "https://data.example.org/doc/collectie/dossier?_property=skos:member&_page=3" }
      }
    },
    {
      "id": "https://data.example.org/id/collectie/dossier",
      "skos:member": [
        {
          "id": "https://data.example.org/id/dossier/3",
          "type": ["Dossier"],
          "label": { "nl": ["Dossier 3"] }
        },
        {
          "id": "https://data.example.org/id/dossier/4",
          "type": ["Dossier"],
          "label": { "nl": ["Dossier 4"] }
        }
      ]
    }
  ]
}
```

## User Stories

### Story 1: Get all values of a large property

**As a** harvester
**I want** to follow links from page to page
**So that** I get every value, however many there are

**Acceptance criteria:**

- [x] **AC-1.1** Given a large property with 250 IRIs as values and a page size of 100 When a client requests the list and follows `hydra:next` until there is none Then it has had three pages, of 100, 100 and 50 members, and every value exactly once
- [x] **AC-1.2** Given any page When it is read Then the list is a `hydra:Collection` with its `hydra:member`s, a `hydra:memberAssertion` with the resource and the property, and a `hydra:view` to the page; the page is a `hydra:PartialCollectionView` with `hydra:first`, with `hydra:previous` except on the first page, and with `hydra:next` except on the last
- [x] **AC-1.3** Given all pages of a list When their graphs are merged Then the result holds the triple of the data itself, such as `<…/id/collectie/dossier> skos:member <…/id/dossier/3>`, for every member
- [x] **AC-1.4** Given a list with exactly 100 or 200 members and a page size of 100 When its last page is requested Then it has 100 members and no `hydra:next`
- [x] **AC-1.5** Given the list without `_page`, and with `_page=1` When both are requested Then they return the same graph, in which the page is the URI with `_page=1`
- [x] **AC-1.6** Given one version of the data When the same page is requested on two nodes, or again after it has left the cache Then it holds the same members: they are divided over the pages in the order of their IRIs
- [x] **AC-1.7** Given a data source that returns the same value from two named graphs When the list is requested Then it is one member, on one page
- [x] **AC-1.8** Given a member with labels in several languages and a type When a page is requested Then it holds them all: `rdfs:label`, `skos:prefLabel`, `dct:title` and `rdf:type`, as for a linked resource in a description, and nothing else about the member
- [x] **AC-1.9** Given a page that does not exist, such as `_page=4` of three When it is requested Then the response is `404` with problem type `not-found`; the same holds for a list without members, whether or not the resource exists
- [x] **AC-1.10** Given `/id/collectie/dossier?_property=skos:member&_page=2` When it is requested Then `Location` is the same page under `/doc/`

### Story 2: See in the description that there is more

**As a** consumer of Linked Data
**I want** a description to hold the first values and say where the others are
**So that** it stays small, and I never take a part for the whole

**Acceptance criteria:**

- [x] **AC-2.1** Given an endpoint with SPieGeL's default queries, and a large property with more values than the page size When the description is requested Then it holds exactly the members of the first page, with their labels and types, and the link `hydra:collection` from the resource to the list, which has its `hydra:memberAssertion`
- [x] **AC-2.2** Given that endpoint, and a resource with as many values as the page size or fewer When the description is requested Then it holds all of them, and no link to a list. The list can still be requested
- [x] **AC-2.3** Given that endpoint, a ceiling of 10,000 triples and a resource with 50,000 members and little else When its description is requested Then it is complete, without the mark of [ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md), and no answer of the data source held more than one member above the page size
- [x] **AC-2.4** Given a large property that also has texts, numbers or blank nodes as values When the description is requested Then these are all in it, as before this feature; only the values that are IRIs are paged
- [x] **AC-2.5** Given a nested blank node or a linked resource with a property that is declared as large When the description is requested Then that property is treated as any other: only the values of the resource itself are paged
- [x] **AC-2.6** Given an endpoint with queries of its own When the description is requested Then it holds what those queries return, no more and no less, and a link to the list of each large property of which it holds a value that is an IRI
- [x] **AC-2.7** Given a resource that has several large properties When its description is requested Then each has its own first values and link, and SPieGeL sent at most one query more than without large properties

### Story 3: Show a list in a page

**As a** web developer
**I want** pages in the format and with the names that I know from descriptions
**So that** a table with "next" and "previous" takes a few lines of code

**Acceptance criteria:**

- [x] **AC-3.1** Given a page When it is requested with `Accept`, a format suffix or `_format`, in each format that the domain has Then it is returned in that format, with the same graph in each
- [x] **AC-3.2** Given a page in JSON-LD or JSON When it is read Then the first object in `@graph` is the list, with its members nested in the order of their IRIs, and the second is the resource; in all other places both have only their `id`
- [x] **AC-3.3** Given a context with the terms of [FR-4](#fr-4-lists-in-json-ld) When a page is read as JSON Then `data["@graph"][0].member` is always an array, and `data["@graph"][0].view.next` is an object with an `id`, or is not there
- [x] **AC-3.4** Given a domain without a context When a page is requested as JSON-LD Then it has the same structure with the names `hydra:member`, `hydra:view` and so on
- [x] **AC-3.5** Given the second of three pages When its headers are read Then `Link` has `rel="first"`, `rel="prev"` and `rel="next"`, each to that page in the same way as this one was requested: with the format suffix or `_format` if the request had it, and otherwise without
- [x] **AC-3.6** Given any page When its headers are read Then `rel="alternate"` and, where the format was negotiated, `Content-Location` lead to this same page in a format, such as `/doc/collectie/dossier.ttl?_property=skos:member&_page=2`

### Story 4: Page without harm to others

**As an** operator
**I want** pages to be cached and bounded like descriptions
**So that** a client that goes through a long list does not hinder anyone

**Acceptance criteria:**

- [x] **AC-4.1** Given a page was returned When it is requested again within one data version, in any format Then no query is sent
- [x] **AC-4.2** Given a page with an `ETag` When the client sends it in `If-None-Match` Then the response is `304` as for a description; the tags of two pages, of two lists and of a list and its description differ
- [x] **AC-4.3** Given a new data version, or another page size When a page is requested Then it is fetched again, with another `ETag`
- [x] **AC-4.4** Given a page that does not exist When it is requested twice within one data version Then the second response is `404` without a query
- [x] **AC-4.5** Given ten requests for the same page at the same time, and nothing stored When they are answered Then one query is sent
- [x] **AC-4.6** Given a client that pages quickly When its requests are counted Then each page counts as one request for a description, against the same limit
- [x] **AC-4.7** Given a data source that is slow, down or has a full queue When a page is requested Then the response is `504`, `502` or `503`, as for a description
- [x] **AC-4.8** Given a page whose labels bring it above the ceiling When it is requested Then it has all its members and its `hydra:next`, and only labels are missing; the page has the mark of an incomplete description, in the RDF and in the header

### Story 5: Declare a large property

**As a** member of the Linked Data team
**I want** to name the large properties of a domain in its configuration
**So that** they are paged without a query or a release

**Acceptance criteria:**

- [x] **AC-5.1** Given a prefix and a large property in the configuration of a domain When SPieGeL has started Then descriptions and lists behave as in Stories 1 and 2
- [x] **AC-5.2** Given a configuration of feature 003, unchanged When SPieGeL starts Then it starts, no property is paged, and every description is as it was
- [x] **AC-5.3** Given large properties in the shared defaults, on a domain and on an endpoint When one of them is used Then the most specific level that names any replaces the others as a whole; an empty list on an endpoint turns paging off there
- [x] **AC-5.4** Given a property with a prefix that is not configured, the same property twice, or a page size below 1, above the maximum or not below the ceiling When SPieGeL starts Then it refuses the configuration and names each violation
- [x] **AC-5.5** Given a prefix that means something else in the domain's JSON-LD context When SPieGeL starts Then it refuses the configuration, because one name would have two meanings
- [x] **AC-5.6** Given a domain with large properties whose context lacks one of the terms for lists When SPieGeL starts Then it starts, and the log names the missing terms once
- [x] **AC-5.7** Given a request with `_property` for a property that is not declared When it is answered Then the response is `404` with problem type `not-found`, and no query is sent
- [x] **AC-5.8** Given `_property` empty or more than once, `_page` that is not a whole number from 1, `_page` more than once, or `_page` without `_property` When the request is answered Then the response is `400` with problem type `invalid-request`, and no query is sent

## Functional Requirements

### FR-1: Lists and their URIs

**Must:**

- offer a list for each large property of a document endpoint, at the URI of the document with `?_property=` and the prefixed name, and its pages with `&_page=` and a number from 1;
- write these URIs in one way everywhere, whatever the order or the encoding of the parameters in the request, and always without a format in the RDF, so that a graph does not depend on the format;
- build them from the domain's `base`, like every URL ([ADR 0031](../../adr/0031-configure-endpoints-by-kind.md), decision 7);
- only compare the value of `_property` with the configured names. The query gets the IRI from the configuration, never text from the request (NFR-SEC-04).

**Must not:**

- promise that a page keeps its members when the data changes. Within one data version the pages fit together. For a domain without a data version, the pages of one list can come from different moments.

A property that is no longer declared takes its list with it: the URI then gives `404`. Its name includes the prefix, so a prefix that is used in a list is as public as the URI itself.

### FR-2: The content of a page

**Must:**

- hold the list, the page and the members as in AC-1.2, the triples of the data itself (AC-1.3), and the labels and types of the members (AC-1.8);
- order the members by IRI before dividing them, and hold each once;
- ask the data source for one member more than the page size, to know whether there is a next page, and leave that one out;
- use the data source of the endpoint, whatever the profile.

**Must not:**

- give a total, or a link to the last page: both need a count.

### FR-3: The description

**Must:**

- for the default queries: leave the values that are IRIs of each large property out of the query for the description, and add the first page's worth of them with one query for all large properties together;
- for an endpoint's own queries: change nothing in what they return ([ADR 0032](../../adr/0032-configured-queries-define-a-description.md)). Whoever writes them leaves a large property out or limits it;
- add the links to lists on top of the ceiling, like the other triples about the description itself. A description that has reached the ceiling can lack them, but has its mark;
- find out that a resource does not exist from all queries together, so that one that has only values of a large property is still described.

For a client, both cases come down to one rule: **where there is a link to a list, the description may not hold all values of that property.** Without a link, and without the mark of an incomplete description, nothing was left out by SPieGeL.

### FR-4: Lists in JSON-LD

Lists use the same mechanism as descriptions: the domain's context, and a prefixed name or full IRI for what it does not know ([feature 003](../003-json-ld-with-a-context/spec.md#fr-2-the-document)). A domain that wants short names adds these terms in a new version of its context:

```json
"hydra": "http://www.w3.org/ns/hydra/core#",
"Collection": "hydra:Collection",
"PartialCollectionView": "hydra:PartialCollectionView",
"collection": { "@id": "hydra:collection", "@type": "@id", "@container": "@set" },
"memberAssertion": { "@id": "hydra:memberAssertion", "@type": "@id" },
"subject": { "@id": "hydra:subject", "@type": "@id" },
"property": { "@id": "hydra:property", "@type": "@id" },
"member": { "@id": "hydra:member", "@type": "@id", "@container": "@set" },
"view": { "@id": "hydra:view", "@type": "@id" },
"first": { "@id": "hydra:first", "@type": "@id" },
"previous": { "@id": "hydra:previous", "@type": "@id" },
"next": { "@id": "hydra:next", "@type": "@id" }
```

**Must:**

- publish this fragment in the page on [JSON-LD contexts](../../json-ld-contexts.md);
- accept other names for the same terms, because a domain may already use a name such as `member` for something else, and a published name never changes its meaning.

### FR-5: Caching and limits

**Must:**

- store a page like a description, under the same versions, with the property and the page number in the key;
- make the prefixes, the large properties and the page sizes part of the configuration version;
- count a request for a page as one for a `document`, and send its query through the same queue ([feature 002](../002-cache-and-limits/spec.md#fr-5-bounded-queries-per-data-source));
- apply the ceiling to a page, and the time-out to its query.

### Settings

| Setting | Set per | Default |
|---|---|---|
| Prefixes: name and namespace | domain | none; the shared defaults are added to those of the domain, which win |
| Large properties: prefixed name, and page size | domain, endpoint | none |
| Page size, for properties without one | domain | 100, with a maximum of 1,000 |

What is set per domain can also be set under `spiegel.defaults`. The names are in the [plan](plan.md#settings); an example:

```yaml
spiegel:
  defaults:
    prefixes:
      dcat: http://www.w3.org/ns/dcat#
      skos: http://www.w3.org/2004/02/skos/core#
    large-properties:
      - property: skos:hasTopConcept
      - property: skos:narrower
      - property: skos:member
      - property: dcat:dataset
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      prefixes:
        org: http://www.w3.org/ns/org#
      large-properties:              # replaces those of the defaults
        - property: skos:member
        - property: org:hasMember
          page-size: 50
```

## Non-Functional Requirements

### Performance

- A stored page of 100 members is answered within 50 ms at the 95th percentile, in each format, and a `304` within 20 ms (NFR-PERF-01).
- SPieGeL adds at most 50 ms to the time of the data source for a page that is not stored, and for a description with large properties, at the 95th percentile.
- The time that a data source needs for a page grows with the length of the list, and with the page number, because it sorts before it skips. The plan measures the first, a middle and the last page of a list of 100,000 members on the local store, and records the result.

### Security

- Only declared properties can be listed, so a caller cannot make the data source sort whatever it likes.
- A list that is not declared, a resource that does not exist and a page beyond the last give the same `404` (NFR-SEC-07).

### Reliability

- A failed query for the first values fails the description, like any of its queries: a description without them, but without a mark, would be wrong.

### Compatibility

- Without large properties in the configuration, nothing changes, except that `_page` and `_property` now have a meaning. SPieGeL ignored them until now.
- Declaring a large property changes the descriptions that have many values of it: a client that needs them all has to follow the link.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Property not declared as large, or an unknown name | `404`, `not-found`, no query |
| No members, resource unknown, or page beyond the last | `404`, `not-found`; stored |
| `_page` is `0`, negative, not a number, repeated, or without `_property` | `400`, `invalid-request`, no query |
| `_property` empty or repeated | `400`, `invalid-request`, no query |
| Suffix and `_format` disagree | `400`, `invalid-request`, as for a description |
| Format not available | `406`, `not-acceptable`, as for a description |
| Data changes while a client is paging | each page is right for its own version; a member can be missed or seen twice |
| Data source too slow for a deep page | `504`, `source-timeout`; not stored |
| Page above the ceiling | `200`, marked as incomplete |
| Own queries fetch all values of a large property | the description holds them all, up to the ceiling, with a link to the list |
| Faulty prefix, property or page size | service refuses to start and names each violation |
| Data source that does not keep the order of a list | service refuses to start and names the data source |
| Data source that cannot be asked at the start whether it does | service starts, with a warning in the log |

## Questions and answers

Answered on 2026-12-28, all as proposed.

1. **Do incoming relations (`?_inverse`) and counts belong to this feature?** No. ADR 0015 decides them together with the lists of properties, but they serve FR-HTML-05, which is phase 2, while FR-RA-07 is phase 1. The list for one predicate would be a small addition. The overview of all predicates with their counts is not: it needs a bounded count per predicate and storage of its own.
2. **Page numbers or a cursor?** Page numbers, as in ADR 0015; [ADR 0027](../../adr/0027-html-rendered-on-the-server.md) had left this open. They give a "previous" link and numbered pages without extra queries. A cursor (`…&_after=<last IRI>`) does not slip when the data changes, and is faster on long lists, but can only go forward easily. The risk was in the store: Virtuoso refuses to sort more than 10,000 rows for an offset, which would stop a list at page 100. A trial on 2026-12-28 confirmed that limit, and found a query that avoids it ([plan](plan.md#what-was-tried)).
3. **Does a page repeat the triples of the data itself?** Yes (AC-1.3). A harvester then merges the pages and has the data, without knowing Hydra. The price is that JSON-LD and JSON name each member twice, so that a page is about twice as large. Without them, `hydra:memberAssertion` still says what the members are, but a client has to derive the triples from it.
4. **Which names do lists have in JSON?** Those of the domain's own context (FR-4). ADR 0015 wanted one fixed context for all lists, published by SPieGeL; the later [ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md) wanted the terms in the domain's context. One fixed context cannot hold the domain's names for labels and types, which a page needs too. The price is that a component that works for several domains cannot count on `member`, and has to look the name up in the context.
5. **Does SPieGeL ship large properties of its own?** No. ADR 0015 names some for the shared defaults, such as `skos:narrower` and `dcat:dataset`. If SPieGeL shipped them, every description in every domain would cost a second query, also where no property is ever large. The deployment declares them under `spiegel.defaults` instead, and the documentation gives the list of the example above.

## Changes to ADR 0015

Recorded there as an amendment:

- **A description links to its list with `hydra:collection`, not `hydra:view`** (decision 5). In Hydra, `hydra:collection` leads from a resource to a collection that is related to it, and `hydra:view` from a collection to one of its pages. `hydra:memberAssertion` says which property the list is of, because one resource can have several lists.
- **A member comes with its labels in all languages** (decision 6), not with one that SPieGeL chooses. That is the rule for all RDF (FR-HTML-12). HTML makes the choice, in feature 005.
- **Only values that are IRIs are paged,** and the others stay in the description.
- **No fixed context for lists** (decision 10, question 4).
- **No large properties in SPieGeL itself** (decision 4, question 5).

## Out of Scope (Future Considerations)

- Feature 005: HTML pages, with the first values, a link to the whole list, and the list as a page with a pager.
- Phase 2: incoming relations with bounded counts, the interactive components that load lists, and searching in them.
- Phase 2: the access level in the key of a stored page.
- Lists with a query of the domain's own, together with the endpoint kind `collection`.
- Terms for lists in the proposals of the context generator ([ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md)).
