# Feature 006: The house style, with Flux

**Status:** Draft, **on hold** since 2026-12-29: work on HTML waits until the core of the service is complete. The five [questions](#questions) wait for an answer
**Created:** 2026-12-28
**Branch:** `006-flux`

---

## Problem Statement

Since [feature 005](../005-html-pages/spec.md), every resource has a page that people can read. It looks like nobody's page: a visitor who comes from a site of the Flemish Government cannot see that this is one too. The house style is a must (NFR-UI-01), and Flux, the design system of the department, is how applications get it ([ADR 0005](../../adr/0005-flux-design-system-for-html.md)).

This feature gives the pages the look of Flux. It also lets a domain show the global header and footer of the Flemish Government. What a page says, its URLs and its behaviour stay the same.

## Goals

- A visitor recognises a page of SPieGeL as a page of the Flemish Government.
- A page stays what it was: complete in the HTML that the server sends, the same without JavaScript, and accessible.
- A domain can have the global header and footer, and its pages do not wait for them.
- Anybody can still build SPieGeL from the public repository, with only Maven and Java.

## Non-Goals

- **Interactive components**: maps, trees, incoming relations and tables that load more (FR-HTML-05 to FR-HTML-07): phase 2. They bring the first Flux components that need JavaScript, and the build for them.
- **Logging in through the global header** (FR-AC-01): phase 2.
- **The front page** of a domain (FR-HTML-02), **the licence** on every page (FR-META-02) and **a choice of language** (FR-HTML-12): their own features.
- **Another look per domain**, or a look for organisations outside the Flemish Government.
- **Cookies, statistics and a cookie notice.** SPieGeL itself sets no cookies.

**Terms:**

- the *global header* and *footer* are the bars that Digitaal Vlaanderen offers for all sites of the Flemish Government. A script from its servers puts them on the page;
- the *header of the domain* is the bar with the name of the domain, which SPieGeL writes itself;
- an *identifier* is the code by which Digitaal Vlaanderen knows a site. A domain has one for its header and one for its footer.

## What was tried

[ADR 0027](../../adr/0027-html-rendered-on-the-server.md) asks to try first whether SPieGeL uses the tags of Flux, such as `<vl-properties>`, or only its styles. Both were tried on 2026-12-28 with Flux 2.25.0, in Chromium and Firefox. The page had 36 properties, nested blank nodes, and a link to one of these.

| | Tags of Flux | HTML of feature 005 with the styles of Flux |
|---|---|---|
| Without JavaScript | all text in one run, without rows or headings | the same as with JavaScript |
| For a screen reader, without JavaScript | no list of properties | a list of 40 terms |
| Link to a blank node on the same page | **broken**: the browser copies the values into the component, and the original is not visible | works |
| What the browser downloads | 1.4 MB of JavaScript, 0.2 MB compressed | 29 kB of CSS, 5 kB compressed |
| Content that moves while the page loads (*CLS*; good is below 0.1) | 0.12 | 0 |
| Elements in the browser | 344 | 185 |
| Automated accessibility check, with JavaScript | nothing found | nothing found |

The size is what `esbuild` made of four components, of which `<vl-properties>` alone takes 1.3 MB. Another bundler may do better. The other rows do not depend on it.

Three more findings:

- **Flux can be downloaded without an account.** [Its documentation](https://github.com/milieuinfo/flux-web-components/blob/develop-v2/apps/storybook/docs/a_afnemen/2_artifacts.mdx) describes a public address for people outside the department, and it works. This corrects [open question 22](../../analysis/06-open-questions.md#front-end).
- **Its licence is still not settled.** The `package.json` of the repository says MIT, but the `@domg-wc` packages name no licence, and there is no licence text.
- **The global header is heavy.** On two public sites of the Flemish Government, header and footer together took some 210 requests and 1 to 3 MB. These sites use an older version than the one that Flux offers now. That one could not be tried, because it needs an identifier.

## User Stories

### Story 1: Recognise the Flemish Government

**As a** visitor
**I want to** see the house style that I know from other sites
**So that** I know whose data this is, and find my way

**Acceptance Criteria:**

- [ ] **AC-1.1** Given a page of a resource, a list or an error When it is shown Then its font, colours, sizes, spacing and width are those of Flux, for the parts in [FR-1](#fr-1-the-look)
- [ ] **AC-1.2** Given a page of feature 005 When it gets the new look Then its text, links, headings, order and embedded JSON-LD are the same as before
- [ ] **AC-1.3** Given a screen of 320 pixels wide, and a long IRI or text When the page is shown Then a property is above its values, and nothing has to be scrolled sideways
- [ ] **AC-1.4** Given a host of the fonts that does not answer When a page is shown Then its text is readable at once, in another font

### Story 2: Use the page, whoever and wherever you are

**As a** visitor with a screen reader, a keyboard, an old phone or a browser without JavaScript
**I want to** get the same page as everybody
**So that** the house style does not shut me out

**Acceptance Criteria:**

- [ ] **AC-2.1** Given any page, with or without the global header When an automated check for WCAG 2.1 A and AA runs on it Then it finds nothing in what SPieGeL makes
- [ ] **AC-2.2** Given any page When it is used with only a keyboard Then every link of SPieGeL can be reached and seen to be reached, and the first link on the page skips to the content, also before the global header
- [ ] **AC-2.3** Given a browser without JavaScript When a page is shown Then it is the same page, without the global header and footer and without an empty space for them
- [ ] **AC-2.4** Given a domain without a global header When a page is loaded Then it runs no script, and asks nothing from another host than that of the fonts

### Story 3: Show the global header and footer

**As a** platform administrator
**I want to** give a domain the global header and footer
**So that** its pages belong to the sites of the Flemish Government

**Acceptance Criteria:**

- [ ] **AC-3.1** Given a domain with an identifier for the header and one for the footer When a page is shown Then the global header is above the header of the domain, and the global footer is below the content. This holds for resources, lists and errors
- [ ] **AC-3.2** Given a domain with only one of the two When a page is shown Then it has only that one. Without any, the page has only the header of the domain
- [ ] **AC-3.3** Given the server of Digitaal Vlaanderen that is slow, fails or cannot be reached When a page is loaded Then its content is visible and usable without waiting, and no error is shown to the visitor
- [ ] **AC-3.4** Given a page that is loading When the global header appears Then the content does not jump: its place was kept free, and the layout shift (CLS) stays below 0.1
- [ ] **AC-3.5** Given a domain with a global header When the `Content-Security-Policy` of a page is read Then it allows the hosts that header and footer need, and no others. The policy of a domain without them allows none of these hosts
- [ ] **AC-3.6** Given a page with the global header When the browser asks another host for something Then that host learns at most the host name of the domain, and not which page is read
- [ ] **AC-3.7** Given an identifier that does not have the form of one When SPieGeL starts Then it refuses the configuration and names each violation
- [ ] **AC-3.8** Given a change of the identifiers When a page is requested with an `ETag` from before Then the response is the new page. The tags of the RDF formats stay the same

### Story 4: Build SPieGeL and follow Flux

**As a** contributor, inside or outside the department
**I want to** build SPieGeL and move it to a new version of Flux
**So that** I need no account, and the pages do not fall behind

**Acceptance Criteria:**

- [ ] **AC-4.1** Given a computer with only Java and Maven, and no access to the servers of the department When `mvn verify` runs Then it succeeds
- [ ] **AC-4.2** Given a new version of Flux When a contributor follows `CONTRIBUTING.md` Then one command makes the new styles, without an account
- [ ] **AC-4.3** Given the styles in the repository When a contributor makes them again from the same version of Flux Then the result is the same file
- [ ] **AC-4.4** Given a release of SPieGeL When its files are read Then they name the version and the licence of Flux

## Functional Requirements

### FR-1: The look

**Must:**

- keep the HTML of feature 005, with its own lists, headings and links, and change only what the look needs;
- take from Flux itself, not by hand, its variables (colours, sizes, spacing), fonts, basic text styles and page layout;
- give each part of the page the look of the matching component:

| Part of the page | Looks like |
|---|---|
| Header of the domain | `vl-functional-header` |
| Content | `vl-section` with `vl-content-block` |
| Title and headings | `vl-title` |
| Links | `vl-link` |
| Properties with their values, also nested | `vl-properties` |
| Notice that data is missing | `vl-alert` |
| Links to the other pages of a list | `vl-pager` |
| Error page | `vl-http-error-message` |

**Must not:**

- use tags of Flux for content, or styles in the page itself.

### FR-2: The global header and footer

**Must:**

- load them after the page itself, with a small script of SPieGeL's own from the domain's own `base`. It does what `<vl-header-next>` and `<vl-footer-next>` of Flux do for a page without logging in;
- keep the header of the domain, because the global header does not say which data this is;
- be able to use the test servers of Digitaal Vlaanderen, for environments other than production.

**Must not:**

- load anything for a domain that has not asked for it, or on the page of an error before the domain is known;
- offer logging in.

### FR-3: The files

- The stylesheet, the script and the icon are served like the stylesheet of feature 005: from the domain's own `base`, under `/assets/`, with a name that changes with the content, for a year.
- They do not hold the fonts of the Flemish Government ([question 3](#questions)).

### Settings

| Setting | Set per | Default |
|---|---|---|
| Identifier of the global header | domain | none: no global header |
| Identifier of the global footer | domain | none: no global footer |
| Which servers: production or test | domain, and shared for all | production |

The plan decides the names; an example:

```yaml
spiegel:
  tenants:
    example:
      name: { nl: Voorbeelddomein, en: Example domain }
      base: https://data.example.org
      global-header: 00000000-0000-0000-0000-000000000001
      global-footer: 00000000-0000-0000-0000-000000000002
```

An identifier is no secret: it is in every page. It does belong in the configuration of the domain, and not in this repository.

## Non-Functional Requirements

### Performance

- The times of feature 005 still hold for making a page.
- The stylesheet is at most 50 kB, before compression.
- Nothing that comes from another host delays the first moment that the content is visible.

### Security

- The policy still starts from `default-src 'none'`, without `unsafe-eval` and without inline scripts (NFR-UI-03).
- **A script of Digitaal Vlaanderen can read and change the page on which it runs.** For public data that is acceptable, and every site with the global header accepts it. It has to be looked at again when pages show data that is not public.
- If the global header turns out to need inline styles, the policy allows these only for domains that have it, and the plan says so.

### Privacy

- With the global header, the browser of a visitor contacts Digitaal Vlaanderen on every page. With the fonts, it contacts a server of the department. Whoever switches the header on has to know this, so the documentation says it.

### Compatibility

- A configuration of feature 005 still works, and gives pages in the house style without a global header.
- The RDF formats do not change.

## Error Scenarios

| Scenario | Expected Behavior |
|----------|-------------------|
| Host of the fonts does not answer | page in another font |
| Server of the global header does not answer | page without it, with its place kept free |
| Identifier that Digitaal Vlaanderen does not know | the same, with a message in the console of the browser |
| Error before the domain is known | page in the house style as far as it can: without stylesheet, as in feature 005 |
| Faulty identifier in the configuration | service refuses to start and names each violation |

## Questions

1. **The tags of Flux, or only its styles?** Proposal: **only its styles, for all content**. The [trial](#what-was-tried) shows that the tags break pages without JavaScript (NFR-UI-04) and the links to blank nodes, and cost a large download. The price is that SPieGeL has to keep the look of eight components itself. A new version of Flux brings its new colours, sizes and layout, but not, for example, a new arrangement of `vl-properties`. Tags stay the choice for the interactive components of phase 2.
2. **Are the styles made during the build, or kept in the repository?** Proposal: **kept in the repository**, made by a command that a contributor runs for a new version of Flux. `mvn verify` then needs neither Node.js nor the servers of the department, here and in Jenkins. The front-end build that ADR 0005 foresees comes with the first interactive component. The price is that somebody has to run the command.
3. **Where do the fonts come from?** Proposal: **from the server of the department (`cdn.omgeving.vlaanderen.be`)**, as Flux itself does. The conditions for spreading *Flanders Art Sans* are not known to us, so it does not belong in a public repository. The price is a request to another host on every first visit, which feature 005 did not have.
4. **Does the global header belong to this feature?** Proposal: **yes, off by default**. The look has value without it, and a domain needs an identifier first, which Team Infra of the department or Digitaal Vlaanderen gives out. Without an identifier, Story 3 is built and tested against a stand-in, and the criteria that depend on the real header (AC-3.1, AC-3.4 and AC-3.5) stay open.
5. **Does SPieGeL let browsers fetch the next page before the click**, the Speculation Rules of ADR 0027, decision 5? Proposal: **not yet**. They would hide the cost of the global header, but each link that a visitor points at then costs queries on the store and counts for the visitor's limit. Decide it with measurements, once a domain has the real header.

**One thing is needed from outside before the styles can be published: the licence of Flux** ([open question 22](../../analysis/06-open-questions.md#front-end)). The styles would be in this public repository and in every release. Can you ask the Flux team for a licence file and a `license` in its packages? The work can start without it, but until then nothing with code of Flux is pushed, also not to a fork, because that is public too.

## Changes to earlier decisions

To be recorded there once this specification is approved:

- **[ADR 0005](../../adr/0005-flux-design-system-for-html.md):** content uses the styles of Flux and not its components. The front-end build comes with the first interactive component.
- **[ADR 0027](../../adr/0027-html-rendered-on-the-server.md), decisions 2 and 5:** templates write plain HTML with classes, not tags of Flux. The Speculation Rules wait for measurements.
- **[Functional and non-functional requirements](../../analysis/03-requirements/non-functional.md), NFR-UI-01:** the same.
- **[Feature 005](../005-html-pages/spec.md), AC-7.5 and FR-5:** a page asks for its fonts from another host, and with a global header it runs a script.

## Out of Scope (Future Considerations)

- Later features of phase 1: the front page with its blocks; the sitemap, `robots.txt`, schema.org and Open Graph; the licence, the dataset description, health checks and metrics.
- Phase 2: the interactive components with their build, logging in, choosing a language, and layouts per kind of resource.
