# Repository integration in the backend

**Status: implemented**, except the edit route (a new version of a Repository asset), which is a
design. The integration follows the shape of the Catalogue one
([../catalogue_integration/backend.md](../catalogue_integration/backend.md)) on purpose: one client
module in the platform layer, used by the tool layer through an interface.

## Configuration

| Variable | Example | Notes |
|---|---|---|
| `REPOSITORY_BASE_URL` | `https://ai-gateway.uniche-eccch.eu/api/v1/repository` | required, no default; without a trailing slash |
| `ASSET_MAX_BYTES` | `10485760` | largest image, uploaded or imported; also the limit for thumbnails and previews |
| `ASSET_3D_MAX_BYTES` | `52428800` | largest 3D model, uploaded or imported |

The servlet's multipart limit (`application.yaml`) sits slightly above the largest of these, so
that the application's own error is the one a user sees.

## Modules

| Module | Layer | Job |
|---|---|---|
| `platform/repository` | platform | The only code that calls the Repository: `RepositoryClient` (interface), `HttpRepositoryClient`, `RepositoryModel`, `RepositoryException`. |
| `asset/AssetKinds` | tool | The table of asset kinds and the check of a file's bytes against a kind. |
| `asset/AssetController` | tool | Upload (with kind and thumbnail), list, content, thumbnail, delete. Makes no Repository call. |
| `asset/RepositoryAssetController` | tool | Search, preview, import, info, export. |
| `asset/RepositoryMetadata` | tool | Picks the attribution and the type out of a Repository asset's metadata. |
| `storage/ImageValidator.detect` | tool | Recognises PNG, JPEG, WebP and binary glTF by their first bytes. |
| `publicapi` | tool | Serves the attribution of each asset and the thumbnail of a 3D asset. Makes no Repository call. |

### `RepositoryClient`

```
search(query, type, cursor)                              -> page of assets
asset(assetId)                                           -> asset
download(fileId, maxBytes)                               -> bytes + media type   (stops reading at maxBytes)
upload(metadata, visibility, file, idempotencyKey)       -> asset
addFile(assetId, versionId, role, file)                  -> nothing              (register, then PUT)
```

There is no delete, because the tool never deletes at the Repository, and no `createVersion` yet.

Contract of the implementation, the same as for the Catalogue client:

- It forwards **the current user's token**, unchanged, and never logs or stores it.
- It has connect and read timeouts; file transfers get a longer read timeout than JSON calls.
- It builds every URL from `REPOSITORY_BASE_URL` and an id, and checks the shape of the id first.
  It never follows a `url` or `uploadUrl` taken from a response: the upload goes to
  `/uploads/{uploadId}`, built here. A response must not be able to point the backend at another
  host.
