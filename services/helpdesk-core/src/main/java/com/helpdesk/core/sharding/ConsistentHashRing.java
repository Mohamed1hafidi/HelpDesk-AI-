package com.helpdesk.core.sharding;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Consistent-hash ring with virtual nodes (concept 13.9).
 *
 * <p>Each physical shard is placed on the ring {@code virtualNodes} times using
 * {@code SHA-256(shard#i)}. A key is routed to the first shard clockwise from
 * {@code SHA-256(key)}, which keeps most keys stable when shards are added or removed.</p>
 */
public final class ConsistentHashRing {

    public static final int DEFAULT_VIRTUAL_NODES = 100;

    private final List<String> shards;
    private final int virtualNodes;
    private final TreeMap<Long, String> ring = new TreeMap<>();

    public ConsistentHashRing(Collection<String> shards, int virtualNodes) {
        if (shards == null || shards.isEmpty()) {
            throw new IllegalArgumentException("At least one shard is required");
        }
        if (virtualNodes <= 0) {
            throw new IllegalArgumentException("virtualNodes must be > 0");
        }
        this.shards = List.copyOf(shards);
        this.virtualNodes = virtualNodes;
        for (String shard : this.shards) {
            for (int i = 0; i < virtualNodes; i++) {
                ring.put(hash(shard + "#" + i), shard);
            }
        }
    }

    public String route(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Routing key must not be blank");
        }
        Map.Entry<Long, String> entry = ring.ceilingEntry(hash(key));
        if (entry == null) {
            entry = ring.firstEntry();
        }
        return entry.getValue();
    }

    public List<String> shards() {
        return shards;
    }

    public int virtualNodes() {
        return virtualNodes;
    }

    public int ringSize() {
        return ring.size();
    }

    public static long hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest, 0, Long.BYTES).getLong() & Long.MAX_VALUE;
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
