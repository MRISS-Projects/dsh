# Document Smart Highlights

![Coverage](https://mriss-projects.github.io/dsh/${release.type}/products/dsh/dsh-coverage-report/badges/jacoco.svg)

## Version

${project.build.version}

## Introduction

Welcome to **DSH - Document Smart Highlights**. What DSH is, what it is planned to do and how it
is built are described once, in the [project's wiki](https://github.com/MRISS-Projects/dsh/wiki),
starting from its Home page. The development documentation is at
<https://mriss-projects.github.io/dsh-docs/>.

**What this version does.** It accepts a PDF document, keeps the file in a file store, a directory
by default, and the document's record in a document store, in memory by default, puts the
document's id on a queue for indexing, and reports the document's processing status. Nothing takes
the id off that queue yet, so it does not index documents and does not extract keywords or
sentences.

This project is distributed as source code; no binary distribution is provided yet. Building it
produces the REST API as an executable Spring Boot jar, which runs on its own, with no separate
server to install.

DSH is an experiment: a place to learn NLP, and how to build a scalable REST API with the
[Spring Framework](http://spring.io/). It is not a finished product. Comments and contributions
are welcome. To use it in a more product-oriented setting, write to <marcelo.riss@gmail.com>.

## Package/Folders Description

* **dsh-test-dataset**: the PDF files used as fixtures by automated tests.
* **dsh-data**: the data models, **Document**, **Keyword** and **Sentence**, and the
  [workflow](https://github.com/MRISS-Projects/dsh/wiki/Workflow) of statuses a document moves
  through while it is processed. Also the document store and the file store: for each, an
  interface and the implementation DSH runs with by default, in memory for the first and in a
  directory for the second.
* **dsh-rest-api**: the application. A Spring Boot jar exposing the REST API: document submission
  and processing status. Querying the results (keywords and relevant sentences) is not available
  yet.
* **dsh-doc-indexer**: a library, empty so far, that will hold the indexing stage: extracting a
  document's text and counting its terms. The document pipeline in `dsh-rest-api` will call it.
  It was `dsh-doc-indexer-worker`, a Spring Boot application holding only its main class, until
  `#177` made it a library.
* **dsh-doc-analyser**: a parent module grouping the two extractor libraries below.
  * **dsh-keyword-extractor**: not implemented yet. It will score each term of a document with
    combinations of TF/IDF and return the best ranked terms as keywords.
  * **dsh-top-sentences-extractor**: not implemented yet; planned to rank sentences with
    [automatic summarization](https://en.wikipedia.org/wiki/Automatic_summarization) techniques
    and return the most relevant ones.
* **dsh-coverage-report**: aggregates the test coverage of every module into one report and the
  coverage badge.

`#177` removed two modules, following
[ADR-003](https://github.com/MRISS-Projects/dsh/blob/DEVELOP/specs/architecture/ADR-003-document-pipeline.md)
section 2: **dsh-solr**, with its two Solr plugins, which nothing called, and
**dsh-doc-processor-worker**, an empty application whose only job, running the two extractors one
after the other, is now the pipeline's.

## Installation

### Pre-requisites

* Java 17 (Temurin)
* Maven 3.9.16
* Docker, to run RabbitMQ, and for the integration build
* RabbitMQ 3, run from the `rabbitmq:3` image

### Installing/Building the Application

#### Java

##### Download and Installation

1. Download an Eclipse Temurin JDK 17 from [https://adoptium.net/temurin/releases/?version=17](https://adoptium.net/temurin/releases/?version=17).
   1. **IMPORTANT NOTE**: Download and install a **JDK, not a JRE**. On the
      download page select Version **17 (LTS)**, your operating system and
      architecture, and the **JDK** package type.

2. Windows
   1. There should be a .msi windows installer. Just follow the
      instructions.

3. Linux
   1. Download the .tar.gz file. After downloading it, uncompress it at a folder of your preference.
   2. Create a link. Open a command prompt, go to the JDK parent folder (the folder where you extract JDK into), and type:

      ```bash
      # replace jdk-17.0.20.1+1 with the directory the archive extracted to
      ln -s jdk-17.0.20.1+1 java
      ```

##### Setting environment variables

###### Linux

1. Open the file `/home/[YOUR_USER]/.profile`. This file might be hidden.
   If it does not appear at your home folder, using the file explorer, type
   `Ctrl+h`. Go to the end of the file and add:

   ```bash
   export JAVA_HOME=/your/jdk/parent/folder/java
   export PATH=$JAVA_HOME/bin:$PATH
   ```

###### Windows

1. Open Control Panel go to System, Advanced system settings, `Environment
   Variables` button.
2. At the System Variables section, click New.
3. Set JAVA_HOME and point to the root of JDK folder.
4. Search for the variable named <<Path>> in the list, click on it and press
   Edit.
5. Prepend the value with:

   ```bat
   %JAVA_HOME%\bin;
   ```

##### Verifying the installation

1. Open a command prompt and type:

   ```bash
   java -version
   ```

2. The result should be something like:

   ```text
   openjdk version "17.0.20.1" 2026-08-18
   OpenJDK Runtime Environment Temurin-17.0.20.1+1 (build 17.0.20.1+1)
   OpenJDK 64-Bit Server VM Temurin-17.0.20.1+1 (build 17.0.20.1+1, mixed mode, sharing)
   ```

#### Maven

1. Download maven **3.9.16** from [https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip](https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip)
2. Unzip it on a folder of your preference
3. Set environment variables.
   1. Linux
      1. Put it at your `$HOME/.profile` file

         ```bash
         export M2_HOME=/path/to/where/you/extracted/maven/apache-maven-3.9.16
         export PATH=$M2_HOME/bin:$PATH
         export MAVEN_OPTS='-Xmx1024m'
         ```

      2. If you already have java set up, your `.profile`, it
         should look like this:

         ```bash
         export JAVA_HOME=/your/jdk/parent/folder/java
         export M2_HOME=/path/to/where/you/extracted/maven/apache-maven-3.9.16
         export PATH=$JAVA_HOME/bin:$M2_HOME/bin:$PATH
         export MAVEN_OPTS='-Xmx1024m'
         ```

      3. Logout and login again.
      4. Test by opening a terminal and typing:

         ```bash
         mvn -version
         ```

      5. The result should be similar to:

         ```text
         Apache Maven 3.9.16 (2bdd9fddda4b155ebf8000e807eb73fd829a51d5)
         Maven home: /home/[YOUR_USER]/apps/apache-maven-3.9.16
         Java version: 17.0.20.1, vendor: Eclipse Adoptium, runtime: /home/[YOUR_USER]/apps/jdk-17.0.20.1+1
         Default locale: en_US, platform encoding: UTF-8
         OS name: "linux", version: "6.8.0-45-generic", arch: "amd64", family: "unix"
         ```

   2. Windows
      1. Open Control Panel go to System, Advanced system settings, **Environment Variables** button.
      2. At the System Variables section, click New.
      3. Set `M2_HOME` and point to the root of maven folder.
      4. Search for the variable `Path` in the list, click on it and press Edit.
      5. Put the maven bin folder right after java home:

         ```bat
         %JAVA_HOME%\bin;%M2_HOME%\bin;
         ```

      6. Set the variable `MAVEN_OPTS`.

         ```bat
         MAVEN_OPTS=-Xmx1024m
         ```

      7. The result should be similar to:

         ```text
         Apache Maven 3.9.16 (2bdd9fddda4b155ebf8000e807eb73fd829a51d5)
         Maven home: C:\data\apache-maven-3.9.16
         Java version: 17.0.20.1, vendor: Eclipse Adoptium, runtime: C:\Program Files\Eclipse Adoptium\jdk-17.0.20.1+1
         Default locale: en_US, platform encoding: Cp1252
         OS name: "windows 11", version: "10.0", arch: "amd64", family: "windows"
         ```

#### RabbitMQ

Run it from the image the integration build is verified against:

```bash
docker run -d --name dsh-rabbitmq -p 127.0.0.1:5672:5672 rabbitmq:3
```

RabbitMQ needs no set-up: the application connects as its default `guest` user. Stop it with
`docker stop dsh-rabbitmq`, and start it again with `docker start`.

#### Building From Sources

1. Configure Maven's user settings as described in
   [Maven Settings for GitHub Packages](#maven-settings-for-github-packages) below, which is what
   lets Maven resolve the parent POM `com.mriss.mriss-parent:products`.
2. At the root dsh folder type:

   ```bash
   mvn clean install
   ```

This runs the unit tests only, and needs no RabbitMQ running. The integration tests run with
`mvn clean install -DintegrationTests`, which starts its own RabbitMQ container, so it needs a
running Docker daemon.

## Configuration

### Maven Settings for GitHub Packages

The parent POM `com.mriss.mriss-parent:products` is published to GitHub Packages, so no build
of this repository resolves until your `~/.m2/settings.xml` authenticates against that registry.
Three server ids and one property are needed — the same four things that
`.github/workflows/ci.yml` writes into its own `settings.xml`:

| Entry | Used for |
| --- | --- |
| server `MRISS-Projects-maven-repo` | resolving the parent POM and other MRISS artifacts |
| server `MRISS-Projects-maven-repo-plugins` | resolving MRISS Maven plugins |
| server `github.com` | `maven-scm-plugin`, when a `-Ddeployment` build commits the regenerated `README.md` |
| property `github.personal.token` | `maven-changes-plugin`, which reads the closed milestone issues that go into the generated `README.md`. It is a Maven property, not a server credential — the `readme-generation` profile in `parent-poms` wires it into the plugin's `personalToken` parameter — so **omitting it fails silently**: `failOnError` is `false`, the issue list is never produced, and the generated `README.md` comes out with an empty Release Notes section |

The credential is one and the same classic personal access token, carrying `read:packages` and
nothing else, issued from an account with read access to the `MRISS-Projects` organisation. This
repository is public, so no issue-reading scope is required on top. Paste it into all four places
in your own `~/.m2/settings.xml`; it is never committed to this repository. The CI side of the same
token is described under Secrets in `docs/devops/README.md`.

```xml
<settings>
  <servers>
    <server>
      <id>MRISS-Projects-maven-repo</id>
      <username>YOUR-GITHUB-USERNAME</username>
      <password>YOUR-PACKAGES-READ-TOKEN</password>
    </server>
    <server>
      <id>MRISS-Projects-maven-repo-plugins</id>
      <username>YOUR-GITHUB-USERNAME</username>
      <password>YOUR-PACKAGES-READ-TOKEN</password>
    </server>
    <server>
      <id>github.com</id>
      <username>YOUR-GITHUB-USERNAME</username>
      <password>YOUR-PACKAGES-READ-TOKEN</password>
    </server>
  </servers>
  <profiles>
    <profile>
      <id>github-packages</id>
      <properties>
        <github.personal.token>YOUR-PACKAGES-READ-TOKEN</github.personal.token>
      </properties>
      <repositories>
        <repository>
          <id>MRISS-Projects-maven-repo</id>
          <url>https://maven.pkg.github.com/MRISS-Projects/maven-repo</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>true</enabled></snapshots>
        </repository>
      </repositories>
      <pluginRepositories>
        <pluginRepository>
          <id>MRISS-Projects-maven-repo-plugins</id>
          <url>https://maven.pkg.github.com/MRISS-Projects/maven-repo</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>true</enabled></snapshots>
        </pluginRepository>
      </pluginRepositories>
    </profile>
  </profiles>
  <activeProfiles>
    <activeProfile>github-packages</activeProfile>
  </activeProfiles>
</settings>
```

## Usage

With RabbitMQ running and the build done, start the application in either of two ways.

### Running the Jar

```bash
java -jar dsh-rest-api/target/dsh-rest-api-<version>.jar
```

The RabbitMQ address can be overridden when starting it:

```bash
java -jar dsh-rest-api/target/dsh-rest-api-<version>.jar \
  --spring.rabbitmq.host=localhost --spring.rabbitmq.port=5672
```

### Running with the Spring Boot Maven Plugin

From the `dsh-rest-api` folder:

```bash
mvn spring-boot:run
```

Either way, the application is up when the log shows a line like:

```text
c.m.dsh.restapi.DshRestApplication - Started DshRestApplication in 9.385 seconds
```

### Where Documents Are Kept

A document's record and its file are kept apart. Nothing has to be installed for either: a run
with no profile is for trying DSH out and for tests, not a deployment.

* **The record** is kept in memory, and is lost when the application stops. Its store is selected
  by `dsh.persistence`. The default, and the only value until the Firestore store arrives, is
  `memory`. Any other value stops the startup.
* **The file** is kept in a directory, and outlives the run. By default the directory is
  `dsh-<user name>/files` under the operating system's temporary directory, such as `/tmp` on
  Linux or `%TEMP%` on Windows. `dsh.storage.local-directory` moves it. The store is selected by
  `dsh.file-store`. The default, and the only value until the Cloud Storage store arrives, is
  `local`. Any other value stops the startup.

DSH removes none of those files: delete the directory when you no longer want them. The operating
system may clean its temporary directory, even while DSH runs, so set
`dsh.storage.local-directory` to keep them. On Linux and macOS, DSH creates the directory for its
owner only, and refuses the default one when another user made it first: every submission then
fails, and the log says so. Set `dsh.storage.local-directory` to a directory of your own.

### Calling the API

The REST API has the two operations of the document resource:

* **submit**, `POST /v1/dsh/document/submit`: uploads a PDF file (`contents`) with a `title`, and
  returns a token. If the submission fails, the token is `ERROR` and the message says why.
* **status**, `GET /v1/dsh/document/status/{token}`: returns the processing status of the document
  the token was issued for. Right after a submit it can show `QUEUED_FOR_INDEXING` for a moment;
  a document then ends at `QUEUED_FOR_INDEXING_SUCCESS`: stored, and its id queued for
  indexing. It shows `QUEUED_FOR_INDEXING_ERROR` if the id could not be queued, and an unknown
  token returns `TOKEN_NOT_FOUND`. No later status is reached until the indexing stage exists.

Submit a PDF file, then ask for its status with the token the submit returned:

```bash
curl -F title="My document" -F contents=@/path/to/file.pdf \
  http://localhost:8080/v1/dsh/document/submit
curl http://localhost:8080/v1/dsh/document/status/<token>
```

The API description, in OpenAPI 3 format, is served at
`http://localhost:8080/v3/api-docs`. The Swagger UI, at
`http://localhost:8080/swagger-ui.html`, lists both operations and can call them from the browser.

## Release Notes

${issues.text.list}
