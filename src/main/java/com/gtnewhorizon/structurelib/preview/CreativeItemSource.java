package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.structure.IItemSource;

import codechicken.nei.ItemList;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * An {@link IItemSource} that holds an unlimited amount of every item, for building previews.
 * <p>
 * Items come from NEI's item list when NEI is loaded, otherwise from every item's creative sub items.
 */
@SideOnly(Side.CLIENT)
public final class CreativeItemSource implements IItemSource {

    public static final CreativeItemSource INSTANCE = new CreativeItemSource();

    private static final boolean NEI = Loader.isModLoaded("NotEnoughItems");

    private List<ItemStack> registryItems;

    private CreativeItemSource() {}

    @Nonnull
    @Override
    public Map<ItemStack, Integer> take(Predicate<ItemStack> predicate, boolean simulate, int count) {
        for (ItemStack stack : items()) {
            if (predicate.test(stack)) return Collections.singletonMap(stack.copy(), count);
        }
        return Collections.emptyMap();
    }

    /**
     * Copies of every listed item that {@code predicate} accepts.
     */
    public List<ItemStack> allMatching(Predicate<ItemStack> predicate) {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : items()) {
            if (predicate.test(stack)) result.add(stack.copy());
        }
        return result;
    }

    @Override
    public boolean takeOne(ItemStack stack, boolean simulate) {
        return true;
    }

    @Override
    public boolean takeAll(ItemStack stack, boolean simulate) {
        return true;
    }

    private List<ItemStack> items() {
        if (NEI && ItemList.loadFinished) return ItemList.items;
        if (registryItems == null) registryItems = registryItems();
        return registryItems;
    }

    @SuppressWarnings("unchecked")
    private static List<ItemStack> registryItems() {
        List<ItemStack> items = new ArrayList<>();
        for (Item item : (Iterable<Item>) Item.itemRegistry) {
            try {
                item.getSubItems(item, null, items);
            } catch (RuntimeException ignored) {
                // Some items need a creative tab to list their sub items.
            }
        }
        return items;
    }
}
