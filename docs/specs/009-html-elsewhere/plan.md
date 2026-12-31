# Implementation plan: Feature 009

**Status:** Carried out
**Date:** 2026-12-31
**Specification:** [Send people to another application](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `009-html-elsewhere`, and one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker. What only a browser can show is tested in the browser profile of feature 005.

Everything happens in the web adapter and in the configuration. The core and the SPARQL adapter do not change.

## Design choices

Choices 2, 7 and 9 rest on trials that were run on 2026-12-31. [What they showed](#what-was-tried) is below, and in the [specification](spec.md#what-was-tried).

### Who is redirected

1. **The setting is `html`, on a document endpoint.** It is a template, as `location` is for a redirect endpoint. Nothing is added for a whole domain: that is a domain with one document endpoint.
2. **Negotiation gets one new rule, for these endpoints only:** HTML counts if the client names `text/html`, not if a range such as `*/*` or `text/*` covers it. The class that weighs `Accept` can already tell a name from a range, for the second name of SPARQL JSON. Quality and order stay as they are, so Comunica gets its data and a browser its page.
3. **The document controller redirects**, not a new kind of controller, because the same URL also gives the data. It does so after the checks on the request, and before the stored description, the entity tag and the data source are looked at. A wrong `_page` therefore still gives `400`. A tag in `If-None-Match` is ignored, as HTTP asks for an answer that is not a `200`.
4. **HTML as a second choice is redirected too.** A client can prefer RDF/XML and accept HTML. If RDF/XML cannot express the description, HTML is what remains, and the client is sent to the other application as well. One URL then never gives two different pages.
5. **Pages of lists use the same rule for `*/*`,** and give HTML as SPieGeL's own page. Errors do not change: a client that accepts everything still gets them as a page.

### The location

6. **One class fills in every location**, for the new setting and for redirect endpoints. The template for the URI of a resource stays apart, because a URI has to be exactly what was sent.
7. **How a value is encoded depends on where it stands.** In the path it stays as it was sent. After the `?` or the `#`, every character that is not a letter, a digit or one of `-._~` is encoded, except a `%` with two hexadecimal digits, which is encoded already. So `a+b` becomes `a%2Bb`, because many applications read a `+` as a space, and `a%26b` stays as it is. Nothing is decoded and encoded again.
8. **`{resource}` is the URI of the resource as one value**, everywhere, with its own `%` encoded too. Whoever decodes it once has the URI.
9. **A value with a segment `.` or `..` gives `404`.** The value is decoded once and split at `/` and `\`, because browsers read both as the end of a segment, and `%2e` as a dot. A redirect endpoint that leads to the domain itself keeps passing such values on, as it does today: there they lead to SPieGeL again.
10. **The query string is not passed on** by the new setting. Redirect endpoints still do, also to another host, because that is how `_format` reaches a document.

### Checks at the start

11. **A location is `{base}` or an `http(s)` address, followed by a path.** The host can have variables of the path, as in `https://{concept}.example.org/`, also for redirect endpoints, as today. Two rules keep a link from leading to a host of someone else:
    - At the start: a variable stands only in the host, not in the scheme, the port or a user name, and at least two fixed names follow it, as `example.org` does. So `https://{concept}.org/` and `https://{host}/` are refused, and so is `{resource}` in a host. Redirect endpoints accept these three today.
    - For each request: the value has only letters, digits and hyphens, and does not begin or end with a hyphen. Anything else, such as `evil.org%2F` or a value with a dot, gives `404`.
12. **A location on the domain itself is compared with the paths of all its endpoints,** with and without a format suffix. The check is as cautious as the one for overlapping endpoints: a segment with a variable can be anything. An address that is written out counts as the domain itself if its scheme, host and port are those of `base`. If the proxy sends a path such as `/app/…` elsewhere while an endpoint has the path `/{concept}/{id}`, that endpoint needs a pattern that leaves out `app`. A host with a variable counts as the domain itself if the variable, with its pattern, can give that host: on `data.example.org`, `https://{concept}.example.org/` does, unless the pattern leaves out `data`.
13. **A variable in the path that is called `resource`** is refused on an endpoint with the new setting, because it would be unclear what `{resource}` stands for. Elsewhere it stays allowed.
14. **The setting does not change the configuration version.** Switching it on leaves the cache and the entity tags of the descriptions as they are. Giving a part of a domain an endpoint of its own does change them, once, as any new endpoint does.

### Settings

```yaml
spiegel:
  tenants:
    example:
      endpoints:
        product:
          kind: document
          path: /doc/product/{id}
          resource: "{base}/id/product/{id}"
          html: https://products.example.org/product/{id}   # optional
          # or: html: https://viewer.example.org/?uri={resource}
          # or: html: "{base}/app/product/{id}"
```

## What turned out differently

- **A location needs a path, also for a redirect endpoint.** Before, `https://other.example?id={id}` was accepted. A request that ends in `.ttl` then got that suffix behind the host name, and so led to another host.
- **The check of the host does not look at capitals** (choice 12). On `data.example.org`, a pattern that leaves out `data` is enough, although a browser reads `DATA` as the same host.
- **The checks of choice 11 came with step 1,** because the class that fills in a location does them when it reads one.

## After the code review

A review in a fresh session found six points. The first five were reproduced with a test before they were solved.

- **The page of a list led to the other application,** through the link to its resource. It now links to the `.html` URL, so that a visitor can stay within SPieGeL (Story 3). The entity tag of these pages depends on the setting; those of all others do not (choice 14).
- **A location could be below `/context/` or `/assets/`,** where SPieGeL has its own files. That is now refused at the start.
- **`http://` on a domain with `https://` counted as another server,** although a proxy often sends one to the other. The check of choice 12 now takes them for the same server if both use the usual port.
- **A long value gave a `500` without a body.** Encoding can make a location three times as long as what was sent, and Tomcat has 8 kB for the headers of a response. A location above 7,000 characters now gives `400`.
- **A value with `..` could lead out of a domain whose public address has a path,** to another part of the same host. This was so before this feature. Such a value now gives `404` there.
- **A host such as `https://{concept}.github.io/` is accepted,** although anyone can register a name there. SPieGeL cannot tell which domains are shared, so the README warns against it.

## Measured performance

Measured on 2026-12-31 with the executable jar on Java 27, on a laptop (Apple M5 Pro) that was also used for other things. Each row is 1,000 requests over one connection, after 4,000 to warm up, with a small server in the place of the data source.

| Request | Median | 95th percentile | Required |
|---|---|---|---|
| Redirect of a redirect endpoint | 0.08 ms | 0.09 ms | |
| Redirect to another application | 0.09 ms | 0.10 ms | 20 ms |
| Description in Turtle, from the cache | 0.09 ms | 0.12 ms | |

## What was tried

With the finished feature, on the same jar: Comunica, RDFLib, Python's `urllib` and `fetch` in Node.js got their data from the `id` URI, and `curl` from the `doc` URL. None was sent to the other application.

The rest was tried before the plan was written.

On 2026-12-31, on Spring Boot 4.1.4 with Tomcat 11.0.30, with redirect endpoints that lead to another host.

| Sent as a value | Before this feature |
|---|---|
| `%2e%2e`, `..%2fadmin`, `a/%2e%2e/%2e%2e/admin` | in the location as sent |
| `1&view=none`, `a+b=c` | in the query of the location as sent |
| `a%0d%0aX:1` (an encoded line break) | in the location, still encoded; it adds no header |
| `%252e` | in the location as sent. A browser does not read it as a dot |
| `é`, not encoded | in the location, encoded by the client |
| `%zz`, `%4`, `%FF`, `%00`, and a quotation mark, a vertical bar or a `\` that is not encoded | `400` from Tomcat, before SPieGeL sees it |

## Steps

### 1. Fill in a location safely

- The class of choice 6, with choices 7 to 9, and redirect endpoints use it.
- Tests: a table of values in the host, in the path, in the query and in the fragment; random values with fixed seeds, for which Java's own URI class has to find the configured host, the number of segments and the number of parameters; the present tests of the redirects, unchanged.
- Criteria: AC-5.1, AC-5.2, AC-5.3 and AC-5.7 for redirect endpoints.

### 2. Configure where the HTML is

- The setting, and the checks of choices 11 to 14. Every message names the endpoint and what is wrong.
- Criteria: AC-4.5 to AC-4.8.

### 3. Send people on, and give programs their data

- The rule of choice 2, and the redirect of choices 3 to 5.
- Tests: the `Accept` headers that were seen in the trial, of Chromium, Firefox, Comunica, `fetch` and `urllib`, are test data. A data source that is switched off. Every response for data is compared with that of the same endpoint without the setting: status, headers and body.
- Criteria: Story 1, AC-2.1 to AC-2.5, Story 3, AC-4.1 to AC-4.4, and Story 5 for the new setting.

### 4. Check it in browsers

- A page of another application, on another port, in Chromium and Firefox: the visitor ends up there, with the fragment, and a script in it gets the data of the resource.
- Criteria: AC-2.6, and once more AC-1.1 and AC-1.2.

### 5. Document and close

- The README, with the setting and an example for a part of a domain; what the other application has to know: how to ask for the data, and that it can link to the `.html` URL. The API contract of this feature, with a warning for clients without `Accept`, and a reference in the one of feature 005.
- Measure the redirect, next to that of a redirect endpoint, and compare with 20 ms.
- Tick the criteria, and run a code review in a fresh session.

## Which test proves what

| Criteria | Test |
|---|---|
| AC-1.1 to 1.5, AC-2.1 to 2.5, AC-3.1 to 3.4, AC-4.1 to 4.4, AC-4.8, AC-5.1 to 5.7 | a new test over HTTP, with the stub store |
| AC-2.6 | HTTP for the headers, and the browser profile |
| AC-4.5 to 4.8 | the tests of the configuration |
| AC-5.1 to 5.3 and AC-5.7, for redirect endpoints | the tests of the redirects, and of the class of choice 6 |

## Risks

- **A program that names `text/html` first, but wants data,** is sent away. It can ask for a format. No such client was seen in the trial.
- **An address that does not follow from the path or the URI** cannot be configured. This has to be checked for the first real application before it counts on this feature.
- **A round trip through two domains,** each of which sends people to the other, is not found at the start. The browser stops it.
