package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareDistance;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareName;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions.ContainerMatchType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions.HasTag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions.HasTags;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions.MatchesQuery;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions.MatchesTag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * <b>Unreal's built-in nodes that need no world</b>, run in a tree — ours, against doc 52 research {@code ue-builtin-nodes.md}
 * (Unreal ships no test of any of them): the Delay task's wait and its scheduled tick; Enum, Distance and Name Compare; the
 * four gameplay tag conditions, Matches Tag and Matches Query inverted too.
 */
class StateTreeBuiltinNodesTest extends StateTreeTestBase {

    enum Mode {
        FIRST,
        SECOND
    }

    enum Other {
        FIRST,
        SECOND
    }

    // ---- Delay ----

    /** Root → A ⟨Delay⟩, B; A goes to B when it succeeds or on Tag1. */
    private static TestContext delayTree(Consumer<StateTreeDelayTask.Data> setUp) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new StandNoTick("TaskB"));
        StateTreeEditorNode<StateTreeDelayTask> delay = a.addTask(new StateTreeDelayTask());
        setUp.accept(delay.getInstanceData());
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, b);
        a.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG1, TransitionType.GOTO_STATE, b);
        return new TestContext(compile(data), new StateTreeInstanceData());
    }

    @Test
    void aDelayWaitsItsDurationAskingOnlyForTheTickThatEndsIt() {
        TestContext exec = delayTree(d -> d.duration = 1.0f);
        exec.start();
        assertActive(exec, "Root", "A");
        StateTreeScheduledTick next = exec.getNextScheduledTick();
        assertTrue(next.hasCustomTickRate() && !next.shouldSleep(), "a tick asked for: " + next);
        assertEquals(1.0f, next.tickRate(), 1e-6f, "when the wait is up");
        assertEquals(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST, next.reason());
        exec.tick(0.4f);
        assertActive(exec, "Root", "A");
        assertEquals(0.6f, exec.getNextScheduledTick().tickRate(), 1e-6f, "what is left of it");
        exec.tick(0.6f);
        assertActive(exec, "Root", "B");
        assertTrue(exec.getNextScheduledTick().shouldSleep(), "its request given back: nothing left to tick for");
    }

    @Test
    void aDelayRunningForeverAsksForNothingAndNeverSucceeds() {
        TestContext exec = delayTree(d -> d.runForever = true);
        exec.start();
        assertTrue(exec.getNextScheduledTick().shouldSleep(), "the tree may sleep: " + exec.getNextScheduledTick());
        exec.tick(1000f);
        assertActive(exec, "Root", "A");
    }

    @Test
    void aRandomDeviationDrawsTheWaitWithinItsRangeAndNeverBelowNothing() {
        float min = Float.MAX_VALUE;
        float max = 0f;
        for (int i = 0; i < 300; i++) {
            TestContext exec = delayTree(d -> {
                d.duration = 1.0f;
                d.randomDeviation = 0.5f;
            });
            exec.start();
            float wait = exec.getNextScheduledTick().tickRate();
            min = Math.min(min, wait);
            max = Math.max(max, wait);
        }
        assertTrue(min >= 0.5f && max <= 1.5f, "within 1 ± 0.5: " + min + ".." + max);
        assertTrue(max - min > 0.5f, "and drawn, not fixed: " + min + ".." + max);
        for (int i = 0; i < 100; i++) {
            TestContext exec = delayTree(d -> {
                d.duration = 0.5f;
                d.randomDeviation = 2.0f;
            });
            exec.start();
            // a wait of exactly 0 (one draw in 2^24) would ask for every frame; a negative one always would
            StateTreeScheduledTick next = exec.getNextScheduledTick();
            assertTrue(
                    next.hasCustomTickRate() && next.tickRate() > 0f && next.tickRate() <= 2.5f,
                    "deviation past the duration starts at 0, not below: " + next);
        }
    }

    @Test
    void leavingTheStateEarlyGivesTheRequestBack() {
        TestContext exec = delayTree(d -> d.duration = 5.0f);
        exec.start();
        exec.sendEvent(StateTreeTestSupport.TAG1);
        exec.tick(0.1f);
        assertActive(exec, "Root", "B");
        assertTrue(exec.getNextScheduledTick().shouldSleep(), "no request left: " + exec.getNextScheduledTick());
    }

    // ---- conditions, in a tree ----

    /**
     * Root ⟨param Left⟩ → A ⟨enter: the condition, its {@code leftPath} bound to the parameter when given⟩, B.
     * Whether A was selected, i.e. the condition held.
     */
    private static <D> boolean holds(
            StateTreeConditionBase condition,
            @Nullable Class<?> leftType,
            @Nullable Object left,
            @Nullable String leftPath,
            Consumer<D> setUp) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new StandNoTick("TaskA"));
        StateTreeEditorNode<StateTreeConditionBase> node = a.addEnterCondition(condition);
        setUp.accept(node.getInstanceData());
        if (leftPath != null) {
            data.rootParameters.add("Left", leftType);
            data.rootParameters.set("Left", left);
            data.addPropertyBinding(
                    PropertyBindingPath.parse(data.rootParametersId, "Left"),
                    PropertyBindingPath.parse(node.id, leftPath));
        }
        root.addChildState("B").addTask(new StandNoTick("TaskB"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        List<String> active = exec.getActiveStateNames();
        exec.stop();
        return active.get(active.size() - 1).equals("A");
    }

    @Test
    void anEnumCompareBindsAnyEnumAndComparesTheConstant() {
        assertTrue(
                holds(
                        new CompareEnum(),
                        Mode.class,
                        Mode.SECOND,
                        "left",
                        (CompareEnum.Data d) -> d.right = StateTreeAnyEnum.of(Mode.SECOND)),
                "the same constant");
        assertFalse(
                holds(
                        new CompareEnum(),
                        Mode.class,
                        Mode.FIRST,
                        "left",
                        (CompareEnum.Data d) -> d.right = StateTreeAnyEnum.of(Mode.SECOND)),
                "another constant");
        assertFalse(
                holds(
                        new CompareEnum(),
                        Mode.class,
                        Mode.FIRST,
                        "left",
                        (CompareEnum.Data d) -> d.right = StateTreeAnyEnum.of(Other.FIRST)),
                "the same position in another enum is not the same — Unreal compares the enum too");
        assertFalse(
                holds(
                        new CompareEnum(true),
                        Mode.class,
                        Mode.SECOND,
                        "left",
                        (CompareEnum.Data d) -> d.right = StateTreeAnyEnum.of(Mode.SECOND)),
                "inverted");
    }

    @Test
    void anAnyEnumStartsAtItsEnumsFirstConstant() {
        StateTreeAnyEnum any = new StateTreeAnyEnum();
        any.initialize(Mode.class);
        assertEquals(Mode.FIRST, any.value);
        assertEquals(Mode.class, any.enumType());
        any.initialize(null);
        assertEquals(null, any.value, "no enum: nothing — Unreal's null enum");
    }

    /**
     * A file's constant this build has not got, of an enum it has: none, but still of that enum — Unreal keeps the enum
     * beside the number — and written back as it was. Of an enum it has not got: of no enum.
     */
    @Test
    void anAnyEnumOfAConstantGoneKeepsItsEnum() {
        String gone = Mode.class.getName() + "#GONE";
        StateTreeAnyEnum any = StateTreeAnyEnum.parse(gone);
        assertEquals(null, any.value);
        assertEquals(Mode.class, any.enumType());
        assertEquals(gone, any.write());
        assertEquals(gone, any.copy().write(), "a copy keeps what could not be read");
        assertEquals(Mode.class, any.copy().enumType());
        any.set(Other.FIRST);
        assertEquals(Other.class, any.enumType(), "set: the new constant's");
        any.set(null);
        assertEquals(null, any.enumType(), "set to none: of no enum");

        StateTreeAnyEnum missing = StateTreeAnyEnum.parse("no.such.Enum#FIRST");
        assertEquals(null, missing.enumType());
        assertEquals("no.such.Enum#FIRST", missing.write());
    }

    @Test
    void aDistanceCompareComparesTheDistanceSquared() {
        Vec3 origin = new Vec3(10_000_000.5, 64, -3);
        // 3-4-5: the distance is 5
        Consumer<CompareDistance.Data> at = d -> {
            d.target = origin.add(3, 4, 0);
            d.distance = 5;
        };
        assertTrue(holds(new CompareDistance(ComparisonOperator.EQUAL, false), Vec3.class, origin, "source", at));
        assertTrue(
                holds(new CompareDistance(ComparisonOperator.LESS_OR_EQUAL, false), Vec3.class, origin, "source", at));
        assertFalse(holds(new CompareDistance(ComparisonOperator.LESS, false), Vec3.class, origin, "source", at));
        assertFalse(holds(new CompareDistance(ComparisonOperator.EQUAL, true), Vec3.class, origin, "source", at));
        assertTrue(
                holds(
                        new CompareDistance(ComparisonOperator.EQUAL, false),
                        Vec3.class,
                        origin,
                        "source",
                        (CompareDistance.Data d) -> {
                            d.target = origin.add(3, 4, 0);
                            d.distance = -5;
                        }),
                "squared, a negative distance counts as its size");
    }

    @Test
    void aNameCompareMindsNoCaseAndTakesNothingForNone() {
        assertTrue(holds(new CompareName(), String.class, "Guard", "left", (CompareName.Data d) -> d.right = "gUARD"));
        assertFalse(
                holds(new CompareName(), String.class, "Guard", "left", (CompareName.Data d) -> d.right = "Guards"));
        assertTrue(holds(new CompareName(), String.class, "", "left", (CompareName.Data d) -> d.right = "None"));
        assertFalse(holds(new CompareName(true), String.class, "a", "left", (CompareName.Data d) -> d.right = "A"));
    }

    private static final GameplayTag PARENT = GameplayTag.of("Test.StateTree.Builtin");
    private static final GameplayTag CHILD = GameplayTag.of("Test.StateTree.Builtin.Child");
    private static final GameplayTag OTHER = GameplayTag.of("Test.StateTree.Builtin.Other");

    private static MatchesTag matchesTag(boolean exact, boolean invert) {
        MatchesTag condition = new MatchesTag();
        condition.exactMatch = exact;
        condition.invert = invert;
        return condition;
    }

    @Test
    void matchesTagMatchesItsParentsUnlessExact() {
        Consumer<MatchesTag.Data> parent = d -> d.right = PARENT;
        assertTrue(
                holds(matchesTag(false, false), GameplayTag.class, CHILD, "left", parent),
                "a child matches its parent");
        assertFalse(holds(matchesTag(true, false), GameplayTag.class, CHILD, "left", parent), "exactly: not");
        assertFalse(
                holds(
                        matchesTag(false, false),
                        GameplayTag.class,
                        PARENT,
                        "left",
                        (MatchesTag.Data d) -> d.right = CHILD),
                "a parent does not match its child");
        assertFalse(holds(matchesTag(false, true), GameplayTag.class, CHILD, "left", parent), "inverted");
        assertTrue(
                holds(
                        matchesTag(true, false),
                        GameplayTag.class,
                        CHILD,
                        "left",
                        (MatchesTag.Data d) -> d.right = CHILD),
                "exactly: the tag itself");
        assertFalse(
                holds(
                        matchesTag(false, false),
                        GameplayTag.class,
                        CHILD,
                        "left",
                        (MatchesTag.Data d) -> d.right = OTHER),
                "a sibling does not match");
    }

    @Test
    void hasTagNeedsNoBindingAndLooksAtParents() {
        HasTag hasTag = new HasTag();
        assertTrue(
                holds(hasTag, null, null, null, (HasTag.Data d) -> {
                    d.tagContainer = GameplayTagContainer.of(CHILD);
                    d.tag = PARENT;
                }),
                "the container is a Parameter: no binding, and a child's parent is in it");
        HasTag exact = new HasTag();
        exact.exactMatch = true;
        assertFalse(
                holds(exact, null, null, null, (HasTag.Data d) -> {
                    d.tagContainer = GameplayTagContainer.of(CHILD);
                    d.tag = PARENT;
                }),
                "exactly: not");
        HasTag exactItself = new HasTag();
        exactItself.exactMatch = true;
        assertTrue(
                holds(exactItself, null, null, null, (HasTag.Data d) -> {
                    d.tagContainer = GameplayTagContainer.of(CHILD);
                    d.tag = CHILD;
                }),
                "exactly: the tag itself is in it");
        assertFalse(
                holds(new HasTag(), null, null, null, (HasTag.Data d) -> {
                    d.tagContainer = GameplayTagContainer.of(CHILD);
                    d.tag = OTHER;
                }),
                "a tag not in it, nor above one in it");
    }

    private static HasTags hasTags(ContainerMatchType type, boolean exact) {
        HasTags condition = new HasTags();
        condition.matchType = type;
        condition.exactMatch = exact;
        return condition;
    }

    @Test
    void hasTagsMatchesAnyOrAllAndAnEmptyOtherContainerDecidesByItself() {
        GameplayTagContainer held = GameplayTagContainer.of(CHILD);
        assertTrue(
                holds(
                        hasTags(ContainerMatchType.ANY, false),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(PARENT, OTHER)),
                "any: the parent");
        assertFalse(
                holds(
                        hasTags(ContainerMatchType.ALL, false),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(PARENT, OTHER)),
                "all: not Other");
        assertFalse(
                holds(
                        hasTags(ContainerMatchType.ANY, true),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(PARENT)),
                "exactly: the parent is not held");
        assertFalse(
                holds(
                        hasTags(ContainerMatchType.ANY, false),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = new GameplayTagContainer()),
                "any of nothing: false");
        assertTrue(
                holds(
                        hasTags(ContainerMatchType.ALL, false),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = new GameplayTagContainer()),
                "all of nothing: true");
        // exactly, with one of the two held: any holds, all does not — the two exact checks told apart
        assertTrue(
                holds(
                        hasTags(ContainerMatchType.ANY, true),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(CHILD, OTHER)),
                "any exactly: Child");
        assertFalse(
                holds(
                        hasTags(ContainerMatchType.ALL, true),
                        GameplayTagContainer.class,
                        held,
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(CHILD, OTHER)),
                "all exactly: not Other");
        assertTrue(
                holds(
                        hasTags(ContainerMatchType.ALL, true),
                        GameplayTagContainer.class,
                        GameplayTagContainer.of(CHILD, OTHER),
                        "tagContainer",
                        (HasTags.Data d) -> d.otherContainer = GameplayTagContainer.of(CHILD, OTHER)),
                "all exactly: both held");
    }

    @Test
    void matchesQueryTakesTheQueryAndAnEmptyOneMatchesNothing() {
        GameplayTagContainer held = GameplayTagContainer.of(CHILD);
        MatchesQuery query = new MatchesQuery();
        query.tagQuery = GameplayTagQuery.matchingAny(GameplayTagContainer.of(PARENT));
        assertTrue(holds(query, GameplayTagContainer.class, held, "tagContainer", (MatchesQuery.Data d) -> {}));
        MatchesQuery other = new MatchesQuery();
        other.tagQuery = GameplayTagQuery.matchingAny(GameplayTagContainer.of(OTHER));
        assertFalse(
                holds(other, GameplayTagContainer.class, held, "tagContainer", (MatchesQuery.Data d) -> {}),
                "a query the container does not satisfy");
        MatchesQuery empty = new MatchesQuery();
        assertFalse(
                holds(empty, GameplayTagContainer.class, held, "tagContainer", (MatchesQuery.Data d) -> {}),
                "the empty query matches nothing");
        MatchesQuery inverted = new MatchesQuery();
        inverted.invert = true;
        assertTrue(
                holds(inverted, GameplayTagContainer.class, held, "tagContainer", (MatchesQuery.Data d) -> {}),
                "inverted, the empty query holds");
    }
}
