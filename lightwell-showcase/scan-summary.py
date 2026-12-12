"""Summarise scan-results/ into a CVE matrix and set it beside the probe results.

Usage: python3 -I scan-summary.py scan-results

Inputs per flavor directory (written by scan.sh):
  grype-sbom.json, grype-jars.json   Grype JSON
  trivy-sbom.json, trivy-jars.json   Trivy JSON
  probe.txt                          output of `App probe`
Output: <dir>/summary.md, and the same text on stdout.
"""

import json
import re
import sys
from collections import defaultdict
from pathlib import Path

FLAVORS = ["upstream", "validated", "remediated"]
SCANNERS = ["grype", "trivy"]
SEVERITY_ORDER = ["CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN"]
APP_ARTIFACT = "lightwell-showcase"
# probe library names -> Maven artifactId
PROBE_LIBRARY = {"org.json": "json"}


def cve_ids(primary, related):
    """Prefer CVE ids; GHSA/other ids only when no CVE is linked."""
    ids = [primary] + list(related)
    cves = sorted({i for i in ids if i.startswith("CVE-")})
    return cves or [primary]


def read_grype(path):
    data = json.loads(path.read_text())
    for m in data.get("matches", []):
        art, vuln = m["artifact"], m["vulnerability"]
        related = [r["id"] for r in m.get("relatedVulnerabilities", [])]
        fix = ", ".join(vuln.get("fix", {}).get("versions", []))
        for cve in cve_ids(vuln["id"], related):
            yield art["name"], art["version"], cve, vuln.get("severity", "Unknown").upper(), fix


def read_trivy(path):
    data = json.loads(path.read_text())
    for result in data.get("Results") or []:
        for v in result.get("Vulnerabilities") or []:
            name = v["PkgName"].split(":")[-1]
            yield name, v["InstalledVersion"], v["VulnerabilityID"], v.get("Severity", "UNKNOWN").upper(), \
                v.get("FixedVersion", "")


def read_probes(path):
    verdicts = {}
    if not path.exists():
        return verdicts
    for line in path.read_text().splitlines():
        m = re.match(r"^(\S+)\s+(CVE-\d+-\d+)\s+(VULNERABLE|PROTECTED)\b", line)
        if m:
            lib = PROBE_LIBRARY.get(m.group(1), m.group(1))
            verdicts[(lib, m.group(2))] = m.group(3)
    return verdicts


def main(root):
    root = Path(root)
    # findings[(lib, cve)][flavor] = set of "scanner/input"
    findings = defaultdict(lambda: defaultdict(set))
    meta = {}        # (lib, cve) -> (severity, upstream fix versions)
    versions = defaultdict(dict)  # flavor -> lib -> version
    totals = defaultdict(lambda: defaultdict(set))  # (flavor, scanner) -> severity -> cves
    probes = {}
    flavors = [f for f in FLAVORS if (root / f).is_dir()]

    for flavor in flavors:
        d = root / flavor
        probes[flavor] = read_probes(d / "probe.txt")
        for scanner, reader in (("grype", read_grype), ("trivy", read_trivy)):
            for source in ("sbom", "jars"):
                path = d / f"{scanner}-{source}.json"
                if not path.exists() or path.stat().st_size == 0:
                    print(f"warning: no result in {path}, skipped", file=sys.stderr)
                    continue
                for lib, version, cve, severity, fix in reader(path):
                    if lib == APP_ARTIFACT:
                        continue
                    findings[(lib, cve)][flavor].add(f"{scanner}/{source}")
                    versions[flavor][lib] = version
                    totals[(flavor, scanner)][severity].add((lib, cve))
                    old = meta.get((lib, cve), ("", ""))
                    meta[(lib, cve)] = (severity if severity != "UNKNOWN" else old[0] or severity,
                                        fix or old[1])

    out = []
    out.append("# CVE scan of the Lightwell showcase flavors\n")
    out.append("Scanners: Grype and Trivy, each run on the CycloneDX SBOM and on the jars themselves.\n")

    out.append("## Totals (unique library+CVE pairs)\n")
    out.append("| flavor | scanner | total | " + " | ".join(s.lower() for s in SEVERITY_ORDER) + " |")
    out.append("|---|---|---|" + "---|" * len(SEVERITY_ORDER))
    for flavor in flavors:
        for scanner in SCANNERS:
            sev = totals[(flavor, scanner)]
            total = len(set().union(*sev.values())) if sev else 0
            out.append(f"| {flavor} | {scanner} | {total} | "
                       + " | ".join(str(len(sev.get(s, ()))) for s in SEVERITY_ORDER) + " |")
    out.append("")

    out.append("## Library versions seen by the scanners\n")
    libs = sorted({lib for lib, _ in findings} | {l for f in flavors for l in versions[f]})
    out.append("| library | " + " | ".join(flavors) + " |")
    out.append("|---|" + "---|" * len(flavors))
    for lib in libs:
        out.append(f"| {lib} | " + " | ".join(versions[f].get(lib, "(no findings)") for f in flavors) + " |")
    out.append("")

    out.append("## CVE matrix\n")
    out.append("Cell = which scanners flagged it (G = Grype, T = Trivy), `-` = not flagged. "
               "Probe = in-process test in the remediated build.\n")
    out.append("| library | CVE | severity | upstream fix | " + " | ".join(flavors)
               + " | probe (remediated) | note |")
    out.append("|---|---|---|---|" + "---|" * len(flavors) + "---|---|")

    def flags(sources):
        s = {x.split("/")[0] for x in sources}
        return "+".join(n[0].upper() for n in SCANNERS if n in s) or "-"

    def sort_key(item):
        (lib, cve), _ = item
        sev = meta[(lib, cve)][0]
        rank = SEVERITY_ORDER.index(sev) if sev in SEVERITY_ORDER else len(SEVERITY_ORDER)
        return lib, rank, cve

    mismatches = []
    for (lib, cve), per_flavor in sorted(findings.items(), key=sort_key):
        severity, fix = meta[(lib, cve)]
        probe = probes.get("remediated", {}).get((lib, cve), "")
        note = ""
        if probe == "PROTECTED" and per_flavor.get("remediated"):
            note = "**scanner false positive: fix backported**"
            mismatches.append((lib, cve))
        elif probe == "PROTECTED":
            note = "fixed, scanner agrees"
        out.append(f"| {lib} | {cve} | {severity.lower()} | {fix} | "
                   + " | ".join(flags(per_flavor.get(f, ())) for f in flavors)
                   + f" | {probe} | {note} |")
    out.append("")

    # probes for CVEs that no scanner reported
    unseen = sorted({k for f in probes.values() for k in f} - set(findings))
    if unseen:
        out.append("Probed but not reported by any scanner: "
                   + ", ".join(f"{lib} {cve}" for lib, cve in unseen) + "\n")

    if mismatches:
        out.append("## Why the remediated build is still flagged\n")
        out.append("The scanners match package name + version against CVE databases. "
                   "A version like `6.0.3.rhlw-00001` still sorts below the upstream fix version, so the "
                   "scanner reports it as vulnerable, even though the probe shows the fix is in the jar: "
                   + ", ".join(f"{lib} {cve}" for lib, cve in mismatches) + ". "
                   "Showing that it is fixed needs the vendor's own fix data (VEX / advisories, "
                   "as in Red Hat Dependency Analytics) or runtime evidence such as these probes.\n")

    text = "\n".join(out)
    (root / "summary.md").write_text(text)
    print(text)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "scan-results")
