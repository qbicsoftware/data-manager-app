package life.qbic.datamanager.news;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import life.qbic.logging.api.Logger;
import life.qbic.logging.service.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * <b>Loads the news feed published outside this application's release cycle.</b>
 * <p>
 * Shape of the contract, in order of preference:
 * <ol>
 *   <li>a bundled snapshot on the classpath, so a cold start without network access still renders
 *   something;</li>
 *   <li>the remote feed, fetched at start-up and then on an interval;</li>
 *   <li>whatever was fetched last, kept in memory, when a later refresh fails.</li>
 * </ol>
 * A visitor never learns which of the three they are looking at: a feed outage is a log line, not a
 * banner, not an empty page, not a stack trace.
 * <p>
 * {@code news.enabled=false} is outside that contract: it is the operator saying the product has no
 * news, so this service serves an empty feed and loads neither the snapshot nor the remote feed.
 *
 * @since 1.20.5
 */
@Service
public class NewsServiceImpl implements NewsService {

  private static final Logger log = LoggerFactory.logger(NewsServiceImpl.class);
  private static final String FALLBACK_RESOURCE = "news/news-fallback.json";
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

  private final ObjectMapper objectMapper = new ObjectMapper();
  private final HttpClient httpClient = HttpClient.newBuilder()
      .connectTimeout(REQUEST_TIMEOUT)
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  private final URI feedUri;
  private final Duration initialDelay;
  private final Duration refreshInterval;

  /** Last good feed; never null. Volatile because the refresh happens off the UI threads. */
  private volatile NewsFeed latest;

  private final Sinks.Many<NewsFeed> sink = Sinks.many().replay().latest();

  public NewsServiceImpl(
      @Value("${news.feed.url:}") String feedUrl,
      @Value("${news.initial-delay:0s}") Duration initialDelay,
      @Value("${news.refresh-interval:1h}") Duration refreshInterval,
      @Value("${news.enabled:true}") boolean enabled) {
    this.feedUri = feedUrl == null || feedUrl.isBlank() ? null : URI.create(feedUrl);
    this.initialDelay = Objects.requireNonNull(initialDelay);
    this.refreshInterval = Objects.requireNonNull(refreshInterval);
    if (!enabled) {
      /*
       * The flag means "no news", not "no fetching". Loading the snapshot here anyway is what
       * made NEWS_ENABLED=false useless: the entries still rendered, on the landing page and on
       * /news, because a disabled fetch had no effect on what current() returned. Nothing is
       * loaded, nothing is fetched, and the empty feed is what every view renders.
       */
      this.latest = NewsFeed.empty();
      // Seeded with the empty feed, so a subscriber gets an answer instead of waiting.
      sink.tryEmitNext(latest);
      log.info("News is disabled (news.enabled=false); serving an empty feed");
      return;
    }
    this.latest = loadFallback();
    // Seed the replay sink so a subscriber that arrives before the first refresh still sees the
    // bundled snapshot instead of waiting for an interval to elapse.
    sink.tryEmitNext(latest);
    startRefreshing();
  }

  @Override
  public NewsFeed current() {
    return latest;
  }

  @Override
  public Flux<NewsFeed> feed() {
    return sink.asFlux();
  }

  private void startRefreshing() {
    if (feedUri == null) {
      log.info("No news feed URL configured; serving the bundled snapshot");
      return;
    }
    Flux.interval(initialDelay, refreshInterval)
        .name("news-feed-refresh")
        // The first element is emitted on the subscribing thread, which is Spring's
        // construction thread. Without this, start-up blocks on the HTTP request -- up to
        // the full 5s timeout when the feed is unreachable. A reactor timer is not the
        // place to do blocking I/O.
        .subscribeOn(Schedulers.boundedElastic())
        .subscribe(ignored -> refresh(), error ->
            log.error("News feed refresh stopped: " + error.getMessage()));
  }

  /**
   * Fetches and replaces the current feed. Every failure keeps the previous feed in place.
   * <p>
   * Runs on a Reactor timer thread: it must not touch Vaadin state. Subscribers hand the result to
   * {@code ui.accessLater} themselves.
   */
  void refresh() {
    try {
      HttpRequest request = HttpRequest.newBuilder(feedUri)
          .timeout(REQUEST_TIMEOUT)
          .header("Accept", "application/json")
          .header("User-Agent", "rdm-news")
          .GET()
          .build();
      HttpResponse<String> response = httpClient.send(request,
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() != 200) {
        log.warn("News feed answered HTTP %d; keeping the previous entries"
            .formatted(response.statusCode()));
        return;
      }
      NewsFeed parsed = parse(response.body());
      if (parsed.isEmpty() && !latest.isEmpty()) {
        log.warn("News feed contained no renderable entries; keeping the previous entries");
        return;
      }
      latest = parsed;
      sink.tryEmitNext(parsed);
      // INFO, not DEBUG: during a trial run this line is the only way to tell a
      // live feed from the bundled snapshot. Both render, and silence would make
      // "did my edit get picked up?" unanswerable without a debug log.
      log.info("News feed loaded from %s at %s: %d entries, newest '%s'"
          .formatted(feedUri, Instant.now(), parsed.posts().size(),
              parsed.latest().map(NewsPost::title).orElse("(none)")));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("News feed fetch was interrupted");
    } catch (IOException | RuntimeException e) {
      log.warn("News feed unreachable (%s); keeping the previous entries"
          .formatted(e.getClass().getSimpleName()));
    }
  }

  /**
   * Parses the feed payload. Unknown fields are ignored, individual malformed entries are dropped,
   * and every body is sanitized here — once — so no render path can see raw markup.
   */
  NewsFeed parse(String json) {
    JsonNode root = objectMapper.readTree(json);
    JsonNode postsNode = root.isArray() ? root : root.path("posts");
    if (!postsNode.isArray()) {
      return NewsFeed.empty();
    }
    List<NewsPost> posts = new ArrayList<>();
    for (JsonNode node : postsNode) {
      NewsPost post = new NewsPost(
          text(node, "slug"),
          text(node, "date"),
          text(node, "release"),
          text(node, "category"),
          text(node, "title"),
          text(node, "summary"),
          NewsHtmlSanitizer.sanitize(text(node, "html")),
          text(node, "url"),
          flag(node, "draft"));
      if (post.isRenderable()) {
        posts.add(post);
      } else if (!post.draft()) {
        log.warn("Skipping a news entry without date, title or body: " + post.slug());
      }
    }
    return new NewsFeed(posts);
  }

  private static boolean flag(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value != null && value.asBoolean(false);
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() ? "" : value.asString("");
  }

  private NewsFeed loadFallback() {
    try (InputStream stream = getClass().getClassLoader()
        .getResourceAsStream(FALLBACK_RESOURCE)) {
      if (stream == null) {
        log.warn("No bundled news snapshot on the classpath (" + FALLBACK_RESOURCE + ")");
        return NewsFeed.empty();
      }
      NewsFeed parsed = parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
      log.info("Bundled news snapshot loaded with " + parsed.posts().size() + " entries");
      return parsed;
    } catch (IOException e) {
      log.warn("Bundled news snapshot unreadable: " + e.getMessage());
      return NewsFeed.empty();
    }
  }
}
