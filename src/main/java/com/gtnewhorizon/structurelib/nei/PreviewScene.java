package com.gtnewhorizon.structurelib.nei;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;

import org.lwjgl.BufferUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.item.ItemConstructableTrigger;
import com.gtnewhorizon.structurelib.preview.HologramToggle;
import com.gtnewhorizon.structurelib.preview.PreviewSettings;
import com.gtnewhorizon.structurelib.preview.PreviewTiers;
import com.gtnewhorizon.structurelib.preview.StructureHolograms;
import com.gtnewhorizon.structurelib.preview.StructureMesh;
import com.gtnewhorizon.structurelib.preview.StructurePreviews;
import com.gtnewhorizon.structurelib.preview.StructureSnapshot;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.CatalystInfo;
import codechicken.nei.recipe.CatalystInfoList;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.RecipeCatalysts;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The structure shown in the NEI preview, drawn in a viewport with an orbit camera.
 * <p>
 * Sliders pick the shown layer, the tier, and each channel. Buttons project the structure as a free hologram, copy its
 * channels to the held projector, list its ingredients in place of the viewport, and, on a page opened from an AE2
 * pattern terminal with NotEnoughEnergistics loaded, send the ingredients to the terminal. NEI's catalyst column lists
 * the ingredients with their counts.
 * <p>
 * Dragging with the left button orbits, dragging with the middle button pans, and scrolling zooms. Hovering a block
 * shows its tooltip, and right-clicking it lists the items its element accepts there.
 */
@SideOnly(Side.CLIENT)
final class PreviewScene {

    static final int WIDTH = 166, HEIGHT = 168;
    private static final int ROW_HEIGHT = 12, ROW_GAP = 1, BUTTON_SIZE = 12, BUTTON_GAP = 2, MIN_SCENE_HEIGHT = 80;
    private static final int SLOT = 18;
    private static final float FOV = 60;
    private static final int HOVER_COLOR = 0x202020, SELECTED_COLOR = 0xFF4040;
    private static final int SLOT_COLOR = 0xFF8B8B8B, SLOT_SHADOW = 0xFF373737, SLOT_LIGHT = 0xFFFFFFFF;
    private static final boolean NEE = Loader.isModLoaded("neenergistics");
    private static final FloatBuffer MATRIX = BufferUtils.createFloatBuffer(16);

    @Nullable
    private ItemStack controller;
    @Nullable
    private ItemStack initialTrigger;
    private ItemStack trigger = newTrigger();
    @Nullable
    private PreviewTiers tiers;
    @Nullable
    private StructureSnapshot snapshot;
    @Nullable
    private StructureMesh mesh;
    private final List<PreviewSlider> sliders = new ArrayList<>();
    private final List<GuiButton> buttons = new ArrayList<>();
    private final List<Runnable> buttonActions = new ArrayList<>();
    private final List<String> buttonTooltips = new ArrayList<>();
    private boolean rebuildPending;
    private int layer;
    private int sceneHeight = HEIGHT;

    private float yaw, pitch, distance;
    private double centerX, centerY, centerZ;
    private final double[] forward = new double[3], right = new double[3], up = new double[3];

    private int mouseX, mouseY, lastMouseX, lastMouseY;
    private int scaleWidth, scaleHeight, scaleSetting, cachedPixelScale;
    private boolean rotating, panning;
    private boolean hasHovered, hasSelected;
    private long hovered, selected;
    @Nullable
    private ItemStack hoveredStack;
    private List<PositionedStack> candidates = Collections.emptyList();
    private boolean showIngredients;
    private int ingredientRow;
    private List<PositionedStack> ingredients = Collections.emptyList();
    @Nullable
    private List<ItemStack> catalysts;

    /**
     * A projector at its default settings.
     */
    static ItemStack newTrigger() {
        return new ItemStack(StructureLibAPI.getDefaultHologramItem());
    }

