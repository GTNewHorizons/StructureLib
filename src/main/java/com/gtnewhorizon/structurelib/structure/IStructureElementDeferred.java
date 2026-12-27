package com.gtnewhorizon.structurelib.structure;

import javax.annotation.Nullable;

/**
 * Use StructureUtility to instantiate
 */
public interface IStructureElementDeferred<T> extends IStructureElement<T> {

    /**
     * The element this one stands for when walked with {@code t}, or null if it cannot be told without walking.
     */
    @Nullable
    default IStructureElement<T> resolve(T t) {
        return null;
    }
}
