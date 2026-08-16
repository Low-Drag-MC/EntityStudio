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

    @Test
    void roundTripPreservesEverything() {
        ESObject root = new ESObject("root");
        root.setUnitHeight(3f);
        root.setLocalPosition(1, 2, 3);
        root.setLocalRotation(new Quaternionf().rotateY(0.5f));
        root.setLocalScale(2, 2, 2);
        root.setVisible(false);
        ESObject child = new ESObject("child");
        child.addComponent(new PrefabInstanceComponent()).setPrefabRef("sword");
        root.addChild(child);

        ESObject reloaded = ESObject.deserialize(root.serialize());
        assertEquals("root", reloaded.name());
        assertEquals(root.uuid(), reloaded.uuid(), "identity is persisted, not re-minted");
        assertFalse(reloaded.isVisible());
        assertEquals(3f, reloaded.unitHeight(), 1e-6f);
        assertEquals(1f, reloaded.localPosition().x, 1e-4f);
        assertEquals(2f, reloaded.localScale().y, 1e-4f);
        assertEquals(root.localRotation().y, reloaded.localRotation().y, 1e-4f);

        assertEquals(1, reloaded.childObjects().size());
        ESObject reloadedChild = reloaded.childObjects().getFirst();
        PrefabInstanceComponent component = reloadedChild.getComponent(PrefabInstanceComponent.class);
        assertNotNull(component);
        assertEquals("sword", component.prefabRef());
    }

    /** An absent {@code visible} key (files written before the eye toggle existed) means visible. */
    @Test
    void absentVisibleMeansVisible() {
        CompoundTag tag = new ESObject("o").serialize();
        tag.remove("visible");
        assertTrue(ESObject.deserialize(tag).isVisible());
    }

    /**
     * An unknown component type is skipped — it must not take the rest of the object with it, or a
     * prefab authored with one mod installed becomes unreadable without it.
     */
    @Test
    void unknownComponentTypesAreSkippedNotFatal() {
        ESObject object = new ESObject("o");
        object.addComponent(new PrefabInstanceComponent()).setPrefabRef("known");
        CompoundTag tag = object.serialize();
        CompoundTag unknown = new CompoundTag();
        unknown.putString("type", "from_a_mod_we_do_not_have");
        unknown.put("data", new CompoundTag());
        ((ListTag) tag.get("components")).add(unknown);

        ESObject reloaded = ESObject.deserialize(tag);
        assertEquals(1, reloaded.components().size());
        assertEquals("prefab_instance", reloaded.components().getFirst().type());
    }

    @Test
    void componentsCarryTheirTypeAndPayload() {
        ESObject object = new ESObject("o");
        object.addComponent(new PrefabInstanceComponent()).setPrefabRef("sword");
        ListTag components = object.serialize().getList("components", Tag.TAG_COMPOUND);
        assertEquals(1, components.size());
        assertEquals("prefab_instance", components.getCompound(0).getString("type"));
        assertEquals("sword", components.getCompound(0).getCompound("data").getString("prefab"));
    }
}
