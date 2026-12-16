package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.ListItem;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.html.UnorderedList;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;
import com.vaadin.flow.spring.annotation.UIScope;
import java.util.List;
import life.qbic.datamanager.news.NewsFeed;
import life.qbic.datamanager.news.NewsPost;
import life.qbic.datamanager.news.NewsService;
import life.qbic.datamanager.views.AppRoutes;
import life.qbic.datamanager.views.AppRoutes.ProjectRoutes;
import life.qbic.datamanager.views.login.LoginLayout;
import life.qbic.datamanager.views.register.UserRegistrationMain;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * <b>The product landing page: what the Data Manager is, and what shipped recently.</b>
 * <p>
 * Spike implementation. It answers the feedback "we don't know when you ship new cool features" on
 * the page every visitor already sees. Three rules shape it:
 * <ul>
 *   <li>The news is data. It comes from {@link NewsService}, which reads a feed published outside
 *   this release cycle, so announcing a feature is not a deployment.</li>
 *   <li>The three newest entries are shown, not all of them: one lead entry and two cards. A
 *   landing page that lists everything is a feed, and {@link NewsPage} is the feed. Each entry
 *   links to its own page, so an announcement can be read in full and cited.</li>
 *   <li>A visitor who is already signed in is rerouted to the project overview: this page is for
 *   people who have not logged in yet.</li>
 * </ul>
 *
 * @since 1.20.5
 */
