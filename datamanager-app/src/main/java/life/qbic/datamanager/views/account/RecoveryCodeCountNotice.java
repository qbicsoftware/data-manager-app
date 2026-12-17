package life.qbic.datamanager.views.account;

import static java.util.Objects.requireNonNull;

import com.vaadin.flow.server.VaadinSession;
import java.util.OptionalInt;

/**
 * <b>Carries "how many recovery codes are left" from the login challenge to the application shell
 * (MFA-41b)</b>
 *
 * <h3>Why a dedicated type exists for one integer</h3>
 * <p>Because the previous arrangement used one integer and <b>two different session stores</b>, and the
 * notice therefore never appeared. {@code SecondFactorView} wrote the count into the servlet
 * {@code HttpSession}; {@link MfaEnrolmentPrompt} read it from the Vaadin session. Those are unrelated
 * maps — {@code VaadinSession} keeps its own {@code Attributes} instance and never consults the servlet
 * session — so the write was invisible to the read, and the QA run recorded "the last recovery code is
 * consumed and the user is not told" for the second time (MFA-41b).</p>
 *
 * <p>The QA report guessed this cause from the symptom, and was right. Fixing it by "being careful" is
 * not enough: any future caller can reintroduce the mismatch by reaching for whichever session object
 * is at hand. So the store is chosen in exactly one place — here — and {@link #remember(int)} takes
 * <em>no session argument at all</em>. There is no servlet session available to pass, which makes the
 * original defect unexpressible rather than merely fixed.</p>
 *
 * <h3>Why the Vaadin session and not the servlet session</h3>
 * <p>The reader is a Vaadin component mounted in the application shell, and the writer runs inside a
 * Vaadin UI event (the challenge page). Both already have a current {@code VaadinSession}, which is
 * also the store that dies with the browser session — the correct lifetime for a one-shot notice. Using
 * the servlet session would additionally have to cope with attributes surviving Vaadin's session
 * handling in ways that are not obvious from either call site.</p>
 *
 * <h3>Shown once</h3>
 * <p>{@link #consume()} removes the value as it reads it. A notice about an event must not decay into a
 * permanent banner, and the enrolment prompt is attached on every navigation.</p>
 *
 * @since 1.0.0
 */
public final class RecoveryCodeCountNotice {

  /**
   * Session key. Kept as a distinct constant, rather than inlined, so a stale key is a compile error
   * and not a silently empty banner.
   */
  static final String ATTRIBUTE = RecoveryCodeCountNotice.class.getName() + ".recovery-codes-left";

  private RecoveryCodeCountNotice() {
  }

  /**
   * Records how many codes remain, for the next page the user lands on.
   *
   * <p>Deliberately takes no session: see the class documentation. A caller cannot aim this at the
   * wrong store, which is the whole point.</p>
   *
   * @param remaining how many unused recovery codes the account has; {@code 0} means the set is empty
   */
  public static void remember(int remaining) {
    VaadinSession session = VaadinSession.getCurrent();
    if (session == null) {
      // No UI in scope. Nothing is lost that matters: the notice is a courtesy on the next page, and
      // inventing a store to write to is exactly the mistake this class exists to prevent.
      return;
    }
    session.setAttribute(ATTRIBUTE, remaining);
  }

  /**
   * Reads the recorded count once, clearing it.
   *
   * @return the count if the challenge left one, empty otherwise
   */
  public static OptionalInt consume() {
    VaadinSession session = VaadinSession.getCurrent();
    if (session == null) {
      return OptionalInt.empty();
    }
    Object value = session.getAttribute(ATTRIBUTE);
    if (!(value instanceof Integer remaining)) {
      return OptionalInt.empty();
    }
    session.setAttribute(ATTRIBUTE, null);
    return OptionalInt.of(requireNonNull(remaining, "remaining must not be null"));
  }
}
