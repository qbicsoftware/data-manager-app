# News feed (landing page) and the published news site

**Nothing here is a schema change.** There is no migration script, no table, and
nothing to apply in order. This is in `docs/` rather than `docs/migrations/`
because a migration guide is read as an ordered list of DDL to apply; a feed URL
is a configuration value with a degraded mode, and putting it in a migration
would suggest it is one-way and mandatory. It is neither.

## Two deployments, one contract

| | What it is | Where |
|---|---|---|
| **The feed** | `index.json`, generated from a content repository | https://qbicsoftware.github.io/rdm-news/index.json |
| **The news site** | one HTML page per entry, plus a 1200×630 preview card each | https://qbicsoftware.github.io/rdm-news/ |
| **The snapshot** | the same entries bundled in the jar | `news/news-fallback.json` |

Publishing an announcement is a merge in
[`qbicsoftware/rdm-news`](https://github.com/qbicsoftware/rdm-news). It does not
need a release, a deployment or a restart here: the application re-reads the feed
on `news.refresh-interval`.

## Configuration

```properties
news.enabled=${NEWS_ENABLED:true}
news.feed.url=${NEWS_FEED_URL:}
news.initial-delay=${NEWS_INITIAL_DELAY:0s}
news.refresh-interval=${NEWS_REFRESH_INTERVAL:1h}
```

| Variable | Default | Meaning |
|---|---|---|
| `NEWS_ENABLED` | `true` | `false` removes every news surface: the landing page's hero panel and "What's new" band, the masthead and footer links, and `/news` itself render as if no entry existed. Neither the bundled snapshot nor the remote feed is read |
| `NEWS_FEED_URL` | *(empty)* | Absolute URL of the generated `index.json`. **Empty is a supported mode** — see below |
| `NEWS_INITIAL_DELAY` | `0s` | Delay before the first fetch |
| `NEWS_REFRESH_INTERVAL` | `1h` | How often to re-read the feed |

### Set this in production

```
NEWS_FEED_URL=https://qbicsoftware.github.io/rdm-news/index.json
```

Nothing else is required. The URL is public, needs no credentials, and is
fetched server-side, so the application server needs outbound HTTPS to
`qbicsoftware.github.io`.

> **Do not point this at the application's own origin.** `/news` is a Vaadin
> route: it serves a bootstrap shell whose DOM is built in the browser, not HTML.
> Pointing the feed at the app would make the application fetch a page it cannot
> parse. The feed lives on the static site for exactly this reason.

## Running without the feed

With `NEWS_FEED_URL` empty — which is the default, and what an air-gapped
instance does — the application serves the snapshot bundled in the jar. The news
pages render normally; they are simply as current as the release.

The fallback order is snapshot → remote feed → last successful fetch in memory.
A visitor never learns which they are looking at: a feed outage is a log line, not
a banner and not an empty page. **A deployment that never sets
`NEWS_FEED_URL` is not broken** — it is a supported configuration, and the way a
network-isolated instance is expected to run.

## What to verify after setting it

1. Fetch the feed from the application server, not from your laptop — this is the
   machine whose egress matters:

   ```sh
   curl -sS -o /dev/null -w '%{http_code}\n' https://qbicsoftware.github.io/rdm-news/index.json
   ```

   `200` expected. Anything else and the app will log a fetch failure and keep
   serving the snapshot, which looks identical to a slow publish.

2. Open the landing page signed out. The newest entry should appear in the hero.

3. Open `/news`. Every entry in the feed should be listed, newest first.

4. Open one entry's *"Published at"* link. It must reach the static site without
   a login — that link is the canonical address, and it is what a chat client
   unfurls.

## Troubleshooting

| Symptom | Cause |
|---|---|
| Only old entries, log shows a fetch failure | `NEWS_FEED_URL` unset, wrong, or egress blocked. The snapshot is being served |
| A newly merged announcement is missing | the refresh interval has not elapsed (`1h` by default); a restart forces a fetch |
| Landing page has no news panel at all | `NEWS_ENABLED=false` — expected, and the masthead and footer links are gone too |
| Hero panel says "No news yet" | the feed and the bundled snapshot are both empty. `/news` says the same |
| Entry missing from `/news` but present in the feed file | the entry is malformed and was dropped — check the application log for the entry's slug. `slug`, `date`, `title` and `html` are required |
| "Published at" link 404s | the entry's `url` points somewhere the site does not publish. The feed is generated, so this means a stale local feed rather than a site fault |

## Where the published address is written down

`site.json` in the content repository. Every canonical link, `og:url`, sitemap
entry and the `url` inside the generated feed is derived from `baseUrl` there.

**Moving the site means three coordinated changes**, in this order:

1. `site.json` in `qbicsoftware/rdm-news` — rebuilds every address;
2. GitHub Pages settings for that repository — the branch and path being served;
3. `NEWS_FEED_URL` here, in the deployed environment.

Do them in that order: the app reads whatever URL it is given, so changing the
app first means it fetches an address that does not exist yet and silently falls
back to the snapshot.

Changing the address also invalidates every link-preview card already cached by a
chat client or a search result. That is recoverable but slow, and it is why
`baseUrl` must be the address actually shared rather than a placeholder.

## Why a static site exists at all

This section is here because the next person will ask why the news is published
outside the application, and the answer is not "because it was easier".

A Vaadin route serves no HTML. The document the server returns is a bootstrap
shell and the DOM is built in the browser, so a crawler sees no title, no
description and no image. A permalink into the application can therefore never
unfurl, no matter how the view is written.

The static site exists so the address people share is one a crawler can read. The
application keeps rendering the same feed for people who are already there.
