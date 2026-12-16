package life.qbic.datamanager.news

import java.time.Duration
import spock.lang.Specification

/**
 * The switch that turns the news off, and what it actually turns off.
 * <p>
 * {@code NEWS_ENABLED=false} used to be read in one place only -- the fetch scheduler -- while the
 * constructor loaded the bundled snapshot regardless. Every render path therefore still had entries
 * to show, on the landing page and on {@code /news}, so the documented promise ("removes every news
 * surface") was false and nothing on the page said so. These specs pin the flag to what a reader
 * sees rather than to whether a timer starts.
 */
class NewsServiceImplSpec extends Specification {

    static final Duration NO_DELAY = Duration.ZERO
    static final Duration INTERVAL = Duration.ofHours(1)

    def "a disabled service serves an empty feed"() {
        when: 'the flag is off and no feed URL is configured'
        def service = new NewsServiceImpl('', NO_DELAY, INTERVAL, false)

        then: 'there is nothing to render, on any path'
        service.current().isEmpty()

        and: 'a subscriber is answered immediately with the same empty feed'
        service.feed().blockFirst().isEmpty()
    }

    def "the flag decides whether an announcement is served at all"() {
        given: 'two services that differ only in the flag'
        def enabled = new NewsServiceImpl('', NO_DELAY, INTERVAL, true)
        def disabled = new NewsServiceImpl('', NO_DELAY, INTERVAL, false)

        expect: 'the bundled snapshot ships entries, so the comparison below cannot pass vacuously'
        !enabled.current().isEmpty()

        and: 'switching the flag off takes them away, which is the whole point of the switch'
        disabled.current().isEmpty()
    }

    def "an enabled service with no feed URL serves the bundled snapshot"() {
        when: 'the deployment has news but no URL to fetch it from, which is a supported mode'
        def service = new NewsServiceImpl('', NO_DELAY, INTERVAL, true)

        then: 'the snapshot on the classpath is served, and it is what the sink replays'
        !service.current().isEmpty()
        service.feed().blockFirst() == service.current()
    }

    def "the empty feed is not a snapshot with the entries filtered out"() {
        when: 'news is off'
        def disabled = new NewsServiceImpl('', NO_DELAY, INTERVAL, false)

        then: 'not a single slug survives, not even as a draft or an unrenderable entry'
        disabled.current().posts().isEmpty()

        and: 'the newest-entry lookup every view uses finds nothing'
        disabled.current().latest().isEmpty()
    }
}
