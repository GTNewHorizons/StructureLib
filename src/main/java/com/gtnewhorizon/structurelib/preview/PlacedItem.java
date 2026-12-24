package com.gtnewhorizon.structurelib.preview;

import net.minecraft.item.ItemStack;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;

/**
 * An item placed by one of a structure's elements, with the projector settings that place it. The settings are a stack
 * size, and a value of {@code channel} when the element reports one. {@code channelValue} is unused when
 * {@code channel} is empty.
 * <p>
 * The settings are the lowest tier at which the element places the item. For an item placed only by a larger structure,
 * the stack size is raised to the smallest size that builds that structure. An element tiered by the stack size, with a
 * tier lower than that size, may then place a different item.
 */
@Desugar
public record PlacedItem(ItemStack stack, int stackSize, String channel, int channelValue) {

    /**
     * {@code stack} placed at {@code tier}: the value of {@code channel}, or the stack size when {@code channel} is
     * empty.
     */
    static PlacedItem atTier(ItemStack stack, String channel, int tier) {
        return channel.isEmpty() ? new PlacedItem(stack, tier, "", 0) : new PlacedItem(stack, 1, channel, tier);
    }

    /**
     * The tier the element places the item at: the channel value, or the stack size when there is no channel.
     */
    public int tier() {
        return channel.isEmpty() ? stackSize : channelValue;
    }

    /**
     * This item with the stack size raised to at least {@code minStackSize}.
     */
    PlacedItem atLeastStackSize(int minStackSize) {
        return new PlacedItem(stack, Math.max(stackSize, minStackSize), channel, channelValue);
    }

    /**
     * A copy of {@code trigger} with the settings that place the item.
     */
    public ItemStack applyTo(ItemStack trigger) {
        ItemStack applied = trigger.copy();
        applied.stackSize = stackSize;
        if (!channel.isEmpty()) ChannelDataAccessor.setChannelData(applied, channel, channelValue);
        return applied;
    }
}
