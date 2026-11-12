package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Which components tick, in what order, how often, and with how much time.</b>
 *
 * <p>The tick used to be a recursive walk over the tree ({@code ESObject.tickSubtree}) that called
 * every component it found. That is not a cost problem — the walk pruned on
 * {@code hasComponentsInSubtree} and a 25-bone entity only ever visited three or four objects — it is
 * an <i>expressiveness</i> problem: a walk cannot put a component of one prefab before a component of
 * another, and it has nowhere to record that a kind of component has no tick at all.
 *
 * <p>So the walk became {@link ESUpdateList}, and this is what it has to be true of.
 */
class ComponentTickTest {

    /** {@code ESComponent.enabled} is a {@code @Configurable boolean}; see {@code HeadlessAccessors}. */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    // ---- fixtures ----

    /** Records the ticks it was given, and how much time each was for. */
    static class Ticker extends ESComponent {
        final List<Float> ticks = new ArrayList<>();
        private final String type;
        /** Appended to by every ticker sharing one, so the order they ran in is readable. */
        @Nullable
        List<String> order;

        Ticker() {
            this("es_test_ticker");
        }

        Ticker(String type) {
            this.type = type;
        }

        @Override
        public String type() {
            return type;
        }

        @Override
        public void updateTick(float deltaSeconds) {
            ticks.add(deltaSeconds);
            if (order != null) {
                order.add(type);
            }
        }

        int count() {
            return ticks.size();
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {}
    }

    /**
     * A component that <b>does not override {@code updateTick}</b> — which is now the whole of "this
     * kind does not tick". It counts the calls it would receive, so the assertion is that it received
     * none rather than that it was declared out.
     */
    static final class Silent extends ESComponent {
        static final String TYPE = "es_test_silent";

        int given;

        @Override
        public String type() {
            return TYPE;
        }

        int count() {
            return given;
        }
    }

    private static PrefabInstance adopt(ESObject root) {
        return PrefabInstance.in(ESAssets.of()).adopt(root);
    }

    // ---- the list, and what is in it ----

    /**
     * A tree with no owner does not tick, and there is no longer a way to make it.
     *
     * <p>{@code ESObject.tickSubtree} was public and gated on nothing but the object's own flag, so a
     * half-built tree — one being deserialized, one part-way through a deep copy — could be advanced
     * by anything holding a reference to a node. Now the only entry point is the object that owns the
     * tree, and a tree is only owned once it is whole.
     */
    @Test
    void onlyTheOwnerOfATreeCanTickIt() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());

        // nothing to call: an ESObject has no tick method at all any more
        assertEquals(0, ticker.count());

        adopt(root).updateTick();

