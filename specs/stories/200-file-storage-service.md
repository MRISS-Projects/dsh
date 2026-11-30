---
issue: 200
slug: file-storage-service
parent_branch: DEVELOP
wave: 1
milestone: 0.4.0-SNAPSHOT
---

# Story 200 — FileStorageService: the submitted file leaves the document's record for a file store

> **For agentic workers:** REQUIRED SUB-SKILL: build this spec with `dsh-build-story` (step 4),
> which uses superpowers:subagent-driven-development or superpowers:executing-plans task by task.
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `dsh-data` gains a `FileStorageService` with a contract, one contract test and a local
implementation; `/submit` stores the file there, and `Document` keeps a reference instead of the
bytes.

**Architecture:** A store call takes the document's file hash, a kind and the bytes, and answers an
opaque reference, which a read takes back. The local store writes a temporary file and moves it
atomically, under a read/write lock. `DocumentHandlingServiceImpl`, a singleton, injects the store,
so a mistyped key stops the startup.

**Tech Stack:** Java 17, Spring Boot 4, JUnit 5, AssertJ, Mockito, Maven.

## 1. Story

**As a** developer building the pipeline's indexing stage (Wave 3 task 1), and later the Cloud
Storage file store (Wave 5 task 4)
**I want** a submitted file kept in a file store of its own, behind a `FileStorageService` interface
with a contract and one contract test, and only a reference to it kept in the document's record
**So that** a stage can read the file from its document's record, the record stays small enough for
any document store, and every file store, local or on Cloud Storage, is held to the same behaviour
by the same test

## 2. Context

- Wave: 1, task 10, step 9 of Wave 1's order of work (`specs/product/PRD.md`). DSH milestone
  `0.4.0-SNAPSHOT`.
