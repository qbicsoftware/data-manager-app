package life.qbic.identity.application.mfa

import life.qbic.identity.domain.model.mfa.MfaAuditEvent
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Event
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Outcome
import life.qbic.identity.domain.repository.MfaAuditRepository

/**
 * <b>An audit trail that records into a list, for specs that do not exist to test auditing.</b>
 *
 * <p>Passing this instead of a mock keeps the constructor call readable and, more usefully, lets a spec
 * that is already about an MFA flow assert that the matching audit event was written — which is how
 * AUTH-R-04 stops being a claim and becomes something a test notices.</p>
 *
 * <p>It also makes the "recording never fails the caller" contract testable: {@link #failing()} throws
 * from {@code append}, and the flow must still complete.</p>
 *
 * @since 1.0.0
 */
class RecordingAuditRepository implements MfaAuditRepository {

  final List<MfaAuditEvent> events = []

  private final boolean shouldFail

  RecordingAuditRepository() {
    this(false)
  }

  private RecordingAuditRepository(boolean shouldFail) {
    this.shouldFail = shouldFail
  }

  /** @return a repository whose every append throws, to prove the caller is unaffected */
  static RecordingAuditRepository failing() {
    return new RecordingAuditRepository(true)
  }

  @Override
  void append(MfaAuditEvent event) {
    if (shouldFail) {
      throw new IllegalStateException('audit store unavailable')
    }
    events << event
  }

  /** @return the events recorded for this account and type, in order */
  List<MfaAuditEvent> of(String userId, Event event) {
    return events.findAll { it.userId() == userId && it.event() == event }
  }

  /** @return whether any event matches this account, type and outcome */
  boolean recorded(String userId, Event event, Outcome outcome) {
    return events.any {
      it.userId() == userId && it.event() == event && it.outcome() == outcome
    }
  }
}
