package com.mriss.dsh.data.document.dao.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.models.DocumentStatus;
import com.mriss.dsh.data.models.Keyword;
import com.mriss.dsh.data.models.Sentence;
import com.mriss.dsh.data.models.TransitionType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The contract of {@link DocumentDao}, stated once and held by every store: ids, the uniqueness of
 * hashes and tokens, lookups, copies, concurrent stores, and the conditional status advance.
 *
 * <p>A store passes it by a subclass that returns a new, empty store from {@link #newStore()}. This
 * class is abstract, so the test runner runs its tests in each subclass and never on its own. It is
 * published in {@code dsh-data}'s test jar, so a store in another module extends it too (ADR-003,
 * section 3, rule 5).
 */
public abstract class DocumentDaoContractTest {

    private DocumentDao dao;

    /**
     * Returns the store under test, new and empty. Called before every test.
     *
     * @return a store holding no document
     */
    protected abstract DocumentDao newStore();

    /** Each test starts with an empty store. */
    @BeforeEach
    public void setUp() {
        dao = newStore();
    }

    /**
     * Asserts that a document a store returned has every field of the expected one. A store returns a
     * copy, so a test compares fields, never identity.
     *
     * @param actual the document the store returned
     * @param expected the document it should equal, field by field
     */
    protected static void assertSameFields(Document actual, Document expected) {
        assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    public void storeDocument_whenNoId_shouldReturnTheIdAndSetItOnTheSameInstance() throws Exception {
        Document document = document("a");

        String id = dao.storeDocument(document);

        assertThat(id).isNotBlank();
        assertThat(document.getId()).isEqualTo(id);
    }

    @Test
    public void storeDocument_whenIdAlreadySet_shouldStoreUnderThatId() throws Exception {
        Document document = document("a");
        document.setId("given-id");

        String id = dao.storeDocument(document);

        assertThat(id).isEqualTo("given-id");
        assertSameFields(dao.findDocumentById("given-id"), document);
    }

    @Test
    public void storeDocument_whenStoredAgain_shouldReplaceTheRecordNotAddOne() throws Exception {
        Document document = document("a");
        String first = dao.storeDocument(document);

        String second = dao.storeDocument(document);

        assertThat(second).isEqualTo(first);
        assertSameFields(dao.findDocumentByHash(document.getFileHash()), document);
        assertSameFields(dao.findDocumentByToken(document.getToken()), document);
    }

    @Test
    public void storeDocument_whenNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> dao.storeDocument(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void storeDocument_whenNoFileHash_shouldThrowIllegalArgumentException() throws Exception {
        Document document = new Document("no contents");

        assertThatThrownBy(() -> dao.storeDocument(document)).isInstanceOf(IllegalArgumentException.class);
        assertThat(document.getId()).isNull();
    }

    @Test
    public void storeDocument_whenNoToken_shouldThrowIllegalArgumentException() throws Exception {
        Document document = documentWithToken(null, "a");

        assertThatThrownBy(() -> dao.storeDocument(document)).isInstanceOf(IllegalArgumentException.class);
        assertThat(document.getId()).isNull();
    }

    @Test
    public void storeDocument_whenAnotherDocumentHasTheSameFileHash_shouldRejectIt() throws Exception {
        Document first = document("same");
        dao.storeDocument(first);
        Document second = document("same");

        assertThatThrownBy(() -> dao.storeDocument(second)).isInstanceOf(IllegalStateException.class);

        assertThat(second.getId()).isNull();
        assertSameFields(dao.findDocumentByHash(first.getFileHash()), first);
        assertThat(dao.findDocumentByToken(second.getToken())).isNull();
    }

    @Test
    public void storeDocument_whenAnotherDocumentHasTheSameToken_shouldRejectIt() throws Exception {
        Document first = documentWithToken("shared-token", "first");
        dao.storeDocument(first);
        Document second = documentWithToken("shared-token", "second");

        assertThatThrownBy(() -> dao.storeDocument(second)).isInstanceOf(IllegalStateException.class);

        assertThat(second.getId()).isNull();
        assertSameFields(dao.findDocumentByToken("shared-token"), first);
        assertThat(dao.findDocumentByHash(second.getFileHash())).isNull();
    }

    @Test
    public void storeDocument_whenAnotherDocumentTakesStoredIdWithOtherKeys_shouldRejectIt() throws Exception {
        Document stored = document("stored");
        String id = dao.storeDocument(stored);
        Document other = document("other");
        other.setId(id);

        assertThatThrownBy(() -> dao.storeDocument(other)).isInstanceOf(IllegalStateException.class);

        assertSameFields(dao.findDocumentById(id), stored);
        assertThat(dao.findDocumentByHash(other.getFileHash())).isNull();
        assertThat(dao.findDocumentByToken(other.getToken())).isNull();
    }

    @Test
    public void findDocumentById_whenStored_shouldReturnIt() throws Exception {
        Document document = document("a");
        String id = dao.storeDocument(document);

        assertSameFields(dao.findDocumentById(id), document);
    }

    @Test
    public void findDocumentById_whenUnknown_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentById("unknown")).isNull();
    }

