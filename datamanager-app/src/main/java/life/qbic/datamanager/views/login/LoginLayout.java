package life.qbic.datamanager.views.login;

import static java.util.Objects.requireNonNull;
import static life.qbic.logging.service.LoggerFactory.logger;

import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.Text;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.login.AbstractLogin.ForgotPasswordEvent;
import com.vaadin.flow.component.login.AbstractLogin.LoginEvent;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.OptionalParameter;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.spring.annotation.UIScope;
import java.util.List;
import java.util.Map;
import life.qbic.datamanager.views.AppRoutes;
import life.qbic.datamanager.views.AppRoutes.ProjectRoutes;
import life.qbic.datamanager.views.general.oidc.OidcLogo;
import life.qbic.datamanager.views.general.oidc.OidcType;
import life.qbic.datamanager.views.landing.LandingPageLayout;
import life.qbic.datamanager.views.notifications.ErrorMessage;
import life.qbic.datamanager.views.projects.overview.ProjectOverviewMain;
import life.qbic.datamanager.views.register.UserRegistrationMain;
import life.qbic.logging.api.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * <b>Defines the layout and look of the login view. </b>
 *
 * @since 1.0.0
 */
@PageTitle("Log in")
@Route(value = AppRoutes.LOGIN, layout = LandingPageLayout.class)
@CssImport("./styles/views/login/login-view.css")
@AnonymousAllowed
@UIScope
public class LoginLayout extends VerticalLayout implements HasUrlParameter<String>,
    BeforeEnterObserver {

  private static final Logger log = logger(LoginLayout.class);
  public VerticalLayout notificationLayout;
  private VerticalLayout contentLayout;
  private ConfigurableLoginForm loginForm;

  public LoginLayout(@Value("${server.servlet.context-path}") String contextPath) {
    initLayout(contextPath);
    styleLayout();
    initFields();
    addListener();
  }

  private void initLayout(final String contextPath) {
    contentLayout = new VerticalLayout();
    createNotificationLayout();
    createLoginForm();
    Div registrationSection = initRegistrationSection(contextPath);
    registrationSection.addClassName("registration-section");
    H2 title = new H2("Log in");
    contentLayout.add(title, notificationLayout, loginForm, registrationSection);
    add(contentLayout);
  }

  private void styleLayout() {
    styleNotificationLayout();
    styleFormLayout();
    setAlignItems(FlexComponent.Alignment.CENTER);
    setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);
  }

  private void styleFormLayout() {
    contentLayout.setPadding(false);
    contentLayout.setSpacing(false);
    /*
     * No width utilities here.
     *
     * This used to add "min-width-300px" and "max-width-15vw", which are defined in
     * frontend/styles/views/login/login-view.css as a flat 300px and max-width: 15vw. Those two
     * fought each other: on a w-full element 15vw is below the 300px minimum until the viewport is
     * about 2000px wide, so the rendered width was 300px up to 2000px and then grew with the
     * window -- at 2560px the card was 384px. A card's width must not be a function of the window.
     *
     * A single max-width replaces both, so the card has one width it stops growing at, and it
     * matches the width of the .card-layout cards (registration, password reset). The remaining
     * classes are cosmetic only.
     */
    contentLayout.addClassNames(
        /*
         * Only classes that do NOT collide with .login-card-width.
         *
         * This card accumulated Lumo utility classes, and each one that sets a property
         * .login-card-width also sets is a specificity tie (both are 0,1,0) that Lumo wins by import
         * order. Three were removed after being caught by measurement, not by reading:
         *
         *   w-full        -> width:100%, the card filled the page (1236px)
         *   shadow-l      -> the two-blur shadow this pass set out to delete
         *   rounded-m     -> radius stayed 3.5px instead of 10px
         *   border-contrast-10 -> border stayed the translucent Lumo token
         *
         * The surface (fill, border, radius, shadow, width, padding) is now defined in exactly one
         * place: .login-card-width in frontend/styles/views/login/login-view.css.
         */
        "box-border",
        "flex",
        "flex-col",
        /*
         * "w-full" is deliberately gone. It is Lumo's .w-full {width:100%}, the same specificity as
         * .login-card-width and imported later, so it won and the card filled the page (measured:
         * 1236px wide). The width now comes from one class only.
         */
        "login-card-width",
        "text-s",
        /*
         * "shadow-l" is gone: it is Lumo's .shadow-l {box-shadow: var(--lumo-box-shadow-l)}, the same
         * specificity (0,1,0) as .login-card-width and imported later, so it won and the card kept
         * the exact two-blur shadow this change set out to remove. Measured: computed box-shadow was
         * still "0 3px 18px -2px rgba(28,55,90,.16), 0 12px 48px -6px rgba(28,50,79,.38)".
         *
         * The same tie already bit this card once, with "w-full". Do not add Lumo utility classes here
         * that set a property .login-card-width also sets in login-view.css.
         */
        /*
         * p-l, not "pb-l", "pr-l", "pl-l".
         *
         * Those three left the top edge unpadded, so the "Log in" heading rendered 1px from the
         * card's top border -- measured: firstChildOffsetFromCardTop was 1. The other cards had the
         * same fault from a different cause (border-box, padding-bottom + padding-inline only).
         */
        "p-l");
  }

  private void createNotificationLayout() {
    notificationLayout = new VerticalLayout();
  }

  private void createLoginForm() {
    this.loginForm = new ConfigurableLoginForm();
    loginForm.setAction("login");
    loginForm.setUsernameText("Email");
  }

  private Div initRegistrationSection(String contextPath) {
    RouterLink routerLink = new RouterLink("Register", UserRegistrationMain.class);
    Span registrationLink = new Span(new Text("Don't have an account? "), routerLink);
    registrationLink.addClassName("registration-link");
    Span spacer = new Span("OR");
    spacer.addClassName("spacer");
    OidcLogo oidcLogo = new OidcLogo(OidcType.ORCID);
    oidcLogo.addClassName("icon-size-m");
    LoginCard orcidCard = new LoginCard(oidcLogo, "Login with ORCID",
        contextPath + "/oauth2/authorization/orcid");
    return new Div(registrationLink, spacer, orcidCard);
  }

  private void styleNotificationLayout() {
    notificationLayout.setPadding(false);
  }

  public void addLoginListener(ComponentEventListener<LoginEvent> loginListener) {
    loginForm.addLoginListener(loginListener);
  }

  public void addForgotPasswordListener(ComponentEventListener<ForgotPasswordEvent> listener) {
    loginForm.addForgotPasswordListener(listener);
  }

  @Override
  public void setParameter(BeforeEvent event, @OptionalParameter String parameter) {
    handle(event);
  }

  /**
   * Prevents authenticated users from seeing the login page again. Without this, a logged-in user
   * navigating to {@code /login} would be presented with the login form and could submit the login
   * action a second time, which can cause unwanted side effects (see issue #1304).
   * <p>
   * Anonymous sessions are backed by an {@link AnonymousAuthenticationToken} and must not count as
   * authenticated, otherwise unauthenticated users would never see the login form.
   */
  @Override
  public void beforeEnter(BeforeEnterEvent event) {
    if (isAuthenticated()) {
      log.debug(
          "Authenticated user accessed the login page; redirecting to the project overview.");
      event.rerouteTo(ProjectOverviewMain.class);
      // rerouteTo renders the target but keeps the /login URL in the address bar (a rerouted
      // navigation is PROGRAMMATIC and does not push history state), so update the URL explicitly
      // to reflect that the user is now on the project overview.
      event.getUI().getPage().getHistory()
          .replaceState(null, new Location(ProjectRoutes.PROJECTS));
    }
  }

  private static boolean isAuthenticated() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.isAuthenticated()
        && !(authentication instanceof AnonymousAuthenticationToken);
  }

  private void initFields() {
    clearNotifications();
  }

  private void showInvalidCredentialsError() {
    showError("Incorrect username or password", "Please try again.");
  }

  private void showOauth2LoginError() {
    showError("Login with ORCID failed",
        "Something went wrong during authentication. Please try again or use your email and password to log in.");
  }

  public void clearNotifications() {
    notificationLayout.removeAll();
  }

  public void showError(String title, String description) {
    clearNotifications();
    ErrorMessage errorMessage = new ErrorMessage(title, description);
    notificationLayout.add(errorMessage);
  }

  private void addListener() {
    addLoginListener(it ->
        onLoginSucceeded());
    addForgotPasswordListener(
        it -> it.getSource().getUI().ifPresent(ui -> ui.navigate(AppRoutes.RESET_PASSWORD)));
  }

  private void onLoginSucceeded() {
    clearNotifications();
    getUI().ifPresentOrElse(
        ui -> ui.navigate(ProjectRoutes.PROJECTS),
        () -> log.error("No UI found!"));
  }

  public void handle(BeforeEvent beforeEvent) {
    Map<String, List<String>> queryParams = beforeEvent.getLocation().getQueryParameters()
        .getParameters();
    if (queryParams.containsKey("errorOauth2")) {
      log.error("OAuth2 login failed — user redirected with error. Check server logs for details.");
      showOauth2LoginError();
    } else if (queryParams.containsKey("error")) {
      showInvalidCredentialsError();
    }
    // Email confirmation deliberately does NOT happen here any more.
    //
    // It used to: /login?confirm-email={userId} called identityService.confirmUserEmail(userId)
    // inside beforeEnter, i.e. the state change fired on page retrieval. A mail scanner, link
    // prefetcher or corporate proxy that GETs a URL would confirm the account before the user ever
    // saw the page — and the credential was the user's persistent identifier, which is also visible
    // in ACL records.
    //
    // Confirmation now lives at /registration/confirm and requires a single-use token plus an
    // explicit click (AUTH-R-05). Old links are not redirected: decision B1 ships no compatibility
    // window, so they simply cannot be used, and the user requests a new one.
    //
    // There is deliberately no ?userRegistered notice either. It rendered "Registration mail sent"
    // from a query parameter that NOTHING produced: registration navigates to
    // /register/pending-email-confirmation, which says the same thing on its own page. A dead state
    // is worse than a missing one — it looks like a feature, gets maintained, and teaches the next
    // reader that /login?userRegistered=… is a supported entry point.
  }

  // There is no onEmailConfirmationSuccess/Failure here any more. Both were public methods with no
  // caller: confirmation no longer happens on /login at all (AUTH-R-05), and with it went the only
  // thing that produced the "Email address confirmed" notice. Keeping them would leave a second dead
  // state beside the ?userRegistered one removed above.

  private static class LoginCard extends Span {

    public LoginCard(Image logo, String description, String url) {
      Span text = new Span();
      text.setText(description);
      text.addClassName("text");
      add(logo, text);
      addClassName("login-card");
      addClickListener(event -> UI.getCurrent().getPage().open(url, "_self"));
    }
  }
}
