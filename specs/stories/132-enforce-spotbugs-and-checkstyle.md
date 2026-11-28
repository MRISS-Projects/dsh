---
issue: 132
slug: enforce-spotbugs-and-checkstyle
parent_branch: DEVELOP
wave: 1
milestone: 0.4.0-SNAPSHOT
---

# Story 132 — Enforce SpotBugs and Checkstyle in the build and publish their reports

## 1. Story

**As a** DSH developer, human or agent
**I want** SpotBugs and Checkstyle to run on every build, fail it on violations, and publish their
reports on the Maven site
**So that** defects and style drift are caught in the PR where they are introduced, rather than
found later by reading code, before Wave 1's interface extraction and the Spring Boot upgrade start
moving large amounts of it

## 2. Context

- Wave: 1 (`specs/product/PRD.md` §4). `#132` has no fixed step in the wave's order of work, but it
  lands before tasks 9 and 10, so that the new `dsh-data` code is written to the analysers' rules,
  and before `#148`, because it changes the build. DSH milestone `0.4.0-SNAPSHOT`.
- Issue: [#132](https://github.com/MRISS-Projects/dsh/issues/132), label `enhancement`.
- Parent branch: `DEVELOP`, at `e601d0765` when this spec was written. The task branch is
  `issue-132-enforce-spotbugs-and-checkstyle`.
- The issue predates `#177` and `#167`. Its "38 production source files" and its affected modules
  `dsh-solr` and `dsh-doc-indexer-worker` are stale: today only `dsh-data` (11 files) and
  `dsh-rest-api` (14 files) have production sources, 25 files, with 24 test files beside them.
  `dsh-doc-indexer`, the two extractors, `dsh-test-dataset` and `dsh-coverage-report` have none.

### 2.1 What exists today

- Neither analyser appears anywhere in DSH or in parent-poms. `java-conventions.md`, "Code Style",
  says "Follow Google Java Style Guide" and "Maximum line length: 120 characters". Nothing enforces
  either, and the code does not follow Google's indentation: 23 of the 25 production files indent
  with tabs.
- Every file in DSH's index is LF already (`git ls-files --eol`: 259 `i/lf`, 23 binary, 4 empty).
  There is no `.gitattributes`. The owner's checkout has `core.autocrlf=input`, which keeps LF on
  checkout, but nothing guarantees it for another contributor or a file written outside git.
- parent-poms `master` is `3.12.0-SNAPSHOT` with nothing on it since the 3.11.2 release
  (`80bf92de`). Its milestone `3.12.0-SNAPSHOT` holds `parent-poms#90` and `#109`.
- No other active repository inherits parent-poms: `radio` has no parent, and
  `mail-processor-service` is pinned to 3.6.3. Turning the checks on in `products` breaks nobody
  else.

### 2.2 The probe, 2026-11-20

Both analysers were run once over a clean build of `DEVELOP`, report-only, before this spec was
written. Logs in `.logs/` (not committed).

**SpotBugs**, effort Max: 27 findings at threshold Low, **19 at threshold Medium**:

| Module | Class | Pattern | Count |
|---|---|---|---|
| dsh-data | `Document` | `CT_CONSTRUCTOR_THROW` | 5 |
| dsh-data | `Document` | `EI_EXPOSE_REP`, `EI_EXPOSE_REP2` | 2 |
| dsh-data | `Document` | `FS_BAD_DATE_FORMAT_FLAG_COMBO` | 1 |
| dsh-data | `KeywordSorter`, `SentenceSorter` | `SING_SINGLETON_GETTER_NOT_SYNCHRONIZED` | 2 |
| dsh-data | `KeywordSorter`, `SentenceSorter` | `CO_COMPARETO_INCORRECT_FLOATING` | 2 |
| dsh-rest-api | `DocumentSubmissionServiceImpl` | `AT_STALE_THREAD_WRITE_OF_PRIMITIVE` | 1 |
| dsh-rest-api | `DocumentSubmissionServiceImpl`, `DocumentQueueServiceImpl` | `NN_NAKED_NOTIFY` | 2 |
| dsh-rest-api | `DocumentSubmissionException` | `EI_EXPOSE_REP`, `EI_EXPOSE_REP2` | 2 |
| dsh-rest-api | `DocumentEnqueueResponseMessageHandler`, `DocumentSubmissionServiceImpl` | `EI_EXPOSE_REP2` | 2 |

Two of them are real defects, not style:

- `Document` builds its token prefix with `new SimpleDateFormat("YYYYMMdd")`. `YYYY` is the
  week-based year, so a document submitted on 2024-12-30 gets the prefix `20251230`.
- `KeywordSorter.getInstance()` and `SentenceSorter.getInstance()` initialise a static field lazily
  without synchronisation.

A third looked like one and is not. `DocumentSubmissionServiceImpl` writes `storeDocument` and
`document` on the request thread and reads them in an `@Async` method on an executor thread. This
spec first said there was no happens-before edge between the two. **Corrected after step 5's
review:** there is one. `@Async` hands the call to an executor, and submitting a task to an
`Executor` happens-before the task runs, so the executor thread sees both writes. SpotBugs cannot
see that edge through Spring's proxy. Making the fields `volatile` (§3.5) clears the finding and is
redundant but harmless.

**Checkstyle**, Google's ruleset (`google_checks.xml` of Checkstyle 9.3):

- As shipped, over main sources: 1,591 findings, of which 1,419 are `FileTabCharacter` and
  `Indentation`.
- With the ruleset this story adopts (§3.1: indentation 4, line length 120), over a copy of the code
  with tabs expanded to four spaces: **0 indentation findings, 149 in main sources and 126 in test
  sources, 275 in all**. The largest groups are `CustomImportOrder` (104), `NeedBraces` (40),
  Javadoc rules (73) and `LineLength` (19).

The Sun ruleset was also run, 665 findings over main sources, dominated by `FinalParameters`,
`DesignForExtension` and `JavadocVariable`. It is not adopted (§3.2).

## 3. Design

### 3.1 Decisions agreed with the owner on 2026-11-20

1. **Checkstyle: Google's ruleset, except indentation, which is four spaces.** No tabs. Line length
   120, as `java-conventions.md` already says.
2. **Line endings are always LF.**
3. **parent-poms goes as a hotfix, 3.11.3, carrying only this story's upstream issue.** The
   precedent is 3.11.1 (`efe85b4e`) and 3.11.2 (`4e0aa3b3`): `master` is re-versioned to the hotfix
   `SNAPSHOT`, not branched.
4. **The ruleset ships in a new parent-poms jar module** (option 1 of three). Google's built-in
   `google_checks.xml` hard-codes two-space indentation and no property overrides it, so a ruleset
   of our own is needed, and a jar is how Maven shares one.
5. **Defaults the owner accepted:** plugin versions and configuration live in parent-poms
   `products`; Checkstyle fails on any finding and checks main and test sources; SpotBugs runs at
   effort Max, threshold Medium, main sources only; existing findings are fixed, not baselined; the
   tab conversion is one whitespace-only commit listed in `.git-blame-ignore-revs`; LF is enforced
   by a Checkstyle rule for Java and by `.gitattributes` for every text file.

### 3.2 Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| A ruleset jar in parent-poms, loaded from the plugins' classpath | One more module and artifact; versioned and released with parent-poms | **Chosen** |
| Google's file unchanged, indentation and tab checks suppressed | No indentation enforcement at all; the suppression file still needs a way to reach DSH | Rejected |
| `configLocation` as a raw GitHub URL into parent-poms | Network at build time; not tied to the release; works against `parent-poms#92`, the offline repository | Rejected |
| Sun's ruleset instead of Google's | 665 findings, mostly rules that fight Spring idioms; contradicts `java-conventions.md` | Rejected |

**The version reference.** The ruleset jar is a reactor module that inherits the root's version,
and `products` names it with a **literal** version: `${project.version}` would be interpolated in
the consumer, as DSH's own version, and a property declared in `products` is one a consumer could
override.

**Corrected after step 5's review.** This section first said, from a probe on 2026-11-20 in a
throwaway three-module reactor, that the release's root `versions:set -N` rewrites the literal, so
`deploy.yml` needed no change. In parent-poms it does not: the root's `versions-maven-plugin`
configuration sets `processDependencies` to `false`, and the probe's reactor had no such
configuration. The release would have frozen a `products-3.11.3` naming a `build-tools` SNAPSHOT
that is never deployed. parent-poms#116 now rewrites the literal in `deploy.yml` with a tested
script, `.github/scripts/set-build-tools-version.sh`; a dry run of the release's version steps
confirmed both the defect and the fix (§7.7).

### 3.3 Upstream: parent-poms

The issue opened in `MRISS-Projects/parent-poms`, on the owner's go, is
[`parent-poms#116`](https://github.com/MRISS-Projects/parent-poms/issues/116), label `task`,
milestone `3.11.3-SNAPSHOT` (number 27). Its body is the text below, plus one sentence naming
Checkstyle 12.3.1:

> **Ship a shared Checkstyle ruleset and enforce Checkstyle and SpotBugs in products**
>
> Add a `build-tools` jar module holding a Checkstyle ruleset derived from Checkstyle's
> `google_checks.xml`: indentation of four spaces, line length 120, every finding an error, and
> LF line endings required. In `products/pom.xml`, bind `checkstyle:check` and `spotbugs:check` to
> `verify`, failing the build on any finding, and add both reports to `<reporting>`. Checkstyle
> covers main and test sources; SpotBugs runs at effort Max, threshold Medium, on main sources.
> A consumer suppresses a finding in an optional file at its module root, with a reason.
>
> DSH is the only product on the current `products`; `mail-processor-service` is pinned to 3.6.3.
> Asked for by `MRISS-Projects/dsh#132`. Ships alone in hotfix 3.11.3, released when DSH is green
> against it.

The change:

- **Re-version** the POMs at `3.12.0-SNAPSHOT` to `3.11.3-SNAPSHOT`, by hand, as `4e0aa3b3` did, not
  with `set-version.sh` (its `release:update-versions` also moves the independently released
  modules' parents and reformats every POM).
- **`build-tools/`**, a new root-level jar module, parent `mriss-parent`, no `<version>` of its own,
  listed in the root `<modules>` **before** `products`, so that the release's recursion deploys it
  first. It holds one resource, `mriss/checkstyle.xml`, and no Java. Its site descriptor and any
  other files the release's per-module `site-deploy` needs follow the `framework` module.
- **The ruleset**, `build-tools/src/main/resources/mriss/checkstyle.xml`, is Checkstyle's own
  `google_checks.xml` **from the Checkstyle version the plugin is configured with**, with exactly
  these changes, each marked by a comment:
  - `Indentation`: `basicOffset` 4, `braceAdjustment` 0, `caseIndent` 4, `throwsIndent` 8,
    `lineWrappingIndentation` 8, `arrayInitIndent` 4.
  - `LineLength`: `max` 120.
  - The checker's default `severity`: `error`.
  - Added: `NewlineAtEndOfFile` with `lineSeparator` `lf`, and a `RegexpMultiline` whose `format`
    is `\r` and whose message says the file has a CR line ending.
  - Google's `SuppressionFilter` and `SuppressWarningsFilter` stay. The filter's file property is
    expanded by the plugin (below) to the module's optional `checkstyle-suppressions.xml`.
- **Root `pom.xml`**, `<properties>`, beside the other plugin versions: the
  `maven-checkstyle-plugin` version, the `com.puppycrawl.tools:checkstyle` version and the
  `spotbugs-maven-plugin` version. The builder takes the latest releases on Maven Central that run
  on Java 17 and records them in §7.
- **`products/pom.xml`**:
  - `pluginManagement`: `maven-checkstyle-plugin` with two dependencies, `checkstyle` at its
    property and `com.mriss:build-tools` at the literal `3.11.3-SNAPSHOT`, with a comment saying why
    the literal (§3.2). Configuration: `configLocation` `mriss/checkstyle.xml`,
    `includeTestSourceDirectory` true, `consoleOutput` true, `failOnViolation` true,
    `violationSeverity` `error`, and the `propertyExpansion` that points the suppression filter at
    `${project.basedir}/checkstyle-suppressions.xml`. `spotbugs-maven-plugin` with `effort` `Max`,
    `threshold` `Medium`, `includeTests` false, `failOnError` true.
  - `plugins`: both plugins' `check` goals bound to `verify`.
  - A profile activated by `<file><exists>${basedir}/spotbugs-exclude.xml</exists></file>` that sets
    SpotBugs' `excludeFilterFile` to that file. Without the profile, a missing file would fail every
    module that has nothing to suppress.
  - `<reporting>`: the Checkstyle `checkstyle` report and the SpotBugs `spotbugs` report. A
    `<reporting>` plugin cannot declare dependencies; Maven applies the build section's
    dependencies of the same plugin to the report, which is what makes `mriss/checkstyle.xml`
    resolvable there. Verified by AC002, not assumed.
- **parent-poms' own process applies** (`parent-poms-specs-on-master`): a task branch off `master`,
  a spec at `specs/116-shared-checkstyle-ruleset.md` laid out as `specs/114-spring-boot-4-1-1.md`
  is, with this section as its design, then a pull request.

**No snapshot deploy.** DSH validates against the `SNAPSHOT` installed locally by `mvn -B install`
in parent-poms. DSH's pull request builds against the released 3.11.3 from its first CI run (§3.7),
as `#120`'s did against 3.11.2.

### 3.4 DSH: line endings and the tab conversion

1. **`.gitattributes`** at the root: `* text=auto eol=lf`, plus `binary` for the binary types the
   repository holds (`*.pdf`, `*.jpg`, `*.png`, `*.jar`, and whatever else `git ls-files --eol`
   lists as `-text`). `git add --renormalize .` afterwards must change nothing, since the index is
   already LF; the commit records that it did not.
2. **The tab conversion**, one commit touching only whitespace: every tracked `*.java`, main and
   test, has each tab replaced to four-column stops (`expand -t4` semantics). `git diff -w` of the
   commit is empty, and the commit message says so. POMs, XML and other files keep their
   indentation; Checkstyle reads only Java.
3. **`.git-blame-ignore-revs`** at the root, a separate commit naming the conversion's SHA, with a
   comment line saying what it is. GitHub's blame view reads the file by that name; a local
   `git blame` needs `git config blame.ignoreRevsFile .git-blame-ignore-revs`, which
   `java-conventions.md` mentions (§3.6).

### 3.5 DSH: the findings

The 19 SpotBugs findings and the 275 Checkstyle findings are fixed, except where a fix would be
wrong. A suppression goes in the module's `spotbugs-exclude.xml` or `checkstyle-suppressions.xml`,
each entry preceded by an XML comment stating its reason. The expected dispositions:

| Finding | Disposition |
|---|---|
| `FS_BAD_DATE_FORMAT_FLAG_COMBO`, `Document` | **Fix, test first.** The prefix becomes calendar year: `java.time` with `yyyyMMdd` (or `BASIC_ISO_DATE`), extracted to a package-private method taking a `LocalDate`. The red test: 2024-12-30 gives `20241230`, not `20251230` |
| `SING_SINGLETON_GETTER_NOT_SYNCHRONIZED` ×2 | **Fix.** `private static final` instance, initialised eagerly. Clears `LI_LAZY_INIT_STATIC` too |
| `CO_COMPARETO_INCORRECT_FLOATING` ×2 | **Fix.** `Double.compare(o2.getScore(), o1.getScore())`, descending as today. Differs from today only for `NaN` and `-0.0`; the existing sorter tests are the evidence |
| `CT_CONSTRUCTOR_THROW` ×5, `Document` | **Fix.** `Document` becomes `final`; nothing extends or mocks it (checked) |
| `EI_EXPOSE_REP`, `EI_EXPOSE_REP2`, `Document` | **Fix.** Defensive copies of the `byte[]` contents in and out |
| `AT_STALE_THREAD_WRITE_OF_PRIMITIVE` | **Fix.** `storeDocument` and `document` become `volatile`. Redundant, since the executor hand-off already publishes both writes (§2.2), but it clears the finding |
| `NN_NAKED_NOTIFY` ×2 | **Fix.** Delete both `synchronized (this) { this.notifyAll(); }` blocks. No thread waits on either monitor: the only `wait` calls are in `DocumentResourceIT`, on the test's own instance, as timed sleeps |
| `EI_EXPOSE_REP`, `EI_EXPOSE_REP2`, `DocumentSubmissionException` | **Suppress.** The exception carries the failed document by contract; no production code reads it yet |
| `EI_EXPOSE_REP2`, `DocumentEnqueueResponseMessageHandler`, `DocumentSubmissionServiceImpl` | **Suppress.** Each stores a collaborator it is given to update, by design |
| Checkstyle, all 275 | **Fix.** Import order, braces, Javadoc, line length, names. A Javadoc finding is fixed with a real comment, not a placeholder |

That is 4 SpotBugs suppressions expected and none for Checkstyle. A disposition may change during
the build, if the fix proves wrong; §7 records each change and the final count, which AC005 needs.
The SpotBugs fixes in `dsh-rest-api` touch code that Wave 2 task 1 rewrites, and are kept minimal
for that reason.

### 3.6 DSH: the build and the documents

- **Root `pom.xml`**: the parent becomes `3.11.3-SNAPSHOT` while building, and `3.11.3` at §3.7's
  re-pin, with a comment in the style of the current one. No SpotBugs or Checkstyle configuration is
  declared in any DSH POM (AC003). The suppression files are the only DSH-side configuration.
- **`.github/copilot/rules/java-conventions.md`**, "Code Style" (AC006): Google Java Style except
  indentation, four spaces and no tabs; line length 120; LF line endings. Then: both checks run at
  `verify` and fail the build; their configuration is inherited from parent-poms (`build-tools`'s
  `mriss/checkstyle.xml`, and `products/pom.xml`), so grepping DSH will not find it; a finding is
  suppressed only in the module's `checkstyle-suppressions.xml` or `spotbugs-exclude.xml`, with an
  XML comment giving the reason, never by weakening the shared ruleset; `checkstyle.skip` and
  `spotbugs.skip` exist but no gate may be run with them; and the `blame.ignoreRevsFile` setting.
- **`CLAUDE.md`**, "Quality gates": one sentence after gate 2's inheritance note, saying Checkstyle
  and SpotBugs are also bound to `verify`, inherited from parent-poms, with a pointer to
  `java-conventions.md`. "Commands": the `-U` paragraph names 3.11.3 and `#132`.
- **`docs/devops/README.md`**, "Parent POM": the pin is `products:3.11.3` since `#132`, with the
  release date.

### 3.7 The release and the re-pin

The order, each step needing the owner's go where it is the owner's:

1. parent-poms is built and installed locally at `3.11.3-SNAPSHOT`; DSH builds green against it.
2. Step 5's local review covers the DSH diff and the parent-poms diff, and finishes, and the owner
   triages its findings.
3. The owner merges the parent-poms pull request and closes its issue; milestone `3.11.3-SNAPSHOT`
   has nothing open.
4. The milestone is renamed `3.11.3`, on the owner's go.
5. parent-poms `deploy.yml` is dispatched with `release_type: releases`, on the owner's go and only
   when no review touching parent-poms is running. It tags `mriss-parent-3.11.3` and moves `master`
   back to `3.12.0-SNAPSHOT`. The released `products-3.11.3.pom` is checked to name
   `build-tools` `3.11.3`, and `master`'s to name `3.12.0-SNAPSHOT`: §3.2's dry run, confirmed on the
   real release.
6. DSH re-pins to `3.11.3`; gate 1 runs again against the released parent.
7. Step 6 pushes; the pull request's CI builds against the release from its first run.

### 3.8 Out of scope

- PMD, Error Prone, SonarQube, any other analyser. Changing the coverage gate.
- Checkstyle in an IDE, a pre-commit hook, or an `.editorconfig`.
- Indentation of POMs, XML, YAML and scripts. `dsh-rest-api/pom.xml` keeps its tabs.
- `.gitattributes` in parent-poms or any other repository.
- Rolling the checks out to other products; only DSH's compliance is in scope.
- Rewriting the AMQP submission flow beyond §3.5's fixes: Wave 2 task 1.

### 3.9 Risks

- **The report may not resolve the ruleset.** If the build section's plugin dependencies do not
  reach `<reporting>` on this Maven and site-plugin line, the Checkstyle report fails to load
  `mriss/checkstyle.xml`. Fallback: the report's `configLocation` points at the file `check`
  writes, `${project.build.directory}/checkstyle-checker.xml`. AC002 decides.
- **The release's per-module `site-deploy` may need files the new module lacks.** Mitigated by
  copying `framework`'s site files; seen at the latest in step 5 of §3.7, which is why the released
  POMs are inspected there.
- **A released 3.11.3 is frozen.** A defect found afterwards needs 3.11.4. Hence the release waits
  for step 5's review.
- **parent-poms `master` stays at `3.11.3-SNAPSHOT`** until the release; `#90` and `#109` wait, as
  for 3.11.1 and 3.11.2.
- **The tab conversion collides with open branches.** None is open against `DEVELOP` today besides
  this one; the conversion is the first DSH code commit, so anything that branches later starts
  from it.
- **Checks on `pom`-packaged modules.** Both `check` goals run on DSH's aggregator POMs and on
  parent-poms' own `products`. Each must pass or skip cleanly with no sources; the first parent-poms
  build shows it.

### 3.10 Follow-ups

None planned. A disposition in §3.5 that turns into a larger change becomes a new DSH issue, put to
the owner before it is opened.

## 4. Acceptance criteria and verification

| AC | Check | Expected | Where |
|---|---|---|---|
| AC001 | A deliberate violation of each kind in `dsh-data`, one at a time: a tab in a Java file, a CRLF line ending, and a `SimpleDateFormat("YYYY…")`; then each removed | each fails `mvn -B clean install` at `checkstyle:check` or `spotbugs:check`; green once removed. Not committed; recorded in §7 | §7 |
| AC002 | `mvn -B site` over the reactor (or `-pl dsh-data,dsh-rest-api`) | `target/site/checkstyle.html` and `target/site/spotbugs.html` in both modules, each listing zero violations | §7 |
| AC003 | DSH's POMs grepped for `checkstyle` and `spotbugs`; the root `<parent>` | no plugin configuration; parent `products:3.11.3`, released | §7 |
| AC004 | `mvn -B clean install` against the released 3.11.3 | `maven exit=0`; `jacoco:check` and the coverage-data guard pass in every module | §7 |
| AC005 | `checkstyle-suppressions.xml` and `spotbugs-exclude.xml` in each module | every entry carries a reason; the total recorded in §7 | §7 |
| AC006 | The diff of `java-conventions.md` | §3.6's content | diff |

Gate 3 does not apply: no external-system or REST entry-point code changes behaviour. The
`DocumentSubmissionServiceImpl` and `DocumentQueueServiceImpl` edits are a memory-visibility fix
and the removal of dead `notifyAll` calls. Gate 3 is run anyway, once, before step 5, because they
sit on the AMQP path: `mvn -B clean verify -DintegrationTests -pl dsh-rest-api -amd`.

## 5. Files to change

| Repository | File | Change |
|---|---|---|
| parent-poms | the eight POMs at `3.12.0-SNAPSHOT` | re-version to `3.11.3-SNAPSHOT` |
| parent-poms | `pom.xml` | `<modules>`, three version properties |
| parent-poms | `build-tools/pom.xml`, `build-tools/src/main/resources/mriss/checkstyle.xml`, site files | new |
| parent-poms | `products/pom.xml` | §3.3 |
| parent-poms | `specs/116-shared-checkstyle-ruleset.md` | its spec |
| dsh | `.gitattributes`, `.git-blame-ignore-revs` | new, §3.4 |
| dsh | every tracked `*.java` | tab conversion, §3.4 |
| dsh | `Document.java`, `KeywordSorter.java`, `SentenceSorter.java`, their tests | §3.5 |
| dsh | `DocumentSubmissionServiceImpl.java`, `DocumentQueueServiceImpl.java`, their tests | §3.5 |
| dsh | the Java files Checkstyle flags | §3.5 |
| dsh | `dsh-rest-api/spotbugs-exclude.xml` (and any other suppression file needed) | new, §3.5 |
| dsh | `pom.xml` | parent pin, §3.6 |
| dsh | `java-conventions.md`, `CLAUDE.md`, `docs/devops/README.md` | §3.6 |
| dsh | `specs/stories/132-enforce-spotbugs-and-checkstyle.md` | this spec, §7 filled in |

## 6. Implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: use superpowers:executing-plans. Steps use checkbox
> (`- [ ]`) syntax. Tasks run in order.

**Goal:** DSH builds with Checkstyle and SpotBugs enforced at `verify` and reported on its site, both
configured in parent-poms 3.11.3, with every existing finding fixed or suppressed with a reason.

**Architecture:** the upstream change first, installed locally. Then DSH in green steps: LF, the tab
conversion, the findings module by module against the local `SNAPSHOT`, the documents. The release
and the re-pin come after step 5's review.

**Tech stack:** Maven 3.9.16, Java 17, maven-checkstyle-plugin and Checkstyle, spotbugs-maven-plugin
(versions chosen in Task 2 and recorded in §7), Spring Boot 4.1.1, JUnit Jupiter, Mockito.

**Spec:** this file.

### Global constraints

- Every Maven run is logged to `.logs/` with its exit code reported (`CLAUDE.md`, "Always log local
  Maven runs"). Never pipe `mvn` into `tail`. Maven is `~/apps/apache-maven-3.9.16`, JDK 17 is
  `~/apps/jdk-17.0.20.1+1` (set `JAVA_HOME` and `PATH` per command; the default `java` is 24); the
  local repository is `D:\.m2\repository`.
- Commands run in Git Bash. markdownlint needs `PATH="$HOME/apps/node-v24.21.0-win-x64:$PATH"`.
- Java files are four-space indented from Task 4 on. POMs keep theirs (parent-poms four spaces,
  `dsh-rest-api/pom.xml` tabs).
- The plugins' `failOnViolation` and `failOnError` are set explicitly in `products`, so
  `-Dcheckstyle.failOnViolation=false` and the like have no effect; a red run stops at the first
  failing module. Never pass `-Dcheckstyle.skip`, `-Dspotbugs.skip`, `-Denforcer.skip=true` or
  `-Dcoverage.data.check.skip` to a gate.
- The shared ruleset is never weakened to make DSH pass. A finding is fixed, or suppressed in the
  module's file with an XML comment giving the reason (§3.5).
- DSH commits are `build(#132): …`, `fix(#132): …`, `style(#132): …`, `test(#132): …` and
  `docs(#132): …`; parent-poms commits use its issue number. Each ends with the session's
  attribution lines. Commits stage named files, never `git add -A`. Nothing is pushed in DSH before
  §3.7 step 7. Claude neither merges a pull request, nor closes an issue, nor dispatches a release
  without the owner's go.

### Review focus

The conditions the spec implies that no unit test exercises, most likely to bite first. Each is
pinned by the step named.

1. **A clone made with `core.autocrlf=true`** must still check out LF, or Checkstyle fails every
   Java file on that machine. Task 3 step 3.
2. **A module with nothing to analyse or suppress** (the aggregators, `dsh-doc-indexer`, the
   extractors, `dsh-test-dataset`, `dsh-coverage-report`, and parent-poms' own `products`) must
   pass `verify`, with SpotBugs' exclude profile inactive. Task 2 step 6 and Task 9 step 1.
3. **The site report must load `mriss/checkstyle.xml`** through the build section's dependency
   (§3.9). Task 9 step 3.
4. **`Document`'s contents must not be shared** with the array passed in or the array handed out.
   Task 6 step 5.
5. **The released `build-tools` jar must resolve from GitHub Packages** with nothing cached, or the
   pull request's CI fails where the local build passed. Task 10 step 2.

### Task 1: Baseline

- [x] **Step 1:** Gate 1 on the untouched branch:

  ```bash
  mkdir -p .logs
  export JAVA_HOME="$HOME/apps/jdk-17.0.20.1+1" PATH="$HOME/apps/jdk-17.0.20.1+1/bin:$PATH"
  mvn -B clean install > .logs/mvn-clean-install-baseline.log 2>&1 &
  MVN_PID=$!
  echo "Monitor with:  tail -f .logs/mvn-clean-install-baseline.log"
  wait $MVN_PID; echo "maven exit=$?"
  ```

  Expected: `maven exit=0`.
- [x] **Step 2:** Record each module's surefire total in §7:
  `grep -E '^\[(INFO|WARNING|ERROR)\] (Building |Tests run: [0-9]+)' .logs/mvn-clean-install-baseline.log | grep -v ' - in '`.

### Task 2: Upstream, parent-poms

Run in `C:/Users/marce/github/parent-poms`. The issue and the milestone are created only on the
owner's go, which approves §3.3's text.

**Files:** the eight POMs at `3.12.0-SNAPSHOT`; `pom.xml`; `build-tools/pom.xml`;
`build-tools/src/main/resources/mriss/checkstyle.xml`; `build-tools`'s site files;
`products/pom.xml`; `specs/116-shared-checkstyle-ruleset.md`.

- [x] **Step 1:** Create milestone `3.11.3-SNAPSHOT`
  (`gh api repos/MRISS-Projects/parent-poms/milestones -f title=3.11.3-SNAPSHOT`), then open
  §3.3's issue in it:

  ```bash
  gh issue create -R MRISS-Projects/parent-poms --label task --milestone 3.11.3-SNAPSHOT \
    --title "Ship a shared Checkstyle ruleset and enforce Checkstyle and SpotBugs in products" \
    --body-file "$BODY"
  ```

  `$BODY` is a scratchpad file holding §3.3's quoted body with the blockquote markers removed.
  Write the issue number into §3.3 and §5 of this spec.
- [x] **Step 2:** `git checkout master && git pull && git checkout -b issue-116-shared-checkstyle-ruleset`.
  Write the spec in `specs/114-spring-boot-4-1-1.md`'s layout: header table (issue, milestone
  `3.11.3-SNAPSHOT`, branch, "Asked for by `MRISS-Projects/dsh#132`"), goal, what is true today,
  §3.2's probe and §3.3 as the design, ACs, tasks. Commit `docs(#116): spec for the shared
  Checkstyle ruleset`.
- [x] **Step 3:** Re-version the eight POMs at `3.12.0-SNAPSHOT` to `3.11.3-SNAPSHOT` by hand.
  `git grep -n '3\.12\.0-SNAPSHOT' -- '*.xml'` returns nothing afterwards. Commit
  `build(#116): re-version master to 3.11.3-SNAPSHOT for the hotfix line`, its message saying why
  not `set-version.sh`, as `efe85b4e`'s does.
- [x] **Step 4:** Choose the versions: the latest `maven-checkstyle-plugin`,
  `com.puppycrawl.tools:checkstyle` and `com.github.spotbugs:spotbugs-maven-plugin` on Maven
  Central that run on Java 17. Extract `google_checks.xml` from that Checkstyle jar and write
  `mriss/checkstyle.xml` from it with exactly §3.3's changes, each marked by a comment. Note the
  name of the property Google's `SuppressionFilter` reads; `products`' `propertyExpansion` sets it.
- [x] **Step 5:** Add `build-tools` (module listed before `products`), the three version properties
  and `products`' configuration, profile and `<reporting>` entries, as §3.3 says, with the literal
  `3.11.3-SNAPSHOT` and its comment.
- [x] **Step 6:** Install, then inspect:

  ```bash
  mvn -B clean install > .logs/mvn-clean-install.log 2>&1 &
  MVN_PID=$!
  echo "Monitor with:  tail -f .logs/mvn-clean-install.log"
  wait $MVN_PID; echo "maven exit=$?"
  unzip -l /d/.m2/repository/com/mriss/build-tools/3.11.3-SNAPSHOT/build-tools-3.11.3-SNAPSHOT.jar | grep mriss/checkstyle.xml
  grep -n -A2 '<artifactId>build-tools</artifactId>' /d/.m2/repository/com/mriss/mriss-parent/products/3.11.3-SNAPSHOT/products-3.11.3-SNAPSHOT.pom
  ```

  Expected: `maven exit=0`, with `checkstyle:check` and `spotbugs:check` on `products` passing or
  skipping; the jar lists the ruleset; the POM names `build-tools` at `3.11.3-SNAPSHOT`. Commit
  `build(#116): ship the shared Checkstyle ruleset and enforce both analysers in products`.
- [ ] **Step 7:** Push and open the pull request into `master` after the owner approves its text.
  Its merge is needed only by §3.7 step 3.

### Task 3: LF line endings (§3.4)

**Files:** `.gitattributes`.

- [x] **Step 1:** List the binary types: `git ls-files --eol | awk '$1=="i/-text"{print $NF}' | sed 's/.*\.//' | sort -u`.
  Write `.gitattributes`: `* text=auto eol=lf`, then `*.<ext> binary` for each listed extension.
- [x] **Step 2:** `git add --renormalize . && git status --short`. Expected: only `.gitattributes`.
- [x] **Step 3:** Commit `build(#132): store and check out every text file with LF`.
- [x] **Step 4:** Review focus 1. In the scratchpad,
  `git -c core.autocrlf=true -c core.longpaths=true clone -b issue-132-enforce-spotbugs-and-checkstyle C:/Users/marce/github/dsh crlf-probe`,
  then `git -C crlf-probe ls-files --eol | grep -c 'w/crlf'`. Expected: 0. Delete `crlf-probe`
  afterwards.

### Task 4: The tab conversion (§3.4)

**Files:** every tracked `*.java`; `.git-blame-ignore-revs`.

- [x] **Step 1:** `for f in $(git ls-files '*.java'); do expand -t4 "$f" > "$f.tmp" && mv "$f.tmp" "$f"; done`.
  Then `git grep -c -P '\t' -- '*.java'` returns nothing, and `git diff -w --stat` is empty.
- [x] **Step 2:** Gate 1 to `.logs/mvn-clean-install-expanded.log`. Expected: `maven exit=0`, totals
  equal to Task 1's.
- [x] **Step 3:** Commit `style(#132): indent Java with four spaces instead of tabs`, the message
  saying the commit is whitespace only and `git diff -w` of it is empty.
- [x] **Step 4:** Write `.git-blame-ignore-revs`: a comment line naming the commit's subject, then
  its full SHA. Commit `build(#132): ignore the tab conversion in git blame`.

### Task 5: Build against the shared configuration

**Files:** `pom.xml` (left unstaged until Task 9).

- [x] **Step 1:** The root `<parent>` becomes `3.11.3-SNAPSHOT`, with a comment in the current one's
  style naming `#132` and `parent-poms#116`.
- [x] **Step 2, red:** `mvn -B clean install -pl dsh-data -am` to `.logs/mvn-clean-install-red-data.log`.
  Expected: `maven exit=1` at `dsh-data`'s `checkstyle:check`. Record the violation count and the
  per-check counts in §7, against §2.2's.

### Task 6: dsh-data (§3.5)

**Files:** `Document.java`, `KeywordSorter.java`, `SentenceSorter.java`, `DocumentTest.java`, the
other `dsh-data` Java files Checkstyle flags, and `dsh-data/checkstyle-suppressions.xml` or
`dsh-data/spotbugs-exclude.xml` only if a fix proves wrong.

**Interfaces:** Produces `static String tokenDatePrefix(LocalDate date)`, package-private in
`Document`, returning the date as `yyyyMMdd`; `getNewToken()` calls it with `LocalDate.now()`.

- [x] **Step 1, red:** in `DocumentTest`:

  ```java
  @Test
  public void tokenDatePrefix_usesTheCalendarYear() {
      assertEquals("20241230", Document.tokenDatePrefix(LocalDate.of(2024, 12, 30)));
  }
  ```

  Add `tokenDatePrefix` with today's pattern, `DateTimeFormatter.ofPattern("YYYYMMdd", Locale.US)`,
  so the test compiles and fails for the reason the fix addresses. Run
  `mvn -B test -pl dsh-data -Dtest=DocumentTest` to `.logs/mvn-test-date-red.log`. Expected: fails
  with `expected: <20241230> but was: <20251230>`.
- [x] **Step 2, green:** `tokenDatePrefix` formats with `DateTimeFormatter.BASIC_ISO_DATE`; drop
  `SimpleDateFormat` and `Date`. Rerun step 1's command. Expected: passes. Commit
  `fix(#132): the token prefix uses the calendar year, not the week-based year`.
- [x] **Step 3:** `KeywordSorter` and `SentenceSorter`: `private static final` instance created
  eagerly; `compare` returns `Double.compare(o2.getScore(), o1.getScore())`. The existing sorter
  tests pass unchanged. Commit `fix(#132): thread-safe sorter singletons and Double.compare`.
- [x] **Step 4, red:** in `DocumentTest`, review focus 4:

  ```java
  @Test
  public void originalFileContents_isNotSharedWithTheCaller() throws Exception {
      byte[] contents = {1, 2, 3};
      Document document = new Document(contents, "title");
      contents[0] = 9;
      document.getOriginalFileContents()[1] = 9;
      assertArrayEquals(new byte[] {1, 2, 3}, document.getOriginalFileContents());
  }
  ```

  Run as in step 1. Expected: fails.
- [x] **Step 5, green:** `Document` becomes `final`; the constructors store
  `originalFileContents.clone()` (null stays null) and the getter returns a clone. Rerun. Expected:
  passes. Commit `fix(#132): Document is final and copies its contents in and out`.
- [x] **Step 6:** Fix every Checkstyle finding in `dsh-data`, main and test, and any SpotBugs
  finding left. `mvn -B clean install -pl dsh-data` to `.logs/mvn-clean-install-data.log`.
  Expected: `maven exit=0`, `You have 0 Checkstyle violations`, SpotBugs `BugInstance size is 0`
  (or the suppressed ones only), `jacoco:check` passing. Commit
  `style(#132): dsh-data meets the shared Checkstyle ruleset`.

### Task 7: dsh-rest-api (§3.5)

**Files:** `DocumentSubmissionServiceImpl.java`, `DocumentQueueServiceImpl.java`, the other
`dsh-rest-api` Java files Checkstyle flags, `dsh-rest-api/spotbugs-exclude.xml`.

- [x] **Step 1, red:** `mvn -B clean install -pl dsh-rest-api` to
  `.logs/mvn-clean-install-red-rest-api.log`. Expected: `maven exit=1` at `checkstyle:check`.
  Record the counts in §7.
- [x] **Step 2:** `storeDocument` and `document` become `volatile`; delete both
  `synchronized (this) { this.notifyAll(); }` blocks. The unit tests of both classes pass unchanged.
  Commit `fix(#132): publish the submission state to the async thread and drop dead notifyAll calls`.
- [x] **Step 3:** Write `spotbugs-exclude.xml` with §3.5's four suppressions, each a `<Match>` naming
  `<Class>`, `<Bug pattern>` and, where it narrows, `<Method>` or `<Field>`, preceded by its reason
  as an XML comment. Commit `build(#132): suppress four by-design SpotBugs findings in dsh-rest-api`.
- [x] **Step 4:** Fix every Checkstyle finding in `dsh-rest-api`, main and test.
  `mvn -B clean install -pl dsh-rest-api` to `.logs/mvn-clean-install-rest-api.log`. Expected as
  Task 6 step 6. Commit `style(#132): dsh-rest-api meets the shared Checkstyle ruleset`.

### Task 8: AC001, the checks fail the build

Nothing in this task is committed. Each sub-step starts from a clean tree and ends with
`git checkout -- <file>`.

- [x] **Step 1:** In `dsh-data`'s `Keyword.java`, indent one line with a tab. Run
  `mvn -B clean install -pl dsh-data` to `.logs/mvn-ac001-tab.log`. Expected: `maven exit=1`,
  `FileTabCharacter`.
- [x] **Step 2:** Convert `Keyword.java` to CRLF (`sed -i 's/$/\r/'`). Same command, log
  `.logs/mvn-ac001-crlf.log`. Expected: `maven exit=1`, the CR rule's message.
- [x] **Step 3:** In `Document.java`, add an unused `private static final java.text.SimpleDateFormat`
  field built with `"YYYYMMdd"`. Log `.logs/mvn-ac001-spotbugs.log`. Expected: `maven exit=1` at
  `spotbugs:check`, `FS_BAD_DATE_FORMAT_FLAG_COMBO`.
- [x] **Step 4:** After reverting, rerun once, log `.logs/mvn-ac001-green.log`. Expected:
  `maven exit=0`. Record the four results in §7.

### Task 9: The documents and the gates (AC002, AC004 to AC006)

**Files:** `pom.xml`, `java-conventions.md`, `CLAUDE.md`, `docs/devops/README.md`.

- [x] **Step 1:** Gate 1 over the reactor to `.logs/mvn-clean-install.log`. Expected: `maven exit=0`;
  every module passes `checkstyle:check`, `spotbugs:check` and `jacoco:check` or skips them; unit
  totals Task 1's plus the two new tests.
- [x] **Step 2:** Gate 3, Docker running (start it from `D:\Docker\app` if `docker info` fails):
  `mvn -B clean verify -DintegrationTests -pl dsh-rest-api -amd` to `.logs/mvn-verify-it.log`.
  Expected: `maven exit=0`.
- [x] **Step 3:** AC002 and review focus 3: `mvn -B site -pl dsh-data,dsh-rest-api` to
  `.logs/mvn-site.log`, after step 1 installed everything. Expected: `maven exit=0`;
  `target/site/checkstyle.html` and `target/site/spotbugs.html` exist in both modules and report no
  violation. If the Checkstyle report cannot load the ruleset, apply §3.9's fallback in parent-poms
  `products`, reinstall, rerun, and record it in §7.
- [x] **Step 4:** AC003's half that holds now: `git grep -n -i -E 'checkstyle|spotbugs' -- '*pom.xml'`.
  Expected: no hit.
- [x] **Step 5:** §3.6's edits to `java-conventions.md`, `CLAUDE.md` and `docs/devops/README.md`;
  the pin is written as 3.11.3, which Task 10 makes true. markdownlint over the three with
  `--config .markdownlint.json`. Expected: no error.
- [x] **Step 6:** Count the suppressions in every `checkstyle-suppressions.xml` and
  `spotbugs-exclude.xml` (AC005). Write the versions, counts, totals and results into §7. Commit
  `build(#132): build against parent-poms 3.11.3-SNAPSHOT` (`pom.xml`), then
  `docs(#132): the Checkstyle and SpotBugs conventions` (the three documents and this spec).

### Task 10: After step 5's review (AC003, AC004)

- [x] **Step 1:** §3.7 steps 3 to 5, each on the owner's go. After the release, check
  `products-3.11.3.pom` in GitHub Packages names `build-tools` `3.11.3`, and parent-poms `master`'s
  `products/pom.xml` names `3.12.0-SNAPSHOT`.
- [x] **Step 2:** Review focus 5, nothing cached:

  ```bash
  R="<scratchpad>/fresh-repo"
  mvn -B dependency:get -Dmaven.repo.local="$R" -Dartifact=com.mriss:build-tools:3.11.3 > .logs/mvn-get-build-tools.log 2>&1; echo "maven exit=$?"
  mvn -B dependency:get -Dmaven.repo.local="$R" -Dartifact=com.mriss.mriss-parent:products:3.11.3:pom > .logs/mvn-get-products.log 2>&1; echo "maven exit=$?"
  ```

  Expected: `maven exit=0` both, each log showing a `Downloaded from` line for the artifact.
- [x] **Step 3:** The root `<parent>` becomes `3.11.3`. `git grep -n '3\.11\.3-SNAPSHOT'` returns
  only this spec. Gate 1 again, as Task 9 step 1. Expected: the same result.
- [x] **Step 4:** Commit `build(#132): pin the parent to the released parent-poms 3.11.3`. Fill in
  §7's release rows and commit `docs(#132): record the release and the re-pin`.
- [x] **Step 5:** Comment on `#132` naming `parent-poms#116` and 3.11.3, after the owner approves the
  text.

## 7. Verification results

Built on 2026-11-27, Maven 3.9.16, JDK 17.0.20.1, against parent-poms `3.11.3-SNAPSHOT` installed
locally from branch `issue-116-shared-checkstyle-ruleset`. Logs in `.logs/`, not committed.

### 7.1 Versions (Task 2 step 4)

| Artifact | Version | Why |
|---|---|---|
| `maven-checkstyle-plugin` | 3.6.0 | Latest on Maven Central |
| `com.puppycrawl.tools:checkstyle` | 12.3.1 | Latest that runs on Java 17: 13.0 and later are compiled for Java 21 (class major 65), 12.3.1 for 17 (61), checked in each jar |
| `spotbugs-maven-plugin` | 4.10.5.0 | Latest; SpotBugs 4.10.5, compiled for Java 11 |

The probe in §2.2 used Checkstyle 9.3, so its counts are not directly comparable with 7.3's.

### 7.2 Baseline (Task 1) and the tab conversion (Tasks 3 and 4)

- Task 1, gate 1 on the untouched branch: `maven exit=0`. Unit totals: `dsh-data` 71,
  `dsh-rest-api` 43; no other module has tests.
- Task 3, `f86b77f94`: `git add --renormalize .` changed nothing. Binary types listed by
  `git ls-files --eol`: `jpg` and `pdf`; `jar` and `png`, named in §3.4, were added though the
  repository holds none. A clone made with `core.autocrlf=true`: 0 files `w/crlf` (review focus 1).
- Task 4, `f4dbf6a52`: 29 Java files expanded, `git diff -w` empty. Every tab that was not leading
  indentation was trailing whitespace, none inside a literal. Gate 1 after it: `maven exit=0`,
  totals 71 and 43. `.git-blame-ignore-revs` in `23e0ddd8f`.

### 7.3 Findings and dispositions (Tasks 5 to 7)

Checkstyle, Java only (see 7.6), main and test sources:

| Module | Main | Test | Total | Largest groups |
|---|---|---|---|---|
| `dsh-data` | 57 | 58 | 115 | `NeedBraces` 38, `MissingJavadocMethod` 17, `MissingJavadocType` 13, `LineLength` 13, `CustomImportOrder` 12 |
| `dsh-rest-api` | 87 | 111 | 198 | `CustomImportOrder` 92, `MissingJavadocMethod` 28, `MissingJavadocType` 11, `SummaryJavadoc` 9 |

All 313 are fixed, none suppressed, except the six `AbbreviationAsWordInName` findings on `*IT`
class names, cleared upstream (7.6). SpotBugs at effort Max, threshold Medium: the 19 findings of
§2.2, every one with §3.5's disposition except one:

| Finding | Disposition | Commit |
|---|---|---|
| `FS_BAD_DATE_FORMAT_FLAG_COMBO` | Fixed, test first: red `expected: <20241230> but was: <20251230>` | `5a5341ea0` |
| `SING_SINGLETON_GETTER_NOT_SYNCHRONIZED` ×2, `CO_COMPARETO_INCORRECT_FLOATING` ×2 | Fixed; sorter tests unchanged | `560aca4b6` |
| `CT_CONSTRUCTOR_THROW` ×5, `EI_EXPOSE_REP`/`EI_EXPOSE_REP2` on `Document` | Fixed, test first: two tests, one per constructor storing contents, red `expected: <1> but was: <9>` | `9b2e1a654` |
| `AT_STALE_THREAD_WRITE_OF_PRIMITIVE`, `NN_NAKED_NOTIFY` ×2 | Fixed; the only `wait` calls confirmed to be `DocumentResourceIT`'s own. The first was never a visibility defect (§2.2): `volatile` is redundant there and clears the finding | `d6c227176` |
| `EI_EXPOSE_REP`, `EI_EXPOSE_REP2` on `DocumentSubmissionException` | Suppressed, as planned | `c5ae0af92` |
| `EI_EXPOSE_REP2` on `DocumentEnqueueResponseMessageHandler.setDocument` | Suppressed, as planned | `c5ae0af92` |
| `EI_EXPOSE_REP2` on `DocumentSubmissionServiceImpl.setMessageHandler` | **Changed: deleted, not suppressed.** The setter has no caller in main or test sources, and the field is injected by `@Autowired` on the field | `c5ae0af92` |

Other changes the fixes made: two empty test methods that held only a comment deleted
(`DocumentQueueServiceImplTest.setUp`, `DocumentSubmissionServiceImplTest.before`);
`DocumentResourceITConfiguration` moved to its own file, same package. Commits `7852c42ca` and
`a1e99f678`.

### 7.4 AC001: the checks fail the build (Task 8)

Each on `mvn -B clean install -pl dsh-data`, each change reverted with `git checkout` afterwards:

| Change | Result |
|---|---|
| A tab indenting one line of `Keyword.java` | `maven exit=1` at `checkstyle:check`: `FileTabCharacter`, and `Indentation` for the same line |
| `Keyword.java` converted to CRLF | `maven exit=1` at `checkstyle:check`: `RegexpMultiline`, "The file has a CR line ending", once per line |
| An unused `SimpleDateFormat("YYYYMMdd")` field in `Document.java` | `maven exit=1` at `spotbugs:check`: `FS_BAD_DATE_FORMAT_FLAG_COMBO` |
| Reverted | `maven exit=0`, 0 Checkstyle violations, `BugInstance size is 0` |

Not in the plan, added because the suppression file is optional and a mis-expanded path would be
ignored silently: the tab again, with a temporary `dsh-data/checkstyle-suppressions.xml` suppressing
`FileTabCharacter|Indentation` on `Keyword.java`. `maven exit=0`, 0 violations: `products`'
`propertyExpansion` resolves `${project.basedir}` on Windows.

### 7.5 The gates and the documents (Task 9)

- Gate 1, `mvn -B clean install`: `maven exit=0`. All nine modules run `checkstyle:check` and
  `spotbugs:check`, passing or skipping (review focus 2). Unit totals `dsh-data` 74 (71 and the
  three new tests), `dsh-rest-api` 43. `jacoco:check` met in both.
- Gate 3, `mvn -B clean verify -DintegrationTests -pl dsh-rest-api -amd`: `maven exit=0`, 25
  integration tests (`DocumentResourceHttpIT` 10, `DocumentResourceIT` 7, `DshRestApplicationIT` 3,
  `PersistenceSelectionIT` 4, `PostmanCollectionsIT` 1).
- AC002, `mvn -B site -pl dsh-data,dsh-rest-api`: `maven exit=0`, 43 minutes. Both modules have
  `checkstyle.html` and `spotbugs.html`, all reporting 0: Checkstyle over 20 files in `dsh-data` and 30
  in `dsh-rest-api`, main and test sources; SpotBugs over 29 and 14 classes. The Checkstyle report
  names `mriss/checkstyle.xml`, so the reporting plugin took the build section's dependency on
  `build-tools`, and the test sources in its count show the inherited configuration applied. §3.9's
  fallback was not needed (review focus 3).
- AC003, the half that holds now: the only hit of `checkstyle|spotbugs` in a DSH POM is the comment
  on the root `<parent>`; no plugin configuration.
- AC005: one suppression file, `dsh-rest-api/spotbugs-exclude.xml`, 3 entries, each preceded by its
  reason (`9ea21a76a` gave the third its own). No `checkstyle-suppressions.xml`.
- AC006: §3.6's edits; markdownlint clean on the three documents. The release date in
  `docs/devops/README.md` is added at Task 10.

### 7.6 Changes upstream beyond §3.3

parent-poms#116's branch carries two changes found by this build, each recorded in its spec:

- `7d1d58ce`: `includeResources` and `includeTestResources` false, so Checkstyle reads Java only, as
  §3.4 assumed. With the defaults it read `dsh-data`'s `target/test-classes`, which DSH's
  `maven-remote-resources-plugin` execution attaches as a test resource root, and failed
  `NewlineAtEndOfFile` on the empty `property.properties` files.
- `a4de8a37`: `AbbreviationAsWordInName` allows `IT`. The root POM's surefire and failsafe split tests
  by the `*IT` suffix, so the shared ruleset rejected names the shared build requires.

One deliberate reading of §3.3: the checker's severity is a fixed `error`, not Google's
`${org.checkstyle.google.severity}` with a new default, so that no `-D` property can lower it.

### 7.7 Step 5's review

One reviewer over both diffs, DSH `e19a04241..709e1c0c2` and parent-poms `80bf92de..267c8af4`,
2026-11-27. Verdict "with fixes": one critical finding, five minor, nothing important. The owner
approved fixing all six. Each was verified against the code before it was acted on.

| Finding | Verified | Fix |
|---|---|---|
| **Critical.** The release's root `versions:set` does not rewrite `products`' literal `build-tools` version: the root sets `processDependencies` to `false` | Yes: the root `pom.xml`'s `versions-maven-plugin` configuration, the 3.11.2 release commit `80bf92de`, and a dry run in a scratch clone, where `products` still named `3.11.3-SNAPSHOT` after `versions:set` | parent-poms `88a1ae9e`: `set-build-tools-version.sh`, test first (six cases red, then green), called by `deploy.yml` before anything is deployed and after the last `versions:set`; its suite runs in `build.yml`. The dry run with it gave `3.11.3`, then `3.12.0-SNAPSHOT`. Comments and spec corrected in `dbf81afc`; §3.2 here |
| `volatile`'s rationale wrong: the executor hand-off already gives a happens-before edge | Yes | §2.2 and §3.5 corrected. The code stays: redundant, harmless, and it clears the finding |
| `java-conventions.md` allowed in-code suppressions by omission, and listed the ruleset's changes incompletely | Yes: Google's file keeps `SuppressWarningsFilter` and the `CHECKSTYLE.*` comment filters; none is used in DSH | The doc forbids them, since none carries a reason, and lists every change, the `IT` abbreviation and the fixed severity included |
| The first suppression's reason described a caller that does not exist | Yes: nothing in production reads `getDocument()` | Reworded as the exception's contract, saying no production code reads it yet |
| framework's and products' site menus did not list Build Tools | Yes; infrastructure's menus list its own children, not the top-level modules, so they need no change | parent-poms `dbf81afc` |
| `build-tools`' site never generated | Yes | `mvn -B -N -f build-tools/pom.xml site` exited 0, and the snapshot staging step's own `site-deploy` command staged `snapshots/build-tools/index.html` |

A focused review of the fixes (parent-poms `267c8af4..dbf81afc`, DSH `709e1c0c2..0b4fcfe51`) found
nothing critical or important and judged the release ready; its five minor points were all taken:
this section reference and §3.5's wording here, and in parent-poms the suite's duplicate case, its
CRLF tolerance and the "every push" wording (`b332f0a5`).

The reviewer's "declined to judge" list was all pre-existing behaviour or out of scope (§3.8): the
two threads mutating one `Document`, equal-score entries dropped by the sorted sets, the null token
on `NoSuchAlgorithmException`, the typos in status messages, `wait()` as sleeps in an IT, build
times, and tabs in `dsh-rest-api/pom.xml`.

### 7.8 The release and the re-pin (Task 10)

- §3.7 steps 3 to 5, 2026-11-28: the owner merged parent-poms PR `#117` (`18b1210b`), which closed
  `parent-poms#116`, after its CI and a second, focused review passed. On the owner's go, milestone
  27 was renamed `3.11.3` with nothing open, and once `master`'s build passed on the merge commit,
  `deploy.yml` was dispatched with `release_type: releases`: run `46149921170`, success. Its log
  shows the script moving `products`' `build-tools` to `3.11.3` before any module was deployed,
  `build-tools` released before `products`, and the script moving it to `3.12.0-SNAPSHOT` at the
  end. Tag `mriss-parent-3.11.3`; `master` at `a992ae9a` names `3.12.0-SNAPSHOT` for both.
- Review focus 5, from an empty local repository and a directory with no POM:
  `com.mriss:build-tools:3.11.3` and `com.mriss.mriss-parent:products:3.11.3:pom` both exit 0,
  each with a `Downloaded from MRISS-Projects-maven-repo` line. The released `products-3.11.3.pom`
  names `build-tools` `3.11.3` and its parent `3.11.3`; the jar holds `mriss/checkstyle.xml`. A first
  attempt run inside DSH failed for want of DSH's own parent, `3.11.3-SNAPSHOT`, which is never
  deployed; that was the harness, not the release.
- The tag's own `products/pom.xml` reads `3.12.0-SNAPSHOT`: `scm:tag` tags after `scm:checkin`
  restores the next SNAPSHOT. That predates `#116`, and the deployed POM is the one consumers read.
- Re-pin, `16712017d`: the root `<parent>` is `3.11.3`; `git grep 3.11.3-SNAPSHOT` finds only this
  spec. Gate 1: `maven exit=0`, 0 Checkstyle violations in all nine modules, SpotBugs 0, tests 74
  and 43, coverage met (AC003, AC004).
- Task 10 step 5: the comment on `#132` naming `parent-poms#116` and 3.11.3, approved by the owner,
  is [issuecomment-7243016753](https://github.com/MRISS-Projects/dsh/issues/132#issuecomment-7243016753).
  Then step 6 opened [#197](https://github.com/MRISS-Projects/dsh/pull/197) into `DEVELOP` at
  `2539118be`; its first CI run passed all 11 checks, and its build downloaded
  `products-3.11.3.pom` and `build-tools-3.11.3.jar` from GitHub Packages.

### 7.9 Pull request review rounds

**Round 1.** Copilot's automatic review of `2539118be`, 2026-11-28, review `6099361919`, at
"Balanced (adaptive)" effort, the repository's default: one finding, low severity, on
`KeywordSorter.java:21` and `SentenceSorter.java:21` (thread `4728125815`).

| Finding | Verdict | Fix |
|---|---|---|
| `Double.compare` changes how NaN and signed zero order, and no test covers it | **Valid.** Still true at HEAD; mechanism and remedy right. Reproducing it showed more: the old comparator called NaN equal to every score, so the score-ordered sets `Document` keeps dropped a NaN-scored entry. `Double.compare` keeps it, first | `d71f6ede1`: NaN against a finite score both ways, two NaNs equal, `+0.0` against `-0.0` both ways, and the set keeping a NaN-scored entry, in both sorter tests. Against the old comparator six of the sixteen fail, the set test with `expected: <3> but was: <2>`; against `Double.compare` all pass |
