package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The mover from a graph</b> — {@code MovementComponent}'s script functions (doc 47), {@code UMoverComponent}'s
 * Blueprint ones, and its settings bundles' fields, Unreal's {@code FindSharedSettings_Mutable} then Set: what the
 * body is doing read, gravity and up changed, a push ended, the numbers it moves by changed — each through a graph
 * an author could draw, on the body the rule aims at.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverScriptGameTest {

    private MoverScriptGameTest() {}

    private static final float EPS = 1e-4f;

    private static StudioEntity body(GameTestHelper helper, BlockPos at) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    private static NodeModel mover(CustomGraphModelImpl model, String function, float x, float y) {
        return GraphAuthoring.addFunction(model, MovementComponent.class, function, new Vector2f(x, y));
    }

    /** A Begin Play graph: {@code build} is handed the model and the entry, and chains after it. */
    private static CompoundTag beginPlay(BiConsumer<CustomGraphModelImpl, NodeModel> build) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        build.accept(model, GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f()));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static EsScriptRunner run(
            GameTestHelper helper, StudioEntity entity, CompoundTag script, @Nullable Hit hit) {
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(entity.movement().owner(), null, 0.05f, hit),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        return runner;
    }

    private static void then(CustomGraphModelImpl model, NodeModel from, NodeModel to) {
        GraphAuthoring.wire(model, from, "next", to, "trigger");
    }

    /**
     * ⭐ <b>A graph reads what the body is doing</b> — Get Velocity, Get Movement Mode Name and Get Last Input Vector:
     * the simulation's own numbers, the ones its modes and blueprints go by.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsWhatTheBodyIsDoing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        MovementComponent moving = entity.movement();
        MoverPrefabs.walk(entity, 4f);
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EsScriptRunner runner = run(
                helper,
                entity,
                beginPlay((model, begin) -> {
                    NodeModel velocity = setFrom(
                            model, "velocity", mover(model, "getVelocity", 100, 200), MemberNodes.RESULT, 300, 0);
                    then(model, begin, velocity);
                    NodeModel mode = setFrom(
                            model, "mode", mover(model, "getMovementModeName", 400, 200), MemberNodes.RESULT, 500, 0);
                    then(model, velocity, mode);
                    then(
                            model,
                            mode,
                            setFrom(
                                    model,
                                    "intent",
                                    mover(model, "getLastInputVector", 600, 200),
                                    MemberNodes.RESULT,
                                    700,
                                    0));
                }),
                null);
        assertEq(
                helper,
                "the velocity the simulation has",
                moving.velocity(new Vector3f()),
                runner.variable("velocity"));
        assertTrue(
                helper,
                "and it is walking somewhere: " + runner.variable("velocity"),
                runner.variable("velocity") instanceof Vector3f v && v.length() > 1f);
        assertEq(helper, "in the walking mode", MovementModes.WALKING, runner.variable("mode"));
        assertTrue(
                helper,
                "asked to move, and never more than 1: " + runner.variable("intent"),
                runner.variable("intent") instanceof Vector3f v && v.length() > 0.5f && v.length() <= 1f + EPS);
        entity.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Get Movement Intent is what the body is trying to do, not what it is doing</b> — Unreal Mover's
     * {@code GetMovementIntent}, the sync state's {@code MoveDirectionIntent}. Walled in on every side and still
     * walking, the body has no speed and full intent; let go and pushed by a layered move, it has speed and none.
     *
     * <p>⚠️ Both halves, because either one alone passes for a getter that reads the velocity's direction (the first
     * half fails it) or the input (the second half cannot tell those apart, so the first is the one that matters).
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void movementIntentIsTheTryingNotTheMoving(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        BlockPos at = new BlockPos(3, 2, 3);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    helper.setBlock(at.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE);
                    helper.setBlock(at.offset(dx, 1, dz), net.minecraft.world.level.block.Blocks.STONE);
                }
            }
        }
        StudioEntity entity = body(helper, at);
        MovementComponent moving = entity.movement();
        MoverPrefabs.walk(entity, 4f);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        CompoundTag read = beginPlay((model, begin) -> {
            NodeModel velocity =
                    setFrom(model, "velocity", mover(model, "getVelocity", 100, 200), MemberNodes.RESULT, 300, 0);
            then(model, begin, velocity);
            then(
                    model,
                    velocity,
                    setFrom(model, "intent", mover(model, "getMovementIntent", 400, 200), MemberNodes.RESULT, 500, 0));
        });
        EsScriptRunner walled = run(helper, entity, read, null);
        Vector3f stuck = (Vector3f) walled.variable("velocity");
        Vector3f trying = (Vector3f) walled.variable("intent");
        assertTrue(helper, "walled in, it is not going anywhere: " + stuck, Math.hypot(stuck.x, stuck.z) < 0.05);
        assertTrue(
                helper,
                "and it is still trying to, never more than 1: " + trying,
                trying.length() > 0.5f && trying.length() <= 1f + EPS);
        assertEq(helper, "the node reads the state the mover replicates", moving.state().moveDirectionIntent, trying);

        MoverPrefabs.walk(entity, 0f);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                helper.setBlock(at.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.AIR);
                helper.setBlock(at.offset(dx, 1, dz), net.minecraft.world.level.block.Blocks.AIR);
            }
        }
        moving.queueLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 3f), -1f, MoveMixMode.ADDITIVE_VELOCITY));
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EsScriptRunner pushed = run(helper, entity, read, null);
        Vector3f carried = (Vector3f) pushed.variable("velocity");
        Vector3f idle = (Vector3f) pushed.variable("intent");
        assertTrue(helper, "pushed, it is moving: " + carried, Math.hypot(carried.x, carried.z) > 1f);
        assertTrue(helper, "and trying to do nothing at all: " + idle, idle.length() < EPS);
        entity.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A graph overrides gravity and up, from the next tick, and reads them back</b> — Unreal's
     * {@code SetGravityOverride} and {@code SetUpDirectionOverride} with their getters; an up left unwired on the node
     * is the node's own default, straight up.
     *
     * <p>⚠️ Gravity pulls along -x here, so the up it implies is +x: an up read back as straight up can only be the
     * node's default, and one given on the node, along z, is neither of them.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphOverridesGravityAndUpAndReadsThemBack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        ESGameTestHelpers.tick(entity);
        run(
                helper,
                entity,
                beginPlay((model, begin) -> {
                    NodeModel gravity = mover(model, "setGravityOverride", 300, 0);
                    GraphAuthoring.setInputConstant(gravity, "overrideGravity", true);
                    GraphAuthoring.setInputConstant(gravity, "gravityAcceleration", new Vector3f(-2f, 0f, 0f));
                    then(model, begin, gravity);
                    NodeModel up = mover(model, "setUpDirectionOverride", 500, 0);
                    GraphAuthoring.setInputConstant(up, "overrideUpDirection", true);
                    then(model, gravity, up);
                }),
                null);
        ESGameTestHelpers.tick(entity);
        CompoundTag read = beginPlay((model, begin) -> {
            NodeModel gravity = mover(model, "getGravityAcceleration", 300, 0);
            then(model, begin, gravity);
            NodeModel keepGravity = setFrom(model, "gravity", gravity, MemberNodes.RESULT, 400, 0);
            then(model, gravity, keepGravity);
            NodeModel up = mover(model, "getUpDirection", 500, 0);
            then(model, keepGravity, up);
            then(model, up, setFrom(model, "up", up, MemberNodes.RESULT, 600, 0));
        });
        EsScriptRunner runner = run(helper, entity, read, null);
        assertEq(helper, "the gravity the graph gave it", new Vector3f(-2f, 0f, 0f), runner.variable("gravity"));
        assertEq(
                helper,
                "and the up it left to the node's default — not the +x its gravity implies",
                new Vector3f(0f, 1f, 0f),
                runner.variable("up"));
        assertEq(helper, "which the mover holds", -2f, entity.movement().gravityAcceleration(new Vector3f()).x, EPS);

        run(
                helper,
                entity,
                beginPlay((model, begin) -> {
                    NodeModel up = mover(model, "setUpDirectionOverride", 300, 0);
                    GraphAuthoring.setInputConstant(up, "overrideUpDirection", true);
                    GraphAuthoring.setInputConstant(up, "upDirection", new Vector3f(0f, 0f, 3f));
                    then(model, begin, up);
                }),
                null);
        ESGameTestHelpers.tick(entity);
        runner = run(helper, entity, read, null);
        assertEq(
                helper,
                "an up given on the node is taken, one block long",
                new Vector3f(0f, 0f, 1f),
                runner.variable("up"));
        entity.discard();
        helper.succeed();
    }

    /**
     * ⭐ <b>Cancel Movement Effects ends every push, answering a hit on the body it struck</b> — the movement nodes'
     * rule — and says how many.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void cancelMovementEffectsEndsEveryPushOnTheBodyStruck(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity attacker = body(helper, new BlockPos(1, 2, 1));
        StudioEntity struck = body(helper, new BlockPos(3, 2, 1));
        ESGameTestHelpers.tick(struck);
        for (MovementComponent each : new MovementComponent[] {attacker.movement(), struck.movement()}) {
            each.queueLayeredMove(
                    LinearVelocityMove.push(new Vector3f(0f, 0f, 0.5f), -1f, MoveMixMode.ADDITIVE_VELOCITY));
            each.queueLayeredMove(
                    LinearVelocityMove.push(new Vector3f(0.5f, 0f, 0f), -1f, MoveMixMode.ADDITIVE_VELOCITY));
        }
        ESGameTestHelpers.tick(attacker);
        ESGameTestHelpers.tick(struck);
        Hit hit = Hit.on(
                struck,
                null,
                struck.position(),
                new Vector3f(0f, 0f, 1f),
                false,
                AttackInfo.vanilla(attacker, attacker));
        EsScriptRunner runner = run(
                helper,
                attacker,
                beginPlay((model, begin) -> {
                    NodeModel cancel = mover(model, "cancelMovementEffects", 300, 0);
                    then(model, begin, cancel);
                    then(model, cancel, setFrom(model, "ended", cancel, MemberNodes.RESULT, 500, 0));
                }),
                hit);
        assertEq(helper, "both of the struck body's pushes ended", 2, runner.variable("ended"));
        assertEq(helper, "none left on it", 0, struck.movement().state().layered.size());
        assertEq(
                helper,
                "and the attacker's own untouched",
                2,
                attacker.movement().state().layered.size());
        attacker.discard();
        struck.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A graph changes the numbers the body moves by</b> — a settings bundle's fields, Get and Set, on the bundle
     * of that class the body's mover holds: the switch that makes one montage steerable and not another, a slowed
     * walk, a flight speed — each read back through the mover it was written to.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphChangesTheNumbersTheBodyMovesBy(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent character = (CharacterMovementComponent) entity.movement();
        CharacterMovementSettings settings = character.settings().characterMovement();
        assertTrue(helper, "starts not steerable during root motion", !settings.allowTurnDuringRootMotion);
        EsScriptRunner runner = run(
                helper,
                entity,
                beginPlay((model, begin) -> {
                    NodeModel turn = GraphAuthoring.addSetter(
                            model, CharacterMovementSettings.class, "allowTurnDuringRootMotion", new Vector2f(300, 0));
                    GraphAuthoring.setInputConstant(turn, MemberNodes.VALUE, true);
                    then(model, begin, turn);
                    NodeModel speed = GraphAuthoring.addSetter(
                            model, CharacterMovementSettings.class, "maxSpeed", new Vector2f(500, 0));
                    GraphAuthoring.setInputConstant(speed, MemberNodes.VALUE, 2f);
                    then(model, turn, speed);
                    NodeModel fly =
                            GraphAuthoring.addSetter(model, FlightSettings.class, "flySpeed", new Vector2f(700, 0));
                    GraphAuthoring.setInputConstant(fly, MemberNodes.VALUE, 3f);
                    then(model, speed, fly);
                    NodeModel read = GraphAuthoring.addGetter(
                            model, CharacterMovementSettings.class, "maxSpeed", new Vector2f(800, 200));
                    then(model, fly, setFrom(model, "maxSpeed", read, MemberNodes.VALUE, 900, 0));
                }),
                null);
        assertTrue(helper, "the mover's bundle took the switch", settings.allowTurnDuringRootMotion);
        assertEq(helper, "and the speed", 2f, settings.maxSpeed, EPS);
        assertEq(helper, "which the graph reads back", 2f, runner.variable("maxSpeed"));
        FlightSettings flight = character.settings().get(FlightSettings.TYPE);
        assertTrue(helper, "a character mover carries flight settings", flight != null);
        assertEq(helper, "and the flight bundle took its own", 3f, flight.flySpeed, EPS);
        entity.discard();
        helper.succeed();
    }
}
