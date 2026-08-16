package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Instantiation plus the two replicated tiers of design doc 17 §3'.3 — structural attachments and
 * opt-in component state.
 *
 * <p>The property that matters is <b>convergence</b>: the desired set is replicated whole, so
 * applying it twice, or applying it to a client that missed an intermediate state, has to land on
 * the same tree. That is what buys the design its right to skip a general delta protocol.
 */
class PrefabInstanceTest {

    private final Map<String, ESObject> library = new HashMap<>();

    @BeforeEach
    void setUp() {
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
        ESComponents.register("state_probe", StateProbe::new);
        library.clear();
        PrefabAssets.install(new LibraryStub());
    }

    @AfterEach
    void tearDown() {
        PrefabAssets.install(null);
    }

    @Test
    void instantiatingIsADeepCopy() {
        ESObject template = new ESObject("character");
        template.addChild(new ESObject("body"));
        library.put("character", template);

        PrefabInstance a = PrefabInstance.create("character", PrefabContext.WORLD);
        PrefabInstance b = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(a);
        assertNotNull(b);
        assertTrue(a.root() != template && b.root() != a.root());

        a.root().childObjects().getFirst().setLocalPosition(9, 9, 9);
        assertEquals(0f, template.childObjects().getFirst().localPosition().x, 1e-6f);
        assertEquals(0f, b.root().childObjects().getFirst().localPosition().x, 1e-6f);
    }

    @Test
    void missingPrefabDoesNotThrow() {
        assertNull(PrefabInstance.create("nothing-here", PrefabContext.WORLD));
    }

