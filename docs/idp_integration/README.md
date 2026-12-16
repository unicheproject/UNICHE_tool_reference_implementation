# UNICHE IdP integration

How a UNICHE tool signs users in and validates their tokens against the UNICHE IdP. This folder
covers only the IdP: Keycloak and OpenID Connect. What a signed-in user is *allowed* to do is
decided by the UNICHE Catalogue and is documented separately.

**Status: documentation only.** Nothing described here is implemented in this repository yet.

| Document | Read it to |
|---|---|
| this file | understand the model, the endpoints and the rules that must hold |
| [keycloak-client-setup.md](./keycloak-client-setup.md) | create and check the `ref-implementation` client in Keycloak |
| [frontend.md](./frontend.md) | integrate the authoring SPA: sign-in, tokens, refresh, sign-out; and what the experience app does instead |
| [backend.md](./backend.md) | make the Spring Boot backend validate tokens |

## The IdP

| | |
|---|---|
| IdP | https://idp.uniche-eccch.eu/ (Keycloak) |
| Realm | `uniche` |
| Issuer | `https://idp.uniche-eccch.eu/realms/uniche` |
| Discovery document | https://idp.uniche-eccch.eu/realms/uniche/.well-known/openid-configuration |
| Authorization endpoint | `{issuer}/protocol/openid-connect/auth` |
| Token endpoint | `{issuer}/protocol/openid-connect/token` |
| JWKS (signing keys) | `{issuer}/protocol/openid-connect/certs` |
| End-session endpoint | `{issuer}/protocol/openid-connect/logout` |
| Shared audience | `uniche-platform` |
| Client of this reference implementation | `ref-implementation` |

The IdP is a deployed, shared service. A tool never runs its own Keycloak and never stores
passwords: it redirects the browser to the IdP and receives tokens.

## The model

Three parties take part, and each has one job.

- **The authoring SPA** (`tool_authoring_frontend`) is an OIDC **public client**. It sends the user
  to the IdP, receives tokens through Authorization Code + PKCE, keeps them in memory and attaches
  the access token to every call to the backend.
- **The backend** (`tool_authoring_backend`) is an OAuth2 **resource server**. It never signs
  anyone in and has no client secret. It validates the bearer token on each request, using the
  realm's public keys.
- **The IdP** authenticates the user and signs the tokens.

`tool_experience` is not one of the parties: it has no sign-in. See
[Who signs in](#who-signs-in).

```mermaid
sequenceDiagram
    actor U as User (browser)
    participant SPA as Authoring SPA (client ref-implementation)
    participant IdP as Keycloak (realm uniche)
    participant API as Tool backend (resource server)

    note over SPA: before the app mounts
    SPA->>IdP: silent check-sso (hidden iframe)
    alt no session at the IdP
        IdP-->>SPA: not authenticated
        SPA-->>U: show the sign-in gate
        U->>SPA: Sign in
        SPA->>IdP: redirect, Authorization Code + PKCE (S256)
        U->>IdP: authenticate
        IdP-->>SPA: redirect back with ?code=
        SPA->>IdP: exchange code + PKCE verifier (token endpoint)
        IdP-->>SPA: access, refresh and ID token
    else session exists
        IdP-->>SPA: tokens, without a visible redirect
    end

    SPA->>SPA: refresh the token if it expires within 30 s
    SPA->>API: request + Authorization: Bearer {access token}
    API->>IdP: fetch JWKS (cached)
    API->>API: check signature, issuer, expiry, audience
    alt token valid
        API-->>SPA: 200
    else missing, expired or wrong audience
        API-->>SPA: 401
        SPA->>IdP: sign in again, then retry
    end
```

## What a token carries

An access token issued to `ref-implementation` is a JWT signed with RS256:

| Claim | Value | Used for |
|---|---|---|
| `iss` | `https://idp.uniche-eccch.eu/realms/uniche` | the backend rejects any other issuer |
| `aud` | contains `uniche-platform` | the backend rejects a token without it |
| `azp` | `ref-implementation` | which client obtained the token; informative |
| `sub` | the user's stable id in the realm | the identity to key data on |
| `preferred_username`, `email`, `name` | profile | display |
| `exp` | about five minutes after issue | the SPA refreshes before it passes |

**There are no roles, groups or memberships in the token, by design.** A valid token proves who the
user is and nothing more. Do not add role or membership mappers to the client and do not make
access decisions from token claims.

## Rules that must hold

1. **The issuer is byte-identical everywhere.** The IdP URL the SPA is configured with, the issuer
   the backend expects and the `iss` claim the browser actually receives must all be
   `https://idp.uniche-eccch.eu/realms/uniche`: same scheme, same host, no trailing slash. A
   mismatch rejects every token, and it is the most common cause of a tool that "cannot log in".
2. **The audience is checked.** The backend accepts a token only if `aud` contains
   `uniche-platform`. The claim comes from the realm client scope `uniche-platform-audience`, which
   must stay a *default* scope of the client.
3. **The SPA is a public client with PKCE S256.** No client secret exists, in the browser or
   anywhere else.
4. **Tokens live in memory only.** Never `localStorage`, `sessionStorage` or a cookie written by
   the app. A reload gets tokens again through silent SSO.
5. **The backend needs no client.** Validating user tokens takes only the realm's public keys. A
   confidential client is needed solely for calls made when no user is present, which belongs to
   the Catalogue integration and is not part of this step.
6. **Identity is not authorization.** Being signed in does not make a request allowed.

## Who signs in

Only authors sign in. The two frontends therefore relate to the IdP differently:

| Frontend | Users | Sign-in | Keycloak client | Backend calls |
|---|---|---|---|---|
| `tool_authoring_frontend` | authors | required | `ref-implementation` | with a bearer token |
| `tool_experience` | the audience | none, and not supported | none | anonymous, public endpoints only |

`tool_experience` does not load an OIDC library, holds no token and is never redirected to the IdP.
Its origin is registered nowhere in Keycloak. The backend still lists it in `CORS_ALLOWED_ORIGINS`,
because it calls the API from the browser, but it can reach only the endpoints the backend
declares public ([backend.md](./backend.md#routes)).

So the tool has exactly **one** client, `ref-implementation`, and it belongs to the authoring
frontend alone.

The platform's naming convention for a real tool is `<tool>-web` (for example `media-editor-web`).
A tool built from this template registers its own client under that convention; only the client id
and the URLs change.

## Source

Distilled from the UNICHE Authoring Tool integration reference
(`UNICHEauthoringToolReferenceImplementation`, sections 1 to 3, 5, 6.1 and 9) and from the realm
definition in the `UNICHEidp` repository. Everything there about the Catalogue is left out here on
purpose.
