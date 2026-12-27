package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import org.junit.jupiter.api.Test;

/**
 * A number a script writes into an effect's slot is held as what the slot is read as. The slots that hold functions are
 * {@code EffectNumberScenario}'s: Photon's functions need a client.
 */
class FxSlotNumberTest {

    @Test
    void aNumberIsNoColor() {
        assertNull(PhotonFxInstance.coerce(ConfigValueType.COLOR, 1f));
    }

    @Test
    void aNumberInAPlainSlotHasItsType() {
        assertEquals(3, PhotonFxInstance.coerce(ConfigValueType.INT, 3f));
        assertEquals(0.5f, PhotonFxInstance.coerce(ConfigValueType.FLOAT, 0.5));
        assertEquals(true, PhotonFxInstance.coerce(ConfigValueType.BOOL, 1f));
    }
}
