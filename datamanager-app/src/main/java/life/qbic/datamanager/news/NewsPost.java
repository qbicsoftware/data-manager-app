package life.qbic.datamanager.news;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * <b>One entry of the news feed</b>
 * <p>
 * Mirrors a post published by the news content repository. The {@code html} field carries the
 * rendered Markdown body; it is sanitized before it ever reaches a browser — see
 * {@link NewsHtmlSanitizer} — because the feed is authored outside this application's release
 * cycle.
 *
 * @param slug     stable identifier, used for the permalink
 * @param date     ISO-8601 publication date, e.g. {@code 2026-02-14}
 * @param release  optional release label, provenance on the entry's own page, e.g. {@code 1.20}
 * @param category optional subject for a reader browsing features, e.g. {@code Projects}
 * @param title    headline
 * @param summary  one-sentence teaser, plain text
 * @param html     rendered body markup
 * @param url      canonical location of the entry, for "read in full"
 * @param draft    {@code true} keeps the entry out of every render path and out of the static site
 */
public record NewsPost(String slug, String date, String release, String category, String title,
                       String summary, String html, String url, boolean draft) {

  /**
   * An entry without a category.
   */
  public NewsPost(String slug, String date, String release, String title, String summary,
      String html, String url, boolean draft) {
    this(slug, date, release, "", title, summary, html, url, draft);
  }

  /**
   * A published entry.
   */
  public NewsPost(String slug, String date, String release, String title, String summary,
      String html, String url) {
    this(slug, date, release, "", title, summary, html, url, false);
  }

  public NewsPost {
    title = title == null ? "" : title.strip();
    summary = summary == null ? "" : summary.strip();
    release = release == null ? "" : release.strip();
    category = category == null ? "" : category.strip();
    slug = slug == null ? "" : slug.strip();
    url = url == null ? "" : url.strip();
  }

  public static NewsPost empty() {
    return new NewsPost("", "1970-01-01", "", "", "", "", "", "", false);
  }

  /** The publication date, or {@code null} when the feed carries an unparseable one. */
  public LocalDate publishedOn() {
    try {
      return LocalDate.parse(date);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /**
   * A feed entry is renderable when it is meant to be public, has a readable date, a title and a
   * body. Anything else is skipped rather than shown half-empty.
   * <p>
   * A draft is skipped here rather than filtered per view, so no render path can show one and the
   * static site cannot publish one. An author writes the entry when the feature ships and sets
   * {@code draft: true} only to keep a finished entry out of the feed until then.
   */
  public boolean isRenderable() {
    return !draft && publishedOn() != null && !title.isBlank() && !html.isBlank();
  }

  /** The date as it is written on the page, e.g. {@code 14 February 2026}. */
  public String formattedDate() {
    LocalDate published = publishedOn();
    if (published == null) {
      return "";
    }
    return "%d %s %d".formatted(published.getDayOfMonth(),
        published.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH),
        published.getYear());
  }
}
