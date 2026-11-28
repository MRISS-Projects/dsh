package com.mriss.dsh.restapi.dto;

/**
 * The answer to {@code POST /v1/dsh/document/submit}: the token of the submission, or {@code ERROR}
 * and a message saying why.
 */
public class TokenDto {

    private String token;
    private String message;

    /** Creates an empty instance, for JSON binding. */
    public TokenDto() {
        super();
    }

    /**
     * Creates an instance with both fields.
     *
     * @param token the token
     * @param message the message
     */
    public TokenDto(String token, String message) {
        this();
        this.token = token;
        this.message = message;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

}
