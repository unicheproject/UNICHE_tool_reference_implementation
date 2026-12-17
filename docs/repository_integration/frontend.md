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
| `src/components/ModalDialog.vue` | shared | The popup frame: a native `<dialog>` labelled by its title, a close button; Escape closes; focus starts on an `autofocus` field and returns to the opener; `closable=false` while something must not be interrupted |
| `src/components/AddAssetDialog.vue` | tool | The "Add asset" popup: choice, upload form, and the search |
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

### Add asset

Opened by "Add asset" on the project page. Two choices:

- **Upload from your computer**: with more than one kind, a kind selector; the file input (several
  files for images, one for a kind with a thumbnail); for such a kind, a second input for the
  thumbnail.
- **Search in UNICHE Repository**: switches the popup to the search below.

Back returns to the choice, Cancel closes.

### Search in UNICHE Repository

- A search box and a **Search** button (Enter also searches). With more than one kind, a kind
  selector next to the box; the Repository takes one type per request.
- The results, one row each: preview image, title (at most three lines; the whole title is in the
  tooltip and for screen readers), creator ("Creator not recorded" when there is none), source,
  licence ("License not stated" when there is none), and an **Import** button whose accessible
  description is the title. A result that cannot be imported says why in its own row
  ("Cannot be imported: …", from `blocked`); one already in the project says so as a state, not
  as an error (`blockedCode` `ALREADY_IMPORTED`). Nothing is filled in that the record does not
  say.
- No result: "No images found for …", with a hint on how the Repository matches. Before the first
  search: a hint, no list.
- "Show more results" when the backend returned `nextCursor`.
- **Import** copies the asset into the project. The popup **stays open** with the query, the
  results and the scroll position, so several items can be imported in a row; the result then
  reads "Added to this project as *file name*" and takes the focus, and the page reloads its
  assets behind the popup. A failed import shows its message inside that result, with "Try again"
  when retrying can help. A polite live region announces searching, the number of results and
  each import.
- The footer says **Cancel**, and **Done** once something was imported. New assets are marked
  "Just added" in the page's list.

Previews load through `AuthedImage` from the backend's preview route, never from the Repository.

### Repository info

Opened by the "Source and rights" icon on a linked asset; titled with the asset's title. Left: the
asset (the image, or the thumbnail of a 3D model). Right, in two sections that say which is which:

- **Attribution saved in this project**, from the tool's own record, so it is always there:
  imported or exported, when, whether by the current user; then title, creators, source (with a
  link to the original record when there is one) and licence. A field the record lacks reads "Not
  recorded".
- **Current record at the UNICHE Repository**, read live when the popup opens: source,
  visibility, whether the licence forbids changes, whether the user created it; the metadata
  (titles, creators, licence and copyright first, then descriptions, subjects, keywords, places,
  dates, periods), or a line saying the record states no licence; links to the record at its
  source; `newerVersion` as a note. If the lookup fails, this section says that the current record
  could not be loaded and may differ from the saved attribution, with the error and its action;
  the saved section stays. `available: false`: the Repository no longer shows the asset; the copy
  and its attribution are not affected.
- The Repository ID, for reference.

It is read-only. *Design:* when the Repository names the user as owner and the asset is not
read-only, the right side becomes `RepositoryMetadataForm` with **Save as new version**. No asset
has an owner today ([open question 1](./README.md#open-questions)).

### Export to UNICHE Repository

Opened by the export icon on an asset that is not linked. Left: the asset, captioned with its file
name. Right: one sentence on where the copy goes and that it cannot be deleted or edited from the
tool, then:

- **Who can see it at the Repository**: Private (default; not listed in Repository searches, but
  someone with its Repository ID may still open it, see [open question 2](./README.md#open-questions))
  or Public.
- The metadata form, with **every field the Repository accepts**
  ([repository-api.md](./repository-api.md#metadata)): Identity (type fixed to the asset's kind,
  titles, creators) and Rights are open; descriptions, subjects, keywords, place and time are
  under "More details".

The title starts as the file name without its ending, to be corrected; an empty title is reported
beside the field, which gets the focus. The primary button says what will happen: **Export as
private** or **Export as public**. While the request runs the button reads "Exporting…", nothing
can be submitted twice, and the popup cannot be closed; there is no percentage, because the upload
is one request that reports no progress.

On success the popup shows the outcome from the Repository's answer: title, visibility, local
asset and Repository ID, with **Show Repository details** (the info popup) and **Close**. Nothing
is shown as saved before that answer.

After a failure that may have left an export behind (anything but a `400`), the page reloads the
asset and the popup switches to **finishing** it: it shows when the export started and the title
and visibility it was started with, explains that it may already exist at the Repository, and
offers **Finish export**; the form is gone, because the backend accepts only the original values
(`409 EXPORT_PENDING`). An asset in that state is marked "Export to the Repository not finished"
in the list, and its export icon opens the same view.

### The metadata form

The form binds to a flat *draft* (`metadata.ts`), and `toMetadata()` turns the draft into the
Repository's object, leaving out every row and field the user left empty. Repeating groups
(titles, creators, places, dates) use `RepeatList`. Option lists follow the `x-options` of the
OpenAPI document; when `make repository-api-check` reports a change there, `options.ts` is one of
the files to look at.

## On each asset

| Asset | Icon | Opens |
|---|---|---|
| linked (imported or exported) | Source and rights | the info popup |
| not linked | Export to UNICHE Repository (Finish export, when one did not finish) | the export popup |

Both are buttons with an accessible name, below the asset next to Remove. Export is shown only to
users who may change the project. Under a linked asset the page also prints the attribution line
(creator, licence), as the public view does.

A 3D asset is shown by its thumbnail, with a "3D model" label. Viewing the model itself is outside
this integration.

**Remove** on a linked asset carries the hint: "Removes the copy from this project. The asset at
the UNICHE Repository is not deleted."

## Errors

Through `ErrorNotice`, as elsewhere, which offers the one action that can help:

| Answer | Shown | Action |
|---|---|---|
| `503` / no connection | "The UNICHE Repository did not answer. Your project is not affected; please try again." | **Try again** |
| `502 REPOSITORY_AUTH_REJECTED` | The Repository did not accept the sign-in; sign in again, and if it keeps happening an administrator should check the tool's access. | **Sign in again** (the IdP redirect; what was typed in the popup is lost) |
| `403`, `409`, `422` | The backend's message (not allowed, already linked, cannot be imported, …) | none: repeating it changes nothing |

Errors stay where they happened: a failed import inside its search result, a failed lookup in the
"current record" section of the info popup, a failed export above the export form. The search
text and the form values are kept. The project page itself never depends on the Repository: it
lists and shows assets from the tool's own data.

## The experience app

`tool_experience` shows each asset's attribution under it (title, linked to the record's page at
its source; creator; licence as a link) and shows a 3D asset by its thumbnail with a download link
for the model. It reads this from `/api/v1/public/**` like everything else and has no code for the
Repository.
