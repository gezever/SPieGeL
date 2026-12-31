# API Contracts: Feature 009, Send people to another application

What this feature changes for a document endpoint that has the setting `html`. An endpoint without it answers as in [feature 001](../../001-dereference-resource-as-rdf/contracts/api.md) and [feature 005](../../005-html-pages/contracts/api.md).

!!! warning "What changes for programs"
    **A client without `Accept`, or with only `*/*`, gets Turtle from such an endpoint,** and HTML from the others. A program that names `text/html` first is redirected to a page for people. Ask for a format with `Accept`, a suffix or `_format`.

## GET /doc/{path}

**Spec requirement:** FR-1 to FR-3, Stories 1 to 3.

| The client | Gets |
|---|---|
| names `text/html`, and likes no format for data better | `303 See Other` to the other application |
| names `text/html` with a lower quality than a format for data | the data |
| has no `Accept`, or only ranges such as `*/*` and `text/*` | the data, in the first format that fits: Turtle, JSON-LD, JSON, N-Triples, RDF/XML, RDF/JSON |
| uses the suffix or the `_format` of a format for data | that format, whatever its `Accept` |
| uses `.html` or `_format=html` | SPieGeL's own page |
| asks for a page of a [list](../../004-paged-lists/contracts/api.md) | that page from SPieGeL, in HTML too. Its link to the resource has `.html` |

A client that prefers RDF/XML and also names `text/html` is redirected if RDF/XML cannot express the description.

Response `303 See Other`, without a body:

| Header | Value |
|---|---|
| `Location` | the address of the page, filled in for this resource. The query string of the request is not in it |
| `Vary` | `Accept` |
| `Cache-Control` | `max-age` as for descriptions, `public` |

- SPieGeL does not look whether the resource exists, and does not need the data source for a redirect.
- The `Link` headers of the data still name the `.html` URL for `text/html`.
- The request counts for the limit on descriptions.

| Status | Condition |
|---|---|
| 404 | the client would be redirected, and a value in the path has a segment `.` or `..`, encoded or not; or a value for the host has anything but letters, digits and hyphens, or begins or ends with a hyphen. With `Vary: Accept` |
| 400 | the client would be redirected, and the location would be longer than 7,000 characters. With `Vary: Accept` |

## Redirect endpoints

**Spec requirement:** AC-5.1 to AC-5.3 and AC-5.7.

- The `404` above also holds for a redirect endpoint that leads to another host, or on a domain whose public address has a path. On other domains, a value with `..` is passed on within the domain, as before.
- The `400` above holds for every redirect endpoint.
- A value after the `?` or `#` of a location stays one value: `a&b` becomes `a%26b`, and `a+b` becomes `a%2Bb`. What was sent encoded stays as it is.
- The query string and the format suffix of the request are still passed on.

## For the other application

- **To get the data of a resource**, ask its `doc` or `id` URL with `Accept: text/turtle` or `application/ld+json`, or add a suffix. Scripts on any site can read the answer.
- **To link to all that is known about a resource**, use the `.html` URL. The `doc` URL without a suffix leads back to the application.
- **A resource can be unknown to you.** Visitors come for every URI of the pattern, also for one that does not exist.
- **With `{resource}`**, the value is the URI of the resource. Decode it once, as every web framework does.
