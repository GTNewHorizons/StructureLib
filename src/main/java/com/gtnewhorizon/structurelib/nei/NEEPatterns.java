package com.gtnewhorizon.structurelib.nei;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.github.vfyjxf.nee.nei.NEEPatternTerminalHandler;
import com.github.vfyjxf.nee.network.NEENetworkHandler;
import com.github.vfyjxf.nee.network.packet.PacketNEIPatternRecipe;
import com.github.vfyjxf.nee.utils.GuiUtils;

import appeng.container.implementations.ContainerPatternTerm;
import codechicken.nei.recipe.GuiRecipe;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Sends a structure's ingredients to the AE2 pattern terminal the NEI page was opened from, as the inputs of a
 * processing pattern. Loaded only when NotEnoughEnergistics is.
 */
@SideOnly(Side.CLIENT)
final class NEEPatterns {

    private NEEPatterns() {}

    /**
     * Whether {@code screen} is an NEI page opened from a pattern terminal.
     */
    static boolean isFromPatternTerminal(GuiScreen screen) {
        return screen instanceof GuiRecipe<?>gui && GuiUtils.isPatternTerm(gui.firstGui);
    }

    /**
     * The number of inputs the pattern terminal the NEI page {@code gui} was opened from holds, across its pages.
     */
    static int inputSlots(GuiRecipe<?> gui) {
        ContainerPatternTerm container = (ContainerPatternTerm) gui.firstGui.inventorySlots;
        return container.getPatternInputsWidth() * container.getPatternInputsHeigh() * container.getPatternInputPages();
    }

    /**
     * Returns from the NEI page {@code gui} to its pattern terminal and fills the terminal's inputs with
     * {@code ingredients}.
     */
    static void send(GuiRecipe<?> gui, List<ItemStack> ingredients) {
        NBTTagCompound inputs = new NBTTagCompound();
        for (int i = 0; i < ingredients.size(); i++) {
            NBTTagCompound tag = new NBTTagCompound();
            ingredients.get(i).writeToNBT(tag);
            tag.setInteger("Count", ingredients.get(i).stackSize);
            inputs.setTag(NEEPatternTerminalHandler.INPUT_KEY + i, tag);
        }
        Minecraft.getMinecraft().displayGuiScreen(gui.firstGui);
        NEENetworkHandler.getInstance().sendToServer(new PacketNEIPatternRecipe(inputs, new NBTTagCompound()));
    }
}
