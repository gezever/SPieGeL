# 0033. Read the data version from the store, and mark incomplete descriptions with a term of our own

- **Status:** Accepted
- **Date:** 2026-12-24

## Context

[Feature 002](../specs/002-cache-and-limits/spec.md) builds the cache, the entity tags and the ceiling on descriptions. Two of its questions outlive that feature, because paged lists, front pages and the dataset description will build on the answers.

### How SPieGeL learns that the data has changed

NFR-OPS-03 and [ADR 0020](0020-cache-key-and-entity-tag.md) tie the cache and the `ETag` to a data version per tenant, which the loading chain *signals*. Neither says how. The loading chain is outside SPieGeL ([ADR 0026](0026-system-boundary.md)), and may differ per domain.

| | A. SPieGeL asks the store | B. The loading chain calls SPieGeL |
|---|---|---|
| New data shows | after at most one interval | at once |
| Several nodes | each node asks for itself | the call has to reach every node |
| A node that was down, or restarts | reads the current version | has missed the call |
| Access | the read-only account that SPieGeL already has | an administration endpoint that has to be protected (NFR-SEC-08) |
| Cost | one small query per tenant, node and interval | none |
| What the loading chain does | writes one value to the store, as its last step | knows SPieGeL's nodes, and calls them |

### How a description says that it is incomplete

A description that reaches the ceiling is never cut off silently (NFR-OPS-09): it says so in the RDF and in a header. No common vocabulary has a term for it, and HTTP offers none either. `206 Partial Content` answers a request for a range, and the `Warning` header is obsolete (RFC 9111).

SPieGeL has published terms before: the problem types under `https://w3id.org/spiegel/problem/` ([ADR 0016](0016-problem-details-for-errors.md)).

## Decision

### The data version

1. **SPieGeL reads the data version from the store** (A), with a `SELECT` query that is part of the tenant's configuration, on the tenant's default data source. The query returns one row with one value: a literal or an IRI.
2. **The value is opaque.** SPieGeL compares its text and gives it no meaning or order: a release number, a date and a hash all work. Any other value is a new version.
3. **Each node reads it at a fixed interval**, 60 seconds by default, and once before it accepts its first request. A store that cannot be read does not stop SPieGeL from starting.
4. **The last value that could be read stays in use** while the store does not answer, or answers with something other than one value.
5. **A tenant without such a query, or whose version was never read, uses a fixed lifetime** for its descriptions, 10 minutes by default.
6. **The loading chain has three obligations** when a tenant has a version query:
    - the new version becomes visible *after* the new data, or in the same transaction;
    - it changes whenever the data changes, in any data source that the tenant's endpoints use;
    - a value is never used again for other data.

### The mark of an incomplete description

7. **SPieGeL gets a vocabulary, `https://w3id.org/spiegel/ns#`**, for what it states about its own responses and no existing vocabulary can express. It is not used for configuration, which stays YAML ([ADR 0028](0028-tenant-configuration-in-yaml.md)).
8. **Its first term is the class `IncompleteDescription`**: a document that leaves out a part of what its queries return, because the description reached the ceiling.
9. **An incomplete description says so twice:**
    - in the RDF, as a type of the *document*, not of the resource: `<…/doc/organisatie/42> a <https://w3id.org/spiegel/ns#IncompleteDescription>`;
    - in the header `Link: <https://w3id.org/spiegel/ns#IncompleteDescription>; rel="type"`, with the registered relation `type` (RFC 6903).
10. **The vocabulary is documented and published with SPieGeL**, like its other conventions (ADR 0026, decision 6). A term that has been released is never removed and keeps its meaning.

## Consequences

- SPieGeL needs no administration endpoint for its cache, and nobody has to empty one. A domain whose data already holds a version or a release date needs only a query.
- New data is visible up to one interval later in SPieGeL, and after that up to `max-age` later in caches outside it.
- **A loading chain that breaks its obligations gives old data for as long as the version stays the same**, and SPieGeL cannot notice. A restart does not solve it either, because clients still hold a valid tag. The remedy is to write another version. A loading chain that cannot meet the obligations leaves the query out and gets the fixed lifetime.
- While data is being loaded, SPieGeL can store descriptions of a half-loaded state, under the old version. They disappear with the new one. That is no worse than without a cache.
- During one interval after a load, two nodes can use different versions, so a client that reaches both can get a `200` where a `304` was possible. It never gets a `304` for a description that its node knows to be outdated.
- One version covers a whole tenant. A tenant that combines data sources with very different rhythms fetches all its descriptions again when one of them changes. When that costs too much, a version per data source can be added.
- Two nodes can keep different triples of the same incomplete description, under the same entity tag. A client that needs everything cannot rely on such a description anyway, and is told so.
- The namespace must be registered at w3id.org before the first release, together with that of the problem types, and both have to lead to their documentation.
