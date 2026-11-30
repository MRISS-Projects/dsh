package com.mriss.dsh.data.storage.local;

import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.StoredObjectKind;
import com.mriss.dsh.data.storage.exception.FileStorageException;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Keeps objects in a directory of the local file system. The store of a run with no profile
 * (ADR-003, section 8): nothing has to be installed, and the files outlive the run. DSH removes none
 * of them.
 *
 * <p>{@code dsh.storage.local-directory} names the directory. The default is under the operating
 * system's temporary directory: every system has one, and it is outside any checkout. The user's
 * name is in it, because on Linux that directory is shared, and a second user could not write in the
 * first one's. The operating system may clean it, even under a running application: every store
 * creates again what it needs, and a file removed that way reads back as missing.
 *
 * <p>On a POSIX system the directories are created for their owner only, and the store refuses the
 * default directory when another user owns it: see {@link OwnerCheck}.
 *
 * <p>An object is the file {@code <hash>/<object name>} under the directory, and that relative path,
 * always with a slash, is its reference. The contents go to a temporary file beside it, which is then
 * moved onto it atomically, so a reader never sees a part of them. The lock is there for Windows,
 * which refuses to move a file onto one that is open or being replaced. It holds within one process
 * only: two processes on one directory still tear nothing, but on Windows a store can then fail.
 */
@Component
@ConditionalOnProperty(name = "dsh.file-store", havingValue = "local", matchIfMissing = true)
public final class LocalFileStorageService implements FileStorageService {

    static final String USER_DIRECTORY = "${java.io.tmpdir}/dsh-${user.name}";

    static final String DIRECTORY = "${dsh.storage.local-directory:" + USER_DIRECTORY + "/files}";

    private static final boolean POSIX =
            FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    private static final String FILE_HASH_REGEX = "[0-9a-f]{64}";

    private static final Pattern FILE_HASH = Pattern.compile(FILE_HASH_REGEX);

    /** Every reference this store can issue, and no other string: it keeps a read in the directory. */
    private static final Pattern REFERENCE = Pattern.compile(Arrays.stream(StoredObjectKind.values())
            .map(StoredObjectKind::getObjectName)
            .map(Pattern::quote)
            .collect(Collectors.joining("|", FILE_HASH_REGEX + "/(", ")")));

    private final Path directory;

    private final ObjectWriter writer;

    private final OwnerCheck.DirectoryCheck check;

    private final FileAttribute<?>[] directoryAttributes = directoryAttributes(POSIX);

    /** One for the whole store: a file is small, and the store is for local runs. */
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * Creates a store on a directory, which is created when an object is first stored.
     *
     * @param directory the path of the directory, absolute or relative to the working directory
     * @param userDirectory the directory the default one is in, which has to be this user's own
     * @throws IllegalArgumentException if the path is blank, which would be the working directory,
     *     or is not a path
     */
    @Autowired
    public LocalFileStorageService(@Value(DIRECTORY) String directory,
            @Value(USER_DIRECTORY) String userDirectory) {
        this(directory, Files::write, OwnerCheck.of(directory, userDirectory, POSIX, OwnerCheck::ownerOf));
    }

    LocalFileStorageService(String directory, ObjectWriter writer, OwnerCheck.DirectoryCheck check) {
        if (directory.isBlank()) {
            throw new IllegalArgumentException("dsh.storage.local-directory must not be blank");
        }
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.writer = writer;
        this.check = check;
    }

    /** What a directory is created with: for its owner only, where the file system knows owners. */
    static FileAttribute<?>[] directoryAttributes(boolean posix) {
        return posix
                ? new FileAttribute<?>[] {
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))}
                : new FileAttribute<?>[0];
    }

    @Override
    public String store(String fileHash, StoredObjectKind kind, byte[] contents) {
        if (fileHash == null || !FILE_HASH.matcher(fileHash).matches()) {
            throw new IllegalArgumentException("fileHash must be 64 lowercase hexadecimal characters");
        }
        if (kind == null || contents == null) {
            throw new IllegalArgumentException("kind and contents must not be null");
        }
        lock.writeLock().lock();
        try {
            // Every time, because the operating system may have removed them.
            Files.createDirectories(directory, directoryAttributes);
            check.check();
            Path hashDirectory = Files.createDirectories(directory.resolve(fileHash), directoryAttributes);
            writeAtomically(hashDirectory, kind.getObjectName(), contents);
        } catch (IOException e) {
            throw new FileStorageException("The file could not be stored.", e);
        } finally {
            lock.writeLock().unlock();
        }
        return fileHash + "/" + kind.getObjectName();
    }

    @Override
    public Optional<byte[]> read(String reference) {
        if (reference == null) {
            throw new IllegalArgumentException("reference must not be null");
        }
        if (!REFERENCE.matcher(reference).matches()) {
            return Optional.empty();
        }
        lock.readLock().lock();
        try {
            return readObject(directory.resolve(reference));
        } catch (IOException e) {
            throw new FileStorageException("The file could not be read.", e);
        } finally {
            lock.readLock().unlock();
        }
    }

    private Optional<byte[]> readObject(Path object) throws IOException {
        try {
            if (Files.isDirectory(directory)) {
                check.check();
            }
            return Optional.of(Files.readAllBytes(object));
        } catch (NoSuchFileException e) {
            // Windows also reports a path that goes through a file, or on a drive that is not there.
            boolean reachable = Stream.iterate(object.getParent(), Objects::nonNull, Path::getParent)
                    .filter(Files::exists)
                    .findFirst()
                    .filter(Files::isDirectory)
                    .isPresent();
            if (reachable) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private void writeAtomically(Path hashDirectory, String name, byte[] contents) throws IOException {
        Path temporary = Files.createTempFile(hashDirectory, null, null);
        try {
            writer.write(temporary, contents);
            Files.move(temporary, hashDirectory.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException | Error e) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException notDeleted) {
                e.addSuppressed(notDeleted);
            }
            throw e;
        }
    }

    /** Writes an object's contents to a file. A test passes one that fails half way. */
    interface ObjectWriter {
        void write(Path file, byte[] contents) throws IOException;
    }
}
