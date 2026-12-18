# Catalogue API used by a tool

The Catalogue endpoints a tool calls, as they are in the live service. The complete and current
reference is the Swagger UI:

**https://catalogue.uniche-eccch.eu/swagger-ui/index.html**

(OpenAPI document: https://catalogue.uniche-eccch.eu/v3/api-docs; the copy this page was checked
against is [catalogue-openapi.json](./catalogue-openapi.json), and `make catalogue-api-check` says
whether the live API has moved on.) This page is a reading guide for a tool developer, not a
replacement.

**Status: reference.** The "Used for" column says what this tool does with each endpoint; one it
does not call is marked.

## Calling convention

- Base URL `https://catalogue.uniche-eccch.eu`, all paths under `/api/v1`.
- Every request carries `Authorization: Bearer <access token>`. The token must come from the realm
  `uniche` and have `aud` containing `uniche-platform`. Without a token the answer is `401`.
- For everything a signed-in user triggers, the token is **that user's token**, forwarded as
  received.
- Ids are UUIDs, as strings.
- The first valid call of a new user creates that user in the Catalogue. That grants nothing: a
  user without assignments sees no organisations and no projects.

## Endpoints

| Endpoint | Who may call | Used for |
|---|---|---|
| `GET /me/authorization` | any user | whether the caller manages an organisation (`canManage`, publication) or may create projects in it (`canCreateProject`) |
| `GET /organisations` | any user | the organisations to choose from |
| `GET /organisations/{orgId}` | anyone who can see it | its name and `hasImage` |
| `GET /organisations/{orgId}/image` | anyone who can see it | its image |
| `GET /organisations/{orgId}/projects` | anyone who can see it | the project list |
| `GET /projects/{projectId}` | anyone with access | fetch one project; doubles as the access check |
| `POST /organisations/{orgId}/projects` | manager or member of the organisation, admin | create a project (the Catalogue records the creator) |
| `PUT /projects/{projectId}` | whoever may edit the project (`permissions.edit`) | rename a project |
| `GET /projects/{projectId}/image` | anyone with access | the project's image |
| `POST`, `DELETE /projects/{projectId}/image` | whoever may edit the project | set, remove the image |
| `DELETE /projects/{projectId}` | manager of the organisation, admin (never the creator) | soft-delete a project (*not called by this tool*) |
| `GET /projects/{projectId}/access?subject=` | user or service | point check for another subject (*not called*) |
| `GET /tools/{slug}` | any user | the registry entry of a tool (*not called*) |

The Catalogue has more (invitations, members, managers, restore). Those are the Portal's
business; a tool does not need them.

### `GET /me/authorization`

```json
{
  "subject": "3f2c1d7e-…",
  "platformAdmin": false,
  "managedOrganisations": ["<orgId>", "…"],
  "projectMemberships": [{ "projectId": "<uuid>", "orgId": "<uuid>", "role": "CURATOR" }],
  "memberOrganisations": ["<orgId>", "…"],
  "createdProjects": [{ "projectId": "<uuid>", "orgId": "<uuid>" }],
  "etag": "…",
  "ttlSeconds": 45
}
```

- `managedOrganisations`: organisations the caller **manages**. A manager sees and manages every
  project there; those projects are *not* repeated in `projectMemberships`. Only this field means
  "manager": publication and retiring rows depend on it.
- `projectMemberships`: projects the caller curates. `CURATOR` is the only project role.
- `memberOrganisations`: organisations the caller is a **member** of: they may create projects
  there and see only the ones they created or curate. Never treat it as management.
- `createdProjects`: projects the caller created and still has creator rights on.
- `memberOrganisations` and `createdProjects` are absent from a Catalogue older than the role
  model; read them as empty.
- The response is cacheable for `ttlSeconds`, and the endpoint accepts `If-None-Match` with the
  `etag` to answer `304` when nothing changed.

### `GET /projects/{projectId}`

