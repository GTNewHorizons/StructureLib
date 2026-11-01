package com.gtnewhorizon.structurelib.observer;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.world.World;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.core.StructureLibCore;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

/**
 * Finds world reads made by a recorded structure check outside its recorded cells. The observer requests a check only
 * when a recorded cell changes, so a check whose result depends on such a read can go stale. Each such read should
 * either be recorded, through {@link ObservationRecorder#addCell} or a structure walk, or be covered by a notification
 * of its own.
 * <p>
 * Enabled with {@code -Dstructurelib.traceStructureReads=true}. Reads of the controller's own cell, and reads made
 * inside the world's side effects, such as block writes, neighbour notifications, and chunk loading, are ignored. Each
 * unrecorded read is logged once per structure type and call site, with the cell's offset from the controller and the
 * stack.
 */
public final class ReadTracer {

    public static final boolean TRACING = Boolean.getBoolean(StructureLibCore.TRACE_STRUCTURE_READS_PROPERTY);
    private static final Logger LOG = LogManager.getLogger("StructureLib");
    private static final int LOGGED_FRAMES = 14;
    private static final int KEY_FRAMES = 3;
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<int[]> SIDE_EFFECT_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private ReadTracer() {}

    public static void enterSideEffect() {
        SIDE_EFFECT_DEPTH.get()[0]++;
    }

    public static void exitSideEffect() {
        SIDE_EFFECT_DEPTH.get()[0]--;
    }

    /**
     * Closes the side-effect scopes left open on this thread by a method that threw.
     */
    public static void resetScopes() {
        SIDE_EFFECT_DEPTH.get()[0] = 0;
    }

    public static void onRead(World world, int x, int y, int z) {
        ObservationRecorder recorder = ObservationRecorder.current();
        if (recorder == null || SIDE_EFFECT_DEPTH.get()[0] > 0) return;
        LegacyStructureRecord record = recorder.record();
        if (world != record.world() || x == record.x() && y == record.y() && z == record.z()) return;
        long cell = CoordinatePacker.pack(x, y, z);
        if (recorder.cells.contains(cell) || recorder.unrecordedReads.containsKey(cell)) return;
        recorder.unrecordedReads.put(cell, new Throwable());
    }

    /**
     * Logs the reads made by {@code recorder}'s check outside its recorded cells.
     */
    static void report(LegacyStructureRecord record, ObservationRecorder recorder) {
        for (Long2ObjectMap.Entry<Throwable> e : recorder.unrecordedReads.long2ObjectEntrySet()) {
            long cell = e.getLongKey();
            if (recorder.cells.contains(cell)) continue;
            StackTraceElement[] stack = e.getValue().getStackTrace();
            int site = 0;
            while (site < stack.length && isWorldFrame(stack[site])) site++;
            if (site == stack.length) continue;
            String type = record.controller().structureName();
            StringBuilder key = new StringBuilder(type);
            for (int i = site; i < Math.min(stack.length, site + KEY_FRAMES); i++) key.append(' ').append(stack[i]);
            if (!SEEN.add(key.toString())) continue;
            int x = CoordinatePacker.unpackX(cell), y = CoordinatePacker.unpackY(cell),
                    z = CoordinatePacker.unpackZ(cell);
            StringBuilder trace = new StringBuilder();
            for (int i = site; i < Math.min(stack.length, site + LOGGED_FRAMES); i++)
                trace.append("\n\tat ").append(stack[i]);
            LOG.warn(
                    "The {} at {} {} {} read {} at offset {} {} {}, outside the cells its check records, at {}{}",
                    type,
                    record.x(),
                    record.y(),
                    record.z(),
                    record.world().blockExists(x, y, z) ? record.world().getBlock(x, y, z).getUnlocalizedName()
                            : "an unloaded cell",
                    x - record.x(),
                    y - record.y(),
                    z - record.z(),
                    stack[site],
                    trace);
        }
    }

    private static boolean isWorldFrame(StackTraceElement frame) {
        String owner = frame.getClassName();
        return owner.startsWith("net.minecraft.world.") || owner.equals(ReadTracer.class.getName());
    }
}
