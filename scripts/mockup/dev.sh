#!/usr/bin/env bash
# Start the Data Manager for frontend work, with Vaadin's dev server running.
#
# WHAT THIS IS FOR
#   scripts/mockup/run.sh rehearses the deployed artifact: it builds a jar, runs it with
#   vaadin.productionMode=true, and serves the theme from inside that jar. Correct for a
#   rehearsal, and wrong for iterating: every stylesheet change costs a full build-frontend
#   plus a ~100s application start, because the compiled theme lives in the jar.
#
#   This starts the same application through Maven, with productionMode off. Vaadin then
#   runs Vite beside the app: CSS changes reach the open page by HMR, Java changes restart
#   the app server. No jar, no build-frontend, no restart of anything by hand.
#
# WHY MAVEN AND NOT java -jar
#   vaadin-spring declares vaadin-dev-server at *provided* scope, so a Spring Boot jar never
#   contains it. `java -jar ... -Dvaadin.productionMode=false` fails at start-up with
#   "'vaadin-dev-server' not found". spring-boot:run builds its classpath from Maven scopes,
#   so provided is present and the dev server is found. The dependency is declared in the
#   `development` profile of datamanager-app/pom.xml for that reason.
#
# WHAT IT REUSES
#   The environment block from run.sh -- H2 datasources, embedded Artemis, the vault, mail,
#   the news feed. Those are what make the application startable without MariaDB, a broker,
#   SMTP or a real vault, and they are not optional.
#
# USAGE
#   ./scripts/mockup/dev.sh              # foreground; Ctrl-C stops it
#   ./scripts/mockup/dev.sh --detach     # leave it running (log in $WORK/dev.log)
#   ./scripts/mockup/dev.sh --stop       # stop a detached instance
#
#   DM_DEV_WORK      work directory, default /tmp/dmspike/workdev
#   DM_DEV_APP_PORT  application port, default 48014
set -euo pipefail

REPO=$(cd "$(dirname "$0")/../.." && pwd)
WORK=${DM_DEV_WORK:-/tmp/dmspike/workdev}
APP_PORT=${DM_DEV_APP_PORT:-48014}
LOG="$WORK/dev.log"
PIDFILE="$WORK/dev.pid"

DETACH=0
for arg in "$@"; do
  case "$arg" in
    --detach) DETACH=1 ;;
    --stop)
      if [ -f "$PIDFILE" ]; then
        pid=$(cat "$PIDFILE")
        rm -f "$PIDFILE"
        kill -TERM "$pid" 2>/dev/null || true
        for _ in 1 2 3 4 5 6 7 8 9 10; do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
        kill -9 "$pid" 2>/dev/null || true
        echo "==> stopped the dev server (pid $pid)"
      else
        echo "==> nothing recorded in $PIDFILE"
      fi
      exit 0 ;;
    -h|--help) sed -n '2,40p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $arg" >&2; exit 1 ;;
  esac
done

if [ -z "${JAVA_HOME:-}" ]; then
  for candidate in "$HOME/.sdkman/candidates/java/current" \
                   "$HOME/.sdkman/candidates/java/21.0.13.1+2-tem"; do
    if [ -x "$candidate/bin/java" ]; then JAVA_HOME=$candidate; break; fi
  done
fi
[ -n "${JAVA_HOME:-}" ] || { echo "no JDK found; set JAVA_HOME" >&2; exit 1; }
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

# The database files are created by run.sh; this launcher must not invent a second schema.
if [ ! -f "$WORK/db-dm.mv.db" ]; then
  echo "==> no database in $WORK" >&2
  echo "    run this once first, which builds it:" >&2
  echo "    DM_MOCKUP_WORK=$WORK ./scripts/mockup/run.sh --detach && ./scripts/mockup/run.sh --stop" >&2
  exit 1
fi
mkdir -p "$WORK/logs" "$WORK/tmp"

