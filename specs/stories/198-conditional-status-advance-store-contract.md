---
issue: 198
slug: conditional-status-advance-store-contract
parent_branch: DEVELOP
wave: 1
milestone: 0.4.0-SNAPSHOT
---

# Story 198 — DocumentDao: a conditional status advance, and a contract every store is tested against

> **For agentic workers:** REQUIRED SUB-SKILL: build this spec with `dsh-build-story` (step 4),
> which uses superpowers:subagent-driven-development or superpowers:executing-plans task by task.
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `DocumentDao` gains an advance that writes a status only if the stored one is the
expected one, its contract is written on the interface, and one abstract contract test, published
in a test jar, holds every store to it.

**Architecture:** The in-memory store becomes copy-on-write: an instance in its map is never
changed, a write puts a new copy, and a read returns a fresh copy. The advance replaces the map
entry in one atomic step. `Document` gains two copy methods, so the store never recomputes a hash
and no public status setter is added.

**Tech Stack:** Java 17, JUnit 5, AssertJ, Maven (`maven-jar-plugin`'s `test-jar` goal).

## 1. Story

**As a** developer building the pipeline's status recorder (Wave 2 task 1), and later the Firestore
store (Wave 5)
**I want** `DocumentDao` to advance a document's status only when the stored status is still the
one the caller expects, under a contract written on the interface and held by one contract test
**So that** a late or repeated write can never overwrite newer state, and every store, in memory or
on Firestore, is held to the same behaviour by the same test

## 2. Context

- Wave: 1, task 9, step 9 of Wave 1's order of work (`specs/product/PRD.md` §4). DSH milestone
  `0.4.0-SNAPSHOT`.
- Issue: [#198](https://github.com/MRISS-Projects/dsh/issues/198). **The issue is the source of
  truth for the acceptance criteria.** §9 maps each one to this spec.
- Parent branch: `DEVELOP`, at `aedce2418` when this spec was written. The task branch is
  `issue-198-conditional-status-advance-store-contract`.
- Decisions this story follows and does not reopen: ADR-003 section 1, "Compare-and-set" and
  "Atomicity" (five rules), and section 3, rule 5 (the contract is tested once, and every
  implementation passes the same test). ADR-004 section 7: an advance changes nothing once the
  document is gone, and never creates one.
- Out of scope, as the issue lists it: calling the advance (Wave 2 task 1); removing
  `storeDocument`'s replace of a stored document (Wave 2 task 1); resubmission (`#185`); writing a
  stage's result by field; removing a single document; `FileStorageService` (task 10); Firestore
  (Wave 5); `@Deprecated`.

### 2.1 What was established while writing this spec

All on `DEVELOP` at `aedce2418`, on 2026-11-28.

- `InMemoryDocumentDao` keeps the caller's instance and returns it. Ten tests in
  `InMemoryDocumentDaoTest` assert `isSameAs` on a finder's result.
- `Document.getKeyWords()` and `getRelevantSentences()` return the live sets. `Keyword` and
  `Sentence` have no setters, so copying the two sets is a deep enough copy.
  `getOriginalFileContents()` already returns a clone.
- `Document` changes its status only through `transitionStatus` and `resetStatus`. The full
  constructor recomputes the SHA-256 of the contents on every call, so it is the wrong tool for a
  copy taken on every read.
- The submission flow writes again only with its own instance: `DocumentSubmissionServiceImpl`
  stores `this.document` twice, and `DocumentEnqueueResponseMessageHandler` stores the instance it
  was handed. A resubmission resets the status of the document `findDocumentByHash` returned, then
  stores it. Each of these works when the store keeps copies, because `storeDocument` still
  replaces. It relies on `storeDocument` writing the new id onto its argument.
- Every `dsh-rest-api` test that reaches `DocumentDao` mocks it, apart from
  `DocumentResourceHttpIT`, which forks the real application.
- Checkstyle runs over test sources too (`includeTestSourceDirectory` in parent-poms 3.11.3).
  SpotBugs does not (`includeTests=false`).
- `dsh-data`'s `target/test-classes` holds the fixture PDFs, which `maven-remote-resources-plugin`
  unpacks there. An unrestricted test jar would carry them.

## 3. Design

### 3.1 Decisions agreed with the owner on 2026-11-28

1. **The contract test is an abstract class in `dsh-data/src/test`, published as a test jar
   limited to its package.** Rejected: a module of its own, whose `src/main` would fall under the
   95% gate with no tests of its own to run it; and leaving publication to Wave 5, which AC006
   rules out.
2. The rest of §3 was proposed and approved as one design.

### 3.2 The advance

A new type in `com.mriss.dsh.data.document.dao`:

```java
public record StatusAdvance(Outcome outcome, DocumentStatus status) {
    public enum Outcome { ADVANCED, FOUND_CHANGED, NOT_FOUND }
    public static StatusAdvance advanced(DocumentStatus target) { ... }
    public static StatusAdvance foundChanged(DocumentStatus found) { ... }
    public static StatusAdvance notFound() { ... }
}
```

`status` is the stored status after the call: the target for `ADVANCED`, the status found for
`FOUND_CHANGED`, `null` for `NOT_FOUND`.

On `DocumentDao`:

```java
StatusAdvance advanceStatus(String id, DocumentStatus expected, DocumentStatus target);
```

- A null `id`, `expected` or `target` throws `IllegalArgumentException`.
- No document has `id`: `NOT_FOUND`, and nothing is created.
- The stored status is not `expected`: `FOUND_CHANGED` with that status, and nothing is written.
- Otherwise the status becomes `target` and the status message becomes
  `target.getStatusMessage()`, as `transitionStatus` does. Every other field is kept.
  `expected == target` is allowed: `ADVANCED`, with nothing visibly changed.
- The store does not check that `expected` → `target` is a transition of `DocumentStatus`.

### 3.3 Copies in `Document`

- `public Document copy()` — every field, `id` included. The two sets are copied with
  `new TreeSet<>(SortedSet)`, which keeps their comparator. A null set stays null. The contents'
  array is shared, not cloned: it is cloned when it comes in and when it is read, so no caller
  holds it. `fileHash` is copied, not recomputed. (Until the local review, §10.2, the contents
  were cloned.)
- `public Document copyAtStatus(DocumentStatus status)` — a copy whose status is `status` and
  whose message is `status.getStatusMessage()`. A null status throws `NullPointerException`
  (`Objects.requireNonNull`).
- Both go through one private constructor, `Document(Document source, DocumentStatus status,
  String statusMessage)`.

### 3.4 The in-memory store

- **An instance in `documentsById` is never changed after it is put there.** That is what makes a
  read unlocked and still never part of a write (rule 2).
- `storeDocument` keeps its checks and its exceptions, still writes a new id onto its argument,
  and puts `document.copy()`. Its argument is changed in that one way only.
- `advanceStatus` validates its arguments, then replaces the entry with
  `documentsById.computeIfPresent(id, ...)`, putting `stored.copyAtStatus(target)` only when
  `stored.getDocumentStatus() == expected`. The outcome is decided inside that call.
- The three finders return `copy()` of the entry, or null.
- `storeDocument` and `clearDocuments` stay `synchronized`. `ConcurrentHashMap` makes a `put` and
  a `computeIfPresent` on one key atomic against each other, so the advance needs no lock of its
  own. The map locks part of itself meanwhile.

### 3.5 The contract on `DocumentDao`

The interface's Javadoc gains a "Contract" section. Its content, in the builder's words:

1. **An id, a file hash and a token each name one document at most.**
2. **An advance is atomic.** No other write to the document comes between the comparison and the
   write. Of callers attempting one advance at once, one gets `ADVANCED` and the rest
   `FOUND_CHANGED`.
3. **A read returns a committed state**: the document before a write or after it, never part of
   one. A read takes no lock and does not wait for a writer.
4. **A status that reports success is written after the result it reports.** This is the flow's
   to keep, not the store's: the store cannot see what a status claims.
5. **After the first store, a write names its fields.** The advance writes the status and its
   message only. **One exception remains:** `storeDocument` given a document already stored
   replaces it whole. The submission flow's enqueue path needs it, and Wave 2 task 1 deletes that
   path and removes the exception.
6. **A caller holds a copy, never the stored object.** Changing a document a finder returned, or
   one after storing it, changes nothing in the store. The one change a store makes to its
   argument is to give a new document its id.
7. **An advance on a missing document changes nothing and creates nothing.**

Each ADR rule is cited by section, so the Javadoc does not restate ADR-003's reasons.

### 3.6 The contract test

`dsh-data/src/test/java/com/mriss/dsh/data/document/dao/contract/DocumentDaoContractTest.java`:
public, abstract, with `protected abstract DocumentDao newStore()`, called in a `@BeforeEach`.
Surefire and the JUnit platform skip an abstract class, and run its tests in each subclass.

- **It takes over every case of today's `InMemoryDocumentDaoTest`**, because each states a
  property of the interface: ids, rejection of a shared hash or token, the three finders and their
  misses, clearing, and the two concurrent-store cases. `isSameAs` becomes a comparison of every
  field, `assertThat(actual).usingRecursiveComparison().isEqualTo(expected)`, wrapped in one
  helper `assertSameFields(Document actual, Document expected)`.
- `InMemoryDocumentDaoTest` becomes `extends DocumentDaoContractTest` with `newStore()` returning
  `new InMemoryDocumentDao()`. It holds a test only if building shows a case that is the in-memory
  store's alone. None is expected.
- The two-caller case uses 8 threads and 200 rounds. Each round stores a fresh document at
  `CREATED`, releases every thread through one `CountDownLatch`, and has each call
  `advanceStatus(id, CREATED, QUEUED_FOR_INDEXING)`. Every future is read with a 30-second timeout.

### 3.7 The test jar

`dsh-data/pom.xml` gains a `maven-jar-plugin` execution, id `contract-test-jar`, goal `test-jar`,
with `<includes><include>com/mriss/dsh/data/document/dao/contract/**</include></includes>`. A later
module depends on `com.mriss.products.dsh:dsh-data:${project.version}:test-jar`, scope `test`, and
declares its own JUnit and AssertJ, because a test jar's dependencies are not transitive. Nothing
depends on it in this story. The jar is deployed with the module's other artifacts.

### 3.8 The PRD

Wave 2 task 1 gains one bullet, after "The status recorder":

> - **`storeDocument` stops replacing a stored document.** `DocumentDao`'s contract names it as the
>   one write that still replaces a whole document, kept by Wave 1 task 9 (`#198`) for the enqueue
>   path this task deletes. This task removes it, with the contract test's case that pins it.

## 4. Files to change

| File | Change |
|---|---|
| `dsh-data/src/main/java/com/mriss/dsh/data/models/Document.java` | `copy()`, `copyAtStatus(DocumentStatus)`, private copy constructor |
| `dsh-data/src/test/java/com/mriss/dsh/data/models/DocumentTest.java` | tests of both |
| `dsh-data/src/main/java/com/mriss/dsh/data/document/dao/StatusAdvance.java` | new |
| `dsh-data/src/main/java/com/mriss/dsh/data/document/dao/DocumentDao.java` | `advanceStatus`, the contract Javadoc |
| `dsh-data/src/main/java/com/mriss/dsh/data/document/dao/memory/InMemoryDocumentDao.java` | copies, `advanceStatus` |
| `dsh-data/src/test/java/com/mriss/dsh/data/document/dao/contract/DocumentDaoContractTest.java` | new |
| `dsh-data/src/test/java/com/mriss/dsh/data/document/dao/memory/InMemoryDocumentDaoTest.java` | reduced to a subclass |
| `dsh-data/pom.xml` | the `test-jar` execution |
| `specs/product/PRD.md` | §3.8's bullet |

## 5. Global constraints

- Java 17. JUnit 5 and AssertJ, as `dsh-data`'s tests already use. No new dependency.
- A unit test never starts a Spring context (`check-unit-tests-context-free.sh`).
- `dsh-data` holds 95% LINE and 95% BRANCH under `jacoco:check`. Checkstyle and SpotBugs pass with
  no finding and no new suppression.
- No class in `dsh-rest-api` changes, except `DocumentSubmissionServiceImpl`, by the one line the
  copies require (AC007; §10.2).
- Commit messages follow `<type>(#198): <summary>`, and end with the session's attribution lines.
- Every local `mvn` run is logged under `.logs/` as `CLAUDE.md` says, and its exit code reported.

## 6. Verification

### 6.1 Gates

- Gates 1 and 2: `mvn -B clean install`, log `.logs/mvn-clean-install.log`.
- Gate 3: `mvn -B clean verify -DintegrationTests -pl dsh-data -amd`, log
  `.logs/mvn-verify-it-dsh-data-amd.log`. Needs Docker running.
- Markdown lint, the command in `CLAUDE.md`.

### 6.2 Checks

- `jar tf dsh-data/target/dsh-data-0.4.0-SNAPSHOT-tests.jar` lists only `META-INF/` entries and
  classes under `com/mriss/dsh/data/document/dao/contract/`.
- The two-caller case catches a store that compares and writes in two steps (T5).
- The contract test passes 10 runs in a row on the in-memory store (T5).

## 7. Review focus

Inputs no AC names, most likely to bite first. Each has its test in the owning task.

1. A `Document` built by the full constructor with null keyword or sentence sets, or null
   contents: `copy()` must not throw, and keeps the nulls (T2).
2. A copy's sets must keep `KeywordSorter`/`SentenceSorter`, or a copy orders and deduplicates
   differently from the original (T2).
3. `advanceStatus` with `expected == target` (T4).
4. A null argument to `advanceStatus`, each of the three (T4).
5. A caller holding a copy from before an advance stores it again: the advance is lost. That is
   §3.5's exception, pinned by a test so that Wave 2 task 1 removes it deliberately (T4).

## 8. Tasks

### T1 — Baseline

- [x] **Step 1:** On the task branch, run gates 1 and 2 as §6.1 says. Expected: exit 0.
- [x] **Step 2:** Record `dsh-data`'s LINE and BRANCH ratios from `jacoco:report` in §10.

### T2 — Copies in `Document` (part of AC004)

**Files:** `Document.java`, `DocumentTest.java`.

**Produces:** `Document copy()`, `Document copyAtStatus(DocumentStatus status)`.

- [x] **Step 1: Write the failing tests** in `DocumentTest`:
  - `copy_shouldHaveEveryFieldOfTheOriginal`: a document with an id, two keywords, two sentences,
    status `INDEXING`; `assertThat(copy).usingRecursiveComparison().isEqualTo(original)` and
    `isNotSameAs(original)`.
  - `copy_whenChanged_shouldLeaveTheOriginalAsItWas`: `copy.addKeyword(...)`,
    `copy.transitionStatus(NEUTRAL)` and `copy.setId("other")` leave the original's keyword count,
    status and id as they were; and the reverse, changing the original leaves the copy.
  - `copy_shouldKeepTheSortersOfBothSets`: `copy.getKeyWords().comparator()` is
    `KeywordSorter.getInstance()`, and the sentence set's is `SentenceSorter.getInstance()`.
  - `copy_whenSetsAndContentsAreNull_shouldKeepThemNull`: built by the full constructor with null
    sets and null contents; the copy's sets, contents and hash are null.
  - `copyAtStatus_shouldChangeTheStatusAndItsMessageOnly`: from `CREATED` to `INDEXED_SUCCESS`;
    status and message are the target's, and the rest compares equal ignoring the fields
    `documentStatus` and `documentStatusMessage`; the original is still `CREATED`.
  - `copyAtStatus_whenNull_shouldThrowNullPointerException`.
- [x] **Step 2:** `mvn -B -pl dsh-data test -Dtest=DocumentTest`, logged. Expected: compilation
  fails on `copy`.
- [x] **Step 3:** Implement §3.3.
- [x] **Step 4:** Same command. Expected: all `DocumentTest` cases pass.
- [x] **Step 5:** Commit: `feat(#198): give Document a deep copy, and a copy at a given status`.

### T3 — The contract test, copies in the store, and the test jar (AC004, AC006)

**Files:** `DocumentDaoContractTest.java` (new), `InMemoryDocumentDaoTest.java`,
`InMemoryDocumentDao.java`, `dsh-data/pom.xml`.

**Consumes:** T2's `copy()`.
**Produces:** `DocumentDaoContractTest` with `protected abstract DocumentDao newStore()` and
`protected static void assertSameFields(Document actual, Document expected)`; the test jar.

- [x] **Step 1: Move the cases.** Create `DocumentDaoContractTest` per §3.6, move every case of
  `InMemoryDocumentDaoTest` into it with `isSameAs` replaced by `assertSameFields`, and reduce
  `InMemoryDocumentDaoTest` to the subclass. Run `mvn -B -pl dsh-data test`, logged. Expected:
  pass. The moved cases do not yet tell a copy from the stored object.
- [x] **Step 2: Write the failing copy cases** in the contract test:
  - `findDocumentById_shouldReturnCopyNotTheStoredDocument`, and the same for
    `findDocumentByToken` and `findDocumentByHash`: the result `isNotSameAs` the stored argument;
    after `result.transitionStatus(NEUTRAL)` and `result.addKeyword(...)`, a second find still has
    `CREATED` and no keywords.
  - `findDocumentById_whenCalledTwice_shouldReturnCopiesIndependentOfEachOther`.
  - `storeDocument_whenArgumentChangedAfterwards_shouldKeepWhatWasStored`: store, then
    `document.transitionStatus(NEUTRAL)`; the find has `CREATED`.
  - `storeDocument_whenNoId_shouldGiveTheArgumentItsIdAndChangeNothingElse`: the argument's id is
    the returned id, and its other fields compare equal, ignoring `id`, to a copy taken before the store.
- [x] **Step 3:** `mvn -B -pl dsh-data test -Dtest=InMemoryDocumentDaoTest`, logged. Expected:
  the copy cases fail, on `isNotSameAs`.
- [x] **Step 4:** Implement §3.4's copies in `storeDocument` and the finders.
- [x] **Step 5:** Same command. Expected: pass.
- [x] **Step 6:** Add §3.7's execution. `mvn -B -pl dsh-data -DskipTests package`, logged, then
  §6.2's `jar tf`. Expected: only the contract package.
- [x] **Step 7:** Commit: `feat(#198): hold the store to one contract test, and keep copies`.

### T4 — The advance and the contract (AC001, AC002, AC003, AC005)

**Files:** `StatusAdvance.java` (new), `DocumentDao.java`, `InMemoryDocumentDao.java`,
`DocumentDaoContractTest.java`, `specs/product/PRD.md`.

**Consumes:** T2's `copyAtStatus`, T3's `newStore()` and `assertSameFields`.
**Produces:** `StatusAdvance` and `DocumentDao.advanceStatus`, as §3.2.

- [x] **Step 1: Write the failing cases** in the contract test:
  - `advanceStatus_whenStoredStatusIsExpected_shouldAdvance`: `CREATED` → `QUEUED_FOR_INDEXING`
    gives `advanced(QUEUED_FOR_INDEXING)`; the find has that status and
    `QUEUED_FOR_INDEXING.getStatusMessage()`.
  - `advanceStatus_whenStoredStatusDiffers_shouldWriteNothingAndReportIt`: after one advance, a
    second `CREATED` → `QUEUED_FOR_INDEXING` gives `foundChanged(QUEUED_FOR_INDEXING)`; a
    `CREATED` → `INDEXING` attempt gives the same, and the status stays `QUEUED_FOR_INDEXING`.
  - `advanceStatus_whenNoDocumentHasTheId_shouldCreateNothing`: `notFound()`; every finder still
    misses. Again after `clearDocuments()`.
  - `advanceStatus_whenExpectedEqualsTarget_shouldReportAdvancedAndChangeNothing`.
  - `advanceStatus_whenAnyArgumentIsNull_shouldThrowIllegalArgumentException`: three assertions.
  - `advanceStatus_shouldChangeOnlyTheStatusAndItsMessage` (AC003): a stored document with
    keywords and sentences; after the advance, `usingRecursiveComparison()
    .ignoringFields("documentStatus", "documentStatusMessage")` equals the document before.
  - `advanceStatus_whenManyCallersAttemptOneAdvanceAtOnce_shouldApplyExactlyOne` (AC002), per
    §3.6: each round has exactly one `ADVANCED` and seven `foundChanged(QUEUED_FOR_INDEXING)`,
    and the find has `QUEUED_FOR_INDEXING`.
  - `storeDocument_whenCopyFromBeforeAnAdvanceIsStoredAgain_shouldReplaceTheWholeDocument`:
    find, advance, store the earlier copy; the find has `CREATED`. Its Javadoc says it pins
    §3.5's exception, and that Wave 2 task 1 removes the exception and this test.
- [x] **Step 2:** `mvn -B -pl dsh-data test -Dtest=InMemoryDocumentDaoTest`, logged. Expected:
  compilation fails on `advanceStatus`.
- [x] **Step 3:** Add `StatusAdvance`, `advanceStatus` on the interface with §3.5's contract, and
  §3.4's implementation.
- [x] **Step 4:** Same command. Expected: pass.
- [x] **Step 5:** Add §3.8's bullet to the PRD.
- [x] **Step 6:** Commit: `feat(#198): advance a status only from the one the caller expects`.

### T5 — Proofs and gates (AC002, AC007, AC008)

- [x] **Step 1: The two-caller case bites.** In the working tree only, change
  `advanceStatus` to read the entry with `get`, compare, then `put` the copy. Run
  `mvn -B -pl dsh-data test -Dtest=InMemoryDocumentDaoTest#advanceStatus_whenManyCallersAttemptOneAdvanceAtOnce_shouldApplyExactlyOne`
  5 times, logged. Expected: at least one run fails with more than one `ADVANCED` in a round. If
  none does, raise the rounds in §3.6 and this spec until it does, and record the value. Then
  `git checkout -- dsh-data/src/main` and confirm `git status` shows no change there.
- [x] **Step 2: Not flaky.** The same test on the real store, 10 runs in a row. Expected: 10 pass.
- [x] **Step 3:** Gates 1 and 2, §6.1. Expected: exit 0; record `dsh-data`'s ratios.
- [x] **Step 4:** Start Docker, then gate 3, §6.1. Expected: exit 0, `DocumentResourceHttpIT`
  passes (AC007).
- [x] **Step 5:** `git diff --stat DEVELOP -- dsh-rest-api`. Expected: empty (AC007). Superseded
  by §10.2.
- [x] **Step 6:** Markdown lint. Expected: clean.
- [x] **Step 7:** Fill §10, commit: `docs(#198): record the verification results`.

## 9. Acceptance criteria

| AC | Where | Evidence |
|---|---|---|
| AC001: the advance, its three outcomes, nothing created on a miss, no transition check | §3.2; T4 | the `advanceStatus_*` cases |
| AC002: atomic; several callers, one applies | §3.4, §3.6; T4, T5 | the many-callers case; T5's red run against the two-step store |
| AC003: an advance writes the status and its message only | §3.2; T4 | `advanceStatus_shouldChangeOnlyTheStatusAndItsMessage` |
| AC004: a caller holds a copy; the id on a first store's argument | §3.3, §3.4; T2, T3 | `DocumentTest` copy cases; the contract's copy cases |
| AC005: the contract on the Javadoc, the exception, and the PRD bullet | §3.5, §3.8; T4 | `DocumentDao`'s Javadoc; Wave 2 task 1 in the PRD |
| AC006: one contract test, run as a unit test, reachable from another module | §3.1, §3.6, §3.7; T3 | `DocumentDaoContractTest`; the `jar tf` listing |
| AC007: no `dsh-rest-api` change beyond what the copies require; `DocumentResourceHttpIT` passes | §2.1, §10.2; T5 | `getTokenFromDocument_whenStoredDocumentIsResubmitted_shouldStoreItsResetStatus`; gate 3 |
| AC008: gates 1, 2, 3 and lint | §6.1; T5 | §10 |

## 10. Verification results

Filled in by T1 and T5.

| Task | Check | Result |
|---|---|---|
| T1 | Gates 1 and 2 on the task branch at `159556468`, `mvn -B clean install` | exit 0 |
| T1 | `dsh-data` coverage before | LINE 0.9883 (253/256), BRANCH 1.0000 (90/90) |
| T3 | `jar tf dsh-data/target/dsh-data-0.4.0-SNAPSHOT-tests.jar` | `META-INF/` entries, the directory entries down to `contract/`, and `DocumentDaoContractTest.class`. Nothing else: no fixture, no other test class |
| T5 | The many-callers case against a two-step store (`get`, compare, `put`), 5 runs | 5 of 5 fail, each in round 0, with three `ADVANCED` in one round. 200 rounds is enough. `git status` shows `dsh-data/src/main` unchanged afterwards |
| T5 | The many-callers case on the real store, 10 runs in a row | 10 of 10 pass |
| T5 | The whole contract test on the real store, `-Dtest=InMemoryDocumentDaoTest`, 10 runs in a row (§6.2) | 10 of 10 pass, 36 tests each |
| T5 | Gates 1 and 2, `mvn -B clean install` | exit 0. `dsh-data` 104 tests, `dsh-rest-api` 43 |
| T5 | `dsh-data` coverage after | LINE 0.9896 (286/289), BRANCH 1.0000 (104/104) |
| T5 | Gate 3, `mvn -B clean verify -DintegrationTests -pl dsh-data -amd` | exit 0. 25 integration tests pass, `DocumentResourceHttpIT` 10 of them. A first run had passed all 25 and then failed in `docker-maven-plugin:stop`: Docker's pipe answered "all pipe instances are busy". The RabbitMQ container it left was removed, and the run was repeated |
| T5 | `git diff --stat DEVELOP -- dsh-rest-api` | empty |
| T5 | Markdown lint | clean |

### 10.1 Where the build departs from §8

- **Four test names lose "A".** Checkstyle's `AbbreviationAsWordInName` rejects "ACopy" in a
  method name, so `…_shouldReturnACopyNotTheStoredDocument` became
  `…_shouldReturnCopyNotTheStoredDocument` and `storeDocument_whenACopyFromBeforeAnAdvance…`
  became `storeDocument_whenCopyFromBeforeAnAdvance…`. §8 carries the new names.
- **The many-callers case parks every thread before releasing them.** A second latch, `ready`,
  counts the eight threads in before `start` releases them, so every round starts all eight
  callers waiting at once. `start` is still the one latch that releases them.
- **Two §8 cases are split in two.** `copy_whenChanged_shouldLeaveTheOriginalAsItWas` lost its
  reverse to `copy_whenOriginalChanged_shouldLeaveTheCopyAsItWas`, and
  `advanceStatus_whenNoDocumentHasTheId_shouldCreateNothing` lost its after-clearing half to
  `advanceStatus_whenTheDocumentWasCleared_shouldCreateNothing`. One behaviour to a test.
- **`InMemoryDocumentDaoTest` holds no test of its own.** None turned out to be the in-memory
  store's alone.

### 10.2 The local review

`/code-review high` on 2026-11-28 reported ten findings. Each was checked against the code, and
the owner decided what to do with them.

| # | Finding | Outcome |
|---|---|---|
| 1 | A resubmission reset the stored instance, which a copy no longer reaches, so `/status` answered with the previous outcome until the asynchronous store ran. §2.1 missed it | Fixed: `getTokenFromDocument` stores the reset document before it answers. A late broker reply to the earlier submission can still overwrite it (finding 2) |
| 2 | Two overlapping submissions of one stored file can overwrite each other's status | Left. It is §3.5's exception, and the shared instance misbehaved too (`#142`). Wave 2 task 1 |
| 3 | No case checked that keywords and sentences survive a store, so AC003's case compared empty sets. A store that drops them passed all 36 | Fixed: AC003's case, and a case over the three finders, compare against the original |
| 4 | Every copy cloned the file's contents, `/status` reads included | Fixed: the array is shared |
| 5 | Wave 5's emulator subclass inherits the concurrent cases, which F11 says it cannot prove | Deferred, with a note in the PRD's Wave 5 task 2 |
| 6 | Contract point 2 did not hold for `expected == target` | Fixed in the Javadoc |
| 7 | Nothing raced an advance against a clear or a read | Fixed: one case for each |
| 8 | Exceptions and null results were tested and not stated on the interface | Fixed in the Javadoc |
| 9 | `StatusAdvance` accepts invalid combinations, and a null status can be stored | Left. No production code builds either |
| 10 | "Takes no lock" was false of `computeIfPresent` | Fixed in the Javadoc and §3.4 |

The new contract cases pass on the real store as soon as they are written, so each was shown to
fail on a store broken for it, in the working tree only:

| Broken store | Caught by |
|---|---|
| drops keywords and sentences when it stores | the two cases of finding 3 |
| brings back a document cleared between the advance's check and its write | `advanceStatus_whenDocumentsAreClearedAtOnce_shouldBringNoneBack`, 5 runs of 5 |
| writes the status before its message | `findDocumentByToken_whenTheStatusIsChanging_shouldReturnStatusAndMessageOfOneWrite`, 5 runs of 5 |
| `Document`'s getter hands out the shared array | `copy_whenContentsReadFromItAreChanged_shouldLeaveBothDocumentsAsTheyWere` |
| the reset is not stored (finding 1's fix removed) | `submit_whenFileIsAlreadyStored_shouldStoreItsResetStatusFirst`, in `DocumentResourceIT` (layer 2, because a bean changed) |

Final runs, after the fixes:

| Check | Result |
|---|---|
| Gates 1 and 2, `mvn -B clean install` | exit 0. `dsh-data` 108 tests, `dsh-rest-api` 44 |
| Coverage | `dsh-data` LINE 0.9896 (286/289), BRANCH 1.0000 (104/104). `dsh-rest-api` LINE 0.9762 (123/126), BRANCH 0.9667 (29/30) |
| Gate 3, `mvn -B clean verify -DintegrationTests -pl dsh-data,dsh-rest-api -amd` | exit 0. 26 integration tests |
| The whole contract test, 39 cases, 10 runs in a row | 10 of 10 pass |

### 10.3 Review round 1 on PR #199

Copilot, at `Balanced`, on `db88df643`, on 2026-11-28: one finding.

| Finding | Verdict | Outcome |
|---|---|---|
| 4729260491: the concurrent-read case discards the outcome of its reverse advance, so a store that rejects that step passes, and the read check stops exercising changes | Valid, both halves reproduced | Fixed in `fdcb485d7` |

A store that rejects every step outside `DocumentStatus.transition` passed all 39 cases, against
AC001. One that also writes the status before its message passed 2 runs of 5. The fix asserts
`ADVANCED` on both calls, as proposed, and adds
`advanceStatus_whenTheStepIsNotOneOfDocumentStatus_shouldAdvance`, so that AC001 does not rest on
a concurrent case that Wave 5 may leave out of its emulator run.

| Check, after the fix | Result |
|---|---|
| The rejecting store | fails both cases |
| The rejecting store that also tears its write, 5 runs | 5 of 5 fail, on the rejection |
| A store that only tears its write, 5 runs | 5 of 5 fail, on the torn read |
| The real store, 40 cases, 10 runs in a row | 10 of 10 pass |
| Gates 1 and 2 | exit 0. `dsh-data` 109 tests, `dsh-rest-api` 44 |
| Gate 3 | not run: no production code changed in the round |
