# A SPARQL endpoint for a domain

A domain can let everybody query its data with SPARQL. It does so only when it is configured, because it opens more than the pages of the domain do. This page is for whoever switches it on.

What clients can send and expect is in the [API contract](specs/008-sparql-endpoint/contracts/api.md).

## Before you switch it on

**A caller can query every graph that the account of the data source can read**, also one that no page of SPieGeL shows. SPieGeL checks that a query is a query, and bounds its use. What may be read is for the data source to decide. In a domain with [access levels](access-levels.md), this holds for the account of each level:

- [ ] **The account can only read, and only what is public,** or what its access level may see. SPieGeL refuses updates, but that is a second lock and not the first.
- [ ] **The store has a time-out of its own**, a little above that of SPieGeL. Otherwise some stores go on with a query that nobody waits for any more. A lower one also works, but then a caller gets a `502` instead of a `504`.
- [ ] **A limit of the store on the number of results is above `max-results`.** Otherwise it can leave out results without SPieGeL knowing. SPieGeL does recognise `ResultSetMaxRows` of Virtuoso in a table, and marks it as incomplete. For a `CONSTRUCT` above that limit, Virtuoso gives an error.
- [ ] **`SERVICE` and functions that reach outside are switched off**, where the store allows that.

## Switch it on

```yaml
spiegel:
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      prefixes:                         # callers need not declare these
        skos: http://www.w3.org/2004/02/skos/core#
      endpoints:
        sparql:
          kind: sparql
          path: /sparql
          data-source: public-store     # optional; otherwise the default data source
```

!!! warning "The default endpoints go away"
    A domain without `endpoints` gets a redirect and a document endpoint by itself. Once it configures one endpoint, it has only those that it configures. So add the [other two](https://github.com/milieuinfo/SPieGeL#configuring-spiegel) as well.

Then ask the endpoint about itself, and try a query:

```shell
curl https://data.example.org/sparql
curl https://data.example.org/sparql -H 'Accept: text/csv' \
  --data-urlencode 'query=SELECT ?concept ?label { ?concept skos:prefLabel ?label } LIMIT 10'
```

- A path has no variables. An endpoint of this kind has no other settings than these.
- A domain can have several, each with its own path and data source.
- Switching one on changes nothing for descriptions: their entity tags stay the same.

## The limits

These are the defaults:

```yaml
spiegel:
  query-log-secret: ${QUERY_LOG_SECRET} # optional, see below
  defaults:                             # for every tenant; a tenant can set each of them itself
    max-results: 10000                  # rows or triples in one result
    rate-limits:
      sparql:                           # per client
        per-minute: 120
        burst: 30
        concurrent: 2                   # queries that run at the same time, per node
  data-sources:
    store:
      timeout: 10s                      # for one query, and for one of a description
      query-pool: { size: 4, queue: 20, max-wait: 2s }   # queries of callers at once, and those that wait
```

- **Callers and descriptions have places of their own**, so costly queries do not keep the pages of the domain waiting. The data source can thus get as many queries at once as `pool` and `query-pool` have together, from each node.
- **For another time-out for callers**, configure the same store twice, under two names.
- **A higher `max-results` costs memory:** up to 75 MB for each place in `query-pool`.
- **People behind one address are one client,** unless they send a token. For an office or a notebook service, raise `concurrent`.

## The log

The log has no text of queries, because they can hold personal data ([ADR 0018](adr/0018-personal-data-in-requests-and-caches.md)). The entry of a request has these fields instead, next to its status and duration:

| Field | Contents |
|---|---|
| `spiegel.query_hash` | a keyed hash of the query. The same query has the same hash, so a slow one that comes back can be recognised |
| `spiegel.query_form` | `select`, `ask`, `construct` or `describe`; not for a query that is not valid |
| `spiegel.results` | the number of rows or triples, if there was a result |

The URL in the entry has the names of the parameters that SPieGeL knows, and `*` for others.

The key is `spiegel.query-log-secret`: a long, random text from the secret store of the platform, the same on every node. Change it at least as often as logs are deleted. Without it, each node makes a key when it starts, and hashes can only be compared within one node until it stops.