- Issue: [#200](https://github.com/MRISS-Projects/dsh/issues/200). **The issue is the source of
  truth for the acceptance criteria**, with the one reading of AC013 in §3.1. §9 maps each one to
  this spec.
- Parent branch: `DEVELOP`, at `098cdd92c`. The task branch is `issue-200-file-storage-service`.
- Decisions this story follows and does not reopen: ADR-003 section 1, "What each step reads and
  writes"; section 3, the keys, the interfaces and the five rules; section 8. ADR-004 section 7:
  objects are written under the document's hash.
- Out of scope, as the issue lists it.

### 2.1 What was established while writing this spec

All on `DEVELOP` at `098cdd92c`, on 2026-11-29.

- **`DocumentSubmissionServiceImpl` is request scoped**, so its dependencies are not resolved at
  startup. A file store injected only there would let a mistyped `dsh.file-store` start (R11).
  `DocumentHandlingServiceImpl` is a singleton and already injects `DocumentDao`.
- **An atomic move is not enough on Windows.** Measured on this machine, Windows 11, with a
  throwaway program that replaced one file with `Files.move(…, ATOMIC_MOVE)` for 4 seconds. No read
  was ever torn. The moves failed with `AccessDeniedException`:

  | Writers | Readers | Moves that succeeded | Moves that failed |
  |---|---|---|---|
  | 1 | 0 | 1796 | 0 |
  | 1 | 4 | 105 | 679 |
  | 4 | 0 | 2348 | 365 |
  | 4 | 4 | 117 | 1537 (and one read) |

- `TestConfigurationFilesTest` forbids `application-test.properties` from repeating a key of
  `application.properties`. The test profile has to set `dsh.storage.local-directory`, so the main
  file cannot. `dsh.persistence` is already described there in a comment and set nowhere.
- The server that `http-integration-tests` forks has no test profile. It takes its settings as
  arguments.
- `DocumentResource` answers `"Error submitting file: " + e.getMessage()`, and
  `DocumentSubmissionServiceImpl` rethrows with its cause's message. Whatever message the store's
  exception carries reaches the client.
- Nothing in production reads `originalFileContents` back. `Document` is the only production use of
  `commons-io`; three test classes use it too.
- `specs/features/document-analysis.md` says that documents are stored in MongoDB, and lists the
  in-memory store as planned. `#167` made both stale.

## 3. Design

### 3.1 Decisions agreed with the owner on 2026-11-29

1. **The record's reference is opaque and relative to the store.** `store` answers it and `read`
   takes it back. Rejected: a full URI (`file:///…`, `gs://…`), which breaks when the directory
   moves and puts the server's paths in records; and no reference at all, with reads by hash and
   kind, which AC009 rules out. It replaces the `fileStorageUri` that ADR-001 sketches.
2. **The default directory is under the operating system's temporary directory.** Rejected: a
   directory under the user's home.
3. **A test writes only under its module's `target/`.** So no `@TempDir`, which uses the operating
   system's temporary directory, and no test on the default directory.
4. On Cloud Storage the store is a bucket (Wave 5).

**AC013, as decision 2 leaves it.** The issue has the README say that nothing removes the files. In
the temporary directory that holds for DSH only: the operating system may clean it, even under a
running application. The README says both. A file removed that way reads back as no object
(§3.3), never as a failure.

The rest of §3 is this spec's, and is approved with it.

### 3.2 Types

All in `dsh-data`, under `com.mriss.dsh.data.storage`.

```java
public interface FileStorageService {
    String store(String fileHash, StoredObjectKind kind, byte[] contents);
    Optional<byte[]> read(String reference);
}

public enum StoredObjectKind {
    ORIGINAL_FILE("original"), INDEXING_OUTPUT("indexing-output");
    public String getObjectName() { ... }
}

// package com.mriss.dsh.data.storage.exception
public class FileStorageException extends RuntimeException {
    public FileStorageException(String message, Throwable cause) { ... }
}
```

- `store` throws `IllegalArgumentException` for a null `kind` or `contents`, and for a `fileHash`
  that is null or not 64 lowercase hexadecimal characters, which is what `Document.getFileHash()`
  answers. Empty contents are allowed: `/submit` accepts an empty file today.
- `read` throws `IllegalArgumentException` for null. Any string that names no object answers
  `Optional.empty()`, one this store never issued included.
- `byte[]`, not a stream: a submission is at most 1 MB, and a whole array is what makes AC003's
  "never a part" plain. `Optional`, not null, so that a caller has to decide what a missing object
  means.
- **`FileStorageException` is unchecked**, as `java-conventions.md` says, so a stage's signature
  names no store. It always carries a cause, and its message is fixed text that names no path:
  `"The file could not be stored."` or `"The file could not be read."`.

### 3.3 The contract on `FileStorageService`

The interface's Javadoc has a "Contract" section, as `DocumentDao`'s has. Its content, in the
builder's words:

1. **An object belongs to one document, by its file hash, and is of one kind.** Storing one never
   changes an object of the other kind, or of another document.
2. **A repeat replaces.** Storing again for the same hash and kind leaves one object, with the last
   contents, under the same reference. The reference depends on the hash and the kind only.
3. **A reference is opaque.** It names no location outside the store, and a caller never builds or
   parses one.
4. **A read returns a whole object**: the contents before a replacement or after it, never a part
   or a mix. After a store that fails, the previous object reads back as it was.
5. **A missing object is not a failure.** A read answers empty when no object has the reference. A
   store that cannot be reached, or fails, throws `FileStorageException`, with the provider's
   failure as the cause.
6. **`FileStorageException`'s message names no location**, because it reaches the API's client.
7. **A caller's array is its own.** Changing it after a store, or changing one a read returned,
   changes nothing in the store.

Each rule ADR-003 or ADR-004 decided is cited by section, not restated.

### 3.4 The contract test

`dsh-data/src/test/java/com/mriss/dsh/data/storage/contract/FileStorageServiceContractTest.java`:
public, abstract, with `protected abstract FileStorageService newStore()`, called in `@BeforeEach`.

- **It does not need an empty store.** Each test takes a hash of its own from
  `protected static String newFileHash()`, two random UUIDs without dashes, so that Wave 5 can run
  it on a bucket that holds other objects.
- **The concurrent case has one writer, 50 replacements and 4 readers**, with contents of 700,000
  and 1,000,000 bytes, each array filled with one value. Cloud Storage limits how often one object
  is replaced, so the count stays low, and T5 shows that it is enough.
- `dsh-data`'s `contract-test-jar` execution includes `com/mriss/dsh/data/storage/contract/**` too.
  Its comment names both contract tests.

### 3.5 The local store

`com.mriss.dsh.data.storage.local.LocalFileStorageService`, final, a `@Component` with
`@ConditionalOnProperty(name = "dsh.file-store", havingValue = "local", matchIfMissing = true)`.
Final, because its constructor throws, which SpotBugs reports on a class that can be extended.

- **The directory.** `static final String DIRECTORY =
  "${dsh.storage.local-directory:${java.io.tmpdir}/dsh-${user.name}/files}"`, read with `@Value`.
  Every operating system has a temporary directory, and it is outside any checkout. The user's name
  is in it because `/tmp` is shared on Linux, where a second user could not write in the first
  one's directory. The path is made absolute and normalised. A blank value throws
  `IllegalArgumentException`, which stops the startup: an empty path would be the working directory.
- **Constructors.** A public one, `LocalFileStorageService(@Value(DIRECTORY) String directory)`,
  marked `@Autowired` because there are two; and a package-private one,
  `LocalFileStorageService(String directory, ObjectWriter writer)`, for the test of a write that
  fails half way. `interface ObjectWriter { void write(Path file, byte[] contents) throws
  IOException; }` is package-private and nested; the public constructor passes `Files::write`.
- **No I/O at construction.** A run that stores nothing leaves nothing behind.
- **Layout.** `<directory>/<hash>/<object name>`, and the reference is `<hash>/<object name>`.
- **Store.** Under the write lock: `Files.createDirectories` of the hash's directory, on every
  store, because the operating system may have removed it; a temporary file in that directory; the
  writer; `Files.move` with `ATOMIC_MOVE`, which replaces. On an `IOException`, the temporary file
  is deleted, a failure to delete it is added as suppressed, and `FileStorageException` is thrown.
- **Read.** The reference has to match `[0-9a-f]{64}/(original|indexing-output)`, built from the
  enum, or the answer is empty. That is what keeps a read inside the directory whatever it is given.
  If the directory's path exists and is not a directory, `FileStorageException`. Then, under the
  read lock, `Files.readAllBytes`: `NoSuchFileException` answers empty, any other `IOException`
  throws `FileStorageException`.
- **One `ReentrantReadWriteLock` for the store**, not one per object. A file is at most 1 MB and
  the store is for local runs.
- **Between two processes on one directory** the lock does not help. The move stays atomic, so
  nothing is torn; on Windows a store can then fail, and the submission answers `ERROR`. No retry
  is added.
- Permissions: `Files.createTempFile` gives the file to its owner only on POSIX, and the move keeps
  that.

### 3.6 `Document`

- `originalFileContents`, its getter and `copyOf` go. `private String originalFileReference` comes,
  with a getter and a setter. Every copy carries it.
- `Document(byte[] contents, String title)` stays, and only hashes the contents.
- **`Document(InputStream, String)` goes.** It would consume the stream and lose the bytes, and the
  submission needs them.
- The constructor of all fields becomes
  `Document(String id, String title, String token, String fileHash, SortedSet<Keyword> keyWords,
  SortedSet<Sentence> relevantSentences, String originalFileReference, DocumentStatus
  documentStatus, String documentStatusMessage)`. It computes nothing, and throws nothing.
- `Document(String title)` stays.
- `commons-io` leaves `dsh-data/pom.xml`. The three test classes read fixtures with
  `Files.readAllBytes`.

### 3.7 The submission

- `DocumentHandlingService` gains `String storeOriginalFile(String fileHash, byte[] contents)`,
  which answers the reference. `DocumentHandlingServiceImpl` takes `DocumentDao` and
  `FileStorageService` by constructor, and passes `ORIGINAL_FILE`.
- `DocumentSubmissionServiceImpl.getTokenFromDocument`, in order: read the bytes; build the
  document; look it up by hash; **answer a cached result, if that is what is asked, without storing
  anything**; store the file; then set the reference, on the new document or on the stored one,
  which is reset and stored as today. So a failed store changes no record, and the `storeDocument`
  flag stays false.
- `storeDocumentAndQueueForProcessing` does not change.

### 3.8 Configuration

| Where | What |
|---|---|
| `application.properties` | A comment for `dsh.file-store` and `dsh.storage.local-directory`: the values, the default directory, that it is the operating system's temporary directory, and that the default is in `LocalFileStorageService`. No key (§2.1) |
| `application-test.properties` | `dsh.storage.local-directory=target/it-file-store`, and its header comment no longer says that nothing differs |
| `dsh-rest-api/pom.xml`, `start-application` | `--dsh.storage.local-directory=${project.build.directory}/http-it-file-store` |

## 4. Files to change

| File | Change |
|---|---|
| `dsh-data/src/main/java/com/mriss/dsh/data/storage/FileStorageService.java`, `StoredObjectKind.java`, `exception/FileStorageException.java`, `local/LocalFileStorageService.java` | new |
| `dsh-data/src/test/java/com/mriss/dsh/data/storage/contract/FileStorageServiceContractTest.java`, `local/LocalFileStorageServiceTest.java` | new |
| `dsh-data/src/main/java/com/mriss/dsh/data/models/Document.java`, and `DocumentTest.java` | §3.6 |
| `dsh-data/src/test/java/com/mriss/dsh/data/document/dao/contract/DocumentDaoContractTest.java` | the new constructor; a reference on `documentWithResults()` |
| `dsh-data/pom.xml` | the test jar's second package; `commons-io` out |
| `dsh-rest-api/src/main/java/com/mriss/dsh/restapi/service/`: `DocumentHandlingService.java`, `DocumentHandlingServiceImpl.java`, `DocumentSubmissionServiceImpl.java`, `DocumentSubmissionService.java` (Javadoc) | §3.7 |
| `dsh-rest-api/src/test/java/com/mriss/dsh/restapi/service/`: `DocumentHandlingServiceImplTest.java`, `DocumentSubmissionServiceImplTest.java`, `DocumentEnqueueResponseMessageHandlerTest.java` | the new behaviour; `Document` built from bytes |
| `dsh-rest-api/src/test/java/com/mriss/dsh/restapi/integration/DocumentResourceIT.java` | `Document` built from bytes |
| `…/integration/FileStoreSelectionIT.java`, `…/integration/FileStoreSubmissionIT.java` | new |
| `application.properties`, `application-test.properties`, `dsh-rest-api/pom.xml` | §3.8 |
| `src/site/markdown/README.md`, `docs/wiki/Architecture.md`, `docs/wiki/Home.md`, `specs/features/document-analysis.md`, `specs/features/rest-api-endpoints.md`, `specs/architecture/system-design.md`, `specs/architecture/ADR-001-GCP-based-components.md`, `dsh-data/src/site/markdown/index.md` | T6 |

## 5. Global constraints

- Java 17. JUnit 5, AssertJ and Mockito as already used. No new dependency.
- A unit test never starts a Spring context (`check-unit-tests-context-free.sh`).
- **No test writes outside its module's `target/`.**
- Every module holds 95% LINE and 95% BRANCH. Checkstyle and SpotBugs pass with no finding and no
  new suppression.
- No type, message or signature in `com.mriss.dsh.data.storage` outside `local` names a technology.
- The root `README.md` is generated, and is not edited by hand.
- Commit messages follow `<type>(#200): <summary>`, and end with the session's attribution lines.
- Every local `mvn` run is logged under `.logs/` as `CLAUDE.md` says, and its exit code reported.

## 6. Verification

### 6.1 Gates

- Gates 1 and 2: `mvn -B clean install`, log `.logs/mvn-clean-install.log`.
- Gate 3: `mvn -B clean verify -DintegrationTests -pl dsh-data,dsh-rest-api -amd`, log
  `.logs/mvn-verify-it.log`. Needs Docker running.
- Markdown lint, the command in `CLAUDE.md`.

### 6.2 Checks

- `jar tf dsh-data/target/dsh-data-0.4.0-SNAPSHOT-tests.jar` lists only `META-INF/`, directories,
  and classes under the two contract packages.
- The contract test fails on each broken store of T5, and passes 10 runs in a row on the real one.
- After gates 1 to 3, the default directory does not exist, and `git status` is clean.
- `git grep -n originalFileContents -- '*.java'` finds nothing.

## 7. Review focus

Inputs no AC names, most likely to bite first. Each has its test in the owning task.

1. The operating system removes the directory between two stores: the next store recreates it, and
   the removed object reads as empty (T2).
2. A reference with `..`, an absolute path, a backslash, or an existing file outside the store:
   empty, and the outside file is not read (T2).
3. Two submissions of one file overlap: both stores succeed and one object is left. That is what
   failed on Windows without the lock (T2).
4. `dsh.storage.local-directory` is blank: it must not become the working directory (T2).
5. An empty file: stored and read back as zero bytes, not as missing (T2).

## 8. Tasks

### T1 — Baseline

- [x] **Step 1:** On the task branch, run gates 1 and 2 as §6.1 says. Expected: exit 0.
- [x] **Step 2:** Record the LINE and BRANCH ratios of `dsh-data` and `dsh-rest-api` in §10, and
  whether the default directory exists.

### T2 — The interface, the contract test and the local store (AC001 to AC006, part of AC008)

**Files:** the new files of `dsh-data` in §4, and `dsh-data/pom.xml`'s test jar.

**Produces:** the types of §3.2; `LocalFileStorageService(String)`, with the package-private
`DIRECTORY` and `LocalFileStorageService(String, ObjectWriter)`.

- [x] **Step 1: Write the contract test** of §3.4, with the types of §3.2 as signatures only:
  - `store_whenObjectIsNew_shouldReadBackTheSameBytes`, over both kinds.
  - `store_whenContentsAreEmpty_shouldReadBackZeroBytes`: the read is present, with length 0.
  - `store_whenSameHashAndKind_shouldReplaceUnderTheSameReference`: contents of 10 bytes, then of
    3: the references are equal, and the read is the 3 bytes.
  - `store_whenOtherKind_shouldLeaveTheFirstKindAsItWas`: the references differ, and each reads back
    its own bytes; the same after one of them is replaced.
  - `store_whenOtherDocument_shouldLeaveTheFirstDocumentAsItWas`: the same, over two hashes.
  - `store_whenArrayIsChangedAfterwards_shouldKeepWhatWasStored`.
  - `read_whenReturnedArrayIsChanged_shouldKeepWhatWasStored`.
  - `read_whenNothingWasStored_shouldBeEmpty`: the reference of one hash's original file, with the
    hash replaced by a new one: `reference.replace(hash, newFileHash())`.
  - `read_whenOnlyTheOtherKindWasStored_shouldBeEmpty`: the same, where the new hash has an
    indexing output stored and no original file.
  - `read_whenReferenceIsNotFromTheStore_shouldBeEmpty`: `""`, `"nothing"`, `"../" + reference`,
    `"/" + reference`, `reference + "/.."`, `reference + "x"`.
  - `store_whenArgumentIsInvalid_shouldThrowIllegalArgumentException`: a null hash, a hash of 63
    characters, one with an uppercase letter, `"../" + 61 characters`, a null kind, null contents.
  - `read_whenReferenceIsNull_shouldThrowIllegalArgumentException`.
  - `read_whenObjectIsBeingReplaced_shouldReturnOneWholeObject`: §3.4's concurrent case. Every read
    is present and equals one of the two arrays, and every future is read with a 30-second timeout.

  The two read cases that build a reference say why in a comment: the contract makes it opaque to
  callers, and only this test needs one that was never issued. `read_whenNothingWasStored` needs no
  knowledge of the layout beyond its holding the hash, which ADR-004 section 7 fixes.
- [x] **Step 2: Write `LocalFileStorageServiceTest extends FileStorageServiceContractTest`.**
  `newStore()` uses a directory of its own per test, `target/local-file-storage-test/<random UUID>`.
  Its own cases:
  - `constructor_shouldCreateNothing`.
  - `constructor_whenDirectoryIsBlank_shouldThrowIllegalArgumentException`: `""` and `"  "`.
  - `directory_whenKeyIsAbsent_shouldBeUnderTheTempDirectory`: a `StandardEnvironment` without its
    system environment source resolves `DIRECTORY`; as a `Path` it equals
    `Path.of(System.getProperty("java.io.tmpdir"), "dsh-" + System.getProperty("user.name"),
    "files")`. Nothing is created.
  - `directory_whenKeyIsSet_shouldBeTheKey`: the same, with a `MapPropertySource` added.
  - `read_whenAnotherInstanceStoredIt_shouldReadItBack`: two instances on one directory.
  - `store_whenDirectoryWasRemoved_shouldCreateItAgain`: remove it recursively; the read is empty,
    the next store succeeds and reads back.
  - `read_whenReferenceNamesFileOutside_shouldBeEmpty`: a file beside the directory, reached by
    `"../<name>"`, by its absolute path, and by `"..\\<name>"`.
  - `store_shouldWriteOnlyUnderTheDirectory`: the regular files under the directory's parent are
    exactly `<directory>/<hash>/original`, so no temporary file is left either.
  - `store_whenWriteFailsHalfWay_shouldKeepThePreviousObject`: store with the public constructor;
    then, with one whose writer writes half the bytes and throws `IOException("disk full at
    C:/secret")`: `FileStorageException`, with that cause, with a message that contains neither
    `secret` nor the directory; the previous object reads back, and no temporary file is left.
  - `store_whenDirectoryIsFile_shouldThrowFileStorageException`, and the same for `read`.
  - `read_whenObjectIsDirectory_shouldThrowFileStorageException`: a directory made at
    `<directory>/<hash>/original`.
  - `store_whenManyCallersStoreOneObjectAtOnce_shouldLeaveOneOfThem`: 8 threads, 50 rounds, each
    round released by one latch. No call fails, and the read equals one of the eight arrays.
- [x] **Step 3:** `mvn -B -pl dsh-data -am test -Dtest=LocalFileStorageServiceTest
  -Dsurefire.failIfNoSpecifiedTests=false`, logged. Expected: the tests fail on the empty bodies.
- [x] **Step 4:** Write §3.3's contract on the Javadoc, and implement §3.5.
- [x] **Step 5:** Same command. Expected: pass.
- [x] **Step 6:** Add the second package to the test jar (§3.4). `mvn -B -pl dsh-data -am
  -DskipTests package`, logged, then §6.2's `jar tf`.
- [x] **Step 7:** Commit: `feat(#200): a file store behind an interface, with a contract and a local store`.

### T3 — Selection (AC007, AC008)

**Files:** `DocumentHandlingService.java`, `DocumentHandlingServiceImpl.java`,
`DocumentHandlingServiceImplTest.java`, `FileStoreSelectionIT.java`, §3.8's three files.

**Consumes:** T2's types.
**Produces:** `String DocumentHandlingService.storeOriginalFile(String fileHash, byte[] contents)`.

- [x] **Step 1: Write the failing tests.**
  - `DocumentHandlingServiceImplTest.storeOriginalFile_shouldStoreItAsTheOriginalFile`: the mock
    `FileStorageService.store(hash, ORIGINAL_FILE, contents)` answers `"a-reference"`, and so does
    the service.
  - `FileStoreSelectionIT`, modelled on `PersistenceSelectionIT`: the key absent (asserted absent
    from the environment), `local`, and `gcs`, which fails with `NoSuchBeanDefinitionException` of
    `FileStorageService`. In the first two, `LocalFileStorageService` is the only
    `FileStorageService` in the context.
- [x] **Step 2:** `mvn -B -pl dsh-rest-api -am test -Dtest=DocumentHandlingServiceImplTest
  -Dsurefire.failIfNoSpecifiedTests=false`, logged. Expected: compilation fails on
  `storeOriginalFile`.
- [x] **Step 3:** Implement §3.7's first bullet and §3.8. Move the test's fixture from `FileUtils`
  to `Files.readAllBytes`.
- [x] **Step 4:** Same command. Expected: pass.
- [x] **Step 5:** `mvn -B install -DskipTests`, then `mvn -B verify -DintegrationTests
  -pl dsh-rest-api -Dit.test=FileStoreSelectionIT`, both logged, with Docker running. Expected: 3
  pass.
- [x] **Step 6: The singleton is what stops the startup.** In the working tree only, inject the
  store into `DocumentSubmissionServiceImpl` and not into `DocumentHandlingServiceImpl`. Run
  step 5's second command with `-Dtest=None -Dsurefire.failIfNoSpecifiedTests=false`, which skips
  the unit tests this breaks. Expected: the `gcs` case fails, because the application starts.
  Restore, and record it in §10.
- [x] **Step 7:** Commit: `feat(#200): select the file store by dsh.file-store`.

### T4 — The bytes leave `Document` (AC009, AC011, part of AC010)

**Files:** `Document.java`, `DocumentTest.java`, `DocumentDaoContractTest.java`, `dsh-data/pom.xml`,
`DocumentSubmissionServiceImpl.java`, `DocumentSubmissionService.java`, and the three remaining
test classes of `dsh-rest-api` in §4.

**Consumes:** T3's `storeOriginalFile`.
**Produces:** §3.6's constructors, `getOriginalFileReference()` and
`setOriginalFileReference(String)`.

- [x] **Step 1: Write the failing tests** in `DocumentTest`:
  - `constructor_whenGivenContents_shouldHashThem`: `{1, 2, 3}` hashes to
    `039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81`, the leading zero kept.
  - `constructor_whenGivenAllFields_shouldHaveEachOfThem`: each of the nine, the hash and the
    reference as given, with no bytes anywhere.
  - `constructor_whenGivenContents_shouldHaveNoReference`.
  - `fullyPopulated()` gains a reference, so the `copy*` cases hold it;
    `copy_whenChanged_shouldLeaveTheOriginalAsItWas` and its reverse change it too.
  - The cases of the contents and of the stream constructor go; the fixtures that used them build
    from `Files.readAllBytes`.

  In `DocumentDaoContractTest`, `documentWithResults()` sets a reference, and
  `documentWithToken` takes its hash from `document(contents).getFileHash()`.

  In `DocumentSubmissionServiceImplTest`, with the mock's `storeOriginalFile` answering
  `"a-reference"` where a case reaches it:
  - `getTokenFromDocument_whenFileIsNew_shouldStoreItsBytesAndKeepTheReference`: called with the
    fixture's bytes and their SHA-256; the document given to the message handler has the reference.
  - `getTokenFromDocument_whenFileIsResubmitted_shouldStoreTheFileBeforeTheRecord`: `InOrder` of
    `storeOriginalFile`, then `storeDocument`; the document stored has the reference.
  - `submission_whenFileIsNew_shouldStoreTheFileBeforeTheRecord`: the same order, over
    `getTokenFromDocument` then `storeDocumentAndQueueForProcessing`.
  - `getTokenFromDocument_whenCachedResultIsAnswered_shouldStoreNoFile`.
  - `getTokenFromDocument_whenFileCannotBeStored_shouldFailAndCreateNoRecord`: the mock throws
    `FileStorageException("The file could not be stored.", new IOException("C:/secret"))`. A
    `DocumentSubmissionException` with exactly that first message; then
    `storeDocumentAndQueueForProcessing()` stores and enqueues nothing.
  - `getTokenFromDocument_whenResubmittedFileCannotBeStored_shouldLeaveTheRecordAsItWas`: the same,
    with the stored document at `QUEUED_FOR_INDEXING_SUCCESS`: its status is unchanged, and
    `storeDocument` is never called.
- [x] **Step 2:** `mvn -B -pl dsh-data,dsh-rest-api -am test`, logged. Expected: compilation fails
  on the constructors.
- [x] **Step 3:** Implement §3.6 and §3.7's second bullet, with the Javadoc of both interfaces.
  Move `DocumentResourceIT` and `DocumentEnqueueResponseMessageHandlerTest` to bytes.
- [x] **Step 4:** Same command. Expected: pass. `git grep -n 'originalFileContents\|commons.io' --
  '*.java' '*/pom.xml'`. Expected: nothing.
- [x] **Step 5:** Commit: `feat(#200): keep a reference to the file in the record, not its bytes`.

### T5 — The running application, and the proofs (AC002, AC003, AC010, AC012)

**Files:** `FileStoreSubmissionIT.java`.

- [x] **Step 1: Write `FileStoreSubmissionIT`.** `@SpringBootTest(webEnvironment = RANDOM_PORT,
  properties = "dsh.storage.local-directory=target/submission-it-file-store")`, profile `test`,
  `DocumentQueueService` a `@MockitoBean`, the real `DocumentDao` and `FileStorageService`, and a
  `RestTemplate` with the timeouts of `DocumentResourceHttpIT`. Before each test, the directory is
  deleted and the documents cleared.
  - `submit_shouldStoreTheFileBeforeItAnswers`: when the answer arrives, with no wait, exactly one
    regular file is under the directory, and its bytes equal the fixture's.
  - `submit_whenTheRecordIsStored_shouldReferToTheSubmittedBytes`: poll `findDocumentByToken` for
    at most 15 seconds; `read(document.getOriginalFileReference())` equals the fixture's bytes.
  - `submit_whenSameFileTwice_shouldLeaveOneFile`: the second after the first record is found; both
    tokens equal, and one regular file.
- [x] **Step 2:** `mvn -B install -DskipTests`, then `mvn -B verify -DintegrationTests
  -pl dsh-rest-api -Dit.test=FileStoreSubmissionIT`, logged. Expected: 3 pass. Then move
  `storeOriginalFile` into `storeDocumentAndQueueForProcessing`, behind a 1-second sleep, in the
  working tree only, and run it again with `-Dtest=None -Dsurefire.failIfNoSpecifiedTests=false`.
  Expected: the first case fails. Restore.
- [x] **Step 3: The contract test bites.** In the working tree only, one at a time, and record
  which case caught each in §10:

  | Broken store | Expected to be caught by |
  |---|---|
  | writes in place, with no temporary file and no lock | the concurrent read, 5 runs of 5 |
  | writes to a temporary file and moves it, with no lock | on Windows, the concurrent read or the many callers |
  | adds a counter to the reference | the replacement under the same reference |
  | ignores the kind | the other kind |
  | throws on a missing object | the two empty reads |
  | does not check the reference | the file outside |

- [x] **Step 4: Not flaky.** `LocalFileStorageServiceTest` on the real store, 10 runs in a row.
- [x] **Step 5:** `git checkout -- dsh-data/src/main dsh-rest-api/src/main`; `git status` shows only
  the new test. Commit: `test(#200): prove on the running application that the record refers to the file`.

### T6 — The documents (AC013)

- [x] **Step 1: The README's source**, `src/site/markdown/README.md`. "What this version does", the
  `dsh-data` entry and "Where Documents Are Kept" say: the record is kept in memory and the file in
  a file store, a directory by default; its path, `dsh-<user name>/files` under the operating
  system's temporary directory; `dsh.storage.local-directory` moves it; `dsh.file-store` selects
  the store, `local` is its only value, and any other stops the startup; the files outlive the run,
  DSH removes none of them, and the operating system may clean its temporary directory.
- [x] **Step 2: The wiki.** `Architecture.md`: the file store leaves the diagram's planned class,
  with a solid edge from `dsh-data`, whose label gains it; the edge from `dsh-gcp` stays dashed.
  "Built" says that `dsh-data` holds the local file store, and what it keeps; "Planned" keeps the
  indexing stage's output and the cloud adapter. `Home.md` line 9 says that the file goes to a file
  store. Generic terms only, as `docs/wiki/README.md` asks.
- [x] **Step 3: The specs.** `document-analysis.md`: the steps of `/submit` with the file stored
  before the answer; the paragraph on MongoDB replaced by where the record and the file are kept;
  the planned bullet on MongoDB and the file store removed. `rest-api-endpoints.md`: a row in the
  table of failures: `/submit` while the file store cannot store the file, `200`, `TokenDto`:
  `token` `ERROR`, `message` `Error submitting file: The file could not be stored.`, and no record
  is created or changed. `system-design.md`, `dsh-data`: the `FileStorageService` interface and its
  local implementation. `ADR-001`, the two places that name `fileStorageUri`: a reference to the
  object, opaque to the record. `dsh-data/src/site/markdown/index.md`: the file store.
- [x] **Step 4:** Search `specs/features`, `specs/architecture/system-design.md`, `docs` and `src/site`
  for "file store", "original file" and "in memory", and correct what this story made stale. Dated
  records (`profiles-and-configuration.md`, ADR-003, ADR-004, the PRD) are not edited: the PRD is
  `dsh-reconcile-prd`'s.
- [x] **Step 5:** Markdown lint. Expected: clean. Commit: `docs(#200): describe the file store`.

### T7 — Gates (AC008, AC014)

- [x] **Step 1:** Gates 1 and 2, §6.1. Expected: exit 0; record the ratios.
- [x] **Step 2:** Start Docker, then gate 3, §6.1. Expected: exit 0.
- [x] **Step 3:** §6.2's checks. If the default directory existed at T1, compare its file count
  instead.
- [x] **Step 4: A run from a checkout.** With RabbitMQ running, start the jar with no argument,
  submit one fixture, and stop it. Expected: one file under the default directory, and `git status`
  clean. Then remove that directory, if T1 recorded that it did not exist.
- [x] **Step 5:** Fill §10. Commit: `docs(#200): record the verification results`.

## 9. Acceptance criteria

| AC | Where | Evidence |
|---|---|---|
| AC001: one interface, two kinds, no technology named | §3.2, §3.3; T2 | the contract's kind and document cases; the interface reviewed |
| AC002: a repeat replaces | §3.3; T2, T5 | `store_whenSameHashAndKind_shouldReplaceUnderTheSameReference` |
| AC003: a whole object, and the previous one after a failure | §3.5; T2, T5 | the concurrent read; `store_whenWriteFailsHalfWay_shouldKeepThePreviousObject`; T5's broken stores |
| AC004: missing is told apart from unreachable | §3.2, §3.3; T2 | the empty reads; the `FileStorageException` cases |
| AC005: the contract on the Javadoc, one test, published | §3.3, §3.4; T2 | the Javadoc; the `jar tf` listing |
| AC006: the local store | §3.5; T2 | `LocalFileStorageServiceTest` |
| AC007: the key selects | §3.5, §3.7; T3 | `FileStoreSelectionIT`; T3 step 6 |
| AC008: the directory's default | §3.5, §3.8; T2, T3, T7 | `directory_whenKeyIsAbsent_shouldBeUnderTheTempDirectory`; T7 steps 3 and 4 |
| AC009: the bytes leave `Document` | §3.6; T4 | the `DocumentTest` constructor cases; the `git grep` |
| AC010: the file before the record and the answer | §3.7; T4, T5 | the `InOrder` cases; `FileStoreSubmissionIT` |
| AC011: a file that cannot be stored | §3.2, §3.7; T2, T4 | the two `…CannotBeStored…` cases; the message in `store_whenWriteFailsHalfWay…` |
| AC012: one file after a resubmission | §3.5; T5 | `submit_whenSameFileTwice_shouldLeaveOneFile`; today's token and status cases still pass |
| AC013: the documents, read as §3.1 says | T6 | the documents |
| AC014: gates 1, 2, 3 and lint | §6.1; T7 | §10 |

## 10. Verification results

Filled in by T1, T3, T5 and T7.

| Task | Check | Result |
|---|---|---|
| T1 | Gates 1 and 2, `mvn -B clean install` | exit 0. `dsh-data` LINE 286/289 (0.990), BRANCH 104/104. `dsh-rest-api` LINE 123/126 (0.976), BRANCH 29/30 (0.967). Ratios from the aggregate report |
| T1 | The default directory | did not exist |
| T2 | Red, then green | 26 of 27 cases failed on the empty bodies. The other is `constructor_shouldCreateNothing`, which an empty body passes. Then 27 pass |
| T3 | `FileStoreSelectionIT` | 3 pass |
| T3 | Step 6: the store injected only into the request-scoped service | the `gcs` case fails, "the startup must fail" (1 of 3). Restored |
| T4 | Red, then green | compilation failed on the constructors. With `Document` changed and the submission not storing, 5 of the 6 new submission cases failed. Then all pass. The `git grep` finds nothing |
| T5 | `FileStoreSubmissionIT` | 3 pass |
| T5 | Step 2: the file stored after the answer | `submit_shouldStoreTheFileBeforeItAnswers` fails, and `submit_whenSameFileTwice_shouldLeaveOneFile` with it. Restored |
| T5 | Writes in place, no lock | caught 5 runs of 5 by the concurrent read, with reads of 0 to 983,040 bytes. Also by the many callers, and the two cases of a failing writer |
| T5 | Moves atomically, no lock (Windows) | caught 3 runs of 3 by both the concurrent read and the many callers |
| T5 | Counter in the reference | `store_whenSameHashAndKind_shouldReplaceUnderTheSameReference`, and 8 others |
| T5 | Ignores the kind | `store_whenOtherKind_shouldLeaveTheFirstKindAsItWas` and `read_whenOnlyTheOtherKindWasStored_shouldBeEmpty` |
| T5 | Throws on a missing object | the two empty reads, and `store_whenDirectoryWasRemoved_shouldCreateItAgain` |
| T5 | Does not check the reference | `read_whenReferenceNamesFileOutside_shouldBeEmpty` and `read_whenReferenceIsNotFromTheStore_shouldBeEmpty` |
| T5 | `LocalFileStorageServiceTest`, 10 runs in a row | 10 pass |
| T6 | Markdown lint | exit 0 |
| T7 | Gates 1 and 2 | exit 0. `dsh-data` LINE 342/345 (0.991), BRANCH 120/120. `dsh-rest-api` LINE 131/134 (0.978), BRANCH 32/32. 133 and 51 unit tests |
| T7 | Gate 3 | exit 0. 32 integration tests |
| T7 | The test jar | the two contract tests and no other class |
| T7 | After gates 1 to 3 | the default directory does not exist, `git status` is clean, and `originalFileContents` is in no Java file |
| T7 | The jar run from the checkout, no argument | `QUEUED_FOR_INDEXING_SUCCESS`. One file under the default directory, `<hash>/original`, with the fixture's SHA-256. `git status` clean. The directory was then removed |

Where the build departs from the text above:

- **`DocumentHandlingServiceImpl`'s constructor is package-private** (§3.7). Public, SpotBugs reports
  `EI_EXPOSE_REP2` on `DocumentDao`, whose `clearDocuments` it takes for a setter, and §5 allows no
  new suppression. Spring and the tests of the package use it as it is.
- **`LocalFileStorageServiceTest`'s directory is `<random UUID>/files`**, so that its parent, which
  one case lists, is the test's own.
- **One case more**, `store_whenTemporaryFileCannotBeDeleted_shouldStillThrowTheFirstFailure`, for the
  suppressed failure of §3.5.
- **Two files more than §4 lists**: the description of `/submit` in
  `specs/api/openapi/dsh-rest-api.yaml`, and `dsh-rest-api/src/site/markdown/index.md`. This story
  made both stale.

### 10.1 Local review

`/code-review` at high effort on `be3c2f026`, on 2026-11-29: nine findings, none of them verified by
the reviewer. Each was checked against the code, and the owner decided what to do with each.

| Finding | Verdict | Outcome |
|---|---|---|
| 1: overlapping submissions of one file can end with a token that never resolves | Valid, read from the code. It was there before, and this story widens it by one write of a file | Not fixed here. Wave 2 task 1 carries it, in the PRD |
| 2: on Windows, a read through a file answers "no such object" | Valid, reproduced with the parent of the directory and with the hash's directory, against AC004 | Fixed, with a case for each |
| 3: on a shared Linux host, another user can make the default directory first | Valid in part, tried in a container. A 0777 tree made first let its owner replace a file, and a 0700 one blocked every store. A symbolic link was blocked by the kernel, and reading a file by its `0600` | Fixed: on POSIX, directories are for their owner only, and a default directory another user owns is refused (`OwnerCheck`) |
| 4: the contract says every submission gets a new token | Valid, and it is `#185` | Not changed here |
| 5: the contract says an unreachable document store does not fail `/submit` | Valid: the lookup by hash comes before the answer. The claim was there before | Corrected in both documents |
| 6: no `force()` before the move | Valid for a power loss or a system crash, which §3 does not promise against | Not changed |
| 7: a write that fails with an unchecked exception leaves a temporary file | Valid | Fixed, with a case. A killed JVM still leaves one |
| 8: `FileStoreSubmissionIT`'s tests can reach each other | Not reproduced: the old tests pass with 1.5 seconds between the record and the enqueue | Each test waits for its enqueue all the same |
| 9: `DocumentResource`'s Javadoc says the file is stored after the answer | Valid | Corrected |

What the fixes change in §3.5: the public constructor takes the user's directory too, the
package-private one takes a check, and the read's test of the directory is now one of the nearest
existing path, made when a file is missing. The refusal is made on every store and every read,
because the operating system may clean the directory at any time. It asks who owns a file that the
process has just made, inside the store's directory, so it needs no user name.

| Check, after the fixes | Result |
|---|---|
| Red | 7 of the new cases failed on inert stubs: the two of finding 2, the two refusals and the two of the directories of finding 3, and finding 7's |
| `LocalFileStorageServiceTest` on Linux, `eclipse-temurin:17`, as a normal user | 39 of 39, the POSIX case included, which Windows skips |
| The attacks of finding 3 on the real class, in that container | all refused: 0777 tree, 0700 directory and symbolic link. A user with no passwd entry stores and reads |
| Gates 1 and 2 | exit 0. `dsh-data` LINE 377/382 (0.987), BRANCH 130/130. `dsh-rest-api` LINE 131/134 (0.978), BRANCH 32/32. 145 and 51 unit tests |
| Gate 3 | exit 0. 32 integration tests. The default directory does not exist |
| `LocalFileStorageServiceTest` on Windows, 10 runs in a row | 10 pass |
| Markdown lint | exit 0 |
