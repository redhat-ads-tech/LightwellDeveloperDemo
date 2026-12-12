# Lightwell Developer Demo

## Overview
This demo illustrates the end-to-end integration flow from the **Red Hat Lightwell Repository** to **JFrog Artifactory**, and ultimately to the **Java Developer** using Maven for builds. 

The primary goal is to demonstrate what happens when an underlying application package changes—showing both the impact on downstream builds and how this workflow empowers developers with seamless dependency updates.

## Architecture Slide and Demo

![Architecture Diagram](./docs/Architecture.png)
[![Demonstration](./docs/demoscreenshot.png)](./demo.mp4)

---

## Getting Started

### Prerequisites
Before running this demo, ensure you have the following installed and configured on your local machine:

* **Java Development Kit (JDK):** Version 11 or higher
* **Apache Maven:** Version 3.8+ configured for local builds
* **Podman Desktop:** Downloaded, installed, and running locally
* **Red Hat Lightwell Repository Access:** Active account credentials/tokens configured to pull from the Red Hat Lightwell Registry
* **JFrog Artifactory Access:** Server URL and authentication token for artifact resolution

---

## Environment Setup

## 1. Get the repo and configure Artifactory

All commands below are run from the repository root, where `compose.yaml` lives.

```bash
git clone https://github.com/mmartofel/LightwellDeveloperDemo.git
cd LightwellDeveloperDemo
cp .env.example .env
```

Edit `.env` and set `ARTIFACTORY_ADMIN_PASSWORD` to the admin password you want
(Artifactory's password policy applies, e.g. 8+ characters with letters and digits).
The password is applied on every container start, so there is no manual password change
after the first login, and `.env` stays the single source of truth.

## 2. Start JFrog Artifactory
Spin up the service container using Podman Compose (from the repository root):

```bash
podman compose pull      # optional, downloads the pinned Artifactory image
podman compose up -d
podman logs -f artifactory
```

Artifactory is ready when the ping endpoint answers `OK`:

```bash
curl http://localhost:8082/artifactory/api/system/ping
```

Log in at **http://localhost:8082** (main JFrog Gateway, not port 8081) as `admin`
with the password from `.env`.

**Expected readiness warnings:** while Artifactory starts (about 60–90 s), and for about
15–30 s after your machine wakes from sleep (the Podman VM is frozen while the host sleeps),
the logs show router warnings like these:

```
... returned unexpected response status: 503
... Readiness test failed with the following error: "required node services are missing or unhealthy"
```

These warnings are harmless and stop on their own. To check the real state:

```bash
podman inspect --format '{{.State.Health.Status}}' artifactory   # starting -> healthy
curl http://localhost:8082/router/api/v1/system/health            # every service "HEALTHY"
```

If the warnings continue for several minutes, check memory with `podman stats artifactory`.
The JVM uses `-Xmx3g`, so give the Podman machine at least 6 GiB.

**Start fresh (wipe all Artifactory data):**

```bash
podman compose down -v   # also removes the artifactory_data volume
podman compose up -d
```

**Upgrading Artifactory:** the image tag is pinned in `compose.yaml`, and Dependabot opens
a pull request when a new release is published. After changing the tag, run:

```bash
podman compose pull
podman compose up -d
```

> **Note:** For large version jumps on an existing volume, check the JFrog upgrade notes,
> or simply start fresh with `podman compose down -v`.

## 3. Connect Lightwell to Artifactory
> 🎬 **Note:** Due to file size limits, the video walkthrough cannot be played inline. 
> Please [download and watch the screen recording here](./artifactorysetup.mp4).  

## 4. Configure Maven Integration to Maven Central and your local Artifactory

1. Copy the `setting.xml.sample` file into your local Maven directory as `~/.m2/settings.xml` and make the necessary changes:

```bash
mkdir -p ~/.m2
cp setting.xml.sample ~/.m2/settings.xml
```

*Be sure to set the `<password>` in `~/.m2/settings.xml` to your Artifactory admin password (from `.env`), or better, an encrypted password or access token.*

## 5. Run the Application

Extract the sample app and open it in VS Code:
```bash
tar -xzf my-app.tar.gz
code my-app
```

In the vscode marketplace install the **Red Hat Dependency Analytics (RHDA)**
Make sure you see the following in your pom.xml file:
```
       <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-ext</artifactId>
            <version>1.7.25</version>
        </dependency>
```
**This exposes the following CVE-2018-8088:**

slf4j-ext:1.7.25 (and the SLF4J Extensions module in general) is primarily known in security contexts for a critical Java deserialization vulnerability tracked under CVE-2018-8088.Key DetailsVulnerability (CVE-2018-8088): An XML deserialization flaw exists within the EventData class constructor in slf4j-ext.   

**Impact:** If an application passes an untrusted XML serialized string into EventData, it can be deserialized using XMLDecoder, allowing remote attackers to execute arbitrary code (RCE) on the host machine.Artifact 

**Function:** Formally, the module is the SLF4J Extensions Module (org.slf4j:slf4j-ext), which adds supplementary features to the standard SLF4J logging facade, such as localized logging, extended logging interfaces (XLogger), and event logging.

Now, you will see the 1.7.25 with the red squiggly line.  You can right click on your pom.xml and look at the dependency report, generate an sbom. You can also click on 1.7.25 which will create a lamp that you can click to fix the error.  In my case, my lightwell validated version is 2.0.9 so that is what gets placed in the pom.xml file.

You have corrected the issue and can now build and execute the Java application from within vscode.:

```bash
mvn clean package
mvn exec:java -Dexec.mainClass="com.example.App"
```
 
 To ensure you are pulling the correct package:
 ```
 source .env
 curl -I -u admin:"$ARTIFACTORY_ADMIN_PASSWORD" http://localhost:8082/artifactory/lightwellvalidated/org/slf4j/slf4j-api/2.0.9/slf4j-api-2.0.9.jar
 ```
 Note: run this from the repository root so `.env` can be sourced. 

[def]: ./docs/LightwelltoArtifactorytoVSCode.pdf

---

## Sample Application Source Code

The `my-app/` directory contains the full Maven source code for the sample Java application used in this demo. This is the same application previously distributed as `my-app.tar.gz`, now available directly as source for easy reference and cloning.

### Structure

```
my-app/
├── pom.xml                          # Maven build file with intentional CVE dependency
└── src/
    └── main/
        └── java/
            └── com/
                └── example/
                    └── App.java     # Main application entry point
```

### Key dependency (intentional CVE for demo)

```xml
<dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-ext</artifactId>
    <version>1.7.25</version>
</dependency>
```

This version exposes **CVE-2018-8088** — an XML deserialization RCE vulnerability — intentionally included to demonstrate vulnerability detection and remediation workflows.

### Running from source

```bash
cd my-app
mvn clean package
mvn exec:java -Dexec.mainClass="com.example.App"
```
