package com.gtnewhorizon.structurelib.preview;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.gtnewhorizon.structurelib.StructureLib;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.observer.ICaptureSignatureDecoder;

import codechicken.nei.ItemList;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Writes the structure previews of a list of controllers to text files, for comparing the builder's output between runs
 * of a development client.
 * <p>
 * Enabled with {@code -Dstructurelib.previewDump=<list file>} and {@code -Dstructurelib.previewDump.out=<directory>}.
 * Each line of the list names a controller as {@code <item id> <damage> [stack size]}, and text after {@code #} is
 * ignored. Once the client is in a world and NEI's item list has loaded, each controller is built with the default
 * facing and no channels, and written to its own file. A file holds a header with the build's outcome, then one line
 * per non-air cell with its position, block id, and metadata. A tile entity's line adds its id, and its capture
 * signature when a decoder is registered with {@link StructureLibAPI#registerCaptureDecoder}. Cells are sorted, so two
 * dumps compare with a plain diff.
 */
@SideOnly(Side.CLIENT)
public final class PreviewDump {

    private static final String LIST_PROPERTY = "structurelib.previewDump";
    private static final String OUT_PROPERTY = "structurelib.previewDump.out";
    private static final boolean NEI = Loader.isModLoaded("NotEnoughItems");

    private final File list, out;
    private boolean done;

    private PreviewDump(File list, File out) {
        this.list = list;
        this.out = out;
    }

    public static void init() {
        String list = System.getProperty(LIST_PROPERTY);
        String out = System.getProperty(OUT_PROPERTY);
        if (list == null || out == null) return;
        FMLCommonHandler.instance().bus().register(new PreviewDump(new File(list), new File(out)));
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (done || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null || NEI && !ItemList.loadFinished) return;
        done = true;
        List<String> lines;
        try {
            lines = Files.readAllLines(list.toPath(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            StructureLib.LOGGER.error("Reading the structure preview list {} failed", list, ex);
            return;
        }
        int written = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int comment = line.indexOf('#');
            String[] fields = (comment < 0 ? line : line.substring(0, comment)).trim().split("\\s+");
            if (fields[0].isEmpty()) continue;
            try {
                dump(fields[0], Integer.parseInt(fields[1]), fields.length > 2 ? Integer.parseInt(fields[2]) : 1);
                written++;
            } catch (IOException | RuntimeException ex) {
                StructureLib.LOGGER.error("Writing the structure preview on line {} of {} failed", i + 1, list, ex);
            }
        }
        StructureLib.LOGGER.info("Wrote {} structure previews to {}", written, out);
    }

    private void dump(String itemId, int damage, int stackSize) throws IOException {
        List<String> lines = new ArrayList<>();
        String controller = itemId + " " + damage + " stack " + stackSize;
        Item item = (Item) Item.itemRegistry.getObject(itemId);
        StructureSnapshot snapshot = item == null ? null
                : StructurePreviews.getSnapshot(
                        new ItemStack(item, 1, damage),
                        new PreviewSettings(
                                stackSize,
                                PreviewSettings.DEFAULT.channels(),
                                PreviewSettings.DEFAULT.facing()));
        if (snapshot == null) {
            lines.add("# " + controller + ": no structure");
        } else {
            lines.add("# " + controller + ": " + snapshot.outcome());
            List<int[]> cells = new ArrayList<>();
            snapshot.forEachBlock((x, y, z, block, meta) -> cells.add(new int[] { x, y, z }));
            cells.sort(
                    Comparator.<int[]>comparingInt(c -> c[1]).thenComparingInt(c -> c[2]).thenComparingInt(c -> c[0]));
            for (int[] c : cells) lines.add(cell(snapshot, c[0], c[1], c[2]));
        }
        File file = new File(out, itemId.replace(':', '_') + "_" + damage + "_" + stackSize + ".txt");
        Files.createDirectories(out.toPath());
        Files.write(file.toPath(), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String cell(StructureSnapshot snapshot, int x, int y, int z) {
        Block block = snapshot.getBlock(x, y, z);
        StringBuilder line = new StringBuilder().append(x).append(' ').append(y).append(' ').append(z).append(' ')
                .append(Block.blockRegistry.getNameForObject(block)).append(' ').append(snapshot.getMeta(x, y, z));
        NBTTagCompound tile = snapshot.getTileTag(x, y, z);
        if (tile != null) {
            String tileId = tile.getString("id");
            line.append(' ').append(tileId);
            ICaptureSignatureDecoder decoder = StructureLibAPI.getCaptureDecoder(tileId);
            if (decoder != null) line.append(' ').append(Integer.toHexString(decoder.captureSignatureFromNBT(tile)));
        }
        return line.toString();
    }
}
