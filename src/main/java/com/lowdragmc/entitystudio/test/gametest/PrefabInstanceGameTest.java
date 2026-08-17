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
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAttachment;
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

    /** A component that opts into replication, to tell the two tiers apart. */
    public static final class StateProbe extends ESComponent {
        public String value = "";

        @Override
        public String type() {
            return "state_probe";
        }

        @Override
        public boolean replicatesState() {
            return true;
        }

        @Nullable
        @Override
        public CompoundTag serializeState() {
            CompoundTag tag = new CompoundTag();
            tag.putString("value", value);
            return tag;
        }

        @Override
        public void deserializeState(CompoundTag tag) {
            value = tag.getString("value");
        }

        @Override
        public CompoundTag serialize() {
            return serializeState();
        }

        @Override
        public void deserialize(CompoundTag tag) {
            deserializeState(tag);
        }
    }

    /** Answers prefab lookups from a map; everything else is absent, as a bare host would be. */
    private record LibraryStub(Map<String, ESObject> library) implements PrefabAssets.Resolver {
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
        public ESObject prefabTemplate(String ref) {
            return library.get(ref);
        }
    }

    /** @see ESMountGameTest for why the previous resolver is restored rather than null. */
    private static PrefabAssets.Resolver previousResolver;

    private static Map<String, ESObject> installLibrary() {
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
        ESComponents.register("state_probe", StateProbe::new);
        Map<String, ESObject> library = new HashMap<>();
        previousResolver = PrefabAssets.resolver();
        PrefabAssets.install(new LibraryStub(library));
        return library;
    }

    private static CompoundTag structureWith(PrefabAttachment... attachments) {
        CompoundTag tag = new CompoundTag();
        for (PrefabAttachment attachment : attachments) {
            tag.put(attachment.id(), attachment.serialize());
        }
        return tag;
    }

    /**
     * A nested prefab authored in another unit space is converted into its host's. The ratio's
     * direction is the whole difference between a sword in the hand and a speck in the hand, and
     * "the sword it sits in" is not "the outermost root" once anything nests twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabIsRescaledIntoItsHostUnits(GameTestHelper helper) {
        Map<String, ESObject> library = installLibrary();
        try {
            ESObject character = new ESObject("character");
            character.setUnitHeight(100f);                       // Khronos-Fox units
            ESObject sword = new ESObject("sword");
            sword.setUnitHeight(1f);                             // Mixamo units
            ESObject socket = new ESObject("socket");
            socket.addComponent(new PrefabInstanceComponent()).setPrefabRef("gem");
            sword.addChild(socket);
            ESObject gem = new ESObject("gem");
            gem.setUnitHeight(2f);
            library.put("character", character);
            library.put("sword", sword);
            library.put("gem", gem);

            PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
            assertTrue(helper, "the character instantiated", instance != null);
            instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
            ESObject mount = instance.attachments().getFirst();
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
        } finally {
            PrefabAssets.install(previousResolver);
        }
    }

    /** Tier 3 carries only what a component opted into — not every component's asset data. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void collectedStateOnlyContainsOptInComponents(GameTestHelper helper) {
        Map<String, ESObject> library = installLibrary();
        try {
            ESObject template = new ESObject("character");
            template.addComponent(new StateProbe()).value = "angry";
            ESObject silent = new ESObject("silent");
            silent.addComponent(new PrefabInstanceComponent());   // does not opt in
            template.addChild(silent);
            library.put("character", template);

            PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
            assertTrue(helper, "the character instantiated", instance != null);
            CompoundTag state = instance.collectComponentState();
            assertEq(helper, "only the opted-in component is in there", 1, state.getAllKeys().size());
            assertEq(helper, "and it carries its value", "angry",
                    state.getCompound("").getCompound("state_probe").getString("value"));
            helper.succeed();
        } finally {
            PrefabAssets.install(previousResolver);
        }
    }
}
