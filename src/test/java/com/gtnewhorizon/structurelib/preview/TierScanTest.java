package com.gtnewhorizon.structurelib.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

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
     * An element that places an item whose damage is the trigger's stack size, capped at {@code tiers}, plus
     * {@code shift}.
     */
    private static IStructureElement<Object> element(int tiers, int shift) {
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
                return BlocksToPlace.create(ITEM, Math.min(trigger.stackSize, tiers) + shift);
            }
        };
    }

    private static TierScan.Result scan(Collection<IChannelDefinition> declared, IStructureElement<?>... elements) {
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
        PreviewTiers tiers = scan(Collections.emptyList(), element(3, 0), element(1, 0)).tiers();
        assertEquals(3, tiers.maxTier());
        assertEquals(Collections.emptyMap(), tiers.maxChannelValues());
    }

    @Test
    void listsDeclaredBounds() {
        PreviewTiers tiers = scan(Collections.singletonList(IChannelDefinition.bounded("glass", 1, 7)), element(1, 0))
                .tiers();
        assertEquals(Collections.singletonMap("glass", 7), tiers.maxChannelValues());
    }

    @Test
    void recordsTheLowestTierEachItemIsPlacedAt() {
        Map<Integer, Integer> tiers = new HashMap<>();
        for (PlacedItem item : scan(Collections.emptyList(), element(3, 0), element(1, 2)).placedItems())
            tiers.put(item.stack().getItemDamage(), item.tier());
        Map<Integer, Integer> expected = new HashMap<>();
        expected.put(1, 1);
        expected.put(2, 2);
        expected.put(3, 1);
        assertEquals(expected, tiers);
    }

    @Test
    void widenAddsItemsOnlyTheSizedBuildPlacesAtTheSizedStackSize() {
        Map<String, Integer> baseChannels = new HashMap<>();
        baseChannels.put("glass", 3);
        TierScan.Result base = new TierScan.Result(
                new PreviewTiers(2, baseChannels),
                Collections.singletonList(PlacedItem.atTier(new ItemStack(ITEM, 1, 1), "", 2)));
        Map<String, Integer> sizedChannels = new HashMap<>();
        sizedChannels.put("glass", 1);
        sizedChannels.put("coil", 4);
        TierScan.Result sized = new TierScan.Result(
                new PreviewTiers(9, sizedChannels),
                Arrays.asList(
                        PlacedItem.atTier(new ItemStack(ITEM, 1, 1), "", 1),
                        PlacedItem.atTier(new ItemStack(ITEM, 1, 2), "coil", 4),
                        PlacedItem.atTier(new ItemStack(ITEM, 1, 3), "", 2),
                        PlacedItem.atTier(new ItemStack(ITEM, 1, 4), "", 9)));

        TierScan.Result widened = base.widen(5, sized);

        assertEquals(9, widened.tiers().maxTier());
        Map<String, Integer> channels = new HashMap<>();
        channels.put("glass", 3);
        channels.put("coil", 4);
        assertEquals(channels, widened.tiers().maxChannelValues());
        Map<Integer, String> settings = new HashMap<>();
        for (PlacedItem item : widened.placedItems()) settings
                .put(item.stack().getItemDamage(), item.stackSize() + " " + item.channel() + " " + item.channelValue());
        Map<Integer, String> expected = new HashMap<>();
        expected.put(1, "2  0");
        expected.put(2, "5 coil 4");
        expected.put(3, "5  0");
        expected.put(4, "9  0");
        assertEquals(expected, settings);
    }
}
