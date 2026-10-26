package com.gtnewhorizon.structurelib.preview;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Structure previews: snapshots of a controller's built structure, for the NEI preview, holograms and other mods.
 * <p>
 * {@link #getSnapshot} builds and caches snapshots. Controllers that are not block items, or that need more than
 * placing their block, register an {@link IStructurePreviewSource} with {@link #registerSource}. Use from the client
 * thread only.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviews {

    private static final IStructurePreviewSource BLOCK_SOURCE = new IStructurePreviewSource() {};
    private static final Map<Item, IStructurePreviewSource> SOURCES = new IdentityHashMap<>();
    private static final SnapshotCache CACHE = new SnapshotCache();

    private StructurePreviews() {}

    public static void init() {
        FMLCommonHandler.instance().bus().register(new StructurePreviews());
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

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        Minecraft.getMinecraft().func_152344_a(() -> {
            CACHE.clear();
            StructurePreviewWorld.release();
        });
    }
}
