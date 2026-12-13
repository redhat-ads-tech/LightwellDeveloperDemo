#!/usr/bin/env bash
# Build and run the showcase against one dependency source.
#
#   ./run.sh <upstream|validated|remediated> [provenance|demo|probe|all] [--artifactory]
#
# --artifactory  resolve through the local JFrog Artifactory (phase 2) instead of
#                going to Lightwell / Maven Central directly
#
# Each flavor gets its own local Maven repository (.m2-<flavor>/), so jars of
# the same version from Central and from Lightwell never mix in one cache.
set -euo pipefail
cd "$(dirname "$0")"
source ./lib.sh

args=()
for a in "$@"; do
  case "$a" in
    --artifactory) VIA=artifactory ;;
    *) args+=("$a") ;;
  esac
done
flavor="${args[0]:-}"
command="${args[1]:-all}"
if ! profile_of "$flavor" >/dev/null 2>&1; then
  echo "usage: $0 <upstream|validated|remediated> [provenance|demo|probe|all] [--artifactory]" >&2
  exit 2
fi

build_flavor "$flavor"
run_app "$command"
