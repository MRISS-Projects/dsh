package com.mriss.dsh.restapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.models.DocumentStatus;
import com.mriss.dsh.data.models.Keyword;
import com.mriss.dsh.data.models.Sentence;
import com.mriss.dsh.data.models.TransitionType;
import com.mriss.dsh.data.storage.exception.FileStorageException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.support.GenericMessage;

/**
 * Unit tests for {@link DocumentSubmissionServiceImpl}.
 *
 * <p>Both the document store ({@link DocumentDao}) and RabbitMQ ({@link DocumentQueueService})
 * are mocked. The RabbitMQ mock simulates an ACK by invoking the real
 * {@link DocumentEnqueueResponseMessageHandler} so that document status
 * transitions are still exercised for coverage.
 */
@ExtendWith(MockitoExtension.class)
public class DocumentSubmissionServiceImplTest {

    private static final String BBC_PDF = "target/test-classes/pdf/bbc-news-1.pdf";

    private static final String BBC_TITLE = "Russia-Trump: FBI chief Wray defends agency";

    @Mock
    private DocumentHandlingService docHandlingService;

    @Mock
    private DocumentQueueService docQueueService;

    @Mock
    private DocumentEnqueueMessageHandler messageHandler;

    @InjectMocks
    private DocumentSubmissionServiceImpl service;

    // -------------------------------------------------------------------------
    // getTokenFromDocument
    // -------------------------------------------------------------------------

    /**
     * Null InputStream must throw {@link DocumentSubmissionException}.
     */
    @Test
    public void testException() {
        assertThrows(DocumentSubmissionException.class,
                () -> service.getTokenFromDocument(null, "Russia-Trump: FBI chief Wray defends agency", false));
    }

    /**
     * With {@code useCache=false}: always creates a fresh document and returns its token.
     */
    @Test
    public void testGetTokenFromDocumentNoCaching() throws Exception {
        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", false);
        assertNotNull(token, "Token must not be null");
        verify(messageHandler).setDocument(any(Document.class));
    }

    /**
     * With {@code useCache=true} and document not yet processed: returns token and flags for storage.
     */
    @Test
    public void testGetTokenFromDocumentCacheMiss() throws Exception {
        when(docHandlingService.getDocumentByHash(anyString())).thenReturn(null);
        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", true);
        assertNotNull(token);
    }

    /**
     * With {@code useCache=true} and document already processed: returns the cached token.
     */
    @Test
    public void testGetTokenFromDocumentCacheHit() throws Exception {
        // Build the expected cached document (same hash as what the service will compute)
        Document cached = processed(documentFrom("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency"));
        when(docHandlingService.getDocumentByHash(anyString())).thenReturn(cached);

        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", true);
        assertEquals(cached.getToken(), token, "Should return cached document token");
    }

    /**
     * With {@code useCache=false} and the file is already stored and processed: a file is stored once, so
     * the stored document's token is returned and that document is queued again from the start.
     */
    @Test
    public void testGetTokenFromDocumentNoCachingWhenStored_shouldRequeueTheStoredDocument() throws Exception {
        Document stored = storedDocument();
        processed(stored);
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);

        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", false);
        service.storeDocumentAndQueueForProcessing();

