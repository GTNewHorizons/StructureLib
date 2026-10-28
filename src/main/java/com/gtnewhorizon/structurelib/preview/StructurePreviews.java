package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.MinecraftForge;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Snapshots of a controller's built structure, for the NEI preview, holograms, and other mods.
 * <p>
 * {@link #getSnapshot} builds and caches snapshots, and {@link #createMesh} meshes them for drawing within a per-frame
 * time budget. A mesh draws in the caller's current GL transform. {@link #query} reads a snapshot through a world, and
 * {@link #getTiers} finds the tiers and channel values that change a structure. Controllers that are not block items,
 * or that need more than placing their block, register an {@link IStructurePreviewSource} with {@link #registerSource}.
 * Use from the client thread only.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviews {

    private static final IStructurePreviewSource BLOCK_SOURCE = new IStructurePreviewSource() {};
    private static final Map<Item, IStructurePreviewSource> SOURCES = new IdentityHashMap<>();
    private static final SnapshotCache CACHE = new SnapshotCache();
    private static final Map<SnapshotCache.Key, Optional<TierScan.Result>> SCANS = new HashMap<>();
    private static final List<StructureMesh> MESHES = new ArrayList<>();
    private static long sectionNanos;

    private StructurePreviews() {}

    public static void init() {
        StructurePreviews handler = new StructurePreviews();
        FMLCommonHandler.instance().bus().register(handler);
        MinecraftForge.EVENT_BUS.register(handler);
    }

    /**
     * Makes {@code source} place the controllers of {@code item}, replacing any earlier source of that item.
     */
    public static void registerSource(Item item, IStructurePreviewSource source) {
        SOURCES.put(item, source);
        CACHE.clear();
        SCANS.clear();
    }

    /**
     * The source that places {@code controller}, or null if it has none.
     */
    @Nullable
    public static IStructurePreviewSource getSource(ItemStack controller) {
        IStructurePreviewSource source = SOURCES.get(controller.getItem());
        if (source != null) return source;
        return controller.getItem() instanceof ItemBlock ? BLOCK_SOURCE : null;
    }

    /**
     * The snapshot of {@code controller}'s structure built with {@code settings}, from the cache or built now, or null
     * if the controller has no structure or its build failed.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    @Nullable
    public static StructureSnapshot getSnapshot(ItemStack controller, PreviewSettings settings) {
        StructurePreviewBuilder.checkCanBuild();
        IStructurePreviewSource source = getSource(controller);
        if (source == null) return null;
        SnapshotCache.Key key = SnapshotCache.Key.of(source, controller, settings);
        Optional<StructureSnapshot> cached = CACHE.get(key);
        if (cached != null) return cached.orElse(null);
        StructureSnapshot snapshot = tryBuild(source, controller, settings);
        cache(key, snapshot);
        return snapshot;
    }

    @Nullable
    static StructureSnapshot tryBuild(IStructurePreviewSource source, ItemStack controller, PreviewSettings settings) {
        try {
            return StructurePreviewBuilder.build(source, controller, settings);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.warn("Building the structure preview of {} failed", controller, e);
            return null;
        }
    }

    /**
     * The tiers and channel values that change the structure {@code controller} places, found once per controller with
     * a {@link StructureScan}, or null if it has no structure or its build failed.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    @Nullable
    public static PreviewTiers getTiers(ItemStack controller) {
        StructureScan scan = startScan(controller);
        while (!scan.isDone()) scan.step();
        return scan.tiers();
    }

    /**
     * The scan of the structure {@code controller} places: already done if the controller was scanned before, and
     * otherwise a new scan whose result is kept once it finishes.
     */
    public static StructureScan startScan(ItemStack controller) {
        IStructurePreviewSource source = getSource(controller);
        if (source == null) return StructureScan.finished(null);
        SnapshotCache.Key key = SnapshotCache.Key.of(source, controller, PreviewSettings.DEFAULT);
        Optional<TierScan.Result> kept = SCANS.get(key);
        return kept != null ? StructureScan.finished(kept.orElse(null)) : new StructureScan(source, controller, key);
    }

    static void keepScan(SnapshotCache.Key key, @Nullable TierScan.Result result) {
        SCANS.put(key.detached(), Optional.ofNullable(result));
    }

    static PreviewSettings stackSettings(int stackSize) {
        return new PreviewSettings(stackSize, Collections.emptyMap(), PreviewSettings.DEFAULT.facing());
    }

    private static void cache(SnapshotCache.Key key, @Nullable StructureSnapshot snapshot) {
        CACHE.put(
                key.detached(),
                Optional.ofNullable(snapshot),
                ConfigurationHandler.INSTANCE.getPreviewCacheEntries(),
                ConfigurationHandler.INSTANCE.getPreviewCacheMegabytes() * 1024L * 1024L);
    }

    /**
     * Runs code against a snapshot loaded into the preview world.
     */
    @FunctionalInterface
    public interface SnapshotQuery<T> {

        /**
         * Runs with the snapshot in {@code world}, its structure-local cell {@code x y z} at
         * {@code originX + x, originY + y, originZ + z}. {@code player} stands in the preview world. The world ignores
         * block changes.
         */
        T run(World world, EntityPlayer player, int originX, int originY, int originZ);
    }

    /**
     * Runs {@code query} with {@code snapshot} loaded into the preview world, for code that reads a structure through a
     * world, such as asking its elements what they accept. Tile entities are created from the snapshot as they are
     * asked for and dropped afterwards. The query cannot build a preview or run another query, since either replaces
     * the preview world's contents.
     *
     * @throws IllegalStateException off the client thread, while the client is not connected to a world, or if the
     *                               query builds a preview or runs another query
     */
    public static <T> T query(StructureSnapshot snapshot, SnapshotQuery<T> query) {
        StructurePreviewBuilder.checkCanBuild();
        if (StructurePreviewWorld.querying) throw new IllegalStateException("Snapshot queries cannot be nested");
        StructurePreviewWorld world = StructurePreviewWorld.get();
        Long2ObjectMap<TileEntity> tiles = new Long2ObjectOpenHashMap<>();
        world.load(snapshot, tiles);
        StructurePreviewWorld.querying = true;
        try {
            return query.run(
                    world,
                    world.player(),
                    StructurePreviewWorld.ORIGIN_X,
                    StructurePreviewWorld.ORIGIN_Y,
                    StructurePreviewWorld.ORIGIN_Z);
        } finally {
            StructurePreviewWorld.querying = false;
            StructurePreviewWorld.unload(tiles);
        }
    }

    /**
     * The items accepted by the element of the structure-local cell {@code x y z} of {@code snapshot} when built with
     * {@code trigger}, or an empty list if the cell has no element or the element cannot list them.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    @SuppressWarnings("unchecked")
    public static List<ItemStack> candidates(StructureSnapshot snapshot, int x, int y, int z, ItemStack trigger) {
        StructureSnapshot.CellVisit visit = snapshot.getVisit(x, y, z);
        if (visit == null) return Collections.emptyList();
        return query(snapshot, (world, player, originX, originY, originZ) -> {
            try {
                IStructureElement.BlocksToPlace blocks = ((IStructureElement<Object>) visit.element()).getBlocksToPlace(
                        visit.context(),
                        world,
                        originX + x,
                        originY + y,
                        originZ + z,
                        trigger,
                        AutoPlaceEnvironment.fromLegacy(CreativeItemSource.INSTANCE, player, chat -> {}));
                return blocks == null ? Collections.emptyList()
                        : CreativeItemSource.INSTANCE.allMatching(blocks.getPredicate());
            } catch (RuntimeException e) {
                StructureLib.LOGGER.debug("Listing the candidates of a structure preview cell failed", e);
                return Collections.emptyList();
            }
        });
    }

    /**
     * Starts meshing the cells of {@code snapshot} that {@code shown} accepts. The caller deletes the mesh once it no
     * longer draws it.
     *
     * @param hintsOverBlocks whether a cell's icon hint is drawn in place of its block
     */
    public static StructureMesh createMesh(StructureSnapshot snapshot, StructureMesh.CellFilter shown,
            boolean hintsOverBlocks) {
        StructureMesh mesh = new StructureMesh(snapshot, shown, hintsOverBlocks);
        MESHES.add(mesh);
        return mesh;
    }

    static void forgetMesh(StructureMesh mesh) {
        MESHES.remove(mesh);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START || MESHES.isEmpty() || Minecraft.getMinecraft().theWorld == null) return;
        long start = System.nanoTime();
        long budget = (long) (ConfigurationHandler.INSTANCE.getPreviewMeshBudgetMillis() * 1e6);
        boolean meshed = false;
        for (StructureMesh mesh : MESHES) {
            while (!mesh.isComplete()) {
                long before = System.nanoTime();
                if (meshed && before - start + sectionNanos > budget) return;
                mesh.meshNext();
                sectionNanos += (System.nanoTime() - before - sectionNanos) / 4;
                meshed = true;
            }
        }
    }

    @SubscribeEvent
    public void onTextureStitch(TextureStitchEvent.Post e) {
        if (e.map.getTextureType() == 0) AnimatedSpriteIndex.clear();
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        Minecraft.getMinecraft().func_152344_a(() -> {
            for (StructureMesh mesh : new ArrayList<>(MESHES)) mesh.delete();
            CACHE.clear();
            SCANS.clear();
            StructurePreviewWorld.release();
        });
    }
}
