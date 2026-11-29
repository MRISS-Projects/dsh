package com.mriss.dsh.data.storage.exception;

/**
 * A file store could not be reached, or failed. The provider's failure is the cause, always. The
 * message names no location, because it reaches the API's client.
 */
public class FileStorageException extends RuntimeException {

    /** Serialisation version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a message and a cause.
     *
     * @param message what could not be done, naming no location
     * @param cause the provider's failure
     */
    public FileStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
