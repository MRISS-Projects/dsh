package com.mriss.dsh.data.storage.contract;

import static com.mriss.dsh.data.storage.StoredObjectKind.INDEXING_OUTPUT;
import static com.mriss.dsh.data.storage.StoredObjectKind.ORIGINAL_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.StoredObjectKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The contract of {@link FileStorageService}, stated once and held by every store: what an object
 * belongs to, replacement, references, whole reads, missing objects, and the caller's arrays.
 *
 * <p>A store passes it by a subclass that returns a store from {@link #newStore()}. The store may
 * already hold objects: every test takes a file hash of its own, so it never sees another's. This
 * class is abstract, so the test runner runs its tests in each subclass and never on its own. It is
 * published in {@code dsh-data}'s test jar, so a store in another module extends it too (ADR-003,
 * section 3, rule 5).
 */
public abstract class FileStorageServiceContractTest {

    private FileStorageService store;

    /**
     * Returns the store under test. Called before every test.
     *
     * @return a store, empty or not
     */
    protected abstract FileStorageService newStore();

    /**
     * Returns a file hash that no object was stored under: 64 lowercase hexadecimal characters, as
     * a document's file hash is.
     *
     * @return a new file hash
     */
    protected static String newFileHash() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    /** Each test asks for its store. */
    @BeforeEach
    public void setUp() {
        store = newStore();
    }

    @Test
    public void store_whenObjectIsNew_shouldReadBackTheSameBytes() {
        byte[] everyByte = new byte[256];
        for (int i = 0; i < everyByte.length; i++) {
            everyByte[i] = (byte) i;
        }

        for (StoredObjectKind kind : StoredObjectKind.values()) {
            String reference = store.store(newFileHash(), kind, everyByte);

            assertThat(reference).as("%s", kind).isNotBlank();
            assertThat(store.read(reference)).as("%s", kind).hasValue(everyByte);
        }
    }

    @Test
    public void store_whenContentsAreEmpty_shouldReadBackZeroBytes() {
        String reference = store.store(newFileHash(), ORIGINAL_FILE, new byte[0]);

        assertThat(store.read(reference)).hasValue(new byte[0]);
    }

    @Test
    public void store_whenSameHashAndKind_shouldReplaceUnderTheSameReference() {
        String hash = newFileHash();
        String first = store.store(hash, ORIGINAL_FILE, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10});

        String second = store.store(hash, ORIGINAL_FILE, new byte[] {11, 12, 13});

