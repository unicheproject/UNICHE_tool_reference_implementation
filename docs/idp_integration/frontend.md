# Frontend integration (Vue SPA)

How `tool_authoring_frontend` and `tool_experience` sign users in against the UNICHE IdP. Both apps
use the same client, `ref-implementation`, and the same code.

**Status: design, not implemented.** The platform's existing SPAs (the Portal, the Media Editor)
already work this way with a thin wrapper around `keycloak-js`; this reference implementation
follows the same pattern rather than inventing one.

## Posture

- Authorization Code flow with **PKCE S256**, as a public client. No secret.
- Tokens are held **in memory only**, never in web storage.
- A **silent SSO check** at startup, so a user who is already signed in to the platform is not
  shown a login page again.
- The access token is refreshed shortly before it expires, and attached to every backend call.
- A `401` from the backend sends the user back through the IdP.

## Configuration

| Variable | Value | Notes |
|---|---|---|
| `VITE_IDP_URL` | `https://idp.uniche-eccch.eu` | Keycloak base URL, **without** `/realms/...` and without a trailing slash |
| `VITE_REALM` | `uniche` | |
| `VITE_CLIENT_ID` | `ref-implementation` | |

`keycloak-js` builds the issuer as `{VITE_IDP_URL}/realms/{VITE_REALM}`. That string must equal the
backend's `IDP_ISSUER_URI` exactly (rule 1 in the [overview](./README.md#rules-that-must-hold)).

The audience is not requested by the SPA. It is added by the client's default scope, so there is
nothing to configure for it in the browser.

In development the values come from compose, like `VITE_API_BASE_URL` today. A deployed SPA is a
static bundle, so the same values are injected at container start (a generated `config.js`), not
baked in at build time. That part arrives with the production images.

## Startup

Authentication is initialised **before the app mounts**, so no component ever renders in an
unknown state:

```ts
const authenticated = await keycloak.init({
  onLoad: 'check-sso',
  pkceMethod: 'S256',
  silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
  checkLoginIframe: false,
})
```

- `check-sso` asks the IdP whether a session exists, without forcing a login. An authoring app
  that has nothing to show anonymously can use `login-required` instead.
- `silentCheckSsoRedirectUri` points at a static page served by the app, `public/silent-check-sso.html`,
  whose only content is:

  ```html
  <!doctype html>
  <html><body><script>parent.postMessage(location.href, location.origin)</script></body></html>
  ```

  The check runs in a hidden iframe that Keycloak redirects to this page. The page is covered by
  the `/*` redirect URI of the client.
- `checkLoginIframe: false` turns off the periodic session polling iframe. The token refresh
  already notices an ended session.

After `init` resolves, remove the OIDC response parameters (`code`, `state`, `session_state`,
`iss`) from the address bar with `history.replaceState`, keeping the application's own query
parameters.

### Third-party cookies

The silent check reads the IdP's session cookie from inside an iframe on another site. Browsers
that block third-party cookies (Safari, Firefox in strict mode, Chrome in incognito) make the check
answer "not authenticated" even when a session exists. Nothing breaks: the user clicks **Sign in**,
is redirected to the IdP, and comes straight back without typing a password. Design the signed-out
state as a normal state, not as an error.

## Sign-in and sign-out

```ts
keycloak.login({ redirectUri: window.location.href })   // come back to the same page
keycloak.logout({ redirectUri: `${window.location.origin}/` })
```

Sign-out ends the session at the IdP, so it signs the user out of every UNICHE application in that
browser, not only this one. The `redirectUri` must be allowed by the client's post logout redirect
URIs, which the `+` setting covers.

## Calling the backend

One function owns the token, and every API call goes through it:

```ts
async function authorizedFetch(input: string, init: RequestInit = {}) {
  await keycloak.updateToken(30)                      // refresh if it expires within 30 s
  const headers = new Headers(init.headers)
  headers.set('Authorization', `Bearer ${keycloak.token}`)
  const response = await fetch(input, { ...init, headers })
  if (response.status === 401) keycloak.login({ redirectUri: window.location.href })
  return response
}
```

- `updateToken` uses the refresh token. When it fails, the session is over: sign in again.
- The `Authorization` header makes every call a preflighted CORS request. The backend's CORS
  configuration already allows that header.
- Binary content behind an authenticated route cannot be loaded with a plain `<img src>` or a
  link, because those cannot carry the header. Fetch the bytes with the token and display them
  through `URL.createObjectURL`, or have the backend issue short-lived signed URLs. Do not make the
  route public to get an image to show.

## User identity in the UI

`keycloak.tokenParsed` gives `sub`, `preferred_username`, `email` and `name` for display. It does
not say what the user may do; nothing in the token does.

## Development notes

- The dev origins (`http://uniche-tool-authoring.localhost`, `http://uniche-tool-experience.localhost`)
  are secure contexts, so the Web Crypto API that PKCE needs is available over plain HTTP.
- Both origins must be registered on the client, including the port when Traefik is not on 80. See
  [keycloak-client-setup.md](./keycloak-client-setup.md).
- Signing in to one frontend signs the other in on its next load: same client, same IdP session.

## Checks once implemented

1. A fresh browser profile shows the sign-in gate; signing in returns to the same page with a
   clean address bar.
2. Reloading keeps the user signed in, and nothing is written to local or session storage.
3. Opening the second frontend signs in without a password prompt.
4. A backend call carries `Authorization: Bearer …` and succeeds; the same call without the header
   gets `401`.
5. Leaving the tab open longer than the access token lifetime (about five minutes) and then
   calling the backend still succeeds.
6. Signing out returns to the app signed out, and the other frontend is signed out on its next
   load.
