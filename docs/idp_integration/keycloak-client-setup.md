# Keycloak client setup: `ref-implementation`

How to register the client of this reference implementation in the `uniche` realm of
https://idp.uniche-eccch.eu/, and how to check it before any code depends on it.

The client serves **`tool_authoring_frontend` only**. `tool_experience` has no sign-in, so its
hostname appears nowhere in this client.

You need a realm administrator account. Admin console:
https://idp.uniche-eccch.eu/admin/uniche/console/

## Summary

| Setting | Value |
|---|---|
| Client type | OpenID Connect |
| Client ID | `ref-implementation` |
| Client authentication | **Off** (public client) |
| Authorization | Off |
| Standard flow | **On** |
| Direct access grants | Off |
| Implicit flow | Off |
| Service accounts roles | Off (not available for a public client) |
| Root URL, Home URL | empty |
| Valid redirect URIs | `<authoring origin>/*`, see below |
| Valid post logout redirect URIs | `+` |
| Web origins | `<authoring origin>`, see below |
| Proof Key for Code Exchange Code Challenge Method | **S256** (Advanced tab) |
| Default client scopes | must include `uniche-platform-audience` |
| Consent required | Off |

In short: Standard flow on, client authentication off, `+` for post logout. Two things are easy to
miss: **PKCE S256** on the Advanced tab, and the **`uniche-platform-audience`** default scope.

## Steps in the admin console

### 1. Create the client

*Clients → Create client.*

- **General settings**: Client type `OpenID Connect`, Client ID `ref-implementation`. Name and
  description are free text, for example "UNICHE tool reference implementation".
- **Capability config**: Client authentication **Off**, Authorization **Off**. Under
  Authentication flow tick only **Standard flow**; untick Direct access grants.
- **Login settings**: leave Root URL and Home URL empty (the client will hold a development and a
  production origin, so there is no single home). Fill in the three URL lists below. Save.

### 2. URLs for development

The development origin is the authoring frontend's Traefik hostname from `.env` (`AUTHORING_HOST`),
over plain HTTP on port 80:

**Valid redirect URIs**

```
http://uniche-tool-authoring.localhost/*
```

**Valid post logout redirect URIs**

```
+
```

**Web origins**

```
http://uniche-tool-authoring.localhost
```

What each list does, and the rules that bite:

- **Valid redirect URIs** is where Keycloak may send the browser after sign-in. Scheme, host and
  port must match exactly; the only wildcard is a `*` at the very end of the path. `/*` is used
  because the SPA returns the user to the page they were on, and because the silent SSO check
  lands on `/silent-check-sso.html`. Never register a bare `*` or `http://*`.
- **Valid post logout redirect URIs** is where the browser may land after sign-out. `+` means
  "the same as the valid redirect URIs", so the two lists cannot drift apart.
- **Web origins** is the CORS allow-list of Keycloak itself. The SPA calls the token endpoint from
  the browser (code exchange and refresh), and Keycloak answers only origins listed here. An
  origin is scheme, host and port with **no path and no trailing slash**. `+` is accepted here too
  and derives the origins from the redirect URIs; this realm's other clients list them explicitly.
  A wrong value shows up as a CORS error on `/protocol/openid-connect/token` right after a
  successful login redirect.

If Traefik listens on another port (`TRAEFIK_HTTP_PORT=8088`, `URL_PORT_SUFFIX=:8088`), the port is
part of the origin and has to be registered as well:

```
http://uniche-tool-authoring.localhost:8088/*
```

with the matching entry, `http://uniche-tool-authoring.localhost:8088`, under Web origins. Register
only the ports the team actually uses.

Two hosts of the stack appear in **none** of these lists:

- the backend (`uniche-tool-authoring-api.localhost`): the browser is never redirected to it, and
  it does not call Keycloak from a browser;
- the experience frontend (`uniche-tool-experience.localhost`): it has no sign-in. Registering it
  would only widen where the IdP is willing to send authorization codes.

