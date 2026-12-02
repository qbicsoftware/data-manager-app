package life.qbic.identity.application.mfa;

import static java.util.Objects.requireNonNull;
import static life.qbic.logging.service.LoggerFactory.logger;

import java.time.Instant;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Event;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Outcome;
import life.qbic.identity.domain.repository.MfaAuditRepository;
import life.qbic.logging.api.Logger;
import org.springframework.stereotype.Service;

/**
 * <b>The one place second-factor audit events are written (AUTH-R-04)</b>
 *
 * <h3>Why recording never fails the caller</h3>
 * <p>These events are written from the login path. If the audit table is missing, full, or unreachable,
 * the two possible behaviours are:</p>
 * <ol>
 *   <li>propagate the failure — every user is locked out of the application by a logging problem;</li>
 *   <li>record what we can, and log loudly when we cannot.</li>
 * </ol>
 * <p>The second is chosen, deliberately. An audit trail is evidence <em>about</em> authentication; it is
 * not a precondition <em>of</em> it, and making it one converts a monitoring gap into an outage. The
 * trade-off is accepted explicitly: an audit gap is possible, and it announces itself in the application
 * log instead of happening silently.</p>
 *
 * <p><b>This is the only place that decision is made.</b> Callers get a method that returns normally
 * whatever happens, so no call site has to remember the rule — and a future caller cannot reintroduce
 * the outage by forgetting a try/catch.</p>
 *
 * <h3>What is deliberately absent</h3>
 * <p>No codes, seeds, ciphertexts or recovery codes are ever passed in. See {@link MfaAuditEvent} for why
 * a {@code factorId} and an event type are enough to identify an action.</p>
 *
 * @since 1.0.0
 */
@Service
public class MfaAuditTrail {

  private static final Logger log = logger(MfaAuditTrail.class);

  private final MfaAuditRepository repository;

  public MfaAuditTrail(MfaAuditRepository repository) {
    this.repository = requireNonNull(repository, "repository must not be null");
  }

  /**
   * Records a successful self-service action on the account's own factor.
   *
   * @param userId     the account
   * @param event      what happened
   * @param factorId   the factor concerned, or {@code null} when the event has none
   * @param origin     coarse client origin, or {@code null} when unavailable
   * @param occurredAt when it happened
   */
  public void succeeded(String userId, Event event, Long factorId, String origin,
      Instant occurredAt) {
    record(userId, event, Outcome.SUCCEEDED, factorId, origin, occurredAt);
  }

  /**
   * Records a refused self-service action.
   *
   * <p>Refusals are recorded on purpose: a burst of them against one account is the signal that
   * something is being guessed at, and a table of successes only is a log of what already worked.</p>
   *
   * @param userId     the account
   * @param event      what was attempted
   * @param factorId   the factor concerned, or {@code null}
   * @param origin     coarse client origin, or {@code null} when unavailable
   * @param occurredAt when it happened
   */
  public void rejected(String userId, Event event, Long factorId, String origin,
      Instant occurredAt) {
    record(userId, event, Outcome.REJECTED, factorId, origin, occurredAt);
  }

  /**
   * Appends the event, absorbing any failure.
   *
   * <p>Catches {@link RuntimeException} rather than {@link Exception} so an {@link Error} still
   * propagates: a corrupt JVM should not be reported as "audit unavailable".</p>
   */
  private void record(String userId, Event event, Outcome outcome, Long factorId, String origin,
      Instant occurredAt) {
    try {
      repository.append(MfaAuditEvent.byAccount(userId, event, outcome, factorId, origin,
          occurredAt));
    } catch (RuntimeException e) {
      // The message names the event and the account but no secret, and it is the only place a missing
      // audit row is visible. Losing the row is the accepted cost; losing the *knowledge* that it was
      // lost would not be.
      log.error(("Second-factor audit event %s/%s for user %s could not be recorded; the action "
          + "itself was not affected. This is an audit gap.").formatted(event, outcome, userId), e);
    }
  }
}
