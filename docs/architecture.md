# Architecture, and how to port it

How the reference implementation is divided, and what each part has to do. It is written for
someone building a UNICHE tool in **another stack**: the module names below are Java packages and
TypeScript files here, but each is described by its job and its contract, so it can be rebuilt in
any language.

**Status: describes the implemented code.**

## Two layers

Everything is in one of two layers, and the line between them is the main thing to copy.

| Layer | What it is | Changes between tools? |
|---|---|---|
| **Platform** | signing in, validating tokens, talking to the Catalogue, deciding access | No. Every UNICHE tool does exactly this. |
| **Tool** | what a project *is* in this tool, and what the audience sees | Yes. This is the part a real tool replaces. |

In this template the tool layer is deliberately small: a project has a description and a set of
images, and can be published. A real tool puts its editor and its content model there and leaves
the platform layer alone.

Dependencies point one way: the tool layer calls the platform layer, never the reverse.

```mermaid
flowchart TB
    subgraph Browser
      AF[authoring frontend<br/>signs in]
      EX[experience frontend<br/>anonymous]
    end
    subgraph Backend
      direction TB
      subgraph tool [Tool layer]
        ORG[organisation]
        PRJ[project]
        AST[asset]
        PUB[publicapi]
        STO[storage]
      end
      subgraph platform [Platform layer]
        SEC[security]
        ACC[access]
        CAT[catalogue client]
      end
    end
    IDP[(UNICHE IdP)]
    CATS[(UNICHE Catalogue)]
    DB[(database)]
    FS[(file storage)]

    AF -- "Bearer token" --> ORG & PRJ & AST
    EX -- "no token" --> PUB
    ORG & PRJ & AST --> ACC --> CAT -- "the user's token" --> CATS
    SEC -. "validates tokens with keys from" .-> IDP
    AF -. "login redirect" .-> IDP
    PRJ & AST & PUB --> DB
    AST & PUB --> STO --> FS
```

## Backend modules

Root package `eu.uniche.tool.authoring` in `tool_authoring_backend`.

### Platform layer

| Module | Job | Contract to keep when porting |
|---|---|---|
| `platform/security` | Validates the bearer token of every request and decides which routes need one. | Signature against the realm's JWKS, issuer, expiry, and `aud` contains `uniche-platform`. Routes are protected unless they are under `/api/v1/public/`. CORS allows exactly the two frontend origins. Gives the rest of the code two things: the user's `sub`, and the raw token. Details: [idp_integration/backend.md](./idp_integration/backend.md). |
| `platform/catalogue` | The only code that calls the Catalogue. An interface (`CatalogueClient`) and one HTTP implementation. | Forwards **the user's own token**, unchanged. Has timeouts. Maps `401`/`403`/`404`/`4xx` through and **everything else to `503`**; a failure is never "allowed". Never logs or stores the token. |
| `platform/access` | Turns "this user wants project X" into a yes or no. | `requireProject(id)`: ask the Catalogue for the project with the user's token; refuse a project of another tool as not found; create or refresh the tool's row for it; return it. It is the only way to obtain a project. Variants refuse archived projects for changes, and non-managers for manager-only actions. A `404` retires the tool's row only if the asker is a manager of its organisation. Short caches only (seconds). |

