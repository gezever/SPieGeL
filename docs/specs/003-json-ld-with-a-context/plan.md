# Implementation plan: Feature 003

**Status:** Carried out, except for the code review in a fresh session
**Date:** 2026-12-28
**Specification:** [JSON-LD that a web developer can use](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `003-json-ld-with-a-context`, and at least one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

- **A standard processor judges the result.** Tests read the JSON-LD with Jena, which uses Titanium, and compare the graph with that of the Turtle response. The library stays out of the code that writes.
- **Random graphs** go through the writer in the build, with fixed seeds so that a failure can be repeated. They found two errors in the trial that no written example had shown.
- The **stub store** already takes its data from a Turtle file; it gets resources for the criteria of Stories 1 to 3.

## Design choices

Choices 1 to 7 rest on a throwaway program that was run on 2026-12-28 with Jena 6.2.0, Titanium 1.7.0 and Jackson 3.1.8, on Java 21. [What it showed](#what-was-tried) is below. What outlives this plan is in [ADR 0017](../../adr/0017-framed-json-ld-with-a-frozen-context.md), as amended.

### Writing the document

1. **SPieGeL writes the document itself, from the graph to the bytes**, with Jackson's streaming generator, which Spring Boot already brings. The alternative, a tree by SPieGeL and names by Titanium, takes twenty times as long, makes a bare string of a link, and would need the bounds on the nesting all the same.
2. **The writer walks the graph twice, in the same way.** The first walk writes nothing, and counts how often each node is written and which ones only get an `id`. The second one then knows which blank nodes need an `id`. Whether something is written more than once cannot be seen from the number of references alone: a blank node with one reference is repeated together with the resource that it belongs to.
3. **A list has no `id` in JSON-LD**, so a node with a list in it is written in full once. After that, it has only its `id`. A list counts as one only if exactly one node refers to it, by a property that is not itself part of a list. Otherwise a list that contains itself through its members would be written twice. A list as a class (`rdf:type`) does not count either, because `type` holds only names; its nodes are written as they are.
4. **Text with and without a language shares one key.** Both kinds are collected before anything is written, because a JSON object with the same key twice loses one of them without a warning.
5. **An IRI that JSON-LD would take for a prefixed name** is found in the first walk: its scheme is a prefix of the context, and no `//` follows. That happens when somebody forgot a prefix declaration while making the data. The document then has `"@context": ["https://…/v1.0.jsonld", { "skos": null }]`, or only the second part in JSON, and writes that prefix's names in full. The data stays as wrong as it is in Turtle, instead of being silently repaired in one format.
6. **The order is fixed as far as it can be:** the resource, then other subjects by IRI, then blank nodes. Within an object, `id` and `type` come first. The order of the other keys and of values follows the graph, and can differ from one fetch to the next. The entity tag is weak, so that is allowed.
7. **The ceiling of the domain also bounds what is repeated**, so the web adapter gets to know it. The text in what is repeated has a bound of its own, 4 MB, because one node with a long text can make a document of hundreds of megabytes within the ceiling. That bound does not depend on the memory, so that every node gives the same document.

### The context

8. **The web adapter reads, checks and holds the contexts.** The core is not involved: a context is about one format. `spiegel-bootstrap` finds the files and passes their content, as it does with the rest of the configuration (ADR 0028). When `/sparql` needs a context too ([ADR 0024](../../adr/0024-json-ld-from-sparql-construct.md)), it can move.
9. **SPieGeL reads a context with a reader of its own**, on Jackson, that knows only what [FR-3](spec.md#fr-3-the-context) allows and refuses the rest. Titanium would accept all of JSON-LD, and could fetch other contexts. A test holds the two together: for each context in the tests, Titanium has to understand every term as SPieGeL does.
10. **A value is matched to a term by predicate and kind.** The kinds are link, a datatype, text with languages, and plain text. A term whose datatype is `xsd:string` is the same as one for plain text.
11. **Two minor versions of one major version are compared term by term**, after their IRIs have been written out in full: name, IRI, kind and containers have to be equal. Versions are ordered by number, so `v1.10` comes after `v1.9`.
12. **For a domain without a context** the writer gets one made from the prefixes of the description, without terms. A prefix is left out if JSON-LD does not allow its name, if it is called `id` or `type`, or if it is a common scheme.

### Serving

13. **The contexts have a controller of their own**, registered per domain by `EndpointRegistrar` at `/context/{file}`, for every domain. It is not an `EndpointController`, so requests for it are not counted. It looks up the name in a map; no path is ever made of it.
14. **`application/json` is a sixth `RdfFormat`**, after JSON-LD in the order of preference. Which formats are available depends on the domain, so the negotiation, the `Link` headers and the message of a `406` get the formats from the domain. The routes with `.json` exist for every domain, so that one without a context answers `406` and not `404`.
15. **The configuration version covers the context in use**, by its version and content. Newer and older ones do not count: they change no description.

### What goes

16. **The turns for large JSON-LD** (feature 002, choice 19) and the detour for the class loader of `jakarta.json` (feature 001). Neither is needed when Titanium no longer writes. The bound on the memory of large responses stays.

### Settings

```yaml
spiegel:
  tenants:
    example:
      json-ld:
        contexts: file:/etc/spiegel/contexts/example/   # holds v1.0.jsonld, v1.1.jsonld, …
        version: v1.0                                   # the one in use; the highest by default
```

`contexts` is a folder, as Spring names one: with `file:` or `classpath:` in front, and refused without, because Spring would otherwise look in the jar. A file in it with another name than `v{major}.{minor}.jsonld` is refused, so that a typing error does not hide a version. Both settings exist per domain only: domains do not share names.

## Steps

### 1. The context

The settings, the files, the reader, the checks between versions, and the paths under `/context/` that endpoints may no longer have.

**Proves:** AC-4.3 to AC-4.5, AC-6.3 as far as starting goes.

As built:

- A name in a context has letters, digits, `_`, `-` and `.`, and starts with a letter, a digit or `_`. An IRI needs `//` after its scheme, or the scheme `urn`, `mailto` or `tel`; anything else counts as a prefixed name whose prefix has to be defined. A typing error in a prefix is thus found.
- A name that is in the file twice is refused. JSON readers usually take the last one without a warning.
- The start names every faulty file, and for each file the first thing that is wrong with it.
- Hidden files in the folder are skipped, because Kubernetes puts some next to the files of a ConfigMap. Every other file has to be a version, and one that cannot be read is refused by name. Skipping it would silently bring an older context into use.
- An endpoint is also refused if its path is as specific as `/context/{file}` and can match the same, such as `/{id}/context`. So is one that ends in the name of a version, such as `/{id}/v1.0`: with a format suffix, Spring prefers it to the route of the contexts.
- The reader does not use Jena's vocabulary classes. The configuration is read before Jena has started, and they fail then.

### 2. The writer

A class in the web adapter that makes a document from a graph, the resource, a context and a bound; not used yet. Unit tests per rule, the random graphs, and the unusual shapes: many paths to the same nodes, a chain of 9,000 levels, a list of 4,500 members.

This is the largest step, and stands on its own, so that it can be reviewed by itself.

**Proves:** the rules behind Stories 1 to 3, not yet end to end.

As built:

- `JsonLdWriter` writes, `RdfLists` finds the lists, and `PrefixedNames` shortens IRIs and finds the prefixes to switch off.
- The first walk of choice 2 writes the whole document to nowhere, instead of only counting. That keeps one set of rules, and costs about 1 ms for 10,000 triples. A description without blank nodes needs only one walk.
- What is cut off below ten levels follows in the order in which it was cut off, so that a long chain is not repeated.
- A blank node about which nothing is known has an `id`, because JSON-LD drops an empty object.
- Every build writes 4,000 random graphs, with and without a context. 150,000 were tried once, without a difference. Each of five rules was switched off once, and a test failed every time.
- Text with a base direction has `@direction`, so it is not lost in the JSON. A statement about a statement (RDF 1.2) cannot be written, as before.

### 3. JSON-LD with a context, and without one

`DocumentController` uses the writer for JSON-LD, the controller serves the contexts, and the configuration version covers the one in use.

**Proves:** AC-1.1 to AC-1.6, AC-2.1 to AC-2.6, AC-3.1 to AC-3.6, AC-4.1, AC-4.2, AC-4.6, AC-4.7, AC-6.1, AC-6.3.

As built:

- `ContextController` serves the files, also for a domain without contexts, so that a context never reaches an endpoint such as `/{concept}/{id}`. A name is looked up as it was sent; one that is percent-encoded gives `404`.
- Each domain has one writer, so a term with several values where it stands for one gives one warning per start.
- What JSON-LD cannot express, a statement about a statement, gives `406` or the next format that the client accepts, as RDF/XML already did. The message names the formats.
- The detour for the class loader of `jakarta.json` is gone already, because nothing uses it any more. Step 5 removes the turns.
- For 4,000 triples with 2 to the power 1,000 paths, a response is 1 MB. Without the bound on what is repeated, it was 429 MB.
- A failed assertion that quotes a document of many megabytes makes Surefire count the test as passed. Tests on large documents compare only the length.

### 4. `application/json`

The sixth format, the formats per domain, and the `Link` header for the context. The criteria of feature 001 that name five formats, or `406` for `application/json`, get a note with the new behaviour.

**Proves:** AC-5.1 to AC-5.5, AC-6.2.

As built:

- For AC-5.2, Titanium itself fetches the JSON and follows the `Link` header, so the test does not depend on what we think a processor does.
- Without a prefix to switch off, a document in JSON has no `@context` at all.
- A suffix `.json` on a domain without a context gives `406` with a detail of its own, before the data source is asked. The message for an unknown `_format` names the formats of that domain.
- A `304` has the link to the context when it has the other links, so a cache does not lose it.

### 5. Closing

- Remove what choice 16 names, and update the known limits of features 001 and 002.
- **Measure**, with the result in this plan: JSON-LD and JSON as in [feature 002](../002-cache-and-limits/plan.md#measured-performance), 10,000 triples in one property, and again the client that asks for much. The memory test with slow clients is repeated, because a document can now hold up to twice the triples of its description.
- Run the tests on Java 21 as well.
- The development configuration gets a context for the test dataset. By hand: every story against Fuseki, and a page of plain JavaScript that shows a resource without a library.
- Documentation: how to write and extend a context, with the two steps of a roll-out; the API contract, the README, the glossary and the module structure.
- Tick the criteria, and run a code review in a fresh session.

**Proves:** the non-functional requirements.

As built:

- The turns are gone. Neither other clients nor the memory need them any more, see below.
- [JSON-LD contexts](../../json-ld-contexts.md) explains how to use the JSON, and how to write, extend and roll out a context. The [API contract](contracts/api.md) has what is new for clients.
- The development configuration has a context for the test dataset. By hand, the redirect, the descriptions and the context were tried against Fuseki, and a page of plain JavaScript on another origin showed a resource, its address and its linked resources, in WebKit.

## Measured performance

Measured on 2026-12-28 in the same way as [feature 002](../002-cache-and-limits/plan.md#measured-performance): the executable jar on Java 21, with 2 processors and a heap of 1 GB, on a laptop (Apple M5 Pro), with a stub as data source. Each row is 1,040 requests, 16 per second, after a warm-up.

| Request | Median | 95th percentile | Feature 002 | Required |
|---|---|---|---|---|
| Not stored, 100 triples, added: Turtle | 4.8 ms | 6.3 ms | 5.7 ms | 50 ms |
| JSON-LD | 4.1 ms | 5.1 ms | 4.9 ms | |
| JSON | 3.6 ms | 4.3 ms | | |
| Stored, 1,000 triples: Turtle | 3.0 ms | 3.8 ms | 4.8 ms | 50 ms |
| JSON-LD | 1.9 ms | 2.7 ms | 10.3 ms | |
| JSON-LD without a context | 1.8 ms | 2.5 ms | | |
| JSON | 1.9 ms | 2.4 ms | | |
| `304`, JSON | 1.4 ms | 2.1 ms | 2.2 ms | 20 ms |

Large stored descriptions, 10,000 triples each, 100 requests per row, 4 per second:

| Description, as JSON-LD | Size | Median | 95th percentile | Required |
|---|---|---|---|---|
| 20 properties | 0.4 MB | 6.3 ms | 11.5 ms | 100 ms |
| One property with 10,000 values | 0.4 MB | 7.0 ms | 11.8 ms | 100 ms |
| Text of 400 characters, in nodes that are repeated up to the bound | 8.2 MB | 22.6 ms | 27.8 ms | 100 ms |

As Turtle, the last takes 43.8 ms at the 95th percentile, for 4 MB.

**One client that asks for much**, 100 times at once and then 8 times per second, for each of these three: others had their small descriptions within 4 ms at the 95th percentile, without the turns. One of them once took 282 ms, next to the documents of 8 MB.

**Memory**, with a cache that is full of descriptions with long text:

| Situation | Live heap |
|---|---|
| Full cache | 190 MB |
| 200 slow clients for documents of 8 MB | 323 MB |
| 1,900 slow clients for documents of 1.2 MB | 402 MB |
| 40 clients that keep asking for new documents of 8 MB, and a full queue for a data source that does not answer | 709 MB |
| The same, with 1,000 slow clients | 662 MB |

SPieGeL survived all of these. It answered another client within 11 ms each time that this was tried, which was with slow clients. It refused large documents with `503` while slow clients held the room for them, as choice 20 of feature 002 intends. The numbers say nothing about a real store or a network.

## What was tried

| Question | Result |
|---|---|
| Does a standard processor read back the same triples? | Yes, for 120,000 random graphs, half with a context and half without. They had circles, shared blank nodes, lists, unusual text and IRIs that look like prefixed names, and small bounds on what is repeated |
| Is an `id` needed only for a blank node with several references? | **No.** That rule lost the identity of a blank node in 8 % of the graphs. Hence choice 2 |
| What does writing cost? | 0.3 ms for 1,000 values and 3 ms for 10,000, also in one property. Titanium's framing takes 2.3 s for the last |
| Does the nesting stay bounded? | Yes. 6,000 triples with 2 to the power 1,500 paths give 1.2 MB in 29 ms. A chain of 9,000 blank nodes is cut every ten levels |
| Does a client with an older copy of a context notice a new name? | No, the value is gone without a warning. Hence a new version for every addition |
| Can a prefix be switched off in one document? | Yes, for JSON-LD as well as for JSON with the context in a `Link` header |
| Can text without a language be in a language map? | Yes, under `@none` |

## Known limits

- **An identifier that ends in `.json`** can no longer be described under its own URL, on any domain: the ending is now a format suffix, as `.ttl` and the others already were. Whether any domain has such identifiers has not been checked.
- **RDF/JSON loses a statement about a statement** (RDF 1.2) without a warning: Jena writes an empty object for it. That was so before this feature, and is not solved here.
- **What a repeated node looks like can depend on the data** in extreme cases: below ten levels, beyond the bound on repeating, and with a list in it. It is then a link with only an `id`, a form that a client has to expect anyway.
- **Text with a base direction** (RDF 1.2) keeps it in the JSON, but not every JSON-LD processor makes RDF of it, because JSON-LD 1.1 has no standard way for that. Whether any domain has such text has not been checked.
- **SPieGeL cannot see that a published file was edited.** The CI of the configuration repository has to check that, and does not exist yet.
- **Contexts are written by hand** until the generator exists. A mistake in one, once published, stays until the next major version.

## Not in this plan

What the specification lists as a non-goal.
