package com.mriss.dsh.restapi.service;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.StoredObjectKind;
import org.springframework.stereotype.Service;

/**
 * Document operations of the REST layer, delegated to the {@link DocumentDao} the persistence
 * property selects and to the {@link FileStorageService} the file store property selects. A
 * singleton, so a property that selects no store stops the startup.
 */
@Service
public class DocumentHandlingServiceImpl implements DocumentHandlingService {

    private final DocumentDao dao;

    private final FileStorageService fileStorage;

    /**
     * Creates the service on its two stores. Not public: only Spring and this package create one.
     *
     * @param dao the document store
     * @param fileStorage the file store
     */
    DocumentHandlingServiceImpl(DocumentDao dao, FileStorageService fileStorage) {
        this.dao = dao;
        this.fileStorage = fileStorage;
    }

    @Override
    public String storeOriginalFile(String fileHash, byte[] contents) {
        return fileStorage.store(fileHash, StoredObjectKind.ORIGINAL_FILE, contents);
    }

    @Override
    public String storeDocument(Document d) {
        return dao.storeDocument(d);
    }

    @Override
    public Document getDocumentByHash(String hash) {
        return dao.findDocumentByHash(hash);
    }

    @Override
    public Document getDocumentByToken(String token) {
        Document d = dao.findDocumentByToken(token);
        return d;
    }
}
