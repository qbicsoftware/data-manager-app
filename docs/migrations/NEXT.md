# Migration: next release

**Current pom version:** 1.20.6
**Target release version:** TBD *(renamed to `released/v<version>.md` at release cut)*
**Status:** under development

> **To operators:** This guide describes the **upcoming, unreleased** Data Manager version. It is
> actively edited as migrations land. Do **not** apply anything here to production until the release
> is published and this file moves to `released/v<version>.md`.

For the migration documentation structure, see [`README.md`](README.md).

> **Carried over from v1.20.6 — not yet satisfied.** These were explicitly deferred by
> [`released/v1.20.6.md`](released/v1.20.6.md) and nothing here changes them. Do not treat their
> absence as a gap in the next release until the owning issue says otherwise.
>
> - **`FEAT-AUTH-FLOWS-05` / #1683** — ORCID-only accounts still have
>   `encryptedPassword IS NULL`. The set-password backfill is a *procedure*, not a script; it needs no
>   schema change because `user_verification_token` already carries the `SET_PASSWORD` purpose. The
>   open execution questions are in [`released/v1.20.4.md`](released/v1.20.4.md) §"Not in this
>   release".
> - **#1691** — per-origin throttling is implemented and ships **off**. What remains is the
>   deployment half, which is not in this repository: HAProxy must *replace* `X-Forwarded-For`,
>   and `server.forward-headers-strategy=native` plus
>   `qbic.auth-throttle.login.origin.enabled=true` must be set. See
>   [`released/v1.20.5.md`](released/v1.20.5.md) and
>   [`docs/operations/installation-and-administration.md`](../operations/installation-and-administration.md)
>   §1.7.
> - **#1669** — retention/purge for `user_verification_token` and `auth_attempt`. Both tables grow
>   without bound until it lands.
## Read this first

This release adds self-governed MFA, an audit trail for the second-factor lifecycle, and removes
ORCID as a login provider. It contains three schema migrations, two MFA secrets, and several
configuration-only changes.

### Carried over from v1.20.5

- **#1691 — per-origin throttling.** Code and schema impact are complete; origin buckets are rows in
  the existing `auth_attempt` table. The deployment half is outside this repository: HAProxy must
  **replace** `X-Forwarded-For`, and `server.forward-headers-strategy=native` plus
  `qbic.auth-throttle.login.origin.enabled=true` must be set. Both ship off. See
  [`installation-and-administration.md`](../operations/installation-and-administration.md) §1.7.
- **#1669 — retention/purge** for `user_verification_token` and `auth_attempt`. Both tables grow
  without bound until it lands.
- **#1683 — passwordless ORCID accounts.** Resolved by the ORCID change below: "Forgot your
  password" gives an active account a password. No schema change was needed.

### Recommended upgrade order

1. Back up the database and record the pre-flight counts and passwordless-account count.
2. Provision the two MFA secrets (Migration 1).
3. Run the pre-flight checks and apply Migrations 1–3.
4. Set the application properties, especially `qbic.security.mfa.grace-cutoff` when using
   `mode=REQUIRED`.
5. Deploy, then run the verification steps.

## Summary of schema changes

| # | Script | Description | Risk |
|---|---|---|---|
| 1 | [`mfa-second-factor.sql`](../../sql/migrations/drafts/mfa-second-factor.sql) | Create `user_second_factor`, `user_recovery_code` and `user_mfa_grace` (MILESTONE-MFA M2-1). No existing table is altered | Medium — three additive tables; destructive to roll back once factors exist |
| 2 | [`add-second-factor-accepted-step.sql`](../../sql/migrations/add-second-factor-accepted-step.sql) | Add `user_second_factor.lastAcceptedStep` for TOTP replay protection (MFA-20). **Required if you already ran script 1**; the initial-install script will not add the column to an existing table | Low — one nullable column, idempotent, reversible |
| 3 | [`mfa-audit-event.sql`](../../sql/migrations/drafts/mfa-audit-event.sql) | Create `mfa_audit_event`, the append-only audit trail for enrolment, factor use, recovery use and re-enrolment links, including refusals (M5-5, AUTH-R-04) | Low — one additive, empty table. **Decide retention before the first row is written** |

