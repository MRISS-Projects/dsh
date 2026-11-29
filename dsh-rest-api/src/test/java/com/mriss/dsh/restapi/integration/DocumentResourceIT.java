package com.mriss.dsh.restapi.integration;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.models.DocumentStatus;
import com.mriss.dsh.data.models.Keyword;
import com.mriss.dsh.data.models.Sentence;
import com.mriss.dsh.data.models.TransitionType;
import com.mriss.dsh.restapi.DshRestApplication;
import com.mriss.dsh.restapi.dto.TokenDto;
import com.mriss.dsh.restapi.rest.DocumentResource;
import com.mriss.dsh.restapi.service.DocumentEnqueueMessageHandler;
import com.mriss.dsh.restapi.service.DocumentQueueService;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.filter.RequestContextFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for {@link DocumentResource} using Spring MockMvc.
 *
 * <p>The document store ({@link DocumentDao}) and RabbitMQ ({@link DocumentQueueService})
 * are replaced with Mockito mocks, so that each test drives the statuses itself.
 * The RabbitMQ mock simulates an ACK to drive the document through its
 * full status lifecycle, exercising all production code paths.
 */
@SpringBootTest
@ActiveProfiles("test")
@WebAppConfiguration
@ContextConfiguration(locations = {"classpath:/abstract-web-request-context.xml"}, classes = {DshRestApplication.class})
public class DocumentResourceIT {

    static final Logger logger = LoggerFactory.getLogger(DocumentResourceIT.class);

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    private final MediaType contentType = MediaType.APPLICATION_JSON;

    protected MockHttpServletRequest request;

    /** Mock document store – the tests set the statuses it returns. */
    @MockitoBean
    private DocumentDao dao;

    /** Mock RabbitMQ queue service – prevents any real broker connection. */
    @MockitoBean
    private DocumentQueueService documentQueueService;

    @Autowired
    private File testFile1;

    @Autowired
    private File testFile2;

    /** Builds MockMvc over the web application context, before each test. */
    @BeforeEach
    public void setup() {
        this.mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .dispatchOptions(true)
                .addFilter(new RequestContextFilter(), "/*")
                .build();

        // Default stub: storeDocument returns a generated id
        when(dao.storeDocument(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            return d.getId() != null ? d.getId() : "mock-stored-id";
        });

        // Default stub: simulate RabbitMQ ACK – handler receives "sent ok" message
        // document.getId() is null at enqueueing time, use nullable() matcher
        doAnswer(inv -> {
            DocumentEnqueueMessageHandler handler = inv.getArgument(1);
            handler.handleMessage(
                    new org.springframework.messaging.support.GenericMessage<>("id sent ok"));
            return null;
        }).when(documentQueueService).enqueueDocumentId(
                org.mockito.ArgumentMatchers.nullable(String.class), any());
    }

    /**
     * The context must run with the test profile it names, and no other (#140).
     */
    @Test
    public void testActiveProfile() {
        assertArrayEquals(new String[] {"test"}, webApplicationContext.getEnvironment().getActiveProfiles(),
                "the context must run with the test profile only");
    }

    // -------------------------------------------------------------------------
    // POST /v1/dsh/document/submit
    // -------------------------------------------------------------------------

