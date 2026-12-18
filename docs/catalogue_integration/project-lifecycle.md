# Project lifecycle

Each flow between the author, the tool and the Catalogue. In every one of them the backend
forwards the **author's own token**; no service account is involved.

**Status: implemented**, except "Delete from the tool", which is a design.

## Companion rows

The tool keeps one row per project it has seen, keyed by the Catalogue's project UUID:

| Column | Source | Notes |
|---|---|---|
| `id` | Catalogue | the project UUID; primary key |
| `org_id`, `slug`, `status` | Catalogue | copies |
| `name` | Catalogue | a copy, refreshed on every access; the Catalogue's value wins |
| `description`, `published` | the tool | never sent to the Catalogue |
| `public_*` | Catalogue, copied | what the anonymous view may show; see [backend.md](./backend.md#publication-and-the-public-snapshot) |
| `deleted_at` | the tool | soft delete; set when the Catalogue no longer shows the project |

The tool's own content (the assets) hangs off that id. Every write of a companion row is an
idempotent upsert on `id`, which is what lets the flows below overlap without conflict.

## Choose an organisation

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    U->>SPA: open the tool
    SPA->>API: GET /api/v1/organisations + Bearer {user token}
    API->>CAT: GET /api/v1/organisations + Bearer {same token}
    CAT-->>API: organisations the user can see
    API->>CAT: GET /api/v1/me/authorization (cached)
    API-->>SPA: organisations, each with canManage and canCreateProject
    alt none
        SPA-->>U: "No organisation found"
    end
```

The Catalogue's own list is the eligibility rule: organisations the user manages, organisations
with a project shared with the user, all of them for a platform admin. The tool adds nothing and
filters nothing.

## List the projects of an organisation

```mermaid
sequenceDiagram
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    SPA->>API: GET /api/v1/organisations/{orgId}/projects
    API->>CAT: GET /api/v1/organisations/{orgId}/projects
    CAT-->>API: projects visible to the user
    note over API: keep tool.slug == this tool,<br/>merge description and published from companion rows
    API-->>SPA: projects
```

- The filter on `tool.slug` is what makes the list *this tool's* projects.
- A project in the list may have no companion row yet. It gets one when it is opened.
- A manager's list is complete. So when a manager lists, companion rows of that organisation that
  are missing from the list are soft-deleted: those projects were deleted elsewhere. A member's or
  curator's list is partial (what they created or curate) and proves nothing: it never retires,
  hides or unpublishes anything.

## Open a project

One call is both the access check and the provisioning step.

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    U->>SPA: open /projects/{uuid} or ?project={uuid}
    SPA->>API: GET /api/v1/projects/{id} + Bearer {user token}
    API->>API: validate the token
    API->>CAT: GET /api/v1/projects/{id} + Bearer {same token}
    alt 200 and tool.slug is this tool
        CAT-->>API: project
        API->>API: upsert the companion row
        API-->>SPA: project + tool fields + canManage, canEditDetails, canPublish
    else 404, or a project of another tool
        CAT-->>API: 404
        API->>API: if the asker manages the row's organisation: soft-delete the row
        API-->>SPA: 404
        SPA-->>U: "Project not found"
    end
```

- **Lazy provisioning.** The first time anyone opens a project, for instance from a Portal link,
  the companion row is created on the spot. Nothing has to be registered in advance and the
  Catalogue does not need to notify the tool.
- **Every project-scoped request repeats the check**, not only the first open: uploading an asset,
  saving the description, anything under `/projects/{id}/…`. A 5 second cache keeps a page load
  from costing one Catalogue call per resource.
- **`404` covers "gone" too**, but the tool cannot tell it from "no access". It retires the
  companion row only when the asker is a manager of the organisation or an admin, for whom "no
  access" is impossible. See [backend.md](./backend.md#access-check-platformaccess).

## Create a project

Projects are created *in the Catalogue*, from the tool ("create-up"). Managers and members of the
organisation and admins may create; the Catalogue records the creator.

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    note over SPA: "New project" is offered when the organisation's canCreateProject is true
    U->>SPA: title, slug, description
    SPA->>API: POST /api/v1/organisations/{orgId}/projects {name, slug, description}
    API->>CAT: POST /api/v1/organisations/{orgId}/projects {name, slug, toolSlug}
    alt 201
        CAT-->>API: project with its canonical UUID
        API->>API: insert the companion row with the description
        API-->>SPA: 201 project
        SPA-->>U: the project page
    else 403 or slug refused
        CAT-->>API: error
        API-->>SPA: same status, with the message
    end
```

- The backend adds `toolSlug` itself, from configuration. The browser cannot create a project for
  another tool.
- Hiding the button is a courtesy; the Catalogue's `403` is the control.
- If the Catalogue created the project and the local insert then fails, nothing is lost: the
  project appears in the list and gets its row on first open, without the description typed in
  the form.

## Change a project

| Change | Route of the tool | Where it goes | Who may |
|---|---|---|---|
| title | `PUT /projects/{id}/title` | `PUT /projects/{id}` at the Catalogue, then the local copy | whoever may edit the project |
| image | `POST`, `DELETE /projects/{id}/image` | the same at the Catalogue | whoever may edit the project |
| slug, organisation, tool | none: immutable | | nobody |
| description | `PUT /projects/{id}/description` | the tool's database only | whoever may edit the project |
| assets | `/projects/{id}/assets…` | the tool's database and storage | whoever may edit the project |
| published | `PUT /projects/{id}/publication` | the tool's database, and the public snapshot | manager of the organisation, admin (never a member or curator) |

For the first two rows the Catalogue decides who may, and its `403` is passed on. For `published`
there is nothing in the Catalogue to ask about, so the backend applies the same rule itself, from
`GET /me/authorization`.

An `ARCHIVED` project stays visible to those with access and is read-only in this tool: every
change answers `409`.

## Delete from the tool

**Not implemented.** This tool has no delete; projects are deleted in the Portal. The design, for
a tool that wants it:

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    U->>SPA: delete (confirmed)
    SPA->>API: DELETE /api/v1/projects/{id} + Bearer {user token}
    API->>CAT: DELETE /api/v1/projects/{id} + Bearer {same token}
    alt 204
        API->>API: soft-delete the companion row, schedule cleanup of its content
        API-->>SPA: 204
    else 403 (a curator, or the member who created it)
        API-->>SPA: 403
    end
```

The Catalogue decides and deletes first; the tool follows. A tool never deletes locally what the
Catalogue still shows.

## Deleted elsewhere

A project can be deleted in the Portal without the tool hearing of it.

- **For authors, at once.** The list is live, so the project is not in it any more, and a direct
  open answers `404`.
- **For the audience, when a manager next looks.** The companion row, and with it the public view,
  is retired when a manager lists the organisation or opens the project. Until then a published
  project stays public.
- **For storage, by a periodic sweep.** Rows and files of projects nobody looks at again stay
  until a background job removes them. That job, which also closes the window in the previous
  point, is a later phase: [reconciliation.md](./reconciliation.md).

## Summary

| Action | Catalogue call | Local effect |
|---|---|---|
| choose an organisation | `GET /organisations`, `GET /me/authorization` | none |
| list | `GET /organisations/{orgId}/projects` | merge tool fields; a manager's list retires missing rows |
| open, or any project-scoped request | `GET /projects/{id}` | upsert the row on `200`; on `404` retire it if the asker is a manager |
| create | `POST /organisations/{orgId}/projects` | insert the row |
| rename | `PUT /projects/{id}` | update the copied name, and the public snapshot |
| image | `POST`, `DELETE /projects/{id}/image` | update the public snapshot |
| description, assets | none beyond the access check | update the tool's data |
| publish | `GET /me/authorization`, then organisation and image for the snapshot | set the flag, write or drop the snapshot |
| public view | none | read the tool's data |
