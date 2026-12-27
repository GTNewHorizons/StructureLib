package com.gtnewhorizon.structurelib.preview;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.constructable.ConstructableUtility;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructableProvider;
import com.gtnewhorizon.structurelib.alignment.constructable.IMultiblockInfoContainer;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

/**
 * Places a controller in the preview world so {@link StructurePreviewBuilder} can build its structure.
 * <p>
 * Register one per controller item with {@link StructurePreviews#registerSource}. Block items without one place their
 * block the way using the item does. The structure is built through the
 * {@link com.gtnewhorizon.structurelib.alignment.constructable} interfaces the placed tile entity implements. The hooks
 * run around that build, and {@link #afterBuild} runs even if the build or {@link #beforeBuild} throws.
 */
public interface IStructurePreviewSource {

    /**
     * Places the controller {@code controller} describes at {@code x y z} as {@code player}, facing {@code facing}, and
     * returns its tile entity, or null if the stack places no controller.
     * <p>
     * The default places a block item the way using it does, then turns the tile entity to {@code facing} if its
     * alignment accepts it.
     */
    @Nullable
    default TileEntity placeController(World world, EntityPlayer player, int x, int y, int z, ItemStack controller,
            ExtendedFacing facing) {
        if (!(controller.getItem() instanceof ItemBlock item)) return null;
        Block block = item.field_150939_a;
        int meta = item.getMetadata(controller.getItemDamage());
        if (!block.hasTileEntity(meta)) return null;
        if (!item.placeBlockAt(controller.copy(), player, world, x, y, z, 1, 0.5f, 1f, 0.5f, meta)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        IAlignment alignment = tile == null ? null : ConstructableUtility.alignmentOf(tile);
        if (alignment != null && alignment.isNewExtendedFacingValid(facing)) alignment.setExtendedFacing(facing);
        return tile;
    }

    /**
     * Whether {@code controller} places a controller that has a structure, checked without building it. Runs on the
     * client thread for every item NEI lists, so it should be cheap.
     * <p>
     * The default creates the block item's tile entity in {@code world} and checks for a structure the way the
     * projector does.
     */
    default boolean isController(World world, ItemStack controller) {
        if (!(controller.getItem() instanceof ItemBlock item)) return false;
        Block block = item.field_150939_a;
        int meta = item.getMetadata(controller.getItemDamage());
        if (!block.hasTileEntity(meta)) return false;
        TileEntity tile = block.createTileEntity(world, meta);
        return tile instanceof IConstructable || tile instanceof IConstructableProvider
                || tile != null && IMultiblockInfoContainer.contains(tile.getClass());
    }

    default void beforeBuild(TileEntity controller, ItemStack trigger) {}

    /**
     * Runs after each round of survival building that placed blocks.
     */
    default void afterRound(TileEntity controller, ItemStack trigger) {}

    default void afterBuild(TileEntity controller, ItemStack trigger) {}

    /**
     * Whether the tile entities of a built structure are ticked once before the snapshot is taken.
     */
    default boolean tickAfterBuild() {
        return true;
    }
}
