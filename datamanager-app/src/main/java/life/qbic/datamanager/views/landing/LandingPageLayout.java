package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import java.io.Serial;
import java.util.Objects;
import life.qbic.datamanager.announcements.AnnouncementService;
import life.qbic.datamanager.views.DataManagerLayout;
import life.qbic.datamanager.views.LandingPageTitleAndLogo;
import life.qbic.datamanager.views.login.LoginLayout;
import life.qbic.datamanager.views.register.UserRegistrationMain;
import life.qbic.datamanager.views.general.footer.FooterComponent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * <b> The landing page that allows logging in for the user. </b>
 *
 * @since 1.0.0
 */
@PageTitle("Data Manager")
@AnonymousAllowed
public class LandingPageLayout extends DataManagerLayout implements RouterLayout {

  @Serial
  private static final long serialVersionUID = 8899881833038660866L;
  private final Div landingPageContent = new Div();
  private final LandingPageTitleAndLogo landingPageTitleAndLogo = new LandingPageTitleAndLogo();
  /**
   * Whether this deployment shows news. The masthead's link is built from the same flag the landing
   * page and the footer read, so switching news off does not leave a link to an empty page behind.
   */
  private final boolean newsEnabled;
  private RouterLink login;
  private RouterLink register;

  public LandingPageLayout(@Autowired LandingPageHandlerInterface handlerInterface,
      @Autowired FooterComponent footerComponent,
      @Autowired AnnouncementService announcementService,
      @Value("${news.enabled:true}") boolean newsEnabled) {

    super(Objects.requireNonNull(footerComponent), announcementService);
    this.newsEnabled = newsEnabled;
    Objects.requireNonNull(handlerInterface);
    addClassName("landing-page-layout");
    //CSS class hosting the background image for all our landing pages
    landingPageContent.addClassName("landing-page-content");
    createNavBarContent();
    registerToHandler(handlerInterface);
  }
  RouterLink login() {
    return login;
  }

  RouterLink register() {
    return register;
  }

  private void registerToHandler(LandingPageHandlerInterface handler) {
    handler.handle(this);
  }

  private void createNavBarContent() {
    // The masthead links home, and home is the landing page: a visitor who is not
    // signed in gets the product page there, a signed-in user is forwarded to the
    // project list.
    RouterLink dataManagerTitle = new RouterLink("Data Manager", LandingPage.class);
    dataManagerTitle.setClassName("navbar-title");
    addToNavbar(dataManagerTitle, createHeaderButtonLayout());
  }

  /**
   * The signed-out masthead's right-hand cluster, in reading order: what's new, then signing in.
   * <p>
   * The news link sits at the START of this row rather than at the end of the bar. It used to be
   * added after the brand, at x=929 with the auth buttons, which put a navigation link in the
   * middle of the page's right side with nothing to its left -- it read as orphaned, because the
   * only thing near it was the sign-in cluster it does not belong to. Leading the button row gives
   * it a neighbour it belongs with (the controls, not the brand) and a single right-aligned cluster
   * instead of two things floating at the right edge.
   * <p>
   * Order in this constructor is the visual order, because it is an {@link HorizontalLayout}.
   */
  private HorizontalLayout createHeaderButtonLayout() {
    // A visitor can arrive here cold, so the masthead offers the one place they may want to read
    // before deciding to log in. It is a link, not a button: it navigates, it does not act.
    //
    // Its own class, NOT "navbar-title". That class styles the brand mark, so reusing it made this
    // link render at brand weight and brand colour -- a stray second title rather than a nav link.
    // See .navbar-news-link in navbar.css.
    //
    // Built only when this deployment has news. The layout serves eleven routes, so a link left
    // here on a deployment with news switched off is a link to an empty page on all of them.
    RouterLink news = null;
    if (newsEnabled) {
      news = new RouterLink("What's new", NewsPage.class);
      news.addClassName("navbar-news-link");
    }

    /*
     * "Contact" takes the reader to the closing band on the landing page, from wherever they are.
     *
     * That band sits below the feature list and the news band, so it is off-screen on any normal
     * viewport. A reader who wants to ask a question had no way to learn the contact block is one
     * band further down.
     *
     * WHY THIS IS A QUERY PARAMETER AND NOT href="#contact". The old anchor was href="#contact",
     * which a browser resolves against the page the reader is on, and this layout serves eleven
     * routes. On the landing page it worked. From /news or a news entry the click set a fragment on
     * a page with no #contact element, so the control silently did nothing -- which is the bug this
     * fixes.
     *
     * A fragment cannot fix it either. Fragments are never sent to the server, so the landing page
     * cannot know it should scroll, and a click that navigates client-side leaves the browser no
     * element to jump to: Vaadin builds the DOM after the initial load. A query parameter does reach
     * the server, so the landing page can act on it. See LandingPage#beforeEnter and
     * LandingPage#afterNavigation.
     *
     * It stays a plain Anchor with a real href, so middle-click, open-in-new-tab and a reader's
     * link-hover preview all do something sensible without any JavaScript.
     */
    Anchor contact = new Anchor(contactHref(), "Contact");
    contact.addClassName("navbar-news-link");

    /*
     * RouterLink wearing the application's button styling, not Button.
     *
     * These were Buttons whose only job was to call UI.navigate(...) from a click listener, which
     * made "Log in" behave unlike every other way into the application: no href, so no
     * middle-click, no open-in-new-tab, and nothing for a crawler or a reader's link-hover preview
     * to show. The target was also a path string (AppRoutes.LOGIN), which ignores a deployed
     * context path.
     *
     * As a RouterLink the URL comes from the route registry, so the context path is the
     * framework's problem, and the element is a real anchor. vaadin-button styling is applied
     * directly to the anchor so it renders identically to the app's Buttons -- that sameness is
     * the point: the same control must not change shape between the landing page and the app.
     */
    register = new RouterLink("Register", UserRegistrationMain.class);
    login = new RouterLink("Log in", LoginLayout.class);
    // The class name is deliberate: Vaadin's theme selectors are element selectors
    // (vaadin-button.primary), so a class alone matches nothing on an <a>. button.css carries an
    // explicit a.vaadin-button-as-link block so the two render identically.
    for (RouterLink link : java.util.List.of(register, login)) {
      link.addClassName("vaadin-button-as-link");
    }
    login.addClassName("primary");

    HorizontalLayout loggedOutButtonLayout = new HorizontalLayout();
    if (news != null) {
      loggedOutButtonLayout.add(news);
    }
    loggedOutButtonLayout.add(contact, register, login);
    loggedOutButtonLayout.addClassName("button-layout-spacing");

    return loggedOutButtonLayout;
  }

