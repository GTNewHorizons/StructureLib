package com.gtnewhorizon.structurelib.observer;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.event.BlockChangeNotifier;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Creates a {@link StructureOverlord} for each observed world and feeds it block changes, chunk loads, and chunk
 * unloads. Controllers start observation through {@link #attachLegacy}.
 * <p>
 * A world is observed when it is the server world {@link DimensionManager} holds for its dimension and every filter
 * added through {@link #addWorldFilter} accepts it. No world is observed while CubicChunks is loaded, as its worlds
 * load blocks by 16³ cube rather than by chunk. Each overlord runs its pass at the end of every server tick, after the
 * other end-of-tick handlers. The block audits of all overlords share one time cap per tick, and the world whose audit
 * goes first rotates each tick.
 */
public final class StructureOverlords {

    private static final List<Predicate<World>> FILTERS = new CopyOnWriteArrayList<>();
    private static final Map<Integer, StructureOverlord> OVERLORDS = new TreeMap<>();
    private static StructureCoordinator coordinator;
    private static int auditRotation;
    private static StructureOverlord[] ordered = new StructureOverlord[0];

    private StructureOverlords() {}

    public static void init() {
        StructureOverlords handler = new StructureOverlords();
        MinecraftForge.EVENT_BUS.register(handler);
        FMLCommonHandler.instance().bus().register(handler);
        BlockChangeNotifier.addListener((world, chunk, x, y, z, oldBlock, newBlock, oldMeta, newMeta) -> {
            StructureOverlord overlord = ((IOverlordHolder) world).structurelib$getOverlord();
            if (overlord != null) overlord.onCellChanged(x, y, z);
        });
    }

    /**
     * Excludes from observation every world {@code accepts} rejects, such as fake worlds a mod builds structures in.
     */
    public static void addWorldFilter(Predicate<World> accepts) {
        FILTERS.add(accepts);
    }

    /**
     * Starts observing the structure of the controller at {@code x y z} of {@code world}, whose own full check
     * validates it, or returns null if the world is not observed. The controller runs its checks through
     * {@link LegacyStructureRecord#runCheck} and ends observation with {@link LegacyStructureRecord#remove}.
     */
    @Nullable
    public static LegacyStructureRecord attachLegacy(World world, int x, int y, int z,
            ILegacyStructureController controller) {
        StructureOverlord overlord = get(world);
        return overlord == null ? null : new LegacyStructureRecord(overlord, coordinator(), world, x, y, z, controller);
    }

    /**
     * The overlord of each observed dimension.
     */
    public static Map<Integer, StructureOverlord> overlords() {
        return Collections.unmodifiableMap(OVERLORDS);
    }

    /**
     * The coordinator, or null if no record was attached since the observed worlds loaded.
     */
    @Nullable
    public static StructureCoordinator coordinatorIfStarted() {
        return coordinator;
    }

    private static StructureCoordinator coordinator() {
        if (coordinator == null) {
            ConfigurationHandler config = ConfigurationHandler.INSTANCE;
            coordinator = new StructureCoordinator(
                    config.getObserverGraceTicks(),
                    config.getObserverUnformedDelayTicks(),
                    config.getObserverUnformedCapTicks(),
                    (long) (config.getObserverCheckBudgetMillis() * 1_000_000));
        }
        return coordinator;
    }

    /**
     * The overlord of {@code world}, or null if it is not observed.
     */
    @Nullable
    public static StructureOverlord get(World world) {
        return ((IOverlordHolder) world).structurelib$getOverlord();
    }

    /**
     * Reports that state of the tile entity at {@code x y z} that structures read has changed, such as a facing, a
     * colour, or a configured value, when no block change shows it. Safe from any thread.
     */
    public static void notifyChanged(World world, int x, int y, int z) {
        StructureOverlord overlord = get(world);
        if (overlord != null) overlord.notifyChanged(x, y, z);
    }

    /**
     * Reports that the block at {@code x y z} was written without going through {@link World#setBlock}. Structures are
     * told only if its capture differs. Safe from any thread.
     */
    public static void notifyBlockChanged(World world, int x, int y, int z) {
        StructureOverlord overlord = get(world);
        if (overlord != null) overlord.onCellChanged(x, y, z);
    }

    /**
     * Reports that the section {@code cx cy cz} was written without going through {@link World#setBlock}. Safe from any
     * thread.
     */
    public static void notifySectionChanged(World world, int cx, int cy, int cz) {
        StructureOverlord overlord = get(world);
        if (overlord != null) overlord.notifySectionChanged(cx, cy, cz);
    }

    private static boolean isObserved(World world) {
        if (world.isRemote || !(world instanceof WorldServer) || Loader.isModLoaded("cubicchunks")) return false;
        if (DimensionManager.getWorld(world.provider.dimensionId) != world) return false;
        for (Predicate<World> filter : FILTERS) if (!filter.test(world)) return false;
        return true;
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load e) {
        if (!isObserved(e.world)) return;
        StructureOverlord overlord = new StructureOverlord(
                CellSource.of((WorldServer) e.world),
                MinecraftServer.getServer().getTickCounter());
        ConfigurationHandler config = ConfigurationHandler.INSTANCE;
        overlord.configureAudit(config.getObserverAuditCycleSeconds() * 20);
        ((IOverlordHolder) e.world).structurelib$setOverlord(overlord);
        OVERLORDS.put(e.world.provider.dimensionId, overlord);
        ordered = OVERLORDS.values().toArray(new StructureOverlord[0]);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload e) {
        StructureOverlord overlord = get(e.world);
        if (overlord == null) return;
        ((IOverlordHolder) e.world).structurelib$setOverlord(null);
        OVERLORDS.values().remove(overlord);
        ordered = OVERLORDS.values().toArray(new StructureOverlord[0]);
        for (ObservationRecord record : overlord.records())
            if (record instanceof LegacyStructureRecord legacy) legacy.remove();
        if (OVERLORDS.isEmpty()) coordinator = null;
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load e) {
        StructureOverlord overlord = get(e.world);
        if (overlord != null) overlord.onChunkLoaded(e.getChunk().xPosition, e.getChunk().zPosition);
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload e) {
        StructureOverlord overlord = get(e.world);
        if (overlord != null) overlord.onChunkUnloading(e.getChunk().xPosition, e.getChunk().zPosition);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase == TickEvent.Phase.START && BypassTracer.TRACING) BypassTracer.resetScopes();
        if (e.phase == TickEvent.Phase.START && ReadTracer.TRACING) ReadTracer.resetScopes();
        if (e.phase != TickEvent.Phase.END || OVERLORDS.isEmpty()) return;
        int tick = MinecraftServer.getServer().getTickCounter();
        long auditBudget = (long) (ConfigurationHandler.INSTANCE.getObserverAuditCapMillis() * 1_000_000);
        StructureOverlord[] overlords = ordered;
        auditRotation = (auditRotation + 1) % overlords.length;
        int first = auditRotation;
        for (int i = 0; i < overlords.length; i++)
            auditBudget -= overlords[(first + i) % overlords.length].runPass(tick, Math.max(0, auditBudget));
        if (coordinator != null) coordinator.tick(tick);
    }
}
