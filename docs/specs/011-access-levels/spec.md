# Feature 011: Authentication and access levels

**Status:** Approved on 2027-01-01, with the proposed answers to the eight [questions](#questions-and-answers). See the [plan](plan.md). Built on 2027-01-02. The trial with the chosen domain is [still to come](plan.md#6-try-it-for-real-and-close)
**Created:** 2027-01-01
**Branch:** `011-access-levels`

---

## Problem Statement

Some domains have data that not everybody may see. SPieGeL cannot serve it: every caller is anonymous, and every data source is read with one account. So that data stays where it is, or needs another application.

Access is restricted per triple, and not per resource. That a person works for a company can be public, while the name of that person is not. One URI therefore has a different description for different callers, and a mistake in the cache is enough to show one caller the data of another.

## Goals

- A caller who proves who they are gets the data that their roles allow, at the same URLs and in the same formats as everybody else.
- The store decides what each level may read. A fault in SPieGeL cannot make the store return more (NFR-SEC-02).
- No response reaches a caller for whom it was not made, through no cache, inside SPieGeL or outside.
- Nothing changes for anonymous callers, and nothing at all for a domain that does not use this.

## Non-Goals

- **Logging in on a page of SPieGeL.** That is a feature of its own, with the header of Flux, and builds on this one. See [question 2](#questions-and-answers).
- **Issuing tokens, or managing users and roles.** That is for the identity provider.
- **Deciding what is sensitive.** The data owner and the store do that (NFR-PRIV-01).
- **Filtering results or rewriting queries** ([ADR 0011](../../adr/0011-query-policy.md)).
- **Endpoints that are closed to some callers.** Every endpoint answers everybody, with what they may see.

**Terms:**

- an *access level* is one of `public`, `internal`, `confidential`, `secret` and `top-secret`, in that order. Who has a level also sees what the lower ones see;
- the *level of a caller* is the highest that their roles give. A caller without a token has `public`;
- a *token* is the proof that a caller sends with each request, in the header `Authorization: Bearer …`. People and systems get it from the identity provider.

## An example

```yaml
spiegel:
  identity-providers:                     # new
    login:
      issuer: https://login.example.org   # as it is in the token
      keys: http://login.internal.example/keys   # optional: where to read the keys, if not at the issuer
      audience: example                   # only tokens that are meant for this application
      role-claims: [resource_access.example.roles]   # where the roles are in a token
  data-sources:
    store:
      kind: sparql
      url: https://store.example.org/sparql-auth
      credential-key: example-public      # the public level, as before
      levels:                             # new: what differs for the others
        internal: { credential-key: example-internal }
        secret: { credential-key: example-secret }
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      access:                             # new
        identity-provider: login
        roles:
          example-reader: internal
          example-inspector: secret
```

```mermaid
flowchart LR
    A["no token"] --> P["public"]
    B["token with<br/>example-reader"] --> I["internal"]
    C["token with<br/>example-inspector"] --> S["secret"]
    P --> SP[("account for<br/>public")]
    I --> SI[("account for<br/>internal")]
    S --> SS[("account for<br/>secret")]
```

```http
GET /doc/installation/1 HTTP/1.1
Host: data.example.org
Accept: text/turtle
Authorization: Bearer eyJhbGciOi…
```

```http
HTTP/1.1 200 OK
Content-Type: text/turtle
Cache-Control: private, max-age=300, must-revalidate
Vary: Accept, Authorization
```

## What was tried

On 2027-01-01, with one resource about which three graphs each say something else, and with an account per level. The stores were Virtuoso 7.2 and Fuseki 6.2.

| Question | What it showed |
|---|---|
| Does a store give each account its own data? | **Yes, both.** Each account saw exactly the graphs of its level, also with `GRAPH ?g`. This is what the whole feature rests on |
| Does that work with how SPieGeL sends an account today? | On Fuseki, yes. On Virtuoso, it depends on the address and on how that is set up. At `/sparql` **Virtuoso ignores the account**: every caller gets what is public there, or nothing, with `200` and also with a wrong password. At `/sparql-auth` it asks for HTTP Digest when it is newly installed, which SPieGeL does not have. Once that address is set to HTTP Basic, as the predecessor does, everything works, and a wrong password gives `401` |

Spring Security was added to a copy of SPieGeL, with an identity provider of our own:

| Question | What it showed |
|---|---|
| Does everything that works today still work? | **Not with its defaults.** A published URI with `%2F`, `%25`, `%5C` or `%0A` in it gave `400` instead of `200`. A SPARQL query with `POST` gave `400`, and a session cookie. All of this can be switched off, and has to be |
| Which tokens does it refuse? | Expired ones, and those with a wrong signature or from another issuer, with `401`. **A token that was meant for another application was accepted**, until the audience is configured. One that expired less than a minute ago is accepted, for clocks that differ |
| What if the identity provider does not answer? | SPieGeL starts, and serves anonymous callers. Once it has the keys, tokens work too. Without them, a caller with a token got `500` |

Keycloak 26, an identity provider that is often used, gave these tokens with its default settings:

| Question | What it showed |
|---|---|
| Where are the roles? | In a claim within a claim, `resource_access.<application>.roles` |
| Is the audience in every token? | **No. Only if the caller has a role in the application, and got the token through another one.** All others lack it. AC-2.2 refuses those, so the provider has to be set to add the audience always |
| Is the issuer always the same? | Only if the provider has a fixed public address. Otherwise it is the address at which the token was requested |

SPieGeL, as it is today, ran in a container with the restrictions that are usual on Kubernetes: no root, a read-only file system except for `/tmp`, and 512 MB of memory. The password of a data source came from a mounted file:

| Question | What it showed |
|---|---|
| Does SPieGeL work like that, without new code? | **Yes** |
| Does a password arrive unchanged? | **With one file per secret, yes** (`spring.config.import=configtree:`). In a `.properties` file, a backslash and `é` were changed without a warning, and the store would have refused the account |

## User Stories

### Story 1: See what my role allows

**As a** member of staff with access to internal data, **I want** the same URI to show me more than it shows the public, **so that** I need no second application.

**Acceptance Criteria:**

- [x] **AC-1.1** Given a resource with public and internal triples When a caller with a role for `internal` asks for it Then the description has both, in every format
- [x] **AC-1.2** Given the same resource When a caller without a token asks for it Then the description has the public triples only
- [x] **AC-1.3** Given a caller whose roles give several levels When they ask for a resource Then the highest applies
- [x] **AC-1.4** Given a valid token, for the right audience, but without a role that the domain knows When the caller asks for a resource Then they get what the public gets
- [x] **AC-1.5** Given a data source without settings for the level of a caller When that caller asks for a resource Then the nearest lower level of that data source applies, and never a higher one
- [x] **AC-1.6** Given a [list in pages](../004-paged-lists/spec.md) or a [vocabulary](../010-vocabularies/spec.md) When callers of different levels ask for it Then each gets the members, labels and terms of their level, and links to the pages that they have
- [x] **AC-1.7** Given a [SPARQL endpoint](../008-sparql-endpoint/spec.md) When callers of different levels send the same query Then it runs with the account of each one's level
- [x] **AC-1.8** Given the roles of one domain When a caller with such a role uses another domain of the same SPieGeL Then only the roles of that other domain count there
- [x] **AC-1.9** Given a person who logs in or out at a gateway that adds the token When they open a page in HTML that they saw just before Then they see it at their new level, and not the page that the browser had kept

### Story 2: Read data from an application

**As a** developer of another application, **I want** to send a token with my requests, **so that** my application can use data that is not public.

**Acceptance Criteria:**

- [x] **AC-2.1** Given a token that the identity provider gave to a system instead of a person When the application sends it Then it works in the same way
- [x] **AC-2.2** Given a token that has expired, is damaged, has a wrong signature, or comes from another issuer or for another audience When a client sends it Then the answer is `401` as `application/problem+json`, with `WWW-Authenticate: Bearer error="invalid_token"`, **also for data that is public**
- [x] **AC-2.3** Given a script on another site When it sends a token Then the browser allows the request, and the script can read the answer
- [x] **AC-2.4** Given a token in the query string or in a form When a client sends it Then it is not used, and the caller is anonymous
- [x] **AC-2.5** Given two clients behind the same address with their own token When one reaches its limit Then the other does not

### Story 3: Trust that data does not leak

**As a** data owner, **I want** to be sure that data of a level only reaches callers of that level, **so that** I can publish it through SPieGeL.

**Acceptance Criteria:**

- [x] **AC-3.1** Given a description that is stored for one level When a caller of another level asks for the same URL Then they never get the stored one, whichever of the two comes first, and also when both ask at the same time
- [x] **AC-3.2** Given an entity tag from one level When a client sends it with a request of another level Then the answer is not `304`
- [x] **AC-3.3** Given an answer above the public level, also a `404` or an error When it is sent Then it has `Cache-Control: private` or stricter
- [x] **AC-3.4** Given any answer of a domain with `access` When it is sent Then `Vary` names `Authorization`
- [x] **AC-3.5** Given a resource of which a caller may see nothing When they ask for it Then the answer is the same `404` as for one that does not exist, in its headers too. There is no `403`, and no hint that a token would help
- [x] **AC-3.6** Given a store that answers with an account that does not exist When SPieGeL starts with that store for more than one level Then it does not start, and says that the store ignores accounts
- [x] **AC-3.7** Given the log and the metrics When callers with a token use SPieGeL Then these hold no token, name or other identifier of a caller. The log has the level, and a keyed hash of who it was (NFR-PRIV-02)
- [x] **AC-3.8** Given a page in HTML When a caller above the public level asks for it Then it shows what the description of their level holds. Every answer above the public level asks search engines to leave it out (FR-HTML-16)

### Story 4: Configure it per domain

**As a** member of the Linked Data team, **I want** to say which role gives which level, **so that** I can open a domain without new code.

**Acceptance Criteria:**

- [x] **AC-4.1** Given a domain without `access` When a client sends any `Authorization` header, valid or not Then the answer is the same as today, in its headers too
- [x] **AC-4.2** Given a data source on Virtuoso or Fuseki, with an account per level and HTTP Basic When SPieGeL reads from it Then each level gets its own data
- [x] **AC-4.3** Given a level without permissions of its own in the store, but with a store of its own When it has another `url` Then SPieGeL reads that level from there
- [x] **AC-4.4** Given a wrong configuration, such as an unknown level or identity provider, no audience, two levels with the same address and account, or a key without an account When SPieGeL starts Then it does not start, and names every mistake
- [x] **AC-4.5** Given SPieGeL in a container without root, with a read-only file system and with a file per secret When it starts Then each level has its account, and the configuration itself holds no secret
- [x] **AC-4.6** Given an identity provider whose keys have another address inside the network than its issuer When `keys` is set Then SPieGeL reads them there, and still requires the issuer in the token
- [x] **AC-4.7** Given somebody who starts SPieGeL for local development When they follow the README Then they can get a token and see a resource at two levels

### Story 5: Keep the service up

**As an** operator, **I want** trouble with the identity provider to stay there, **so that** public data remains available.

**Acceptance Criteria:**

- [x] **AC-5.1** Given an identity provider that does not answer When SPieGeL starts Then it starts with a warning, and anonymous callers notice nothing
- [x] **AC-5.2** Given the same, and keys that SPieGeL has not read yet When a caller sends a token Then the answer is `503` with `Retry-After`, and not the public data
- [x] **AC-5.3** Given keys that SPieGeL has read When the identity provider stops answering Then tokens signed with those keys go on working
- [x] **AC-5.4** Given an identity provider that signs with a new key When a caller sends a token with it Then it works without a restart. Tokens with made-up keys do not make SPieGeL ask for the keys each time
- [x] **AC-5.5** Given URLs that work today, such as those with `%2F` or `%25`, and queries with `POST` When this feature is there Then they give the same answer as before, without a cookie

## Functional Requirements

### FR-1: Who the caller is

**Must:**

- check, for every request with a token and without asking the identity provider: the signature, the issuer, the audience, and the time for which it is valid;
- accept only signatures with a public key. A token without a signature, or with one that is made with a shared secret, is refused;
- read the roles from the claims in `role-claims`. A claim is a list, or a text that is one role. Only `scope` and `scp` are one text with spaces between the roles. A dot leads to a claim within a claim;
- keep nothing about the caller between two requests (NFR-OPS-01).

**Must not:**

- fetch any address that comes from a token (NFR-SEC-06);
- believe a header that says who the caller is or which roles they have, also when a gateway in front of SPieGeL has added it. Only a token that SPieGeL has checked counts.

### FR-2: What the caller may see

**Must:**

- determine the level before the cache is consulted (NFR-SEC-03);
- run every query for a caller, also those for labels and lists, with the settings of their level in that data source;
- store descriptions per level of the data source. Who gets the public level because there is no other shares what is stored for the public.

### FR-3: What goes out

| Answer | `Cache-Control` | `Vary` |
|---|---|---|
| A domain without `access` | as today | as today |
| At the public level, with or without a token | as today, `public` | with `Authorization` |
| Above the public level | as today, but `private` | with `Authorization` |
| A page in HTML, at any level | as the two rows above, but with `max-age=0`: a browser asks each time whether it has changed | with `Authorization` |
| `401`, and `503` of AC-5.2 | `no-store` | with `Authorization` |

A browser does not see the token that a gateway adds, so `Vary` does not help there. The entity tag does, because it differs per level.

**Must:**

- have the level in the entity tag, for the levels above public. The tags of public descriptions stay as they are;
- allow the header `Authorization` in the answer to a preflight request by name. Browsers do not count it under `*`.

### FR-4: Limits

**Must:**

- count a caller with a valid token by their identity, and every other one by address, as today;
- count a request with a token that is refused for the address that it came from.

## Non-Functional Requirements

- **Performance:** the targets of NFR-PERF-01 hold with a token. Checking one is part of them.
- **Security:** read-only accounts for every level. An account per level is the boundary, and SPieGeL adds no second check on what the store returns (NFR-SEC-01, NFR-SEC-02).
- **Secrets:** passwords come from the secret store, as they do today. SPieGeL needs no secret for the identity provider, because the keys to check a token are public. The documentation recommends a file per secret. A new password takes effect when SPieGeL restarts.
- **Network:** SPieGeL has to reach the address of the keys, besides its data sources. The documentation says so, for platforms that close outgoing traffic.

## Error Scenarios

| Scenario | Expected Behavior |
|---|---|
| No token | The public level |
| A token that is not valid | `401`, problem type `invalid-token` |
| A valid token without a known role | The public level |
| Nothing visible at this level | `404`, `not-found` |
| The identity provider has to be asked for its keys, and does not answer | `503` with `Retry-After`, problem type `identity-provider-unavailable` |
| The store refuses the account of a level | `502`, `source-error`. The public level is not tried instead |
| The store ignores accounts | SPieGeL does not start, and says why |
| The store does not answer at start-up | SPieGeL starts with a warning, as it does for the order of lists |
| A wrong configuration | SPieGeL does not start, and names every mistake |

## Questions and answers

Answered on 2027-01-01, all as proposed. While the plan was written, one thing was added: what the trial with Keycloak showed about the audience, [above](#what-was-tried).

1. **Is there a domain that needs this now?** [Open question 2](../../analysis/06-open-questions.md#product-and-scope) says that the levels above public may not be used any more, and that this should be known before they are built. The configuration of the predecessor suggests that they are: most domains have graphs above the public level, and not all of its callers are public. **One domain and one application that reads it have been chosen,** and the feature is tried with them. The logs of the predecessor can tell how much the levels are used elsewhere.
2. **How do people log in?** In the predecessor they can, on its own pages, and it remembers them in a session. In SPieGeL, the button will be in the header of Flux, `<vl-header-next>` ([Design system](../../analysis/03-requirements/design-system.md)). That header only shows who is logged in. It expects addresses on the same host to log in, to log out and to ask who is logged in, and something behind them that talks to the identity provider and keeps the session. **This feature accepts tokens only, and logging in becomes the next feature on access,** when work on HTML resumes. Whatever keeps the session then adds the token to each request, so nothing of this feature has to change for it. That can be a gateway in front of SPieGeL, which keeps SPieGeL itself without sessions (NFR-OPS-01), or a part of SPieGeL. The first looks better, and a platform such as Kubernetes may already offer one. It is for that feature to decide. Such a gateway has to let callers without a login through, because most data is public, and has to pass the token on in `Authorization`. **Until then, staff who log in on the pages of the predecessor cannot do so in SPieGeL.**
3. **Which tokens?** **Signed tokens (JWT), which SPieGeL checks by itself,** with a fixed text for each role. The predecessor accepts the same tokens, so its callers and their roles need not change: only the configuration says which role gives which level. What has to be looked up in an example token is the audience. The price of not asking the identity provider each time: a token that is withdrawn works until it expires.
4. **What does an invalid token give for public data?** **`401`.** Giving the public data instead looks friendlier, but then an application whose token has expired shows too little, and nobody notices. The predecessor does that, so its callers will see a `401` where they now get less data.
5. **Where is the level determined?** This is [open question 44](../../analysis/06-open-questions.md#architecture-and-operations). **In the core,** from the roles of the caller and what the configuration says about them. The cache is there too, and needs the level in its key. The adapter for the store only gets the level, and picks the account. The alternative, in that adapter, keeps the core simpler, but then the core has to ask it for the level before it can look in the cache.
6. **How does a data source say what a level reads?** **With `levels` in the data source, where each can have its own account, its own address, or both.** One store with permissions per graph needs only accounts, and a store without them needs an address per level (ADR 0011, decision 7). What is not under `levels` is the public level, so existing configurations stay valid. The alternative is a data source per level, and a list of them in each domain. That says the same with more lines.
7. **How do we know that a store uses the account?** ADR 0011 lets the configuration declare it. **SPieGeL tries it at start-up, with an account that does not exist.** A declaration can be wrong, and with Virtuoso that is easily done, as the trial showed. Who then has a level above public silently gets too little. For a data source with one account, as today, the same check only gives a warning.
8. **Are five levels right?** **Yes, with these fixed names,** because the predecessor has them and the accounts in the stores follow them. A domain uses the ones it needs. Names of its own would be more flexible, but the order between them would then have to be configured as well.

## Changes to earlier decisions

Recorded there on 2027-01-01. What is built follows in the requirements when the feature is finished:

- **Open questions 2 and 44,** by questions 1 and 5.
- **[ADR 0011](../../adr/0011-query-policy.md), decisions 6 and 7:** the check at start-up takes the place of the declaration, and FR-DS-01 changes with it.
- **[ADR 0020](../../adr/0020-cache-key-and-entity-tag.md), decision 4:** the entity tag also covers the level. As it stands, a client that gets a higher level could be told `304`, and keep the public description.
- **[ADR 0016](../../adr/0016-problem-details-for-errors.md):** two problem types.
- **[ADR 0028](../../adr/0028-tenant-configuration-in-yaml.md) and [ADR 0009](../../adr/0009-ontop-for-relational-sources.md), decision 4:** the settings above, and levels within one data source instead of a data source per level.
- **NFR-OPEN-01:** a token that a script sends is not what browsers call credentials, so `Access-Control-Allow-Origin: *` also holds for these answers. A site can only send a token that it already has.

## Out of Scope (Future Considerations)

- Login, logout and changing organisation on the pages, with the header of Flux (FR-AC-01 for people in a browser). That header runs a script from another organisation, which can read the page. [Feature 006](../006-house-style/spec.md) accepts that for public data. For pages above the public level, it has to be decided again.
- Tokens that only the identity provider can read.
- Other ways to authenticate than a signed token, such as API keys or client certificates. The [plan](plan.md#who-the-caller-is) keeps a place for them.
- Several identity providers for one domain.
- A lowest level for an endpoint, such as a SPARQL endpoint for staff only.
- HTTP Digest for a data source. Virtuoso can be set to HTTP Basic, over an encrypted connection.
- A level that depends on the resource, such as the data of one's own organisation.
