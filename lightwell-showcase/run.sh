#!/usr/bin/env bash
# Build and run the showcase against one dependency source.
#
#   ./run.sh <upstream|validated|remediated> [provenance|demo|probe|all]
#
# Each flavor gets its own local Maven repository (.m2-<flavor>/), so jars of
# the same version from Central and from Lightwell never mix in one cache.
set -euo pipefail
cd "$(dirname "$0")"
source ./lib.sh

flavor="${1:-}"
command="${2:-all}"
if ! profile_of "$flavor" >/dev/null 2>&1; then
  echo "usage: $0 <upstream|validated|remediated> [provenance|demo|probe|all]" >&2
  exit 2
fi

build_flavor "$flavor"
run_app "$command"
