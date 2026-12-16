# Repository integration in the authoring UI

**Status: implemented**, except editing in the info popup, which is a design.

Everything the user does with the Repository happens in **popups** opened from the project page.
That is deliberate: another tool can adopt the same popups without rearranging its own screens.
The only things a host page must show itself are the two icons on each asset.

The browser never calls the Repository. Every call goes to the tool's backend through
`platform/http.ts` ([backend.md](./backend.md#routes)).

## Where the code is

| Path | Layer | Content |
|---|---|---|
| `src/platform/repository/api.ts` | platform | The calls to the backend's Repository routes, and the types (search result, metadata, info) |
| `src/platform/repository/options.ts` | platform | Languages, licences, place roles: the `x-options` lists of the OpenAPI document |
| `src/platform/repository/metadata.ts` | platform | The form's draft object and its conversion to the Repository's metadata |
| `src/platform/repository/RepositorySearch.vue` | platform | Search box, results, Import |
| `src/platform/repository/RepositoryInfoDialog.vue` | platform | The info popup |
| `src/platform/repository/RepositoryExportDialog.vue` | platform | The export popup |
| `src/platform/repository/RepositoryMetadataForm.vue`, `RepeatList.vue` | platform | The metadata form and its add/remove rows |
| `src/platform/repository/RepositoryMetadataView.vue` | platform | The metadata, read-only |
| `src/components/ModalDialog.vue` | shared | The popup frame: a native `<dialog>`, a title, a close button; Escape closes |
| `src/components/AddAssetDialog.vue` | tool | The "Upload asset" popup: choice, upload form, and the search |
| `src/api/assets.ts` | tool | Assets and asset kinds of this tool |

`src/platform/repository/` is platform code: it is the same for every UNICHE tool and knows
nothing about this tool's project page. Its components take a project id, an asset id and a
preview path as props and report back with events (`imported`, `exported`, `close`); the page
reloads its own list. `AddAssetDialog` is tool code because it knows how *this* tool uploads.

## Asset kinds

A kind says what the tool accepts, in one place, the backend's `AssetKinds`:

| Field | `image` | `3d` |
|---|---|---|
| Repository `type` | `image` | `3d` |
| Accepted files | PNG, JPEG, WebP | binary glTF (`.glb`) |
| Size limit | `ASSET_MAX_BYTES` | `ASSET_3D_MAX_BYTES` |
| Thumbnail required | no | yes, an image the user supplies |

The page loads the list from `GET /asset-kinds` and hands the popups the kinds they should offer:

```vue
<AddAssetDialog :project-id="project.id" :kinds="kinds" @added="assetsChanged" />
```

The reference implementation passes all of them. To let a page handle images only, pass
`kinds.filter((k) => k.name === 'image')`; the kind selector disappears and every search is for
images. To teach the tool a new kind (video, say), add a row to the backend's table and a
signature to its file-type detection; the frontend needs no change.

The tool does not generate thumbnails. Uploading a 3D model from the computer asks for two files,
the model and its thumbnail, and the Upload button stays disabled without both. Importing one
takes the thumbnail the Repository holds.

## The popups

### Upload asset

Opened by "Upload asset" on the project page. Two choices:

- **Upload from your computer**: with more than one kind, a kind selector; the file input (several
  files for images, one for a kind with a thumbnail); for such a kind, a second input for the
  thumbnail.
- **Search in UNICHE Repository**: switches the popup to the search below.

Back returns to the choice, Cancel closes.

### Search in UNICHE Repository

- A search box and a **Search** button (Enter also searches). With more than one kind, a kind
  selector next to the box; the Repository takes one type per request.
- The results: preview image, title, creator, source, licence (as a link), and an **Import**
  button. A result that cannot be imported shows why instead of the button.
- No result: "No assets found for …". Before the first search: a hint, no list.
- "Load more" when the backend returned `nextCursor`.
- **Import** copies the asset into the project and **closes the popup**; the page reloads its
  assets. While it runs, the buttons are disabled. A failure stays in the popup as a message.
- **Cancel** closes without importing.

Previews load through `AuthedImage` from the backend's preview route, never from the Repository.

### Repository info

Opened by the Repository icon on a linked asset. Left: the asset (the image, or the thumbnail of a
3D model). Right:

- whether the copy was imported or exported, when, and whether by the current user (from the
  tool's own record, so it shows even when the Repository cannot be asked);
- badges: source, visibility, "read-only by licence", "yours";
- the metadata, read live: every title and description by language, creators, subjects,
  keywords, places, dates, periods, licence, copyright statement;
- a link to the record's page at its source, when there is one;
- `newerVersion`: a note that the Repository holds a newer version than the one this copy was
  taken from;
- `available: false`: "This asset is no longer available at the UNICHE Repository", with the
  attribution that was stored with the copy.

It is read-only. *Design:* when the Repository names the user as owner and the asset is not
read-only, the right side becomes `RepositoryMetadataForm` with **Save as new version**. No asset
has an owner today ([open question 1](./README.md#open-questions)).

### Export to UNICHE Repository

Opened by the export icon on an asset that is not linked. Left: the asset. Right: a form with
**every field the Repository accepts** ([repository-api.md](./repository-api.md#metadata)), plus
visibility:

- Identity: type (fixed to the asset's kind), titles (at least one; language + text), descriptions,
  creators, subjects, keywords.
- Place, Time, Rights (licence chosen from the Repository's list, copyright statement).
- Visibility: private (default) or public.

The title starts as the file name without its ending, to be corrected. **Export** creates the
asset; on success the popup closes and the asset shows the Repository icon. The popup states that
an export cannot be undone from the tool. After a failure, Export can simply be pressed again: the
backend resumes the same export.

### The metadata form

The form binds to a flat *draft* (`metadata.ts`), and `toMetadata()` turns the draft into the
Repository's object, leaving out every row and field the user left empty. Repeating groups
(titles, creators, places, dates) use `RepeatList`. Option lists follow the `x-options` of the
OpenAPI document; when `make repository-api-check` reports a change there, `options.ts` is one of
the files to look at.

## On each asset

| Asset | Icon | Opens |
|---|---|---|
| linked (imported or exported) | Repository info | the info popup |
| not linked | Export to UNICHE Repository | the export popup |

Both are buttons with an accessible name, below the asset next to Remove. Export is shown only to
users who may change the project. Under a linked asset the page also prints the attribution line
(creator, licence), as the public view does.

A 3D asset is shown by its thumbnail, with a "3D model" label. Viewing the model itself is outside
this integration.

**Remove** on a linked asset carries the hint: "Removes the copy from this project. The asset at
the UNICHE Repository is not deleted."

## Errors

Through `ErrorNotice`, as elsewhere. A `503` from a Repository route reads "The UNICHE Repository
did not answer. Your project is not affected; please try again." The project page itself never
depends on the Repository: it lists and shows assets from the tool's own data.

## The experience app

`tool_experience` shows each asset's attribution under it (title, linked to the record's page at
its source; creator; licence as a link) and shows a 3D asset by its thumbnail with a download link
for the model. It reads this from `/api/v1/public/**` like everything else and has no code for the
Repository.