  /**
   * The address the masthead's "Contact" link points at: the landing page, asking it to scroll to
   * the contact band. See the comment at the link itself for why this is not a fragment.
   * <p>
   * Absolute from the context path, not relative. Vaadin emits {@code <base href=".">}, which the
   * browser resolves against the current document, so a relative href means different things on
   * {@code /news} and {@code /news/pinned-projects}; measured while fixing this, {@code ./
   * ?contact=1} from a news entry resolved to {@code /news/?contact=1}. The context path is what
   * the application actually lives under, so it is read from the current request.
   * <p>
   * Package-private rather than private so the spec can pin it: this is the one thing that must not
   * quietly become a fragment again, and a spec that re-derived the formula would pin the test
   * rather than the behaviour.
   */
  static String contactHref() {
    return contactHref(contextPath(), RouteConfiguration.forSessionScope().getUrl(LandingPage.class));
  }

  /**
   * The same address from its two inputs, so the joining can be asserted without a live session.
   * <p>
   * {@code getUrl} returns an empty string when the landing page is the context root, which is the
   * common case, so the slash is written explicitly: the result must be {@code /?contact=1} and
   * {@code /prefix/?contact=1}, never a bare {@code ?contact=1}, which would address the page the
   * reader is already on -- the defect in its original form.
   */
  static String contactHref(String contextPath, String landingRoute) {
    String prefix = contextPath.endsWith("/") ? contextPath.substring(0, contextPath.length() - 1)
        : contextPath;
    String route = landingRoute.isEmpty() ? "" : "/" + landingRoute;
    return prefix + route + "/?" + LandingPage.CONTACT_PARAMETER + "=1";
  }

  /**
   * The context path the application is served under, or empty when there is no current request.
   */
  private static String contextPath() {
    var request = VaadinService.getCurrentRequest();
    return request == null ? "" : request.getContextPath();
  }

  /**
   * {@inheritDoc}
   *
   * @param content
   * @throws IllegalArgumentException if content is not a {@link Component}
   */
  @Override
  public void showRouterLayoutContent(HasElement content) {
    landingPageContent.removeAll();

    /*
     * The brand block is suppressed for the product landing page and the news pages.
     *
     * Every news page owns its heading -- the landing page has a hero with the institutional lockup
     * in it, the list and the entry pages start with "What's new" or the entry's own title. The
     * block above them repeats that and cost roughly 330px of the first screen; with it in place the
     * latest announcement began about 1500px down, which is the one thing a returning visitor
     * checking "what shipped" must not have to scroll past.
     */
    if (!suppressesBrandBlock(content)) {
      landingPageContent.getElement().appendChild(landingPageTitleAndLogo.getElement());
    }

    /*
     * The auth forms keep the block but get it compact.
     *
     * They do need the institutional mark: it says whose service this is before asking for an email
     * address, and a form asking for credentials from an unmarked page is worse than one that takes
     * a moment longer to reach. What they do not need is a 210px brand block above the form on a
     * phone, which is what it measured.
     *
     * The class goes on the content wrapper rather than on the block, because more than the block
     * has to change: the page background and the vertical rhythm do too, and those are properties of
     * the page. See .auth-form-layout in landing.css.
     *
     * Removed first, because the layout and its content wrapper are @UIScope: navigating from an
     * auth form to the landing page would otherwise leave the class behind.
     */
    landingPageContent.getClassNames().remove("auth-form-layout");
    if (isAuthForm(content)) {
      landingPageContent.addClassName("auth-form-layout");
    }

    landingPageContent.getElement().appendChild(content.getElement());
    super.showRouterLayoutContent(landingPageContent);
  }

  private static boolean suppressesBrandBlock(HasElement content) {
    // One base class rather than a list of page types: a new anonymous news page inherits the
    // decision, and forgetting to add it to a list is the failure mode a list invites.
    return content instanceof AbstractNewsView;
  }

  /**
   * Whether this page is an authentication form, and should therefore get the compact masthead.
   * <p>
   * "Not the landing page, not a news page" is the definition, rather than an enumerated list. Every
   * view routed through this layout is either the landing page, a news page, or an auth form --
   * measured across all ten {@code @Route(layout = LandingPageLayout.class)} declarations. A list of
   * five auth view classes would silently keep the next one (a new confirmation screen, say) on the
   * old tall brand block, which is exactly the kind of omission a list invites.
   * <p>
   * The distinction matters because the two page kinds want opposite things. A landing page is for
   * reading and wants a hero. An auth form is for doing one thing, and everything above the form is
   * in the way of it.
   */
  private static boolean isAuthForm(HasElement content) {
    return !suppressesBrandBlock(content) && !(content instanceof LandingPage);
  }

}
