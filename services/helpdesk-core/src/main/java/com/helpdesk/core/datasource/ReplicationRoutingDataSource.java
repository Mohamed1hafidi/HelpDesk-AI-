package com.helpdesk.core.datasource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Routes connections to the primary or the read replica based on the current
 * transaction's read-only flag (concept 13.7).
 *
 * <p>Wrap this data source in a {@link org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy}
 * so the connection is acquired only after {@code @Transactional(readOnly = true)} has set the flag.</p>
 */
public class ReplicationRoutingDataSource extends AbstractRoutingDataSource {

    public static final String PRIMARY = "primary";
    public static final String REPLICA = "replica";

    @Override
    protected Object determineCurrentLookupKey() {
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? REPLICA : PRIMARY;
    }
}
