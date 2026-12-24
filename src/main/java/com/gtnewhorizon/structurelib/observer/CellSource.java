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
     * Reads the loaded chunks of {@code world}, never loading one. Cells above or below the world's height are air.
     */
    static CellSource of(WorldServer world) {
        ChunkProviderServer provider = world.theChunkProviderServer;
        int height = world.getHeight();
        return (x, y, z, out) -> {
            if (y < 0 || y >= height) {
                out.setAir();
                return true;
            }
            Chunk chunk = (Chunk) provider.loadedChunkHashMap
                    .getValueByKey(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4));
            if (chunk == null) return false;
            CellCapture.capture(chunk, x, y, z, out);
            return true;
        };
    }
}
