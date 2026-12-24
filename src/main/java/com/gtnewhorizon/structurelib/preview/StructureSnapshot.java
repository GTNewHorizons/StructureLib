package com.gtnewhorizon.structurelib.preview;

import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_X;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Y;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Z;

import java.util.Arrays;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * An immutable copy of a built structure, in coordinates relative to its controller.
 * <p>
 * Holds every block and meta, the NBT of every tile entity, the icon hints, and which structure element visited each
 * cell.
 */
public final class StructureSnapshot {

    /**
     * How the build that produced a snapshot ended.
     */
    public enum Outcome {
        /**
         * The structure was built in full.
         */
        COMPLETE,
        /**
         * Survival building stopped placing blocks before the structure was complete.
         */
        STALLED,
        /**
         * Survival building reached the round limit before the structure was complete.
         */
        ROUND_LIMIT
    }

    /**
     * The element that visited a cell during the build, the walk's context object, and the cell's position in the
     * element's ABC coordinates.
     */
    @Desugar
    public record CellVisit(IStructureElement<?> element, @Nullable Object context, int a, int b, int c) {}

    /**
     * The icon cube of an element's hint, with six icons in {@code ForgeDirection} order (null for no face) and an RGBA
     * tint. The hinted cell is air, unless the icons are those of a
     * {@link com.gtnewhorizon.structurelib.block.BlockHint}.
     */
    @Desugar
    public record IconHint(IIcon[] icons, short[] tint) {}

    private final Long2ObjectMap<StructurePreviewWorld.Section> sections;
    private final Long2ObjectMap<NBTTagCompound> tiles;
    private final Long2ObjectMap<CellVisit> visits;
    private final Long2ObjectMap<CellVisit> visitsView;
    private final Long2ObjectMap<IconHint> iconHints;
    private final Outcome outcome;
    private final int minX, minY, minZ, maxX, maxY, maxZ;
    private final long estimatedBytes;

    StructureSnapshot(Long2ObjectMap<StructurePreviewWorld.Section> sections, Long2ObjectMap<NBTTagCompound> tiles,
            Long2ObjectMap<CellVisit> visits, Long2ObjectMap<IconHint> iconHints, Outcome outcome, int[] bounds) {
        this.sections = sections;
        this.tiles = tiles;
        this.visits = visits;
        this.visitsView = Long2ObjectMaps.unmodifiable(visits);
        this.iconHints = iconHints;
        this.outcome = outcome;
        minX = bounds[0];
        minY = bounds[1];
        minZ = bounds[2];
        maxX = bounds[3];
        maxY = bounds[4];
        maxZ = bounds[5];
        estimatedBytes = sections.size() * 4096L * 6 + tiles.size() * 512L
                + visits.size() * 48L
                + iconHints.size() * 96L;
    }

