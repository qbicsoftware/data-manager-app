# AGENTS.md

Orientation for AI agents working in this repository: where the authoritative
rules live, and what this project does differently from a generic Java codebase.

## Where the rules live

Read the source rather than a summary.

| Topic | Source |
|---|---|
| Exception handling | [`ExceptionHandling.md`](ExceptionHandling.md) |
| Service API patterns (Mono/Flux, request/response) | [`service_api.md`](service_api.md) |
| The news feed: format, sanitising, link previews | [`news.md`](news.md) |
| UI dialog and component composition | [`datamanager-app/front-end-components.md`](datamanager-app/front-end-components.md) |
| Configuration reference | `README.md`, `datamanager-app/src/main/resources/application.properties` |
| The news feed: format, sanitising, link previews | [`news.md`](news.md) |
| News feed configuration and the published site (operators) | [`docs/operations/news-feed.md`](docs/operations/news-feed.md) |
| Issue templates | `.github/ISSUE_TEMPLATE/` |

## Codebase shape

Maven multi-module, Java 21, package root `life.qbic`. Domain-Driven Design with
explicit bounded contexts:

- `identity` — users, tokens, password policy
- `project-management` — projects, experiments, samples, measurements, batches
- `finances` — offers and purchases
- `user-groups` — group membership and group SIDs

Each context splits into `domain` (aggregates, value objects, domain events),
`application` (use-case services), and a sibling `*-infrastructure` module (JPA,
external connectors). `datamanager-app` is the composition root and holds the
Vaadin views.

- **Cross-context calls go through the `*-api` modules** (`identity-api`,
  `finances-api`, `user-groups-api`). Do not reach into another context's domain
  model.
- **Dependency versions live in `datamanager-bom/pom.xml`.** Child modules carry
  no `<version>` tags.

## Running it

To look at a screen, use the mock-up:

```sh
./scripts/mockup/run.sh        # http://localhost:48013, already authenticated
./scripts/mockup/run.sh --stop
```

It needs no MariaDB, Artemis, SMTP or vault. Read
[`scripts/mockup/README.md`](scripts/mockup/README.md) before editing
`Fixtures.java` — breaking certain fixture invariants yields a 500 that looks
like an application bug.

The full application:

```sh
./mvnw spring-boot:run -pl datamanager-app -Pdevelopment   # mocks OpenBIS, TIB, ROR
./mvnw clean verify                                        # what CI runs
./mvnw clean package -Pproduction                          # release build
```

## Working on the frontend

Two launchers, and the choice between them is the difference between a 4-second
loop and a 3-minute one.

| Launcher | Mode | Theme from | Use for |
|---|---|---|---|
| `./scripts/mockup/run.sh` | jar, `productionMode=true` | inside the jar | rehearsing the deployed artifact, screenshots, route checks |
| `./scripts/mockup/dev.sh` | Maven, `productionMode=false` | `frontend/` on disk | any frontend work: CSS by HMR, Java by restart-on-save |

**Start with `dev.sh` when touching a stylesheet.** Editing a CSS file then
shows up in the open page within a few seconds. Under `run.sh` the same edit
needs `build-frontend`, a new jar and a full application start, because the
compiled theme lives inside the jar. There is no middle path: `process-classes`
copies class files only, and the theme in production mode exists solely as
Vite's output under `META-INF/VAADIN/webapp/VAADIN/build/generated-*.css`.

### Why `dev.sh` exists and cannot be a `java -jar` flag

`vaadin-spring` declares `vaadin-dev-server` at **`provided`** scope, so a Spring
Boot jar never contains it, and the same jar with `productionMode=false` dies at
start-up with `'vaadin-dev-server' not found`. `spring-boot:run` builds its
classpath from Maven scopes, so `provided` is present. The dependency is declared
in the `development` profile of `datamanager-app/pom.xml` for exactly this.

Two flags in `dev.sh` are not optional and are easy to lose:

- `-Dvaadin.themeComponentStyles=true` — Vaadin 25 gates per-component styles
  behind this. Without it the log lists every file in
  `components/` and drops them, and the page renders with Lumo defaults.
- `-Dvaadin.home=$WORK/vaadin` — Vaadin insists on a writable `~/.vaadin`. **Never
  use `-Duser.home` for this**: it also redirects Maven's local repository, which
  makes every artifact installed in `~/.m2` invisible and surfaces as "has not
  been downloaded from it before" for a jar that is right there.

### The environment is shared, do not copy it

`scripts/mockup/env.sh` holds the whole environment — vault, broker, mail, session
cookie, news feed, and the H2 datasource properties — and both launchers source
it. This is not tidiness: when each launcher carried its own copy it diverged
three times in one session, and each divergence cost a start-up cycle to find.

Two of those failures are worth recognising by sight:

- `Wrong user name or password [28000-252]` — the datasource credentials were
  missing, so the app fell back to its MariaDB user.
- `Entry of password for keystore was to low: 17.65 (min: 100.000000)` — the vault
  enforces a 100-bit entropy floor on the keystore password. It has no development
  bypass, by design.

### Do not rebuild a jar under a running instance

A JVM started with `java -jar` reads classes from that jar lazily. Replacing the
file while it runs leaves a truncated central directory, and every request then
fails with `EOFException` in `ZipContent.loadZipCentralDirectoryFileHeaderRecord`.
Run `run.sh --stop` **before** rebuilding. A process that outlives its work
directory also holds the H2 lock, and the next start reports
`Database may be already in use` — which reads like a database fault and is not.

### Giving each agent its own instance

`run.sh` and `dev.sh` both take a work directory and a port from the environment,
so two sessions never share a database:

```sh
DM_MOCKUP_WORK=/tmp/mine DM_MOCKUP_PORT=48043 DM_MOCKUP_APP_PORT=48044 \
  ./scripts/mockup/run.sh --detach

DM_DEV_WORK=/tmp/mine DM_DEV_APP_PORT=48044 ./scripts/mockup/dev.sh
```

Without this, two sessions open the same `.mockup/db-fin.mv.db` and whichever
starts second dies on the lock. `run.sh --stop` also only stops what its own work
directory recorded, so a JVM started under another work dir keeps running and
keeps the port — appearing later as "bound by a socket whose process is gone".
`netstat -anv | grep LISTEN` names the owner; `lsof` does not, because Tomcat
binds an IPv6 socket.

## Conventions

- **Tests are Spock specs.** ~236 `*Spec.groovy` against 7 `*Test.java`. Surefire
  runs only `**/*Spec.class` and `**/*Test.class`; a test named otherwise never
  executes. Do not use `@SpringBootTest` for domain or application unit tests.
- **No swallowed exceptions, no log-and-rethrow, no exceptions as control flow.**
  Return `Result` from `application-commons` for expected failures.
- **Views must not import domain model classes.** Go through the application layer.
- **`ddl-auto` defaults to `none`.** `sql/complete-schema.sql` is authoritative.
- **Conventional Commits**, optional scope: `fix(mockup): …`. Branches:
  `feature/*`, `fix/*`, `chore/*`, `docs/*`, `refactor/*`.

## Ask a human first

- Adding or removing a Maven module.
- Changing the database schema in `sql/complete-schema.sql`.
- Spring Security config, the vault/keystore, or OAuth2 providers.
- Artemis topic names or JMS consumer configuration.
- The RO-Crate export format.
