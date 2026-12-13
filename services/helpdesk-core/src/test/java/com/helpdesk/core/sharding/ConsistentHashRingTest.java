package com.helpdesk.core.sharding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ConsistentHashRingTest {

    private static final int VIRTUAL_NODES = 100;

    @Test
    void routingIsDeterministicAndReproducible() {
        ConsistentHashRing first = new ConsistentHashRing(List.of("shard-0", "shard-1"), VIRTUAL_NODES);
        ConsistentHashRing second = new ConsistentHashRing(List.of("shard-0", "shard-1"), VIRTUAL_NODES);

        for (int i = 0; i < 500; i++) {
            String key = UUID.randomUUID().toString();
            assertEquals(first.route(key), second.route(key));
            assertEquals(first.route(key), first.route(key));
        }
        assertEquals(200, first.ringSize());
    }

    @Test
    void distributesKeysEvenlyAcrossTwoShards() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("shard-0", "shard-1"), VIRTUAL_NODES);
        Map<String, Integer> counts = new HashMap<>();

        int keys = 10_000;
        for (int i = 0; i < keys; i++) {
            counts.merge(ring.route("ticket-" + UUID.randomUUID()), 1, Integer::sum);
        }

        double shard0 = counts.getOrDefault("shard-0", 0) / (double) keys;
        double shard1 = counts.getOrDefault("shard-1", 0) / (double) keys;
        assertTrue(shard0 > 0.40 && shard0 < 0.60, "shard-0 share=" + shard0);
        assertTrue(shard1 > 0.40 && shard1 < 0.60, "shard-1 share=" + shard1);
    }

    @Test
    void addingThirdShardMovesFarFewerKeysThanModuloHashing() {
        List<String> keys = IntStream.range(0, 10_000)
            .mapToObj(i -> UUID.randomUUID().toString())
            .toList();

        double ringMovement = movement(
            keys,
            new ConsistentHashRing(List.of("shard-0", "shard-1"), VIRTUAL_NODES),
            new ConsistentHashRing(List.of("shard-0", "shard-1", "shard-2"), VIRTUAL_NODES)
        );
        double moduloMovement = moduloMovement(keys, 2, 3);

        assertTrue(ringMovement > 0.20 && ringMovement < 0.45, "ring movement=" + ringMovement);
        assertTrue(ringMovement < moduloMovement, "ring=" + ringMovement + " modulo=" + moduloMovement);
    }

    private double movement(
        List<String> keys,
        ConsistentHashRing before,
        ConsistentHashRing after
    ) {
        long moved = keys.stream()
            .filter(key -> !before.route(key).equals(after.route(key)))
            .count();
        return moved / (double) keys.size();
    }

    private double moduloMovement(List<String> keys, int before, int after) {
        long moved = keys.stream()
            .filter(key -> ConsistentHashRing.hash(key) % before != ConsistentHashRing.hash(key) % after)
            .count();
        return moved / (double) keys.size();
    }
}
