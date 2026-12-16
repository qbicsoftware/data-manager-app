package life.qbic.datamanager.news;

import com.vaadin.flow.function.SerializableSupplier;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

/**
 * <b>Allow-list for news post markup</b>
 * <p>
 * The news feed is written outside this application's release cycle, so its markup is untrusted
 * input: it is cleaned once when the feed is ingested, and again when it is handed to Vaadin's
 * {@link com.vaadin.flow.component.Html}. The second pass costs nothing and means a future caller
 * cannot accidentally bypass the first.
 * <p>
 * The list is deliberately narrow: the elements a research update needs (headings, paragraphs,
 * lists, quotes, code, tables, figures, links) and none of the ones that carry behaviour
 * ({@code script}, {@code iframe}, {@code style}, event handler attributes, inline styles).
 * External links are forced to {@code rel="noopener noreferrer"}.
 *
 * @since 1.20.5
 */
public final class NewsHtmlSanitizer {

  private NewsHtmlSanitizer() {
  }

  private static Safelist allowList() {
    return Safelist.basic()
        // structure
        .addTags("div", "h2", "h3", "h4", "hr", "figure", "figcaption", "img")
        // tables, for the occasional comparison
        .addTags("table", "thead", "tbody", "tr", "th", "td")
        // links and images: only the attributes that convey meaning
        .addAttributes("a", "href", "title")
        .addAttributes("img", "src", "alt", "title", "width", "height")
        .addAttributes("th", "td", "colspan", "rowspan")
        .addProtocols("a", "href", "https", "http", "mailto")
        .addProtocols("img", "src", "https")
        .addEnforcedAttribute("a", "rel", "noopener noreferrer");
  }

  /**
   * A serializable supplier, as Vaadin's {@link com.vaadin.flow.component.Html} requires: a
   * component must be serializable and jsoup's {@link Safelist} is not.
   */
  public static SerializableSupplier<Safelist> safeListSupplier() {
    return NewsHtmlSanitizer::allowList;
  }

  /**
   * Cleans a post body and wraps it in a single root element.
   * <p>
   * Vaadin's {@code Html} component only accepts a fragment with exactly one root element, so the
   * wrapper is not decoration — it is what makes the body renderable. The wrapper carries no class:
   * styling is applied by the surrounding Vaadin component, which keeps the CSS contract in one
   * place.
   *
   * @param untrustedHtml the body as published by the news feed
   * @return a sanitized fragment with exactly one root element
   */
  public static String sanitize(String untrustedHtml) {
    if (untrustedHtml == null || untrustedHtml.isBlank()) {
      return "";
    }
    Document dirty = Jsoup.parseBodyFragment(untrustedHtml);
    Document clean = new Cleaner(allowList()).clean(dirty);
    clean.outputSettings().prettyPrint(false);
    return "<div>" + clean.body().html() + "</div>";
  }
}
