package com.mriss.dsh.data.storage;

import com.mriss.dsh.data.storage.exception.FileStorageException;
import java.util.Optional;

/**
 * Keeps the files of the document pipeline: the file as it was submitted, and what the indexing
 * stage produces from it.
 *
 * <h2>Contract</h2>
 *
 * <p>Every store owes what follows, beyond its signatures. The reasons are in ADR-003, section 1,
 * "What each step reads and writes", and the contract is held by one test that every store passes
 * (section 3, rule 5): {@code FileStorageServiceContractTest}, published in {@code dsh-data}'s test
 * jar.
 *
 * <ol>
 *   <li><b>An object belongs to one document, by its file hash</b> (ADR-004, section 7), <b>and is of
 *       one kind.</b> Storing one never changes an object of the other kind, or of another
 *       document.</li>
 *   <li><b>A repeat replaces.</b> Storing again for the same hash and kind leaves one object, with
 *       the last contents, under the same reference. The reference depends on the hash and the kind
 *       only.</li>
 *   <li><b>A reference is opaque.</b> It names no location outside the store. A caller keeps it and
 *       gives it back, and never builds or parses one.</li>
 *   <li><b>A read returns a whole object</b>: the contents as they were before a replacement or as
 *       they are after it, never a part of one or a mix of both. After a store that fails, the
 *       previous object reads back as it was.</li>
 *   <li><b>A missing object is not a failure.</b> A read answers empty when no object has the
 *       reference. A store that cannot be reached, or that fails, throws
 *       {@link FileStorageException}, with the provider's failure as its cause.</li>
 *   <li><b>The message of a {@link FileStorageException} names no location</b>, because it reaches
 *       the API's client.</li>
 *   <li><b>A caller's array is its own.</b> Changing it after a store, or changing one a read
 *       returned, changes nothing in the store.</li>
 * </ol>
 */
public interface FileStorageService {

    /**
     * Stores an object, or replaces the one already stored for the document and the kind.
     *
     * @param fileHash the document's file hash, 64 lowercase hexadecimal characters
     * @param kind the kind of the object
     * @param contents the whole contents, which may be empty
     * @return the reference to read the object by
     * @throws IllegalArgumentException if the hash is null or is not a file hash, or if the kind or
     *     the contents are null; nothing is stored
     * @throws FileStorageException if the store cannot be reached, or fails
     */
    String store(String fileHash, StoredObjectKind kind, byte[] contents);

    /**
     * Reads an object.
     *
     * @param reference the reference {@link #store(String, StoredObjectKind, byte[])} answered
     * @return the whole contents, or empty when no object has that reference, as for a string this
     *     store never issued
     * @throws IllegalArgumentException if the reference is null
     * @throws FileStorageException if the store cannot be reached, or fails
     */
    Optional<byte[]> read(String reference);
}
