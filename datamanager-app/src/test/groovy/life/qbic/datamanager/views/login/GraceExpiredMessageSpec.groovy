package life.qbic.datamanager.views.login

import life.qbic.datamanager.security.mfa.MfaPendingLogin
import spock.lang.Specification

import java.time.Instant

/**
 * <b>Regression: the lockout must say why it happened (MFA-64B)</b>
 *
 * <p>An account past its enrolment window is correctly refused, and then shown nothing. The redirect is
 * {@code /login/second-factor?graceExpired}, but the challenge page opens with:</p>
 *
 * <pre>
 * var candidate = MfaPendingLogin.usableFrom(session, Instant.now());
 * if (candidate.isEmpty()) {
 *   MfaPendingLogin.clear(session);
 *   event.rerouteTo(LoginLayout.class);   // ← before the graceExpired check is ever reached
 *   return;
 * }
 * pending = candidate.get();
 * if (queryParameters.containsKey("graceExpired")) { showGraceExpired(); ... }
 * </pre>
 *
 * <p>The {@code GraceExpired} branches in {@code MfaLoginSuccessHandler} and
 * {@code MfaChallengeEnforcementFilter} deliberately store <b>no</b> pending login — the whole point is
 * that nothing was established. So the guard above is always taken, the user is bounced to a bare login
 * form, and the explanation sits in a method that cannot be reached. Being refused without a reason is
 * the defect: the password was correct, so this is not an enumeration oracle, it is the account owner
 * being told to call support before they work it out themselves.</p>
 *
 * <h3>What these cases pin</h3>
 * <p>The order of the two checks is the bug, so that is what is asserted — structurally, from the
 * source, because {@code beforeEnter} needs a live Vaadin routing event and this module has no UI test
 * infrastructure. {@link #GRACE_EXPIRED_PARAMETER} is also pinned to the exact query key that both
 * redirects emit, since a typo there would silently disable the whole message.</p>
 *
 * @see SecondFactorView
 */
class GraceExpiredMessageSpec extends Specification {

  private static final String VIEW =
      'src/main/java/life/qbic/datamanager/views/login/SecondFactorView.java'

  def "the query parameter matches what both redirects emit"() {
    expect: "the view's key is the one the challenge and the filter append to the URL"
    SecondFactorView.GRACE_EXPIRED_PARAMETER == 'graceExpired'

    and: "and both producers spell it the same way"
    codeOf('src/main/java/life/qbic/datamanager/security/mfa/MfaLoginSuccessHandler.java')
        .contains('GRACE_EXPIRED_PARAMETER')
    codeOf('src/main/java/life/qbic/datamanager/security/mfa/MfaChallengeEnforcementFilter.java')
        .contains('GRACE_EXPIRED_PARAMETER')

    and: "neither producer hard-codes the literal any more, so a rename cannot half-apply"
    !codeOf('src/main/java/life/qbic/datamanager/security/mfa/MfaLoginSuccessHandler.java')
        .contains('?graceExpired')
    !codeOf('src/main/java/life/qbic/datamanager/security/mfa/MfaChallengeEnforcementFilter.java')
        .contains('?graceExpired')
  }

  def "the grace-expired state is decided before the pending-login guard can reroute away"() {
    given: 'the body of beforeEnter, which is where the two checks race'
    def body = methodBody(SecondFactorView, 'beforeEnter')

    expect: 'the expired-window question is asked first'
    body.contains('isGraceExpiredRequest')
    body.contains('rerouteTo')
    body.indexOf('isGraceExpiredRequest') < body.indexOf('rerouteTo')

    and: 'it reads the shared key rather than a literal of its own'
    methodBody(SecondFactorView, 'isGraceExpiredRequest').contains('GRACE_EXPIRED_PARAMETER')

    and: 'and the pending-login guard is still there, so the page is not an entry point'
    body.contains('usableFrom')
  }

  def "the message explains the lockout and names a way forward"() {
    given:
    def expired = methodBody(SecondFactorView, 'showGraceExpired')

    expect: 'it says the window passed and the user has been signed out'
    expired.toLowerCase().contains('enrolment window')
    expired.toLowerCase().contains('passed')
    expired.toLowerCase().contains('signed out')

    and: 'it offers no self-service recovery path, because a compromised mailbox must not suffice'
    !expired.contains('reenrolmentService')
    !expired.toLowerCase().contains('one-time link')
    !expired.toLowerCase().contains('e-mail me a setup link')

    and: 'it asks the user to contact support and arrange identity verification'
    expired.contains('contactEmail')
    expired.contains('mailto:')
    expired.toLowerCase().contains('appointment')
    expired.toLowerCase().contains('verify your identity')

    and: 'it hides the challenge and recovery-code controls'
    expired.contains('codeSection.setVisible(false)')
    expired.contains('recoverySection.setVisible(false)')
    expired.contains('links.setVisible(false)')
    expired.contains('noFactorLeft.setVisible(false)')

    and: 'it no longer sends users to an administrator who has no such button'
    !expired.toLowerCase().contains('ask an administrator')
  }

  def "a pending login for the refused account is not required to render the message"() {
    // The heart of the defect: requiring a pending login is what made the message unreachable, because
    // the GraceExpired branches store none by design. The page must render the message without one.
    given:
    def view = codeOf(VIEW)

    expect:
    view.contains('showGraceExpired')

    and: 'the view no longer injects the mailbox re-enrolment service'
    !view.contains('MfaReenrolmentService')

    and: 'the message path does not depend on `pending` having been assigned'
    def expired = methodBody(SecondFactorView, 'showGraceExpired')
    !expired.contains('pending.userId()')
  }

  // ------------------------------------------------------------------ helpers

  /**
   * The executable body of a method, with comments removed.
   *
   * <p>Comments go because this file explains its own bug: a plain text search would find the
   * explanation of the wrong order and report it as the wrong order.</p>
   */
  private static String methodBody(Class<?> type, String name) {
    def text = codeOf("src/main/java/life/qbic/datamanager/views/login/${type.simpleName}.java")
    // Match the DECLARATION, not a call site: a body ends with '{' after the closing paren, whereas a
    // call ends with ';'. Searching for the bare name found `showGraceExpired();` inside beforeEnter and
    // happily returned the enclosing method instead.
    int start = -1
    int from = text.indexOf(name + '(')
    while (from > -1) {
      int close = text.indexOf(')', from)
      if (close > -1 && text.substring(close + 1).trim().startsWith('{')) {
        start = from
        break
      }
      from = text.indexOf(name + '(', from + 1)
    }
    assert start > -1 : "no declaration of ${name} in ${type.simpleName}"
    int open = text.indexOf('{', start)
    int depth = 0
    for (int i = open; i < text.length(); i++) {
      char c = text.charAt(i)
      if (c == '{' as char) depth++
      if (c == '}' as char) {
        depth--
        if (depth == 0) return text.substring(open, i + 1)
      }
    }
    return text.substring(open)
  }

  private static String codeOf(String path) {
    return new File(path).getText('UTF-8')
        .replaceAll(/(?s)\/\*.*?\*\//, ' ')
        .replaceAll(/(?m)^\s*\/\/.*$/, ' ')
  }
}
