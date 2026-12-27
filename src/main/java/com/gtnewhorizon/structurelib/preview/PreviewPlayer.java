package com.gtnewhorizon.structurelib.preview;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The creative player that structure elements see as the actor of a preview build. It ignores chat.
 */
@SideOnly(Side.CLIENT)
final class PreviewPlayer extends EntityPlayer {

    private static final GameProfile PROFILE = new GameProfile(
            UUID.nameUUIDFromBytes("StructureLib:PreviewPlayer".getBytes(StandardCharsets.UTF_8)),
            "[StructureLib Preview]");

    PreviewPlayer(World world) {
        super(world, PROFILE);
        capabilities.isCreativeMode = true;
        noClip = true;
    }

    /**
     * Places the player four blocks in front of {@code x y z} along {@code front}, looking at it.
     */
    void standInFrontOf(int x, int y, int z, ForgeDirection front) {
        double px = x + 0.5 + front.offsetX * 4, py = y + 1.62 + front.offsetY * 4, pz = z + 0.5 + front.offsetZ * 4;
        float yaw = switch (front) {
            case SOUTH -> 180f;
            case WEST -> 270f;
            case EAST -> 90f;
            default -> 0f;
        };
        float pitch = front == ForgeDirection.UP ? 90f : front == ForgeDirection.DOWN ? -90f : 0f;
        setPositionAndRotation(px, py, pz, yaw, pitch);
        lastTickPosX = px;
        lastTickPosY = py;
        lastTickPosZ = pz;
    }

    @Override
    public void addChatMessage(IChatComponent message) {}

    @Override
    public boolean canCommandSenderUseCommand(int level, String command) {
        return false;
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates((int) posX, (int) posY, (int) posZ);
    }
}
