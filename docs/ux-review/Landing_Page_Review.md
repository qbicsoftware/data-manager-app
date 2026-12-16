# Landing Page PR #1777 — Review Notes

Branch `feat/landing-page-news` @ `0bf923f`. All file paths are relative to the repository root.

---

## 1. Code issues

### C1 — `vaadin-custom.css` is no longer loaded at all — BLOCKER

`datamanager-app/frontend/themes/datamanager/styles.css` had three imports; this PR removes the
third one (`components/vaadin-custom.css`) and adds no replacement.

`components/custom.css:29` now contains a comment claiming *"vaadin-custom.css is imported by
styles.css, once, at the end of the cascade"*. That statement is false at HEAD. Nothing imports the
file, so its 14 rule blocks are dead.

They are not unused rules: the classes they target are applied in Java —
`no-chevron` (`OntologyComboboxFactory:77`), `chip-badge` (`OntologyComboboxFactory:76`,
`ExperimentalGroupInput:483`), `transparent-icons` (`ExperimentListComponent:63`),
`input-with-label` (`VariableLevelsInput:160, 411`). The global `h2` margin rule is lost too.

**Fix:** re-add the import to `styles.css` (or `custom.css`) and correct the comment. Verify the
global `h2` margin, the multi-select chevron and `vaadin-text-field.input-with-label` still render.

### C2 — `NEWS_ENABLED=false` does not disable the news — BLOCKER

`NewsServiceImpl` reads the flag only in `startRefreshing()` (`NewsServiceImpl.java:90`). The
constructor loads the bundled snapshot (`:72`), seeds the replay sink (`:75`) and calls
`startRefreshing()` (`:76`) regardless. `current()` and `feed()` return that snapshot unchanged, and
the views render whatever they return.

With the flag off, the four snapshot entries still appear on the landing page and on `/news`.

`docs/operations/news-feed.md:33` promises: *"`false` removes every news surface. The landing page
hero and `/news` render as if there were no entries."* That promise is not kept.

**Fix:** gate the snapshot load, the sink seed and the render paths on `enabled` — or delete the
flag and document that news is always on.

### C3 — The bundled snapshot ships dead canonical links — BLOCKER

In `datamanager-app/src/main/resources/news/news-fallback.json`:

- `associated-datasets` and `project-sharing` return **404** on
  `https://qbicsoftware.github.io/rdm-news/…` (checked 15 Dec 2026).
- `pinned-projects` carries date `2026-02-14`; the live feed says `2026-09-17`.
- `sample-batch-upload` carries `2025-12-08` and the title "Register a **sample batch** from one
  spreadsheet"; the live feed says `2026-02-20` and "Register **a run of samples** from one
  spreadsheet".

Every visitor on a fresh instance or an air-gapped deployment sees the stale version.

**Fix:** regenerate the snapshot from the live `index.json` and add a CI job that fails when the two
diverge.

### C4 — `slug` is not actually a required field — HIGH

`news.md:59` states: *"`slug`, `date`, `title` and `html` are required."*

`NewsPost.isRenderable()` checks `draft`, date, title and html only — not `slug`. A slug-less entry
therefore passes, appears in every list, and `NewsTeaser:60` builds its headline link from an empty
slug, so the entry has no valid target.

No test covers the unknown-slug route.

**Fix:** add a non-blank, URL-safe slug check to `isRenderable()`, plus a spec for the unknown-slug
route.

### C5 — The feed-drift check cannot run — MEDIUM

`.gitignore:96-98` ignores `scripts/news/` with the comment *"The news publisher lives in its own
repo (qbicsoftware/rdm-news). A copy here would drift from the one that actually deploys."* The
directory is absent from the checkout.

`news.md:83` still tells the reader to run `node scripts/news/check-feeds.js`, and `:114` describes
`scripts/news/build-site.js`. `scripts/mockup/run.sh:143` guards with `[ -f … ]` and silently skips
when the file is missing.

