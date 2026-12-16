# Repository integration in the backend

**Status: design, not implemented.** This is what `tool_authoring_backend` will do. It follows the
shape of the Catalogue integration ([../catalogue_integration/backend.md](../catalogue_integration/backend.md))
on purpose: one client module in the platform layer, used by the tool layer through an interface.

## Configuration

| Variable | Example | Notes |
|---|---|---|
| `REPOSITORY_BASE_URL` | `https://ai-gateway.uniche-eccch.eu/api/v1/repository` | required once implemented, no default; without a trailing slash |
| `ASSET_MAX_BYTES` | existing | applies to image files, uploaded or imported |
| `ASSET_3D_MAX_BYTES` | `52428800` | new; the limit for a 3D model file |

The asset kinds themselves (see [frontend.md](./frontend.md#asset-kinds)) are a small table in the
backend's configuration, served to the frontend by one endpoint, so that both sides agree.

## Modules

| Module | Layer | Job |
|---|---|---|
| `platform/repository` | platform | The only code that calls the Repository. An interface (`RepositoryClient`) and one HTTP implementation, with the models of the API. |
| `asset` | tool | Gains import, export, the info and edit routes, kinds and thumbnails. Owns the provenance columns. |
| `storage` | tool | `FileStorage` unchanged; the validator learns to recognise a binary glTF file by its first bytes (`glTF`). |
| `publicapi` | tool | Serves the attribution of each asset and the thumbnail of a 3D asset. Makes no Repository call. |

### `RepositoryClient`

```
search(query, type, cursor)            -> page of assets
getAsset(assetId)                      -> asset + etag
downloadFile(fileId, maxBytes)         -> bytes + media type   (stops reading at maxBytes)
uploadAsset(metadata, visibility, file, idempotencyKey) -> asset
addFile(assetId, versionId, role, file)                 -> file    (register, then PUT)
createVersion(assetId, etag, metadata) -> version + new etag
```

Contract of the implementation, the same as for the Catalogue client:

- It forwards **the current user's token**, unchanged, and never logs or stores it.
- It has connect and read timeouts; downloads and uploads get a longer read timeout than JSON
  calls.
- It builds every URL from `REPOSITORY_BASE_URL` and an id. It never follows a `url`, `uploadUrl`
  or `Location` taken from a response as it stands: an `uploadUrl` is reduced to its upload id
  first. A response must not be able to point the backend at another host.
- It maps `400`, `401`, `403`, `404`, `409` (with its `code`) and `412` to a typed exception, and
  **everything else to "unavailable"** (`503`): timeouts, `5xx`, a body it cannot parse.
- It reads both error shapes ([repository-api.md](./repository-api.md#errors)).

Tests replace it with a stub server (`StubRepository`), like `StubCatalogue`; they never need the
live Repository.

## Routes

All under `/api/v1`, all protected, all through `ProjectAccess`:

| Route | Access | Does |
|---|---|---|
| `GET /asset-kinds` | signed in | The configured kinds: name, Repository type, accepted media types, size limit, whether a thumbnail is required. |
| `GET /projects/{id}/repository/assets?q=&type=&cursor=` | writable | Search. `type` must be a configured kind. |
| `GET /projects/{id}/repository/assets/{repositoryAssetId}/preview` | writable | A preview image of a search result: its thumbnail, or its primary file when that is an image. |
| `POST /projects/{id}/assets/import` | writable | Body `{ "repositoryAssetId" }`. Copies the asset into the project. |
| `POST /projects/{id}/assets` | writable | Existing upload; gains the parts `kind` and `thumbnail`. |
| `GET /projects/{id}/assets/{assetId}/thumbnail` | project | The thumbnail of a 3D asset. |
| `GET /projects/{id}/assets/{assetId}/repository` | project | The linked asset's metadata, read live, with `etag`, `editable` and `newerVersion`. |
| `PUT /projects/{id}/assets/{assetId}/repository/metadata` | writable | Body `{ "etag", "metadata" }`. Creates a new version at the Repository. |
| `POST /projects/{id}/assets/{assetId}/export` | writable | Body `{ "metadata", "visibility" }`. Creates the asset at the Repository. |
| `DELETE /projects/{id}/assets/{assetId}` | writable | Existing; local only, never a Repository call. |

"writable" is `ProjectAccess.requireWritable`, "project" is `requireProject`. The search sits under
a project although the Repository knows no projects: it keeps the rule that no route skips the
access check, and it stops a signed-in user without any project from using the tool as a proxy.

## Flows

### Search

1. `requireWritable(projectId)`.
2. Reject a `type` that is not a configured kind (`400`). Reject an empty `q` (`400`): the tool
   does not offer browsing of the whole Repository.
3. `search(q, type, cursor)`.
4. Answer a slim list. Per result: `id`, the title (see [title choice](#choosing-a-title)),
   `type`, `creators`, `license`, `source`, `readOnly`, `hasPreview`, and `importable` with a
   reason when it is not (no `available` primary file, a media type the kind does not accept, a
   file over the limit, already in this project). Plus `nextCursor`.

`rawSource` and the file URLs never reach the browser.

### Import

1. `requireWritable(projectId)`; check the per-project asset limit.
2. `getAsset(repositoryAssetId)`. `404` or `403` pass through.
3. Find the kind for `metadata.identity.type`; none configured: `422`.
4. Take the `primary` file with status `available`. Check its media type against the kind and its
   `sizeBytes` against the limit **before** downloading.
5. `downloadFile` with the limit as a hard stop. Detect the type from the bytes; compare size and
   SHA-256 with what the Repository declared. Any mismatch: `503`, nothing stored.
6. If the kind requires a thumbnail: the same for the `thumbnail` file, which must be an accepted
   image. No thumbnail at the Repository: `422`, the asset cannot be imported as that kind.
7. Store the bytes through `FileStorage`, insert the row with the link (`imported`) and the
   attribution snapshot ([provenance.md](./provenance.md#the-columns)), in one transaction;
   remove the stored bytes if the insert fails.
8. The same Repository asset is already in this project: `409`, by a unique index, so that a
   double click cannot import twice.

### Repository info

1. `requireProject(projectId)`; load the asset; not linked: `404`.
2. `getAsset(repositoryAssetId)`.
3. Answer `{ metadata, etag, visibility, readOnly, source, externalIds, editable, newerVersion }`.
   - `editable` = the Repository's `ownerId` equals the token's `sub`, and not `readOnly`, and the
     project is writable for the user.
   - `newerVersion` = `currentVersionId` differs from the version recorded in the link. The bytes
     of a project asset are never refreshed behind the user's back; the popup says that the
     Repository has moved on.
4. Repository `404` (deleted there, or no longer visible to this user): answer `200` with
   `{ "available": false }`. The project asset stays as it is; only the popup changes.

### Edit (new version)

1. `requireWritable(projectId)`; load the linked asset.
2. `createVersion(repositoryAssetId, etag, metadata)`. The Repository decides whether the user
   may: `403` passes through.
3. On success, update `repository_version_id` and the attribution snapshot on the row.
4. `412`: answer `409` with the code `changed`; the UI reloads the popup. `409 read_only`: answer
   `409` with the code `read_only`.

The `editable` flag of the info route is a hint for the UI. The edit route does not trust it and
does not compute it again; it asks the Repository by trying.

### Export

1. `requireWritable(projectId)`; load the asset; already linked: `409`.
2. Validate the metadata: `identity.type` must be the asset's kind, at least one title.
3. Take the row's `export_idempotency_key`, creating and **saving it first** if there is none.
4. `uploadAsset(metadata, visibility, file, key)` with the SHA-256 of the stored bytes.
5. If the asset has a thumbnail: `addFile(assetId, currentVersionId, thumbnail, file)`.
6. Record the link (`exported`), the user's `sub`, and the attribution snapshot.

A failure after step 3 leaves the key on the row, so pressing Export again resumes the same
upload and can never create a second asset at the Repository (*verified*: the same key returns the
same asset). A failure at step 5 is reported, and a retry runs steps 4 (a no-op at the Repository)
and 5 again.

`visibility` defaults to `private` in the form. An export is not reversible from the tool: there
is no un-export, and deleting the project asset leaves the Repository asset where it is.

### Delete

Unchanged: row and bytes (and thumbnail) are removed from the tool. No Repository call, whatever
the link says.

## Choosing a title

A Repository title is a list, one entry per language. Where the tool needs a single line (search
results, the attribution snapshot) it takes `en` when present, otherwise the first entry. The info
popup shows all of them.

## Error mapping

| From the Repository | The tool answers |
|---|---|
| `400` | `400`, with the Repository's message (it names the offending field) |
| `401` | `503`. The tool already validated this token, so a refusal is a platform problem, not the user's. |
| `403` | `403` |
| `404` | `404` (info route: `200` with `available: false`) |
| `409` | `409` with the Repository's `code` |
| `412` | `409` with the code `changed` |
| timeout, `5xx`, unreadable body, checksum or size mismatch on download | `503` |

## Tests

- `StubRepository` answers the endpoints above from memory and records the `Authorization`
  header, to assert that the user's token is forwarded.
- Flow tests in the style of `ToolFlowTest`: search filter and slim answer; import (stored bytes,
  link, snapshot, duplicate `409`, oversize, wrong type, checksum mismatch, missing thumbnail);
  export (idempotent retry, thumbnail step, already linked); edit (`412`, `403`, `read_only`);
  info when the Repository answers `404`; delete makes no Repository call; the public API carries
  the attribution and calls nothing.
- The live check belongs to `make e2e`, in the test project only, with private exports.