    @Test
    void attachmentsAppearMountedOnTheirJoint() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));

        assertEquals(1, instance.attachments().size());
        ESObject mount = instance.attachments().getFirst();
        assertEquals("weapon", mount.name());
        assertSame(instance.root(), mount.parent());

        PrefabInstanceComponent nested = mount.getComponent(PrefabInstanceComponent.class);
        assertNotNull(nested);
        assertEquals("sword", nested.prefabRef());
        // the nested prefab expands on update, and its content belongs to the sword, not to us
        mount.updateTick();
        assertNotNull(nested.expanded());
        assertTrue(nested.expanded().isDerived());
        assertEquals(0, instance.root().serialize()
                .getList("children", net.minecraft.nbt.Tag.TAG_COMPOUND).size(),
                "replicated attachments are instance state, never asset content");
    }

    /**
     * A nested prefab authored in another unit space is converted into its host's. The ratio's
     * direction is the whole difference between a sword in the hand and a speck in the hand, and
     * "the sword it sits in" is not "the outermost root" once anything nests twice.
     */
    @Test
    void aNestedPrefabIsRescaledIntoItsHostUnits() {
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
        assertNotNull(instance);
        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        ESObject mount = instance.attachments().getFirst();
        mount.updateTick();

        ESObject expandedSword = mount.getComponent(PrefabInstanceComponent.class).expanded();
        assertNotNull(expandedSword);
        assertEquals(100f, expandedSword.localScale().x, 1e-4f,
                "host units per nested unit — inverted, the mounted prefab is a sub-pixel speck");

        ESObject nestedSocket = expandedSword.childObjects().getFirst();
        nestedSocket.updateTick();
        ESObject expandedGem = nestedSocket.getComponent(PrefabInstanceComponent.class).expanded();
        assertNotNull(expandedGem);
        assertEquals(0.5f, expandedGem.localScale().x, 1e-4f,
                "the gem converts against the sword it is nested in, not the outermost root");
    }

    /** An asset that recorded no height is left alone: guessing is worse than not converting. */
    @Test
    void anUnrecordedUnitHeightLeavesTheNestedPrefabAlone() {
        library.put("character", new ESObject("character"));   // never recorded one
        ESObject sword = new ESObject("sword");
        sword.setUnitHeight(1f);
        library.put("sword", sword);

        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);
        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        ESObject mount = instance.attachments().getFirst();
        mount.updateTick();

        ESObject expanded = mount.getComponent(PrefabInstanceComponent.class).expanded();
        assertNotNull(expanded);
        assertEquals(1f, expanded.localScale().x, 1e-4f);
    }

    @Test
    void applyingTheSameStructureTwiceChangesNothing() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);

        CompoundTag structure = structureWith(PrefabAttachment.of("weapon", "sword", ""));
        instance.applyStructure(structure);
        ESObject first = instance.attachments().getFirst();
        instance.applyStructure(structure.copy());
        assertSame(first, instance.attachments().getFirst(),
                "re-sending an unchanged set must not restart the attachment");
    }

    /**
     * Every replicated field of an attachment participates in "is this still current".
     *
     * <p>Comparing a subset is worse than not comparing at all: a client that watched the change
     * keeps the old transform while one that joins afterwards builds the new one, and the two
     * diverge permanently — which is precisely what re-sending the whole set is meant to prevent.
     */
    @Test
    void anAttachmentWhoseTransformChangedIsRebuilt() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        instance.applyStructure(structureWith(new PrefabAttachment("weapon", "sword", "",
                new org.joml.Vector3f(), new org.joml.Quaternionf().rotateY(1.2f),
                new org.joml.Vector3f(2, 2, 2))));

        assertEquals(1, instance.attachments().size());
        ESObject mount = instance.attachments().getFirst();
        assertEquals(2f, mount.localScale().x, 1e-5f, "the new scale reached the mount");
        assertEquals(new org.joml.Quaternionf().rotateY(1.2f).y, mount.localRotation().y, 1e-5f);
    }

    /** The non-transform fields count too — otherwise a re-equip is silently judged current. */
    @Test
    void anAttachmentWhosePrefabOrParentChangedIsRebuilt() {
        ESObject template = new ESObject("character");
        template.addChild(new ESObject("hand"));     // a bone object, like an import produces
        template.addChild(new ESObject("torso"));
        library.put("character", template);
        library.put("sword", new ESObject("sword"));
        library.put("shield", new ESObject("shield"));
        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "hand")));
        assertEquals(1, instance.attachments().size());
        assertEquals("hand", instance.attachments().getFirst().parent().name(),
                "the same id moved onto a bone hangs there");

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "shield", "hand")));
        assertEquals("shield", instance.attachments().getFirst()
                        .getComponent(PrefabInstanceComponent.class).prefabRef(),
                "swapping the prefab under the same id instantiates the new one");

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "shield", "torso")));
        assertEquals("torso", instance.attachments().getFirst().parent().name(),
                "re-parenting the same id hangs it under the new object");
    }

    /** Late joiners and watchers converge even when only the transform changed. */
    @Test
    void aLateJoinerConvergesAfterATransformOnlyChange() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        CompoundTag moved = structureWith(new PrefabAttachment("weapon", "sword", "",
                new org.joml.Vector3f(0, 1, 0), new org.joml.Quaternionf(), new org.joml.Vector3f(1, 1, 1)));

        PrefabInstance watched = PrefabInstance.create("character", PrefabContext.WORLD);
        PrefabInstance late = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(watched);
        assertNotNull(late);
        watched.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        watched.applyStructure(moved);
        late.applyStructure(moved);

        assertEquals(late.attachments().getFirst().localPosition(),
                watched.attachments().getFirst().localPosition());
    }

    @Test
    void removingAnAttachmentDetachesIt() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);

        instance.applyStructure(structureWith(PrefabAttachment.of("weapon", "sword", "")));
        ESObject mount = instance.attachments().getFirst();
        instance.applyStructure(new CompoundTag());

        assertTrue(instance.attachments().isEmpty());
        assertNull(mount.parent());
        assertEquals(0, instance.root().childObjects().size());
    }

    /** A client that never saw the intermediate states still lands on the same tree. */
    @Test
    void aLateJoinerConvergesOnTheSameTree() {
        library.put("character", new ESObject("character"));
        library.put("sword", new ESObject("sword"));
        library.put("shield", new ESObject("shield"));

        CompoundTag first = structureWith(PrefabAttachment.of("weapon", "sword", ""));
        CompoundTag both = first.copy();
        both.put("guard", PrefabAttachment.of("guard", "shield", "").serialize());

        PrefabInstance watched = PrefabInstance.create("character", PrefabContext.WORLD);
        PrefabInstance late = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(watched);
        assertNotNull(late);
        watched.applyStructure(first);
        watched.applyStructure(both);
        late.applyStructure(both);

        assertEquals(names(watched), names(late));
    }

    @Test
    void componentStateReachesOptInComponentsOnly() {
        ESObject template = new ESObject("character");
        template.addComponent(new StateProbe());
        ESObject child = new ESObject("head");
        child.addComponent(new StateProbe());
        template.addChild(child);
        library.put("character", template);

        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);
        CompoundTag rootState = new CompoundTag();
        rootState.putString("value", "enraged");
        CompoundTag perObject = new CompoundTag();
        perObject.put("state_probe", rootState);
        CompoundTag all = new CompoundTag();
        all.put("", perObject);   // empty name addresses the root

        instance.applyComponentState(all);

        assertEquals("enraged",
                instance.root().getComponent(StateProbe.class).value);
        assertEquals("", instance.root().childObjects().getFirst()
                .getComponent(StateProbe.class).value, "objects not named in the state are untouched");
    }

    @Test
    void collectedStateOnlyContainsOptInComponents() {
        ESObject template = new ESObject("character");
        template.addComponent(new StateProbe()).value = "angry";
        ESObject silent = new ESObject("silent");
        silent.addComponent(new PrefabInstanceComponent());   // does not opt in
        template.addChild(silent);
        library.put("character", template);

        PrefabInstance instance = PrefabInstance.create("character", PrefabContext.WORLD);
        assertNotNull(instance);
        CompoundTag state = instance.collectComponentState();
        assertEquals(1, state.getAllKeys().size());
        assertEquals("angry", state.getCompound("").getCompound("state_probe").getString("value"));
    }

    // ---- helpers ----

    private static java.util.List<String> names(PrefabInstance instance) {
        return instance.attachments().stream().map(ESObject::name).sorted().toList();
    }

    private static CompoundTag structureWith(PrefabAttachment... attachments) {
        CompoundTag tag = new CompoundTag();
        for (PrefabAttachment attachment : attachments) {
            tag.put(attachment.id(), attachment.serialize());
        }
        return tag;
    }

    /** A component that opts into replication, so the tier-3 plumbing has something to carry. */
    static final class StateProbe extends ESComponent {
        String value = "";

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
        public ESObject prefabTemplate(String ref) {
            return library.get(ref);
        }
    }
}