    /**
     * Shows the structure placed by {@code stack}, built with {@code trigger} until the controls change it. Keeps the
     * camera and settings if that structure is already shown from the same trigger.
     */
    void show(ItemStack stack, ItemStack trigger) {
        if (controller != null && ItemStack.areItemStacksEqual(controller, stack)
                && ItemStack.areItemStacksEqual(initialTrigger, trigger))
            return;
        release();
        controller = stack.copy();
        initialTrigger = trigger.copy();
        this.trigger = trigger.copy();
        layer = 0;
        showIngredients = false;
        try {
            tiers = StructurePreviews.getTiers(controller);
        } catch (IllegalStateException e) {
            StructureLib.LOGGER.debug("Finding the tiers of the NEI preview of {} failed", controller, e);
        }
        rebuild(true);
    }

    /**
     * Drops the shown structure and frees its meshes.
     */
    void release() {
        if (mesh != null) mesh.delete();
        mesh = null;
        snapshot = null;
        tiers = null;
        controller = null;
        initialTrigger = null;
        clearSelection();
        updateCatalysts();
    }

    /**
     * Lists the ingredients of the shown structure in the catalyst column of the preview page.
     */
    void updateCatalysts() {
        List<ItemStack> shown = mesh == null ? Collections.emptyList() : mesh.ingredients();
        if (shown == catalysts) return;
        catalysts = shown;
        CatalystInfoList list = new CatalystInfoList(StructurePreviewHandler.ID);
        for (int i = 0; i < shown.size(); i++) list.add(new CatalystInfo(shown.get(i), shown.size() - i));
        RecipeCatalysts.putRecipeCatalysts(StructurePreviewHandler.ID, list);
    }

    /**
     * The stacks the page shows: the ingredient list, or the selected cell's candidates.
     */
    List<PositionedStack> stacks() {
        return showIngredients ? ingredients : candidates;
    }

    private void rebuild(boolean resetCamera) {
        rebuildPending = false;
        if (mesh != null) mesh.delete();
        mesh = null;
        snapshot = null;
        clearSelection();
        if (controller == null) return;
        try {
            snapshot = StructurePreviews.getSnapshot(controller, PreviewSettings.of(trigger, ExtendedFacing.DEFAULT));
        } catch (IllegalStateException e) {
            StructureLib.LOGGER.debug("Building the NEI preview of {} failed", controller, e);
        }
        if (snapshot != null) {
            mesh = StructurePreviews.createMesh(snapshot, StructureMesh.CellFilter.ALL, false);
            if (layer > layerCount()) layer = 0;
            if (resetCamera) resetCamera();
        }
        layoutWidgets();
    }

    private int layerCount() {
        return snapshot == null ? 0 : snapshot.maxY() - snapshot.minY() + 1;
    }

    private void resetCamera() {
        centerX = (snapshot.minX() + snapshot.maxX() + 1) / 2.0;
        centerY = (snapshot.minY() + snapshot.maxY() + 1) / 2.0;
        centerZ = (snapshot.minZ() + snapshot.maxZ() + 1) / 2.0;
        int extent = Math.max(
                snapshot.maxX() - snapshot.minX(),
                Math.max(snapshot.maxY() - snapshot.minY(), snapshot.maxZ() - snapshot.minZ())) + 1;
        distance = extent * 1.5f + 3;
        yaw = -135;
        pitch = 30;
    }

