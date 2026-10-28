package com.gtnewhorizon.structurelib.preview;

import java.util.List;
import java.util.StringJoiner;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.client.renderer.DirectTessellator;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.IVertexArrayObject;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.VertexBufferType;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.DefaultVertexFormat;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The hologram of a structure, which draws its snapshot over the world where blocks are missing and highlights placed
 * blocks that fail their element.
 * <p>
 * A controller hologram sits on a real controller. A free hologram is projected with no controller placed. It shows
 * only the missing blocks, since judging a cell needs the controller's walk.
 * <p>
 * The snapshot is built in the controller's facing, so its local coordinates are offsets from the controller. A cell
 * that is air or replaceable in the client world where the snapshot has a block is a ghost and is meshed. A ghost whose
 * element hints with a {@link com.gtnewhorizon.structurelib.block.BlockHint}, such as a hatch cell's numbered hint
 * block, shows the hint block in place of the built block. A cell with a block that fails its element's
 * {@code couldBeValid} gets a highlight box. The first update walks the whole structure through the controller, and
 * later updates judge only the cells that changed. The client reads an unloaded chunk as air, so its cells start as
 * ghosts and are judged again when the chunk arrives.
 * <p>
 * A hologram shows all its layers, a single layer, or a layer and those below it.
 */
@SideOnly(Side.CLIENT)
final class StructureHologram {

    private static final double MAX_SPECIAL_TILE_DISTANCE_SQ = 64 * 64;
    private static final double BOX_GROW = 0.005;

    enum LayerMode {
        ALL,
        SINGLE,
        BELOW
    }

    final int dimension, x, y, z;
    final ExtendedFacing facing;
    /**
     * The item that places the controller of a free hologram, or null for a controller hologram.
     */
    @Nullable
    final ItemStack freeController;
    private final ItemStack trigger;
    private final StructureSnapshot snapshot;
    private final StructureMesh mesh;
    private final LongSet ghosts = new LongOpenHashSet();
    private final LongSet errors = new LongOpenHashSet();
    private final LongSet changedCells = new LongOpenHashSet();
    @Nullable
    private VisitRecorder walk;
    /**
     * The world positions of the judged cells, once the first update has found them.
     */
    @Nullable
    private LongSet cells;
    @Nullable
    private IVertexArrayObject boxes;
    private LayerMode layerMode = LayerMode.ALL;
    private int layer;
    private long reasonCell;
    @Nullable
    private String reason;

    StructureHologram(int dimension, int x, int y, int z, ExtendedFacing facing, @Nullable ItemStack freeController,
            ItemStack trigger, StructureSnapshot snapshot) {
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.facing = facing;
        this.freeController = freeController == null ? null : freeController.copy();
        this.trigger = trigger.copy();
        this.snapshot = snapshot;
        this.mesh = StructurePreviews.createMesh(snapshot, this::isGhost, true);
        this.layer = snapshot.minY();
    }

    ItemStack trigger() {
        return trigger;
    }

    private boolean isGhost(int lx, int ly, int lz) {
        return ghosts.contains(CoordinatePacker.pack(lx, ly, lz));
    }

    /**
     * The world box the hologram covers.
     */
    AxisAlignedBB bounds() {
        return AxisAlignedBB.getBoundingBox(
                x + snapshot.minX(),
                y + snapshot.minY(),
                z + snapshot.minZ(),
                x + snapshot.maxX() + 1,
                y + snapshot.maxY() + 1,
                z + snapshot.maxZ() + 1);
    }

    LayerMode layerMode() {
        return layerMode;
    }

    /**
     * The shown layer, counted from 1 at the bottom of the structure.
     */
    int layerNumber() {
        return layer - snapshot.minY() + 1;
    }

    int layerCount() {
        return snapshot.maxY() - snapshot.minY() + 1;
    }

    /**
     * Switches to the next layer mode: all layers, a single layer, then a layer and those below it.
     */
    void cycleLayerMode() {
        layerMode = LayerMode.values()[(layerMode.ordinal() + 1) % LayerMode.values().length];
        rebuildBoxes();
    }

    /**
     * Moves the shown layer up by {@code delta} layers, within the structure, unless all layers are shown.
     */
    void moveLayer(int delta) {
        if (layerMode == LayerMode.ALL) return;
        layer = Math.max(snapshot.minY(), Math.min(snapshot.maxY(), layer + delta));
        rebuildBoxes();
    }

    private int lowestShownLayer() {
        return layerMode == LayerMode.SINGLE ? layer : Integer.MIN_VALUE;
    }

    private int highestShownLayer() {
        return layerMode == LayerMode.ALL ? Integer.MAX_VALUE : layer;
    }

    /**
     * What the element of the shown failing cell at {@code wx wy wz} expects there, or null if the cell is not a shown
     * failing cell.
     */
    @Nullable
    String reasonAt(int wx, int wy, int wz) {
        int ly = wy - y;
        if (ly < lowestShownLayer() || ly > highestShownLayer()) return null;
        if (!errors.contains(CoordinatePacker.pack(wx - x, ly, wz - z))) return null;
        long pos = CoordinatePacker.pack(wx, wy, wz);
        if (reason == null || reasonCell != pos) {
            reason = describeCell(pos, wx - x, ly, wz - z);
            reasonCell = pos;
        }
        return reason;
    }

