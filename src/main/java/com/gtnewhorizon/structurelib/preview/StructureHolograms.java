package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.IWorldAccess;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.gtnewhorizon.structurelib.ConfigurationHandler;
import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.constructable.ConstructableUtility;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The client's holograms: controller holograms toggled with the projector, and free holograms projected from the NEI
 * preview with no controller placed.
 * <p>
 * Block changes inside a hologram's bounds are recorded, and the changed cells are judged again at the end of the
 * client tick. A controller hologram turns off when its structure is complete, when its controller is gone or turned,
 * and when the player leaves its dimension. A free hologram becomes a controller hologram once a controller is placed
 * in its controller cell. Holograms draw as a translucent overlay after the world.
 * <p>
 * Layer keybinds, unbound by default, change the shown layers of the hologram in the player's line of sight. Looking at
 * a failing cell shows what its element expects there.
 */
@SideOnly(Side.CLIENT)
public final class StructureHolograms {

    private static final float ALPHA = 0.6f;
    private static final float BOX_ALPHA = 0.35f;
    private static final int REASON_COLOR = 0xFF6060;
    private static final int STATUS_COLOR = 0xFFFFFF;

    private static final double LAYER_KEY_REACH = 64;
    private static final long STATUS_MILLIS = 2000;

    private static final double PROJECT_REACH = 10;
    /**
     * The front of a projected controller, facing a player who looks south, west, north and east.
     */
    private static final ForgeDirection[] FRONT_FACING_PLAYER = { ForgeDirection.NORTH, ForgeDirection.EAST,
            ForgeDirection.SOUTH, ForgeDirection.WEST };

    private static final List<StructureHologram> HOLOGRAMS = new ArrayList<>();
    private static final KeyBinding LAYER_MODE_KEY = new KeyBinding(
            "structurelib.key.hologramLayerMode",
            Keyboard.KEY_NONE,
            "structurelib.key.category");
    private static final KeyBinding LAYER_UP_KEY = new KeyBinding(
            "structurelib.key.hologramLayerUp",
            Keyboard.KEY_NONE,
            "structurelib.key.category");
    private static final KeyBinding LAYER_DOWN_KEY = new KeyBinding(
            "structurelib.key.hologramLayerDown",
            Keyboard.KEY_NONE,
            "structurelib.key.category");

    @Nullable
    private static String status;
    private static long statusUntil;

    private StructureHolograms() {}

    public static void init() {
        StructureHolograms handler = new StructureHolograms();
        FMLCommonHandler.instance().bus().register(handler);
        MinecraftForge.EVENT_BUS.register(handler);
        ClientRegistry.registerKeyBinding(LAYER_MODE_KEY);
        ClientRegistry.registerKeyBinding(LAYER_UP_KEY);
        ClientRegistry.registerKeyBinding(LAYER_DOWN_KEY);
    }

    /**
     * Turns the hologram of {@code controller} off if it is shown, otherwise builds and shows it with the projector
     * {@code trigger}, facing as the controller does ({@code side} for a controller without alignment).
     * {@code controller} is a tile entity that {@link ConstructableUtility#getConstructable} finds a structure for.
     */
    public static HologramToggle toggle(TileEntity controller, int side, ItemStack trigger) {
        World world = controller.getWorldObj();
        int x = controller.xCoord, y = controller.yCoord, z = controller.zCoord;
        StructureHologram shown = find(world.provider.dimensionId, x, y, z);
        if (shown != null) {
            remove(shown);
            return HologramToggle.HIDDEN;
        }
        ExtendedFacing facing = facingOf(controller, side);
        Block block = world.getBlock(x, y, z);
        ItemStack stack = block.getPickBlock(
                new MovingObjectPosition(x, y, z, side, Vec3.createVectorHelper(x + 0.5, y + 0.5, z + 0.5)),
                world,
                x,
                y,
                z);
        if (stack == null) return HologramToggle.UNAVAILABLE;
        StructureSnapshot snapshot = StructurePreviews.getSnapshot(stack, PreviewSettings.of(trigger, facing));
        if (snapshot == null) return HologramToggle.UNAVAILABLE;
        add(new StructureHologram(world.provider.dimensionId, x, y, z, facing, null, trigger, snapshot));
        return HologramToggle.SHOWN;
    }

