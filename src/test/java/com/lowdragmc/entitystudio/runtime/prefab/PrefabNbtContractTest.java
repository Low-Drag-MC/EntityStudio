package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * The {@code .esprefab} NBT shape is a persistence contract: a saved prefab has to survive every
 * refactor of the classes that write it.
 *
 * <p>It is worth pinning because the failure mode is silent. An unknown component {@code type} is
 * dropped with a warning, not an error, so renaming a type or a key does not break anything
 * visibly — it just empties everyone's saved prefabs.
 */
class PrefabNbtContractTest {

    @Test
    void keySetIsStable() {
        ESObject object = new ESObject("body");
        CompoundTag tag = object.serialize();
        assertEquals(
                Set.of("name", "uuid", "enabled", "visible", "t", "r", "s", "components", "children"),
                tag.getAllKeys(),
                "the base key set every saved prefab contains — nothing missing, nothing extra");
    }

    /** Optional keys are written only when set, so old files stay byte-identical after a re-save. */
    @Test
    void optionalKeysAreOmittedWhenUnset() {
        CompoundTag plain = new ESObject("plain").serialize();
        assertFalse(plain.contains("unitHeight"));
        assertFalse(plain.contains("visibleDistance"));

        ESObject root = new ESObject("root");
        root.setUnitHeight(1.75f);
        root.setVisibleDistance(512f);
        assertEquals(1.75f, root.serialize().getFloat("unitHeight"), 1e-6f);
        assertEquals(512f, root.serialize().getFloat("visibleDistance"));
    }

    /** An absent switch means on, for both: a tree written without them was running and drawn. */
    @Test
    void absentSwitchesMeanOn() {
        CompoundTag tag = new ESObject("o").serialize();
        tag.remove("visible");
        tag.remove("enabled");
        assertTrue(ESObject.deserialize(tag).isVisible());
        assertTrue(ESObject.deserialize(tag).isEnabled());
    }
}
