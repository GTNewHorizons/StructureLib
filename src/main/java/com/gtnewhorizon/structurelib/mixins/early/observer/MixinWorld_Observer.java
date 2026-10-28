package com.gtnewhorizon.structurelib.mixins.early.observer;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.observer.IOverlordHolder;
import com.gtnewhorizon.structurelib.observer.StructureOverlord;

@Mixin(World.class)
public class MixinWorld_Observer implements IOverlordHolder {

    @Unique
    private StructureOverlord structurelib$overlord;

    @Override
    public StructureOverlord structurelib$getOverlord() {
        return structurelib$overlord;
    }

    @Override
    public void structurelib$setOverlord(StructureOverlord overlord) {
        structurelib$overlord = overlord;
    }

    @Inject(method = "setBlockMetadataWithNotify", at = @At("RETURN"))
    private void structurelib$observeMetadata(int x, int y, int z, int meta, int flags,
            CallbackInfoReturnable<Boolean> cir) {
        if (structurelib$overlord != null && cir.getReturnValueZ()) structurelib$overlord.onCellChanged(x, y, z);
    }
}
