package com.gtnewhorizon.structurelib.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collection;
import java.util.Collections;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IChannelDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

class TierScanTest {

    private static final Item ITEM = new Item();

    /**
     * An element that places an item whose damage is the trigger's stack size, capped at {@code tiers}.
     */
    private static IStructureElement<Object> element(int tiers) {
        return new IStructureElement<Object>() {

            @Override
            public boolean check(Object o, World world, int x, int y, int z) {
                return true;
            }

            @Override
            public boolean spawnHint(Object o, World world, int x, int y, int z, ItemStack trigger) {
                return false;
            }

            @Override
            public boolean placeBlock(Object o, World world, int x, int y, int z, ItemStack trigger) {
                return false;
            }

            @Override
            public BlocksToPlace getBlocksToPlace(Object o, World world, int x, int y, int z, ItemStack trigger,
                    AutoPlaceEnvironment env) {
                return BlocksToPlace.create(ITEM, Math.min(trigger.stackSize, tiers));
            }
        };
    }

    private static PreviewTiers scan(Collection<IChannelDefinition> declared, IStructureElement<?>... elements) {
        Long2ObjectMap<StructureSnapshot.CellVisit> visits = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < elements.length; i++)
            visits.put(CoordinatePacker.pack(i, 0, 0), new StructureSnapshot.CellVisit(elements[i], null, 0, 0, 0));
        return TierScan.scan(
                null,
                AutoPlaceEnvironment.fromLegacy(null, null, chat -> {}),
                new ItemStack(ITEM),
                visits,
                declared);
    }

    @Test
    void stopsAtTheFirstRepeatedAnswer() {
        PreviewTiers tiers = scan(Collections.emptyList(), element(3), element(1));
        assertEquals(3, tiers.maxTier());
        assertEquals(Collections.emptyMap(), tiers.maxChannelValues());
    }

    @Test
    void listsDeclaredBounds() {
        PreviewTiers tiers = scan(Collections.singletonList(IChannelDefinition.bounded("glass", 1, 7)), element(1));
        assertEquals(Collections.singletonMap("glass", 7), tiers.maxChannelValues());
    }
}
