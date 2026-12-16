package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouterLink;
import life.qbic.datamanager.news.NewsPost;
import life.qbic.datamanager.views.AppRoutes;

/**
 * <b>One news entry, as it appears in a list: date, headline, summary.</b>
 * <p>
 * The headline is the link, not the card. A card that is entirely a link has no
 * accessible name beyond its whole text, and a card plus a separate "read more"
 * link gives assistive technology two links to the same place. One link, on the
 * headline, with the card behind it as the target of a focus-within style.
 * <p>
 * The body is deliberately absent: an entry now has its own page, so a list is a
 * table of contents rather than the article.
 *
 * @since 1.20.5
 */
public class NewsTeaser extends Div {

  /** How much room an entry gets. The landing page leads with one and cards two more. */
  public enum Emphasis {
    /** The newest entry: full width, larger type, room for a longer summary. */
    LEAD,
    /** Second and third: side by side on a wide screen. */
    CARD,
    /** Everything else, in a single readable column. */
    LIST
  }

  private final RouterLink headline;

  public NewsTeaser(NewsPost post, Emphasis emphasis, int headingLevel) {
    addClassName("dm-news-teaser");
    addClassName("dm-news-teaser-" + emphasis.name().toLowerCase(java.util.Locale.ROOT));
    if (post.summary().isEmpty()) {
      addClassName("dm-news-teaser-summaryless");
    }

    if (!post.category().isEmpty()) {
      // What kind of thing this is, for a reader browsing. Above the date, because it frames
      // the headline; sentence case, because an all-caps eyebrow is the templated default.
      Span category = new Span(post.category());
      category.addClassName("dm-news-teaser-category");
      add(category);
    }
    add(metaLine(post));

    // Route parameters, not a HasUrlParameter argument: the page declares a route template
    // (news/:slug), and the two mechanisms do not combine — see NewsPostPage#resolve.
    headline = new RouterLink(post.title(), NewsPostPage.class,
        new RouteParameters(AppRoutes.NEWS_SLUG_PARAMETER, post.slug()));
    headline.addClassName("dm-news-teaser-headline");
    add(heading(headline, headingLevel));

    if (!post.summary().isEmpty()) {
      Paragraph summary = new Paragraph(post.summary());
      summary.addClassName("dm-news-teaser-summary");
      add(summary);
    }
  }

  private static Component heading(RouterLink link, int level) {
    return switch (level) {
      case 2 -> {
        H2 heading = new H2();
        heading.add(link);
        yield heading;
      }
      default -> {
        H3 heading = new H3();
        heading.add(link);
        yield heading;
      }
    };
  }

  /**
   * When it became available, and nothing else.
   * <p>
   * The release number used to sit here as a chip. It is gone from every list: a version is our
   * unit of work, not the reader's, and a researcher browsing what the product can do has no use
   * for "v1.20". Support does, so the release keeps its place on the entry's own page — see
   * {@link NewsArticle} — where someone looking into a report can find it.
   */
  static Component metaLine(NewsPost post) {
    Div meta = new Div();
    meta.addClassName("dm-news-teaser-meta");
    meta.add(new Span(post.formattedDate()));
    return meta;
  }
}
