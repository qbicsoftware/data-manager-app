package life.qbic.identity.application.mfa

import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Event
import life.qbic.identity.domain.model.mfa.MfaAuditEvent.Outcome
import spock.lang.Specification
import spock.lang.Unroll

/**
 * <b>Every wiring point that must emit an audit event actually does (AUTH-R-04)</b>
 *
 * <p>{@code MfaAuditTrailSpec} proves the recorder works. This spec proves the recorder is <em>called</em>
 * — which is the failure mode that has already bitten this epic twice: a control that is implemented,
 * tested in isolation, and never invoked. The MFA-25 fix is the precedent: correct code, dead because
 * nothing reached it.</p>
 *
 * <p>Deliberately a source-level check rather than a behavioural one. Constructing each service with its
 * full collaborator set to observe a side effect would test a rehearsal of the wiring; the property here
 * is simply "the call is present at the mutation point", and the call sites are one line each. Where a
 * behavioural assertion is cheap and already exists, it is referenced instead.</p>
 *
 * @see MfaAuditTrail
 */
class MfaAuditWiringSpec extends Specification {

  private static final String ROOT = 'src/main/java/life/qbic/identity/application/mfa/'

  @Unroll
  def "#service emits #event at its mutation point"() {
    given:
    def code = codeOf(ROOT + service)

    expect: 'the event type is named at the call site'
    code.contains(line)

    and: 'the recorder is invoked, not merely injected'
    code.contains('auditTrail.')

    where:
    service                            | event                             | line
    'TotpEnrolmentService.java'        | 'enrolment'                       | 'Event.FACTOR_ENROLLED'
    'SecondFactorService.java'         | 'removal'                         | 'Event.FACTOR_REMOVED'
    'SecondFactorVerificationService.java' | 'factor use'                  | 'Event.FACTOR_USED'
    'RecoveryCodeService.java'         | 'recovery use'                    | 'Event.RECOVERY_CODE_REDEEMED'
    'RecoveryCodeIssuance.java'        | 'recovery-set generation'         | 'Event.RECOVERY_CODES_GENERATED'
    'MfaReenrolmentService.java'       | 're-enrolment link issuance'      | 'Event.REENROLMENT_LINK_ISSUED'
  }

  def "a refusal is recorded wherever a refusal is possible"() {
    // Recording only successes produces a log of what already worked. Both services that can refuse a
    // credential must write the rejection too.
    given:
    def verification = codeOf(ROOT + 'SecondFactorVerificationService.java')
    def recovery = codeOf(ROOT + 'RecoveryCodeService.java')

    expect:
    verification.contains('auditTrail.rejected(')
    recovery.contains('auditTrail.rejected(')
  }

  def "no audit call site passes a code, seed or ciphertext"() {
    // MFA-97 confirmed the logs carry no secrets; moving to a queryable, administrator-readable store
    // must not lose that property. The assertion is on the argument lists of the audit calls themselves.
    given:
    def sources = [
        'TotpEnrolmentService.java',
        'SecondFactorService.java',
        'SecondFactorVerificationService.java',
        'RecoveryCodeService.java',
        'RecoveryCodeIssuance.java',
        'MfaReenrolmentService.java'
    ].collect { codeOf(ROOT + it) }

    and: 'every audit call, with its arguments'
    def calls = sources.collectMany { code -> auditArguments(code) }

    expect: 'the wiring exists, so this cannot pass vacuously'
    calls.size() >= 6

    and: 'each captured argument list is really an argument list — not a stray character'
    calls.every { it.contains('MfaAuditEvent.Event.') }

    and: 'no argument VALUE mentions anything secret'
    // Only the values are inspected, with the event constant removed first. The event NAMES legitimately
    // contain "code" (RECOVERY_CODE_REDEEMED), so a naive check on the whole argument list flags the one
    // event it should not — the check has to look at what is passed alongside the event, which is where a
    // code, seed or ciphertext would actually be smuggled in.
    calls.collect { args ->
      args.replaceAll(/MfaAuditEvent\.Event\.[A-Z_]+/, '')
    }.every { values ->
      !values.toLowerCase().contains('code') &&
          !values.contains('seed') &&
          !values.contains('Ciphertext') &&
          !values.contains('protectedSeed')
    }
  }

  def "the audit trail is a required collaborator, not an optional one"() {
    // An `@Autowired(required = false)` or a nullable field would let a deployment run with auditing
    // silently switched off — which is exactly the state AUTH-R-04 was found in.
    given:
    def sources = [
        'TotpEnrolmentService.java',
        'SecondFactorService.java',
        'SecondFactorVerificationService.java',
        'RecoveryCodeService.java',
        'MfaReenrolmentService.java'
    ].collect { codeOf(ROOT + it) }

    expect:
    sources.every { it.contains('this.auditTrail = requireNonNull(auditTrail') }
  }

  /**
   * Extracts the argument lists of every audit call in one source file.
   *
   * <p><b>Written with an explicit matcher loop on purpose.</b> The obvious Groovy version,
   * {@code (code =~ /.../).collect { m -> m[2] }}, does not do what it looks like: iterating a
   * {@code Matcher} yields the matched <em>strings</em>, so {@code m[2]} indexes a character out of that
   * string rather than returning capture group 2. The first version of this spec therefore compared
   * single characters against the word "code", found no secrets, and passed while two argument lists
   * plainly contained {@code RECOVERY_CODE}. The guard above ("each capture is really an argument list")
   * exists to make that failure loud instead of silent.</p>
   */
  private static List<String> auditArguments(String code) {
    def matcher = code =~ /auditTrail\.(?:succeeded|rejected)\(([^;]*?)\);/
    def result = []
    while (matcher.find()) {
      result << matcher.group(1).replaceAll(/\s+/, ' ').trim()
    }
    return result
  }

  private static String codeOf(String path) {
    return new File(path).getText('UTF-8')
        .replaceAll(/(?s)\/\*.*?\*\//, ' ')
        .replaceAll(/(?m)^\s*\/\/.*$/, ' ')
  }
}
