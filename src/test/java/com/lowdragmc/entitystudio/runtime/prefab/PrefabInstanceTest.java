package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Instantiating a prefab: a copy that shares its assets, shares nothing mutable, and keeps its ids.
 *
 * <p>What used to be here alongside it — applying a replicated state tag addressed by object and
 * component name — is gone. That form of state is bytes addressed by slot now, and its tests are in
 * {@code ESStateBlobTest}, where they need no tree at all.
 */
class PrefabInstanceTest {

    private final Map<ResourceLocation, ESObject> library = new HashMap<>();

    /** A prefab id for this test's in-memory library. */
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    /**
     * The environment these trees are built in, carrying this test's own library.
     *
     * <p>Not installed globally. A resolver that travels with the tree is the whole point of
     * {@link PrefabInstance#assets()}, and it means a test cannot leak its stub into the next one —
     * which the install/restore pair this replaced existed to paper over.
     */
    private final PrefabInstance.Builder home = PrefabInstance.in(new LibraryStub());

    @BeforeEach
    void setUp() {
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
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

    /**
     * <b>Every instance of a prefab calls each of its objects by the same id</b> — through the
     * library's real instantiate path, which is the one both sides of an entity take.
     *
     * <p>This is what makes a reference sent from the server's copy of an entity mean something on
     * the client's copy. {@code ESObjectTest} pins that {@code copy()} keeps ids; this pins that
     * instantiating <i>is</i> that copy, and not one that hands out new ones.
     */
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
        protected void defineState(
                com.lowdragmc.entitystudio.core.state.ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(StateProbe.class).utf("value",
                    com.lowdragmc.entitystudio.core.state.ESStateField.NET
                            | com.lowdragmc.entitystudio.core.state.ESStateField.SAVE,
                    probe -> probe.value, (probe, next) -> probe.value = next);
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
    private final class LibraryStub implements PrefabAssets.Resolver {
        @Nullable
        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            return library.get(ref);
        }
    }
}
