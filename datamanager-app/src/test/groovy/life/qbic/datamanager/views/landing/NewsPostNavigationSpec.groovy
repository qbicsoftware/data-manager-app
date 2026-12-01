package life.qbic.datamanager.views.landing

import com.vaadin.flow.router.Location
import com.vaadin.flow.router.NavigationTrigger
import com.vaadin.flow.router.BeforeEnterEvent
import com.vaadin.flow.router.RouteParameters
import com.vaadin.flow.server.RouteRegistry
import com.vaadin.flow.server.VaadinService
import com.vaadin.flow.router.Router
import com.vaadin.flow.component.HasText
import com.vaadin.flow.component.UI
import life.qbic.datamanager.views.AppRoutes
import life.qbic.datamanager.news.NewsFeed
import life.qbic.datamanager.news.NewsPost
import life.qbic.datamanager.news.NewsService
import reactor.core.publisher.Flux
import spock.lang.Specification

/**
 * Regression guard for navigating between news entries.
 * <p>
 * The bug this pins is specific and was invisible in both the markup and the service layer: every
 * link had the right {@code href}, and a fresh GET of any entry rendered correctly. What failed was
 * moving from one entry to another within a session. {@code NewsPostPage} is {@code @UIScope}, so
 * when only a route parameter changes Flow reuses the same view instance: it calls
 * {@code beforeEnter} with the new slug and does <em>not</em> call {@code onAttach}. Rendering used
 * to happen only on attach, so the address bar moved while the page kept showing the previous entry,
 * and the Previous/Next links kept pointing at whatever they were first computed from.
 * <p>
 * The assertion below is therefore not "the page renders" — it is "the page shows the new slug after
 * a second entry on the same instance". Delete the {@code render(...)} call from
 * {@code NewsPostPage#beforeEnter} and this spec fails; nothing else does.
 */
class NewsPostNavigationSpec extends Specification {

    static final String FIRST = "associated-datasets"
    static final String SECOND = "pinned-projects"

    NewsService newsService
    NewsPostPage view
    Router router
    UI ui

    def setup() {
        // Both entries exist in one feed, so a failure cannot be blamed on a missing entry: the view
        // has everything it needs and still has to decide to render it.
        def feed = new NewsFeed([
                post(FIRST, "2026-01-27", "Datasets that stay in their repository"),
                post(SECOND, "2026-02-14", "Pin the projects you work on every day")
        ])

        newsService = Stub(NewsService) {
            current() >> feed
            feed() >> Flux.just(feed)
        }

        // Router and UI are built rather than mocked, following ConfirmEmailMainSpec: this classpath
        // has no Objenesis, and the Vaadin event classes have no usable no-arg constructor.
        def registry = Stub(RouteRegistry)
        registry.getTargetUrl(NewsPage, _ as RouteParameters) >> Optional.of("news")
        // Resolved from the parameters actually passed, so a link's href reflects the slug it
        // points at. A constant here would make the neighbour assertions vacuous: every link would
        // report the same href no matter which entry it was computed from.
        registry.getTargetUrl(NewsPostPage, _ as RouteParameters) >> { Class c, RouteParameters params ->
            Optional.of("news/" + params.get(AppRoutes.NEWS_SLUG_PARAMETER).orElse(""))
        }
        router = new Router(registry)
        ui = Stub(UI)
        // The view builds RouterLinks, whose href is resolved from the current VaadinService at
        // construction time. Install a minimal one, following ConfirmEmailMainSpec.
        def service = Stub(VaadinService)
        service.getRouter() >> router
        // Explicitly null: a Spock stub would otherwise return a mock VaadinContext and Vaadin
        // would try to resolve an ApplicationConfiguration through it.
        service.getContext() >> null
        VaadinService.setCurrent(service)
        view = new NewsPostPage(newsService)
    }

