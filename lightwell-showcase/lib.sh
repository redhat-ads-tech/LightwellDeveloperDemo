# Shared helpers for run.sh and scan.sh. Source it, don't run it.

FLAVORS=(upstream validated remediated)

# How Maven reaches the repositories: "direct" (Lightwell / Central over the
# internet, settings-lightwell.xml) or "artifactory" (through the local JFrog
# Artifactory, settings-artifactory.xml). Set with --artifactory or VIA=artifactory.
VIA="${VIA:-direct}"

# profile_of <flavor>: the Maven profile id for a flavor
profile_of() {
  case "$1" in
    upstream)   echo "upstream" ;;
    validated)  echo "lightwell-validated" ;;
    remediated) echo "lightwell-remediated" ;;
    *) return 1 ;;
  esac
}

# load_credentials <flavor>: export LIGHTWELL_USERNAME / LIGHTWELL_TOKEN from the
# environment, else from ../service-account.txt (git-ignored; lines
# "service_account_username: ..." and "service_account_token: ...").
load_credentials() {
  local creds="../service-account.txt"
  if [[ -z "${LIGHTWELL_USERNAME:-}" && -f "$creds" ]]; then
    LIGHTWELL_USERNAME="$(awk -F': ' '/^service_account_username:/{print $2}' "$creds")"
  fi
  if [[ -z "${LIGHTWELL_TOKEN:-}" && -f "$creds" ]]; then
    LIGHTWELL_TOKEN="$(awk -F': ' '/^service_account_token:/{print $2}' "$creds")"
  fi
  export LIGHTWELL_USERNAME="${LIGHTWELL_USERNAME:-}" LIGHTWELL_TOKEN="${LIGHTWELL_TOKEN:-}"
  if [[ "$1" != upstream && ( -z "$LIGHTWELL_USERNAME" || -z "$LIGHTWELL_TOKEN" ) ]]; then
    echo "Set LIGHTWELL_USERNAME and LIGHTWELL_TOKEN, or provide $creds" >&2
    return 1
  fi
}

# load_artifactory_password: export ARTIFACTORY_ADMIN_PASSWORD from the
# environment, else from ../.env (the file compose.yaml reads)
load_artifactory_password() {
  if [[ -z "${ARTIFACTORY_ADMIN_PASSWORD:-}" && -f ../.env ]]; then
    ARTIFACTORY_ADMIN_PASSWORD="$(sed -n 's/^ARTIFACTORY_ADMIN_PASSWORD=//p' ../.env | tail -1)"
  fi
  export ARTIFACTORY_ADMIN_PASSWORD="${ARTIFACTORY_ADMIN_PASSWORD:-}"
  if [[ -z "$ARTIFACTORY_ADMIN_PASSWORD" ]]; then
    echo "Set ARTIFACTORY_ADMIN_PASSWORD, or provide ../.env (see ../.env.example)" >&2
    return 1
  fi
  if ! curl -fsS -o /dev/null http://localhost:8082/artifactory/api/system/ping; then
    echo "Artifactory is not answering on http://localhost:8082 - start it with 'podman compose up -d'" >&2
    return 1
  fi
}

# build_flavor <flavor>: clean package against that flavor's repositories, with
# a local Maven repository of its own (.m2-<flavor>/, or .m2-<flavor>-artifactory/
# when going through Artifactory, so every jar is really fetched through it)
build_flavor() {
  local flavor="$1" profile settings repo
  profile="$(profile_of "$flavor")"
  if [[ "$VIA" == artifactory ]]; then
    load_artifactory_password
    settings=settings-artifactory.xml
    repo=".m2-$flavor-artifactory"
  else
    load_credentials "$flavor"
    settings=settings-lightwell.xml
    repo=".m2-$flavor"
  fi
  echo ">> Building flavor '$flavor' (Maven profile $profile, via $VIA, local repo $repo)"
  mvn -B -q -s "$settings" -Dmaven.repo.local="$PWD/$repo" -Dshowcase.via="$VIA" \
      -P "$profile" clean package
}

# run_app <command>: run the last built flavor
run_app() {
  java -cp "target/classes:$(cat target/classpath.txt)" com.example.lightwell.App "$1"
}
