# Vocabulary

SPieGeL states a few things about its own responses that no existing vocabulary can express. For those it has the terms on this page ([ADR 0033](adr/0033-data-version-from-the-store-and-incomplete-mark.md)). A term that has been released is never removed and keeps its meaning.

The namespace is `https://w3id.org/spiegel/ns#`, with the usual prefix `spiegel`.

!!! note "Not registered yet"
    The namespace will be registered at w3id.org before the first release. Until then, its URIs do not lead to this page.

## IncompleteDescription

| | |
|---|---|
| **URI** | `https://w3id.org/spiegel/ns#IncompleteDescription` |
| **Type** | `rdfs:Class` |
| **Label** | Incomplete description |
| **Definition** | A document that leaves out a part of the description of a resource, or of a page of a list, because that has more triples than SPieGeL returns. |

The *document* has this type, not the resource that it describes:

```turtle
@prefix foaf: <http://xmlns.com/foaf/0.1/> .
@prefix spiegel: <https://w3id.org/spiegel/ns#> .

<https://data.example.org/doc/organisatie/42>
  a spiegel:IncompleteDescription ;
  foaf:primaryTopic <https://data.example.org/id/organisatie/42> .
```

The response has the same statement in a header, for a client that does not read the RDF:

```http
Link: <https://w3id.org/spiegel/ns#IncompleteDescription>; rel="type"
```

**What it means for a client.** Every triple that is there is true, but no conclusion can be drawn from one that is not. Which triples are left out is not defined, and can differ between two requests, also under the same entity tag. Do not take such a description as a copy of all data about the resource.

**On a page of a list**, the *page* has this type. Only labels and types of members are missing then: the page still has all its members, and a link to the next page if there is one. Whoever only collects the members can ignore the mark.

**A description that holds only the first values of a [large property](analysis/01-context/glossary.md)** does not have this type for that reason. It has a link to the list, `hydra:collection`, which says of which property there is more.

**What it means for whoever publishes the data.** The resource has more triples than the ceiling of its domain. Let the queries of the endpoint select less, or raise `max-triples` for the domain. The log entry of the request names the endpoint, with `spiegel.ceiling_reached`.

## IncompleteResult

| | |
|---|---|
| **URI** | `https://w3id.org/spiegel/ns#IncompleteResult` |
| **Type** | `rdfs:Class` |
| **Label** | Incomplete result |
| **Definition** | The result of a SPARQL query that leaves out rows or triples, because there are more than SPieGeL returns. |

The *response* has this type. It says so in a header:

```http
Link: <https://w3id.org/spiegel/ns#IncompleteResult>; rel="type"
```

SPARQL JSON and XML also have the URI in the `link` of their `head`. A graph does not have it among its triples, because these are exactly what the query asked for.

**What it means for a client.** Every row or triple that is there is right, but a count, a sum or a missing value says nothing. Which results are left out is not defined without an `ORDER BY`. Ask for less, let the query do the counting, or get the results in parts with `ORDER BY`, `LIMIT` and `OFFSET`.

**What it means for whoever publishes the data.** The result has more rows or triples than `max-results` of the domain, or more than 20 MB. It can also have reached the limit of a Virtuoso data source.
