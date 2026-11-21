package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Instantiating a prefab: a copy that shares its assets, shares nothing mutable, and keeps its ids. Component state is
 * tested without a tree: the wire form (positional, by slot) in {@code ESStateWireTest}, the disk form (by name) in
 * {@code ESStateSaveTest}.
 */
class PrefabInstanceTest {

    private final Map<ResourceLocation, ESObject> library = new HashMap<>();

    /** A prefab id for this test's in-memory library. */
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    /**
     * The environment these trees are built in, carrying this test's own library. Not installed globally: a library
     * that travels with the tree is the point of {@link PrefabInstance#assets()}, and a test cannot leak its stub into
     * the next one.
     */
    private final PrefabInstance.Builder home = PrefabInstance.in(ESAssets.of(new LibraryStub()));

    @BeforeEach
    void setUp() {
        ESComponents.register("state_probe", StateProbe::new);
        library.clear();
    }

    @Test
    void instantiatingIsADeepCopy() {
        ESObject template = new ESObject("character");
        template.addChild(new ESObject("body"));
        library.put(id("character"), template);

        PrefabInstance a = home.instantiate(id("character"));
        PrefabInstance b = home.instantiate(id("character"));
        assertNotNull(a);
        assertNotNull(b);
        assertTrue(a.root() != template && b.root() != a.root());

        a.root().childObjects().getFirst().transform().localPosition(9, 9, 9);
        assertEquals(0f, template.childObjects().getFirst().transform().localPosition().x, 1e-6f);
        assertEquals(0f, b.root().childObjects().getFirst().transform().localPosition().x, 1e-6f);
    }

    /** A spawn keeps a copy, not its prefab: once the library lets go of it, so does the tree (doc 66 §7.1). */
    @Test
    void aTreeLetsGoOfItsPrefabWithTheLibrary() {
        library.put(id("crate"), new ESObject("crate"));
        PrefabInstance tree = home.instantiate(id("crate"));
        assertNotNull(tree);
        assertNotNull(tree.template(), "made from the library's");

        library.clear();
        for (int i = 0; i < 20 && tree.template() != null; i++) {
            System.gc();
        }
        assertNull(tree.template());
    }

    /** Built to keep it, as in a scene's edit level: the prefab it was made from, though the library has another now. */
    @Test
    void aTreeBuiltToKeepItsPrefabKeepsTheOneItWasMadeFrom() {
        library.put(id("crate"), new ESObject("crate"));
        PrefabInstance tree = home.keepingTemplate(true).instantiate(id("crate"));
        assertNotNull(tree);

        // re-saved: the library hands out another, and nothing but the tree holds the first
        library.put(id("crate"), new ESObject("crate, re-saved"));
        for (int i = 0; i < 5; i++) {
            System.gc();
        }
        assertNotNull(tree.template());
        assertEquals("crate", tree.template().name());
    }

    /** Every instance keeps the template's ids, through the real instantiate path both sides take. */
    @Test
    void everyInstanceAnswersToTheTemplatesIds() {
        ESObject template = new ESObject("character");
        ESObject body = new ESObject("body");
        template.addChild(body);
        library.put(id("character"), template);

        PrefabInstance a = home.instantiate(id("character"));
        PrefabInstance b = home.instantiate(id("character"));

        assertEquals(template.uuid(), a.root().uuid());
        assertEquals(a.root().uuid(), b.root().uuid());
        assertEquals(body.uuid(), a.root().childObjects().getFirst().uuid());
        assertEquals(body.uuid(), b.root().childObjects().getFirst().uuid());
    }

    @Test
    void missingPrefabDoesNotThrow() {
        assertNull(home.instantiate(id("nothing_here")));
    }

    // ---- helpers ----

    /** A component that opts into replication, so instantiation has something stateful to copy. */
    static final class StateProbe extends ESComponent {
        String value = "";

        @Override
        public String type() {
            return "state_probe";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(StateProbe.class)
                    .utf(
                            "value",
                            ESStateField.NET | ESStateField.SAVE,
                            probe -> probe.value,
                            (probe, next) -> probe.value = next);
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putString("value", value);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            value = tag.getString("value");
        }
    }

    /** Answers only for prefabs; everything else is "not installed on this client". */
    private final class LibraryStub implements AssetSource {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            ResourceLocation id = kind == ESAssetKinds.PREFAB ? ResourceLocation.tryParse(ref) : null;
            return id == null ? null : kind.cast(library.get(id));
        }
    }
}
