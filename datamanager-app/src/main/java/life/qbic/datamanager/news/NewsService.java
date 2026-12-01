package life.qbic.datamanager.news;

import reactor.core.publisher.Flux;

/**
 * <b>Supplies the product news shown on the landing page.</b>
 * <p>
 * The feed is data, not markup compiled into the application: posts are published to a content
 * repository outside this release cycle and picked up at runtime. Implementations must never let a
 * feed outage surface to a visitor — the last good bundle is kept, and a bundled snapshot covers a
 * cold start without network access.
 *
 * @since 1.20.5
 */
public interface NewsService {

  /** The most recent feed available, never {@code null} and possibly empty. */
  NewsFeed current();

  /**
   * A hot stream: every subscriber receives the current feed immediately and each later refresh.
   * Subscribe from the UI thread with {@code ui.accessLater(...)}; do not block on it.
   */
  Flux<NewsFeed> feed();
}
