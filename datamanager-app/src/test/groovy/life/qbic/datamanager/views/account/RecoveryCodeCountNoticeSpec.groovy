package life.qbic.datamanager.views.account

import com.vaadin.flow.server.VaadinSession
import spock.lang.Specification

/**
 * <b>Regression: the recovery-code count must survive the trip from the challenge to the shell
 * (MFA-41b)</b>
 *
 * <p>The notice never appeared, and it failed twice, which is the interesting part. Round 1 wrote the
 * count from {@code SecondFactorView} into the servlet {@code HttpSession}; round 2's report guessed the
 * cause and was right — {@code MfaEnrolmentPrompt} reads the <em>Vaadin</em> session, and the two are
 * unrelated maps ({@code VaadinSession} keeps its own {@code Attributes} and never consults the servlet
 * session). Round 1's "fix" therefore moved a value between two places that cannot see each other.</p>
 *
 * <h3>What these cases pin</h3>
 * <p>Not "the prompt reads the attribute the challenge writes" — that is what the previous spec said,
 * by asserting that a constant contains the substring {@code "recovery-codes-left"}. It passed while
 * the feature was broken, because it compared the constant with itself.</p>
 *
 * <p>Instead: that the handover happens through <b>one</b> object which owns the store, and that the
 * object's API makes the original defect unexpressible. {@link RecoveryCodeCountNotice#remember(int)}
 * takes no session argument, so there is no store to choose wrongly, and the session is whatever
 * {@link VaadinSession#getCurrent()} is — the same one the prompt will read from.</p>
 *
 * <h3>Why there is no end-to-end case here</h3>
 * <p>The honest version of that case needs a running Vaadin UI, and this module has no testbench or
 * {@code @SpringBootTest} (no MariaDB, Artemis, SMTP, OpenBIS or vault in unit tests). A
 * {@code VaadinSession} cannot be constructed standalone either: it requires a service lock. Rather than
 * fake the framework and assert a rehearsal of it, the structural guarantee is pinned — the defect was
 * two call sites disagreeing about a store, and the fix is that only one call site exists.</p>
 *
 * @see RecoveryCodeCountNotice
 */
class RecoveryCodeCountNoticeSpec extends Specification {

  def "the notice owns the session key, so a stale key is not expressible"() {
    expect: "the key is private to the notice, not a public constant others may bypass"
    RecoveryCodeCountNotice.declaredFields
        .findAll { it.name == 'ATTRIBUTE' }
        .every { !java.lang.reflect.Modifier.isPublic(it.modifiers) }
  }

  /**
   * Reads a source file with comments removed.
   *
   * <p>Necessary because this spec's own subject is discussed in the javadoc of the files it inspects:
   * a plain text search would match the explanation of the bug and report the bug as present. Assertions
   * about what code does must look at code.</p>
   */
  private static String codeOf(String path) {
    return new File(path).getText('UTF-8')
        .replaceAll(/(?s)\/\*.*?\*\//, ' ')
        .replaceAll(/(?m)^\s*\/\/.*$/, ' ')
  }

  def "remember takes no session argument, so it cannot be aimed at the wrong store"() {
    // This is the assertion the previous arrangement could not make. The bug was a caller choosing
    // `HttpSession` where the reader used `VaadinSession`; removing the parameter removes the choice.
    given:
    def remember = RecoveryCodeCountNotice.getMethod('remember', int.class)

    expect:
    remember.parameterCount == 1
    remember.parameterTypes.toList() == [int.class]
  }

  def "consume takes no session argument either, for the same reason"() {
    expect:
    RecoveryCodeCountNotice.getMethod('consume').parameterCount == 0
  }

  def "both sides go through the Vaadin session, which is the store the prompt is attached to"() {
    given: 'the code of both halves of the handover, comments excluded'
    def notice = codeOf('src/main/java/life/qbic/datamanager/views/account/RecoveryCodeCountNotice.java')

    expect: 'the one store is the Vaadin session'
    notice.contains('VaadinSession.getCurrent()')

    and: 'neither half reaches for a servlet session, which is what broke it'
    !notice.contains('HttpSession')
    !notice.contains('VaadinServletRequest')
  }

  def "the challenge no longer writes to a servlet session"() {
    given:
    def view = codeOf('src/main/java/life/qbic/datamanager/views/login/SecondFactorView.java')

    expect: 'the handover is delegated, not re-implemented at the call site'
    view.contains('RecoveryCodeCountNotice.remember(')

    and: 'no servlet-session attribute write survives for this count'
    !view.contains('MfaEnrolmentPrompt.RECOVERY_CODES_LEFT_ATTRIBUTE')
  }

  def "the prompt consumes the notice rather than reading a raw attribute"() {
    given:
    def prompt = codeOf('src/main/java/life/qbic/datamanager/views/account/MfaEnrolmentPrompt.java')

    expect:
    prompt.contains('RecoveryCodeCountNotice.consume()')
    !prompt.contains('RECOVERY_CODES_LEFT_ATTRIBUTE')
  }
}
