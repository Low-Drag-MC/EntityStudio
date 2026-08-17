package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Quaternionf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code .esprefab} NBT shape is a persistence contract: a saved prefab has to survive every
 * refactor of the classes that write it.
 *
 * <p>It is worth pinning because the failure mode is silent. An unknown component {@code type} is
 * dropped with a warning, not an error, so renaming a type or a key does not break anything
 * visibly — it just empties everyone's saved prefabs.
 */
class PrefabNbtContractTest {

    @BeforeAll
    static void registerTypes() {
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
    }

    @Test
    void keySetIsStable() {
        ESObject object = new ESObject("body");
        CompoundTag tag = object.serialize();
        assertEquals(Set.of("name", "uuid", "visible", "t", "r", "s", "components", "children"),
                tag.getAllKeys(),
                "the base key set is what every saved prefab already on disk contains");
    }

    /** Optional keys are written only when set, so old files stay byte-identical after a re-save. */
    @Test
    void optionalKeysAreOmittedWhenUnset() {
        CompoundTag plain = new ESObject("plain").serialize();
        assertFalse(plain.contains("unitHeight"));

        ESObject root = new ESObject("root");
        root.setUnitHeight(1.75f);
        assertEquals(1.75f, root.serialize().getFloat("unitHeight"), 1e-6f);
    }


    /** An absent {@code visible} key (files written before the eye toggle existed) means visible. */
    @Test
    void absentVisibleMeansVisible() {
        CompoundTag tag = new ESObject("o").serialize();
        tag.remove("visible");
        assertTrue(ESObject.deserialize(tag).isVisible());
    }


}
