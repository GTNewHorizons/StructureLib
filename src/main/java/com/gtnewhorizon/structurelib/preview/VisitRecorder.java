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
 * Records which element visits each cell of {@code world}, and the walk's context object, during a build run through
 * {@link #record}. Hints spawned in {@code world} during a recording are dropped. Public for FML's event bus.
 */
public final class VisitRecorder {

    @Nullable
    private static World recording;

    private final Object instrument = new Object();
    private final World world;
    private final Long2ObjectMap<StructureSnapshot.CellVisit> visits = new Long2ObjectOpenHashMap<>();

    VisitRecorder(World world) {
        this.world = world;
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

    @SubscribeEvent
    public void onVisit(StructureElementVisitedEvent e) {
        if (e.getInstrumentIdentifier() != instrument || e.getWorld() != world) return;
        long pos = CoordinatePacker.pack(e.getX(), e.getY(), e.getZ());
        visits.put(pos, new StructureSnapshot.CellVisit(e.getElement(), e.getContext(), e.getA(), e.getB(), e.getC()));
    }
}