Plain `http://` is fine for these hosts: browsers treat `*.localhost` as a secure context, which
the PKCE code in the browser requires, and the IdP itself is always reached over HTTPS.

### 3. PKCE

*Clients → ref-implementation → Advanced → Advanced settings →* **Proof Key for Code Exchange Code
Challenge Method**: `S256`. Save.

With this set, Keycloak refuses an authorization request without a PKCE challenge, instead of
merely accepting one when the SPA happens to send it.

### 4. Client scopes

*Clients → ref-implementation → Client scopes.*

- `uniche-platform-audience` must be listed with Assigned type **Default**. It is a realm default,
  so a client created in the console normally has it already; if it is missing or Optional, add it
  as Default. Without it tokens lack `aud: uniche-platform` and every backend rejects them.
- Keep `profile`, `email`, `basic`, `web-origins`, `acr`.
- Remove `roles`. The platform keeps roles out of tokens; authorization does not come from claims.
- Do not add mappers for roles, groups, memberships or admin flags.

### 5. Staging and production

Add each deployed origin the same way when it exists, over HTTPS:

```
Valid redirect URIs   https://<authoring host>/*
Web origins           https://<authoring host>
```

Development and production origins can live on the same client, as they do for the realm's other
tools.

## Keeping the realm definition in step

The realm is kept as code in the `UNICHEidp` repository (`realm/uniche-realm.json`). A client
created by hand in the console exists only in the running Keycloak until it is exported there.
Tell whoever owns that repository that `ref-implementation` was added, so the next realm import
does not drop it. That repository also has `scripts/add-tool-client.sh`, which creates a client
from the same template (public, PKCE S256, post logout `+`, audience scope) for one base URL:
`./scripts/add-tool-client.sh ref-implementation http://uniche-tool-authoring.localhost` produces
the client described here.

## Check the client before writing code

### The token has the right audience

*Clients → ref-implementation → Client scopes → Evaluate.* Pick a user, then open **Generated
access token**. Confirm:

- `"iss": "https://idp.uniche-eccch.eu/realms/uniche"`
- `"aud"` contains `"uniche-platform"`
- `"azp": "ref-implementation"`
- no `realm_access` and no `resource_access` (roles are out)

### The redirect URI is accepted

Open this in a browser (one line):

```
https://idp.uniche-eccch.eu/realms/uniche/protocol/openid-connect/auth?client_id=ref-implementation&response_type=code&scope=openid&redirect_uri=http%3A%2F%2Funiche-tool-authoring.localhost%2F&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256
```

- The Keycloak login page appears: the client exists and the redirect URI is valid. After login
  the browser returns to the authoring frontend with `?code=…` in the address. Nothing consumes
  the code yet; that is expected at this stage.
- "Invalid parameter: redirect_uri": the URI is not in Valid redirect URIs. Compare scheme, host
  and port character by character.
- "Client not found": wrong realm or a typo in the client id.

Removing the two `code_challenge` parameters must produce an error about a missing code challenge;
if the login page appears instead, PKCE S256 is not enforced (step 3).

Replacing the host in `redirect_uri` with `uniche-tool-experience.localhost` must produce "Invalid
parameter: redirect_uri": the experience frontend is deliberately not registered.

## Troubleshooting

| Symptom | Cause |
|---|---|
| "Invalid parameter: redirect_uri" | origin not registered, a port is missing, or `https` instead of `http` |
| Login works, then a CORS error on `/token` | Web origins is missing the origin, or has a trailing slash or a path |
| Backend answers 401 to a fresh token | `aud` lacks `uniche-platform` (scope not Default), or the issuer strings differ |
| "Invalid redirect uri" on sign-out | Valid post logout redirect URIs is empty instead of `+` |
| Silent SSO never finds the session | see third-party cookies in [frontend.md](./frontend.md) |
