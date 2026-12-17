package life.qbic.datamanager.views.login

import spock.lang.Specification

/**
 * <b>A page reload must not create a second factor (MFA-100)</b>
 *
 * <p>The report was about a lost recovery-code sheet, but the same deferral that fixes it exposed a
 * second defect on the same path: a pending login stays usable for five minutes, and the enrolment page
 * used to render unconditionally. So a user who confirmed a code, saw the sheet and reloaded got the
 * setup form again — and confirming once more created a <b>second TOTP factor</b> on an account that
 * already had one. Two authenticator entries, one of which is noise, and the user has no way to tell
 * which.</p>
 *
 * <p>Nothing in the domain prevents that: {@code TotpEnrolmentService.confirm} has no reason to refuse a
 * valid code for an account that already has a factor, because enrolment is a legitimate repeat action
 * on the settings page. The guard therefore belongs at the entry point, where "this is registration"
 * is known.</p>
 *
 * <p>Pinned at the source level: {@code beforeEnter} needs a servlet session, a live UI and a pending
 * login, and the property under test is that the factor check happens <em>before</em> the form is
 * rendered — an ordering, best read from the code.</p>
 */
class EnrolmentPageRefusesSecondFactorSpec extends Specification {

  static final String SOURCE =
      'datamanager-app/src/main/java/life/qbic/datamanager/views/login/RequiredEnrolmentView.java'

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

  private static String beforeEnterBody() {
    String source = code()
    int signature = source.indexOf('public void beforeEnter(')
    assert signature >= 0 : 'no beforeEnter'
    int open = source.indexOf('{', signature)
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
    throw new IllegalStateException('unbalanced braces in beforeEnter')
  }

  def "the page checks for an existing factor before it renders the enrolment form"() {
    given:
    String body = beforeEnterBody()

    expect: "otherwise a reload re-offers enrolment to an account that already has a factor"
    body.contains('activeFactors(')

    and: "the guard is a real condition, not one that has been short-circuited for debugging"
    !body.contains('false &&') && !body.contains('true ||')
  }

  def "the factor check comes before render()"() {
    given:
    String body = beforeEnterBody()

    expect: "a check after the render would be too late — the form is already on screen"
    int check = body.indexOf('activeFactors(')
    int render = body.indexOf('render()')
    check >= 0 && render >= 0 && check < render
  }

  def "an account that already has a factor is let straight through instead of being asked again"() {
    expect: "the pending login is completed, not discarded — the password was already verified"
    beforeEnterBody().contains('sessionCompletion.complete(')
  }
}
