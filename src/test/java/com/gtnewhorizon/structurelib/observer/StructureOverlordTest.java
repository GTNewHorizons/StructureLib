package com.gtnewhorizon.structurelib.observer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;

class StructureOverlordTest {

    private static final Block STONE = new Block(Material.rock) {};
    private static final Block GLASS = new Block(Material.glass) {};

    private final Long2ObjectOpenHashMap<Block> world = new Long2ObjectOpenHashMap<>();
    private final StructureOverlord overlord = new StructureOverlord((x, y, z, out) -> {
        out.set(world.getOrDefault(CoordinatePacker.pack(x, y, z), STONE), 0, 0, (byte) 0);
        return true;
    }, 0);

    private static final class Recorder extends ObservationRecord {

        final List<LongArrayList> passes = new ArrayList<>();
        Runnable onChange = () -> {};

        @Override
        protected void onCellsChanged(LongList changedCells) {
            passes.add(new LongArrayList(changedCells));
            onChange.run();
        }
    }

    private Recorder observing(long... cells) {
        Recorder recorder = new Recorder();
        overlord.observe(recorder, LongArrayList.wrap(cells));
        return recorder;
    }

    private void set(long cell, Block block) {
        world.put(cell, block);
        overlord.onCellChanged(
                CoordinatePacker.unpackX(cell),
                CoordinatePacker.unpackY(cell),
                CoordinatePacker.unpackZ(cell));
    }

    @Test
    void sectionKeysFloorTowardNegativeInfinity() {
        assertNotEquals(StructureOverlord.sectionKey(16, 0, 0), StructureOverlord.sectionKey(15, 0, 0));
        assertEquals(StructureOverlord.sectionKey(15, 0, 0), StructureOverlord.sectionKey(0, 0, 0));
        assertNotEquals(StructureOverlord.sectionKey(0, 0, 0), StructureOverlord.sectionKey(-1, 0, 0));
        assertEquals(StructureOverlord.sectionKey(-1, 0, 0), StructureOverlord.sectionKey(-16, 0, 0));
        assertNotEquals(StructureOverlord.sectionKey(-16, 0, 0), StructureOverlord.sectionKey(-17, 0, 0));
    }

    @Test
    void recordsSharingACellAreBothTold() {
        long cell = CoordinatePacker.pack(-17, 64, 5);
        Recorder a = observing(cell, CoordinatePacker.pack(0, 64, 0));
        Recorder b = observing(cell);
        set(cell, GLASS);
        overlord.runPass(1);
        assertEquals(LongArrayList.wrap(new long[] { cell }), a.passes.get(0));
        assertEquals(LongArrayList.wrap(new long[] { cell }), b.passes.get(0));
    }

    @Test
    void firstCapturesStayWithTheirCells() {
        long glass = CoordinatePacker.pack(1, 64, 0), stone = CoordinatePacker.pack(0, 64, 0);
        world.put(glass, GLASS);
        Recorder recorder = observing(glass, stone);
        set(stone, GLASS);
        overlord.runPass(1);
        assertEquals(LongArrayList.wrap(new long[] { stone }), recorder.passes.get(0));
    }

    @Test
    void auditFindsUnreportedChangesWithinOneCycle() {
        long first = CoordinatePacker.pack(1, 64, 1), second = CoordinatePacker.pack(40, 64, 1);
        Recorder recorder = observing(first, second);
        overlord.configureAudit(2);
        world.put(second, GLASS);
        overlord.runPass(1);
        overlord.runPass(2);
        assertEquals(1, recorder.passes.size());
        assertEquals(LongArrayList.wrap(new long[] { second }), recorder.passes.get(0));
    }

    @Test
    void offThreadNotificationsJoinTheNextPass() throws InterruptedException {
        long cell = CoordinatePacker.pack(3, 70, -3);
        Recorder recorder = observing(cell);
        world.put(cell, GLASS);
        Thread other = new Thread(() -> overlord.onCellChanged(3, 70, -3));
        other.start();
        other.join();
        overlord.runPass(1);
        assertEquals(1, recorder.passes.size());
    }

    @Test
    void notificationsDuringAPassGoToTheNextPass() {
        long first = CoordinatePacker.pack(1, 64, 1), second = CoordinatePacker.pack(2, 64, 1);
        Recorder recorder = observing(first, second);
        recorder.onChange = () -> { if (recorder.passes.size() == 1) set(second, GLASS); };
        set(first, GLASS);
        overlord.runPass(1);
        assertEquals(1, recorder.passes.size());
        overlord.runPass(2);
        assertEquals(2, recorder.passes.size());
        assertTrue(recorder.passes.get(1).contains(second));
    }
}
