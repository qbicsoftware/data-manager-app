package life.qbic.datamanager.views.login

import life.qbic.datamanager.views.account.TwoFactorSettingsCopy
import spock.lang.Specification
import spock.lang.Unroll

/**
 * <b>Regression: using the last recovery code must say so (MFA-41b)</b>
 *
 * <p>Recovery codes are the break-glass path (AUTH-R-03): the only way back in when the authenticator
 * is gone. A set is issued once, shown once, and each code works once — so when the last one is
 * redeemed, the account is one lost phone away from an identity check at the helpdesk, and nothing the
 * user can see tells them that.</p>
 *
 * <p>The QA run reported exactly that gap: "After log-in with the last valid recovery code, I expect a
 * warning that they all are consumed." Recorded as FAILURE (MFA-41b).</p>
 *
 * <h3>Where the notice has to live, and why the obvious place does not work</h3>
 * <p>The challenge page (<code>SecondFactorView</code>) cannot show it. Redeeming a code establishes the
 * session and redirects, so any sentence written into that page's components is discarded one
 * instruction later — a mistake found while writing this spec, not in review.</p>
 *
 * <p>So the count travels in the session and is rendered by {@link MfaEnrolmentPrompt}, which is
 * mounted in the application shell: it survives the redirect and appears at the top of the page the
 * user lands on. It is shown once (the attribute is consumed) because a notice about an event must not
 * become a permanent banner.</p>
 *
 * <h3>What the sentence must say, and must not</h3>
 * <ul>
 *   <li>that this was the last code, so the set is empty;</li>
 *   <li>that the way forward is regenerating the recovery codes, which issues a fresh set without
 *       replacing the authenticator app;</li>
 *   <li>nothing about e-mail, because mailbox control must never read as the way past a factor
 *       (ADR 0011 B1) — and a user in this state is the one most likely to look for that shortcut.</li>
 * </ul>
 */
class LastRecoveryCodeWarningSpec extends Specification {

  // ---------------------------------------------------------------- the empty set

  def "the empty-set heading names the loss"() {
    expect:
    TwoFactorSettingsCopy.recoveryCodesLeftTitle(0).toLowerCase().contains("no recovery codes")
  }

  def "the empty-set body names the consequence and the way forward"() {
    given:
    def body = TwoFactorSettingsCopy.recoveryCodesLeftBody(0).toLowerCase()

    expect: "what just happened"
    body.contains("last recovery code")

    and: "what is now missing"
    body.contains("none are left")

    and: "the action that restores the safety net"
    body.contains("regenerate your recovery codes")
    body.contains("fresh set")

    and: "it does not send the user to replace an app that still works"
    !body.contains("authenticator app")
  }

  def "the empty-set body does not offer an e-mail reset"() {
    given:
    def body = TwoFactorSettingsCopy.recoveryCodesLeftBody(0).toLowerCase()

    expect:
    !body.contains("e-mail")
    !body.contains("email")
    !body.contains("support will")
  }

  // ---------------------------------------------------------------- codes still left

  @Unroll
  def "with #left left the notice states the count rather than warning about running out"() {
    given:
    def body = TwoFactorSettingsCopy.recoveryCodesLeftBody(left)

    expect: "the count is stated"
    body.contains(String.valueOf(left))

    and: "a plural count is plural, a single one is not"
    body.contains(expected)

    and: "it is not the empty-set warning"
    body != TwoFactorSettingsCopy.recoveryCodesLeftBody(0)

    where:
    left | expected
    1    | "1 code is still unused"
  }

  def "a single remaining code reads as singular, not '1 codes'"() {
    expect:
    !TwoFactorSettingsCopy.recoveryCodesLeftBody(1).contains("1 codes")
  }

  def "with one code left the notice still recommends regenerating the set"() {
    given:
    def body = TwoFactorSettingsCopy.recoveryCodesLeftBody(1).toLowerCase()

    expect:
    body.contains("regenerate your recovery codes")
    body.contains("fresh set")
  }

  @Unroll
  def "with #left codes left the notice directs the user to fix their second factor instead of regenerating"() {
    given:
    def body = TwoFactorSettingsCopy.recoveryCodesLeftBody(left)
    def expected = "You signed in with a recovery code. Make sure your authenticator app is set up " +
        "correctly or add a new one from the two-factor settings."

    expect: "the notice tells the user to fix or replace the authenticator app"
    body == expected

    and: "it does not ask for new recovery codes while several remain"
    !body.toLowerCase().contains("regenerate")
    !body.toLowerCase().contains("fresh set")

    where:
    left << [2, 4, 9]
  }

  def "a spent set and a nearly-spent set are different messages"() {
    expect:
    TwoFactorSettingsCopy.recoveryCodesLeftTitle(0)
        != TwoFactorSettingsCopy.recoveryCodesLeftTitle(1)
  }

  // ---------------------------------------------------------------- the banner treatment

  def "the empty-set banner carries the warning class, not the normal primary treatment"() {
    given:
    def prompt = codeOf('src/main/java/life/qbic/datamanager/views/account/MfaEnrolmentPrompt.java')

    expect: 'the class is applied to the empty-set branch'
    prompt.contains('if (noneLeft)')
    prompt.contains('addClassName("mfa-prompt--warning")')

    and: 'it is cleared before the ordinary enrolment prompt is decided'
    prompt.contains('removeClassName("mfa-prompt--warning")')
  }

  // ---------------------------------------------------------------- the transport

  /**
   * <b>This case used to assert nothing.</b> It checked that a constant was non-null and contained the
   * substring {@code "recovery-codes-left"} — a comparison of a value with itself. It passed for a full
   * round while the feature did not work, because the challenge wrote the count into the servlet
   * {@code HttpSession} and the prompt read the Vaadin session. Green, and meaningless.
   *
   * <p>The transport is now pinned where it can actually fail: {@code RecoveryCodeCountNoticeSpec}
   * asserts that one object owns the store and that its API takes no session, so no caller can pick the
   * wrong one. What remains here is the property this file is about — that a handover exists at all,
   * because the redirect discards anything written into the challenge page's components.</p>
   */
  def "the count is handed over for the next page, because the redirect discards page text"() {
    given: 'the two halves of the handover, with comments removed so the explanation cannot match'
    def write = codeOf('src/main/java/life/qbic/datamanager/views/login/SecondFactorView.java')
    def read = codeOf('src/main/java/life/qbic/datamanager/views/account/MfaEnrolmentPrompt.java')

    expect: 'the challenge records a count instead of writing into its own (doomed) components'
    write.contains('RecoveryCodeCountNotice.remember(')

    and: 'the prompt consumes that same notice'
    read.contains('RecoveryCodeCountNotice.consume()')
  }

  def "neither side names a session key of its own for this count"() {
    given: 'a shared public key was what let the two sides disagree about the store (MFA-41b)'
    def write = codeOf('src/main/java/life/qbic/datamanager/views/login/SecondFactorView.java')
    def read = codeOf('src/main/java/life/qbic/datamanager/views/account/MfaEnrolmentPrompt.java')

    expect:
    !write.contains('recovery-codes-left')
    !read.contains('recovery-codes-left')
  }

  private static String codeOf(String path) {
    return new File(path).getText('UTF-8')
        .replaceAll(/(?s)\/\*.*?\*\//, ' ')
        .replaceAll(/(?m)^\s*\/\/.*$/, ' ')
  }
}
