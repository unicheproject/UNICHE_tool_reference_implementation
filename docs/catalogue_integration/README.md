# UNICHE Catalogue integration

How a UNICHE tool works with the UNICHE Catalogue: who may do what, which projects exist, and how
the tool keeps its own data in step. The IdP answers "who is this user"
([../idp_integration](../idp_integration/README.md)); the Catalogue answers "what may this user do".

**Status: implemented** (phase 1: organisations, project list, open, create, rename, image,
publication). Deleting a project from the tool and the reconciliation sweep are designs.

| Document | Read it to |
|---|---|
| this file | understand the model, the rules and what has to exist before the tool can integrate |
| [catalogue-api.md](./catalogue-api.md) | see the Catalogue endpoints a tool calls and what they return |
| [project-lifecycle.md](./project-lifecycle.md) | follow each flow: choose an organisation, list, open, create, change |
| [backend.md](./backend.md) | the integration in `tool_authoring_backend`: client, access check, routes, database |
| [frontend.md](./frontend.md) | what the authoring UI shows, and why the experience app is not involved |
| [reconciliation.md](./reconciliation.md) | the background sweep for deletions made elsewhere (later phase) |
| [catalogue-openapi.json](./catalogue-openapi.json) | the Catalogue's OpenAPI document as it was when this integration was last checked against it |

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

### Following changes of the API

[`catalogue-openapi.json`](./catalogue-openapi.json) is a tracked copy of the OpenAPI document,
stored with sorted keys so that a diff shows real changes only. It records which version of the
API this integration was written and tested against.

```bash
make catalogue-api-check     # compares the live document with the copy; prints the diff, exits 1 on a change
make catalogue-api-update    # replaces the copy with the live document
```