    @Test
    public void findDocumentById_whenNull_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentById(null)).isNull();
    }

    @Test
    public void findDocumentByToken_whenStored_shouldReturnIt() throws Exception {
        Document document = document("a");
        dao.storeDocument(document("b"));
        dao.storeDocument(document);

        assertSameFields(dao.findDocumentByToken(document.getToken()), document);
    }

    @Test
    public void findDocumentByToken_whenUnknown_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentByToken("unknown")).isNull();
    }

    @Test
    public void findDocumentByToken_whenNull_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentByToken(null)).isNull();
    }

    @Test
    public void findDocumentByHash_whenStored_shouldReturnIt() throws Exception {
        Document document = document("a");
        dao.storeDocument(document("b"));
        dao.storeDocument(document);

        assertSameFields(dao.findDocumentByHash(document.getFileHash()), document);
    }

    @Test
    public void findDocumentByHash_whenUnknown_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentByHash("unknown")).isNull();
    }

    @Test
    public void findDocumentByHash_whenNull_shouldReturnNull() throws Exception {
        dao.storeDocument(document("a"));

        assertThat(dao.findDocumentByHash(null)).isNull();
    }

    @Test
    public void clearDocuments_whenDocumentsStored_shouldRemoveEveryOne() throws Exception {
        Document document = document("a");
        String id = dao.storeDocument(document);
        dao.storeDocument(document("b"));

        dao.clearDocuments();

        assertThat(dao.findDocumentById(id)).isNull();
        assertThat(dao.findDocumentByToken(document.getToken())).isNull();
        assertThat(dao.findDocumentByHash(document.getFileHash())).isNull();
        assertThat(dao.storeDocument(document("a"))).isNotBlank();
    }

    @Test
    public void storeDocument_whenManyThreadsStoreAtOnce_shouldKeepEveryDocumentUnderAnIdOfItsOwn() throws Exception {
        int threads = 8;
        int perThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<Document>>> results = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                int thread = t;
                results.add(pool.submit(() -> {
                    start.await();
                    List<Document> stored = new ArrayList<>();
                    for (int i = 0; i < perThread; i++) {
                        Document document = document("thread-" + thread + "-document-" + i);
                        dao.storeDocument(document);
                        stored.add(document);
                    }
                    return stored;
                }));
            }
            start.countDown();

            Set<String> ids = new HashSet<>();
            for (Future<List<Document>> result : results) {
                for (Document document : result.get(30, TimeUnit.SECONDS)) {
                    assertSameFields(dao.findDocumentById(document.getId()), document);
                    ids.add(document.getId());
                }
            }
            assertThat(ids).hasSize(threads * perThread);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void storeDocument_whenManyThreadsStoreTheSameFileAtOnce_shouldAcceptExactlyOne() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Document>> results = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                Document document = document("same");
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        dao.storeDocument(document);
                        return document;
                    } catch (IllegalStateException rejected) {
                        return null;
                    }
                }));
            }
            start.countDown();

            List<Document> accepted = new ArrayList<>();
            for (Future<Document> result : results) {
                Document document = result.get(30, TimeUnit.SECONDS);
                if (document != null) {
                    accepted.add(document);
                }
            }
            assertThat(accepted).hasSize(1);
            assertSameFields(dao.findDocumentByHash(accepted.get(0).getFileHash()), accepted.get(0));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void findDocumentById_shouldReturnACopyNotTheStoredDocument() throws Exception {
        Document document = document("a");
        String id = dao.storeDocument(document);

        Document found = dao.findDocumentById(id);
        assertThat(found).isNotSameAs(document);
        changeEverythingChangeable(found);

        assertUnchangedInTheStore(dao.findDocumentById(id));
    }

    @Test
    public void findDocumentByToken_shouldReturnACopyNotTheStoredDocument() throws Exception {
        Document document = document("a");
        dao.storeDocument(document);

        Document found = dao.findDocumentByToken(document.getToken());
        assertThat(found).isNotSameAs(document);
        changeEverythingChangeable(found);

        assertUnchangedInTheStore(dao.findDocumentByToken(document.getToken()));
    }

    @Test
    public void findDocumentByHash_shouldReturnACopyNotTheStoredDocument() throws Exception {
        Document document = document("a");
        dao.storeDocument(document);

        Document found = dao.findDocumentByHash(document.getFileHash());
        assertThat(found).isNotSameAs(document);
        changeEverythingChangeable(found);

        assertUnchangedInTheStore(dao.findDocumentByHash(document.getFileHash()));
    }

    @Test
    public void findDocumentById_whenCalledTwice_shouldReturnCopiesIndependentOfEachOther() throws Exception {
        String id = dao.storeDocument(document("a"));

        Document first = dao.findDocumentById(id);
        Document second = dao.findDocumentById(id);
        changeEverythingChangeable(first);

        assertThat(second).isNotSameAs(first);
        assertUnchangedInTheStore(second);
    }

    @Test
    public void storeDocument_whenArgumentChangedAfterwards_shouldKeepWhatWasStored() throws Exception {
        Document document = document("a");
        String id = dao.storeDocument(document);

        changeEverythingChangeable(document);

        assertUnchangedInTheStore(dao.findDocumentById(id));
    }

    @Test
    public void storeDocument_whenNoId_shouldGiveTheArgumentItsIdAndChangeNothingElse() throws Exception {
        Document document = document("a");
        Document before = document.copy();

        String id = dao.storeDocument(document);

        assertThat(document.getId()).isEqualTo(id);
        assertThat(document).usingRecursiveComparison().ignoringFields("id").isEqualTo(before);
    }

    /** Changes a document in every way its public methods allow, apart from its id. */
    private static void changeEverythingChangeable(Document document) {
        document.transitionStatus(TransitionType.NEUTRAL);
        document.addKeyword(new Keyword("changed", 1.0));
        document.addSentence(new Sentence("Changed.", 1.0, 1));
    }

    /** Asserts that a document found in the store is still as {@link #document(String)} built it. */
    private static void assertUnchangedInTheStore(Document found) {
        assertThat(found.getDocumentStatus()).isEqualTo(DocumentStatus.CREATED);
        assertThat(found.getKeyWords()).isEmpty();
        assertThat(found.getRelevantSentences()).isEmpty();
    }

    private static Document document(String contents) throws Exception {
        return new Document(contents.getBytes(StandardCharsets.UTF_8), "title of " + contents);
    }

    private static Document documentWithToken(String token, String contents) throws Exception {
        return new Document(null, "title of " + contents, token,
                new TreeSet<>(), new TreeSet<>(), contents.getBytes(StandardCharsets.UTF_8),
                DocumentStatus.CREATED, DocumentStatus.CREATED.getStatusMessage());
    }
}
