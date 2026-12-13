# Lightwell Showcase

One small Java application, built three ways from **the same source code**:

| Flavor | Maven profile | Libraries come from | Versions |
|---|---|---|---|
| `upstream` | `upstream` (default) | Maven Central | upstream, e.g. `6.0.3` |
| `validated` | `lightwell-validated` | Red Hat Lightwell, *validated* repo | same as upstream, e.g. `6.0.3` |
| `remediated` | `lightwell-remediated` | Red Hat Lightwell, *remediated* repo | upstream line + backported fixes, e.g. `6.0.3.rhlw-00001` |

The app uses the curated libraries in the Lightwell demo repository:
Woodstox (XML), org.json, json-path and Spring Expression (SpEL).

By default Maven talks to Lightwell **directly**, as described in
[Configure your Java build tool](https://docs.redhat.com/en/documentation/lightwell_network/current/configure-configure_java_build_tool).
With `--artifactory` it goes through the local JFrog Artifactory instead (phase 2, see the
[root README](../README.md#phase-2-go-through-a-local-jfrog-artifactory)).

## Run it

```bash
cd lightwell-showcase
./run.sh upstream          # Central
./run.sh validated         # Lightwell validated
./run.sh remediated        # Lightwell remediated
./run.sh remediated probe  # one section only: provenance | demo | probe | all
./run.sh remediated --artifactory   # through the local Artifactory (start it first)
```

Credentials are read from the environment, or else from `../service-account.txt`
(git-ignored):

```bash
export LIGHTWELL_USERNAME='<service_account_username>'
export LIGHTWELL_TOKEN='<service_account_token>'
```

`run.sh` passes `-s settings-lightwell.xml`, so your `~/.m2/settings.xml` is not used
or changed. Each flavor gets its own local repository (`.m2-<flavor>/`), so the same
version from Central and from Lightwell never mixes in one cache. To do the same by hand:

```bash
mvn -s settings-lightwell.xml -Dmaven.repo.local=.m2-remediated -P lightwell-remediated package
```

With `--artifactory`, `run.sh` uses `settings-artifactory.xml` instead, logs in as the
Artifactory `admin` (password from `../.env`), and keeps a separate cache
(`.m2-<flavor>-artifactory/`), so every jar is really fetched through Artifactory.
`scan.sh` has no such flag: the jars are identical either way.

## What each section shows

### 1. `provenance`: where each jar came from

For every library: the version loaded at run time, the repository Maven resolved it from
(Maven's `_remote.repositories` marker), and the jar's SHA-256.

```
library            version                      resolved from          build      sha256 (first 16)
woodstox-core      6.0.3                        central                upstream   4424abea4c83d208
woodstox-core      6.0.3                        lightwell-validated    VALIDATED  a29540bf11fdc929
woodstox-core      6.0.3.rhlw-00001             lightwell-remediated   REMEDIATED 45a6d86df90579c6
```

Validated jars have the **same version but different checksums** from Central's,
because Red Hat rebuilt them from source. Each Lightwell artifact also has a GPG
signature (`.asc`), a CycloneDX SBOM (`.cyclonedx.json`) and a Sigstore provenance
bundle (`.provenance.sigstore.json`) next to it in the repository.

### 2. `demo`: no code change needed

An order pipeline: XML (Woodstox) → JSON (org.json) → query (json-path) → pricing
rule (SpEL). The output is identical in all three flavors. Remediated builds keep the
upstream API, so switching is only a version change, with no migration.

### 3. `probe`: known upstream CVEs, tested in-process

Each probe sends a crafted input to the library on a worker thread with a small stack
and a timeout. Nothing leaves the process.

Measured with the demo repository on 2026-12-12:

| Library | CVE | upstream | validated | remediated |
|---|---|---|---|---|
| woodstox-core | CVE-2022-40152 (deep DTD nesting) | VULNERABLE | VULNERABLE | **PROTECTED**: "recursion depth limit of 500" |
| org.json | CVE-2023-5072 (parser fix check) | VULNERABLE | VULNERABLE | **PROTECTED**: strict end-of-object check |
| org.json | CVE-2022-45688 (deep XML nesting) | VULNERABLE | VULNERABLE | VULNERABLE |
| json-path | CVE-2023-51074 (deep filter nesting) | VULNERABLE | VULNERABLE | VULNERABLE |
| spring-expression | CVE-2023-20861 (string repeat) | VULNERABLE | VULNERABLE | VULNERABLE |
| spring-expression | CVE-2023-20863 (expression length) | VULNERABLE | VULNERABLE | VULNERABLE |

How to read it:
- **validated ≠ fixed.** Validated means *trusted provenance for the exact upstream
  version*: rebuilt, signed, with SBOM and attestation. It still has upstream's bugs.
- **remediated** carries backported fixes *without a version upgrade*. You can see this
  for Woodstox and org.json.
- The CVE-2023-5072 probe is a **fix-signature check**, not a DoS trigger. It checks for
  the end-of-input check that the upstream fix added, which the rhlw-00002 bytecode
  contains.
- A bytecode comparison shows that, **in this demo repository**, `json-path 2.8.0.rhlw-00001`,
  `spring-core` and `spring-expression 5.3.18.rhlw-00010` have no functional code change
  compared with upstream (only compiler differences). The demo set is limited, so these
  rows stay VULNERABLE, and that is intended: the probes report what a build really
  contains, not what its version suggests.

## Scanning for CVEs

```bash
./scan.sh            # all three flavors (or: ./scan.sh remediated)
```

For each flavor, `scan.sh`:
1. builds it;
2. collects the app's CycloneDX SBOM and its runtime jars into `scan-results/<flavor>/`;
3. scans both with **Grype** (`anchore/grype:v0.122.1`) and **Trivy** (`aquasec/trivy:0.77.0`) in Podman, so nothing needs installing;
4. writes `scan-results/summary.md`, which puts the scanner findings next to the probe results.

The first run downloads the vulnerability databases (Trivy's Java index is about 1 GB) and can
take 10–20 minutes. Later runs reuse the `lightwell-grype-db` and `lightwell-trivy-cache` Podman
volumes. Set `CONTAINER=docker` to use Docker.

Measured on 2026-12-12 (Grype and Trivy agree on every row):

| | upstream | validated | remediated |
|---|---|---|---|
| CVEs reported | 14 (6 high, 6 medium, 2 low) | 14 | 14 |
| of which really fixed (probe) | 0 | 0 | **2**: woodstox CVE-2022-40152, org.json CVE-2023-5072 |

How to read it:
- **Version-matching scanners can't see backports.** They compare the package name and version
  with the "fixed in" version from GHSA or NVD. `6.0.3.rhlw-00001` still sorts below `6.4.0`,
  so the remediated Woodstox is flagged even though the probe shows the fix is in the jar.
  These two rows are false positives, and the summary marks them.
- **upstream and validated match**, as they should: same versions, same code.
- **Rebuilt jars carry better metadata.** Grype's *jar* scan misses json-path CVE-2023-51074
  in the upstream jar. That jar was built with Gradle and doesn't say which Maven group it
  belongs to. The Red Hat validated rebuild adds `Implementation-Vendor-Id`, so the same scan
  catches it. Scanning the SBOM catches it in every flavor.
- **To prove a fix,** a scanner needs the vendor's own fix data (VEX / security advisories).
  Red Hat Dependency Analytics, the VS Code extension used in the root README, asks Red Hat's
  backend for this. Open `pom.xml` with the `lightwell-remediated` profile and run
  *Red Hat Dependency Analytics Report*. Its CLI (`@trustify-da/trustify-da-javascript-client`)
  needs a backend URL in `TRUSTIFY_DA_BACKEND_URL`, so it isn't part of `scan.sh`.
  The probes in this app are the runtime evidence.

## Gaps in the demo repository (worked around)

- `spring-core:5.3.18.rhlw-00010` depends on `spring-jcl:5.3.18.rhlw-00010`, which the
  demo repository doesn't publish. `pom.xml` pins `spring-jcl` to `5.3.18` from Central
  in `<dependencyManagement>`.
- `org.json:20220320.0.0.rhlw-00003` is listed without its jar or pom, so the app uses `rhlw-00002`.
- `spring-webmvc` rhlw builds need `spring-aop/beans/context/web` rhlw builds that aren't
  published, so the app doesn't use spring-webmvc.
- The `predisclosure` repository returns 404 for this account.
- Transitive dependencies (json-smart, stax2-api, slf4j-api) and Maven plugins come from
  Central, which is why `settings-lightwell.xml` doesn't mirror `*`.

## Files

| File | Purpose |
|---|---|
| `pom.xml` | version properties per profile, spring-jcl pin, app SBOM (`target/bom.json`) |
| `settings-lightwell.xml` | Lightwell repositories and servers; credentials via `${env.…}` |
| `settings-artifactory.xml` | the same repository ids, but through the local Artifactory |
| `run.sh` | build and run one flavor with an isolated local repository |
| `scan.sh`, `scan-summary.py` | CVE scan of every flavor (Grype + Trivy) next to the probe results |
| `lib.sh` | shared flavor, credential and build helpers |
| `src/main/java/com/example/lightwell/` | `ProvenanceReport`, `OrderPipeline`, `probes/` |
