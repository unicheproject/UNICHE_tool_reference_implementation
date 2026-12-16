# Integration documentation

Start with [architecture.md](./architecture.md): how the code is divided into a platform layer and
a tool layer, what each module must do, and a checklist for building the same thing in another
stack.

Then one folder per platform integration a UNICHE tool needs. Each folder describes the contract
and how this reference implementation meets it.

| Folder | Integration | Status |
|---|---|---|
| [`idp_integration/`](./idp_integration/README.md) | Sign-in and token validation against the UNICHE IdP (Keycloak, OIDC) | implemented |
| [`catalogue_integration/`](./catalogue_integration/README.md) | Authorization and projects through the UNICHE Catalogue | implemented (phase 1) |
| [`repository_integration/`](./repository_integration/README.md) | Importing assets from and exporting assets to the UNICHE Repository, with provenance | implemented (editing a Repository asset is a design) |

The services' own API references are online:

- Catalogue: https://catalogue.uniche-eccch.eu/swagger-ui/index.html
- Repository: https://ai-gateway.uniche-eccch.eu/docs?urls.primaryName=UNICHE+Repository

A copy of each OpenAPI document is tracked next to the integration's documents;
`make catalogue-api-check` and `make repository-api-check` say whether the live API has changed.
