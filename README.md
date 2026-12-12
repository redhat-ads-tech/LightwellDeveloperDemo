# Lightwell Developer Demo

## Overview
This demo shows what **Red Hat Lightwell** curated Java libraries change for a developer who
builds with Maven. One application, [`lightwell-showcase/`](./lightwell-showcase/README.md), is
built three ways from the same source code:

| Flavor | Libraries come from | What it shows |
|---|---|---|
| `upstream` | Maven Central | the baseline: public builds, known CVEs |
| `validated` | Lightwell *validated* | same versions, rebuilt by Red Hat from source, signed, with SBOM and provenance |
| `remediated` | Lightwell *remediated* | same upstream line with backported CVE fixes (`.rhlw-NNNNN` versions), no code change |

For each flavor the app reports where every jar came from, runs the same business logic, and
tests known upstream CVEs in-process. `scan.sh` adds a CVE scan with Grype and Trivy beside the
probe results.

The demo has two phases:
1. **Maven → Lightwell directly** (working now), as in the Red Hat guide
   [Configure your Java build tool](https://docs.redhat.com/en/documentation/lightwell_network/current/configure-configure_java_build_tool).
2. **Maven → local JFrog Artifactory → Lightwell** (next): Artifactory proxies the Lightwell
   repositories, as most organizations would run it.

## Architecture

![Architecture Diagram](./docs/Architecture.png)

Slides: [Lightwell to Artifactory to VS Code (PDF)](./docs/LightwelltoArtifactorytoVSCode.pdf)

---

## Prerequisites

* **JDK 17 or higher** (the app targets Java 17)
* **Apache Maven 3.8+**
* **Podman Desktop**, installed and running. It runs the CVE scanners, and Artifactory in phase 2.
* **A Red Hat Lightwell service account** with access to the demo repositories
  (`https://packages.redhat.com/lightwell/public-lightwell-demo/java/{validated,remediated}/`)
* Optional: **VS Code** with the **Red Hat Dependency Analytics (RHDA)** extension

---

## Phase 1: build against Lightwell directly

### 1. Get the repo and add your service account

```bash
git clone https://github.com/mmartofel/LightwellDeveloperDemo.git
cd LightwellDeveloperDemo
```

Either export the credentials:

```bash
export LIGHTWELL_USERNAME='<service_account_username>'
export LIGHTWELL_TOKEN='<service_account_token>'
```

or put them in `service-account.txt` at the repository root. This file is git-ignored, so it is never committed:

```
service_account_username: <service_account_username>
service_account_token: <service_account_token>
```

The access patterns Red Hat provides for each repository are in [`lightwell-repos/`](./lightwell-repos).
The app's own `lightwell-showcase/settings-lightwell.xml` is built from them and reads the
credentials from the environment, so no secret is stored in it.

### 2. Run the three flavors

```bash
cd lightwell-showcase
./run.sh upstream
./run.sh validated
./run.sh remediated
```

`run.sh` uses its own settings file and a separate local Maven repository per flavor
(`.m2-<flavor>/`), so your `~/.m2/settings.xml` is neither used nor changed.

### 3. Scan for CVEs

```bash
./scan.sh
```

This writes `scan-results/summary.md`. The first run downloads the scanner databases and takes
10–20 minutes. The main result: version-matching scanners report the same 14 CVEs for all three
flavors, including the fixes Red Hat backported, which the probes show are really in the
remediated jars. To show a fix is there, you need Red Hat's own fix data (RHDA) or runtime evidence.

### 4. Optional: Red Hat Dependency Analytics in VS Code

Open `lightwell-showcase/pom.xml` with the RHDA extension installed and run
*Red Hat Dependency Analytics Report* to see Red Hat's view of the dependencies.

See [`lightwell-showcase/README.md`](./lightwell-showcase/README.md) for the measured results,
how to read them, and the gaps in the demo repository that the app works around.

---

## Phase 2: go through a local JFrog Artifactory

> Phase 2 is being built. Artifactory runs today, but the showcase is not yet pointed at it.

### 1. Configure and start Artifactory

All commands are run from the repository root, where `compose.yaml` lives.

```bash
cp .env.example .env
```

Edit `.env` and set `ARTIFACTORY_ADMIN_PASSWORD` to the admin password you want
(Artifactory's password policy applies, e.g. 8+ characters with letters and digits).
The password is applied on every container start, so `.env` stays the single source of truth.

```bash
podman compose pull      # optional, downloads the pinned Artifactory image
podman compose up -d
podman logs -f artifactory
```

Artifactory is ready when the ping endpoint answers `OK`:

```bash
curl http://localhost:8082/artifactory/api/system/ping
```

Log in at **http://localhost:8082** (the main JFrog Gateway, not port 8081) as `admin`
with the password from `.env`.

**Start fresh (wipe all Artifactory data):**

```bash
podman compose down -v   # also removes the artifactory_data volume
podman compose up -d
```

**Upgrading Artifactory:** the image tag is pinned in `compose.yaml`. Dependabot opens a pull
request when a new release is published. After changing the tag, run:

```bash
podman compose pull
podman compose up -d
```

> **Note:** For large version jumps on an existing volume, check the JFrog upgrade notes,
> or start fresh with `podman compose down -v`.

### 2. Connect Lightwell to Artifactory

The plan for this step:
- In Artifactory, create one Maven **remote repository** for each Lightwell repository.
  - `validated` points to `https://packages.redhat.com/lightwell/public-lightwell-demo/java/validated/`
  - `remediated` points to `https://packages.redhat.com/lightwell/public-lightwell-demo/java/remediated/`
  - Both use the service account as username and token.
- Point `lightwell-showcase/settings-lightwell.xml` at those Artifactory repositories. Keep
  Maven Central reachable for transitive dependencies and plugins.

The Maven profiles and `run.sh` stay the same. A step-by-step guide will follow once this is verified.

### 3. Maven settings for Artifactory

[`setting.xml.sample`](./setting.xml.sample) is a starting point for a `~/.m2/settings.xml`
that sends every request through the Artifactory virtual repository `maven-virtual`:

```bash
mkdir -p ~/.m2
cp setting.xml.sample ~/.m2/settings.xml
```

Set `<password>` to your Artifactory admin password (from `.env`), or better, an encrypted
password or access token. Back up any existing `~/.m2/settings.xml` first.
