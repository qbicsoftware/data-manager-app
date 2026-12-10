package life.qbic.datamanager.views.account

import life.qbic.identity.domain.model.mfa.MfaPolicyMode
import spock.lang.Specification
import spock.lang.Unroll

/**
 * <b>The enrolment banner must not outlive the enrolment it was asking for</b>
 *
 * <p>Reported from testing: after a user adds a factor on the settings page, the mandatory-enrolment
 * banner is still rendered in the shell. It disappears only when the browser is reloaded, which
 * replaces the whole UI and re-attaches everything.</p>
 *
 * <h3>Why a reload was the only cure</h3>
 * <p>Whether the banner belongs on screen depends on two facts that change <em>while the session is
 * running</em>: the posture, and whether the account has an active factor. The banner resolves both in
 * {@code onAttach} and in no other place. Attach fires once per UI, and the banner is mounted in the
 * application shell ({@code DataManagerLayout}), which is the same UI instance for every navigation —
 * so "add a factor" can never cause a re-decision. The class documentation claimed "one query per
 * navigation"; the code did one query per session. A page reload was the only event that re-attached
 * the component, which is exactly the symptom the tester described.</p>
 *
 * <h3>What this spec pins, and what it deliberately does not</h3>
 * <p>A Vaadin component cannot be attached meaningfully outside a UI, so these assertions are about the
 * <em>contract</em> rather than about rendering: that the banner re-decides on a navigation signal (the
 * one event that fires while the shell persists), that the signal is unsubscribed on detach so a
 * destroyed UI is not written to, and that the refresh path is the single place the decision lives, so
 * it cannot drift between attach and navigation.</p>
 */
class EnrolmentPromptRefreshSpec extends Specification {

  static final String SOURCE =
      'datamanager-app/src/main/java/life/qbic/datamanager/views/account/MfaEnrolmentPrompt.java'

  /**
   * The source, with comments and documentation removed.
   *
   * <p>These files discuss their own bugs at length — that is the house style — so a naive text search
   * for a method name matches the prose explaining why it exists. The assertions below are about code.
   */
  private static String code() {
    def file = new File(SOURCE)
    if (!file.exists()) {
      file = new File("../$SOURCE")
    }
    assert file.exists() : "$SOURCE not found from ${new File('.').absolutePath}"
    return file.text
        .replaceAll(/(?s)\/\*.*?\*\//, '')
        .replaceAll(/(?m)\/\/.*$/, '')
  }

  /**
   * The body of {@code afterNavigation}, so the assertion is about what that method <em>does</em>
   * rather than about a name appearing somewhere in the file. An earlier version of this spec counted
   * {@code refresh()} occurrences in the whole source and stayed green when the call was removed from
   * this method — the count was satisfied by the attach path. Deleting the body instead of the call
   * would have looked identical to that mutation.
   */
  private static String afterNavigationBody() {
    return methodBody(code(), 'afterNavigation(')
  }

  /**
   * The body of the method whose signature contains {@code signature}, so an assertion is about what
   * that method does rather than about a name appearing somewhere in the file.
   */
  private static String methodBody(String source, String signature) {
    int start = source.indexOf(signature)
    assert start >= 0 : "no $signature method — the contract has changed"
    int open = source.indexOf('{', start)
    int depth = 0
    for (int i = open; i < source.length(); i++) {
      if (source.charAt(i) == '{' as char) {
        depth++
      } else if (source.charAt(i) == '}' as char) {
        depth--
        if (depth == 0) {
          return source.substring(open, i + 1)
        }
      }
    }
    throw new IllegalStateException("unbalanced braces after $signature")
  }

  def "the banner re-decides when navigation completes, not only when it is attached"() {
    given: "the shell persists across navigations, so attach fires once per session"
    def source = code()

    expect: "a navigation signal is what makes a change on another page visible to the banner"
    source.contains('addAfterNavigationListener')

    and: "and it re-runs the same decision the attach path uses, so the two cannot disagree"
    afterNavigationBody().contains('refresh()')
  }

  /**
   * Attach and after-navigation both fire in the same navigation, attach first. The recovery-code
   * notice is one-shot, so claiming it on attach meant the following after-navigation refresh found
   * it already consumed, fell through to the ordinary prompt decision and hid the banner again —
   * before the state ever reached the browser. The event notice must therefore be claimed only from
   * the navigation-completed path, never from attach or the shared prompt refresh.
   */
  def "the one-shot recovery notice is claimed after navigation, not on attach"() {
    given:
    def source = code()

    expect:
    !methodBody(source, 'onAttach(').contains('showRecoveryCodesLeft')
    !methodBody(source, 'private void refresh()').contains('showRecoveryCodesLeft')

    and:
    afterNavigationBody().contains('showRecoveryCodesLeft')
  }

  def "the navigation subscription is released when the banner is detached"() {
    given: "a listener left on a detached component writes to a UI that no longer exists"
    def source = code()

    expect: "the subscription is held as a Registration and released with it"
    source.contains('onDetach(DetachEvent')
    source.contains('navigationRegistration.remove()')
    source.contains('navigationRegistration = null')
  }

  def "the factor lookup happens in exactly one place"() {
    given: "two copies of 'does this account have a factor' is how the banner and the page diverge"
    def source = code()

    expect:
    source.count('activeFactors(') == 1
  }

  @Unroll
  def "the banner is suppressed on every two-factor setup route: #route"() {
    given: "re-deciding on navigation made this reachable — the banner used to keep its old state"
    expect: "being asked to set up a factor while standing on the setup page is the wart this avoids"
    MfaEnrolmentPrompt.isSetupRoute(route) == expected

    where:
    route                          || expected
    'settings/two-factor'          || true
    'settings/two-factor/enrol'    || true
    'settings/profile'             || false
    'projects/42'                  || false
    ''                             || false
  }

  @Unroll
  def "the banner still refuses to render itself on the page that does the enrolling: #why"() {
    given: "showing the prompt over the setup page would ask for what the user is already doing"
    expect:
    TwoFactorSettingsCopy.promptVisible(mode, hasFactor, dismissed) == expected

    where:
    why                                          | mode                      | hasFactor | dismissed || expected
    'no factor yet under REQUIRED'               | MfaPolicyMode.REQUIRED    | false     | false     || true
    'the case in the report: factor just added'  | MfaPolicyMode.REQUIRED    | true      | false     || false
    'the case in the report, under OPTIONAL'     | MfaPolicyMode.OPTIONAL    | true      | false     || false
    'never under OFF'                            | MfaPolicyMode.OFF         | false     | false     || false
    'dismissed in this session'                  | MfaPolicyMode.OPTIONAL    | false     | true      || false
  }
}
