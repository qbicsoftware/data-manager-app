package life.qbic.identity.domain.model.mfa;

import static java.util.Objects.requireNonNull;

import java.time.Instant;

/**
 * <b>A recorded second-factor lifecycle event (AUTH-R-04)</b>
 *
 * <p>The requirement names four things to record: enrolment, factor use, recovery use and
 * administrative re-enrolment. This type is the contract for all of them, so there is one place that
 * says what an audit row <em>is</em> and one place to change when a new event type appears.</p>
 *
 * <h3>Why the factor tables were not enough</h3>
 * <p>{@code user_second_factor} is append-only and keeps {@code createdAt}/{@code disabledAt}, and
 * {@code user_recovery_code} keeps {@code usedAt}/{@code invalidatedAt}, so "what existed and when" was
 * already answerable. What those columns cannot answer is <b>who did it and from where</b> — and for the
 * question an auditor actually asks ("was this authenticator added by the account owner, or by somebody
 * who had the password?"), that is the entire question.</p>
 *
 * <h3>What it must never contain</h3>
 * <p>No code, no seed, no ciphertext, no recovery code, no provisioning URI. These rows are read by
 * administrators and exported to whoever asks audit questions, and the round-2 review confirmed the logs
 * carry no secrets (MFA-97). Moving to a queryable store must not lose that property — a {@code factorId}
 * and an event type identify an action sufficiently.</p>
 *
 * <h3>Why refusals are recorded too</h3>
 * <p>Successes alone produce a log of what already worked. The signal is in the failures: a run of
 * {@code RECOVERY_CODE_REDEEMED}/{@code REJECTED} against one account is a guess attempt, and a run of
 * {@code FACTOR_USED}/{@code REJECTED} is a code-guessing attempt. {@link Outcome} therefore records
 * both, and the throttle does not replace this — a throttle is a live control, this is evidence after
 * the fact.</p>
 *
 * @param userId     the account the event is about, as it stood at the time
 * @param actorId    the account that caused it; equal to {@code userId} for self-service
 * @param event      what happened
 * @param outcome    whether it succeeded or was refused
 * @param factorId   the factor concerned, or {@code null} when the event has no single factor
 * @param origin     coarse client origin, or {@code null} when the deployment cannot supply one
 * @param occurredAt when it happened
 * @since 1.0.0
 */
public record MfaAuditEvent(String userId, String actorId, Event event, Outcome outcome,
                            Long factorId, String origin, Instant occurredAt) {

  public MfaAuditEvent {
    requireNonNull(userId, "userId must not be null");
    requireNonNull(actorId, "actorId must not be null");
    requireNonNull(event, "event must not be null");
    requireNonNull(outcome, "outcome must not be null");
    requireNonNull(occurredAt, "occurredAt must not be null");
    if (userId.isBlank()) {
      throw new IllegalArgumentException("userId must not be blank");
    }
    if (actorId.isBlank()) {
      throw new IllegalArgumentException("actorId must not be blank");
    }
  }

  /**
   * A self-service event: the account is acting on its own factor.
   *
   * <p>Every event in this version is one of these, because there is no administrative re-enrolment in
   * the product — {@code MfaReenrolmentService} refuses to let mailbox access override a factor that
   * already exists. The {@code actorId} parameter exists so that the day such an action does exist, it
   * is already distinguishable in the table rather than requiring a migration.</p>
   *
   * @param userId     the account
   * @param event      what happened
   * @param outcome    whether it succeeded or was refused
   * @param factorId   the factor concerned, or {@code null}
   * @param origin     coarse client origin, or {@code null}
   * @param occurredAt when it happened
   * @return the event, with the account as its own actor
   */
  public static MfaAuditEvent byAccount(String userId, Event event, Outcome outcome, Long factorId,
      String origin, Instant occurredAt) {
    return new MfaAuditEvent(userId, userId, event, outcome, factorId, origin, occurredAt);
  }

  /**
   * The recorded event types, named after the requirement's four categories.
   *
   * <p>Stored lower-cased; the {@code event} column is an open set on purpose (a new type must not need
   * DDL), but this enum is the closed set the application may write. Adding a value here is the whole
   * change needed to record a new kind of event.</p>
   */
  public enum Event {
    /** Enrolment: a factor was created and confirmed (requires a verified code). */
    FACTOR_ENROLLED,
    /** Removal: a factor was soft-deleted. The row stays in {@code user_second_factor}. */
    FACTOR_REMOVED,
    /** Factor use: a code was presented at the login challenge. */
    FACTOR_USED,
    /** Recovery: a set of codes was issued (on enrolment or on regeneration). */
    RECOVERY_CODES_GENERATED,
    /** Recovery use: a single-use code was presented. */
    RECOVERY_CODE_REDEEMED,
    /** Administrative path: a one-time re-enrolment link was issued to the account's mailbox. */
    REENROLMENT_LINK_ISSUED;

    /** @return the value stored in the {@code event} column */
    public String stored() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  /** Whether an action completed or was refused. */
  public enum Outcome {
    SUCCEEDED,
    REJECTED;

    /** @return the value stored in the {@code outcome} column */
    public String stored() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }
}
