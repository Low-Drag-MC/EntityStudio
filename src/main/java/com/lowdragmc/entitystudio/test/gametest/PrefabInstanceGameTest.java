package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstanceComponent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The two {@code PrefabInstanceTest} cases that instantiate a tree <b>with components on it</b>.
 *
 * <p>They moved out of JUnit when component serialization became annotation-driven: instantiating a
 * prefab clones each component through its own NBT, and that now goes through LDLib2's reflective
 * serializer, which needs an accessor registry only a launched game has. The rest of that file
 * builds component-free trees and still runs as a plain unit test.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PrefabInstanceGameTest {

    private PrefabInstanceGameTest() {
    }

    /** A prefab id for this test's in-memory library. */
    private static net.minecraft.resources.ResourceLocation id(String path) {
        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    /** A component that opts into replication, to tell the two tiers apart. */
    public static final class StateProbe extends ESComponent {
        public String value = "";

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

    /** Answers prefab lookups from a map; everything else is absent, as a bare host would be. */
    private record LibraryStub(Map<net.minecraft.resources.ResourceLocation, ESObject> library) implements PrefabAssets.Resolver {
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
        public ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
            return library.get(ref);
        }
    }

    /**
     * A host carrying this test's own library.
     *
     * <p>Nothing is installed globally: the resolver travels with the tree, so a test cannot leave
     * its stub behind for the next one. That is what the install/restore pair here used to be for.
     */
    private static PrefabContext host;

    private static Map<net.minecraft.resources.ResourceLocation, ESObject> installLibrary() {
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
        ESComponents.register("state_probe", StateProbe::new);
        Map<net.minecraft.resources.ResourceLocation, ESObject> library = new HashMap<>();
        host = new PrefabContext(() -> true, false, null, new LibraryStub(library));
        return library;
    }

    /**
     * A nested prefab authored in another unit space is converted into its host's. The ratio's
     * direction is the whole difference between a sword in the hand and a speck in the hand, and
     * "the sword it sits in" is not "the outermost root" once anything nests twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabIsRescaledIntoItsHostUnits(GameTestHelper helper) {
        Map<net.minecraft.resources.ResourceLocation, ESObject> library = installLibrary();
        ESObject character = new ESObject("character");
        character.setUnitHeight(100f);                       // Khronos-Fox units
        // the sword hangs off the character in the character's own asset, which is how a nested
        // prefab is authored: an object carrying a prefab_instance component
        ESObject hand = new ESObject("hand.R");
        hand.addComponent(new PrefabInstanceComponent()).setPrefabId(id("sword"));
        character.addChild(hand);
        ESObject sword = new ESObject("sword");
        sword.setUnitHeight(1f);                             // Mixamo units
        ESObject socket = new ESObject("socket");
        socket.addComponent(new PrefabInstanceComponent()).setPrefabId(id("gem"));
        sword.addChild(socket);
        ESObject gem = new ESObject("gem");
        gem.setUnitHeight(2f);
        library.put(id("character"), character);
        library.put(id("sword"), sword);
        library.put(id("gem"), gem);

        PrefabInstance instance = PrefabInstance.create(id("character"), host);
        assertTrue(helper, "the character instantiated", instance != null);
        ESObject mount = instance.root().findByName("hand.R");
        assertTrue(helper, "the hand came across in the copy", mount != null);
        mount.updateTick();

        ESObject expandedSword = mount.getComponent(PrefabInstanceComponent.class).expanded();
        assertTrue(helper, "the sword expanded", expandedSword != null);
        assertEq(helper, "host units per nested unit — inverted, the mount is a sub-pixel speck",
                100f, expandedSword.localScale().x, 1e-4f);

        ESObject nestedSocket = expandedSword.childObjects().getFirst();
        nestedSocket.updateTick();
        ESObject expandedGem = nestedSocket.getComponent(PrefabInstanceComponent.class).expanded();
        assertTrue(helper, "the gem expanded", expandedGem != null);
        assertEq(helper, "the gem converts against the sword it nests in, not the outermost root",
                0.5f, expandedGem.localScale().x, 1e-4f);
        helper.succeed();
    }

    /** Tier 3 carries only what a component opted into — not every component's asset data. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void collectedStateOnlyContainsOptInComponents(GameTestHelper helper) {
        Map<net.minecraft.resources.ResourceLocation, ESObject> library = installLibrary();
        ESObject template = new ESObject("character");
        template.addComponent(new StateProbe()).value = "angry";
        ESObject silent = new ESObject("silent");
        silent.addComponent(new PrefabInstanceComponent());   // does not opt in
        template.addChild(silent);
        library.put(id("character"), template);

        PrefabInstance instance = PrefabInstance.create(id("character"), host);
        assertTrue(helper, "the character instantiated", instance != null);

        int[] slots = {0};
        instance.root().forEachInSubtree(object -> {
            for (var component : object.components()) {
                if (component.replicatesState()) {
                    slots[0]++;
                }
            }
        });
        assertEq(helper, "only the opted-in component would be replicated", 1, slots[0]);
        helper.succeed();
    }
}
