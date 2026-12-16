# Frontend integration

What the Catalogue integration means for the two frontends.

**Status: design, not implemented.**

## `tool_authoring_frontend`

The authoring app never calls the Catalogue. It calls the tool backend's project routes
([backend.md](./backend.md#routes-of-the-tool-backend)) with the token it already has, through the
existing `authorizedFetch`. No new configuration and no new origin to register anywhere.

### Project list

The landing view after sign-in: the author's projects of this tool, from `GET /api/v1/projects`.
Each entry shows the name and the organisation. An empty list is a normal state, with a sentence
that says why: the user has no projects for this tool yet.

### Opening a project, and deep links

A project has an address that contains its Catalogue UUID, and the Portal links to the tool with
`?project={uuid}`. Two consequences:

- The login redirect must bring the user back to the **same URL, query included**. The IdP
  integration already does this (`login()` uses the current address, and the cleanup after login
  keeps the application's own query parameters).
- Opening an address is the first time the tool hears of that project. The backend provisions it
  on the fly; the frontend does nothing special.

`404` is shown as "Project not found" without guessing whether it was deleted or the user lacks
access. The Catalogue does not tell, on purpose.

### New project

- The organisation picker is filled from `GET /api/v1/organisations/managed`, preselected when
  there is one entry.
- When the list is empty, the user is a curator: **New project** is not offered, and a line points
  to the Portal, where a manager creates projects.
- The form asks for a name and a slug. The slug is derived from the name as the user types
  (lower case, hyphens) and stays editable; it must match `[a-z0-9][a-z0-9-]{1,62}` and cannot be
  changed later, which the form says.
- A slug that is already taken comes back from the Catalogue as an error on that field.

### Rename and delete

Both are offered to everyone who can open the project, and the Catalogue decides. A `403` becomes
a plain message: "Only a manager of the organisation can rename or delete a project." The
alternative, hiding the buttons for curators, needs the frontend to know the user's role per
organisation; it can be added from `GET /api/v1/organisations/managed` and is a refinement, not a
control.

### Rules for the UI

- **The UI never decides access.** Hiding a control is a courtesy to the user. The backend, asking
  the Catalogue, is the control.
- **Statuses are distinct**: `401` signs in again (already handled centrally); `403` explains;
  `404` says not found; `503` says the platform is temporarily unavailable and offers a retry. A
  `503` must not look like "you have no projects".
- **No authorization data in web storage**, for the same reason tokens are not kept there.

## `tool_experience`

Not involved. The experience app is anonymous, the Catalogue accepts no anonymous call, and the
tool backend makes no Catalogue call on a public route. The audience sees what the tool's own
database marks as visible, through `/api/v1/public/**`.

Which projects those are is a decision inside the tool, listed as an open question in the
[overview](./README.md#open-questions).
