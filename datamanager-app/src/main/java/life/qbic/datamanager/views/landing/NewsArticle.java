package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import life.qbic.datamanager.news.NewsHtmlSanitizer;
import life.qbic.datamanager.news.NewsPost;

/**
 * <b>A complete news entry: the prose, on its own.</b>
 * <p>
 * The only part of a post that travels as markup is the body, and it has already
 * passed the allow-list in {@link NewsHtmlSanitizer} — twice, once when the feed
 * was ingested and once here, because Vaadin's {@code Html} component repeats
 * the sanitization with the same list and the second pass is free.
 *
 * @since 1.20.5
 */
public class NewsArticle extends Div {

  public NewsArticle(NewsPost post) {
    addClassName("dm-news-article");
    add(NewsTeaser.metaLine(post));

    H1 headline = new H1(post.title());
    headline.addClassName("dm-news-article-headline");
    add(headline);

    if (!post.summary().isEmpty()) {
      Paragraph summary = new Paragraph(post.summary());
      summary.addClassName("dm-news-article-summary");
      add(summary);
    }

    add(body(post));

    if (!post.url().isEmpty()) {
      // The canonical location of the entry, when the feed publishes one. Quiet:
      // it is provenance, not an action.
      Div source = new Div();
      source.addClassName("dm-news-article-source");
      Span label = new Span("Published at ");
      com.vaadin.flow.component.html.Anchor link =
          new com.vaadin.flow.component.html.Anchor(post.url(), post.url());
      link.getElement().setAttribute("rel", "noopener noreferrer");
      source.add(label, link);
      add(source);
    }

    if (!post.release().isEmpty()) {
      // Provenance, deliberately quiet and deliberately last: "which version brought this?"
      // is a support question, not something a reader browsing features is looking for.
      Div provenance = new Div();
      provenance.addClassName("dm-news-article-release");
      provenance.add(new Span("First available in version " + post.release()));
      add(provenance);
    }
  }

  private static Component body(NewsPost post) {
    Div body = new Div(new Html(post.html(), NewsHtmlSanitizer.safeListSupplier()));
    body.addClassName("dm-news-article-body");
    return body;
  }
}
