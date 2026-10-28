package com.gtnewhorizon.structurelib.preview;

import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.StructureLib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Finds the tiers and channel values that change a controller's structure, and the items placed in that structure, one
 * build per {@link #step}, so the work can be spread across ticks.
 * <p>
 * The structure is built at the default settings and its elements are scanned with {@link TierScan}. Since some
 * structures size themselves from the projector's stack size, it is also built at the largest stack. If that shape
 * differs, bisection finds the smallest stack size that reaches it, assuming the shape stays at its largest once it
 * gets there. The build at that size is scanned too, counting pieces that only larger structures have, with their items
 * placed at that size. The tier is the larger of the element tiers and that size. No snapshot built here is cached.
 * <p>
 * Created by {@link StructurePreviews#startScan}, which keeps each finished result.
 */
@SideOnly(Side.CLIENT)
public final class StructureScan {

    private enum Phase {
        DEFAULT,
        LARGEST,
        BISECT,
        SIZED,
        DONE
    }

    private final IStructurePreviewSource source;
    private final ItemStack controller;
    private final SnapshotCache.Key key;
    private Phase phase = Phase.DEFAULT;
    @Nullable
    private TierScan.Result result;
    private StructurePreviewBuilder.Scanned scanned;
    private StructureSnapshot largest;
    private int below, sizedTier;

    StructureScan(IStructurePreviewSource source, ItemStack controller, SnapshotCache.Key key) {
        this.source = source;
        this.controller = controller.copy();
        this.key = key;
    }

    private StructureScan(@Nullable TierScan.Result result) {
        source = null;
        controller = null;
        key = null;
        phase = Phase.DONE;
        this.result = result;
    }

    static StructureScan finished(@Nullable TierScan.Result result) {
        return new StructureScan(result);
    }

    public boolean isDone() {
        return phase == Phase.DONE;
    }

    /**
     * Runs the next build, if any is left.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    public void step() {
        if (phase == Phase.DONE) return;
        StructurePreviewBuilder.checkCanBuild();
        switch (phase) {
            case DEFAULT -> {
                scanned = buildScanned(PreviewSettings.DEFAULT);
                if (scanned == null) finish(null);
                else phase = Phase.LARGEST;
            }
            case LARGEST -> {
                largest = build(TierScan.MAX_TIER);
                if (largest == null || largest.sameShape(scanned.snapshot())) {
                    finish(scanned.scan());
                } else {
                    below = 1;
                    sizedTier = TierScan.MAX_TIER;
                    phase = Phase.BISECT;
                }
            }
            case BISECT -> {
                int tier = (below + sizedTier) / 2;
                StructureSnapshot snapshot = build(tier);
                if (snapshot != null && snapshot.sameShape(largest)) sizedTier = tier;
                else below = tier;
                if (sizedTier - below <= 1) phase = Phase.SIZED;
            }
            case SIZED -> {
                StructurePreviewBuilder.Scanned sized = buildScanned(StructurePreviews.stackSettings(sizedTier));
                finish(scanned.scan().widen(sizedTier, sized == null ? null : sized.scan()));
            }
            default -> {}
        }
    }

    /**
     * The tiers found, or null if the controller has no structure, its default build failed, or the scan is not done.
     */
    @Nullable
    public PreviewTiers tiers() {
        return result == null ? null : result.tiers();
    }

    /**
     * The items the structure's elements place, each with the lowest tier found to place it, or an empty list if there
     * is no result.
     */
    public List<PlacedItem> placedItems() {
        return result == null ? Collections.emptyList() : result.placedItems();
    }

    private void finish(@Nullable TierScan.Result result) {
        this.result = result;
        phase = Phase.DONE;
        scanned = null;
        largest = null;
        StructurePreviews.keepScan(key, result);
    }

    @Nullable
    private StructurePreviewBuilder.Scanned buildScanned(PreviewSettings settings) {
        try {
            return StructurePreviewBuilder.buildScanned(source, controller, settings);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.warn("Scanning the structure preview of {} failed", controller, e);
            return null;
        }
    }

    @Nullable
    private StructureSnapshot build(int stackSize) {
        return StructurePreviews.tryBuild(source, controller, StructurePreviews.stackSettings(stackSize));
    }
}
