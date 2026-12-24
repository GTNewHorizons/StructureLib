package com.gtnewhorizon.structurelib.observer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.world.ChunkCoordIntPair;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureLib;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * Watches the cells that structures in one world depend on, and tells the records observing them when they change.
 * <p>
 * Cells are indexed by section ({@link #sectionKey}), each keeping its last capture. A change notification only marks
 * an observed cell pending. At the end of the server tick, {@link #runPass} captures each pending cell once and tells
 * each record which of its cells changed. Notifications from other threads, and those made during a pass, including
 * from the records' callbacks, join the next pass. Loading a chunk marks all of its observed cells pending, since a
 * chunk read from disk sets its blocks without notifications.
 * <p>
 * Created per observed world by {@link StructureOverlords}. Apart from the notification methods, use only from the
 * thread that created it, the server thread.
 */
public final class StructureOverlord {

    private final CellSource source;
    private final Thread owner;
    private final Long2ObjectOpenHashMap<ObservedSection> sections = new Long2ObjectOpenHashMap<>();
    /**
     * The section y of each observed section, keyed by {@link ChunkCoordIntPair#chunkXZ2Int} of its chunk.
     */
    private final Long2ObjectOpenHashMap<IntOpenHashSet> chunkSections = new Long2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<ObservationRecord> records = new Int2ObjectOpenHashMap<>();
    /**
     * {@code { id }} for each record, shared by every cell that record alone observes.
     */
    private final Int2ObjectOpenHashMap<int[]> alone = new Int2ObjectOpenHashMap<>();
    private int nextRecordId;
    private LongOpenHashSet pending = new LongOpenHashSet(), dirty = new LongOpenHashSet();
    private LongOpenHashSet forced = new LongOpenHashSet(), dirtyForced = new LongOpenHashSet();
    private final LongOpenHashSet changedAtUnload = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<ReferenceOpenHashSet<ObservationRecord>> chunkWatchers = new Long2ObjectOpenHashMap<>();
    private final ReferenceLinkedOpenHashSet<ObservationRecord> chunkLoadedFor = new ReferenceLinkedOpenHashSet<>();
    private final ConcurrentLinkedQueue<Long> offThreadCells = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Long> offThreadForced = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Long> offThreadSections = new ConcurrentLinkedQueue<>();
    private final CellState scratch = new CellState();
    private final List<ObservationRecord> touched = new ArrayList<>();
    private int observedCells;
    private int currentTick;
    private int auditCycleTicks = 1200;
    private LongArrayList auditSections = new LongArrayList();
    private int auditSection, auditCellIndex, auditCycleStart;
    private final ObserverStats stats = new ObserverStats();
    private long sequence;

    StructureOverlord(CellSource source, int tick) {
        this.source = source;
        this.currentTick = tick;
        this.owner = Thread.currentThread();
    }

    /**
     * The key of the section holding the cell {@code x y z}, rounding toward negative infinity as Minecraft's section
     * indexing does.
     */
    public static long sectionKey(int x, int y, int z) {
        return CoordinatePacker.pack(x >> 4, y >> 4, z >> 4);
    }

    public int observedCells() {
        return observedCells;
    }

    public int recordCount() {
        return records.size();
    }

    public ObserverStats stats() {
        return stats;
    }

    /**
     * Sets the block audit to read every observed cell once per {@code cycleTicks}.
     */
    public void configureAudit(int cycleTicks) {
        auditCycleTicks = Math.max(1, cycleTicks);
    }

    /**
     * Adds {@code cells} to the cells {@code record} observes. Cells never seen before are captured now if their chunk
     * is loaded.
     */
    public void observe(ObservationRecord record, LongCollection cells) {
        if (record.id < 0) {
            record.id = nextRecordId++;
            records.put(record.id, record);
        }
        Long2ObjectOpenHashMap<LongArrayList> bySection = new Long2ObjectOpenHashMap<>();
        for (LongIterator it = cells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            if (!record.cells.add(cell)) continue;
            int x = CoordinatePacker.unpackX(cell), y = CoordinatePacker.unpackY(cell),
                    z = CoordinatePacker.unpackZ(cell);
            bySection.computeIfAbsent(sectionKey(x, y, z), k -> new LongArrayList()).add(cell);
        }
        for (Long2ObjectMap.Entry<LongArrayList> e : bySection.long2ObjectEntrySet()) {
            ObservedSection section = sections.computeIfAbsent(e.getLongKey(), this::addSection);
            int before = section.size();
            LongArrayList sectionCells = e.getValue();
            short[] local = new short[sectionCells.size()];
            for (int i = 0; i < local.length; i++) {
                long cell = sectionCells.getLong(i);
                local[i] = ObservedSection.localIndex(
                        CoordinatePacker.unpackX(cell),
                        CoordinatePacker.unpackY(cell),
                        CoordinatePacker.unpackZ(cell));
            }
            Arrays.sort(local);
            section.add(record.id, local, alone.computeIfAbsent(record.id, id -> new int[] { id }));
            observedCells += section.size() - before;
            for (int i = 0; i < sectionCells.size(); i++) {
                long cell = sectionCells.getLong(i);
                int at = section.find(localOf(cell));
                if (section.sequenceAt(at) == ObservedSection.NEVER && read(cell))
                    section.store(at, scratch, ++sequence, currentTick);
            }
        }
    }

    /**
     * Stops {@code record} observing {@code cells}, keeping its other cells.
     */
    public void unobserve(ObservationRecord record, LongCollection cells) {
        if (record.id < 0) return;
        Long2ObjectOpenHashMap<LongArrayList> bySection = new Long2ObjectOpenHashMap<>();
        for (LongIterator it = cells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            if (!record.cells.remove(cell)) continue;
            bySection.computeIfAbsent(
                    sectionKey(
                            CoordinatePacker.unpackX(cell),
                            CoordinatePacker.unpackY(cell),
                            CoordinatePacker.unpackZ(cell)),
                    k -> new LongArrayList()).add(cell);
        }
        for (Long2ObjectMap.Entry<LongArrayList> e : bySection.long2ObjectEntrySet()) {
            ObservedSection section = sections.get(e.getLongKey());
            if (section == null) continue;
            LongArrayList sectionCells = e.getValue();
            short[] local = new short[sectionCells.size()];
            for (int i = 0; i < local.length; i++) local[i] = localOf(sectionCells.getLong(i));
            Arrays.sort(local);
            int before = section.size();
            if (section.remove(record.id, local)) removeSection(e.getLongKey());
            observedCells -= before - section.size();
        }
    }

    /**
     * Writes the stored capture of the observed cell {@code cell} into {@code out}, or returns false if it is not
     * observed or was never captured.
     */
    public boolean storedCapture(long cell, CellState out) {
        ObservedSection section = sectionOf(cell);
        if (section == null) return false;
        int i = section.find(localOf(cell));
        if (i < 0 || section.sequenceAt(i) == ObservedSection.NEVER) return false;
        section.load(i, out);
        return true;
    }

    /**
     * The sequence number of the stored capture of {@code cell}, or a negative number if it is not observed or was
     * never captured. Every stored capture gets the next number, so a number higher than an earlier {@link #sequence()}
     * means the cell has changed since then.
     */
    public long sequenceOf(long cell) {
        ObservedSection section = sectionOf(cell);
        if (section == null) return ObservedSection.NEVER;
        int i = section.find(localOf(cell));
        return i < 0 ? ObservedSection.NEVER : section.sequenceAt(i);
    }

    /**
     * The sequence number of the latest stored capture.
     */
    public long sequence() {
        return sequence;
    }

    /**
     * The tick of the last pass, or of the pass now running.
     */
    public int currentTick() {
        return currentTick;
    }

    /**
     * The records observing cells of this world.
     */
    List<ObservationRecord> records() {
        return new ArrayList<>(records.values());
    }

    /**
     * Tells {@code record} when one of {@code chunks}, keyed by {@link ChunkCoordIntPair#chunkXZ2Int}, loads. Replaces
     * the record's previously watched chunks, dropping any of their loads not yet told.
     */
    public void watchChunkLoads(ObservationRecord record, LongCollection chunks) {
        unwatchChunkLoads(record);
        for (LongIterator it = chunks.iterator(); it.hasNext();) {
            long chunk = it.nextLong();
            record.watchedChunks.add(chunk);
            chunkWatchers.computeIfAbsent(chunk, k -> new ReferenceOpenHashSet<>()).add(record);
        }
    }

    private void unwatchChunkLoads(ObservationRecord record) {
        chunkLoadedFor.remove(record);
        for (LongIterator it = record.watchedChunks.iterator(); it.hasNext();) {
            long chunk = it.nextLong();
            ReferenceOpenHashSet<ObservationRecord> watchers = chunkWatchers.get(chunk);
            if (watchers != null && watchers.remove(record) && watchers.isEmpty()) chunkWatchers.remove(chunk);
        }
        record.watchedChunks.clear();
    }

    /**
     * Stops {@code record} observing any cell or watching any chunk.
     */
    public void stopObserving(ObservationRecord record) {
        unwatchChunkLoads(record);
        if (record.id < 0) return;
        LongOpenHashSet sectionKeys = new LongOpenHashSet();
        for (LongIterator it = record.cells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            sectionKeys.add(
                    sectionKey(
                            CoordinatePacker.unpackX(cell),
                            CoordinatePacker.unpackY(cell),
                            CoordinatePacker.unpackZ(cell)));
        }
        for (LongIterator it = sectionKeys.iterator(); it.hasNext();) {
            long key = it.nextLong();
            ObservedSection section = sections.get(key);
            if (section == null) continue;
            int before = section.size();
            if (section.remove(record.id, null)) removeSection(key);
            observedCells -= before - section.size();
        }
        records.remove(record.id);
        alone.remove(record.id);
        record.cells.clear();
        record.changed.clear();
        record.id = -1;
    }

    /**
     * Marks the cell {@code x y z} pending if it is observed. The block-change hot path.
     */
    public void onCellChanged(int x, int y, int z) {
        if (Thread.currentThread() != owner) {
            offThreadCells.add(CoordinatePacker.pack(x, y, z));
            return;
        }
        if (isObserved(x, y, z)) pending.add(CoordinatePacker.pack(x, y, z));
    }

    /**
     * Marks the cell {@code x y z} changed if it is observed, even if its capture turns out the same, for state of a
     * tile entity the capture does not carry.
     */
    public void notifyChanged(int x, int y, int z) {
        long cell = CoordinatePacker.pack(x, y, z);
        if (Thread.currentThread() != owner) {
            offThreadForced.add(cell);
            return;
        }
        if (!isObserved(x, y, z)) return;
        pending.add(cell);
        forced.add(cell);
    }

    /**
     * Marks every observed cell of the section {@code cx cy cz} pending, for code that writes a section's storage
     * directly.
     */
    public void notifySectionChanged(int cx, int cy, int cz) {
        long key = CoordinatePacker.pack(cx, cy, cz);
        if (Thread.currentThread() != owner) {
            offThreadSections.add(key);
            return;
        }
        markSection(key, pending);
    }

    /**
     * Marks every observed cell of the chunk {@code cx cz} pending, and queues the records watching the chunk to be
     * told of its load.
     */
    public void onChunkLoaded(int cx, int cz) {
        long chunk = ChunkCoordIntPair.chunkXZ2Int(cx, cz);
        IntOpenHashSet observed = chunkSections.get(chunk);
        if (observed != null)
            for (IntIterator it = observed.iterator(); it.hasNext();) onSectionLoaded(cx, it.nextInt(), cz);
        ReferenceOpenHashSet<ObservationRecord> watchers = chunkWatchers.remove(chunk);
        if (watchers == null) return;
        for (ObservationRecord record : watchers) {
            record.watchedChunks.remove(chunk);
            chunkLoadedFor.add(record);
        }
    }

    /**
     * Captures every observed cell of the chunk {@code cx cz} as it is saved. The chunk must still be loaded.
     * Differences are reported in the next pass.
     */
    public void onChunkUnloading(int cx, int cz) {
        IntOpenHashSet observed = chunkSections.get(ChunkCoordIntPair.chunkXZ2Int(cx, cz));
        if (observed != null)
            for (IntIterator it = observed.iterator(); it.hasNext();) onSectionUnloading(cx, it.nextInt(), cz);
    }

    /**
     * Marks every observed cell of the section {@code cx cy cz} pending.
     */
    private void onSectionLoaded(int cx, int cy, int cz) {
        markSection(CoordinatePacker.pack(cx, cy, cz), pending);
    }

    /**
     * Captures every observed cell of the section {@code cx cy cz}. The section must still be loaded.
     */
    private void onSectionUnloading(int cx, int cy, int cz) {
        ObservedSection section = sections.get(CoordinatePacker.pack(cx, cy, cz));
        if (section == null) return;
        for (int i = 0; i < section.size(); i++) {
            long cell = cellOf(cx, cy, cz, section.localAt(i));
            if (read(cell) && section.differs(i, scratch)) {
                section.store(i, scratch, ++sequence, currentTick);
                changedAtUnload.add(cell);
            }
        }
    }

    private ObservedSection addSection(long key) {
        long chunk = ChunkCoordIntPair.chunkXZ2Int(CoordinatePacker.unpackX(key), CoordinatePacker.unpackZ(key));
        chunkSections.computeIfAbsent(chunk, k -> new IntOpenHashSet()).add(CoordinatePacker.unpackY(key));
        return new ObservedSection();
    }

    private void removeSection(long key) {
        sections.remove(key);
        long chunk = ChunkCoordIntPair.chunkXZ2Int(CoordinatePacker.unpackX(key), CoordinatePacker.unpackZ(key));
        IntOpenHashSet observed = chunkSections.get(chunk);
        if (observed != null && observed.remove(CoordinatePacker.unpackY(key)) && observed.isEmpty())
            chunkSections.remove(chunk);
    }

    /**
     * Runs {@link #runPass(int, long)} with no limit on the block audit's time.
     */
    public void runPass(int tick) {
        runPass(tick, Long.MAX_VALUE);
    }

    /**
     * Captures the pending cells, runs the block audit within {@code auditBudgetNanos}, updates the stored captures,
     * and tells each record which of its cells changed. Returns the nanoseconds spent on the block audit.
     *
     * @param tick the server tick, stored as the time of each capture
     */
    public long runPass(int tick, long auditBudgetNanos) {
        long start = System.nanoTime();
        currentTick = tick;
        drainOffThread();
        LongOpenHashSet passCells = pending, passForced = forced;
        pending = dirty;
        forced = dirtyForced;
        dirty = passCells;
        dirtyForced = passForced;
        for (LongIterator it = passCells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            capture(cell, passForced.contains(cell));
        }
        passCells.clear();
        passForced.clear();
        long auditStart = System.nanoTime();
        audit(auditBudgetNanos);
        long auditNanos = System.nanoTime() - auditStart;
        for (LongIterator it = changedAtUnload.iterator(); it.hasNext();) markChanged(it.nextLong());
        changedAtUnload.clear();
        for (ObservationRecord record : touched) {
            if (record.id < 0) continue;
            try {
                record.onCellsChanged(record.changed);
            } catch (RuntimeException e) {
                StructureLib.LOGGER.error("A structure observer failed to handle changed cells", e);
            }
            record.changed.clear();
        }
        touched.clear();
        if (!chunkLoadedFor.isEmpty()) {
            ObservationRecord[] loaded = chunkLoadedFor.toArray(new ObservationRecord[0]);
            chunkLoadedFor.clear();
            for (ObservationRecord record : loaded) {
                try {
                    record.onWatchedChunkLoaded();
                } catch (RuntimeException e) {
                    StructureLib.LOGGER.error("A structure observer failed to handle a chunk load", e);
                }
            }
        }
        stats.pass(System.nanoTime() - start);
        return auditNanos;
    }

    /**
     * Captures the next share of the observed cells, round-robin over sections in key order, so every observed cell in
     * a loaded chunk is read once per audit cycle. The share is the observed cell count divided by the cycle's ticks,
     * cut short when {@code budgetNanos} is spent.
     */
    private void audit(long budgetNanos) {
        if (observedCells == 0) return;
        int quota = (observedCells + auditCycleTicks - 1) / auditCycleTicks;
        long start = System.nanoTime();
        stats.auditTicks++;
        for (int done = 0; done < quota;) {
            if (auditSection >= auditSections.size()) {
                startAuditCycle();
                if (auditSections.isEmpty()) return;
            }
            long key = auditSections.getLong(auditSection);
            ObservedSection section = sections.get(key);
            if (section == null || auditCellIndex >= section.size()) {
                auditSection++;
                auditCellIndex = 0;
                continue;
            }
            int i = auditCellIndex++;
            auditCell(
                    section,
                    i,
                    cellOf(
                            CoordinatePacker.unpackX(key),
                            CoordinatePacker.unpackY(key),
                            CoordinatePacker.unpackZ(key),
                            section.localAt(i)));
            done++;
            stats.auditedCells++;
            if ((done & 15) == 0 && System.nanoTime() - start > budgetNanos) {
                stats.auditCappedTicks++;
                return;
            }
        }
    }

    private void startAuditCycle() {
        if (!auditSections.isEmpty()) {
            stats.auditCycles++;
            stats.lastCycleTicks = currentTick - auditCycleStart;
        }
        auditSections = new LongArrayList(sections.keySet());
        LongArrays.quickSort(auditSections.elements(), 0, auditSections.size());
        auditSection = 0;
        auditCellIndex = 0;
        auditCycleStart = currentTick;
    }

    private void auditCell(ObservedSection section, int i, long cell) {
        if (!read(cell)) return;
        if (!section.differs(i, scratch)) {
            section.seen(i, currentTick);
            return;
        }
        stats.auditDifference(scratch.block(), currentTick - section.lastSeenAt(i));
        section.store(i, scratch, ++sequence, currentTick);
        stats.changedCells++;
        markChanged(cell);
    }

    private void capture(long cell, boolean forced) {
        ObservedSection section = sectionOf(cell);
        if (section == null) return;
        int i = section.find(localOf(cell));
        if (i < 0 || !read(cell)) return;
        boolean differs = section.differs(i, scratch);
        if (differs) section.store(i, scratch, ++sequence, currentTick);
        else section.seen(i, currentTick);
        if (differs || forced) {
            stats.changedCells++;
            markChanged(cell);
        }
    }

    private void markChanged(long cell) {
        ObservedSection section = sectionOf(cell);
        if (section == null) return;
        int i = section.find(localOf(cell));
        if (i < 0) return;
        for (int id : section.observersAt(i)) {
            ObservationRecord record = records.get(id);
            if (record == null) continue;
            if (record.changed.isEmpty()) touched.add(record);
            record.changed.add(cell);
        }
    }

    private void drainOffThread() {
        for (Long cell; (cell = offThreadCells.poll()) != null;) {
            int x = CoordinatePacker.unpackX(cell), y = CoordinatePacker.unpackY(cell),
                    z = CoordinatePacker.unpackZ(cell);
            if (isObserved(x, y, z)) pending.add((long) cell);
        }
        for (Long cell; (cell = offThreadForced.poll()) != null;) {
            int x = CoordinatePacker.unpackX(cell), y = CoordinatePacker.unpackY(cell),
                    z = CoordinatePacker.unpackZ(cell);
            if (isObserved(x, y, z)) {
                pending.add((long) cell);
                forced.add((long) cell);
            }
        }
        for (Long key; (key = offThreadSections.poll()) != null;) markSection(key, pending);
    }

    private boolean isObserved(int x, int y, int z) {
        ObservedSection section = sections.get(sectionKey(x, y, z));
        return section != null && section.find(ObservedSection.localIndex(x, y, z)) >= 0;
    }

    private void markSection(long key, LongOpenHashSet into) {
        ObservedSection section = sections.get(key);
        if (section == null) return;
        int cx = CoordinatePacker.unpackX(key), cy = CoordinatePacker.unpackY(key), cz = CoordinatePacker.unpackZ(key);
        for (int i = 0; i < section.size(); i++) into.add(cellOf(cx, cy, cz, section.localAt(i)));
    }

    private ObservedSection sectionOf(long cell) {
        return sections.get(
                sectionKey(
                        CoordinatePacker.unpackX(cell),
                        CoordinatePacker.unpackY(cell),
                        CoordinatePacker.unpackZ(cell)));
    }

    private static short localOf(long cell) {
        return ObservedSection.localIndex(
                CoordinatePacker.unpackX(cell),
                CoordinatePacker.unpackY(cell),
                CoordinatePacker.unpackZ(cell));
    }

    private static long cellOf(int cx, int cy, int cz, short local) {
        return CoordinatePacker.pack(
                cx << 4 | ObservedSection.localX(local),
                cy << 4 | ObservedSection.localY(local),
                cz << 4 | ObservedSection.localZ(local));
    }

    private boolean read(long cell) {
        return source.read(
                CoordinatePacker.unpackX(cell),
                CoordinatePacker.unpackY(cell),
                CoordinatePacker.unpackZ(cell),
                scratch);
    }
}
