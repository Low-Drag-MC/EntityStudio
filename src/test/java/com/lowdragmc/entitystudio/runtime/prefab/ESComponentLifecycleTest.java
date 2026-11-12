package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>When a component is running, and what it is told about starting and stopping.</b>
 *
 * <p>Two things are being pinned here and they pull in opposite directions.
 *
 * <p>The first is that <b>{@code onAttach} sees half a document</b> — deserialization gives a
 * component its owner before that owner has children, a parent or a tree. That is not a bug being
 * tolerated; it is what "attached" honestly means, and every component in this codebase that looks
 * around in {@code onAttach} has had to invent a retry counter to cope. So it is asserted, not
 * worked around, and {@link ESComponent#onLoaded()} is the moment that offers the rest.
 *
 * <p>The second is that <b>starting and stopping are not observable from inside a walk</b>. A
 * component stops running because something two levels above it was switched off; the walks that
 * would have visited it are precisely the walks that have just stopped descending into it. So the
 * notification is pushed, and the tests that matter most here are the ones where the component's own
 * flag never changes.
 */
class ESComponentLifecycleTest {

    /**
     * The switch is a {@code @Persisted boolean}, and a plain JUnit run has an empty accessor
     * registry — LDLib2's own {@code init()} cannot run without FML. Without this, serializing the
     * base class throws "No payload found for class boolean", which says nothing at all about
     * whether the switch is saved.
     */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** Records what it was told, in order — the only thing these tests actually assert. */
    static final class Diary extends ESComponent {
        final List<String> events = new ArrayList<>();

        @Override
        public String type() {
            return "diary";
        }

        @Override
        public void onAttach() {
            // deliberately reaching for the tree here: the point is what it finds
            events.add("attach:" + (owner == null ? "-" : owner.childObjects().size()) + ":"
                    + (tree() == null ? "no-tree" : "tree"));
        }

        @Override
        public void onLoaded() {
            events.add("loaded:" + (tree() == null ? "no-tree" : "tree"));
        }

        @Override
        public void onEnable() {
            events.add("enable");
        }

        @Override
        public void onDisable() {
            // recorded, not assumed: whether a component can still reach the tree while it is being
            // told to let go is the entire value of the notification
            events.add("disable:" + (tree() == null ? "no-tree" : "tree"));
        }

        @Override
        public void onDetach() {
            events.add("detach");
        }

        @Override
        public void onDestroy() {
            events.add("destroy");
        }

        @Override
        public void updateTick(float deltaSeconds) {
            events.add("tick");
        }
    }

    private static PrefabInstance adopt(ESObject root) {
        return PrefabInstance.in(ESAssets.of()).adopt(root);
    }

    // ---- what onAttach can and cannot see ----

    /**
     * The contract {@code onAttach} has always had, written down.
     *
     * <p>Deserialization reads a component and attaches it <i>before</i> it reads the object's
     * children, and the whole tree is adopted later still. Every consequence of that has been paid
     * for once already, in retry cooldowns.
     */
    @Test
    void onAttachSeesNeitherTheChildrenNorTheTree() {
        ESObject object = new ESObject("body");
        Diary diary = object.addComponent(new Diary());
        object.addChild(new ESObject("added afterwards"));

        assertEquals(
                List.of("attach:0:no-tree"),
                diary.events,
                "attached is attached: no children yet, and nobody owns the tree");
    }

    @Test
    void onLoadedWaitsUntilTheTreeIsWholeAndOwned() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        Diary diary = child.addComponent(new Diary());
        assertEquals(List.of("attach:0:no-tree"), diary.events, "still nothing owns it");

        adopt(root);

        assertEquals(
                List.of("attach:0:no-tree", "loaded:tree", "enable"),
                diary.events,
                "adopting is the moment the tree is whole, and loaded comes before enable");
    }

    @Test
    void onLoadedHappensOnceHoweverOftenItIsSwitchedOnAgain() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        adopt(root);
        diary.events.clear();

        root.setEnabled(false);
        root.setEnabled(true);
        root.setEnabled(false);
        root.setEnabled(true);

        assertEquals(
                List.of("disable:tree", "enable", "disable:tree", "enable"),
                diary.events,
                "loaded is once ever; enable is every time");
    }

    // ---- the transitions nothing could observe from inside a walk ----

    @Test
    void anAncestorSwitchingOffStopsAComponentThatNeverChanged() {
        ESObject root = new ESObject("root");
        ESObject middle = new ESObject("middle");
        ESObject leaf = new ESObject("leaf");
        root.addChild(middle);
        middle.addChild(leaf);
        Diary diary = leaf.addComponent(new Diary());
        adopt(root);
        diary.events.clear();

        root.setEnabled(false);

        assertEquals(List.of("disable:tree"), diary.events, "two levels up, and its own flag is untouched");
        assertTrue(diary.isEnabled(), "which is why its own flag must NOT have been rewritten");
        assertFalse(diary.isActive());
        assertFalse(leaf.isActiveInTree());
        assertFalse(leaf.isEnabledInTree(), "the ancestor's flag reaches it");
        assertTrue(leaf.isEnabled(), "the object's own flag is untouched too");
    }

    @Test
    void reparentingUnderADisabledBranchStopsTheWholeBranch() {
        ESObject root = new ESObject("root");
        ESObject off = new ESObject("off");
        ESObject moving = new ESObject("moving");
        ESObject under = new ESObject("under");
        moving.addChild(under);
        root.addChild(off);
        root.addChild(moving);
        Diary deep = under.addComponent(new Diary());
        adopt(root);
        off.setEnabled(false);
        deep.events.clear();

        moving.setParent(off, false);

        assertEquals(
                List.of("disable:tree"),
                deep.events,
                "a level below the object that moved, and nothing about it changed");
    }

    @Test
    void leavingTheTreeAltogetherStopsIt() {
        ESObject root = new ESObject("root");
        ESObject branch = new ESObject("branch");
        root.addChild(branch);
        Diary diary = branch.addComponent(new Diary());
        adopt(root);
        diary.events.clear();

        branch.setParent(null, false);

        assertEquals(
                List.of("disable:tree"),
                diary.events,
                "told while it could still reach the tree, then dropped from it");
        assertFalse(diary.isActive());
    }

    @Test
    void aComponentAddedToSomethingAlreadyRunningStartsAtOnce() {
        ESObject root = new ESObject("root");
        adopt(root);

        Diary diary = root.addComponent(new Diary());

        assertEquals(List.of("attach:0:tree", "loaded:tree", "enable"), diary.events);
    }

    // ---- releasing, and the order it happens in ----

    @Test
    void removingAComponentStopsItBeforeItLosesItsOwner() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        adopt(root);
        diary.events.clear();

        root.removeComponent(diary);

        assertEquals(
                List.of("disable:tree", "detach", "destroy"),
                diary.events,
                "disable is where a component lets go, and it cannot reach anything after detach");
    }

    /**
     * <b>Removing a component ends it</b> — and this is the half that was missing.
     *
     * <p>{@code onDestroy} fired when the tree was torn down and not when somebody deleted the
     * component, while {@code onDetach} fired on deletion and not on teardown. Exact mirror images,
     * so a component that closed a handle in either one leaked on the other path, silently. Both
     * Unreal ({@code UActorComponent::DestroyComponent}, ActorComponent.cpp:2153) and Unity
     * ({@code Destroy(component)}) fire the terminal callback on both.
     *
     * <p>Nothing in this codebase ever puts a removed component back, so removal really is the end
     * of it: the Inspector's remove button, and two importers stripping a clip component before
     * adding a blueprint.
     */
    @Test
    void aRemovedComponentIsToldItIsFinished() {
        ESObject root = new ESObject("root");
        Diary removed = root.addComponent(new Diary());
        ESObject sibling = new ESObject("sibling");
        root.addChild(sibling);
        Diary untouched = sibling.addComponent(new Diary());
        adopt(root);
        removed.events.clear();
        untouched.events.clear();

        root.removeComponent(removed);

        assertEquals(
                List.of("disable:tree", "detach", "destroy"), removed.events, "stopped, then unlinked, then ended");
        assertEquals(List.of(), untouched.events, "and nothing else was told anything");
    }

    /**
     * <b>Ended once, however it is reached.</b>
     *
     * <p>There are two ways to finish a component now — its tree was destroyed, or it was taken off
     * its object — and both can happen to the same one: an editor closes a document and then rebuilds
     * its Inspector over the top. The tree already refuses to be destroyed twice
     * ({@code PrefabInstance.destroy()}); this is the same argument one level down, and it only
     * became reachable when removal started ending components at all.
     */
    @Test
    void aComponentIsEndedOnceHoweverManyWaysItIsFinished() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        PrefabInstance tree = adopt(root);
        diary.events.clear();

        tree.destroy();
        root.removeComponent(diary);

        assertEquals(
                List.of("disable:tree", "destroy", "detach"),
                diary.events,
                "the tree ended it; removing it afterwards unlinks it and says nothing more");
    }

    @Test
    void destroyingATreeStopsEverythingInItBeforeEndingIt() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        Diary onRoot = root.addComponent(new Diary());
        Diary onChild = child.addComponent(new Diary());
        PrefabInstance tree = adopt(root);
        onRoot.events.clear();
        onChild.events.clear();

        tree.destroy();

        assertEquals(List.of("disable:tree", "destroy"), onRoot.events);
        assertEquals(List.of("disable:tree", "destroy"), onChild.events, "the whole subtree, not just the root");
    }

    /**
     * <b>Destroying twice destroys once.</b>
     *
     * <p>Two owners can each believe they are the last: the editor closes a document and then loads
     * another over the top, a level unloads while a despawn sweep is already running. A second
     * {@code onDestroy} is not a harmless repeat — it is the last call a component gets, which is
     * exactly where a handle gets closed, so the second one closes it again.
     */
    @Test
    void destroyingATreeTwiceEndsItOnce() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        PrefabInstance tree = adopt(root);
        diary.events.clear();

        tree.destroy();
        tree.destroy();

        assertEquals(List.of("disable:tree", "destroy"), diary.events);
    }

    @Test
    void anAlreadyStoppedComponentIsNotToldTwice() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        adopt(root);
        root.setEnabled(false);
        diary.events.clear();

        root.setEnabled(false);
        diary.setEnabled(false);
        root.removeComponent(diary);

        assertEquals(
                List.of("detach", "destroy"),
                diary.events,
                "it had already let go, so there is no second disable — but it is still ended");
    }

    // ---- the tick ----

    @Test
    void aDisabledObjectDoesNotTickAndItsSiblingStillDoes() {
        ESObject root = new ESObject("root");
        ESObject off = new ESObject("off");
        ESObject on = new ESObject("on");
        root.addChild(off);
        root.addChild(on);
        Diary stopped = off.addComponent(new Diary());
        Diary running = on.addComponent(new Diary());
        PrefabInstance tree = adopt(root);
        off.setEnabled(false);
        stopped.events.clear();
        running.events.clear();

        tree.updateTick();

        assertEquals(List.of(), stopped.events);
        assertEquals(List.of("tick"), running.events, "switching one branch off is not switching the tree off");
    }

    @Test
    void aDisabledComponentDoesNotTickAndItsNeighbourStillDoes() {
        ESObject root = new ESObject("root");
        ESObject other = new ESObject("other");
        root.addChild(other);
        Diary stopped = root.addComponent(new Diary());
        Diary running = other.addComponent(new Diary());
        PrefabInstance tree = adopt(root);
        stopped.setEnabled(false);
        stopped.events.clear();
        running.events.clear();

        tree.updateTick();

        assertEquals(List.of(), stopped.events);
        assertEquals(List.of("tick"), running.events);
    }

    /**
     * <b>A correction still reaches a component that has been switched off since.</b>
     *
     * <p>The one walk deliberately not gated. A component that was running during the ticks now
     * being withdrawn derived things from a history that did not happen, and it is the one that will
     * hand those things back when it is switched on again — so "disable, correct, enable" must not
     * be a way to keep stale state.
     */
    @Test
    void aRollbackIsNotGatedOnBeingSwitchedOn() {
        ESObject root = new ESObject("root");
        Rollbackable component = root.addComponent(new Rollbackable());
        adopt(root);
        root.setEnabled(false);

        root.rollbackSubtree();

        assertEquals(1, component.rollbacks);
    }

    static final class Rollbackable extends ESComponent {
        int rollbacks;

        @Override
        public String type() {
            return "rollbackable";
        }

        @Override
        public void onSimulationRollback() {
            rollbacks++;
        }
    }

    /**
     * The two "is it on" questions differ by exactly one thing: whether anybody owns the tree.
     *
     * <p>Anything that acts on the answer needs the ownership half — a mover must not claim a body
     * from a tree that is not running anywhere. Anything merely describing the document wants the
     * flags, or an editor that has not adopted its tree yet would grey out every row it has.
     */
    @Test
    void beingSwitchedOnIsNotTheSameAsRunning() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);

        assertTrue(child.isEnabledInTree(), "nothing has been switched off");
        assertFalse(child.isActiveInTree(), "but nobody owns it, so it is not running");

        adopt(root);
        assertTrue(child.isActiveInTree());

        root.setEnabled(false);
        assertFalse(child.isEnabledInTree(), "now it is switched off too");
        assertFalse(child.isActiveInTree());
    }

    // ---- it is saved ----

    /**
     * The component switch survives a save, and does so <b>without any component writing code for
     * it</b> — it is a {@code @Persisted} on the base class, so LDLib2's parser carries it for
     * every component there will ever be. Worth asserting precisely because nothing visibly does it.
     *
     * <p>⚠️ It was {@code @Configurable} until the switch moved onto the component's header bar, and
     * the two annotations are read by the <i>same</i> parser under the <i>same</i> key (the field
     * name) — which is the only reason moving a row was not also a save format change. This is what
     * says so.
     */
    @Test
    void theComponentSwitchIsSavedByTheBaseClassAlone() {
        Diary diary = new Diary();
        diary.setEnabled(false);

        CompoundTag tag = diary.serialize();
        assertTrue(tag.contains("enabled"), "written with no help from the subclass: " + tag.getAllKeys());

        Diary reloaded = new Diary();
        reloaded.deserialize(tag);
        assertFalse(reloaded.isEnabled());
    }

    @Test
    void theObjectSwitchesSurviveASave() {
        ESObject object = new ESObject("body");
        object.setEnabled(false);
        object.setVisible(false);

        ESObject reloaded = ESObject.deserialize(object.serialize());

        assertFalse(reloaded.isEnabled());
        assertFalse(reloaded.isVisible());
    }

    /**
     * <b>Instantiating carries the switches across.</b>
     *
     * <p>Every entity in the world gets its tree from {@link ESObject#copy()}, not from NBT — so
     * a copy that reset the flags would give a boss's second phase, authored off, to every boss that
     * ever spawns, switched on. The NBT round trip above says nothing about this path.
     */
    @Test
    void instantiatingKeepsWhatWasAuthoredOff() {
        ESObject root = new ESObject("root");
        ESObject phaseTwo = new ESObject("phase two");
        ESObject hidden = new ESObject("hidden");
        root.addChild(phaseTwo);
        root.addChild(hidden);
        phaseTwo.setEnabled(false);
        hidden.setVisible(false);

        ESObject copy = root.copy();

        assertFalse(copy.findByName("phase two").isEnabled(), "authored off, and it stays off");
        assertFalse(copy.findByName("hidden").isVisible());
        assertTrue(copy.isEnabled(), "and the rest of the tree is untouched");
    }

    /**
     * The <b>component's</b> switch survives instantiation too, and by a different route.
     *
     * <p>An object's flags are copied field by field; a component's go through its NBT, because that
     * is the only definition of a component's state that is guaranteed to stay in step with saving.
     * Two mechanisms, one promise — and the promise is the same one: every entity in the world gets
     * its tree from a copy, so a switch that did not come across would be a switch the author set and
     * nobody ever saw again.
     */
    @Test
    void instantiatingKeepsAComponentAuthoredOffToo() {
        ESComponents.register("diary", Diary::new);
        ESObject root = new ESObject("root");
        Diary authored = root.addComponent(new Diary());
        authored.setEnabled(false);

        ESObject copy = root.copy();

        Diary copied = copy.getComponent(Diary.class);
        assertNotNull(copied, "the type is registered, so the component came across at all");
        assertFalse(copied.isEnabled());
    }

    /**
     * <b>{@code isActive()} is what decides whether vanilla or a mover moves a body</b>, so its own
     * switch has to count.
     *
     * <p>{@code ESEntityRuntime.drivingMover} asks exactly this before suppressing vanilla's
     * {@code travel}. A version that only consulted the object's flags would keep naming a component
     * that has been switched off — and a body vanilla will not move because something else claims it,
     * while that something else has stopped running, is a body frozen in the middle of the world with
     * nothing logged anywhere.
     */
    @Test
    void aSwitchedOffComponentIsNotActiveEvenOnARunningObject() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        adopt(root);
        assertTrue(diary.isActive(), "running to begin with");

        diary.setEnabled(false);

        assertTrue(root.isActiveInTree(), "the object is still perfectly fine");
        assertFalse(diary.isActive(), "but this component is not the one running on it");
    }

    // an older save's absent switches meaning "on" is PrefabNbtContractTest.absentSwitchesMeanOn —
    // the same two assertions, in the class that owns the .esprefab persistence contract

    /**
     * Loading a switched-off tree must not <i>run</i> it on the way in.
     *
     * <p>Deserialization sets the flag on the object, but the component's notification comes from
     * the tree being adopted — so a component authored off gets attached and then nothing, rather
     * than a start followed immediately by a stop.
     */
    @Test
    void aComponentAuthoredOffIsNeverStarted() {
        ESObject root = new ESObject("root");
        Diary diary = root.addComponent(new Diary());
        diary.setEnabled(false);
        diary.events.clear();

        adopt(root);

        assertEquals(List.of(), diary.events, "not loaded, not enabled — it was never switched on");
    }
}
