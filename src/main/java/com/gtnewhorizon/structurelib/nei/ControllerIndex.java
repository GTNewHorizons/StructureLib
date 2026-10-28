package com.gtnewhorizon.structurelib.nei;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.preview.IStructurePreviewSource;
import com.gtnewhorizon.structurelib.preview.StructurePreviews;

import codechicken.nei.ItemList;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The items in NEI's item list that place a structure controller.
 * <p>
 * Each time NEI finishes loading its item list, the list is checked again on the client thread, a slice per tick,
 * asking each item's preview source whether it places a controller. The result can be read from any thread, since NEI
 * runs recipe lookups on worker threads, where no preview can be built.
 */
@SideOnly(Side.CLIENT)
public final class ControllerIndex implements ItemList.ItemsLoadedCallback {

    private static final long BUDGET_NANOS = 2_000_000;

    @Desugar
    private record Key(Item item, int damage) {

        static Key of(ItemStack stack) {
            return new Key(stack.getItem(), stack.getItemDamage());
        }
    }

    private static volatile Set<Key> controllers = Collections.emptySet();
    private static volatile boolean itemsLoaded;
    @Nullable
    private static List<ItemStack> pending;
    private static int next;
    private static Set<Key> found;

    /**
     * Whether {@code stack} places a structure controller, as of the last finished indexing.
     */
    public static boolean isController(ItemStack stack) {
        return stack.getItem() != null && controllers.contains(Key.of(stack));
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
            pending = new ArrayList<>(ItemList.items);
            next = 0;
            found = new HashSet<>();
        }
        if (pending == null || world == null) return;
        long start = System.nanoTime();
        while (next < pending.size() && System.nanoTime() - start < BUDGET_NANOS) {
            ItemStack stack = pending.get(next++);
            if (isController(world, stack)) found.add(Key.of(stack));
        }
        if (next < pending.size()) return;
        controllers = Collections.unmodifiableSet(found);
        pending = null;
        found = null;
    }

    private static boolean isController(World world, ItemStack stack) {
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
