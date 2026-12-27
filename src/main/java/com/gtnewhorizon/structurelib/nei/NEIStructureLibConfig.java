package com.gtnewhorizon.structurelib.nei;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.Tags;

import codechicken.nei.ItemList;
import codechicken.nei.api.API;
import codechicken.nei.api.IConfigureNEI;
import codechicken.nei.event.NEIRegisterHandlerInfosEvent;
import codechicken.nei.recipe.GuiRecipeButton;
import codechicken.nei.recipe.HandlerInfo;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Registers the structure preview with NEI, which finds this class by its name.
 */
@SideOnly(Side.CLIENT)
public final class NEIStructureLibConfig implements IConfigureNEI {

    @Override
    public void loadConfig() {
        StructurePreviewHandler handler = new StructurePreviewHandler();
        API.registerRecipeHandler(handler);
        API.registerUsageHandler(handler);
        PreviewIndex index = new PreviewIndex();
        ItemList.loadCallbacks.add(index);
        FMLCommonHandler.instance().bus().register(index);
        FMLCommonHandler.instance().bus().register(new StructurePreviewHandler.Releaser());
    }

    /**
     * Registers the preview page's layout with NEI. Call during pre-initialization, since NEI asks for layouts before
     * calling {@link #loadConfig}.
     */
    public static void registerHandlerInfo() {
        MinecraftForge.EVENT_BUS.register(new NEIStructureLibConfig());
    }

    @SubscribeEvent
    public void onRegisterHandlerInfos(NEIRegisterHandlerInfosEvent e) {
        e.registerHandlerInfo(
                new HandlerInfo.Builder(StructurePreviewHandler.class, "StructureLib", StructureLibAPI.MOD_ID)
                        .setDisplayStack(new ItemStack(StructureLibAPI.getDefaultHologramItem()))
                        .setWidth(PreviewScene.WIDTH).setHeight(PreviewScene.HEIGHT).setMaxRecipesPerPage(1).build());
    }

    /**
     * Leaves NEI's recipe buttons off the preview page, where they would cover the preview's own controls.
     */
    @SubscribeEvent
    public void onUpdateRecipeButtons(GuiRecipeButton.UpdateRecipeButtonsEvent.Pre e) {
        if (e.handlerInfo != null && StructurePreviewHandler.class.getName().equals(e.handlerInfo.getHandlerName()))
            e.setCanceled(true);
    }

    @Override
    public String getName() {
        return "StructureLib";
    }

    @Override
    public String getVersion() {
        return Tags.VERSION;
    }
}
