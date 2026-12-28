# Feature 005: HTML pages for people

**Status:** Approved on 2026-12-28, with the proposed answers to the six [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-28
**Branch:** `005-html-pages`

---

## Problem Statement

Whoever opens a URI of a domain in a browser gets a Turtle document. That serves programs, not the policy officer, researcher or citizen who followed a link from a report, a map or a search engine. For them, the data that SPieGeL publishes does not exist yet.

This feature gives every resource a readable page at the same URI, without any configuration. It also gives the paged lists of [feature 004](../004-paged-lists/spec.md) and the errors a page of their own. HTML is one more format of the same description ([ADR 0027](../../adr/0027-html-rendered-on-the-server.md)): it goes through the same cache, limits and headers, and cannot show other data than the RDF.

## Goals

- Every resource has a readable page: its name as the title, its properties with their labels, and links that can be followed.
- A person who clicks from resource to resource never lands on raw RDF or JSON, also when something goes wrong.
- A program that asks for RDF gets what it got before.
- A page works for everybody: with a keyboard, with a screen reader, on a phone and without JavaScript.
- A program that does get the page can find the data in it.

## Non-Goals

- **The components of Flux, and the global header and footer of the Flemish Government** (NFR-UI-01): the next feature, together with the front-end build that they need ([question 1](#questions-and-answers)).
- **The front page** of a domain, with its content blocks (FR-HTML-02, FR-HTML-09), **the sitemap, `robots.txt`, schema.org and Open Graph** (FR-HTML-16, FR-HTML-17), and **the licence and the dataset description** (FR-META-01, FR-META-02): later features of phase 1.
- **Choosing a language on the page** (`?lang=`, `Accept-Language`; FR-HTML-12): phase 2. A domain has one order of languages for all its visitors.
- **Layouts per kind of resource, maps, images, trees and incoming relations** (FR-HTML-03, FR-HTML-05 to FR-HTML-07, FR-HTML-14): phase 2.
- **The tool that extracts labels from external vocabularies** ([ADR 0021](../../adr/0021-labels-of-external-vocabularies.md), decision 5): with `spiegel-tools`. This feature reads the files that it will write; until then, somebody writes them.
- **A lighter or richer profile for HTML** (FR-CN-03): phase 2.

**Usage context:** a visitor arrives from elsewhere, on one page in the middle of the data, and does not know what RDF is. The page has to say what this is, and where one can go from here.

**Terms:**

- the *name* of a resource or property is the text that a page shows for it;
- the *languages* of a domain are the order in which it prefers labels, such as Dutch, then English;
- a *label file* is a Turtle file in the configuration with labels of properties and classes.

## An example

The page of an organisation, for a domain with the languages Dutch and English, as far as text can show it. Everything underlined on the page is written here as `[link]`.

```text
Voorbeelddomein

Voorbeeldbedrijf                                            <- the title, and an h1
https://data.example.org/id/organisatie/42                  <- the URI of the thing

type                 [Organisatie]
label                Voorbeeldbedrijf (nl)
                     Example company (en)
aangemaakt op        2026-01-15
adres                straat       Voorbeeldstraat           <- a nested blank node
                     huisnummer   1
exploiteert          [Stookinstallatie]
                     [Waterzuivering]
ex:oppervlakte       1250                                   <- a property without a label
lid                  [Dossier 1]
                     [Dossier 2]
                     [Alle waarden van "lid"]               <- to the paged list

Deze gegevens in een ander formaat
[Turtle] [JSON-LD] [JSON] [N-Triples] [RDF/XML] [RDF/JSON]
```

Its `<head>`:

```html
<title>Voorbeeldbedrijf - Voorbeelddomein</title>
<link rel="canonical" href="https://data.example.org/doc/organisatie/42">
<link rel="alternate" type="text/turtle" href="https://data.example.org/doc/organisatie/42.ttl">
<!-- and one for each other format -->
<script type="application/ld+json">{"@context": "https://data.example.org/context/v1.0.jsonld", "@graph": […]}</script>
```

## User Stories

### Story 1: Read about a resource

**As a** visitor
**I want to** open the URI of a thing in my browser and read what it is
**So that** I can use the data without knowing RDF

**Acceptance Criteria:**

- [x] **AC-1.1** Given a resource and a domain without any setting for HTML When a browser opens its `/id/` or `/doc/` URI Then it gets an HTML page with the name of the resource as `<h1>` and in `<title>`, and the URI of the resource as text
- [x] **AC-1.2** Given a description When its page is read Then every triple about the resource that the RDF formats hold is on it: each property once, with all its values, except the links that SPieGeL itself added
- [x] **AC-1.3** Given a text with a language, a text without one, a number, a date and a value with an unknown datatype When they are shown Then each is shown as it is in the data, a text with its language, and a value with its datatype unless that is a plain string or one that speaks for itself, such as a number or a date
- [x] **AC-1.4** Given nested blank nodes When the page is shown Then each is shown inside the value that holds it, as deep as the description goes. One that refers back to itself does not repeat without end
- [x] **AC-1.5** Given a description that also has statements about other resources, such as those of an endpoint with queries of its own When the page is shown Then these follow in a section per resource, after the resource itself. The label and type of a linked resource, or of a property that the description uses, do not get a section
- [x] **AC-1.6** Given an incomplete description When its page is shown Then a notice at the top says in words that data is missing. A page of a list that leaves out labels or types has it too
- [x] **AC-1.7** Given the same description twice, from different nodes or in another order When its page is made Then the properties and values are in the same order: type and names first, then the others by name; values by name, and numbers by size

### Story 2: Understand names and follow links

**As a** visitor
**I want to** see words instead of URIs, and click on them
**So that** I can find my way through the data

**Acceptance Criteria:**

- [x] **AC-2.1** Given a linked resource with labels in several languages When the page is shown Then its link has the label in the first language of the domain that it has, then one without a language, then any other. Among labels in that language, `skos:prefLabel` comes before `rdfs:label` and `dct:title`
- [x] **AC-2.2** Given a linked resource without a label When the page is shown Then its link has the full IRI as text. A link is never empty, also if the label is
- [x] **AC-2.3** Given a property When it is shown Then it has its label from the data source of the domain, or else from a label file, or else its prefixed name, or else its full IRI, and links to its IRI
- [x] **AC-2.4** Given a linked resource of the domain When a visitor clicks it Then the browser asks for the IRI itself, and ends on its page through the redirect
- [x] **AC-2.5** Given a value that is an IRI with another scheme than `http` or `https`, such as `urn:` or `javascript:` When it is shown Then it is text and not a link
- [x] **AC-2.6** Given a data source that does not answer the question for labels of properties When a page is requested whose description is stored Then the page is shown with the names that are known, and no client keeps it: the next request can have the labels
- [x] **AC-2.7** Given a data version When a hundred pages with the same properties are requested Then the data source is asked for the label of each property at most once

### Story 3: Keep the RDF for programs

**As a** harvester or web developer
**I want to** get the format that I ask for, as before
**So that** pages for people do not break my program

**Acceptance Criteria:**

- [x] **AC-3.1** Given a request without `Accept`, or with only `*/*` When a description is requested Then the response is HTML (FR-CN-08). Until now it was Turtle
- [x] **AC-3.2** Given the `Accept` header of Chrome, Firefox or Safari When a description is requested Then the response is HTML. Given that of Jena, RDFLib or a request for any single RDF format Then the response is what it was before this feature
- [x] **AC-3.3** Given `/doc/x.html`, `/id/x.html` or `?_format=html` When it is requested Then the format is HTML, and all rules for suffixes and `_format` hold
- [x] **AC-3.4** Given a response in any format When its headers are read Then `Link` with `rel="alternate"` names HTML too, and those of a page name all others
- [x] **AC-3.5** Given a page When its `ETag` is sent back Then the response is `304` with an empty body, without a query. The tag differs from those of the other formats, and changes with the data, the languages and the label files
- [x] **AC-3.6** Given a description that is stored When it is requested as HTML after Turtle Then no query for the description is sent
- [x] **AC-3.7** Given a description that one of the RDF formats cannot express When it is requested as HTML Then the page shows it

### Story 4: Go through a long list

**As a** visitor
**I want to** go through all members of a collection
**So that** I can find the one that I need

**Acceptance Criteria:**

- [x] **AC-4.1** Given a large property with more values than the description holds When the page of the resource is shown Then the last of its values is a link to the list
- [x] **AC-4.2** Given `?_property=…&_page=2` When a browser requests it Then it gets a page with the name of the resource, which links back to it, the name of the property, the number of the page, the members as links with their names and types, and links to the first, the previous and the next page, as far as these exist
- [x] **AC-4.3** Given a list page When it is shown Then its members are in the order of their IRIs, as in JSON-LD, because that is how they are divided over the pages
- [x] **AC-4.4** Given a list page When its `<head>` is read Then its canonical URL is that of the page itself, without a format, and it asks search engines not to index it ([question 5](#questions-and-answers))

### Story 5: Understand what went wrong

**As a** visitor
**I want to** read in plain words that something does not exist or does not work
**So that** I know whether to try again, look elsewhere or report it

**Acceptance Criteria:**

- [x] **AC-5.1** Given a URL that does not exist When a browser opens it Then it gets a `404` with a page in the language of the domain, which does not say why. Without a domain, the page is in English
- [x] **AC-5.2** Given each other error of [ADR 0016](../../adr/0016-problem-details-for-errors.md) When a client gets it that would have got HTML Then the response has the same status and headers as now, and a page that says in words what happened, whether it helps to try again, and the identifier of the request
- [x] **AC-5.3** Given a client that asked for another format, by `Accept`, suffix or `_format` When an error occurs Then it gets `application/problem+json`, as before
- [x] **AC-5.4** Given a request whose path, parameters or `Accept` header hold HTML or a script When the error page is shown Then nothing of the request is in it
- [x] **AC-5.5** Given an error while a page is being made When the response is sent Then it is a whole error page with status `500`, and never half a page with status `200`

### Story 6: Find the data in the page

**As a** script, browser extension or search engine
**I want to** find the data and the links in the HTML
**So that** I do not have to interpret the visible text

**Acceptance Criteria:**

- [x] **AC-6.1** Given a page When its `<head>` is read Then it has the canonical URL, which is the URI of the document without a format, and a `<link rel="alternate">` with its type for each other format
- [x] **AC-6.2** Given a page When its block of type `application/ld+json` is read Then that is the document that the `.jsonld` URL gives
- [x] **AC-6.3** Given data with `</script>`, `<!--` or quotes in a text When the page is read by a browser Then the block ends where it should, and holds the text unchanged
- [x] **AC-6.4** Given a description that JSON-LD cannot express When its page is made Then the page has no such block and no link to JSON-LD, and is otherwise whole

### Story 7: Use the page, whoever and wherever you are

**As a** visitor with a screen reader, a keyboard, a phone, or a browser without JavaScript
**I want to** use the page like everybody else
**So that** the data of the government is there for me too

**Acceptance Criteria:**

- [x] **AC-7.1** Given a page of a resource, a list or an error When an automated check for WCAG 2.1 A and AA runs on it Then it finds nothing
- [x] **AC-7.2** Given a page When it is used with only a keyboard Then every link can be reached and seen to be reached, and the first one skips to the content
- [x] **AC-7.3** Given a text or label in another language than the page When its markup is read Then it has its own `lang`
- [x] **AC-7.4** Given a screen of 320 pixels wide, and a long IRI or text When the page is shown Then nothing has to be scrolled sideways
- [x] **AC-7.5** Given a page When it is loaded Then the browser asks nothing from another host and runs no script, and the `Content-Security-Policy` allows neither
- [x] **AC-7.6** Given data that holds HTML, a script or an attribute with a quote, in a label, a text, a language, a datatype or an IRI When it is shown Then it is visible as text and nothing of it runs

### Story 8: Configure the pages of a domain

**As an** administrator of a domain
**I want to** set the name and the languages of my domain, and add labels
**So that** the pages speak the language of my visitors

**Acceptance Criteria:**

- [x] **AC-8.1** Given a configuration of feature 004, unchanged When SPieGeL starts Then it starts, and every document has a page, with the host name as the name of the domain, and the languages Dutch and then English
- [x] **AC-8.2** Given the languages of a domain When a page is shown Then the texts of SPieGeL itself are in the first of them that SPieGeL speaks, which are Dutch and English, and otherwise in English. `<html lang>` and `Content-Language` say which
- [x] **AC-8.3** Given a name for the domain, per language or as one text When a page is shown Then the name is at the top and in the title
- [x] **AC-8.4** Given label files in the shared defaults and in a domain When a property has a label in both Then that of the domain wins. Labels from files are not in any RDF response
- [x] **AC-8.5** Given a label file that cannot be read or is not Turtle, or a language that is not a valid tag When SPieGeL starts Then it refuses the configuration and names each violation

## Functional Requirements

### FR-1: HTML as a format

**Must:**

- offer HTML for every document endpoint and every paged list, with the suffix `.html` and `_format=html`;
- put HTML first in SPieGeL's own order of preference, before Turtle, so that it is also the default;
- send it as `text/html;charset=UTF-8`, with the headers of the other formats, and with `Content-Language`;
- count a request for a page like one for any format, and take the description from the same cache entry.

**Must not:**

- look at `User-Agent`;
- offer `application/xhtml+xml`. A browser that asks for it also asks for HTML.

An identifier that ends in `.html` is now read as an identifier with a format, as already happens with `.ttl`.

### FR-2: The page of a resource

**Must:**

- hold, in this order: the name of the domain, the name and the URI of the resource, a notice if the description is incomplete, its properties, the other subjects of the description, and the links to the other formats;
- show properties and values as a description list, with a nested one for a blank node;
- leave out only what SPieGeL has added itself: the links between the resource and its document, and the triples about lists and incompleteness. The page has these as links and as a notice;
- show a value that no other rule covers, such as a statement about a statement, as text.

**Must not:**

- shorten texts or leave out values without saying so;
- make a link of a text that looks like a URL, or show HTML in the data as HTML.

### FR-3: Names

The name of a resource that is the subject or a value comes from the description. If the description is incomplete and the name of its subject is among what is missing, it comes from the data source. The name of a property comes from, in this order:

1. the description itself;
2. the data source of the domain;
3. the label files of the domain, and then the shared ones;
4. its prefixed name, with the prefixes of the configuration, then those of the JSON-LD context, then those of the answer of the data source;
5. its full IRI.

**Must, for the data source:**

- ask with one query for all properties of a page whose label is not known yet, through the queue and the time-out of that data source;
- store the answer per property and data version, also when there is no label;
- fetch these labels only for HTML, and never add them to a description. RDF responses do not change.

### FR-4: Error pages

**Must:**

- choose between a page and `application/problem+json` with the negotiation of descriptions: a client that would have got HTML gets a page. That includes a client without `Accept`;
- use `application/problem+json` if `Accept` cannot be read;
- have a text per kind of problem, in Dutch and English, that a visitor understands;
- keep the status and the headers of now, such as `Retry-After` and `Cache-Control`.

### FR-5: Safety

**Must:**

- encode everything from the data or the configuration for the place where it is written (NFR-SEC-05);
- send with every page a `Content-Security-Policy` that starts from `default-src 'none'` and allows only the stylesheet and images of SPieGeL itself; and no `unsafe-inline`;
- serve that stylesheet from the domain's own `base`, under a path that belongs to SPieGeL and that no endpoint may take, with a name that changes with its content, so that browsers can keep it for a year.

### Settings

| Setting | Set per | Default |
|---|---|---|
| Name: one text, or one per language | domain | the host name of its `base` |
| Languages, in order of preference | domain | Dutch, English |
| Label files: a folder | domain, and shared for all | none |

What is set per domain can also be set under `spiegel.defaults`. The plan decides the names; an example:

```yaml
spiegel:
  defaults:
    languages: [nl, en]
    labels: file:/etc/spiegel/labels/
  tenants:
    example:
      name: { nl: Voorbeelddomein, en: Example domain }
      base: https://data.example.org
      default-data-source: store
```

## Non-Functional Requirements

### Performance

- A page of a stored description of 1,000 triples is answered within 50 ms at the 95th percentile (NFR-PERF-01), and a `304` within 20 ms.
- For a description that is not stored, SPieGeL adds at most 50 ms at the 95th percentile to the time of the data source, once the labels of its properties are known.
- A page at the ceiling of 10,000 triples is made within the bounds on memory of feature 002. The plan measures its size and time, because the page holds the data twice: as text and as JSON-LD.

### Security

- An error page and a `404` say no more than the JSON does (NFR-SEC-07).
- SPieGeL fetches nothing from the web to make a page (NFR-SEC-06).

### Compatibility

- **A client without an `Accept` header, or with `*/*`, now gets HTML.** Among these are `curl`, and `fetch` in JavaScript. SPieGeL has not been released yet, and feature 001 announced it.
- All entity tags of the RDF formats stay valid, except once with the upgrade itself.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Resource, list or page of a list does not exist | `404`, as a page or as `application/problem+json` |
| Unknown `_format` or suffix and `_format` that disagree, in a browser | `406` or `400`, as a page |
| Client over its limit | `429` with `Retry-After`, as a page that says how long to wait |
| Data source fails, is busy or too slow, description not stored | `502`, `503` or `504`, as a page |
| Data source fails for the labels of properties only | `200`, with prefixed names, not kept by any client |
| Description cannot be expressed in JSON-LD | page without the embedded block |
| Resource without any label | page with its IRI as title |
| Error before the domain is known | page in English, without a domain name |
| Failure while the page is being made | `500` as a whole error page |
| Faulty language or label file in the configuration | service refuses to start and names each violation |

## Questions and answers

Answered on 2026-12-28, all as proposed.

1. **Does this feature bring in Flux?** **Not yet.** The pages get plain, semantic HTML with a small stylesheet of SPieGeL's own. Flux follows as the next feature, with the global header and footer.
    - Its packages are not on the public npm registry, and [Flux's own recipe](https://github.com/milieuinfo/flux-web-components/blob/develop-v2/apps/storybook/docs/g_recepten/artifactory-configuratie.mdx) asks for a personal token. If this feature needed them, nobody outside the department could build SPieGeL.
    - Its fonts and the global header come from other hosts. Without them, the security policy can forbid everything from elsewhere.
    - `<vl-properties>` turns its children into a list in the browser. Without JavaScript they have no meaning for a screen reader. Whether SPieGeL uses that tag or only the styles of Flux deserves a trial first.

    The price is that NFR-UI-01, a *must*, is not met after this feature, that the pages do not have the house style yet, and that the markup may change once more. The alternative was to do both here, which needs access for the build and an answer to [open question 22](../../analysis/06-open-questions.md#front-end) first.
2. **Does a client without a preference get HTML?** **Yes**, as FR-CN-08 says and as this project announced since feature 001. The alternative, Turtle for `*/*`, is easier for scripts, but then link checkers, previews and some crawlers that do not ask for HTML never see a page.
3. **Where do the names of properties come from?** **From the data source of the domain and from label files.** Most domains keep their own vocabulary in the store, so files alone would mean maintaining it twice. The store rarely has labels for `dct:created` and the like, so the store alone would leave prefixed names on every page. This is a separate, stored query, and not part of the description as the [request flow](../../analysis/05-architecture/request-flow.md#rendering-html) has it, because the RDF formats would then hold those labels too.
4. **Does SPieGeL ship label files?** **No**, as [ADR 0021](../../adr/0021-labels-of-external-vocabularies.md) says: they are configuration. The development configuration gets one, with Dutch and English labels for the terms in its dataset, as an example to copy.
5. **May search engines index the pages of a list?** **No.** They ask not to be indexed, and each has itself as canonical URL. That keeps [ADR 0019](../../adr/0019-findability.md), decision 2, which excludes them in `robots.txt` once that exists, and settles what [ADR 0027](../../adr/0027-html-rendered-on-the-server.md) left open. It bounds the load of crawlers, for which the store sorts a whole list per page. The price is that a resource that only a list links to is found through a sitemap or not at all.
6. **Is ADR 0027 accepted?** **Yes**, together with this spec and with the changes below. This feature builds on its decisions 1, 2 and 4.

The choice of template engine ([open question 9](../../analysis/06-open-questions.md#front-end)) is in the [plan](plan.md#design-choices).

## Changes to earlier decisions

Recorded there as amendments, except the last, which follows when HTML is served:

- **[ADR 0027](../../adr/0027-html-rendered-on-the-server.md):** Flux tags, the global header and footer, and with them the Speculation Rules, move to the feature after this one (question 1). List pages are not crawled (question 5).
- **[ADR 0019](../../adr/0019-findability.md), decision 3:** the canonical URL of a list page keeps its list and page number. Without these it would name another page as the original.
- **[ADR 0021](../../adr/0021-labels-of-external-vocabularies.md), decision 1:** the labels of properties come from a query of their own, not from one of the HTML profile (question 3).
- **[Feature 001](../001-dereference-resource-as-rdf/spec.md), AC-3.11 and the default format,** and the examples in the README that rely on it.

## Out of Scope (Future Considerations)

- The next feature: Flux, the global header and footer, and the front-end build.
- Later features of phase 1: the front page with its blocks; the sitemap, `robots.txt`, schema.org and Open Graph; the licence, the dataset description, health checks and metrics.
- Phase 2: choosing a language, layouts and presentation rules, maps, images, incoming relations and hierarchies.
- Labels of resources of other domains ([open question 42](../../analysis/06-open-questions.md#architecture-and-operations)).
