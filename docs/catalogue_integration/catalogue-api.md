# Catalogue API used by a tool

The Catalogue endpoints a tool calls, as they are in the live service. The complete and current
reference is the Swagger UI:

**https://catalogue.uniche-eccch.eu/swagger-ui/index.html**

(OpenAPI document: https://catalogue.uniche-eccch.eu/v3/api-docs.) This page is a reading guide
for a tool developer, not a replacement.

**Status: documentation only.**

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
| `GET /me/authorization` | any user | what the caller manages and is a curator of |
| `GET /organisations` | any user | organisations visible to the caller; gives names for ids |
| `GET /organisations/{orgId}/projects` | any user | projects of an organisation the caller can see |
| `GET /projects/{projectId}` | any user | fetch one project; doubles as the access check |
| `POST /organisations/{orgId}/projects` | manager of the organisation, admin | create a project |
| `PUT /projects/{projectId}` | manager of the organisation, admin | rename a project |
| `DELETE /projects/{projectId}` | manager of the organisation, admin | soft-delete a project |
| `GET /projects/{projectId}/access?subject=` | user or service | point check for another subject |
| `GET /tools/{slug}` | any user | the registry entry of a tool |

The Catalogue has more (invitations, managers, branding images, restore). Those are the Portal's
business; a tool does not need them.

### `GET /me/authorization`

```json
{
  "subject": "3f2c1d7e-…",
  "platformAdmin": false,
  "managedOrganisations": ["<orgId>", "…"],
  "projectMemberships": [{ "projectId": "<uuid>", "orgId": "<uuid>", "role": "CURATOR" }],
  "etag": "…",
  "ttlSeconds": 45
}
```

- `managedOrganisations`: organisations the caller manages. Managing an organisation implies
  curator rights on all its projects; those projects are *not* repeated in `projectMemberships`.
- `projectMemberships`: projects the caller was given individually. `CURATOR` is the only role.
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
  "tool": { "id": "<uuid>", "slug": "ref-implementation", "name": "…", "category": "…",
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
organisation for a manager, only their own for a curator.

### `POST /organisations/{orgId}/projects`

```json
{ "name": "Roman baths tour", "slug": "roman-baths-tour", "toolSlug": "ref-implementation" }
```

- All three fields are required. `name` is at most 200 characters; `slug` matches
  `[a-z0-9][a-z0-9-]{1,62}`.
- `toolSlug` must name a registered tool. It and `slug` are immutable afterwards.
- `201` with the project, whose `id` is the canonical UUID. `403` when the caller does not manage
  the organisation. A slug already in use among live projects is refused.
- There is no description field. Descriptions and any other tool data stay in the tool.

### `PUT /projects/{projectId}`

```json
{ "name": "Roman baths, evening tour" }
```

Changes the name only. Managers of the organisation and admins; `403` for a curator.

### `DELETE /projects/{projectId}`

Soft-deletes the project: `204`. Managers of the organisation and admins; `403` for a curator.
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
| `403` | the user is known but may not do this (for example a curator deleting). Answer `403` and say so in the UI. |
| `404` | no access or gone. Answer `404`, and treat a local row for that id as stale. |
| `409`, `400` | the request was refused (slug taken, invalid name). Pass the message on. |
| `5xx`, timeout | the Catalogue is unavailable. Answer `502` or `503`; never fall back to "allowed". |

## Not available yet

`GET /tools/{slug}/projects`, a tool-scoped project list for a service account, is described in the
platform's integration reference as a later addition. It is **not** in the live API today. Only
[reconciliation.md](./reconciliation.md) depends on it.