When the check reports a change: read the diff for the endpoints this tool calls
([catalogue-api.md](./catalogue-api.md#endpoints)), adapt `platform/catalogue` (models, client),
`StubCatalogue` and these documents, run `make backend-test` and `make e2e`, then update the copy
and commit it **in the same commit** as the adaptation. A change that touches only endpoints the
tool does not call needs just the updated copy. Run the check before starting work on the
integration and whenever the Catalogue announces a release.

## What the Catalogue owns

The Catalogue is the **single source of truth for authorization** on the platform. It owns:

- **organisations**;
- **projects**, each belonging to one organisation and to one authoring tool;
- the **authoring-tool registry** (which tools exist, by slug);
- the **roles**: Organisation Manager and Organisation Member (on an organisation), Project
  Curator (on one project), plus platform admins.

The rule it applies is the same for every tool, judged against the target project P and its
organisation O (one person can hold different roles in different places):

| | admin | manager of O | member of O | curator of P |
|---|:-:|:-:|:-:|:-:|
| see and edit P (title, image, content in the tool) | ✓ | ✓ all projects of O | only if they created P | ✓ |
| create a project in O | ✓ | ✓ | ✓ | |
| delete P | ✓ | ✓ | never, not even their own | |
| invite curators to P | ✓ | ✓ | only if they created P | |

A member's creator rights last only while they are still a member of O. The Catalogue enforces
all of this itself, and returns with each project a `permissions` object (`edit`, `delete`,
`inviteCurators`) saying what the caller may do with it. A Catalogue older than this role model
knew only managers and curators, sent no `permissions`, and let only managers rename or change the
image; the tool falls back to that when `permissions` is absent.

**A tool never re-implements the rule.** It asks the Catalogue, with the user's own token, and
acts on the answer. None of these rights are in the token.

The one thing a tool has to decide itself is who may change a field that exists *only in the
tool*, because the Catalogue cannot refuse what it does not know. This tool has one such case:
publishing a project to the anonymous experience app is for managers of the organisation and
admins — never a member, even the one who created the project, and never a curator. The
Catalogue has no publish permission; the backend decides it from the Catalogue's own answer to
`GET /me/authorization` (`managedOrganisations`), never from the token.

**Only a manager's list is complete.** A member or curator sees a subset of an organisation's
projects, so a tool must never conclude from their list (or from a `404` they get) that a project
was deleted: retiring, hiding or unpublishing rows is done only on a manager's or admin's answer.

## The model in five rules

1. **The Catalogue's project UUID is the project id everywhere.** The tool stores its own data in
   *companion rows* keyed by that UUID. There is no id-mapping table and no second identifier.
2. **The user's token is forwarded.** When a signed-in author does something, the backend calls
   the Catalogue with *that author's* bearer token, unchanged. The Catalogue then authorizes the
   real user, so the tool cannot grant more than the user has.
3. **The Catalogue's answer is the access check.** `GET /projects/{id}` returning `200` means the
   user may work on the project; `404` means "no access, or it no longer exists", and the tool
   does not need to know which.
4. **Platform fields live in the Catalogue, tool fields live in the tool.** Name, slug, image,
   organisation, tool and status belong to the Catalogue. Anything specific to this tool (the
   description, the assets, whether it is published) stays in the tool and is never pushed up.
5. **The Catalogue never calls a tool.** There are no webhooks. A tool learns about changes by
   asking: on the next access (lazily), and later through a periodic sweep.

## Who talks to the Catalogue

Only **`tool_authoring_backend`**. The browser never calls the Catalogue directly.

```mermaid
flowchart LR
    A[tool_authoring_frontend] -- "Bearer user token" --> B[tool_authoring_backend]
    B -- "same Bearer user token" --> C[UNICHE Catalogue]
    B --> D[(tool_db: companion rows, assets)]
    E[tool_experience] -- "anonymous, /api/v1/public/**" --> B
```

Routing everything through the backend keeps the access check next to the data it protects, lets
the backend provision companion rows as a side effect, and needs no CORS registration of the
tool's origins at the Catalogue. (The Catalogue does not currently allow this tool's origins, so a
direct browser call would be refused; that is fine and intended.)

`tool_experience` is anonymous, and every Catalogue endpoint needs a token, so the experience app
has no path to the Catalogue at all. What the audience sees comes from the tool's own data
through `/api/v1/public/**`: the projects a manager published, with the tool's copy of their
title, organisation name and image ([backend.md](./backend.md#publication-and-the-public-snapshot)).

## Prerequisites

Before any of this can work against the live Catalogue:

1. **The tool is registered in the Catalogue's tool registry**, under a slug. Projects are created
   *for a tool* (`toolSlug` is required and immutable), and the project list is filtered by it.
   There is no API for registering a tool; it is seeded by the Catalogue's maintainers through a
   database migration in the `UNICHEcatalogue` repository (see `091-seed-media-editor.yaml` there
   for the pattern). **The reference implementation is not registered yet and runs as `iguide`**,
   the slug of the real iGuide tool (`TOOL_SLUG` in `.env`): it shows the real iGuide projects,
   and what it creates appears in iGuide. A slug of its own, `ref-implementation`, is proposed.
2. **Test users with rights**: a manager of at least one organisation (or a platform admin), to
   exercise create, rename, image and publication; and a user who manages nothing, to see the
   restricted behaviour. `make e2e` uses one of each.
3. **Outbound HTTPS** from the backend container to `catalogue.uniche-eccch.eu`.

The IdP integration is already in place and is the fourth prerequisite: the tokens the authoring
frontend obtains carry the `uniche-platform` audience the Catalogue requires.

## Phases

| Phase | Content | Needs |
|---|---|---|
| 1 (implemented) | organisations, project list, open with access check and lazy provisioning, create, rename, image, publication | the user's token only |
| 1b (not implemented) | delete from the tool | the user's token only |
| 2 | background reconciliation of deletions made elsewhere, to reclaim storage | a confidential client `ref-implementation-svc` and a Catalogue endpoint that does not exist yet |

Phase 1 is complete and correct on its own. Phase 2 only reclaims storage sooner; see
[reconciliation.md](./reconciliation.md).

## Open questions

- **Tool slug and registration.** Is `ref-implementation` the slug, and who adds the registry row
  to the live Catalogue? Until then the tool borrows `iguide`.
- **Category.** A registry row needs a category from a fixed list (`NARRATIVE`, `SPATIAL`, `XR`,
  `GUIDE`, `PHYGITAL`, `MR`, `HYBRID_3D`, `MEDIA`). Which one fits a reference tool?
- **Portal links.** The Portal opens a project at its tool's registered `baseUrl` with
  `?project={uuid}`. The tool handles that address, but for `iguide` projects the Portal points at
  iGuide, so the link is tried by typing it.

## Things to know before running it

- **It works on the live Catalogue, as the real iGuide tool.** There is no local or test
  Catalogue. With `TOOL_SLUG=iguide` the tool lists real iGuide projects, and a project created or
  renamed here appears in iGuide and in the Portal. This is why the tool has no delete.
- **`make e2e` leaves two things in the live Catalogue**, once: a project named "Ref-impl e2e
  test" (slug `ref-impl-e2e-test`) in `E2E_ORGANISATION`, which it reuses and leaves unpublished,
  and a curator membership of its second test user on that project, made through an invitation the
  script issues and accepts. It changes no other project. Both are removed in the Portal.
- **Test credentials** are read from `.env.e2e.local`, which git ignores; only
  `.env.e2e.example`, without values, is tracked.
- **A project deleted in the Portal can stay public for a while.** A Catalogue `404` retires the
  tool's row only when a manager of the organisation (or an admin) is asking
  ([backend.md](./backend.md#access-check-platformaccess)), so a published project leaves the
  experience app when a manager next lists the organisation or opens the project, not before.
  Unpublish before deleting, until the [reconciliation sweep](./reconciliation.md) exists.
- **`CATALOGUE_BASE_URL` and `TOOL_SLUG` are required.** A `.env` from before the integration
  lacks them and the backend refuses to start; copy them from `.env.example`.
- **`make e2e` runs on the host**, not in a container: it needs Node 20 or newer and a Chromium.

## Known limits

Kept simple on purpose: the description is plain text; the last save wins (no locking); lists are
not paged; the UI is in English only; a project deleted elsewhere stays in the public view until a
manager next looks ([project-lifecycle.md](./project-lifecycle.md#deleted-elsewhere)).

## Source

Distilled from the UNICHE Authoring Tool integration reference
(`UNICHEauthoringToolReferenceImplementation`, sections 1 and 4 to 10) and checked against the live
OpenAPI document of the Catalogue. The behaviour described as implemented is exercised by
`ToolFlowTest` against a stub and by `make e2e` against the live service.
