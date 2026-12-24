package com.gtnewhorizon.structurelib.observer;

import java.util.List;
import java.util.function.BooleanSupplier;

import javax.annotation.Nullable;

import net.minecraft.world.World;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.structure.ICellMatcher;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;

/**
 * The observation of one controller whose structure is validated by its own full check.
 * <p>
 * Each check runs under an {@link ObservationRecorder}, and the record then observes exactly the cells read by the
 * check. A change to one of them requests a new check, unless the cell holds no tile entity and every element that
 * visited it has a matcher that keeps its key there. A change to a cell read outside a structure walk always requests a
 * check. A formed structure keeps running until its check, which falls due a grace period after the first change. An
 * unformed structure is checked a short delay after the latest change, capped from the first change. The
 * {@link StructureCoordinator} runs due checks through the controller.
 * <p>
 * After a passing check, a recorded cell in an unloaded chunk counts as matching if its stored capture is unchanged,
 * and goes to {@link com.gtnewhorizon.structurelib.structure.IStructureWalker#unloadedCellChanged} otherwise. The
 * element does not run for a cell that counts as matching, so its side effects, such as adding a hatch, are missing.
 * The check is requested again when one of those chunks loads. If the last check failed, unloaded cells are left to the
 * walker.
 */
public final class LegacyStructureRecord extends ObservationRecord {

    static final int NONE = -1;
    private static final int OPAQUE = Integer.MIN_VALUE;

    private final StructureOverlord overlord;
    private final StructureCoordinator coordinator;
    private final World world;
    private final int x, y, z;
    private final ILegacyStructureController controller;
    private final Long2ObjectOpenHashMap<IStructureElement<?>> soleVisitor = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap soleKey = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<SharedCell> sharedCells = new Long2ObjectOpenHashMap<>();
    private final CellState scratch = new CellState();
    private boolean valid;
    private long passSequence = NONE;
    private int firstRequest = NONE, dueTick = NONE;
    private boolean removed;
    private long checksRun;
    private boolean checking, requestedWhileChecking;

    /**
     * Holds the several elements that visited one cell, and the key each one's matcher gave there. Keys are null if any
     * element has no key.
     */
    @Desugar
    private record SharedCell(IStructureElement<?>[] elements, @Nullable int[] keys) {}

    LegacyStructureRecord(StructureOverlord overlord, StructureCoordinator coordinator, @Nullable World world, int x,
            int y, int z, ILegacyStructureController controller) {
        this.overlord = overlord;
        this.coordinator = coordinator;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.controller = controller;
        soleKey.defaultReturnValue(OPAQUE);
    }