The two feed files do currently differ: `scripts/mockup/news-feed.json` has five posts including a
`draft: true` entry (`spike-published-without-a-release`) that the jar snapshot lacks.

**Fix:** either commit the scripts or move the check into CI; remove the dead `[ -f … ]` branch
either way.

### C6 — Documentation contradicts the code and itself — MEDIUM

- `news.md:133` says *"The static site does not exist yet in production"* — it exists, with two
  published posts.
- `AGENTS.md` lists `news.md` twice (lines 14 and 17).
- `LandingPage.java:44` claims *"The three newest entries are shown … one lead entry and two cards."*
  The code shows one entry (`render()` at `:283-291`). The same file's `:265` already says
  *"One entry, not three"* — two comments in one file disagree.
- The `NEWS_ENABLED` promise is also false (see C2).

**Fix:** one pass to make docs match the code. Prefer a short factual sentence over a paragraph of
rationale.

### C7 — Contact link is dead outside the landing page — MEDIUM

`LandingPageLayout:111` adds `new Anchor("#contact", "Contact")` to the masthead. The layout also
hosts login, registration, both confirmation screens, password reset and the news pages. Only
`LandingPage.java:244` creates `section.setId("contact")`, so on every other route the control does
nothing.

**Fix:** render the link only when the content is `LandingPage`, or point it at the landing route
plus the fragment.

### C8 — Smaller cleanups — LOW

`scroll-padding-top` is set on `:root` inside `landing.css:557-559`, with a comment explaining why
`scroll-behavior` is deliberately not set there. The same leak the comment refuses is accepted one
line below: the property applies to the authenticated app too. White on `#006af5` measures
**4.79:1**, not the **5.20:1** stated in `button.css:49`; the 5.72:1 hover figure beside it is
correct.

**Fix:** scope `scroll-padding-top` to the landing page and correct the number.

---

## 2. UI issues

In my opinion this is a lot of bloat for little benefit. Routing the user to the news is highly
redundant with multiple news links on the same viewport.

Is an archive with dedicated blog entries necessary? I'm unsure who would go back and reads "old
news"? I'd suggest staying with the style in the use case document and keep it as a slim
announcement/changelog snippet with the latest three entries.

### Redundancy

- **Redundant linkage.** The hero "Latest" panel links to `/news`; the "What's new" band on the same
  page links to `/news`; the masthead links to `/news`; the footer links to `/news`. The band adds
  nothing the hero panel did not already say, and its own javadoc claims it *"does not repeat it"* —
  it repeats the destination.
