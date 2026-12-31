# API Contracts: Feature 005, HTML pages for people

What this feature adds to the contracts of [feature 001](../../001-dereference-resource-as-rdf/contracts/api.md), [feature 002](../../002-cache-and-limits/contracts/api.md), [feature 003](../../003-json-ld-with-a-context/contracts/api.md) and [feature 004](../../004-paged-lists/contracts/api.md).

!!! warning "What changes for programs"
    **A client without `Accept`, or with `*/*`, now gets HTML instead of Turtle.** That includes `curl` without options. Ask for a format with `Accept`, a suffix or `_format`. RDF libraries do so already.

    Since [feature 009](../../009-html-elsewhere/contracts/api.md), an endpoint whose pages are in another application still gives such a client Turtle.

## GET /doc/{path}[.html][?_format=html]

**Purpose:** a page for people. **Spec requirement:** FR-1 to FR-3, Stories 1 to 4 and 6 to 8.

HTML is a format like the others, and the first in SPieGeL's order of preference: HTML, Turtle, JSON-LD, JSON, N-Triples, RDF/XML, RDF/JSON. It is also available for the pages of a list.

Response `200 OK`, with the headers of the other formats, and:

| Header | Value |
|---|---|
| `Content-Type` | `text/html;charset=UTF-8` |
| `Content-Language` | the language of SPieGeL's own texts: `nl` or `en` |
| `Content-Security-Policy` | `default-src 'none'; style-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'` |
| `ETag` | of this page. It also changes with the name, the languages, the prefixes and the label files of the domain |
| `Link` with `rel="alternate"` | now also for `text/html`, on every format |

If the labels of the properties cannot be fetched, the page has their prefixed names. It then has no `ETag`, and `Cache-Control: no-cache`.

What a program can rely on in the page:

| Part | Holds |
|---|---|
| `<link rel="canonical">` | the URL without a format; for a list, that of the page |
| `<link rel="alternate" type="…">` | the URL of each other format |
| `<script type="application/ld+json">` | the document of the `.jsonld` URL. Absent, like the links to JSON-LD and JSON, if JSON-LD cannot express the description |
| `<meta name="robots" content="noindex">` | only on the pages of a list |

The rest of the markup is for people, and can change without notice.

## GET /assets/{file}

**Purpose:** the stylesheet and the icon of the pages. **Spec requirement:** FR-5.

The names hold a hash of the content and come from the pages. The response may be kept for a year: `Cache-Control: max-age=31536000, public, immutable`. An unknown name gives `404` with `Cache-Control: no-store`. These requests do not count for the limits.

No endpoint can have a path that begins with `/assets/`.

## Errors

**Spec requirement:** FR-4, Story 5.

A client that would have got HTML gets a page, with the same status and the same headers as `application/problem+json` has, and the three headers of a page. Every other client gets `application/problem+json`, as before.

| What decides | When |
|---|---|
| the format in the URL | the URL has a suffix or a `_format`, and names one format that exists |
| `Accept` | otherwise. The response then has `Vary: Accept`, also in JSON |

- A client whose `Accept` cannot be read, or accepts no format of the domain, gets JSON.
- The page holds the identifier of the request, which the JSON has as `instance`, and nothing of the request itself.
- A request without a domain gets a page in English.
