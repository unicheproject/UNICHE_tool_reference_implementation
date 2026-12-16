# UNICHE tool reference implementation

A working skeleton that real UNICHE tools use as a template: one Spring Boot backend, two Vue
frontends and a PostgreSQL database behind Traefik, wired together with Docker Compose.

To run it, follow [QUICKSTART.md](./QUICKSTART.md): `make up`, then open the URLs below.

## Components

| Service | What it is | Development URL |
|---|---|---|
| `traefik` | Reverse proxy; the only published port | http://traefik.localhost/dashboard/ |
| `tool_authoring_backend` | Spring Boot 4, Java 21, Maven | http://uniche-tool-authoring-api.localhost |
| `tool_authoring_frontend` | Vue 3, Vite, TypeScript, pnpm; for authors, who will sign in | http://uniche-tool-authoring.localhost |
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

## Layout

```
compose.yaml             topology: services, routing, environment
compose.override.yaml    local development: dev images, bind-mounted source, hot reload
.env.example             every variable, documented; copy to .env
Makefile                 setup, up, down, clean, ps, logs, smoke, backend-test, backend-compile
scripts/smoke.sh         checks the URLs and the CORS behaviour of the running stack
docs/                    integration documentation, one folder per platform integration
tool_authoring_backend/  Spring Boot application
tool_authoring_frontend/ Vue application for authors
tool_experience/         Vue application for the audience
```

The two frontends are independent projects, not a workspace, so a tool can copy only the one it
needs.

## Scope

Done: the stack comes up, the three URLs answer, both frontends reach the database through the
backend, authors sign in against the UNICHE IdP and the backend validates their tokens.

Not yet: Catalogue integration, which decides what a signed-in user may do (documented in
[docs/catalogue_integration](./docs/catalogue_integration/README.md), not implemented), database migrations, HTTPS,
production images and CI. The platform contract a tool has to implement (tokens, authorization,
project lifecycle) is described in the `UNICHEauthoringToolReferenceImplementation` integration
reference.
