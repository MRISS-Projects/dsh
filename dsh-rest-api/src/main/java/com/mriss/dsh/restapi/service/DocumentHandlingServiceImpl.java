package com.mriss.dsh.restapi.service;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.models.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Document operations of the REST layer, delegated to the {@link DocumentDao} the persistence
 * property selects.
 */
@Service
public class DocumentHandlingServiceImpl implements DocumentHandlingService {

    @Autowired
    private DocumentDao dao;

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
