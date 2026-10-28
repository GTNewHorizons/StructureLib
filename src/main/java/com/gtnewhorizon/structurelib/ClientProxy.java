package com.gtnewhorizon.structurelib;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiNewChat;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.apache.commons.lang3.tuple.Pair;

import com.gtnewhorizon.structurelib.item.ItemConstructableTrigger;
import com.gtnewhorizon.structurelib.nei.NEIStructureLibConfig;
import com.gtnewhorizon.structurelib.net.RegistryOrderSyncMessage;
import com.gtnewhorizon.structurelib.net.SetChannelDataMessage;
import com.gtnewhorizon.structurelib.preview.HologramToggle;
import com.gtnewhorizon.structurelib.preview.PreviewDump;
import com.gtnewhorizon.structurelib.preview.StructureHolograms;
import com.gtnewhorizon.structurelib.preview.StructurePreviewWorld;
import com.gtnewhorizon.structurelib.preview.StructurePreviews;
import com.gtnewhorizon.structurelib.preview.TemporaryHints;
import com.gtnewhorizon.structurelib.preview.VisitRecorder;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.event.ConfigChangedEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class ClientProxy extends CommonProxy {

    private static final short[] RGBA_NO_TINT = { 255, 255, 255, 255 };
    /**
     * A throttle map for local player. Integrated server will use the throttle map in super class instead.
     */
    private static final Map<Object, Long> localThrottleMap = new HashMap<>();

    @Override
    public void hintParticleTinted(World w, int x, int y, int z, IIcon[] icons, short[] RGBa) {
        if (w instanceof StructurePreviewWorld preview) {
            preview.addIconHint(x, y, z, icons, RGBa);
            return;
        }
        if (VisitRecorder.isRecording(w)) return;
        TemporaryHints.add(w, x, y, z, icons, RGBa);
    }

    @Override
    public void hintParticleTinted(World w, int x, int y, int z, Block block, int meta, short[] RGBa) {
        hintParticleTinted(w, x, y, z, createIIconFromBlock(block, meta), RGBa);
    }

    @Override
    public void hintParticle(World w, int x, int y, int z, IIcon[] icons) {
        hintParticleTinted(w, x, y, z, icons, RGBA_NO_TINT);
    }

    @Override
    public void hintParticle(World w, int x, int y, int z, Block block, int meta) {
        hintParticleTinted(w, x, y, z, createIIconFromBlock(block, meta), RGBA_NO_TINT);
    }

    @Override
    public boolean updateHintParticleTint(EntityPlayer player, World w, int x, int y, int z, short[] rgBa) {
        if (player instanceof EntityPlayerMP) return super.updateHintParticleTint(player, w, x, y, z, rgBa);
        if (!isClientHintWorld(player, w)) return false;
        return TemporaryHints.setTint(x, y, z, rgBa);
    }

    @Override
    public HologramToggle toggleHologram(TileEntity controller, int side, ItemStack trigger) {
        return StructureHolograms.toggle(controller, side, trigger);
    }

    @Override
    public boolean markHintParticleError(EntityPlayer player, World w, int x, int y, int z) {
        if (player instanceof EntityPlayerMP) return super.markHintParticleError(player, w, x, y, z);
        if (!isClientHintWorld(player, w)) return false;
        return TemporaryHints.markError(x, y, z);
    }

    private boolean isClientHintWorld(EntityPlayer player, World w) {
        return player == getCurrentPlayer() && w == Minecraft.getMinecraft().theWorld && !VisitRecorder.isRecording(w);
    }

    @Override
    public void addThrottledChat(Object throttleKey, EntityPlayer player, IChatComponent text, short intervalRequired,
            boolean forceUpdateLastSend) {
        if (player instanceof EntityPlayerMP)
            super.addThrottledChat(throttleKey, player, text, intervalRequired, forceUpdateLastSend);
        else if (player != null)
            addThrottledChat(throttleKey, player, text, intervalRequired, forceUpdateLastSend, localThrottleMap);
    }

    private static IIcon[] createIIconFromBlock(Block block, int meta) {
        IIcon[] ret = new IIcon[6];
        for (int i = 0; i < 6; i++) {
            ret[i] = block.getIcon(i, meta);
        }
        return ret;
    }

    @Override
    public void addClientSideChatMessages(String... messages) {
        GuiNewChat chat = Minecraft.getMinecraft().ingameGUI.getChatGUI();
        for (String s : messages) {
            chat.printChatMessage(new ChatComponentText(s));
        }
    }

    @Override
    public EntityPlayer getCurrentPlayer() {
        return Minecraft.getMinecraft().thePlayer;
    }

    @Override
    public boolean isCurrentPlayer(EntityPlayer player) {
        return player == Minecraft.getMinecraft().thePlayer;
    }

    @Override
    public void startHinting(World w) {
        if (w.isRemote) TemporaryHints.start();
    }

    @Override
    public void endHinting(World w) {
        if (w.isRemote) TemporaryHints.end();
    }

    @Override
    public long getOverworldTime() {
        // there is no overworld, better just hope current world time is ok...
        return Minecraft.getMinecraft().theWorld.getTotalWorldTime();
    }

    @Override
    public void uploadChannels(ItemStack trigger) {
        StructureLib.net.sendToServer(new SetChannelDataMessage(trigger));
    }

    @Override
    public void preInit(FMLPreInitializationEvent e) {
        FMLCommonHandler.instance().bus().register(new FMLEventHandler());
        MinecraftForge.EVENT_BUS.register(new ForgeEventHandler());
        StructurePreviews.init();
        StructureHolograms.init();
        TemporaryHints.init();
        PreviewDump.init();
        if (Loader.isModLoaded("NotEnoughItems")) NEIStructureLibConfig.registerHandlerInfo();
    }

    public static void markTextureUsed(IIcon icon) {
        if (StructureLib.COMPAT instanceof IStructureCompat)
            ((IStructureCompat) StructureLib.COMPAT).markTextureUsed(icon);
    }

    static void sendRegistryOrderToServer() {
        if (FMLEventHandler.configSent) return;
        FMLEventHandler.configSent = true;
        for (String s : SortedRegistry.ALL_REGISTRIES.keySet()) {
            Pair<List<String>, List<String>> registryOrder = ConfigurationHandler.INSTANCE.getRegistryOrder(s);
            if (registryOrder == null || registryOrder.getKey().isEmpty() && registryOrder.getValue().isEmpty())
                continue;
            StructureLib.net
                    .sendToServer(new RegistryOrderSyncMessage(s, registryOrder.getKey(), registryOrder.getValue()));
        }
    }

    @Override
    public void loadComplete(FMLLoadCompleteEvent evt) {
        super.loadComplete(evt);
        for (Map.Entry<String, WeakReference<SortedRegistry<?>>> e : SortedRegistry.ALL_REGISTRIES.entrySet()) {
            SortedRegistry<?> r = e.getValue().get();
            if (r == null) continue;
            Pair<List<String>, List<String>> p = ConfigurationHandler.INSTANCE.getRegistryOrder(e.getKey());
            r.registerOrdering(getSPPlayerUUID(), p.getKey(), p.getValue());
        }
    }

    public UUID getSPPlayerUUID() {
        return EntityPlayer.func_146094_a(Minecraft.getMinecraft().getSession().func_148256_e());
    }

    public void displayConfigGUI(String category) {
        ConfigElement<Object> element = new ConfigElement<>(
                ConfigurationHandler.INSTANCE.getConfig().getCategory(category));
        GuiConfig guiConfig = new GuiConfig(
                null,
                element.getChildElements(),
                StructureLibAPI.MOD_ID,
                null,
                false,
                false,
                I18n.format(element.getLanguageKey()));
        Minecraft.getMinecraft().displayGuiScreen(guiConfig);
    }

    public static class FMLEventHandler {

        static boolean connected = false;
        static boolean configSent = false;

        @SubscribeEvent
        public void onPlayerLogIn(FMLNetworkEvent.ClientConnectedToServerEvent e) {
            connected = true;
            configSent = false;
        }

        @SubscribeEvent
        public void onPlayerLogOut(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
            connected = false;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onConfigChange(ConfigChangedEvent.PostConfigChangedEvent e) {
            if (connected && e.modID.equals(StructureLibAPI.MOD_ID)) {
                configSent = false;
                sendRegistryOrderToServer();
            }
        }
    }

    public static class ForgeEventHandler {

        @SubscribeEvent
        @SideOnly(Side.CLIENT)
        public void onMouseEvent(MouseEvent event) {
            final EntityPlayer player = Minecraft.getMinecraft().thePlayer;

            if (player == null || player.isDead) {
                return;
            }

            final ItemStack heldItem = player.getHeldItem();

            if (heldItem == null || !(heldItem.getItem() instanceof ItemConstructableTrigger)) return;

            if (event.button != 2 || !event.buttonstate) return;

            // Sink the middle click as soon as a projector is held, so vanilla pick block does not run
            event.setCanceled(true);

            final boolean isSneaking = player.isSneaking();
            if (isSneaking && !ChannelWipeConfirmation.confirm(player)) return;

            ChannelPickHandler.handleWorldPick(
                    player.worldObj,
                    player,
                    heldItem,
                    Minecraft.getMinecraft().objectMouseOver,
                    isSneaking);
        }

        @SubscribeEvent
        public void onEntityJoinWorld(EntityJoinWorldEvent e) {
            if (e.world.isRemote && e.entity instanceof EntityClientPlayerMP) {
                sendRegistryOrderToServer();
            }
        }

        @SubscribeEvent
        public void onWorldLoad(WorldEvent.Load e) {
            if (e.world.isRemote && !(e.world instanceof StructurePreviewWorld)) {
                // clear throttles. hopefully a world switch is enough long as a cool down.
                localThrottleMap.clear();
            }
        }
    }
}
