package com.gtnewhorizon.structurelib.observer;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

import it.unimi.dsi.fastutil.ints.IntArrays;

/**
 * The observed cells of one 16³ section: which records observe each, and each cell's last capture.
 * <p>
 * Cells are kept sorted by their index in the section, so the block-change hot path finds one by binary search. The
 * arrays are rebuilt in bulk when records start or stop observing cells here, keeping the captures of cells that stay.
 */
final class ObservedSection {

    private static final short[] NO_CELLS = {};
    private static final int[] NO_OBSERVERS = {};
    static final long NEVER = -1;

    private short[] local = NO_CELLS;
    private int[][] observers = new int[0][];
    private Block[] block = new Block[0];
    private int[] meta = new int[0];
    private int[] signature = new int[0];
    private byte[] flags = new byte[0];
    private long[] sequence = new long[0];
    private int[] lastSeen = new int[0];

    /**
     * The index of a cell in a section: {@code (x & 15) | (z & 15) << 4 | (y & 15) << 8}.
     */
    static short localIndex(int x, int y, int z) {
        return (short) ((x & 15) | (z & 15) << 4 | (y & 15) << 8);
    }

    static int localX(int local) {
        return local & 15;
    }

    static int localY(int local) {
        return local >> 8 & 15;
    }

    static int localZ(int local) {
        return local >> 4 & 15;
    }

    /**
     * The position of {@code local} in this section's arrays, or a negative number if it is not observed.
     */
    int find(short local) {
        return Arrays.binarySearch(this.local, local);
    }

    int size() {
        return local.length;
    }

    short localAt(int i) {
        return local[i];
    }

    int[] observersAt(int i) {
        return observers[i];
    }

    /**
     * The overlord's store sequence number of the stored capture of the cell at {@code i}, or {@link #NEVER} if it was
     * never captured.
     */
    long sequenceAt(int i) {
        return sequence[i];
    }

    /**
     * Whether {@code state} differs from the stored capture of the cell at {@code i}, or the cell was never captured.
     */
    boolean differs(int i, CellState state) {
        return sequence[i] == NEVER || block[i] != state.block()
                || meta[i] != state.meta()
                || signature[i] != state.signature()
                || flags[i] != state.flags();
    }

    /**
     * The server tick at which the cell at {@code i} was last captured.
     */
    int lastSeenAt(int i) {
        return lastSeen[i];
    }

    /**
     * Notes that the cell at {@code i} was captured at {@code tick} and found unchanged.
     */
    void seen(int i, int tick) {
        lastSeen[i] = tick;
    }

    void store(int i, CellState state, long sequence, int tick) {
        lastSeen[i] = tick;
        block[i] = state.block();
        meta[i] = state.meta();
        signature[i] = state.signature();
        flags[i] = state.flags();
        this.sequence[i] = sequence;
    }

    /**
     * Writes the stored capture of the cell at {@code i} into {@code out}.
     */
    void load(int i, CellState out) {
        out.set(block[i], meta[i], signature[i], flags[i]);
    }

    /**
     * Makes {@code record} observe the cells {@code cells} of this section, which must be sorted and distinct.
     * {@code alone} is {@code { record }}, shared by every cell {@code record} alone observes.
     */
    void add(int record, short[] cells, int[] alone) {
        int n = local.length;
        short[] merged = new short[n + cells.length];
        int size = 0;
        for (int a = 0, b = 0; a < n || b < cells.length;) {
            if (b == cells.length || a < n && local[a] < cells[b]) merged[size++] = local[a++];
            else if (a == n || cells[b] < local[a]) merged[size++] = cells[b++];
            else {
                merged[size++] = local[a++];
                b++;
            }
        }
        rebuild(Arrays.copyOf(merged, size), record, cells, alone);
    }

    /**
     * Stops {@code record} observing the cells {@code cells} of this section, which must be sorted, or every cell if it
     * is null. Returns whether no cell is observed any more.
     */
    boolean remove(int record, short[] cells) {
        int kept = 0;
        for (int i = 0; i < local.length; i++) if (!dropped(i, record, cells)) kept++;
        short[] remaining = new short[kept];
        for (int i = 0, k = 0; i < local.length; i++) if (!dropped(i, record, cells)) remaining[k++] = local[i];
        rebuild(remaining, record, cells, null);
        return local.length == 0;
    }

    private boolean dropped(int i, int record, short[] cells) {
        return onlyObserver(i, record) && (cells == null || Arrays.binarySearch(cells, local[i]) >= 0);
    }

    private boolean onlyObserver(int i, int record) {
        return observers[i].length == 1 && observers[i][0] == record;
    }

    /**
     * Rebuilds the arrays for the cells {@code newLocal}, adding {@code record} as an observer of {@code cells} if
     * {@code alone} is given, and removing it otherwise.
     */
    private void rebuild(short[] newLocal, int record, short[] cells, int[] alone) {
        int n = newLocal.length;
        int[][] newObservers = new int[n][];
        Block[] newBlock = new Block[n];
        int[] newMeta = new int[n], newSignature = new int[n];
        long[] newSequence = new long[n];
        int[] newLastSeen = new int[n];
        byte[] newFlags = new byte[n];
        for (int i = 0; i < n; i++) {
            int old = find(newLocal[i]);
            int[] observing = old >= 0 ? observers[old] : NO_OBSERVERS;
            boolean listed = cells == null || Arrays.binarySearch(cells, newLocal[i]) >= 0;
            if (alone != null && listed) observing = observing.length == 0 ? alone : with(observing, record);
            else if (alone == null && listed) observing = without(observing, record);
            newObservers[i] = observing;
            if (old >= 0) {
                newBlock[i] = block[old];
                newMeta[i] = meta[old];
                newSignature[i] = signature[old];
                newFlags[i] = flags[old];
                newSequence[i] = sequence[old];
                newLastSeen[i] = lastSeen[old];
            } else {
                newBlock[i] = Blocks.air;
                newFlags[i] = CellState.AIR;
                newSequence[i] = NEVER;
            }
        }
        local = newLocal;
        observers = newObservers;
        block = newBlock;
        meta = newMeta;
        signature = newSignature;
        flags = newFlags;
        sequence = newSequence;
        lastSeen = newLastSeen;
    }

    private static int[] with(int[] records, int record) {
        for (int r : records) if (r == record) return records;
        int[] result = Arrays.copyOf(records, records.length + 1);
        result[records.length] = record;
        IntArrays.quickSort(result);
        return result;
    }

    private static int[] without(int[] records, int record) {
        int at = -1;
        for (int i = 0; i < records.length; i++) if (records[i] == record) at = i;
        if (at < 0) return records;
        int[] result = new int[records.length - 1];
        System.arraycopy(records, 0, result, 0, at);
        System.arraycopy(records, at + 1, result, at, records.length - at - 1);
        return result;
    }
}
