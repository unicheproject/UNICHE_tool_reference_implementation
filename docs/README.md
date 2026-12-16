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

The Catalogue's own API reference is online: https://catalogue.uniche-eccch.eu/swagger-ui/index.html
