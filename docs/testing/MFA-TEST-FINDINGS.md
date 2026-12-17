# MFA test findings — 2026-11-25 run

Source: `Testing MFA DataManager.docx` (environment `qpylon/dev`, branch `epic/mfa`).
97 entries, 10 recorded failures. This file is the working to-do list for `fix/mfa-feature-fixes`.

Severity key: **S1** identity compromise · **S2** missing security control · **S3** broken
functionality · **S4** user-facing defect · **S5** decide, may not need code.

## Status

| Finding | Severity | State |
|---|---|---|
| "Choose different account" authenticates as the previous account (MFA-25) | S1 | **fixed twice** — `710d2001f` did not work (handler never wired); real fix below |
| No throttling on repeated failed codes (MFA-68) | S2 | **fixed** — `2cfa52608`, `f1d052997`, `de75374c4` |
| Recovery codes lost by refreshing, silently (MFA-91) | S4 | **fixed** — `713fb4649` |
| No warning when the last recovery code is consumed (MFA-41b) | S4 | **fixed twice** — `775474246` used two incompatible session stores; real fix below |
| Enrolment buttons unreachable at low resolution (MFA-93) | S4 | **fixed for the settings flow** — it is a page now (`9ae1deb75`). Still live for the login-time enrolment |
| Misleading login and MFA error messages (MFA-94) | S4 | **fixed** — `da30b8ee8` |
| TOTP replay accepted (MFA-20, recorded Success) | S5 | **fixed** — `cbb39bb4c` |
| Grace deadline shown without the time of day | S4 | **fixed** — `d9f98d51c` (reported live, not in the QA sheet) |
| Grace-expired lockout is silent (MFA-64B, round 2) | S4 | **fixed** — the message was behind an unreachable guard; see §6 |
| Mandatory enrolment could be ignored by a new account (MFA-62, round 2) | S5 | **fixed** — `grace-cutoff` is now mandatory under REQUIRED, so a registrant gets no window; see §7 |
| Enrolment banner survives enrolment until a manual reload (MFA-98, round 2) | S4 | **fixed** — the banner re-decided once per session, not per navigation; see §6 |
| Enrolment page calls itself a sign-in step (MFA-99, round 2) | S4 | **fixed** — copy now says "complete your registration"; see §6 |
| Enrolment stands without the recovery codes (MFA-100, round 2) | S1 | **by design** — the confirmed factor completes enrolment; the sheet is advisory. See §1 |
| Enrolment dialog hierarchy / cutoff | S4 | **fixed** — `da8664e5e`, `9ae1deb75` (reported live) |
| Recovery codes re-issued on every enrolment | S3 | **fixed** — `60d0956ed` (reported live) |
| Deep-link return after login (MFA-80) | S5 | **out of scope** — general feature request, not this epic |
| Registration broken / confirmed account cannot log in (MFA-74, MFA-75) | S3 | **not a defect** — test-server configuration |
| Invalid samples reported as registered (MFA-83) | S3 | **not in scope** — pre-existing, unrelated to MFA. Reviewer to file a separate issue |
| No durable audit trail for factor use (MFA-96, AUTH-R-04) | S1 | **implemented** — append-only `mfa_audit_event`; retention still an operator decision |

Also reported live and fixed: the blocked challenge re-rendering a usable form after a refresh
(`de75374c4`), and one account's block disabling the challenge for the next account
(`fba8d31cc`).

**Accepted, not fixed:** the recovery-code sheet does not survive a refresh. That is correct — the
plaintext codes must not live in session state — and it is only safe *because* MFA-91 now says the
sheet was not saved. If that notice is ever removed, this becomes the original bug again.

---

## 1. Enrolment completes on the factor, not on the code sheet (MFA-100)

**Decided policy, recorded here because the code passed through three shapes.**

- **Reported:** at registration, confirming a code shows the recovery-code sheet. Refreshing or
  navigating away at that point left the enrolment in place, though the codes were never seen.
- **Original cause:** the durable writes happened before the sheet opened —
  `TotpEnrolmentService.confirm` created the factor, `RecoveryCodeService.generate` stored all ten code
  hashes, and only then did the dialog appear. A refresh lost the sheet and nothing else.
