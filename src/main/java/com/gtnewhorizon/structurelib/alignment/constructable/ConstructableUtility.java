package com.gtnewhorizon.structurelib.alignment.constructable;

import java.util.WeakHashMap;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.IAlignmentProvider;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.item.ItemDebugConstructableTrigger;
import com.gtnewhorizon.structurelib.preview.HologramToggle;
import com.gtnewhorizon.structurelib.structure.IItemSource;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;

public class ConstructableUtility {

    private static final WeakHashMap<EntityPlayerMP, Long> lastUse = new WeakHashMap<>();
    private static long clientSideLastUse = 0;

    private ConstructableUtility() {}

    public static boolean handle(ItemStack aStack, EntityPlayer aPlayer, World aWorld, int aX, int aY, int aZ,
            int aSide) {
        StructureLibAPI.startHinting(aWorld);
        boolean ret = handle0(aStack, aPlayer, aWorld, aX, aY, aZ, aSide);
        StructureLibAPI.endHinting(aWorld);
        return ret;
    }

    private static boolean handle0(ItemStack aStack, EntityPlayer aPlayer, World aWorld, int aX, int aY, int aZ,
            int aSide) {
        TileEntity tTileEntity = aWorld.getTileEntity(aX, aY, aZ);
        if (tTileEntity == null || aPlayer instanceof FakePlayer) {
            return aPlayer instanceof EntityPlayerMP;
        }
        if (aPlayer instanceof EntityPlayerMP) {
            // not sneaking - client side toggles the hologram. nothing to do on server side
            if (!aPlayer.isSneaking()) return true;

            long timePast = System.currentTimeMillis() - getLastUseMilis(aPlayer);
            if (timePast < ConfigurationHandler.INSTANCE.getAutoPlaceInterval()) {
                aPlayer.addChatComponentMessage(
                        new ChatComponentTranslation(
                                "item.structurelib.constructableTrigger.too_fast",
                                ConfigurationHandler.INSTANCE.getAutoPlaceInterval() - timePast));
                return true;
            }
        } else if (!StructureLib.isCurrentPlayer(aPlayer)) {
            return false;
        }

        IConstructable constructable = getConstructable(
                tTileEntity,
                ExtendedFacing.of(ForgeDirection.getOrientation(aSide)));
        if (constructable == null) return false;

        if (aPlayer instanceof EntityPlayerMP playerMP) {
            // server side and sneaking (already checked above)
            // do construct
            if (aPlayer.capabilities.isCreativeMode || aStack.getItem() instanceof ItemDebugConstructableTrigger) {
                constructable.construct(aStack, false);
            } else if (constructable instanceof ISurvivalConstructable) {
                int built = ((ISurvivalConstructable) constructable).survivalConstruct(
                        aStack,
                        ConfigurationHandler.INSTANCE.getAutoPlaceBudget(),
                        ISurvivalBuildEnvironment.create(IItemSource.fromPlayer(playerMP), playerMP));
                if (built > 0) {
                    playerMP.addChatMessage(new ChatComponentTranslation("structurelib.autoplace.built_stat", built));
                } else if (built == -1) {
                    playerMP.addChatMessage(new ChatComponentTranslation("structurelib.autoplace.complete"));
                }
                setLastUseMilis(aPlayer);
            } else {
                playerMP.addChatMessage(new ChatComponentTranslation("structurelib.autoplace.error.not_enabled"));
            }
            return true;
        }
        if (aPlayer.isSneaking() || System.currentTimeMillis() - getLastUseMilis(aPlayer) < 300) return false;
        setLastUseMilis(aPlayer);
        HologramToggle toggle = StructureLib.toggleHologram(tTileEntity, aSide, aStack);
        if (toggle == HologramToggle.HIDDEN) return false;
        if (toggle == HologramToggle.UNAVAILABLE) constructable.construct(aStack, true);
        StructureLib.addClientSideChatMessages(constructable.getStructureDescription(aStack));
        return false;
    }

    /**
     * The {@link IConstructable} that builds the structure of {@code tile}, or null if it has none.
     *
     * @param facing the facing given to an {@link IMultiblockInfoContainer} when {@code tile} has no alignment
     */
    public static IConstructable getConstructable(TileEntity tile, ExtendedFacing facing) {
        if (tile instanceof IConstructableProvider provider) return provider.getConstructable();
        if (tile instanceof IConstructable constructable) return constructable;
        if (IMultiblockInfoContainer.contains(tile.getClass())) {
            IAlignment alignment = alignmentOf(tile);
            if (alignment != null) facing = alignment.getExtendedFacing();
            return IMultiblockInfoContainer.<TileEntity>get(tile.getClass()).toConstructable(tile, facing);
        }
        return null;
    }

    /**
     * The alignment of {@code tile}, or null if it has none.
     */
    @Nullable
    public static IAlignment alignmentOf(TileEntity tile) {
        if (tile instanceof IAlignmentProvider provider) return provider.getAlignment();
        return tile instanceof IAlignment alignment ? alignment : null;
    }

    private static void setLastUseMilis(EntityPlayer aPlayer) {
        if (!(aPlayer instanceof EntityPlayerMP))
            // assume client side
            clientSideLastUse = System.currentTimeMillis();
        else lastUse.put((EntityPlayerMP) aPlayer, System.currentTimeMillis());
    }

    private static long getLastUseMilis(EntityPlayer aPlayer) {
        if (!(aPlayer instanceof EntityPlayerMP))
            // assume client side
            return clientSideLastUse;
        return lastUse.getOrDefault(aPlayer, 0L);
    }
}
