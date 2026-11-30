package com.mriss.dsh.data.storage.local;

import static com.mriss.dsh.data.storage.StoredObjectKind.ORIGINAL_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.contract.FileStorageServiceContractTest;
import com.mriss.dsh.data.storage.exception.FileStorageException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.util.FileSystemUtils;

/**
 * Holds {@link LocalFileStorageService} to {@link FileStorageService}'s contract, and tests what is
 * its own: its directory, its atomic replacement, and what it does when the file system fails.
 *
 * <p>Every test writes under {@code target/}, in a directory of its own, and none on the default
 * directory.
 */
public class LocalFileStorageServiceTest extends FileStorageServiceContractTest {

    private static final UserPrincipal THIS_USER = () -> "this user";

    private static final UserPrincipal ANOTHER_USER = () -> "another user";

    /** The test's own, so that a test can list everything in it. The store's directory is inside. */
    private final Path parent = Path.of("target", "local-file-storage-test", UUID.randomUUID().toString());

    private final Path directory = parent.resolve("files");

    @Override
    protected FileStorageService newStore() {
        return storeWith(Files::write);
    }

    @Test
    public void constructor_shouldCreateNothing() {
        newStore();

        assertThat(parent).doesNotExist();
    }

    /** A blank path would be the working directory. */
    @Test
    public void constructor_whenDirectoryIsBlank_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> storeOn("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storeOn("  ")).isInstanceOf(IllegalArgumentException.class);
    }

    /** Resolves the default and builds no store on it: no test touches the default directory. */
    @Test
    public void directory_whenKeyIsAbsent_shouldBeUnderTheTempDirectory() {
        String resolved = environment().resolveRequiredPlaceholders(LocalFileStorageService.DIRECTORY);

        assertThat(Path.of(resolved)).isEqualTo(Path.of(System.getProperty("java.io.tmpdir"),
                "dsh-" + System.getProperty("user.name"), "files"));
    }

