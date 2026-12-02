package life.qbic.datamanager.views.login

import spock.lang.Specification
import spock.lang.Unroll

/**
 * <b>The enrolment page must not describe itself as a sign-in step</b>
 *
 * <p>Seen in a screenshot of a real enrolment: the card says &ldquo;This installation requires a
 * second factor at sign-in … then type the code it shows to <em>finish signing in</em>&rdquo;, while the
 * support paragraph underneath says &ldquo;there is no other way <em>in</em> yet&rdquo;. A user reading
 * the first paragraph concludes they are nearly signed in and only need to finish; they are not. This
 * page runs before the account exists as far as the application is concerned, and it issues the
 * recovery codes that are the only way back in.</p>
 *
 * <h3>Why the wording stopped being true</h3>
 * <p>The page was written for the one case it originally served: an account registered before the
 * required posture came into force, reached the end of its grace window, and was then made to enrol at
 * sign-in. For that population the old sentence was accurate. Since the policy changed, this page is
 * reached by brand-new registrants instead — the ones the grace window no longer covers — and for them
 * &ldquo;finish signing in&rdquo; is false three times over: the account was never signed in, the step
 * is registration rather than authentication, and completing it is what makes the account usable at
 * all.</p>
 *
 * <h3>What the copy has to carry</h3>
 * <ul>
 *   <li>that this completes the <em>registration</em>, not a sign-in;</li>
 *   <li>nothing about the recovery codes. That warning belongs to {@code RecoveryCodesDialog}, which
 *       shows it at the moment the codes are on screen; repeating it on this page was tried and removed,
 *       because it grew the card by 71 px on a 1280x800 viewport and pushed the primary button out of
 *       view — reintroducing the low-resolution defect this page already had (MFA-93).</li>
 *   <li>nothing that promises entry through support, because that would read as a way past the factor
 *       (ADR 0011 B1). Naming a contact address for a genuine inability to install an app is fine; an
 *       e-mail as a route in is not.</li>
 * </ul>
 */
class EnrolmentPageCopySpec extends Specification {

  static final String SOURCE =
      'datamanager-app/src/main/java/life/qbic/datamanager/views/login/RequiredEnrolmentView.java'

  private static String code() {
    def file = new File(SOURCE)
    if (!file.exists()) {
      file = new File("../$SOURCE")
    }
    assert file.exists() : "$SOURCE not found from ${new File('.').absolutePath}"
    // Comments stripped: this file documents the copy it replaced, so a text search would match prose.
    return file.text
        .replaceAll(/(?s)\/\*.*?\*\//, '')
        .replaceAll(/(?m)\/\/.*$/, '')
  }

  @Unroll
  def "the page never tells a registrant they are 'finishing' a sign-in: #phrase"() {
    expect:
    !code().contains(phrase)

    where:
    phrase << ['finish signing in', 'finishing signing in', 'finish your sign in']
  }

  def "the page states that this step completes registration"() {
    expect: "a registrant needs to know whether they have an account yet, and the answer is 'almost'"
    code().toLowerCase().contains('registration')
  }

  def "the page does not repeat the recovery-code warning the dialog already gives"() {
    given: "one warning at the right moment beats two that also cost the button its place on screen"
    def source = code()

    expect: "no duplicated instruction to save codes on this page"
    !source.contains('mfa-recovery-warning')
    !source.toLowerCase().contains('keep them somewhere safe')
  }

  def "the recovery-code warning still reaches the user, from the dialog that shows the codes"() {
    given: "the reassurance only holds while the dialog says it"
    def dialog = new File('datamanager-app/src/main/java/life/qbic/datamanager/views/account/'
        + 'RecoveryCodesDialog.java')
    if (!dialog.exists()) {
      dialog = new File('../datamanager-app/src/main/java/life/qbic/datamanager/views/account/'
          + 'RecoveryCodesDialog.java')
    }
    def source = dialog.text.toLowerCase()

    expect:
    source.contains('save these recovery codes')

    and: "including what happens without them and who can help, and only in person"
    source.contains('cannot sign in by yourself')
    source.contains('in person')
  }

  def "the support paragraph does not read as a way past the factor"() {
    given:
    def source = code().toLowerCase()

    expect: "it may name a contact address for someone who genuinely cannot install an app…"
    source.contains('cannot install')

    and: "…but must not offer e-mail as an alternative route in"
    !source.contains('sign in with your password')
    !source.contains('reset your password')
  }
}
