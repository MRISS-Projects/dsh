# Document Analysis Specification

## Overview

What happens to a document once it is submitted. DSH is planned to extract its text and to rank its
keywords and its top sentences, which are its smart highlights (`./smart-highlighting.md`). Today a
submitted document's file and record are stored and its id is queued, and no analysis runs.

## Today

### What `/submit` does with a document

1. It reads the file, computes its SHA-256 hash, and looks for a record with that hash. With none,
   it makes a new document, with a new token. With one, it takes that document, with its token. The
   file's type is not checked. A file over 1 MB never reaches the controller: Spring Boot's
   multipart default rejects it with `500` (`./rest-api-endpoints.md`).
2. It stores the file in the file store, where it replaces the one stored for the same hash, and
   the document takes the reference to it. If the file cannot be stored, the submission fails, and
   no record is created or changed. A document that had a record is then put back at its first
   status, and its record is stored.
3. It starts, asynchronously, the store of the document's record as `QUEUED_FOR_INDEXING` and the
   send of its id to RabbitMQ.
4. It answers with the token, without waiting for step 3 (`./rest-api-endpoints.md`). The
   enqueue's outcome gives `QUEUED_FOR_INDEXING_SUCCESS` or `QUEUED_FOR_INDEXING_ERROR`
   (`./indexing-workflow.md`).

### Where a document is kept

- **The record** is in the document store, selected by `dsh.persistence`: in memory by default, so
  it is lost when the application stops. It holds the file's hash and an opaque reference to the
  file, never the file's bytes.
- **The file** is in the file store, selected by `dsh.file-store`: by default a directory, named by
  `dsh.storage.local-directory`. It outlives the application, and DSH never removes it. The
  directory's default is under the operating system's temporary directory, which the operating
  system may clean. Nothing reads the file back yet: the indexing stage will.

### What does not happen

- **Nothing consumes the queue**, so a document is never analysed.
- **The analysis modules are not wired to anything.** `dsh-keyword-extractor`,
  `dsh-top-sentences-extractor` and `dsh-doc-indexer` are libraries with no code yet, and
  `dsh-doc-processor-worker` is gone (`#177`, ADR-003 section 2).
- **No text is extracted** from a file.

## Planned

- **One flow carries a document through every status** to `SENTENCES_PROCESSED_SUCCESS`, with
  pass-through stages at first (Wave 2 task 1, ADR-003 section 1).
- **Text extraction** from PDF and HTML into title, paragraphs, sentences and terms (Wave 3 task 1).
- **Corpus term statistics**: term frequency per document and document frequency across the corpus
  (Wave 3 task 2, ADR-003 section 5).
- **TF and IDF variants**, as the keyword paper defines them (Wave 3 task 3).
- **Keyword ranking** by a meta-algorithmic combination of those variants, with a limit on the
  number of keywords returned (Wave 3 task 4).
- **Sentence similarity to the title**, by the sentence paper's algorithm (Wave 3 task 5).
- **Sentence ranking**, which returns the top sentences with their paragraph numbers, with a limit
  on the number returned (Wave 3 task 6).
- Every algorithm is written against the two reference papers (Wave 1 task 7), and each Wave 3
  story brings its expected-output fixtures.

## References

- ADR-003, the document pipeline: `../architecture/ADR-003-document-pipeline.md`
- Document statuses: `../architecture/document-status-workflow.md`
- The PRD's waves: `../product/PRD.md`
- The contract: `../api/openapi/dsh-rest-api.yaml`
- Indexing workflow: `./indexing-workflow.md`
- Smart highlighting: `./smart-highlighting.md`
