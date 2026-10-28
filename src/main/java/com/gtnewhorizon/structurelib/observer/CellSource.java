package com.gtnewhorizon.structurelib.observer;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

/**
 * Where an overlord reads cells from.
 */
interface CellSource {

    /**
     * Captures the cell {@code x y z} into {@code out}, or returns false without reading it if its chunk is not loaded.
     */
    boolean read(int x, int y, int z, CellState out);

    /**
     * Reads the loaded chunks of {@code world}, never loading one.
     */
    static CellSource of(WorldServer world) {
        ChunkProviderServer provider = world.theChunkProviderServer;
        return (x, y, z, out) -> {
            Chunk chunk = (Chunk) provider.loadedChunkHashMap
                    .getValueByKey(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4));
            if (chunk == null) return false;
            CellCapture.capture(chunk, x, y, z, out);
            return true;
        };
    }
}
