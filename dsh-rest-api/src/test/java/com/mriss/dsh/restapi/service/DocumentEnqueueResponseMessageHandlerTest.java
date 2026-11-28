package com.mriss.dsh.restapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.models.DocumentStatus;
import com.mriss.dsh.data.models.TransitionType;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.SubscribableChannel;
import org.springframework.messaging.support.GenericMessage;

/**
 * Unit tests for {@link DocumentEnqueueResponseMessageHandler}.
 */
@ExtendWith(MockitoExtension.class)
public class DocumentEnqueueResponseMessageHandlerTest {

    @Mock
    private DocumentHandlingService docHandlingService;

    @Mock
    private SubscribableChannel channel;

    @InjectMocks
    private DocumentEnqueueResponseMessageHandler handler;

    private Document document;

    /** Reads the fixture document, moves it to QUEUED_FOR_INDEXING and hands it to the handler. */
    @BeforeEach
    public void setUp() throws Exception {
        try (InputStream is = new FileInputStream(new File("target/test-classes/pdf/bbc-news-1.pdf"))) {
            document = new Document(is, "Russia-Trump: FBI chief Wray defends agency");
        }
        // Advance to QUEUED_FOR_INDEXING so SUCCESS/ERROR transitions work
        document.transitionStatus(TransitionType.NEUTRAL);
        handler.setDocument(document);
    }

    /**
     * When payload contains "sent ok", status transitions to SUCCESS.
     */
    @Test
    public void testHandleMessageSuccess() {
        handler.handleMessage(new GenericMessage<>("doc-id sent ok"));

        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING_SUCCESS, document.getDocumentStatus());
        verify(docHandlingService).storeDocument(document);
        verify(channel).unsubscribe(handler);
    }

    /**
     * When payload does NOT contain "sent ok", status transitions to ERROR.
     */
    @Test
    public void testHandleMessageError() {
        handler.handleMessage(new GenericMessage<>("doc-id failed"));

        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING_ERROR, document.getDocumentStatus());
        verify(docHandlingService).storeDocument(document);
        verify(channel).unsubscribe(handler);
    }

    /**
     * When docHandlingService is null, storeDocument must NOT be called (null guard).
     */
    @Test
    public void testHandleMessageNullDocHandlingService() {
        handler.setDocHandlingService(null);

        handler.handleMessage(new GenericMessage<>("doc-id sent ok"));

        // No NullPointerException; storeDocument never called
        verify(docHandlingService, never()).storeDocument(any());
    }

    /**
     * When channel is null (e.g. not wired), the unsubscribe call must be skipped.
     */
    @Test
    public void testHandleMessageNullChannel() throws Exception {
        // Use reflection to set the private channel field to null
        java.lang.reflect.Field f = DocumentEnqueueResponseMessageHandler.class.getDeclaredField("channel");
        f.setAccessible(true);
        f.set(handler, null);

        // Must not throw NullPointerException
        handler.handleMessage(new GenericMessage<>("doc-id sent ok"));

        verify(channel, never()).unsubscribe(any());
    }

    /**
     * Verifies the isOk helper method directly.
     */
    @Test
    public void testIsOk() {
        assertTrue(handler.isOk(new GenericMessage<>("abc sent ok")));
        assertFalse(handler.isOk(new GenericMessage<>("abc failed")));
    }
}




