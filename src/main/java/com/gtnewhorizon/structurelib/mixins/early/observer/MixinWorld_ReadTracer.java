package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.observer.ReadTracer;

@Mixin(World.class)
public class MixinWorld_ReadTracer {

    @Inject(method = { "getBlock", "getBlockMetadata", "getTileEntity" }, at = @At("HEAD"))
    private void structurelib$traceRead(int x, int y, int z, CallbackInfoReturnable<?> cir) {
        ReadTracer.onRead((World) (Object) this, x, y, z);
    }

    @Inject(method = { "setBlock(IIILnet/minecraft/block/Block;II)Z", "setBlockMetadataWithNotify" }, at = @At("HEAD"))
    private void structurelib$enterWrite(CallbackInfoReturnable<Boolean> cir) {
        ReadTracer.enterSideEffect();
    }

    @Inject(
            method = { "setBlock(IIILnet/minecraft/block/Block;II)Z", "setBlockMetadataWithNotify" },
            at = @At("RETURN"))
    private void structurelib$exitWrite(CallbackInfoReturnable<Boolean> cir) {
        ReadTracer.exitSideEffect();
    }

    @Inject(
            method = { "markBlockForUpdate", "notifyBlocksOfNeighborChange(IIILnet/minecraft/block/Block;)V",
                    "notifyBlocksOfNeighborChange(IIILnet/minecraft/block/Block;I)V", "notifyBlockOfNeighborChange",
                    "func_147453_f" },
            at = @At("HEAD"))
    private void structurelib$enterNotification(CallbackInfo ci) {
        ReadTracer.enterSideEffect();
    }

    @Inject(
            method = { "markBlockForUpdate", "notifyBlocksOfNeighborChange(IIILnet/minecraft/block/Block;)V",
                    "notifyBlocksOfNeighborChange(IIILnet/minecraft/block/Block;I)V", "notifyBlockOfNeighborChange",
                    "func_147453_f" },
            at = @At("RETURN"))
    private void structurelib$exitNotification(CallbackInfo ci) {
        ReadTracer.exitSideEffect();
    }
}