- **Second defect, a real bug, fixed:** a pending login is usable for five minutes and the page rendered
  unconditionally, so a reload re-offered the form and confirming again created a **second factor** on an
  account that already had one. `beforeEnter` now completes the login for an already-enrolled account.
- **Interim shape (superseded):** both writes were deferred until the sheet was acknowledged, so a
  refresh left nothing behind. Safe, but it made dismissing a sheet *destructive*, and the sheet cannot
  be made un-dismissable without trapping someone with no printer to hand.
- **Decision:** **confirming the second factor is the enrolment.** The sheet is advisory. Navigating
  away leaves the account enrolled and signed in. The deferral helpers (`verify`, `preview`, `store`)
  were removed with it; `confirm` and `generate` do their own work again.
- **Compensating change:** the sheet was made urgent rather than mandatory — an "Only shown once"
  marker and a promoted copy action. The lockout consequence is unchanged. The sentence "There is no
  e-mail link that skips the second step" was removed on review: it named a mechanism the reader was
  not considering, and the in-person requirement already closes that door.
- **Accepted cost:** an enrolled account may hold codes nobody has seen. The recovery route is
  regeneration from the settings page, which requires being signed in — which the sheet no longer blocks.
- **Correction:** an earlier version of this note claimed the account is activated by a new
  `activateAfterSecondFactorEnrolment` method. That was wrong: the confirm link already activates the
  account, so the method was dead code. It has been removed.
- **Status:** awaiting re-test on a build containing the change.

---

## 2. Security: authentication identity confusion

### S1 — "Choose different account" authenticates as the previous account — **fixed (second attempt; the first was inert)**

> **Round-2 correction.** The original fix (`710d2001f`, re-landed as part of `70a6899bc`) added
> `discardStaleLoginState` to `MfaLoginSuccessHandler`. It was correct code that **never ran**.
> `VaadinSecurityConfigurer.init()` overwrites the form-login success handler during `build()`, so
> `http.formLogin(form -> form.successHandler(mfaLoginSuccessHandler))` — placed "after" the Vaadin
> configurer in the hope of being the last word — was overwritten before the filter was built. The
> round-2 report is therefore accurate, and the "stale deployment" explanation is wrong.
>
> Two things were fixed:
>
> 1. **The wiring.** The handler is now installed by a configurer appended after the framework's
>    (`SecurityConfiguration.configureLoginChain`), so its `init()` assigns last and its handler reaches
>    `UsernamePasswordAuthenticationFilter`. Nothing else about form login changed.
> 2. **The filter.** `MfaChallengeEnforcementFilter` now discards a pending login that names a
>    *different* account instead of acting on it, so identity substitution cannot return even if a
>    future configurer replaces the handler again. It also reads `usableFrom` rather than `from`, so an
>    expired pending login can no longer withdraw a session and redirect to a challenge that then
>    refuses to render.
>
> Specs: `MfaSuccessHandlerWiringSpec` (builds a real `HttpSecurity` and asserts the filter holds *this*
> handler — the assertion whose absence let a dead control pass a full suite) and
> `MfaAccountSwitchEnforcementSpec` (the four-step sequence at the request boundary). Both were written
> failing-first and re-checked by reverting each fix.

- **Test:** MFA-25, *Cancel the MFA challenge*. Recorded FAILURE in round 1 **and** round 2.
- **Repro:** log in as account A (TOTP configured, email + password) → at the TOTP challenge choose
  "choose different account" → log in as account B (no TOTP, email + password) → account A's TOTP
  challenge appears → entering A's TOTP logs the user in **as A**.
- **Impact:** identity substitution. The second credentials are accepted but the resulting session
  belongs to the first account. A non-enrolled account cannot complete the flow at all. The wrong
  state survives a page refresh.
- **Cause (confirmed):** not a lifecycle gap in the handler, as round 1 assumed. The handler was never
  in the chain, so the stale pending login was never cleared — which is also why nothing wrote the
  session marker on the allow path.

## 3. Security: missing control

### S2 — No throttling on repeated failed TOTP attempts — **fixed**

