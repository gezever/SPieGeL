# SPieGeL

**SPieGeL** is an open-source, configurable Linked Data publishing server. Every resource is served in the representation the client asks for: HTML for people, and Turtle, RDF/XML, N-Triples, JSON-LD, JSON or RDF/JSON for machines.

> *Spiegel* is Dutch for *mirror*. A mirror shows the same thing in a different form, which is what content negotiation does for a resource on `/doc/` and `/ns/`. The capitals honour the founders (**S**tijn, **Pie**ter and **Ge**ert), and the **L** stands for Linked Data.

!!! info "Status"
    Early development, not ready for production. [Feature 001](specs/001-dereference-resource-as-rdf/spec.md), describing a resource in five RDF formats, [feature 002](specs/002-cache-and-limits/spec.md), caching descriptions and bounding the load, [feature 003](specs/003-json-ld-with-a-context/spec.md), JSON for web developers, [feature 004](specs/004-paged-lists/spec.md), lists in pages, [feature 005](specs/005-html-pages/spec.md), HTML pages for people, [feature 008](specs/008-sparql-endpoint/spec.md), a SPARQL endpoint, [feature 009](specs/009-html-elsewhere/spec.md), pages in another application, [feature 010](specs/010-vocabularies/spec.md), the terms of a vocabulary, and [feature 011](specs/011-access-levels/spec.md), access levels, are built.

## Where to start

- **[Analysis](analysis/README.md)**: why SPieGeL exists, what its predecessor does, what SPieGeL must do, and how it compares with existing tools.
- **[JSON-LD contexts](json-ld-contexts.md)**: how to use the JSON of a domain, and how to give its data short names.
- **[Names and labels](names-and-labels.md)**: how to give the pages of a domain good names.
- **[SPARQL endpoint](sparql-endpoint.md)**: how to let others query a domain, and what to check first.
- **[Access levels](access-levels.md)**: how to show more to callers with a token, and what the store and the identity provider need.
- **[Vocabulary](vocabulary.md)**: the terms that SPieGeL uses in its own responses.
- **[Architecture decisions](adr/README.md)**: the decisions taken so far, and why.
- **[Source code](https://github.com/milieuinfo/SPieGeL)** on GitHub.
- **[Contributing](https://github.com/milieuinfo/SPieGeL/blob/main/CONTRIBUTING.md)**: how to set up, run, debug and test SPieGeL on your own machine.

## Licence

[European Union Public Licence 1.2](https://github.com/milieuinfo/SPieGeL/blob/main/LICENSE) © 2026 Vlaamse Overheid, Departement Omgeving.
