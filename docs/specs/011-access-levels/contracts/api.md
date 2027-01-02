# API Contracts: Feature 011, Authentication and access levels

What changes for clients of a domain with [access levels](../../../access-levels.md). Everything else is as in the contracts of the other features. In a domain without `access`, nothing changes, and a header `Authorization` is ignored.

## Sending a token

**Spec requirement:** FR-1, Stories 1 and 2.

Send the token that the identity provider gave you with every request, in a header:

```shell
curl -H "Authorization: Bearer $TOKEN" https://data.example.org/doc/installation/1.ttl
```

- It works at every URL that describes, lists, redirects or queries. What you see depends on your roles. Without a role that the domain knows, that is what everybody sees.
- **Only this header counts.** A token in the query string or in a form is not used. Other schemes than `Bearer` are ignored.
- **Ask for a new token in time.** An expired one gives `401`, also for public data. The clocks may differ by a minute.
- Every endpoint answers everybody. There is no `403`.

A script on another site can send the header and read the answer. The address of SPieGeL stays `Access-Control-Allow-Origin: *`. Do not set `credentials: "include"`, which browsers do not allow with that:

```js
const response = await fetch("https://data.example.org/doc/installation/1.jsonld", {
  headers: { Authorization: `Bearer ${token}` },
});
```

## Answers

**Spec requirement:** FR-3, Story 3.

| Answer | `Cache-Control` | `Vary` has |
|---|---|---|
| At the public level, with or without a token | `public`, as in a domain without access levels | `Authorization` |
| Above the public level, also a `404` or an error | `private` instead of `public`, or stricter | `Authorization` |
| A page in HTML, at any level | as the two rows above, with `max-age=0` | `Authorization` |
| `401`, and `503` because a token cannot be checked | `no-store` | `Authorization` |

- **Above the public level,** every answer has `X-Robots-Tag: noindex`.
- **An entity tag belongs to one level.** After a change of level, `If-None-Match` gives a `200` with the new description, and not a `304`.
- **A resource that you may not see gives the same `404` as one that does not exist.** Nothing says that a token would help.
- A list in pages and a vocabulary have the members and terms of your level. Their number can therefore differ between callers.

## Errors

**Spec requirement:** Error Scenarios, AC-2.2 and AC-5.2.

| Status | Problem type | Condition |
|---|---|---|
| 401 | `https://w3id.org/spiegel/problem/invalid-token` | the token has expired, is damaged, has a wrong signature, or comes from another issuer or for another audience. Also if there is more than one `Authorization` header |
| 503 | `https://w3id.org/spiegel/problem/identity-provider-unavailable` | the token cannot be checked now. Try again after the number of seconds in `Retry-After` |

```http
HTTP/1.1 401 Unauthorized
Content-Type: application/problem+json
WWW-Authenticate: Bearer error="invalid_token"
Cache-Control: no-store
Vary: Authorization
```

A URL that no endpoint answers gives its `404` before the token is looked at.

## Limits

**Spec requirement:** FR-4, AC-2.5.

A caller with a valid token has a limit of their own, whatever their address. All others share that of their address. A request with a refused token counts there too, so a client that keeps sending one can get `429`.
