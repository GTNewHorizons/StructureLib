package com.gtnewhorizon.structurelib.nei;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.gtnewhorizon.structurelib.StructureLibAPI;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.TemplateRecipeHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The NEI recipe page that previews the structure of a controller. Looking up the recipes of an item that places a
 * controller shows its structure in a {@link PreviewScene}; the right-clicked cell's candidates are the page's stacks.
 * The scene frees its meshes once no preview page is open.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviewHandler extends TemplateRecipeHandler {

    static final String ID = StructureLibAPI.MOD_ID + ".preview";
    private static final PreviewScene SCENE = new PreviewScene();

    private final class Preview extends CachedRecipe {

        private final ItemStack controller;

        private Preview(ItemStack controller) {
            this.controller = controller.copy();
            this.controller.stackSize = 1;
        }

        @Override
        public PositionedStack getResult() {
            return null;
        }

        @Override
        public List<PositionedStack> getOtherStacks() {
            return SCENE.candidates();
        }
    }

    @Override
    public void loadCraftingRecipes(ItemStack result) {
        if (ControllerIndex.isController(result)) arecipes.add(new Preview(result));
    }

    @Override
    public String getRecipeName() {
        return StatCollector.translateToLocal("structurelib.preview.name");
    }

    @Override
    public String getGuiTexture() {
        return "textures/gui/container/crafting_table.png";
    }

    @Override
    public String getOverlayIdentifier() {
        return ID;
    }

    @Override
    public void drawBackground(int recipe) {
        SCENE.show(((Preview) arecipes.get(recipe)).controller);
        SCENE.draw();
    }

    @Override
    public void drawForeground(int recipe) {}

    @Override
    public boolean mouseClicked(GuiRecipe<?> gui, int button, int recipe) {
        return SCENE.mouseClicked(button) || super.mouseClicked(gui, button, recipe);
    }

    @Override
    public boolean mouseScrolled(GuiRecipe<?> gui, int scroll, int recipe) {
        return SCENE.mouseScrolled(scroll) || super.mouseScrolled(gui, scroll, recipe);
    }

    @Override
    public List<String> handleTooltip(GuiRecipe<?> gui, List<String> tooltip, int recipe) {
        SCENE.addTooltip(tooltip);
        return super.handleTooltip(gui, tooltip, recipe);
    }

    /**
     * Frees the scene once no preview page is open.
     */
    public static final class Releaser {

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent e) {
            if (e.phase != TickEvent.Phase.END) return;
            if (!(Minecraft.getMinecraft().currentScreen instanceof GuiRecipe<?>gui)
                    || !(gui.getHandler() instanceof StructurePreviewHandler))
                SCENE.release();
        }
    }
}
