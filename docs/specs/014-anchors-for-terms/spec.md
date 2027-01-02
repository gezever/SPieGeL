# Feature 014: Go straight to a term of a vocabulary

**Status:** Built. Approved on 2027-01-02, with both proposed answers. See the [plan](plan.md)
**Created:** 2027-01-02
**Branch:** `014-anchors-for-terms`

---

## Problem Statement

A class or property often has a URI such as `https://data.example.org/ns/model#Installation`. Since [feature 010](../010-vocabularies/spec.md), its document describes it together with all other terms. Programs find it there. A visitor does not: the browser opens the top of a page with dozens of terms, and the visitor has to search for the one that the link was about. Every link to a class or a property on every other page does this.

FR-URI-03 and [ADR 0031](../../adr/0031-configure-endpoints-by-kind.md) already ask for an anchor for each term. Feature 010 left it out, because HTML was on hold.

## Goals

- A link to a term opens the page of its vocabulary at that term.
- A visitor sees which term it is.
- It works without configuration, and without a script in the page.

## Non-Goals

- **Another design for these pages**, such as a table of contents, groups by kind, or readable class expressions (FR-RA-05). Work on HTML is on hold.
- **Terms without a `#`.** They have a URL of their own, and need no anchor.
- **Fragments on other pages**, of endpoints that do not describe a vocabulary.
- **The formats for data.** They do not change.

**Terms:** the *fragment* is what follows the `#` in a URI. The browser keeps it to itself: SPieGeL never sees it, so the page has to hold all anchors.

## User Stories

### Story 1: Arrive at the term

**As a** visitor, **I want** a link to a term to bring me to that term, **so that** I can read what it means without searching.

**Acceptance Criteria:**

- [x] **AC-1.1** Given an endpoint with `describes: document-and-fragments` When a browser opens the URI of a term in its document Then it shows the page at the heading of that term
- [x] **AC-1.2** Given a page that links to a term When a visitor follows the link Then AC-1.1 applies, also from another page, and with a [`data-base`](../013-links-in-the-environment/spec.md)
- [x] **AC-1.3** Given a term with letters outside ASCII, or with a percent-encoded character, in its fragment When a browser opens its URI Then it finds the term
- [x] **AC-1.4** Given a vocabulary whose own URI is a fragment, such as `/ns/model#ontology` When a browser opens it Then it shows the top of the page, which is about the vocabulary
- [x] **AC-1.5** Given a fragment that is no term of the document, or a term that was left out because of `max-triples` When a browser opens it Then it shows the top of the page, as now

### Story 2: See which term it is

**As a** visitor, **I want** to see where I have arrived, **so that** I do not read about the term next to it.

**Acceptance Criteria:**

- [x] **AC-2.1** Given a visitor who arrives at a term When the page shows it Then it is marked, in the same way as a blank node that a visitor arrives at
- [x] **AC-2.2** Given a term of which the data gives only a label and a class When another term refers to it Then it still has a place of its own on the page. Now it is left out there, because such a resource mostly belongs to others
- [x] **AC-2.3** Given these pages When an automated check for WCAG 2.1 A and AA reads them Then it finds nothing

### Story 3: Anchors that do not clash

**As a** publisher, **I want** to be free in how I name my terms, **so that** no name breaks a page.

**Acceptance Criteria:**

- [x] **AC-3.1** Given a term that is called `content` or `b1`, as SPieGeL calls anchors of its own When a browser opens its URI Then it shows the term, and the other links on the page still work
- [x] **AC-3.2** Given any page When its anchors are counted Then each of them is there once
- [x] **AC-3.3** Given a page without terms of a vocabulary When it is made Then it is the same as before

## Questions and answers

1. **What is the name of an anchor?** *Answer: exactly the fragment, as ADR 0031 says.* Browsers look for that first, and then for the decoded form, so no script is needed.
2. **Who gives way if two names are the same?** *Answer: SPieGeL. The URI of a term is public and stays, and SPieGeL's own anchors mean nothing outside the page.*

## Requirements

Completes **FR-URI-03**, and with it the consequence of ADR 0031 on anchors.
