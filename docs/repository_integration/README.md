# UNICHE Repository integration

How a UNICHE tool works with the UNICHE Repository, the platform's storage for cultural heritage
assets (images, 3D models, video, documents) with their metadata and edit history. A tool uses it
in two directions: it **imports** an asset somebody already stored there, and it **exports** an
asset its own user uploaded, so that other tools can use it.

**Status: implemented**, except editing a Repository asset's metadata (a new version), which is a
design and waits for [open question 1](#open-questions). Search, import, the info popup, export,
asset kinds and provenance are in the code and covered by `make backend-test` and `make e2e`.
What these documents say about the Repository's behaviour was checked against the live service on
2026-12-16; each such statement is marked *verified*.

| Document | Read it to |
|---|---|
| this file | understand the flows, the rules and what is still open |
| [repository-api.md](./repository-api.md) | see the Repository endpoints a tool calls, what they return and what was verified |
| [backend.md](./backend.md) | the integration in `tool_authoring_backend`: client, routes, flows, errors |
| [frontend.md](./frontend.md) | the popups in the authoring UI and the configurable picker |
| [provenance.md](./provenance.md) | what the tool stores about each asset, ownership, deletion, attribution in the public view |
| [repository-openapi.yaml](./repository-openapi.yaml) | the Repository's OpenAPI document as it was when this integration was last checked against it |

## The Repository

| | |
|---|---|
| API base URL | `https://ai-gateway.uniche-eccch.eu/api/v1/repository` (`REPOSITORY_BASE_URL`) |
| **API documentation (Swagger UI)** | **https://ai-gateway.uniche-eccch.eu/docs?urls.primaryName=UNICHE+Repository** |
| OpenAPI document (machine-readable) | https://ai-gateway.uniche-eccch.eu/repository.yaml (`REPOSITORY_OPENAPI_URL`) |
| Authentication | every endpoint needs `Authorization: Bearer <token>` from the realm `uniche`, with `aud: uniche-platform` |

The Repository is reached through the platform's API gateway. It is a deployed, shared service: a
tool never runs its own. The token a tool already has for its user (see
[../idp_integration](../idp_integration/README.md)) is accepted as it is; the audience is the same
one the tool's backend requires (*verified*).

The Swagger UI is the authoritative description of the API. These documents explain how a tool
*uses* it; when the two disagree, the Swagger UI is right and this folder needs an update.

The Repository says about itself: "This is storage, not search." Its list endpoint finds assets by
a piece of their title or creator and nothing more. Search across ECCCH, Europeana and partners
belongs to another platform service (AssetIQ), which is outside this integration. The design keeps
search behind one backend method so that it can be pointed elsewhere later.

### Following changes of the API

[`repository-openapi.yaml`](./repository-openapi.yaml) is a tracked copy of the OpenAPI document,
stored byte for byte. It records which version of the API this integration was written and tested
against.

```bash
make repository-api-check     # compares the live document with the copy; prints the diff, exits 1 on a change
make repository-api-update    # replaces the copy with the live document
```

When the check reports a change: read the diff, look at the endpoints this tool uses
([repository-api.md](./repository-api.md#endpoints)), adapt `platform/repository` (models, client),
the option lists of the metadata form (`src/platform/repository/options.ts`) and these documents,
then update the copy **in the same commit**. The copy always
means "the version this integration was last checked against". Never edit it by hand.

## The model

| Term | Meaning |
|---|---|
| asset (Repository) | A record at the Repository: an id, an owner (or none), a visibility, and a chain of versions. |
| version | One saved state of an asset's metadata. Never changes. Every edit adds a version. |
| file | Bytes attached to a version, with a role: `primary` (the work itself) or `thumbnail` (a small preview image). |
| project asset (tool) | A row in the tool's `project_asset` table with the bytes in the tool's own storage. This is what the tool shows and serves. |
| link | The provenance fields on a project asset that say which Repository asset it came from (`imported`) or went to (`exported`). |

The Repository has **no notion of a project or of a tool**. An asset there is not "in" a Catalogue
project. Which project uses which Repository asset is known only to the tool, through the link.

## The flows

A project asset is always a **local copy**. The tool never serves bytes from the Repository to its
audience and the public view never depends on the Repository being up.

1. **Add an asset.** "Add asset" opens a popup with two choices: *Upload from your computer*
   (the existing upload) or *Search in UNICHE Repository*.
2. **Search and import.** The user types a term and presses Search. The backend asks the
   Repository on the user's behalf and returns the matching assets of the kinds the tool accepts.
   Import on a result downloads the file into the tool's storage and records the link and the
   attribution; the popup stays open for the next import.
3. **Repository info.** Every linked asset carries an icon that opens a popup: the asset on the
   left, its metadata on the right, read live from the Repository. It is read-only. *Designed, not
   implemented:* when the Repository says the asset belongs to the user, the same popup lets them
   edit the metadata, and saving creates a new version.
4. **Export.** Every asset that is not linked carries another icon: *Export to UNICHE
   Repository*. The popup shows the asset on the left and, on the right, every metadata field the
   Repository accepts. Exporting creates the asset at the Repository and records the link. From
   then on the asset shows the Repository info icon instead.
5. **Delete.** Deleting a project asset removes the tool's row and bytes. **It never deletes
   anything at the Repository**, whether the asset was imported or exported.

## The rules

1. **Only the backend calls the Repository.** The browser never does: the gateway's CORS policy
   would not allow it (*verified*: it permits `GET` and `POST` with `Authorization` only), and a
   proxy keeps validation, limits and provenance in one place.
2. **The user's own token is forwarded, unchanged.** The tool has no credentials of its own for
   the Repository. What the user may see or change there is the Repository's decision.
3. **Project access comes first.** Every Repository route of the tool sits under a project and
   goes through `ProjectAccess`, like every other project route
   ([../catalogue_integration](../catalogue_integration/README.md)). Importing, exporting and
   editing need write access to the project.
4. **A failure never invents an answer.** Anything but a clear reply from the Repository becomes
   `503`. It never blocks what the tool can do alone: listing, showing and deleting project assets
   work while the Repository is down.
5. **Imported bytes are checked like uploaded ones**: size limit, type detected from the bytes,
   and the checksum the Repository declares.
6. **Who owns an asset is what the Repository says**, at the moment of asking. The tool records
   who exported an asset, for display, but never grants an edit on its own record.
7. **Attribution travels with the copy.** The licence, title, creator and source of an imported
   asset are stored with it and shown wherever the asset is shown, including the public view.
8. **Which kinds of asset the tool handles is configuration**, not code: see
   [frontend.md](./frontend.md#asset-kinds). The reference implementation starts with images and
   3D models; a 3D model needs a thumbnail image, which the user supplies.

## Open questions

Found while testing the live service. They are for the Repository's team; the design notes where
each one bites.

1. **A created asset has no owner, so nobody can edit or delete it.** An asset created with
   `POST /assets:upload` came back without `ownerId`. After that, `POST /assets/{id}/versions`
   and `DELETE /assets/{id}` answer `403 only the owner can edit an asset` / `only the owner can
   delete an asset`, for the creator and for a platform administrator alike. The token came from
   the gateway's documentation login (client `dev-cli`). The same happens with a token from this
   tool's own client (`ref-implementation-web`): an asset exported through the tool on 2026-12-16
   also has no owner. Until this is settled, the "edit your own asset" half of the Repository
   info popup cannot work, which is why it is not implemented, and an export cannot be undone.
2. **An ownerless private asset is invisible in lists but readable by id.** The same asset does
   not appear in `GET /assets` under any filter, yet `GET /assets/{id}` and its files answer `200`
   for both test accounts. Whether a third, unrelated user can read it was not tested.
3. **Search matches title and creator only**, as one piece of text: "ink" finds "Ink Bottle",
   "bottle ink" finds nothing. Keywords are not searched. One `type` per request.
4. **Not verified**: whether a new version keeps the files of the previous one (no version could
   be created, see 1; the existing imported assets suggest it does), the largest upload the
   gateway accepts, and when `createdVia` starts to be filled.

## Things to know

- **Writes go to the live, shared Repository.** There is no test instance. An export made while
  trying the tool is a real asset that other tools can find if it is public. Export test assets
  as `private`, with a title that says what they are.
- **Two leftover test assets exist**: `01a27f5b-dc57-7e42-97c8-46acc179bd82` and
  `01a27f70-3b32-7b2b-8104-94d92763bc6c`, both private and titled "Ref-impl e2e test asset (safe
  to delete)". They were created while verifying the API and the export, and could not be deleted
  (open question 1). They need a Repository administrator to remove them.
- **`make e2e` imports but does not export.** Importing only reads from the Repository. The export
  step runs when asked for (`E2E_REPOSITORY_EXPORT=1 make e2e`) and leaves one more private asset
  there each time, for the same reason.
- **`REPOSITORY_BASE_URL` is required.** A `.env` from before this integration lacks it and the
  backend will not start; copy it from `.env.example`.
- **The Repository holds very little today**: two images from Europeana ("The Milkmaid",
  "Radiomottagare") and one 3D model from ECCCH ("Ink Bottle"). A search for "ink bottle" returns
  the 3D model, so it shows only when the picker accepts the `3d` kind; with images only, use
  "milkmaid".
- **Some assets are read-only by licence** (`readOnly: true`, "Ink Bottle" is one). They can be
  imported; their metadata cannot be changed by anyone but a Repository administrator.
- **Tokens for manual testing**: the Swagger UI's Authorize button signs you in. The tool's own
  client does not allow password logins, by design.
