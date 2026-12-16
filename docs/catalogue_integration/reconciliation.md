# Reconciliation (phase 2)

A background job that removes the tool's data for projects deleted elsewhere.

**Status: not implemented, and not implementable yet.** It depends on a Catalogue endpoint that
does not exist in the live API today. This page records the design so that phase 1 is built in a
way that does not have to change.

## Why it exists

Phase 1 is already *correct*: a project deleted in the Portal disappears from the tool's list at
once and answers `404` on access ([project-lifecycle.md](./project-lifecycle.md#deleted-or-archived-elsewhere)).
What phase 1 cannot do is clean up after a project **nobody opens again**. Its companion row and
its stored content stay forever, and if it was published it stays in the anonymous public view
until a manager of its organisation next lists or opens it. The sweep reclaims the storage and
closes that window. A delay of minutes is fine.

## How it works

```mermaid
sequenceDiagram
    participant JOB as Tool backend (scheduled job)
    participant IdP as Keycloak
    participant CAT as Catalogue
    participant DB as tool_db

    JOB->>IdP: client-credentials grant (ref-implementation-svc)
    IdP-->>JOB: service token, cached until shortly before expiry
    JOB->>CAT: GET /api/v1/tools/{slug}/projects + Bearer {service token}
    CAT-->>JOB: this tool's live projects
    JOB->>DB: companion rows not in that set
    loop each such row
        JOB->>DB: soft-delete the row
        JOB->>JOB: delete the project's stored content
    end
```

## What it needs that phase 1 does not

1. **A service identity.** No user is present, so there is no token to forward. The backend
   obtains its own with the client-credentials grant, from a second Keycloak client:
   `ref-implementation-svc`, confidential, service accounts enabled, with the
   `uniche-platform-audience` default scope. Its tokens have
   `preferred_username = service-account-ref-implementation-svc`. This is the only reason a tool
   ever has a client secret, and the secret lives in the backend's environment only.
2. **A tool-scoped list at the Catalogue.** `GET /tools/{slug}/projects`, callable by the tool's
   service account and nobody else's. It is described in the platform's integration reference as
   a planned addition and is **absent from the live API**. The Catalogue also has no link yet
   between a tool and its service account, which that endpoint needs in order to authorize the
   call.

Until both exist, the sweep cannot be written against the real service.

## An interim alternative

`GET /projects/{id}/access?subject=` exists today and accepts a service token. The job could walk
its own companion rows and ask, id by id, whether the project is still there. It needs the service
client but no new Catalogue endpoint. It costs one call per local project per run, and whether
"not allowed" reliably means "gone" for an arbitrary subject must be confirmed with the
Catalogue's maintainers before anything is deleted on that basis.

## Constraints on the design

- **The service token is for the sweep only.** Nothing a user triggers may use it.
- **Deleting content is irreversible; the Catalogue's delete is not.** A platform admin can restore
  a soft-deleted project. The sweep therefore soft-deletes the row at once and removes stored
  content only after a grace period, so a restore within that period loses nothing.
- **A failed or empty answer deletes nothing.** If the Catalogue is unreachable, or returns an
  error, the run is skipped. An empty list is treated with suspicion, not as "delete everything".
- **Idempotent.** A run interrupted halfway is simply repeated.

## Effect on phase 1

Only one, and it is in place: companion rows are soft-deleted, never removed outright, and stored
content is addressed by project id (`projects/{projectId}/…` and `public/{projectId}` in the
tool's storage). With that, the sweep is an addition and changes nothing that exists.
