package com.gtnewhorizon.structurelib.preview;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.gtnewhorizon.gtnhlib.client.renderer.DirectTessellator;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.IVertexArrayObject;
import com.gtnewhorizon.gtnhlib.client.renderer.vao.VertexBufferType;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.DefaultVertexFormat;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.ConfigurationHandler;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * Icon hints spawned in the client world outside a structure preview build.
 * <p>
 * The hints added between {@link #start} and {@link #end} form one group. A group is removed after the hint lifespan,
 * when a newer group would exceed the hologram cap, and when the client changes world. Cells marked as errors draw
 * through other geometry.
 */
@SideOnly(Side.CLIENT)
public final class TemporaryHints {

    private static final short[] ERROR_TINT = { 255, 128, 128, 0 };

    private static final List<Group> GROUPS = new ArrayList<>();
    private static final Long2ObjectMap<Group> GROUP_OF_CELL = new Long2ObjectOpenHashMap<>();
    @Nullable
    private static Group current;
    private static int tick;

    private TemporaryHints() {}

    public static void init() {
        TemporaryHints handler = new TemporaryHints();
        FMLCommonHandler.instance().bus().register(handler);
        MinecraftForge.EVENT_BUS.register(handler);
    }

    /**
     * Starts a new group, ending the current one.
     */
    public static void start() {
        end();
        current = new Group();
    }

    /**
     * Ends the current group, which is shown from then on if it holds any hint.
     */
    public static void end() {
        Group group = current;
        current = null;
        if (group == null || group.hints.isEmpty()) return;
        while (!GROUPS.isEmpty() && GROUPS.size() >= ConfigurationHandler.INSTANCE.getMaxCoexistingHologram())
            remove(GROUPS.get(0));
        group.createdTick = tick;
        group.bound();
        GROUPS.add(group);
    }

    /**
     * Adds a hint cube at {@code x y z} to the current group, starting one if none is open.
     */
    public static void add(World world, int x, int y, int z, IIcon[] icons, short[] tint) {
        if (current == null) current = new Group();
        long pos = CoordinatePacker.pack(x, y, z);
        if (ConfigurationHandler.INSTANCE.isRemoveCollidingHologram()) {
            Group colliding = GROUP_OF_CELL.get(pos);
            if (colliding != null && colliding != current) remove(colliding);
        }
        current.hints.put(pos, new Hint(icons, tint, world.getLightBrightnessForSkyBlocks(x, y, z, 0)));
        GROUP_OF_CELL.put(pos, current);
    }

    /**
     * Changes the tint of the hint at {@code x y z}, and returns whether there is one.
     */
    public static boolean setTint(int x, int y, int z, short[] tint) {
        return update(x, y, z, tint, false);
    }

    /**
     * Tints the hint at {@code x y z} as an error and draws it through other geometry, and returns whether there is
     * one.
     */
    public static boolean markError(int x, int y, int z) {
        return update(x, y, z, ERROR_TINT, true);
    }

    private static boolean update(int x, int y, int z, short[] tint, boolean error) {
        long pos = CoordinatePacker.pack(x, y, z);
        Group group = GROUP_OF_CELL.get(pos);
        if (group == null) return false;
        Hint hint = group.hints.get(pos);
        hint.tint = tint;
        hint.error |= error;
        group.dirty = true;
        return true;
    }

    private static void remove(Group group) {
        GROUPS.remove(group);
        for (long pos : group.hints.keySet()) GROUP_OF_CELL.remove(pos, group);
        group.delete();
    }

    private static void clear() {
        for (Group group : GROUPS) group.delete();
        GROUPS.clear();
        GROUP_OF_CELL.clear();
        current = null;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || Minecraft.getMinecraft().isGamePaused()) return;
        tick++;
        int deadline = tick - ConfigurationHandler.INSTANCE.getHintLifespan();
        while (!GROUPS.isEmpty() && GROUPS.get(0).createdTick <= deadline) remove(GROUPS.get(0));
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load e) {
        if (e.world instanceof WorldClient && !(e.world instanceof StructurePreviewWorld)) clear();
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        Minecraft.getMinecraft().func_152344_a(TemporaryHints::clear);
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent e) {
        if (GROUPS.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        double cameraX = RenderManager.renderPosX, cameraY = RenderManager.renderPosY,
                cameraZ = RenderManager.renderPosZ;
        Frustrum frustum = new Frustrum();
        frustum.setPosition(cameraX, cameraY, cameraZ);

        mc.entityRenderer.enableLightmap(e.partialTicks);
        mc.renderEngine.bindTexture(TextureMap.locationBlocksTexture);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE_MINUS_CONSTANT_ALPHA, GL11.GL_CONSTANT_ALPHA);
        GL14.glBlendColor(1f, 1f, 1f, ConfigurationHandler.INSTANCE.getHintTransparency() / 255f);
        for (int through = 0; through < 2; through++) {
            if (through == 0) GL11.glEnable(GL11.GL_DEPTH_TEST);
            else GL11.glDisable(GL11.GL_DEPTH_TEST);
            for (Group group : GROUPS) {
                if (!group.isIn(frustum)) continue;
                if (group.dirty) group.mesh();
                IVertexArrayObject buffer = through == 0 ? group.normal : group.error;
                if (buffer == null) continue;
                if (through == 0) group.markTexturesUsed();
                GL11.glPushMatrix();
                GL11.glTranslated(group.originX - cameraX, group.originY - cameraY, group.originZ - cameraZ);
                buffer.render();
                GL11.glPopMatrix();
            }
        }
        GL11.glPopAttrib();
        mc.entityRenderer.disableLightmap(e.partialTicks);
    }

    private static final class Hint {

        private final IIcon[] icons;
        private final int brightness;
        private short[] tint;
        private boolean error;

        private Hint(IIcon[] icons, short[] tint, int brightness) {
            this.icons = icons;
            this.tint = tint;
            this.brightness = brightness;
        }
    }

    private static final class Group {

        private final Long2ObjectLinkedOpenHashMap<Hint> hints = new Long2ObjectLinkedOpenHashMap<>();
        private final Set<IIcon> animatedIcons = new ReferenceOpenHashSet<>();
        private int createdTick;
        private boolean dirty = true;
        private int originX, originY, originZ;
        private int minX, minY, minZ, maxX, maxY, maxZ;
        @Nullable
        private IVertexArrayObject normal, error;

        private boolean isIn(Frustrum frustum) {
            return frustum.isBoxInFrustum(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
        }

        private void bound() {
            minX = minY = minZ = Integer.MAX_VALUE;
            maxX = maxY = maxZ = Integer.MIN_VALUE;
            for (long pos : hints.keySet()) {
                int x = CoordinatePacker.unpackX(pos), y = CoordinatePacker.unpackY(pos),
                        z = CoordinatePacker.unpackZ(pos);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }
            originX = minX;
            originY = minY;
            originZ = minZ;
        }

        private void mesh() {
            delete();
            animatedIcons.clear();
            normal = mesh(false);
            error = mesh(true);
            dirty = false;
        }

        @Nullable
        private IVertexArrayObject mesh(boolean errors) {
            DirectTessellator tess = TessellatorManager
                    .startCapturingDirect(DefaultVertexFormat.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
            tess.startDrawingQuads();
            for (Long2ObjectMap.Entry<Hint> e : hints.long2ObjectEntrySet()) {
                Hint hint = e.getValue();
                if (hint.error != errors) continue;
                long pos = e.getLongKey();
                tess.setColorRGBA((int) (hint.tint[0] * .9f), (int) (hint.tint[1] * .95f), hint.tint[2], 255);
                tess.setBrightness(hint.brightness);
                for (int face = 0; face < 6; face++) {
                    IIcon icon = hint.icons[face];
                    if (icon == null) continue;
                    if (icon instanceof TextureAtlasSprite sprite && sprite.getFrameCount() > 1)
                        animatedIcons.add(icon);
                    StructureMesh.emitCubeFace(
                            tess,
                            face,
                            CoordinatePacker.unpackX(pos) - originX + 0.25,
                            CoordinatePacker.unpackY(pos) - originY + 0.25,
                            CoordinatePacker.unpackZ(pos) - originZ + 0.25,
                            0.5,
                            icon);
                }
            }
            tess.draw();
            if (tess.isEmpty()) {
                TessellatorManager.stopCapturingDirect();
                return null;
            }
            return TessellatorManager.stopCapturingDirectToVBO(VertexBufferType.IMMUTABLE);
        }

        private void markTexturesUsed() {
            for (IIcon icon : animatedIcons) StructureMesh.markTextureUsed(icon);
        }

        private void delete() {
            if (normal != null) normal.delete();
            if (error != null) error.delete();
            normal = error = null;
        }
    }
}
