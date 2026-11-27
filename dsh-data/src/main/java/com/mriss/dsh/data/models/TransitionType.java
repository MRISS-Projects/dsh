package com.mriss.dsh.data.models;

/**
 * The outcome that moves a document from one {@link DocumentStatus} to the next.
 */
public enum TransitionType {

    SUCCESS,
    ERROR,
    NEUTRAL

}
