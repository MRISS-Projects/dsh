package com.mriss.dsh.data.storage.local;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;

/**
 * Refuses a user directory that another user owns. The default directory's name can be foretold and
 * is in a temporary directory that every user of a POSIX system shares, so another user can make it
 * first, and would then be able to replace what is stored in it.
 *
 * <p>This process's user is the owner of a file it has just made, whatever name the user has, or has
 * none, as in some containers. The file is made once, in the store's directory, and deleted.
 */
final class OwnerCheck {

    private final Path directory;

    private final Path userDirectory;

    private final OwnerReader owners;

    private volatile UserPrincipal thisUser;

    private OwnerCheck(Path directory, Path userDirectory, OwnerReader owners) {
        this.directory = directory;
        this.userDirectory = userDirectory;
        this.owners = owners;
    }

    /**
     * Returns the check of a store's directory. It checks nothing for a directory elsewhere, which
     * somebody chose and may have had made by another user, or where there are no POSIX owners:
     * Windows' temporary directory is its user's own.
     *
     * @param directory the store's directory
     * @param userDirectory the directory whose owner is checked when the store's is under it
     * @param posix whether the file system has POSIX owners
     * @param owners reads an owner
     * @return the check, to be made while the store's directory exists
     */
    static DirectoryCheck of(String directory, String userDirectory, boolean posix, OwnerReader owners) {
        Path store = absolute(directory);
        Path user = absolute(userDirectory);
        if (posix && store.startsWith(user)) {
            return new OwnerCheck(store, user, owners)::check;
        }
        return () -> {};
    }

    /** Reads an owner of a path, and of a link rather than of what it leads to. */
    static UserPrincipal ownerOf(Path path) throws IOException {
        return Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
    }

    private void check() throws IOException {
        if (thisUser == null) {
            thisUser = ownerOfNewFile();
        }
        if (!owners.ownerOf(userDirectory).equals(thisUser)) {
            throw new AccessDeniedException(userDirectory.toString(), null,
                    "another user owns it; set dsh.storage.local-directory to a directory of your own");
        }
    }

    private UserPrincipal ownerOfNewFile() throws IOException {
        Path file = Files.createTempFile(directory, null, null);
        try {
            return owners.ownerOf(file);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static Path absolute(String path) {
        return Path.of(path).toAbsolutePath().normalize();
    }

    /** A check of the store's directory, made before anything in it is trusted. */
    interface DirectoryCheck {
        void check() throws IOException;
    }

    /** Reads the owner of a path. A test replaces it, because it cannot give a file away. */
    interface OwnerReader {
        UserPrincipal ownerOf(Path path) throws IOException;
    }
}
