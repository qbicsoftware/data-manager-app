# Migration: Next release

**Current pom version:** 1.20.5
**Target release version:** TBD *(renamed to `released/v<version>.md` at release cut)*

**Status:** under development

The v1.20.4 security patch and the v1.20.5 release are both documented as released — see
[`released/v1.20.4.md`](released/v1.20.4.md) and [`released/v1.20.5.md`](released/v1.20.5.md).
This file therefore describes the release **after** 1.20.5: its schema summary starts empty, while
behaviour changes that need an operator note (e.g. "ORCID is no longer a login") are recorded below.

> **To operators:** This document describes schema changes for the **upcoming,
> unreleased** Data Manager version. It is actively being edited as migrations
> land in the codebase. Do **not** apply any migrations listed here to
> production until the release is published and this file moves to
> `released/v<version>.md`.

For the migration documentation structure, see [`README.md`](README.md).

> **Carried over from v1.20.5 — not yet satisfied.** These were explicitly deferred by
> [`released/v1.20.5.md`](released/v1.20.5.md) and nothing here changes them. Do not treat their
> absence as a gap in the next release until the owning issue says otherwise.
>
> - **`FEAT-AUTH-FLOWS-05` / #1683** — ~~ORCID-only accounts still have `encryptedPassword IS NULL`.~~
>   **Now resolved, see "ORCID is no longer a login" below.** No schema change was needed: a plain
>   password reset gives such an account a password, verified on a running build (2026-11-17).
> - **#1691** — per-origin throttling. **The code and the schema impact are complete** (no schema change:
>   origin buckets are rows in the existing `auth_attempt` with `scope = 'LOGIN_ORIGIN'`). What remains
>   is the deployment half, which is not in this repository: HAProxy must *replace* `X-Forwarded-For`,
>   and `server.forward-headers-strategy=native` plus
>   `qbic.auth-throttle.login.origin.enabled=true` must be set. Both ship **off**, so merging this
>   changes nothing in production until an operator acts. See
>   [`docs/operations/installation-and-administration.md`](../operations/installation-and-administration.md)
>   §1.7.
> - **#1669** — retention/purge for `user_verification_token` and `auth_attempt`. Both tables grow
>   without bound until it lands.

---

## Summary of schema changes in this release

> *Append a row here whenever a new incremental script is added. Numbering is
> sequential within the release and determines apply order.*

| # | Script | Description | Risk |
|---|---|---|---|
| 1 | [`mfa-second-factor.sql`](../../sql/migrations/drafts/mfa-second-factor.sql) | Create `user_second_factor`, `user_recovery_code` and `user_mfa_grace` for the self-governed second factor (MILESTONE-MFA M2-1). No existing table is altered | Medium — three additive tables; destructive to roll back once factors exist |
| 2 | [`add-second-factor-accepted-step.sql`](../../sql/migrations/add-second-factor-accepted-step.sql) | Add `user_second_factor.lastAcceptedStep` for TOTP replay protection (MFA-20). **Required for any instance that already ran script 1** — that script is initial-install only and will not add the column to an existing table | Low — one nullable column, no row touched, idempotent, reversible |
| 3 | [`mfa-audit-event.sql`](../../sql/migrations/drafts/mfa-audit-event.sql) | Create `mfa_audit_event`: the append-only, queryable audit trail for the second-factor lifecycle that AUTH-R-04 asks for — enrolment, factor use, recovery use and re-enrolment link issuance, including refusals (MILESTONE-MFA M5-5) | Low — one additive, empty table; no existing table altered. **Retention is an operator decision that must be taken before the first row is written** |


Each row links to its incremental script. The sections below expand each entry
with apply / verify / rollback detail.

The hardening release's `user_verification_token` and `auth_attempt` are documented in
[`released/v1.20.4.md`](released/v1.20.4.md); nothing in this release changes them. In particular,
second-factor throttling (MFA-68) reuses the existing `auth_attempt` table and adds no migration —
it only introduces a fourth `scope` value, which the table's design anticipated
(`sql/migrations/released/v1.20.4/auth-attempt-throttling.sql`). No operator action is required
beyond optionally tuning `qbic.auth-throttle.second-factor.*`; the defaults are 5 attempts per
15-minute window with a 15-minute block.

---

## Migration 1 — second-factor storage and the enforcement grace window

> **Status: in `epic/mfa`, not released.** The DDL is in `sql/migrations/drafts/` on purpose — it is
> runnable and reviewable, but **not approved for production until the AGENTS.md §12 sign-off is
> recorded** (tracked on the MFA slice PR).
>
> **These tables are also in `sql/complete-schema.sql`.** That is not optional here: `ddl-auto` is
> `none`, so Hibernate never creates them, and `complete-schema.sql` is the only path a fresh install
> has. Keeping them only in the incremental script would let a new deployment boot with the login path
> querying a table that does not exist — a failure at first sign-in rather than at startup.
> `ConfigurationTemplateSpec` now fails the build if either path loses one of the four tables.

