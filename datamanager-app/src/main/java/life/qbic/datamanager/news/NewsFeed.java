package life.qbic.datamanager.news;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * <b>An immutable bundle of news posts, newest first.</b>
 *
 * @param posts the posts, ordered newest first
 */
public record NewsFeed(List<NewsPost> posts) {

  private static final Comparator<NewsPost> NEWEST_FIRST =
      Comparator.comparing(NewsPost::publishedOn, Comparator.nullsFirst(Comparator.naturalOrder()))
          .reversed();

  public NewsFeed {
    posts = posts == null ? List.of() : posts.stream().filter(NewsPost::isRenderable)
        .sorted(NEWEST_FIRST).toList();
  }

  public static NewsFeed empty() {
    return new NewsFeed(List.of());
  }

  public boolean isEmpty() {
    return posts.isEmpty();
  }

  /** The newest renderable post, if any. */
  public Optional<NewsPost> latest() {
    return posts.stream().findFirst();
  }

  /** Everything after the newest post, at most {@code limit} entries. */
  public List<NewsPost> earlier(int limit) {
    return posts.stream().skip(1).limit(Math.max(0, limit)).toList();
  }

  public boolean hasEarlierThan(LocalDate date) {
    return posts.stream().map(NewsPost::publishedOn)
        .anyMatch(published -> published != null && published.isBefore(date));
  }
}