- It maps `400`, `403`, `404`, `409` (with its `code`), `412` and `413` to a `RepositoryException`
  with that meaning; `401` to `502 REPOSITORY_AUTH_REJECTED` (see [Error mapping](#error-mapping));
  and **everything else to "unavailable"** (`503`): timeouts, `5xx`, a body it cannot parse.
- It reads both error shapes ([repository-api.md](./repository-api.md#errors)).
- The metadata is carried as a JSON tree, not as typed fields: what the Repository sends reaches
  the UI whole, and a field it adds later is not lost on the way. `rawSource` is not read at all.

Tests replace the Repository with `StubRepository`, like `StubCatalogue`; they never need the live
service.

## Routes

All under `/api/v1`, all protected:

| Route | Access | Does |
|---|---|---|
| `GET /asset-kinds` | signed in | The kinds: name, label, Repository type, media types, extensions, size limit, whether a thumbnail is required. |
| `GET /projects/{id}/repository/assets?q=&kind=&cursor=` | writable | Search. `kind` is a kind name (default `image`). |
| `GET /projects/{id}/repository/assets/{repositoryAssetId}/preview` | writable | A preview image of a search result: its thumbnail, or its primary file when that is an image. |
| `POST /projects/{id}/assets/import` | writable | Body `{ "repositoryAssetId" }`. Copies the asset into the project. `201`. |
| `POST /projects/{id}/assets` | writable | Upload; multipart parts `file`, `kind` (default `image`), `thumbnail`. |
| `GET /projects/{id}/assets/{assetId}/thumbnail` | project | The thumbnail of a 3D asset. |
| `GET /projects/{id}/assets/{assetId}/repository` | project | The linked asset's metadata, read live. |
| `POST /projects/{id}/assets/{assetId}/export` | writable | Body `{ "metadata", "visibility" }`. Creates the asset at the Repository. |
| `DELETE /projects/{id}/assets/{assetId}` | writable | Local only, never a Repository call. |
| `PUT /projects/{id}/assets/{assetId}/repository/metadata` | writable | **Not implemented.** Body `{ "etag", "metadata" }`; would create a new version. |

"writable" is `ProjectAccess.requireWritable`, "project" is `requireProject`. The search sits under
a project although the Repository knows no projects: it keeps the rule that no route skips the
access check, and it stops a signed-in user without any project from using the tool as a proxy.

Every asset in a list answer carries `kind`, `hasThumbnail` and `repository`, which is null or
`{ assetId, direction, linkedAt, linkedByYou, attribution }`. The subject of who linked it is not
sent to the browser, only whether it is the current user.

## Flows

### Search

1. `requireWritable(projectId)`.
2. Reject an unknown `kind` (`400 UNKNOWN_KIND`) and an empty or over-long `q`
   (`400 INVALID_QUERY`): the tool does not offer browsing of the whole Repository.
3. `search(q, kind.repositoryType, cursor)`.
4. Answer a slim list. Per result: `id`, `title` (see [title choice](#choosing-a-title)), `type`,
   `creators`, `license`, `source`, `readOnly`, `hasPreview`, and `blocked`: null when the asset
   can be imported, otherwise the reason in words, with the same reason as `blockedCode` for the
   UI: `FILE_PENDING` (the primary file is registered but still `pending`; may work later),
   `FILE_MISSING` (no primary file), `UNSUPPORTED_TYPE`, `TOO_LARGE`, `NO_THUMBNAIL` (for a kind
   that needs one), `ALREADY_IMPORTED` (not a problem: the project has it). Plus `nextCursor`.

`rawSource` and the file URLs never reach the browser.

### Import

1. `requireWritable(projectId)`; check the per-project asset limit (`409 TOO_MANY_ASSETS`).
2. `asset(repositoryAssetId)`. `404` and `403` pass through.
3. Already in this project: `409 ALREADY_IMPORTED`.
4. Find the kind for `metadata.identity.type`; none: `422 UNSUPPORTED_KIND`.
5. The same judgement as in search, from what the Repository declares, **before** downloading:
   `422 NOT_IMPORTABLE` with the reason.
6. `download` the primary file with the kind's limit as a hard stop. Compare size and SHA-256 with
   what the Repository declared; a mismatch is `503`, nothing stored. Then detect the type from
   the bytes (`415` when they are not what the kind accepts).
7. If the kind requires a thumbnail: the same for the `thumbnail` file, under the image rules.
8. Store the bytes through `FileStorage`, insert the row with the link (`imported`) and the
   attribution snapshot ([provenance.md](./provenance.md#the-columns)); remove the stored bytes if
   the insert fails. A unique index backs step 3, so that two imports at once cannot both succeed.

### Repository info

1. `requireProject(projectId)`; load the asset; not linked: `404`.
2. `asset(repositoryAssetId)`.
3. Answer `{ available: true, assetId, visibility, readOnly, source, externalIds, ownedByYou,
   newerVersion, metadata }`.
   - `ownedByYou`: the Repository's `ownerId` equals the token's `sub`. Shown only.
   - `newerVersion`: `currentVersionId` differs from the version recorded in the link. The bytes of
     a project asset are never refreshed behind the user's back; the popup says that the Repository
     has moved on.
4. Repository `404` or `403` (deleted there, or no longer visible to this user): answer `200` with
   `{ "available": false }`. The project asset stays as it is; only the popup changes.

### Export

1. `requireWritable(projectId)`; load the asset; already linked: `409 ALREADY_LINKED`.
2. Validate the least: the metadata is an object, `identity.type` is the asset's kind, there is a
   title; `visibility` is `private` (the default) or `public`. Everything else is the Repository's
   to judge, and its refusal reaches the user with its own words (`400 REPOSITORY_REJECTED`).
3. If the row has no `export_idempotency_key`: **save a new key and the request** (metadata,
   visibility, start time; column `export_request`) **first**, in one conditional `UPDATE … WHERE
   export_idempotency_key IS NULL`. Two exports of the same asset at the same moment cannot both
   win: the loser reads the winner's key and continues with it.
   If the row already has a key (an earlier attempt did not finish), the request must be the saved
   one: a different title, visibility or any other field is refused with `409 EXPORT_PENDING`, and
   `{"resume": true}` finishes the saved request. (A key from before `export_request` existed gets
   the current request recorded and continues as before.)
4. `upload(metadata, visibility, file, key)`, with the SHA-256 of the stored bytes. If the very
   first attempt is refused with a `4xx` (invalid metadata, not allowed, too large), nothing was
   created: the key and request are cleared so that the user can correct the values.
5. If the asset has a thumbnail and the returned asset has none: `addFile(…, thumbnail, …)`.
6. Record the link (`exported`), the user's `sub`, and the attribution snapshot taken from the
   Repository's answer. The answer is `{asset, visibility, resumed}`: the project asset, the
   visibility the Repository reports, and whether an earlier attempt was finished.

A failure after step 3 (other than the refusal in step 4) leaves the key and request on the row,
and the asset list shows it as `pendingExport` (`title`, `visibility`, `startedAt`). Repeating the
request can never create a second asset at the Repository (*verified*: the same key returns the
same asset). Why the request is saved too: the Repository answers a repeated key with what the
**first** request made, whatever the repeat says, so a retry with a changed title would have
"succeeded" with the old one. A failure at step 5 is reported, and a retry runs step 4 (a no-op at
the Repository) and step 5 again.

Not covered: two simultaneous requests that both continue an unfinished export with the same key
may both add the thumbnail of a 3D model (step 5), leaving a second thumbnail file on that version.

An export is not reversible from the tool: there is no un-export, and deleting the project asset
leaves the Repository asset where it is.

### Delete

Row and bytes (and thumbnail) are removed from the tool. No Repository call, whatever the link
says.

### Edit (new version): design

Not implemented; it waits for [open question 1](./README.md#open-questions).

1. `requireWritable(projectId)`; load the linked asset.
2. `createVersion(repositoryAssetId, etag, metadata)` with `If-Match`. The Repository decides
   whether the user may: `403` passes through. The route does not trust `ownedByYou`; it asks by
   trying.
3. On success, update `repository_version_id` and the attribution snapshot on the row.
4. `412` reaches the UI as `409 REPOSITORY_CHANGED` and the popup reloads; `409 read_only` as
   `409 REPOSITORY_READ_ONLY`. The client already maps both.

The info route will then also return the `etag` the edit must send back.

## Choosing a title

A Repository title is a list, one entry per language. Where the tool needs a single line (search
results, the attribution snapshot, the file name of an imported asset) it takes `en` when present,
otherwise the first entry. The info popup shows all of them.

## Error mapping

| From the Repository | The tool answers |
|---|---|
| `400` | `400 REPOSITORY_REJECTED`, with the Repository's message (it names the offending field) |
| `401` | `502 REPOSITORY_AUTH_REJECTED`. The tool accepted this token a moment ago, so it is not this API's `401` (which would send the browser to the IdP mid-task). Kept apart from `503`: retrying the same call does not help; signing in again may, and if not, the platform's configuration does. |
| `403` | `403` |
| `404` | `404` (info route: `200` with `available: false`, also for `403`) |
| `409` | `409` with `REPOSITORY_` + the Repository's `code` in upper case |
| `412` | `409 REPOSITORY_CHANGED` |
| `413` | `413 FILE_TOO_LARGE` |
| timeout, `5xx`, unreadable body, checksum or size mismatch on download | `503 REPOSITORY_UNAVAILABLE` |

## Tests

- `StubRepository` answers the endpoints above from memory, records the `Authorization` header
  and the `Idempotency-Key` of every request, and puts a foreign host into every `url` it returns.
- `ToolFlowTest` covers: the kinds endpoint; upload of a 3D model with and without thumbnail;
  search (token forwarded, kind filter, slim answer, no access without a project); import (stored
  bytes, link, snapshot, duplicate, 3D with thumbnail, missing thumbnail); imports that must store
  nothing (checksum mismatch, declared oversize, disguised bytes, unknown type, bad id, Repository
  down, refused token); info (live, newer version, gone, not linked); export (validation, failed
  first attempt, idempotent retry, private by default, already linked, thumbnail resume; a lost
  answer resumed only with the original values; a refused first attempt can be corrected; six
  simultaneous exports share one key and create one asset); why a result cannot be imported
  (`blockedCode`); a refused token is `502`; delete and the public routes make no Repository call.
- `make e2e` imports from the live Repository in the test project. The export step is opt-in
  (`E2E_REPOSITORY_EXPORT=1`), because it leaves an asset there.
