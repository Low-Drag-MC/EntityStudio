package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledTurnModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The third movement channel, reached from a graph.</b>
 *
 * <p>{@code MovementModifierTest} proves the queueing rules and {@code MovementModifierGameTest}
 * proves the solver runs under the derived settings. Neither is reachable by an author: until these
 * nodes existed, the only way to start a modifier was to write Java, and the two production call
 * sites of {@code queueModifier} were both tests. A whole channel of Unreal's three was compiled,
 * documented and unusable.
 *
 * <p>⚠️ So the assertions here are deliberately about the <b>author surface</b> — that the kind can
 * be picked, that picking it grows the pins the kind declares, that the pins carry the kind's own
 * defaults rather than zero, and that a graph an author could draw actually reaches the mover.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementModifierNodesGameTest {

    private MovementModifierNodesGameTest() {}

    private static final float EPS = 1e-4f;

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    /** A run of the script on the body's own tree, the way a Begin Play would arrive. */
    private static void run(StudioEntity entity, CompoundTag script) {
        MovementComponent mover = entity.movement();
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
    }

    /**
     * {@code Begin Play -> Queue Movement Modifier}, with the kind picked and its own pins filled.
     *
     * <p>⚠️ The pins are set <b>after</b> the kind option, and that ordering is the node's contract
     * rather than this test's convenience: the pins do not exist until a kind says what they are.
     */
    private static CompoundTag queueScript(String kind, float duration, String tags, String param, Object value) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue = queueNode(model, kind, new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(queue, "duration", duration);
        GraphAuthoring.setInputConstant(queue, pin("gameplayTags"), tags);
        if (param != null) {
            GraphAuthoring.setInputConstant(queue, pin(param), value);
        }
        GraphAuthoring.wire(model, begin, "next", queue, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Queue Movement Modifier's modifier — the parameter, the kind's option, and what its pins' ids begin with. */
    private static final String MODIFIER = "movementModifier";

    /** {@code Queue Movement Modifier}, of {@code kind}. */
    private static NodeModel queueNode(CustomGraphModelImpl model, String kind, Vector2f at) {
        NodeModel queue = GraphAuthoring.addFunction(model, MovementComponent.class, "queueMovementModifier", at);
        GraphAuthoring.setOption(queue, MODIFIER, kind);
        return queue;
    }

    /** The pin of one of the kind's settings. */
    private static String pin(String setting) {
        return PinExpansions.pinId(MODIFIER, setting);
    }

    /**
     * ⭐⭐⭐ <b>Queue Movement Modifier and the three functions are in the menu a script graph offers.</b>
     *
     * <p>The assertion this project learned to write the expensive way: {@code Is Finished} compiled,
     * was documented, had a passing test — and no author could place it, because its
     * {@code graphTypes} named a graph the editor does not use. Behaviour and reachability are two
     * different properties and only the menu's list answers the second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theModifierFunctionsCanActuallyBePlaced(GameTestHelper helper) {
        java.util.List<Member> offered = new java.util.ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        for (String name : java.util.List.of(
                "queueMovementModifier",
                "cancelModifierFromHandle",
                "isModifierActiveOrQueued",
                "cancelFeaturesWithTag")) {
            MemberFunction function = ScriptMembers.of(MovementComponent.class).function(name);
            assertTrue(helper, "and " + name, function != null && offered.contains(function));
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>What Queue Movement Modifier hands back ends it</b>: its handle wired into Cancel Modifier From Handle, and
     * Is Modifier Active Or Queued asked before and after — the route a buff with an early end takes.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theHandleAQueueHandsBackEndsIt(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue = queueNode(model, ScaledSpeedModifier.TYPE.id(), new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(queue, "duration", -1f);
        GraphAuthoring.wire(model, begin, "next", queue, "trigger");
        NodeModel activeBefore = GraphAuthoring.addFunction(
                model, MovementComponent.class, "isModifierActiveOrQueued", new Vector2f(500, 200));
        GraphAuthoring.wire(model, queue, MemberNodes.RESULT, activeBefore, "modifierHandle");
        NodeModel keepBefore = ESGameTestHelpers.setFrom(model, "before", activeBefore, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, queue, "next", keepBefore, "trigger");
        NodeModel cancel = GraphAuthoring.addFunction(
                model, MovementComponent.class, "cancelModifierFromHandle", new Vector2f(800, 0));
        GraphAuthoring.wire(model, queue, MemberNodes.RESULT, cancel, "modifierHandle");
        GraphAuthoring.wire(model, keepBefore, "next", cancel, "trigger");
        NodeModel keepCancelled = ESGameTestHelpers.setFrom(model, "cancelled", cancel, MemberNodes.RESULT, 1000, 0);
        GraphAuthoring.wire(model, cancel, "next", keepCancelled, "trigger");
        NodeModel activeAfter = GraphAuthoring.addFunction(
                model, MovementComponent.class, "isModifierActiveOrQueued", new Vector2f(1100, 200));
        GraphAuthoring.wire(model, queue, MemberNodes.RESULT, activeAfter, "modifierHandle");
        GraphAuthoring.wire(
                model,
                keepCancelled,
                "next",
                ESGameTestHelpers.setFrom(model, "after", activeAfter, MemberNodes.RESULT, 1200, 0),
                "trigger");
        EsScriptRunner runner = EsScriptRunner.of(model.serializeNBT(Platform.getFrozenRegistry()));
        runner.execute(
                ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));

        assertEq(helper, "queued, its handle finds it", true, runner.variable("before"));
        assertEq(helper, "the handle ended it", true, runner.variable("cancelled"));
        assertEq(helper, "and then finds nothing", false, runner.variable("after"));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "it never started", 0, mover.state().modifiers.activeCount());
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Picking a kind grows the pins that kind declares</b>, and every shipped kind offers
     * something to fill in.
     *
     * <p>This is what makes the node one node rather than one per kind. The list is read off the
     * kind's own {@code @ScriptProperty} fields, so the check that matters is that a kind nobody wrote
     * a pin for still has pins.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pickingAKindGrowsItsOwnPins(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel queue = queueNode(model, KindExpansion.NONE, new Vector2f(0, 0));
        assertTrue(
                helper,
                "with no kind picked there is nothing to fill in, got "
                        + queue.getInputsById().keySet(),
                !queue.getInputsById().containsKey(pin("speedScale")));

        GraphAuthoring.setOption(queue, MODIFIER, ScaledSpeedModifier.TYPE.id());
        assertTrue(
                helper,
                "a scaled speed offers its three scales and the base tags, got "
                        + queue.getInputsById().keySet(),
                queue.getInputsById()
                        .keySet()
                        .containsAll(java.util.List.of(
                                pin("speedScale"), pin("accelerationScale"), pin("jumpScale"), pin("gameplayTags"))));

        GraphAuthoring.setOption(queue, MODIFIER, ScaledTurnModifier.TYPE.id());
        assertTrue(
                helper,
                "changing the kind changes the pins with it, got "
                        + queue.getInputsById().keySet(),
                queue.getInputsById().containsKey(pin("turnRateScale"))
                        && !queue.getInputsById().containsKey(pin("speedScale")));

        // and no shipped kind is unreachable: a kind with no pins is a kind nothing can configure
        var expansion = PinExpansions.of(MovementModifier.class);
        for (String kind : MovementModifiers.ids()) {
            var pins = expansion.pins(kind);
            assertTrue(
                    helper,
                    kind + " must declare at least its tags, got " + pins,
                    pins != null && pins.stream().anyMatch(p -> p.name().equals("gameplayTags")));
        }
        assertTrue(
                helper,
                "a kind nothing here registered keeps the pins it was saved with",
                expansion.pins("nosuchmod:whatever") == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>A kind's settings are described, not placed</b>: its properties are the queue node's pins and nothing else —
     * no Get or Set of a speed scale in the menu, since no wire ever carries a modifier to read one off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKindsSettingsAreNotNodesOfTheirOwn(GameTestHelper helper) {
        java.util.List<Member> offered = new java.util.ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        java.util.List<Member> leaked = offered.stream()
                .filter(member -> MovementModifier.class.isAssignableFrom(member.owner()))
                .toList();
        assertTrue(helper, "none of a modifier's own: " + leaked, leaked.isEmpty());
        assertTrue(
                helper,
                "though a modifier's settings are members",
                !ScriptMembers.of(ScaledSpeedModifier.class).properties().isEmpty());
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An untouched pin sends the kind's own default, not zero.</b>
     *
     * <p>An input pin nothing is wired to reads back as its type's zero, never as null, so a default
     * that is not on the pin is a default nothing can reach. That exact mistake cost this repository
     * a knock-up arc that came out half the height it asked for, in silence. Here it would be worse:
     * a speed scale of zero stops the body dead, and the author would be looking at a "slow" they
     * never configured.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUntouchedPinCarriesTheKindsOwnDefault(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        // duration only; every scale left alone
        run(entity, queueScript(ScaledSpeedModifier.TYPE.id(), -1f, "", null, null));

        MovementComponent mover = entity.movement();
        assertEq(helper, "it was queued", 1, mover.state().modifiers.queuedCount());
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "and is running", 1, mover.state().modifiers.activeCount());
        MovementModifier queued = mover.state().modifiers.activeAt(0);
        assertTrue(helper, "of the kind that was picked", queued instanceof ScaledSpeedModifier);
        assertEq(
                helper,
                "with the class default of 1, not the pin's zero",
                1f,
                ((ScaledSpeedModifier) queued).speedScale,
                EPS);
        assertEq(helper, "on every scale", 1f, ((ScaledSpeedModifier) queued).jumpScale, EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A graph an author could draw slows the body</b>, end to end: pins to modifier to derived
     * settings to distance covered.
     *
     * <p>Distance rather than reading the setting back, for {@code MovementModifierGameTest}'s
     * reason — reading it back would re-check arithmetic the unit tests already cover, and what is
     * in question is whether the solver uses it. ⚠️ Two bodies two blocks apart, and only ten ticks:
     * {@code empty} is one block and GameTest sizes its barrier to the structure, so a longer run
     * measures the free body against a wall and inverts the comparison.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aDrawnGraphActuallySlowsTheBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity free = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(free);
        StudioEntity slowed = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 3, 1));
        MoverPrefabs.give(slowed);

        run(slowed, queueScript(ScaledSpeedModifier.TYPE.id(), -1f, "mud", "speedScale", 0.25f));

        for (int i = 0; i < 10; i++) {
            free.movement().addInputVector(0f, 0f, 1f);
            slowed.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(free);
            ESGameTestHelpers.tick(slowed);
        }

        float freeSpeed = free.movement().horizontalSpeed();
        float slowedSpeed = slowed.movement().horizontalSpeed();
        EntityStudio.LOGGER.info("[es] free {} against graph-slowed {}", freeSpeed, slowedSpeed);
        assertTrue(
                helper,
                "the graph's slow is felt: free " + freeSpeed + " against slowed " + slowedSpeed,
                slowedSpeed < freeSpeed * 0.35f && slowedSpeed > 0f);
        helper.succeed();
    }

    /**
     * <b>A cleanse written as a graph clears what it named and leaves the rest.</b>
     *
     * <p>Two tags, one cancelled: the thing that removes a debuff is usually not the thing that
     * applied it, which is the whole reason the tag route exists beside the handle route.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void cancellingByTagClearsOnlyWhatItNamed(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        mover.queueModifier(ScaledTurnModifier.scaled(0f, -1f).tagged(GameplayTag.of("stun")));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "both are running", 2, mover.state().modifiers.activeCount());

        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel cancel = GraphAuthoring.addFunction(
                model, MovementComponent.class, "cancelFeaturesWithTag", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(cancel, "tagToCancel", "mud");
        GraphAuthoring.wire(model, begin, "next", cancel, "trigger");
        run(entity, model.serializeNBT(Platform.getFrozenRegistry()));

        assertEq(
                helper,
                "the mud is gone and the stun is not",
                1,
                mover.state().modifiers.activeCount());
        assertTrue(
                helper,
                "and it is the stun that stayed",
                mover.state().modifiers.activeAt(0) instanceof ScaledTurnModifier);
        helper.succeed();
    }

    /**
     * <b>A turn rate scaled to nothing holds the body pointing where it was</b> while it goes on
     * moving — and while it is being <i>asked</i> to face somewhere else, which is the case that
     * matters: a heavy swing or a stun, with the player still steering.
     *
     * <p>⚠️ Asked, explicitly: nothing turns a body its producer did not ask to turn, so a test that
     * only pushed would pass with or without the modifier.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aTurnRateOfNothingHoldsTheBodyWhileItKeepsMoving(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        for (int i = 0; i < 4; i++) {
            mover.addInputVector(0f, 0f, 1f);
            mover.setOrientationIntent(new Vector3f(0f, 0f, 1f));
            ESGameTestHelpers.tick(entity);
        }
        float facing = mover.state().yaw;

        mover.queueModifier(ScaledTurnModifier.scaled(0f, -1f).tagged(GameplayTag.of("attack")));
        ESGameTestHelpers.tick(entity);
        for (int i = 0; i < 10; i++) {
            mover.addInputVector(1f, 0f, 0f); // hard left, and asked to face it: a free body
            mover.setOrientationIntent(new Vector3f(1f, 0f, 0f)); // would turn 90 degrees
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the body is held where it was", facing, mover.state().yaw, 0.5f);
        assertTrue(
                helper,
                "and is still moving, so this holds the facing and not the body",
                mover.horizontalSpeed() > 0.1f);
        helper.succeed();
    }
}
