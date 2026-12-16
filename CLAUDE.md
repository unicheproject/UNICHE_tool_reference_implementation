# UNICHE tool reference implementation

Template monorepo for UNICHE tools. Read README.md for the components and QUICKSTART.md for how to
run and test; keep both current when a command, variable, hostname or port changes.

## Commands

- `make up` / `make down` / `make clean`: start (build, wait for health), stop, stop and drop volumes.
- `make smoke`: URL and CORS checks against the running stack. Run it after any change to compose,
  routing, CORS or the ping endpoint.
- `make backend-test`: backend tests, inside the backend container.
- `make backend-compile`: recompile so that devtools restarts the backend.
- Frontend type-check and build: `docker compose exec tool_experience pnpm build` (same for
  `tool_authoring_frontend`); delete the resulting `dist/`.

## Conventions

- Everything runs in containers. The dev images hold only a toolchain; source is bind-mounted and
  the containers run as `HOST_UID:HOST_GID`.
- `compose.yaml` holds topology only. Anything specific to local development (build targets, bind
  mounts, published debug ports, the Traefik dashboard) goes in `compose.override.yaml`. Production
  images and `compose.prod.yaml` arrive with CI.
- Traefik is the only service that publishes a port. Its static configuration is environment
  variables, never `command` flags: Traefik reads one or the other, and an override file can only
  merge environment.
- Public hostnames use hyphens, never underscores (`java.net.URI.getHost()` returns null for an
  underscore). Compose service and directory names keep their underscores.
- Configuration comes from `.env`; a new variable is added to `.env.example` with a comment.
  Required backend settings have no defaults: the application must refuse to start without them.
- CORS lives in the backend (`CorsConfig`), driven by `CORS_ALLOWED_ORIGINS`; exact origins, no
  wildcard.
- The two frontends are kept structurally alike and independent (no shared workspace package).
- Only `tool_authoring_frontend` signs users in (Keycloak client `ref-implementation`).
  `tool_experience` is anonymous: no OIDC library, no token, public backend endpoints only.
- Backend API routes live under `/api/v1`.

## Documentation

- `docs/<integration>/` holds one folder per platform integration (`docs/idp_integration` for the
  UNICHE IdP). Each document states whether it describes implemented behaviour or a design; update
  that status line when the implementation lands.
- The IdP documents stay free of Catalogue topics; those get their own folder.

## Commits

- Commit messages never carry AI attribution: no `Co-Authored-By` trailer and no "Generated with"
  line. This applies to pull request descriptions too.
- Commit after a major task is complete and verified; keep the message about why, not only what.