    def "navigating to another entry on the same view instance shows the new entry"() {
        given: "the reader is on the first entry"
        view.beforeEnter(eventFor(FIRST))
        def first = renderedText(view)

        expect: "that entry is shown, so the starting point is real rather than also broken"
        first.contains("Datasets that stay in their repository")

        when: "the same instance is entered with a different slug"
        // Deliberately the same `view`: this is what Flow does for a route-parameter change on a
        // @UIScope view. Constructing a new instance here would test nothing, because the bug only
        // appears when the instance is reused.
        view.beforeEnter(eventFor(SECOND))
        def second = renderedText(view)

        then: "the page shows the second entry, not the first"
        // Asserted on the body, not the whole page: the Previous/Next links carry entry TITLES, so
        // the first entry's title legitimately remains on screen as a link. Matching on the title
        // made the assertion fail while the page was actually correct -- which is exactly the sort
        // of false signal a regression guard must not emit.
        second.contains("Summary of ${SECOND}")
        !second.contains("Summary of ${FIRST}")
    }

    def "the neighbour links follow the entry being shown"() {
        given: "on the older of the two entries, so exactly one neighbour exists"
        view.beforeEnter(eventFor(FIRST))
        def olderEntryLinks = neighbourHrefs(view)

        when: "navigating to the newer entry on the same instance"
        view.beforeEnter(eventFor(SECOND))
        def newerEntryLinks = neighbourHrefs(view)

        then: "the links were recomputed, not left over from the first entry"
        olderEntryLinks == ["news/${SECOND}"]
        newerEntryLinks == ["news/${FIRST}"]
    }

    def "an unknown slug does not replace a rendered entry with nothing"() {
        given: "a valid entry is shown"
        view.beforeEnter(eventFor(FIRST))

        when: "the feed no longer contains the requested slug"
        view.beforeEnter(eventFor("withdrawn-while-you-were-reading"))

        then: "the reader keeps the last rendering rather than watching it blank out"
        // The view keeps its last rendering rather than throwing at the reader; a fresh visit to an
        // unknown slug gets a 404 through the not-found route instead.
        noExceptionThrown()
        renderedText(view).contains("Datasets that stay in their repository")
    }

    // ------------------------------------------------------------------ helpers

    private static NewsPost post(String slug, String date, String title) {
        new NewsPost(slug, date, "1.20", title, "Summary of " + slug,
                "<p>Body of ${slug}</p>", "https://example.com/" + slug)
    }

    /**
     * A real {@link BeforeEnterEvent} rather than a mock, following ConfirmEmailMainSpec. The route
     * template is the view's own, so the slug arrives as a route parameter exactly as in production
     * — {@code getRouteParameters().get(NEWS_SLUG_PARAMETER)} is what {@code beforeEnter} reads.
     */
    private BeforeEnterEvent eventFor(String slug) {
        // The Location carries the path; the RouteParameters constructor argument supplies the
        // slug, because BeforeEnterEvent has no way to derive parameters from a Location alone.
        // Using the overload instead of a mock keeps beforeEnter reading the same getter it reads
        // in production.
        new BeforeEnterEvent(router, NavigationTrigger.PROGRAMMATIC,
                new Location("news/entry"),
                NewsPostPage,
                new RouteParameters(Map.of(AppRoutes.NEWS_SLUG_PARAMETER, slug)),
                ui, List.of())
    }

    private static String renderedText(component) {
        def sink = []
        collectText(component, sink)
        return sink.join(" ")
    }

    private static void collectText(component, List<String> sink) {
        // The body arrives as a Vaadin Html component and its markup is empty until the component
        // is rendered, so it cannot be read headlessly. The assertions below therefore use the
        // summary, which is article-only: the Previous/Next links carry entry TITLES, but nothing
        // outside the article repeats a summary.
        if (component instanceof HasText) {
            try {
                sink << component.getText()
            } catch (Exception ignored) {
                // Not attached to a UI; nothing to read from this node.
            }
        }
        component.getChildren()?.each { collectText(it, sink) }
    }

    /**
     * The hrefs of the Previous/Next links. Read from the component tree rather than from the DOM:
     * these are {@code RouterLink}s, and the property that matters is which slug they point at.
     */
    private static List<String> neighbourHrefs(NewsPostPage page) {
        def hrefs = []
        collectRouterLinks(page, hrefs)
        return hrefs.findAll { it.contains("news/") }.collect {
            it.substring(it.indexOf("news/"))
        }
    }

    private static void collectRouterLinks(component, List<String> sink) {
        if (component instanceof com.vaadin.flow.router.RouterLink) {
            def href = component.getHref()
            if (href != null) {
                sink << href
            }
        }
        component.getChildren()?.each { collectRouterLinks(it, sink) }
    }
}
