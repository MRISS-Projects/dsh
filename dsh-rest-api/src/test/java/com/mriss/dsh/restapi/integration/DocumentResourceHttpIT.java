package com.mriss.dsh.restapi.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.mriss.dsh.data.models.DocumentStatus;
import com.mriss.dsh.restapi.rest.DocumentResource;
import java.io.File;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

/**
 * Calls the REST API over HTTP against the server that the {@code http-integration-tests} profile
 * starts, which keeps documents in its own memory, with RabbitMQ in the container the profile
 * starts. No Spring context runs in this JVM: the application under test is a separate process.
 */
public class DocumentResourceHttpIT {

    private static final String BASE_URL_PROPERTY = "dsh.it.baseUrl";

    private static final File FIXTURE = new File("target/test-classes/pdf/bbc-news-1.pdf");

    private static final long STATUS_TIMEOUT_MILLIS = 15_000;

    private static final long STATUS_POLL_MILLIS = 250;

    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;

    /** So that a server that hangs fails the test rather than the build. */
    private static final int READ_TIMEOUT_MILLIS = 60_000;

    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<Map<String, Object>>() {};

    private RestTemplate rest;

    private String baseUrl;

    /** Reads the server's base URL and builds a client with timeouts, before each test. */
    @BeforeEach
    public void setUp() {
        baseUrl = System.getProperty(BASE_URL_PROPERTY);
        if (baseUrl == null) {
            fail(BASE_URL_PROPERTY + " is not set. Run this class under "
                    + "'mvn -B install -DintegrationTests', which starts the server it calls.");
        }
        // Without timeouts, a server that hangs would hang the staging build with it.
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        requestFactory.setReadTimeout(READ_TIMEOUT_MILLIS);
        rest = new RestTemplate(requestFactory);
        rest.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
    }

    @Test
    public void submit_whenValidPdf_shouldQueueForIndexing() throws InterruptedException {
        ResponseEntity<Map<String, Object>> submitted = submit("Russia-Trump: FBI chief Wray defends agency", true);

        assertJson(submitted, HttpStatus.OK);
        String token = (String) submitted.getBody().get("token");
        assertThat(token).isNotBlank().isNotEqualTo("ERROR");

        awaitQueuedForIndexing(token);
    }

    /** A file is stored once: submitting it again returns its token, and queues it again. */
    @Test
    public void submit_whenSameFileTwice_shouldReturnTheSameTokenAndQueueItAgain() throws InterruptedException {
        ResponseEntity<Map<String, Object>> first = submit("Russia-Trump: FBI chief Wray defends agency", true);
        ResponseEntity<Map<String, Object>> second = submit("Russia-Trump: FBI chief Wray defends agency", true);

        assertJson(first, HttpStatus.OK);
        assertJson(second, HttpStatus.OK);
        String token = (String) first.getBody().get("token");
        assertThat(token).isNotBlank().isNotEqualTo("ERROR");
        assertThat(second.getBody()).containsEntry("token", token);

        awaitQueuedForIndexing(token);
    }

    private void awaitQueuedForIndexing(String token) throws InterruptedException {
        String expected = DocumentStatus.QUEUED_FOR_INDEXING_SUCCESS.getStatusDescription();
        String failed = DocumentStatus.QUEUED_FOR_INDEXING_ERROR.getStatusDescription();
        long deadline = System.currentTimeMillis() + STATUS_TIMEOUT_MILLIS;
        String last = null;
        while (System.currentTimeMillis() < deadline) {
            ResponseEntity<Map<String, Object>> status = status(token);
            assertJson(status, HttpStatus.OK);
            last = (String) status.getBody().get("status");
            if (expected.equals(last)) {
                return;
            }
            assertThat(last).as("the broker rejected or never confirmed the enqueue").isNotEqualTo(failed);
            Thread.sleep(STATUS_POLL_MILLIS);
        }
        fail("document " + token + " did not reach " + expected + " within "
                + STATUS_TIMEOUT_MILLIS + " ms; last status was " + last);
    }

    @Test
    public void status_whenTokenUnknown_shouldReturnTokenNotFound() {
        String token = UUID.randomUUID().toString();

        ResponseEntity<Map<String, Object>> response = status(token);

        assertJson(response, HttpStatus.OK);
        assertThat(response.getBody())
                .containsEntry("status", DocumentResource.TOKEN_NOT_FOUND)
                .containsEntry("message", DocumentResource.TOKEN_NOT_FOUND_MESSAGE + token);
    }

    @Test
    public void submit_whenTitleBlank_shouldReturnErrorToken() {
        ResponseEntity<Map<String, Object>> response = submit("", true);

        assertJson(response, HttpStatus.OK);
        assertThat(response.getBody())
                .containsEntry("token", "ERROR")
                .containsEntry("message", "Error submitting file: Document title and contents can't be null.");
    }

    @Test
    public void submit_whenContentsMissing_shouldReturnBadRequest() {
        ResponseEntity<Map<String, Object>> response = submit("A title", false);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void apiDocs_shouldListTheDocumentEndpoints() {
        ResponseEntity<Map<String, Object>> response =
                rest.exchange(baseUrl + "/v3/api-docs", HttpMethod.GET, null, JSON);

        assertJson(response, HttpStatus.OK);
        assertThat((Map<String, Object>) response.getBody().get("paths"))
                .containsOnlyKeys("/v1/dsh/document/submit", "/v1/dsh/document/status/{token}");
    }

    @Test
    public void swaggerUi_shouldBeServedAtTheReadmeLink() {
        ResponseEntity<String> response =
                rest.exchange(baseUrl + "/swagger-ui.html", HttpMethod.GET, null, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(MediaType.TEXT_HTML.isCompatibleWith(response.getHeaders().getContentType())).isTrue();
        assertThat(response.getBody()).contains("swagger-initializer.js");
    }

    @Test
    public void swaggerInitializer_shouldReadTheUiConfiguration() {
        ResponseEntity<String> response = swaggerInitializer();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("/v3/api-docs/swagger-config");
    }

    @Test
    public void swaggerInitializer_shouldNotNameThePetstoreDescription() {
        ResponseEntity<String> response = swaggerInitializer();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).doesNotContain("petstore.swagger.io");
    }

    @Test
    public void swaggerConfig_shouldPointTheUiAtTheApiDocs() {
        ResponseEntity<Map<String, Object>> response =
                rest.exchange(baseUrl + "/v3/api-docs/swagger-config", HttpMethod.GET, null, JSON);

        assertJson(response, HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("url", "/v3/api-docs");
    }

    private ResponseEntity<Map<String, Object>> submit(String title, boolean withContents) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("title", title);
        if (withContents) {
            form.add("contents", new FileSystemResource(FIXTURE));
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return rest.exchange(baseUrl + "/v1/dsh/document/submit", HttpMethod.POST,
                new HttpEntity<>(form, headers), JSON);
    }

    private ResponseEntity<Map<String, Object>> status(String token) {
        return rest.exchange(baseUrl + "/v1/dsh/document/status/" + token, HttpMethod.GET, null, JSON);
    }

    /** The script the Swagger UI page runs to find its configuration. */
    private ResponseEntity<String> swaggerInitializer() {
        return rest.exchange(baseUrl + "/swagger-ui/swagger-initializer.js", HttpMethod.GET, null, String.class);
    }

    private static void assertJson(ResponseEntity<?> response, HttpStatus expected) {
        assertThat(response.getStatusCode()).isEqualTo(expected);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(MediaType.APPLICATION_JSON.isCompatibleWith(response.getHeaders().getContentType())).isTrue();
    }
}
