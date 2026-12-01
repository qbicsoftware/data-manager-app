package life.qbic.datamanager.news

import spock.lang.Specification

/**
 * The allow-list is the only thing standing between author-written markup and our
 * domain, so each case here is an attack that must not survive.
 *
 * @since 1.20.5
 */
class NewsHtmlSanitizerSpec extends Specification {

  def "a script element does not survive"() {
    when:
    def clean = NewsHtmlSanitizer.sanitize('<p>ok</p><script>alert(1)</script>')

    then:
    !clean.toLowerCase().contains('<script')
    !clean.contains('alert(1)')
    clean.startsWith('<div>')
    clean.endsWith('</div>')
  }

  def "an event handler attribute does not survive"() {
    when:
    def clean = NewsHtmlSanitizer.sanitize('<img src="https://example.com/a.png" onerror="alert(1)">')

    then:
    !clean.toLowerCase().contains('onerror')
  }

  def "a javascript: href does not survive"() {
    when:
    def clean = NewsHtmlSanitizer.sanitize('<a href="javascript:alert(1)">click</a>')

    then:
    !clean.toLowerCase().contains('javascript:')
  }

  def "an iframe or inline style does not survive"() {
    when:
    def clean = NewsHtmlSanitizer.sanitize(
        '<iframe src="https://example.com"></iframe><p style="position:fixed">x</p>')

    then:
    !clean.toLowerCase().contains('<iframe')
    !clean.contains('position:fixed')
  }

  def "external links are forced to carry rel=noopener"() {
    when:
    def clean = NewsHtmlSanitizer.sanitize('<a href="https://example.com">out</a>')

    then:
    clean.contains('rel="noopener noreferrer"')
  }

  def "markup an author legitimately needs is kept"() {
    given:
    def body = '<h2>Where to find it</h2><p>Open <code>Projects</code>.</p>' +
        '<ul><li>one</li></ul><blockquote>q</blockquote>'

    when:
    def clean = NewsHtmlSanitizer.sanitize(body)

    then:
    clean.contains('<h2>')
    clean.contains('<code>')
    clean.contains('<li>')
    clean.contains('<blockquote>')
  }

  def "the result always has exactly one root element, which Vaadin Html requires"() {
    expect:
    NewsHtmlSanitizer.sanitize('<p>a</p><p>b</p>').startsWith('<div>')
    NewsHtmlSanitizer.sanitize('') == ''
    NewsHtmlSanitizer.sanitize(null) == ''
    NewsHtmlSanitizer.sanitize('   ') == ''
  }
}
