package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstanceComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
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
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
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
    private record LibraryStub(Map<ResourceLocation, ESObject> library) implements PrefabAssets.Resolver {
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

    /**
     * The environment these trees are built in, carrying this test's own library.
     *
     * <p>Nothing is installed globally: the resolver travels with the tree, so a test cannot leave
     * its stub behind for the next one. That is what the install/restore pair here used to be for.
     */
    private static PrefabInstance.Builder home;

    private static Map<ResourceLocation, ESObject> installLibrary() {
        ESCommonComponents.register();
        ESComponents.register("state_probe", StateProbe::new);
        Map<ResourceLocation, ESObject> library = new HashMap<>();
        home = PrefabInstance.in(new LibraryStub(library));
        return library;
    }

    /** A root as the importer leaves it: already in blocks, with a transform scale of 1. */
    private static ESObject imported(String name) {
        ESObject root = new ESObject(name);
        root.setUnitHeight(ESObject.AUTHORED_HEIGHT);
        return root;
    }

    /**
     * <b>A nested prefab is left at the size it was authored, and inherits its parent's transform.</b>
     *
     * <p>⚠️ This is the opposite of what it used to assert, and the reversal is the point. Two
     * prefabs from two sources used to arrive in two different unit spaces — the Khronos fox 79
     * units tall, a Mixamo rig about 1 — so a sword mounted in a fox's hand was a sub-pixel speck
     * unless the ratio of their recorded heights was applied on the way in. The import converts both
     * into blocks now, so there is nothing to convert; and the scale an author puts on the parent
     * has to reach the child, which is what nesting means in Unity and in Unreal.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabIsRescaledIntoItsHostUnits(GameTestHelper helper) {
        Map<ResourceLocation, ESObject> library = installLibrary();
        ESObject character = imported("character");
        // the sword hangs off the character in the character's own asset, which is how a nested
        // prefab is authored: an object carrying a prefab_instance component
        ESObject hand = new ESObject("hand.R");
        // ⚠️ …and the hand is scaled by half, which is the assertion with teeth: whatever a nested
        // prefab does with its own size, an author's scale above it has to keep applying
        hand.transform().localScale(0.5f, 0.5f, 0.5f);
        hand.addComponent(new PrefabInstanceComponent()).setPrefabId(id("sword"));
        character.addChild(hand);
        ESObject sword = imported("sword");
        ESObject socket = new ESObject("socket");
        socket.addComponent(new PrefabInstanceComponent()).setPrefabId(id("gem"));
        sword.addChild(socket);
        ESObject gem = imported("gem");
        library.put(id("character"), character);
        library.put(id("sword"), sword);
        library.put(id("gem"), gem);

        PrefabInstance instance = home.instantiate(id("character"));
        assertTrue(helper, "the character instantiated", instance != null);
        ESObject mount = instance.root().findByName("hand.R");
        assertTrue(helper, "the hand came across in the copy", mount != null);
        instance.updateTick();

        ESObject expandedSword = mount.getComponent(PrefabInstanceComponent.class).expanded();
        assertTrue(helper, "the sword expanded", expandedSword != null);
        assertEq(helper, "the sword keeps its own scale, untouched by nesting",
                1f, expandedSword.transform().localScale().x, 1e-4f);
        // …and the half on the hand still reaches it, which is what makes the line above a statement
        // about units rather than about the parent being ignored
        assertEq(helper, "and the hand's own scale still applies to it",
                0.5f, expandedSword.transform().localToWorld().getScale(new org.joml.Vector3f()).x,
                1e-4f);

        // ⚠️ A SECOND tick, and it has to be: the socket's component arrived in the tree during the
        // first one, and the flat ticking list is built at the top of a tick. Nesting one deep now
        // costs one tick per level instead of resolving all the way down inside a live walk — which
        // is the better definition, and is exactly what this line is here to pin.
        ESObject nestedSocket = expandedSword.childObjects().getFirst();
        instance.updateTick();
        ESObject expandedGem = nestedSocket.getComponent(PrefabInstanceComponent.class).expanded();
        assertTrue(helper, "the gem expanded", expandedGem != null);
        assertEq(helper, "and so does the one nested inside that",
                1f, expandedGem.transform().localScale().x, 1e-4f);
        helper.succeed();
    }

    /**
     * <b>One prefab nested twice in one tree: each copy's references stay in that copy.</b>
     *
     * <p>Two swords, one on each hand. Every lookup by id is scoped to the tree's root, so if both
     * swords answered to the same ids the second sword's rig would resolve to the first sword's grip —
     * a perfectly plausible-looking bone, on the wrong hand. Instantiation keeps ids now, so the
     * nesting has to hand out new ones itself.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabNestedTwiceKeepsEachCopysReferencesInThatCopy(GameTestHelper helper) {
        Map<ResourceLocation, ESObject> library = installLibrary();   // registers the shipped kinds
        ESObject sword = imported("sword");
        ESObject grip = new ESObject("grip");
        sword.addChild(grip);
        sword.addComponent(new com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent())
                .setRootBoneRef(new com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef(grip));
        ESObject character = imported("character");
        for (String hand : new String[]{"hand.L", "hand.R"}) {
            ESObject mount = new ESObject(hand);
            mount.addComponent(new PrefabInstanceComponent()).setPrefabId(id("sword"));
            character.addChild(mount);
        }
        library.put(id("character"), character);
        library.put(id("sword"), sword);

        PrefabInstance instance = home.instantiate(id("character"));
        assertTrue(helper, "the character instantiated", instance != null);
        instance.updateTick();

        ESObject root = instance.root();
        for (String hand : new String[]{"hand.L", "hand.R"}) {
            ESObject expanded = root.findByName(hand).getComponent(PrefabInstanceComponent.class).expanded();
            assertTrue(helper, "the sword on " + hand + " expanded", expanded != null);
            ESObject ownGrip = expanded.findByName("grip");
            ESObject resolved = expanded.getComponent(
                    com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class)
                    .rootBone().resolve(root);
            assertTrue(helper, "the sword on " + hand + " is rigged to its own grip, not the other sword's",
                    resolved == ownGrip);
        }
        helper.succeed();
    }

    /** Tier 3 carries only what a component opted into — not every component's asset data. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void collectedStateOnlyContainsOptInComponents(GameTestHelper helper) {
        Map<ResourceLocation, ESObject> library = installLibrary();
        ESObject template = new ESObject("character");
        template.addComponent(new StateProbe()).value = "angry";
        ESObject silent = new ESObject("silent");
        silent.addComponent(new PrefabInstanceComponent());   // does not opt in
        template.addChild(silent);
        library.put(id("character"), template);

        PrefabInstance instance = home.instantiate(id("character"));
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

    /**
     * <b>A mounted tree refuses to be ticked on its own.</b>
     *
     * <p>An entity's trees are pumped from <i>one</i> list spanning every mount, because tick order
     * has to span them — a boss's mover must run before the blueprint on its wings reads it, and the
     * wings are a different prefab. So {@code PrefabInstance.updateTick()} is for a tree that is not
     * on an entity, and calling it on one that is would run every component of it a second time in the
     * same tick, at the wrong point in the order. A body moved twice, and nothing anywhere saying so —
     * this project has had that exact failure once already ({@code ESMountGameTest}). Hence a throw,
     * where a comment would have done nothing.
     *
     * <p>Here rather than in JUnit because "is this tree on an entity" needs an entity.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountedTreeRefusesToBeTickedOnItsOwn(GameTestHelper helper) {
        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(),
                new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        ESGameTestHelpers.tick(entity);

        var runtime = ESEntityRuntime.of(entity);
        assertTrue(helper, "the entity carries a tree", runtime != null && !runtime.isEmpty());
        PrefabInstance mounted = runtime.all().getFirst();

        boolean threw;
        try {
            mounted.updateTick();
            threw = false;
        } catch (IllegalStateException expected) {
            threw = true;
        }
        assertTrue(helper, "ticking a mounted tree by hand is refused, not silently doubled", threw);
        helper.succeed();
    }

    /** Counts the ticks it was given — the only thing the test below can honestly ask. */
    public static final class TickProbe extends ESComponent {
        public static final String TYPE = "estest_tick_probe";
        public int ticks;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void updateTick(float deltaSeconds) {
            ticks++;
        }
    }

    /**
     * ⚠️ <b>Repointing a mount at a prefab of the <i>same shape</i> still builds a tree that ticks.</b>
     *
     * <p>This is here because it happened. The ticking list is rebuilt when the trees' shape changes,
     * and shape is {@link ESObject#structureEpoch()} — a count of mutations of <b>one</b> tree, which
     * is only comparable while the tree is the same object. Two prefabs built the same way reach the
     * same number, so a mount repointed between them looked like nothing had changed at all: the list
     * went on naming components of a tree that had been destroyed, every one of which had been told it
     * was no longer running, and the entity silently stopped.
     *
     * <p>Two components on one object, differing in nothing, is exactly what {@code es_mp_orientation}
     * switches between — and the multi-client suite is where this was found, ninety seconds and three
     * processes in. Four seconds here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void repointingAMountAtAPrefabOfTheSameShapeStillTicks(GameTestHelper helper) {
        ESComponents.register(TickProbe.TYPE, TickProbe::new);
        Map<ResourceLocation, ESObject> library = new HashMap<>();
        for (String path : new String[]{"twin_a", "twin_b"}) {
            ESObject root = new ESObject(path);
            root.addComponent(new TickProbe());
            library.put(id(path), root);
        }
        PrefabAssets.installServer(new LibraryStub(library));

        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(),
                new BlockPos(1, 2, 1));
        var mounts = IESEntity.of(entity);
        mounts.addESMount(new ESMount(
                "body", id("twin_a"), ESMountFlags.CONTROL_ONLY));
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "the first tree ticks", probeTicks(entity) > 0);

        // the same mount id, a different prefab, an identical shape
        mounts.addESMount(new ESMount(
                "body", id("twin_b"), ESMountFlags.CONTROL_ONLY));
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "the replacement tree is what ticks now, and it does",
                probeTicks(entity) > 0);
        assertEq(helper, "and it really is the replacement",
                "twin_b",
                ESEntityRuntime.instance(entity, "body").root().name());
        helper.succeed();
    }

    private static int probeTicks(Entity entity) {
        TickProbe probe = ESEntityRuntime.find(entity, TickProbe.class);
        return probe == null ? 0 : probe.ticks;
    }
}
