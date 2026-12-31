# JSON-LD contexts

A domain that has a *context* offers its data as JSON that a web developer can use without knowing RDF. The context gives short names to the properties and classes of the domain. This page is for whoever writes such a context, and for whoever uses the JSON.

What SPieGeL does with a context, and why, is in the [specification](specs/003-json-ld-with-a-context/spec.md) and in [ADR 0017](adr/0017-framed-json-ld-with-a-frozen-context.md).

## Use the JSON

```javascript
const response = await fetch("https://data.example.org/doc/organisatie/42.json");
const [resource] = (await response.json())["@graph"];

resource.label.nl[0];              // "Voorbeeldbedrijf"
resource.adres[0].straat[0];       // "Voorbeeldstraat"
resource.moederbedrijf[0].id;      // the URI of a linked resource
resource.moederbedrijf[0].label;   // and what the description says about it
resource.meting?.map(Number);      // numbers are text, exactly as in the data
```

- `@graph` is always an array, and the resource is always its first object. What refers to the resource, if the domain includes that, comes after it.
- A property that the resource does not have is absent, so use `?.`.
- Values are in arrays, also when there is one, unless the context says otherwise. Text is grouped by language. Text without a language is under `@none`.
- A link is an object with an `id`. Within ten levels, and as long as the document does not grow too much, it also holds what the description says about that resource. If there is only an `id`, look in the rest of `@graph`, or fetch it. In the document of a [vocabulary](specs/010-vocabularies/contracts/api.md#json-ld-and-json), a term is never nested: it has an object of its own in `@graph`.
- Numbers, dates and booleans are text, so that nothing is rounded. Note that `"false"` counts as true in JavaScript.
- **Only the names in the context are stable.** A name with a colon, such as `ex:oppervlakte`, belongs to a property that has no short name yet. It can get one later.

### Go through a list

A property with very many values, such as the members of a collection, has only its first ones in the description. The object under `collection` then leads to the list:

```javascript
const [collection] = (await (await fetch("https://data.example.org/doc/collectie/dossier.json")).json())["@graph"];
const list = collection.collection?.find(
  (each) => each.memberAssertion.property.id === "http://www.w3.org/2004/02/skos/core#member");

const members = [];
let url = list?.id;
while (url) {
  const response = await fetch(url, { headers: { Accept: "application/json" } });
  const [page] = (await response.json())["@graph"];
  members.push(...page.member);     // each with its id, type and label
  url = page.view.next?.id;         // absent on the last page
}
```

- If `collection` is absent, the description has all values.
- The links in the JSON have no format, so ask for JSON in `Accept`. The `Link` header has the same links with `rel="next"` and so on, in the format of the request.
- The first object of a page is the list, and the second is the resource with the same members under the property itself.
- When the data changes while you go through a list, a member can come twice or not at all.

For a client with a JSON-LD library, `.jsonld` is the same document with a reference to its context. Such a client finds the same triples as in Turtle.

## Write a context

Put the file in a folder of the domain, with the name `v1.0.jsonld`, and name that folder in the configuration:

```yaml
spiegel:
  tenants:
    example:
      json-ld:
        contexts: file:/etc/spiegel/contexts/example/   # or classpath:
        version: v1.0                                   # optional: the highest is the default
```

This context has one of every kind of name:

```json
{
  "@context": {
    "id": "@id",
    "type": { "@id": "@type", "@container": "@set" },

    "ex": "https://data.example.org/ns/example#",
    "foaf": "http://xmlns.com/foaf/0.1/",
    "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
    "xsd": "http://www.w3.org/2001/XMLSchema#",

    "Organisatie": "ex:Organisatie",

    "label": { "@id": "rdfs:label", "@container": ["@language", "@set"] },
    "moederbedrijf": { "@id": "ex:moederbedrijf", "@type": "@id", "@container": "@set" },
    "opgericht": { "@id": "ex:opgericht", "@type": "xsd:date", "@container": "@set" },
    "straat": { "@id": "ex:straat", "@container": "@set" },

    "page": { "@id": "foaf:page", "@type": "@id", "@container": "@set" },
    "primaryTopic": { "@id": "foaf:primaryTopic", "@type": "@id", "@container": "@set" }
  }
}
```

| For | Write |
|---|---|
| `id` and `type` | as above; both are required |
| a prefix | a name with an IRI that ends in `/`, `#` or another separator |
| a class or a datatype | a name with its IRI or prefixed name |
| a property with links or nested objects | `"@type": "@id"` |
| a property with dates, numbers and so on | `"@type"` with the datatype |
| a property with text in languages | `"@container": ["@language", "@set"]` |
| a property with other text | only `"@container": "@set"` |

- **Always write `@set`.** Without it, a single value is not in an array and several values are, so the shape depends on the data. SPieGeL logs a warning when that happens.
- **Look at the data first.** A value of another kind than its name says does not get that name: a number among dates goes under `ex:opgericht`. A property that has two kinds of values can have two names, one for each.
- **Add a prefix for every vocabulary in the data**, also for properties without a short name. Without it, their name is a full IRI, such as `http://www.w3.org/2004/02/skos/core#prefLabel`.
- **Give the links of SPieGeL itself a name**: `page` and `primaryTopic`, as above. The class `https://w3id.org/spiegel/ns#IncompleteDescription` marks a description that [leaves something out](vocabulary.md).
- **Add the terms for lists** if the domain has large properties, as [below](#terms-for-lists).
- **Take the names seriously.** Clients build on them, and they stay until the next major version.

SPieGeL understands only what is on this page, and refuses to start with anything else, such as `@vocab` or a reference to another context. It then names the file and what is wrong with it. That way a mistake never reaches a client.

### Terms for lists

A domain with [large properties](https://github.com/milieuinfo/SPieGeL#large-properties) needs names for what SPieGeL says about their lists. Add these to its context, in a new version if there is one already:

```json
"hydra": "http://www.w3.org/ns/hydra/core#",
"Collection": "hydra:Collection",
"PartialCollectionView": "hydra:PartialCollectionView",
"collection": { "@id": "hydra:collection", "@type": "@id", "@container": "@set" },
"memberAssertion": { "@id": "hydra:memberAssertion", "@type": "@id" },
"subject": { "@id": "hydra:subject", "@type": "@id" },
"property": { "@id": "hydra:property", "@type": "@id" },
"member": { "@id": "hydra:member", "@type": "@id", "@container": "@set" },
"view": { "@id": "hydra:view", "@type": "@id" },
"first": { "@id": "hydra:first", "@type": "@id" },
"previous": { "@id": "hydra:previous", "@type": "@id" },
"next": { "@id": "hydra:next", "@type": "@id" }
```

These are the only terms without `@set`, because SPieGeL writes them itself and there is never more than one. If the domain already uses one of these names for something else, choose another: SPieGeL looks at the IRIs. It logs which terms are missing when it starts, and uses names such as `hydra:member` for them.

Use the same prefixes in the context as in the configuration of the large properties. SPieGeL does not start if one name stands for two namespaces.

## Extend a context

**A published file never changes.** Clients keep it for a year, and one with an old copy does not know a new name. A JSON-LD library then skips the value, without a warning. So every change is a new file next to the old ones:

| Change | Next version after `v1.1` |
|---|---|
| add names or prefixes | `v1.2` |
| change or remove one | `v2.0` |

Copy the last file, change the copy, and keep all earlier files: documents that refer to them exist for as long as somebody kept them. SPieGeL does not start if a version is missing, or if a minor version changes a name. It cannot see that a published file was edited, so check that in the review of the configuration.

**Roll it out in two steps** when several nodes serve the domain:

1. Add the file on every node, with `version` still on the old one.
2. When all nodes have it, change `version` to the new one, or leave it out.

In one step, a new node could refer to a context that an old node does not have yet.

When another version comes into use, all entity tags of the domain change, and clients fetch their documents again.