        assertThat(second).isEqualTo(first);
        assertThat(store.read(first)).hasValue(new byte[] {11, 12, 13});
    }

    @Test
    public void store_whenOtherKind_shouldLeaveTheFirstKindAsItWas() {
        String hash = newFileHash();
        String original = store.store(hash, ORIGINAL_FILE, new byte[] {1});

        String output = store.store(hash, INDEXING_OUTPUT, new byte[] {2});

        assertThat(output).isNotEqualTo(original);
        assertThat(store.read(original)).hasValue(new byte[] {1});
        assertThat(store.read(output)).hasValue(new byte[] {2});

        store.store(hash, INDEXING_OUTPUT, new byte[] {3});

        assertThat(store.read(original)).hasValue(new byte[] {1});
        assertThat(store.read(output)).hasValue(new byte[] {3});
    }

    @Test
    public void store_whenOtherDocument_shouldLeaveTheFirstDocumentAsItWas() {
        String otherHash = newFileHash();
        String first = store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1});

        String other = store.store(otherHash, ORIGINAL_FILE, new byte[] {2});

        assertThat(other).isNotEqualTo(first);
        assertThat(store.read(first)).hasValue(new byte[] {1});
        assertThat(store.read(other)).hasValue(new byte[] {2});

        store.store(otherHash, ORIGINAL_FILE, new byte[] {3});

        assertThat(store.read(first)).hasValue(new byte[] {1});
        assertThat(store.read(other)).hasValue(new byte[] {3});
    }

    @Test
    public void store_whenArrayIsChangedAfterwards_shouldKeepWhatWasStored() {
        byte[] contents = {1, 2, 3};
        String reference = store.store(newFileHash(), ORIGINAL_FILE, contents);

        contents[0] = 9;

        assertThat(store.read(reference)).hasValue(new byte[] {1, 2, 3});
    }

    @Test
    public void read_whenReturnedArrayIsChanged_shouldKeepWhatWasStored() {
        String reference = store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1, 2, 3});

        store.read(reference).orElseThrow()[0] = 9;

        assertThat(store.read(reference)).hasValue(new byte[] {1, 2, 3});
    }

    /**
     * Builds a reference the store never issued, by putting a new hash in one it did. The contract
     * makes a reference opaque to a caller; only this test needs one of an object that was never
     * stored. All it knows of the layout is that the reference holds the hash, which ADR-004,
     * section 7, fixes.
     */
    @Test
    public void read_whenNothingWasStored_shouldBeEmpty() {
        String hash = newFileHash();
        String reference = store.store(hash, ORIGINAL_FILE, new byte[] {1});

        assertThat(store.read(reference.replace(hash, newFileHash()))).isEmpty();
    }

    /**
     * Builds a reference as {@link #read_whenNothingWasStored_shouldBeEmpty()} does, and for the
     * same reason: only this test needs the reference of an object that was never stored.
     */
    @Test
    public void read_whenOnlyTheOtherKindWasStored_shouldBeEmpty() {
        String hash = newFileHash();
        String original = store.store(hash, ORIGINAL_FILE, new byte[] {1});
        String otherHash = newFileHash();

        store.store(otherHash, INDEXING_OUTPUT, new byte[] {2});

        assertThat(store.read(original.replace(hash, otherHash))).isEmpty();
    }

    @Test
    public void read_whenReferenceIsNotFromTheStore_shouldBeEmpty() {
        String reference = store.store(newFileHash(), ORIGINAL_FILE, new byte[] {1});
        List<String> notFromTheStore = List.of("", "nothing", "../" + reference, "/" + reference,
                reference + "/..", reference + "x");

        for (String other : notFromTheStore) {
            assertThat(store.read(other)).as("'%s'", other).isEmpty();
        }
    }

    @Test
    public void store_whenArgumentIsInvalid_shouldThrowIllegalArgumentException() {
        String hash = newFileHash();
        List<String> invalidHashes = new ArrayList<>();
        invalidHashes.add(null);
        invalidHashes.add(hash.substring(1));
        invalidHashes.add("A" + hash.substring(1));
        invalidHashes.add("../" + hash.substring(3));
        byte[] contents = {1};

        for (String invalid : invalidHashes) {
            assertThatThrownBy(() -> store.store(invalid, ORIGINAL_FILE, contents)).as("'%s'", invalid)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> store.store(hash, null, contents)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.store(hash, ORIGINAL_FILE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void read_whenReferenceIsNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> store.read(null)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * One writer replaces an object while four readers read it. The two contents differ in length
     * and in every byte, so a part of one, or a mix of both, equals neither. The replacements are
     * few, because a store may limit how often one object is replaced.
     */
    @Test
    public void read_whenObjectIsBeingReplaced_shouldReturnOneWholeObject() throws Exception {
        byte[] shorter = filled(700_000, 1);
        byte[] longer = filled(1_000_000, 2);
        String hash = newFileHash();
        final String reference = store.store(hash, ORIGINAL_FILE, shorter);
        int readers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(readers + 1);
        AtomicBoolean writing = new AtomicBoolean(true);
        CountDownLatch reading = new CountDownLatch(readers);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (int t = 0; t < readers; t++) {
                results.add(pool.submit(() -> {
                    reading.countDown();
                    while (writing.get()) {
                        byte[] read = store.read(reference).orElseThrow();
                        assertThat(Arrays.equals(read, shorter) || Arrays.equals(read, longer))
                                .as("a read of %d bytes is one whole object", read.length).isTrue();
                    }
                    return null;
                }));
            }
            assertThat(reading.await(30, TimeUnit.SECONDS)).isTrue();
            Future<?> writer = pool.submit(() -> {
                for (int i = 0; i < 25; i++) {
                    store.store(hash, ORIGINAL_FILE, longer);
                    store.store(hash, ORIGINAL_FILE, shorter);
                }
                return null;
            });
            writer.get(30, TimeUnit.SECONDS);
            writing.set(false);

            for (Future<?> result : results) {
                result.get(30, TimeUnit.SECONDS);
            }
        } finally {
            writing.set(false);
            pool.shutdownNow();
        }
    }

    /**
     * Returns contents filled with one value.
     *
     * @param length how many bytes
     * @param value the value of each of them
     * @return the contents
     */
    protected static byte[] filled(int length, int value) {
        byte[] contents = new byte[length];
        Arrays.fill(contents, (byte) value);
        return contents;
    }
}
