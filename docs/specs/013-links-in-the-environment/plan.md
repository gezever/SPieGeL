# Plan: links that stay in the environment

**Status:** Approved and carried out on 2027-01-02
**Specification:** [spec.md](spec.md)

## What there is

- Every link to a resource is made in one place, `Name.of`, from the URI in the data. The templates print what it gives.
- Links that SPieGeL makes for itself, to the formats, the pages of a list and the canonical URL, start with `base` already.
- `PageConfiguration` holds what only the pages of a tenant need. Its version is part of the entity tag of a page, and not of that of the RDF.

## Choices

1. **`PageConfiguration` gets a `LinkTarget`**, a small record with `dataBase` and `base`. It replaces the start of a URI if what follows is nothing, or begins with `/`, `?` or `#`. Without `dataBase` it gives the URI back.
2. **`Name` keeps the URI and the link apart**, as it does now: `iri` stays the URI, only `href` changes. Whether a URI can be a link at all is decided first, on the URI itself, by the present pattern.
3. **The template adds `title`** only where `href` differs from `iri`.
4. **`ConfigurationMapper` checks `data-base` as it does `base`**, with the name of the setting in the message.
5. **No script in the page**, and nothing in `spiegel-model` or `spiegel-application`.

## Steps, each with its tests and a commit

1. The setting: `data-base` per tenant, its checks and the version of the pages.
2. The links on the pages of descriptions and lists, and their `title`.
3. Documentation: the README, `docs/names-and-labels.md` and FR-HTML-10.

## How it is checked

- Tests for every criterion, among them a page with and without the setting, and the same RDF byte for byte.
- The tests in real browsers, because a page changes: follow a link and stay on the same host.
- By hand, with the image and a copy of real data.

## Carried out

- Steps 1 and 2 are one commit: a setting that does nothing yet cannot be tested well.
- **A URI that starts with `base` already stays as it is.** This is for a `base` below `data-base`, such as `https://example.org/test`, where a path would otherwise get `/test` twice.
- RDF/JSON and N-Triples give blank nodes another label in every answer, so the tests compare these formats for a resource without them.
