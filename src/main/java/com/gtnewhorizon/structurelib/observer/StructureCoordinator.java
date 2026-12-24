package com.gtnewhorizon.structurelib.observer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.gtnewhorizon.structurelib.StructureLib;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * Runs the requested structure checks of every observed world when they fall due, within a time budget per tick.
 * <p>
 * Checks of formed structures run before those of unformed ones, and within each group the longest-waiting first, so a
 * check deferred by the budget runs ahead of later ones in the next tick. At least one check runs per tick.
 */
public final class StructureCoordinator {

    private static final Comparator<LegacyStructureRecord> ORDER = Comparator
            .comparing((LegacyStructureRecord record) -> !record.isValid())
            .thenComparingInt(LegacyStructureRecord::dueTick);

    private final int graceTicks, unformedDelayTicks, unformedCapTicks;
    private final long budgetNanos;
    private final ReferenceOpenHashSet<LegacyStructureRecord> scheduled = new ReferenceOpenHashSet<>();
    private final List<LegacyStructureRecord> due = new ArrayList<>();
    private long checksRun, checkNanos, maxCheckNanos;

    /**
     * @param graceTicks         ticks from the first change to the check of a formed structure
     * @param unformedDelayTicks ticks from the latest change to the check of an unformed structure
     * @param unformedCapTicks   the most ticks from the first change to the check of an unformed structure
     * @param budgetNanos        time per tick for checks. The first due check always runs.
     */
    StructureCoordinator(int graceTicks, int unformedDelayTicks, int unformedCapTicks, long budgetNanos) {
        this.graceTicks = graceTicks;
        this.unformedDelayTicks = unformedDelayTicks;
        this.unformedCapTicks = unformedCapTicks;
        this.budgetNanos = budgetNanos;
    }

    int graceTicks() {
        return graceTicks;
    }

    int unformedDelayTicks() {
        return unformedDelayTicks;
    }

    int unformedCapTicks() {
        return unformedCapTicks;
    }

    /**
     * The number of due checks handed to their controllers.
     */
    public long checksRun() {
        return checksRun;
    }

    public double averageCheckMillis() {
        return checksRun == 0 ? 0 : checkNanos / 1e6 / checksRun;
    }

    public double maxCheckMillis() {
        return maxCheckNanos / 1e6;
    }

    void schedule(LegacyStructureRecord record) {
        scheduled.add(record);
    }

    void cancel(LegacyStructureRecord record) {
        scheduled.remove(record);
    }

    /**
     * Runs the checks due at tick {@code now}.
     */
    void tick(int now) {
        for (LegacyStructureRecord record : scheduled) if (record.dueTick() <= now) due.add(record);
        if (due.isEmpty()) return;
        due.sort(ORDER);
        long start = System.nanoTime();
        for (int i = 0; i < due.size(); i++) {
            if (i > 0 && System.nanoTime() - start > budgetNanos) break;
            LegacyStructureRecord record = due.get(i);
            if (record.isRemoved()) continue;
            scheduled.remove(record);
            record.clearRequest();
            long checkStart = System.nanoTime();
            try {
                record.controller().onStructureCheckDue(record);
            } catch (RuntimeException e) {
                StructureLib.LOGGER.error(
                        "The structure check of the controller at {} {} {} failed",
                        record.x(),
                        record.y(),
                        record.z(),
                        e);
            }
            long nanos = System.nanoTime() - checkStart;
            checksRun++;
            checkNanos += nanos;
            maxCheckNanos = Math.max(maxCheckNanos, nanos);
        }
        due.clear();
    }
}
