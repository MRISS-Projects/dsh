package com.mriss.dsh.data.document.dao;

import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.models.DocumentStatus;

/**
 * Spec for Data Access Object used to handle documents in the database.
 *
 * <h2>Contract</h2>
 *
 * <p>Every store owes what follows, beyond its signatures. The reasons are in ADR-003, section 1,
 * "Compare-and-set" and "Atomicity", and the contract is held by one test that every store passes
 * (section 3, rule 5): {@code DocumentDaoContractTest}, published in {@code dsh-data}'s test jar.
 *
 * <ol>
 *   <li><b>An id, a file hash and a token each name one document at most.</b></li>
 *   <li><b>An advance is atomic</b> (Atomicity, requirement 1). No other write to the document comes
 *       between the comparison and the write. Of callers attempting one advance at once, one gets
 *       {@link StatusAdvance.Outcome#ADVANCED} and the rest {@link StatusAdvance.Outcome#FOUND_CHANGED}.
 *       An advance whose target is the status it expects is outside that: it changes nothing, so
 *       every caller gets {@link StatusAdvance.Outcome#ADVANCED}.</li>
 *   <li><b>A read returns a committed state</b> (requirement 2): the document as it was before a
 *       write or as it is after, never part of one. A read takes no lock and does not wait for a
 *       writer.</li>
 *   <li><b>A status that reports success is written after the result it reports</b> (requirement 3).
 *       This is the flow's to keep, not the store's: a store cannot see what a status claims.</li>
 *   <li><b>After the first store, a write names its fields</b> (requirement 4). An advance writes
 *       the status and its message only. <b>One exception remains:</b> {@link #storeDocument(Document)}
 *       given a document already stored replaces it whole. The submission flow needs it, to reset a
 *       resubmitted document and to record its enqueueing; Wave 2 task 1 deletes the enqueue path and
 *       removes the exception.</li>
 *   <li><b>A caller holds a copy, never the stored object</b> (requirement 5). Changing a document a
 *       finder returned, or one after storing it, changes nothing in the store. The one change a
 *       store makes to its argument is to give a new document its id.</li>
 *   <li><b>An advance on a missing document changes nothing and creates nothing</b> (ADR-004,
 *       section 7).</li>
 * </ol>
 *
 * @author riss
 */
public interface DocumentDao {

    /**
     * Writes a document to the database, under its own id if it has one. A document with no id is
     * given a new one, on the instance itself.
     *
     * @param document the document to add, or to replace whole when it is already stored
     * @return the id of the document
     * @throws IllegalArgumentException if the document is null, or has no file hash or no token
     * @throws IllegalStateException if another document has the file hash or the token, or if the
     *     document stored under the id has another file hash or token; nothing is written
     */
    String storeDocument(Document document);

    /**
     * Gets a document by its internal unique id.
     *
     * @param id the unique internal database id of a document
     * @return a copy of the document, or null when no document has that id or it is null
     */
    Document findDocumentById(String id);

    /**
     * Gets the document for the given hash based on the original file binary contents. A hash
     * belongs to one document at most.
     *
     * @param documentHash the hash based on document original binary content
     * @return a copy of the document, or null when no document has that hash or it is null
     */
    Document findDocumentByHash(String documentHash);

    /**
     * Gets a document by its generated processing token.
     *
     * @param token the token to be used to search for the document
     * @return a copy of the document, or null when no document has that token or it is null
     */
    Document findDocumentByToken(String token);

    /**
     * Writes a document's status only if the stored one is the status the caller expects. The status
     * message becomes the target's, as {@link Document#transitionStatus} sets it, and no other field
     * changes. The store does not check that {@code expected} leads to {@code target}:
     * {@link DocumentStatus#transition} is the flow's to apply. {@code expected} equal to
     * {@code target} is allowed, and reports {@link StatusAdvance.Outcome#ADVANCED} with nothing
     * visibly changed.
     *
     * @param id the id of the document
     * @param expected the status the caller expects to find
     * @param target the status to write
     * @return {@link StatusAdvance#advanced} with the target when it was written,
     *     {@link StatusAdvance#foundChanged} with the status found when that was not
     *     {@code expected}, or {@link StatusAdvance#notFound} when no document has the id, in which
     *     case nothing is created
     * @throws IllegalArgumentException if any argument is null
     */
    StatusAdvance advanceStatus(String id, DocumentStatus expected, DocumentStatus target);

    /**
     * Removes all documents from the database.
     */
    void clearDocuments();

}
