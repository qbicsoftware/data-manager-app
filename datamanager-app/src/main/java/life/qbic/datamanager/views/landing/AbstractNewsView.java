package life.qbic.datamanager.views.landing;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import life.qbic.datamanager.news.NewsFeed;
import life.qbic.datamanager.news.NewsService;
import reactor.core.Disposable;

/**
 * <b>An anonymous news view that follows the feed.</b>
 * <p>
 * The subscription is created on attach and disposed on detach. Subscribing in the constructor and
 * never disposing it was measured leaking: a refresh arriving after the view was detached called
 * into a detached UI and Reactor reported
 * {@code Exceptions$ErrorCallbackNotImplemented: UIDetachedException} on every interval, once per
 * abandoned view. The interval is a minute in a mock-up and an hour in production, so the cost grows
 * quietly — which is the reason this lives in one place instead of being retyped in three views.
 *
 * @since 1.20.5
 */
abstract class AbstractNewsView extends VerticalLayout {

  private final transient NewsService newsService;

  /**
   * The service backing this view.
   * <p>
   * Exposed for subclasses that need to render outside the attach lifecycle. A route-parameter
   * change on a @UIScope view reuses the instance and never re-attaches it, so a page addressed by
   * parameter has to be able to ask for the current feed in {@code beforeEnter}; see
   * NewsPostPage#beforeEnter.
   */
  protected NewsService newsService() {
    return newsService;
  }
  private transient Disposable subscription;

  protected AbstractNewsView(NewsService newsService) {
    this.newsService = newsService;
    setPadding(false);
    setSpacing(false);
  }

  /** Renders the given feed. Called once on attach and again on every refresh. */
  protected abstract void render(NewsFeed feed);

  @Override
  protected void onAttach(AttachEvent attachEvent) {
    super.onAttach(attachEvent);
    render(newsService.current());
    subscription = newsService.feed().subscribe(feed ->
        getUI().ifPresent(ui -> ui.access(() -> {
          if (ui.getSession() != null) {
            render(feed);
          }
        })));
  }

  @Override
  protected void onDetach(DetachEvent detachEvent) {
    if (subscription != null) {
      subscription.dispose();
      subscription = null;
    }
    super.onDetach(detachEvent);
  }
}
