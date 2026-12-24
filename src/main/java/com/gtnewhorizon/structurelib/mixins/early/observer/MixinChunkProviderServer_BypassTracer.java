package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.observer.BypassTracer;

@Mixin(ChunkProviderServer.class)
public class MixinChunkProviderServer_BypassTracer {

    @Inject(method = "originalLoadChunk", at = @At("HEAD"), remap = false)
    private void structurelib$enterChunkProvision(int cx, int cz, CallbackInfoReturnable<Chunk> cir) {
        BypassTracer.enter();
    }

    @Inject(method = "originalLoadChunk", at = @At("RETURN"), remap = false)
    private void structurelib$exitChunkProvision(int cx, int cz, CallbackInfoReturnable<Chunk> cir) {
        BypassTracer.exit();
    }
}
