package life.qbic.datamanager.views.login

import life.qbic.identity.application.mfa.MfaAuditTrail
import life.qbic.identity.application.mfa.PendingTotpEnrolment
import life.qbic.identity.application.mfa.SecondFactorSecretProtector
import life.qbic.identity.application.mfa.TotpEnrolmentService
import life.qbic.identity.domain.model.mfa.SecondFactor
import life.qbic.identity.domain.model.mfa.Totp
import life.qbic.identity.domain.repository.MfaAuditRepository
import life.qbic.identity.domain.repository.SecondFactorRepository
import spock.lang.Specification

import java.time.Instant

/**
 * <b>Confirming the code is what completes the enrolment</b>
 *
 * <p>A product decision, recorded here because the code has already been through two other shapes and
 * both were defensible:</p>
 *
 * <ol>
 *   <li><b>Original:</b> the factor and the codes were written, then the sheet opened. A refresh kept
 *       the enrolment and lost the only copy of the codes.</li>
 *   <li><b>Interim:</b> both writes were deferred until the sheet was acknowledged, so a refresh left
 *       nothing behind (MFA-100). Safe, but it made dismissing a sheet <em>destructive</em> — and the
 *       sheet cannot be made un-dismissable without trapping someone with no printer to hand.</li>
 *   <li><b>Decided:</b> the confirmed second factor is the enrolment. The sheet that follows is
 *       advisory: loud about the codes, but not a gate. This spec pins that.</li>
 * </ol>
 *
 * <p>What the decision buys: an account is either enrolled or not, decided by a thing the user actually
 * did (a valid code from the app), never by whether they pressed a second button. What it costs: an
 * enrolled account may have codes nobody has seen — which is why the sheet is made urgent and why the
 * account-level recovery path is regeneration from the settings page, not a stored copy.</p>
 */
class EnrolmentCompletesOnFactorConfirmationSpec extends Specification {

  static final String USER = '3f1a7c2e-0b6d-4a51-9c8e-2d7f4b6a1c33'

  RecordingFactors factors = new RecordingFactors()
  EnrolmentIdentityProtector protector = new EnrolmentIdentityProtector()

  private TotpEnrolmentService service() {
    return new TotpEnrolmentService(factors, protector, new MfaAuditTrail(new SilentAudit()))
  }

  private PendingTotpEnrolment pendingWith(String seed) {
    new PendingTotpEnrolment(USER, 'Authenticator app', protector.protect(seed.toCharArray()),
        'otpauth://x', Instant.now())
  }

  def "confirming a valid code persists the factor"() {
    given: "this single call is the enrolment - nothing later can be required of the user"
    def seed = Totp.newSeed()

    when:
    service().confirm(pendingWith(seed), Totp.code(seed, Instant.now()), Instant.now())

    then:
    factors.saved.size() == 1
    factors.saved.first().userId() == USER
    factors.saved.first().isActive()
  }

  def "a wrong code leaves the account unenrolled"() {
    given: "the only thing that must never complete an enrolment is an unproven factor"
    when:
    service().confirm(pendingWith(Totp.newSeed()), '000000', Instant.now())

    then:
    thrown(life.qbic.identity.application.mfa.InvalidTotpCodeException)
    factors.saved.isEmpty()
  }

  def "an enrolment started too long ago is refused"() {
    given: "a pending seed left in a session must not become a factor days later"
    def seed = Totp.newSeed()
    def stale = new PendingTotpEnrolment(USER, 'Authenticator app',
        protector.protect(seed.toCharArray()), 'otpauth://x', Instant.now().minusSeconds(3600))

    when:
    service().confirm(stale, Totp.code(seed, Instant.now()), Instant.now())

    then:
    thrown(life.qbic.identity.application.mfa.EnrolmentExpiredException)
    factors.saved.isEmpty()
  }

  def "beginning an enrolment alone persists nothing"() {
    given: "scanning a QR code is not a promise that the user can produce a code"
    when:
    service().begin(USER, 'Authenticator app', 'ada@example.org', Instant.now())

    then:
    factors.saved.isEmpty()
  }
}

/** Records the durable factor writes. */
class RecordingFactors implements SecondFactorRepository {
  final List<SecondFactor> saved = []

  @Override
  void lockAccount(String userId) {
    // No locking in a fake: the production adapter takes the users row lock.
  }

  @Override
  SecondFactor save(SecondFactor factor) {
    saved << factor
    return factor
  }

  @Override
  Optional<SecondFactor> findById(long id) {
    return saved.find { it.id() == id }
  }

  @Override
  List<SecondFactor> findAllByUserId(String userId) {
    return saved.findAll { it.userId() == userId }
  }

  @Override
  List<SecondFactor> findActiveByUserId(String userId) {
    return saved.findAll { it.userId() == userId && it.isActive() }
  }

  @Override
  boolean hasActiveFactor(String userId) {
    return !findActiveByUserId(userId).isEmpty()
  }
}

/** Stands in for the vault; pads to ciphertext shape so {@code ProtectedSecret} accepts it. */
class EnrolmentIdentityProtector implements SecondFactorSecretProtector {

  @Override
  String protect(char[] plaintext) {
    byte[] seed = new String(plaintext).getBytes('UTF-8')
    byte[] shaped = new byte[12 + seed.length + 16]
    System.arraycopy(seed, 0, shaped, 12, seed.length)
    return Base64.encoder.encodeToString(shaped)
  }

  @Override
  char[] reveal(String protectedSecret) {
    byte[] shaped = Base64.decoder.decode(protectedSecret)
    return new String(Arrays.copyOfRange(shaped, 12, shaped.length - 16), 'UTF-8').toCharArray()
  }
}

/** The audit trail is not under test here; it must simply accept the rows. */
class SilentAudit implements MfaAuditRepository {

  @Override
  void append(life.qbic.identity.domain.model.mfa.MfaAuditEvent event) {
  }
}
