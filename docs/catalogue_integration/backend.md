# Backend integration (Spring Boot)

The Catalogue integration in `tool_authoring_backend`.

**Status: implemented** (phase 1). The reconciliation sweep is not
([reconciliation.md](./reconciliation.md)), and neither is deleting a project from the tool.

For the module layout and what each module would be in another language, see
[../architecture.md](../architecture.md).

## Configuration

| Variable | Value | Notes |
|---|---|---|
| `CATALOGUE_BASE_URL` | `https://catalogue.uniche-eccch.eu` | required, no default; without `/api/v1` and without a trailing slash |
| `TOOL_SLUG` | `iguide` | required, no default; this tool's slug in the Catalogue's registry |
| `ASSET_MAX_BYTES` | `10485760` | largest accepted image |
| `ASSET_MAX_PER_PROJECT` | `50` | assets one project may hold |

They are in `.env.example` and reach the backend through `compose.yaml`. The first two have no
default in the application, for the same reason as the issuer: a backend that silently reads
another Catalogue, or lists another tool's projects, looks healthy while it is wrong.

> **`TOOL_SLUG=iguide` is the slug of the real iGuide tool.** The reference implementation has no
> registry entry of its own yet. With this value it lists the real iGuide projects, and what it
> creates or renames shows up in iGuide and in the Portal. Change the value when the reference
> implementation is registered.

Nothing is added to the frontends' configuration. The browser does not know the Catalogue's URL.

## The Catalogue client (`platform/catalogue`)

`CatalogueClient` is the interface the rest of the code uses; `HttpCatalogueClient` is the one
place that makes outbound calls. It:

- takes the **raw bearer token of the current request** (`CurrentUser.rawToken()`) and sends it as
  `Authorization`. The token was already validated by the resource server; it is never logged and
  never stored;
- has a 3 second connect and a 10 second read timeout, so a slow Catalogue cannot hold request
  threads;
- maps the Catalogue's answer to what the tool answers:

| Catalogue answers | The backend answers | Notes |
|---|---|---|
| `2xx` | continues | |
| `401` | `401` | the frontend signs in again |
| `403` | `403` | with the Catalogue's message |
| `404` | `404` | see "Access check" for what happens to a companion row |
| `400`, `409`, `413`, `415`, `422` | the same status | the Catalogue's message is passed on |
| anything else, timeout, connection error | `503` `CATALOGUE_UNAVAILABLE` | **never** treated as "allowed" |

Failing closed on the last row is the rule that matters most: when the Catalogue cannot be asked,
nobody is authorized and nothing is provisioned.

## Access check (`platform/access`)

`ProjectAccess` is the single way a controller obtains a project:

| Method | Answers | Used by |
|---|---|---|
| `requireProject(id)` | the project, or `404` / `401` / `503` | every read |
| `requireWritable(id)` | the same, `409 PROJECT_ARCHIVED` for an archived project, and `403` without the edit right (`permissions.edit`; absent from an older Catalogue = allowed, as before) | every change |
| `requireManager(id)` | the same, and `403` unless the user manages the organisation (never just a member or curator) | publication |

`requireProject` calls `GET /projects/{id}` with the user's token, answers `404` for a project
whose `tool.slug` is not `TOOL_SLUG`, upserts the companion row and returns both. There is no other
way to get a project, so an endpoint cannot forget the check.

**Who may retire a row.** The Catalogue's `404` means "no access *or* gone" and does not say
which. A companion row is therefore soft-deleted on a `404` **only when the asker manages the
row's organisation** (or is a platform admin): for them, "no access" is impossible, so the project
is gone. For anyone else the `404` is passed on and the row is left alone. Without this rule, any
signed-in user could unpublish someone's project by requesting its id.

**`Permissions`** answers "does this user manage this organisation" from `GET /me/authorization`
(`platformAdmin`, or the organisation in `managedOrganisations`). It is the one rule the tool
evaluates itself, and only for things the Catalogue cannot check because they exist only in the
tool (the `published` flag). It reads Catalogue data, never a token claim.

**Caching.** A successful access check is cached for 5 seconds per *subject and project*, so a
page that loads a project, its image and its assets costs one Catalogue round trip, not five.
`/me/authorization` is cached per subject for the `ttlSeconds` the Catalogue returns, at most a
minute. Both are also how long a revoked right keeps working, which is why they are short. A
change made through this backend drops the cached entry at once.

## Routes of the tool backend

All under `/api/v1`. Everything outside `/public` needs a valid token and is then checked against
the Catalogue.

| Route | Does | Who |
|---|---|---|
| `GET /organisations` | the organisations the user can work in | any user |
| `GET /organisations/{orgId}` | name, `hasImage`, `canManage`, `canCreateProject` | anyone who can see it |
| `GET /organisations/{orgId}/image` | the organisation's image, from the Catalogue | anyone who can see it |
| `GET /organisations/{orgId}/projects` | its projects of this tool, with the tool's fields | anyone who can see it |
| `POST /organisations/{orgId}/projects` | create-up `{name, slug, description}` | manager, member, admin |
| `GET /projects/{id}` | open: access check, lazy provisioning | anyone with access |
| `PUT /projects/{id}/title` | rename in the Catalogue `{name}` | whoever may edit the project |
| `PUT /projects/{id}/description` | tool field `{description}` | whoever may edit the project |
| `PUT /projects/{id}/publication` | tool field `{published}` | manager of the organisation, admin (checked by the tool) |
| `GET /projects/{id}/image` | the project image, from the Catalogue | anyone with access |
| `POST`, `DELETE /projects/{id}/image` | set or remove it in the Catalogue | whoever may edit the project |
| `GET`, `POST /projects/{id}/assets` | list, upload (multipart part `file`) | anyone with access |
| `GET /projects/{id}/assets/{assetId}/content` | the bytes | anyone with access |
| `DELETE /projects/{id}/assets/{assetId}` | remove | anyone with access |
| `GET /public/projects` | published projects | anonymous |
| `GET /public/projects/{id}` | one published project with its assets | anonymous |
| `GET /public/projects/{id}/image` | the public copy of its image | anonymous |
| `GET /public/projects/{id}/assets/{assetId}/content` | the bytes of one of its assets | anonymous |

