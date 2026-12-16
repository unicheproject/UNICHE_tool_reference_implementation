# QUICKSTART

How to bring the whole stack up on a dev box and check that it works. Keep this file current: a
change to a command, an environment variable, a hostname or a port updates it in the same change.

## 1. Prerequisites

- Docker Engine with the Compose plugin (Docker 29 / Compose v5 verified).
- `make`, `curl`, `bash`.
- Port 80 free on the host, or another port set in `.env` (see [Troubleshooting](#6-troubleshooting)).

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
| Authoring API (`tool_authoring_backend`) | http://uniche-tool-authoring-api.localhost/api/v1/ping |
| API health | http://uniche-tool-authoring-api.localhost/actuator/health |
| Traefik dashboard (dev only) | http://traefik.localhost/dashboard/ |

`*.localhost` resolves to loopback in browsers and in curl, so `/etc/hosts` needs no entry.

## 4. Test

### In the browser

Open the two frontend URLs. Each page calls `GET /api/v1/ping` on the API when it loads and shows a
green **Backend answered** box with the service name, the server time and the PostgreSQL version.
That one box proves browser → Traefik → backend → database, and that CORS lets this origin through.
A red **Call failed** box means the call was blocked or the backend is down; the browser console
has the reason.

### From the command line

```bash
make smoke
```

It checks, through Traefik, that both frontends serve their app shell, that the ping reaches the
database, that the API allows both frontend origins (simple request and preflight with an
`Authorization` header), and that an unknown origin is rejected with 403 and no
`Access-Control-Allow-Origin`.

```bash
make backend-test     # backend tests (CORS rules), inside the backend container
```

## 5. Develop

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

## 6. Troubleshooting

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
- **Call failed in a frontend.** The page's origin must be listed in the backend's
  `CORS_ALLOWED_ORIGINS`, which compose builds from `AUTHORING_HOST`, `EXPERIENCE_HOST` and
  `URL_PORT_SUFFIX`.
- **Files owned by root in the source tree.** `HOST_UID` / `HOST_GID` in `.env` must be your
  `id -u` / `id -g`; `make setup` sets them when it creates `.env`.
