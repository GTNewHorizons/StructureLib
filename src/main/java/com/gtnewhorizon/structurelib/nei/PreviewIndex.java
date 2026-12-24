package com.gtnewhorizon.structurelib.nei;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.preview.IStructurePreviewSource;
import com.gtnewhorizon.structurelib.preview.PlacedItem;
import com.gtnewhorizon.structurelib.preview.StructurePreviews;
import com.gtnewhorizon.structurelib.preview.StructureScan;

import codechicken.nei.ItemList;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The items in NEI's item list that place a structure controller, and the structures each item is placed in.
 * <p>
 * Once NEI has loaded its item list, the list is indexed on the client thread under a per-tick time budget, scanning
 * each controller's structure with a {@link StructureScan}. The list is indexed again only if NEI lists a different
 * number of items. The results can be read from any thread, since NEI runs recipe lookups on worker threads.
 */
@SideOnly(Side.CLIENT)
public final class PreviewIndex implements ItemList.ItemsLoadedCallback {

    private static final long BUDGET_NANOS = 2_000_000;

    @Desugar
    private record Key(Item item, int damage) {

        static Key of(ItemStack stack) {
            return new Key(stack.getItem(), stack.getItemDamage());
        }
    }

    /**
     * A controller whose structure places an item, with the placement.
     */
    @Desugar
    record Use(ItemStack controller, PlacedItem placed) {}

    private static volatile Set<Key> controllers = Collections.emptySet();
    private static volatile Map<Key, List<Use>> uses = Collections.emptyMap();
    private static volatile boolean itemsLoaded;
    private static int indexedListSize = -1;
    @Nullable
    private static List<ItemStack> pending;
    private static int next;
    private static List<ItemStack> foundControllers;
    @Nullable
    private static Map<Key, List<Use>> foundUses;
    @Nullable
    private static StructureScan scan;

    /**
     * Whether {@code stack} places a structure controller, as of the last finished indexing.
     */
    public static boolean isController(ItemStack stack) {
        return stack.getItem() != null && controllers.contains(Key.of(stack));
    }

    /**
     * The structures that place {@code stack}, as of the last finished indexing.
     */
    static List<Use> usesOf(ItemStack stack) {
        if (stack.getItem() == null) return Collections.emptyList();
        Map<Key, List<Use>> uses = PreviewIndex.uses;
        List<Use> exact = uses.getOrDefault(Key.of(stack), Collections.emptyList());
        List<Use> anyDamage = uses
                .getOrDefault(new Key(stack.getItem(), OreDictionary.WILDCARD_VALUE), Collections.emptyList());
        if (anyDamage.isEmpty() || stack.getItemDamage() == OreDictionary.WILDCARD_VALUE) return exact;
        List<Use> all = new ArrayList<>(exact);
        all.addAll(anyDamage);
        return all;
    }

    @Override
    public void itemsLoaded() {
        itemsLoaded = true;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        World world = Minecraft.getMinecraft().theWorld;
        if (itemsLoaded && world != null) {
            itemsLoaded = false;
            if (ItemList.items.size() != indexedListSize) {
                indexedListSize = ItemList.items.size();
                pending = new ArrayList<>(ItemList.items);
                next = 0;
                foundControllers = new ArrayList<>();
                foundUses = null;
                scan = null;
            }
        }
        if (pending == null || world == null) return;
        long start = System.nanoTime();
        do {
            if (foundUses == null) findController(world);
            else if (!indexUses()) return;
        } while (System.nanoTime() - start < BUDGET_NANOS);
    }

    private static void findController(World world) {
        if (next < pending.size()) {
            ItemStack stack = pending.get(next++);
            if (placesController(world, stack)) {
                ItemStack controller = stack.copy();
                controller.stackSize = 1;
                foundControllers.add(controller);
            }
            return;
        }
        Set<Key> keys = new HashSet<>();
        for (ItemStack controller : foundControllers) keys.add(Key.of(controller));
        controllers = Collections.unmodifiableSet(keys);
        pending = foundControllers;
        next = 0;
        foundUses = new HashMap<>();
    }

    /**
     * Runs one build of the current controller's scan, and returns false once every controller is indexed.
     */
    private static boolean indexUses() {
        if (scan == null) {
            if (next == pending.size()) {
                uses = Collections.unmodifiableMap(foundUses);
                pending = null;
                foundControllers = null;
                foundUses = null;
                return false;
            }
            scan = StructurePreviews.startScan(pending.get(next++));
        }
        ItemStack controller = pending.get(next - 1);
        try {
            scan.step();
        } catch (IllegalStateException e) {
            StructureLib.LOGGER.debug("Scanning the structure of {} for its items failed", controller, e);
            scan = null;
            return true;
        }
        if (scan.isDone()) {
            for (PlacedItem placed : scan.placedItems()) foundUses
                    .computeIfAbsent(Key.of(placed.stack()), key -> new ArrayList<>()).add(new Use(controller, placed));
            scan = null;
        }
        return true;
    }

    private static boolean placesController(World world, ItemStack stack) {
        if (stack == null || stack.getItem() == null) return false;
        IStructurePreviewSource source = StructurePreviews.getSource(stack);
        try {
            return source != null && source.isController(world, stack);
        } catch (RuntimeException | LinkageError e) {
            StructureLib.LOGGER.debug("Checking whether {} places a structure controller failed", stack, e);
            return false;
        }
    }
}
