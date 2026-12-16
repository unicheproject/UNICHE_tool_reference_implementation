# Project lifecycle

Each flow between the author, the tool and the Catalogue. In every one of them the backend
forwards the **author's own token**; no service account is involved.

**Status: documentation only.** The routes named for the tool backend are the proposed design
([backend.md](./backend.md)).

## Companion rows

The tool keeps one row per project it has seen, keyed by the Catalogue's project UUID:

| Column | Source | Notes |
|---|---|---|
| `id` | Catalogue | the project UUID; primary key |
| `org_id` | Catalogue | |
| `name` | Catalogue | a copy, refreshed on every access; the Catalogue's value wins |
| tool fields (for example `description`) | the tool | never sent to the Catalogue |
| `deleted_at` | the tool | soft delete; set when the Catalogue no longer shows the project |

The tool's own content (assets, documents, whatever the tool makes) hangs off that id. Every write
of a companion row is an idempotent upsert on `id`, which is what lets the flows below overlap
without conflict.

## Open a project

One call is both the access check and the provisioning step.

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    U->>SPA: open ?project={uuid}
    SPA->>API: GET /api/v1/projects/{id} + Bearer {user token}
    API->>API: validate the token
    API->>CAT: GET /api/v1/projects/{id} + Bearer {same token}
    alt 200 and tool.slug is this tool
        CAT-->>API: project
        API->>API: upsert the companion row
        API-->>SPA: project + tool fields
    else 404, or a project of another tool
        CAT-->>API: 404
        API->>API: soft-delete a stale companion row, if any
        API-->>SPA: 404
        SPA-->>U: "Project not found"
    end
```

- **Lazy provisioning.** The first time anyone opens a project, for instance from a Portal link
  `?project={uuid}`, the companion row is created on the spot. Nothing has to be registered in
  advance and the Catalogue does not need to notify the tool.
- **Every project-scoped request repeats the check**, not only the first open: uploading an asset
  to a project, saving its content, anything under `/projects/{id}/…`. A short cache (seconds)
  keeps this from doubling every request.
- **`404` covers "gone" too.** If a project was deleted in the Portal, the next access here
  answers `404` and the local row is soft-deleted. Nobody can reach a deleted project even though
  the tool was never told about the deletion.

## List projects

The author's project list is built live from the Catalogue, so it is always complete and current.

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    U->>SPA: open the project list
    SPA->>API: GET /api/v1/projects + Bearer {user token}
    API->>CAT: GET /api/v1/me/authorization
    CAT-->>API: managedOrganisations[], projectMemberships[]
    note over API: candidate organisations = managed ∪ organisations of the memberships
    loop each candidate organisation
        API->>CAT: GET /api/v1/organisations/{orgId}/projects
        CAT-->>API: projects visible to the user
    end
    note over API: keep tool.slug == this tool, drop duplicates,<br/>merge tool fields from companion rows
    API-->>SPA: projects
```

- The filter on `tool.slug` is what makes the list *this tool's* projects.
- A project in the list may have no companion row yet. That is fine: it gets one when it is
  opened.
- Organisation names for display come from `GET /organisations`.
- The cost is one call plus one per organisation. `GET /me/authorization` is cacheable for its
  `ttlSeconds`.

## Create a project

Projects are created *in the Catalogue*, from the tool ("create-up"). Only managers of an
organisation may create.

```mermaid
sequenceDiagram
    actor U as Author (browser)
    participant SPA as Authoring frontend
    participant API as Tool backend
    participant CAT as Catalogue

    SPA->>API: GET /api/v1/organisations/managed
    API->>CAT: GET /me/authorization, GET /organisations
    API-->>SPA: organisations the user manages, with names
    alt manages none
        SPA-->>U: no "New project"; point to the Portal
    else manages at least one
        U->>SPA: name, slug, organisation, tool fields
        SPA->>API: POST /api/v1/projects {name, slug, orgId, description}
        API->>CAT: POST /api/v1/organisations/{orgId}/projects {name, slug, toolSlug}
        alt 201
            CAT-->>API: project with its canonical UUID
            API->>API: insert the companion row with the tool fields
            API-->>SPA: 201 project
        else 403 or slug refused
            CAT-->>API: error
            API-->>SPA: same status, with the message
        end
    end
```

- The backend adds `toolSlug` itself, from configuration. The browser cannot create a project for
  another tool.
- The organisation picker offers only organisations the user manages, and is preselected when
  there is exactly one. Hiding the button is a courtesy; the Catalogue's `403` is the control.
- If the Catalogue created the project and the local insert then fails, nothing is lost: the
  project appears in the list and gets its row on first open. Tool fields typed in the form would
  be missing, so the insert is retried before the error is reported.

## Rename a project, edit tool fields

| Change | Where it goes | Who may |
|---|---|---|
| name | `PUT /projects/{id}` at the Catalogue, then the local copy | manager of the organisation, admin |
| slug, organisation, tool | nowhere: immutable | nobody |
| tool fields (description, …) | the tool's database only | anyone with access to the project |

A single form can hold both kinds of field; the backend splits the request. If the Catalogue
refuses the rename with `403`, the tool fields are not saved either, so the user never sees half a
save.

## Delete from the tool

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
    else 403 (a curator)
        API-->>SPA: 403
        SPA-->>U: "Only a manager of the organisation can delete a project"
    else 404
        API->>API: soft-delete the companion row
        API-->>SPA: 404
    end
```

The Catalogue decides and deletes first; the tool follows. A tool never deletes locally what the
Catalogue still shows, and never keeps showing what the Catalogue has deleted.

## Deleted or archived elsewhere

A project can be deleted in the Portal, or by an admin, without the tool hearing of it. Two
mechanisms cover that:

- **Lazily, at once for anyone who looks.** The list is live, so the project simply is not in it
  any more. A direct open gets `404` and soft-deletes the companion row. This guarantees
  correctness with no infrastructure.
- **By a periodic sweep, for storage.** A project nobody opens again keeps its content on disk
  forever under the lazy rule alone. A background job fixes that; it is a later phase, described
  in [reconciliation.md](./reconciliation.md).

`ARCHIVED` projects stay visible to those with access. Whether an archived project is read-only in
the tool is a tool decision; the reference implementation treats it as read-only.

## Summary

| Action | Catalogue call | Local effect |
|---|---|---|
| open, or any project-scoped request | `GET /projects/{id}` | upsert the row on `200`; soft-delete on `404` |
| list | `GET /me/authorization`, `GET /organisations/{orgId}/projects` | none; merge tool fields |
| create | `POST /organisations/{orgId}/projects` | insert the row |
| rename | `PUT /projects/{id}` | update the copied name |
| edit tool fields | none beyond the access check | update the row |
| delete | `DELETE /projects/{id}` | soft-delete the row, clean up content |
