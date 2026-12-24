package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.observer.ReadTracer;

@Mixin(ChunkProviderServer.class)
public class MixinChunkProviderServer_ReadTracer {

    @Inject(
            method = "loadChunk(IILjava/lang/Runnable;)Lnet/minecraft/world/chunk/Chunk;",
            at = @At("HEAD"),
            remap = false)
    private void structurelib$enterChunkLoad(CallbackInfoReturnable<Chunk> cir) {
        ReadTracer.enterSideEffect();
    }

    @Inject(
            method = "loadChunk(IILjava/lang/Runnable;)Lnet/minecraft/world/chunk/Chunk;",
            at = @At("RETURN"),
            remap = false)
    private void structurelib$exitChunkLoad(CallbackInfoReturnable<Chunk> cir) {
        ReadTracer.exitSideEffect();
    }
}
