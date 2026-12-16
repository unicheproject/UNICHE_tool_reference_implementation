# The Repository API, as a tool uses it

**Status: implemented**, except the edit call (`POST /assets/{id}/versions`), which the tool does
not make yet. The behaviour described here was read from the OpenAPI document and, where marked
*verified*, observed on the live service on 2026-12-16.

The authoritative reference is the Swagger UI:
https://ai-gateway.uniche-eccch.eu/docs?urls.primaryName=UNICHE+Repository. The version this
document was written against is [repository-openapi.yaml](./repository-openapi.yaml), and
`make repository-api-check` says whether the live API has moved since.

All paths below are relative to `REPOSITORY_BASE_URL`
(`https://ai-gateway.uniche-eccch.eu/api/v1/repository`). Every request carries the user's
`Authorization: Bearer <token>`; without it the answer is `401` (*verified*).

## Endpoints

| Call | Used for | Notes |
|---|---|---|
| `GET /assets?q=&type=&cursor=&limit=` | search | `q`: a piece of the title or creator, case ignored. `type`: one of `3d`, `image`, `video`, `document`, `360`, `audio`. `limit` 1 to 100, default 20. |
| `GET /assets/{id}` | import, info popup | Returns the asset with its current version and files, and an `ETag`. |
| `GET /files/{fileId}` | import, preview | The bytes; `Content-Type` is the file's media type. |
| `POST /assets:upload` | export | Multipart: `metadata` (JSON), `file`, optional `visibility` and `sha256`. Header `Idempotency-Key` is required. |
| `POST /assets/{id}/versions/{versionId}/files` then `PUT /uploads/{uploadId}` | export of a thumbnail | Two steps: declare the file, then send its bytes. |
| `POST /assets/{id}/versions` | edit metadata (**not called yet**) | Header `If-Match` is required. Creates a new version. |

Not used: `POST /assets` (create without a file), `PATCH /assets/{id}` (change visibility),
`DELETE /assets/{id}` (the tool never deletes at the Repository), `GET /assets/{id}/versions`,
chunked uploads with `Content-Range`, `POST /external-ids:lookup`, and everything under
`/internal/v1` (not reachable through the gateway).

## Shapes

An asset, shortened (*verified*, the 3D model "Ink Bottle"):

```json
{
  "id": "01a20869-d8f0-7554-910f-6f8855f0e758",
  "visibility": "public",
  "readOnly": true,
  "source": "eccch",
  "currentVersionId": "01a2086e-3dc8-7a05-81fd-c94410591aa4",
  "createdAt": "2026-11-23T12:38:04Z",
  "externalIds": [{ "provider": "eccch", "identifier": "http://echoes-eccch.eu/HDT/FZuJwStf1N1" }],
  "currentVersion": {
    "id": "01a2086e-3dc8-7a05-81fd-c94410591aa4",
    "assetId": "01a20869-d8f0-7554-910f-6f8855f0e758",
    "parentId": "01a2086e-07c0-7ace-a76d-068e99acf1e5",
    "metadata": {
      "identity": {
        "type": "3d",
        "title": [{ "lang": "en", "value": "Ink Bottle", "machineTranslated": false }],
        "description": [{ "lang": "en", "value": "…", "machineTranslated": false }]
      },
      "place": { "places": [{ "role": "currentLocation", "name": "-" }] },
      "rights": { "license": "http://creativecommons.org/licenses/by-nc/4.0/" }
    },
    "rawSource": "…the record as received from its source, 26 KB here…",
    "files": [
      { "id": "01a2086e-3dca-7854-9ef2-4469e702246a", "role": "primary", "status": "available",
        "mediaType": "model/gltf-binary", "sizeBytes": 2935480, "sha256": "9270c4…",
        "url": "/api/v1/repository/files/01a2086e-3dca-7854-9ef2-4469e702246a" },
      { "id": "01a2086e-3dca-7c35-acea-866eac32d0cf", "role": "thumbnail", "status": "available",
        "mediaType": "image/png", "sizeBytes": 234701, "sha256": "a243e0…",
        "url": "/api/v1/repository/files/01a2086e-3dca-7c35-acea-866eac32d0cf" }
    ]
  }
}
```

Things to notice:

