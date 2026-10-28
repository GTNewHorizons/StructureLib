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
    static final int NEVER = -1;

    private short[] local = NO_CELLS;
    private int[][] observers = new int[0][];
    private Block[] block = new Block[0];
    private int[] meta = new int[0];
    private int[] signature = new int[0];
    private byte[] flags = new byte[0];
    private int[] lastCaptured = new int[0];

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

    int lastCapturedAt(int i) {
        return lastCaptured[i];
    }

    /**
     * Whether {@code state} differs from the stored capture of the cell at {@code i}, or the cell was never captured.
     */
    boolean differs(int i, CellState state) {
        return lastCaptured[i] == NEVER || block[i] != state.block()
                || meta[i] != state.meta()
                || signature[i] != state.signature()
                || flags[i] != state.flags();
    }

    void store(int i, CellState state, int tick) {
        block[i] = state.block();
        meta[i] = state.meta();
        signature[i] = state.signature();
        flags[i] = state.flags();
        lastCaptured[i] = tick;
    }

    /**
     * Writes the stored capture of the cell at {@code i} into {@code out}.
     */
    void load(int i, CellState out) {
        out.set(block[i], meta[i], signature[i], flags[i]);
    }

    /**
     * Makes {@code record} observe the cells {@code cells} of this section, which must be sorted and distinct.
     */
    void add(int record, short[] cells) {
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
        rebuild(Arrays.copyOf(merged, size), record, cells, true);
    }

    /**
     * Stops {@code record} observing any cell of this section, and returns whether no cell is observed any more.
     */
    boolean remove(int record) {
        int kept = 0;
        for (int i = 0; i < local.length; i++) if (!onlyObserver(i, record)) kept++;
        short[] remaining = new short[kept];
        for (int i = 0, k = 0; i < local.length; i++) if (!onlyObserver(i, record)) remaining[k++] = local[i];
        rebuild(remaining, record, NO_CELLS, false);
        return local.length == 0;
    }

    private boolean onlyObserver(int i, int record) {
        return observers[i].length == 1 && observers[i][0] == record;
    }

    private void rebuild(short[] newLocal, int record, short[] added, boolean adding) {
        int n = newLocal.length;
        int[][] newObservers = new int[n][];
        Block[] newBlock = new Block[n];
        int[] newMeta = new int[n], newSignature = new int[n], newLastCaptured = new int[n];
        byte[] newFlags = new byte[n];
        for (int i = 0; i < n; i++) {
            int old = find(newLocal[i]);
            int[] observing = old >= 0 ? observers[old] : new int[0];
            if (adding && Arrays.binarySearch(added, newLocal[i]) >= 0) observing = with(observing, record);
            else if (!adding) observing = without(observing, record);
            newObservers[i] = observing;
            if (old >= 0) {
                newBlock[i] = block[old];
                newMeta[i] = meta[old];
                newSignature[i] = signature[old];
                newFlags[i] = flags[old];
                newLastCaptured[i] = lastCaptured[old];
            } else {
                newBlock[i] = Blocks.air;
                newFlags[i] = CellState.AIR;
                newLastCaptured[i] = NEVER;
            }
        }
        local = newLocal;
        observers = newObservers;
        block = newBlock;
        meta = newMeta;
        signature = newSignature;
        flags = newFlags;
        lastCaptured = newLastCaptured;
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
