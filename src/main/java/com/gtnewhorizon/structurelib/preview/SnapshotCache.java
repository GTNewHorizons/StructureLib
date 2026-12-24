package com.gtnewhorizon.structurelib.preview;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.github.bsideup.jabel.Desugar;

/**
 * Least-recently-used snapshots, bounded by entry count and estimated bytes. Controllers without a structure are cached
 * as empty.
 */
final class SnapshotCache {

    @Desugar
    record Key(IStructurePreviewSource source, Item item, int damage, NBTTagCompound tag, PreviewSettings settings) {

        /**
         * A key for looking up {@code controller}, sharing its NBT.
         */
        static Key of(IStructurePreviewSource source, ItemStack controller, PreviewSettings settings) {
            return new Key(
                    source,
                    controller.getItem(),
                    controller.getItemDamage(),
                    controller.getTagCompound(),
                    settings);
        }

        /**
         * This key with its own copy of the NBT, for storing.
         */
        Key detached() {
            return new Key(source, item, damage, tag == null ? null : (NBTTagCompound) tag.copy(), settings);
        }
    }

    private final LinkedHashMap<Key, Optional<StructureSnapshot>> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long bytes;

    /**
     * The cached result for {@code key}, or null if there is none.
     */
    Optional<StructureSnapshot> get(Key key) {
        return entries.get(key);
    }

    void put(Key key, Optional<StructureSnapshot> snapshot, int maxEntries, long maxBytes) {
        Optional<StructureSnapshot> old = entries.put(key, snapshot);
        if (old != null) bytes -= sizeOf(old);
        bytes += sizeOf(snapshot);
        Iterator<Map.Entry<Key, Optional<StructureSnapshot>>> it = entries.entrySet().iterator();
        while ((entries.size() > maxEntries || bytes > maxBytes) && entries.size() > 1 && it.hasNext()) {
            Map.Entry<Key, Optional<StructureSnapshot>> eldest = it.next();
            bytes -= sizeOf(eldest.getValue());
            it.remove();
        }
    }

    void clear() {
        entries.clear();
        bytes = 0;
    }

    private static long sizeOf(Optional<StructureSnapshot> snapshot) {
        return snapshot.map(StructureSnapshot::estimatedBytes).orElse(0L);
    }
}
