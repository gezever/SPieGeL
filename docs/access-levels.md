# Access levels

A domain can have data that not everybody may see. Callers with a token then get more than others, at the same URLs and in the same formats. This page is for whoever sets that up.

What clients send and get is in the [API contract](specs/011-access-levels/contracts/api.md).

```mermaid
flowchart LR
    C["caller"] -- "token with roles" --> S["SPieGeL:<br/>role → level"]
    S -- "account of the level" --> D[("store: account<br/>→ graphs")]
    I["identity provider"] -. "token" .-> C
    I -. "public keys" .-> S
```

- **There are five levels:** `public`, `internal`, `confidential`, `secret` and `top-secret`, in that order. Use the ones that you need. A caller without a token has `public`.
- **The store decides what each level may read.** SPieGeL only chooses the account. It does not check what comes back, so an account that can read too much shows too much.

## Before you switch it on

- [ ] **Each level has an account of its own in the store,** which can only read. The account of a level also reads the graphs of the levels below it: SPieGeL asks with one account, and adds nothing from others.
- [ ] **You have looked at what each account can read,** with [the query below](#what-can-a-level-read).
- [ ] **The store looks at the account.** SPieGeL tries this when it starts. See [Virtuoso](#virtuoso) and [Fuseki](#fuseki).
- [ ] **The identity provider puts the audience in every token,** also in that of a caller without a role. See [Keycloak](#keycloak).
- [ ] **The passwords come from a secret store,** and are not in the configuration. See [Passwords](#passwords).
- [ ] **SPieGeL can reach the identity provider,** if outgoing traffic is closed. It only reads the public keys there.

## Switch it on

```yaml
spiegel:
  identity-providers:
    login:
      issuer: https://login.example.org          # exactly as in the token
      audience: example                          # only tokens that are meant for this application
      role-claims: [resource_access.example.roles]   # where the roles are; the default is [roles]
      keys: http://login.internal.example/keys   # optional: where to read the keys
  data-sources:
    store:
      kind: sparql
      url: https://store.example.org/sparql-auth
      credential-key: example-public             # the public level
      levels:                                    # the others
        internal: { credential-key: example-internal }
  tenants:
    example:
      base: https://data.example.org
      default-data-source: store
      access:
        identity-provider: login
        roles:
          example-reader: internal               # role: level
```

- **The highest level counts,** if a caller has several roles. Roles that are not listed do nothing.
- **A level that the data source does not have** gives the nearest lower one that it has.
- **Roles count per domain.** Another domain of the same SPieGeL has its own `access`, or none. Without it, nothing changes there, and tokens are not read.
- **A level can have a `url` of its own,** next to or instead of an account. A store that cannot restrict graphs per account, such as QLever, needs a store per level, each with an address of its own.
- **The public account only goes to the address of the data source.** A level with another `url` needs a `credential-key` of its own, if the store there asks for an account. Without one, SPieGeL sends none.
- **Role names with characters such as `:` or `/`** go between brackets and quotes: `"[urn:example:reader]": internal`. Spring would otherwise leave these characters out. SPieGeL does not start then, and says so.
- **`role-claims`** names the claims with the roles. A claim is a list, or a text that is one role. Only `scope` and `scp` are split at their spaces. A dot leads to a claim within a claim.
- **Without `keys`,** SPieGeL asks the issuer where its keys are. Set it if the issuer has another address inside your network.
- **The data version is the same for all levels,** and is read with the public account. Whoever loads only internal data has to change the version too, and in a graph that is public. Otherwise callers keep getting the old data.
- **The same holds if you change what an account may read in the store.** SPieGeL cannot see that, and clients keep what they have until the version changes. Another account for a level does count at once, after a restart.

SPieGeL checks all of this when it starts, and names every mistake.

## The store

### What can a level read?

Ask the store, with the account of each level. The public account must not show any graph that is not public. Put the address of your own store in place of `store.example.org`, or try it on the [local example](#try-it-on-your-own-machine):

```shell
curl -u example-internal https://store.example.org/sparql-auth -H 'Accept: text/csv' \
  --data-urlencode 'query=SELECT ?graph (COUNT(*) AS ?triples) { GRAPH ?graph { ?s ?p ?o } } GROUP BY ?graph'
```

`curl` asks for the password. Also look at what is in the default graph, if your store keeps that apart.

### Virtuoso

**Use `/sparql-auth`, and not `/sparql`.** At `/sparql`, Virtuoso ignores the account, without an error. SPieGeL does not start with such an address if levels depend on it.

A newly installed Virtuoso asks for HTTP Digest at `/sparql-auth`, which SPieGeL does not have. These commands set it to HTTP Basic, and make two accounts. They were tried on version 7.2:

```sql
DB.DBA.VHOST_REMOVE (lhost=>'*ini*', vhost=>'*ini*', lpath=>'/sparql-auth');
DB.DBA.VHOST_DEFINE (lhost=>'*ini*', vhost=>'*ini*', lpath=>'/sparql-auth', ppath=>'/!sparql/',
  is_dav=>1, vsp_user=>'dba', ses_vars=>0, opts=>vector ('noinherit', 'yes'),
  sec=>'basic', realm=>'SPARQL', auth_fn=>'DB.DBA.HP_AUTH_SPARQL_USER');

DB.DBA.USER_CREATE ('example-public', '…');
DB.DBA.USER_CREATE ('example-internal', '…');
GRANT SPARQL_SELECT TO "example-public";
GRANT SPARQL_SELECT TO "example-internal";

-- Nothing by default, and then each graph by name. 1 is for reading only
DB.DBA.RDF_DEFAULT_USER_PERMS_SET ('nobody', 0);
DB.DBA.RDF_DEFAULT_USER_PERMS_SET ('example-public', 0);
DB.DBA.RDF_DEFAULT_USER_PERMS_SET ('example-internal', 0);
DB.DBA.RDF_GRAPH_USER_PERMS_SET ('https://data.example.org/graph/public', 'example-public', 1);
DB.DBA.RDF_GRAPH_USER_PERMS_SET ('https://data.example.org/graph/public', 'example-internal', 1);
DB.DBA.RDF_GRAPH_USER_PERMS_SET ('https://data.example.org/graph/internal', 'example-internal', 1);
```

!!! warning "This also changes other access"
    `nobody` stands for everybody without an account. With `0`, the address `/sparql` shows nothing any more, unless you give `nobody` permission per graph.

HTTP Basic sends the password readable. Use `https`, or a network that nobody else can listen on.

### Fuseki

Fuseki gives an account its own graphs with an `access:AccessControlledDataset`. The [local example](#try-it-on-your-own-machine) has a complete configuration, in [`fuseki.ttl`](https://github.com/milieuinfo/SPieGeL/blob/main/spiegel-bootstrap/local/access/fuseki.ttl). In it, `tdb2:unionDefaultGraph` lets an account see its graphs as one, which the default queries of SPieGeL need.

## The identity provider

Every provider that signs its tokens (JWT) with a private key will do. SPieGeL checks a token by itself, and does not ask the provider about it:

- It reads the public keys when it starts, and then every five minutes. A new key works without a restart.
- **If the provider does not answer,** tokens go on working for a day, with the keys that SPieGeL has. An answer without any usable key counts as no answer. Callers without a token never notice. If SPieGeL has no keys at all, a token gives `503`.
- **A role that is taken away counts until the token expires.** Keep the life of tokens short, such as five minutes.
- A token without a time at which it expires is refused.

**The issuer has to be fixed.** Some providers otherwise use the address at which the token was requested. SPieGeL accepts one issuer per provider.

### Keycloak

**By default, a caller without a role gets a token without the audience,** and so a `401` instead of public data. Add a mapper of the type *Audience* to the client, or to a client scope that it uses, with your application as *Included Client Audience*. Also set a fixed `hostname`.

The roles of a client are in `resource_access.<client>.roles`, and those of a realm in `realm_access.roles`.

### Large tokens

SPieGeL accepts 8 kB of headers in a request. A token with hundreds of roles can be larger, and then gives a `400`. Let the provider leave out roles of other applications, or raise `server.max-http-request-header-size`. A proxy in front of SPieGeL has a limit too.

## Passwords

SPieGeL reads an account from `spiegel.credentials.<key>.username` and `.password`. Platforms such as Kubernetes can offer each secret as a file. Name each file after its property, and import the folder:

```text
/etc/secrets/spiegel.credentials.example-public.username
/etc/secrets/spiegel.credentials.example-public.password
/etc/secrets/spiegel.credentials.example-internal.username
/etc/secrets/spiegel.credentials.example-internal.password
```

```yaml
spring:
  config:
    import: "configtree:/etc/secrets/"   # the / at the end is needed
```

- **Do not use a `.properties` file for passwords.** It changes some characters without a warning, such as a backslash or `é`.
- A new password takes effect when SPieGeL restarts.
- SPieGeL needs no root, and can run with a read-only file system except for `/tmp`.
- SPieGeL needs no secret for the identity provider.

## What changes for everybody

- **A domain with `access` adds `Vary: Authorization`** to every answer. Answers above the public level are `private`, so proxies do not keep them, and search engines are asked to leave them out.
- **Pages in HTML are asked for again each time,** so that somebody who logs in or out does not see the old page. An unchanged page is not sent again.
- **A caller with a token has limits of their own,** wherever they call from. A refused token counts for the address that it came from.
- **A token that is not valid gives `401`, also for public data.** An application with an expired token would otherwise get too little, and not notice.

**SPieGeL has no login page.** Something else has to get the token and send it along: an application, or a gateway in front of SPieGeL. Such a gateway has to let callers without a token through, and pass the token on in `Authorization`. SPieGeL believes no other header about who the caller is.

!!! warning "The back button"
    A browser can show a page again without asking SPieGeL. After logging out on a shared computer, somebody can go back to a page that is not public. Close the browser there.

## The log

The entry of a request has these fields, next to its status and duration:

| Field | Contents |
|---|---|
| `spiegel.access_level` | the level of the caller, in a domain with `access` |
| `user.hash` | a keyed hash of who the caller is, for a caller with a valid token |
| `spiegel.refused_because` | why a token was refused, or could not be checked; never the token itself |

A request with a token that is refused is not an error in the log, also if its status is `503`, because anybody can send one. If the identity provider cannot be reached, there is one warning, and a message when it is back. Use these for an alert.

The log has no names and no tokens. The key of the hash is [`spiegel.query-log-secret`](sparql-endpoint.md#the-log), the same as for queries. Without it, the hash of a caller differs per node, and after every restart.

## Try it on your own machine

The repository has an example with two levels: a Fuseki with two accounts, and a Keycloak with two users. All of it is made up. It takes some 1 GB of memory. With Docker running:

```shell
mvn -pl spiegel-bootstrap -am spring-boot:run -Dspring-boot.run.profiles=dev,access,local
```

Get a token for `reader`, who has a role. It works for five minutes:

```shell
TOKEN=$(curl -s http://localhost:8180/realms/example/protocol/openid-connect/token \
  -d grant_type=password -d client_id=example -d username=reader -d password=local-reader \
  | python3 -c 'import json, sys; print(json.load(sys.stdin)["access_token"])')
```

Then ask for the same URLs with and without it:

```shell
curl http://localhost:8080/doc/installatie/1.ttl                                     # what everybody sees
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/doc/installatie/1.ttl   # with an inspection
curl -i http://localhost:8080/doc/inspectie/1.ttl                                    # 404: you cannot see that it exists
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/doc/inspectie/1.ttl     # the inspection itself
```

To see [what an account can read](#what-can-a-level-read), ask the store itself. This one shows two graphs, and `example-public:local-public` only one:

```shell
curl -u example-internal:local-internal http://localhost:3031/example/sparql -H 'Accept: text/csv' \
  --data-urlencode 'query=SELECT ?graph (COUNT(*) AS ?triples) { GRAPH ?graph { ?s ?p ?o } } GROUP BY ?graph'
```

The other user, `visitor` with password `local-visitor`, has no role, and sees what everybody sees. All other [examples](https://github.com/milieuinfo/SPieGeL#running-spiegel-locally) work here too.

## When something goes wrong

| What you see | Cause |
|---|---|
| `These data sources answer to an account that does not exist` | The store ignores accounts. For Virtuoso, use `/sparql-auth`. |
| The same as a warning | The data source has one account, which the store probably ignores. |
| `502` at one level only | The store refuses the account of that level. SPieGeL does not fall back on public data. |
| `401` for every token | Compare `iss` and `aud` in the token with `issuer` and `audience`. `spiegel.refused_because` in the log says which one is wrong. |
| `401` for callers without a role only | The identity provider leaves the audience out. See [Keycloak](#keycloak). |
| `503` for every token | SPieGeL cannot read the keys. Is outgoing traffic to the identity provider open? |
| Public data with a valid token | The role is not in `roles` of this domain, or `role-claims` is wrong. `spiegel.access_level` in the log is then `public`. |
| `400` with a token | The headers are [too large](#large-tokens). |