Second-factor throttling (MFA-68) reuses the existing `auth_attempt` table and needs no migration. It
only adds a new `scope` value; see [Application properties changes](#application-properties-changes).

---

## Migration 1 — second-factor tables

> **Status: draft.** The DDL stays in `sql/migrations/drafts/` until the AGENTS.md §12 sign-off is
> recorded. The same tables are also in `sql/complete-schema.sql`, because `ddl-auto` is `none` and
> fresh installs rely on that file. `ConfigurationTemplateSpec` fails the build if either path loses
> one of the tables.

| Field | Value |
|---|---|
| **Story** | [MILESTONE-MFA](https://github.com/qbicsoftware/data-manager-app/milestone/1) — M2-1 |
| **Feature** | [FEAT-MFA-ENRL](https://github.com/qbicsoftware/data-manager-app/milestone/1) |
| **ADRs** | [ADR 0011](../adr/0011-mfa-authentication-authority.md) |
| **Script** | `sql/migrations/drafts/mfa-second-factor.sql` |
| **Target datasource** | `data_management` |

### What it creates

| Table | Purpose |
|---|---|
| `user_second_factor` | One row per enrolled credential: an encrypted TOTP seed or a WebAuthn public credential. A CHECK constraint enforces one shape per row; removal is a soft delete. |
| `user_recovery_code` | Single-use break-glass codes stored as keyed hashes. The hash is globally unique because login resolves a code without knowing the account. |
| `user_mfa_grace` | One row per account, holding the window during which an unenrolled account may still sign in under `REQUIRED`. **A missing row means "grant a window", never "deny".** |

There is deliberately **no `users` change** and no per-account policy override; an override could
express a permanent exemption, which [AUTH-R-01](../requirements.md) and ADR 0011 rule out.

### Secrets before the first enrolment

These two secrets must **not** be the same value.

**1. `second-factor-master-key` — encrypts TOTP seeds.**

```bash
# 32 bytes, Base64-encoded. Do NOT use hex: the application requires exactly 32 decoded bytes.
openssl rand -base64 32

# Store it once on one node; the keystore file is shared like the existing vault entries.
keytool -importpass \
    -alias second-factor-master-key \
    -keystore /path/to/shared/keystore.p12 \
    -storepass "$DATAMANAGER_VAULT_KEY"
```

Deploy the keystore to every node. The alias must match
`qbic.security.vault.second-factor.key-alias` (`second-factor-master-key` by default). This key is
separate from `external-credential-master-key` so factor material can be rotated and restored
independently of stored Invenio credentials.

**2. `RECOVERY_CODE_PEPPER` — hashes recovery codes.**

```bash
# At least 32 characters; 48 random bytes in Base64 is plenty.
openssl rand -base64 48
```

Set it as `RECOVERY_CODE_PEPPER` (or `qbic.security.recovery-code.pepper`). It must **not** be the
vault key: recovery codes must keep working when the vault key is lost (ADR 0011 B1). Back it up with
the application configuration — a lost or rotated pepper invalidates every outstanding recovery code.

`application.properties` has no default for the pepper. The application refuses to start without it
or with a value shorter than 32 characters. The vault key is resolved on first use, so a missing alias
fails enrolment rather than startup; provision both secrets before enabling the challenge.

### If an earlier MFA draft was already applied

An earlier draft of script 1 did not include the reminder columns; a fresh run now creates them. If
you already applied the earlier draft, add them before deploying the new build:

```sql
ALTER TABLE `user_mfa_grace`
    ADD COLUMN `reminderDueSentAt`   datetime(6) NULL
        COMMENT 'When the "one day left" reminder was sent.',
    ADD COLUMN `reminderFinalSentAt` datetime(6) NULL
        COMMENT 'When the final "hours left" reminder was sent.';
```

> **Deploy order matters.** Hibernate selects every mapped column when it loads `user_mfa_grace`, and
> the login guard loads that table on **every password login**. A build that maps these columns
> against an un-migrated database fails **all logins**, not just the reminder job. Apply the `ALTER`
> before or together with the code; adding nullable columns is safe on the old build.

Both columns being `NULL` is correct for every existing row. Do not backfill: a past timestamp would
suppress a reminder the user still needs.

### Pre-flight

```sql
-- 1. MariaDB 10.2 or newer: the shape CHECK constraint is enforced from 10.2.1 on.
SELECT VERSION();

-- 2. None of the three tables exist yet (expected: three rows, each 0).
SELECT 'user_second_factor' AS t, COUNT(*) AS existing FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'user_second_factor'
UNION ALL SELECT 'user_recovery_code', COUNT(*) FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'user_recovery_code'
UNION ALL SELECT 'user_mfa_grace', COUNT(*) FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'user_mfa_grace';

-- 3. Confirm you are in the data-management schema and inspect the FK target.
SELECT DATABASE() AS database_you_are_connected_to;
SELECT table_name, table_collation
  FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'users';
-- Expected: one row.

SELECT column_name, column_type, character_set_name, collation_name
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'id';
-- Expected: varchar(255) and the charset/collation the factor rows must match.
```

The script aligns the three `userId` columns to `users.id` before adding the foreign keys, because
InnoDB rejects an FK whose charset or collation differs and reports it as `errno: 150`. If the parent
is missing or unusable, the script prints a **WARNING**, creates the tables **without** foreign keys,
and exits successfully. Fix the cause and re-run to add the keys.

### Apply

```bash
mysql -u <user> -h <host> -P <port> data_management \
    < sql/migrations/drafts/mfa-second-factor.sql
```

The script is idempotent (`CREATE TABLE IF NOT EXISTS`, named constraints), so re-running it against a
partially applied database is safe.

### Verify

```sql
-- 1. All three tables exist with the expected collation. Expected: 3 rows.
SELECT table_name, table_collation
  FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');

-- 2. All three foreign keys to users are present. Expected: 3 rows.
SELECT constraint_name, table_name
  FROM information_schema.key_column_usage
 WHERE table_schema = DATABASE()
   AND referenced_table_name = 'users'
   AND table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');

-- 3. The child column collations match users.id. Expected: all three equal to the parent's.
SELECT c.table_name, c.column_name, c.character_set_name, c.collation_name
  FROM information_schema.columns c
 WHERE c.table_schema = DATABASE() AND c.column_name = 'userId'
   AND c.table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');

-- 4. The one-factor-shape CHECK is registered. Expected: 1.
SELECT COUNT(*) AS check_present
  FROM information_schema.check_constraints
 WHERE constraint_schema = DATABASE()
   AND constraint_name = 'chk_user_second_factor_shape';

-- 5. Behavioural probe: a TOTP row without a secret must be refused. Roll back afterwards.
START TRANSACTION;
INSERT INTO user_second_factor (userId, type, displayName, createdAt)
SELECT id, 'TOTP', 'probe', NOW(6) FROM users LIMIT 1;   -- must fail: CHECK violation
ROLLBACK;
```

After the first enrolment (*Settings → Two-factor authentication*):

```sql
-- 6. Nothing that could be a plaintext seed is stored. Expected: 0 rows.
--    A raw Base32 seed is exactly 32 characters from A-Z2-7; ciphertext is Base64 and longer.
SELECT id, type, CHAR_LENGTH(secretCiphertext) AS b64_chars
  FROM user_second_factor
 WHERE type = 'TOTP'
   AND (secretCiphertext IS NULL
        OR secretCiphertext REGEXP '^[A-Z2-7]{32}$'
        OR CHAR_LENGTH(secretCiphertext) < 40);

-- 7. The ciphertext has the expected shape:
--    Base64( nonce 12 B ‖ ciphertext 32 B ‖ GCM tag 16 B ) = 60 bytes = 80 Base64 characters.
SELECT id, CHAR_LENGTH(secretCiphertext) AS b64_chars,
       LENGTH(FROM_BASE64(secretCiphertext)) AS decoded_bytes
  FROM user_second_factor WHERE type = 'TOTP';
-- Expected: 80 / 60 for every row. 32 / 32 means a raw seed was stored — treat it as a leak.
```

`user_recovery_code.codeHash` is the opposite case by design: a keyed HMAC-SHA-256 hex digest, not
vault-encrypted (ADR 0011 B1).

### Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `errno: 150 "Foreign key constraint is incorrectly formed"` | Usually the wrong database or a missing `users` table. Re-run the current script; it aligns collations and skips the keys with a warning when the parent is missing. Then check pre-flight step 3. |
| `WARNING: no users table ... foreign keys are SKIPPED` | Wrong schema. Connect to the data-management database and re-run; the tables are empty, so nothing is lost. |
| `WARNING: this schema has users but no projects_datamanager` | You are in the identity schema instead of data management. Find the correct database via `DATAMANAGEMENT_DB_URL`, drop the tables you just created in the wrong schema, and re-run. |
| Tables exist but have no foreign keys | They were created while the parent was unavailable. Re-run the script; the keys are added idempotently. |
| `users.id` uses `utf8mb3` / `utf8mb3_german2_ci` | Expected on an old database. The script aligns the factor `userId` columns to it; account IDs are ASCII, so this has no semantic effect. The factor tables themselves stay `utf8mb4`. |

### Rollback

```sql
DROP TABLE IF EXISTS `user_mfa_grace`;
DROP TABLE IF EXISTS `user_recovery_code`;
DROP TABLE IF EXISTS `user_second_factor`;
```

**Safe while nothing is enrolled**, destructive afterwards. Every enrolled user must re-enrol; a user
without a recovery code cannot sign in until an administrator re-enrols them (M6-1). If factors exist,
copy `user_second_factor` first.

### Operator notes

- **The grace row is the lockout guard.** Do not insert rows by hand. Under `REQUIRED`, an account
  with **no** row is granted a fresh window at its next login; a row whose `graceUntil` has passed is
  denied. A hand-written past date locks a user out; a future date exempts them until it expires.
- **The enforcement start date is not in this table.** Whether an account with no grace row is granted
  one is decided by `qbic.security.mfa.grace-cutoff`, which is mandatory under `mode=REQUIRED`. Set it
  before deploying this build over an instance that is already `REQUIRED`, or the application will not
  start. See [Application properties changes](#application-properties-changes).
- **Recovery-code hashes are globally unique**, not per user, because login resolves a code without
  knowing the account. A manual import that reuses a hash will fail.
- **Removed factors are kept** (`disabledAt` set). They stop counting as enrolment but remain in the
  owner's list and are not purged; they are the AUTH-R-04 audit trail.
- **Rotation is user-visible.** Rotating the second-factor AES key makes every TOTP factor
  undecryptable; rotating `RECOVERY_CODE_PEPPER` invalidates every outstanding recovery code. Plan
  both as user-visible events, not background maintenance.

---

## Migration 2 — TOTP replay protection

**Status: safe to apply to a live instance.** One additive, nullable column; no row is read,
rewritten or deleted.

| Field | Value |
|---|---|
| **Story** | MILESTONE-MFA M4-1 follow-up (MFA-20) |
| **ADRs** | [ADR 0011](../adr/0011-mfa-authentication-authority.md) |
| **Script** | `sql/migrations/add-second-factor-accepted-step.sql` |
| **Target datasource** | `data_management` |

A TOTP code is valid for its 30-second step, and verification tolerates one step either side for
clock drift. A code that has been seen once therefore stays usable for 90 seconds unless its step is
recorded. `lastAcceptedStep` stores the highest RFC 6238 step a factor has accepted; a code whose step
is not strictly newer is refused. Existing rows start as `NULL`, which correctly means "no code
accepted yet".

Apply this script if you already ran script 1 before this column existed. A fresh run of script 1
already includes it.

### Pre-flight

```sql
SELECT COUNT(*) AS table_present
  FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'user_second_factor';
-- Expected: 1. If 0, you are in the wrong schema or Migration 1 has not run.
```

### Apply

```bash
mysql -u <user> -h <host> -P <port> data_management \
    < sql/migrations/add-second-factor-accepted-step.sql
```

Idempotent: guarded on `information_schema`, so a second run prints "already present — nothing to do".

### Verify

```sql
SELECT column_name, column_type, is_nullable
  FROM information_schema.columns
 WHERE table_schema = DATABASE()
   AND table_name = 'user_second_factor'
   AND column_name = 'lastAcceptedStep';
-- Expected: one row, bigint(20), YES.
```

### Rollback

```sql
ALTER TABLE `user_second_factor` DROP COLUMN `lastAcceptedStep`;
```

This drops replay protection only; no account or factor is deleted.

### Operator notes

- **Two logins in the same 30-second step cannot both succeed.** The second carries the same code and
  is a replay by definition. The user waits at most 30 seconds for the next code.
- **This is not throttling.** It stops reuse of an observed code, not the use of a fresh code obtained
  by an attacker. The attempt limit and 30-second code lifetime bound that case.
- **No backfill is needed.** `NULL` is the correct initial state.

---

## Migration 3 — second-factor audit trail

**Status: draft.** Like Migration 1, the DDL stays in `sql/migrations/drafts/` until the AGENTS.md §12
sign-off is recorded. It creates an empty, additive table, so applying it early changes no behaviour.

| Field | Value |
|---|---|
| **Story** | MILESTONE-MFA M5-5 |
| **Feature** | [FEAT-MFA-ENRL](https://github.com/qbicsoftware/data-manager-app/milestone/1) |
| **ADRs** | [ADR 0011](../adr/0011-mfa-authentication-authority.md) — AUTH-R-04 audit-event contract |
| **Script** | `sql/migrations/drafts/mfa-audit-event.sql` |
| **Target datasource** | `data_management` |

The factor tables preserve *what existed and when*. This table adds *who did it and from where*, and
records refusals as well as successes.

| `event` | Written when |
|---|---|
| `factor_enrolled` | A code confirmed an enrolment |
| `factor_removed` | A factor was soft-deleted |
| `factor_used` | A code was presented at the challenge, succeeded or rejected |
| `recovery_codes_generated` | A set was issued on enrolment or regeneration |
| `recovery_code_redeemed` | A single-use code was presented, succeeded or rejected |
| `reenrolment_link_issued` | A one-time setup link was mailed |

**No secrets are recorded:** no code, seed, ciphertext, recovery code or provisioning URI.

### Pre-flight

```sql
-- Expected: 0 (the table does not exist yet).
SELECT COUNT(*) AS existing
  FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event';
```

No FK pre-flight is needed: the table deliberately has **no foreign key** to `users`.

### Apply

```bash
mysql -u <user> -h <host> -P <port> data_management \
    < sql/migrations/drafts/mfa-audit-event.sql
```

Idempotent. Order relative to Migrations 1 and 2 does not matter.

### Verify

```sql
-- 1. The table exists. Expected: 1 row.
SELECT table_name, table_collation
  FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event';

-- 2. It has no foreign key, on purpose. Expected: 0 rows.
SELECT constraint_name
  FROM information_schema.key_column_usage
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event'
   AND referenced_table_name IS NOT NULL;

-- 3. After one login with a factor, rows appear and carry no secret.
SELECT userId, actorId, event, outcome, factorId, origin, occurredAt
  FROM mfa_audit_event ORDER BY id DESC LIMIT 20;
-- Expected: factor_used/succeeded; origin NULL where the deployment resolves no client origin.
```

### Rollback

```sql
DROP TABLE IF EXISTS `mfa_audit_event`;
```

**This deletes the audit trail.** Export the rows first unless this is a throwaway instance. The
application absorbs a missing table and continues to serve logins, but stops recording and logs an
`ERROR` per attempt.

### Operator notes

- **A write failure never fails the login.** The recorder swallows and logs its own errors. An audit
  gap is possible and appears in the log as `Second-factor audit event … could not be recorded; the
  action itself was not affected. This is an audit gap.`
- **Decide retention before the first row is written.** The application never deletes from this table
  and there is no sweeper. Deleting rows later loses evidence; export before any cleanup.
- **Append-only in the application.** There is no update or delete path. Editing a row by hand means
  editing evidence.
- **`actorId` equals `userId` for every event today.** There is no administrative re-enrolment in the
  product yet; the column makes such rows distinguishable if that path is added.
- **`origin` is coarse and nullable.** It carries the client origin/network group resolved for
  throttling, not an address. `NULL` means the deployment cannot supply one.

---

## ORCID is no longer a login (AUTH-R-07, #1677)

**No schema change.** `users.oidcId` and `users.oidcIssuer` are reused unchanged. ORCID remains only
as an iD stored on an account, shown next to the user's name and managed from *Settings → Profile*.

| Before | After |
|---|---|
| "Login with ORCID" on the login page | Email + password only |
| Account created by signing in with ORCID | Local registration only; every new account has a password |
| ORCID link was a side effect of login | Explicit Connect / Disconnect in settings |

### Before deploying

```sql
SELECT COUNT(*) AS passwordless_active
  FROM users
 WHERE encryptedPassword IS NULL
   AND active = 1;
```

These are confirmed accounts whose only way in was an ORCID assertion. They keep working: "Forgot
your password" gives an active account a password. Record the number so the helpdesk knows the size
of the population. There is deliberately no bulk invitation; a password must be chosen by the person
through an address they control.

### Helpdesk script

1. Confirm the caller can receive mail at the account address.
2. Tell them to use **"Forgot your password"** on the login page — once.
3. Never ask for or accept an ORCID password or any ORCID credentials.
4. If a user has **two accounts holding the same ORCID iD**, they must sign in to the other account and
   disconnect the iD there first. There is no self-service way to do it from the first account and no
   admin path yet; escalate if they cannot access the other account.

### Configuration

`qbic.oidc.orcid.issuer` is **new and required**. It has no default and the application refuses to
start without it.

| Property | Meaning |
|---|---|
| `qbic.oidc.orcid.issuer` | Registry whose iDs are stored on accounts: `https://orcid.org` or `https://sandbox.orcid.org`. Must match the OAuth2 provider's registry. |
| `qbic.external-service.person-search.orcid.issuer` | Derived from the above; do not set it independently. |

Startup cross-checks the issuer against
`spring.security.oauth2.client.provider.orcid.authorization-uri` and fails on a mismatch.

⚠️ **If you change registries** (sandbox → production), existing `users.oidcIssuer` values do not
change. A user linked under the old registry will appear to have no link in the new one. Decide the
migration explicitly; do not assume the setting re-points old rows.

### Residual passwordless accounts

After deployment, every **active** account must have a password. Inactive passwordless rows may
remain: they are unconfirmed ORCID registrations, cannot log in, are not deleted, and support handles
them on request. Record both counts before deploying:

```sql
SELECT COUNT(*) FROM users WHERE encryptedPassword IS NULL AND active = 1;  -- must become 0
SELECT COUNT(*) FROM users WHERE encryptedPassword IS NULL AND active = 0;  -- residual, documented
```

### Verify after deploying

- [ ] The login page shows no ORCID option.
- [ ] A new registration asks for a password and cannot be completed without one.
- [ ] *Settings → Profile* shows either "Connect ORCiD iD" or the linked iD with a Disconnect action.
- [ ] Connecting an iD completes and the iD appears with a working public-record link.
- [ ] Disconnecting removes it and the group returns to the Connect state.
- [ ] A passwordless account can set a password via "Forgot your password" and then sign in without
      ORCID.
- [ ] The application starts; a startup failure naming the ORCID issuer is a configuration error.

### Rollback

Redeploy the previous version. There is no schema to undo: the `oidcId`/`oidcIssuer` values are
understood by the old code too. A rolled-back instance will offer ORCID login again.

⚠️ Do **not** "clean up" by nulling `oidcId`/`oidcIssuer`; those values are the researcher records
users have attached to their accounts and are not recoverable by the user in bulk.

---

## Application properties changes

### New keys: second-factor posture (MILESTONE-MFA, ADR 0011 P1)

The posture is deployment configuration, not database state. It ships `OFF`, so the login challenge
changes nothing until an operator sets the mode.

| Key | Default | Meaning |
|---|---|---|
| `qbic.security.mfa.mode` | `OFF` | `OFF`, `OPTIONAL` or `REQUIRED` (case-insensitive). `OPTIONAL` challenges enrolled accounts; `REQUIRED` denies an unenrolled account after its grace window. An unknown value fails startup. |
| `qbic.security.mfa.grace` | `PT48H` | ISO-8601 duration granted per account at its first login under `REQUIRED`. Must be positive. |
| `qbic.security.mfa.grace-cutoff` | unset | ISO-8601 instant at which `REQUIRED` came into force. Accounts registered **before** it are owed a grace window; accounts registered **after** it must enrol at first login and never receive one. |

**`qbic.security.mfa.grace-cutoff` is mandatory under `mode=REQUIRED`.** The application refuses to
start if it is unset or not an ISO-8601 instant: without it, an account registered after enforcement
began would receive a grace window and "must enrol" would silently become "may enrol". It may be left
unset under `OFF` and `OPTIONAL`, where no window is ever granted. `application.properties.template`
leaves it commented out for that reason; uncomment and set it when you set `mode=REQUIRED`.

**Upgrading an instance that is already `REQUIRED`:** set this property **before** the upgrade to the
instant enforcement was first switched on, not to the upgrade time. If that timestamp was not
recorded, choose a later instant rather than an earlier one: a later cut-off grants existing accounts
a window, while an earlier one can send an existing unenrolled account straight to mandatory
enrolment at its next login. Record the chosen instant next to `mode` in the deployment record.

This is configuration-only; no migration script is involved.

### New keys: second-factor secrets

| Property | Environment variable | Purpose |
|---|---|---|
| `qbic.security.vault.second-factor.key-alias` | — (defaults to `second-factor-master-key`) | Vault alias of the AES-256 key that encrypts TOTP seeds |
| `qbic.security.recovery-code.pepper` | `RECOVERY_CODE_PEPPER` | Secret that hashes recovery codes; must **not** be the vault key (ADR 0011 B1) |

Provisioning commands are under [Migration 1](#migration-1--second-factor-tables). The pepper is
required at startup; a missing vault key fails enrolment rather than startup.

### New keys for second-factor throttling (MFA-68)

Code submissions, including recovery codes, are rate-limited per account. This reuses `auth_attempt`
(`scope = 'SECOND_FACTOR'`), so there is no schema change.

| Key | Default | Meaning |
|---|---|---|
| `qbic.auth-throttle.second-factor.max-attempts` | `5` | Code submissions per account before the block |
| `qbic.auth-throttle.second-factor.window` | `PT15M` | Counting window |
| `qbic.auth-throttle.second-factor.block-duration` | `PT15M` | How long the block lasts |

The limit is lower than the login limit on purpose: a TOTP code is one of a million per 30-second
step, and the bucket is keyed on the account, so reaching it requires that account's password.

### New keys for origin-scope throttling (#1691) — all inert by default

Account-scope throttling shipped in v1.20.4; this release adds the origin half. Nothing changes on
deploy because origin scope ships disabled and the header strategy is unchanged.

| Key | Default | Meaning |
|---|---|---|
| `qbic.auth-throttle.login.origin.enabled` | `false` | Single switch for every origin bucket |
| `qbic.auth-throttle.login.origin.max-attempts` | `60` | Failed logins per origin before the block |
| `qbic.auth-throttle.login.origin.window` | `PT15M` | Counting window for the login origin bucket |
| `qbic.auth-throttle.login.origin.block-duration` | `PT10M` | How long a login origin block lasts |
| `qbic.auth-throttle.mail-origin.max-attempts` | `20` | Link resends per origin before the block |
| `qbic.auth-throttle.mail-origin.window` | `PT15M` | Counting window for the mail origin bucket |
| `qbic.auth-throttle.mail-origin.block-duration` | `PT15M` | How long a mail origin block lasts |
| `qbic.auth-throttle.registration-origin.max-attempts` | `100` | Registrations per origin before the block |
| `qbic.auth-throttle.registration-origin.window` | `PT15M` | Counting window for the registration origin bucket |
| `qbic.auth-throttle.registration-origin.block-duration` | `PT10M` | How long a registration origin block lasts |

Origin scope now also covers the mail-sending flows: password reset, confirmation resend and
registration write origin buckets. Still no schema change; they are more rows in `auth_attempt`.

**To enable**, first make HAProxy **replace** `X-Forwarded-For`
(`http-request set-header X-Forwarded-For %[src]`; `option forwardfor` alone appends), then set:

```properties
server.forward-headers-strategy=native
qbic.auth-throttle.login.origin.enabled=true
```

Setting `origin.enabled=true` without `server.forward-headers-strategy=native` is a startup failure,
deliberately. Do not enable this during a release deploy: the header strategy also changes absolute
links and the ORCID redirect URI. Canary one node first — ops doc §1.7.

### Error-notification mail now requires STARTTLS

`spring.mail.*` and `qbic.mail.verify-connection-on-startup` are unchanged. The logback
error-notification appender now refuses to send if the relay does not upgrade to TLS.

| Relay behaviour | Before | After |
|---|---|---|
| Supports STARTTLS | Mail delivered, encrypted | Mail delivered, encrypted |
| Does not support STARTTLS | Mail delivered in cleartext | Nothing sent; reported as a send failure |

Before deploying:

- The relay must offer STARTTLS on the submission port. A cleartext-only relay now produces **no
  error mail at all**.
- A startup gate may refuse to boot if `qbic.mail.verify-connection-on-startup` is on; that is the
  same defect caught earlier.
- Send one test error after the deploy. The failure appears in the application log and logback status
  manager, but nobody receives a mail saying the mail failed.

The logback appender does not receive `spring.mail.properties.*`; only `spring.mail.*` values named
as `<springProperty>` in `logback-spring.xml` reach it. The TLS requirement lives in
`life.qbic.datamanager.logging.StartTlsRequiredSmtpAppender`.

---

## Migration template

*Copy this section when a new schema change lands.*

| Field | Value |
|---|---|
| **Story** | <GitHub link> |
| **Feature** | <GitHub link> |
| **ADRs** | <comma-separated ADR links> |
| **Scope** | <new table / alter / index / view / …> |
| **Script** | `sql/migrations/<script-name>.sql` |
| **Target datasource** | <`data_management` or `finance` or both> |

### What it does

<Explanation and the ADR/decision behind it.>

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
-- <SQL checks to confirm success.>
```

### Rollback

```sql
-- <Rollback SQL, if safe. Call out destructive operations.>
```

### Operator notes

- <Caveats, downtime, data movement, etc.>

---

## Release cut procedure

1. **Freeze this file.** No further entries after the version is cut.
2. **Confirm the target version.** Update `<version>` in root `pom.xml` if needed and record it here.
3. **Rename:** `NEXT.md` → `released/v<version>.md`.
4. **Copy the referenced scripts** into `released/v<version>/` and repoint the guide at those copies;
   a released guide must be self-contained.
5. **Add a release-wide pre-flight section** to the new file if applicable.
6. **Reset `NEXT.md`** to a fresh copy of the template for the subsequent release.

See [`README.md`](README.md) for the full structure.
