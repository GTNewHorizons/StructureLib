package com.gtnewhorizon.structurelib.nei;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.client.config.GuiUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * A labelled slider over a range of integers. Dragging moves the shown value. The listener receives the value when the
 * drag ends, or at once when scrolled.
 */
@SideOnly(Side.CLIENT)
final class PreviewSlider {

    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");
    private static final int KNOB_WIDTH = 8;

    private final String label;
    private final int min, max;
    private final IntFunction<String> format;
    private final IntConsumer listener;
    int x, y, width, height;
    private int value;
    private boolean dragging;

    PreviewSlider(String label, int min, int max, int value, IntFunction<String> format, IntConsumer listener) {
        this.label = label;
        this.min = min;
        this.max = max;
        this.value = MathHelper.clamp_int(value, min, max);
        this.format = format;
        this.listener = listener;
    }

    boolean isMouseOver(int mouseX, int mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    /**
     * Starts a drag if the press is on the slider, and returns whether it is.
     */
    boolean mousePressed(int mouseX, int mouseY) {
        if (!isMouseOver(mouseX, mouseY)) return false;
        dragging = true;
        value = valueAt(mouseX);
        return true;
    }

    /**
     * Follows the mouse while dragging, and reports the value once the button is up.
     */
    void update(int mouseX, boolean buttonDown) {
        if (!dragging) return;
        value = valueAt(mouseX);
        if (buttonDown) return;
        dragging = false;
        listener.accept(value);
    }

    boolean mouseScrolled(int mouseX, int mouseY, int scroll) {
        if (!isMouseOver(mouseX, mouseY) || scroll == 0) return false;
        int next = MathHelper.clamp_int(value + Integer.signum(scroll), min, max);
        if (next != value) {
            value = next;
            listener.accept(value);
        }
        return true;
    }

    private int valueAt(int mouseX) {
        if (max == min) return min;
        float fraction = (mouseX - x - KNOB_WIDTH / 2f) / (width - KNOB_WIDTH);
        return MathHelper.clamp_int(Math.round(min + fraction * (max - min)), min, max);
    }

    void draw(Minecraft mc, int mouseX, int mouseY) {
        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL11.glEnable(GL11.GL_BLEND);
        GuiUtils.drawContinuousTexturedBox(WIDGETS, x, y, 0, 46, width, height, 200, 20, 2, 3, 2, 2, 0);
        float fraction = max == min ? 1 : (float) (value - min) / (max - min);
        int knobX = x + Math.round(fraction * (width - KNOB_WIDTH));
        GuiUtils.drawContinuousTexturedBox(WIDGETS, knobX, y, 0, 66, KNOB_WIDTH, height, 200, 20, 2, 3, 2, 2, 0);
        FontRenderer font = mc.fontRenderer;
        String valueText = ": " + format.apply(value);
        String text = font.trimStringToWidth(label, width - 4 - font.getStringWidth(valueText)) + valueText;
        int color = isMouseOver(mouseX, mouseY) || dragging ? 0xFFFFA0 : 0xE0E0E0;
        font.drawStringWithShadow(
                text,
                x + (width - font.getStringWidth(text)) / 2,
                y + (height - font.FONT_HEIGHT) / 2 + 1,
                color);
    }
}
