package com.gtnewhorizon.structurelib.preview;

import javax.annotation.Nullable;

import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureEvent.StructureElementVisitedEvent;
import com.gtnewhorizon.structurelib.StructureLibAPI;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Records which element visits each cell of {@code world} during a build run through {@link #record}, and optionally
 * the object the walk passes to it. While a recording runs, the hints its build spawns in {@code world} are dropped.
 * Public for FML's event bus.
 */
public final class VisitRecorder {

    @Nullable
    private static World recording;

    private final Object instrument = new Object();
    private final World world;
    private final Long2ObjectMap<StructureSnapshot.CellVisit> visits = new Long2ObjectOpenHashMap<>();
    @Nullable
    private final Long2ObjectMap<Object> contexts;

    VisitRecorder(World world, boolean recordContexts) {
        this.world = world;
        this.contexts = recordContexts ? new Long2ObjectOpenHashMap<>() : null;
    }

    /**
     * Whether a recording runs in {@code world}.
     */
    public static boolean isRecording(World world) {
        return recording == world;
    }

    /**
     * Runs {@code build} with the instrument enabled on this thread.
     *
     * @throws IllegalStateException if the instrument is already enabled on this thread
     */
    void record(Runnable build) {
        StructureLibAPI.enableInstrument(instrument);
        MinecraftForge.EVENT_BUS.register(this);
        recording = world;
        try {
            build.run();
        } finally {
            recording = null;
            MinecraftForge.EVENT_BUS.unregister(this);
            StructureLibAPI.disableInstrument();
        }
    }

    /**
     * The visits keyed by {@link CoordinatePacker#pack(int, int, int)} of the world position. A cell visited more than
     * once keeps its last visit.
     */
    Long2ObjectMap<StructureSnapshot.CellVisit> visits() {
        return visits;
    }

    /**
     * The object the walk passed to the element of each visited cell, keyed like {@link #visits}, or null if this
     * recorder does not record them.
     */
    @Nullable
    Long2ObjectMap<Object> contexts() {
        return contexts;
    }

    @SubscribeEvent
    public void onVisit(StructureElementVisitedEvent e) {
        if (e.getInstrumentIdentifier() != instrument || e.getWorld() != world) return;
        long pos = CoordinatePacker.pack(e.getX(), e.getY(), e.getZ());
        visits.put(pos, new StructureSnapshot.CellVisit(e.getElement(), e.getA(), e.getB(), e.getC()));
        if (contexts != null) contexts.put(pos, e.getContext());
    }
}
