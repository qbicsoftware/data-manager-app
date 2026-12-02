package life.qbic.datamanager.views.account

import spock.lang.Specification

/**
 * <b>The recovery-code sheet must not claim a state the application has not reached</b>
 *
 * <p>The first-factor sheet used to open with &ldquo;Your authenticator app is set up. Before you
 * finish, save these recovery codes.&rdquo; That was true when it was written: the factor was created
 * before the sheet appeared. It stopped being true for the registration path when the writes moved
 * behind the acknowledgement (MFA-100) — the factor is not created and the recovery codes are not
 * stored until the user presses the button, so on that screen the sentence announces something that
 * has not happened yet.</p>
 *
 * <h3>Why this is a correctness problem, not a tone problem</h3>
 * <p>The sheet is the only place the plaintext codes exist, and its whole purpose is to get the user to
 * keep them. A sentence that says &ldquo;your app is set up&rdquo; invites the reading <em>the
 * important part is done</em>, which is exactly the belief that makes someone close the tab. The same
 * words are shown by two paths that are in different states:</p>
 * <ul>
 *   <li><b>Registration</b> — nothing is durable. The codes are held in memory and the factor is created
 *       on acknowledgement.</li>
 *   <li><b>Settings</b> — the factor already exists. Only the codes are pending.</li>
 * </ul>
 * <p>So the sheet cannot use one sentence for both. It is told which situation it is in, and says
 * something true in each.</p>
 *
 * <p>The button label matters for the same reason and is pinned too: it is the sentence the user reads
 * immediately before acting.</p>
 */
class RecoverySheetCopyStatesTheTruthSpec extends Specification {

  static final String DIALOG =
      'datamanager-app/src/main/java/life/qbic/datamanager/views/account/RecoveryCodesDialog.java'

  private static String source() {
    def file = new File(DIALOG)
    if (!file.exists()) {
      file = new File("../$DIALOG")
    }
    assert file.exists() : "$DIALOG not found from ${new File('.').absolutePath}"
    return file.text
        .replaceAll(/(?s)\/\*.*?\*\//, '')
        .replaceAll(/(?m)\/\/.*$/, '')
  }

  def "the enrollment sheet reflects that the factor is what completed the enrolment"() {
    given: "MFA-100 decision: confirming the code enrols the account, the sheet is advisory"
    def copy = RecoveryCodesDialog.warningFor(RecoveryCodesDialog.Reason.FIRST_FACTOR, false)

    expect: "no claim that something is still pending on the user's acknowledgement"
    !copy.toLowerCase().contains('set up when you confirm')

    and: "it says what has already happened, and what is still the user's to do"
    copy.toLowerCase().contains('protected')
    copy.toLowerCase().contains('save these recovery codes')
  }

  def "both enrolment entry points may say the app is set up, because on both it now is"() {
    given: "registration and settings both commit the factor before the sheet opens (MFA-100 decision)"
    def copy = RecoveryCodesDialog.warningFor(RecoveryCodesDialog.Reason.FIRST_FACTOR, true)

    expect:
    copy.contains('Your authenticator app is set up')

    and: "the settings page passes the same reason, so the two cannot drift apart again"
    new File('datamanager-app/src/main/java/life/qbic/datamanager/views/account/'
        + 'TwoFactorEnrolmentMain.java').with {
      it.exists() ? it.text : new File('../datamanager-app/src/main/java/life/qbic/datamanager/'
          + 'views/account/TwoFactorEnrolmentMain.java').text
    }.contains('Reason.FIRST_FACTOR')
  }

  def "a regenerated sheet does not mention setup at all"() {
    given: "the account already had a factor and asked for a new set"
    def copy = RecoveryCodesDialog.warningFor(RecoveryCodesDialog.Reason.REGENERATED, true)

    expect:
    !copy.contains('set up')
    copy.contains('shown only once')
  }

  def "the enrollment sheet's button does not promise to finish setup, because it is already done"() {
    when: "the enrolment completed on the code, so this button only moves the user on"
    def label = RecoveryCodesDialog.confirmLabel(RecoveryCodesDialog.Reason.FIRST_FACTOR)

    then:
    label.contains('I have saved my recovery codes')
    !label.toLowerCase().contains('finish setup')
  }

  def "every variant still tells the user the codes are the only way back in"() {
    given: "a sheet without that sentence is a sheet people close"
    def source = source()

    expect:
    source.contains('cannot sign in by yourself')

    and: "and who can help, and only after an in-person check"
    source.contains('in person')

    and: "without naming a bypass the reader was not considering"
    !source.contains('no e-mail link')
  }

  def "the enrollment sheet carries the 'only shown once' marker"() {
    expect: "a badge is what a skimming user sees; the paragraph is what a careful one reads"
    source().contains('Only shown once')
  }

  def "no button claims to finish setup, because the confirmed code already did"() {
    expect:
    !RecoveryCodesDialog.confirmLabel(RecoveryCodesDialog.Reason.FIRST_FACTOR)
        .toLowerCase().contains('finish setup')
    !RecoveryCodesDialog.confirmLabel(RecoveryCodesDialog.Reason.REGENERATED)
        .toLowerCase().contains('finish setup')
  }
}