- **The brand appears three times on the landing page.** Hero: logo + "Data Manager" + operator
  line. Masthead: "Data Manager". Footer: the operator line again. This is exactly the fault the PR
  attempts to fix on the auth pages (*"it repeated Data Manager, which the masthead says 200px
  above"*) — it was not applied to the hero.
- **"One card" became two.** `div.css` `.card-layout` and `login-view.css`
  `vaadin-vertical-layout.login-card-width` repeat the same values (white fill, `#e2e7ee` hairline,
  `10px` radius, `0 1px 2px rgba(26,43,63,.04)` shadow, `24rem` width). The specificity reasoning is
  correct; the duplication is not.
- **Declarations that repeat themselves.** `.dm-landing-features` is set to a single column in the
  640px query (`landing.css:388`) and again inside the 600px block (`:518`). The nav-link comment
  block is duplicated at `:860` and `:871` — the second is a longer variant of the first.

### Styling and bugs

- `.dm-landing-link` (`landing.css:495-499`) is documented as *"Unused: no page emits this class"*
  and kept anyway.
- **Classes emitted with no CSS rule:** `dm-news-page-hero` (`NewsPage:58`),
  `dm-news-post-page-article` (`NewsPostPage:54`), `dm-news-teaser-summaryless` (`NewsTeaser:45`).
  `button-layout-spacing` is added in `LandingPageLayout:139` and defined in no stylesheet.
- **Touch targets.** `.dm-landing-button` (`landing.css:278-301`) is `8px` vertical padding with no
  `min-height` — roughly 39–42px tall. The use case document (AC6, and WCAG 2.1 AA) asks for
  44×44. The auth cards already do this correctly at `2.75rem` (`div.css:158`,
  `login-view.css:54`).
- **Header does not collapse.** Four controls sit in one Horizontal Layout
  (`LandingPageLayout:138`) with no breakpoint. `landing.css` has three media queries (640/900/600px)
  and none touches the masthead row. Use case AC5 is unmet, and the UT lockup the document requires
  in the header (AC2) is in the hero instead.
- **Accessibility gaps.** No `aria-live` region in the landing or auth views (the document asks for
  one on form swaps, confirmation and the contact form). Decorative logos are not aria hidden.
  Error states rely on color in several auth views.
- **Comment density.** `landing.css` is 62% comments (23,480 of 37,870 characters). The rationale is
  good, but it is the fourth copy of the same story — commit message, PR body, doc, CSS. Keep the
  "why this line is odd" notes; move the narrative to the commit.

---

## 3. The news announcement text

Does the news section need to be a separate blog entry? Small changes and bigger features would need
a dedicated documentation writer who slims the actual benefit down to a quick-glance overview with a
link to the documentation or GitHub release — depending on whether it is a technical feature or one
within the application. AI generated text is not the solution: either we care about it or we leave
it out. I included an example MFA text which was manually curated to showcase a possible style
showcase:

> **Data Manager introduces two-factor authentication**
>
> The Data Manager is rolling out two-factor authentication to better protect your research data.
> Once it is live, you will be guided to set up an authenticator app of your choice, generating a
> one-time code to use alongside your password. This change follows the heightened security
> awareness after the cyberattack on the University of Tübingen.

### Issues

- **The text itself is AI generated with a lot of filler text,** e.g: "A search you repeat daily is
  not a feature; it is a chore with a keyboard." and "every retyped column is a place to introduce a
  mistake."
- **The AI likes to embellish and generate slop without intention.** The two live entries are 230
  and 290 words, four sections each (Six projects / Pinning / When a project moves out of reach /
  Where to find it). A product announcement should be at most one screen with a linkage to the
  documentation entry. (If available) See MFA example for a style alternative.
- **The template is applied inconsistently.** "Where to find it" appears in both live entries but in
  only one of the four bundled ones. The jar and the site also disagree on titles and dates (see
  C3), so the same feature is announced two ways.
- **Metaphors are unnecessary.** Keep the information to the point even if it sounds boring. The
  announcement should be understandable in at most two sentences. AI negative example: "…so it
  works as a shelf rather than as part of the results."

### Before / after

**Current (live)**

> The project list has grown long enough that finding the same three projects every morning became
> work. A search you repeat daily is not a feature; it is a chore with a keyboard.
>
> **Six projects, one row**
> Pin up to six projects and they appear as a row above the list, most recently pinned first. The
> row is yours alone…
>
> **Pinning and unpinning**
> Every project card has a menu in its top-right corner…
>
> **When a project moves out of reach**
> If you lose access to a project you pinned…
>
> **Where to find it**
> Open Projects and look above the list controls.

**Proposed**

> Pin up to six projects for your workspace. You can find the feature in the row above the project
> list allowing you to pin up to 6 projects for easier access and management (Link Documentation)

---

## 4. Where does the use case document go from here?

Of the 17 user stories this PR covers about four: the news feed (US3, differently), the
redirect-based sign-in path (US4, partly), a feature grid with different content (US13, roughly),
and the pre-existing developer links (US16). US2, US12, US14, US15 and US17 — hero illustration,
metrics, partners, clusters, contact form — are not here.

The big question remains whether the use case document is necessary at all since the output greatly
differs from the proposed solution.
