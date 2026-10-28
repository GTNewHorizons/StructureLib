package com.gtnewhorizon.structurelib.preview;

import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.FULL_BRIGHT;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_X;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Y;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Z;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.ForgeHooksClient;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.gtnhlib.client.renderer.DirectTessellator;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.IVertexArrayObject;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.VertexBufferType;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.DefaultVertexFormat;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.VertexFormat;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.ClientProxy;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizons.angelica.api.TextureServices;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.ReflectionHelper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongComparator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * The GPU meshes of a {@link StructureSnapshot}, one vertex array per 16³ section and render pass, in structure-local
 * coordinates. {@link RenderBlocks} builds them over the snapshot loaded into the {@link StructurePreviewWorld}.
 * <p>
 * Sections are meshed a few per frame, nearest to the focus first. Tile entities with special renderers are not meshed,
 * and render live through {@link #renderSpecialTiles}. {@link #markAnimatedTextures} keeps the mesh's animated textures
 * animating while it is drawn. Air cells show their icon hints. A mesh created to show hints over blocks also draws a
 * cell's icon hint in place of its block.
 * <p>
 * Created by {@link StructurePreviews#createMesh}. Use only from the client thread, and {@link #delete} a mesh once it
 * is no longer drawn.
 */
@SideOnly(Side.CLIENT)
public final class StructureMesh {

    @Desugar
    private record IngredientKey(Item item, int damage, @Nullable NBTTagCompound tag) {}

    /**
     * Render passes: opaque and cutout blocks, then translucent blocks.
     */
    public static final int PASSES = 2;

    private static final VertexFormat FORMAT = DefaultVertexFormat.POSITION_COLOR_TEXTURE_LIGHT_NORMAL;
    private static final int UV_OFFSET = 16;
    private static final int INDICES_PER_QUAD = 6;
    private static final boolean ANGELICA = Loader.isModLoaded("angelica");
    private static final Field WORLD_RENDER_PASS = ReflectionHelper
            .findField(ForgeHooksClient.class, "worldRenderPass");

    /**
     * Selects cells by their structure-local position.
     */
    @FunctionalInterface
    public interface CellFilter {

        CellFilter ALL = (x, y, z) -> true;

        boolean test(int x, int y, int z);
    }

    private final StructureSnapshot snapshot;
    private final CellFilter shown;
    private final boolean hintsOverBlocks;
    private final List<Section> sections = new ArrayList<>();
    private final List<Section> sectionsView = Collections.unmodifiableList(sections);
    private final LongArrayList pending;
    private final Long2ObjectMap<TileEntity> tiles = new Long2ObjectOpenHashMap<>();
    private final List<TileEntity> specialTiles = new ArrayList<>();
    private final Set<TextureAtlasSprite> animatedSprites = new ReferenceOpenHashSet<>();
    @Nullable
    private List<ItemStack> ingredients;
    private double focusX, focusY, focusZ;
    private boolean pendingSorted;
    private boolean deleted;

    StructureMesh(StructureSnapshot snapshot, CellFilter shown, boolean hintsOverBlocks) {
        this.snapshot = snapshot;
        this.shown = shown;
        this.hintsOverBlocks = hintsOverBlocks;
        LongOpenHashSet keys = new LongOpenHashSet(snapshot.sections().keySet());
        for (long cell : snapshot.iconHints().keySet()) keys.add(sectionOf(cell));
        pending = new LongArrayList(keys);
        setFocus(
                (snapshot.minX() + snapshot.maxX()) / 2.0,
                (snapshot.minY() + snapshot.maxY()) / 2.0,
                (snapshot.minZ() + snapshot.maxZ()) / 2.0);
        collectSpecialTiles();
    }

    private boolean showsHint(long cell) {
        return hintsOverBlocks && snapshot.iconHints().containsKey(cell);
    }

    private static long sectionOf(long cell) {
        return StructurePreviewWorld.Section
                .key(CoordinatePacker.unpackX(cell), CoordinatePacker.unpackY(cell), CoordinatePacker.unpackZ(cell));
    }

    private void collectSpecialTiles() {
        StructurePreviewWorld world = StructurePreviewWorld.get();
        world.load(snapshot, tiles);
        for (long pos : snapshot.tileTags().keySet()) {
            TileEntity te = world.getTileEntity(
                    ORIGIN_X + CoordinatePacker.unpackX(pos),
                    ORIGIN_Y + CoordinatePacker.unpackY(pos),
                    ORIGIN_Z + CoordinatePacker.unpackZ(pos));
            if (te != null && TileEntityRendererDispatcher.instance.hasSpecialRenderer(te) && !showsHint(pos))
                specialTiles.add(te);
        }
    }

    /**
     * The sections meshed so far.
     */
    public List<Section> sections() {
        return sectionsView;
    }

    /**
     * Whether every section is meshed.
     */
    public boolean isComplete() {
        return pending.isEmpty();
    }

    /**
     * Makes the sections nearest to the structure-local position {@code x y z} mesh first.
     */
    public void setFocus(double x, double y, double z) {
        focusX = x;
        focusY = y;
        focusZ = z;
        pendingSorted = false;
    }

    /**
     * Draws layers {@code minY} to {@code maxY} (structure-local, inclusive) of one pass of every meshed section, at
     * the current GL matrix with the block atlas bound.
     */
    public void draw(int pass, int minY, int maxY) {
        for (Section section : sections) section.draw(pass, minY, maxY);
    }

    /**
     * Renders the special renderers of the shown tile entities in layers {@code minY} to {@code maxY} that
     * {@code visible} accepts, at the current GL matrix with partial ticks 0. The renderers bind their own textures.
     */
    public void renderSpecialTiles(int minY, int maxY, CellFilter visible) {
        if (specialTiles.isEmpty()) return;
        StructurePreviewWorld.get().load(snapshot, tiles);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, FULL_BRIGHT & 0xFFFF, FULL_BRIGHT >>> 16);
        for (TileEntity te : specialTiles) {
            int x = te.xCoord - ORIGIN_X, y = te.yCoord - ORIGIN_Y, z = te.zCoord - ORIGIN_Z;
            if (y < minY || y > maxY || !shown.test(x, y, z) || !visible.test(x, y, z)) continue;
            TileEntityRendererDispatcher.instance.getSpecialRenderer(te).renderTileEntityAt(te, x, y, z, 0f);
        }
    }

    /**
     * Meshes again the sections holding the structure-local {@code cells}.
     */
    public void remesh(LongCollection cells) {
        LongOpenHashSet keys = new LongOpenHashSet();
        for (long cell : cells) keys.add(sectionOf(cell));
        sections.removeIf(section -> {
            if (!keys.contains(CoordinatePacker.pack(section.x, section.y, section.z))) return false;
            section.delete();
            return true;
        });
        for (long key : keys) if (!pending.contains(key)) pending.add(key);
        pendingSorted = false;
    }

    /**
     * Marks the animated textures of this mesh as used this frame, so they keep animating.
     */
    public void markAnimatedTextures() {
        for (TextureAtlasSprite sprite : animatedSprites) markTextureUsed(sprite);
    }

    /**
     * Marks {@code icon} as used this frame, so it keeps animating.
     */
    static void markTextureUsed(IIcon icon) {
        if (ANGELICA) AngelicaTextures.markActive(icon);
        else ClientProxy.markTextureUsed(icon);
    }

    /**
     * The item that picks the block of the structure-local cell {@code x y z}, or null if the cell is air or its block
     * gives none.
     */
    @Nullable
    public ItemStack pickBlock(int x, int y, int z) {
        Block block = snapshot.getBlock(x, y, z);
        if (block == Blocks.air) return null;
        StructurePreviewWorld world = StructurePreviewWorld.get();
        world.load(snapshot, tiles);
        int wx = ORIGIN_X + x, wy = ORIGIN_Y + y, wz = ORIGIN_Z + z;
        try {
            return block.getPickBlock(
                    new MovingObjectPosition(wx, wy, wz, 1, Vec3.createVectorHelper(wx + 0.5, wy + 0.5, wz + 0.5)),
                    world,
                    wx,
                    wy,
                    wz);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.debug("Picking {} in a structure preview failed", block, e);
            return null;
        }
    }

    /**
     * The items the structure is built from: the picked item of every block, counted in the stack size, most numerous
     * first. The stacks must not be changed.
     */
    public List<ItemStack> ingredients() {
        if (ingredients != null) return ingredients;
        Long2ObjectMap<NBTTagCompound> tileTags = snapshot.tileTags();
        Long2IntOpenHashMap blockCounts = new Long2IntOpenHashMap();
        Long2LongOpenHashMap blockCells = new Long2LongOpenHashMap();
        LongArrayList tileCells = new LongArrayList();
        for (Long2ObjectMap.Entry<StructurePreviewWorld.Section> e : snapshot.sections().long2ObjectEntrySet()) {
            long key = e.getLongKey();
            int baseX = CoordinatePacker.unpackX(key) << 4, baseY = CoordinatePacker.unpackY(key) << 4,
                    baseZ = CoordinatePacker.unpackZ(key) << 4;
            StructurePreviewWorld.Section section = e.getValue();
            for (int i = 0; i < section.blocks.length; i++) {
                if (section.blocks[i] == null) continue;
                long cell = CoordinatePacker.pack(baseX + (i & 15), baseY + (i >> 8), baseZ + (i >> 4 & 15));
                if (tileTags.containsKey(cell)) {
                    tileCells.add(cell);
                } else {
                    long block = (long) Block.getIdFromBlock(section.blocks[i]) << 16 | (section.metas[i] & 0xFFFF);
                    if (blockCounts.addTo(block, 1) == 0) blockCells.put(block, cell);
                }
            }
        }
        Map<IngredientKey, ItemStack> counted = new LinkedHashMap<>();
        for (Long2IntMap.Entry e : blockCounts.long2IntEntrySet())
            count(counted, blockCells.get(e.getLongKey()), e.getIntValue());
        for (int i = 0; i < tileCells.size(); i++) count(counted, tileCells.getLong(i), 1);
        if (pending.isEmpty()) dropMeshingTiles();
        List<ItemStack> sorted = new ArrayList<>(counted.values());
        sorted.sort(Comparator.comparingInt((ItemStack stack) -> stack.stackSize).reversed());
        ingredients = Collections.unmodifiableList(sorted);
        return ingredients;
    }

    private void count(Map<IngredientKey, ItemStack> counted, long cell, int count) {
        ItemStack picked = pickBlock(
                CoordinatePacker.unpackX(cell),
                CoordinatePacker.unpackY(cell),
                CoordinatePacker.unpackZ(cell));
        if (picked == null || picked.getItem() == null) return;
        counted.computeIfAbsent(
                new IngredientKey(picked.getItem(), picked.getItemDamage(), picked.getTagCompound()),
                k -> {
                    ItemStack total = picked.copy();
                    total.stackSize = 0;
                    return total;
                }).stackSize += count;
    }

    /**
     * The items the element of the structure-local cell {@code x y z} accepts there when built with {@code trigger}, or
     * an empty list if the cell has no element or it cannot tell.
     */
    @SuppressWarnings("unchecked")
    public List<ItemStack> candidates(int x, int y, int z, ItemStack trigger) {
        StructureSnapshot.CellVisit visit = snapshot.getVisit(x, y, z);
        if (visit == null) return Collections.emptyList();
        StructurePreviewWorld world = StructurePreviewWorld.get();
        world.load(snapshot, tiles);
        try {
            IStructureElement.BlocksToPlace blocks = ((IStructureElement<Object>) visit.element()).getBlocksToPlace(
                    visit.context(),
                    world,
                    ORIGIN_X + x,
                    ORIGIN_Y + y,
                    ORIGIN_Z + z,
                    trigger,
                    AutoPlaceEnvironment.fromLegacy(CreativeItemSource.INSTANCE, world.player(), chat -> {}));
            return blocks == null ? Collections.emptyList()
                    : CreativeItemSource.INSTANCE.allMatching(blocks.getPredicate());
        } catch (RuntimeException e) {
            StructureLib.LOGGER.debug("Listing the candidates of a structure preview cell failed", e);
            return Collections.emptyList();
        }
    }

    /**
     * Frees the GPU buffers. The mesh draws nothing afterwards.
     */
    public void delete() {
        if (deleted) return;
        deleted = true;
        for (Section section : sections) section.delete();
        sections.clear();
        pending.clear();
        specialTiles.clear();
        StructurePreviewWorld.unload(tiles);
        tiles.clear();
        StructurePreviews.forgetMesh(this);
    }

    /**
     * Meshes the pending section nearest to the focus.
     */
    void meshNext() {
        if (!pendingSorted) sortPending();
        long key = pending.removeLong(pending.size() - 1);
        Section section = new Section(
                CoordinatePacker.unpackX(key),
                CoordinatePacker.unpackY(key),
                CoordinatePacker.unpackZ(key));
        Minecraft mc = Minecraft.getMinecraft();
        int ambientOcclusion = mc.gameSettings.ambientOcclusion;
        int renderPass = ForgeHooksClient.getWorldRenderPass();
        mc.gameSettings.ambientOcclusion = 0;
        try {
            StructurePreviewWorld world = StructurePreviewWorld.get();
            world.load(snapshot, tiles);
            if (mesh(new RenderBlocks(world), section, snapshot.sections().get(key))) sections.add(section);
        } catch (RuntimeException e) {
            section.delete();
            StructureLib.LOGGER
                    .warn("Meshing section {} {} {} of a structure preview failed", section.x, section.y, section.z, e);
        } finally {
            mc.gameSettings.ambientOcclusion = ambientOcclusion;
            setWorldRenderPass(renderPass);
        }
        if (pending.isEmpty()) dropMeshingTiles();
    }

    /**
     * Drops the tile entities that only block renderers asked for, keeping those with special renderers.
     */
    private void dropMeshingTiles() {
        Set<TileEntity> special = new ReferenceOpenHashSet<>(specialTiles);
        tiles.values().removeIf(te -> !special.contains(te));
    }

    private void sortPending() {
        LongComparator farthestFirst = (a, b) -> Double.compare(distanceSq(b), distanceSq(a));
        LongArrays.quickSort(pending.elements(), 0, pending.size(), farthestFirst);
        pendingSorted = true;
    }

    private double distanceSq(long section) {
        double dx = (CoordinatePacker.unpackX(section) << 4) + 8 - focusX;
        double dy = (CoordinatePacker.unpackY(section) << 4) + 8 - focusY;
        double dz = (CoordinatePacker.unpackZ(section) << 4) + 8 - focusZ;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Meshes both passes of {@code section} from {@code blocks} (null for a section without blocks), and returns
     * whether it holds any geometry.
     */
    private boolean mesh(RenderBlocks renderer, Section section, StructurePreviewWorld.Section blocks) {
        boolean empty = true;
        for (int pass = 0; pass < PASSES; pass++) {
            setWorldRenderPass(pass);
            DirectTessellator tess = TessellatorManager.startCapturingDirect(FORMAT);
            boolean emitted = false;
            try {
                tess.startDrawingQuads();
                tess.setTranslation(-ORIGIN_X, -ORIGIN_Y, -ORIGIN_Z);
                for (int layer = 0; layer < 16; layer++) {
                    section.layerStarts[pass][layer] = tess.getVertexCount() / 4 * INDICES_PER_QUAD;
                    emitLayer(renderer, tess, section, blocks, layer, pass);
                }
                section.layerStarts[pass][16] = tess.getVertexCount() / 4 * INDICES_PER_QUAD;
                emitted = true;
            } finally {
                tess.draw();
                tess.setTranslation(0, 0, 0);
                if (!emitted) TessellatorManager.stopCapturingDirect();
            }
            if (tess.isEmpty()) {
                TessellatorManager.stopCapturingDirect();
            } else {
                collectAnimatedSprites(tess);
                section.buffers[pass] = TessellatorManager.stopCapturingDirectToVBO(VertexBufferType.IMMUTABLE);
                empty = false;
            }
        }
        return !empty;
    }

    private void emitLayer(RenderBlocks renderer, DirectTessellator tess, Section section,
            StructurePreviewWorld.Section blocks, int layer, int pass) {
        int baseX = section.x << 4, y = (section.y << 4) + layer, baseZ = section.z << 4;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = baseX + dx, z = baseZ + dz;
                if (!shown.test(x, y, z)) continue;
                Block block = blocks == null ? Blocks.air : blocks.getBlock(x, y, z);
                if (block == Blocks.air || showsHint(CoordinatePacker.pack(x, y, z))) {
                    if (pass == 0) {
                        StructureSnapshot.IconHint hint = snapshot.getIconHint(x, y, z);
                        if (hint != null) emitIconHint(tess, x, y, z, hint);
                    }
                } else if (block.getRenderType() != -1 && block.canRenderInPass(pass)) {
                    renderer.renderBlockByRenderType(block, ORIGIN_X + x, ORIGIN_Y + y, ORIGIN_Z + z);
                }
            }
        }
    }

    /**
     * Corners of the six faces of a cube, in {@code ForgeDirection} order and in the winding {@link RenderBlocks} uses:
     * per vertex the x, y and z corner and the u and v side of the icon.
     */
    private static final int[][] CUBE_FACES = { { 0, 0, 1, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 1, 1, 1 },
            { 1, 1, 1, 1, 1, 1, 1, 0, 1, 0, 0, 1, 0, 0, 0, 0, 1, 1, 0, 1 },
            { 0, 1, 0, 1, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 1 },
            { 0, 1, 1, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 0 },
            { 0, 1, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 1 },
            { 1, 0, 1, 0, 1, 1, 0, 0, 1, 1, 1, 1, 0, 1, 0, 1, 1, 1, 0, 0 } };
    private static final int[][] CUBE_NORMALS = { { 0, -1, 0 }, { 0, 1, 0 }, { 0, 0, -1 }, { 0, 0, 1 }, { -1, 0, 0 },
            { 1, 0, 0 } };

    private static void emitIconHint(DirectTessellator tess, int x, int y, int z, StructureSnapshot.IconHint hint) {
        short[] tint = hint.tint();
        tess.setColorRGBA((int) (tint[0] * .9f), (int) (tint[1] * .95f), tint[2], 255);
        tess.setBrightness(FULL_BRIGHT);
        for (int face = 0; face < 6; face++) {
            IIcon icon = hint.icons()[face];
            if (icon != null) emitCubeFace(tess, face, ORIGIN_X + x, ORIGIN_Y + y, ORIGIN_Z + z, 1, icon);
        }
    }

    /**
     * Emits one face of the cube of edge {@code size} at {@code x0 y0 z0}, textured with the whole of {@code icon}, or
     * untextured if {@code icon} is null.
     */
    static void emitCubeFace(DirectTessellator tess, int face, double x0, double y0, double z0, double size,
            @Nullable IIcon icon) {
        int[] corners = CUBE_FACES[face];
        int[] normal = CUBE_NORMALS[face];
        tess.setNormal(normal[0], normal[1], normal[2]);
        for (int i = 0; i < 20; i += 5) {
            double vx = x0 + corners[i] * size, vy = y0 + corners[i + 1] * size, vz = z0 + corners[i + 2] * size;
            if (icon == null) tess.addVertex(vx, vy, vz);
            else tess.addVertexWithUV(
                    vx,
                    vy,
                    vz,
                    corners[i + 3] == 0 ? icon.getMinU() : icon.getMaxU(),
                    corners[i + 4] == 0 ? icon.getMinV() : icon.getMaxV());
        }
    }

    /**
     * Adds the animated sprites whose area holds the texture coordinates of a captured quad. Each quad is tested at the
     * centre of its four texture coordinates, since a corner can lie on the edge of a neighbouring sprite.
     */
    private void collectAnimatedSprites(DirectTessellator tess) {
        if (tess.getVertexFormat() != FORMAT || AnimatedSpriteIndex.isEmpty()) return;
        ByteBuffer buffer = tess.getWriteBuffer();
        int stride = FORMAT.vertexSize;
        int quads = tess.getVertexCount() / 4;
        for (int quad = 0; quad < quads; quad++) {
            float u = 0, v = 0;
            for (int vertex = 0; vertex < 4; vertex++) {
                int at = (quad * 4 + vertex) * stride + UV_OFFSET;
                u += buffer.getFloat(at);
                v += buffer.getFloat(at + 4);
            }
            TextureAtlasSprite sprite = AnimatedSpriteIndex.find(u / 4, v / 4);
            if (sprite != null) animatedSprites.add(sprite);
        }
    }

    private static void setWorldRenderPass(int pass) {
        try {
            WORLD_RENDER_PASS.setInt(null, pass);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The meshes of one 16³ section.
     */
    public static final class Section {

        private final int x, y, z;
        private final IVertexArrayObject[] buffers = new IVertexArrayObject[PASSES];
        /**
         * Per pass, the first index of every layer, and the index count at the end.
         */
        private final int[][] layerStarts = new int[PASSES][17];

        private Section(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /**
         * The section's x in structure-local section coordinates (block x {@code >> 4}).
         */
        public int x() {
            return x;
        }

        public int y() {
            return y;
        }

        public int z() {
            return z;
        }

        /**
         * Draws layers {@code minY} to {@code maxY} (structure-local, inclusive) of one pass.
         */
        public void draw(int pass, int minY, int maxY) {
            IVertexArrayObject buffer = buffers[pass];
            if (buffer == null) return;
            int base = y << 4;
            int from = Math.max(minY, base) - base, to = Math.min(maxY, base + 15) - base;
            if (from > to) return;
            int first = layerStarts[pass][from], count = layerStarts[pass][to + 1] - first;
            if (count > 0) buffer.render(first, count);
        }

        private void delete() {
            for (IVertexArrayObject buffer : buffers) if (buffer != null) buffer.delete();
        }
    }

    private static final class AngelicaTextures {

        static void markActive(IIcon icon) {
            TextureServices.updateTextureAnimation(icon);
        }
    }
}