    /**
     * Takes the contents of {@code world} relative to its origin. The snapshot takes over the world's sections, so the
     * world must be cleared before it changes again.
     */
    static StructureSnapshot copyOf(StructurePreviewWorld world, Long2ObjectMap<CellVisit> worldVisits,
            Outcome outcome) {
        int[] bounds = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MIN_VALUE };
        Long2ObjectMap<StructurePreviewWorld.Section> sections = new Long2ObjectOpenHashMap<>();
        for (Long2ObjectMap.Entry<StructurePreviewWorld.Section> e : world.sections().long2ObjectEntrySet()) {
            long key = offset(e.getLongKey(), -ORIGIN_X >> 4, -ORIGIN_Y >> 4, -ORIGIN_Z >> 4);
            sections.put(key, e.getValue());
            e.getValue().extendBounds(
                    CoordinatePacker.unpackX(key) << 4,
                    CoordinatePacker.unpackY(key) << 4,
                    CoordinatePacker.unpackZ(key) << 4,
                    bounds);
        }
        Long2ObjectMap<NBTTagCompound> tiles = new Long2ObjectOpenHashMap<>();
        for (TileEntity te : world.tiles().values()) {
            NBTTagCompound tag = new NBTTagCompound();
            te.writeToNBT(tag);
            tiles.put(CoordinatePacker.pack(te.xCoord - ORIGIN_X, te.yCoord - ORIGIN_Y, te.zCoord - ORIGIN_Z), tag);
        }
        Long2ObjectMap<CellVisit> visits = toLocal(worldVisits, bounds);
        Long2ObjectMap<IconHint> iconHints = toLocal(world.iconHints(), bounds);
        if (bounds[0] > bounds[3]) Arrays.fill(bounds, 0);
        return new StructureSnapshot(sections, tiles, visits, iconHints, outcome, bounds);
    }

    private static <V> Long2ObjectMap<V> toLocal(Long2ObjectMap<V> worldCells, int[] bounds) {
        Long2ObjectMap<V> local = new Long2ObjectOpenHashMap<>(worldCells.size());
        for (Long2ObjectMap.Entry<V> e : worldCells.long2ObjectEntrySet()) {
            long key = offset(e.getLongKey(), -ORIGIN_X, -ORIGIN_Y, -ORIGIN_Z);
            local.put(key, e.getValue());
            extendBounds(
                    bounds,
                    CoordinatePacker.unpackX(key),
                    CoordinatePacker.unpackY(key),
                    CoordinatePacker.unpackZ(key));
        }
        return local;
    }

    /**
     * Whether {@code other} visits as many cells within the same bounds.
     */
    boolean sameShape(StructureSnapshot other) {
        return visits.size() == other.visits.size() && minX == other.minX
                && minY == other.minY
                && minZ == other.minZ
                && maxX == other.maxX
                && maxY == other.maxY
                && maxZ == other.maxZ;
    }

    /**
     * {@code packed} moved by {@code dx dy dz}.
     */
    static long offset(long packed, int dx, int dy, int dz) {
        return CoordinatePacker.pack(
                CoordinatePacker.unpackX(packed) + dx,
                CoordinatePacker.unpackY(packed) + dy,
                CoordinatePacker.unpackZ(packed) + dz);
    }

    static void extendBounds(int[] bounds, int x, int y, int z) {
        bounds[0] = Math.min(bounds[0], x);
        bounds[1] = Math.min(bounds[1], y);
        bounds[2] = Math.min(bounds[2], z);
        bounds[3] = Math.max(bounds[3], x);
        bounds[4] = Math.max(bounds[4], y);
        bounds[5] = Math.max(bounds[5], z);
    }

    /**
     * Receives one non-air cell of a snapshot.
     */
    @FunctionalInterface
    public interface BlockVisitor {

        void visit(int x, int y, int z, Block block, int meta);
    }

    /**
     * Calls {@code visitor} with every non-air cell, in no particular order.
     */
    public void forEachBlock(BlockVisitor visitor) {
        for (Long2ObjectMap.Entry<StructurePreviewWorld.Section> e : sections.long2ObjectEntrySet()) {
            long key = e.getLongKey();
            int baseX = CoordinatePacker.unpackX(key) << 4, baseY = CoordinatePacker.unpackY(key) << 4,
                    baseZ = CoordinatePacker.unpackZ(key) << 4;
            StructurePreviewWorld.Section section = e.getValue();
            for (int i = 0; i < section.blocks.length; i++) {
                if (section.blocks[i] != null) visitor.visit(
                        baseX + (i & 15),
                        baseY + (i >> 8),
                        baseZ + (i >> 4 & 15),
                        section.blocks[i],
                        section.metas[i] & 0xFFFF);
            }
        }
    }

    public Block getBlock(int x, int y, int z) {
        return StructurePreviewWorld.Section.blockAt(sections, x, y, z);
    }

    public int getMeta(int x, int y, int z) {
        return StructurePreviewWorld.Section.metaAt(sections, x, y, z);
    }

    /**
     * A copy of the NBT of the tile entity at {@code x y z}, or null if the cell has none.
     */
    @Nullable
    public NBTTagCompound getTileTag(int x, int y, int z) {
        NBTTagCompound tag = tiles.get(CoordinatePacker.pack(x, y, z));
        return tag == null ? null : (NBTTagCompound) tag.copy();
    }

    @Nullable
    public CellVisit getVisit(int x, int y, int z) {
        return visits.get(CoordinatePacker.pack(x, y, z));
    }

    @Nullable
    public IconHint getIconHint(int x, int y, int z) {
        return iconHints.get(CoordinatePacker.pack(x, y, z));
    }

    Long2ObjectMap<StructurePreviewWorld.Section> sections() {
        return sections;
    }

    Long2ObjectMap<NBTTagCompound> tileTags() {
        return tiles;
    }

    Long2ObjectMap<IconHint> iconHints() {
        return iconHints;
    }

    /**
     * The visited cells, keyed by {@link CoordinatePacker#pack(int, int, int)} of their position.
     */
    public Long2ObjectMap<CellVisit> visits() {
        return visitsView;
    }

    public Outcome outcome() {
        return outcome;
    }

    public int minX() {
        return minX;
    }

    public int minY() {
        return minY;
    }

    public int minZ() {
        return minZ;
    }

    public int maxX() {
        return maxX;
    }

    public int maxY() {
        return maxY;
    }

    public int maxZ() {
        return maxZ;
    }

    /**
     * The approximate heap size of this snapshot, in bytes.
     */
    public long estimatedBytes() {
        return estimatedBytes;
    }
}
