#!/usr/bin/env bash
# The environment the Data Manager needs to start without MariaDB, a broker, SMTP or a real
# vault. Sourced by scripts/mockup/run.sh (jar, production mode) and scripts/mockup/dev.sh
# (Maven, dev mode).
#
# WHY THIS FILE EXISTS
#   It used to live inside run.sh. dev.sh then copied it, and the copy diverged three times in
#   one afternoon: the datasource credentials were dropped (H2 answered "Wrong user name or
#   password"), and the vault password was replaced with a placeholder that failed the vault's
#   entropy floor ("Entry of password for keystore was to low: 17.65 (min: 100)"). Each
#   divergence cost a full start-up cycle to find. One copy, sourced twice, ends that.
#
# CONTRACT
#   Source it after setting WORK; it reads and exports:
#     WORK                    work directory (database files, keystore, logs)
#     NEWS_FEED_URL_VALUE     optional; defaults to the local feed server
#     NEWS_REFRESH_INTERVAL   optional; defaults to 30s
#   It exports everything the application reads from the environment.
#
# WHAT IS NOT HERE
#   The datasource system properties. They differ between the two launch paths (a jar takes
#   -D, Maven takes -Dspring-boot.run.jvmArguments) and they embed paths, so each launcher
#   builds its own. datasource_env_args below is the single definition of the values, so the
#   credentials cannot drift apart again.

# The vault has no development bypass: it insists on a real PKCS12 keystore holding a PKCS12
# master key, and it enforces a 100-bit entropy floor on the password. This value is fixed
# rather than random so a work directory keeps working across runs.
MOCKUP_VAULT_PASS='Zx9!vQ2#mK7$wR4^pL8&nB3*tY6'

# The H2 URLs the application expects. MODE=MySQL because the schema is MariaDB's, and
# NON_KEYWORDS exists because column names such as VALUE and KEY are reserved words in H2.
mockup_jdbc_url() {
  printf '%s' "jdbc:h2:file:${WORK}/$1;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE,KEY,ACTION$2"
}

# Every -D the application needs to reach a local H2 instead of MariaDB. Callers prefix their
# own flag style around these.
mockup_datasource_properties() {
  cat <<PROPS
qbic.data-management.datasource.url=$(mockup_jdbc_url db-dm ';SCHEMA=data_management')
qbic.data-management.datasource.driver-class-name=org.h2.Driver
qbic.data-management.datasource.username=sa
qbic.data-management.datasource.password=
qbic.data-management.datasource.ddl-auto=none
qbic.finance.datasource.url=$(mockup_jdbc_url db-fin '')
qbic.finance.datasource.driver-class-name=org.h2.Driver
qbic.finance.datasource.username=sa
qbic.finance.datasource.password=
qbic.finance.datasource.ddl-auto=update
jobrunr.database.datasource.url=$(mockup_jdbc_url db-jobrunr '')
jobrunr.database.datasource.driver-class-name=org.h2.Driver
jobrunr.database.datasource.username=sa
jobrunr.database.datasource.password=
jobrunr.background-job-server.enabled=false
jobrunr.dashboard.enabled=false
PROPS
}

# shellcheck disable=SC2153  # WORK and the NEWS_* values are set by the caller
mockup_export_environment() {
  set -a
  DATAMANAGER_VAULT_KEY="$MOCKUP_VAULT_PASS"
  DATAMANAGER_VAULT_ENTRY_PASSWORD="$MOCKUP_VAULT_PASS"
  DATAMANAGER_VAULT_PATH="$WORK/keystore.p12"
  # Embedded broker: the app ships artemis-jms-server, so no external one is needed.
  ARTEMIS_MODE=embedded
  ARTEMIS_BROKER_URL=tcp://127.0.0.1:61616
  ARTEMIS_USER=mockup
  ARTEMIS_PASSWORD=mockup
  # Mail is never delivered; the addresses only have to parse. The application verifies the
  # connection at start-up by default and refuses to start when it cannot (right for a
  # deployment, wrong here), so the check is off -- the same switch CI uses.
  MAIL_HOST=127.0.0.1
  MAIL_PORT=3025
  MAIL_USER=mockup
  MAIL_USERNAME=mockup
  MAIL_PASSWORD=mockup
  ERROR_RECIPIENT=mockup@localhost
  ERROR_SUBJECT_PREFIX=[mockup]
  QBIC_MAIL_VERIFY_CONNECTION_ON_STARTUP=false
  LOGS="$WORK/logs"
  LOG_MAX_HISTORY=1
  # A context path, when one is asked for explicitly.
  #
  # This is a mock-up opt-in, not a default: production instances are served under a prefix
  # (DM_SERVICE_CONTEXT_PATH), and a launcher that could never reproduce one made a whole class of
  # fault invisible here. Measured before this line existed: DM_MOCKUP_CONTEXT_PATH=/qbic was
  # silently dropped, the app logged "context path '/'", and the landing page's hardcoded
  # Anchor("/login") therefore looked correct while the deployed application would have served the
  # sign-in link at the host root -- a 404 under a context prefix.
  if [ -n "${DM_MOCKUP_CONTEXT_PATH:-}" ]; then
    DM_SERVICE_CONTEXT_PATH="$DM_MOCKUP_CONTEXT_PATH"
  fi
  # The local feed server, and a refresh interval in seconds: a rehearsal is not an hour long.
  NEWS_FEED_URL="${NEWS_FEED_URL_VALUE:-http://127.0.0.1:48099/index.json}"
  NEWS_REFRESH_INTERVAL="${NEWS_REFRESH_INTERVAL:-30s}"
  ROR_CLIENT_ID=mockup
  OPENBIS_USER_NAME=mockup
  OPENBIS_USER_PASSWORD=mockup
  # The production cookie defaults (Secure, Domain=de.uni-tuebingen.qbic) make a browser
  # silently drop the session on http://localhost.
  SESSION_COOKIE_SECURE=false
  SESSION_COOKIE_DOMAIN=''
  # 30 minutes is right for a deployment and wrong for a UI review: come back after lunch and
  # the next navigation re-runs the view against an expired session, surfacing as
  # "Insufficient rights / Error code 500" rather than as a login prompt.
  SESSION_TIMEOUT=12h
  SESSION_COOKIE_MAX_AGE=12h
  set +a
}
