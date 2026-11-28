package com.mriss.dsh.restapi.service;

import com.mriss.dsh.data.models.Document;
import org.springframework.messaging.MessageHandler;

/**
 * Handles the broker's answer to the enqueueing of one document, and so must be told which document
 * that is.
 */
public interface DocumentEnqueueMessageHandler extends MessageHandler {

    /**
     * Sets the document whose enqueueing this handler answers for.
     *
     * @param document the submitted document
     */
    void setDocument(Document document);

}
