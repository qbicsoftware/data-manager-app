-- =============================================================================
-- Migration: Durable audit trail for the second-factor lifecycle (AUTH-R-04)
-- Story:    M5-5 (audit log entries: enrolment, factor use, recovery use,
--           administrative re-enrolment)
-- Feature:  MILESTONE-MFA-self-governed-2fa
-- ADRs:     docs/adr/0011-mfa-authentication-authority.md (AUTH-R-04 named as
--           an outstanding item: "an audit-event contract for AUTH-R-04")
-- Datasource: data_management
--
-- Status:   DRAFT — ships with sql/migrations/drafts/mfa-second-factor.sql, whose four
--           tables are still awaiting promotion. Promoting this table on its own
--           would create an audit store for a feature whose tables do not exist yet.
--
-- Purpose: the second-factor tables already preserve *what existed and when*
-- (user_second_factor is append-only with `createdAt`/`disabledAt`, and
-- user_recovery_code keeps `usedAt`/`invalidatedAt`). What they cannot answer
-- is **who did it and from where** — and for an audit question like "was this
-- authenticator enrolled by the account owner or added by someone with the
-- password", that is the whole question.
--
-- Scope: ONE table, written by the application at the points where the factor
-- lifecycle changes. Deliberately no FK to `users`, for the same reason
-- `auth_attempt` has none: an audit row must survive the account it describes,
-- and a cascade would let a user deletion erase the evidence. The `userId`
-- column is the identifier as it stood at the time, which is what an auditor
-- wants anyway.
--
-- Design notes — read before changing anything:
--
--  * APPEND ONLY. There is no UPDATE and no DELETE path in the application, and
--    a row is never rewritten. `auth_attempt` is a rate-limiting counter that
--    is meant to be cleaned up; this table is not. Retention is an operator
--    decision, and deleting rows is a decision to lose evidence — capture an
--    export first (see "Operator notes").
--
--  * NO SECRETS, EVER. A code, seed, ciphertext or recovery code must never
--    reach a column here. This table is read by administrators, and MFA-97
--    confirmed the logs are clean — that property must not be lost by moving to
--    a queryable store. Only `factorId` and the event type identify an action.
--
--  * `outcome` is stored rather than inferred, because "refused" events are the
--    interesting half. A burst of `recovery_code_redeemed` with outcome
--    `rejected` for one account is a guess attempt; a burst of
--    `factor_used`/`rejected` is a code-guessing attempt. Without the refusals
--    the table records only successes, which is a log of what already worked.
--
--  * `actorId` equals `userId` for every self-service event in this version.
--    The column exists because the requirement names administrative
--    re-enrolment, and there is currently no administrative re-enrolment in
--    the product: `MfaReenrolmentService` refuses to let a mailbox override an
--    existing factor, and no admin has a button that grants a window. The
--    column is what makes the difference visible the day such an action exists,
--    instead of needing a migration at that point.
--
--  * `origin` is nullable and deliberately coarse (the client origin /
--    network group already resolved for throttling, e.g. "203.0.113.0/24").
--    NULL means "not available in this deployment", which is the honest value
--    when ClientOriginResolver reports unknown, not "the same machine".
--
-- Rollback:
--   DROP TABLE IF EXISTS `mfa_audit_event`;
--
-- Operator notes:
--   * Additive and safe while live: a new, empty table.
--   * The application writes to it on the login path, so a failure to write
--     MUST NOT fail the login. The audit writer therefore swallows and logs its
--     own errors rather than propagating them — see MfaAuditTrail. This is a
--     deliberate trade: an unavailable audit table must not lock every user out
--     of the application. The cost is that an audit gap is possible, which the
--     application's own log records when it happens.
--   * Suggested retention: longer than any of the data this account could have
--     accessed. This is an operator/legal decision, not one this script makes.
-- =============================================================================

CREATE TABLE IF NOT EXISTS `mfa_audit_event`
(
    `id`         bigint(20)   NOT NULL AUTO_INCREMENT,
    -- The account the event is about, as it stood at the time. No FK on purpose: see header.
    `userId`     varchar(255) NOT NULL,
    -- The account that caused it. Equal to userId for self-service; differs once an
    -- administrative re-enrolment exists.
    `actorId`    varchar(255) NOT NULL,
    -- Open set, stored as a string: a new event type must not need DDL. Values are the
    -- MfaAuditEvent constant names, lower-cased (see the enum in the application).
    `event`      varchar(48)  NOT NULL
        COMMENT 'factor_enrolled | factor_removed | factor_used | recovery_codes_generated | recovery_code_redeemed | reenrolment_link_issued',
    `outcome`    varchar(16)  NOT NULL
        COMMENT 'succeeded | rejected. Refusals are recorded because a burst of them is the signal.',
    -- NULL when the event has no single factor (code generation, link issuance).
    `factorId`   bigint(20)   DEFAULT NULL,
    -- Coarse client origin/network group, e.g. 203.0.113.0/24. NULL = unknown in this deployment.
    `origin`     varchar(64)  DEFAULT NULL,
    `occurredAt` datetime(6)  NOT NULL,
    PRIMARY KEY (`id`),
    -- The two questions an auditor actually asks: "what happened to this account, in order"
    -- and "what happened on this day".
    KEY `idx_mfa_audit_event_user` (`userId`, `occurredAt`),
    KEY `idx_mfa_audit_event_occurred` (`occurredAt`),
    KEY `idx_mfa_audit_event_type` (`event`, `outcome`, `occurredAt`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- -----------------------------------------------------------------------------
-- Promotion checklist (complete together with mfa-second-factor.sql)
-- =============================================================================
-- 1. [ ] Record AGENTS.md §12 sign-off for this table in the PR description.
-- 2. [x] Add this CREATE TABLE block to `sql/complete-schema.sql`, so a fresh install
--     matches an upgraded one. Done, with the other second-factor objects; guarded by
--     ConfigurationTemplateSpec.
-- 3. [x] Add the row to the summary table in `sql/migrations/README.md` and to
--     `docs/migrations/NEXT.md`, with pre-flight / apply / verify / rollback.
--     (NEXT.md Migration 3.)
-- 4. [ ] Decide the retention period with the operator before the first row is written.
--     An audit table with no stated retention becomes either unbounded growth or an
--     accidental deletion of evidence; neither is discoverable later.
-- 5. [ ] Remove the DRAFT status line from the header above.
--
-- Ordering note: this table can be created before or after the second-factor tables.
-- There is no foreign key between them, deliberately (see the header), so either
-- order is safe and a re-run is idempotent.
-- -----------------------------------------------------------------------------
