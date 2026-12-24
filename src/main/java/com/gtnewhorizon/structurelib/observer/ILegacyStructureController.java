package com.gtnewhorizon.structurelib.observer;

/**
 * A controller whose structure is validated by re-running its own full check, observed through a
 * {@link LegacyStructureRecord}.
 */
public interface ILegacyStructureController {

    /**
     * Called when a check of {@code record} is due. Implementations run the full check now through
     * {@link LegacyStructureRecord#runCheck}.
     */
    void onStructureCheckDue(LegacyStructureRecord record);

    /**
     * The name of this kind of structure, for log messages.
     */
    default String structureName() {
        return getClass().getName();
    }
}