    private String describeCell(long pos, int lx, int ly, int lz) {
        StructureSnapshot.CellVisit visit = walk.visits().get(pos);
        List<String> expected = describe(visit.element(), visit.context());
        if (expected == null || expected.isEmpty()) {
            boolean mustBeEmpty = snapshot.getBlock(lx, ly, lz) == Blocks.air;
            return StatCollector.translateToLocal(
                    mustBeEmpty ? "structurelib.hologram.mustBeEmpty" : "structurelib.hologram.wrongBlock");
        }
        StringJoiner names = new StringJoiner(", ");
        for (String key : expected) names.add(StatCollector.translateToLocal(key));
        return StatCollector.translateToLocalFormatted("structurelib.hologram.expected", names.toString());
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static List<String> describe(IStructureElement<?> element, Object context) {
        try {
            return ((IStructureElement<Object>) element).getDescription(context);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.debug("Describing a hologram cell's element failed", e);
            return null;
        }
    }

    /**
     * Whether the hologram covers any cell of the box {@code x1 y1 z1} to {@code x2 y2 z2}.
     */
    boolean intersects(int x1, int y1, int z1, int x2, int y2, int z2) {
        return x2 >= x + snapshot.minX() && x1 <= x + snapshot.maxX()
                && y2 >= y + snapshot.minY()
                && y1 <= y + snapshot.maxY()
                && z2 >= z + snapshot.minZ()
                && z1 <= z + snapshot.maxZ();
    }

    /**
     * Records that the block at {@code wx wy wz} changed, if the hologram covers it.
     */
    void markChanged(int wx, int wy, int wz) {
        if (intersects(wx, wy, wz, wx, wy, wz)) changedCells.add(CoordinatePacker.pack(wx, wy, wz));
    }

    /**
     * Records that every judged cell in the box {@code x1 y1 z1} to {@code x2 y2 z2} may have changed.
     */
    void markChanged(int x1, int y1, int z1, int x2, int y2, int z2) {
        if (cells == null || !intersects(x1, y1, z1, x2, y2, z2)) return;
        x1 = Math.max(x1, x + snapshot.minX());
        y1 = Math.max(y1, y + snapshot.minY());
        z1 = Math.max(z1, z + snapshot.minZ());
        x2 = Math.min(x2, x + snapshot.maxX());
        y2 = Math.min(y2, y + snapshot.maxY());
        z2 = Math.min(z2, z + snapshot.maxZ());
        if ((long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1) < cells.size()) {
            for (int wx = x1; wx <= x2; wx++) {
                for (int wy = y1; wy <= y2; wy++) {
                    for (int wz = z1; wz <= z2; wz++) {
                        long pos = CoordinatePacker.pack(wx, wy, wz);
                        if (cells.contains(pos)) changedCells.add(pos);
                    }
                }
            }
            return;
        }
        for (long pos : cells) {
            int wx = CoordinatePacker.unpackX(pos), wy = CoordinatePacker.unpackY(pos),
                    wz = CoordinatePacker.unpackZ(pos);
            if (wx >= x1 && wx <= x2 && wy >= y1 && wy <= y2 && wz >= z1 && wz <= z2) changedCells.add(pos);
        }
    }

    /**
     * Whether {@link #update} has anything to do.
     */
    boolean needsUpdate() {
        return cells == null || !changedCells.isEmpty();
    }

    /**
     * Judges the changed cells against {@code world}, or every cell on the first update, after walking the structure
     * through {@code constructable} for a controller hologram. Re-meshes the sections whose ghosts changed, and returns
     * whether a controller hologram's structure is complete: no ghost and no failing cell left. A free hologram is
     * never complete.
     */
    boolean update(World world, @Nullable IConstructable constructable) {
        LongSet judged = changedCells;
        if (cells == null) {
            if (constructable == null) {
                cells = snapshotCells();
            } else {
                walk = new VisitRecorder(world);
                walk.record(() -> constructable.construct(trigger, true));
                cells = walk.visits().keySet();
            }
            judged = cells;
        }
        LongSet changedGhosts = new LongOpenHashSet();
        boolean errorsChanged = false;
        for (long pos : judged) errorsChanged |= judge(world, pos, changedGhosts);
        changedCells.clear();
        if (!changedGhosts.isEmpty()) mesh.remesh(changedGhosts);
        if (errorsChanged) rebuildBoxes();
        return freeController == null && ghosts.isEmpty() && errors.isEmpty();
    }

    /**
     * The world positions of the snapshot's blocks.
     */
    private LongSet snapshotCells() {
        LongSet result = new LongOpenHashSet();
        for (Long2ObjectMap.Entry<StructurePreviewWorld.Section> e : snapshot.sections().long2ObjectEntrySet()) {
            long key = e.getLongKey();
            int baseX = x + (CoordinatePacker.unpackX(key) << 4), baseY = y + (CoordinatePacker.unpackY(key) << 4),
                    baseZ = z + (CoordinatePacker.unpackZ(key) << 4);
            Block[] blocks = e.getValue().blocks;
            for (int i = 0; i < blocks.length; i++) {
                if (blocks[i] != null)
                    result.add(CoordinatePacker.pack(baseX + (i & 15), baseY + (i >> 8), baseZ + (i >> 4 & 15)));
            }
        }
        return result;
    }

    /**
     * Updates the ghost and error state of the judged cell at world position {@code pos}, adding it to
     * {@code changedGhosts} if its ghost state changed. Returns whether its error state changed.
     */
    private boolean judge(World world, long pos, LongSet changedGhosts) {
        StructureSnapshot.CellVisit visit = walk == null ? null : walk.visits().get(pos);
        int wx = CoordinatePacker.unpackX(pos), wy = CoordinatePacker.unpackY(pos), wz = CoordinatePacker.unpackZ(pos);
        int lx = wx - x, ly = wy - y, lz = wz - z;
        long local = CoordinatePacker.pack(lx, ly, lz);
        Block real = world.getBlock(wx, wy, wz);
        boolean empty = real.isAir(world, wx, wy, wz) || real.isReplaceable(world, wx, wy, wz);
        boolean ghost = empty && snapshot.getBlock(lx, ly, lz) != Blocks.air;
        boolean error = !empty && visit != null && !couldBeValid(visit.element(), visit.context(), world, wx, wy, wz);
        if (ghost ? ghosts.add(local) : ghosts.remove(local)) changedGhosts.add(local);
        return error ? errors.add(local) : errors.remove(local);
    }

    @SuppressWarnings("unchecked")
    private boolean couldBeValid(IStructureElement<?> element, Object context, World world, int wx, int wy, int wz) {
        try {
            return ((IStructureElement<Object>) element).couldBeValid(context, world, wx, wy, wz, trigger);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.debug("Judging the hologram cell {} {} {} failed", wx, wy, wz, e);
            return true;
        }
    }

    private void rebuildBoxes() {
        if (boxes != null) boxes.delete();
        boxes = null;
        if (errors.isEmpty()) return;
        int lowest = lowestShownLayer(), highest = highestShownLayer();
        DirectTessellator tess = TessellatorManager.startCapturingDirect(DefaultVertexFormat.POSITION_COLOR);
        tess.startDrawingQuads();
        tess.setColorRGBA(255, 40, 40, 255);
        double size = 1 + 2 * BOX_GROW;
        for (long cell : errors) {
            int ly = CoordinatePacker.unpackY(cell);
            if (ly < lowest || ly > highest) continue;
            double x0 = CoordinatePacker.unpackX(cell) - BOX_GROW, y0 = CoordinatePacker.unpackY(cell) - BOX_GROW,
                    z0 = CoordinatePacker.unpackZ(cell) - BOX_GROW;
            for (int face = 0; face < 6; face++) StructureMesh.emitCubeFace(tess, face, x0, y0, z0, size, null);
        }
        tess.draw();
        if (tess.isEmpty()) TessellatorManager.stopCapturingDirect();
        else boxes = TessellatorManager.stopCapturingDirectToVBO(VertexBufferType.IMMUTABLE);
    }

    void markAnimatedTextures() {
        mesh.markAnimatedTextures();
    }

    /**
     * Draws the ghost meshes of the sections in the frustum, at the current GL matrix translated to the controller.
     */
    void drawMeshes(Frustrum frustum) {
        for (StructureMesh.Section section : mesh.sections()) {
            double minX = x + (section.x() << 4), minY = y + (section.y() << 4), minZ = z + (section.z() << 4);
            if (!frustum.isBoxInFrustum(minX, minY, minZ, minX + 16, minY + 16, minZ + 16)) continue;
            for (int pass = 0; pass < StructureMesh.PASSES; pass++)
                section.draw(pass, lowestShownLayer(), highestShownLayer());
        }
    }

    /**
     * Renders the special renderers of the ghost cells that are in the frustum and near the camera, at the current GL
     * matrix translated to the controller.
     */
    void drawSpecialTiles(Frustrum frustum, double cameraX, double cameraY, double cameraZ) {
        mesh.renderSpecialTiles(lowestShownLayer(), highestShownLayer(), (lx, ly, lz) -> {
            double dx = x + lx + 0.5 - cameraX, dy = y + ly + 0.5 - cameraY, dz = z + lz + 0.5 - cameraZ;
            return dx * dx + dy * dy + dz * dz <= MAX_SPECIAL_TILE_DISTANCE_SQ
                    && frustum.isBoxInFrustum(x + lx, y + ly, z + lz, x + lx + 1, y + ly + 1, z + lz + 1);
        });
    }

    /**
     * Draws the highlight boxes at the current GL matrix, with texturing off.
     */
    void drawBoxes() {
        if (boxes != null) boxes.render();
    }

    void delete() {
        mesh.delete();
        if (boxes != null) boxes.delete();
        boxes = null;
    }
}
