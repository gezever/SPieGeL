# Glossary

**Access level**
:   A classification of data by sensitivity. The predecessor uses five levels: *public*, *internal*, *confidential*, *secret* and *top secret*. A user's level is derived from roles in an identity token. *Public*, the lowest level, is the level of an unauthenticated client.

**Ceiling**
:   The highest number of triples from the data source that a description may have, configured per domain. A description that reaches it is an *incomplete description*.

**Content negotiation**
:   The HTTP mechanism by which one URI returns different representations, chosen by the client's `Accept` header. See [RFC 9110 §12](https://www.rfc-editor.org/rfc/rfc9110#section-12).

**Content negotiation by profile**
:   Negotiating not only the *format* but also the *profile* of a representation, such as a lighter or richer description, or the same data in another model. See the W3C draft [Content Negotiation by Profile](https://www.w3.org/TR/dx-prof-conneg/).

**Context** (of JSON-LD)
:   A file that gives short names, its *terms*, to IRIs, and says what kind of values each has. A domain publishes numbered versions, which never change; the *context in use* is the one that descriptions refer to. See [JSON-LD contexts](../../json-ld-contexts.md).

**Data source**
:   A store that SPieGeL reads from. Initially a SPARQL endpoint; later possibly a relational database exposed as a SPARQL endpoint by Ontop through an R2RML mapping. Other non-RDF sources (files, Web APIs) reach SPieGeL only after an RML processor has loaded them into a store.

**Data version**
:   A value that identifies the state of a domain's data, such as a release number or the time of the last load. The loading chain writes it to the store, and SPieGeL reads it there. See [ADR 0033](../../adr/0033-data-version-from-the-store-and-incomplete-mark.md).

**Dereference**
:   To look up a URI over HTTP and get something useful back.

**Description**
:   What SPieGeL returns about a resource: the merged results of the queries configured for a document endpoint and a profile. See [ADR 0032](../../adr/0032-configured-queries-define-a-description.md).

**Domain** (also *tenant*)
:   A coherent body of published data with its own host name, data source and URI space, for example `imjv` (the Integrated Environmental Annual Report).

**ELI**
:   [European Legislation Identifier](https://eur-lex.europa.eu/eli-register/about.html). A URI scheme and ontology for legislation and legal decisions, with its own hierarchical path structure.

**Endpoint**
:   A URI template of a domain with the configuration to handle the requests that match it. Its *kind* says what it does: describe a resource (*document endpoint*), redirect, run SPARQL queries, show a page or serve static files. See [ADR 0031](../../adr/0031-configure-endpoints-by-kind.md). Not to be confused with a *SPARQL endpoint* that SPieGeL reads from, which is a data source.

**Entity tag** (also *ETag*)
:   A short text that identifies one version of a representation. A client sends it back in `If-None-Match` to ask whether its copy is still current, and gets `304 Not Modified` if so. See [ADR 0020](../../adr/0020-cache-key-and-entity-tag.md).

**Event stream** (also *LDES*)
:   A [Linked Data Event Stream](https://semiceu.github.io/LinkedDataEventStreams/): an append-only collection of versions of resources, fragmented so that a client can replicate it and stay in sync. Complementary to SPieGeL's resource endpoints, which serve the current state (see [ADR 0006](../../adr/0006-resources-and-event-streams.md)).

**Hash URI**
:   A URI with a fragment, such as `/ns/cbb#Exploitatie`, that identifies a thing described in the document at the URL before the `#`. A client does not send the fragment to the server. See [Cool URIs §4.1](https://www.w3.org/TR/cooluris/#hashuri).

**Hexagonal architecture** (also *ports and adapters*)
:   An architecture in which the domain core depends only on interfaces (*ports*). Technology-specific code (*adapters*) implements or calls those interfaces. See [Hexagonal design](../05-architecture/hexagonal-design.md).

**`id` / `doc` / `ns`**
:   The three URI types of the Flemish URI standard for data. `id` identifies a thing, `doc` is the web document about it, and `ns` is a vocabulary namespace. A request for an `id` URI is answered with `303 See Other` to the matching `doc` URI. They are SPieGeL's defaults; a domain can configure other patterns.

**Incomplete description**
:   A description that leaves out a part of what its queries return, because it reached the ceiling. It always says so, with a term from [SPieGeL's vocabulary](../../vocabulary.md).

**Incomplete result**
:   The result of a SPARQL query with more rows or triples than SPieGeL returns. It says so in a header, with the term [`spiegel:IncompleteResult`](../../vocabulary.md#incompleteresult).

**Label file**
:   A file in Turtle with labels for properties and classes that the data source of a domain does not have. Only pages in HTML use it. See [Names and labels](../../names-and-labels.md).

**Large property**
:   A property that can have so many values that a description holds only the first ones. The configuration declares it. All its values that are IRIs are in a *list*. See [ADR 0015](../../adr/0015-paged-lists-as-resources.md).

**List**
:   All values that a resource has for one large property, as far as they are IRIs: its *members*. It has a URI of its own and is published in *pages*.

**Page** (in HTML)
:   What a visitor sees of a resource, a page of a list or an error: the format `text/html`. See [ADR 0027](../../adr/0027-html-rendered-on-the-server.md).

**Page** (of a list)
:   A part of a list, with the label and type of each member and links to the first, the previous and the next page.

**Predecessor**
:   The NetKernel-based Linked Open Data platform that SPieGeL replaces.

**Prefixed name**
:   A name such as `skos:prefLabel`, which stands for an IRI by way of the prefix `skos`.

**Profile**
:   A named specification that a representation conforms to, for example "summary" or "full", or "Data Cube" versus "SOSA observation". In SPieGeL, each profile of a document endpoint has its own queries, and one of them is the default.

**R2RML**
:   [RDB to RDF Mapping Language](https://www.w3.org/TR/r2rml/). A W3C Recommendation (2012) for exposing relational data as RDF. Generalised by RML. Ontop uses R2RML to translate SPARQL queries into SQL per request.

**Rate limit**
:   The number of requests that one client may send in a period. SPieGeL answers what exceeds it with `429 Too Many Requests`. See [ADR 0022](../../adr/0022-edge-concerns.md).

**Resource URI template**
:   The template with which a document endpoint builds the URI of the resource it describes, from the variables of its own URI template.

**RML**
:   [RDF Mapping Language](https://rml.io/). A declarative language for generating RDF from heterogeneous sources: relational databases, CSV, JSON, XML, Web APIs and streams. It generalises R2RML and is specified in modules (RML-Core, RML-IO, RML-CC, RML-FNML, RML-Star, RML-LV) by the W3C Knowledge Graph Construction Community Group.

**Skolem IRI**
:   An IRI that replaces a blank node, conventionally under `/.well-known/genid/`. See [RDF 1.1 Concepts §3.5](https://www.w3.org/TR/rdf11-concepts/#section-skolemization).

**SPARQL endpoint** (of a domain)
:   An endpoint of the kind `sparql`, which runs the queries of callers on one data source, after a check and within limits. A domain only has one if it [configures it](../../sparql-endpoint.md).

**Stored description**
:   A description that SPieGeL keeps in its cache.

**URI template**
:   A pattern such as `/doc/{concept}/{id}` that SPieGeL matches against incoming requests. It may hold variables and patterns. Each endpoint has one.
