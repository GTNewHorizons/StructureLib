package com.gtnewhorizon.structurelib.preview;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * The client-only world structure previews are built in.
 * <p>
 * One instance is reused for every build, since constructing a {@link WorldClient} posts {@code WorldEvent.Load} to
 * every mod. It lives until the client disconnects, and nothing in it ticks unless a caller ticks it. Use only from the
 * client thread.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviewWorld extends WorldClient {

    /**
     * The controller cell location, which anchors the preview.
     */
    static final int ORIGIN_X = 0, ORIGIN_Y = 128, ORIGIN_Z = 0;

    private static final int FULL_BRIGHT = (15 << 20) | (15 << 4);

    private static StructurePreviewWorld instance;

    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<TileEntity> tiles = new Long2ObjectOpenHashMap<>();
    @Nullable
    private PreviewPlayer player;

    private StructurePreviewWorld(NetHandlerPlayClient netHandler) {
        super(
                netHandler,
                new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT),
                0,
                EnumDifficulty.PEACEFUL,
                new Profiler());
    }

    /**
     * The preview world of the current connection, emptied for a build.
     */
    static StructurePreviewWorld acquire() {
        StructurePreviewWorld world = get();
        world.clear();
        return world;
    }

    /**
     * The preview world of the current connection, with its current contents.
     */
    static StructurePreviewWorld get() {
        if (instance == null) {
            checkConnected();
            instance = new StructurePreviewWorld(Minecraft.getMinecraft().getNetHandler());
        }
        return instance;
    }

    /**
     * @throws IllegalStateException if the client is not connected to a world
     */
    static void checkConnected() {
        if (Minecraft.getMinecraft().getNetHandler() == null)
            throw new IllegalStateException("Structure previews need a connected client");
    }

    /**
     * Clears and unloads the preview world.
     */
    static void release() {
        if (instance == null) return;
        instance.clear();
        MinecraftForge.EVENT_BUS.post(new WorldEvent.Unload(instance));
        instance = null;
    }

    public void clear() {
        sections.clear();
        tiles.clear();
        loadedTileEntityList.clear();
        loadedEntityList.clear();
    }

    /**
     * The creative player that builds previews in this world.
     */
    PreviewPlayer player() {
        if (player == null) player = new PreviewPlayer(this);
        return player;
    }

    Long2ObjectMap<Section> sections() {
        return sections;
    }

    Long2ObjectMap<TileEntity> tiles() {
        return tiles;
    }

    // The World constructor looks up blocks and tile entities before the fields are assigned.

    @Override
    public Block getBlock(int x, int y, int z) {
        return sections == null ? Blocks.air : Section.blockAt(sections, x, y, z);
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        return sections == null ? 0 : Section.metaAt(sections, x, y, z);
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return tiles == null ? null : tiles.get(CoordinatePacker.pack(x, y, z));
    }

    @Override
    public boolean setBlock(int x, int y, int z, Block block, int meta, int flags) {
        Block old = getBlock(x, y, z);
        long sectionKey = Section.key(x, y, z);
        Section s = sections.get(sectionKey);
        if (block == Blocks.air) {
            if (s != null && s.set(x, y, z, null, 0) == 0) sections.remove(sectionKey);
            removeTileEntity(x, y, z);
            return old != Blocks.air;
        }
        if (s == null) sections.put(sectionKey, s = new Section());
        s.set(x, y, z, block, meta);
        boolean hasTile = block.hasTileEntity(meta);
        if (old != block || !hasTile) removeTileEntity(x, y, z);
        if (hasTile && getTileEntity(x, y, z) == null) {
            TileEntity te = block.createTileEntity(this, meta);
            if (te != null) setTileEntity(x, y, z, te);
        }
        return true;
    }

    @Override
    public boolean setBlockMetadataWithNotify(int x, int y, int z, int meta, int flags) {
        Section s = sections.get(Section.key(x, y, z));
        return s != null && s.setMeta(x, y, z, meta);
    }

    @Override
    public void setTileEntity(int x, int y, int z, TileEntity te) {
        if (te == null) {
            removeTileEntity(x, y, z);
            return;
        }
        te.setWorldObj(this);
        te.xCoord = x;
        te.yCoord = y;
        te.zCoord = z;
        te.validate();
        TileEntity old = tiles.put(CoordinatePacker.pack(x, y, z), te);
        if (old != null && old != te) old.invalidate();
    }

    @Override
    public void removeTileEntity(int x, int y, int z) {
        TileEntity old = tiles.remove(CoordinatePacker.pack(x, y, z));
        if (old != null) old.invalidate();
    }

    @Override
    public boolean blockExists(int x, int y, int z) {
        return true;
    }

    @Override
    public int getBlockLightValue(int x, int y, int z) {
        return 15;
    }

    @Override
    public int getBlockLightValue_do(int x, int y, int z, boolean useNeighborBrightness) {
        return 15;
    }

    @Override
    public int getSavedLightValue(EnumSkyBlock type, int x, int y, int z) {
        return 15;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minBlockLight) {
        return FULL_BRIGHT;
    }

    @Override
    public float getLightBrightness(int x, int y, int z) {
        return 1f;
    }

    @Override
    public boolean updateLightByType(EnumSkyBlock type, int x, int y, int z) {
        return false;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return BiomeGenBase.plains;
    }

    @Override
    public boolean spawnEntityInWorld(Entity entity) {
        return false;
    }

    @Override
    public void markBlockForUpdate(int x, int y, int z) {}

    @Override
    public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {}

    @Override
    public void func_147479_m(int x, int y, int z) {}

    @Override
    public void notifyBlockChange(int x, int y, int z, Block block) {}

    @Override
    public void notifyBlocksOfNeighborChange(int x, int y, int z, Block block) {}

    @Override
    public void notifyBlockOfNeighborChange(int x, int y, int z, Block block) {}

    @Override
    public void playSound(double x, double y, double z, String sound, float volume, float pitch,
            boolean distanceDelay) {}

    @Override
    public void playSoundEffect(double x, double y, double z, String sound, float volume, float pitch) {}

    @Override
    public void spawnParticle(String name, double x, double y, double z, double vx, double vy, double vz) {}

    @Override
    public void updateEntities() {}

    @Override
    public void tick() {}

    /**
     * Blocks and meta of one 16³ section.
     */
    static final class Section {

        final Block[] blocks = new Block[4096];
        final short[] metas = new short[4096];
        int count;

        /**
         * The key of the section holding {@code x y z} in a section map.
         */
        static long key(int x, int y, int z) {
            return CoordinatePacker.pack(x >> 4, y >> 4, z >> 4);
        }

        static Block blockAt(Long2ObjectMap<Section> sections, int x, int y, int z) {
            Section s = sections.get(key(x, y, z));
            return s == null ? Blocks.air : s.getBlock(x, y, z);
        }

        static int metaAt(Long2ObjectMap<Section> sections, int x, int y, int z) {
            Section s = sections.get(key(x, y, z));
            return s == null ? 0 : s.getMeta(x, y, z);
        }

        static int index(int x, int y, int z) {
            return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
        }

        Block getBlock(int x, int y, int z) {
            Block b = blocks[index(x, y, z)];
            return b == null ? Blocks.air : b;
        }

        int getMeta(int x, int y, int z) {
            return metas[index(x, y, z)] & 0xFFFF;
        }

        /**
         * Sets the meta of a non-air cell, and returns false without setting it if the cell is air.
         */
        boolean setMeta(int x, int y, int z, int meta) {
            int i = index(x, y, z);
            if (blocks[i] == null) return false;
            metas[i] = (short) meta;
            return true;
        }

        /**
         * Widens {@code bounds} (min x y z, max x y z) to every non-air cell, with this section's corner at
         * {@code baseX baseY baseZ}.
         */
        void extendBounds(int baseX, int baseY, int baseZ, int[] bounds) {
            for (int i = 0; i < 4096; i++) {
                if (blocks[i] != null)
                    StructureSnapshot.extendBounds(bounds, baseX + (i & 15), baseY + (i >> 8), baseZ + (i >> 4 & 15));
            }
        }

        /**
         * Sets one cell, {@code null} for air, and returns the number of non-air cells left.
         */
        int set(int x, int y, int z, Block block, int meta) {
            int i = index(x, y, z);
            if (blocks[i] == null && block != null) count++;
            else if (blocks[i] != null && block == null) count--;
            blocks[i] = block;
            metas[i] = (short) meta;
            return count;
        }
    }
}
