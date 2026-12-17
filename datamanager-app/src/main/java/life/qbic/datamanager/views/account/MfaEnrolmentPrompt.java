package life.qbic.datamanager.views.account;

import static java.util.Objects.requireNonNull;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationListener;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.spring.annotation.SpringComponent;
import com.vaadin.flow.spring.annotation.UIScope;
import java.io.Serial;
import java.io.Serializable;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import life.qbic.identity.application.mfa.MfaPolicy;
import life.qbic.identity.application.mfa.SecondFactorService;
import life.qbic.identity.domain.model.mfa.MfaGrace;
import life.qbic.identity.domain.model.mfa.MfaPolicyMode;
import life.qbic.identity.domain.repository.MfaGraceRepository;
import life.qbic.projectmanagement.application.AuthenticationToUserIdTranslationService;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * <b>The in-app prompt that reaches accounts which never open the settings page (M7-2)</b>
 *
 * <p>Enrolment used to be reachable only by someone who already knew it existed: the settings hub
 * hides the two-factor entry under {@code OFF}, and under {@code OPTIONAL} nothing anywhere in the
 * application mentions the feature. A user who never visits that page therefore never learns that a
 * second factor is available — and under {@code REQUIRED} they would learn it only when the grace
 * window runs out, i.e. at the lockout.</p>
 *
 * <p>This banner closes that gap. It is mounted in the application shell
 * ({@code DataManagerLayout}), so it appears on every authenticated page, and it renders only when
 * all three of these hold (see {@link TwoFactorSettingsCopy#promptVisible}):</p>
 * <ol>
 *   <li>the deployment asks for a factor at all — under {@code OFF} the prompt would send the user to
 *       a page that reroutes away, because nothing is asked at sign-in;</li>
 *   <li>the account has no active factor — an enrolled account has nothing to do here;</li>
 *   <li>the user has not dismissed it in this session.</li>
 * </ol>
 *
 * <p><b>Dismissal is per session, not per account.</b> Persisting it would need a column and a
 * migration for a preference that is not worth one, and the honest reading of "not now" is "not in
 * this sitting". Under {@code REQUIRED} there is no dismissal at all: an offer may be declined, a
 * deadline may not be hidden.</p>
 *
 * <p><b>One query per navigation, and only when it can matter.</b> The factor count is read after the
 * mode check, so a deployment with two-factor switched off pays nothing. The alternative — caching the
 * answer in the session — would have to be invalidated by the settings page on every enrolment and
 * removal, and a stale cache here means a prompt that lies.</p>
 *
 * <p><b>Why it also listens to navigation.</b> Attach fires once per UI, and this banner lives in the
 * application shell, which is the same UI instance for every page. So "read the factor count on
 * attach" meant "read it once per browser session": a user who added a factor kept seeing the banner
 * asking them to add one until they reloaded the page, which replaced the UI. The tester reported
 * exactly that. Both facts the decision rests on — the posture and the account's active factors — can
 * change while the session is running, so the decision is now re-made on every completed navigation as
 * well. It is the same private method in both cases, so the two entry points cannot drift.</p>
 *
 * @since 1.0.0
 */
@SpringComponent
@UIScope
public class MfaEnrolmentPrompt extends Div
    implements Serializable, AfterNavigationListener {

  @Serial
  private static final long serialVersionUID = 1L;

  /**
   * Session key: the user said "not now" in this sitting.
   *
   * <p>The recovery-code count used to be a second public key here. It now lives inside
   * {@link RecoveryCodeCountNotice}, which owns both halves of that handover (MFA-41b) — a public key
   * invited one side to write it into a different session store than the other side read.</p>
   */
  static final String DISMISSED_ATTRIBUTE = MfaEnrolmentPrompt.class.getName() + ".dismissed";

  /** The route the two-factor settings area is rooted at; the enrolment page lives below it. */
  private static final String TWO_FACTOR_AREA = "settings/two-factor";

  // Deliberately gone: this used to hold its own date-only formatter, which is how the banner came to
  // say "on 28 November 2026" while the settings page could say something slightly different. The
  // format now lives in TwoFactorSettingsCopy with the other deadline copy.

  private final transient MfaPolicy mfaPolicy;
  private final transient SecondFactorService secondFactorService;
  private final transient MfaGraceRepository graceRepository;
  private final transient AuthenticationToUserIdTranslationService userIdTranslator;

  /**
   * The navigation subscription, held so it can be released on detach.
   *
   * <p>Transient: it belongs to the live UI, and a serialised component must not carry a handle into
   * one. Null means "not attached", which is also the state a deserialised instance starts in.</p>
   */
  private transient Registration navigationRegistration;

  private final Span title = new Span();
  private final Span body = new Span();
  private final Button enrol = new Button("Set up authenticator app");
  private final Button dismiss = new Button("Not now");

  public MfaEnrolmentPrompt(MfaPolicy mfaPolicy, SecondFactorService secondFactorService,
      MfaGraceRepository graceRepository,
      AuthenticationToUserIdTranslationService userIdTranslator) {
    this.mfaPolicy = requireNonNull(mfaPolicy, "mfaPolicy must not be null");
    this.secondFactorService = requireNonNull(secondFactorService,
        "secondFactorService must not be null");
    this.graceRepository = requireNonNull(graceRepository, "graceRepository must not be null");
    this.userIdTranslator = requireNonNull(userIdTranslator, "userIdTranslator must not be null");

    addClassName("mfa-prompt");
    setVisible(false);

    Icon shield = VaadinIcon.SHIELD.create();
    shield.addClassName("mfa-prompt__icon");
    title.addClassName("mfa-prompt__title");
    body.addClassName("mfa-prompt__body");
    Div text = new Div(title, body);
    text.addClassName("mfa-prompt__text");

    enrol.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);
    dismiss.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
    Div actions = new Div(enrol, dismiss);
    actions.addClassName("mfa-prompt__actions");

    add(shield, text, actions);

    enrol.addClickListener(event -> UI.getCurrent().navigate(TwoFactorAuthenticationMain.class));
    dismiss.addClickListener(event -> {
      VaadinSession.getCurrent().setAttribute(DISMISSED_ATTRIBUTE, Boolean.TRUE);
      setVisible(false);
    });
  }

  @Override
  protected void onAttach(AttachEvent attachEvent) {
    super.onAttach(attachEvent);
    // Held as a Registration so the exact subscription is the one released later. Registered on the
    // UI because that is where navigation is announced; released on detach because a listener still
    // running against a destroyed UI is a write to a component nobody can see.
    navigationRegistration = attachEvent.getUI().addAfterNavigationListener(this);
    refresh();
  }

  @Override
  protected void onDetach(DetachEvent detachEvent) {
    if (navigationRegistration != null) {
      navigationRegistration.remove();
      navigationRegistration = null;
    }
    super.onDetach(detachEvent);
  }

  /**
   * Re-decides the prompt after every completed navigation.
   *
   * <p>The shell persists across routes, so this — not attach — is the event that observes a change
   * made on another page, such as the user enrolling a factor in the settings area. Without it the
   * banner keeps asserting a fact that stopped being true.</p>
   *
   * <p><b>The recovery-code notice is claimed only here.</b> It is a one-shot event notice
   * ({@link RecoveryCodeCountNotice#consume()} clears it), and attach runs <em>before</em> this method
   * in the same navigation. Claiming it on attach therefore consumed it on the first refresh, and the
   * refresh below found nothing, fell through to the enrolment-prompt decision and hid the banner
   * again — before the state was ever sent to the browser (MFA-41b). Claiming it after navigation
   * gives the notice one refresh in which to render.</p>
   */
  @Override
  public void afterNavigation(AfterNavigationEvent event) {
    if (showRecoveryCodesLeft()) {
      return;
    }
    refresh();
  }

  /**
   * Decides whether this account sees the prompt, and with which words.
   *
   * <p>Called on attach and after every navigation — the two moments at which the answer can have
   * changed. It returns early for the two cheap cases (mode {@code OFF}, already dismissed) before
   * touching the database.</p>
   */
  private void refresh() {
    // The normal enrolment prompt is not the empty-set warning; clear the event treatment before
    // deciding this state.
    removeClassName("mfa-prompt--warning");
    MfaPolicyMode mode = mfaPolicy.mode();
    VaadinSession session = VaadinSession.getCurrent();
    if (session == null) {
      // No session means no UI to report to. Reachable now that this runs on every completed
      // navigation rather than once per attach: rendering the prompt is never worth an exception in
      // the shell that wraps every page.
      setVisible(false);
      return;
    }
    boolean dismissed = Boolean.TRUE.equals(session.getAttribute(DISMISSED_ATTRIBUTE));

    if (mode == MfaPolicyMode.OFF || dismissed || onTwoFactorPage()) {
      setVisible(false);
      return;
    }

    String userId = userIdTranslator
        .translateToUserId(SecurityContextHolder.getContext().getAuthentication())
        .orElse(null);
    if (userId == null) {
      // Anonymous or an unexpected principal: the shell is also used by the login pages.
      setVisible(false);
      return;
    }

    boolean hasFactor = !secondFactorService.activeFactors(userId).isEmpty();
    if (!TwoFactorSettingsCopy.promptVisible(mode, hasFactor, dismissed)) {
      setVisible(false);
      return;
    }

    title.setText(TwoFactorSettingsCopy.promptTitle(mode));
    body.setText(TwoFactorSettingsCopy.promptBody(mode, deadlineFor(userId, mode)));
    dismiss.setVisible(TwoFactorSettingsCopy.promptDismissible(mode));
    setVisible(true);
  }

  /**
   * Reports the recovery-code count left by the challenge, once, and returns whether it did.
   *
   * <p>Two shapes: the last code was just spent (the state that turns a lost phone into a helpdesk
   * ticket), or some remain and the count is the user's only way to judge how much time they have.
   * The notice is consumed either way — a report about an event must not become a permanent banner.</p>
   *
   * <p>The count arrives through {@link RecoveryCodeCountNotice}, which owns the session store. This
   * method used to read a raw attribute from the Vaadin session while the challenge wrote the same
   * attribute into the servlet session: two unrelated maps, so the banner never appeared (MFA-41b).
   * Neither side carries a session-key constant any more, because there is no second call site to
   * disagree with.</p>
   *
   * <p>Called from {@link #afterNavigation(AfterNavigationEvent)} only. It must not also run from
   * attach: attach and after-navigation both happen in the same navigation, attach first, so the
   * first call would consume the notice and the second would hide the banner again before rendering.</p>
   *
   * @return {@code true} if a notice was rendered
   */
  private boolean showRecoveryCodesLeft() {
    var recorded = RecoveryCodeCountNotice.consume();
    if (recorded.isEmpty()) {
      return false;
    }
    int left = recorded.getAsInt();

    if (onTwoFactorPage()) {
      // The settings page states the count itself, one line above the action that fixes it.
      setVisible(false);
      return true;
    }

    boolean noneLeft = left <= 0;
    // The empty set is a warning, not an offer: colour the whole banner, not only its sentence.
    removeClassName("mfa-prompt--warning");
    if (noneLeft) {
      addClassName("mfa-prompt--warning");
    }
    // Every sentence this page can show is decided in TwoFactorSettingsCopy, so the event notice is
    // too — including the one that must never mention e-mail.
    title.setText(TwoFactorSettingsCopy.recoveryCodesLeftTitle(left));
    body.setText(TwoFactorSettingsCopy.recoveryCodesLeftBody(left));
    // Not dismissible: this is the account's own safety net running out, not an offer.
    dismiss.setVisible(false);
    enrol.setVisible(true);
    enrol.setText(noneLeft ? "Regenerate recovery codes" : "Manage two-factor authentication");
    setVisible(true);
    return true;
  }

  /**
   * The grace deadline, when there is one to name.
   *
   * <p>Only {@code REQUIRED} has a deadline, and only for an account without a factor. An absent row
   * means "a window will be granted at the next login" ({@code MfaGate}), not "no deadline", so the
   * prompt then states the requirement without a date rather than inventing one.</p>
   */
  private String deadlineFor(String userId, MfaPolicyMode mode) {
    if (mode != MfaPolicyMode.REQUIRED) {
      return null;
    }
    return graceRepository.findByUserId(userId)
        .map(MfaGrace::graceUntil)
        .map(TwoFactorSettingsCopy::formattedDeadline)
        .orElse(null);
  }

  /**
   * The prompt is redundant on the page that exists to fix it, and on that page it would push the
   * actual content down for no reason.
   */
  private boolean onTwoFactorPage() {
    UI ui = UI.getCurrent();
    if (ui == null) {
      return false;
    }
    // Ask the router what is on screen rather than formatting the route to a URL and comparing
    // strings: the target chain is the same fact the router used to render the page. The location
    // check is the fallback for the moment during navigation when the chain is not populated yet —
    // the route value is read from the annotation, so it cannot drift from the page it names.
    if (ui.getInternals().getActiveRouterTargetsChain().stream()
        .anyMatch(target -> TwoFactorAuthenticationMain.class.isInstance(target)
            || TwoFactorEnrolmentMain.class.isInstance(target))) {
      return true;
    }
    var location = ui.getInternals().getActiveViewLocation();
    return location != null && isSetupRoute(location.getPath());
  }

  /**
   * Whether a route is part of the two-factor setup area.
   *
   * <p>Both the settings page and the enrolment page count. The enrolment page is the one the shell
   * actually renders while a factor is being added, so leaving it out meant the banner could sit above
   * the form asking the user to do the thing the form was doing — which only became reachable once the
   * banner started re-deciding on navigation instead of staying frozen from attach.</p>
   *
   * <p>Prefix matching rather than an equality check on one route, because the area owns more than one
   * page and a new one may be added without anyone remembering this method. It is not a security
   * boundary: it decides whether to draw an offer.</p>
   *
   * @param route the active route path, without a leading slash; may be empty
   * @return {@code true} if the prompt does not belong on this page
   */
  static boolean isSetupRoute(String route) {
    if (route == null || route.isEmpty()) {
      return false;
    }
    String trimmed = route.startsWith("/") ? route.substring(1) : route;
    return trimmed.equals(TWO_FACTOR_AREA) || trimmed.startsWith(TWO_FACTOR_AREA + "/");
  }
}