# The environment, shared with run.sh. Do not inline a copy here: every divergence between
# the two launchers has been a bug that cost a start-up cycle to find.
NEWS_FEED_URL_VALUE=${NEWS_FEED_URL:-http://127.0.0.1:48099/index.json}
. "$(dirname "$0")/env.sh"
mockup_export_environment
mkdir -p "$WORK/logs" "$WORK/tmp"

# Datasource properties come from env.sh, so the credentials cannot drift from run.sh's.
DS_ARGS=("-Dserver.port=$APP_PORT" "-Dvaadin.productionMode=false" "-Dvaadin.themeComponentStyles=true")
while IFS= read -r line; do
  [ -n "$line" ] && DS_ARGS+=("-D$line")
done < <(mockup_datasource_properties)
JVM_ARGS=$(printf '%s ' "${DS_ARGS[@]}")

# Maven must run from the repository root, or -pl cannot resolve the module. The application
# itself needs its working directory to contain ./tmp (TempDirectory resolves it relative to
# the process), so spring-boot:run is given a working directory instead of the whole script
# being chdir'd.
cd "$REPO"
echo "==> starting the dev server on http://localhost:$APP_PORT"
echo "    work dir $WORK   log $LOG"
echo "    CSS changes arrive by HMR; Java changes restart the app server."

# NOT -o: the first dev start downloads Node and frontend dependencies, which is the one
# thing that cannot be done offline. Later runs use whatever it cached.
#
# user.home is set on the FORKED JVM (through jvmArguments), never on Maven's own.
#   Setting it on Maven redirects its local repository to /tmp/..., which makes every
#   artifact installed in ~/.m2 invisible and surfaces as "has not been downloaded from it
#   before" even though the jar is present.
#
#   It must be set on the application JVM because Vaadin's dev server keeps its home in
#   ${user.home}/.vaadin -- there is no vaadin.home property in Flow 25, so the previous
#   -Dvaadin.home here was a no-op and the dev server wrote to the real ~/.vaadin. In a
#   sandbox that path is denied and startup dies with
#   "FileAlreadyExistsException: /Users/<user>/.vaadin": the directory exists, and the
#   process is not allowed to see that it does. See docs/environment-variables.md in the
#   Pi harness, and note that the same reason is why run.sh passes -Duser.home.
VAADIN_HOME_DIR="$WORK/home"
mkdir -p "$VAADIN_HOME_DIR"
JVM_ARGS="-Duser.home=$VAADIN_HOME_DIR $JVM_ARGS"

# Usage statistics off, because they take the dev server's start-up with them.
#
# Vaadin only calls OpenInCurrentIde (which walks the parent process tree to guess the IDE) when
# usage statistics are enabled, and that walk is unguarded: ProcessHandle$Info.info() throws
# "Operation not permitted" for any process this one may not introspect, which is normal on a
# hardened macOS host and every ancestor under a sandbox. The exception propagates out of the
# servlet context listener and the application fails to start with a stack trace that points at
# Tomcat, not at telemetry. Both the "could not write ~/.vaadin/userKey" and the "Operation not
# permitted" failures in this loop were this. Telemetry is a Vaadin default, not a product
# feature of this application, so switching it off for a local mock-up costs nothing.
export VAADIN_USAGE_STATS_ENABLED=${VAADIN_USAGE_STATS_ENABLED:-false}

RUN=(
  "$REPO/mvnw" -pl datamanager-app -Pdevelopment spring-boot:run
  -Dsigstore.skip=true -P '!sigcheck'
  "-Dspring-boot.run.jvmArguments=$JVM_ARGS"
  -Dspring-boot.run.arguments=--spring.profiles.active=development
  "-Dspring-boot.run.workingDirectory=$WORK"
)

if [ "$DETACH" = 1 ]; then
  ( "${RUN[@]}" > "$LOG" 2>&1 & echo $! > "$PIDFILE" )
  sleep 2
  echo "==> detached (pid $(cat "$PIDFILE" 2>/dev/null || echo '?'))"
else
  exec "${RUN[@]}"
fi
