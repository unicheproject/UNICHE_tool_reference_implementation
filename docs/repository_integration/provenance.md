# Provenance: what the tool stores about an asset

**Status: implemented.** Editing a Repository asset from the tool is not; the section on ownership
says what will decide it.

A project asset is a local copy with a record of where it came from or went to. The record has to
answer four questions later, without the Repository's help: *which asset* is this, *which state*
of it was copied, *are these the same bytes*, and *under which terms may it be shown*.

This concerns project assets only. The project's own image is the Catalogue's branding image
([../catalogue_integration](../catalogue_integration/README.md)) and has no link to the Repository.

## The columns

Added to `project_asset` by the changeset `002-asset-kinds-and-provenance`. All are null for an asset that was uploaded
from a computer and never exported, except `kind`.

| Column | Meaning |
|---|---|
| `kind` | The asset kind (`image`, `3d`). Existing rows become `image`. |
| `thumbnail_storage_key`, `thumbnail_content_type`, `thumbnail_size_bytes` | The thumbnail of a kind that requires one. |
| `repository_asset_id` | The Repository asset this row is linked to. **The id that must never be lost.** |
| `repository_version_id` | The version that was current when the copy was taken or the export made. |
| `repository_file_id` | The Repository file whose bytes this row holds. |
| `repository_sha256` | The checksum of those bytes, as verified on import or sent on export. |
| `repository_link` | `imported` or `exported`. |
| `repository_linked_at` | When. |
| `repository_linked_by` | The `sub` of the user who imported or exported. |
| `export_idempotency_key` | The key of an export that was started. Kept so that a retry resumes it instead of creating a second asset. |
| `export_request` | What that export was started with (`metadata`, `visibility`, `startedAt`; JSON). A retry sends exactly this again; the API refuses different values while the export is unfinished. |
| `source` | Where the asset originally comes from: `eccch`, `europeana`, `partner`, `local`. |
| `source_title` | One title (English if there is one, otherwise the first). |
| `source_creators` | The creators' names, joined. |
| `source_license` | The licence or rights statement, as a link. |
| `source_url` | The record's page at its source, when the Repository knows one. |

A unique index on (`project_id`, `repository_asset_id`) keeps one copy of a Repository asset per
project.

The first group (`repository_*`) is identity: enough to find the asset again, to tell whether the
Repository has moved on, and to prove the copy is unaltered. The second group (`source*`) is the
**attribution snapshot**. It is a copy on purpose: the public view must show it without calling
anything, and it must still be there if the asset is later removed from the Repository.

Everything else (descriptions, places, dates, subjects) stays at the Repository and is read live
by the info popup. The tool does not mirror it.

## Ownership

The Repository decides who owns an asset and who may edit it. The tool asks it every time the info
popup opens and reports whether the Repository's `ownerId` is the current user (`ownedByYou`).
Editing, once implemented, will be offered on that answer and on the asset not being read-only.

`repository_linked_by` with `repository_link = exported` records who exported the asset. It is
shown ("exported by you on …") and it is useful when something has to be traced. It is **not** a
permission: another curator of the same project does not gain the right to edit the Repository
asset, and the exporter does not keep it if the Repository says otherwise.

Today the Repository records no owner on a created asset
([open question 1](./README.md#open-questions)), so in practice nothing is editable yet. The tool
must not paper over this by trusting its own column.

## Deletion

Removing a project asset deletes the row, the bytes and the thumbnail from the tool. The
Repository is not called, for an imported asset (it is not ours) and for an exported one (other
tools may be using it by now) alike.

The other direction: an asset deleted or hidden at the Repository does not remove the tool's
copy. The copy was taken lawfully under the licence recorded with it. The info popup reports that
the asset is no longer available there.

There is no sweep that follows Repository changes. If one is ever wanted, it belongs next to the
Catalogue reconciliation ([../catalogue_integration/reconciliation.md](../catalogue_integration/reconciliation.md)).

## The public view

`/api/v1/public/**` still calls nothing. For each asset of a published project it adds `kind` and,
when the asset is linked, `attribution`: `{ title, creators, license, source, sourceUrl }` from the
snapshot. `tool_experience` prints it under the asset, the licence as a link. A 3D asset is shown
by its thumbnail, served by a public thumbnail route.

Publishing does not check licences. A read-only asset under a restrictive licence can be imported
and published; showing the licence next to it is the tool's part, choosing what to publish is the
curator's.

## What is not stored

- The token, ever.
- `rawSource`, the record as the Repository received it.
- The Repository's `ownerId`: it is asked for, not remembered.
- The visibility of the Repository asset: it can change there and means nothing for the copy.
