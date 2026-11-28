package com.mriss.dsh.data.models;

import java.io.InputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.annotation.Id;

/**
 * A submitted document: its contents, the token that identifies the submission, its status in the
 * pipeline, and the keywords and sentences extracted from it. Two documents are equal when their
 * contents hash the same.
 */
public final class Document {

    static final Logger logger = LoggerFactory.getLogger(Document.class);

    @Id
    private String id;

    private String title;

    private String token;

    /** Computed from {@link #originalFileContents}, never given: it identifies the document. */
    private final String fileHash;

    private SortedSet<Keyword> keyWords;

    private SortedSet<Sentence> relevantSentences;

    private final byte[] originalFileContents;

    private DocumentStatus documentStatus;

    private String documentStatusMessage;

    /**
     * Rebuilds a document from all its fields, as a store does. The file hash is computed from the
     * contents, which are copied.
     *
     * @param id the store's id, or null before it is stored
     * @param title the title
     * @param token the token of the submission
     * @param keyWords the extracted keywords
     * @param relevantSentences the extracted sentences
     * @param originalFileContents the file's contents, or null
     * @param documentStatus the status in the pipeline
     * @param documentStatusMessage the message of that status
     * @throws NoSuchAlgorithmException if the JVM has no SHA-256
     */
    public Document(String id, String title, String token,
            SortedSet<Keyword> keyWords, SortedSet<Sentence> relevantSentences,
            byte[] originalFileContents, DocumentStatus documentStatus, String documentStatusMessage)
            throws NoSuchAlgorithmException {
        this.id = id;
        this.title = title;
        this.token = token;
        this.fileHash = hashOf(originalFileContents);
        this.keyWords = keyWords;
        this.relevantSentences = relevantSentences;
        this.originalFileContents = copyOf(originalFileContents);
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
     * Creates a document from its contents, which are copied, with a new token.
     *
     * @param originalFileContents the file's contents
     * @param title the title
     * @throws Exception if the JVM has no SHA-256
     */
    public Document(byte[] originalFileContents, String title) throws Exception {
        this(title, originalFileContents);
    }

    /**
     * Creates a document from a stream of its contents, read to the end, with a new token.
     *
     * @param fileContentsStream the file's contents; not closed
     * @param title the title
     * @throws Exception if the stream cannot be read, or the JVM has no SHA-256
     */
    public Document(InputStream fileContentsStream, String title) throws Exception {
        this(title, IOUtils.toByteArray(fileContentsStream));
    }

    private Document(String title, byte[] originalFileContents) throws NoSuchAlgorithmException {
        this.title = title;
        this.originalFileContents = copyOf(originalFileContents);
        this.fileHash = hashOf(originalFileContents);
        token = getNewToken();
        keyWords = new TreeSet<Keyword>(KeywordSorter.getInstance());
        relevantSentences = new TreeSet<Sentence>(SentenceSorter.getInstance());
        documentStatus = DocumentStatus.CREATED;
        documentStatusMessage = DocumentStatus.CREATED.getStatusMessage();
    }

    /**
     * Copies every field of a document but its status, which it takes as given. The file hash is
     * copied, not computed again. The contents are shared: the array is cloned when it comes in and
     * when it is read, so no caller holds it.
     */
    private Document(Document source, DocumentStatus documentStatus, String documentStatusMessage) {
        this.id = source.id;
        this.title = source.title;
        this.token = source.token;
        this.fileHash = source.fileHash;
        this.keyWords = source.keyWords == null ? null : new TreeSet<>(source.keyWords);
        this.relevantSentences = source.relevantSentences == null ? null : new TreeSet<>(source.relevantSentences);
        this.originalFileContents = source.originalFileContents;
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

    private static byte[] copyOf(byte[] contents) {
        return contents == null ? null : contents.clone();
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

    public byte[] getOriginalFileContents() {
        return copyOf(originalFileContents);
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
