package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IChannelDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElementChain;
import com.gtnewhorizon.structurelib.structure.IStructureElementDeferred;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * Finds the highest projector tier and channel values that change what a built structure's elements place, and the
 * items they place on the way.
 * <p>
 * Each element visited by the build is asked which blocks to place at tier 1, 2, and so on, until its answer repeats.
 * An element that reports a channel is stepped on that channel, and the others on the projector's stack size. Chains
 * are scanned through their fallbacks, and deferred elements through the element they resolve to. A channel the
 * structure declares with an upper bound uses that bound instead.
 */
final class TierScan {

    /**
     * The highest tier or channel value tried, for an element's answers and for a structure's shape.
     */
    static final int MAX_TIER = 64;

    @Desugar
    private record StackKey(Item item, int damage) {

        static StackKey of(ItemStack stack) {
            return new StackKey(stack.getItem(), stack.getItemDamage());
        }
    }

    /**
     * The tiers that change a structure, and the items its elements place.
     */
    @Desugar
    record Result(PreviewTiers tiers, List<PlacedItem> placedItems) {

        /**
         * This result widened by {@code sized}, the scan of a build at projector stack size {@code stackSize}: the tier
         * is at least {@code stackSize}, channel values and tiers take the higher of the two, and the items this result
         * lacks are added with their stack size raised to at least {@code stackSize}.
         */
        Result widen(int stackSize, @Nullable Result sized) {
            int maxTier = Math.max(stackSize, tiers.maxTier());
            Map<String, Integer> channels = new LinkedHashMap<>(tiers.maxChannelValues());
            List<PlacedItem> items = new ArrayList<>(placedItems);
            if (sized != null) {
                maxTier = Math.max(maxTier, sized.tiers.maxTier());
                sized.tiers.maxChannelValues().forEach((channel, value) -> channels.merge(channel, value, Math::max));
                Set<StackKey> known = new ObjectOpenHashSet<>();
                for (PlacedItem item : placedItems) known.add(StackKey.of(item.stack()));
                for (PlacedItem item : sized.placedItems) {
                    if (!known.contains(StackKey.of(item.stack()))) items.add(item.atLeastStackSize(stackSize));
                }
            }
            return new Result(new PreviewTiers(maxTier, channels), Collections.unmodifiableList(items));
        }
    }

    private final World world;
    private final AutoPlaceEnvironment env;
    private final ItemStack trigger;
    private final Set<IStructureElement<?>> scanned = Collections.newSetFromMap(new IdentityHashMap<>());
    private int maxTier = 1;
    private final Map<String, Integer> maxChannelValues = new LinkedHashMap<>();
    private final Map<StackKey, PlacedItem> placed = new LinkedHashMap<>();

    private TierScan(World world, AutoPlaceEnvironment env, ItemStack trigger) {
        this.world = world;
        this.env = env;
        this.trigger = trigger;
    }

    /**
     * Scans the elements of the cells in {@code visits}, keyed by world position in {@code world}, stepping copies of
     * {@code trigger}. {@code declared} are the channels the structure declares.
     */
    static Result scan(World world, AutoPlaceEnvironment env, ItemStack trigger,
            Long2ObjectMap<StructureSnapshot.CellVisit> visits, Collection<IChannelDefinition> declared) {
        TierScan scan = new TierScan(world, env, trigger);
        for (Long2ObjectMap.Entry<StructureSnapshot.CellVisit> e : visits.long2ObjectEntrySet()) {
            StructureSnapshot.CellVisit visit = e.getValue();
            long pos = e.getLongKey();
            scan.scan(
                    visit.element(),
                    visit.context(),
                    CoordinatePacker.unpackX(pos),
                    CoordinatePacker.unpackY(pos),
                    CoordinatePacker.unpackZ(pos));
        }
        for (IChannelDefinition channel : declared) {
            if (channel.getMaximumValue() != Integer.MAX_VALUE)
                scan.maxChannelValues.put(channel.getChannel(), channel.getMaximumValue());
        }
        return new Result(
                new PreviewTiers(scan.maxTier, scan.maxChannelValues),
                Collections.unmodifiableList(new ArrayList<>(scan.placed.values())));
    }

    @SuppressWarnings("unchecked")
    private void scan(IStructureElement<?> element, @Nullable Object context, int x, int y, int z) {
        if (!scanned.add(element)) return;
        IStructureElement<Object> e = (IStructureElement<Object>) element;
        if (e instanceof IStructureElementDeferred) {
            IStructureElement<Object> resolved = resolve((IStructureElementDeferred<Object>) e, context);
            if (resolved != null) {
                scan(resolved, context, x, y, z);
                return;
            }
        }
        if (e instanceof IStructureElementChain) {
            for (IStructureElement<Object> fallback : ((IStructureElementChain<Object>) e).fallbacks())
                scan(fallback, context, x, y, z);
            return;
        }
        Collection<String> channels = e.getChannels();
        String channel = channels.isEmpty() ? "" : channels.iterator().next();
        int tiers = countTiers(e, context, x, y, z, channel);
        if (channel.isEmpty()) maxTier = Math.max(maxTier, tiers);
        else maxChannelValues.merge(channel, tiers, Math::max);
    }

    @Nullable
    private static IStructureElement<Object> resolve(IStructureElementDeferred<Object> deferred,
            @Nullable Object context) {
        try {
            return deferred.resolve(context);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The number of tiers, counted from 1, before the blocks {@code element} places stop changing.
     */
    private int countTiers(IStructureElement<Object> element, @Nullable Object context, int x, int y, int z,
            String channel) {
        ItemStack trigger = this.trigger.copy();
        Set<StackKey> previous = null;
        int tiers = 1;
        for (int tier = 1; tier <= MAX_TIER; tier++) {
            if (channel.isEmpty()) trigger.stackSize = tier;
            else ChannelDataAccessor.setChannelData(trigger, channel, tier);
            Set<StackKey> stacks = stacksOf(element, context, x, y, z, trigger, channel, tier);
            if (stacks == null || stacks.isEmpty() || stacks.equals(previous)) break;
            previous = stacks;
            tiers = tier;
        }
        return tiers;
    }

    /**
     * The items {@code element} places with {@code trigger}, each recorded as placed at {@code tier} unless it already
     * is at a lower one.
     */
    @Nullable
    private Set<StackKey> stacksOf(IStructureElement<Object> element, @Nullable Object context, int x, int y, int z,
            ItemStack trigger, String channel, int tier) {
        IStructureElement.BlocksToPlace blocks;
        try {
            blocks = element.getBlocksToPlace(context, world, x, y, z, trigger, env);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.debug("Asking {} for its blocks failed", element.getClass().getName(), e);
            return null;
        }
        if (blocks == null || blocks.getStacks() == null) return null;
        Set<StackKey> keys = new ObjectOpenHashSet<>();
        for (ItemStack stack : blocks.getStacks()) {
            if (stack == null || stack.getItem() == null) continue;
            StackKey key = StackKey.of(stack);
            keys.add(key);
            PlacedItem old = placed.get(key);
            if (old == null || tier < old.tier()) {
                ItemStack one = stack.copy();
                one.stackSize = 1;
                placed.put(key, PlacedItem.atTier(one, channel, tier));
            }
        }
        return keys;
    }
}
