# UNICHE tool reference implementation

A working skeleton that real UNICHE tools use as a template: one Spring Boot backend, two Vue
frontends and a PostgreSQL database behind Traefik, wired together with Docker Compose.

To run it, follow [QUICKSTART.md](./QUICKSTART.md): `make up`, then open the URLs below.

## Components

| Service | What it is | Development URL |
|---|---|---|
| `traefik` | Reverse proxy; the only published port | http://traefik.localhost/dashboard/ |
| `tool_authoring_backend` | Spring Boot 4, Java 21, Maven | http://uniche-tool-authoring-api.localhost |
| `tool_authoring_frontend` | Vue 3, Vite, TypeScript, pnpm; for authors, who sign in | http://uniche-tool-authoring.localhost |
| `tool_experience` | Vue 3, Vite, TypeScript, pnpm; for the audience, anonymous | http://uniche-tool-experience.localhost |
| `tool_db` | PostgreSQL 18 | not routed; `localhost:5432` in development |

```
browser ──▶ traefik :80 ──┬─▶ tool_authoring_frontend   (Vite dev server)
                          ├─▶ tool_experience           (Vite dev server)
                          └─▶ tool_authoring_backend ──▶ tool_db
```

Both frontends call the backend from the browser. They are different origins from the API, so the
backend carries an explicit CORS allow-list (`CORS_ALLOWED_ORIGINS`).

Authors sign in to `tool_authoring_frontend` through the UNICHE IdP (Keycloak, OIDC with PKCE), and
the backend validates their bearer tokens as an OAuth2 resource server. `tool_experience` is
anonymous and can reach only `/api/v1/public/**`. Details:
[docs/idp_integration](./docs/idp_integration/README.md).

What a signed-in author may do is decided by the UNICHE Catalogue, which the backend asks with the
author's own token. Details: [docs/catalogue_integration](./docs/catalogue_integration/README.md).

## What the tool does

A project in this template is deliberately simple: a title, an image, a long description and a
set of assets (images and 3D models), uploaded or imported from the UNICHE Repository.

- **Authoring**: choose an organisation → see its projects and create one → edit a project
  (title, image, description, assets) and publish it. Managers of an organisation create projects
  and edit and publish all of them; members create projects and edit the ones they created;
  curators edit the projects shared with them. Only managers (and admins) publish.
- **Experience**: anyone sees the published projects.

Organisations, projects, titles and project images live in the Catalogue; descriptions, assets and
the published flag live in this tool. An asset can be imported from the UNICHE Repository or
exported to it; the tool keeps its own copy and records where it came from
([docs/repository_integration](./docs/repository_integration/README.md)).

To build the same thing in another stack, read [docs/architecture.md](./docs/architecture.md).

## Layout

```
compose.yaml             topology: services, routing, environment
compose.override.yaml    local development: dev images, bind-mounted source, hot reload
.env.example             every variable, documented; copy to .env
Makefile                 setup, up, down, clean, ps, logs, smoke, e2e, catalogue-api-check, repository-api-check, backend-test, backend-compile
scripts/smoke.sh         checks the URLs, the route rules and CORS of the running stack
scripts/api-snapshot.sh  compares the live Catalogue and Repository APIs with the copies tracked in docs/
e2e/                     browser test against the live IdP and Catalogue (needs two test users)
docs/                    architecture and porting guide; one folder per platform integration
tool_authoring_backend/  Spring Boot application
tool_authoring_frontend/ Vue application for authors
tool_experience/         Vue application for the audience
```

The two frontends are independent projects, not a workspace, so a tool can copy only the one it
needs.

## Scope

Done: the stack comes up, authors sign in against the UNICHE IdP, the backend validates their
tokens and asks the Catalogue what they may do, and the authoring and experience flows above work
against the live platform. The database schema is managed by Liquibase.

Not yet: a registry entry for this tool in the Catalogue (it runs under the slug `iguide`
meanwhile; see the warning in `.env.example`), deleting a project from the tool, the background
reconciliation of projects deleted elsewhere, HTTPS, production images and CI. The platform contract a tool has to implement (tokens, authorization,
project lifecycle) is described in the `UNICHEauthoringToolReferenceImplementation` integration
reference.
