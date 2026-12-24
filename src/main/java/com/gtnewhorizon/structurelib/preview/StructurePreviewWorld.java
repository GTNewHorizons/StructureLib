package com.gtnewhorizon.structurelib.preview;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureLibAPI;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * The client-only world in which structure previews are built.
 * <p>
 * One instance is reused for every build, since constructing a {@link WorldClient} posts {@code WorldEvent.Load} to
 * every mod. It lives until the client disconnects, and nothing in it ticks unless a caller ticks it. Icon hints
 * spawned here are recorded instead of shown. {@link StructureMesh} loads snapshots back into it to mesh and render
 * them, since block and tile entity renderers read from a world. Use only from the client thread.
 */
@SideOnly(Side.CLIENT)
public final class StructurePreviewWorld extends WorldClient {

    /**
     * The controller cell location, which anchors the preview.
     */
    static final int ORIGIN_X = 0, ORIGIN_Y = 128, ORIGIN_Z = 0;

    static final int FULL_BRIGHT = (15 << 20) | (15 << 4);
    /**
     * The {@link com.gtnewhorizon.structurelib.block.BlockHint} meta of the air hint, the only hint with these side
     * icons.
     */
    private static final int AIR_HINT_META = 13;

    private static StructurePreviewWorld instance;

    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<TileEntity> tiles = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<StructureSnapshot.IconHint> iconHints = new Long2ObjectOpenHashMap<>();
    @Nullable
    private StructureSnapshot loaded;
    @Nullable
    private Long2ObjectMap<TileEntity> loadedTiles;
    @Nullable
    private PreviewPlayer player;
    static boolean querying;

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
     *
     * @throws IllegalStateException while a {@link StructurePreviews#query} reads the world
     */
    static StructurePreviewWorld acquire() {
        if (querying) throw new IllegalStateException("A structure preview cannot be built during a snapshot query");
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
        iconHints.clear();
        loadedTileEntityList.clear();
        loadedEntityList.clear();
        loaded = null;
        loadedTiles = null;
    }

    /**
     * The creative player that builds previews in this world.
     */
    PreviewPlayer player() {
        if (player == null) player = new PreviewPlayer(this);
        return player;
    }

    /**
     * Shows {@code snapshot} placed at the origin in place of the contents, reading through to it without copying. Its
     * tile entities are created on first lookup and kept in {@code snapshotTiles}, keyed by world position, which the
     * caller passes again with the same snapshot. Writes are ignored until the world is cleared.
     */
    void load(StructureSnapshot snapshot, Long2ObjectMap<TileEntity> snapshotTiles) {
        if (loaded == null) clear();
        loaded = snapshot;
        loadedTiles = snapshotTiles;
    }

    /**
     * Empties the preview world if it shows the snapshot whose tile entities are {@code snapshotTiles}.
     */
    static void unload(Long2ObjectMap<TileEntity> snapshotTiles) {
        if (instance != null && instance.loadedTiles == snapshotTiles) instance.clear();
    }

    /**
     * Records an icon hint at {@code x y z} if the cell is air, or if the hint is a
     * {@link com.gtnewhorizon.structurelib.block.BlockHint}, such as a hatch cell's numbered hint block. StructureLib's
     * hint that a cell must stay air is not recorded.
     */
    public void addIconHint(int x, int y, int z, IIcon[] icons, short[] tint) {
        IIcon side = icons[ForgeDirection.NORTH.ordinal()];
        if (side == hintBlockIcon(AIR_HINT_META)) return;
        if (getBlock(x, y, z) != Blocks.air && !isHintBlockIcon(side)) return;
        iconHints.put(CoordinatePacker.pack(x, y, z), new StructureSnapshot.IconHint(icons, tint));
    }

    private static IIcon hintBlockIcon(int meta) {
        return StructureLibAPI.getBlockHint().getIcon(ForgeDirection.NORTH.ordinal(), meta);
    }

    private static boolean isHintBlockIcon(IIcon icon) {
        for (int meta = 0; meta < 16; meta++) if (icon == hintBlockIcon(meta)) return true;
        return false;
    }

    Long2ObjectMap<Section> sections() {
        return sections;
    }

    Long2ObjectMap<TileEntity> tiles() {
        return tiles;
    }

    Long2ObjectMap<StructureSnapshot.IconHint> iconHints() {
        return iconHints;
    }

    // The World constructor looks up blocks and tile entities before the fields are assigned.

    @Override
    public Block getBlock(int x, int y, int z) {
        if (loaded != null) return loaded.getBlock(x - ORIGIN_X, y - ORIGIN_Y, z - ORIGIN_Z);
        return sections == null ? Blocks.air : Section.blockAt(sections, x, y, z);
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        if (loaded != null) return loaded.getMeta(x - ORIGIN_X, y - ORIGIN_Y, z - ORIGIN_Z);
        return sections == null ? 0 : Section.metaAt(sections, x, y, z);
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        if (tiles == null) return null;
        long pos = CoordinatePacker.pack(x, y, z);
        if (loaded == null) return tiles.get(pos);
        TileEntity te = loadedTiles.get(pos);
        if (te != null) return te;
        NBTTagCompound snapshotTag = loaded.tileTags()
                .get(CoordinatePacker.pack(x - ORIGIN_X, y - ORIGIN_Y, z - ORIGIN_Z));
        if (snapshotTag == null) return null;
        NBTTagCompound tag = (NBTTagCompound) snapshotTag.copy();
        tag.setInteger("x", x);
        tag.setInteger("y", y);
        tag.setInteger("z", z);
        te = TileEntity.createAndLoadEntity(tag);
        if (te != null) putTileEntity(loadedTiles, x, y, z, te);
        return te;
    }

    @Override
    public boolean setBlock(int x, int y, int z, Block block, int meta, int flags) {
        if (loaded != null) return false;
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
        if (loaded != null) return false;
        Section s = sections.get(Section.key(x, y, z));
        return s != null && s.setMeta(x, y, z, meta);
    }

    @Override
    public void setTileEntity(int x, int y, int z, TileEntity te) {
        if (loaded != null) return;
        if (te == null) removeTileEntity(x, y, z);
        else putTileEntity(tiles, x, y, z, te);
    }

    private void putTileEntity(Long2ObjectMap<TileEntity> map, int x, int y, int z, TileEntity te) {
        te.setWorldObj(this);
        te.xCoord = x;
        te.yCoord = y;
        te.zCoord = z;
        te.validate();
        TileEntity old = map.put(CoordinatePacker.pack(x, y, z), te);
        if (old != null && old != te) old.invalidate();
    }

    @Override
    public void removeTileEntity(int x, int y, int z) {
        if (loaded != null) return;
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
