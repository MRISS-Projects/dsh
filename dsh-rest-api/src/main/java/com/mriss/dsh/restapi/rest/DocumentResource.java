package com.mriss.dsh.restapi.rest;

import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.restapi.dto.DocumentStatusDto;
import com.mriss.dsh.restapi.dto.TokenDto;
import com.mriss.dsh.restapi.service.DocumentHandlingService;
import com.mriss.dsh.restapi.service.DocumentSubmissionException;
import com.mriss.dsh.restapi.service.DocumentSubmissionService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The document endpoints: submit a file for analysis, and read a submission's status by its token.
 */
@RestController
@RequestMapping("/v1/dsh/document")
public class DocumentResource {

    public static final String TOKEN_NOT_FOUND_MESSAGE = "No token was found with the contents: ";

    public static final String TOKEN_NOT_FOUND = "TOKEN_NOT_FOUND";

    private static final Logger log = LoggerFactory.getLogger(DocumentResource.class);

    @Autowired
    DocumentSubmissionService documentSubmissionService;

    @Autowired
    DocumentHandlingService documentHandlingService;

    /**
     * Submits a document. Its file is stored before the answer, which carries the submission's token;
     * its record is stored and its id queued for processing asynchronously.
     *
     * @param request the HTTP request
     * @param title the document's title, not blank
     * @param contents the document's file
     * @return the token, or {@code ERROR} and a message saying why the submission failed
     * @throws IllegalStateException never in practice: every failure is answered with {@code ERROR}
     * @throws IOException never in practice, for the same reason
     */
    @RequestMapping(value = "/submit", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public @ResponseBody TokenDto submitDocument(HttpServletRequest request, @RequestParam("title") String title,
            @RequestParam("contents") MultipartFile contents)
            throws IllegalStateException, IOException {
        try {
            validateParameters(title, contents);
            String token = documentSubmissionService.getTokenFromDocument(contents.getInputStream(), title, false);
            documentSubmissionService.storeDocumentAndQueueForProcessing();
            return new TokenDto(token, "");
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            return new TokenDto("ERROR", "Error submitting file: " + e.getMessage());
        }
    }

    /**
     * Reads a submission's status.
     *
     * @param request the HTTP request
     * @param token the token the submission was answered with
     * @return the document's status and its message, or {@code TOKEN_NOT_FOUND}
     */
    @RequestMapping(value = "/status/{token}", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public @ResponseBody DocumentStatusDto getStatus(HttpServletRequest request, @PathVariable("token") String token) {
        Document d = documentHandlingService.getDocumentByToken(token);
        if (d == null) {
            return new DocumentStatusDto(TOKEN_NOT_FOUND, TOKEN_NOT_FOUND_MESSAGE + token);
        } else {
            return new DocumentStatusDto(d.getDocumentStatus().getStatusDescription(),
                    d.getDocumentStatusMessage());
        }
    }

    private void validateParameters(String title, MultipartFile contents)
            throws DocumentSubmissionException {
        log.info("Document title: " + title);
        if (StringUtils.isBlank(title) || contents == null) {
            throw new DocumentSubmissionException("Document title and contents can't be null.");
        }
    }

}
