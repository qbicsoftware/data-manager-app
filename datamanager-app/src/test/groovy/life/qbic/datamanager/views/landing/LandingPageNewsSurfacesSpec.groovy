package life.qbic.datamanager.views.landing

import com.vaadin.flow.component.HasText
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.internal.UIInternals
import com.vaadin.flow.router.RouteParameters
import com.vaadin.flow.router.Router
import com.vaadin.flow.server.RouteRegistry
import com.vaadin.flow.server.StreamResourceRegistry
import com.vaadin.flow.server.VaadinService
import com.vaadin.flow.server.VaadinSession
import life.qbic.datamanager.news.NewsFeed
import life.qbic.datamanager.news.NewsService
import reactor.core.publisher.Flux
import spock.lang.Specification

/**
 * What a visitor sees on the landing page when the deployment has no news.
 * <p>
 * The service returning an empty feed is not enough: the hero's "Latest" panel and the "What's new"
 * band are built in Java, and both used to be built unconditionally. A page whose panel says "No
 * news yet" and whose band invites a click to an empty {@code /news} is still a news surface, which
 * is what {@code NEWS_ENABLED=false} promises to remove.
 */
class LandingPageNewsSurfacesSpec extends Specification {

    NewsService newsService

    def setup() {
        newsService = Stub(NewsService) {
            current() >> NewsFeed.empty()
            feed() >> Flux.empty()
        }
        def registry = Stub(RouteRegistry)
        registry.getTargetUrl(_, _ as RouteParameters) >> Optional.of("target")
        VaadinService service = Stub(VaadinService)
        service.getRouter() >> new Router(registry)
        // Explicitly null, following NewsPostNavigationSpec: a Spock stub would otherwise hand
        // Vaadin a mock VaadinContext and it would look for an ApplicationConfiguration.
        service.getContext() >> null
        VaadinService.setCurrent(service)

        // The hero's university mark is an Image built from a DownloadHandler, and Vaadin resolves
        // its URI through the current UI's session resource registry. That chain is stubbed here
        // rather than skipped: without it the page cannot be constructed in a headless test at all.
        StreamResourceRegistry resources = Stub(StreamResourceRegistry)
        resources.getURI(_) >> 'vaadin/webresource/logo.svg'
        VaadinSession session = Stub(VaadinSession)
        session.getResourceRegistry() >> resources
        UI ui = Stub(UI)
        // constructorArgs, not a bare stub: this classpath has no Objenesis (see
        // NewsPostNavigationSpec), so Spock can only mock UIInternals through its real constructor.
        UIInternals internals = Stub(UIInternals, constructorArgs: [ui])
        internals.getSession() >> session
        ui.getInternals() >> internals
        UI.setCurrent(ui)
    }

    def "news surfaces are absent when the deployment has news switched off"() {
        when:
        def page = new LandingPage(newsService, false)
        def text = renderedText(page)

        then: 'the product page is still a page: pitch, features and contact are untouched'
        text.contains('Research data management that keeps up with your study')
        text.contains('What you can do with it')
        text.contains('Contact the QBiC team')

        and: 'no news surface is built, so nothing invites a reader to a page with no entries'
        !text.contains('Latest')
        !text.contains("What's new")
    }

    def "the same page keeps its news surfaces when the deployment has news"() {
        when:
        def page = new LandingPage(newsService, true)
        def text = renderedText(page)

        then: 'the hero panel and the band are both there, as before'
        text.contains('Latest')
        text.contains("What's new")
    }

    // ------------------------------------------------------------------ helpers

    private static String renderedText(component) {
        def sink = []
        collectText(component, sink)
        return sink.join(' ')
    }

    /**
     * The text of every node in the tree. RouterLinks are read as their label rather than their
     * href, because the question here is whether a surface was built, not where it points.
     */
    private static void collectText(component, List<String> sink) {
        if (component instanceof HasText) {
            try {
                sink << component.getText()
            } catch (Exception ignored) {
                // Not attached to a UI; nothing to read from this node.
            }
        }
        component.getChildren()?.each { collectText(it, sink) }
    }
}
