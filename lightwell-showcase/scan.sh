#!/usr/bin/env bash
# Scan every flavor's dependencies for known CVEs with two current scanners
# (run in Podman, nothing to install), then summarise them next to the
# in-process probe results.
#
#   ./scan.sh [upstream|validated|remediated|all]     (default: all)
#
# Results: scan-results/<flavor>/{bom.json,jars/,grype-*.json,trivy-*.json,probe.txt}
#          scan-results/summary.md
set -euo pipefail
cd "$(dirname "$0")"
source ./lib.sh

GRYPE_IMAGE="docker.io/anchore/grype:v0.122.1"
TRIVY_IMAGE="docker.io/aquasec/trivy:0.77.0"
CONTAINER="${CONTAINER:-podman}"

target="${1:-all}"
if [[ "$target" == all ]]; then
  flavors=("${FLAVORS[@]}")
elif profile_of "$target" >/dev/null 2>&1; then
  flavors=("$target")
else
  echo "usage: $0 [upstream|validated|remediated|all]" >&2
  exit 2
fi

# The first run downloads the vulnerability databases (Trivy's Java index is about 1 GB),
# which can take 10-20 minutes. They are kept in named volumes, so only the first run downloads them.
grype() {
  "$CONTAINER" run --rm -e GRYPE_DB_CACHE_DIR=/cache -v lightwell-grype-db:/cache \
    -v "$1":/scan:ro "$GRYPE_IMAGE" "$2" -o json --quiet
}
trivy() {
  "$CONTAINER" run --rm -v lightwell-trivy-cache:/cache -v "$1":/scan:ro "$TRIVY_IMAGE" \
    --cache-dir /cache --quiet "$2" --timeout 30m --format json --scanners vuln "$3"
}

for flavor in "${flavors[@]}"; do
  out="$PWD/scan-results/$flavor"
  rm -rf "$out" && mkdir -p "$out/jars"

  build_flavor "$flavor"
  cp target/bom.json "$out/bom.json"
  tr ':' '\n' < target/classpath.txt | while read -r jar; do cp "$jar" "$out/jars/"; done
  run_app probe > "$out/probe.txt" 2>/dev/null

  echo ">> Scanning $flavor ($(ls "$out/jars" | wc -l | tr -d ' ') jars)"
  # One scanner failing (e.g. a database download timeout) must not stop the others.
  grype "$out" sbom:/scan/bom.json   > "$out/grype-sbom.json" || echo "!! grype sbom scan failed ($flavor)" >&2
  grype "$out" dir:/scan/jars        > "$out/grype-jars.json" || echo "!! grype jar scan failed ($flavor)" >&2
  trivy "$out" sbom   /scan/bom.json > "$out/trivy-sbom.json" || echo "!! trivy sbom scan failed ($flavor)" >&2
  trivy "$out" rootfs /scan/jars     > "$out/trivy-jars.json" || echo "!! trivy jar scan failed ($flavor)" >&2
done

python3 -I scan-summary.py scan-results