| Field | Value |
|---|---|
| **Story** | [MILESTONE-MFA](https://github.com/qbicsoftware/data-manager-app/milestone/1) — M2-1 |
| **Feature** | [FEAT-MFA-ENRL](https://github.com/qbicsoftware/data-manager-app/milestone/1) |
| **ADRs** | [ADR 0011](../adr/0011-mfa-authentication-authority.md) |
| **Scope** | Three new tables: `user_second_factor`, `user_recovery_code`, `user_mfa_grace` (the audit table of Migration 3 completes the set) |
| **Script** | `sql/migrations/drafts/mfa-second-factor.sql` |
| **Target datasource** | `data_management` |

### What it does

1. **`user_second_factor`** — one row per enrolled credential: a TOTP seed as AES-GCM ciphertext, or a
   WebAuthn public credential. A row is either one or the other (`chk_user_second_factor_shape`
   enforces it) and removals are soft deletes, so the audit trail keeps showing that a factor existed
   and when it stopped working.
2. **`user_recovery_code`** — single-use break-glass codes, stored as keyed hashes. The hash is
   globally unique because the login path resolves a code without knowing the account.
3. **`user_mfa_grace`** — one row per account: the window during which an unenrolled account may still
   sign in after the policy switches to `required`. **A missing row means "grant a window", never
   "deny"** — see *Operator notes*.

There is deliberately **no `users` change** and **no per-account policy override**: an override value
can express "not required for this account", which is the permanent exemption
[AUTH-R-01](../requirements.md) rules out (ADR 0011 item 3).

### Reminder columns — added after the first draft

`user_mfa_grace` gained **two nullable columns** with the enrolment reminders:

| Column | Meaning |
|---|---|
| `reminderDueSentAt` | when the "one day left" mail went out |
| `reminderFinalSentAt` | when the "a few hours left" mail went out |

They are **stamps, not a schedule**: the reminder decision (`MfaReminder`) reads them, so the job is
idempotent across restarts and across a second instance without a lock. The writes are
`UPDATE ... WHERE reminderDueSentAt IS NULL`, so a race cannot overwrite the first stamp.

A fresh install gets them from the `CREATE TABLE` in the draft script; an existing installation needs

```sql
ALTER TABLE `user_mfa_grace`
    ADD COLUMN `reminderDueSentAt`   datetime(6) NULL
        COMMENT 'When the "one day left" reminder was sent.',
    ADD COLUMN `reminderFinalSentAt` datetime(6) NULL
        COMMENT 'When the final "hours left" reminder was sent.';
```

> **Deploy order matters, and this one breaks logins rather than a job.** Hibernate selects every
> mapped column when it loads the entity, and the login guard loads `user_mfa_grace` on **every password
> login**, in every mode. A build that maps these columns against an un-migrated database therefore
> fails *all* logins — not just the reminder pass, which is merely the first thing to notice. Apply the
> `ALTER` **before** (or together with) the code; adding nullable columns is backwards compatible, so
> running it against the old build is safe. `MfaSchemaPreflight` now says this at startup instead of
> letting the log show a column name and an exception class.

**Both columns null is the correct state for every existing row**: nothing has been sent yet, so the
next pass sends the appropriate reminder if the window is still running, and nothing if it has already
expired. Do not backfill them — a past timestamp would suppress a reminder the user still needs.

### Vault and configuration provisioning — before the first enrolment

Two secrets are involved, and they must **not** be the same value.

**1. `second-factor-master-key` — the AES-256 key that encrypts TOTP seeds.**

```bash
# 32 bytes, Base64-encoded (44 chars). Do NOT use hex: the application Base64-decodes
# the entry and rejects anything that is not exactly 32 bytes.
openssl rand -base64 32

# Store it once, on one node — the keystore file is shared, like the existing vault entries.
keytool -importpass \
    -alias second-factor-master-key \
    -keystore /path/to/shared/keystore.p12 \
    -storepass "$DATAMANAGER_VAULT_KEY"
```

Deploy the keystore to every node, and make sure the alias matches
`qbic.security.vault.second-factor.key-alias` (`second-factor-master-key` by default).

This key is **separate from `external-credential-master-key`** on purpose: factor material must be
rotatable and restorable without touching stored Invenio credentials, and vice versa.

**2. `RECOVERY_CODE_PEPPER` — the secret that hashes recovery codes.**

```bash
# At least 32 characters; 48 random bytes in Base64 is plenty.
openssl rand -base64 48
```

Set it as an environment variable (or `qbic.security.recovery-code.pepper`). It must **not** be the
vault key: ADR 0011 B1 requires recovery codes to keep working when the vault key is lost, which is the
whole point of having them outside the encrypted-seed path. **Back it up with the application
configuration** — a lost or rotated pepper invalidates every outstanding recovery code.

> **`application.properties` carries no default, and that is deliberate.** It used to default to a
> literal value, which is the same string on every installation — a per-deployment secret that is public
> in a public repository, protecting nothing against an attacker holding one leaked hash. The property is
> now `${RECOVERY_CODE_PEPPER}` with no fallback, and the application **refuses to start** without it
> rather than silently running with a known key. GitGuardian flagged the old default on the MFA pull
> request; removing it is the fix, not suppressing the finding.

> **The application still starts if neither secret is provisioned.** The protector resolves its key on
> first use, so a missing alias fails *the enrolment* (closed) rather than the process. That changes in
> M4, when the login path starts depending on factors: provision both secrets **before** the release
> that enables the challenge.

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

-- 3. The FK target is in *this* schema, and what its id looks like.
--    A wrong database or a missing base schema shows up here, not later as errno 150.
SELECT @db := DATABASE() AS database_you_are_connected_to;
SELECT table_name, table_collation
  FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'users';
-- Expected: one row.

SELECT column_name, column_type, character_set_name, collation_name
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'id';
-- Expected: varchar(255) and the charset/collation every second-factor row must match.
```

> **The script reads these values itself.** It aligns the three `userId` columns to whatever
> `users.id` actually uses before adding the foreign keys, because InnoDB rejects an FK whose columns
> differ in charset *or* collation — and reports that as `errno: 150 "Foreign key constraint is
> incorrectly formed"`, the same message it gives for a missing parent table. Pinning a collation in
> the script was the first version and it failed on the first deployment.
>
> If the parent is missing or has an unexpected type, the script prints a **WARNING** row, creates the
> tables **without** foreign keys, and exits successfully. Fix the cause and re-run it; the keys are
> added then.

### Apply

```bash
mysql -u <user> -h <host> -P <port> data_management \
    < sql/migrations/drafts/mfa-second-factor.sql
```

The script is idempotent (`CREATE TABLE IF NOT EXISTS`, named constraints), so re-running it against a
partially applied database is safe.

### Verify

```sql
-- 1. All three tables exist with the expected collation.
SELECT table_name, table_collation
  FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');
-- Expected: 3 rows, utf8mb4_unicode_ci

-- 2. The users foreign keys are in place (expected: 3 rows).
SELECT constraint_name, table_name
  FROM information_schema.key_column_usage
 WHERE table_schema = DATABASE()
   AND referenced_table_name = 'users'
   AND table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');

-- 2b. The child column collations match the parent's (expected: all three equal to users.id's).
SELECT c.table_name, c.column_name, c.character_set_name, c.collation_name
  FROM information_schema.columns c
 WHERE c.table_schema = DATABASE() AND c.column_name = 'userId'
   AND c.table_name IN ('user_second_factor','user_recovery_code','user_mfa_grace');

-- 3. The one-factor-shape CHECK is registered (expected: 1).
SELECT COUNT(*) AS check_present
  FROM information_schema.check_constraints
 WHERE constraint_schema = DATABASE()
   AND constraint_name = 'chk_user_second_factor_shape';

-- 4. Behavioural probe: a TOTP row without a secret must be refused by the database.
--    (Run in a transaction and roll back — it is expected to fail.)
START TRANSACTION;
INSERT INTO user_second_factor (userId, type, displayName, createdAt)
SELECT id, 'TOTP', 'probe', NOW(6) FROM users LIMIT 1;   -- must fail: CHECK violation
ROLLBACK;
```

After the first enrolment (M3 page: *Settings → Two-factor authentication*):

```sql
-- 5. Nothing that could be a plaintext seed ended up in the table.
--    A raw Base32 seed is exactly 32 characters from A-Z2-7; ciphertext is Base64 and longer.
SELECT id, type, CHAR_LENGTH(secretCiphertext) AS b64_chars
  FROM user_second_factor
 WHERE type = 'TOTP'
   AND (secretCiphertext IS NULL
        OR secretCiphertext REGEXP '^[A-Z2-7]{32}$'
        OR CHAR_LENGTH(secretCiphertext) < 40);
-- Expected: 0 rows

-- 6. The blob has the shape the encryptor produces:
--    Base64( nonce 12 B ‖ ciphertext 32 B ‖ GCM tag 16 B ) = 60 bytes = 80 Base64 characters.
SELECT id, CHAR_LENGTH(secretCiphertext) AS b64_chars,
       LENGTH(FROM_BASE64(secretCiphertext)) AS decoded_bytes
  FROM user_second_factor WHERE type = 'TOTP';
-- Expected: 80 / 60 for every row. 32 / 32 means a raw seed was stored — treat as a leak.
-- Decryption needs the vault key; the database copy is useless without it, which is the point.
```

`user_recovery_code` is the opposite case by design: `codeHash` is a keyed HMAC-SHA-256 hex digest
(64 characters), deliberately **not** encrypted with the vault key (ADR 0011 B1).

### Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `errno: 150 "Foreign key constraint is incorrectly formed"` | (a) no `users` table in the schema you are connected to, or (b) a version of this script that pinned a collation | Re-run the current script: it aligns collations from `users.id` and skips the keys with a warning when the parent is missing. Then check *Pre-flight 3* — usually the database is wrong (e.g. a fresh schema instead of the data-management one) |
| Script printed `WARNING: no users table ... foreign keys are SKIPPED` | the same wrong-database case, caught before the DDL ran | connect to the right schema, re-run; the tables are empty, so nothing is lost |
| Preflight printed `WARNING: this schema has users but no projects_datamanager` | connected to the identity/user-management schema instead of data management | find the right database via the application's `DATAMANAGEMENT_DB_URL`, drop the tables you just created in the wrong schema, re-run there |
| Tables exist but have no foreign keys | created while the parent was unavailable | re-run the script; the keys are added idempotently |
| Preflight reports **`utf8mb3` / `utf8mb3_german2_ci`** on `users.id` | the database predates `utf8mb4` (it was created with `utf8_german2_ci`, or by Hibernate using the server default) | nothing to do for this migration: the script aligns the three `userId` columns to it. Account ids are ASCII, so the collation has no semantic effect on them. The factor tables themselves stay `utf8mb4`, so a `displayName` like "iPhone 🔑" is still storable — only the FK column inherits the parent charset |

> **Observation, not part of this migration:** a `utf8mb3` database cannot store 4-byte characters
> anywhere the old charset is pinned (it throws `Incorrect string value`), and MySQL 8 deprecates
> `utf8mb3` outright. Converting the whole schema to `utf8mb4` is a deployment-wide change with its own
> backup and index-length checks — worth scheduling, but unrelated to second factors and not required
> for this DDL to work.

### Rollback

```sql
DROP TABLE IF EXISTS `user_mfa_grace`;
DROP TABLE IF EXISTS `user_recovery_code`;
DROP TABLE IF EXISTS `user_second_factor`;
```

**Safe while nothing is enrolled**, destructive afterwards: every enrolled user must re-enrol, and a
user with no recovery code cannot sign in until an administrator re-enrols them (M6-1). If you have to
roll back with a populated table, copy `user_second_factor` first.

### Operator notes

- **The grace row is the lockout guard.** Do not insert rows by hand. When the policy is `required`,
  an account with **no** row is *granted* a fresh window at its next login; an account with a row whose
  `graceUntil` is in the past is *denied*. A hand-written past date therefore locks a user out, and a
  hand-written future date silently exempts them until it expires.
- **The enforcement start date is not in this table.** Whether an account with no grace row is granted
  one is decided by `qbic.security.mfa.grace-cutoff`, which is mandatory when `mode=REQUIRED`. Set it
  before deploying this build over an instance that is already `REQUIRED`, or the application will not
  start; see [Application properties changes](#application-properties-changes).
- **Recovery-code hashes are unique across the whole table**, not per user — the redemption path looks
  a code up without knowing the account. A manual import that reuses a hash will fail.
- **Removed factors are kept** (`disabledAt` set). They stop counting as enrolment immediately but stay
  in their owner's list, and they are not purged: they are the audit trail AUTH-R-04 asks for.
- **Rotation:** rotating the second-factor AES key makes every TOTP factor undecryptable (users fall
  back to recovery codes or admin re-enrolment); rotating `RECOVERY_CODE_PEPPER` invalidates every
  outstanding recovery code. Plan both as user-visible events, not background maintenance.

---

## Migration 3 — the second-factor audit trail (AUTH-R-04)

> **Status: staging/test only.** Like script 1, the DDL is in `sql/migrations/drafts/` on purpose and is
> **not approved for production until the AGENTS.md §12 sign-off is recorded**. It is additive and
> creates an empty table, so applying it early changes no behaviour.

| Field | Value |
|---|---|
| **Story** | MILESTONE-MFA M5-5 (audit log entries: enrolment, factor use, recovery use, admin re-enrolment) |
| **Feature** | [FEAT-MFA-ENRL](https://github.com/qbicsoftware/data-manager-app/milestone/1) |
| **ADRs** | [ADR 0011](../adr/0011-mfa-authentication-authority.md) — which names "an audit-event contract for AUTH-R-04" as an outstanding item |
| **Scope** | One new table: `mfa_audit_event` |
| **Script** | `sql/migrations/drafts/mfa-audit-event.sql` |
| **Target datasource** | `data_management` |

### Why a table, when the factor tables already keep timestamps

`user_second_factor` is append-only with `createdAt`/`disabledAt`, and `user_recovery_code` keeps
`usedAt`/`invalidatedAt`, so **what existed and when** was already answerable. What those columns
cannot answer is **who did it** — and for the question an auditor actually asks ("was this
authenticator added by the account owner, or by somebody who had the password?"), that is the whole
question. There is also no history of *use*: `lastUsedAt` holds only the latest.

### What is recorded

| `event` | Written when | `factorId` |
|---|---|---|
| `factor_enrolled` | a code confirmed an enrolment | the new factor |
| `factor_removed` | a factor was soft-deleted | the removed factor |
| `factor_used` | a code was presented at the challenge — **succeeded and rejected** | the matched factor, or NULL on rejection |
| `recovery_codes_generated` | a set was issued on enrolment or regeneration | NULL |
| `recovery_code_redeemed` | a single-use code was presented — **succeeded and rejected** | NULL |
| `reenrolment_link_issued` | a one-time setup link was mailed | NULL |

**Refusals are recorded deliberately.** A table of successes is a log of what already worked; a burst
of `recovery_code_redeemed`/`rejected` against one account is a guess attempt, and that is the half
with signal. The throttle is a live control, not evidence — neither replaces the other.

**No secrets, ever.** No code, seed, ciphertext, recovery code or provisioning URI is written. The
round-2 review confirmed the application logs carry no credentials (MFA-97); a queryable,
administrator-readable table must not lose that property. A `factorId` and an event type identify an
action sufficiently.

### Pre-flight

```sql
-- Expected: 0 (the table does not exist yet).
SELECT COUNT(*) AS existing FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event';
```

No FK pre-flight is needed: this table deliberately has **no foreign key** to `users`, so it does not
depend on the parent's charset or collation (unlike scripts 1 and 2, which must align to `users.id`).

### Apply

```bash
mysql -u <user> -h <host> -P <port> data_management \
    < sql/migrations/drafts/mfa-audit-event.sql
```

Idempotent (`CREATE TABLE IF NOT EXISTS`). Order relative to scripts 1–2 does not matter.

### Verify

```sql
-- 1. The table exists, with the expected collation.
SELECT table_name, table_collation FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event';
-- Expected: 1 row, utf8mb4_unicode_ci

-- 2. It has no foreign key, on purpose (expected: 0 rows).
SELECT constraint_name FROM information_schema.key_column_usage
 WHERE table_schema = DATABASE() AND table_name = 'mfa_audit_event'
   AND referenced_table_name IS NOT NULL;

-- 3. After one login with a factor, rows appear and carry no secret.
SELECT userId, actorId, event, outcome, factorId, origin, occurredAt
  FROM mfa_audit_event ORDER BY id DESC LIMIT 20;
-- Expected: factor_used/succeeded; `origin` NULL where the deployment resolves no client origin.
```

### Rollback

```sql
DROP TABLE IF EXISTS `mfa_audit_event`;
```

**This deletes the audit trail.** Unlike the other tables here, the rows are not reconstructable from
anything else — export first if the rollback is not a throwaway-instance reset. The application absorbs
a missing table (see *Operator notes*), so a rollback will not break logins; it will silently stop
recording, with an `ERROR` line per attempt in the application log.

### Operator notes

- **A write failure never fails the login.** The recorder (`MfaAuditTrail`) catches and logs its own
  errors, so an unavailable or full table cannot lock users out. That is a deliberate trade: an audit
  gap is possible, and it announces itself as `Second-factor audit event … could not be recorded; the
  action itself was not affected. This is an audit gap.` A missing or reduced trail is therefore visible
  in the log even though it is invisible to users.
- **Decide retention before the first row is written.** The application never deletes from this table
  and there is no sweeper. Without a stated period the table grows unbounded; deleting rows later is a
  decision to lose evidence. Capture an export before any cleanup.
- **Append-only in the application.** There is no update or delete path in the code, and the adapter can
  only `persist`. A row is never rewritten. Correcting a row by hand means editing evidence.
- **`actorId` equals `userId` for every event today.** There is no administrative re-enrolment in the
  product — a mailbox must not override an existing factor. The column exists so that an admin path, if
  one is ever added, writes distinguishable rows without a schema change.
- **`origin` is coarse and nullable.** It carries the client origin/network group already resolved for
  throttling (e.g. `203.0.113.0/24`), not an address. NULL means the deployment cannot supply one — it
  does not mean "the same machine".

---

## ORCID is no longer a login (AUTH-R-07, #1677)

**No schema change.** `users.oidcId` and `users.oidcIssuer` are reused unchanged, and the provider
registration path that created passwordless accounts is deleted, not migrated.

**Behaviour change:** ORCID stops being an identity provider. It keeps one role — the iD stored on an
existing account, shown next to the user's name and connected from *Settings → Profile*.

### What users will notice

| Before | After |
|---|---|
| "Login with ORCID" on the login page | email + password only |
| Account created by signing in with ORCID | local registration only; every new account has a password |
| ORCID link was a side effect of a login attempt | explicit Connect / Disconnect in settings |

### Before deploying: one query

```sql
SELECT COUNT(*) AS passwordless_active
  FROM users
 WHERE encryptedPassword IS NULL
   AND active = 1;
```

These are confirmed accounts whose only way in was an ORCID assertion. **They keep working**, because an
active account can always obtain a password through "Forgot your password" — verified end to end on a
running build on 2026-11-17. Record the number so the helpdesk knows the size of the population, and make
sure they have the script below.

There is deliberately **no bulk invitation**. A password must be chosen by the person and arrive through
an address they control; mass-mailing a link would be both unnecessary (the reset flow already does this)
and indistinguishable from phishing.

### Helpdesk script

1. Confirm the caller can receive mail at the account address.
2. Tell them to use **"Forgot your password"** on the login page — once. That both sets a password and, for
   an unconfirmed account, is the only action that would help; for an unconfirmed account no mail is
   dispatched by design.
3. Never ask for, or accept, an ORCID password or any ORCID credentials.
4. If a user has **two accounts holding the same ORCID iD** — possible in a population created by the old
   provider-registration flow — they must sign in to the other account and disconnect the iD there
   before they can connect it to the one they want. There is no self-service way to do it from the first
   account, and no admin path yet. Escalate if they cannot access the other account.

### Configuration: one registry, checked at startup

`qbic.oidc.orcid.issuer` is **new and required**. It has no default and the application refuses to start
without it.

| Property | Meaning |
|---|---|
| `qbic.oidc.orcid.issuer` | the registry whose iDs are stored on accounts: `https://orcid.org` or `https://sandbox.orcid.org`. Must match the OAuth2 provider's registry. |
| `qbic.external-service.person-search.orcid.issuer` | now derived from the above; do not set it independently |

Startup cross-checks the issuer against
`spring.security.oauth2.client.provider.orcid.authorization-uri` and **fails** on a mismatch. This is
deliberate: a deployment previously held accounts linked against *both* registries, because the provider
defaulted to sandbox while the person-search integration defaulted to production, and the value written
on a link was a third setting with a silent sandbox fallback. The result was a user who could not attach
their iD because a stale row under the other registry still held it.

⚠️ **If you change registries** (sandbox → production), existing `users.oidcIssuer` values do not change
with you. A user linked under the old registry keeps that value and will appear to have no link in the new
one. Decide the migration explicitly; do not assume the setting re-points old rows.

### The residual passwordless population, stated honestly

The story's ship criterion reads *"no account exists without a password"*. That cannot be met without
mass mail or deletion, and `AUTH-R-07` forbids deletion. What actually holds after this release:

| Population | Password | Reachable? |
|---|---|---|
| `active = 1` | always set | **yes** — gate: `SELECT COUNT(*) FROM users WHERE encryptedPassword IS NULL AND active = 1` = 0 |
| `active = 0` | may be `NULL` | **no** — and was not reachable before this release either |

An inactive passwordless row is an ORCID registration whose confirmation link was never clicked. Such an
account cannot obtain a password (the reset flow deliberately dispatches nothing for an unconfirmed
address) and cannot log in. It is **not deleted**, and support handles it on request.

Recording this matters because an unachievable gate is a gate that gets quietly ignored. The achievable
invariant is the one above, and it is the one asserted in the verification checklist.

Run both counts on a copy of production before deploying and keep the numbers:

```sql
SELECT COUNT(*) FROM users WHERE encryptedPassword IS NULL AND active = 1;  -- must become 0
SELECT COUNT(*) FROM users WHERE encryptedPassword IS NULL AND active = 0;  -- residual, documented
```

### Verify after deploying

- [ ] The login page shows no ORCID option.
- [ ] A new registration asks for a password and cannot be completed without one.
- [ ] *Settings → Profile* shows either "Connect ORCiD iD" or the linked iD with a Disconnect action.
- [ ] Connecting an iD completes and the iD appears with a working "View public record" link.
- [ ] Disconnecting removes it and the group returns to the Connect state.
- [ ] A passwordless account (from the query above) can set a password via "Forgot your password" and
      then sign in without ORCID.
- [ ] The application starts — a startup failure naming the ORCID issuer is a configuration error, not a
      bug.

### Rollback

Redeploy the previous version. **No schema to undo.** Links created in this release are just
`oidcId`/`oidcIssuer` values that the old code also understood, so they survive a rollback harmlessly. A
rolled-back instance will offer ORCID login again, which is the behaviour that release had.

⚠️ Do **not** "clean up" by nulling `oidcId`/`oidcIssuer`. Those values are the researcher records users
have attached to their accounts, and they are not recoverable by the user in bulk.

---

## Application properties changes

*Document any new, removed, or renamed `application.properties` entries here.
If there are none this release, delete this section.*

### New keys: second-factor posture (MILESTONE-MFA, ADR 0011 P1)

The second-factor posture is deployment configuration, not database state. It ships `OFF`, so the
login challenge changes nothing until an operator sets the mode.

| Key | Default | Meaning |
|---|---|---|
| `qbic.security.mfa.mode` | `OFF` | `OFF`, `OPTIONAL` or `REQUIRED` (case-insensitive). `OPTIONAL` challenges enrolled accounts and lets everyone else in; `REQUIRED` denies an unenrolled account after its grace window. An unknown value fails startup. |
| `qbic.security.mfa.grace` | `PT48H` | ISO-8601 duration granted per account at its first login under `REQUIRED`. Must be positive; zero or negative fails startup. |
| `qbic.security.mfa.grace-cutoff` | unset | ISO-8601 instant at which the `REQUIRED` posture came into force. Accounts registered **before** it are owed a grace window; accounts registered **after** it must enrol at their first login and never receive one. |

**`qbic.security.mfa.grace-cutoff` is mandatory under `mode=REQUIRED`.** The application refuses to
start if it is unset or not an ISO-8601 instant, on purpose: without it, an account registered after
enforcement began would be handed a grace window and "must enrol" would silently become "may enrol".
It may be left unset under `OFF` and `OPTIONAL`, where no window is ever granted.
`application.properties.template` therefore leaves it commented out: uncomment and set it in the same
change that sets `mode=REQUIRED`.

**Deploying over a running instance that is already `REQUIRED`:** set the property **before** the
upgrade, to the instant enforcement was first switched on — not to the upgrade time. If that timestamp
was not recorded, choose a later instant rather than an earlier one: a later cut-off grants existing
accounts a window, while an earlier one can send an existing unenrolled account straight to mandatory
enrolment at its next login. Record the chosen instant next to `mode` in the deployment record; this
property is the only distinction between "was already here" and "signed up under the rule".

This is a configuration-only change — no migration script and no schema change are involved.

### New keys: two MFA secrets, plus one behaviour change for error notification mail

| Property | Environment variable | Purpose |
|---|---|---|
| `qbic.security.vault.second-factor.key-alias` | — (defaults to `second-factor-master-key`) | Vault alias of the AES-256 key that encrypts TOTP seeds |
| `qbic.security.recovery-code.pepper` | `RECOVERY_CODE_PEPPER` | Secret that hashes recovery codes; must **not** be the vault key (ADR 0011 B1) |

Both are documented with provisioning commands under *Migration 1* above. Neither is validated at
startup: a missing key fails the second-factor operation (closed), not the process.

### New keys for second-factor throttling (MFA-68) — inert without a factor

The login challenge now rate-limits code submissions, including recovery codes. Reuses the existing
`auth_attempt` table (`scope = 'SECOND_FACTOR'`), so **no schema change**.

| Key | Default | Meaning |
|---|---|---|
| `qbic.auth-throttle.second-factor.max-attempts` | `5` | Code submissions per account before the block |
| `qbic.auth-throttle.second-factor.window` | `PT15M` | Counting window |
| `qbic.auth-throttle.second-factor.block-duration` | `PT15M` | How long the block lasts |

Lower than the login limit on purpose: a password guess is one of an unbounded space, while a TOTP
code is one of a million per thirty-second step and a recovery code one of about 2^60 that never
rotates. The bucket is keyed on the account, not the origin — reaching it requires that account's
password, so it is not an anonymous surface, and being told you hit it is not an enumeration oracle.

### Replay protection: one new column on `user_second_factor` (MFA-20)

A TOTP code is valid for its 30-second step, and verification tolerates one step either side for
clock drift — so a code that has been seen once stays usable for **ninety seconds**, and any number of
times within it. `user_second_factor.lastAcceptedStep` records the highest step a factor has ever
accepted; a code whose step is not strictly newer is refused.

| Column | Type | Meaning |
|---|---|---|
| `lastAcceptedStep` | `bigint(20)` NULL | Highest RFC 6238 step accepted; NULL = never used |

**Applying it to an existing instance.** The draft in section 1 is an initial-install script
(`CREATE TABLE IF NOT EXISTS`), so re-running it will **not** add this column to tables that already
exist. Use the incremental script:

```bash
mysql --defaults-extra-file=<credentials> <data_management_db> \
  < sql/migrations/add-second-factor-accepted-step.sql
```

| Step | Effect on your data |
|---|---|
| Pre-flight `SELECT` | reads `information_schema` only |
| Guarded `ALTER … ADD COLUMN` | adds one nullable `bigint`; **no row is read, rewritten or deleted** |
| Verify `SELECT` | reads `information_schema`, then prints a count |

Idempotent: guarded on `information_schema`, so a second run prints "already present — nothing to do".
Reversible with a single `DROP COLUMN`, which drops the protection and not a single account or factor.
**No backfill, deliberately** — NULL is the correct initial state, and the mark only has to be right
from the next verification onwards.

Verified against a MariaDB 12.3 server on an instance shaped like an existing test database (one factor
already enrolled, no such column): the row survives, `lastAcceptedStep` is added as `bigint(20) NULL`,
its value is readable and writable by the application, the second run is a no-op, and the rollback
drops the column with the row intact.

**Behaviour change to expect.** Two logins inside the same 30-second step cannot both succeed — both
carry the same code, and the second is a replay by definition. A user signing in twice in quick
succession waits at most 30 seconds for the next code. This is the intended trade: the alternative
(permitting a step for a few seconds after its first use) reopens a smaller but real replay window.

**Not a replacement for throttling.** This stops *reuse* of a code. It does not stop someone using a
fresh code they obtained — that is theft of a live credential, which the attempt limit and the
30-second lifetime bound.


### New keys for origin-scope throttling (#1691) — all inert by default

`AUTH-NFR-03` asks for throttling per account **and** per request origin. Account scope shipped in
v1.20.4; this release adds the origin half. **Nothing changes on deploy**, because origin scope ships
disabled and the header strategy is unchanged.

| Key | Default | Meaning |
|---|---|---|
| `qbic.auth-throttle.login.origin.enabled` | `false` | **Single switch for every origin bucket** |
| `qbic.auth-throttle.login.origin.max-attempts` | `60` | Failed logins per origin before the origin block |
| `qbic.auth-throttle.login.origin.window` | `PT15M` | Counting window for the login origin bucket |
| `qbic.auth-throttle.login.origin.block-duration` | `PT10M` | How long a login origin block lasts |
| `qbic.auth-throttle.mail-origin.max-attempts` | `20` | Link resends per origin before the origin block |
| `qbic.auth-throttle.mail-origin.window` | `PT15M` | Counting window for the mail origin bucket |
| `qbic.auth-throttle.mail-origin.block-duration` | `PT15M` | How long a mail origin block lasts |
| `qbic.auth-throttle.registration-origin.max-attempts` | `100` | Registrations per origin before the origin block |
| `qbic.auth-throttle.registration-origin.window` | `PT15M` | Counting window for the registration origin bucket |
| `qbic.auth-throttle.registration-origin.block-duration` | `PT10M` | How long a registration origin block lasts |

> **Origin scope now covers the mail-sending flows, not just login.** Discovered in production: login
> was throttled per origin, but a single source could still request password resets for arbitrary
> addresses indefinitely. Account scope cannot bound that — one mail per address means no account
> bucket is ever reused — so the reset, confirmation-resend and registration flows now each write an
> origin bucket. The two resend flows share `MAIL_ORIGIN`; registration has its own, larger bucket
> because it is legitimately bursty. **Still no schema change**: they are more rows in the existing
> `auth_attempt` table with different `scope` values.

Unchanged but now load-bearing: `server.forward-headers-strategy`. It stays **unset (`NONE`)** in this
release. Setting `origin.enabled=true` without `server.forward-headers-strategy=native` is a **startup
failure**, deliberately — see ops doc §1.2/§1.7.

**To turn it on** (only after the HAProxy change below):

```properties
server.forward-headers-strategy=native
qbic.auth-throttle.login.origin.enabled=true
```

**Proxy prerequisite, not a property:** HAProxy must **replace** `X-Forwarded-For`
(`http-request set-header X-Forwarded-For %[src]`). `option forwardfor` alone appends, which leaves the
client's own entry at the front of the list.

**No schema change, so there is no migration script for this.** Origin buckets are additional rows in
the existing `auth_attempt` table with `scope = 'LOGIN_ORIGIN'`; `scope` is an open `varchar` and
`attemptKey` is already an opaque hash. Existing rows are untouched and no backfill is needed.

> **Do not enable this during a release deploy.** It is a separate, independently revertable operator
> step because `server.forward-headers-strategy=native` also changes how absolute links
> (confirmation/reset mail) and the ORCID redirect URI are built. Canary one node first — ops doc §1.7.

### One behaviour change for error notification mail


`spring.mail.*` and `qbic.mail.verify-connection-on-startup` are unchanged. What changes is what the
**logback error-notification appender** does when the SMTP server will not upgrade to TLS.

| | Before | After |
|---|---|---|
| Relay supports STARTTLS | mail delivered, encrypted | mail delivered, encrypted |
| Relay does **not** support STARTTLS | mail delivered **in cleartext**, credentials on the wire | **nothing sent**; the refusal is reported as a send failure |

This closes the same defect class as v1.20.4's `starttls.required` change on the application's own
mail path — but that release only fixed `spring.mail.properties.*`, which **does not reach logback**.
The error-notification channel kept falling back to cleartext. It now requires TLS via a subclass of
logback's `SMTPAppender` (`life.qbic.datamanager.logging.StartTlsRequiredSmtpAppender`), since
logback offers `starttls.enable` but no `required`.

**What an operator should check before deploying:**

- The relay must offer STARTTLS on the submission port. A relay that only speaks cleartext SMTP for
  submission will now produce **no error mail at all**.
- This is deliberate and not a fallback: a mail server that cannot encrypt submission is a deployment
  problem to fix. Watch for the startup gate refusing to boot (if
  `qbic.mail.verify-connection-on-startup` is on, which it is by default) — that is the same defect,
  caught earlier.
- Read the trade honestly: error notification mail is now able to fail silently from a developer's
  perspective. It is not invisible — the failure lands in the application log and in logback's status
  manager — but nobody receives an email saying the email failed. Confirm one error mail arrives after
  the deploy rather than assuming it.

**Known limitation, documented rather than hidden:** the logback appender does not receive
`spring.mail.properties.*`. Only the `spring.mail.*` values named as `<springProperty>` in
`logback-spring.xml` (host, port, username, password) reach it. Adding e.g. `mail.smtp.from` or a
custom timeout to `application.properties` will **not** affect error mail. The TLS requirement is
applied in the appender class, so changing it means editing the class, not the properties file.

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
