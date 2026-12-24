package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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
 * Items come from NEI's item list when NEI is loaded, otherwise from every item's creative sub items. A take hands out
 * the first listed item its predicate accepts, but tries the items this source handed out last before the list, as a
 * build asks for the same few items many times and a full pack lists tens of thousands. Each build uses a new source,
 * so its choices do not depend on earlier builds.
 */
@SideOnly(Side.CLIENT)
public final class CreativeItemSource implements IItemSource {

    public static final CreativeItemSource INSTANCE = new CreativeItemSource();

    private static final boolean NEI = Loader.isModLoaded("NotEnoughItems");

    private static final int RECENT_ITEMS = 16;

    private static List<ItemStack> registryItems;

    private final ArrayDeque<ItemStack> recent = new ArrayDeque<>();

    CreativeItemSource() {}

    @Nonnull
    @Override
    public Map<ItemStack, Integer> take(Predicate<ItemStack> predicate, boolean simulate, int count) {
        ItemStack found = find(predicate);
        return found == null ? Collections.emptyMap() : Collections.singletonMap(found.copy(), count);
    }

    @Nullable
    private ItemStack find(Predicate<ItemStack> predicate) {
        for (ItemStack stack : recent) {
            if (predicate.test(stack)) return stack;
        }
        for (ItemStack stack : items()) {
            if (!predicate.test(stack)) continue;
            if (recent.size() == RECENT_ITEMS) recent.removeLast();
            recent.addFirst(stack);
            return stack;
        }
        return null;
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

    private static List<ItemStack> items() {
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