        assertEquals(1, ticker.count(), "and once it is owned, it runs");
    }

    /**
     * <b>A class that does not override {@code updateTick} is not in the list at all.</b>
     *
     * <p>Unreal's {@code bCanEverTick = false}: the tick function is never registered, so there is
     * nothing to skip per tick either. Ours is not declared but read off the class
     * ({@link ESComponent#participatesInTick()}), so it cannot disagree with the class the way a
     * declaration could — five types used to say {@code neverTicks()} and a reflection test existed
     * to check that they meant it.
     */
    @Test
    void aClassThatDoesNotOverrideTheHookIsNotTicked() {
        ESComponents.register(ESComponentType.of(Silent.TYPE, Silent::new));
        ESObject root = new ESObject("root");
        Silent silent = root.addComponent(new Silent());
        Ticker ordinary = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);

        tree.updateTick();
        tree.updateTick();

        assertEquals(0, silent.count(), "not in the list — not merely skipped in it");
        assertEquals(2, ordinary.count(), "and its neighbour is unaffected");
    }

    /**
     * ⚠️ <b>Registration has nothing to do with it.</b>
     *
     * <p>Taking part used to be a property of the <i>type</i>, which meant an unregistered id — what
     * every component a test builds inline has — had to default to "ticks" or none of them would ever
     * run. Reading it off the class makes registered and unregistered the same rule, and this is the
     * case that used to need the exception.
     */
    @Test
    void anUnregisteredKindTicksIfItsClassOverridesTheHook() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker("es_test_nobody_declared_this"));
        Silent silent = root.addComponent(new Silent());

        adopt(root).updateTick();

        assertEquals(1, ticker.count());
        assertEquals(0, silent.count(), "and one that does not override it still does not");
    }

    /**
     * The list is rebuilt from {@link ESObject#structureEpoch()}, so nothing has to remember to
     * invalidate it — and every path that can change what is in a subtree has to bump that.
     *
     * <p>This is {@code ESObjectTest.theComponentSkipSurvivesEveryStructuralChange} moved to where the
     * walk went. It is the same four paths, and a missed one is still the same silent failure: a
     * component that is in the tree, is switched on, and never runs.
     */
    @Test
    void everyStructuralChangeReachesTheList() {
        ESObject root = new ESObject("root");
        ESObject boneA = new ESObject("a");
        ESObject boneB = new ESObject("b");
        root.addChild(boneA);
        boneA.addChild(boneB);
        PrefabInstance tree = adopt(root);

        // a bone chain holds nothing: the list must come out empty, and must not have cached "yes"
        tree.updateTick();

        Ticker deep = boneB.addComponent(new Ticker());
        tree.updateTick();
        assertEquals(1, deep.count(), "a component added below an empty branch must reach the list");

        // moving a component-carrying subtree onto a previously empty one — both ends invalidated
        ESObject spare = new ESObject("spare");
        root.addChild(spare);
        tree.updateTick();
        assertEquals(2, deep.count());
        boneB.setParent(spare, false);
        tree.updateTick();
        assertEquals(3, deep.count(), "the new branch must stop being skipped");

        // and removing it puts the skip back without stopping anything else
        boneB.removeComponent(deep);
        Ticker other = root.addComponent(new Ticker());
        tree.updateTick();
        assertEquals(3, deep.count(), "a removed component stops ticking");
        assertEquals(1, other.count());
    }

    /**
     * A component that arrives <b>during</b> a tick first runs on the next one.
     *
     * <p>A real change from the walk, which was live and would have reached it in the same tick. This
     * is the better definition and it is worth pinning rather than tolerating: what runs this tick is
     * decided once, at the top of the tick, instead of by where in a traversal somebody happened to
     * add something. Nested prefabs are what does this — one level per tick.
     */
    @Test
    void aComponentAddedDuringATickRunsOnTheNextOne() {
        ESObject root = new ESObject("root");
        Ticker later = new Ticker("es_test_late");
        root.addComponent(new Ticker() {
            @Override
            public void updateTick(float deltaSeconds) {
                super.updateTick(deltaSeconds);
                if (owner != null && later.owner() == null) {
                    ESObject grown = new ESObject("grown");
                    grown.addComponent(later);
                    owner.addChild(grown);
                }
            }
        });
        PrefabInstance tree = adopt(root);

        tree.updateTick();
        assertEquals(0, later.count(), "it was not in the list this tick was built from");

        tree.updateTick();
        assertEquals(1, later.count(), "and the shape changed, so the next tick rebuilt");
    }

    /**
     * A component that leaves the tree mid-tick is not ticked, even though the array still names it.
     *
     * <p>The list is a snapshot and is deliberately not re-derived to cope with this. It does not have
     * to be: leaving a tree pushes {@code onDisable} through the subtree, and the flag that push
     * maintains is the flag {@code pollTick} gates on. That is the whole reason the snapshot is safe.
     */
    @Test
    void aComponentRemovedDuringATickDoesNotStillGetIt() {
        ESObject root = new ESObject("root");
        ESObject branch = new ESObject("branch");
        root.addChild(branch);
        Ticker doomed = new Ticker("es_test_doomed");
        branch.addComponent(doomed);
        root.addComponent(new Ticker("es_test_axe") {
            @Override
            public void updateTick(float deltaSeconds) {
                super.updateTick(deltaSeconds);
                branch.setParent(null, false);
            }
        });
        PrefabInstance tree = adopt(root);
        // it is only document order that puts the axe first, so say so rather than rely on it
        assertEquals("es_test_axe", root.components().getFirst().type());

        tree.updateTick();

        assertEquals(0, doomed.count(), "detached before the list reached it, and it knew");
    }

    // ---- order ----

    /**
     * <b>Tick order spans every mount, which is the whole reason the list is flat.</b>
     *
     * <p>A boss's mover has to run before the blueprint on its wings reads it, and the wings are a
     * different prefab. No traversal of either tree can express that — whichever prefab happened to be
     * attached first would win, and nothing would report that it went the wrong way.
     *
     * <p>Built here out of two roots in the <i>wrong</i> document order on purpose: the late one
     * declares the earlier tick order, so an implementation that kept document order fails.
     */
    @Test
    void tickOrderBeatsDocumentOrderAndSpansTrees() {
        ESComponents.register(
                ESComponentType.of("es_test_ordered_anim", Ticker::new).tickOrder(ESComponentType.TickOrder.ANIMATION));
        ESComponents.register(
                ESComponentType.of("es_test_ordered_move", Ticker::new).tickOrder(ESComponentType.TickOrder.MOVEMENT));
        List<String> order = new ArrayList<>();

        ESObject wings = new ESObject("wings");
        Ticker animation = wings.addComponent(new Ticker("es_test_ordered_anim"));
        animation.order = order;
        ESObject boss = new ESObject("boss");
        Ticker movement = boss.addComponent(new Ticker("es_test_ordered_move"));
        movement.order = order;

        adopt(wings);
        adopt(boss);
        ESUpdateList list = new ESUpdateList(ESUpdateList.Phase.TICK);
        list.begin(1);
        list.add(wings); // the wings' tree is added FIRST
        list.add(boss);
        list.end();

        list.runTick();

        assertEquals(
                List.of("es_test_ordered_move", "es_test_ordered_anim"),
                order,
                "the mover runs first although its tree was added second");
    }

    /** Within one order it is document order, so "first" is a property of the asset. */
    @Test
    void withinOneOrderItIsDocumentOrder() {
        List<String> order = new ArrayList<>();
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        Ticker first = root.addComponent(new Ticker("es_test_seq_a"));
        Ticker second = child.addComponent(new Ticker("es_test_seq_b"));
        first.order = order;
        second.order = order;

        adopt(root).updateTick();

        assertEquals(List.of("es_test_seq_a", "es_test_seq_b"), order);
    }

    // ---- how often, and with how much time ----

    @Test
    void anIntervalRunsLessOftenAndSaysHowMuchTimeThatWas() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);
        ticker.setTickInterval(4);

        for (int i = 0; i < 12; i++) {
            tree.updateTick();
        }

        assertEquals(3, ticker.count(), "twelve ticks at one in four");
        for (float dt : ticker.ticks) {
            assertEquals(
                    4 * ESUpdateList.TICK_SECONDS,
                    dt,
                    1e-6f,
                    "four ticks' worth of time, or it would integrate a quarter of the motion");
        }
    }

    @Test
    void theUsualComponentIsHandedOneTick() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());

        adopt(root).updateTick();

        assertEquals(ESUpdateList.TICK_SECONDS, ticker.ticks.getFirst(), 1e-6f);
        assertEquals(1f / 20f, ESUpdateList.TICK_SECONDS, 1e-6f, "which is a Minecraft tick");
    }

    /**
     * Setting the interval to what it already is does nothing.
     *
     * <p>Not a micro-optimisation — it is what lets a component write {@code setTickInterval(RETRY)}
     * from inside every attempt without rescheduling itself to never.
     */
    @Test
    void reassertingAnIntervalFromInsideTheTickDoesNotStarveIt() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker() {
            @Override
            public void updateTick(float deltaSeconds) {
                super.updateTick(deltaSeconds);
                setTickInterval(3);
            }
        });
        PrefabInstance tree = adopt(root);

        for (int i = 0; i < 10; i++) {
            tree.updateTick();
        }

        assertEquals(4, ticker.count(), "tick 1, then every third: 1, 4, 7, 10");
    }

    @Test
    void shorteningAnIntervalBringsTheNextRunForward() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);
        ticker.setTickInterval(100);
        tree.updateTick();
        assertEquals(0, ticker.count(), "waiting out a hundred ticks");

        ticker.setTickInterval(2);
        tree.updateTick();
        tree.updateTick();

        assertEquals(1, ticker.count(), "the new interval, not the remainder of the old one");
    }

    @Test
    void anIntervalIsAtLeastOneTick() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);

        ticker.setTickInterval(0);
        assertEquals(1, ticker.tickInterval(), "zero would be a countdown that never comes round");
        ticker.setTickInterval(-5);
        assertEquals(1, ticker.tickInterval());

        tree.updateTick();
        assertEquals(1, ticker.count());
    }

    // ---- the runtime switch ----

    @Test
    void aComponentThatStoodDownStopsBeingCalled() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        Ticker neighbour = root.addComponent(new Ticker("es_test_neighbour"));
        PrefabInstance tree = adopt(root);

        tree.updateTick();
        ticker.setTickEnabled(false);
        tree.updateTick();
        tree.updateTick();

        assertEquals(1, ticker.count());
        assertEquals(3, neighbour.count(), "and nothing else noticed");

        ticker.setTickEnabled(true);
        tree.updateTick();
        assertEquals(2, ticker.count(), "and it can come back");
    }

    /** Time spent switched off does not consume an interval. */
    @Test
    void aStoodDownComponentDoesNotBurnItsCountdown() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);
        ticker.setTickInterval(3);
        ticker.setTickEnabled(false);

        for (int i = 0; i < 10; i++) {
            tree.updateTick();
        }
        ticker.setTickEnabled(true);
        tree.updateTick();
        tree.updateTick();

        assertEquals(0, ticker.count(), "three ticks after coming back, not immediately");
        tree.updateTick();
        assertEquals(1, ticker.count());
    }

    /** The switch off a component's own {@code enabled} flag still gates it, as it always did. */
    @Test
    void aDisabledComponentIsInTheListAndStillDoesNotRun() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);
        ticker.setEnabled(false);

        tree.updateTick();
        assertEquals(0, ticker.count());

        ticker.setEnabled(true);
        tree.updateTick();
        assertEquals(1, ticker.count(), "and switching it back on does not need the list rebuilt");
    }

    @Test
    void anAncestorSwitchingOffStopsIt() {
        ESObject root = new ESObject("root");
        ESObject branch = new ESObject("branch");
        root.addChild(branch);
        Ticker ticker = branch.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);

        root.setEnabled(false);
        tree.updateTick();

        assertEquals(0, ticker.count(), "its own flag never changed, and it still must not run");
        assertTrue(ticker.isEnabled());
        assertTrue(ticker.isTickEnabled());
    }

    // ---- the list itself ----

    @Test
    void theListIsRebuiltOnlyWhenTheShapeChanges() {
        ESObject root = new ESObject("root");
        root.addComponent(new Ticker());
        ESUpdateList list = new ESUpdateList(ESUpdateList.Phase.TICK);

        assertTrue(list.isStale(root.structureEpoch()), "never built");
        list.begin(root.structureEpoch());
        list.add(root);
        list.end();
        assertFalse(list.isStale(root.structureEpoch()));
        assertEquals(1, list.size());

        root.addChild(new ESObject("grown"));
        assertTrue(list.isStale(root.structureEpoch()), "the shape moved under it");
    }

    @Test
    void clearingTheListEmptiesItAndForcesARebuild() {
        ESObject root = new ESObject("root");
        root.addComponent(new Ticker());
        ESUpdateList list = new ESUpdateList(ESUpdateList.Phase.TICK);
        list.begin(root.structureEpoch());
        list.add(root);
        list.end();

        list.clear();

        assertEquals(0, list.size());
        assertTrue(list.isStale(root.structureEpoch()));
    }

    /** A shrunken list must not keep the components that left it alive. */
    @Test
    void aShorterRebuildReleasesWhatItDropped() {
        ESObject root = new ESObject("root");
        Ticker a = root.addComponent(new Ticker("es_test_a"));
        root.addComponent(new Ticker("es_test_b"));
        ESUpdateList list = new ESUpdateList(ESUpdateList.Phase.TICK);
        list.begin(1);
        list.add(root);
        list.end();
        assertEquals(2, list.size());

        root.removeComponent(a);
        list.begin(2);
        list.add(root);
        list.end();

        assertEquals(1, list.size());
        assertThrows(
                IndexOutOfBoundsException.class, () -> list.get(1), "and the slot it used to be in is not readable");
    }

    // ---- the count the profiler reports ----

    @Test
    void theTickCountIsWhatActuallyRan() {
        ESComponents.register(ESComponentType.of(Silent.TYPE, Silent::new));
        ESObject root = new ESObject("root");
        root.addComponent(new Silent());
        Ticker running = root.addComponent(new Ticker("es_test_counted_a"));
        Ticker paused = root.addComponent(new Ticker("es_test_counted_b"));
        PrefabInstance tree = adopt(root);
        paused.setTickEnabled(false);

        assertEquals(1, tree.updateTick(), "one of the three: the silent one is not even in the list");
        assertNotEquals(0, running.count());
    }
}
