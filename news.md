# The news feed

How announcements reach the landing page, and what to know before changing it.
This is a feature manual; [`AGENTS.md`](AGENTS.md) is the orientation.

## The shape

`/news` lists the entries, `/news/<slug>` is one entry, and the landing page
shows the newest one in its hero. All three are Vaadin routes in
`life.qbic.datamanager.views.landing`.

The content is **not** in the database and **not** in this repository's release
cycle. It is a JSON feed fetched at start-up and then on an interval, so
publishing an announcement is editing content — no build, no release, no
deployment. `NewsServiceImpl` falls back in this order:

1. the bundled snapshot on the classpath, so a cold start without network still
   renders something;
2. the remote feed, fetched at start-up and every `news.refresh-interval`;
3. whatever was fetched last, kept in memory, when a later refresh fails.

A visitor never learns which of the three they are looking at. A feed outage is a
log line, not a banner and not an empty page.

## Configuration

```properties
news.enabled=true
news.feed.url=${NEWS_FEED_URL:}
news.initial-delay=0s
news.refresh-interval=1h
```

`news.enabled=false` means there is no news: no entry is served (neither the
snapshot nor the feed is read), and the landing page, the masthead and the footer
build no news surface at all. It is a deployment decision, not an outage mode —
see [`docs/operations/news-feed.md`](docs/operations/news-feed.md).

With no `news.feed.url` the application serves the bundled snapshot and says so in
the log. In the mock-up, `run.sh` starts `scripts/mockup/feed-server.js` on port
48099 and passes `NEWS_FEED_URL` plus a 30-second refresh interval, so editing
`scripts/mockup/news-feed.json` appears in the browser on the next poll.

## The feed format

```json
{
  "posts": [
    {
      "slug": "pinned-projects",
      "date": "2026-02-14",
      "release": "1.20",
      "category": "Projects",
      "title": "Pin the projects you work on every day",
      "summary": "Six projects, one row, no search.",
      "url": "https://qbicsoftware.github.io/rdm-news/pinned-projects/",
      "html": "<p>...</p>",
      "draft": false
    }
  ]
}
```

`slug`, `date`, `title` and `html` are required; an entry missing any of them is
dropped with a warning rather than shown half-empty. `date` is ISO-8601.

- `summary` is plain text and is what a card shows. Without it a card is a bare
  title, and `check-feeds.js` warns.
- `category` is the subject a browsing reader cares about (`Projects`,
  `Data and repositories`, `Collaboration`). It is **not** the version: a release
  number organises the page around our unit of work, not the reader's.
- `release` is provenance only. It appears on an entry's own page as
  *"First available in version 1.20"*, which is what support needs, and nowhere
  else.
- `draft: true` keeps an entry out of every render path, including the static
  site. It is legal while authoring and an error in the bundled snapshot.
- `url` is the canonical location — the address that unfurls in a chat. It must
  not point at `example.invalid` or localhost; `check-feeds.js` rejects that.

## Authority: two files must agree

| File | What it is |
|---|---|
| `scripts/mockup/news-feed.json` | what the mock-up serves; the file you edit to test a change live |
| `datamanager-app/src/main/resources/news/news-fallback.json` | bundled in the jar; served when the feed is unreachable or before the first refresh |

The snapshot is a copy of the published `index.json`, not a separate document:

```sh
curl -fsS https://qbicsoftware.github.io/rdm-news/index.json \
  -o datamanager-app/src/main/resources/news/news-fallback.json
```

```sh
python3 scripts/check-news-snapshot.py
```

fails when the snapshot and the mock-up file disagree, when an entry in either file
cannot render, when the bundled snapshot carries a draft, or when the snapshot and
the live `index.json` disagree about a slug, date, title or url. `.github/workflows/news-feed-drift.yml`
runs it on every pull request and weekly, because the snapshot ages when the news is
published, not when this repository changes.

```sh
node scripts/news/check-feeds.js
```

is the content repository's own check of the same two files, with the static-site
rules added. `run.sh` runs it and warns, but still starts:
the mock-up is for looking at, not for gating. A drift here is silent by
construction, because the bundled snapshot is visible only for the first refresh
interval or during an outage.

## Bodies are untrusted HTML

The feed is authored outside this release cycle, so its markup is input from
outside the build. It is cleaned twice: once on ingest by `NewsHtmlSanitizer`,
again by Vaadin's `Html` component, which is given the same allow-list.

The allow-list is deliberately narrow — headings, paragraphs, lists, quotes,
code, tables, figures, links, images — and excludes everything that carries
behaviour: `script`, `iframe`, `style`, event-handler attributes and inline
styles. External links are forced to `rel="noopener noreferrer"`.

`NewsHtmlSanitizerSpec` asserts that `<script>`, `onerror=`, `javascript:` hrefs,
`<iframe>` and inline `style` do not survive, and that legitimate author markup
does. **Do not widen the allow-list without extending that spec.**

## Link previews, and why there is a static site

A Vaadin route serves no HTML: the document the server returns is a bootstrap
shell and the DOM is built in the browser. A crawler therefore sees no title, no
description and no image, so a permalink to an announcement can never unfurl.

`scripts/news/build-site.js` renders the same feed into a static site — one page
per entry, `index.json`, `sitemap.xml`, `robots.txt` and a 1200×630 preview image
per entry — which is published on a static host. The static host owns the address
that gets shared; the application keeps rendering the feed for people.

```sh
node scripts/news/build-site.js \
  --feed scripts/mockup/news-feed.json \
  --out dist \
  --base-url https://qbicsoftware.github.io/rdm-news \
  --strict
```

`--strict` refuses a placeholder base URL (a card pointing at one is cached by the
crawler and cannot be taken back), a duplicate slug, an unsafe slug, or an entry
whose card would be a bare title. It also needs an SVG renderer (`rsvg-convert` or
`magick`) for the preview images: every major crawler rejects an SVG `og:image`,
so a missing renderer means every card unfurls as a line of text.

The static site does not exist yet in production: `qbicsoftware/rdm-news`
has to be created and a workflow has to run the build on push. Until then
`NEWS_FEED_URL` stays unset and the application serves the bundled snapshot.

## Reaching the news from inside the app

The news pages use `LandingPageLayout`, which renders the signed-out header
(`Register`/`Login`), and they reroute authenticated visitors to the project list.
Deliberately so: showing a logged-in user a marketing header looks like a session
loss. The way in from inside the app is the footer link under **Resources**.

Making news a first-class destination for signed-in users means giving it a layout
that renders the authenticated shell — not a nav tab, because the top navigation
is shared with layouts that have no `UserMainLayout` ancestor. That is a larger
change than it looks and was deliberately not attempted.

## Tests

```sh
./mvnw -pl datamanager-app -Dtest='NewsHtmlSanitizerSpec,NewsFeedSpec' test
```

`NewsFeedSpec` covers newest-first ordering, dropping unrenderable entries, drafts
being invisible to `latest()` and to the list, null and empty feeds, one release
carrying two entries, and date formatting.
