# Migration: Next release

**Current pom version:** 1.21.0
**Target release version:** TBD *(renamed to `released/v<version>.md` at release cut)*
**Status:** under development

> **To operators:** This document describes schema changes for the **upcoming,
> unreleased** Data Manager version. It is actively being edited as migrations
> land in the codebase. Do **not** apply any migrations listed here to
> production until the release is published and this file moves to
> `released/v<version>.md`.

For the migration documentation structure, see [`README.md`](README.md).

> **Carried over from v1.21.0 — not yet satisfied.** These were explicitly deferred by
> [`released/v1.21.0.md`](released/v1.21.0.md) and nothing here changes them. Do not treat their
> absence as a gap in the next release until the owning issue says otherwise.
>
> - **#1691** — per-origin throttling is implemented and ships **off**. What remains is the
>   deployment half, which is not in this repository: HAProxy must *replace* `X-Forwarded-For`,
>   and `server.forward-headers-strategy=native` plus
>   `qbic.auth-throttle.login.origin.enabled=true` must be set. See
>   [`released/v1.21.0.md`](released/v1.21.0.md) and
>   [`docs/operations/installation-and-administration.md`](../operations/installation-and-administration.md)
>   §1.7.
> - **#1669** — retention/purge for `user_verification_token` and `auth_attempt`. Both tables grow
>   without bound until it lands. The `mfa_audit_event` table introduced in v1.21.0 is also
>   append-only and has no sweeper; its retention is an operator decision recorded in that guide.

---

## Summary of schema changes in this release

> *Append a row here whenever a new incremental script is added. Numbering is
> sequential within the release and determines apply order.*

| # | Script | Description | Risk |
|---|---|---|---|
| — | *(no schema changes yet)* | v1.21.0 added `user_second_factor`, `user_recovery_code`, `user_mfa_grace`, `mfa_audit_event` and `user_second_factor.lastAcceptedStep`; its guide is [`released/v1.21.0.md`](released/v1.21.0.md). | — |

Each row links to its incremental script. The sections below expand each entry
with apply / verify / rollback detail.

---

## Migration #<next>: <title>

*Template — copy this heading and fill it in when a new schema change lands.*

| Field | Value |
|---|---|
| **Story** | <GitHub link> |
| **Feature** | <GitHub link> |
| **ADRs** | <comma-separated ADR links> |
| **Scope** | <what kind of change: new table / alter / index / view / …> |
| **Script** | `sql/migrations/<script-name>.sql` |
| **Target datasource** | <`data_management` or `finance` or both> |

### What it does

<Explanation of the schema change and which ADRs/decisions drive it.>

### Pre-flight

```sql
-- <SQL checks to run before applying.>
```

### Apply

```bash
mysql -u <user> -h <host> -P <port> <datasource> \
    < sql/migrations/<script-name>.sql
```

### Verify

```sql
-- <SQL checks to confirm the migration worked.>
```

### Rollback

```sql
-- <Rollback SQL, if safe. Explicitly call out destructive operations.>
```

### Operator notes

- <Relevant caveats, downtime needed, data movement, etc.>

---

## Release cut procedure

When this release is ready to ship:

1. **Freeze this file.** No further entries after the version is cut.
2. **Confirm the target version.** Update `<version>` in root `pom.xml` if it
   wasn't already; record it here.
3. **Rename:** `NEXT.md` → `released/v<version>.md`
4. **Copy the referenced scripts** into `released/v<version>/` and repoint the
   guide at those copies (a released guide must be self-contained).
5. **Add a release-wide pre-flight section** to the new file if applicable.
6. **Reset `NEXT.md`:** create a fresh empty copy from the template above
   for the *subsequent* release.

See [`README.md`](README.md) for the full migration documentation structure.
