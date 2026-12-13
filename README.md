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
1. **Maven → Lightwell directly**, as in the Red Hat guide
   [Configure your Java build tool](https://docs.redhat.com/en/documentation/lightwell_network/current/configure-configure_java_build_tool).
2. **Maven → local JFrog Artifactory → Lightwell**: Artifactory proxies the Lightwell
   repositories, as most organizations would run it. It starts with all repositories
   already defined.

## Architecture

![Architecture Diagram](./docs/Architecture.png)

Slides: [Lightwell to Artifactory to VS Code (PDF)](./docs/LightwelltoArtifactorytoVSCode.pdf)

---

## Prerequisites

* **JDK 17 or higher** (the app targets Java 17)
* **Apache Maven 3.8+**
* **Podman Desktop**, installed and running. It runs the CVE scanners, and Artifactory in phase 2.
  Give the Podman machine at least 6 GiB of memory (Artifactory's JVM uses up to 3 GiB).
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

Here Maven no longer talks to Lightwell or Maven Central itself. A local JFrog Artifactory
(OSS 7.77.10) proxies both, as most organizations would run it. Artifactory **starts with
every repository already defined**, so they are there at your first login:

| Repository | Type | Points to |
|---|---|---|
| `lightwell-validated` | remote | `https://packages.redhat.com/lightwell/public-lightwell-demo/java/validated/` |
| `lightwell-remediated` | remote | `https://packages.redhat.com/lightwell/public-lightwell-demo/java/remediated/` |
| `maven-remote` | remote | `https://repo1.maven.org/maven2/` (Maven Central) |
| `maven-virtual` | virtual | `lightwell-validated` + `lightwell-remediated` + `maven-remote` |

The definitions live in [`artifactory/repositories.json`](./artifactory/repositories.json).

### 1. Configure and start Artifactory

All commands are run from the repository root, where `compose.yaml` lives.
`service-account.txt` must be in place (see phase 1, step 1), because the Lightwell remote
repositories use it.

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

Artifactory is ready when the ping endpoint answers `OK` (about 90 seconds):

```bash
curl http://localhost:8082/artifactory/api/system/ping
```

Log in at **http://localhost:8082** (the main JFrog Gateway, not port 8081) as `admin`
with the password from `.env`. The four repositories are listed under
*Administration → Repositories*.

### 2. Build the showcase through Artifactory

```bash
cd lightwell-showcase
./run.sh upstream   --artifactory
./run.sh validated  --artifactory
./run.sh remediated --artifactory
```

This uses `settings-artifactory.xml`. The repository ids are the same as for direct access,
so the output matches phase 1. The jars even have the same checksums, because Artifactory
passes Red Hat's builds through unchanged. The only differences:
- the header says *(via Artifactory)*;
- Maven Central shows up as `artifactory-central`;
- the jars are now cached in Artifactory (for example in `lightwell-remediated-cache`).

### How the repositories get created

[`artifactory/entrypoint.sh`](./artifactory/entrypoint.sh) runs before the stock JFrog
entrypoint:
1. It sets the admin password from `.env`.
2. On a **fresh volume only**, it fills `artifactory/repositories.json` with the service
   account from `service-account.txt` and places it as
   `artifactory.repository.config.import.json`.
3. Artifactory 7.77 OSS imports that file at startup. The import *replaces all repository
   definitions*.
4. Once the import is done, the entrypoint deletes the rendered copy, because it holds the token.

Restarting, or recreating the container, keeps your repositories, including any you change or
add in the UI. To reset them to `artifactory/repositories.json` (cached artifacts stay):

```bash
ARTIFACTORY_REPOS_REIMPORT=true podman compose up -d --force-recreate
# wait until it is healthy, then recreate it without the flag:
podman compose up -d --force-recreate
```

Use this once, for example to replace repositories you created by hand before this setup existed.
The second command matters: the flag is stored in the container, so without it every plain
restart (for example after a reboot) would reset the repositories again.

> **Token storage:** an imported remote-repository password is stored as plain text inside
> the Artifactory volume. It is not shown by the API, and the file is readable only by the
> `artifactory` user. Repositories saved in the UI store it encrypted. The free (OSS) edition
> has no REST API to change this. To have it encrypted, open each Lightwell repository in the
> UI, enter the token again and save.

### Other operations

**Start fresh (wipe all Artifactory data):** the repositories are created again on the next start.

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

### Maven settings for other projects

[`setting.xml.sample`](./setting.xml.sample) is a starting point for a `~/.m2/settings.xml`
that sends every request through `maven-virtual`:

```bash
mkdir -p ~/.m2
cp setting.xml.sample ~/.m2/settings.xml
```

Set `<password>` to your Artifactory admin password (from `.env`), or better, an encrypted
password or access token. Back up any existing `~/.m2/settings.xml` first. Note that
`maven-virtual` mixes validated, remediated and Central artifacts. For a clean comparison of
the flavors, use the showcase's `--artifactory` mode instead.
