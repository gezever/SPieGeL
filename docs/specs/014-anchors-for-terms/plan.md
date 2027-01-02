# Plan: go straight to a term of a vocabulary

**Status:** Carried out. Approved on 2027-01-02
**Specification:** [spec.md](spec.md)

## What there is

- `DescriptionLayout` gives every subject after the resource itself a `Section`. A blank node has an anchor there, `b1`, `b2` and so on; a resource with a URI has none.
- It leaves out a subject of which only the label and the class are known, if something refers to it (`isOnlyNamed`).
- `SpResource.documentInData` is the URI that the document has in the data. The URIs of the terms are that, with `#` and a fragment.
- The main part of every page has the anchor `content`, for the link that skips the top of the page.

## Choices

1. **`DescriptionLayout` gets the start of the URIs of the terms**, from the controller, which computes the same for JSON-LD already. Only for endpoints that describe a vocabulary; otherwise it is `null`, and nothing changes.
2. **`Section.anchor` is the fragment** for a subject that starts with it. An empty fragment, as in `/ns/model#`, gives none. If it has both a letter outside ASCII and a percent-encoded character, the letter is percent-encoded too, because a browser only finds that form.
3. **`isOnlyNamed` does not hold for a term**, so that each has its section.
4. **SPieGeL's own anchors give way.** On a page with terms they begin with `^`, as in `^b1` and `^content`. No IRI can have that character, so no term has such a name. At first SPieGeL only avoided the names of the terms on the page, but it does not know those that are missing (see the review below).
5. **The template puts the anchor on the `section`**, and the style sheet marks `section:target` like `dl:target`. A term gets some room above it, because the browser puts it against the edge of the window, where the top of the mark is out of sight.

## Steps, each with its tests and a commit

1. The anchors, the terms that were left out, and the names that clash.
2. The mark in the style sheet, and the tests in Chromium and Firefox.
3. Documentation: the README, FR-URI-03 and the specification of feature 010.

## How it is checked

- Tests for every criterion. That a browser really goes to the term, also with other letters and percent-encoding, is tested in Chromium and Firefox.
- A page of a resource and of a list, byte for byte the same as before.
- By hand, with the image and the vocabularies of a real store.

## Review

A review on 2027-01-02 reported two findings. Both were reproduced with a failing test, in Chromium and Firefox, and are solved:

1. A link to a term that is not on the page, such as `#b1`, could open the page at a blank node with that name, or at the main part for `#content`. This also happened when nothing on the page refers to that term.
2. A term with both a letter outside ASCII and a percent-encoded character in its fragment was not found.
