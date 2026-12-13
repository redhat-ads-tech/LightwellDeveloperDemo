#!/bin/sh
# Artifactory container entrypoint for the Lightwell demo (see compose.yaml).
#
# 1. Admin password: applied on every start from ARTIFACTORY_ADMIN_PASSWORD (.env).
# 2. Repositories: on a fresh volume (or when ARTIFACTORY_REPOS_REIMPORT=true),
#    render /opt/lightwell/repositories.json with the Lightwell service account
#    and place it as artifactory.repository.config.import.json. On startup,
#    Artifactory replaces ALL repository definitions with the file's content
#    (cached artifacts stay), then renames the file to
#    artifactory.repository.config.bootstrap.json.
# 3. Hand over to the stock JFrog entrypoint.
set -eu

VAR=/opt/jfrog/artifactory/var
ETC="$VAR/etc/artifactory"
TEMPLATE=/opt/lightwell/repositories.json
CREDS=/run/lightwell/service-account.txt
IMPORT="$ETC/artifactory.repository.config.import.json"
BOOTSTRAPPED="$ETC/artifactory.repository.config.bootstrap.json"
LIVE="$ETC/artifactory.repository.config.latest.json"

log() { echo "[lightwell-entrypoint] $*"; }

# --- 1. admin password ------------------------------------------------------
mkdir -p "$VAR/etc/access"
printf 'admin@*=%s\n' "${ARTIFACTORY_ADMIN_PASSWORD}" > "$VAR/etc/access/bootstrap.creds"
chmod 600 "$VAR/etc/access/bootstrap.creds"

# --- 2. repositories --------------------------------------------------------
if [ "${ARTIFACTORY_REPOS_REIMPORT:-false}" = "true" ] || [ ! -f "$LIVE" ]; then
  if [ -f "$LIVE" ]; then
    log "ARTIFACTORY_REPOS_REIMPORT=true: replacing all repository definitions"
  else
    log "fresh volume: creating the Lightwell demo repositories"
  fi

  if [ ! -s "$CREDS" ]; then
    log "ERROR: $CREDS is missing or empty (mount ./service-account.txt, see README)" >&2
    exit 1
  fi
  LW_USERNAME="$(awk -F': ' '/^service_account_username:/{print $2}' "$CREDS" | tr -d '\r')"
  LW_TOKEN="$(awk -F': ' '/^service_account_token:/{print $2}' "$CREDS" | tr -d '\r')"
  if [ -z "$LW_USERNAME" ] || [ -z "$LW_TOKEN" ]; then
    log "ERROR: $CREDS needs 'service_account_username:' and 'service_account_token:' lines" >&2
    exit 1
  fi
  case "$LW_USERNAME$LW_TOKEN" in
    *'"'*|*'\'*) log "ERROR: credentials contain a quote or backslash, cannot place them in JSON" >&2; exit 1 ;;
  esac
  export LW_USERNAME LW_TOKEN

  mkdir -p "$ETC"
  # Literal (not regex) replacement: the username contains '|'.
  awk '
    function swap(s, from, to,   i) {
      while ((i = index(s, from)) > 0) s = substr(s, 1, i - 1) to substr(s, i + length(from))
      return s
    }
    { print swap(swap($0, "@LIGHTWELL_USERNAME@", ENVIRON["LW_USERNAME"]), "@LIGHTWELL_TOKEN@", ENVIRON["LW_TOKEN"]) }
  ' "$TEMPLATE" > "$IMPORT.tmp"
  chmod 600 "$IMPORT.tmp"
  mv "$IMPORT.tmp" "$IMPORT"
  unset LW_USERNAME LW_TOKEN

  # The import and its renamed copy hold the token in plain text. Once
  # Artifactory has imported it, delete the copy. If the import never happens
  # within 15 minutes, remove both copies anyway.
  (
    i=0
    while [ ! -f "$BOOTSTRAPPED" ] && [ $i -lt 450 ]; do sleep 2; i=$((i + 1)); done
    sleep 5
    rm -f "$BOOTSTRAPPED" "$IMPORT"
    log "removed the rendered repository import file (it contained the token)"
  ) &
else
  log "repositories already configured; set ARTIFACTORY_REPOS_REIMPORT=true to reset them"
fi

# --- 3. stock entrypoint ----------------------------------------------------
exec /entrypoint-artifactory.sh
