package com.mriss.dsh.data.models;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.annotation.Id;

/**
 * A submitted document: the hash of its contents, the reference to them in the file store, the token
 * that identifies the submission, its status in the pipeline, and the keywords and sentences
 * extracted from it. It never holds the contents themselves. Two documents are equal when their
 * contents hash the same.
 */
public final class Document {

    static final Logger logger = LoggerFactory.getLogger(Document.class);

    @Id
    private String id;

    private String title;

    private String token;

    /** The SHA-256 of the contents, 64 lowercase hexadecimal characters: it identifies the document. */
    private final String fileHash;

    private SortedSet<Keyword> keyWords;

    private SortedSet<Sentence> relevantSentences;

    private String originalFileReference;

    private DocumentStatus documentStatus;

    private String documentStatusMessage;

    /**
     * Rebuilds a document from all its fields, as a store does, without its contents.
     *
     * @param id the store's id, or null before it is stored
     * @param title the title
     * @param token the token of the submission
     * @param fileHash the hash of the contents, or null when it has none
     * @param keyWords the extracted keywords
     * @param relevantSentences the extracted sentences
     * @param originalFileReference the file store's reference to the original file, or null
     * @param documentStatus the status in the pipeline
     * @param documentStatusMessage the message of that status
     */
    public Document(String id, String title, String token, String fileHash,
            SortedSet<Keyword> keyWords, SortedSet<Sentence> relevantSentences,
            String originalFileReference, DocumentStatus documentStatus, String documentStatusMessage) {
        this.id = id;
        this.title = title;
        this.token = token;
        this.fileHash = fileHash;
        this.keyWords = keyWords;
        this.relevantSentences = relevantSentences;
        this.originalFileReference = originalFileReference;
        this.documentStatus = documentStatus;
        this.documentStatusMessage = documentStatusMessage;
    }

    /**
     * Creates a document with a title and no contents, so no file hash.
     *
     * @param title the title
     * @throws NoSuchAlgorithmException if the JVM has no SHA-256
     */
    public Document(String title) throws NoSuchAlgorithmException {
        this(title, null);
    }

    /**
     * Creates a document from its contents, which are hashed and not kept, with a new token. It has no
     * reference until {@link #setOriginalFileReference(String)} gives it one.
     *
     * @param contents the file's contents
     * @param title the title
     * @throws Exception if the JVM has no SHA-256
     */
    public Document(byte[] contents, String title) throws Exception {
        this(title, contents);
    }

    private Document(String title, byte[] contents) throws NoSuchAlgorithmException {
        this.title = title;
        this.fileHash = hashOf(contents);
        token = getNewToken();
        keyWords = new TreeSet<Keyword>(KeywordSorter.getInstance());
        relevantSentences = new TreeSet<Sentence>(SentenceSorter.getInstance());
        documentStatus = DocumentStatus.CREATED;
        documentStatusMessage = DocumentStatus.CREATED.getStatusMessage();
    }

    /**
     * Copies every field of a document but its status, which it takes as given. The file hash is
     * copied, not computed again.
     */
    private Document(Document source, DocumentStatus documentStatus, String documentStatusMessage) {
        this.id = source.id;
        this.title = source.title;
        this.token = source.token;
        this.fileHash = source.fileHash;
        this.keyWords = source.keyWords == null ? null : new TreeSet<>(source.keyWords);
        this.relevantSentences = source.relevantSentences == null ? null : new TreeSet<>(source.relevantSentences);
        this.originalFileReference = source.originalFileReference;
        this.documentStatus = documentStatus;
        this.documentStatusMessage = documentStatusMessage;
    }

    /**
     * Returns a copy of this document that shares nothing a caller can change with it. Both sets keep
     * their ordering.
     *
     * @return a copy with every field of this document, the id included
     */
    public Document copy() {
        return new Document(this, documentStatus, documentStatusMessage);
    }

    /**
     * Returns a copy of this document at another status, with that status's message. This document
     * is not changed.
     *
     * @param status the status of the copy
     * @return a copy with every other field of this document
     * @throws NullPointerException if {@code status} is null
     */
    public Document copyAtStatus(DocumentStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        return new Document(this, status, status.getStatusMessage());
    }

    private static String hashOf(byte[] contents) throws NoSuchAlgorithmException {
        if (contents != null) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return String.format("%064x", new BigInteger(1, md.digest(contents)));
        } else {
            return null;
        }
    }

    private String getNewToken() {
        return new StringBuilder(tokenDatePrefix(LocalDate.now())).append(UUID.randomUUID().toString()).toString();
    }

    static String tokenDatePrefix(LocalDate date) {
        return DateTimeFormatter.BASIC_ISO_DATE.format(date);
    }

    public String getToken() {
        return token;
    }

    public String getFileHash() {
        return fileHash;
    }

    public SortedSet<Keyword> getKeyWords() {
        return keyWords;
    }

    public SortedSet<Sentence> getRelevantSentences() {
        return relevantSentences;
    }

    public String getOriginalFileReference() {
        return originalFileReference;
    }

    /**
     * Sets the reference to the original file, as the file store answered it. It is opaque: the file
     * store reads the file back by it, and nothing else is to be learned from it.
     *
     * @param originalFileReference the reference
     */
    public void setOriginalFileReference(String originalFileReference) {
        this.originalFileReference = originalFileReference;
    }

    /**
     * Adds an extracted keyword. The set a new document starts with orders by score, so it ignores a
     * keyword with the same score as one already held.
     *
     * @param keyword the keyword
     */
    public void addKeyword(Keyword keyword) {
        this.keyWords.add(keyword);
    }

    /**
     * Adds an extracted sentence. The set a new document starts with orders by score, so it ignores a
     * sentence with the same score as one already held.
     *
     * @param sentence the sentence
     */
    public void addSentence(Sentence sentence) {
        this.relevantSentences.add(sentence);
    }

    public String getTitle() {
        return title;
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result
                + ((fileHash == null) ? 0 : fileHash.hashCode());
        return result;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        Document other = (Document) obj;
        if (fileHash == null) {
            if (other.fileHash != null) {
                return false;
            }
        } else if (!fileHash.equals(other.fileHash)) {
            return false;
        }
        return true;
    }

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public DocumentStatus getDocumentStatus() {
        return documentStatus;
    }

    public String getDocumentStatusMessage() {
        return documentStatusMessage;
    }

    /**
     * Moves the document to the status that follows its current one for the given outcome, and
     * takes that status's message.
     *
     * @param transitionType the outcome of the step the document was in
     */
    public void transitionStatus(TransitionType transitionType) {
        this.documentStatus = this.documentStatus.transition(transitionType);
        this.documentStatusMessage = this.documentStatus.getStatusMessage();
    }

    /**
     * Puts the document back at {@link DocumentStatus#CREATED}, so that it can be queued for
     * processing again.
     */
    public void resetStatus() {
        this.documentStatus = DocumentStatus.CREATED;
        this.documentStatusMessage = DocumentStatus.CREATED.getStatusMessage();
    }

    @Override
    public String toString() {
        return "Document [id=" + id + ", title=" + title + ", token=" + token
                + ", fileHash=" + fileHash + ", keyWords=" + keyWords + documentStatus.getStatusDescription()
                + ", relevantSentences=" + relevantSentences + "]";
    }
}
