package com.gtnewhorizon.structurelib.observer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.structure.CellMatchers;
import com.gtnewhorizon.structurelib.structure.ICellMatcher;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

class LegacyStructureRecordTest {

    private static final Block STONE = new Block(Material.rock) {};
    private static final Block GLASS = new Block(Material.glass) {};
    private static final long CELL = CoordinatePacker.pack(4, 64, 4);

    private static final Block MACHINE = new Block(Material.iron) {

        @Override
        public boolean hasTileEntity(int meta) {
            return true;
        }
    };

    private final Long2ObjectOpenHashMap<Block> world = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap metas = new Long2IntOpenHashMap();
    private final StructureOverlord overlord = new StructureOverlord((x, y, z, out) -> {
        long cell = CoordinatePacker.pack(x, y, z);
        out.set(world.getOrDefault(cell, STONE), metas.get(cell), 0, (byte) 0);
        return true;
    }, 0);
    private final StructureCoordinator coordinator = new StructureCoordinator(50, 10, 50, Long.MAX_VALUE);
    private int checksDue;
    private final LegacyStructureRecord record = new LegacyStructureRecord(
            overlord,
            coordinator,
            null,
            0,
            64,
            0,
            due -> checksDue++);

    private void check(boolean result) {
        record.runCheck(() -> {
            ObservationRecorder.current().addCell(4, 64, 4);
            return result;
        });
    }

    private static IStructureElement<Object> element(ICellMatcher matcher) {
        return new IStructureElement<Object>() {

            @Override
            public boolean check(Object o, World world, int x, int y, int z) {
                return true;
            }

            @Override
            public ICellMatcher matcher() {
                return matcher;
            }

            @Override
            public boolean spawnHint(Object o, World world, int x, int y, int z, ItemStack trigger) {
                return false;
            }

            @Override
            public boolean placeBlock(Object o, World world, int x, int y, int z, ItemStack trigger) {
                return false;
            }
        };
    }

    private void visitedBy(IStructureElement<Object> element) {
        record.runCheck(() -> {
            ObservationRecorder.current().visit(null, element, 4, 64, 4);
            return true;
        });
    }

    private void change(Block block, int meta) {
        world.put(CELL, block);
        metas.put(CELL, meta);
        overlord.onCellChanged(4, 64, 4);
        overlord.runPass(1);
    }

    @Test
    void changesThatKeepEveryKeyRequestNoCheck() {
        visitedBy(element(CellMatchers.ofBlockAnyMeta(STONE)));
        change(STONE, 3);
        assertEquals(LegacyStructureRecord.NONE, record.dueTick());
        change(GLASS, 0);
        assertNotEquals(LegacyStructureRecord.NONE, record.dueTick());
    }

    @Test
    void tileEntityCellsAlwaysRequestACheck() {
        world.put(CELL, MACHINE);
        visitedBy(element(CellMatchers.ofBlockAnyMeta(MACHINE)));
        change(MACHINE, 1);
        assertNotEquals(LegacyStructureRecord.NONE, record.dueTick());
    }

    @Test
    void aCheckThatRequestsAnotherKeepsTheRequest() {
        record.runCheck(() -> {
            record.requestCheck();
            return true;
        });
        assertNotEquals(LegacyStructureRecord.NONE, record.dueTick());
    }

    @Test
    void formedGraceTimerRunsOnceAndDoesNotRestart() {
        check(true);
        record.requestCheck(100);
        record.requestCheck(120);
        assertEquals(150, record.dueTick());
        coordinator.tick(149);
        assertEquals(0, checksDue);
        coordinator.tick(150);
        assertEquals(1, checksDue);
        coordinator.tick(151);
        assertEquals(1, checksDue);
    }

    @Test
    void unformedDelayRestartsUpToTheCap() {
        check(false);
        record.requestCheck(100);
        assertEquals(110, record.dueTick());
        record.requestCheck(105);
        assertEquals(115, record.dueTick());
        record.requestCheck(145);
        assertEquals(150, record.dueTick());
    }

    @Test
    void unloadedRecordedCellPassesUntilItsCaptureChanges() {
        check(false);
        assertNull(record.unloadedCellPasses(CELL));
        check(true);
        assertTrue(record.unloadedCellPasses(CELL));
        world.put(CELL, GLASS);
        overlord.onCellChanged(4, 64, 4);
        overlord.runPass(1);
        assertFalse(record.unloadedCellPasses(CELL));
    }

    @Test
    void aCheckThatMetUnloadedCellsIsRequestedAgainWhenTheirChunkLoads() {
        record.runCheck(() -> {
            ObservationRecorder.current().visitUnloaded(null, element(null), 4, 64, 4);
            return true;
        });
        overlord.onChunkLoaded(1, 0);
        overlord.runPass(1);
        assertEquals(LegacyStructureRecord.NONE, record.dueTick());
        overlord.onChunkLoaded(0, 0);
        overlord.runPass(2);
        assertNotEquals(LegacyStructureRecord.NONE, record.dueTick());

        coordinator.tick(record.dueTick());
        check(true);
        overlord.onChunkLoaded(0, 0);
        overlord.runPass(3);
        assertEquals(LegacyStructureRecord.NONE, record.dueTick());
    }
}
