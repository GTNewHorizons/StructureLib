package com.gtnewhorizon.structurelib.observer;

import javax.annotation.Nullable;

/**
 * Gives a {@link net.minecraft.world.World} a field for its {@link StructureOverlord}, so the block-change hot path
 * finds it without a map lookup. Implemented on {@code World} by a mixin.
 */
public interface IOverlordHolder {

    @Nullable
    StructureOverlord structurelib$getOverlord();

    void structurelib$setOverlord(@Nullable StructureOverlord overlord);
}
