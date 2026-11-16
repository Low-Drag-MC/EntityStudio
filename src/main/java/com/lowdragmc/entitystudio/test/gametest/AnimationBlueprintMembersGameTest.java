package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintTargets;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.ComparedType;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.EnumNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.EqualsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * An Animation Blueprint's Event Graph calling script members (doc 47 §12) — what the hand-written movement,
 * curve and trigonometry nodes became: which members its menu offers, what a mover Target reads, which members keep
 * the graph on the game thread and that they run there, and that a crowd over one shared graph reads each entity's
 * own mover however many threads it runs on.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimationBlueprintMembersGameTest {

    private static final int CROWD = 256;
    private static final int FRAMES = 6;

    private AnimationBlueprintMembersGameTest() {}

    /**
     * Every member, as Unreal's Event Graph offers every function — reads, and calls that act, whose cost is
     * only that they keep the graph on the game thread — and the blueprint's own ({@code Get Curve Value}, {@code Get
     * Owning Movement}) there alone: a script runs for no blueprint, so a script's menu has nothing to aim them at.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEventGraphOffersEveryMemberAndOnlyItOffersTheBlueprintsOwn(GameTestHelper helper) {
        Set<String> event = offered(EsEventGraph.class);
        Set<String> script = offered(EsScriptGraph.class);
        for (String ref : List.of(
                ScriptMembers.ref(MovementComponent.class, "getGroundSpeed"),
                ScriptMembers.ref(MovementComponent.class, "getUpDirection"),
                ScriptMembers.ref(MovementComponent.class, "hasGameplayTag"),
                ScriptMembers.ref(CharacterMovementComponent.class, "isGrounded"),
                ScriptMembers.ref(AnimationLibrary.class, "calculateDirection"),
                ScriptMembers.ref(MathLibrary.class, "normalizeAxis"),
                ScriptMembers.ref(AnimationBlueprintRun.class, "getCurveValue"),
                ScriptMembers.ref(AnimationBlueprintRun.class, "getOwningMovement"))) {
            assertTrue(helper, "an Event Graph offers " + ref, event.contains(ref));
        }
        String acts = ScriptMembers.ref(MovementComponent.class, "addGameplayTag");
        assertTrue(helper, "and one that acts, as Unreal's does: " + acts, event.contains(acts));
        for (String own : List.of(
                ScriptMembers.ref(AnimationBlueprintRun.class, "getCurveValue"),
                ScriptMembers.ref(AnimationBlueprintRun.class, "getOwningMovement"))) {
            assertTrue(helper, "a script has no blueprint to call " + own + " on", !script.contains(own));
        }
        assertTrue(
                helper,
                "while the rest is a script's too",
                script.contains(ScriptMembers.ref(MovementComponent.class, "getGroundSpeed")));
        helper.succeed();
    }

    private static Set<String> offered(Class<?> graphType) {
        Set<String> refs = new HashSet<>();
        for (List<Member> members : ScriptMembers.byCategory(graphType).values()) {
            for (Member member : members) {
                refs.add(member.ref());
            }
        }
        return refs;
    }

    /**
     * A mover Target reads what is wired into it, and only a mover moving a body — no default (doc 14 §7.4.3),
     * and a mover with no body is nothing, wired or not: an unticked one reports the airborne numbers it was built
     * with, and builds its mode table on first use — which a graph on a worker must not be the one to do. Asked of the
     * rule an Animation Blueprint aims a mover by, so the wired path is held as the unwired one is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverTargetReadsOnlyAMoverMovingABody(GameTestHelper helper) {
        MemberTargets.Rule rule = MemberTargets.ruleFor(MovementComponent.class, EsEventGraph.class);
        MemberTargets.TargetCache cache = new MemberTargets.TargetCache();
        CharacterMovementComponent moving = MovementNodesGameTest.moverAt(2f);
        CharacterMovementComponent still = new CharacterMovementComponent();
        assertEq(helper, "the rule is the Animation Blueprint's", AnimationBlueprintTargets.mover(), rule);
        assertTrue(
                helper,
                "a wired mover moving a body is read",
                rule.target(moving, null, MovementComponent.class, cache) == moving);
        assertTrue(
                helper,
                "a wired mover moving nothing is not",
                rule.target(still, null, MovementComponent.class, cache) == null);
        assertTrue(
                helper,
                "unwired is nothing — there is no default",
                rule.target(null, null, MovementComponent.class, cache) == null);
        assertTrue(
                helper,
                "and the pin says so rather than claiming a self",
                !rule.ownWhenUnwired(MovementComponent.class));
        helper.succeed();
    }

    /**
     * Nothing is written with no body behind the mover — the guard every example opens with, Unreal's
     * {@code TryGetPawnOwner → IsValid}: Not Null on Get Owning Movement. An editor preview's mover moves no body, and
     * an unguarded graph would write the zeros its reads answer over the variables every frame. Speed is set to 7 by
     * hand first; the guarded graph over a mover with no body must leave it, and over one with a body must replace it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGuardedGraphWritesNothingWithNoBodyBehindTheMover(GameTestHelper helper) {
        EventGraphShapes.Shape shape = EventGraphShapes.shape("guarded", 6, AnimationBlueprintMembersGameTest::guarded);
        List<AnimGraphInstance> two = EventGraphShapes.crowd(shape, 2, true);
        two.get(0).setMovementSource(new CharacterMovementComponent());
        two.get(1).setMovementSource(MovementNodesGameTest.moverAt(2.5f));
        for (AnimGraphInstance instance : two) {
            instance.setFloat(instance.paramIndex("Speed"), 7f);
            instance.update(1f / 60f);
        }
        assertEq(helper, "no body: the author's 7 is left alone", 7f, param(two.get(0), "Speed"), 1e-6f);
        assertEq(helper, "a body: its speed is written", 2.5f, param(two.get(1), "Speed"), 1e-6f);
        helper.succeed();
    }

    /**
     * A member with exec pins runs in the chain, and what it answered is read after it — Get Up Direction,
     * which Unreal declares {@code BlueprintPure = false}. On a body turned onto a wall (an up override, doc 43) its
     * answer is the wall's up, not the world's — the case where a lost wire or a stale answer would read as the
     * world's up and pass everywhere else.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExecMemberRunsInTheChainAndItsAnswerIsReadAfterIt(GameTestHelper helper) {
        EventGraphShapes.Shape shape = EventGraphShapes.shape("up", 4, blueprint -> {
            CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
            NodeModel mover = owningMovement(event);
            NodeModel up = read(event, mover, MovementComponent.class, "getUpDirection", -600, 0);
            wire(event, blueprint.eventGraph().entryNode(), "next", up, MemberNodes.TRIGGER);
            NodeModel setUp = set(event, "Velocity", up, -200, 0);
            wire(event, up, MemberNodes.NEXT, setUp, "trigger");
        });
        AnimGraphInstance instance = EventGraphShapes.crowd(shape, 1, true).getFirst();
        CharacterMovementComponent onAWall = MovementNodesGameTest.moverAt(0f);
        onAWall.state().gravity.setUp(true, new Vector3f(1f, 0f, 0f));
        instance.setMovementSource(onAWall);
        instance.update(1f / 60f);
        int at = instance.paramIndex("Velocity");
        assertEq(
                helper,
                "it ran, and the chain went on to write its answer: the wall's up",
                new Vector3f(1f, 0f, 0f),
                new Vector3f(instance.getParam(at), instance.getParam(at + 1), instance.getParam(at + 2)));
        assertTrue(
                helper,
                "and it may leave the game thread",
                ((EventGraphExecution) instance.eventGraph()).graph().unsafeNodeName() == null);
        helper.succeed();
    }

    /**
     * The enums the item functions give back are offered by the Event Graph and the script graph to KilaGraph's Enum and
     * to a comparison's type ({@code EsScriptGraph#enumTypes}); and no enum's type is given a default, which would change
     * what every unwired port of it hands on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEnumsFunctionsUseAreOfferedToTheEnumPickers(GameTestHelper helper) {
        var use = KGTypeHandles.handleFor(ItemUseAnimation.class);
        var offered =
                List.of(use, KGTypeHandles.handleFor(ItemArmPose.class), KGTypeHandles.handleFor(HumanoidArm.class));
        for (EsScriptGraph graph : List.of(new EsEventGraph(), new EsScriptGraph())) {
            String kind = graph.getClass().getSimpleName() + ": ";
            assertTrue(
                    helper,
                    kind + "the item functions' enums offered",
                    graph.enumTypes().containsAll(offered));
            assertTrue(
                    helper,
                    kind + "KilaGraph's Enum offered",
                    graph.getLibrarySupportNodes().contains(EnumNode.class));
        }
        assertEq(helper, "no default given to the enum's type", null, use.getDefaultValue());
        helper.succeed();
    }

    /**
     * KilaGraph's Enum, its pin the enum's type, into an Equals given the enum's type, whose unwired input starts at the
     * enum's first value — as its dropdown shows — through the Event Graph as it runs, which may still leave the game
     * thread. Equal and unequal both, so neither an Equals that always answers yes nor one that always answers no
     * passes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEnumComparesInTheEventGraph(GameTestHelper helper) {
        for (HumanoidArm wired : HumanoidArm.values()) {
            NodeModel[] enumNode = new NodeModel[1];
            EventGraphShapes.Shape shape = EventGraphShapes.shape("typed_equals", 4, blueprint -> {
                CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
                NodeModel value = addNode(event, EnumNode.class, new Vector2f(-600, 0));
                setOption(value, EnumNode.TYPE, HumanoidArm.class.getName());
                setOption(value, EnumNode.VALUE, wired);
                NodeModel equals = addNode(event, EqualsNode.class, new Vector2f(-400, 60));
                setOption(equals, ComparedType.OPTION, HumanoidArm.class.getName());
                wire(event, value, "out", equals, "in1");
                NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-200, 60));
                setOption(set, "var", "Grounded");
                wire(event, equals, "out", set, "value");
                wire(event, blueprint.eventGraph().entryNode(), "next", set, "trigger");
                enumNode[0] = value;
            });
            assertEq(
                    helper,
                    "the Enum's pin is the enum's type",
                    KGTypeHandles.handleFor(HumanoidArm.class),
                    enumNode[0].getOutputsById().get("out").getDataTypeHandle());
            AnimGraphInstance instance = EventGraphShapes.crowd(shape, 1, true).getFirst();
            instance.update(1f / 60f);
            boolean same = wired == HumanoidArm.values()[0];
            assertEq(
                    helper,
                    wired + (same ? " equals the first value" : " is not the first value"),
                    same ? 1f : 0f,
                    instance.getParam(instance.paramIndex("Grounded")),
                    0f);
            assertTrue(
                    helper,
                    "and the graph may leave the game thread",
                    ((EventGraphExecution) instance.eventGraph()).graph().unsafeNodeName() == null);
        }
        helper.succeed();
    }

    /**
     * Reads leave the game thread; a call that may not keeps the graph on it, says which — and runs. Unreal's
     * {@code BlueprintThreadSafe} decides it: a mover's numbers are thread-safe reads; Add Gameplay Tag writes the
     * mover, so the graph that calls it stays where the world is single-threaded, named by the member rather than by
     * the node class every member shares — and the tag is really added, from the game thread.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallThatActsKeepsTheGraphOnTheGameThreadAndRunsThere(GameTestHelper helper) {
        EventGraphExecution.setWorkerExecutionAllowed(true);
        AnimationBlueprint reads = EventGraphShapes.bareBlueprint();
        wireMoverReads(reads);
        assertEq(
                helper,
                "a graph of reads has nothing keeping it on the game thread",
                null,
                reads.eventGraph().unsafeNodeName());

        GameplayTag acted = GameplayTag.of("test.abp.acted");
        EventGraphShapes.Shape shape = EventGraphShapes.shape("acts", 12, blueprint -> {
            NodeModel last = wireMoverReads(blueprint);
            CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
            NodeModel tag = read(event, moverOf(event), MovementComponent.class, "addGameplayTag", 400, 0);
            GraphAuthoring.setInputConstant(tag, "tagToAdd", acted.name());
            wire(event, last, "next", tag, MemberNodes.TRIGGER);
        });
        AnimGraphInstance instance = EventGraphShapes.crowd(shape, 1, true).getFirst();
        CharacterMovementComponent mover = MovementNodesGameTest.moverAt(1f);
        instance.setMovementSource(mover);
        EventGraphExecution run = (EventGraphExecution) instance.eventGraph();
        assertEq(
                helper,
                "the call that acts is named",
                ScriptMembers.ref(MovementComponent.class, "addGameplayTag"),
                run.graph().unsafeNodeName());
        instance.update(1f / 60f);
        assertTrue(helper, "the graph stays on the game thread", !instance.eventGraphsReadyForWorker());
        assertTrue(helper, "and the call ran there: the mover holds the tag", mover.hasGameplayTag(acted, true));
        helper.succeed();
    }

    /**
     * A crowd over one graph reads each entity's own mover, on any number of threads — the property the
     * per-entity call state exists for. The graph is the crowd's, and a member node keeps what it resolved (the target,
     * the pins that are wired) per executor ({@code MemberCallScope}); kept on the shared node instead, the first
     * entity's mover would be every entity's, and on workers whichever wrote last. Each mover here moves at its own
     * speed in its own direction and faces its own way, all of it changing every frame, so a borrowed mover or a stale
     * answer reads as a wrong number; and the parallel frames must match the serial ones bit for bit.
     */
    @GameTest(template = "empty", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aCrowdOverOneGraphReadsEachEntitysOwnMoverOnAnyThread(GameTestHelper helper) {
        EventGraphExecution.setWorkerExecutionAllowed(true);
        EventGraphShapes.Shape shape =
                EventGraphShapes.shape("mover reads", 12, AnimationBlueprintMembersGameTest::wireMoverReads);
        List<AnimGraphInstance> serial = EventGraphShapes.crowd(shape, CROWD, true);
        List<AnimGraphInstance> parallel = EventGraphShapes.crowd(shape, CROWD, true);
        movers(serial);
        movers(parallel);

        serial.forEach(instance -> instance.update(1f / 60f));
        parallel.forEach(instance -> instance.update(1f / 60f));
        assertTrue(
                helper,
                "the crowd sealed, so it may go to the workers",
                parallel.get(0).eventGraphsReadyForWorker());

        ForkJoinPool pool = new ForkJoinPool(4);
        try {
            for (int frame = 1; frame <= FRAMES; frame++) {
                move(serial, frame);
                move(parallel, frame);
                serial.forEach(instance -> instance.update(1f / 60f));
                inParallel(pool, parallel);
                for (int i = 0; i < CROWD; i++) {
                    AnimGraphInstance one = parallel.get(i);
                    MovementComponent mover = (MovementComponent) one.movementSource();
                    assertEq(
                            helper,
                            "entity " + i + " reads its own speed on frame " + frame,
                            Float.floatToRawIntBits(mover.getGroundSpeed()),
                            bits(one, "Speed"));
                    assertEq(
                            helper,
                            "and its own facing",
                            Float.floatToRawIntBits(mover.getActorYaw()),
                            bits(one, "Facing"));
                    assertEq(
                            helper,
                            "and its own direction",
                            Float.floatToRawIntBits(AnimationLibrary.calculateDirection(
                                    mover.getVelocity(), mover.getActorYaw(), 0.01f, null)),
                            bits(one, "Direction"));
                    for (String variable : List.of("Speed", "Facing", "Direction")) {
                        assertEq(
                                helper,
                                variable + " the same as on one thread",
                                bits(serial.get(i), variable),
                                bits(one, variable));
                    }
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(helper, "and nothing unsealed it", parallel.get(0).eventGraphsReadyForWorker());
        helper.succeed();
    }

    /**
     * Calculate Direction's unwired dead zone is the 0.01 it documents — the number the old node's pin once lost, an
     * unwired float arriving as 0 and every shipped graph running with no dead zone. Here the body creeps at half the
     * dead zone, which must read as standing still, and then at twice it, which must not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void calculateDirectionsUnwiredDeadZoneIsTheOneItDocuments(GameTestHelper helper) {
        EventGraphShapes.Shape shape =
                EventGraphShapes.shape("direction", 6, AnimationBlueprintMembersGameTest::wireMoverReads);
        List<AnimGraphInstance> two = EventGraphShapes.crowd(shape, 2, true);
        two.get(0).setMovementSource(creeping(0.005f));
        two.get(1).setMovementSource(creeping(0.02f));
        two.forEach(instance -> instance.update(1f / 60f));
        assertEq(helper, "inside the dead zone is standing still", 0f, param(two.get(0), "Direction"), 1e-6f);
        assertEq(helper, "outside it is a strafe", 90f, Math.abs(param(two.get(1), "Direction")), 1e-3f);
        helper.succeed();
    }

    // ---- fixture ----

    /**
     * Speed, Grounded, Facing and Direction from the mover the blueprint animates — every Target wired from one
     * {@code Get Owning Movement}, how an author writes a locomotion update.
     *
     * @return the chain's last node
     */
    static NodeModel wireMoverReads(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel mover = owningMovement(event);
        NodeModel speed = read(event, mover, MovementComponent.class, "getGroundSpeed", -600, 0);
        NodeModel setSpeed = set(event, "Speed", speed, -200, 0);
        wire(event, entry, "next", setSpeed, "trigger");

        NodeModel grounded = read(event, mover, CharacterMovementComponent.class, "isGrounded", -600, 120);
        NodeModel setGrounded = set(event, "Grounded", grounded, -200, 120);
        wire(event, setSpeed, "next", setGrounded, "trigger");

        NodeModel yaw = read(event, mover, MovementComponent.class, "getActorYaw", -600, 240);
        NodeModel setFacing = set(event, "Facing", yaw, -200, 240);
        wire(event, setGrounded, "next", setFacing, "trigger");

        NodeModel velocity = read(event, mover, MovementComponent.class, "getVelocity", -800, 360);
        NodeModel direction = GraphAuthoring.addFunction(
                event, AnimationLibrary.class, "calculateDirection", new Vector2f(-500, 360));
        wire(event, velocity, MemberNodes.RESULT, direction, "velocity");
        wire(event, yaw, MemberNodes.RESULT, direction, "facing");
        NodeModel setDirection = set(event, "Direction", direction, -200, 360);
        wire(event, setFacing, "next", setDirection, "trigger");
        return setDirection;
    }

    /** Speed from the mover, behind Not Null on it — the guard the examples open with. */
    private static void guarded(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel mover = owningMovement(event);
        NodeModel found = addNode(event, NotNullNode.class, new Vector2f(-800, -200));
        wire(event, mover, MemberNodes.RESULT, found, "in");
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-600, -200));
        wire(event, found, "out", guard, "cond");
        wire(event, blueprint.eventGraph().entryNode(), "next", guard, "in");
        NodeModel speed = read(event, mover, MovementComponent.class, "getGroundSpeed", -600, 0);
        NodeModel setSpeed = set(event, "Speed", speed, -200, 0);
        wire(event, guard, "trueExec", setSpeed, "trigger");
    }

    private static NodeModel owningMovement(CustomGraphModelImpl event) {
        return GraphAuthoring.addFunction(
                event, AnimationBlueprintRun.class, "getOwningMovement", new Vector2f(-1000, 0));
    }

    /** The graph's one Get Owning Movement. */
    private static NodeModel moverOf(CustomGraphModelImpl event) {
        String ref = ScriptMembers.ref(AnimationBlueprintRun.class, "getOwningMovement");
        for (var node : event.getNodeModels()) {
            if (node instanceof NodeModel model
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNodes.CallFunction call
                    && ref.equals(call.memberRef())) {
                return model;
            }
        }
        throw new IllegalStateException("no Get Owning Movement in the graph");
    }

    /** {@code owner}'s {@code member}, its Target wired from {@code mover}. */
    private static NodeModel read(
            CustomGraphModelImpl event, NodeModel mover, Class<?> owner, String member, float x, float y) {
        NodeModel node = GraphAuthoring.addFunction(event, owner, member, new Vector2f(x, y));
        wire(event, mover, MemberNodes.RESULT, node, ScriptTargets.PORT);
        return node;
    }

    private static NodeModel set(CustomGraphModelImpl event, String variable, NodeModel from, float x, float y) {
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(set, "var", variable);
        wire(event, from, MemberNodes.RESULT, set, "value");
        return set;
    }

    /** Gives each entity a mover of its own. */
    private static void movers(List<AnimGraphInstance> crowd) {
        for (AnimGraphInstance instance : crowd) {
            instance.setMovementSource(MovementNodesGameTest.moverAt(0f));
        }
        move(crowd, 0);
    }

    /** Each entity's mover, on {@code frame}: its own speed, direction and facing, all changing frame to frame. */
    private static void move(List<AnimGraphInstance> crowd, int frame) {
        for (int i = 0; i < crowd.size(); i++) {
            MovementComponent mover = (MovementComponent) crowd.get(i).movementSource();
            double angle = i * 0.37 + frame * 0.11;
            float speed = 0.5f + i * 0.013f + frame * 0.07f;
            mover.state().velocity.set((float) Math.sin(angle) * speed, 0f, (float) Math.cos(angle) * speed);
            mover.state().yaw = (i * 7.3f + frame * 13f) % 360f - 180f;
        }
    }

    /** A mover drifting sideways at {@code speed}. */
    private static CharacterMovementComponent creeping(float speed) {
        CharacterMovementComponent mover = MovementNodesGameTest.moverAt(0f);
        mover.state().velocity.set(speed, 0f, 0f);
        return mover;
    }

    private static float param(AnimGraphInstance instance, String variable) {
        return instance.getParam(instance.paramIndex(variable));
    }

    private static int bits(AnimGraphInstance instance, String variable) {
        int index = instance.paramIndex(variable);
        return index < 0 ? Integer.MIN_VALUE : Float.floatToRawIntBits(instance.getParam(index));
    }

    private static void inParallel(ForkJoinPool pool, List<AnimGraphInstance> crowd) {
        int slices = 4;
        List<ForkJoinTask<?>> tasks = new ArrayList<>(slices);
        for (int slice = 0; slice < slices; slice++) {
            int from = crowd.size() * slice / slices;
            int to = crowd.size() * (slice + 1) / slices;
            tasks.add(pool.submit(() -> {
                for (int i = from; i < to; i++) {
                    crowd.get(i).update(1f / 60f);
                }
            }));
        }
        for (ForkJoinTask<?> task : tasks) {
            task.join();
        }
    }
}
