package com.gtnewhorizon.structurelib.structure;

import net.minecraft.world.World;

import com.gtnewhorizon.structurelib.observer.CellState;

/**
 * Classifies a captured cell for one structure element, without reading the world or touching the controller. Returned
 * by {@link IStructureElement#matcher()}.
 * <p>
 * {@link #match} gives {@link #FAIL} or a key: a non-negative int below {@link #keyBound()} that is equal for two
 * captures the element treats the same way. A change of capture that keeps the key cannot change what the element
 * accepts there.
 */
public interface ICellMatcher {

    int FAIL = -1;

    /**
     * The key of {@code state} for this element, or {@link #FAIL}. {@code probe} is the value of {@link #probe} for the
     * cell, or 0 if this matcher has none.
     */
    int match(CellState state, int probe);

    /**
     * The exclusive upper bound of this matcher's keys.
     */
    default int keyBound() {
        return 1;
    }

    /**
     * Whether {@link #match} needs state of the cell that the capture does not carry, read by {@link #probe}.
     */
    default boolean hasProbe() {
        return false;
    }

    /**
     * Reads the extra state of the cell {@code x y z} for {@link #match}, from that cell only. Called on the server
     * thread.
     */
    default int probe(World world, int x, int y, int z) {
        return 0;
    }
}
