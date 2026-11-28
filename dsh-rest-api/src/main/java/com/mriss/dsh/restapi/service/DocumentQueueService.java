package com.mriss.dsh.restapi.service;

import org.springframework.messaging.MessageHandler;

/**
 * Sends a document's id to the processing queue.
 */
public interface DocumentQueueService {

    /**
     * Sends a document's id to the queue, and subscribes a handler to the broker's answer.
     *
     * @param documentId the id of the stored document
     * @param messageHandler the handler of the broker's answer
     */
    public void enqueueDocumentId(String documentId, MessageHandler messageHandler);

}
