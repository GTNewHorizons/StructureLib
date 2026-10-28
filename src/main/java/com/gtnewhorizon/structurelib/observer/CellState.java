package com.gtnewhorizon.structurelib.observer;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

/**
 * The captured state of one cell, independent of any structure element. Holds the block, metadata, tile entity capture
 * signature, and flags computed at capture.
 * <p>
 * Instances are reused as scratch space, so values to keep are copied out.
 */
public final class CellState {

    /**
     * The block is air, including air-like blocks such as breathable air.
     */
    public static final byte AIR = 1;

    private Block block = Blocks.air;
    private int meta;
    private int signature;
    private byte flags = AIR;

    public Block block() {
        return block;
    }

    public int meta() {
        return meta;
    }

    /**
     * The {@link IStructureCaptureSource#captureSignature()} of the cell's tile entity, or 0 if it has none.
     */
    public int signature() {
        return signature;
    }

    public byte flags() {
        return flags;
    }

    public boolean has(byte flag) {
        return (flags & flag) != 0;
    }

    public void set(Block block, int meta, int signature, byte flags) {
        this.block = block;
        this.meta = meta;
        this.signature = signature;
        this.flags = flags;
    }

    public void setAir() {
        set(Blocks.air, 0, 0, AIR);
    }

    /**
     * Whether {@code other} holds the same block, metadata, signature, and flags.
     */
    public boolean sameAs(CellState other) {
        return block == other.block && meta == other.meta && signature == other.signature && flags == other.flags;
    }

    @Override
    public String toString() {
        return Block.blockRegistry.getNameForObject(block) + "@" + meta + " sig=" + signature + " flags=" + flags;
    }
}
