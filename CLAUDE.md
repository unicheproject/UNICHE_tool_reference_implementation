# UNICHE tool reference implementation

Template monorepo for UNICHE tools. Read README.md for the components and QUICKSTART.md for how to
run and test; keep both current when a command, variable, hostname or port changes.

## Commands

- `make up` / `make down` / `make clean`: start (build, wait for health), stop, stop and drop volumes.
- `make smoke`: URL and CORS checks against the running stack. Run it after any change to compose,
  routing, CORS or the ping endpoint.
- `make backend-test`: backend tests, inside the backend container (they use the stack's
  PostgreSQL in a throwaway schema, so the stack must be up).
- `make e2e`: browser test against the live IdP and Catalogue; needs `.env.e2e.local` and Node on
  the host. It writes to the live Catalogue: one reused test project, nothing else. It only reads
  from the live Repository; `E2E_REPOSITORY_EXPORT=1 make e2e` also exports, which leaves an
  asset there that cannot be deleted, so do that only when the export itself changed. Run it
  after a change to a flow, not routinely.
- `make catalogue-api-check` / `make repository-api-check`: has a platform API changed since the
  tracked copy in `docs/` was taken.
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
- Only `tool_authoring_frontend` signs users in (Keycloak client `ref-implementation-web`).
  `tool_experience` is anonymous: no OIDC library, no token, public backend endpoints only.
- Backend API routes live under `/api/v1` and are protected unless declared public. The only
  anonymous prefix is `/api/v1/public/`; every endpoint `tool_experience` calls goes there.
- The backend is a resource server only: no Keycloak client, no secret, no session. Its issuer is
  derived in `compose.yaml` from the same `IDP_URL` and `IDP_REALM` the authoring frontend gets;
  never configure the two sides separately.
- Tokens stay in memory in the browser, never in web storage.
- Backend security tests use `TestIdp` (local key and JWKS) and the real decoder; they must not
  need the live IdP. Likewise `StubCatalogue` stands in for the Catalogue and `StubRepository`
  for the Repository.

## Architecture

`docs/architecture.md` is the map; keep it current when a module is added or its job changes.

- Two layers. Platform (`platform/security`, `platform/catalogue`, `platform/access` in the
  backend; `src/platform/` in the authoring frontend) is the same for every UNICHE tool. Tool
  (`organisation`, `project`, `asset`, `storage`, `publicapi`; `src/api`, `src/views`) is what a
  real tool replaces. The tool layer depends on the platform layer, never the reverse.
- Only `HttpCatalogueClient` calls the Catalogue, always with the current user's token. Anything
  but a clear answer becomes `503`; a failure never grants access.
- A controller obtains a project only through `ProjectAccess` (`requireProject`,
  `requireWritable`, `requireManager`). No project-scoped route skips it.
- Roles come from the Catalogue: Organisation Manager, Organisation Member, Project Curator, and
  platform admin. `canManage` (`managedOrganisations`) means manager or admin and is the only
  basis for publication and for retiring rows; never widen it to members (their lists are
  partial). Edit rights come from the Catalogue's per-project `permissions.edit`. The Catalogue
  has no publish permission.
- The Catalogue project UUID is the primary key of `project`. Title and image are changed at the
  Catalogue; description, assets and `published` are the tool's.
- A Catalogue `404` soft-deletes a companion row only when the asker manages the row's
  organisation. Never make that unconditional: any user could then unpublish any project.
- `/api/v1/public/**` makes no Catalogue call and serves published projects only, from the tool's
  own data (the public snapshot).
- Uploads: type detected from the bytes, storage keys built from UUIDs, bytes behind `FileStorage`.
- In the frontends only `platform/http.ts` (authoring) and `api.ts` (experience) call `fetch`.
  Views go through `src/api/*`. Protected images use `AuthedImage`.
- Only `HttpRepositoryClient` calls the Repository, with the current user's token, and it builds
  every URL from `REPOSITORY_BASE_URL` and an id; never follow a `url` or `uploadUrl` from a
  response. The frontends never call the Repository.
- A project asset is a local copy. Its link to the Repository and its attribution are columns of
  `project_asset`; `DELETE` of an asset makes no Repository call. Repository routes sit under a
  project and go through `ProjectAccess` like the rest.
- What kinds of file the tool accepts is the table in `AssetKinds`; nothing else lists types.
  The frontend's popups for the Repository live in `src/platform/repository/` and take ids and
  events, never the tool's own types.
- `TOOL_SLUG=iguide` is the real iGuide tool. Never create, rename or otherwise change projects in
  the live Catalogue except the e2e test project ("Ref-impl e2e test").
- Test credentials live only in `.env.e2e.local` (ignored). Never put them in a tracked file, a
  commit message or a log.
- The code is a template for other stacks: comment the why of each module and rule, and keep
  framework cleverness out of the way.

## Documentation

- `docs/architecture.md` describes the layers and modules, with a porting checklist.
- `docs/<integration>/` holds one folder per platform integration (`docs/idp_integration` for the
  UNICHE IdP). Each document states whether it describes implemented behaviour or a design; update
  that status line when the implementation lands.
- The IdP documents stay free of Catalogue topics; those live in `docs/catalogue_integration`.
- `docs/catalogue_integration/catalogue-openapi.json` is a tracked copy of the Catalogue's OpenAPI
  document. `make catalogue-api-check` diffs it against the live one; run it before working on
  the Catalogue integration. Update the copy (`make catalogue-api-update`) only in the commit that
  adapts code and docs to the change. Never edit the file by hand.
- `docs/repository_integration/` covers the UNICHE Repository (implemented; editing a Repository
  asset is still a design). Its tracked copy of the Repository's OpenAPI document is
  `repository-openapi.yaml`, with the same rules:
  `make repository-api-check`, `make repository-api-update`, never edited by hand. The reference
  is https://ai-gateway.uniche-eccch.eu/docs?urls.primaryName=UNICHE+Repository.
- The Repository is live and shared, with no test instance. Never delete or edit assets there
  that this work did not create; create test assets as `private` with a title that says so. The
  tool itself never deletes at the Repository: removing a project asset is local only.
- The Catalogue's API reference is https://catalogue.uniche-eccch.eu/swagger-ui/index.html
  (OpenAPI at `/v3/api-docs`). Check endpoint shapes there before changing the Catalogue docs or
  code; it wins over anything written in this repository.

## Commits

- Commit messages never carry AI attribution: no `Co-Authored-By` trailer and no "Generated with"
  line. This applies to pull request descriptions too.
- Commit after a major task is complete and verified; keep the message about why, not only what.
