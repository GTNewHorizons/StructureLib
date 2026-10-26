package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.MinecraftForge;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Structure previews: snapshots of a controller's built structure, for the NEI preview, holograms and other mods.
 * <p>
 * {@link #getSnapshot} builds and caches snapshots, and {@link #createMesh} meshes them for drawing within a per-frame
 * time budget. Controllers that are not block items, or that need more than placing their block, register an
 * {@link IStructurePreviewSource} with {@link #registerSource}. Use from the client thread only.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviews {

    private static final IStructurePreviewSource BLOCK_SOURCE = new IStructurePreviewSource() {};
    private static final Map<Item, IStructurePreviewSource> SOURCES = new IdentityHashMap<>();
    private static final SnapshotCache CACHE = new SnapshotCache();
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
        StructureSnapshot snapshot = null;
        try {
            snapshot = StructurePreviewBuilder.build(source, controller, settings);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.warn("Building the structure preview of {} failed", controller, e);
        }
        CACHE.put(
                key.detached(),
                Optional.ofNullable(snapshot),
                ConfigurationHandler.INSTANCE.getPreviewCacheEntries(),
                ConfigurationHandler.INSTANCE.getPreviewCacheMegabytes() * 1024L * 1024L);
        return snapshot;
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
            StructurePreviewWorld.release();
        });
    }
}
