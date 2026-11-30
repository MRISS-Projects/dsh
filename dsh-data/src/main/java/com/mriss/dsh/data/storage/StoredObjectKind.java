package com.mriss.dsh.data.storage;

/**
 * The kinds of object a {@link FileStorageService} holds. A document has one object of each kind at
 * most.
 */
public enum StoredObjectKind {

    /** The file as it was submitted. */
    ORIGINAL_FILE("original"),

    /** What the indexing stage produced from the file. */
    INDEXING_OUTPUT("indexing-output");

    private final String objectName;

    StoredObjectKind(String objectName) {
        this.objectName = objectName;
    }

    /**
     * Returns the name that tells this kind's object from the document's other objects, for a store
     * to use in whatever it keeps objects under. A stored object keeps its name, so a name never
     * changes.
     *
     * @return the name, of lowercase letters and hyphens
     */
    public String getObjectName() {
        return objectName;
    }
}
