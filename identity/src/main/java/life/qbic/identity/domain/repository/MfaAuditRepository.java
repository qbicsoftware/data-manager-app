package life.qbic.identity.domain.repository;

import life.qbic.identity.domain.model.mfa.MfaAuditEvent;

/**
 * <b>Append-only store for second-factor audit events (AUTH-R-04)</b>
 *
 * <p>One method, and no update or delete counterpart. That is deliberate rather than minimal: an audit
 * trail with a delete path is not an audit trail, and the absence of the method is a better guarantee
 * than a comment asking callers not to use one.</p>
 *
 * @since 1.0.0
 */
public interface MfaAuditRepository {

  /**
   * Appends one event.
   *
   * <p>Implementations must not throw for a recording failure that would otherwise abort the caller:
   * the login path calls this, and an unavailable audit table must not lock every user out.</p>
   *
   * @param event the event to record
   */
  void append(MfaAuditEvent event);
}
