# Repository integration in the authoring UI

**Status: design, not implemented.**

Everything the user does with the Repository happens in **popups** opened from the project page.
That is deliberate: another tool can adopt the same popups without rearranging its own screens.
The only things a host page must show itself are the two icons on each asset.

The browser never calls the Repository. Every call goes to the tool's backend through
`platform/http.ts` ([backend.md](./backend.md#routes)). `tool_experience` has no part in this.

## Where the code goes

| Path | Content |
|---|---|
| `src/platform/repository/api.ts` | The calls to the backend's Repository routes, and the types |
| `src/platform/repository/kinds.ts` | The asset kinds, loaded once from `GET /asset-kinds` |
| `src/platform/repository/options.ts` | Languages, licences, place roles: the `x-options` lists of the OpenAPI document |
| `src/platform/repository/*.vue` | The popups and the metadata form, below |
| `src/components/ModalDialog.vue` | The shared popup frame: a native `<dialog>`, a title, a close button, Escape closes |

`src/platform/repository/` is platform code: it is the same for every UNICHE tool and knows
nothing about this tool's project page. It talks to the page through props and events only.

## Asset kinds

A kind says what the tool accepts, in one place:

| Field | `image` | `3d` |
|---|---|---|
| Repository `type` | `image` | `3d` |
| Accepted files | PNG, JPEG, WebP | binary glTF (`.glb`) |
| Size limit | `ASSET_MAX_BYTES` | `ASSET_3D_MAX_BYTES` |
| Thumbnail required | no | yes, an image the user supplies |

The list comes from the backend, so upload, search and import follow the same rules. Every popup
takes the kinds it should offer as a prop:

```vue
<AddAssetDialog :project-id="id" :kinds="['image']" @added="reload" />
```

To let a page import 3D models, pass `['3d']` or `['image', '3d']`; nothing else changes. To teach
the tool a new kind (video, say), add a row to the backend's table.

The tool does not generate thumbnails. Uploading a 3D model from the computer asks for two files,
the model and its thumbnail, and refuses to continue without both. Importing one takes the
thumbnail the Repository holds.

## The popups

### Add asset

Opened by "Upload asset". Two choices:

- **Upload from your computer**: the existing upload. With more than one kind, a kind selector;
  for a kind that requires it, a second file input for the thumbnail.
- **Search in UNICHE Repository**: switches the popup to the search below.

Cancel closes it.

### Search in UNICHE Repository

- A search box and a **Search** button (Enter also searches). With more than one kind, a kind
  selector next to the box; the Repository takes one type per request.
- The results: preview image, title, type, creator, licence, source, and an **Import** button.
  A result that cannot be imported shows why instead of the button (too large, no file, already
  in this project).
- No result: "No assets found for …". Before the first search: a hint, no list.
- "Load more" when the backend returned `nextCursor`.
- **Import** copies the asset into the project and **closes the popup**; the page reloads its
  assets. While it runs, the buttons are disabled. A failure stays in the popup as a message.
- **Cancel** closes without importing.

Previews load through `AuthedImage` from the backend's preview route, never from the Repository.

### Repository info

Opened by the Repository icon on a linked asset. Left: the asset (the image, or the thumbnail of a
3D model). Right: the metadata, read live.

- Read-only by default: every field shown as text, with the source, the licence as a link, the
  link to the record's page at its source when there is one, and whether the asset was imported
  or exported, when and by whom.
- When the backend says `editable`: the same fields as a form, with **Save as new version**.
  Saving sends the `etag` the popup was opened with. If the asset changed meanwhile, the popup
  says so and reloads; nothing is overwritten.
- `newerVersion`: a note that the Repository holds a newer version than the one this copy was
  taken from.
- `available: false`: "This asset is no longer available at the Repository." The local copy and
  its stored attribution remain.

Today no asset is editable, because the Repository records no owner
([open question 1](./README.md#open-questions)). The popup must work, read-only, regardless.

### Export to UNICHE Repository

Opened by the export icon on an asset that is not linked. Left: the asset. Right: a form with
**every field the Repository accepts** ([repository-api.md](./repository-api.md#metadata)), in its
four groups, plus visibility:

- Identity: type (fixed to the asset's kind), titles (at least one; language + text), descriptions,
  subjects, keywords, creators.
- Place, Time, Rights (licence chosen from the Repository's list, copyright statement).
- Visibility: private (default) or public.

The title starts as the file name, to be corrected. **Export** creates the asset; on success the
popup closes and the asset shows the Repository icon. The popup states that an export cannot be
undone from the tool.

### The metadata form

Info (when editable) and Export share one component, `RepositoryMetadataForm`, with a `readOnly`
prop. Repeating groups (titles, creators, places, dates) have add and remove buttons. Labels and
option lists follow the `x-label` and `x-options` of the OpenAPI document; when
`make repository-api-check` reports a change there, `options.ts` is one of the files to look at.

## On each asset

| Asset | Icon | Opens |
|---|---|---|
| linked (imported or exported) | Repository info | the info popup |
| not linked | Export to UNICHE Repository | the export popup |

Both are buttons with an accessible name, placed below the asset next to Remove. Export is shown
only to users who may change the project. Under a linked asset the page also prints the
attribution line (title, creator, licence), as the public view does.

A 3D asset is shown by its thumbnail, with a label saying it is a 3D model. Viewing the model
itself is outside this integration.

**Remove** on a linked asset says what it does: "Removes the copy from this project. The asset at
the UNICHE Repository is not deleted."

## Errors

Through `ErrorNotice`, as elsewhere. `503` reads "The UNICHE Repository did not answer. Your
project is not affected; try again." The project page itself never depends on the Repository: it
lists and shows assets from the tool's own data.