- `ownerId` is absent when the asset has no owner. Imported records never have one.
- `source` is `eccch`, `europeana`, `partner` or `local` (created through this API).
- `externalIds[].url`, when present, is the record's page at its source (Europeana gives one).
- A list answer is `{ "items": [ …assets… ], "nextCursor": "…" }`; `nextCursor` is absent on the
  last page. Each item carries its full current version, including `rawSource`. The tool's backend
  drops `rawSource` and everything else the UI does not need before answering the browser.
- Ids are UUIDs (version 7).

### Metadata

`AssetMetadata` is the same object when reading, exporting and editing:

| Group | Fields |
|---|---|
| `identity` (required) | `type` (required), `title[]` (required, at least one; one per language), `description[]` (one per language), `subjects[]` (`label`, `uri`; Getty AAT terms), `keywords[]`, `creators[]` (`name`, `role`, `uri`) |
| `place` | `places[]`: `role` (`findspot`, `currentLocation`, `depicted`), `name`, `uri`, `lat`, `lon` |
| `time` | `dates[]`: `raw` (required), `from`, `to`; `periods[]`: `label`, `uri` |
| `rights` | `copyrightStatement`, `license` (a link, `http(s)://…`) |

A localized text is `{ "lang", "value", "machineTranslated" }`; `lang` is a BCP 47 tag, `und` when
unknown. The OpenAPI document carries the form hints the Repository's own UI uses: `x-label`,
`x-hint`, `x-widget` and `x-options` (the list of languages, of licences, of place roles and of
asset types). The tool's metadata form takes its option lists from there.

## Verified behaviour

| Topic | What was observed |
|---|---|
| Token | A token of the realm `uniche` with `aud: uniche-platform` is accepted. No token: `401`. |
| Search | `q=ink bottle` and `q=ink` find "Ink Bottle"; `q=bottle ink` finds nothing. With `type=image` the 3D model is not returned. An unknown `type` gives `400`. |
| Paging | `limit=1` returns `nextCursor`; passing it as `cursor` continues. |
| ETag | `GET /assets/{id}` returns `ETag: "<currentVersionId>"`. |
| Files | `GET /files/{id}` needs the token, returns the declared media type, and the bytes match the declared `sha256` and `sizeBytes`. No `Content-Disposition`. |
| Upload | `POST /assets:upload` returns `201` with the asset, `Location` and `ETag`; `source` is `local`; no `ownerId`, with a `dev-cli` token and with the tool's own client's token alike. Sending the same request again with the same `Idempotency-Key` returns the same asset. |
| Thumbnail | `POST …/files` with `role: thumbnail` returns `201` with `uploadUrl`; `PUT` of the bytes there returns `204` and the file becomes `available`. The asset's `ETag` does not change. |
| Edit without `If-Match` | `400`. |
| Edit by a non-owner | `403` with `{"title": "only the owner can edit an asset"}`, before `If-Match` is looked at. Also for an administrator, and also on assets nobody owns. |
| Unknown asset | `404` with `{"title": "asset not found"}`; the same for an id that is not a UUID. |
| CORS | Preflight from a tool origin: `GET,POST` and the `Authorization` header only. A browser could not send `If-Match`, `Idempotency-Key` or a `PUT`. |

See [Open questions](./README.md#open-questions) for what was found broken or could not be tested.

## Errors

Errors come in two shapes. The Repository's own are `application/problem+json`:
`{ "title", "detail"?, "code"? }`. Validation failures raised by the gateway's request decoder
are `{ "error_message": "…" }` with `400` or `401`. A client must accept both.

| Status | Meaning | `code` (on `409`) |
|---|---|---|
| `400` | Malformed request, a missing required field or header, an unknown enum value | |
| `401` | Missing, expired or invalid token | |
| `403` | Signed in, but not allowed: a private asset of somebody else, or an edit by a non-owner | |
| `404` | No such asset, version, file or upload, or it is not visible to the caller | |
| `409` | The request clashes with the asset's state | `read_only` (the licence forbids changes), `duplicate_asset` (with `existingAssetId`), `incomplete_upload`, `bad_offset`, `upload_in_progress`, `checksum_mismatch` |
| `412` | The asset changed since the `ETag` was read. Reload and try again. | |

An error of `POST /assets:upload` that happens after the asset was created carries `assetId`,
`uploadId` and `uploadUrl`. The way out is always the same: send the same request again with the
same `Idempotency-Key`.
