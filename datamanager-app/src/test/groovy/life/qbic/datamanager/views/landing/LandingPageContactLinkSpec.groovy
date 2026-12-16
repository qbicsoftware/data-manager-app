package life.qbic.datamanager.views.landing

import com.vaadin.flow.component.UI
import com.vaadin.flow.component.internal.UIInternals
import com.vaadin.flow.router.BeforeEnterEvent
import com.vaadin.flow.router.Location
import com.vaadin.flow.router.NavigationTrigger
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
 * The masthead's "Contact" control, followed from a page that is not the landing page.
 * <p>
 * The defect this pins was invisible in the markup: the anchor was {@code href="#contact"}, which a
 * browser resolves against the page the reader is on. The layout serves eleven routes, so from
 * {@code /news} the click set a fragment on a page without a {@code #contact} element and the
 * control did nothing at all.
 * <p>
 * A fragment cannot be the fix either. It is never transmitted to the server, so the landing page
 * can never learn that it should scroll, and Vaadin builds the DOM after the initial load, so the
 * browser has no element to jump to. The contract is a query parameter plus an explicit scroll, and
 * it is asserted here rather than assumed: reverting the href to a fragment re-breaks the feature
 * without breaking the build.
 */
class LandingPageContactLinkSpec extends Specification {

    NewsService newsService

    def setup() {
        newsService = Stub(NewsService) {
            current() >> NewsFeed.empty()
            feed() >> Flux.empty()
        }
        def registry = Stub(RouteRegistry)
        registry.getTargetUrl(_, _ as RouteParameters) >> Optional.of('')
        VaadinService service = Stub(VaadinService)
        service.getRouter() >> new Router(registry)
        service.getContext() >> null
        VaadinService.setCurrent(service)

        // The hero's university mark resolves its URI through the current UI's resource registry, so
        // the page cannot be constructed without this chain. Same setup as LandingPageNewsSurfacesSpec.
        StreamResourceRegistry resources = Stub(StreamResourceRegistry)
        resources.getURI(_) >> 'vaadin/webresource/logo.svg'
        VaadinSession session = Stub(VaadinSession)
        session.getResourceRegistry() >> resources
        UI ui = Stub(UI)
        UIInternals internals = Stub(UIInternals, constructorArgs: [ui])
        internals.getSession() >> session
        ui.getInternals() >> internals
        UI.setCurrent(ui)
    }

    def "the masthead link asks for the contact band instead of naming a fragment"() {
        expect: 'the landing route at the context root keeps the slash and names the parameter'
        LandingPageLayout.contactHref('', '') == '/?contact=1'

        and: 'a route the registry reports is appended under the context path'
        LandingPageLayout.contactHref('', 'home') == '/home/?contact=1'
        LandingPageLayout.contactHref('/prefix', 'home') == '/prefix/home/?contact=1'
        LandingPageLayout.contactHref('/prefix', '') == '/prefix/?contact=1'

        and: 'never a bare query, which would address whatever page the reader is already on'
        // This is the defect in its original form: "?contact=1" from /news stays on /news, where the
        // contact band does not exist. Every form above is absolute from the context path.
        !LandingPageLayout.contactHref('', '').startsWith('?')
        !LandingPageLayout.contactHref('', 'home').startsWith('?')

        and: 'never a fragment, which cannot address a different page at all'
        !LandingPageLayout.contactHref('', '').startsWith('#')
        !LandingPageLayout.contactHref('', 'home').startsWith('#')
    }

    def "the landing page owes a jump to the contact band when the link asked for one"() {
        given: 'a page reached through the Contact link, so the parameter is present'
        def page = new LandingPage(newsService, true)

        when:
        page.beforeEnter(eventFor('?contact=1'))

        then: 'the page records that it must scroll once its elements exist'
        page.isContactScrollPending()
    }

    def "the jump is made once, not on every later navigation"() {
        given:
        def page = new LandingPage(newsService, true)
        page.beforeEnter(eventFor('?contact=1'))

        when: 'navigation completes, which is when a scroll can actually run'
        page.afterNavigation(null)

        then: 'the request was consumed'
        !page.isContactScrollPending()

        when: 'the same instance completes a later navigation, as a @UIScope view does'
        page.afterNavigation(null)

        then: 'nothing is owed, so a reader who has since scrolled away is not dragged back'
        !page.isContactScrollPending()
    }

    def "an ordinary visit owes no jump"() {
        given:
        def page = new LandingPage(newsService, true)

        when: 'the landing page is opened without the parameter'
        page.beforeEnter(eventFor(''))

        then: 'the reader stays at the hero they arrived to read'
        !page.isContactScrollPending()
    }

    // ------------------------------------------------------------------ helpers

    private BeforeEnterEvent eventFor(String location) {
        def registry = Stub(RouteRegistry)
        registry.getTargetUrl(_, _ as RouteParameters) >> Optional.of('')
        new BeforeEnterEvent(new Router(registry), NavigationTrigger.PROGRAMMATIC,
                new Location(location), LandingPage, RouteParameters.empty(), UI.getCurrent(),
                List.of())
    }
}