    private void layoutWidgets() {
        sliders.clear();
        buttons.clear();
        buttonActions.clear();
        buttonTooltips.clear();
        if (snapshot == null) {
            sceneHeight = HEIGHT;
            return;
        }
        sliders.add(
                new PreviewSlider(
                        tr("layer"),
                        0,
                        layerCount(),
                        layer,
                        value -> value == 0 ? tr("layerAll") : String.valueOf(value),
                        value -> {
                            layer = value;
                            clearSelection();
                        }));
        Map<String, Integer> channels = tiers == null ? Collections.emptyMap() : tiers.maxChannelValues();
        if (tiers != null && tiers.maxTier() > 1)
            sliders.add(new PreviewSlider(tr("tier"), 1, tiers.maxTier(), trigger.stackSize, String::valueOf, value -> {
                trigger.stackSize = value;
                rebuildPending = true;
            }));
        for (Map.Entry<String, Integer> channel : channels.entrySet()) {
            String name = channel.getKey();
            sliders.add(
                    new PreviewSlider(
                            name,
                            0,
                            channel.getValue(),
                            ChannelDataAccessor.getChannelData(trigger, name),
                            value -> value == 0 ? tr("channelUnset") : String.valueOf(value),
                            value -> {
                                if (value == 0) ChannelDataAccessor.unsetChannelData(trigger, name);
                                else ChannelDataAccessor.setChannelData(trigger, name, value);
                                rebuildPending = true;
                            }));
        }
        addButton("P", tr("project"), this::project);
        if (!channels.isEmpty()) addButton("C", tr("copyChannels"), this::copyChannels);
        addButton("I", tr("ingredients"), this::toggleIngredients);
        if (NEE && mesh != null
                && Minecraft.getMinecraft().currentScreen instanceof GuiRecipe<?>gui
                && NEEPatterns.isFromPatternTerminal(gui)) {
            int slots = NEEPatterns.inputSlots(gui), needed = mesh.ingredients().size();
            GuiButton button = addButton(
                    "E",
                    needed <= slots ? tr("pattern")
                            : StatCollector
                                    .translateToLocalFormatted("structurelib.preview.patternTooSmall", needed, slots),
                    this::sendPattern);
            button.enabled = needed <= slots;
        }

        // The layer slider shares the first row with the buttons. The others take one column, or two when one
        // column would push the scene below its minimum height.
        int buttonsWidth = buttons.size() * (BUTTON_SIZE + BUTTON_GAP);
        int rowHeight = ROW_HEIGHT + ROW_GAP;
        int others = sliders.size() - 1;
        int columns = 1 + others <= (HEIGHT - MIN_SCENE_HEIGHT) / rowHeight ? 1 : 2;
        int rows = 1 + (others + columns - 1) / columns;
        sceneHeight = HEIGHT - rows * rowHeight;
        int columnWidth = (WIDTH - (columns - 1) * BUTTON_GAP) / columns;
        for (int i = 0; i < sliders.size(); i++) {
            PreviewSlider slider = sliders.get(i);
            int row = i == 0 ? 0 : 1 + (i - 1) / columns, column = i == 0 ? 0 : (i - 1) % columns;
            slider.x = i == 0 ? 0 : column * (columnWidth + BUTTON_GAP);
            slider.y = sceneHeight + ROW_GAP + row * rowHeight;
            slider.width = i == 0 ? WIDTH - buttonsWidth : columnWidth;
            slider.height = ROW_HEIGHT;
        }
        for (int i = 0; i < buttons.size(); i++) {
            GuiButton button = buttons.get(i);
            button.xPosition = WIDTH - buttonsWidth + BUTTON_GAP + i * (BUTTON_SIZE + BUTTON_GAP);
            button.yPosition = sceneHeight + ROW_GAP;
        }
        layoutIngredients();
    }

    /**
     * Places the rows of the ingredient list that fit in the viewport, starting at {@link #ingredientRow}.
     */
    private void layoutIngredients() {
        if (!showIngredients || mesh == null) {
            ingredients = Collections.emptyList();
            return;
        }
        List<ItemStack> all = mesh.ingredients();
        int columns = WIDTH / SLOT, rows = Math.max(1, sceneHeight / SLOT);
        int totalRows = (all.size() + columns - 1) / columns;
        ingredientRow = MathHelper.clamp_int(ingredientRow, 0, Math.max(0, totalRows - rows));
        int left = (WIDTH - columns * SLOT) / 2, first = ingredientRow * columns;
        ingredients = new ArrayList<>();
        for (int i = first; i < Math.min(all.size(), first + rows * columns); i++) {
            int index = i - first;
            ingredients.add(
                    new PositionedStack(
                            all.get(i).copy(),
                            left + index % columns * SLOT + 1,
                            index / columns * SLOT + 1,
                            false));
        }
    }

    private void toggleIngredients() {
        showIngredients = !showIngredients;
        ingredientRow = 0;
        hasHovered = false;
        clearSelection();
        layoutIngredients();
    }

    private void sendPattern() {
        if (mesh != null && Minecraft.getMinecraft().currentScreen instanceof GuiRecipe<?>gui)
            NEEPatterns.send(gui, mesh.ingredients());
    }

    private GuiButton addButton(String text, String tooltip, Runnable action) {
        GuiButton button = new GuiButton(buttons.size(), 0, 0, BUTTON_SIZE, BUTTON_SIZE, text);
        buttons.add(button);
        buttonActions.add(action);
        buttonTooltips.add(tooltip);
        return button;
    }