    /**
     * Shows the free hologram of the structure {@code controller} places, built with the projector {@code trigger},
     * facing the player and standing on the block the player looks at. A free hologram of the same controller is
     * replaced, or turned off if it already shows exactly this.
     */
    public static HologramToggle project(ItemStack controller, ItemStack trigger) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.thePlayer;
        World world = mc.theWorld;
        int quadrant = MathHelper.floor_double(player.rotationYaw * 4 / 360 + 0.5) & 3;
        ExtendedFacing facing = ExtendedFacing.of(FRONT_FACING_PLAYER[quadrant]);
        StructureSnapshot snapshot = StructurePreviews.getSnapshot(controller, PreviewSettings.of(trigger, facing));
        if (snapshot == null) return HologramToggle.UNAVAILABLE;
        MovingObjectPosition hit = player.rayTrace(PROJECT_REACH, 1f);
        int x, y, z;
        if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            x = hit.blockX;
            y = hit.blockY + 1;
            z = hit.blockZ;
        } else {
            Vec3 look = player.getLookVec();
            x = MathHelper.floor_double(player.posX + look.xCoord * 2);
            z = MathHelper.floor_double(player.posZ + look.zCoord * 2);
            y = world.getPrecipitationHeight(x, z);
        }
        y -= snapshot.minY();
        int dimension = world.provider.dimensionId;
        for (StructureHologram hologram : HOLOGRAMS) {
            if (hologram.freeController == null || !sameItem(hologram.freeController, controller)) continue;
            remove(hologram);
            if (hologram.dimension == dimension && hologram.x == x
                    && hologram.y == y
                    && hologram.z == z
                    && hologram.facing == facing
                    && ItemStack.areItemStacksEqual(hologram.trigger(), trigger))
                return HologramToggle.HIDDEN;
            break;
        }
        add(new StructureHologram(dimension, x, y, z, facing, controller, trigger, snapshot));
        return HologramToggle.SHOWN;
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage()
                && ItemStack.areItemStackTagsEqual(a, b);
    }

    private static void add(StructureHologram hologram) {
        while (!HOLOGRAMS.isEmpty() && HOLOGRAMS.size() >= ConfigurationHandler.INSTANCE.getMaxCoexistingHologram())
            remove(HOLOGRAMS.get(0));
        HOLOGRAMS.add(hologram);
    }

    private static ExtendedFacing facingOf(TileEntity tile, int side) {
        IAlignment alignment = ConstructableUtility.alignmentOf(tile);
        return alignment != null ? alignment.getExtendedFacing()
                : ExtendedFacing.of(ForgeDirection.getOrientation(side));
    }

    @Nullable
    private static StructureHologram find(int dimension, int x, int y, int z) {
        for (StructureHologram hologram : HOLOGRAMS)
            if (hologram.dimension == dimension && hologram.x == x && hologram.y == y && hologram.z == z)
                return hologram;
        return null;
    }

    private static void remove(StructureHologram hologram) {
        HOLOGRAMS.remove(hologram);
        hologram.delete();
    }

    private static void clear() {
        for (StructureHologram hologram : HOLOGRAMS) hologram.delete();
        HOLOGRAMS.clear();
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load e) {
        if (e.world instanceof WorldClient && !(e.world instanceof StructurePreviewWorld))
            e.world.addWorldAccess(new DirtyTracker());
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || HOLOGRAMS.isEmpty()) return;
        World world = Minecraft.getMinecraft().theWorld;
        if (world == null) {
            clear();
            return;
        }
        List<StructureHologram> placed = null;
        Iterator<StructureHologram> it = HOLOGRAMS.iterator();
        while (it.hasNext()) {
            StructureHologram hologram = it.next();
            if (hologram.freeController != null && hologram.dimension == world.provider.dimensionId
                    && controllerAt(world, hologram) != null) {
                if (placed == null) placed = new ArrayList<>();
                placed.add(hologram);
            } else if (!keep(world, hologram)) {
                it.remove();
                hologram.delete();
            }
        }
        if (placed == null) return;
        for (StructureHologram hologram : placed) {
            remove(hologram);
            TileEntity controller = world.getTileEntity(hologram.x, hologram.y, hologram.z);
            toggle(controller, hologram.facing.getDirection().ordinal(), hologram.trigger());
        }
    }

    /**
     * The structure of the controller in the controller cell of {@code hologram}, or null if there is none.
     */
    @Nullable
    private static IConstructable controllerAt(World world, StructureHologram hologram) {
        if (!world.blockExists(hologram.x, hologram.y, hologram.z)) return null;
        TileEntity tile = world.getTileEntity(hologram.x, hologram.y, hologram.z);
        return tile == null ? null : ConstructableUtility.getConstructable(tile, hologram.facing);
    }

    private static boolean keep(World world, StructureHologram hologram) {
        if (hologram.dimension != world.provider.dimensionId) return false;
        if (!world.blockExists(hologram.x, hologram.y, hologram.z)) return true;
        IConstructable constructable = null;
        if (hologram.freeController == null) {
            TileEntity tile = world.getTileEntity(hologram.x, hologram.y, hologram.z);
            if (tile == null) return false;
            IAlignment alignment = ConstructableUtility.alignmentOf(tile);
            if (alignment != null && alignment.getExtendedFacing() != hologram.facing) return false;
            constructable = ConstructableUtility.getConstructable(tile, hologram.facing);
            if (constructable == null) return false;
        }
        if (!hologram.needsUpdate()) return true;
        try {
            return !hologram.update(world, constructable);
        } catch (RuntimeException ex) {
            StructureLib.LOGGER
                    .warn("Updating the hologram at {} {} {} failed", hologram.x, hologram.y, hologram.z, ex);
            return false;
        }
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent e) {
        boolean mode = LAYER_MODE_KEY.isPressed(), up = LAYER_UP_KEY.isPressed(), down = LAYER_DOWN_KEY.isPressed();
        if (!mode && !up && !down) return;
        StructureHologram hologram = lookedAt();
        if (hologram == null) return;
        if (mode) hologram.cycleLayerMode();
        if (up) hologram.moveLayer(1);
        if (down) hologram.moveLayer(-1);
        showStatus(hologram);
    }

    /**
     * The nearest hologram in the player's dimension that the player's line of sight passes through, within reach.
     */
    @Nullable
    private static StructureHologram lookedAt() {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null) return null;
        Vec3 eye = player.getPosition(1f);
        eye.yCoord += player.getEyeHeight();
        Vec3 look = player.getLook(1f);
        Vec3 end = eye
                .addVector(look.xCoord * LAYER_KEY_REACH, look.yCoord * LAYER_KEY_REACH, look.zCoord * LAYER_KEY_REACH);
        StructureHologram nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (StructureHologram hologram : HOLOGRAMS) {
            if (hologram.dimension != player.dimension) continue;
            AxisAlignedBB bounds = hologram.bounds();
            double distance;
            if (bounds.isVecInside(eye)) distance = 0;
            else {
                MovingObjectPosition hit = bounds.calculateIntercept(eye, end);
                if (hit == null) continue;
                distance = hit.hitVec.distanceTo(eye);
            }
            if (distance < nearestDistance) {
                nearest = hologram;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private static void showStatus(StructureHologram hologram) {
        String mode = StatCollector.translateToLocal(
                "structurelib.hologram.layerMode." + hologram.layerMode().name().toLowerCase(Locale.ROOT));
        status = hologram.layerMode() == StructureHologram.LayerMode.ALL ? mode
                : StatCollector.translateToLocalFormatted(
                        "structurelib.hologram.layer",
                        mode,
                        hologram.layerNumber(),
                        hologram.layerCount());
        statusUntil = System.currentTimeMillis() + STATUS_MILLIS;
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post e) {
        if (e.type != RenderGameOverlayEvent.ElementType.CROSSHAIRS || HOLOGRAMS.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc.fontRenderer;
        int centreX = e.resolution.getScaledWidth() / 2, lineY = e.resolution.getScaledHeight() / 2 + 8;
        String reason = reasonLookedAt(mc.objectMouseOver);
        if (reason != null) {
            font.drawStringWithShadow(reason, centreX - font.getStringWidth(reason) / 2, lineY, REASON_COLOR);
            lineY += font.FONT_HEIGHT + 2;
        }
        if (status != null && System.currentTimeMillis() < statusUntil)
            font.drawStringWithShadow(status, centreX - font.getStringWidth(status) / 2, lineY, STATUS_COLOR);
    }

    @Nullable
    private static String reasonLookedAt(@Nullable MovingObjectPosition target) {
        if (target == null || target.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return null;
        int dimension = Minecraft.getMinecraft().theWorld.provider.dimensionId;
        for (StructureHologram hologram : HOLOGRAMS) {
            if (hologram.dimension != dimension) continue;
            String reason = hologram.reasonAt(target.blockX, target.blockY, target.blockZ);
            if (reason != null) return reason;
        }
        return null;
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        Minecraft.getMinecraft().func_152344_a(StructureHolograms::clear);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onRenderWorldLast(RenderWorldLastEvent e) {
        if (HOLOGRAMS.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.renderViewEntity;
        if (camera == null) return;
        int dimension = mc.theWorld.provider.dimensionId;
        double cameraX = RenderManager.renderPosX, cameraY = RenderManager.renderPosY,
                cameraZ = RenderManager.renderPosZ;
        Frustrum frustum = new Frustrum();
        frustum.setPosition(cameraX, cameraY, cameraZ);

        mc.entityRenderer.enableLightmap(e.partialTicks);
        mc.renderEngine.bindTexture(TextureMap.locationBlocksTexture);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
        GL11.glEnable(GL11.GL_BLEND);
        // Each hologram draws its highlight boxes, then its ghosts into the depth buffer only, then its ghosts in
        // colour. Only the nearest ghost surface blends over the world, rather than every face behind it, and ghosts
        // in front of a box blend over it instead of hiding it. The ghost depth stays in the buffer for the rest of
        // the frame, so this handler runs last.
        for (StructureHologram hologram : HOLOGRAMS) {
            if (hologram.dimension != dimension) continue;
            GL11.glPushMatrix();
            GL11.glTranslated(hologram.x - cameraX, hologram.y - cameraY, hologram.z - cameraZ);
            GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL14.glBlendColor(1f, 1f, 1f, BOX_ALPHA);
            hologram.drawBoxes();
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glColorMask(false, false, false, false);
            GL11.glDepthMask(true);
            hologram.drawMeshes(frustum);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
            GL14.glBlendColor(1f, 1f, 1f, ALPHA);
            hologram.markAnimatedTextures();
            hologram.drawMeshes(frustum);
            hologram.drawSpecialTiles(frustum, cameraX, cameraY, cameraZ);
            mc.renderEngine.bindTexture(TextureMap.locationBlocksTexture);
            GL11.glPopMatrix();
        }
        GL11.glPopAttrib();
        mc.entityRenderer.disableLightmap(e.partialTicks);
    }

    /**
     * Marks the holograms that cover a changed block dirty. Public for the world's listener list.
     */
    public static final class DirtyTracker implements IWorldAccess {

        @Override
        public void markBlockForUpdate(int x, int y, int z) {
            for (StructureHologram hologram : HOLOGRAMS) hologram.markChanged(x, y, z);
        }

        @Override
        public void markBlockForRenderUpdate(int x, int y, int z) {}

        @Override
        public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {
            for (StructureHologram hologram : HOLOGRAMS) hologram.markChanged(x1, y1, z1, x2, y2, z2);
        }

        @Override
        public void playSound(String sound, double x, double y, double z, float volume, float pitch) {}

        @Override
        public void playSoundToNearExcept(EntityPlayer player, String sound, double x, double y, double z, float volume,
                float pitch) {}

        @Override
        public void spawnParticle(String name, double x, double y, double z, double vx, double vy, double vz) {}

        @Override
        public void onEntityCreate(Entity entity) {}

        @Override
        public void onEntityDestroy(Entity entity) {}

        @Override
        public void playRecord(String record, int x, int y, int z) {}

        @Override
        public void broadcastSound(int id, int x, int y, int z, int data) {}

        @Override
        public void playAuxSFX(EntityPlayer player, int id, int x, int y, int z, int data) {}

        @Override
        public void destroyBlockPartially(int breakerId, int x, int y, int z, int progress) {}

        @Override
        public void onStaticEntitiesChanged() {}
    }
}
