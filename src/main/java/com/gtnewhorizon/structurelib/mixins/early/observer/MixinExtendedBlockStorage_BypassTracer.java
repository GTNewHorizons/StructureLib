package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.gtnewhorizon.structurelib.observer.BypassTracer;

/**
 * Applied after EndlessIDs, which overwrites both methods, so the injections land in the bodies that run.
 */
@Mixin(value = ExtendedBlockStorage.class, priority = 1100)
public class MixinExtendedBlockStorage_BypassTracer {

    @Inject(method = { "func_150818_a", "setExtBlockMetadata" }, at = @At("HEAD"))
    private void structurelib$traceWrite(CallbackInfo ci) {
        BypassTracer.onStorageWrite();
    }
}
