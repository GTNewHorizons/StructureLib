package com.gtnewhorizon.structurelib.observer;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.gtnewhorizon.structurelib.core.StructureLibCore;

/**
 * Finds code that writes blocks into chunk storage without going through {@code World.setBlock} or
 * {@code World.setBlockMetadataWithNotify}, so the structure observer is not told. Only the block audit sees such
 * writes, so each writer that matters should report its writes through {@link StructureOverlords}.
 * <p>
 * Enabled with {@code -Dstructurelib.traceBypassWrites=true}, for short diagnostic runs, as each bypassing write walks
 * the stack. A storage write made outside those two methods, chunk provision, and chunk reads from disk is a bypass.
 * Its call site, the first frame outside the chunk classes, is logged once with its stack. Writers that report their
 * direct writes, such as AE2's spatial storage, are logged like any other.
 */
public final class BypassTracer {

    public static final boolean TRACING = Boolean.getBoolean(StructureLibCore.TRACE_BYPASS_WRITES_PROPERTY);
    private static final Logger LOG = LogManager.getLogger("StructureLib");
    private static final int LOGGED_FRAMES = 12;
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
    private static final String CHUNK_LOADER = "net.minecraft.world.chunk.storage.AnvilChunkLoader";

    private BypassTracer() {}

    /**
     * Starts a scope whose storage writes are known to the observer, or of no interest to it.
     */
    public static void enter() {
        DEPTH.get()[0]++;
    }

    public static void exit() {
        DEPTH.get()[0]--;
    }

    /**
     * Closes the scopes left open on this thread by a write method that threw.
     */
    public static void resetScopes() {
        DEPTH.get()[0] = 0;
    }

    public static void onStorageWrite() {
        if (DEPTH.get()[0] > 0) return;
        StackTraceElement[] stack = new Throwable().getStackTrace();
        for (StackTraceElement frame : stack) if (frame.getClassName().equals(CHUNK_LOADER)) return;
        int site = 0;
        while (site < stack.length && isStorageFrame(stack[site])) site++;
        if (site == stack.length || !SEEN.add(stack[site].toString())) return;
        StringBuilder trace = new StringBuilder();
        for (int i = site; i < Math.min(stack.length, site + LOGGED_FRAMES); i++)
            trace.append("\n\tat ").append(stack[i]);
        LOG.warn("Block written into chunk storage without notifying structures, at {}{}", stack[site], trace);
    }

    private static boolean isStorageFrame(StackTraceElement frame) {
        String owner = frame.getClassName();
        return owner.startsWith("net.minecraft.world.chunk.") || owner.equals(BypassTracer.class.getName());
    }
}
