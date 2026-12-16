package life.qbic.datamanager.news

import spock.lang.Specification

/**
 * The parser is the only place that decides what reaches a page, so the cases that
 * matter are the ones where a feed is damaged but the application must keep working.
 *
 * @since 1.20.5
 */
class NewsFeedSpec extends Specification {

  static NewsPost post(String slug, String date) {
    new NewsPost(slug, date, "1.20", "Title " + slug, "Summary", "<p>body</p>", "https://example.com/" + slug)
  }

  def "the feed is ordered newest first"() {
    when:
    def feed = new NewsFeed([post("b", "2026-02-14"), post("a", "2026-01-01"), post("c", "2026-03-01")])

    then:
    feed.posts()*.slug() == ["c", "b", "a"]
    feed.latest().get().slug() == "c"
  }

  def "an unrenderable entry is dropped, not shown half-empty"() {
    given:
    def noBody = new NewsPost("x", "2026-01-01", "", "Title", "s", "", "")
    def noDate = new NewsPost("y", "not-a-date", "", "Title", "s", "<p>b</p>", "")

    when:
    def feed = new NewsFeed([noBody, noDate, post("ok", "2026-01-01")])

    then:
    feed.posts()*.slug() == ["ok"]
  }

  def "a draft is invisible in every render path"() {
    given:
    def draft = new NewsPost("later", "2026-12-01", "", "Not yet", "s", "<p>b</p>", "", true)

    when:
    def feed = new NewsFeed([draft, post("live", "2026-01-01")])

    then:
    feed.posts()*.slug() == ["live"]
    feed.latest().get().slug() == "live"
  }

  def "a null or empty feed is empty rather than throwing"() {
    expect:
    new NewsFeed(null).isEmpty()
    new NewsFeed([]).isEmpty()
    NewsFeed.empty().isEmpty()
    new NewsFeed(null).latest().isEmpty()
  }

  def "one release can carry more than one entry without either disappearing"() {
    when:
    def feed = new NewsFeed([
        new NewsPost("a", "2026-01-27", "1.19", "A", "s", "<p>b</p>", ""),
        new NewsPost("b", "2026-01-12", "1.19", "B", "s", "<p>b</p>", ""),
    ])

    then:
    feed.posts().size() == 2
    feed.posts()*.release().unique() == ["1.19"]
  }

  def "an unparseable date is reported as null and formatted as an empty string"() {
    expect:
    new NewsPost("x", "14.02.2026", "", "T", "s", "<p>b</p>", "").publishedOn() == null
    new NewsPost("x", "14.02.2026", "", "T", "s", "<p>b</p>", "").formattedDate() == ""
  }

  def "a valid date is written for a reader, not for a machine"() {
    expect:
    new NewsPost("x", "2026-02-14", "", "T", "s", "<p>b</p>", "").formattedDate() == "14 February 2026"
  }
}
