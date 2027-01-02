# Implementation plan: Feature 011

**Status:** Approved on 2027-01-01
**Date:** 2027-01-01
**Specification:** [Authentication and access levels](spec.md)

The specification says *what* to build; this plan says in which order, what has been decided on the way, and which test proves what. It does not spell out code.

## Way of working

As in [feature 001](../001-dereference-resource-as-rdf/plan.md#way-of-working): a branch, `011-access-levels`, and one commit per step; failing tests first; each criterion proven end to end against the stub store, with its number in `@DisplayName`; `mvn verify` green without Docker.

**No commit on the way may leak.** Tokens therefore do nothing until step 4, which connects them together with everything that keeps answers apart.

## Design choices

Choices 1 to 4 rest on trials that were run on 2027-01-01. [What they showed](#what-was-tried) is below, and in the [specification](spec.md#what-was-tried).

### Who the caller is

1. **Of Spring Security, only the part that checks tokens is used,** `spring-security-oauth2-jose`, and not its filters. Everything that broke in the trial of the specification came from those filters. Without them, every present test passes unchanged (AC-5.5). SPieGeL has no login, no session and no closed endpoint for them to guard. It makes the jar 1.9 MB larger.
2. **The token is checked where the limits are counted,** in the interceptor that runs once the endpoint is known. An error then gets the same form, log entry and headers as any other. The order is: the route, the token, the limit, the controller. A URL that is no endpoint gives its `404` first.
3. **A token must have** a signature by a public key, the issuer, the audience, and a time at which it expires. The type in its header may be `JWT`, `at+jwt` or absent. By default, Spring accepts a token that never expires, and refuses `at+jwt`, the type that [RFC 9068](https://www.rfc-editor.org/rfc/rfc9068) gives to access tokens. Clocks may differ by a minute.
4. **The keys are read at start-up, and then in the background before they get old.** So nobody waits for a slow identity provider. They are read anew every five minutes, and for an unknown key at most twice per half minute. If the provider is down, the last keys go on working for a day. Without `keys`, their address comes from the metadata of the issuer.
5. **If a token cannot be checked, the answer is `503`.** That includes an unknown key while the keys may not be read again yet: it can be a new key of the provider. For every other fault it is `401`.
6. **A caller is their issuer and `sub`.** That is what the limits count, and what the log holds as a keyed hash in `user.hash`, made like the hash of a query. A token without `sub` counts by address. Names and e-mail addresses are not read.
7. **Other schemes than `Bearer` are ignored,** as today. In a domain without `access`, the header is not even read (AC-4.1).

**Another way to authenticate must stay possible,** because not everybody who uses SPieGeL has an identity provider, or this kind of one. Only the web adapter knows how a caller proves who they are, behind one small interface: a request goes in, and a `UserContext` comes out. The check of tokens is its first implementation. The core only sees roles, and the adapter for the store only a level. A test guards that nothing outside that implementation uses the classes for tokens. There is no second implementation yet, nor a setting to choose one: that setting can be added to `identity-providers` later, without changing existing configurations.

### What they may see

8. **The core determines the level,** from the roles of the caller and the rules of the endpoint. These come through a new port, as the version does: which role gives which level, and which levels the data source has. The result is the highest level of the data source that is not above that of the caller (AC-1.5).
9. **The outbound ports get the level instead of the `UserContext`.** An adapter then cannot decide for itself, and learns no names. It gets a level that its data source has. For any other it fails, and does not fall back on a lower or higher one.
10. **Every caller uses the cache,** because the level is in the key. Requests that wait for the same description share it only within one level. This holds for labels too.
11. **A data source has one pool for all its levels,** because they usually run on the same store. The queries for the data version and the order of lists use the public level. The second checks every address that the levels have.

### What goes out

12. **The level of a request is determined once, and every answer uses it:** for `private`, for `X-Robots-Tag: noindex` ([ADR 0019](../../adr/0019-findability.md)) and for the entity tag. This includes errors, redirects, and the answers of a SPARQL endpoint.
13. **`Vary: Authorization` is set before anything else happens,** next to the headers for scripts of other sites. So it is there for errors too, and for contexts and style sheets.
14. **`WWW-Authenticate` becomes readable for scripts,** in domains with `access`.

### Configuration

15. **`levels` and `roles` are read as text and checked by SPieGeL,** so that all mistakes are named at once. `public` may not be in `levels`, because it is what stands outside. A role for a level that no data source of the domain has gives a warning.
16. **The address and the name of the account of each level are part of the configuration version, and only if there are levels.** Entity tags of other domains stay the same. Roles are not part of it: they change who gets a description, and not what it says.
17. **The check at start-up sends `ASK {}` with a made-up account** to every data source that has an account. `401` or `403` is right. An answer with success stops the start if two levels have the same address, and otherwise gives a warning. If nothing can be learned, there is a warning too.

### Local development

18. **The example with two levels has a Compose file and a Spring profile of its own,** `access`. It starts Keycloak with two made-up users, and Fuseki with an account per level. The image of Keycloak is 750 MB and takes 1 GB of memory, so the present example stays as light as it is.

### Settings

```yaml
spiegel:
  identity-providers:
    login:
      issuer: https://login.example.org
      audience: example
      keys: http://login.internal.example/keys   # optional; otherwise from the metadata of the issuer
      role-claims: [resource_access.example.roles]   # the default is [roles]
  data-sources:
    store:
      kind: sparql
      url: https://store.example.org/sparql-auth
      credential-key: example-public
      levels:
        internal: { credential-key: example-internal }   # url: optional, the default is that of the data source
  tenants:
    example:
      access:
        identity-provider: login
        roles: { example-reader: internal }
```

## What was tried

This was tried before the plan was written, with Spring Security 7.1.4.

**The check of a token, as choices 3 and 4 describe it:**

| Token | Answer |
|---|---|
| Signed with RS256, PS256 or ES256 | accepted |
| Type `at+jwt`, or none | accepted |
| Expired 30 seconds ago | accepted |
| Expired 90 seconds ago, or without an expiry | refused |
| Without a signature, or signed with the public key as if it were a shared secret | refused |
| With a wrong signature, another issuer, another audience or none | refused |
| Ten tokens with made-up keys | refused; the keys were read once more, and not ten times |
| Signed with a new key of the provider | accepted at once |

One check takes 0.03 ms, once the keys are there.

**Twenty callers at the same time, while the provider takes too long to answer:**

| How the keys are refreshed | Requests that took over 100 ms | The longest |
|---|---|---|
| When they are too old | 40 | 2,011 ms |
| **In the background, before that: what this plan chooses** | **none** | **4 ms** |

## Steps

### 1. Read each level with its own account

- Choices 8 to 11, 15 and 16: the port and the level in the core, the level in the outbound ports and the cache key, and `levels` in the data source.
- Nobody has another level than public yet, except in tests of the core and the SPARQL adapter.
- Tests: two callers of different levels at the same time and after each other, for descriptions, pages of lists, labels and queries. A test with random sequences and fixed seeds goes through many sequences of callers and levels, and checks that nobody gets what was fetched for another level. Entity tags and configuration versions of present configurations stay the same.

### 2. Check that a store uses the accounts

- Choice 17.
- Tests: a store that refuses, one that ignores accounts, one that is down, and levels with addresses of their own.
- Criteria: AC-3.6.

### 3. Check tokens

- Choices 1 and 3 to 7, as a component that is not connected yet, the interface in front of it, and `identity-providers`.
- Tests: every row of the table above, with an identity provider in the test itself; claims within claims, lists and texts with spaces; the provider down, slow, and back. An architecture test for the interface.
- Criteria: in part AC-2.1, AC-2.2, AC-5.1 to 5.4.

### 4. Let callers in, and keep their answers apart

- Choices 2 and 12 to 14, and `access` in the domain. This is one step, because a token without these headers would leak.
- Tests over HTTP, for two domains in one SPieGeL. One test goes through every kind of answer (descriptions, lists, vocabularies, pages in HTML, redirects, query results, `304` and all errors) at every level, and looks at `Cache-Control`, `Vary`, `X-Robots-Tag` and the entity tag. Another compares a domain without `access` with what it gave before.
- Criteria: Stories 1 to 3, AC-4.1 to 4.4, 4.6 and Story 5, except AC-3.6.

### 5. Document it, with a local example

- Choice 18, with a resource that says more at the internal level.
- A page of its own, *Access levels*: the settings, what the store and the identity provider need, secrets from files, outgoing traffic, and how to find out what a level can read. The README gets a short part and a link. The API contract of this feature.
- The requirements and the architecture pages.
- Criteria: AC-4.5 and 4.7.

### 6. Try it for real, and close

- By hand, on Virtuoso and Fuseki with an account per level, and with tokens from Keycloak.
- Measure with the executable jar, and compare with NFR-PERF-01.
- Tick the criteria, and run a code review and a security review in a fresh session.
- **With the chosen domain and application,** in a test environment. What is learned there about the real tokens can still change the configuration.
- Criteria: AC-4.2.

**Tried on 2027-01-02,** with tokens from Keycloak 26.4, and the same data and accounts in both stores:

| What | What it showed |
|---|---|
| Fuseki 6.2 and Virtuoso 7.2, with an account per level | each level got its own data, in descriptions, pages and query results. With `/sparql` of Virtuoso, which ignores accounts, SPieGeL did not start, and said why |
| A container without root, with a read-only file system, 512 MB of memory and a file per secret | SPieGeL started in 1.3 seconds, and each level had its account |
| The keys at another address than the issuer | read there, and the issuer in the token was still required |
| Keycloak stopped | anonymous callers noticed nothing |
| Chromium and Firefox | a script of another site could send a token. Who logged in or out at a gateway saw the page of their new level |

**The speed,** with the executable jar and Virtuoso on one laptop, four clients at the same time and 2,000 invented resources. NFR-PERF-01 asks for a p95 of 50 ms from the cache, and of 500 ms without it:

| | Without a token | With a token |
|---|---|---|
| Turtle, from the cache | median 0.2 to 0.3 ms, p95 0.5 ms | median 0.3 ms, p95 0.5 ms |
| Turtle, not in the cache | median 4.0 ms, p95 5.3 ms | median 4.7 ms, p95 6.4 ms |
| HTML, from the cache | median 0.4 to 0.5 ms, p95 1.0 ms | median 0.5 to 0.6 ms, p95 1.0 ms |
| HTML, not in the cache | median 4.5 ms, p95 6.0 ms | median 5.5 ms, p95 10.5 ms |

**Still to do:** the trial with the chosen domain and application.

### 7. After the code review

On 2027-01-02. Each finding was reproduced with a failing test first.

| Finding | Solution |
|---|---|
| An identity provider that sends its answer very slowly could hold up the start, and the renewal of keys after it. Only each wait for data had a time-out | four seconds for a whole reading |
| An answer without keys replaced the keys that worked, without a word in the log | an answer without a key that can check a signature counts as a failure. The known keys stay, with a warning |
| After another account was configured for a level, clients got `304` for what the old one could read | the name of the account is part of the configuration version, for data sources with levels (choice 16) |
| A level with an address of its own, and no account, sent the public account there | no account is sent to another address, unless it is configured for that level |
| Anybody could fill the log with errors, by sending tokens with made-up keys | such a request is no error in the log. The identity provider itself has one warning when it cannot be reached. The `503` stays (choice 5) |
| A role with a space in its name, in a claim that is a text, became two roles, of which one could give a level | only `scope` and `scp` are split. This changes [FR-1](spec.md#fr-1-who-the-caller-is) |

The security review after that, on 2027-01-02, found nothing that had to be solved. It read the code and the local example, and ran nothing.

## Which test proves what

| Criteria | Test |
|---|---|
| AC-1.1 to 1.9, AC-2.1 to 2.5, AC-3.1 to 3.5, AC-3.7, AC-3.8 | a new test over HTTP, with the stub store and an identity provider in the test |
| AC-3.1, in more detail | the tests of the core |
| AC-3.6 | the tests of the check at start-up |
| AC-4.1, AC-5.5 | a comparison with what was there before, and all present tests unchanged |
| AC-4.3, AC-4.4, AC-4.6 | the tests of the configuration, and over HTTP |
| AC-5.1 to 5.4 | the tests of the token check, and over HTTP |
| AC-1.9 and AC-2.3, once more | a test in real browsers |
| AC-4.2, AC-4.5, AC-4.7 | by hand, with containers |

## Risks

- **With the default settings of Keycloak, a caller without a role gets a token without the audience,** and so a `401`. That is right for an application, but behind a gateway that logs people in, staff without a role could not even see public data. The identity provider has to add the audience to every token. The documentation says so, and it has to be settled with whoever manages the provider before step 6.
- **The issuer in a token can be the address at which it was requested,** if the provider has no fixed one. An example token shows it. SPieGeL accepts one issuer per provider.
- **SPieGeL cannot see whether an account may read too much.** If the store gives the public account an internal graph, everybody gets it. The documentation gives a query that lists what an account sees, to run for each level.
- **The data version is the same for all levels, and is read with the public account.** If only internal data changes, the loading chain has to change the version too. Otherwise callers of that level keep the old description.
- **A role that is taken away counts until the token expires,** which is five minutes with Keycloak's default.
- **A browser can show a page again with its back button, without asking.** After logging out, somebody at the same computer can go back to a page that is not public. Only `no-store` prevents that, at the cost of every revalidation. It is for the feature about logging in to decide.
