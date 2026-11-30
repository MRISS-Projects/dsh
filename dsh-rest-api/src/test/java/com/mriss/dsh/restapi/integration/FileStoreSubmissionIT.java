package com.mriss.dsh.restapi.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.restapi.service.DocumentQueueService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.FileSystemUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

/**
 * Submits files to the running application, with its own document store and file store, and checks
 * what is in both. Only the broker is replaced (#200). The file store has a directory of its own
 * under {@code target/}, so a test can count what is in it.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "dsh.storage.local-directory=" + FileStoreSubmissionIT.DIRECTORY)
@ActiveProfiles("test")
public class FileStoreSubmissionIT {

    static final String DIRECTORY = "target/submission-it-file-store";

    private static final Path FIXTURE = Path.of("target/test-classes/pdf/bbc-news-1.pdf");

    private static final long RECORD_TIMEOUT_MILLIS = 15_000;

    private static final long RECORD_POLL_MILLIS = 50;

    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;

    /** So that a server that hangs fails the test rather than the build. */
    private static final int READ_TIMEOUT_MILLIS = 60_000;

    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<Map<String, Object>>() {};

    @LocalServerPort
    private int port;

    @Autowired
    private DocumentDao dao;

    @Autowired
    private FileStorageService fileStorage;

    /** Mock RabbitMQ queue service – prevents any real broker connection. */
    @MockitoBean
    private DocumentQueueService documentQueueService;

    private RestTemplate rest;

    /** Empties both stores and builds a client with timeouts, before each test. */
    @BeforeEach
    public void setUp() throws IOException {
        FileSystemUtils.deleteRecursively(Path.of(DIRECTORY));
        dao.clearDocuments();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        requestFactory.setReadTimeout(READ_TIMEOUT_MILLIS);
        rest = new RestTemplate(requestFactory);
    }

    /** Leaves no document and no file behind. */
    @AfterEach
    public void tearDown() throws IOException {
        dao.clearDocuments();
        FileSystemUtils.deleteRecursively(Path.of(DIRECTORY));
    }

    /** With no wait: the file is stored when the answer arrives, whatever the record is. */
    @Test
    public void submit_shouldStoreTheFileBeforeItAnswers() throws Exception {
        String token = submit();

        List<Path> files = storedFiles();
        assertThat(files).hasSize(1);
        assertThat(files.get(0)).hasSameBinaryContentAs(FIXTURE);
        awaitEnqueued(1);
    }

    @Test
    public void submit_whenTheRecordIsStored_shouldReferToTheSubmittedBytes() throws Exception {
        Document document = awaitRecord(submit());

        assertThat(fileStorage.read(document.getOriginalFileReference())).hasValue(Files.readAllBytes(FIXTURE));
        awaitEnqueued(1);
    }

    /** The second submission comes after the first's record is found, so it resubmits that file. */
    @Test
    public void submit_whenSameFileTwice_shouldLeaveOneFile() throws Exception {
        String first = submit();
        awaitEnqueued(1);

        String second = submit();

        assertThat(second).isEqualTo(first);
        assertThat(storedFiles()).hasSize(1);
        awaitEnqueued(2);
    }

    private String submit() {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("title", "Russia-Trump: FBI chief Wray defends agency");
        form.add("contents", new FileSystemResource(FIXTURE));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<Map<String, Object>> response = rest.exchange(
                "http://localhost:" + port + "/v1/dsh/document/submit", HttpMethod.POST,
                new HttpEntity<>(form, headers), JSON);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = (String) response.getBody().get("token");
        assertThat(token).as("%s", response.getBody()).isNotBlank().isNotEqualTo("ERROR");
        return token;
    }

    /**
     * Waits for the last thing a submission does, which comes after its record is stored. A test that
     * ended before it would leave it to reach the next one, through the mock or the stores.
     */
    private void awaitEnqueued(int submissions) {
        verify(documentQueueService, timeout(RECORD_TIMEOUT_MILLIS).times(submissions))
                .enqueueDocumentId(any(), any());
    }

    /** The record is stored after the answer, so it is polled for. */
    private Document awaitRecord(String token) throws InterruptedException {
        long deadline = System.currentTimeMillis() + RECORD_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            Document found = dao.findDocumentByToken(token);
            if (found != null) {
                return found;
            }
            Thread.sleep(RECORD_POLL_MILLIS);
        }
        return fail("no record of " + token + " within " + RECORD_TIMEOUT_MILLIS + " ms");
    }

    private static List<Path> storedFiles() throws IOException {
        if (Files.notExists(Path.of(DIRECTORY))) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(Path.of(DIRECTORY))) {
            return paths.filter(Files::isRegularFile).toList();
        }
    }
}
