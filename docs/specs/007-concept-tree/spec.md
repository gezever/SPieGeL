# Feature 007: The place of a concept in its hierarchy

**Status:** Draft, **on hold** since 2026-12-29: work on HTML waits until the core of the service is complete. The six [questions](#questions) wait for an answer
**Created:** 2026-12-29
**Branch:** none yet

---

## Problem Statement

A concept in a code list has a place: "Combustion plant" is a kind of "Installation", and has kinds of its own. The page of a concept ([feature 005](../005-html-pages/spec.md)) shows only the links to its direct neighbours, and only those that are stated on the concept itself. A visitor does not see where in the list they are, and has to click up step by step to find out.

The predecessor has a tree for this ("Browse code list"). It sends SPARQL queries from the browser, and shows nothing without JavaScript. SPieGeL has decided against both ([ADR 0015](../../adr/0015-paged-lists-as-resources.md), [ADR 0027](../../adr/0027-html-rendered-on-the-server.md)).

This feature shows the place of a concept on its page, and lets a visitor open other branches there. It covers the thesaurus part of FR-HTML-05.

## Goals

- A visitor sees at once where a concept stands: the way from the top of its concept scheme, and what is directly below it.
- With JavaScript, a visitor looks around in the tree without leaving the page. Without it, the same tree works by following links.
- No query is made in the browser. What the tree shows is Linked Data with a URL of its own, for any client.
- It works for a scheme of ten concepts and for one of a hundred thousand.

## Non-Goals

- **Other hierarchies**, such as the structure of a catalogue (`dcat:catalog`, `dcat:dataset`) or of classes ([question 1](#questions)).
- **Incoming relations and counts** (`?_inverse`), the other half of FR-HTML-05.
- **Searching in the tree**, moving through it by typing, or showing a whole scheme at once.
- **`skos:Collection`**: its members are a list, not a hierarchy, and [feature 004](../004-paged-lists/spec.md) pages them.
- **Correcting data.** A concept without a parent is a top of its own. The tree does not guess a place for it.

**Terms:**

- a concept is *below* another, its *parent*, if the data says so in either direction: `skos:broader` or `skos:narrower`. A top concept is below its scheme by `skos:topConceptOf` or `skos:hasTopConcept`;
- the *children* of a concept or scheme are all that are directly below it;
- a *path* is a way from a top, normally the scheme, down to the concept. A concept with two parents has at least two;
- the *hierarchy* of a concept is all its paths together with its children.

## An example

The page of "Stookinstallatie", as far as text can show it. What is a link is in brackets; `[+]` and the last line of each level need JavaScript or lead to another page.

```text
Plaats in de hiërarchie

[Soorten installaties]                       <- the concept scheme
  [Installatie]
    Stookinstallatie                         <- this page
      [+] [Gasinstallatie]                   <- its children, by name
          [Houtkachel]                       <- has nothing below it
      [+] [Stoomketel]
    [Toon alles onder "Installatie"]         <- the neighbours
  [Toon alles onder "Soorten installaties"]
```

## User Stories

### Story 1: See where a concept stands

**As a** visitor who arrives on a concept from elsewhere
**I want to** see what it is a kind of, and which kinds it has
**So that** I know whether this is the concept that I need

**Acceptance Criteria:**

- [ ] **AC-1.1** Given a concept three levels below its scheme When its page is shown Then it has the path from the scheme to the concept, with each level inside the one above it, and the children of the concept below it
- [ ] **AC-1.2** Given the page of a concept When its tree is read Then the concept itself is marked as the current one and is no link, and every other concept is a link with its name, chosen as on the rest of the page
- [ ] **AC-1.3** Given data with only `skos:broader`, only `skos:narrower`, or both When a tree is shown Then it is the same in all three cases, and each child is in it once. The same holds for `skos:topConceptOf` and `skos:hasTopConcept`
- [ ] **AC-1.4** Given a concept with two parents, or in two schemes When its page is shown Then every path is in the tree
- [ ] **AC-1.5** Given the page of a concept scheme When it is shown Then the tree has its top concepts
- [ ] **AC-1.6** Given data in which a concept is, through others, below itself When its page is shown Then the tree ends, and shows no concept twice on one path
- [ ] **AC-1.7** Given children with names in the language of the page When they are shown Then they are ordered by name as that language does, and those without a name come last, by IRI
- [ ] **AC-1.8** Given a resource that is no concept or scheme, or a concept without anything above or below it When its page is shown Then it has no tree

### Story 2: Look around in the tree

**As a** visitor
**I want to** open other branches where I am
**So that** I can compare concepts without losing my place

**Acceptance Criteria:**

- [ ] **AC-2.1** Given a browser with JavaScript and a concept in the tree that has children When the visitor opens it Then its children appear below it without a new page, and closing it hides them again
- [ ] **AC-2.2** Given a concept above the current one, which shows only the path When the visitor asks for all below it Then its other children appear in their place in the order, and the path stays open
- [ ] **AC-2.3** Given a concept without children When it is shown Then it has no button to open it
- [ ] **AC-2.4** Given a branch that was opened before When it is opened again on the same page Then nothing is requested
- [ ] **AC-2.5** Given a request for a branch that fails, is too slow or is refused with `429` When this happens Then the tree says so in words at that place, the rest keeps working, and the link of the concept still leads to its page
- [ ] **AC-2.6** Given a concept of another domain, or one with a hash URI When it is shown in the tree Then it is a link without a button

### Story 3: Use the tree, whoever and wherever you are

**As a** visitor with a screen reader, a keyboard, a phone or a browser without JavaScript
**I want to** find my way in the hierarchy like everybody else
**So that** the code lists are there for me too

**Acceptance Criteria:**

- [ ] **AC-3.1** Given a browser without JavaScript When the page of a concept is shown Then the tree of Story 1 is on it, every link works, and there are no buttons that do nothing
- [ ] **AC-3.2** Given a screen reader When it reads the tree Then it finds a named navigation with nested lists, hears which concept is the current one, and of each button what it opens and whether it is open
- [ ] **AC-3.3** Given only a keyboard When a branch is opened and closed Then this works with the usual keys of a button, and the focus stays where it was
- [ ] **AC-3.4** Given a page with a tree, closed and open When an automated check for WCAG 2.1 A and AA runs on it Then it finds nothing
- [ ] **AC-3.5** Given a screen of 320 pixels wide, and a concept ten levels deep When its page is shown Then nothing has to be scrolled sideways

### Story 4: Get the hierarchy as data

**As a** web developer
**I want to** request the hierarchy of a concept
**So that** I can show a tree in my own application

**Acceptance Criteria:**

- [ ] **AC-4.1** Given a concept When `/doc/concept/x?_hierarchy` is requested Then the response holds its paths and its children, each concept with its labels and type, and says of each child whether it has children itself
- [ ] **AC-4.2** Given that URL When it is requested in each format that the domain has Then the graph is the same in each. In HTML it is a page with the name of the concept, its tree and a link back to it, which asks search engines not to index it
- [ ] **AC-4.3** Given the page of a concept in HTML When its links are read Then one leads to the hierarchy as data, because the description in RDF does not hold it
- [ ] **AC-4.4** Given a hierarchy When its headers are read Then `ETag`, `Link`, `Vary`, `Content-Location` and `Cache-Control` follow the rules for a description
- [ ] **AC-4.5** Given `/id/concept/x?_hierarchy` When it is requested Then `Location` is the hierarchy under `/doc/`
- [ ] **AC-4.6** Given a resource that is no concept or scheme, or a domain that has not switched the hierarchy on When its hierarchy is requested Then the response is `404` with problem type `not-found`
- [ ] **AC-4.7** Given `_hierarchy` with a value, more than once, or together with `_property` or `_page` When the request is answered Then the response is `400` with problem type `invalid-request`, and no query is sent

### Story 5: Show trees without harm to others

**As an** operator
**I want** trees to be bounded and cached
**So that** a large code list does not slow down the service

**Acceptance Criteria:**

- [ ] **AC-5.1** Given a stored hierarchy When it is requested again within one data version, in any format or as part of the page of the concept Then no query is sent
- [ ] **AC-5.2** Given a concept or scheme with more children than the maximum When its tree is shown Then it has that maximum, and says that there are more. If the property is [declared as large](../004-paged-lists/spec.md), it links to the paged list
- [ ] **AC-5.3** Given a hierarchy with more levels or more concepts above it than the maximum When its tree is shown Then it stops there and says so. The RDF has the mark of an incomplete description
- [ ] **AC-5.4** Given a data source that fails or is too slow for the hierarchy only When the page of the concept is requested Then the page is shown without the tree, says so, and no client keeps it
- [ ] **AC-5.5** Given a domain that has not switched the hierarchy on When any page is requested Then no query is sent for it, and the page runs no script
- [ ] **AC-5.6** Given a visitor who opens branches When their requests are counted Then each counts like one for a description

## Functional Requirements

### FR-1: The hierarchy as data

**Must:**

- have a URI of its own: that of the document with `?_hierarchy`, built from the domain's `base`;
- merge both directions, as in AC-1.3, on the server;
- go through the same cache, queue, time-out, limits and errors as a description, with an entry of its own;
- bind the resource into its queries as a term, never as text (NFR-SEC-04);
- use terms of SKOS for everything that SKOS can say. For "has children" it uses a term of [SPieGeL's vocabulary](../../vocabulary.md), which the plan proposes.

**Must not:**

- add the hierarchy to the description. The RDF of a concept stays as it is.

### FR-2: The tree on the page

**Must:**

- be written by the server, as nested lists of links with a heading, next to the properties on a wide screen and below them on a narrow one;
- leave the properties as they are: `skos:broader` and `skos:narrower` stay among them;
- appear only if the description says that the resource is a `skos:Concept` or `skos:ConceptScheme`, so that other pages cost no query.

### FR-3: The script

**Must:**

- be a small file of SPieGeL's own, without a library, served like the stylesheet, and only on pages with a tree;
- add the buttons itself, so that without it there are none;
- open a branch by requesting the hierarchy of that concept in HTML, and take its children from there ([question 3](#questions)).

**Must not:**

- build a query, choose a label or a language, or sort.

### Settings

| Setting | Set per | Default |
|---|---|---|
| Which hierarchies are shown; for now only `skos` | domain, and shared for all | none |
| Most children of one concept | domain, and shared for all | 200 |

The plan decides the names; an example:

```yaml
spiegel:
  tenants:
    example:
      base: https://data.example.org
      hierarchies: [skos]
```

The bounds on the way up are fixed: 20 levels and 500 concepts.

## Non-Functional Requirements

### Performance

- A page with a stored hierarchy keeps to the times of feature 005.
- A hierarchy that is not stored costs at most two queries, sent at the same time as those for the description where that is possible.
- The script is at most 5 kB, before compression.

### Security

- The policy of a page with a tree allows scripts and requests only from the domain itself: `script-src 'self'` and `connect-src 'self'`. All else stays forbidden (NFR-UI-03).
- What the script puts on the page comes from SPieGeL's own HTML, in which all data is encoded (NFR-SEC-05).

### Compatibility

- A configuration of feature 005 still works and gives the same pages.
- This feature does not need [feature 006](../006-house-style/spec.md). With it, the tree gets the look of Flux.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Data source fails for the hierarchy only | page without the tree, with a notice, not kept by any client |
| Data source fails when `?_hierarchy` is requested | `502`, `503` or `504`, as for a description |
| A branch cannot be loaded | message at that place in the tree; links keep working |
| Concept that is below itself | tree that ends at the repetition |
| More children, levels or parents than the maximum | tree that says that there are more |
| Name of a hierarchy that SPieGeL does not know | service refuses to start and names each violation |

## What has to be tried first

- **The query for the way up**, on Virtuoso and Fuseki. It follows `skos:broader` and `skos:narrower` together over any number of levels. The predecessor follows only `skos:broader`. If a store cannot do it well, the alternative is a query per level, which changes the bound of two queries.
- **The children of a large scheme**, with their labels and whether each has children, for a scheme with 100,000 concepts.

## Questions

1. **Only concept schemes, or also catalogues?** Proposal: **only SKOS**. A tree of datasets needs the same mechanism with other properties, but its data has other shapes, such as datasets in several catalogues and versions of a dataset. The setting is a list, so that `dcat` can be added.
2. **What does the tree show at first?** Proposal: **the paths and the children, not the neighbours**. Neighbours on every level can be hundreds of concepts, of which a visitor needs few. They are one click away.
3. **What does the script request: HTML or JSON-LD?** Proposal: **HTML**. The server then chooses labels, languages and order in one place, and the script stays small, without a front-end build. ADR 0015 has components read JSON-LD. That stays available, for the applications of others.
4. **A list of its own (`?_hierarchy`), or the paged lists of ADR 0015?** Proposal: **of its own**. ADR 0015 foresaw `?_property=skos:narrower` for the tree. That list misses the children that are stated only by `skos:broader`, says nothing about the way up or about children of children, and is ordered by IRI. Merging it with a second list, `?_inverse=skos:broader`, cannot be done page by page. The price is one more kind of resource in the service.
5. **What if a concept has more than 200 children?** Proposal: **show 200 and say that there are more**, with a link to the paged list where there is one. The tree sorts by name, and it can only do that with all children at hand. The first 200 are then those with the lowest IRIs. The alternative, pages in the tree, makes it no easier to find something in a level of a thousand; searching would.
6. **An expandable tree, or the drilldown of Flux (`vl-cascader`)?** Proposal: **a tree of nested lists**. The drilldown shows one level at a time, so not the place in the whole, and nothing without JavaScript. This would answer the part of [open question 39](../../analysis/06-open-questions.md#front-end) about concept schemes, which is still with the Flux team.

## Changes to earlier decisions

To be recorded there once this specification is approved:

- **[ADR 0015](../../adr/0015-paged-lists-as-resources.md), decisions 1, 3 and 4:** the hierarchy has a list of its own, `?_hierarchy`, and SPieGeL's own script reads it as HTML.
- **[ADR 0014](../../adr/0014-placement-of-linked-data-components.md), decision 2:** the hierarchy is written by the server with a small script, and is no layer on `vl-cascader`.
- **[ADR 0027](../../adr/0027-html-rendered-on-the-server.md):** without JavaScript, the hierarchy is a tree of links and not only a link to a list. A page may show data that is not in its own RDF, if the page links to that data as RDF.
- **[Feature 005](../005-html-pages/spec.md), AC-7.5:** a page with a tree runs one script of SPieGeL's own.

## Out of Scope (Future Considerations)

- The rest of FR-HTML-05: incoming relations with counts, the structure of catalogues, and tables that load more.
- Searching in a concept scheme (FR-SRCH-01).
- The number of concepts below each concept.
