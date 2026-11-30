package com.mriss.dsh.restapi.service;

import com.mriss.dsh.data.models.Document;

/**
 * Interface responsible to handle document operations called from the rest service layer.
 *
 * @author riss
 */
public interface DocumentHandlingService {

    /**
     * Stores a submitted file, or replaces the one stored for the same hash. It is stored before the
     * record that refers to it.
     *
     * @param fileHash the hash of the file's contents, as the document has it
     * @param contents the file's contents
     * @return the reference to the stored file, for the document's record
     * @throws com.mriss.dsh.data.storage.exception.FileStorageException if the file cannot be stored
     */
    public String storeOriginalFile(String fileHash, byte[] contents);

    /**
     * Stores a document at the database.
     *
     * @param d document to be stored
     * @return the database generated unique id of the new stored document
     */
    public String storeDocument(Document d);

    /**
     * Get document by hash code.
     *
     * @param hash the documents hash based on its original binary contents
     * @return the document with that hash, processed or not; null when
     *     no document has that hash
     */
    public Document getDocumentByHash(String hash);

    /**
     * Gets the document a submission token belongs to.
     *
     * @param token the token the submission was answered with
     * @return the document, or null when no document has that token
     */
    public Document getDocumentByToken(String token);

}
