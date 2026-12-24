package com.gtnewhorizon.structurelib.observer;

/**
 * A tile entity whose structural state is not carried by its block and metadata, such as which machine a generic
 * machine block holds or which way it faces. The signature is part of every capture of its cell, so a change to it is a
 * change to the cell.
 * <p>
 * A tile entity that implements this should call {@link StructureOverlords#notifyChanged} when its signature changes,
 * and register an {@link ICaptureSignatureDecoder}, so the same signature can be computed from its saved NBT.
 */
public interface IStructureCaptureSource {

    int captureSignature();
}
