package com.gtnewhorizon.structurelib.preview;

import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_X;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Y;
import static com.gtnewhorizon.structurelib.preview.StructurePreviewWorld.ORIGIN_Z;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.constructable.ConstructableUtility;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IChannelDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Builds a controller's structure in the {@link StructurePreviewWorld} and copies the result into a
 * {@link StructureSnapshot}.
 * <p>
 * Survival construction runs with a new {@link CreativeItemSource} until it reports the structure done or places
 * nothing, up to a round limit, so the preview shows the blocks survival building would choose. A controller without
 * survival construction, or one that reports it unsupported, is built with creative construction. A hint walk over the
 * result then records the icon hints of cells left as air. Use from the client thread only.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviewBuilder {

    private static final int ELEMENT_BUDGET = 100_000;

    private StructurePreviewBuilder() {}

    /**
     * Builds the structure of the controller {@code controller} places, or returns null if it places nothing that has a
     * structure.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    @Nullable
    public static StructureSnapshot build(IStructurePreviewSource source, ItemStack controller,
            PreviewSettings settings) {
        return build(source, controller, settings, null);
    }

    /**
     * A built structure, and what {@link TierScan} found from its elements.
     */
    @Desugar
    record Scanned(StructureSnapshot snapshot, TierScan.Result scan) {}

    /**
     * Builds the structure of the controller {@code controller} places with {@code settings} and scans its elements
     * with {@link TierScan}, or returns null if it places nothing that has a structure.
     *
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    @Nullable
    static Scanned buildScanned(IStructurePreviewSource source, ItemStack controller, PreviewSettings settings) {
        TierScan.Result[] scan = new TierScan.Result[1];
        StructureSnapshot snapshot = build(source, controller, settings, result -> scan[0] = result);
        return snapshot == null ? null : new Scanned(snapshot, scan[0]);
    }

    @Nullable
    private static StructureSnapshot build(IStructurePreviewSource source, ItemStack controller,
            PreviewSettings settings, @Nullable Consumer<TierScan.Result> scanSink) {
        checkCanBuild();
        StructurePreviewWorld world = StructurePreviewWorld.acquire();
        try {
            PreviewPlayer player = world.player();
            CreativeItemSource items = new CreativeItemSource();
            player.standInFrontOf(ORIGIN_X, ORIGIN_Y, ORIGIN_Z, settings.facing().getDirection());
            TileEntity tile = source
                    .placeController(world, player, ORIGIN_X, ORIGIN_Y, ORIGIN_Z, controller, settings.facing());
            if (tile == null) return null;
            IConstructable constructable = ConstructableUtility.getConstructable(tile, settings.facing());
            if (constructable == null) return null;
            VisitRecorder recorder = new VisitRecorder(world);
            StructureSnapshot.Outcome[] outcome = new StructureSnapshot.Outcome[1];
            ItemStack trigger = settings.createTrigger();
            try {
                source.beforeBuild(tile, trigger);
                recorder.record(() -> outcome[0] = construct(source, tile, constructable, trigger, player, items));
                collectIconHints(constructable, trigger, controller);
            } finally {
                source.afterBuild(tile, trigger);
            }
            if (source.tickAfterBuild()) tick(world);
            if (scanSink != null) scanSink.accept(
                    TierScan.scan(
                            world,
                            AutoPlaceEnvironment.fromLegacy(items, player, chat -> {}),
                            new ItemStack(StructureLibAPI.getDefaultHologramItem()),
                            recorder.visits(),
                            declaredChannels(constructable)));
            return StructureSnapshot.copyOf(world, recorder.visits(), outcome[0]);
        } finally {
            world.clear();
        }
    }

    /**
     * @throws IllegalStateException off the client thread, or while the client is not connected to a world
     */
    static void checkCanBuild() {
        if (!Minecraft.getMinecraft().func_152345_ab())
            throw new IllegalStateException("Structure previews are built on the client thread");
        StructurePreviewWorld.checkConnected();
    }

    private static Collection<IChannelDefinition> declaredChannels(IConstructable constructable) {
        IStructureDefinition<?> definition = constructable.getStructureDefinition();
        return definition == null ? Collections.emptyList() : definition.getChannelDefinitions();
    }

    private static StructureSnapshot.Outcome construct(IStructurePreviewSource source, TileEntity tile,
            IConstructable constructable, ItemStack trigger, PreviewPlayer player, CreativeItemSource items) {
        if (constructable instanceof ISurvivalConstructable survival) {
            ISurvivalBuildEnvironment env = ISurvivalBuildEnvironment.create(items, player);
            int limit = ConfigurationHandler.INSTANCE.getPreviewRoundLimit();
            int round = 0;
            for (; round < limit; round++) {
                int placed = survival.survivalConstruct(trigger, ELEMENT_BUDGET, env);
                if (placed == -1) return StructureSnapshot.Outcome.COMPLETE;
                if (placed == -2) break;
                if (placed <= 0) return StructureSnapshot.Outcome.STALLED;
                source.afterRound(tile, trigger);
            }
            if (round == limit) return StructureSnapshot.Outcome.ROUND_LIMIT;
        }
        constructable.construct(trigger, false);
        return StructureSnapshot.Outcome.COMPLETE;
    }

    /**
     * Runs the hint walk over the built structure, recording the icon hints that elements leave in air cells.
     */
    private static void collectIconHints(IConstructable constructable, ItemStack trigger, ItemStack controller) {
        try {
            constructable.construct(trigger, true);
        } catch (RuntimeException e) {
            StructureLib.LOGGER.warn("Collecting the icon hints of the structure preview of {} failed", controller, e);
        }
    }

    private static void tick(StructurePreviewWorld world) {
        for (TileEntity te : new ArrayList<>(world.tiles().values())) {
            try {
                te.updateEntity();
            } catch (RuntimeException e) {
                StructureLib.LOGGER.debug("Ticking {} in a structure preview failed", te.getClass().getName(), e);
            }
        }
    }
}