    World world() {
        return world;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    ILegacyStructureController controller() {
        return controller;
    }

    /**
     * Whether the last check passed.
     */
    public boolean isValid() {
        return valid;
    }

    public boolean isRemoved() {
        return removed;
    }

    /**
     * The number of full checks run through {@link #runCheck}.
     */
    public long checksRun() {
        return checksRun;
    }

    /**
     * Runs the full check {@code check} under a recorder and observes exactly the cells read by the check. Returns the
     * check's result.
     */
    public boolean runCheck(BooleanSupplier check) {
        ObservationRecorder recorder = new ObservationRecorder(this);
        checking = true;
        boolean result;
        try {
            result = recorder.run(check::getAsBoolean);
        } finally {
            checking = false;
        }
        if (ReadTracer.TRACING) ReadTracer.report(this, recorder);
        checksRun++;
        if (removed) return result;
        LongArrayList dropped = new LongArrayList();
        for (LongIterator it = cells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            if (!recorder.cells.contains(cell)) dropped.add(cell);
        }
        overlord.unobserve(this, dropped);
        overlord.observe(this, recorder.cells);
        soleVisitor.clear();
        soleKey.clear();
        sharedCells.clear();
        remember(recorder, true);
        overlord.watchChunkLoads(this, recorder.unloadedChunks);
        valid = result;
        passSequence = result ? overlord.sequence() : NONE;
        clearRequest();
        coordinator.cancel(this);
        if (requestedWhileChecking) {
            requestedWhileChecking = false;
            requestCheck(overlord.currentTick());
        }
        return result;
    }

    /**
     * Runs {@code body}, a partial check made outside the full check, under a recorder. Adds the cells read by
     * {@code body} to the observed cells.
     */
    public void recordAppend(Runnable body) {
        ObservationRecorder recorder = new ObservationRecorder(this);
        recorder.run(() -> {
            body.run();
            return null;
        });
        if (ReadTracer.TRACING) ReadTracer.report(this, recorder);
        if (removed) return;
        overlord.observe(this, recorder.cells);
        remember(recorder, false);
    }

    /**
     * Keeps the elements that visited each recorded cell and their keys, replacing what is known of a cell only if
     * {@code replace}.
     */
    @SuppressWarnings("unchecked")
    private void remember(ObservationRecorder recorder, boolean replace) {
        for (Long2ObjectMap.Entry<Object> e : recorder.visitors.long2ObjectEntrySet()) {
            long cell = e.getLongKey();
            if (!replace && (soleVisitor.containsKey(cell) || sharedCells.containsKey(cell))) continue;
            if (e.getValue() instanceof IStructureElement<?>element) {
                soleVisitor.put(cell, element);
                soleKey.put(cell, key(cell, element));
            } else {
                IStructureElement<?>[] elements = ((List<IStructureElement<?>>) e.getValue())
                        .toArray(new IStructureElement<?>[0]);
                int[] keys = new int[elements.length];
                for (int i = 0; i < elements.length; i++) keys[i] = key(cell, elements[i]);
                boolean opaque = false;
                for (int key : keys) opaque |= key == OPAQUE;
                sharedCells.put(cell, new SharedCell(elements, opaque ? null : keys));
            }
        }
    }

    /**
     * Requests a check for a change the observer cannot see, such as a changed item in the controller. A request made
     * during this record's own check takes effect after it.
     */
    public void requestCheck() {
        requestCheck(overlord.currentTick());
    }

    void requestCheck(int now) {
        if (removed) return;
        if (checking) {
            requestedWhileChecking = true;
            return;
        }
        if (valid) {
            if (dueTick == NONE) dueTick = now + coordinator.graceTicks();
        } else {
            if (firstRequest == NONE) firstRequest = now;
            dueTick = Math.min(now + coordinator.unformedDelayTicks(), firstRequest + coordinator.unformedCapTicks());
        }
        coordinator.schedule(this);
    }

    /**
     * The tick at which the requested check is due, or a negative number if none is requested.
     */
    int dueTick() {
        return dueTick;
    }

    void clearRequest() {
        firstRequest = NONE;
        dueTick = NONE;
    }

    /**
     * Stops observing and drops any requested check. Call when the controller is removed or replaced, or its chunk
     * unloads.
     */
    public void remove() {
        removed = true;
        coordinator.cancel(this);
        overlord.stopObserving(this);
        soleVisitor.clear();
        soleKey.clear();
        sharedCells.clear();
    }

    /**
     * Whether the recorded cell {@code cell}, in an unloaded chunk, passes, or null to leave it to the walker.
     */
    @Nullable
    Boolean unloadedCellPasses(long cell) {
        if (passSequence == NONE || !cells.contains(cell)) return null;
        long sequence = overlord.sequenceOf(cell);
        return sequence >= 0 && sequence <= passSequence;
    }

    @Override
    protected void onWatchedChunkLoaded() {
        requestCheck();
    }

    @Override
    protected void onCellsChanged(LongList changedCells) {
        for (int i = 0; i < changedCells.size(); i++) {
            if (affectsCheck(changedCells.getLong(i))) {
                requestCheck();
                return;
            }
        }
    }

    private boolean affectsCheck(long cell) {
        if (!overlord.storedCapture(cell, scratch) || scratch.block().hasTileEntity(scratch.meta())) return true;
        IStructureElement<?> sole = soleVisitor.get(cell);
        if (sole != null) return !keeps(sole, soleKey.get(cell));
        SharedCell shared = sharedCells.get(cell);
        if (shared == null || shared.keys == null) return true;
        for (int i = 0; i < shared.elements.length; i++) if (!keeps(shared.elements[i], shared.keys[i])) return true;
        return false;
    }

    /**
     * Whether {@code element} still matches the cell loaded in {@link #scratch} with {@code key}, its key from the last
     * check. False if that key is {@link #OPAQUE}.
     */
    private boolean keeps(IStructureElement<?> element, int key) {
        if (key == OPAQUE) return false;
        ICellMatcher matcher = element.matcher();
        return matcher != null && matcher.match(scratch, 0) == key;
    }

    private int key(long cell, IStructureElement<?> element) {
        ICellMatcher matcher = element.matcher();
        if (matcher == null || matcher.hasProbe() || !overlord.storedCapture(cell, scratch)) return OPAQUE;
        return matcher.match(scratch, 0);
    }
}
