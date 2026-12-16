# UNICHE Catalogue integration

How a UNICHE tool works with the UNICHE Catalogue: who may do what, which projects exist, and how
the tool keeps its own data in step. The IdP answers "who is this user"
([../idp_integration](../idp_integration/README.md)); the Catalogue answers "what may this user do".

**Status: documentation only.** Nothing described here is implemented in this repository yet.

| Document | Read it to |
|---|---|
| this file | understand the model, the rules and what has to exist before the tool can integrate |
| [catalogue-api.md](./catalogue-api.md) | see the Catalogue endpoints a tool calls and what they return |
| [project-lifecycle.md](./project-lifecycle.md) | follow each flow: open, list, create, rename, delete |
| [backend.md](./backend.md) | design of the integration in `tool_authoring_backend` |
| [frontend.md](./frontend.md) | what the authoring UI shows, and why the experience app is not involved |
| [reconciliation.md](./reconciliation.md) | the background sweep for deletions made elsewhere (later phase) |

## The Catalogue

| | |
|---|---|
| Service | https://catalogue.uniche-eccch.eu |
| API base path | `/api/v1` |
| **API documentation (Swagger UI)** | **https://catalogue.uniche-eccch.eu/swagger-ui/index.html** |
| OpenAPI document (machine-readable) | https://catalogue.uniche-eccch.eu/v3/api-docs |
| Authentication | every endpoint needs `Authorization: Bearer <token>` from the realm `uniche`, with `aud: uniche-platform` |

The Swagger UI is the authoritative, always-current description of the Catalogue API. These
documents explain how a tool *uses* that API; when the two disagree, the Swagger UI is right and
this folder needs an update. To try a call there, click **Authorize** and paste an access token.

The Catalogue is a deployed, shared service. A tool never runs its own and never copies its rules.

## What the Catalogue owns

The Catalogue is the **single source of truth for authorization** on the platform. It owns:

- **organisations**;
- **projects**, each belonging to one organisation and to one authoring tool;
- the **authoring-tool registry** (which tools exist, by slug);
- **manager assignments** (a user manages an organisation) and **project memberships** (a user is
  a curator of a project).

The rule it applies is the same for every tool:

```
allow an action on project P (in organisation O) if
     the user is a platform admin
  OR the user is a manager of O        (a manager is a curator on all projects of O)
  OR the user is a curator of P
```

Some actions are narrower: creating, renaming and deleting a project are for managers of the
organisation and platform admins only. The Catalogue enforces all of this itself.

**A tool never re-implements the rule.** It asks the Catalogue, with the user's own token, and
acts on the answer. None of these rights are in the token.

## The model in five rules

1. **The Catalogue's project UUID is the project id everywhere.** The tool stores its own data in
   *companion rows* keyed by that UUID. There is no id-mapping table and no second identifier.
2. **The user's token is forwarded.** When a signed-in author does something, the backend calls
   the Catalogue with *that author's* bearer token, unchanged. The Catalogue then authorizes the
   real user, so the tool cannot grant more than the user has.
3. **The Catalogue's answer is the access check.** `GET /projects/{id}` returning `200` means the
   user may work on the project; `404` means "no access, or it no longer exists", and the tool
   does not need to know which.
4. **Platform fields live in the Catalogue, tool fields live in the tool.** Name, slug,
   organisation, tool and status belong to the Catalogue. Anything specific to this tool (a
   description, editor state, content) stays in the tool's database and is never pushed up.
5. **The Catalogue never calls a tool.** There are no webhooks. A tool learns about changes by
   asking: on the next access (lazily), and later through a periodic sweep.

## Who talks to the Catalogue

Only **`tool_authoring_backend`**. The browser never calls the Catalogue directly.

```mermaid
flowchart LR
    A[tool_authoring_frontend] -- "Bearer user token" --> B[tool_authoring_backend]
    B -- "same Bearer user token" --> C[UNICHE Catalogue]
    B --> D[(tool_db: companion rows)]
    E[tool_experience] -- "anonymous, /api/v1/public/**" --> B
```

Routing everything through the backend keeps the access check next to the data it protects, lets
the backend provision companion rows as a side effect, and needs no CORS registration of the
tool's origins at the Catalogue. (The Catalogue does not currently allow this tool's origins, so a
direct browser call would be refused; that is fine and intended.)

`tool_experience` is anonymous, and every Catalogue endpoint needs a token, so the experience app
has no path to the Catalogue at all. What the audience sees comes from the tool's own database
through `/api/v1/public/**`.

## Prerequisites

Before any of this can work against the live Catalogue:

1. **The tool is registered in the Catalogue's tool registry**, under a slug. Projects are created
   *for a tool* (`toolSlug` is required and immutable), and the project list is filtered by it.
   There is no API for registering a tool; it is seeded by the Catalogue's maintainers through a
   database migration in the `UNICHEcatalogue` repository (see `091-seed-media-editor.yaml` there
   for the pattern). Proposed slug: **`ref-implementation`**.
2. **A test user with rights**: a manager of at least one organisation, to exercise create, rename
   and delete; ideally also a curator-only user, to see the restricted behaviour.
3. **Outbound HTTPS** from the backend container to `catalogue.uniche-eccch.eu`.

The IdP integration is already in place and is the fourth prerequisite: the tokens the authoring
frontend obtains carry the `uniche-platform` audience the Catalogue requires.

## Phases

| Phase | Content | Needs |
|---|---|---|
| 1 | open with access check and lazy provisioning, project list, create, rename, delete from the tool | the user's token only |
| 2 | background reconciliation of deletions made elsewhere, to reclaim storage | a confidential client `ref-implementation-svc` and a Catalogue endpoint that does not exist yet |

Phase 1 is complete and correct on its own. Phase 2 only reclaims storage sooner; see
[reconciliation.md](./reconciliation.md).

## Open questions

- **Tool slug and registration.** Is `ref-implementation` the slug, and who adds the registry row
  to the live Catalogue? Until it exists, create-up fails and the project list is always empty.
- **Category.** A registry row needs a category from a fixed list (`NARRATIVE`, `SPATIAL`, `XR`,
  `GUIDE`, `PHYGITAL`, `MR`, `HYBRID_3D`, `MEDIA`). Which one fits a reference tool?
- **Platform admins in the project list.** `managedOrganisations` lists assignments; whether it is
  filled for a platform admin who manages nothing explicitly has to be checked against the live
  service. If not, admins get their candidate organisations from `GET /organisations`.
- **What the audience may see.** Which projects are visible in `tool_experience` is a tool-local
  decision (a "published" flag on the companion row is the obvious shape) and is not part of the
  Catalogue contract.

## Source

Distilled from the UNICHE Authoring Tool integration reference
(`UNICHEauthoringToolReferenceImplementation`, sections 1 and 4 to 10) and checked against the live
OpenAPI document of the Catalogue.
