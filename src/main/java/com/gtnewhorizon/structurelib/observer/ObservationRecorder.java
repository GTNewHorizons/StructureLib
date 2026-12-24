package com.gtnewhorizon.structurelib.observer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Records the cells a structure check reads, for the observer to watch. Structure walks record each visited cell with
 * its visiting elements. Cells read by other means are added through {@link #addCell} or {@link #addBox}.
 * <p>
 * A recorder is active on the server thread while {@link LegacyStructureRecord#runCheck} or
 * {@link LegacyStructureRecord#recordAppend} runs, and every structure walk in its world records into it. A check of
 * another structure made from inside a check runs through {@link #suspended}, keeping its cells out of the outer
 * structure's record.
 */
public final class ObservationRecorder {

    private static final ThreadLocal<ObservationRecorder> CURRENT = new ThreadLocal<>();

    private final LegacyStructureRecord record;
    final LongOpenHashSet cells = new LongOpenHashSet();
    /**
     * The element that visited each cell, or a list of them when several did.
     */
    final Long2ObjectOpenHashMap<Object> visitors = new Long2ObjectOpenHashMap<>();
    /**
     * The chunks, keyed by {@link ChunkCoordIntPair#chunkXZ2Int}, holding cells a structure walk found unloaded.
     */
    final LongOpenHashSet unloadedChunks = new LongOpenHashSet();
    /**
     * The first read of each unrecorded cell, or null unless {@link ReadTracer} is tracing.
     */
    final Long2ObjectOpenHashMap<Throwable> unrecordedReads = ReadTracer.TRACING ? new Long2ObjectOpenHashMap<>()
            : null;

    ObservationRecorder(LegacyStructureRecord record) {
        this.record = record;
    }

    /**
     * The recorder active on this thread, or null.
     */
    @Nullable
    public static ObservationRecorder current() {
        return CURRENT.get();
    }

    LegacyStructureRecord record() {
        return record;
    }

    /**
     * Runs {@code body} with no recorder active, for a check of another structure made from inside a check.
     */
    public static <T> T suspended(Supplier<T> body) {
        ObservationRecorder outer = CURRENT.get();
        CURRENT.remove();
        try {
            return body.get();
        } finally {
            if (outer != null) CURRENT.set(outer);
        }
    }

    <T> T run(Supplier<T> body) {
        ObservationRecorder outer = CURRENT.get();
        CURRENT.set(this);
        try {
            return body.get();
        } finally {
            if (outer != null) CURRENT.set(outer);
            else CURRENT.remove();
        }
    }

    /**
     * Records a cell the check reads outside a structure walk.
     */
    public void addCell(int x, int y, int z) {
        cells.add(CoordinatePacker.pack(x, y, z));
    }

    /**
     * Records every cell of the box from {@code x1 y1 z1} to {@code x2 y2 z2}, inclusive.
     */
    public void addBox(int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) addCell(x, y, z);
    }

    /**
     * Records that {@code element} visited the cell {@code x y z} of {@code world} in a structure walk.
     */
    public void visit(World world, IStructureElement<?> element, int x, int y, int z) {
        if (world != record.world()) return;
        long cell = CoordinatePacker.pack(x, y, z);
        cells.add(cell);
        Object seen = visitors.get(cell);
        if (seen == null) visitors.put(cell, element);
        else if (seen instanceof IStructureElement<?>) {
            if (seen != element) {
                List<Object> both = new ArrayList<>(2);
                both.add(seen);
                both.add(element);
                visitors.put(cell, both);
            }
        } else {
            @SuppressWarnings("unchecked")
            List<Object> several = (List<Object>) seen;
            if (!several.contains(element)) several.add(element);
        }
    }

    /**
     * Records the visit of the cell {@code x y z} in an unloaded chunk. Returns whether the cell passes, or null to
     * leave it to the walker.
     */
    @Nullable
    public Boolean visitUnloaded(World world, IStructureElement<?> element, int x, int y, int z) {
        if (world != record.world()) return null;
        visit(world, element, x, y, z);
        unloadedChunks.add(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4));
        return record.unloadedCellPasses(CoordinatePacker.pack(x, y, z));
    }
}
