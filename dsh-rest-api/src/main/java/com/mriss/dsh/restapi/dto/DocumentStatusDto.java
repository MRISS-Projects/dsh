package com.mriss.dsh.restapi.dto;

/**
 * A document's status, as {@code GET /v1/dsh/document/status/{token}} returns it: the name of the
 * status and its message.
 */
public class DocumentStatusDto {

    private String status;
    private String message;

    /** Creates an empty instance, for JSON binding. */
    public DocumentStatusDto() {
        super();
    }

    /**
     * Creates an instance with both fields.
     *
     * @param status the status
     * @param message the message
     */
    public DocumentStatusDto(String status, String message) {
        this();
        this.status = status;
        this.message = message;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

}
