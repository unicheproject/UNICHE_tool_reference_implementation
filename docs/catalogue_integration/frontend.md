# Frontend integration

What the Catalogue integration means for the two frontends.

**Status: implemented.**

## `tool_authoring_frontend`

The authoring app never calls the Catalogue. It calls the tool backend
([backend.md](./backend.md#routes-of-the-tool-backend)) with the token it already has. There is no
new origin to register anywhere.

| Path | Holds |
|---|---|
| `src/platform/auth.ts`, `src/platform/http.ts` | sign-in, and the one function that sends requests: token attached, failures turned into `ApiError` |
| `src/api/organisations.ts`, `projects.ts`, `assets.ts` | one module per resource: calls and types, nothing else |
| `src/router.ts` | the three pages |
| `src/views/` | `OrganisationsView`, `OrganisationView`, `ProjectView` |
| `src/components/` | `AuthedImage`, `ErrorNotice`, `Diagnostics` |

### Pages

| Address | Page |
|---|---|
| `/` | choose an organisation |
| `/organisations/{orgId}` | the organisation and its projects of this tool; **New project** |
| `/projects/{projectId}` | one project |
| `/?project={uuid}` | the Portal's deep link; goes to `/projects/{uuid}` |

**Organisations.** The list is what the Catalogue lets the user reach: organisations they manage
or are a member of, and organisations in which a project was shared with them (all of them for a
platform admin). So
every entry is eligible, and when there is none the page says "No organisation found". An
organisation with an image in the Catalogue shows it next to its name, here and on its own page.

**Organisation.** Name, image, and the projects of this tool the user can see: all of them for a
manager; for a member the ones they created or curate, for a curator the shared ones. **New
project** is offered when `canCreateProject` is true (managers and members). The
form asks for a title, a slug and a description. The slug follows the title as the user types
(lower case, hyphens) and stays editable; it must match `[a-z0-9][a-z0-9-]{1,62}` and cannot be
changed later, which the form says. A slug that is taken comes back as the Catalogue's message.

**Project.**

| Part | Lives in | Who changes it |
|---|---|---|
| title | Catalogue | whoever may edit the project |
| image | Catalogue (the project's branding image) | whoever may edit the project |
| description (plain text) | tool | whoever may edit the project |
| assets (images) | tool | whoever may edit the project |
| published | tool | manager of the organisation, admin |

"Whoever may edit the project": managers of the organisation, its curators, its creator while a
member, admins. Controls a user may not use are not rendered (`project.canEditDetails` for title
and image, `project.canPublish` for publication). An archived project is shown
without any controls. Each part saves on its own, so nothing is half-saved.

### Deep links

A project's address contains its Catalogue UUID, and the Portal links to a tool with
`?project={uuid}`. Opening either signed out goes through the IdP and returns to the same address:
`login()` uses the current address, and the router is created only after the login redirect's
parameters were removed from it. Opening an address is the first time the tool hears of that
project; the backend provisions it on the fly and the frontend does nothing special.

`404` is shown as "Project not found" without guessing whether it was deleted or the user lacks
access. The Catalogue does not tell, on purpose.

### Images behind a token

Organisation images, project images and assets are served by protected routes, and an `<img src>`
cannot send a bearer token. `AuthedImage` fetches the bytes with the token, shows them through an
object URL and releases it afterwards.

### Rules for the UI

- **The UI never decides access.** Hiding a control is a courtesy to the user. The backend, asking
  the Catalogue, is the control, and its refusal is shown as a message.
- **Statuses are distinct** (`platform/http.ts`): `401` signs in again; `403` explains; `404` says
  not found; `409` shows the reason; `503` says the platform is temporarily unavailable and offers
  a retry. A `503` must not look like "you have no organisations".
- **No authorization data in web storage**, for the same reason tokens are not kept there.

## `tool_experience`

Anonymous, as before: no sign-in, no token, and no path to the Catalogue. It shows the projects
authors published, from `/api/v1/public/**`: a list, and a page per project with title,
organisation name, image, description and assets. Public images need no token, so plain `<img src>`
is used here.

What it shows of the Catalogue's data (title, organisation name, image) is the tool's own copy,
the [public snapshot](./backend.md#publication-and-the-public-snapshot).
