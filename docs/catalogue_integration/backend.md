# Backend integration (Spring Boot)

Design of the Catalogue integration in `tool_authoring_backend`.

**Status: design, not implemented.**

## Configuration

| Variable | Value | Notes |
|---|---|---|
| `CATALOGUE_BASE_URL` | `https://catalogue.uniche-eccch.eu` | required, no default; without `/api/v1` and without a trailing slash |
| `TOOL_SLUG` | `ref-implementation` | required; this tool's slug in the Catalogue's registry |

Both go in `.env.example` and reach the backend through compose. Neither has a default in the
application, for the same reason as the issuer: a backend that silently reads another Catalogue,
or lists another tool's projects, looks healthy while it is wrong.

Nothing is added to the frontends' configuration. The browser does not know the Catalogue's URL.

## The Catalogue client

One component owns every outbound call. It:

- takes the **raw bearer token of the current request** and sends it as `Authorization` on the
  outbound call. The token is already validated by the resource server and is available from the
  security context; it is never logged and never stored;
- sets connect and read timeouts (a few seconds). A slow Catalogue must not hold request threads;
- maps the Catalogue's answer to a small set of outcomes the rest of the code uses:

| Catalogue answers | The backend answers | Notes |
|---|---|---|
| `2xx` | continues | |
| `401` | `401` | the frontend signs in again |
| `403` | `403` | with a message the UI can show |
| `404` | `404` | and a stale companion row is soft-deleted |
| `400`, `409` | the same status | the Catalogue's message is passed on |
| `5xx`, timeout, connection error | `503` | **never** treated as "allowed" |

Failing closed on the last row is the rule that matters most: when the Catalogue cannot be asked,
nobody is authorized.

## Access check

A single entry point, used by every project-scoped route:

```
requireProject(projectId) → project   (or 404 / 401 / 503)
```

It calls `GET /projects/{id}` with the user's token, rejects a project whose `tool.slug` is not
`TOOL_SLUG` as `404`, upserts the companion row and returns the project. A controller that needs a
project calls it first; there is no other way to obtain one, so an endpoint cannot forget the
check.

**Caching.** The result may be cached for a few seconds, keyed by *subject and project id*, to
avoid one Catalogue round trip per request during a burst (a page loading several resources of the
same project). The cache is short on purpose: it is also how long a revoked right keeps working.
`GET /me/authorization` is cached per subject for the `ttlSeconds` the Catalogue returns.

## Routes of the tool backend

All under `/api/v1`, all protected by the rule already in place (a valid token), and each
additionally checked against the Catalogue:

| Route | Does |
|---|---|
| `GET /projects` | the author's projects of this tool (live list) |
| `POST /projects` | create-up; body `{name, slug, orgId, …tool fields}` |
| `GET /projects/{id}` | open: access check, lazy provisioning |
| `PUT /projects/{id}` | rename at the Catalogue and/or update tool fields |
| `DELETE /projects/{id}` | delete at the Catalogue, then locally |
| `GET /organisations/managed` | organisations the author may create projects in, with names |

`/api/v1/public/**` stays anonymous and makes **no** Catalogue call: there is no token to forward.
What it serves comes from the tool's database alone.

## Database

The first real table of the tool: the companion row described in
[project-lifecycle.md](./project-lifecycle.md#companion-rows), with `id` (the Catalogue UUID) as
primary key, `org_id`, `name`, tool fields, `created_at`, `updated_at` and `deleted_at`.

- Writes are upserts on `id` (`INSERT … ON CONFLICT (id) DO UPDATE`), so concurrent opens of the
  same project cannot conflict.
- Reads exclude rows with `deleted_at` set.
- This is where schema migrations enter the project. Liquibase is proposed, as in the Catalogue
  and the platform's other Spring backends.

## What the backend must not do

- **Decide access from the token.** No claim grants anything.
- **Cache a "yes" for long**, or keep serving from the companion table when the Catalogue says
  `404`.
- **Use a service account for a user's action.** That would authorize the tool instead of the
  user, and every user would inherit the tool's rights.
- **Send tool fields to the Catalogue**, or keep an own copy of platform fields as the truth.
- **Expose the Catalogue to the browser** by proxying arbitrary paths. Only the routes above
  exist.

## Tests

No test needs the live Catalogue.

- A stub Catalogue (a local HTTP server, like `TestIdp` for Keycloak) answers the handful of
  endpoints used. Tests assert that the **same token** arrives there as was sent to the backend.
- Access: `200` provisions the row; `404` hides the project and soft-deletes a stale row; a
  project of another tool is `404`; `403` on delete is passed through; a timeout gives `503` and
  provisions nothing.
- The list: union of managed organisations and memberships, filtered by tool, without duplicates.
- The database part runs against a real PostgreSQL (Testcontainers), because the upsert is
  PostgreSQL syntax.
- `make smoke` gains one check that needs no user: `GET /api/v1/projects` without a token answers
  `401`.

Behaviour that needs real rights (a manager creating, a curator being refused) is checked by hand
against the live service; the steps go into QUICKSTART.md with the implementation.
