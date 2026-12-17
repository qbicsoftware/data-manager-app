package life.qbic.identity.application.mfa

import life.qbic.identity.domain.model.mfa.MfaAuditEvent
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Event
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Outcome
import life.qbic.identity.domain.repository.MfaAuditRepository
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Instant

/**
 * <b>The second-factor lifecycle is auditable (AUTH-R-04)</b>
 *
 * <p>The requirement names four things: enrolment, factor use, recovery use and administrative
 * re-enrolment. The store already preserved <em>what existed and when</em> — {@code user_second_factor}
 * is append-only with {@code createdAt}/{@code disabledAt} — but not <b>who did it or from where</b>,
 * which is the question an auditor actually asks.</p>
 *
 * <h3>Two properties, and the second one is the risky one</h3>
 * <ol>
 *   <li><b>Every lifecycle change is recorded</b>, including refusals: a table of successes is a log of
 *       what already worked, while a burst of rejections against one account is the signal.</li>
 *   <li><b>Recording can never fail the caller.</b> These rows are written on the login path, so an
 *       unavailable audit table must not lock every user out of the application. That trade — an audit
 *       gap announced in the log, instead of an outage — is decided in exactly one place, and pinned
 *       here so a future refactor cannot quietly make it fatal.</li>
 * </ol>
 *
 * @see MfaAuditTrail
 */
class MfaAuditTrailSpec extends Specification {

  static final String USER = 'u-1'
  static final Instant NOW = Instant.now()

  RecordingAuditRepository repository = new RecordingAuditRepository()
  MfaAuditTrail trail = new MfaAuditTrail(repository)

  // ---------------------------------------------------------------- what gets recorded

  def "a successful action is recorded with the account as its own actor"() {
    when:
    trail.succeeded(USER, Event.FACTOR_ENROLLED, 42L, '203.0.113.0/24', NOW)

    then:
    repository.events.size() == 1
    with(repository.events.first()) {
      userId() == USER
      actorId() == USER
      event() == Event.FACTOR_ENROLLED
      outcome() == Outcome.SUCCEEDED
      factorId() == 42L
      origin() == '203.0.113.0/24'
      occurredAt() == NOW
    }
  }

  def "a refused action is recorded too, because refusals are the signal"() {
    when:
    trail.rejected(USER, Event.RECOVERY_CODE_REDEEMED, null, null, NOW)

    then:
    repository.recorded(USER, Event.RECOVERY_CODE_REDEEMED, Outcome.REJECTED)
  }

  @Unroll
  def "#event is a recordable event type"() {
    when:
    trail.succeeded(USER, event, null, null, NOW)

    then:
    repository.recorded(USER, event, Outcome.SUCCEEDED)

    where:
    event << [Event.FACTOR_ENROLLED, Event.FACTOR_REMOVED, Event.FACTOR_USED,
              Event.RECOVERY_CODES_GENERATED, Event.RECOVERY_CODE_REDEEMED,
              Event.REENROLMENT_LINK_ISSUED]
  }

  def "the four categories the requirement names are each covered by an event type"() {
    // Guards against silently dropping a clause of AUTH-R-04 when the enum is edited: every category
    // must still map to at least one event, or the requirement is no longer met by the code.
    given:
    def names = Event.values().collect { it.name() } as Set

    expect: 'enrolment'
    names.contains('FACTOR_ENROLLED')

    and: 'factor use'
    names.contains('FACTOR_USED')

    and: 'recovery use'
    names.contains('RECOVERY_CODE_REDEEMED')

    and: 'administrative re-enrolment — the link issuance, which is what exists today'
    names.contains('REENROLMENT_LINK_ISSUED')
  }

  def "an event without a single factor records no factor id, rather than a placeholder"() {
    when: 'a recovery-code set is generated: it concerns the account, not one factor'
    trail.succeeded(USER, Event.RECOVERY_CODES_GENERATED, null, null, NOW)

    then: 'null, not 0 or -1 — a fake id would join to nothing and look like a real factor'
    repository.events.first().factorId() == null
  }

  def "an unknown origin is stored as null, not as a claim"() {
    when: 'this deployment cannot resolve a client origin'
    trail.succeeded(USER, Event.FACTOR_USED, 1L, null, NOW)

    then: 'null is the honest value; "localhost" or an empty string would be an assertion we cannot make'
    repository.events.first().origin() == null
  }

  // ---------------------------------------------------------------- it must never fail the caller

  def "an unavailable audit store does not fail the action being audited"() {
    given: 'the store is down'
    def broken = new MfaAuditTrail(RecordingAuditRepository.failing())

    when: 'a login records factor use'
    broken.succeeded(USER, Event.FACTOR_USED, 1L, null, NOW)

    then: 'no exception reaches the login path — this is the whole point'
    noExceptionThrown()
  }

  def "the same holds for a refusal, which is also on the login path"() {
    given:
    def broken = new MfaAuditTrail(RecordingAuditRepository.failing())

    when:
    broken.rejected(USER, Event.FACTOR_USED, null, null, NOW)

    then:
    noExceptionThrown()
  }

  def "the store beating is not swallowed silently at the repository level"() {
    // The absorbing happens in the application service, not in the adapter. If the adapter also
    // swallowed, a broken schema would look like a working audit trail from every angle.
    given:
    MfaAuditRepository failing = RecordingAuditRepository.failing()

    when:
    failing.append(MfaAuditEvent.byAccount(USER, Event.FACTOR_USED, Outcome.SUCCEEDED, null, null, NOW))

    then:
    thrown(IllegalStateException)
  }

  // ---------------------------------------------------------------- the record itself

  def "an event with no actor is refused at construction"() {
    when:
    MfaAuditEvent.byAccount(' ', Event.FACTOR_USED, Outcome.SUCCEEDED, null, null, NOW)

    then:
    thrown(IllegalArgumentException)
  }

  def "the stored strings are lower-cased, so a query does not depend on enum spelling"() {
    expect:
    Event.FACTOR_ENROLLED.stored() == 'factor_enrolled'
    Outcome.REJECTED.stored() == 'rejected'
  }

  def "the stored event names fit the column"() {
    // varchar(48) in the schema. A longer name would fail at insert time, in production, on the login
    // path — discovered as a broken login rather than as a broken audit row.
    expect:
    Event.values().every { it.stored().length() <= 48 }
    Outcome.values().every { it.stored().length() <= 16 }
  }
}
