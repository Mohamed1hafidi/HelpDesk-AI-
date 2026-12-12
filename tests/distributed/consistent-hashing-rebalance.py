#!/usr/bin/env python3
"""Phase 8 / concept 13.9 - consistent hashing vs modulo hashing.

Deterministic (uuid5) key set so repeated runs are comparable. Shows:
  * near-even distribution across the shards,
  * the share of keys that move when a third shard is added,
  * how consistent hashing moves far fewer keys than `hash % N`.

Usage: python tests/distributed/consistent-hashing-rebalance.py [--keys 10000] [--vnodes 100]
"""

from __future__ import annotations

import argparse
import bisect
import hashlib
import uuid
from collections import Counter

NAMESPACE = uuid.UUID("2b3f5c9e-8f4a-4c1d-9e2a-1f0b6d7c8e9a")


class ConsistentHashRing:
    """SHA-256 ring with virtual nodes; the first point clockwise owns the key."""

    def __init__(self, shards: list[str], virtual_nodes: int = 100) -> None:
        self.virtual_nodes = virtual_nodes
        self._ring: dict[int, str] = {}
        self._points: list[int] = []
        for shard in shards:
            self.add_shard(shard)

    @staticmethod
    def hash(key: str) -> int:
        return int.from_bytes(hashlib.sha256(key.encode("utf-8")).digest()[:8], "big")

    def add_shard(self, shard: str) -> None:
        for index in range(self.virtual_nodes):
            point = self.hash(f"{shard}#{index}")
            self._ring[point] = shard
            bisect.insort(self._points, point)

    def route(self, key: str) -> str:
        if not self._points:
            raise ValueError("ring is empty")
        index = bisect.bisect_left(self._points, self.hash(key))
        if index == len(self._points):
            index = 0
        return self._ring[self._points[index]]


def distribution(ring: ConsistentHashRing, keys: list[str]) -> Counter[str]:
    return Counter(ring.route(key) for key in keys)


def movement(before: ConsistentHashRing, after: ConsistentHashRing, keys: list[str]) -> float:
    moved = sum(1 for key in keys if before.route(key) != after.route(key))
    return moved / len(keys)


def modulo_movement(keys: list[str], before: int, after: int) -> float:
    moved = sum(
        1
        for key in keys
        if ConsistentHashRing.hash(key) % before != ConsistentHashRing.hash(key) % after
    )
    return moved / len(keys)


def format_distribution(counts: Counter[str], total: int) -> str:
    return ", ".join(
        f"{shard}={count} ({count / total:.1%})" for shard, count in sorted(counts.items())
    )


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--keys", type=int, default=10_000)
    parser.add_argument("--vnodes", type=int, default=100)
    args = parser.parse_args()

    keys = [str(uuid.uuid5(NAMESPACE, f"ticket-{index}")) for index in range(args.keys)]

    two = ConsistentHashRing(["shard-0", "shard-1"], args.vnodes)
    three = ConsistentHashRing(["shard-0", "shard-1", "shard-2"], args.vnodes)

    before = distribution(two, keys)
    after = distribution(three, keys)
    ring_share = movement(two, three, keys)
    modulo_share = modulo_movement(keys, 2, 3)

    print(f"keys={len(keys)} virtual_nodes={args.vnodes}")
    print(f"2 shards: {format_distribution(before, len(keys))}")
    print(f"3 shards: {format_distribution(after, len(keys))}")
    print(f"keys moved 2->3 shards (consistent hashing): {ring_share:.2%}")
    print(f"keys moved 2->3 shards (hash % N)           : {modulo_share:.2%}")
    print(f"improvement                                 : {modulo_share / ring_share:.2f}x fewer moves")

    assert max(before.values()) / len(keys) < 0.6, "distribution is too skewed"
    assert ring_share < modulo_share, "consistent hashing should move fewer keys than modulo"


if __name__ == "__main__":
    main()
