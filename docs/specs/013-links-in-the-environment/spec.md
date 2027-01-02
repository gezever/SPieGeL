# Feature 013: Links that stay in the environment

**Status:** Approved on 2027-01-02, with both proposed answers, and carried out. See the [plan](plan.md)
**Created:** 2027-01-02
**Branch:** `013-links-in-the-environment`

---

## Problem Statement

A test environment often holds a copy of the data of production, with the URIs of production: a resource is `https://data.example.org/id/product/5` there too. SPieGeL can already describe it at `https://test.example.org/doc/product/5`. But on the page every link is the URI itself (FR-HTML-10), so the first click leaves the test environment for production. The visitor then sees other data, or nothing, and may not notice.

With this feature, a domain says with which address the URIs in its data start. Links to those URIs then lead to the same path in the environment itself. The URIs do not change.

## Goals

- A visitor of a test environment stays there, from page to page.
- The page still shows the URI as it is in the data.
- It takes one line of configuration. Without it, nothing changes.

## Non-Goals

- **Other URIs in the data.** RDF, JSON-LD and the results of SPARQL queries are the same in every environment.
- **Links to other domains**, such as external vocabularies. They lead where they always did.
- **More than one address** for a domain, or a path that differs between the environments.
- **New pages or another design.** Work on HTML is on hold.

## An example

```yaml
spiegel:
  tenants:
    example:
      base: https://test.example.org          # where SPieGeL runs
      data-base: https://data.example.org     # new: how the URIs in the data start
      endpoints:
        thing: { kind: redirect, path: "/id/{concept}/{id}", location: "/doc/{concept}/{id}" }
        description:
          kind: document
          path: /doc/{concept}/{id}
          resource: "https://data.example.org/id/{concept}/{id}"
```

| In the data | Where the link leads |
|---|---|
| `https://data.example.org/id/product/5` | `https://test.example.org/id/product/5` |
| `https://data.example.org/ns/product#Product` | `https://test.example.org/ns/product#Product` |
| `https://data.example.org.other.example/id/5` | the same: it is another host |
| `http://www.w3.org/2004/02/skos/core#Concept` | the same |

## User Stories

### Story 1: Stay in the environment

**As a** visitor of a test environment, **I want** links to lead to that environment, **so that** I see what I came to test.

**Acceptance Criteria:**

- [x] **AC-1.1** Given a `data-base` When a page links to a URI that starts with it Then the link leads to the same path, query and fragment below `base`
- [x] **AC-1.2** Given any link to a resource When it is a value, a property, a class, the heading of a section or a member of a list Then AC-1.1 applies to it
- [x] **AC-1.3** Given a URI that only looks like it, with a longer host name, another port or another scheme When a page links to it Then the link is the URI itself
- [x] **AC-1.4** Given no `data-base` When a page is made Then it is the same as before
- [x] **AC-1.5** Given an endpoint that [describes a vocabulary](../010-vocabularies/spec.md) When a client asks for its document Then it has the same terms as in production, and `?document` in a query is the URL that the document has in the data

### Story 2: See the URI as it is

**As a** visitor, **I want** to see the real URI of a resource, **so that** I can copy it and know that it is the same one as in production.

**Acceptance Criteria:**

- [x] **AC-2.1** Given a link that leads elsewhere than its URI When the page shows it Then its text is the same as without `data-base`, and its `title` is the URI, which a browser shows when the pointer rests on it
- [x] **AC-2.2** Given a description in any format for data, or the results of a SPARQL query When a client asks for it with and without `data-base` Then the body is the same

### Story 3: Configure it

**As a** member of the Linked Data team, **I want** a mistake in this setting to be found at the start, **so that** I do not find it by clicking.

**Acceptance Criteria:**

- [x] **AC-3.1** Given a `data-base` that is not an `http` or `https` URL, or has a query or a fragment When SPieGeL starts Then it refuses the configuration, and says which tenant is wrong
- [x] **AC-3.2** Given a `data-base` that ends in a slash When SPieGeL starts Then it works as without the slash, like `base`
- [x] **AC-3.3** Given a page in a cache When `data-base` changes Then the page has another entity tag, and the RDF has the same one, except that of a vocabulary, whose terms depend on it

- [x] **AC-3.4** Given a `data-base` with capitals in its scheme or host, or with the default port When SPieGeL starts Then it refuses the configuration, and says how to write it, because it is compared with the data letter by letter

## Questions and answers

1. **Why a setting, and not the `resource` of the endpoints?** SPieGeL could work out which endpoint describes a URI. But `resource` can hold variables in any order, several endpoints can fit, and terms of a vocabulary have rules of their own. *Answer: one setting, which is easy to predict.*
2. **What about a URI that has no endpoint in this environment?** *Answer: its link stays in the environment too, and gives `404`. That shows that the configuration is incomplete; a link that silently goes to production hides it.*

## Requirements

Amends **FR-HTML-10**: a link points to the IRI itself, or, in an environment with data of another one, to the same path there.
