package com.gtnewhorizon.structurelib.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.structurelib.observer.CellState;

class CellMatchersTest {

    private static final Block STONE = new Block(Material.rock) {

        @Override
        public int damageDropped(int meta) {
            return meta;
        }
    };
    private static final Block GLASS = new Block(Material.glass) {};

    private static CellState state(Block block, int meta, byte flags) {
        CellState state = new CellState();
        state.set(block, meta, 0, flags);
        return state;
    }

    @Test
    void chainKeysTellAlternativesApart() {
        ICellMatcher chain = CellMatchers
                .chain(new ICellMatcher[] { CellMatchers.ofBlock(STONE, 0), CellMatchers.ofBlockAnyMeta(GLASS) });
        int stone = chain.match(state(STONE, 0, (byte) 0), 0);
        int glass = chain.match(state(GLASS, 3, (byte) 0), 0);
        assertNotEquals(ICellMatcher.FAIL, stone);
        assertNotEquals(ICellMatcher.FAIL, glass);
        assertNotEquals(stone, glass);
        assertEquals(glass, chain.match(state(GLASS, 5, (byte) 0), 0));
        assertEquals(ICellMatcher.FAIL, chain.match(state(STONE, 1, (byte) 0), 0));
    }
}
