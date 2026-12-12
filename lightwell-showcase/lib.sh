# Shared helpers for run.sh and scan.sh. Source it, don't run it.

FLAVORS=(upstream validated remediated)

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

# build_flavor <flavor>: clean package against that flavor's repositories,
# with a local Maven repository of its own (.m2-<flavor>/)
build_flavor() {
  local flavor="$1" profile
  profile="$(profile_of "$flavor")"
  load_credentials "$flavor"
  echo ">> Building flavor '$flavor' (Maven profile $profile, local repo .m2-$flavor)"
  mvn -B -q -s settings-lightwell.xml -Dmaven.repo.local="$PWD/.m2-$flavor" \
      -P "$profile" clean package
}

# run_app <command>: run the last built flavor
run_app() {
  java -cp "target/classes:$(cat target/classpath.txt)" com.example.lightwell.App "$1"
}
