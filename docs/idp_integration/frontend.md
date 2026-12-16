# Frontend integration (Vue SPA)

How `tool_authoring_frontend` signs authors in against the UNICHE IdP, with the client
`ref-implementation-web`. Everything below is about that app, except the last section:
[`tool_experience`](#tool_experience-no-sign-in) has no sign-in and none of this applies to it.

**Status: implemented** in `tool_authoring_frontend/src/platform/auth.ts` (the wrapper around
`keycloak-js`), `src/platform/http.ts` (token on API calls), `src/main.ts` (startup) and
`public/silent-check-sso.html`. It follows the pattern of the platform's existing SPAs (the Portal,
the Media Editor) rather than inventing one.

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
| `VITE_CLIENT_ID` | `ref-implementation-web` | |

`keycloak-js` builds the issuer as `{VITE_IDP_URL}/realms/{VITE_REALM}`. That string must equal the
backend's `IDP_ISSUER_URI` exactly (rule 1 in the [overview](./README.md#rules-that-must-hold)).

The audience is not requested by the SPA. It is added by the client's default scope, so there is
nothing to configure for it in the browser.

In development compose sets them from `IDP_URL`, `IDP_REALM` and `IDP_CLIENT_ID` in `.env`, the
same variables the backend's issuer is built from. A deployed SPA is a static bundle, so the same
values are injected at container start (a generated `config.js`), not baked in at build time. That
part arrives with the production images.

## Startup

Authentication is initialised **before the app mounts** (`main.ts` awaits `initAuth()`), so no
component ever renders in an unknown state:

```ts
const authenticated = await keycloak.init({
  onLoad: 'check-sso',
  pkceMethod: 'S256',
  silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
  messageReceiveTimeout: 3000,
  checkLoginIframe: false,
})
```

- `check-sso` asks the IdP whether a session exists, without forcing a login, so the app can show
  its own sign-in gate. The authoring app has nothing to show anonymously: when the check finds no
  session, the gate is the whole page.
- `silentCheckSsoRedirectUri` points at a static page served by the app, `public/silent-check-sso.html`,
  whose only content is:

  ```html
  <!doctype html>
  <html><body><script>parent.postMessage(location.href, location.origin)</script></body></html>
  ```

  The check runs in a hidden iframe that Keycloak redirects to this page. The page is covered by
  the `/*` redirect URI of the client.
- `messageReceiveTimeout` bounds the wait for that iframe. The `keycloak-js` default is ten
  seconds, during which the page would stay blank if the iframe is blocked. When the check gets no
  answer, `init` rejects; `initAuth()` turns that into "signed out, silent check failed", the app
  mounts with a hint, and the sign-in button works as usual.
- `checkLoginIframe: false` turns off the periodic session polling iframe. The token refresh
  already notices an ended session.

After `init` resolves, remove the OIDC response parameters (`code`, `state`, `session_state`,
`iss`) from the address bar with `history.replaceState`, keeping the application's own query
parameters.

### The realm must allow the iframe

The IdP sends a Content-Security-Policy `frame-ancestors` directive listing the origins that may
frame it. If the app's origin is not on that list the browser blocks the silent check, every page
load waits out the timeout and ends signed out, and the console shows a `frame-ancestors`
violation. The fix is in the realm, not in the app:
[keycloak-client-setup.md, step 5](./keycloak-client-setup.md#5-realm-allow-the-origin-to-frame-the-idp).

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

One function owns the token, and every protected API call goes through it (`send` in
`platform/http.ts`; in essence):

```ts
async function authorizedFetch(path: string, init: RequestInit = {}) {
  const token = await getToken()                      // refreshes if it expires within 30 s
  if (!token) { await login(); throw new Error('Not signed in') }
  const headers = new Headers(init.headers)
  headers.set('Authorization', `Bearer ${token}`)
  const response = await fetch(`${apiBaseUrl}${path}`, { ...init, headers })
  if (response.status === 401) await login()
  return response
}
```

- `getToken()` calls `keycloak.updateToken(30)`, which uses the refresh token. When it fails, the
  session is over: sign in again.
- Calls to `/public/**` use plain `fetch` and work signed out.
- The `Authorization` header makes every call a preflighted CORS request. The backend's CORS
  configuration already allows that header.
- Binary content behind an authenticated route cannot be loaded with a plain `<img src>` or a
  link, because those cannot carry the header. Fetch the bytes with the token and display them
  through `URL.createObjectURL`, or have the backend issue short-lived signed URLs. Do not make the
  route public to get an image to show.

## User identity in the UI

`profile()` reads `sub`, `preferred_username`, `email` and `name` from `keycloak.tokenParsed` for
display. It does not say what the user may do; nothing in the token does. The page also shows what
`GET /api/v1/me` returns, which is the same identity as the *backend* read it from the validated
token: seeing both proves the token was accepted end to end.

## Development notes

- The dev origin (`http://uniche-tool-authoring.localhost`) is a secure context, so the Web Crypto
  API that PKCE needs is available over plain HTTP.
- The origin must be registered on the client, including the port when Traefik is not on 80. See
  [keycloak-client-setup.md](./keycloak-client-setup.md).
- A user already signed in to another UNICHE application (the Portal, for example) is signed in
  here without a prompt: same realm, same IdP session.

## Checks

Verified without an account, in a headless browser: the signed-out gate renders, nothing is written
to web storage, **Sign in** redirects to the IdP with `client_id=ref-implementation-web`,
`code_challenge_method=S256` and a `redirect_uri` that keeps the page's own query parameters, and
the IdP shows its login form. Everything past the login form needs a real user:

1. A fresh browser profile shows the sign-in gate; signing in returns to the same page with a
   clean address bar, and the green **Protected call accepted** box shows your identity.
2. Reloading keeps the user signed in (needs the realm's `frame-ancestors` to list the origin),
   and nothing is written to local or session storage.
3. With a session already open in another UNICHE application, the app signs in without a
   password prompt.
4. A backend call carries `Authorization: Bearer …` and succeeds; the same call without the header
   gets `401`.
5. Leaving the tab open longer than the access token lifetime (about five minutes) and then
   calling the backend still succeeds.
6. Signing out returns to the app signed out.

## `tool_experience`: no sign-in

The experience frontend faces the audience. Its users never log in, and the app does not support
it:

- no `keycloak-js` dependency, no `silent-check-sso.html`, no `VITE_IDP_URL` / `VITE_REALM` /
  `VITE_CLIENT_ID`;
- it calls the backend with plain `fetch`, without an `Authorization` header;
- it can use only the backend's public endpoints, `/api/v1/public/**`
  ([backend.md](./backend.md#routes)); its `api.ts` builds every URL under that prefix. A `401`
  there is a bug in the app or in the route rules, never a cue to redirect anywhere;
- it never reads or shows a user identity.

The two frontends stay structurally alike in everything else, but the authentication module exists
in the authoring app only. Do not share an API helper that attaches tokens between them.

Verified in a headless browser: loading the experience app contacts only its own origin and the
API, never `idp.uniche-eccch.eu`, and it works in a profile that has never signed in.
