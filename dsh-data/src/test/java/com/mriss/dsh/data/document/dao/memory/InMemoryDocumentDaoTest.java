package com.mriss.dsh.data.document.dao.memory;

import com.mriss.dsh.data.document.dao.DocumentDao;
import com.mriss.dsh.data.document.dao.contract.DocumentDaoContractTest;

/**
 * Holds {@link InMemoryDocumentDao} to {@link DocumentDao}'s contract. Every case is the contract's:
 * the in-memory store has no behaviour of its own to test.
 */
public class InMemoryDocumentDaoTest extends DocumentDaoContractTest {

    @Override
    protected DocumentDao newStore() {
        return new InMemoryDocumentDao();
    }
}