@Route(value = AppRoutes.LANDING, layout = LandingPageLayout.class)
@PageTitle("Data Manager")
@AnonymousAllowed
@UIScope
public class LandingPage extends AbstractNewsView implements BeforeEnterObserver,
    AfterNavigationObserver {

  /**
   * The query parameter the masthead's "Contact" link uses to ask this page to scroll to the
   * contact band.
   * <p>
   * A query parameter rather than {@code #contact}, because a fragment is never sent to the server
   * and this page has to be told to scroll: the layout serves eleven routes, and a fragment link
   * clicked from {@code /news} addresses an element that exists only here. See
   * {@code LandingPageLayout#contactHref}.
   */
  public static final String CONTACT_PARAMETER = "contact";

  /** The closing band, kept so the contact link can scroll to it after this page has loaded. */
  private Div closingSection;

  /** Set by {@code beforeEnter}, consumed once by {@code afterNavigation}. */
  private boolean pendingContactScroll;

  /**
   * Whether a jump to the contact band is still owed. Package-private for the spec: the behaviour at
   * stake is "the request is honoured once, then forgotten", and observing it through a stubbed
   * {@code scrollIntoView} would test the stub instead.
   */
  boolean isContactScrollPending() {
    return pendingContactScroll;
  }

  /** The newest entry, in the hero. Cleared on refresh so it never repeats itself. */
  private final Div leadSlot = new Div();
  private final Div latestMore = new Div();

  /**
   * Whether this deployment shows news at all. When it does not, no news surface is built: not the
   * hero's "Latest" panel, not the "What's new" band, and the masthead and footer links to
   * {@link NewsPage} are not built either (see LandingPageLayout, FooterComponent). An empty panel
   * with a link to an empty page is still a news surface, which is what the flag promises to remove.
   */
  private final boolean newsEnabled;

  public LandingPage(@Autowired NewsService newsService,
      @Value("${news.enabled:true}") boolean newsEnabled) {
    super(newsService);
    this.newsEnabled = newsEnabled;
    addClassName("dm-landing");
    leadSlot.addClassName("dm-landing-latest-entry");
    latestMore.addClassName("dm-landing-latest-more");
    // Added one at a time rather than in one call: the news band sits between the feature list and
    // the closing band and is the only section that depends on a deployment flag.
    add(hero(), featureSection());
    if (newsEnabled) {
      add(newsSection());
    }
    add(closingSection());
  }

  /**
   * The first screen: what the product is, and what shipped last.
   * <p>
   * The latest announcement sits beside the pitch rather than below it. A returning visitor arrives
   * with "what changed?" and a new visitor with "what is this?" — one screen has to answer both, or
   * the news is decoration for the people who came for it. Measured before the change: the news
   * heading began ~1500px down, off every laptop screen.
   */
  private Component hero() {
    Div hero = new Div();
    hero.addClassName("dm-landing-section");
    hero.addClassName("dm-landing-hero");

    Div pitch = new Div();
    pitch.addClassName("dm-landing-pitch");

    Div brand = new Div();
    brand.addClassName("dm-landing-brand");
    Image logoApi = logo();
    Span product = new Span("Data Manager");
    product.addClassName("dm-landing-brand-name");
    brand.add(logoApi, product);
    Span operator = new Span("University of Tübingen Life Science Data Management");
    operator.addClassName("dm-landing-brand-operator");

    Div actions = new Div();
    actions.addClassName("dm-landing-actions");
    /*
     * RouterLink, not Anchor with a path literal.
     *
     * These were `new Anchor("/login", "Log in")` and `new Anchor("/registration", ...)`. A
     * hardcoded path ignores the deployed context path: server.servlet.context-path is
     * configurable (DM_SERVICE_CONTEXT_PATH), so an instance served under a context prefix
     * produced a link to "/login" at the host root -- a 404, or whatever else answers there. It
     * also cannot be caught by any build, because the string is valid and the page renders.
     *
     * A RouterLink resolves its target through the route registry, so Vaadin applies the context
     * path and the URL mapping rather than each caller repeating them. It also marks the element
     * with `router-link`, so Flow's client-side router intercepts the click instead of doing a full
     * page load -- the same distinction that broke entry-to-entry navigation on the news pages.
     */
    RouterLink login = new RouterLink("Log in", LoginLayout.class);
    login.addClassName("dm-landing-button");
    login.getElement().setAttribute("data-primary", "true");
    RouterLink register = new RouterLink("Register", UserRegistrationMain.class);
    register.addClassName("dm-landing-button");
    actions.add(login, register);

    pitch.add(brand, operator,
        new H1("Research data management that keeps up with your study"),
        new Paragraph("Projects, samples, measurements and raw data in one place, described in a "
            + "way that survives publication."),
        actions);

    Div heroGrid = new Div(pitch);
    heroGrid.addClassName("dm-landing-hero-grid");

    if (newsEnabled) {
      Div latest = new Div();
      latest.addClassName("dm-landing-latest");
      // An h3, not an h2: this labels the panel, and the hero's real heading is the h1 above it.
      // As an h2 it also collided with the `.dm-landing-section h2` rule that sizes section
      // headings, which outranked the eyebrow's own class and rendered "Latest" as a 31px
      // sentence-case title. The document outline is now h1 -> h3 -> the entry's own h3.
      H3 latestHeading = new H3("Latest");
      latestHeading.addClassName("dm-landing-latest-heading");
      latest.add(latestHeading, leadSlot, latestMore);
      heroGrid.add(latest);
    }

    hero.add(inner(heroGrid));
    return hero;
  }

  /**
   * The content box every section shares.
   * <p>
   * It exists as an element rather than as a {@code > *} selector on the section, because the
   * selector version silently failed to produce one left edge: the hero's grid and a band's
   * heading ended up 116px apart. Asking the DOM for the box makes alignment structural.
   */
  private static Div inner(Component content) {
    Div inner = new Div(content);
    inner.addClassName("dm-landing-inner");
    return inner;
  }

  /**
   * The university logo, at the size a brand mark is read at rather than as an illustration.
   */
  private Image logo() {
    DownloadHandler handler = DownloadHandler.fromInputStream(event ->
        new DownloadResponse(getClass().getClassLoader()
            .getResourceAsStream("login/university-tuebingen-logo.svg"),
            "university_tuebingen_logo.svg", "image/svg+xml", -1));
    Image logo = new Image(handler, "University of Tübingen");
    logo.addClassName("dm-landing-logo");
    return logo;
  }

  private Component featureSection() {
    Div section = new Div();
    section.setId("features");
    section.addClassName("dm-landing-section");
    section.addClassName("dm-landing-band");
    Div body = new Div();
    body.add(new H2("What you can do with it"));
    body.add(new Paragraph(
        "The Data Manager holds a study from the first sample to the published dataset, so the "
            + "record stays with the data instead of in someone's spreadsheet."));

    UnorderedList features = new UnorderedList();
    features.addClassName("dm-landing-features");
    features.add(feature("Document a study once",
        "Experimental groups, variables and confounding factors live with the project, not in a "
            + "spreadsheet that goes out of date."));
    features.add(feature("Register samples in batches",
        "Upload XLSX metadata, link to external sample identifiers, and group samples into "
            + "measurement batches with consistent naming."));
    features.add(feature("Follow measurements to the raw data",
        "Measurement parameters, quality flags and the resulting files are registered against the "
            + "samples they belong to."));
    features.add(feature("Share with the people who need it",
        "Per-project roles decide who reads, writes and downloads — no mailing datasets around."));
    features.add(feature("Export FAIR-compliant packages",
        "Produce RO-Crate exports for publication and long-term reuse, with the metadata already "
            + "in place."));
    features.add(feature("Connect external repositories",
        "Link datasets held in an institutional repository without copying them into the Data "
            + "Manager."));
    body.add(features);
    section.add(inner(body));
    return section;
  }

  private static ListItem feature(String title, String description) {
    ListItem item = new ListItem();
    item.addClassName("dm-landing-feature");
    H3 heading = new H3(title);
    Paragraph text = new Paragraph(description);
    item.add(heading, text);
    return item;
  }

  /**
   * The news band: the pointer to everything else.
   * <p>
   * The hero already shows the newest entry, so this does not repeat it. It is the door out of the
   * landing page for a reader whose interest the hero panel caught — the one thing the page was
   * missing while the list lived only behind a link in the hero.
   */
  private Component newsSection() {
    Div section = new Div();
    section.setId("news");
    section.addClassName("dm-landing-section");
    section.addClassName("dm-landing-band");
    section.addClassName("dm-landing-band-news");
    Div body = new Div();
    body.add(new H2("What's new"));
    body.add(new Paragraph(
        "Every change gets a short note: what it does, and where to find it. No account needed "
            + "to read them."));
    RouterLink all = new RouterLink("Read the announcements", NewsPage.class);
    all.addClassName("dm-landing-button");
    body.add(all);
    section.add(inner(body));
    return section;
  }

  private Component closingSection() {
    Div section = new Div();
    /*
     * An id, so the band is still addressable directly (a mail, a support answer, #contact pasted
     * into a chat) even though the masthead link no longer relies on a fragment.
     *
     * Same idiom as the "features" and "news" sections above: a stable id on the section, not on a
     * child, so a fragment lands at the start of the block rather than in the middle of it.
     */
    section.setId("contact");
    section.addClassName("dm-landing-section");
    section.addClassName("dm-landing-closing");
    // Remembered so afterNavigation can scroll to it when the masthead's Contact link asked for it.
    this.closingSection = section;
    Div body = new Div();
    body.add(new H2("Not sure whether it fits your study?"));
    body.add(new Paragraph(
        "The QBiC team supports projects from planning to publication. Write to us and we will "
            + "tell you what the Data Manager can take off your plate."));
    Anchor contact = new Anchor(
        "mailto:support@qbic.zendesk.com?subject=Data%20Manager%20enquiry",
        "Contact the QBiC team");
    contact.addClassName("dm-landing-button");
    contact.getElement().setAttribute("data-primary", "true");
    body.add(contact);
    section.add(inner(body));
    return section;
  }

  /**
   * Renders the newest entry into the hero.
   * <p>
   * One entry, not three. The hero answers "what changed?" for a returning visitor; a set of
   * teasers below the feature list answered it a second time, more quietly, with the entries a
   * visitor is least likely to want. The full list is one link away and does that job better.
   * <p>
   * Only the summary travels here, never the post body: the reading happens on the entry's own
   * page, which is what makes a post citable and keeps this cheap on every visit.
   */
  @Override
  protected void render(NewsFeed feed) {
    if (!newsEnabled) {
      // Nothing was built to render into; the empty feed is the answer.
      return;
    }
    leadSlot.removeAll();
    latestMore.removeAll();
    if (feed == null || feed.isEmpty()) {
      Span placeholder = new Span("No news yet");
      placeholder.addClassName("dm-news-empty");
      leadSlot.add(placeholder);
      return;
    }

    List<NewsPost> posts = feed.posts();
    leadSlot.add(new NewsTeaser(posts.get(0), NewsTeaser.Emphasis.LEAD, 3));
    // A count, so the link says how much is behind it rather than inviting a click into the
    // unknown. The word is not repeated per row, so it fits on one line at this size.
    RouterLink all = new RouterLink(
        posts.size() == 1 ? "Read the announcement"
            : "All " + posts.size() + " announcements", NewsPage.class);
    all.addClassName("dm-landing-more-link");
    latestMore.add(all);
  }

  @Override
  public void beforeEnter(BeforeEnterEvent event) {
    if (isAuthenticated()) {
      event.rerouteTo(ProjectRoutes.PROJECTS);
      return;
    }
    /*
     * The masthead's "Contact" link arrives here as ?contact=1 rather than as #contact, because a
     * fragment is not transmitted to the server and cannot be observed by a view. Without this the
     * reader is sent to the landing page with the contact band ~1500px below the fold, which is
     * where the old #contact link left them whenever they were not already here.
     *
     * Recorded now, acted on in afterNavigation below: beforeEnter runs before this view's elements
     * are in the browser, so a scroll issued here would be dropped.
     */
    pendingContactScroll = event.getLocation().getQueryParameters()
        .getParameters().containsKey(CONTACT_PARAMETER);
  }

  /**
   * Scrolls to the contact band when the masthead link asked for it.
   * <p>
   * {@code afterNavigation}, not {@code onAttach}: this view is {@code @UIScope}, so clicking
   * "Contact" while already on the landing page changes only the query parameters. Flow reuses the
   * instance and calls {@code beforeEnter}, but {@code onAttach} never runs -- so an attach hook
   * would miss the one case a reader is most likely to hit. This hook fires exactly once per
   * navigation, whether the instance is new or reused.
   */
  @Override
  public void afterNavigation(AfterNavigationEvent event) {
    if (!pendingContactScroll) {
      return;
    }
    // Consumed here, not left set, so a later re-entry cannot drag a reader who has since moved.
    pendingContactScroll = false;
    if (closingSection != null) {
      closingSection.scrollIntoView();
    }
  }

  private static boolean isAuthenticated() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null && authentication.isAuthenticated()
        && !(authentication instanceof AnonymousAuthenticationToken);
  }
}
