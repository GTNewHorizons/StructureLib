package com.gtnewhorizon.structurelib.observer;

/**
 * A controller whose structure is validated by re-running its own full check, observed through a
 * {@link LegacyStructureRecord}.
 */
public interface ILegacyStructureController {

    /**
     * Called by the coordinator when a check of {@code record} is due: after a grace period for a formed structure, or
     * a short delay for an unformed one, once an observed cell has changed or a check was requested. Run the full check
     * now through {@link LegacyStructureRecord#runCheck}.
     */
    void onStructureCheckDue(LegacyStructureRecord record);
}