```json
{
  "id": "<uuid>",
  "orgId": "<uuid>",
  "name": "Roman baths tour",
  "slug": "roman-baths-tour",
  "status": "ACTIVE",
  "hasImage": false,
  "tool": { "id": "<uuid>", "slug": "iguide", "name": "…", "category": "…",
            "baseUrl": "…", "runtimeApiUrl": "…", "status": "ACTIVE" },
  "createdAt": "2026-12-16T10:00:00Z",
  "updatedAt": "2026-12-16T10:00:00Z"
}
```

- `200`: the caller may act on the project.
- `404`: the caller has no access **or** the project does not exist or was deleted. The two cases
  are deliberately indistinguishable.
- `status` is `ACTIVE` or `ARCHIVED`.
- `tool.slug` says which tool the project belongs to. A project of another tool is not this
  tool's to open, even when the user has access to it.

`GET /organisations/{orgId}/projects` returns an array of the same object: all projects of the
organisation for a manager; for anyone else only the ones they curate or created (a partial list).

Each project also carries `createdBy` (the creator's user id, null when unknown) and
`permissions` for the caller: `{ "edit": true, "delete": false, "inviteCurators": false }`. `edit`
covers the title, the image and the content in the tool. Absent from an older Catalogue.

### `POST /organisations/{orgId}/projects`

```json
{ "name": "Roman baths tour", "slug": "roman-baths-tour", "toolSlug": "iguide" }
```

- All three fields are required. `name` is at most 200 characters; `slug` matches
  `[a-z0-9][a-z0-9-]{1,62}`.
- `toolSlug` must name a registered tool. It and `slug` are immutable afterwards.
- `201` with the project, whose `id` is the canonical UUID; the caller is recorded as its creator.
  `403` when the caller is neither a manager nor a member of the organisation. A slug already in
  use among live projects is refused.
- There is no description field. Descriptions and any other tool data stay in the tool.

### `PUT /projects/{projectId}`

```json
{ "name": "Roman baths, evening tour" }
```

Changes the name only. Whoever may edit the project (managers of the organisation, its curators,
its creator while a member, admins); `403` for anyone else.

### Images

`GET /organisations/{orgId}/image` and `GET /projects/{projectId}/image` answer the bytes with
their content type, or `404` when there is none (`hasImage` on the organisation or project says
so beforehand). `POST /projects/{projectId}/image` takes a multipart form with one part named
`file`, accepts PNG, JPEG and WebP, and answers the project; `DELETE` removes the image. Like
every endpoint they need a token, so a browser cannot load them with a plain `<img>`; the tool
backend proxies them.

### `DELETE /projects/{projectId}`

Soft-deletes the project: `204`. Managers of the organisation and admins; `403` for a curator or
for the member who created it.
Afterwards `GET /projects/{projectId}` answers `404` for everyone. Only a platform admin can
restore it, in the Portal.

### `GET /projects/{projectId}/access?subject={sub}`

```json
{ "allowed": true, "reason": "…" }
```

Asks whether *another* subject may act on a project. A tool does not need it in normal operation,
because forwarding the user's token already checks the user. It becomes useful when no user is
present ([reconciliation.md](./reconciliation.md)).

## Status codes a tool must handle

| Code | Meaning for the tool |
|---|---|
| `200`, `201`, `204` | proceed |
| `401` | the forwarded token was not accepted: expired, or wrong issuer or audience. Answer `401` so the frontend signs in again. |
| `403` | the user is known but may not do this (for example a curator or a member deleting). Answer `403` and say so in the UI. |
| `404` | no access or gone. Answer `404`, and treat a local row for that id as stale. |
| `409`, `400`, `413`, `415`, `422` | the request was refused (slug taken, invalid name, unsupported image). Pass the message on. |
| `5xx`, timeout | the Catalogue is unavailable. Answer `503`; never fall back to "allowed". |

Errors come as `{"code", "message", "correlationId", "details"}`; the tool passes `message` on.

## Not available yet

`GET /tools/{slug}/projects`, a tool-scoped project list for a service account, is described in the
platform's integration reference as a later addition. It is **not** in the live API today. Only
[reconciliation.md](./reconciliation.md) depends on it.
