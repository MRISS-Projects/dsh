package com.mriss.dsh.restapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.StoredObjectKind;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tests for {@link DocumentHandlingServiceImpl}.
 *
 * <p>The document store ({@link DocumentDao}) and the file store ({@link FileStorageService}) are
 * mocked; the real service logic is exercised through the mocks, with no Spring context.
 */
@ExtendWith(MockitoExtension.class)
public class DocumentHandlingServiceImplTest {

    static final Logger logger = LoggerFactory.getLogger(DocumentHandlingServiceImplTest.class);

    /** Mock document store. */
    @Mock
    private DocumentDao dao;

    /** Mock file store. */
    @Mock
    private FileStorageService fileStorage;

    @InjectMocks
    private DocumentHandlingServiceImpl service;

    private Document docForTest1;

    /** Builds the fixture document from a PDF, before each test. */
    @BeforeEach
    public void before() throws Exception {
        docForTest1 = new Document(
                Files.readAllBytes(Path.of("target/test-classes/pdf/bbc-news-1.pdf")),
                "Russia-Trump: FBI chief Wray defends agency");
    }

    /**
     * Verifies that {@code storeDocument} delegates to the DAO and returns the
     * generated id.
     */
    @Test
    public void testStoreDocument() {
        String expectedId = "mock-doc-id-001";
        when(dao.storeDocument(any(Document.class))).thenReturn(expectedId);

        String id = service.storeDocument(docForTest1);

        assertNotNull(id, "Returned id must not be null");
        verify(dao).storeDocument(docForTest1);
    }

    /**
     * Verifies that {@code getDocumentByHash} delegates to the DAO.
     *
     * <ol>
     *   <li>No matching document → returns {@code null}.</li>
     *   <li>A document has that hash → returns it, processed or not.</li>
     * </ol>
     */
    @Test
    public void testGetDocumentByHash() {
        String hash = docForTest1.getFileHash();

        // No document → null
        when(dao.findDocumentByHash(hash)).thenReturn(null);
        Document result = service.getDocumentByHash(hash);
        assertNull(result, "Should return null when no document matches");

        // A document not processed yet is still the document with that hash
        when(dao.findDocumentByHash(hash)).thenReturn(docForTest1);
        result = service.getDocumentByHash(hash);
        assertSame(docForTest1, result, "Should return the document whatever its keywords and sentences");
    }

    /**
     * Verifies that {@code getDocumentByToken} delegates to the DAO.
     */
    @Test
    public void testGetDocumentByToken() {
        String token = docForTest1.getToken();
        when(dao.findDocumentByToken(token)).thenReturn(docForTest1);

        Document result = service.getDocumentByToken(token);

        assertNotNull(result);
        verify(dao).findDocumentByToken(token);
    }

    /** A submitted file goes to the file store as the document's original file. */
    @Test
    public void storeOriginalFile_shouldStoreItAsTheOriginalFile() {
        byte[] contents = {1, 2, 3};
        String hash = docForTest1.getFileHash();
        when(fileStorage.store(hash, StoredObjectKind.ORIGINAL_FILE, contents)).thenReturn("a-reference");

        assertEquals("a-reference", service.storeOriginalFile(hash, contents));
    }
}
