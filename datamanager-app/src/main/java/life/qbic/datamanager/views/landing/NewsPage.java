package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.spring.annotation.UIScope;
import java.util.List;
import life.qbic.datamanager.news.NewsFeed;
import life.qbic.datamanager.news.NewsPost;
import life.qbic.datamanager.news.NewsService;
import life.qbic.datamanager.views.AppRoutes;
import life.qbic.datamanager.views.AppRoutes.ProjectRoutes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * <b>The news list: every published entry, newest first.</b>
 * <p>
 * A table of contents, not the articles. Each entry links to its own page, so a post can be read in
 * full, mailed to someone, and cited — which is the difference between an announcement and a banner.
 * <p>
 * Ordered by when it became available, and nothing else. This page is read by researchers who use
 * the Data Manager, not by the team that builds it: they do not know what a release is, and a
 * version number organises the page around our unit of work rather than their unit of benefit.
 * Grouping by release made this a changelog, which is a page for us. The {@code release} field is
 * still carried in the feed and still shown on an entry's own page as provenance — support needs to
 * say "that arrived in 1.20" — but it is not the organising principle of what is new.
 *
 * @since 1.20.5
 */
@Route(value = AppRoutes.NEWS, layout = LandingPageLayout.class)
@PageTitle("What's new")
@AnonymousAllowed
@UIScope
public class NewsPage extends AbstractNewsView implements BeforeEnterObserver {

  /** The newest entry, given the room its position earns. */
  private final Div lead = new Div();
  /** Everything else, as cards: a page of features, not a column of rows. */
  private final Div grid = new Div();

  public NewsPage(@Autowired NewsService newsService) {
    super(newsService);
    addClassName("dm-news-page");
    H1 title = new H1("What's new");
    Paragraph intro = new Paragraph(
        "Things the Data Manager can do now that it could not before. Each note says where to "
            + "find the feature once you are logged in.");
    intro.addClassName("dm-news-page-lead");
    lead.addClassName("dm-news-page-hero");
    grid.addClassName("dm-news-page-grid");
    add(title, intro, lead, grid);
  }

  @Override
  protected void render(NewsFeed feed) {
    lead.removeAll();
    grid.removeAll();
    if (feed == null || feed.isEmpty()) {
      Span empty = new Span("No news yet");
      empty.addClassName("dm-news-empty");
      lead.add(empty);
      return;
    }

    List<NewsPost> posts = feed.posts();
    // The newest entry gets the full measure and the larger type; the rest sit two abreast.
    // No grouping headers: a heading per version made this page a changelog, and the reader
    // does not know what a version is.
    lead.add(new NewsTeaser(posts.get(0), NewsTeaser.Emphasis.LEAD, 2));
    posts.stream().skip(1)
        .forEach(post -> grid.add(new NewsTeaser(post, NewsTeaser.Emphasis.CARD, 3)));
  }

  @Override
  public void beforeEnter(BeforeEnterEvent event) {
    if (isAuthenticated()) {
      event.rerouteTo(ProjectRoutes.PROJECTS);
    }
  }

  private static boolean isAuthenticated() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null && authentication.isAuthenticated()
        && !(authentication instanceof AnonymousAuthenticationToken);
  }
}
