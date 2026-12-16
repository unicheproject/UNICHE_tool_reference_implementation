# Backend integration (Spring Boot resource server)

How `tool_authoring_backend` accepts requests from signed-in authors, and which requests it serves
without sign-in. The backend is an OAuth2 **resource server**: it validates the bearer token the
authoring SPA sends and never takes part in the login.

It has two kinds of callers: `tool_authoring_frontend`, always with a token, and `tool_experience`,
always without one.

**Status: design, not implemented.**

## What the backend does not need

- No Keycloak client and no client secret. Validation uses the realm's public keys only.
- No login endpoints, no session, no cookies. Every request stands on its own token.
- No call to the IdP per request. The signing keys are fetched once and cached.

A confidential client becomes necessary only for calls the backend makes when no user is present.
That belongs to the Catalogue integration and is out of scope here.

## Configuration

| Variable | Value | Notes |
|---|---|---|
| `IDP_ISSUER_URI` | `https://idp.uniche-eccch.eu/realms/uniche` | required, no default; no trailing slash |
| `REQUIRED_AUDIENCE` | `uniche-platform` | the audience every platform token carries |

Both go into `.env.example` and reach the backend through compose, like the database settings.
`IDP_ISSUER_URI` has no default on purpose: a backend that silently trusts the wrong issuer looks
healthy while it accepts the wrong users, so it must refuse to start instead.

They map onto Spring Security's resource-server properties:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: ${IDP_ISSUER_URI}
          audiences: ${REQUIRED_AUDIENCE}
```

From the issuer, Spring reads the discovery document and finds the JWKS URI
(`{issuer}/protocol/openid-connect/certs`) by itself. The backend container therefore needs
outbound HTTPS access to `idp.uniche-eccch.eu`.

## Validation

A request is authenticated only if all of these hold:

1. The `Authorization: Bearer <token>` header is present.
2. The **signature** verifies against a key from the realm's JWKS (RS256). Keys are cached and
   fetched again when a token names an unknown key id, which is how key rotation is absorbed.
3. **`iss`** equals `IDP_ISSUER_URI` exactly.
4. **`exp`** is in the future (and `nbf`, if present, in the past).
5. **`aud`** contains `uniche-platform`.

The audience check is the one frameworks do not perform unless told to, and the one that keeps a
token issued for some unrelated client of the same realm from being accepted here. Setting
`audiences` enables it.

A request that fails any check gets `401` with a `WWW-Authenticate: Bearer` header and no detail
about which check failed beyond what that header standardises.

## Routes

| Route | Access | Caller |
|---|---|---|
| `/actuator/health` | public | container health check, Traefik |
| `/api/v1/ping` | public | connectivity check, `make smoke`, both frontends |
| `/api/v1/public/**` | public | `tool_experience` |
| everything else under `/api/v1` | a valid token | `tool_authoring_frontend` |
| anything not listed | denied | |

The rule is **protected unless declared public**. What the experience app may read lives under one
prefix, `/api/v1/public/`, so the whole anonymous surface is a single line in the security
configuration and a new endpoint is protected until someone moves it there on purpose. Endpoints
under that prefix are read-only and return only what any visitor may see.

A public route does not inspect identity. One consequence is worth knowing: a request that carries
a bearer token is validated even on a public route, so an expired or malformed token gets `401`
there too. The experience app sends no token, so it is unaffected.

A first protected endpoint, `GET /api/v1/me`, returns the caller's `sub`, `preferred_username`,
`email` and `name` straight from the token. It gives the authoring frontend something to call that
proves the whole login chain, the way `/ping` proves connectivity today.

The application is stateless: no HTTP session is created and CSRF protection is off, which is
correct for an API that authenticates by bearer header and uses no cookies.

## The principal

For each authenticated request the application exposes:

| Field | Source | Notes |
|---|---|---|
| subject | `sub` | the stable user id; the only value to key data on |
| username | `preferred_username` | display, logs |
| email, name | `email`, `name` | display; may be absent |
| raw token | the header | kept so that it can be forwarded to another platform service later |

`preferred_username` starting with `service-account-` marks a token obtained by a client for
itself rather than by a user. Nothing here issues such tokens yet; recognising them early keeps a
machine token from being treated as a person.

The token contains no roles. `401` means "we do not know who you are"; whether a known user may
perform an action is a separate decision that does not come from the IdP.

## CORS and security together

The CORS allow-list (`CORS_ALLOWED_ORIGINS`) already exists and already allows the `Authorization`
header. Two things change when security is added:

- A browser sends the preflight `OPTIONS` request **without** the token. CORS must therefore be
  evaluated before authentication, by enabling CORS in the security filter chain, or every
  preflight fails with `401` and the browser reports a CORS error for what is really an ordering
  problem.
- The existing CORS rules have to be registered where the security filter chain can see them (a
  `CorsConfigurationSource` bean), not only on the MVC layer.

`401` responses must carry the CORS headers too, otherwise the SPA cannot read the status and
cannot react by signing in again.

Both frontend origins stay in `CORS_ALLOWED_ORIGINS`, the anonymous one included. CORS decides
which pages may read a response in a browser; it does not decide who is signed in. What keeps the
experience app out of the authoring endpoints is the token requirement, not CORS.

## Tests

Token validation is tested without the live IdP:

- Slice tests use Spring Security's test support to supply a JWT with chosen claims: valid token
  accepted, no token `401`, wrong audience `401`, public routes reachable without a token.
- One test runs the real decoder against a locally generated key pair and a stub JWKS endpoint, to
  cover signature, issuer, expiry and audience for real.
- The preflight test from the CORS suite keeps passing with security enabled.

`make smoke` gains three checks: `/api/v1/me` without a token answers `401`; that `401` still
carries `Access-Control-Allow-Origin` for an allowed origin; and a route under `/api/v1/public/`
answers `200` without a token from the experience origin.

## Troubleshooting

| Symptom | Cause |
|---|---|
| Every token rejected, "iss claim is not valid" | `IDP_ISSUER_URI` differs from the token's `iss`: trailing slash, `http` vs `https`, another host |
| Every token rejected, audience error | the client lacks the `uniche-platform-audience` default scope |
| Backend fails to start, cannot resolve the issuer | no outbound access to the IdP from the container, or a typo in `IDP_ISSUER_URI` |
| Browser reports CORS on a call that needs a token | the preflight was answered `401`: CORS is not applied before authentication |
| Works with curl, fails in the browser | the same CORS ordering problem, or the origin is missing from `CORS_ALLOWED_ORIGINS` |
| Tokens rejected as expired immediately | clock skew on the host running the backend |
