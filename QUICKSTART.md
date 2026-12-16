# QUICKSTART

How to bring the whole stack up on a dev box and check that it works. Keep this file current: a
change to a command, an environment variable, a hostname or a port updates it in the same change.

## 1. Prerequisites

- Docker Engine with the Compose plugin (Docker 29 / Compose v5 verified).
- `make`, `curl`, `bash`.
- Port 80 free on the host, or another port set in `.env` (see [Troubleshooting](#7-troubleshooting)).
- Network access to the UNICHE IdP, `https://idp.uniche-eccch.eu`, from the browser and from the
  backend container. It is a deployed service and is never run locally.
- A UNICHE account, to sign in to the authoring frontend.

No JDK, Node or pnpm is needed on the host: the toolchains live in the dev images. Install them
only if you want your IDE to resolve dependencies.

## 2. Bring everything up

```bash
make up
```

This creates `.env` from `.env.example` if it is missing, builds the three dev images, starts the
five services and waits until they are healthy. The first run downloads Maven, the backend
dependencies and the frontend packages, so it takes a few minutes; later runs take seconds.

```bash
make ps       # every service "Up", four of them "(healthy)"
```

## 3. URLs

| What | URL |
|---|---|
| Authoring frontend (`tool_authoring_frontend`) | http://uniche-tool-authoring.localhost |
| Experience frontend (`tool_experience`) | http://uniche-tool-experience.localhost |
| Authoring API (`tool_authoring_backend`), public ping | http://uniche-tool-authoring-api.localhost/api/v1/public/ping |
| API health | http://uniche-tool-authoring-api.localhost/actuator/health |
| Traefik dashboard (dev only) | http://traefik.localhost/dashboard/ |

`*.localhost` resolves to loopback in browsers and in curl, so `/etc/hosts` needs no entry.

## 4. Test

### In the browser

Open the two frontend URLs. Each page calls `GET /api/v1/public/ping` on the API when it loads and
shows a green box with the service name, the server time and the PostgreSQL version. That one box
proves browser → Traefik → backend → database, and that CORS lets this origin through. A red box
means the call was blocked or the backend is down; the browser console has the reason.

The experience frontend is anonymous and stops there. The authoring frontend also shows **Sign in
required**; see [Sign in](#5-sign-in).

### From the command line

```bash
make smoke
```

It checks, through Traefik, that both frontends serve their app shell, that the public ping reaches
the database, that protected routes answer `401` without a valid token, that the IdP reports the
configured issuer, that the API allows both frontend origins (simple request and preflight with an
`Authorization` header), and that an unknown origin is rejected with 403 and no
`Access-Control-Allow-Origin`. It does not sign in.

```bash
make backend-test     # backend tests (token validation, route rules, CORS), in the container
```

## 5. Sign in

Only the authoring frontend has sign-in; it uses the Keycloak client `ref-implementation-web` of
the realm `uniche` (settings `IDP_*` in `.env`).

1. Open http://uniche-tool-authoring.localhost and click **Sign in**.
2. Log in on the UNICHE IdP page. The browser returns to the app.
3. The page shows **Signed in** with your name, and a green **Protected call accepted: GET /me**
   box. That box is the backend's answer: it validated your token (signature, issuer, expiry,
   audience) and read your identity from it.
4. Reload. You stay signed in without seeing the IdP. Tokens are kept in memory only, so this
   works through a silent check against the IdP; see the note below if you are signed out instead.
5. **Sign out** ends the session at the IdP, for every UNICHE application in this browser.

To see the token rejected, call the protected route without one:

```bash
curl -i http://uniche-tool-authoring-api.localhost/api/v1/me      # 401, WWW-Authenticate: Bearer
```

**If a reload signs you out** and the page shows a hint about the silent sign-in check: the
realm's Content-Security-Policy does not allow the origin you are on to frame the IdP. The default
development origin is registered; another port or hostname is not. A realm administrator adds it
once; see
[docs/idp_integration/keycloak-client-setup.md](./docs/idp_integration/keycloak-client-setup.md#5-realm-allow-the-origin-to-frame-the-idp).
Until then, clicking **Sign in** brings you back immediately without a password.

The full description is in [docs/idp_integration](./docs/idp_integration/README.md).

## 6. Develop

The source is bind-mounted into the containers; nothing is rebuilt after an edit.

- **Frontends**: save a file under `tool_authoring_frontend/src` or `tool_experience/src`; Vite
  hot-reloads the page.
- **Backend**: devtools restarts the application when `target/classes` changes. Compile from your
  IDE, or run `make backend-compile`. Remote debugging: attach to `localhost:5005`.
- **Database**: `psql -h localhost -p 5432 -U uniche_tool uniche_tool` (credentials from `.env`).
- **New frontend dependency**: `docker compose exec tool_experience pnpm add <package>`; commit
  `package.json` and `pnpm-lock.yaml`.
- **New backend dependency**: add it to `pom.xml`, then `docker compose restart tool_authoring_backend`.

```bash
make logs                              # follow everything
make logs s=tool_authoring_backend     # one service
make down                              # stop; database and dependency caches survive
make clean                             # stop and drop the volumes too
make help                              # every target
```

After changing `.env`, run `make up` again.

## 7. Troubleshooting

- **Port 80 is taken.** Set both `TRAEFIK_HTTP_PORT=8088` and `URL_PORT_SUFFIX=:8088` in `.env`,
  run `make up`, and add `:8088` to every URL above. `make smoke` fails its first check when the
  two values disagree.
- **Port 5432 or 5005 is taken.** Change `DB_PORT` or `BACKEND_DEBUG_PORT` in `.env`. These two are
  bound to 127.0.0.1 and exist only for development tools.
- **A hostname does not resolve** (some tools do not special-case `*.localhost`): add
  `127.0.0.1 uniche-tool-authoring.localhost uniche-tool-experience.localhost uniche-tool-authoring-api.localhost traefik.localhost`
  to `/etc/hosts`. On WSL2 with a Windows browser this is normally not needed.
- **Traefik answers 404.** The service behind that hostname is not healthy yet; Traefik routes only
  to healthy containers. Check `make ps` and `make logs s=<service>`.
- **"Invalid parameter: redirect_uri" on the IdP page.** The origin you opened the authoring
  frontend on (scheme, host and port) is not among the client's valid redirect URIs. A non-default
  `TRAEFIK_HTTP_PORT` needs its own entry.
- **Signed in, but the protected call fails with 401.** Read the `WWW-Authenticate` header of the
  response in the browser's network tab; it names the failed check. An audience error means the
  client lacks the `uniche-platform-audience` default scope.
- **A public call failed in a frontend.** The page's origin must be listed in the backend's
  `CORS_ALLOWED_ORIGINS`, which compose builds from `AUTHORING_HOST`, `EXPERIENCE_HOST` and
  `URL_PORT_SUFFIX`.
- **Files owned by root in the source tree.** `HOST_UID` / `HOST_GID` in `.env` must be your
  `id -u` / `id -g`; `make setup` sets them when it creates `.env`.
