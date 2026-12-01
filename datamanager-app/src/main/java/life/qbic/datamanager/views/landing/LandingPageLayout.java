package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import java.io.Serial;
import java.util.Objects;
import life.qbic.datamanager.announcements.AnnouncementService;
import life.qbic.datamanager.views.DataManagerLayout;
import life.qbic.datamanager.views.LandingPageTitleAndLogo;
import life.qbic.datamanager.views.general.footer.FooterComponent;
import org.springframework.beans.factory.annotation.Autowired;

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
  private Button login;
  private Button register;

  public LandingPageLayout(@Autowired LandingPageHandlerInterface handlerInterface,
      @Autowired FooterComponent footerComponent,
      @Autowired AnnouncementService announcementService) {

    super(Objects.requireNonNull(footerComponent), announcementService);
    Objects.requireNonNull(handlerInterface);
    addClassName("landing-page-layout");
    //CSS class hosting the background image for all our landing pages
    landingPageContent.addClassName("landing-page-content");
    createNavBarContent();
    registerToHandler(handlerInterface);
  }

  Button login() {
    return login;
  }

  Button register() {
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
    RouterLink news = new RouterLink("What's new", NewsPage.class);
    news.addClassName("navbar-news-link");
    register = new Button("Register");
    login = new Button("Login");

    HorizontalLayout loggedOutButtonLayout = new HorizontalLayout(news, register, login);
    loggedOutButtonLayout.addClassName("button-layout-spacing");

    login.addClassName("primary");

    return loggedOutButtonLayout;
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
    /**
     * The brand block is suppressed for the product landing page.
     *
     * Every news page owns its heading — the landing page has a hero with the institutional lockup
     * in it, the list and the entry pages start with "What's new" or the entry's own title. The
     * block above them repeats that and cost roughly 330px of the first screen; with it in place the
     * latest announcement began about 1500px down, which is the one thing a returning visitor
     * checking "what shipped" must not have to scroll past.
     *
     * The login, registration and password-reset pages keep it: there the block is the only heading
     * they have, and the form beneath it is the whole page.
     */
    if (!suppressesBrandBlock(content)) {
      landingPageContent.getElement().appendChild(landingPageTitleAndLogo.getElement());
    }
    landingPageContent.getElement().appendChild(content.getElement());
    super.showRouterLayoutContent(landingPageContent);
  }

  private static boolean suppressesBrandBlock(HasElement content) {
    // One base class rather than a list of page types: a new anonymous news page inherits the
    // decision, and forgetting to add it to a list is the failure mode a list invites.
    return content instanceof AbstractNewsView;
  }
}
