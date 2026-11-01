package com.lowdragmc.entitystudio.core.physics;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** <b>Chain presets</b> (doc 56 §17.14): each swinging from its root's angle to its tip's; loaded, a copy. */
class ChainPresetsTest {

    @Test
    void eachSwingsFromItsRootsAngleToItsTipsInAStraightLine() {
        PhysicsChain longHair = ChainPresets.byId("long_hair").settings().get();
        assertEquals(15, PhysicsChain.at(longHair.swing, longHair.swingAlong, 0), 1e-4f, "the root");
        assertEquals(22.5f, PhysicsChain.at(longHair.swing, longHair.swingAlong, 0.5f), 1e-4f, "half way");
        assertEquals(30, PhysicsChain.at(longHair.swing, longHair.swingAlong, 1), 1e-4f, "the tip");
        PhysicsChain pendant = ChainPresets.byId("pendant").settings().get();
        assertEquals(45, PhysicsChain.at(pendant.swing, pendant.swingAlong, 0), 1e-4f, "the same all along");
        assertFalse(pendant.stiffness > 0, "nothing pulls it back");
    }

    @Test
    void loadedItIsACopyAndEachAskedForIsANewOne() {
        PhysicsChain preset = ChainPresets.byId("ribbon").settings().get();
        PhysicsChain chain = new PhysicsChain().setSettings(preset);
        assertTrue(chain.settingsEqual(preset));
        chain.swingAlong.updateOrAddKey(0.5f, 0.1f);
        assertFalse(chain.settingsEqual(preset), "a key added to the chain's curve is not the preset's");
        assertNotSame(ChainPresets.byId("ribbon").settings().get(), ChainPresets.byId("ribbon").settings().get());
    }

    @Test
    void eachHasAnIdAndANameOfItsOwn() {
        Set<String> ids = new HashSet<>(), names = new HashSet<>();
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            assertTrue(ids.add(preset.id()), preset.id());
            assertTrue(names.add(preset.name()), preset.name());
            assertSame(preset, ChainPresets.byId(preset.id()));
        }
        assertNull(ChainPresets.byId("nothing"));
    }
}
