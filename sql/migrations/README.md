# Incremental migration scripts (Tier 1)

This directory holds runnable, idempotent DDL scripts for schema changes to
the Data Manager application. Each script is the atomic unit of a migration —
it does one thing, does it safely, and references the story/feature/ADRs that
drive it.

For the three-tier migration documentation structure, see
[`docs/migrations/README.md`](../../docs/migrations/README.md).

---

## Current scripts

| # | Script | Description | Story | Target datasource |
|---|---|---|---|---|
| 1 | [`create-associated-dataset.sql`](create-associated-dataset.sql) | Create `associated_dataset` table for connecting InvenioRDM datasets to projects | [#1467](https://github.com/qbicsoftware/data-manager-app/issues/1467) | `data_management` |
| 2 | [`extend-dataset-visibility-in-project-overview.sql`](extend-dataset-visibility-in-project-overview.sql) | Add connected-dataset aggregates (count, open/restricted breakdown, last-connected) to `project_overview` view | [#1475](https://github.com/qbicsoftware/data-manager-app/issues/1475) | `data_management` |
| 3 | [`add-sample-batch-property-and-project-association.sql`](add-sample-batch-property-and-project-association.sql) | Add `batch`, `project_id`, `registrationTime`, `lastModified` to `sample` and backfill from legacy `sample_batches` (additive, non-destructive) | [#1549](https://github.com/qbicsoftware/data-manager-app/issues/1549), [#1550](https://github.com/qbicsoftware/data-manager-app/issues/1550), [#1551](https://github.com/qbicsoftware/data-manager-app/issues/1551) | `data_management` |
| 4 | [`finalize-sample-batch-removal.sql`](finalize-sample-batch-removal.sql) | Add `project_id` FK, drop `sample.assigned_batch_id`, drop legacy `sample_batches`/`sample_batches_sampleid` (stop-the-world, destructive) | [#1551](https://github.com/qbicsoftware/data-manager-app/issues/1551) | `data_management` |
| 5 | [`create-pinned-projects.sql`](create-pinned-projects.sql) | Create `pinned_projects` table for per-user pinned-project quick access | FEAT-PINNED-01 (docs-only, no issue) | `data_management` |
| 6 | [`create-user-groups.sql`](create-user-groups.sql) | Create `user_group` + `group_membership` tables for the user-groups bounded context | [#1561](https://github.com/qbicsoftware/data-manager-app/issues/1561) | `data_management` |
| 7 | [`create-profile-pictures.sql`](create-profile-pictures.sql) | Create `profile_picture` + `profile_picture_audit` tables for user and user-group profile pictures | FEAT-PROF-PIC-01/02 (proposed, docs-only) | `data_management` |
| 8 | [`add-profile-picture-audit-review.sql`](add-profile-picture-audit-review.sql) | Add `reviewed`, `reviewed_by`, `reviewed_at` to `profile_picture_audit` (audit review marker) | FEAT-PROFILE-PICTURES (follow-up) | `data_management` |
| 9 | [`auth-flow-hardening.sql`](auth-flow-hardening.sql) | Create `user_verification_token`: single-use, hashed, time-limited tokens behind email confirmation, password reset and the set-password invitation (AUTH-R-05) | [`FEAT-AUTH-FLOWS-01/-02/-05`](https://github.com/qbicsoftware/data-manager-app/issues/1673) ([#1678](https://github.com/qbicsoftware/data-manager-app/issues/1678), [#1680](https://github.com/qbicsoftware/data-manager-app/issues/1680), [#1683](https://github.com/qbicsoftware/data-manager-app/issues/1683)) | `data_management` |
| 10 | [`auth-attempt-throttling.sql`](auth-attempt-throttling.sql) | Create `auth_attempt`: server-side throttling for login, confirmation-resend and reset-resend, keyed on a hash of the address (AUTH-NFR-03) | [`FEAT-AUTH-FLOWS-03`](https://github.com/qbicsoftware/data-manager-app/issues/1675) ([#1682](https://github.com/qbicsoftware/data-manager-app/issues/1682)) | `data_management` |
| 11 | [`create-user-external-credential.sql`](create-user-external-credential.sql) | Create `user_external_credential`: per-user, per-instance tokens for external data providers, AES-256-GCM encrypted under a dedicated vault key (ADR-0002, shipped in v1.16.0) | [`FEAT-DATSET-14`](https://github.com/qbicsoftware/data-manager-app/issues/1491) | `data_management` |
| 12 | [`drafts/mfa-audit-event.sql`](drafts/mfa-audit-event.sql) | Create `mfa_audit_event`: append-only, queryable audit trail for the second-factor lifecycle — enrolment, factor use, recovery use, re-enrolment link (AUTH-R-04). **Draft:** ships with `drafts/mfa-second-factor.sql` and is not approved for production until the §12 sign-off is recorded | MILESTONE-MFA M5-5 | `data_management` |

*Add a row here and drop in the script when a new migration lands.*

---

## Naming convention

Scripts are named by the schema change, **not** by date or by version. Dates
and version associations live in the operator-facing migration guides
(`docs/migrations/released/v*.md` or `docs/migrations/NEXT.md`), not here.

Format: `<kebab-case-name>.sql`

Examples:
- `create-associated-dataset.sql` ← adds a new table
- `add-user-preferences-column.sql` ← adds a column to an existing table
- `replace-ip-summary-view.sql` ← replaces a view definition
- `drop-unused-indexes-on-sample.sql` ← removes indexes

---

## Required header format

Every script must open with a comment header containing these fields:

```sql
-- =============================================================================
-- Migration: <short human-readable name>
-- Story:    <GitHub issue link>
-- Feature:  <GitHub issue link or feature ID>
-- ADRs:     <comma-separated list, e.g. 0001, 0002, 0003>
-- Datasource: <data_management | finance | both>
--
-- <Free-form notes: design decisions, scale assumptions, rollback caveats,
--  anything an operator would want to know before running this script.>
-- =============================================================================
```

Example: see [`create-associated-dataset.sql`](create-associated-dataset.sql).

---

## Running DDL against a live database — mandatory procedure

**Rule: no `ALTER` runs while an application instance is serving traffic.** Not one node drained —
**all** of them. One database serves every instance, so taking a single node out of the load balancer
protects nothing.

### Why this is a rule and not advice

On 2026-12-18 an incremental MFA migration was applied while one application node was still in the
load balancer. It adds foreign keys with `REFERENCES users (id)`. Adding a foreign key takes a
**metadata lock on `users`**, the busiest table in the schema and a read on the path of every
authenticated request. Metadata locks are governed by `lock_wait_timeout` (default: one year), **not**
by `innodb_lock_wait_timeout`, and InnoDB queues every later statement on that table behind a waiting
`ALTER`. The result:

- requests touching `users` waited indefinitely — no error, no log line, because nothing failed;
- each waiting request held its Vaadin session lock and a Hikari connection, so the queue grew;
- HAProxy waited its full `timeout server` (200 s) and returned 504 — nine times over 22 minutes;
- anonymous pages that never touch `users` kept rendering, which is what made it look like a partial
  outage rather than a database lock.

Nothing in the application was wrong. The migration was simply run at the wrong moment.

### The procedure

1. **Pre-flight — nothing may be waiting for a lock, and nothing may hold an open transaction:**
   ```sql
   SELECT id, user, db, command, time, state, LEFT(info, 120)
     FROM information_schema.processlist
    WHERE command <> 'Sleep' OR state LIKE '%metadata lock%';
   ```
2. **Drain every application node, then stop the application.** Draining alone is not enough: a
   stopped node has no open transaction, a drained one still does.
   ```bash
   echo "set server web-servers/<node> state maint" | socat stdio /var/lib/haproxy/stats
   systemctl stop datamanager            # on every node that shares the database
   ```
3. **Apply the script.** Its first executable statement is `SET SESSION lock_wait_timeout = 10;`, so a
   blocked `ALTER` fails in ten seconds with a visible error instead of freezing the schema.
4. **If a statement is stuck, kill the connection, not the statement.** `KILL <id>` ends the metadata
   lock request; Ctrl-C in a client that keeps the session open leaves it queued and everything
   behind it stays blocked.
5. **Verify** (constraints, indexes, `CREATE_TIME` of the rebuilt tables), then start the application
   and put the nodes back one at a time.

### Required first statement

Every script in this directory opens, after the comment header, with:

```sql
SET SESSION lock_wait_timeout = 10;
```

It changes nothing about the DDL — it changes what happens when the DDL has to wait: ten seconds and
an error the operator can react to, instead of a queue that grows until the next step-down timeout
hits and users see a frozen window.

---

## Idempotency requirement

All scripts **must** be idempotent — safe to run multiple times against the
same target datasource without changing the outcome or producing errors:

| Statement | Idempotent form |
|---|---|
| `CREATE TABLE` | `CREATE TABLE IF NOT EXISTS ...` |
| `ADD COLUMN`   | Use MariaDB `ALTER TABLE ... ADD COLUMN IF NOT EXISTS ...` |
| `DROP TABLE`   | `DROP TABLE IF EXISTS ...` |
| `CREATE INDEX` | Wrap in a conditional `IF NOT EXISTS` check, or a stored-procedure guard |
| `CREATE VIEW`  | `CREATE OR REPLACE VIEW ...` |
| `ADD FOREIGN KEY` | Guard on `information_schema.table_constraints`, and only under the stop-the-world procedure above |

If a change cannot be made idempotent (rare), document that explicitly in the
header and in the matching operator-facing guide.

---

## Where scripts are referenced

Each script is referenced by an entry in the corresponding
operator-facing migration guide:

- **Next release (unreleased):** [`docs/migrations/NEXT.md`](../../docs/migrations/NEXT.md)
- **Released versions:** [`docs/migrations/released/v*.md`](../../docs/migrations/released/)

The operator guide duplicates the pre-flight / verify / rollback SQL so
operators don't have to read this directory directly. This directory stores the
canonical DDL; the guides explain how to run it in context.
