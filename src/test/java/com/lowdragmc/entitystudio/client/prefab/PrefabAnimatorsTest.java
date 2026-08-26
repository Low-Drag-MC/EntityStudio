package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.EmptyLibrary;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>The frame clock advances the same components the tick clock does.</b>
 *
 * <p>The two walks are separate on purpose — one belongs to the side with a screen and the other to
 * both — but "is this component running" must not be two different questions. It was: the tick pump
 * asked {@link ESComponent#isActive()} while this walk asked the component's own flag, which is
 * nearly the same answer and says nothing about whether anybody owns the tree.
 *
 * <p>⚠️ This class exists because that change was invisible to every other test. Swapping the gate
 * back left all 607 of them green, which means it was a change nothing was measuring — and an
 * unmeasured change is one that gets reverted by the next person with a plausible reason.
 *
 * <p>{@code PrefabAnimators} names no rendering type at all (that is {@code IPrefabDrawer}'s job), so
 * it is reachable from a plain unit test even though it lives on the client side.
 */
class PrefabAnimatorsTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** Counts the frames it was advanced on. */
    static final class Counted extends ESComponent {
        static final String TYPE = "es_test_animated";
        int frames;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {
        }
    }

    private static Counted install(ESObject on) {
        ESComponentType type = ESComponents.register(
                ESComponentType.of(Counted.TYPE, Counted::new).neverTicks());
        PrefabAnimators.register(type, (IPrefabAnimator<Counted>) (component, partial) -> component.frames++);
        return on.addComponent(new Counted());
    }

    @Test
    void aComponentInARunningTreeIsAdvanced() {
        ESObject root = new ESObject("root");
        Counted counted = install(root);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        PrefabAnimators.updateSubtree(root, 0.5f);
        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(2, counted.frames);
    }

    /**
     * <b>A tree nobody owns does not animate.</b>
     *
     * <p>The case the component's own flag cannot see: every flag from here to the root says yes, and
     * the tree is still half a document — one being deserialized, one part-way through a deep copy.
     * The tick pump has refused to run those since the tree gained an owner at all; this is the frame
     * clock agreeing.
     */
    @Test
    void anUnownedTreeDoesNotAnimate() {
        ESObject root = new ESObject("root");
        Counted counted = install(root);

        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(0, counted.frames, "its own flag is on, and nothing owns the tree");

        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(1, counted.frames, "and adopting it starts it, in that same call");
    }

    @Test
    void aSwitchedOffComponentDoesNotAnimateAndItsNeighbourStillDoes() {
        ESObject root = new ESObject("root");
        ESObject other = new ESObject("other");
        root.addChild(other);
        Counted off = install(root);
        Counted on = install(other);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        off.setEnabled(false);

        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(0, off.frames);
        assertEquals(1, on.frames);
    }

    /** An ancestor switched off stops it, though its own flag never changed. */
    @Test
    void anAncestorSwitchedOffStopsIt() {
        ESObject root = new ESObject("root");
        ESObject branch = new ESObject("branch");
        root.addChild(branch);
        Counted counted = install(branch);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        root.setEnabled(false);
        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(0, counted.frames);
    }

    /** A hidden object still animates — that is the whole difference between hidden and switched off. */
    @Test
    void aHiddenObjectStillAnimates() {
        ESObject root = new ESObject("root");
        Counted counted = install(root);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        root.setVisible(false);
        PrefabAnimators.updateSubtree(root, 0.5f);

        assertEquals(1, counted.frames, "it is still moving, and comes back where it would have been");
    }
}
