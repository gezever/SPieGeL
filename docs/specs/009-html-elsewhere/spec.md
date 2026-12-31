# Feature 009: Send people to another application

**Status:** Approved on 2026-12-31, with the proposed answers to the six [questions](#questions-and-answers). See the [plan](plan.md)
**Created:** 2026-12-31
**Branch:** `009-html-elsewhere`

---

## Problem Statement

SPieGeL makes a page for every resource, the same for all kinds of data. For some resources a better page exists already: in the application that the data comes from, or in one that was made to show just these resources. A visitor who follows the URI of such a resource still ends up on SPieGeL's general page, and may never find the better one.

This feature lets a domain send its visitors there. The URI stays the same, and so does the data: whoever asks for Turtle or JSON-LD gets it from SPieGeL, as before. Only people are sent on.

## Goals

- A visitor who follows a URI reaches the page that was made for that resource.
- Programs notice nothing: the same URLs give them the same data.
- It takes a few lines of configuration, for a whole domain or for a part of it, and no code.
- The page of SPieGeL remains, to fall back on.

## Non-Goals

- **New pages, or changes to those of SPieGeL.** Work on HTML is on hold.
- **Fetching the page of the other application** and passing it on. SPieGeL only says where it is.
- **Choosing by what the data says**: by class, or by an address that is in the data. See [question 4](#questions-and-answers).
- **HTML for the SPARQL endpoint**, which has none.
- **Checking that the other application works**, or that it knows the resource.
- **Moved resources** (FR-URI-08, FR-URI-11): there the URI itself changes, for every format.

**Terms:**

- the *other application* is the one that shows the resource to people. It may well get its data from SPieGeL;
- the *location* is the address of the page in the other application, as configured, with placeholders.

## An example

A domain has its products shown by an application of their own, and everything else by SPieGeL:

```yaml
spiegel:
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      endpoints:
        thing:
          kind: redirect
          path: /id/{concept}/{id}
          location: /doc/{concept}/{id}
        product:
          kind: document
          path: /doc/product/{id}
          resource: "{base}/id/product/{id}"
          html: https://products.example.org/product/{id}    # new
        description:
          kind: document
          path: /doc/{concept}/{id}
          resource: "{base}/id/{concept}/{id}"
```

```mermaid
flowchart LR
    I["/id/product/5"] -->|303| D["/doc/product/5"]
    D -->|"a browser: 303"| A["products.example.org/product/5"]
    D -->|"a program: 200"| T["Turtle, JSON-LD, …"]
    A -.->|"may ask for the data"| D
```

```http
GET /doc/product/5 HTTP/1.1
Host: data.example.org
Accept: text/html,application/xhtml+xml,*/*;q=0.8
```

```http
HTTP/1.1 303 See Other
Location: https://products.example.org/product/5
Vary: Accept
Cache-Control: max-age=300, public
```

The plan decides the name of the setting.

## What was tried

On 2026-12-31, with a small server that redirects as in the example, and with the redirect endpoints of the present SPieGeL.

| Question | What it showed |
|---|---|
| Is every client that names `text/html` a browser? | **No.** Comunica names it too, with `q=0.2`, after the formats for data. When it was sent on, it found nothing. So the preferences of the client have to be weighed, as SPieGeL does already |
| What do programs send that do not choose a format? | `fetch` in a browser and in Node.js sends `*/*`; Python's `urllib` sends no `Accept` at all. With today's rule, which gives both HTML, all of these would be sent to the other application |
| Does a browser mix up the redirect and the data, which have the same URL? | No. With `Vary: Accept`, Chromium and Firefox both gave a script its Turtle, right after they had followed the redirect |
| What happens to a fragment, as in `/doc/product/5#price`? | Both browsers take it along to the other application |
| Can a path change where a redirect leads? | **Yes, within the other application.** `/doc/product/%2e%2e` gives a location that ends in `/product/%2e%2e`, which a browser reads as one level up. In a location with `?id={id}`, a path with `5&view=none` adds a parameter. The host cannot be changed |

## User Stories

### Story 1: Reach the page that was made for a resource

**As a** visitor, **I want** a URI to lead me to the best page about the thing, **so that** I need not know which application shows it.

**Acceptance Criteria:**

- [x] **AC-1.1** Given a document endpoint with a location When a browser asks for a description Then the answer is `303 See Other`, with the location filled in for that resource
- [x] **AC-1.2** Given a visitor who follows the `id` URI When the browser follows the redirects Then it goes through the document to the other application, and the `id` URI answers as before
- [x] **AC-1.3** Given a `HEAD` request When a `GET` would be redirected Then the status and the headers are the same
- [x] **AC-1.4** Given a data source that cannot be reached When a browser asks for a description Then it is redirected all the same, because SPieGeL does not ask the data source
- [x] **AC-1.5** Given a document endpoint without a location When a browser asks for a description Then nothing has changed

### Story 2: Keep getting the data

**As a** developer, **I want** the data at the same URL as before, **so that** my program does not break when a domain chooses another page for people.

**Acceptance Criteria:**

- [x] **AC-2.1** Given an endpoint with a location When a client prefers a format for data Then it gets that format from SPieGeL, with the same body, `ETag` and links as without a location
- [x] **AC-2.2** Given a client that names `text/html` with a lower quality than a format for data, as Comunica does When it asks for a description Then it gets the data
- [x] **AC-2.3** Given a client without `Accept`, or with only ranges such as `*/*` When it asks for a description Then it gets Turtle, and is not redirected
- [x] **AC-2.4** Given a client that likes `text/html` and a format for data equally When it names both Then it is redirected, because HTML comes first in SPieGeL's order
- [x] **AC-2.5** Given a suffix or `_format` for data When any client uses it Then it gets that format, whatever its `Accept`
- [x] **AC-2.6** Given a script in a page of the other application When it asks SPieGeL for the data of the resource Then it gets it, also when the browser has just followed the redirect

### Story 3: Fall back on SPieGeL's own page

**As a** visitor, **I want** to be able to see all that is known about a resource, **so that** I am not limited to what the other application shows, and have a page when it is out of order.

**Acceptance Criteria:**

- [x] **AC-3.1** Given an endpoint with a location When a client asks for the `.html` URL, or for `_format=html` Then it gets SPieGeL's own page, and is not redirected
- [x] **AC-3.2** Given the `Link` headers of a description When a client looks for the HTML Then they name the `.html` URL, as before
- [x] **AC-3.3** Given a page of a [list](../004-paged-lists/spec.md) When a browser asks for it Then it gets SPieGeL's page, because the other application does not know these lists
- [x] **AC-3.4** Given SPieGeL's own page When a search engine reads it Then its canonical URL is still that of the document, which leads to the other application

### Story 4: Configure where people go

**As a** member of the Linked Data team, **I want** to say in the configuration which resources have their page elsewhere, **so that** no code and no proxy has to change.

**Acceptance Criteria:**

- [x] **AC-4.1** Given a location with the variables of the path, as in `https://products.example.org/product/{id}` When a request is redirected Then they have the values of that request
- [x] **AC-4.2** Given a location with `{resource}`, as in `https://viewer.example.org/?uri={resource}` When a request is redirected Then it has the URI of the resource, encoded as one value
- [x] **AC-4.3** Given a location with `{base}` at the start When a request is redirected Then it has the public address of the domain, so that an application can have a path on the same host
- [x] **AC-4.4** Given a part of a domain, with a more specific path, that has an endpoint of its own with a location When a browser asks for a resource outside that part Then it gets SPieGeL's page
- [x] **AC-4.5** Given a location that is not an absolute `http` or `https` URL, has a variable in its host that is not followed by at least two fixed names, or has a variable that the path does not have When SPieGeL starts Then it refuses the configuration, and says which endpoint is wrong and why
- [x] **AC-4.6** Given a location that an endpoint of the same domain would answer When SPieGeL starts Then it refuses the configuration, because a browser could go round in circles
- [x] **AC-4.7** Given a location on an endpoint of another kind When SPieGeL starts Then it refuses the configuration
- [x] **AC-4.8** Given a location with a variable in its host, as in `https://{concept}.example.org/{id}` When a request is redirected Then the host has the value of that request

### Story 5: Stay in control of where a link leads

**As an** operator, **I want** a link to our domain to lead only to pages that we chose, **so that** nobody can misuse it.

**Acceptance Criteria:**

- [x] **AC-5.1** Given any path or query string When a request is redirected Then the scheme, the port and the host are those of the configuration. Where the host has a variable, the fixed names after it are
- [x] **AC-5.2** Given a value with a segment `.` or `..`, encoded or not When a request would be redirected Then the answer is `404`
- [x] **AC-5.3** Given a value with characters such as `&`, `=`, `+` or `#`, encoded or not When it is filled in after the `?` of a location Then it stays one value
- [x] **AC-5.4** Given a query string in the request When it is redirected Then the query string is not passed on
- [x] **AC-5.5** Given a client over its limit for descriptions When it asks for one Then it gets `429`, also where it would have been redirected
- [x] **AC-5.6** Given a redirect When a shared cache stores it Then `Vary: Accept` keeps it from programs, and it is stored no longer than the domain allows for its descriptions
- [x] **AC-5.7** Given a variable in the host of a location When its value has anything but letters, digits and hyphens, or begins or ends with a hyphen Then the answer is `404`

## Functional Requirements

### FR-1: Who is redirected

**Must:**

- redirect a `GET` or `HEAD` for a description, if the format was negotiated with `Accept` and HTML is the best format for that client;
- count HTML for such an endpoint only if the client names `text/html` itself, and not for a range. Without HTML, the order of SPieGeL's formats begins with Turtle;
- leave everything else to SPieGeL: other formats, the URLs with a format, pages of lists, and errors.

**Must not:**

- look at anything else to tell people from programs, such as `User-Agent`.

### FR-2: The redirect

**Must:**

- answer `303 See Other`, with `Location`, `Vary: Accept` and the `Cache-Control` of other redirects of the domain;
- answer without a data source.

### FR-3: The location

**Must:**

- know the placeholders `{base}`, `{resource}` and the variables of the path of the endpoint;
- encode a value for the place where it stands: in the path as it was sent, after the `?` so that it stays one value;
- hold for redirect endpoints too, where they lead to another host (AC-5.2, AC-5.3 and AC-5.7). They have the same gap today.

## Non-Functional Requirements

- **Performance:** a redirect takes at most 20 ms at the 95th percentile, as it does no more than read the request.
- **Security:** no input of a client sends a visitor to a host outside the domains in the configuration (AC-5.1 and AC-5.7).
- **Privacy:** the log says that a request was redirected, by its status, and not where to. The location can hold a value that [ADR 0018](../../adr/0018-personal-data-in-requests-and-caches.md) keeps out of the log.

## Error Scenarios

| Scenario | Expected Behavior |
|---|---|
| The resource does not exist, browser | `303`; the other application says that it does not know it |
| The resource does not exist, program | `404`, as before |
| The other application is out of order | `303`; the browser shows its error. The `.html` URL still works |
| `.` or `..` in the path, or a value that cannot be in a host name | `404`, `not-found` |
| A path that gives a location of more than 7,000 characters | `400`, `invalid-request` |
| No format that fits `Accept` | `406`, as before |
| A wrong location in the configuration | SPieGeL does not start, and says why |

## Questions and answers

Answered on 2026-12-31, all as proposed. Later that day, while the plan was written, it was decided that the host of a location can have a variable (AC-4.5, AC-4.8, AC-5.1 and AC-5.7).

1. **Does SPieGeL do this, or the proxy in front of it?** **SPieGeL, when it is configured.** A proxy would have to weigh `Accept` as SPieGeL does, and the trial shows that a simple rule sends programs the wrong way. It would also need its own copy of the paths, which is why [ADR 0022](../../adr/0022-edge-concerns.md) brought the other redirect to SPieGeL. A deployment that prefers its proxy leaves the setting out.
2. **What does a client get that accepts everything, such as `curl` or `fetch` without a format?** **Turtle, from SPieGeL.** Everywhere else such a client gets HTML (FR-CN-08). Here that would send a program to an application that may have no data for it. The price is a difference between endpoints: the same `curl` command gives HTML for one resource and Turtle for another. Some link previews also accept everything, and would show nothing.
3. **What does the `.html` URL give?** **SPieGeL's own page.** It is what a visitor falls back on, and where the other application can link to for "all data". The alternative is to redirect it too, so that nobody sees two pages about one thing. But then SPieGeL's page cannot be reached at all.
4. **How does a domain say which resources it is about?** **By the path, with a document endpoint for each part.** This exists already, and needs no query. The price: resources that differ only in their class, not in their path, cannot be told apart, and the address in the other application has to follow from the path or the URI. If an application has numbers of its own that only the data knows, this feature does not help. Reading the address from the data is possible later, but costs a query for each visit.
5. **Does SPieGeL check that the resource exists before it redirects?** **No**, as for the `id` URI. The redirect is then fast, and works when the data source does not. The price is that a wrong URI gives the error page of the other application instead of SPieGeL's. And when removed resources get a `410` (FR-URI-10), people would not see it here.
6. **Which status: `303`, `302` or `301`?** **`303`.** It says "here is something else that answers your question", which is what happens. `301` would say that the document has moved for good, while its data is still here.

## Changes to earlier decisions

Recorded there on 2026-12-31. The contract of feature 005 followed with the code:

- **[Functional requirements](../../analysis/03-requirements/functional.md):** a new requirement, FR-HTML-18, for this feature, in phase 1. It is an exception to FR-CN-01 (HTML "from the same URI") and FR-CN-08 (HTML for a request without `Accept`).
- **[ADR 0027](../../adr/0027-html-rendered-on-the-server.md), decision 1:** HTML is one more format of the description on the same URL, except where a domain has its page elsewhere.
- **[ADR 0031](../../adr/0031-configure-endpoints-by-kind.md), decision 2:** a document endpoint can have a location for HTML. The rules for values in a location also hold for redirect endpoints (decision 5).
- **[Request flow](../../analysis/05-architecture/request-flow.md):** the redirect comes after negotiation, and before the cache and the data source.
- **The [contract](../005-html-pages/contracts/api.md) of feature 005:** a client without `Accept` gets Turtle from an endpoint with a location.

The [core specification](../../spiegel-core.md) stays as it is. It rules out `303` URIs that forward to different documents (Cool URIs §4.3), and this is something else: the `id` URI still leads to one document, whatever the client accepts.

## Out of Scope (Future Considerations)

- An address for the page that comes from the data, or a choice by class.
- A link on SPieGeL's own page to the other application, and the other way round (FR-HTML-13).
- Pages of a domain's own inside SPieGeL (FR-HTML-03).
