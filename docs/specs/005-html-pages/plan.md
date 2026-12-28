# Implementation plan: Feature 005

**Status:** Carried out, except the checks by hand of step 7
**Date:** 2026-12-28
**Specification:** [HTML pages for people](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `005-html-pages`, and one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

- **Tests read a page as a browser does**, with an HTML parser (jsoup, for tests only), and not by searching in its text.
- **Random descriptions** go through the page in the build, with fixed seeds. A test collects what the page shows and compares it with the graph, so that "every triple is on it" (AC-1.2) does not depend on examples.
- **Tests in real browsers are a Maven profile of their own**, `-Pbrowser`, with [Playwright](https://playwright.dev/java/) and [axe](https://github.com/dequelabs/axe-core). They download two browsers of several hundred MB together, which `mvn verify` should not ask of everybody. They run at the end of steps 3 to 6. Whether Jenkins can run them has to be tried there.

## Design choices

Choices 1, 2, 9, 12 and 19 rest on trials that were run on 2026-12-28. [What they showed](#what-was-tried) is below. What outlives this plan is in the ADRs, as amended.

### The page

1. **Thymeleaf is the template engine** ([open question 9](../../analysis/06-open-questions.md#front-end)). Spring Boot supports it and manages its version, it reads translation files through Spring, and it loads templates at run time without a compiler, which layouts per domain (FR-HTML-03) will need. JTE is seven times as fast and checks types when it compiles. But 1 ms for a page of 1,000 triples is far within the target, and it would add a step to the build and a dependency of our own.
2. **A template only writes.** Java code first makes a model of the page from the description: records for a page, a section, a property and a value, with every name chosen, every link checked and everything in order. Rules in Java can be tested without HTML, and the switch to Flux then touches the templates only. The template has no expressions but reading these records.
3. **The controller renders to memory**, as it does for the other formats, and answers only then. An error while rendering thus becomes a whole error page (AC-5.5). Spring's view resolution would write directly to the response. This continues the exception in [ADR 0030](../../adr/0030-coding-conventions.md).
4. **A blank node is written in full once, at most ten levels deep**, as in JSON-LD. Where it comes again, or deeper, the page has a link to the place where it is written. That ends circles, and keeps a node that many others share from filling the page. What is too deep gets a section of its own.
5. **What the page leaves out is listed in one place:** `foaf:page` and `foaf:primaryTopic` between the resource and its document, the Hydra triples, and the mark of an incomplete description. The random test uses the same list. In sections for other subjects, those with nothing but a label and a type are left out if the page links to them.
6. **The order:** `rdf:type`, then `skos:prefLabel`, `rdfs:label` and `dct:title`, then other properties by name, and by IRI for equal names. Names are compared by the rules of the page's language, so that case and accents do not separate them.
7. **Only an IRI with the scheme `http` or `https` and without characters that an IRI cannot have becomes a link.** Thymeleaf encodes a `javascript:` URL but does not refuse it.
8. **The languages of a domain match a label by their first part too:** `nl` finds `nl-BE` ([RFC 4647](https://www.rfc-editor.org/rfc/rfc4647), basic filtering). An exact match comes first.
9. **The JSON-LD in the page is the output of the writer of feature 003, with every `<` as `\u003c`.** That is the same JSON, and nothing in it can end the block. If the writer refuses, the page has no block.

### Labels of properties

10. **The core gets a use case for them**, with a port to the data source. It finds the known ones in the cache, asks for the rest, and stores each, also when there is none. The key has a kind of its own, with the endpoint, the property and the version. The web adapter asks only when it makes HTML, and passes the properties whose label the description does not have.
11. **When asking fails, the page is made without these labels**, without an entity tag and with `Cache-Control: no-cache`. Not `no-store`, because that would keep browsers from going back to a page quickly ([ADR 0027](../../adr/0027-html-rendered-on-the-server.md), decision 5). Nothing is stored, and the log has the failure. The request does not wait longer than the time-out of the data source, once more.
12. **One query holds all properties in `VALUES`**, as terms. They come from the data, not from the caller, but are checked as IRIs all the same (NFR-SEC-04). It asks for at most 500; a page with more different properties shows prefixed names for the others.
13. **Label files are read once, at the start,** by `spiegel-bootstrap`, which passes an index to the web adapter: per term its labels per language, first those of the domain and then the shared ones. They are not part of the core, because they are about one format.

### HTML as a format

14. **`RdfFormat` becomes `Format`, with `HTML` first.** Negotiation, suffixes, `_format`, alternates and `Content-Location` then work without rules of their own. HTML comes first in SPieGeL's order, so it is also the default.
15. **The entity tag of a page also covers what only a page shows:** the languages, the name of the domain, the prefixes and the label files, as a *presentation version*. It is not part of the configuration version, so changing a label does not make harvesters download everything again, nor does it empty the cache.
16. **The stylesheet and the icon are at `/assets/{name}`**, per domain and below its `base`, like the contexts. The name holds a hash of the content, and the response may be kept for a year. The first segment `assets` joins `context` as one that no endpoint may take. Requests for them are not counted against the limits.

### Errors

17. **One class decides whether an error is a page.** If the path ends in the suffix of another format, or `_format` names one, it is JSON. If they name HTML, it is a page. Otherwise `Accept` decides, with the negotiation of descriptions. `ProblemHandler`, the error controller and the valve for what Tomcat itself refuses all use it.
18. **Every error whose form `Accept` decided gets `Vary: Accept`.** A `404` may be kept by shared caches, which would otherwise give a page to a harvester. The specification asks to keep the headers as they are; this one has to be added (FR-CN-06).

### For everybody

19. **The Content-Security-Policy** is `default-src 'none'; style-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`. Browsers do not treat a block of data as a script, so the JSON-LD may stay. The page names its own icon, because browsers otherwise ask for `/favicon.ico`.
20. **Three things are tested apart from axe,** because it does not find them: whether the page fits on a screen of 320 pixels, whether focus is visible, and whether the page asks anything from another host. The first version of the trial page passed axe while it was almost four times too wide.
21. **The stylesheet uses the fonts of the visitor's system.** The font of the house style comes with Flux.

### Settings

```yaml
spiegel:
  defaults:
    languages: [nl, en]                # the default
    labels: file:/etc/spiegel/labels/  # every *.ttl in this folder; none by default
  tenants:
    example:
      name:                            # or one text; the host name of base by default
        nl: Voorbeelddomein
        en: Example domain
      labels: file:/etc/spiegel/labels/example/   # wins over the shared ones
```

- `languages` of a tenant replaces that of the defaults. `labels` does not: both folders are used.
- A label file is Turtle with `rdfs:label`, `skos:prefLabel` or `dct:title`, as [ADR 0021](../../adr/0021-labels-of-external-vocabularies.md) describes its extracts. Other statements in it are ignored.
- Whether Spring can read `name` both as one text and as a map is tried in step 1. If that takes more than a converter, only the map stays, and the specification is adapted.

## Steps

### 1. Names

The settings with their checks, the label files, the choice of a label by language, and the labels of properties from the data source, through the core and its cache. Nothing shows them yet.

**Proves:** AC-8.5, and the rules behind AC-2.1 to AC-2.3, AC-2.6, AC-2.7 and AC-8.4.

As built:

- **Labels are graphs everywhere.** Those in the description, in the answer of the data source and in the files are found with the same rule. The cache stores the labels of a term as a small description, so that its bound on memory holds for them too.
- **Classes get their names in the same way as properties**, because a label file has labels for both. Without any label, a class has its full IRI, like every link.
- `name` can be one text or one per language, without a converter of our own: Spring finds the method that makes the setting out of a text.
- A language has a name of two or three letters. `dutch` has the form of a language tag, but there is no such language.
- A folder with label files that is empty, does not exist, or holds a file with another name than `*.ttl` is refused, as with contexts. A typing error is thus found.
- The answer of the data source has room for 100 labels per term on average, and for at least 10,000. If there are more, the question counts as failed (step 8).

### 2. The model of a page

From a description, a language and names to records: order, links, nesting, other subjects, and what is left out. Unit tests for the many cases, and the test with random descriptions.

**Proves:** the rules behind AC-1.2 to AC-1.7 and AC-2.5.

As built:

- **Blank nodes are ordered by what the description says about them**, and about what is around them, because their labels differ from fetch to fetch. The test with random graphs renames and shuffles them.
- **Values have four groups:** numbers by size, texts by language and then by name, links by name, and blank nodes. Within a property, the first language of the domain comes first, as in the example of the specification.
- **An RDF list is shown as a list**, with the rule for lists of feature 003. A chain of `rdf:first` and `rdf:rest` means nothing to a visitor, and a long one would be cut into sections.
- An IRI that cannot be a link is shown in full next to its label, because it would otherwise not be on the page at all.
- The random graphs found one error: a linked resource with a list as its label was left out as if it had only a name.

### 3. The page of a resource

`Format` with HTML first, the template, the texts in two languages, the stylesheet, the security policy, the JSON-LD block, the entity tag and the headers. Existing tests that got Turtle without asking for it now ask for it; no other expectation in them may change.

**Proves:** AC-1.1 to AC-1.7, AC-2.1 to AC-2.7, AC-3.1 to AC-3.7, AC-6.1 to AC-6.4, AC-7.3, AC-7.6, AC-8.1 to AC-8.4.

As built:

- **Tests ask for Turtle unless they say otherwise.** Their helper adds `Accept: text/turtle`, and has `browse` for what a browser sends. The expectations that changed are those about the first format, the list of formats, and `*/*`.
- **The stylesheet and the icon have a path without a host** in the page, so that `'self'` in the security policy also holds behind another host name, as in a test environment.
- **An asset that this node does not have gives a `404` that nobody may keep.** During a roll-out, a page of a new node can ask an old one for its stylesheet.
- **A condition and a fragment are never on the same element** in the templates, because Thymeleaf inserts the fragment first. The first version failed on that.
- **Text of several lines keeps its lines**, and text with a direction gets it as `dir`.
- **The name of an incomplete description is asked for** if it is among what was left out. The page of `/doc/installatie/3` in the development dataset showed that it can be.
- The log has `spiegel.labels_missing` for a page without the labels of its properties.
- An existing test of the cache failed now and then on a busy machine, because the cache makes room in the background. It now allows for that, in a commit of its own.

### 4. The pages of a list

The link from the description, the list page with its pager, and its canonical URL.

**Proves:** AC-4.1 to AC-4.4.

As built:

- **The name of the resource is asked for** with those of the property and the classes, because the description of a list page does not have it.
- **A list of one page has no links to pages**, and the first page no link to itself.
- The title has the property and the number of the page, so that open tabs can be told apart.

### 5. Error pages

The choice between a page and JSON in the three places where errors are made, a text per kind of problem, and `Vary`.

**Proves:** AC-5.1 to AC-5.5.

As built:

- **A URL with two formats, or with one that does not exist, names none**, so that `Accept` decides about the form of that error. The error for an unknown `_format` therefore also has `Vary: Accept` now.
- **The page does not show the `detail` of a problem**, because that is in English and about parameters. Each kind of problem has a title, an explanation and an advice in both languages, and a test checks that none is missing.
- **If the page of an error cannot be made, the error is JSON**, with the status of the first error.
- **A request line that Tomcat cannot read gives JSON**, because Tomcat stops before it reads `Accept`. Browsers do not send such lines. An encoding that is wrong, such as `%zz`, gives a page.
- Spring creates the valve for Tomcat now, so that it can use the same class.

### 6. In real browsers

The profile `browser`: axe on a description, a list and an error page; keyboard, 320 pixels and no JavaScript; what the browser asks for and what the policy blocks; and data that tries to break out. In Chromium and Firefox.

**Proves:** AC-7.1, AC-7.2, AC-7.4, AC-7.5; and AC-6.3 and AC-7.6 again, in a browser.

As built:

- **The tests are in `spiegel-bootstrap/src/browser-test`**, which only the profile compiles. They open ten pages in both browsers: descriptions with all kinds of values, with text that tries to break out and with very long words, an incomplete one, pages of a list, and errors.
- **Firefox tries to fetch the next page of a list before anybody asks for it**, because of the header `Link: …; rel="next"` of feature 004. The policy stops that, so that a page of a list does not cost two; a message in the console is all that is left. A `rel="next"` on a link in the page has no such effect. A small server with one of each showed which it was.
- The policy was also tested the other way round: a script, an `onclick` and an image of another host that get into a page are all stopped.

### 7. Closing

- **Measure**, as in [feature 004](../004-paged-lists/plan.md#measured-performance): a stored and a not stored description of 1,000 triples as HTML, a list page of 100 members, a `304` and an error page; and the time, size and memory of pages at the ceiling, also with long texts.
- **By hand:** every story in Firefox and Safari on the development dataset, with VoiceOver for Story 7.
- Run the tests on Java 21 as well.
- The development configuration gets a name and a label file for the terms in its dataset.
- Documentation: a page on names and label files; the API contract; the README, whose `curl` examples now need a format; `CONTRIBUTING.md` with the profile `browser`; the glossary, the module structure and the request flow; the criteria of feature 001 that this one changes.
- Tick the criteria, and run a code review in a fresh session.

**Proves:** the non-functional requirements.

As built:

- All 919 tests pass on Java 21 and on Java 27, and the 86 in Chromium and Firefox too. The run on Java 21 found an error that Java 27 does not have: it could not read the text of an error page with a time to wait, so that such errors were JSON.
- [The measurements](#measured-performance) meet all requirements.
- The pages of the development dataset were looked at in Chromium, wide and narrow. That showed that the name of an incomplete description can be missing, which is solved (step 3).
- **Not done:** the stories by hand in Firefox and Safari, and with VoiceOver. That takes a person. Whether Jenkins can run the profile `browser` has not been tried either.

### 8. After the code review

The review found four problems, which are solved:

- **Labels could be missing or in the wrong language, and stay so.** SPieGeL stopped reading at 100 labels per term, and stored what it had as if that were everything. There is now room for at least 10,000. If that is not enough, the page gets the names that are known otherwise, nobody keeps it, and the log has a warning.
- **An incomplete page of a list did not say so.** It now has the same notice as an incomplete description.
- **A property got a section of its own** if the description had its label. Such a label now only names the property, like that of a linked resource.
- **A name of more than 100,000 characters gave `500`**, because Spring's expressions refuse to make such a text. Thymeleaf now puts the title together itself. A long datatype had the same problem.

## Measured performance

Measured on 2026-12-28 with the executable jar on Java 21, limited to 2 processors and a heap of 1 GB, on a laptop (Apple M5 Pro), with a stub as data source on the same machine. Each row is 1,000 requests after a warm-up. The rows of what is stored ran at the same time, together 200 requests per second, and so did the others, together 150. The description has 1,000 triples: 100 linked resources with a type and two labels, and 600 texts, in 30 properties. A page of a list has 100 members.

| Request | Median | 95th percentile | Required |
|---|---|---|---|
| Description as HTML, stored | 5.5 ms | 6.5 ms | 50 ms |
| Not stored, labels of the properties known | 5.8 ms | 6.8 ms | 50 ms |
| `304` | 0.3 ms | 0.6 ms | 20 ms |
| Page of a list, stored | 1.5 ms | 1.8 ms | 50 ms |
| Not stored | 2.2 ms | 2.8 ms | 50 ms |
| Error page (`404`) | 0.4 ms | 0.5 ms | |
| For comparison, the description as Turtle, stored | 0.7 ms | 0.8 ms | |

The times of what is not stored include those of the stub. All requirements are met.

At the ceiling of 10,000 triples, the median of five requests:

| Description | HTML | Turtle |
|---|---|---|
| Ordinary, stored | 41 ms, 0.6 MB | 3 ms, 0.3 MB |
| With texts of 2 kB, stored | 103 ms, 25 MB | 72 ms, 12.5 MB |

Twenty of the largest pages at the same time were all answered, the slowest after 0.7 s, without running out of memory.

## What was tried

On 2026-12-28, with throwaway programs on a laptop (Apple M5 Pro).

**Template engines**, on Java 21 with 2 processors and a heap of 1 GB. Each page has a title, properties with links and texts, and a block of JSON. One thread, medians of 100 pages after a warm-up:

| Page | Size | Thymeleaf 3.1.7 | JTE 3.3.0 |
|---|---|---|---|
| 20 properties of 50 values | 0.1 MB | 1.1 ms | 0.1 ms |
| 20 properties of 500 values | 1.3 MB | 10.3 ms | 1.5 ms (95th percentile 16 ms) |
| One property of 10,000 values | 1.3 MB | 10.0 ms | 1.5 ms (95th percentile 14 ms) |
| Nested 10 levels deep | | works | works |
| Nested 100 levels deep | | **fails** | works |
| Text that tries to break out of an element, an attribute or the title | | encoded | encoded |
| `javascript:` as the address of a link | | **stays** | left out |

Choice 4 keeps pages away from the depth where Thymeleaf fails, and choice 7 from the last row. The times are those of the engine alone, without making the model, sorting, or writing the JSON-LD.

**A page in browsers**, Chromium 161 and Firefox 162, with the policy of choice 19:

| Question | Answer |
|---|---|
| Is the JSON-LD block allowed without `script-src`? | yes, and no message in the console |
| Is a text with `</script>` and `<!--` in it unchanged? | yes, with `<` as `\u003c` |
| What does the browser ask for? | the page, the stylesheet and the icon |
| axe, for WCAG 2.0 and 2.1, A and AA | no findings |
| Width on a screen of 320 pixels, first stylesheet | **1,223 pixels** in Chromium, 981 in Firefox; axe did not report it |
| The same, with columns that may shrink and `overflow-wrap: anywhere` | 320 pixels in both |

**The query for labels**, medians of five requests, on Virtuoso 7 and Fuseki 6.2.0:

| Properties in one query | Virtuoso | Fuseki |
|---|---|---|
| 1 | 1 ms | 4 ms |
| 30 | 1 ms | 5 ms |
| 200 | 2 ms | 7 ms |
| 1,000 | 7 ms | 15 ms |

Both gave every label that they should, and nothing for the properties without one.

## Known limits

- **The first page after new data costs two queries one after the other**: the description, and then the labels of its properties. After a few pages the labels are known.
- **Two pages that need the same unknown label at the same moment can both ask for it.** AC-2.7 holds for pages one after the other.
- **Without a data version, a page can keep an old label** for as long as its description is stored.
- **Labels are asked for on every request if there are more than 10,000 of them** for the properties of one page that are not known yet, or more than 100 per property if there are over 100. None of these properties then has a label from the data source on that page. A warning in the log says so.
- **A page at the ceiling is large**, because it has the data twice. Compression is left to the reverse proxy ([ADR 0022](../../adr/0022-edge-concerns.md)).
- **Safari is only tested by hand.** Playwright has a build of its engine, which is not the same as Safari.
- **An automated check finds only a part of what makes a page inaccessible.** Whether the pages meet WCAG 2.1 AA as a whole takes an audit, best done once Flux is in.

## Not in this plan

What the specification lists as a non-goal.
