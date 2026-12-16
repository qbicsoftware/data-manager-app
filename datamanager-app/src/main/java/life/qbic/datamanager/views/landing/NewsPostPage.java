package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.NotFoundException;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.spring.annotation.UIScope;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import life.qbic.datamanager.news.NewsFeed;
import life.qbic.datamanager.news.NewsPost;
import life.qbic.datamanager.news.NewsService;
import life.qbic.datamanager.views.AppRoutes;
import life.qbic.datamanager.views.AppRoutes.ProjectRoutes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * <b>One news entry, at its own address.</b>
 * <p>
 * This is what makes an announcement an announcement: a post can be mailed to a user, cited in a
 * support answer, or pasted into a chat, and the reader lands on the complete entry rather than on a
 * feed they have to search.
 * <p>
 * The route is {@code /news/<slug>}, taken from the feed, not from the database, so a post's address
 * is stable for as long as it is published.
 *
 * @since 1.20.5
 */
@Route(value = AppRoutes.NEWS_POST, layout = LandingPageLayout.class)
@AnonymousAllowed
@UIScope
public class NewsPostPage extends AbstractNewsView implements BeforeEnterObserver {

  private static final Logger log = LoggerFactory.getLogger(NewsPostPage.class);

  private final Div articleArea = new Div();
  private final Div navigation = new Div();
  private String slug = "";

  public NewsPostPage(@Autowired NewsService newsService) {
    super(newsService);
    addClassName("dm-news-post-page");
    articleArea.addClassName("dm-news-post-page-article");
    navigation.addClassName("dm-news-post-page-nav");
    Div back = new Div();
    back.addClassName("dm-news-post-page-back");
    back.add(new RouterLink("All news", NewsPage.class));
    add(back, articleArea, navigation);
  }

  @Override
  public void beforeEnter(BeforeEnterEvent event) {
    if (isAuthenticated()) {
      event.rerouteTo(ProjectRoutes.PROJECTS);
      return;
    }
    slug = event.getRouteParameters().get(AppRoutes.NEWS_SLUG_PARAMETER).orElse("");
    if (slug.isBlank()) {
      throw new NotFoundException("No news entry was named");
    }
    /*
     * Re-render here, and this line is what makes previous/next work.
     *
     * The class is annotated @UIScope, so inside one browser session Flow reuses the SAME view
     * instance when the only thing that changes is a route parameter: news/one -> news/two keeps
     * the object, calls beforeEnter with the new slug, and does not call onAttach. Rendering was
     * driven purely from onAttach (see AbstractNewsView), so the article area was never rebuilt --
     * the address bar moved to the next entry while the page went on showing the previous one, and
     * the Previous/Next links kept pointing at wherever they were first computed. Measured: after a
     * click, location.pathname was /news/associated-datasets while the headline still read "Pin the
     * projects you work on every day".
     *
     * Rendering from beforeEnter is safe for the feed-refresh path as well, because render() reads
     * whatever the service has cached right now, which is the same call onAttach makes.
     */
    render(newsService().current());
  }

  /**
   * Renders by slug, so a feed refresh that adds a newer entry does not change what the reader is
   * looking at. An entry that has been withdrawn while the page was open keeps its last rendering
   * rather than blanking out under the reader; a fresh visit gets a real 404.
   */
  @Override
  protected void render(NewsFeed feed) {
    if (feed == null || slug.isBlank()) {
      return;
    }
    Optional<NewsPost> post = feed.posts().stream()
        .filter(candidate -> slug.equals(candidate.slug()))
        .findFirst();
    if (post.isEmpty()) {
      // Nothing to render: the entry is not in this feed. The reader already saw it, or arrived
      // before the first refresh and is about to be routed away.
      log.debug("No news entry with slug '{}' in the current feed", slug);
      return;
    }
    articleArea.removeAll();
    articleArea.add(new NewsArticle(post.get()));
    navigation.removeAll();
    // Filtered, not added unconditionally: see neighbour() on why the ends of the feed return
    // null rather than an empty anchor.
    Stream.of(neighbour(post.get(), feed, true), neighbour(post.get(), feed, false))
        .filter(Objects::nonNull)
        .forEach(navigation::add);
  }

  /**
   * The entry published before or after this one, or nothing at all when there is none.
   * <p>
   * A {@link RouterLink}, not an {@link Anchor} with an href. That distinction was the bug: a plain
   * anchor is not marked as a Vaadin-managed element, so Flow's client-side router never intercepts
   * the click on it. A {@code RouterLink} renders the same {@code <a href>} but adds the
   * {@code router-link} attribute, and the router takes it from there. Rendered side by side on the
   * same page, "All news" (a RouterLink) carried {@code router-link=""} and these did not -- which
   * is exactly why one of the three links on the page worked and the other two did not.
   * <p>
   * Returns {@code null} for "no neighbour", not an empty anchor. An empty anchor is still an
   * anchor: on the newest entry the page was rendering a nameless, href-less, focusable link in the
   * previous/next row, which a keyboard user tabs to and a screen reader announces as something like
   * "link". Nothing rendered is the correct answer, and the caller filters it out.
   */
  private static RouterLink neighbour(NewsPost current, NewsFeed feed, boolean newer) {
    int index = feed.posts().indexOf(current);
    int target = newer ? index - 1 : index + 1;
    if (index < 0 || target < 0 || target >= feed.posts().size()) {
      return null;
    }
    NewsPost neighbour = feed.posts().get(target);
    // Route parameters, like the teasers: the page declares a template (news/:slug), so the target
    // has to carry the parameter rather than a pre-built path.
    RouterLink link = new RouterLink(NewsPostPage.class,
        new RouteParameters(AppRoutes.NEWS_SLUG_PARAMETER, neighbour.slug()));
    // The title goes in a Span rather than straight into the link, so the title can be truncated
    // with an ellipsis without the arrow (a pseudo-element of the link) being clipped with it. See
    // .dm-news-post-page-nav a > span in landing.css.
    link.add(new Span(neighbour.title()));
    link.addClassName(newer ? "dm-news-post-page-newer" : "dm-news-post-page-older");
    return link;
  }

  private static boolean isAuthenticated() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null && authentication.isAuthenticated()
        && !(authentication instanceof AnonymousAuthenticationToken);
  }
}
