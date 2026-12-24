package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.observer.BypassTracer;

@Mixin(World.class)
public class MixinWorld_BypassTracer {

    @Inject(method = { "setBlock(IIILnet/minecraft/block/Block;II)Z", "setBlockMetadataWithNotify" }, at = @At("HEAD"))
    private void structurelib$enterNotifiedWrite(CallbackInfoReturnable<Boolean> cir) {
        BypassTracer.enter();
    }

    @Inject(
            method = { "setBlock(IIILnet/minecraft/block/Block;II)Z", "setBlockMetadataWithNotify" },
            at = @At("RETURN"))
    private void structurelib$exitNotifiedWrite(CallbackInfoReturnable<Boolean> cir) {
        BypassTracer.exit();
    }
}
