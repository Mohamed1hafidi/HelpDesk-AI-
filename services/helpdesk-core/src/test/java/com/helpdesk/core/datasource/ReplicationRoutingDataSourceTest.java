package com.helpdesk.core.datasource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ReplicationRoutingDataSourceTest {

    private final ReplicationRoutingDataSource dataSource = new ReplicationRoutingDataSource();

    @AfterEach
    void clearTransactionState() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void readOnlyTransactionUsesReplica() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);

        assertEquals(ReplicationRoutingDataSource.REPLICA, dataSource.determineCurrentLookupKey());
    }

    @Test
    void readWriteTransactionUsesPrimary() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);

        assertEquals(ReplicationRoutingDataSource.PRIMARY, dataSource.determineCurrentLookupKey());
    }
}
