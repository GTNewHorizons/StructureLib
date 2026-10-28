package com.gtnewhorizon.structurelib.observer;

import net.minecraft.nbt.NBTTagCompound;

/**
 * Computes an {@link IStructureCaptureSource#captureSignature()} from a tile entity's saved NBT, for tile entities
 * known only by their NBT, such as those of a structure preview. Registered per tile-entity id with
 * {@link com.gtnewhorizon.structurelib.StructureLibAPI#registerCaptureDecoder}.
 */
@FunctionalInterface
public interface ICaptureSignatureDecoder {

    int captureSignatureFromNBT(NBTTagCompound tileNbt);
}
