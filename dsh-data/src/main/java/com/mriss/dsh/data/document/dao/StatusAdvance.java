package com.mriss.dsh.data.document.dao;

import com.mriss.dsh.data.models.DocumentStatus;

/**
 * What {@link DocumentDao#advanceStatus(String, DocumentStatus, DocumentStatus)} did, and the status
 * stored after it.
 *
 * @param outcome whether the status was written, found changed, or the document was not found
 * @param status the stored status after the call: the target when {@link Outcome#ADVANCED}, the
 *     status found when {@link Outcome#FOUND_CHANGED}, null when {@link Outcome#NOT_FOUND}
 */
public record StatusAdvance(Outcome outcome, DocumentStatus status) {

    /** The three outcomes of an advance. */
    public enum Outcome {
        /** The stored status was the expected one, and the target was written. */
        ADVANCED,
        /** The stored status was not the expected one, and nothing was written. */
        FOUND_CHANGED,
        /** No document has the id, and nothing was written or created. */
        NOT_FOUND
    }

    /**
     * The status was written.
     *
     * @param target the status written
     * @return an {@link Outcome#ADVANCED} result
     */
    public static StatusAdvance advanced(DocumentStatus target) {
        return new StatusAdvance(Outcome.ADVANCED, target);
    }

    /**
     * The stored status was not the expected one.
     *
     * @param found the status found
     * @return a {@link Outcome#FOUND_CHANGED} result
     */
    public static StatusAdvance foundChanged(DocumentStatus found) {
        return new StatusAdvance(Outcome.FOUND_CHANGED, found);
    }

    /**
     * No document has the id.
     *
     * @return a {@link Outcome#NOT_FOUND} result, with no status
     */
    public static StatusAdvance notFound() {
        return new StatusAdvance(Outcome.NOT_FOUND, null);
    }
}
