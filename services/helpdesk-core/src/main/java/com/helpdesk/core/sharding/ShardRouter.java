package com.helpdesk.core.sharding;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Routes ticket-scoped data (history, AI executions) to a shard by ticket id.
 */
public class ShardRouter {

    private final ConsistentHashRing ring;

    public ShardRouter(Collection<String> shards, int virtualNodes) {
        this.ring = new ConsistentHashRing(shards, virtualNodes);
    }

    public String route(UUID ticketId) {
        return ring.route(ticketId.toString());
    }

    public String routeKey(String key) {
        return ring.route(key);
    }

    public List<String> shards() {
        return ring.shards();
    }

    public int virtualNodes() {
        return ring.virtualNodes();
    }
}