    private void project() {
        if (controller == null) return;
        if (StructureHolograms.project(controller, trigger) != HologramToggle.UNAVAILABLE)
            Minecraft.getMinecraft().displayGuiScreen(null);
    }

    private void copyChannels() {
        Minecraft mc = Minecraft.getMinecraft();
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemConstructableTrigger))
            mc.thePlayer.addChatMessage(new ChatComponentTranslation("structurelib.preview.noProjector"));
        else StructureLib.instance().proxy().uploadChannels(trigger);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("structurelib.preview." + key);
    }

    /**
     * Draws the scene and its controls, with the GL matrix at the recipe's top-left corner.
     */
    void draw() {
        Minecraft mc = Minecraft.getMinecraft();
        MATRIX.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        float guiScale = MATRIX.get(0), originX = MATRIX.get(12), originY = MATRIX.get(13);
        int pixelScale = pixelScale(mc);
        mouseX = Math.round((Mouse.getX() / (float) pixelScale - originX) / guiScale);
        mouseY = Math.round(((mc.displayHeight - Mouse.getY() - 1) / (float) pixelScale - originY) / guiScale);

        followMouse();
        if (rebuildPending) rebuild(false);

        if (snapshot == null) {
            FontRenderer font = mc.fontRenderer;
            String text = controller == null ? "" : tr("unavailable");
            font.drawString(text, (WIDTH - font.getStringWidth(text)) / 2, HEIGHT / 2, 0x404040);
        } else if (showIngredients) {
            for (PositionedStack stack : ingredients) drawSlot(stack.relx - 1, stack.rely - 1);
        } else {
            drawScene(
                    mc,
                    Math.round(originX * pixelScale),
                    Math.round(originY * pixelScale),
                    Math.round(WIDTH * guiScale * pixelScale),
                    Math.round(sceneHeight * guiScale * pixelScale));
            updateHover();
        }
        for (PreviewSlider slider : sliders) slider.draw(mc, mouseX, mouseY);
        for (GuiButton button : buttons) button.drawButton(mc, mouseX, mouseY);
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    private static void drawSlot(int x, int y) {
        Gui.drawRect(x, y, x + SLOT, y + SLOT, SLOT_LIGHT);
        Gui.drawRect(x, y, x + SLOT - 1, y + SLOT - 1, SLOT_SHADOW);
        Gui.drawRect(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, SLOT_COLOR);
    }

    /**
     * The window pixels per GUI unit, as {@link ScaledResolution} computes it, kept until the window or GUI scale
     * changes.
     */
    private int pixelScale(Minecraft mc) {
        if (mc.displayWidth != scaleWidth || mc.displayHeight != scaleHeight
                || mc.gameSettings.guiScale != scaleSetting) {
            scaleWidth = mc.displayWidth;
            scaleHeight = mc.displayHeight;
            scaleSetting = mc.gameSettings.guiScale;
            cachedPixelScale = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        }
        return cachedPixelScale;
    }

    private void followMouse() {
        boolean left = Mouse.isButtonDown(0), middle = Mouse.isButtonDown(2);
        int dx = mouseX - lastMouseX, dy = mouseY - lastMouseY;
        if (rotating && !left) rotating = false;
        if (panning && !middle) panning = false;
        if (rotating) {
            yaw -= dx;
            pitch = MathHelper.clamp_float(pitch + dy, -89, 89);
        }
        if (panning) {
            double step = distance * 0.004;
            centerX += (-right[0] * dx + up[0] * dy) * step;
            centerY += (-right[1] * dx + up[1] * dy) * step;
            centerZ += (-right[2] * dx + up[2] * dy) * step;
        }
        for (PreviewSlider slider : sliders) slider.update(mouseX, left);
    }

    private void drawScene(Minecraft mc, int pixelX, int pixelTop, int pixelWidth, int pixelHeight) {
        int pixelY = mc.displayHeight - pixelTop - pixelHeight;
        updateCamera();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glViewport(pixelX, pixelY, pixelWidth, pixelHeight);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(pixelX, pixelY, pixelWidth, pixelHeight);
        GL11.glClearColor(0.776f, 0.776f, 0.776f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GLU.gluPerspective(FOV, pixelWidth / (float) pixelHeight, 0.05f, 2000f);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GLU.gluLookAt(
                (float) (centerX - forward[0] * distance),
                (float) (centerY - forward[1] * distance),
                (float) (centerZ - forward[2] * distance),
                (float) centerX,
                (float) centerY,
                (float) centerZ,
                0f,
                1f,
                0f);

        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        mc.entityRenderer.disableLightmap(0);
        mc.renderEngine.bindTexture(TextureMap.locationBlocksTexture);
        int lowest = lowestLayer(), highest = highestLayer();
        mesh.markAnimatedTextures();
        mesh.draw(0, lowest, highest);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(false);
        mesh.draw(1, lowest, highest);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        RenderHelper.enableStandardItemLighting();
        mesh.renderSpecialTiles(lowest, highest, StructureMesh.CellFilter.ALL);
        RenderHelper.disableStandardItemLighting();

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glLineWidth(2f);
        if (hasHovered && !(hasSelected && hovered == selected)) outline(hovered, HOVER_COLOR);
        if (hasSelected) outline(selected, SELECTED_COLOR);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private static void outline(long cell, int color) {
        double x = CoordinatePacker.unpackX(cell), y = CoordinatePacker.unpackY(cell),
                z = CoordinatePacker.unpackZ(cell), grow = 0.002;
        RenderGlobal.drawOutlinedBoundingBox(
                AxisAlignedBB.getBoundingBox(x - grow, y - grow, z - grow, x + 1 + grow, y + 1 + grow, z + 1 + grow),
                color);
    }

    private int lowestLayer() {
        return layer == 0 ? Integer.MIN_VALUE : snapshot.minY() + layer - 1;
    }

    private int highestLayer() {
        return layer == 0 ? Integer.MAX_VALUE : snapshot.minY() + layer - 1;
    }

    private void updateCamera() {
        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        forward[0] = -Math.cos(pitchRad) * Math.sin(yawRad);
        forward[1] = -Math.sin(pitchRad);
        forward[2] = -Math.cos(pitchRad) * Math.cos(yawRad);
        double rightLength = Math.hypot(forward[0], forward[2]);
        right[0] = -forward[2] / rightLength;
        right[1] = 0;
        right[2] = forward[0] / rightLength;
        up[0] = right[1] * forward[2] - right[2] * forward[1];
        up[1] = right[2] * forward[0] - right[0] * forward[2];
        up[2] = right[0] * forward[1] - right[1] * forward[0];
    }

    private boolean isInScene(int x, int y) {
        return x >= 0 && x < WIDTH && y >= 0 && y < sceneHeight;
    }

    /**
     * Finds the shown cell under the mouse by stepping along the ray from the eye, one cell at a time.
     */
    private void updateHover() {
        long previous = hovered;
        boolean hadHovered = hasHovered;
        hasHovered = false;
        if (isInScene(mouseX, mouseY) && !rotating && !panning) {
            double tan = Math.tan(Math.toRadians(FOV / 2)), aspect = WIDTH / (double) sceneHeight;
            double nx = (2.0 * mouseX / WIDTH - 1) * tan * aspect, ny = (1 - 2.0 * mouseY / sceneHeight) * tan;
            double dx = forward[0] + right[0] * nx + up[0] * ny, dy = forward[1] + right[1] * nx + up[1] * ny,
                    dz = forward[2] + right[2] * nx + up[2] * ny;
            trace(
                    centerX - forward[0] * distance,
                    centerY - forward[1] * distance,
                    centerZ - forward[2] * distance,
                    dx,
                    dy,
                    dz);
        }
        if (hasHovered != hadHovered || hovered != previous) hoveredStack = hasHovered ? mesh.pickBlock(
                CoordinatePacker.unpackX(hovered),
                CoordinatePacker.unpackY(hovered),
                CoordinatePacker.unpackZ(hovered)) : null;
    }

    private void trace(double ex, double ey, double ez, double dx, double dy, double dz) {
        int x = MathHelper.floor_double(ex), y = MathHelper.floor_double(ey), z = MathHelper.floor_double(ez);
        int stepX = dx > 0 ? 1 : -1, stepY = dy > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
        double deltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx),
                deltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1 / dy),
                deltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double nextX = deltaX * (dx > 0 ? x + 1 - ex : ex - x), nextY = deltaY * (dy > 0 ? y + 1 - ey : ey - y),
                nextZ = deltaZ * (dz > 0 ? z + 1 - ez : ez - z);
        int steps = (int) (distance * 4) + 4 * layerCount() + 64;
        int lowest = lowestLayer(), highest = highestLayer();
        for (int i = 0; i < steps; i++) {
            if (y >= lowest && y <= highest && snapshot.getBlock(x, y, z) != Blocks.air) {
                hovered = CoordinatePacker.pack(x, y, z);
                hasHovered = true;
                return;
            }
            if (nextX < nextY && nextX < nextZ) {
                x += stepX;
                nextX += deltaX;
            } else if (nextY < nextZ) {
                y += stepY;
                nextY += deltaY;
            } else {
                z += stepZ;
                nextZ += deltaZ;
            }
        }
    }

    boolean mouseClicked(int button) {
        Minecraft mc = Minecraft.getMinecraft();
        for (int i = 0; i < buttons.size(); i++) {
            if (button == 0 && buttons.get(i).mousePressed(mc, mouseX, mouseY)) {
                buttons.get(i).func_146113_a(mc.getSoundHandler());
                buttonActions.get(i).run();
                return true;
            }
        }
        for (PreviewSlider slider : sliders) if (button == 0 && slider.mousePressed(mouseX, mouseY)) return true;
        if (snapshot == null || showIngredients || isOverStack() || !isInScene(mouseX, mouseY)) return false;
        if (button == 0) rotating = true;
        else if (button == 2) panning = true;
        else if (button == 1) select();
        return true;
    }

    private void select() {
        if (!hasHovered) {
            clearSelection();
            return;
        }
        hasSelected = true;
        selected = hovered;
        List<ItemStack> accepted = StructurePreviews.candidates(
                snapshot,
                CoordinatePacker.unpackX(selected),
                CoordinatePacker.unpackY(selected),
                CoordinatePacker.unpackZ(selected),
                trigger);
        Map<Item, List<ItemStack>> byItem = new LinkedHashMap<>();
        for (ItemStack stack : accepted) byItem.computeIfAbsent(stack.getItem(), item -> new ArrayList<>()).add(stack);
        candidates = new ArrayList<>();
        int rows = Math.max(1, sceneHeight / SLOT);
        int index = 0;
        for (List<ItemStack> stacks : byItem.values()) {
            if (index == rows) break;
            candidates.add(new PositionedStack(stacks, WIDTH - SLOT, 1 + index++ * SLOT));
        }
    }

    /**
     * Whether the mouse is over one of the page's stacks, whose clicks NEI handles.
     */
    private boolean isOverStack() {
        for (PositionedStack stack : stacks()) {
            if (mouseX >= stack.relx && mouseX < stack.relx + 16 && mouseY >= stack.rely && mouseY < stack.rely + 16)
                return true;
        }
        return false;
    }

    private void clearSelection() {
        hasSelected = false;
        candidates = Collections.emptyList();
    }

    boolean mouseScrolled(int scroll) {
        for (PreviewSlider slider : sliders) if (slider.mouseScrolled(mouseX, mouseY, scroll)) return true;
        if (snapshot == null || !isInScene(mouseX, mouseY)) return false;
        if (showIngredients) {
            ingredientRow -= Integer.signum(scroll);
            layoutIngredients();
            return true;
        }
        distance = MathHelper.clamp_float(distance * (scroll > 0 ? 0.9f : 1.1f), 1f, 500f);
        return true;
    }

    /**
     * Adds the tooltip of the hovered block or control to {@code tooltip}.
     */
    void addTooltip(List<String> tooltip) {
        Minecraft mc = Minecraft.getMinecraft();
        if (hasHovered && hoveredStack != null && !rotating && !panning) {
            tooltip.addAll(hoveredStack.getTooltip(mc.thePlayer, mc.gameSettings.advancedItemTooltips));
            return;
        }
        for (int i = 0; i < buttons.size(); i++) {
            GuiButton button = buttons.get(i);
            if (mouseX >= button.xPosition && mouseX < button.xPosition + BUTTON_SIZE
                    && mouseY >= button.yPosition
                    && mouseY < button.yPosition + BUTTON_SIZE) {
                tooltip.add(buttonTooltips.get(i));
                return;
            }
        }
    }
}