        assertEquals(stored.getToken(), token);
        verify(messageHandler).setDocument(stored);
        verify(docHandlingService, times(2)).storeDocument(stored);
        verify(docQueueService).enqueueDocumentId(eq("stored-id"), any());
        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING, stored.getDocumentStatus());
    }

    /**
     * A store returns a copy, so the reset of a resubmitted document reaches it only by a write. That
     * write comes before the token is answered: a client that reads the status at once never finds the
     * previous submission's outcome.
     */
    @Test
    public void getTokenFromDocument_whenStoredDocumentIsResubmitted_shouldStoreItsResetStatus() throws Exception {
        Document stored = storedDocument();
        List<DocumentStatus> statusesStored = new ArrayList<>();
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);
        when(docHandlingService.storeDocument(stored)).thenAnswer(call -> {
            statusesStored.add(call.<Document>getArgument(0).getDocumentStatus());
            return "stored-id";
        });

        tokenFor("target/test-classes/pdf/bbc-news-1.pdf", "Russia-Trump: FBI chief Wray defends agency", false);

        assertEquals(List.of(DocumentStatus.CREATED), statusesStored);
    }

    /**
     * With {@code useCache=true} and the file is stored but not processed: there is no result to reuse, so
     * the stored document's token is returned and that document is queued again.
     */
    @Test
    public void testGetTokenFromDocumentCacheWhenStoredNotProcessed_shouldRequeueTheStoredDocument() throws Exception {
        Document stored = storedDocument();
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);

        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", true);
        service.storeDocumentAndQueueForProcessing();

        assertEquals(stored.getToken(), token);
        verify(docHandlingService, times(2)).storeDocument(stored);
        verify(docQueueService).enqueueDocumentId(eq("stored-id"), any());
        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING, stored.getDocumentStatus());
    }

    /**
     * With {@code useCache=true} and the stored document has keywords but no sentences: its processing did
     * not finish, so the result is not reused and the document is queued again.
     */
    @Test
    public void testGetTokenFromDocumentCacheWhenStoredHalfProcessed_shouldRequeueTheStoredDocument() throws Exception {
        Document stored = storedDocument();
        stored.addKeyword(new Keyword("wray", 5.0));
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);

        String token = tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", true);
        service.storeDocumentAndQueueForProcessing();

        assertEquals(stored.getToken(), token);
        verify(docQueueService).enqueueDocumentId(eq("stored-id"), any());
    }

    /** The submission is the last to hold the file's bytes: it stores them and keeps the reference. */
    @Test
    public void getTokenFromDocument_whenFileIsNew_shouldStoreItsBytesAndKeepTheReference() throws Exception {
        byte[] contents = Files.readAllBytes(Path.of(BBC_PDF));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        when(docHandlingService.storeOriginalFile(hash, contents)).thenReturn("a-reference");

        tokenFor(BBC_PDF, BBC_TITLE, false);

        ArgumentCaptor<Document> submitted = ArgumentCaptor.forClass(Document.class);
        verify(messageHandler).setDocument(submitted.capture());
        assertEquals("a-reference", submitted.getValue().getOriginalFileReference());
        assertEquals(hash, submitted.getValue().getFileHash());
    }

    /** The stored record takes the reference: one stored before the file had one has none. */
    @Test
    public void getTokenFromDocument_whenFileIsResubmitted_shouldStoreTheFileBeforeTheRecord() throws Exception {
        Document stored = storedDocument();
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);
        when(docHandlingService.storeOriginalFile(eq(stored.getFileHash()), any())).thenReturn("a-reference");
        List<String> referencesStored = new ArrayList<>();
        when(docHandlingService.storeDocument(stored)).thenAnswer(call -> {
            referencesStored.add(call.<Document>getArgument(0).getOriginalFileReference());
            return "stored-id";
        });

        tokenFor(BBC_PDF, BBC_TITLE, false);

        InOrder order = inOrder(docHandlingService);
        order.verify(docHandlingService).storeOriginalFile(stored.getFileHash(),
                Files.readAllBytes(Path.of(BBC_PDF)));
        order.verify(docHandlingService).storeDocument(stored);
        assertEquals(List.of("a-reference"), referencesStored);
    }

    @Test
    public void submission_whenFileIsNew_shouldStoreTheFileBeforeTheRecord() throws Exception {
        when(docHandlingService.storeOriginalFile(anyString(), any())).thenReturn("a-reference");
        List<String> referencesStored = new ArrayList<>();
        when(docHandlingService.storeDocument(any(Document.class))).thenAnswer(call -> {
            referencesStored.add(call.<Document>getArgument(0).getOriginalFileReference());
            return "stored-id";
        });

        tokenFor(BBC_PDF, BBC_TITLE, false);
        verify(docHandlingService, never()).storeDocument(any(Document.class));
        service.storeDocumentAndQueueForProcessing();

        InOrder order = inOrder(docHandlingService);
        order.verify(docHandlingService).storeOriginalFile(anyString(), any());
        order.verify(docHandlingService).storeDocument(any(Document.class));
        assertEquals(List.of("a-reference"), referencesStored);
    }

    @Test
    public void getTokenFromDocument_whenCachedResultIsAnswered_shouldStoreNoFile() throws Exception {
        Document cached = processed(storedDocument());
        when(docHandlingService.getDocumentByHash(cached.getFileHash())).thenReturn(cached);

        tokenFor(BBC_PDF, BBC_TITLE, true);

        verify(docHandlingService, never()).storeOriginalFile(any(), any());
    }

    /** The message reaches the client, so it is the store's own and not its cause's. */
    @Test
    public void getTokenFromDocument_whenFileCannotBeStored_shouldFailAndCreateNoRecord() throws Exception {
        when(docHandlingService.storeOriginalFile(anyString(), any())).thenThrow(fileCannotBeStored());

        DocumentSubmissionException thrown = assertThrows(DocumentSubmissionException.class,
                () -> tokenFor(BBC_PDF, BBC_TITLE, false));
        service.storeDocumentAndQueueForProcessing();

        assertEquals("The file could not be stored.", thrown.getMessage());
        verify(docHandlingService, never()).storeDocument(any());
        verifyNoInteractions(docQueueService);
    }

    @Test
    public void getTokenFromDocument_whenResubmittedFileCannotBeStored_shouldLeaveTheRecordAsItWas() throws Exception {
        Document stored = storedDocument();
        when(docHandlingService.getDocumentByHash(stored.getFileHash())).thenReturn(stored);
        when(docHandlingService.storeOriginalFile(anyString(), any())).thenThrow(fileCannotBeStored());

        DocumentSubmissionException thrown = assertThrows(DocumentSubmissionException.class,
                () -> tokenFor(BBC_PDF, BBC_TITLE, false));
        service.storeDocumentAndQueueForProcessing();

        assertEquals("The file could not be stored.", thrown.getMessage());
        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING_SUCCESS, stored.getDocumentStatus());
        verify(docHandlingService, never()).storeDocument(any());
        verifyNoInteractions(docQueueService);
    }

    // -------------------------------------------------------------------------
    // storeDocumentAndQueueForProcessing
    // -------------------------------------------------------------------------

    /**
     * Happy path: document is stored and the RabbitMQ queue mock immediately
     * simulates an ACK so that the status transitions to
     * {@link DocumentStatus#QUEUED_FOR_INDEXING_SUCCESS}.
     */
    @Test
    public void testStoreDocumentAndQueueForProcessingSuccess() throws Exception {
        // Stub storeDocument to return an id so document.getId() works
        when(docHandlingService.storeDocument(any(Document.class))).thenReturn("stored-id-001");

        // Simulate RabbitMQ ACK: call the real message handler with a "sent ok" payload
        // Note: document.getId() is null because DocumentDao.storeDocument()'s return value
        // is not used to set the document id field, so we must use nullable() matcher.
        doAnswer(inv -> {
            DocumentEnqueueMessageHandler handler = inv.getArgument(1);
            handler.handleMessage(new GenericMessage<>("stored-id-001 sent ok"));
            return null;
        }).when(docQueueService).enqueueDocumentId(org.mockito.ArgumentMatchers.nullable(String.class), any());

        tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", false);
        service.storeDocumentAndQueueForProcessing();

        verify(docHandlingService).storeDocument(any(Document.class));
        verify(docQueueService).enqueueDocumentId(org.mockito.ArgumentMatchers.nullable(String.class), any());
    }

    /**
     * When storeDocumentAndQueueForProcessing is called without first calling
     * getTokenFromDocument, document is null and the method should be a no-op.
     */
    @Test
    public void testStoreDocumentAndQueueForProcessingNoDocument() throws Exception {
        // document field is null by default – no interactions expected
        service.storeDocumentAndQueueForProcessing();

        verify(docHandlingService, org.mockito.Mockito.never())
                .storeDocument(any(Document.class));
        verify(docQueueService, org.mockito.Mockito.never())
                .enqueueDocumentId(anyString(), any());
    }

    /**
     * When useCache=true and a cached document is found, storeDocument flag
     * remains false so storeDocumentAndQueueForProcessing should be a no-op.
     */
    @Test
    public void testStoreDocumentAndQueueForProcessingCacheHitSkipsStorage() throws Exception {
        Document cached = processed(documentFrom("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency"));
        when(docHandlingService.getDocumentByHash(anyString())).thenReturn(cached);

        tokenFor("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency", true);
        service.storeDocumentAndQueueForProcessing();

        verify(docHandlingService, org.mockito.Mockito.never())
                .storeDocument(any(Document.class));
    }

    /**
     * Error path: when the queue service throws an exception the document
     * status must be updated to reflect the error.
     */
    @Test
    public void testStoreDocumentAndQueueForProcessingError() throws Exception {
        when(docHandlingService.storeDocument(any(Document.class))).thenReturn("stored-id-002");
        doAnswer(inv -> {
            throw new RuntimeException("Broker unavailable");
        })
                .when(docQueueService).enqueueDocumentId(org.mockito.ArgumentMatchers.nullable(String.class), any());

        tokenFor("target/test-classes/pdf/edition.cnn.com-1.pdf", "Emails show Trump Tower meeting follow-up", false);
        service.storeDocumentAndQueueForProcessing();

        // Error branch: storeDocument is called twice (before and after error)
        verify(docHandlingService, org.mockito.Mockito.times(2))
                .storeDocument(any(Document.class));
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private String tokenFor(String path, String title, boolean useCache) throws Exception {
        try (InputStream is = new FileInputStream(new File(path))) {
            return service.getTokenFromDocument(is, title, useCache);
        }
    }

    private static Document documentFrom(String path, String title) throws Exception {
        return new Document(Files.readAllBytes(Path.of(path)), title);
    }

    /** The bbc-news-1 document as the store holds it after one round: an id, queued successfully. */
    private static Document storedDocument() throws Exception {
        Document stored = documentFrom("target/test-classes/pdf/bbc-news-1.pdf",
                "Russia-Trump: FBI chief Wray defends agency");
        stored.setId("stored-id");
        stored.transitionStatus(TransitionType.NEUTRAL);
        stored.transitionStatus(TransitionType.SUCCESS);
        return stored;
    }

    private static FileStorageException fileCannotBeStored() {
        return new FileStorageException("The file could not be stored.", new IOException("C:/secret"));
    }

    private static Document processed(Document document) {
        document.addKeyword(new Keyword("wray", 5.0));
        document.addSentence(new Sentence("FBI chief Wray defends agency", 4.0, 1));
        return document;
    }
}
