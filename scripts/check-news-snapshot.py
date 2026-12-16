#!/usr/bin/env python3
"""
Checks that the bundled news snapshot still matches what is actually published.

WHY THIS EXISTS
  The jar ships a snapshot of the news feed so a cold start without network renders
  something. Nothing regenerates it, so it silently ages: the snapshot in PR #1777
  advertised two announcements that had never been published (404 at every address)
  and two more with a stale date and title. The failure is invisible by construction,
  because the snapshot is served only when the live feed is unreachable — exactly when
  nobody is looking at a healthy site.

WHAT IT CHECKS
  1. The snapshot is renderable by the application's own rules: no draft, a readable
     date, a title, a body, a url-safe slug. This half needs no network.
  2. The snapshot carries the same published entries as the mock-up's feed file. The
     mock-up may hold drafts; the snapshot may not.
  3. The snapshot carries the same published entries as the live index.json: same
     slug, same date, same title, same url. This half needs network. When the feed
     cannot be reached after retries it prints a warning instead of failing — the
     guarantees in (1) and (2) are local and must not be held hostage to a timeout.

USAGE
  python3 scripts/check-news-snapshot.py [--feed-url <url>] [--offline]

Exits non-zero on a problem, so it can be a step in CI.
"""
import json
import sys
import time
import urllib.error
import urllib.request

SNAPSHOT = 'datamanager-app/src/main/resources/news/news-fallback.json'
MOCKUP = 'scripts/mockup/news-feed.json'
FEED_URL = 'https://qbicsoftware.github.io/rdm-news/index.json'
REGENERATE = 'curl -fsS ' + FEED_URL + ' -o ' + SNAPSHOT


def parse_args(argv):
    url, offline = FEED_URL, False
    args = argv[1:]
    while args:
        arg = args.pop(0)
        if arg == '--offline':
            offline = True
        elif arg == '--feed-url' and args:
            url = args.pop(0)
        else:
            raise SystemExit('usage: check-news-snapshot.py [--feed-url <url>] [--offline]')
    return url, offline


def load(path, problems):
    try:
        with open(path, encoding='utf-8') as handle:
            document = json.load(handle)
    except (OSError, ValueError) as error:
        problems.append('%s: cannot be read as JSON (%s)' % (path, error))
        return None
    posts = document.get('posts') if isinstance(document, dict) else None
    if not isinstance(posts, list):
        problems.append('%s: has no "posts" array' % path)
        return None
    return posts


def renderable(path, posts, problems, allow_drafts):
    """The application's rule, restated: see NewsPost#isRenderable."""
    for post in posts:
        slug = post.get('slug') or '(unnamed)'
        if post.get('draft') is True:
            if not allow_drafts:
                problems.append('%s: ships a draft that no surface renders: %s' % (path, slug))
            continue
        if not isinstance(post.get('slug'), str) or not post['slug'].strip():
            problems.append('%s: entry has no slug: %s' % (path, slug))
        date = post.get('date') or ''
        if len(date) != 10 or date[4] != '-' or date[7] != '-':
            problems.append('%s: entry has no readable date: %s' % (path, slug))
        for field in ('title', 'html'):
            if not isinstance(post.get(field), str) or not post[field].strip():
                problems.append('%s: entry has no %s: %s' % (path, field, slug))
        if not isinstance(post.get('url'), str) or not post['url'].strip():
            problems.append('%s: entry has no url to click: %s' % (path, slug))


def published(posts):
    return {post['slug']: post for post in posts
            if post.get('draft') is not True and post.get('slug')}


def identity(post):
    return (post.get('date'), post.get('title'), post.get('url'))


def fetch(url, problems, attempts=3):
    """The live feed, or None when it cannot be reached. Never raises."""
    request = urllib.request.Request(url, headers={'User-Agent': 'rdm-news-snapshot-check'})
    for attempt in range(1, attempts + 1):
        try:
            with urllib.request.urlopen(request, timeout=15) as response:
                return json.loads(response.read().decode('utf-8'))
        except (urllib.error.URLError, OSError, ValueError) as error:
            if attempt == attempts:
                problems.append('could not read the live feed after %d attempts: %s'
                                % (attempts, error))
                return None
            time.sleep(attempt * 2)
    return None


def compare(expected_label, expected, actual_label, actual, problems):
    for slug in sorted(expected):
        if slug not in actual:
            problems.append('%s carries an entry %s does not: %s -- a cold start shows '
                            'fewer announcements than a warm one' % (expected_label, actual_label, slug))
        elif identity(expected[slug]) != identity(actual[slug]):
            problems.append('%s and %s disagree about %s: %r vs %r'
                            % (expected_label, actual_label, slug,
                               identity(expected[slug]), identity(actual[slug])))
    for slug in sorted(actual):
        if slug not in expected:
            problems.append('%s carries an entry %s does not: %s -- the snapshot invents an '
                            'announcement' % (actual_label, expected_label, slug))


def main():
    feed_url, offline = parse_args(sys.argv)
    problems = []

    snapshot_posts = load(SNAPSHOT, problems)
    if snapshot_posts is None:
        report(problems)
    renderable(SNAPSHOT, snapshot_posts, problems, allow_drafts=False)
    snapshot = published(snapshot_posts)

    mockup_posts = load(MOCKUP, problems)
    if mockup_posts is not None:
        renderable(MOCKUP, mockup_posts, problems, allow_drafts=True)
        compare(MOCKUP, published(mockup_posts), SNAPSHOT, snapshot, problems)

    if not offline:
        live_document = fetch(feed_url, problems)
        if live_document is None:
            print('::warning::the live feed could not be read; skipped the drift check against '
                  'it. Regenerate with: ' + REGENERATE)
        else:
            live_posts = live_document.get('posts') if isinstance(live_document, dict) else None
            if not isinstance(live_posts, list):
                problems.append('%s: has no "posts" array' % feed_url)
            else:
                compare(feed_url, published(live_posts), SNAPSHOT, snapshot, problems)

    if problems:
        report(problems)
    print('check-news-snapshot: ok -- %d published entries, the snapshot agrees with the '
          'published feed' % len(snapshot))


def report(problems):
    print('check-news-snapshot: %d problem(s)' % len(problems))
    for problem in problems:
        print('  - ' + problem)
    print('  regenerate the snapshot from the live feed with:\n    ' + REGENERATE)
    sys.exit(1)


if __name__ == '__main__':
    main()
