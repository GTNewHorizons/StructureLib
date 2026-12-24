package com.gtnewhorizon.structurelib.observer;

import java.util.Map;
import java.util.TreeMap;

import net.minecraft.block.Block;

/**
 * Counters of one overlord since its world loaded, reported by {@code /structurelib stats}.
 */
public final class ObserverStats {

    /**
     * Upper bounds, in ticks, of the unseen-age buckets of audit differences; the last bucket is unbounded.
     */
    static final int[] AGE_BOUNDS = { 20, 200, 1200, 12000 };

    long passes, passNanos, maxPassNanos, changedCells;
    long auditedCells, auditDifferences, auditCappedTicks, auditTicks;
    int auditCycles, lastCycleTicks;
    final long[] differencesByAge = new long[AGE_BOUNDS.length + 1];
    final Map<String, Integer> differencesByBlock = new TreeMap<>();

    void pass(long nanos) {
        passes++;
        passNanos += nanos;
        maxPassNanos = Math.max(maxPassNanos, nanos);
    }

    void auditDifference(Block block, int age) {
        auditDifferences++;
        int bucket = 0;
        while (bucket < AGE_BOUNDS.length && age >= AGE_BOUNDS[bucket]) bucket++;
        differencesByAge[bucket]++;
        differencesByBlock.merge(String.valueOf(Block.blockRegistry.getNameForObject(block)), 1, Integer::sum);
    }

    public long passes() {
        return passes;
    }

    public double averagePassMillis() {
        return passes == 0 ? 0 : passNanos / 1e6 / passes;
    }

    public double maxPassMillis() {
        return maxPassNanos / 1e6;
    }

    /**
     * Observed cells found changed by a pass, including the block audit's finds.
     */
    public long changedCells() {
        return changedCells;
    }

    public long auditedCells() {
        return auditedCells;
    }

    /**
     * Changes the block audit found that no notification reported.
     */
    public long auditDifferences() {
        return auditDifferences;
    }

    /**
     * The share of auditing ticks in which the time cap stopped the block audit short of its quota.
     */
    public double auditCappedShare() {
        return auditTicks == 0 ? 0 : (double) auditCappedTicks / auditTicks;
    }

    public int auditCycles() {
        return auditCycles;
    }

    /**
     * Ticks the last complete audit cycle took.
     */
    public int lastCycleTicks() {
        return lastCycleTicks;
    }

    /**
     * Audit differences by how long their cell had gone unread, in the buckets of {@link #AGE_BOUNDS}.
     */
    public long[] differencesByAge() {
        return differencesByAge.clone();
    }

    /**
     * Audit differences by the block found.
     */
    public Map<String, Integer> differencesByBlock() {
        return new TreeMap<>(differencesByBlock);
    }
}