> **Fixed in `2cfa52608`.** The throttle machinery already existed and its `Scope` enum already named
> this flow as the next user; the scope was simply never added. `Scope.SECOND_FACTOR` now carries its
> own policy (5 per 15 min, `qbic.auth-throttle.second-factor.*`), enforced in
> `SecondFactorVerificationService` rather than the view, because the view was the only place that
> could have checked and did not. No schema change: the `auth_attempt` table takes a fourth scope.
>
> **That fix was incomplete, and reviewing it found two more defects (`f1d052997`).**
>
> 1. **The limit was on the wrong secret.** Only the authenticator code was guarded;
>    `RecoveryCodeService.redeemFor` — the sole recovery-code path on the challenge — was not. So the
>    six-digit code that rotates every thirty seconds was limited, and the twelve-character code that
>    stays valid until redeemed was not. Both now share **one** bucket, because two would let an
>    attacker spend five of each per window against the same login.
> 2. **The user was never told.** The silent refusal reused the uniform "not accepted" sentence, on
>    reasoning that belongs to the anonymous password login. Reaching this limit requires the account's
>    password, so it protects nothing and leaves a real user typing valid codes into a page that keeps
>    calling them wrong. The challenge now states the limit, the wait, and that the password and app
>    still work — and disables the controls.
>
> **Two follow-ups from the same review (`S3` on the branch, reported live).**
>
> 3. **A refresh handed back a clean form to a blocked account.** The block was never in doubt — a
>    retry cannot move it — but `beforeEnter` only checked the pending login, so the page rendered
>    its normal state and the user tried again immediately. `AuthAttemptThrottle.remainingBlock` is a
>    read-only peek; `beforeEnter` uses it to re-enter the blocked state, and it reports what is
>    *left` rather than the configured maximum. Reading never records an attempt, so reloading cannot
>    extend a block — pinned by `RemainingBlockSpec` and `SecondFactorRefreshWhileBlockedSpec`.
> 4. **The message was too long to be read.** Cut to one sentence: "Too many failed attempts. You can
>    try again in 15 minutes." The explanatory tail was true and buried the only fact the user wanted.

- **Test:** MFA-68. Recorded FAILURE.
- **Repro:** submit wrong codes repeatedly (~2 min of clicking) — nothing slows, blocks or locks.
- **Open question:** the implementer is unsure whether throttling exists at all; grep for a
  rate limiter on the second-factor verification path before assuming it needs building.

## 4. Regressions blocking other tests — resolved as out of scope

> **Confirmed by the operator: not defects in this change.** Both were symptoms of the QA
> environment, not of the code.
>
> - **`MFA-74` / `MFA-75` (registration, then login as the confirmed account)** — the test server was
>   misconfigured. The source was never wrong: confirmation goes through a single-use token and an
>   explicit click (`ConfirmEmailMain`), and `UserDetailsServiceImpl` handles the no-password and
>   inactive-account cases explicitly. **No code change made, and none needed.** Worth noting this as
>   the reason not to "fix" a report that cannot be reproduced against the repository — two earlier
>   QA reports in this document (the dialog height, the recovery-sheet prompt) turned out to be
>   consequences of changes of mine, but these two genuinely were not.
> - **`MFA-83` (invalid samples reported as registered)** — pre-existing sample-registration behaviour,
>   unrelated to MFA. It surfaced in this run because MFA-83 is part of the regression block, not
>   because the second factor touches it. Tracked separately; it is **not** part of this PR's scope.
>   (It remains the most damaging open finding in the document, and closing it as "out of scope" is a
>   scope decision, not a severity one.)

### S3 — Registration is broken on the test instance

- **Test:** MFA-74. Recorded Failure. Blocks MFA-30 and MFA-75.
- **Note:** first decide whether this is a dev-instance configuration problem or a real regression
  on `epic/mfa` — do not start coding before that is answered.

### S3 — A newly confirmed account cannot log in

- **Test:** MFA-75. Recorded Failure.
- **Symptom:** confirmation link arrives and clicks through, login with the confirmed account fails.

## 5. Functional defects

### S1 — The second-factor lifecycle had no durable audit trail — **implemented** (MFA-96, AUTH-R-04)

- **Reported:** no durable audit events for factor use, recovery or administrative actions. Application
  logs exist, but they are not a queryable audit trail — and they are not being treated as one. A log
  line cannot answer "who enrolled a factor on this account, and when" months later: it is not queryable
  by account, it is rotated away, and it says nothing about refusals.
- **Storage:** append-only `mfa_audit_event`. Six events — `factor_enrolled`, `factor_removed`,
  `factor_used`, `recovery_codes_generated`, `recovery_code_redeemed`, `reenrolment_link_issued` — with an
  explicit `succeeded`/`rejected` outcome.
- **Refusals are recorded.** A burst of rejections is the signal worth having; a trail with only successes
  cannot show one.
- **No foreign key to `users`.** Evidence has to outlive the account it describes, and a cascade would let
  a user deletion erase the record of what was done. `userId` is the identifier as it stood.
- **Recording never fails the caller.** `MfaAuditTrail` catches every `RuntimeException` in one place and
  logs an explicit audit gap, so a broken audit table degrades to "no record" rather than "cannot sign in".
- **No secret is written.** A factor id and an event type identify the action; recovery-code events record
  the count, never the codes.
- **Stated, not solved — read before sign-off:**
  1. **Retention is an operator decision and is required before the first row is written.** Without it the
     table is either unbounded growth or an accidental deletion of evidence, and neither is discoverable
     later.
  2. **`actorId` is currently vacuous.** It exists for a future administrative re-enrolment path where
     actor and account differ; today every writer passes the account's own id. Documented honestly in the
     schema rather than left looking like a working feature.
- **Where it ships:** `sql/migrations/drafts/mfa-audit-event.sql`, also added to `sql/complete-schema.sql`
  because `ddl-auto` is `none` and that is the only path a fresh install has. Not production-approved until
  the AGENTS.md §12 sign-off is recorded.
- **Tests:** `MfaAuditTrailSpec`, `MfaAuditWiringSpec` (all eight call sites across five services), and
  `MfaPersistenceSpec` extended to 16 cases against the real draft schema.
- **Status:** awaiting re-test on a build containing the change.

### S3 — Invalid samples reported as successfully registered — **out of scope; needs a separate ticket**

> **Not part of the MFA epic.** It is real and it is the most damaging functional finding of round 2,
> but it is sample registration, not authentication: it did not regress with the second factor and
> cannot be fixed by it. It sits in this document because the regression block includes metadata
> functionality, so it must stay visible rather than disappear from the pass count.
>
> **Action for the reviewer: file a separate issue** with both symptoms below and assign the
> samples/metadata owner. Treat symptom 1 as the higher severity — a success message for a write that
> did not happen is worse than an error, because the user moves on believing the data exists.

- **Test:** MFA-83. Recorded FAILURE.
- **Symptom 1:** invalid sample + "register" shows a success notification; nothing is stored.
- **Symptom 2:** valid samples do not appear until a manual refresh (an empty table is rendered
  first), so even the correct path looks broken.
- **Suggested ticket:** attach the round-2 screenshot, name the samples/metadata owner, and describe
  the two symptoms separately — they are likely two defects (false success, stale table), and fixing
  one will not fix the other.

## 6. User-facing defects

### S4 — The grace-expired lockout explains itself — **fixed** (MFA-64B, found in round 2)

> An account past its enrolment window was correctly refused and then shown nothing. The redirect is
> `/login/second-factor?graceExpired`, but `SecondFactorView.beforeEnter` asked for a pending login
> *first* and rerouted to `/login` when there was none — while the `GraceExpired` branches in
> `MfaLoginSuccessHandler` and `MfaChallengeEnforcementFilter` deliberately store no pending login,
> because refusing the password established nothing. So the guard was always taken and
> `showGraceExpired()` was unreachable code.
>
> Fixed in the **order**, not by adding state: the expired-window question is now settled before the
> pending-login guard, so the message renders without a pending login. The page still reroutes when
> there is neither a pending login nor a `graceExpired` redirect, so it remains not an entry point.
> The query key is shared (`SecondFactorView.GRACE_EXPIRED_PARAMETER`) by both redirects and the view,
> because the message depends on one string agreeing across three files and a typo would be silent.
>
> Verified by `GraceExpiredMessageSpec`; restoring the old order fails it.

- **Test:** MFA-64B in round 2 (*Message after grace expiration*). Recorded FAILURE.
- **Symptom:** the user is denied with no explanation and no next step, despite the URL carrying
  `graceExpired`.
- **Why it matters:** the password was correct to get here, so naming the cause is not an enumeration
  oracle — it is the account owner being told to seek identity verification before working that out
  alone.

### S4 — Recovery codes are lost irrecoverably on refresh — **fixed**

> **Fixed in `713fb4649` for the "nothing is said" half.** The codes still cannot be re-displayed —
> only hashes are stored (AUTH-R-03) — but a session marker now survives the refresh and the settings
> page states plainly that the sheet was not saved, what that costs, and that a new set is the way out.
> Verified by `RecoveryCodesUnacknowledgedSpec`.

- **Tests:** MFA-91 (FAILURE) and MFA-40 (recorded Success — contradictory, see §8).
- **Symptom:** refresh without pressing "I have saved my keys" and the codes can never be shown again.

### S4 — No warning when the last recovery code is consumed — **fixed twice; the first fix could not work**

> **Round-2 correction.** `775474246` put the count in the session and rendered it from
> `MfaEnrolmentPrompt` in the application shell, which is the right *design*. The *transport* was wrong:
> `SecondFactorView` wrote it into the servlet `HttpSession`, and the prompt read it from the Vaadin
> session. Those are unrelated maps — `VaadinSession` keeps its own `Attributes` and never consults the
> servlet session — so the write was invisible to the read and the banner never appeared. The round-2
> report guessed exactly this cause and was right.
>
> The count now travels through `RecoveryCodeCountNotice`, which owns the session key and the store and
> whose `remember(int)` takes **no session argument**. The defect is unexpressible rather than repaired:
> a caller has no store to choose wrongly, and the old public key is gone so the two sides cannot
> disagree about one again.
>
> **Why `LastRecoveryCodeWarningSpec` was green while this was broken:** it asserted that a constant was
> non-null and contained the substring `recovery-codes-left` — a value compared with itself. It now
> checks that the handover exists on both sides, and `RecoveryCodeCountNoticeSpec` pins that one object
> owns the store. Restoring the servlet-session write fails three of those cases.

- **Test:** MFA-41b. Recorded FAILURE in round 1 **and** round 2.
- **Symptom:** the last valid recovery code is consumed and the user is not told that the break-glass
  path is now empty.
- **Cause (confirmed):** two different session stores on the write and read paths, not a missing
  sentence or a missing trigger.

### S4 — The enrolment banner outlives the enrolment — **fixed** (MFA-98, round 2)

- **Symptom, reported by the product owner:** after adding a factor, the shell still renders the
  mandatory-enrolment banner. It clears only on a manual page reload.
- **Cause:** the prompt's visibility depends on the posture and on whether the account has an active
  factor, both of which can change mid-session. The decision lived only in `onAttach`. Attach fires once
  per UI, and the banner is mounted in the layout that persists across routes, so an enrolment on the
  settings page could never trigger a re-decision. A reload replaced the UI, which is why that worked.
  The class documentation claimed "one query per navigation"; the code did one query per session.
- **Fix:** the banner implements `AfterNavigationListener`, subscribes on attach and releases the
  subscription on detach. Both entry points call one private decision method, so attach and navigation
  cannot disagree. Nothing is cached — the factor count is still read from the database, not remembered.
- **Wart closed in the same change:** re-deciding on navigation made the banner reachable on the
  enrolment page itself. Suppression now covers the whole `settings/two-factor` area by prefix.
- **Test note:** the first version of the spec asserted `refresh()` appeared twice in the file and
  survived the mutation it existed to catch (the attach path satisfied the count). The assertion now
  isolates the method body; removing the call from `afterNavigation` fails it.
- **Not verified:** this module has no `@SpringBootTest`, so the banner was never rendered during the
  change. Pinned at contract level; a re-test in a running deployment confirms the visual result.
- **Status:** awaiting re-test on a build containing the change.

### S4 — The enrolment page described itself as a sign-in step — **fixed** (MFA-99, round 2)

- **Symptom, seen in a screenshot:** the card read "…then type the code it shows to *finish signing
  in*", one paragraph above "there is no other way *in* yet".
- **Why it became wrong:** the page was written for an account whose grace window had expired, for which
  "finish signing in" was accurate. After the MFA-62 change it is reached by brand-new registrants
  instead, who have never held a session; the step is registration, and completing it is what makes the
  account usable.
- **Fix:** the intro now says "complete your registration". The support paragraph keeps "no other way
  in", which remains true and must not read as an offer of an alternative route (ADR 0011 B1).
- **Not added, deliberately:** a paragraph announcing the recovery codes. It was written, then removed
  after rendering showed it grew the card by **71 px on a 1280x800 viewport** and pushed the primary
  button and support line out of view — reintroducing MFA-93. `RecoveryCodesDialog` already opens with
  "Before you finish, save these recovery codes" plus the lockout sentence, at the moment the codes are
  on screen. The spec now pins that the warning exists *there* rather than asserting a duplicate here.
- **Verified by rendering**, not only by assertion: the card was built in a static harness with the real
  `login-view.css` and probed against the original as a baseline — both report no vertical overflow.
- **Status:** awaiting re-test on a build containing the change.

### S4 — Enrolment confirm/cancel buttons unreachable at low resolution

- **Tests:** MFA-93 (FAILURE), plus MFA-01 observation "may not show the save button" (Success).
- **Symptom:** small window cuts off confirm and cancel, scrolling does nothing, only zoom-out helps.

### S4 — Misleading login and MFA error messages

- **Test:** MFA-94. Recorded Failure.
- **Symptom 1:** "Wrong username or password" for a correct email with a wrong password — wording
  implies username login is supported, which it is not.
- **Symptom 2:** the "That code is not valid…" message is sometimes scrolled out of view, so the user
  sees no feedback at all.

### S4 — The enrolment dialog put the optional name before the required code — **fixed**

- **Reported live:** the QR code and setup key led, then a full-width field labelled
  *"Name this app (optional)"* in accent blue, and only then *"Code from the app"*. Reading top to
  bottom, the page asked for a nickname before the one step that finishes enrolment.
- **Three inversions at once:** order (name above code), colour (a primary-coloured label reads as a
  call to action — "optional" in accent blue contradicts itself), and width (three equal full-width
  fields made the code look like one more optional input).
- **Fixed:** scan → setup key → code → name. The code gets a separator, autofocus and the full width;
  the name is narrower, quiet-grey, smaller helper text, and last. Naming still cannot gate
  enrolment, and an empty field still means "use the default".
- **Pinned by** `EnrolmentDialogHierarchySpec` — the step order is asserted from the component, so it
  cannot drift back silently.

### Not a defect: the recovery sheet dies on refresh — **accepted**

- **Reported:** refreshing while the recovery-code dialog was open closed it.
- **Decision:** correct as-is, for the reason stated in the report itself — the plaintext codes must
  not live in session state, so nothing reconstructs them after a reload. Regenerating is one click
  and retires the lost set.
- **One caveat worth keeping:** this is only benign because MFA-91 now says the sheet was not saved.
  Before that fix, a refresh discarded the codes *and* said nothing, which is the failure mode this
  behaviour would otherwise recreate.

## 7. Decide before coding

### S5 — Mandatory enrolment could be ignored by a brand-new account — **decided and fixed** (MFA-62, round 2)

- **Symptom the tester recorded:** under `REQUIRED` the banner has no "Not now", but the user can still
  ignore it and work in the shell until the deadline.
- **What was actually wrong:** not a missing screen. `RequiredEnrolmentView` already existed, was already
  non-dismissible, and already withheld the session until the user acknowledged the recovery codes. The
  defect was *who reached it*: `qbic.security.mfa.grace-cutoff` was optional, and unset meant "every
  account is owed a window". So an account registered while `REQUIRED` was already in force received a
  48-hour countdown, and `MfaGateDecision.EnrolmentDue` — which `MfaGate` computed correctly and had
  passing specs for — was unreachable in any shipped configuration.
- **Decision (product owner):** in `REQUIRED` mode, an account that registers while the posture is in
  force must enrol and save its recovery codes; it is granted no window. Accounts that existed before the
  posture came into force keep theirs — they are the population the window exists for, and denying them
  would lock out everyone at deploy time.
- **How it is enforced:** `MfaPolicy` refuses to start when `mode=REQUIRED` and `grace-cutoff` is unset —
  the same fail-fast stance it already took on a misspelt mode or a zero-length window. The property is
  the only thing separating "was already here" from "signed up under the rule", so a rollout has to name
  the instant enforcement began. Unset remains legal under `OFF`/`OPTIONAL`, where no window is granted.
- **Residue, stated plainly:** eligibility is read from `users.registrationDate`, because there is no
  `activatedAt` column. A user who registers shortly before the flip and confirms e-mail shortly after
  keeps one window. That errs forgiving deliberately; closing it needs a new column on a pre-existing
  table.
- **Tests:** `UserGraceEligibilitySpec` (the adapter, previously uncovered), `MfaStartupConfigurationSpec`
  (the shipped `application.properties` must both start and force enrolment), `MfaPolicySpec` (the
  startup refusal), and one case in `MfaChallengeEnforcementFilterSpec` that drives the full chain with
  the real adapter instead of a stub.
- **Status:** awaiting re-test on a build containing the change. Recorded as a Failure in the report.

### S5 — Deep-link return after login

- **Test:** MFA-80. Recorded Failure. Currently always lands on home; the tester argues this is
  reasonable. Either implement the return or change the expected result in the plan.

## 8. Suspicious findings recorded as "Success"

Defects, contradictions or coverage gaps that did not fail their stated expectation.

- **Recovery-code defect has two verdicts** — MFA-40 (Success) and MFA-91 (FAILURE) describe the same
  bug. Treat as one item, failure verdict correct.
- **Same valid TOTP accepted twice** — MFA-20. Replay not prevented; confirm the intended policy.
- **TOTP time tolerance too wide, value unknown** — MFA-13, recorded "Done, neither pass nor fail".
  **Not a defect (settled).** The accepted-window is deliberately three 30-second steps
  (`Totp.ALLOWED_STEP_SKEW = 1`, the RFC-typical value), which is what lets a phone whose clock is 20
  seconds out sign in at all; a tighter window makes a drifting device fail permanently and look like a
  lost phone. Replay is prevented separately, so the 90-second lifetime is a *lifetime*, not a reuse
  allowance: `user_second_factor.lastAcceptedStep` stores the highest RFC 6238 step ever accepted and
  refuses anything not strictly newer. Documented in `Totp`, `SecondFactor.lastAcceptedStep` and
  `docs/migrations/NEXT.md`. Open residue is documentation only — the test sheet's expectation ("an
  expired code is denied") should read "a code outside the ±1-step window is denied". Making the skew a
  property instead of a constant is optional.
- **"Contact an administrator" warning shown in OPTIONAL mode** — MFA-08.
- **No Replace action, only add; contradictory copy between the two flows** — MFA-07.
- **Stray notification when creating experiment groups** — MFA-82. Unrelated to MFA, screenshot in doc.
- **Error-page inspection by a single reviewer** — MFA-71. The tester flags that "no stack traces or
  secrets leaked" is too important for one pair of eyes; needs a second review before sign-off.

### Coverage gaps recorded as Success

- **Reauthentication before factor changes tested only within one session** — MFA-09. Stale or
  cross-session requests are untested.
- **ORCID login removal never tested on an ORCID-linked account** — MFA-16 ("not done yet").
- **Multi-node deployment forces the first factor twice** — MFA-24, possibly a session-affinity issue.

---

## Working order

1. Regression tests that capture each finding as a failing spec (this PR's first commit).
2. S1 identity confusion — highest severity, narrow fix.
3. S3 registration / confirmation regressions.
4. S2 throttling.
5. S4 user-facing defects.
6. S5 decisions.