    @Test
    public void directory_whenKeyIsSet_shouldBeTheKey() {
        StandardEnvironment environment = environment();
        environment.getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("dsh.storage.local-directory", "target/elsewhere")));

        String resolved = environment.resolveRequiredPlaceholders(LocalFileStorageService.DIRECTORY);

        assertThat(resolved).isEqualTo("target/elsewhere");
    }

    @Test
    public void read_whenAnotherInstanceStoredIt_shouldReadItBack() {
        String reference = newStore().store(newFileHash(), ORIGINAL_FILE, new byte[] {1, 2, 3});

        assertThat(newStore().read(reference)).hasValue(new byte[] {1, 2, 3});
    }

    /** The operating system may clean the default directory, even under a running application. */
    @Test
    public void store_whenDirectoryWasRemoved_shouldCreateItAgain() throws Exception {
        FileStorageService store = newStore();
        String hash = newFileHash();
        String reference = store.store(hash, ORIGINAL_FILE, new byte[] {1});

        FileSystemUtils.deleteRecursively(directory);

        assertThat(store.read(reference)).isEmpty();
        assertThat(store.store(hash, ORIGINAL_FILE, new byte[] {2})).isEqualTo(reference);
        assertThat(store.read(reference)).hasValue(new byte[] {2});
    }

    @Test
    public void read_whenReferenceNamesFileOutside_shouldBeEmpty() throws Exception {
        FileStorageService store = newStore();
        store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1});
        Path outside = Files.write(parent.resolve("outside"), new byte[] {7});

        assertThat(store.read("../outside")).isEmpty();
        assertThat(store.read(outside.toAbsolutePath().toString())).isEmpty();
        assertThat(store.read("..\\outside")).isEmpty();
    }

    @Test
    public void store_shouldWriteOnlyUnderTheDirectory() throws Exception {
        String hash = newFileHash();

        newStore().store(hash, ORIGINAL_FILE, new byte[] {1});

        assertThat(filesUnderParent()).containsExactly(directory.resolve(hash).resolve("original"));
    }

    @Test
    public void store_whenWriteFailsHalfWay_shouldKeepThePreviousObject() throws Exception {
        String hash = newFileHash();
        String reference = newStore().store(hash, ORIGINAL_FILE, new byte[] {1, 2, 3, 4});
        IOException failure = new IOException("disk full at C:/secret");
        FileStorageService failing = storeWith((file, contents) -> {
            Files.write(file, Arrays.copyOf(contents, contents.length / 2));
            throw failure;
        });

        Throwable thrown = catchThrowable(() -> failing.store(hash, ORIGINAL_FILE, new byte[] {5, 6, 7, 8}));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasCause(failure)
                .hasMessage("The file could not be stored.");
        assertThat(thrown.getMessage()).doesNotContain("secret", directory.toString(),
                directory.toAbsolutePath().toString());
        assertThat(failing.read(reference)).hasValue(new byte[] {1, 2, 3, 4});
        assertThat(filesUnderParent()).containsExactly(directory.resolve(hash).resolve("original"));
    }

    /** The writer puts a directory that is not empty where the temporary file was. */
    @Test
    public void store_whenTemporaryFileCannotBeDeleted_shouldStillThrowTheFirstFailure() {
        IOException failure = new IOException("disk full");
        FileStorageService failing = storeWith((file, contents) -> {
            Files.delete(file);
            Files.createDirectories(file.resolve("child"));
            throw failure;
        });

        Throwable thrown = catchThrowable(() -> failing.store(newFileHash(), ORIGINAL_FILE, new byte[] {1}));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasCause(failure);
        assertThat(failure.getSuppressed()).hasSize(1);
    }

    @Test
    public void store_whenDirectoryIsFile_shouldThrowFileStorageException() throws Exception {
        Files.createDirectories(parent);
        Files.write(directory, new byte[] {1});
        FileStorageService store = newStore();

        Throwable thrown = catchThrowable(() -> store.store(newFileHash(), ORIGINAL_FILE, new byte[] {2}));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be stored.")
                .hasCauseInstanceOf(IOException.class);
        assertThat(filesUnderParent()).containsExactly(directory);
    }

    /** Not a missing object: no object can be read from this store at all. */
    @Test
    public void read_whenDirectoryIsFile_shouldThrowFileStorageException() throws Exception {
        Files.createDirectories(parent);
        Files.write(directory, new byte[] {1});
        FileStorageService store = newStore();

        Throwable thrown = catchThrowable(() -> store.read(newFileHash() + "/original"));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be read.")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    public void read_whenObjectIsDirectory_shouldThrowFileStorageException() throws Exception {
        String hash = newFileHash();
        Files.createDirectories(directory.resolve(hash).resolve("original"));
        FileStorageService store = newStore();

        Throwable thrown = catchThrowable(() -> store.read(hash + "/original"));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be read.")
                .hasCauseInstanceOf(IOException.class);
    }

    /** Windows reports a path that goes through a file as one that does not exist. */
    @Test
    public void read_whenParentOfDirectoryIsFile_shouldThrowFileStorageException() throws Exception {
        Files.createDirectories(parent.getParent());
        Files.write(parent, new byte[] {1});
        FileStorageService store = newStore();

        Throwable thrown = catchThrowable(() -> store.read(newFileHash() + "/original"));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be read.")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    public void read_whenHashDirectoryIsFile_shouldThrowFileStorageException() throws Exception {
        String hash = newFileHash();
        Files.createDirectories(directory);
        Files.write(directory.resolve(hash), new byte[] {1});
        FileStorageService store = newStore();

        Throwable thrown = catchThrowable(() -> store.read(hash + "/original"));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be read.")
                .hasCauseInstanceOf(IOException.class);
    }

    /** Not an IOException, so it is thrown as it is. The temporary file still goes. */
    @Test
    public void store_whenWriteFailsUnchecked_shouldLeaveNoTemporaryFile() throws Exception {
        String hash = newFileHash();
        String reference = newStore().store(hash, ORIGINAL_FILE, new byte[] {1, 2, 3, 4});
        RuntimeException unchecked = new IllegalStateException("unchecked");
        Error error = new OutOfMemoryError("thrown by the test");
        FileStorageService failingUnchecked = storeWith((file, contents) -> {
            Files.write(file, new byte[] {5});
            throw unchecked;
        });
        FileStorageService failingWithError = storeWith((file, contents) -> {
            Files.write(file, new byte[] {5});
            throw error;
        });

        assertThat(catchThrowable(() -> failingUnchecked.store(hash, ORIGINAL_FILE, new byte[] {5, 6})))
                .isSameAs(unchecked);
        assertThat(catchThrowable(() -> failingWithError.store(hash, ORIGINAL_FILE, new byte[] {5, 6})))
                .isSameAs(error);

        assertThat(newStore().read(reference)).hasValue(new byte[] {1, 2, 3, 4});
        assertThat(filesUnderParent()).containsExactly(directory.resolve(hash).resolve("original"));
    }

    /** On a shared system another user can make the default directory first, to replace what is in it. */
    @Test
    public void store_whenUserDirectoryIsAnothers_shouldStoreNothing() throws Exception {
        FileStorageService store = storeCheckedBy(path -> path.equals(absolute(parent)) ? ANOTHER_USER : THIS_USER);

        Throwable thrown = catchThrowable(() -> store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1}));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be stored.")
                .hasCauseInstanceOf(AccessDeniedException.class);
        assertThat(thrown.getCause()).hasMessageContaining("dsh.storage.local-directory");
        assertThat(filesUnderParent()).isEmpty();
    }

    /** The operating system may clean the directory, and the other user make it again, at any time. */
    @Test
    public void read_whenUserDirectoryBecomesAnothers_shouldThrowFileStorageException() {
        AtomicReference<UserPrincipal> owner = new AtomicReference<>(THIS_USER);
        FileStorageService store = storeCheckedBy(path -> path.equals(absolute(parent)) ? owner.get() : THIS_USER);
        String reference = store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1});
        owner.set(ANOTHER_USER);

        Throwable thrown = catchThrowable(() -> store.read(reference));

        assertThat(thrown).isInstanceOf(FileStorageException.class).hasMessage("The file could not be read.")
                .hasCauseInstanceOf(AccessDeniedException.class);
    }

    /** A second instance has stored nothing before it reads. It leaves nothing behind it. */
    @Test
    public void read_whenUserDirectoryIsOwn_shouldReadBackAndLeaveNoOtherFile() throws Exception {
        String hash = newFileHash();
        String reference = newStore().store(hash, ORIGINAL_FILE, new byte[] {1});

        assertThat(storeCheckedBy(path -> THIS_USER).read(reference)).hasValue(new byte[] {1});
        assertThat(filesUnderParent()).containsExactly(directory.resolve(hash).resolve("original"));
    }

    @Test
    public void read_whenCheckedDirectoryIsMissing_shouldBeEmptyAndCreateNothing() {
        assertThat(storeCheckedBy(path -> ANOTHER_USER).read(newFileHash() + "/original")).isEmpty();
        assertThat(parent).doesNotExist();
    }

    /** A directory the key names may be another's, such as a volume. On Windows the default is the user's own. */
    @Test
    public void ownerCheck_whenNotPosixOrNotUnderTheUserDirectory_shouldCheckNothing() throws Exception {
        Files.createDirectories(directory);
        OwnerCheck.OwnerReader another = path -> path.equals(absolute(parent)) ? ANOTHER_USER : THIS_USER;

        OwnerCheck.of(directory.toString(), parent.toString(), false, another).check();
        OwnerCheck.of(directory.toString(), parent.resolve("elsewhere").toString(), true, another).check();

        assertThat(filesUnderParent()).isEmpty();
    }

    @Test
    public void ownerOf_shouldBeTheOwnerOfThePath() throws Exception {
        Files.createDirectories(directory);

        assertThat(OwnerCheck.ownerOf(directory)).isEqualTo(Files.getOwner(directory));
    }

    /** The whole path, so that nobody else can list the hashes or put anything beside a file. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    public void store_whenPosix_shouldCreateDirectoriesForTheOwnerOnly() throws Exception {
        Files.createDirectories(parent.getParent());
        String hash = newFileHash();

        newStore().store(hash, ORIGINAL_FILE, new byte[] {1});

        for (Path created : List.of(parent, directory, directory.resolve(hash))) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(created)))
                    .as("%s", created).isEqualTo("rwx------");
        }
    }

    @Test
    public void directoryAttributes_shouldBeForTheOwnerOnlyWherePosix() {
        FileAttribute<?>[] posix = LocalFileStorageService.directoryAttributes(true);

        assertThat(posix).hasSize(1);
        assertThat(posix[0].value()).isEqualTo(PosixFilePermissions.fromString("rwx------"));
        assertThat(LocalFileStorageService.directoryAttributes(false)).isEmpty();
    }

    /** The directory whose owner is checked is the one above the default directory. */
    @Test
    public void userDirectory_shouldHoldTheDefaultDirectory() {
        String byDefault = environment().resolveRequiredPlaceholders(LocalFileStorageService.DIRECTORY);
        String userDirectory = environment().resolveRequiredPlaceholders(LocalFileStorageService.USER_DIRECTORY);

        assertThat(Path.of(byDefault).getParent()).isEqualTo(Path.of(userDirectory));
    }

    /** Two submissions of one file may overlap. On Windows, two moves onto one file make one fail. */
    @Test
    public void store_whenManyCallersStoreOneObjectAtOnce_shouldLeaveOneOfThem() throws Exception {
        FileStorageService store = newStore();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 50; round++) {
                String hash = newFileHash();
                CountDownLatch ready = new CountDownLatch(threads);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<String>> results = new ArrayList<>();
                for (int t = 0; t < threads; t++) {
                    byte[] contents = filled(1000 + t, t);
                    results.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        return store.store(hash, ORIGINAL_FILE, contents);
                    }));
                }
                assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                String reference = null;
                for (Future<String> result : results) {
                    reference = result.get(30, TimeUnit.SECONDS);
                }
                byte[] left = store.read(reference).orElseThrow();
                assertThat(left).as("round %d", round).isEqualTo(filled(left.length, left.length - 1000));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(filesUnderParent()).hasSize(50);
    }

    private FileStorageService storeOn(String path) {
        return new LocalFileStorageService(path, parent.resolve("no-user-directory").toString());
    }

    private FileStorageService storeWith(LocalFileStorageService.ObjectWriter writer) {
        return new LocalFileStorageService(directory.toString(), writer, () -> {});
    }

    /** A store whose user directory is {@link #parent}, checked on every operating system. */
    private FileStorageService storeCheckedBy(OwnerCheck.OwnerReader owners) {
        return new LocalFileStorageService(directory.toString(), Files::write,
                OwnerCheck.of(directory.toString(), parent.toString(), true, owners));
    }

    private static Path absolute(Path path) {
        return path.toAbsolutePath().normalize();
    }

    /** The environment an application has, without the variables of the one that runs this test. */
    private static StandardEnvironment environment() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        return environment;
    }

    private List<Path> filesUnderParent() throws IOException {
        try (Stream<Path> paths = Files.walk(parent)) {
            return paths.filter(Files::isRegularFile).toList();
        }
    }
}
