package com.mriss.dsh.restapi.service;

import com.mriss.dsh.data.models.Document;

/**
 * A submission that failed. It may carry the document whose submission failed.
 */
public class DocumentSubmissionException extends Exception {

    /** Serialisation version. */
    private static final long serialVersionUID = 1L;

    private Document document;

    /** Creates an exception with no message, cause or document. */
    public DocumentSubmissionException() {
        super();
    }

    /**
     * Creates an exception, as {@link Exception#Exception(String, Throwable, boolean, boolean)} does.
     *
     * @param message the detail message
     * @param cause the cause
     * @param enableSuppression whether suppression is enabled
     * @param writableStackTrace whether the stack trace is writable
     */
    public DocumentSubmissionException(String message, Throwable cause,
            boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }

    /**
     * Creates an exception with a message and a cause.
     *
     * @param message the detail message
     * @param cause the cause
     */
    public DocumentSubmissionException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates an exception that carries the document whose submission failed.
     *
     * @param message the detail message
     * @param cause the cause
     * @param document the document
     */
    public DocumentSubmissionException(String message, Throwable cause, Document document) {
        this(message, cause);
        this.document = document;
    }

    /**
     * Creates an exception with a message.
     *
     * @param message the detail message
     */
    public DocumentSubmissionException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a cause.
     *
     * @param cause the cause
     */
    public DocumentSubmissionException(Throwable cause) {
        super(cause);
    }

    public Document getDocument() {
        return document;
    }

}
