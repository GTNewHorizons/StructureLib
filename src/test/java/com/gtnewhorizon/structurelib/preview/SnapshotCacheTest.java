package com.gtnewhorizon.structurelib.preview;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

class SnapshotCacheTest {

    private static SnapshotCache.Key key(int id) {
        return new SnapshotCache.Key(null, null, id, null, null);
    }

    private static Optional<StructureSnapshot> snapshot(int sections) {
        Long2ObjectMap<StructurePreviewWorld.Section> map = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < sections; i++) map.put(i, new StructurePreviewWorld.Section());
        return Optional.of(
                new StructureSnapshot(
                        map,
                        new Long2ObjectOpenHashMap<>(),
                        new Long2ObjectOpenHashMap<>(),
                        new Long2ObjectOpenHashMap<>(),
                        StructureSnapshot.Outcome.COMPLETE,
                        new int[6]));
    }

    @Test
    void evictsLeastRecentlyUsedOverEntryLimit() {
        SnapshotCache cache = new SnapshotCache();
        cache.put(key(1), snapshot(1), 2, Long.MAX_VALUE);
        cache.put(key(2), snapshot(1), 2, Long.MAX_VALUE);
        cache.get(key(1));
        cache.put(key(3), snapshot(1), 2, Long.MAX_VALUE);
        assertNotNull(cache.get(key(1)));
        assertNull(cache.get(key(2)));
        assertNotNull(cache.get(key(3)));
    }

    @Test
    void evictsOverByteLimitButKeepsInsertedEntry() {
        long limit = 3 * snapshot(1).get().estimatedBytes();
        SnapshotCache cache = new SnapshotCache();
        cache.put(key(1), snapshot(1), 10, limit);
        cache.put(key(2), snapshot(1), 10, limit);
        cache.put(key(3), snapshot(2), 10, limit);
        assertNull(cache.get(key(1)));
        assertNotNull(cache.get(key(2)));
        assertNotNull(cache.get(key(3)));
        cache.put(key(4), snapshot(5), 10, limit);
        assertNull(cache.get(key(2)));
        assertNull(cache.get(key(3)));
        assertNotNull(cache.get(key(4)));
    }
}
