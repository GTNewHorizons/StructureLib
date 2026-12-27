package com.gtnewhorizon.structurelib.preview;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import net.minecraft.item.ItemStack;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

/**
 * The settings a preview is built with: the trigger stack size (usually the tier), channel values, and the controller's
 * facing.
 */
@Desugar
public record PreviewSettings(int stackSize, Map<String, Integer> channels, ExtendedFacing facing) {

    public static final PreviewSettings DEFAULT = new PreviewSettings(
            1,
            Collections.emptyMap(),
            ExtendedFacing.DEFAULT);

    public PreviewSettings {
        if (stackSize < 1) throw new IllegalArgumentException("stackSize must be at least 1, was " + stackSize);
        channels = Collections.unmodifiableMap(new TreeMap<>(channels));
    }

    /**
     * The settings the projector {@code trigger} carries, with {@code facing}. The inverse of {@link #createTrigger}.
     */
    public static PreviewSettings of(ItemStack trigger, ExtendedFacing facing) {
        Map<String, Integer> channels = ChannelDataAccessor.iterateChannelData(trigger)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new PreviewSettings(Math.max(trigger.stackSize, 1), channels, facing);
    }

    /**
     * A new hologram projector stack carrying these settings.
     */
    public ItemStack createTrigger() {
        ItemStack trigger = new ItemStack(StructureLibAPI.getDefaultHologramItem(), stackSize);
        channels.forEach((channel, value) -> ChannelDataAccessor.setChannelData(trigger, channel, value));
        return trigger;
    }
}
