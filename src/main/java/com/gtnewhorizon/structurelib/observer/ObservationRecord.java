package com.gtnewhorizon.structurelib.observer;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * Something that observes cells of one world through its {@link StructureOverlord}, and is told after each pass which
 * of them changed. Cells are packed with {@link com.gtnewhorizon.gtnhlib.util.CoordinatePacker#pack}.
 */
public abstract class ObservationRecord {

    int id = -1;
    final LongOpenHashSet cells = new LongOpenHashSet();
    final LongArrayList changed = new LongArrayList();
    /**
     * The chunks, keyed by {@link net.minecraft.world.ChunkCoordIntPair#chunkXZ2Int}, whose load this record is told
     * of.
     */
    final LongOpenHashSet watchedChunks = new LongOpenHashSet();

    /**
     * The cells this record observes. Do not modify.
     */
    public LongSet cells() {
        return cells;
    }

    /**
     * Called at the end of a pass with the observed cells whose capture changed, or that were notified as changed
     * through {@link StructureOverlords#notifyChanged}. The list is valid only during the call. Changes this call
     * causes are seen in the next pass.
     */
    protected abstract void onCellsChanged(LongList changedCells);

    /**
     * Called at the end of a pass after a chunk this record watches through {@link StructureOverlord#watchChunkLoads}
     * has loaded.
     */
    protected void onWatchedChunkLoaded() {}
}