**Planned:** `platform/repository`, the only code that will call the UNICHE Repository, with the
same contract as `platform/catalogue` (the user's token, timeouts, anything unclear becomes `503`)
and one more rule: URLs are built from the configured base and an id, never taken from a response.
The `asset` module gains import, export and provenance on top of it. Design:
[repository_integration](./repository_integration/README.md).

### Tool layer

| Module | Job | Contract to keep when porting |
|---|---|---|
| `organisation` | The first two pages: organisations to choose from, one organisation's projects, creating a project. | Lists come from the Catalogue, per request, filtered to this tool's slug. Creating a project happens in the Catalogue first ("create-up"); the tool slug comes from configuration, never from the browser. |
| `project` | The companion row and everything about one project. | The row's key is the Catalogue's project UUID. Catalogue fields (title, image) are changed *at the Catalogue* and only copied here; tool fields (description, published) live here only. Publication is for managers and writes the public snapshot. |
| `asset` | Images attached to a project. | Every route goes through the access check of its project. Metadata in the database, bytes in storage, addressed by ids the backend generated. |
| `storage` | Where bytes live, and what counts as an image. | A three-method interface (save, load, delete by key). Types are detected from the file's first bytes, not from what the client claims. |
| `publicapi` | What the anonymous experience app reads. | Read-only, no token, **no Catalogue call**. Serves only published projects, from the tool's own data. |
| `common` | The error shape. | One body for every failure: `{"code", "message"}`, with the HTTP status carrying the meaning. |

The request path through them is always the same:

```
controller  →  access.requireProject(id)  →  catalogue (user's token)  →  companion row
            →  the tool's own work on that row (description, assets, …)
```

### The public snapshot

The anonymous app must show a published project's title, organisation name and image, which
belong to the Catalogue, and the Catalogue answers nobody without a token. So the tool copies
those three when a project is published and whenever they change, and serves the copy. This is
the only place where the tool keeps Catalogue data for longer than a request, and it is the price
of having an anonymous audience. See
[catalogue_integration/backend.md](./catalogue_integration/backend.md#publication-and-the-public-snapshot).

## Frontend modules

### `tool_authoring_frontend/src`

| Module | Layer | Job |
|---|---|---|
| `platform/auth.ts` | platform | The only file that knows the OIDC library. Offers `initAuth`, `login`, `logout`, `getToken` (always fresh), `profile`. Tokens stay in memory. |
| `platform/http.ts` | platform | The only file that calls `fetch` on the API. Attaches the token, turns failures into `ApiError` with a status and a message, signs in again on `401`. |
| `api/*.ts` | tool | One file per resource: typed functions over `platform/http.ts`. No UI, no state. This is the list of what the backend offers. |
| `router.ts` | tool | Addresses of the pages, including the Portal's `?project={uuid}`. |
| `views/*.vue` | tool | One per page. They call `api/*`, hold the page's state and render it. |
| `components/*.vue` | shared | `AuthedImage` (an image behind a token), `ErrorNotice` (a failed call), `Diagnostics`. |

A view never calls `fetch` and never touches a token; an `api` module never renders anything. In
another framework the same four pieces exist under other names: an auth wrapper, an HTTP wrapper,
a client per resource, and pages.

### `tool_experience/src`

`api.ts` (public calls only), `router.ts`, and two views. No `platform/` folder, because there is
no sign-in: this app has no OIDC library and never sends a token.

## Porting checklist

What a tool in any stack must do to be a correct UNICHE tool, in the order to build it:

1. **Validate tokens** on the backend: signature (JWKS of the realm), issuer, expiry, audience
   `uniche-platform`. Protect everything by default.
2. **Sign in from the authoring frontend** with Authorization Code + PKCE (S256) as a public
   client. Keep tokens in memory. Preserve the address across the login redirect.
3. **Call the Catalogue only from the backend, with the user's token.** Fail closed: no answer, no
   access.
4. **Make one access-check function** and route every project-scoped request through it. It asks
   `GET /projects/{id}`, checks the tool slug, and provisions the local row.
5. **Key your data by the Catalogue's project UUID.** No second id, no mapping table. Soft-delete
   rows; address stored content by project id.
6. **List from the Catalogue, live**, filtered by your tool slug. Do not serve lists from your own
   table.
7. **Create projects in the Catalogue first**, adding your tool slug on the backend.
8. **Change Catalogue fields at the Catalogue** (title, image) and let it decide who may. Decide
   yourself only about fields that exist only in your tool, and then from `/me/authorization`.
9. **Keep anonymous routes apart** under one prefix, read-only, served from your own data, with
   an explicit decision about what is public.
10. **Never trust the client** about who may do something or what a file is. The UI hides what a
    user may not do; the backend refuses it.

## What was left simple

A template should be easy to read, so some things a product needs are not here: rich text, paging,
optimistic locking (the last save wins), translations, deleting a project from the tool, the
background [reconciliation](./catalogue_integration/reconciliation.md), production images and
HTTPS.
