package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.EmptyLibrary;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>{@link ESComponent#isActive()} is remembered, not worked out — so it is checked against the
 * walk it replaced.</b>
 *
 * <p>It used to be {@code enabled && owner != null && owner.isActiveInTree()}: a walk to the root,
 * asked once per component per frame by the animator, once per component per tick by the pump, and
 * on every single suppression of vanilla ({@code DrivenEntities.isDriven} → {@code drivingMover}).
 * The same answer was already being <i>pushed</i> to every component by the notification that
 * delivers {@code onEnable}/{@code onDisable}, so the walk was recomputing something the component
 * had already been told.
 *
 * <p>⚠️ <b>A remembered answer that drifts fails silently and badly.</b> A mover that is running and
 * reports that it is not hands its body straight back to vanilla — no throw, no log, a character
 * that simply stops being driven. So this class exists to say that they agree, over whole trees,
 * after every operation that can change the answer.
 *
 * <p>Unreal keeps its equivalent cache honest exactly this way:
 * {@code checkSlow(OwnerPrivate == GetActorOwnerNoninline())} in a debug build. This project has no
 * debug build, so it has {@code PrefabInstanceTreeTest} for the tree pointer and this for the switch.
 */
class ComponentActiveCacheTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** Carries nothing; it exists to be asked whether it is running. */
    static final class Probe extends ESComponent {
        private final String type;

        Probe(String type) {
            this.type = type;
        }

        @Override
        public String type() {
            return type;
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {
        }
    }

    /**
     * ⚠️ <b>The whole subtree, every time.</b> Asserting on the one component an operation was aimed
     * at is what lets a missed recursion through: the push walks a subtree, and forgetting to descend
     * looks exactly like working.
     */
    private static void assertAgrees(ESObject root, String after) {
        List<String> wrong = new ArrayList<>();
        collect(root, after, wrong);
        assertTrue(wrong.isEmpty(), "the remembered answer disagrees with the walk:\n"
                + String.join("\n", wrong));
    }

    private static void collect(ESObject object, String after, List<String> wrong) {
        for (ESComponent component : object.components()) {
            if (component.isActive() != component.isActiveByWalk()) {
                wrong.add(after + ": " + object.name() + "/" + component.type()
                        + " remembers " + component.isActive()
                        + " but the walk says " + component.isActiveByWalk());
            }
        }
        for (ESObject child : object.childObjects()) {
            collect(child, after, wrong);
        }
    }

    /** A root, a middle, a leaf, and a component on each — deep enough for a missed recursion to show. */
    private static ESObject chain(List<Probe> out) {
        ESObject root = new ESObject("root");
        ESObject middle = new ESObject("middle");
        ESObject leaf = new ESObject("leaf");
        root.addChild(middle);
        middle.addChild(leaf);
        out.add(root.addComponent(new Probe("es_test_active_a")));
        out.add(middle.addComponent(new Probe("es_test_active_b")));
        out.add(leaf.addComponent(new Probe("es_test_active_c")));
        return root;
    }

    @Test
    void anUnownedTreeIsNotRunningAndAdoptingItStartsIt() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);

        assertAgrees(root, "built but not adopted");
        for (Probe probe : probes) {
            assertFalse(probe.isActive(), "nothing owns this tree yet");
        }

        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        assertAgrees(root, "adopted");
        for (Probe probe : probes) {
            assertTrue(probe.isActive());
        }
    }

    @Test
    void everyFlagOnEveryLevelKeepsThemAgreeing() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        ESObject middle = root.childObjects().getFirst();
        ESObject leaf = middle.childObjects().getFirst();

        root.setEnabled(false);
        assertAgrees(root, "root switched off");
        root.setEnabled(true);
        assertAgrees(root, "root switched on");

        middle.setEnabled(false);
        assertAgrees(root, "middle switched off");
        assertTrue(probes.getFirst().isActive(), "above the change, so untouched");
        assertFalse(probes.get(2).isActive(), "below it, and its own flag never changed");
        middle.setEnabled(true);
        assertAgrees(root, "middle switched on");

        leaf.setEnabled(false);
        assertAgrees(root, "leaf switched off");
        leaf.setEnabled(true);

        probes.get(1).setEnabled(false);
        assertAgrees(root, "one component switched off");
        probes.get(1).setEnabled(true);
        assertAgrees(root, "and on again");
    }

    /** Two flags off, one turned back on: the answer is still no, and it must remember that. */
    @Test
    void twoReasonsToBeOffAreNotOneReason() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        ESObject middle = root.childObjects().getFirst();

        middle.setEnabled(false);
        probes.get(1).setEnabled(false);
        assertAgrees(root, "object and component both off");

        probes.get(1).setEnabled(true);
        assertAgrees(root, "component back on, object still off");
        assertFalse(probes.get(1).isActive(), "its object is still switched off");

        middle.setEnabled(true);
        assertAgrees(root, "both back on");
        assertTrue(probes.get(1).isActive());
    }

    @Test
    void reparentingABranchKeepsThemAgreeing() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        ESObject off = new ESObject("off");
        root.addChild(off);
        off.setEnabled(false);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        ESObject middle = root.childObjects().getFirst();

        middle.setParent(off, false);
        assertAgrees(root, "branch dragged under a disabled object");
        assertFalse(probes.get(2).isActive(), "two levels down, and nothing about it changed");

        middle.setParent(root, false);
        assertAgrees(root, "dragged back out");
        assertTrue(probes.get(2).isActive());
    }

    @Test
    void leavingTheTreeAltogetherKeepsThemAgreeing() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);
        ESObject middle = root.childObjects().getFirst();

        middle.setParent(null, false);

        assertAgrees(root, "what is left of the tree");
        assertAgrees(middle, "the branch that was cut out");
        assertFalse(probes.get(1).isActive(), "nobody owns the branch now");
        assertFalse(probes.get(2).isActive());
        assertTrue(probes.getFirst().isActive(), "and the tree it left is unaffected");
    }

    @Test
    void destroyingTheTreeKeepsThemAgreeing() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance tree = PrefabInstance.in(new EmptyLibrary()).adopt(root);

        tree.destroy();

        assertAgrees(root, "destroyed");
        for (Probe probe : probes) {
            assertFalse(probe.isActive());
        }
    }

    @Test
    void addingAComponentToARunningTreeStartsItImmediately() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        Probe late = root.childObjects().getFirst().addComponent(new Probe("es_test_active_late"));

        assertAgrees(root, "component added to a running tree");
        assertTrue(late.isActive(), "not one tick later — the same call");
    }

    @Test
    void aComponentAuthoredOffIsNotRunningWhenTheTreeIsAdopted() {
        ESObject root = new ESObject("root");
        Probe probe = new Probe("es_test_active_a");
        probe.setEnabled(false);
        root.addComponent(probe);

        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        assertAgrees(root, "adopted with the component authored off");
        assertFalse(probe.isActive());
    }

    /** Deserialization builds bottom-up with no owner anywhere, then the whole thing is adopted. */
    @Test
    void aTreeBuiltBottomUpAgreesAtEveryStage() {
        ESObject leaf = new ESObject("leaf");
        Probe onLeaf = leaf.addComponent(new Probe("es_test_active_c"));
        assertAgrees(leaf, "leaf alone");

        ESObject middle = new ESObject("middle");
        middle.addComponent(new Probe("es_test_active_b"));
        middle.addChild(leaf);
        assertAgrees(middle, "leaf parented under middle, still unowned");

        ESObject root = new ESObject("root");
        root.addComponent(new Probe("es_test_active_a"));
        root.addChild(middle);
        assertAgrees(root, "whole tree built, still unowned");
        assertFalse(onLeaf.isActive());

        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        assertAgrees(root, "adopted");
        assertTrue(onLeaf.isActive());
    }

    /** A removed component is not running, and says so after its owner is gone. */
    @Test
    void aRemovedComponentAgreesThatItIsNotRunning() {
        List<Probe> probes = new ArrayList<>();
        ESObject root = chain(probes);
        PrefabInstance.in(new EmptyLibrary()).adopt(root);

        root.removeComponent(probes.getFirst());

        assertAgrees(root, "after a component was removed");
        assertFalse(probes.getFirst().isActive());
        assertFalse(probes.getFirst().isActiveByWalk(), "it has no owner at all now");
        assertEquals(2, probes.stream().filter(ESComponent::isActive).count(),
                "and the other two are untouched");
    }
}
