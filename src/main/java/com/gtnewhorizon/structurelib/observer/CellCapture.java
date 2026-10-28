package com.gtnewhorizon.structurelib.observer;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/**
 * Reads the {@link CellState} of a cell from a loaded chunk, without loading a chunk or creating a tile entity. Cells
 * above or below the world are air.
 */
public final class CellCapture {

    private static final int WORLD_HEIGHT = 256;

    private CellCapture() {}

    /**
     * Captures the cell {@code x y z} of {@code chunk} into {@code out}. Server thread only.
     */
    public static void capture(Chunk chunk, int x, int y, int z, CellState out) {
        if (y < 0 || y >= WORLD_HEIGHT) {
            out.setAir();
            return;
        }
        int localX = x & 15, localZ = z & 15;
        Block block = chunk.getBlock(localX, y, localZ);
        int meta = chunk.getBlockMetadata(localX, y, localZ);
        int signature = 0;
        if (block.hasTileEntity(meta)) {
            TileEntity tile = (TileEntity) chunk.chunkTileEntityMap.get(new ChunkPosition(localX, y, localZ));
            if (tile instanceof IStructureCaptureSource source && !tile.isInvalid())
                signature = source.captureSignature();
        }
        out.set(block, meta, signature, flags(chunk.worldObj, block, x, y, z));
    }

    /**
     * The {@link CellState} flags of {@code block} at {@code x y z} of {@code world}.
     */
    public static byte flags(World world, Block block, int x, int y, int z) {
        return block.isAir(world, x, y, z) ? CellState.AIR : 0;
    }
}
