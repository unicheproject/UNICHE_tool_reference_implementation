# QUICKSTART

How to bring the whole stack up on a dev box and check that it works. Keep this file current: a
change to a command, an environment variable, a hostname or a port updates it in the same change.

## 1. Prerequisites

- Docker Engine with the Compose plugin (Docker 29 / Compose v5 verified).
- `make`, `curl`, `bash`.
- Port 80 free on the host, or another port set in `.env` (see [Troubleshooting](#8-troubleshooting)).
- Network access to the UNICHE IdP, `https://idp.uniche-eccch.eu`, from the browser and from the
  backend container. It is a deployed service and is never run locally.
- Network access to the UNICHE Catalogue, `https://catalogue.uniche-eccch.eu`, from the backend
  container. Also a deployed service.
- A UNICHE account, to sign in to the authoring frontend. To see anything there it must manage an
  organisation in the Catalogue or have a project shared with it.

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

Open the experience frontend. It lists the published projects ("Nothing has been published yet"
on a new installation) and, at the bottom, the backend's name and the PostgreSQL version. That
line proves browser → Traefik → backend → database, and that CORS lets this origin through. A red
box instead means the call was blocked or the backend is down; the browser console has the reason.

The authoring frontend shows **Sign in required**; see [Sign in](#5-sign-in) and
[Use the tool](#6-use-the-tool).

### From the command line

```bash
make smoke
```

It checks, through Traefik, that both frontends serve their app shell, that the public ping reaches
the database, that protected routes (identity, organisations, projects, uploads) answer `401`
without a valid token while the public project list answers without one, that the IdP reports the
configured issuer and the Catalogue is reachable, that the API allows both frontend origins (simple request and preflight with an
`Authorization` header), and that an unknown origin is rejected with 403 and no
`Access-Control-Allow-Origin`. It does not sign in.

```bash
make backend-test     # backend tests, in the container
```

The backend tests need neither the live IdP nor the live Catalogue: `TestIdp` signs the tokens and
`StubCatalogue` answers as the Catalogue would. They use the stack's PostgreSQL, in a schema of
their own that is dropped afterwards.

## 5. Sign in

Only the authoring frontend has sign-in; it uses the Keycloak client `ref-implementation-web` of
the realm `uniche` (settings `IDP_*` in `.env`).

1. Open http://uniche-tool-authoring.localhost and click **Sign in**.
2. Log in on the UNICHE IdP page. The browser returns to the app.
3. The header shows your name, and the page lists your organisations. Open **Diagnostics** at the
   bottom: "Token accepted as" is the backend's answer to `GET /me`. It validated your token
   (signature, issuer, expiry, audience) and read your identity from it.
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

## 6. Use the tool

> **This writes to the live Catalogue, under the slug of the real iGuide tool** (`TOOL_SLUG=iguide`
> in `.env`, until the reference implementation has a registry entry of its own). The projects
> listed are real iGuide projects, and a project you create or rename here appears in iGuide and
> in the Portal. Create clearly named test projects and leave the others alone. The tool cannot
> delete a project; that is done in the Portal.

1. **Organisations.** After sign-in the first page lists the organisations you can work in: those
   you manage, and those in which a project was shared with you. With neither, it says "No
   organisation found".
2. **Organisation.** Click one. You see its name, its image if it has one in the Catalogue, and
   its projects of this tool. A manager or member (or platform admin) also sees **New project**: give a
   title and a slug (derived from the title; it cannot be changed later) and optionally a
   description.
3. **Project.** Whoever may edit the project (its curators, its creator while a member, managers
   of the organisation, admins) can edit the **description**, add or remove **assets**, **Rename**
   and upload or remove the **image**. Only a manager of the organisation (or an admin) can
   **Publish**.
   - **Upload asset** opens a popup with two ways to add one. *Upload from your computer*: an
     image (PNG, JPEG or WebP, up to 10 MB), or a 3D model (`.glb`, up to 50 MB) together with a
     thumbnail image for it. *Search in UNICHE Repository*: type a title or creator, press
     Search, and **Import** a result; a copy is added to the project. Try "milkmaid" for an
     image, or choose "3D model" and try "ink bottle".
   - An asset that came from the Repository shows its creator and licence, and an **info icon**
     that opens what the Repository says about it.
   - An asset you uploaded shows an **export icon**: fill in the metadata and it is created at the
     UNICHE Repository. This is a real, shared service and the export cannot be undone from the
     tool; keep test exports private.
   - **Remove** always removes only the project's copy.
4. **Experience.** A published project appears on http://uniche-tool-experience.localhost for
   everyone, without sign-in, with its title, organisation, image, description and assets (with
   the attribution of those that came from the Repository).
   **Unpublish** removes it again.
5. **Deep link.** `http://uniche-tool-authoring.localhost/?project=<uuid>` opens that project,
   through the login page if you are signed out. This is the address the Portal uses.

How it works, and what to know before running it against the live platform:
[docs/catalogue_integration](./docs/catalogue_integration/README.md#things-to-know-before-running-it).

```bash
make catalogue-api-check     # has the Catalogue's API changed since this tool was last adapted to it?
```

It compares the live OpenAPI document with the copy tracked in
`docs/catalogue_integration/catalogue-openapi.json` (needs `python3` on the host).

```bash
make repository-api-check    # the same for the UNICHE Repository's API
```

Its copy is `docs/repository_integration/repository-openapi.yaml`; how the tool uses the
Repository is in [docs/repository_integration](./docs/repository_integration/README.md). A `.env`
from before this integration needs `REPOSITORY_BASE_URL` and `REPOSITORY_OPENAPI_URL` from
`.env.example`; without the first the backend does not start.

### End-to-end test

```bash
cp .env.e2e.example .env.e2e.local     # then fill in two test users; the file is never committed
make e2e
```

`make e2e` drives a headless browser through everything above, against the **live** IdP and
Catalogue: as a manager (or admin) it creates one project named "Ref-impl e2e test" in
`E2E_ORGANISATION`, renames it, sets its image, edits it, publishes it and checks the experience
app; as a second user who manages nothing (a curator of the project) it checks that the
manager-only controls are absent and that the API refuses the same actions with `403`. Which
controls a curator gets follows the Catalogue it talks to: with the role model (projects carry
`permissions`) a curator may rename and change the image, before it they could not. The project is reused on later runs and never
deleted, and no other project is touched. Two things it needs that nothing else here does: Node 20
or newer on the host, and a Chromium (`npx playwright install chromium`, or `E2E_CHROMIUM`).

The second user gets access to the test project through a Catalogue invitation the script issues
and accepts, the first time it runs.

It also imports two assets from the live UNICHE Repository into the test project (a 3D model and
an image), which only reads there. The export is left out, because an exported asset cannot be
deleted again; to include it once, after changing the export:

```bash
E2E_REPOSITORY_EXPORT=1 make e2e                  # leaves one private test asset at the Repository
E2E_SCREENSHOT_DIR=/some/existing/dir make e2e    # saves a picture of each popup
```

## 7. Develop

The source is bind-mounted into the containers; nothing is rebuilt after an edit.

- **Frontends**: save a file under `tool_authoring_frontend/src` or `tool_experience/src`; Vite
  hot-reloads the page.
- **Backend**: devtools restarts the application when `target/classes` changes. Compile from your
  IDE, or run `make backend-compile`. Remote debugging: attach to `localhost:5005`.
- **Database**: `psql -h localhost -p 5432 -U uniche_tool uniche_tool` (credentials from `.env`).
  The schema is created by Liquibase when the backend starts; a change is a new file under
  `tool_authoring_backend/src/main/resources/db/changelog/`.
- **Uploaded files** are in the `tool-assets` volume, mounted in the backend at `/data/assets`.
- **New frontend dependency**: `docker compose exec tool_experience pnpm add <package>`; commit
  `package.json` and `pnpm-lock.yaml`.
- **New backend dependency**: add it to `pom.xml`, then `docker compose restart tool_authoring_backend`.

```bash
make logs                              # follow everything
make logs s=tool_authoring_backend     # one service
make down                              # stop; database and dependency caches survive
make clean                             # stop and drop the volumes too (database and uploads)
make help                              # every target
```

After changing `.env`, run `make up` again.

## 8. Troubleshooting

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
- **"No organisation found" after signing in.** Your account manages no organisation and has no
  project shared with it. Rights are given in the Portal, not here.
- **An organisation shows no projects, though it has some.** The list holds only projects of the
  tool named by `TOOL_SLUG`.
- **"The UNICHE platform is temporarily unavailable" (503).** The backend could not reach the
  Catalogue at `CATALOGUE_BASE_URL`, or it answered with an error. Nothing is shown or changed
  while that lasts; `make smoke` checks the connection.
- **The backend does not start after pulling changes.** A new required variable is missing from
  your `.env`; compare it with `.env.example`.
- **A public call failed in a frontend.** The page's origin must be listed in the backend's
  `CORS_ALLOWED_ORIGINS`, which compose builds from `AUTHORING_HOST`, `EXPERIENCE_HOST` and
  `URL_PORT_SUFFIX`.
- **Files owned by root in the source tree.** `HOST_UID` / `HOST_GID` in `.env` must be your
  `id -u` / `id -g`; `make setup` sets them when it creates `.env`.