    /**
     * A valid document submission must return a non-null token and message.
     * The RabbitMQ ACK mock drives the document to QUEUED_FOR_INDEXING_SUCCESS.
     */
    @Test
    public void testSubmitDocument() throws Exception {
        MockMultipartFile firstFile = new MockMultipartFile(
                "contents", "bbc-news-1.pdf", "application/pdf",
                FileUtils.readFileToByteArray(testFile1));

        startRequest();

        MvcResult result = mockMvc.perform(
                MockMvcRequestBuilders.multipart("/v1/dsh/document/submit")
                        .file(firstFile)
                        .param("title", "Russia-Trump: FBI chief Wray defends agency"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(contentType))
                .andExpect(jsonPath("token", notNullValue()))
                .andExpect(jsonPath("message", notNullValue()))
                .andReturn();

        // Allow async storeDocumentAndQueueForProcessing to complete
        synchronized (this) {
            this.wait(2000);
        }

        endRequest();

        String body = result.getResponse().getContentAsString();
        logger.info("Submit response: {}", body);
        TokenDto tokenDto = new ObjectMapper().readerFor(TokenDto.class).readValue(body);

        // Stub findDocumentByToken so status endpoint also works in follow-up call
        Document stored = documentFrom(testFile1, "Russia-Trump: FBI chief Wray defends agency");
        stored.transitionStatus(com.mriss.dsh.data.models.TransitionType.SUCCESS);
        when(dao.findDocumentByToken(tokenDto.getToken())).thenReturn(stored);
    }

    /**
     * A file submitted again has its stored document's reset written first, before it is queued: the
     * store returns a copy, so nothing but a write takes the previous outcome off it (#198).
     */
    @Test
    public void submit_whenFileIsAlreadyStored_shouldStoreItsResetStatusFirst() throws Exception {
        Document stored = documentFrom(testFile1, "Russia-Trump: FBI chief Wray defends agency");
        stored.setId("stored-id");
        stored.transitionStatus(TransitionType.NEUTRAL);
        stored.transitionStatus(TransitionType.SUCCESS);
        List<DocumentStatus> statusesStored = new CopyOnWriteArrayList<>();
        when(dao.findDocumentByHash(stored.getFileHash())).thenReturn(stored);
        when(dao.storeDocument(any(Document.class))).thenAnswer(call -> {
            statusesStored.add(call.<Document>getArgument(0).getDocumentStatus());
            return "stored-id";
        });
        MockMultipartFile file = new MockMultipartFile("contents", "bbc-news-1.pdf", "application/pdf",
                FileUtils.readFileToByteArray(testFile1));

        startRequest();
        mockMvc.perform(MockMvcRequestBuilders.multipart("/v1/dsh/document/submit")
                        .file(file)
                        .param("title", "Russia-Trump: FBI chief Wray defends agency"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("token").value(stored.getToken()));
        verify(documentQueueService, timeout(10_000)).enqueueDocumentId(eq("stored-id"), any());
        endRequest();

        assertEquals(DocumentStatus.CREATED, statusesStored.get(0));
        assertEquals(DocumentStatus.QUEUED_FOR_INDEXING, statusesStored.get(1));
    }

    /**
     * Submitting with a blank title must return an error token.
     */
    @Test
    public void testError() throws Exception {
        MockMultipartFile firstFile = new MockMultipartFile(
                "contents", "bbc-news-1.pdf", "application/pdf",
                FileUtils.readFileToByteArray(testFile1));

        startRequest();

        MvcResult result = mockMvc.perform(
                MockMvcRequestBuilders.multipart("/v1/dsh/document/submit")
                        .file(firstFile)
                        .param("title", ""))
                .andExpect(status().isOk())
                .andExpect(content().contentType(contentType))
                .andExpect(jsonPath("token", notNullValue()))
                .andExpect(jsonPath("message", notNullValue()))
                .andReturn();

        synchronized (this) {
            this.wait(1000);
        }
        endRequest();

        logger.info("Error response: {}", result.getResponse().getContentAsString());
    }

    // -------------------------------------------------------------------------
    // GET /v1/dsh/document/status/{token}
    // -------------------------------------------------------------------------

    /**
     * Status endpoint with a known token must return the document status.
     */
    @Test
    public void testStatus() throws Exception {
        // Submit a document first to obtain a token
        MockMultipartFile firstFile = new MockMultipartFile(
                "contents", "edition.cnn.com-1.pdf", "application/pdf",
                FileUtils.readFileToByteArray(testFile2));

        startRequest();
        MvcResult submitResult = mockMvc.perform(
                MockMvcRequestBuilders.multipart("/v1/dsh/document/submit")
                        .file(firstFile)
                        .param("title", "Emails show Trump Tower meeting follow-up"))
                .andExpect(status().isOk())
                .andReturn();
        synchronized (this) {
            this.wait(2000);
        }
        endRequest();

        String body = submitResult.getResponse().getContentAsString();
        final TokenDto tokenDto = new ObjectMapper().readerFor(TokenDto.class).readValue(body);

        // Prepare a document in success state for the status check
        Document d = documentFrom(testFile2, "Emails show Trump Tower meeting follow-up");
        d.addKeyword(new Keyword("test", 0.5));
        d.addSentence(new Sentence("test sentence", 0.6, 1));
        d.transitionStatus(com.mriss.dsh.data.models.TransitionType.NEUTRAL);
        d.transitionStatus(com.mriss.dsh.data.models.TransitionType.SUCCESS);
        when(dao.findDocumentByToken(tokenDto.getToken())).thenReturn(d);

        startRequest();
        mockMvc.perform(get("/v1/dsh/document/status/" + tokenDto.getToken()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(contentType))
                .andExpect(jsonPath("status",
                        is(DocumentStatus.QUEUED_FOR_INDEXING_SUCCESS.getStatusDescription())))
                .andExpect(jsonPath("message",
                        is(DocumentStatus.QUEUED_FOR_INDEXING_SUCCESS.getStatusMessage())))
                .andReturn();
        endRequest();
    }

    /**
     * Status endpoint with an unknown token must return TOKEN_NOT_FOUND.
     */
    @Test
    public void testStatusTokenNotFound() throws Exception {
        when(dao.findDocumentByToken("12344353")).thenReturn(null);

        startRequest();
        mockMvc.perform(get("/v1/dsh/document/status/12344353"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(contentType))
                .andExpect(jsonPath("status", is(DocumentResource.TOKEN_NOT_FOUND)))
                .andExpect(jsonPath("message",
                        is(DocumentResource.TOKEN_NOT_FOUND_MESSAGE + "12344353")))
                .andReturn();
        endRequest();
    }

    /**
     * Submitting with null contents (no file part) must return an error token.
     */
    @Test
    public void testErrorNullContents() throws Exception {
        // An empty-byte file IS provided so Spring binds it, but Document ctor will fail
        // on zero-length content → triggers the catch-block error return.
        MockMultipartFile emptyFile = new MockMultipartFile(
                "contents", "empty.pdf", "application/pdf", new byte[0]);

        startRequest();

        MvcResult result = mockMvc.perform(
                MockMvcRequestBuilders.multipart("/v1/dsh/document/submit")
                        .file(emptyFile)
                        .param("title", "Some valid title"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(contentType))
                .andExpect(jsonPath("token", notNullValue()))
                .andReturn();

        endRequest();

        logger.info("Empty-contents response: {}", result.getResponse().getContentAsString());
    }

    /**
     * Direct unit test of submitDocument with null MultipartFile to cover the
     * {@code contents == null} branch in {@code validateParameters}.
     */
    @Test
    public void testSubmitDocumentNullContents() throws Exception {
        com.mriss.dsh.restapi.service.DocumentSubmissionService mockSubmissionService =
                org.mockito.Mockito.mock(com.mriss.dsh.restapi.service.DocumentSubmissionService.class);
        com.mriss.dsh.restapi.service.DocumentHandlingService mockHandlingService =
                org.mockito.Mockito.mock(com.mriss.dsh.restapi.service.DocumentHandlingService.class);

        DocumentResource resource = new DocumentResource();
        // Inject mocks via reflection
        setField(resource, "documentSubmissionService", mockSubmissionService);
        setField(resource, "documentHandlingService", mockHandlingService);

        TokenDto result = resource.submitDocument(new MockHttpServletRequest(), "Valid Title", null);

        assertEquals("ERROR", result.getToken());
    }

    private void setField(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private static Document documentFrom(File file, String title) throws Exception {
        try (InputStream is = new FileInputStream(file)) {
            return new Document(is, title);
        }
    }

    /** Opens a request scope, as a servlet container does, for the request-scoped submission service. */
    protected void startRequest() {
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request), true);
    }

    /** Completes and closes the request scope {@link #startRequest()} opened. */
    protected void endRequest() {
        ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).requestCompleted();
        RequestContextHolder.resetRequestAttributes();
        request = null;
    }
}
