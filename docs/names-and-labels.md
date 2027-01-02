# Names and labels on pages

SPieGeL shows every resource as a page in HTML, without any settings. This page is for whoever configures a domain and wants its pages to read well: the name of the domain, its languages, and names for properties and classes.

What a page holds, and why, is in the [specification](specs/005-html-pages/spec.md) and in [ADR 0027](adr/0027-html-rendered-on-the-server.md).

## The name of the domain

```yaml
spiegel:
  tenants:
    example:
      name:
        nl: Voorbeelddomein
        en: Example domain
```

The name is at the top of every page and in its title. One text for all languages also works: `name: Example`. Without a name, it is the host name of `base`.

## The languages

```yaml
spiegel:
  defaults:
    languages: [nl, en]     # the default; a tenant can have its own, which replaces it
```

The order is that of preference:

- **Links and headings** have the label in the first language that there is one in. Without a match, a label without a language comes next, and then one in any other language. A tag matches its variants too: `nl` finds `nl-BE`.
- **SPieGeL's own texts** exist in Dutch and English. A page has them in the first of its languages that is one of these, and otherwise in English.
- **All values stay on the page**, in every language. The order only puts those of the first language first.

## Where the name of a property comes from

A property such as `ex:exploiteert` has the first of these that exists:

1. a label in the description itself;
2. a label in the data source of the domain. SPieGeL asks for it once per data version;
3. a label in the files of the domain, and then in the shared files;
4. its prefixed name, with a prefix from the configuration, the JSON-LD context or the data source;
5. its full IRI.

The labels that count are `skos:prefLabel`, `rdfs:label` and `dct:title`, in that order. Classes get their names in the same way, but without the prefixed name.

**So the best place for a label is the data**, next to the vocabulary of the domain: every client can use it there. Label files are for vocabularies that are not in the store, such as Dublin Core.

## Label files

```yaml
spiegel:
  defaults:
    labels: file:/etc/spiegel/labels/            # for every domain; none by default
  tenants:
    example:
      labels: file:/etc/spiegel/labels/example/  # wins over the shared files
```

A folder holds one or more files in Turtle whose names end in `.ttl`:

```turtle
PREFIX dct: <http://purl.org/dc/terms/>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

dct:created rdfs:label "aangemaakt op"@nl , "created"@en .
dct:description rdfs:label "beschrijving"@nl , "description"@en .
```

- SPieGeL ignores everything else in such a file, so an extract of a vocabulary also works. Mind its licence.
- SPieGeL ships no labels. [`local/labels/terms.ttl`](https://github.com/milieuinfo/SPieGeL/blob/main/spiegel-bootstrap/local/labels/terms.ttl), for local development, is an example to copy.
- The files are read when SPieGeL starts. If one cannot be read, SPieGeL names it and does not start.
- **Labels from files are only on pages**, never in Turtle, JSON or another RDF format.
- After a change, browsers get new pages. The RDF formats keep their entity tags, so nobody has to download those again.

## Links in a test environment

Every link on a page leads to the URI of the resource. A test environment often holds the data of production, so there the first click would leave it. Say how the URIs in the data start, and links to them stay in the environment:

```yaml
spiegel:
  tenants:
    example:
      base: https://test.example.org         # where SPieGeL runs
      data-base: https://data.example.org    # how the URIs in the data start
      endpoints:
        thing: { kind: redirect, path: "/id/{concept}/{id}", location: "/doc/{concept}/{id}" }
        description:
          kind: document
          path: /doc/{concept}/{id}
          resource: "https://data.example.org/id/{concept}/{id}"
```

- A link to `https://data.example.org/id/product/5` then leads to `https://test.example.org/id/product/5`. The page still shows the URI of the data: at the top for the resource itself, and for a link when the pointer rests on it.
- **Write `data-base` exactly as in the data**, in small letters and without the default port. SPieGeL refuses another way to write it.
- **Only links on pages change.** Every format for data and the results of SPARQL queries have the URIs as they are.
- Links to other hosts do not change, and neither do those to another port or scheme.
- **A link stays in the environment even if nothing answers there**, and then gives `404`. For terms of a vocabulary, such as `https://data.example.org/ns/product#Product`, [configure an endpoint](https://github.com/milieuinfo/SPieGeL#vocabularies), with a `resource` that starts like the URIs in the data. SPieGeL then looks for the terms below `data-base`.
- In production, leave `data-base` out.