"Whoever may edit the project" means managers of the organisation, its curators, its creator while
a member, and admins; for rows that go to the Catalogue it is the Catalogue's decision: the backend
forwards the call and passes a `403` on. Project responses carry `canManage` (manager or admin),
`canEditDetails` (title and image) and `canPublish` as hints for the UI. Each kind of change has its own route because each has a
different owner and a different rule; one `PUT /projects/{id}` would have to split the body and
could half-succeed.

Errors have one shape, `{"code": "…", "message": "…"}`.

### Images are proxied, not linked

The Catalogue needs a token on every endpoint, images included, and does not allow this tool's
origins. The backend therefore fetches organisation and project images with the user's token and
streams them. The browser cannot put a token on an `<img src>`, so the authoring frontend fetches
the bytes and shows them through an object URL ([frontend.md](./frontend.md)).

### Publication and the public snapshot

`/public/**` has no token to forward and makes **no Catalogue call**. Whether a project is public
is the tool's own flag, `published`, on the companion row.

A published project still shows three things the Catalogue owns: its title, the name of its
organisation, and its image. The title is already on the companion row. For the other two the tool
keeps a **public snapshot**: the organisation name in the row and a copy of the image in the
tool's storage (`public/{projectId}`). The snapshot is written when a manager publishes, rewritten
when a title or image change goes through this backend, refreshed when an author opens a published
project that changed in the Catalogue since, and dropped on unpublish.

A change made elsewhere (a rename in the Portal) reaches the public view the next time an author
opens the project. A project deleted elsewhere leaves the public view when a manager next lists
the organisation or opens it. Closing those windows is the job of the
[reconciliation sweep](./reconciliation.md).

## Database

Liquibase, `src/main/resources/db/changelog/`.

- **`project`**, the companion row: `id` (the Catalogue UUID, primary key), `org_id`, `name`,
  `slug`, `status` (copies; the Catalogue's values win), `description`, `published` (tool fields),
  the public snapshot (`public_org_name`, `public_image_key`, `public_image_content_type`,
  `public_synced_at`), `created_at`, `updated_at`, `deleted_at`.
- **`project_asset`**: `id`, `project_id`, `storage_key`, `original_filename`, `content_type`,
  `size_bytes`, `created_by` (the subject), `created_at`.

Writes of a companion row are upserts on `id` (`INSERT … ON CONFLICT (id) DO UPDATE`), so
concurrent opens of the same project cannot conflict. Reads exclude rows with `deleted_at` set.
An upsert of a row that was soft-deleted revives it: the Catalogue shows the project again (an
admin restored it).

## Uploads (`storage`, `asset`)

- Bytes go through the `FileStorage` interface (`save`, `load`, `delete` by key). The
  implementation writes to a directory, the `tool-assets` volume at `/data/assets`. Replacing it
  with object storage touches that one class.
- Keys are built by the backend from UUIDs (`projects/{projectId}/{assetId}`), never from anything
  the user sent, so a file name cannot escape the directory.
- Accepted: PNG, JPEG and WebP, the same as the Catalogue. The type is read from the **first bytes
  of the file**; the `Content-Type` the browser sent is ignored. The stored type is the detected
  one, and files are served with `X-Content-Type-Options: nosniff`.
- The original file name is kept for display only, without any path.

## What the backend must not do

- **Decide access from the token.** No claim grants anything.
- **Cache a "yes" for long**, or keep serving a project to authors when the Catalogue says `404`.
- **Use a service account for a user's action.** That would authorize the tool instead of the
  user, and every user would inherit the tool's rights.
- **Send tool fields to the Catalogue**, or treat its own copy of platform fields as the truth.
- **Expose the Catalogue to the browser** by proxying arbitrary paths. Only the routes above
  exist.
- **Call the Catalogue on a public route.**

## Tests

No test needs the live Catalogue or the live IdP.

- `StubCatalogue` is a local HTTP server that answers the endpoints the tool uses and applies the
  platform rule (admin, manager, member, curator) to the token's subject, as `TestIdp` stands in
  for Keycloak. It records the `Authorization` headers it receives. With `legacy` set it answers
  like a Catalogue older than the role model.
- `ToolFlowTest` runs the whole backend against both: the **same token** arrives at the Catalogue;
  the list is filtered by tool; opening provisions the row; a project of another tool is `404`; a
  stranger's `404` retires nothing and a manager's does; create-up adds `toolSlug`; a curator's
  view is unchanged and they may rename and change the image but not create or publish; a member
  creates and edits their projects but never publishes, and their partial list (or departure)
  retires nothing; roles are judged per organisation; against an older Catalogue the previous
  behaviour holds; public routes make no Catalogue call; an
  unpublished project is not public; uploads that are not images are refused; a failing Catalogue
  gives `503` and provisions nothing; an archived project is read-only.
- The database is the real PostgreSQL of the stack, in a schema created for the run and dropped
  afterwards (the SQL is PostgreSQL's). The test therefore runs with `make backend-test`, inside
  the backend container, and is skipped where `DB_URL` is not set.
- `make smoke` checks, without a user, that the project routes need a token and the public ones
  do not.
- `make e2e` drives a real browser against the live IdP and Catalogue with two test users
  (QUICKSTART.md, "End-to-end test").
