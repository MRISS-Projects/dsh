package com.mriss.dsh.data.models;

import java.io.InputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.annotation.Id;

public final class Document {
    
    final static Logger logger = LoggerFactory.getLogger(Document.class);
    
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
    
    public Document(String id, String title, String token,
            SortedSet<Keyword> keyWords, SortedSet<Sentence> relevantSentences,
            byte[] originalFileContents, DocumentStatus documentStatus, String documentStatusMessage) throws NoSuchAlgorithmException {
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

    public Document(String title) throws NoSuchAlgorithmException {
        this(title, null);
    }

    public Document(byte[] originalFileContents, String title) throws Exception {
        this(title, originalFileContents);
    }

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
    
    private static String hashOf(byte[] contents) throws NoSuchAlgorithmException {
        if (contents != null) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return String.format("%064x", new BigInteger(1, md.digest(contents)));
        } else return null;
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
    
    public void addKeyword(Keyword keyword) {
        this.keyWords.add(keyword);
    }
    
    public void addSentence(Sentence keyword) {
        this.relevantSentences.add(keyword);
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
        if (this == obj)
            return true;
        if (obj == null)
            return false;
        if (getClass() != obj.getClass())
            return false;
        Document other = (Document) obj;
        if (fileHash == null) {
            if (other.fileHash != null)
                return false;
        } else if (!fileHash.equals(other.fileHash))
            return false;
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
