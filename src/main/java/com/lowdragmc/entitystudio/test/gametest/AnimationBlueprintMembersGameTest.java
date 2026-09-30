package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>An Animation Blueprint's Event Graph calling script members</b> (doc 47 §12) — what the hand-written movement,
 * curve and trigonometry nodes became: which members its menu offers, which keep it on the game thread, and that a
 * crowd over one shared graph reads each entity's own mover however many threads it runs on.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimationBlueprintMembersGameTest {

    private static final int CROWD = 256;
    private static final int FRAMES = 6;

    private AnimationBlueprintMembersGameTest() {
    }

    /**
     * ⭐ <b>Every member, as Unreal's Event Graph offers every function</b> — reads, and calls that act, whose cost is
     * only that they keep the graph on the game thread — and the blueprint's own ({@code Get Curve Value}, {@code Get
     * Owning Movement}) there alone: a script runs for no blueprint, so a script's menu has nothing to aim them at.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEventGraphOffersEveryMemberAndOnlyItOffersTheBlueprintsOwn(GameTestHelper helper) {
        Set<String> event = offered(EsEventGraph.class);
        Set<String> script = offered(EsScriptGraph.class);
        for (String ref : List.of(ScriptMembers.ref(MovementComponent.class, "getGroundSpeed"),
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
        for (String own : List.of(ScriptMembers.ref(AnimationBlueprintRun.class, "getCurveValue"),
                ScriptMembers.ref(AnimationBlueprintRun.class, "getOwningMovement"))) {
            assertTrue(helper, "a script has no blueprint to call " + own + " on", !script.contains(own));
        }
        assertTrue(helper, "while the rest is a script's too",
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
     * ⭐ <b>Reads leave the game thread; a call that may not keeps the graph on it, and says which</b> — Unreal's
     * {@code BlueprintThreadSafe}. A mover's numbers are thread-safe reads; Add Gameplay Tag writes the mover, so the
     * graph that calls it stays where the world is single-threaded, named by the member rather than by the node
     * class every member shares.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void readsLeaveTheGameThreadAndACallThatActsKeepsTheGraphOnIt(GameTestHelper helper) {
        AnimationBlueprint reads = EventGraphShapes.bareBlueprint();
        wireMoverReads(reads);
        assertEq(helper, "a graph of reads has nothing keeping it on the game thread", null,
                reads.eventGraph().unsafeNodeName());

        AnimationBlueprint acts = EventGraphShapes.bareBlueprint();
        NodeModel last = wireMoverReads(acts);
        var model = acts.eventGraph().graphModel;
        NodeModel tag = GraphAuthoring.addFunction(model, MovementComponent.class, "addGameplayTag",
                new Vector2f(400, 0));
        wire(model, last, "next", tag, "trigger");
        assertEq(helper, "one that acts keeps it there, and is named",
                ScriptMembers.ref(MovementComponent.class, "addGameplayTag"), acts.eventGraph().unsafeNodeName());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A crowd over one graph reads each entity's own mover, on any number of threads</b> — the property the
     * per-entity call state exists for. The graph is the crowd's, and a member node keeps what it resolved (the target,
     * the pins that are wired) per executor ({@code MemberCallScope}); kept on the shared node instead, the first
     * entity's mover would be every entity's, and on workers whichever wrote last. Each mover here moves at its own
     * speed in its own direction, so a borrowed one reads as a wrong number, and the parallel frames must match the
     * serial ones bit for bit.
     */
    @GameTest(template = "empty", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aCrowdOverOneGraphReadsEachEntitysOwnMoverOnAnyThread(GameTestHelper helper) {
        EventGraphExecution.setWorkerExecutionAllowed(true);
        EventGraphShapes.Shape shape = EventGraphShapes.shape("mover reads", 12,
                AnimationBlueprintMembersGameTest::wireMoverReads);
        List<AnimGraphInstance> serial = moved(EventGraphShapes.crowd(shape, CROWD, true));
        List<AnimGraphInstance> parallel = moved(EventGraphShapes.crowd(shape, CROWD, true));

        serial.forEach(instance -> instance.update(1f / 60f));
        parallel.forEach(instance -> instance.update(1f / 60f));
        assertTrue(helper, "the crowd sealed, so it may go to the workers", parallel.get(0).eventGraphsReadyForWorker());

        ForkJoinPool pool = new ForkJoinPool(4);
        try {
            for (int frame = 1; frame <= FRAMES; frame++) {
                serial.forEach(instance -> instance.update(1f / 60f));
                inParallel(pool, parallel);
                for (int i = 0; i < CROWD; i++) {
                    AnimGraphInstance one = parallel.get(i);
                    MovementComponent mover = (MovementComponent) one.movementSource();
                    assertEq(helper, "entity " + i + " reads its own speed on frame " + frame,
                            Float.floatToRawIntBits(mover.getGroundSpeed()), bits(one, "Speed"));
                    assertEq(helper, "and its own direction",
                            Float.floatToRawIntBits(AnimationLibrary.calculateDirection(mover.getVelocity(),
                                    mover.getActorYaw(), 0.01f, null)), bits(one, "Direction"));
                    assertEq(helper, "the same as on one thread", bits(serial.get(i), "Speed"), bits(one, "Speed"));
                    assertEq(helper, "direction the same as on one thread", bits(serial.get(i), "Direction"),
                            bits(one, "Direction"));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(helper, "and nothing unsealed it", parallel.get(0).eventGraphsReadyForWorker());
        helper.succeed();
    }

    /**
     * <b>Calculate Direction's unwired dead zone is the 0.01 it documents</b> — the number the old node's pin lost
     * once, an unwired float arriving as 0 and every shipped graph running with no dead zone at all. Here the body
     * creeps at half the dead zone, which must read as standing still, and then at twice it, which must not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void calculateDirectionsUnwiredDeadZoneIsTheOneItDocuments(GameTestHelper helper) {
        EventGraphShapes.Shape shape = EventGraphShapes.shape("direction", 6,
                AnimationBlueprintMembersGameTest::wireMoverReads);
        List<AnimGraphInstance> two = EventGraphShapes.crowd(shape, 2, true);
        two.get(0).setMovementSource(creeping(0.005f));
        two.get(1).setMovementSource(creeping(0.02f));
        two.forEach(instance -> instance.update(1f / 60f));
        assertEq(helper, "inside the dead zone is standing still", 0f,
                Float.intBitsToFloat(bits(two.get(0), "Direction")), 1e-6f);
        assertEq(helper, "outside it is a strafe", 90f,
                Math.abs(Float.intBitsToFloat(bits(two.get(1), "Direction"))), 1e-3f);
        helper.succeed();
    }

    // ---- fixture ----

    /**
     * Speed, Grounded, Facing and Direction from the mover the blueprint animates, every Target unwired — how an author
     * writes a locomotion update once the reads are members.
     *
     * @return the chain's last node
     */
    static NodeModel wireMoverReads(AnimationBlueprint blueprint) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel speed = GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed",
                new Vector2f(-600, 0));
        NodeModel setSpeed = set(event, "Speed", speed, -200, 0);
        wire(event, entry, "next", setSpeed, "trigger");

        NodeModel grounded = GraphAuthoring.addFunction(event, CharacterMovementComponent.class, "isGrounded",
                new Vector2f(-600, 120));
        NodeModel setGrounded = set(event, "Grounded", grounded, -200, 120);
        wire(event, setSpeed, "next", setGrounded, "trigger");

        NodeModel yaw = GraphAuthoring.addFunction(event, MovementComponent.class, "getActorYaw",
                new Vector2f(-600, 240));
        NodeModel setFacing = set(event, "Facing", yaw, -200, 240);
        wire(event, setGrounded, "next", setFacing, "trigger");

        NodeModel velocity = GraphAuthoring.addFunction(event, MovementComponent.class, "getVelocity",
                new Vector2f(-800, 360));
        NodeModel direction = GraphAuthoring.addFunction(event, AnimationLibrary.class, "calculateDirection",
                new Vector2f(-500, 360));
        wire(event, velocity, MemberNodes.RESULT, direction, "velocity");
        wire(event, yaw, MemberNodes.RESULT, direction, "facing");
        NodeModel setDirection = set(event, "Direction", direction, -200, 360);
        wire(event, setFacing, "next", setDirection, "trigger");
        return setDirection;
    }

    private static NodeModel set(com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl event,
                                 String variable, NodeModel from, float x, float y) {
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(set, "var", variable);
        wire(event, from, MemberNodes.RESULT, set, "value");
        return set;
    }

    /** Gives each entity a mover of its own, each moving at its own speed and in its own direction. */
    private static List<AnimGraphInstance> moved(List<AnimGraphInstance> crowd) {
        for (int i = 0; i < crowd.size(); i++) {
            CharacterMovementComponent mover = MovementNodesGameTest.moverAt(0f);
            double angle = i * 0.37;
            float speed = 0.5f + i * 0.013f;
            mover.state().velocity.set((float) Math.sin(angle) * speed, 0f, (float) Math.cos(angle) * speed);
            crowd.get(i).setMovementSource(mover);
        }
        return crowd;
    }

    /** A mover drifting sideways at {@code speed}. */
    private static CharacterMovementComponent creeping(float speed) {
        CharacterMovementComponent mover = MovementNodesGameTest.moverAt(0f);
        mover.state().velocity.set(speed, 0f, 0f);
        return mover;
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
