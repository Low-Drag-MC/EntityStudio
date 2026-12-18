package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.NearestEntityNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The controller from a graph</b> — {@code ControllerComponent}'s script functions (doc 47), Unreal's
 * {@code AController} ones: the view aimed and read, the locks taken where the input is made, and which body an
 * unwired call means. {@code ControllerGameTest} holds what the controller does; this, that a graph an author draws
 * reaches it — on the body it names.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControllerScriptGameTest {

    private ControllerScriptGameTest() {}

    private static StudioEntity body(GameTestHelper helper, BlockPos at) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /** One of the controller's script functions, placed. */
    private static NodeModel controller(CustomGraphModelImpl model, String function, float x, float y) {
        return GraphAuthoring.addFunction(model, ControllerComponent.class, function, new Vector2f(x, y));
    }

    /** A Begin Play graph; {@code build} chains what it runs after the entry it is handed. */
    private static CompoundTag beginPlay(BiFunction<CustomGraphModelImpl, NodeModel, NodeModel> build) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f());
        build.apply(model, begin);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Runs Begin Play on {@code entity}'s tree, answering {@code hit} when there is one. */
    private static EsScriptRunner run(StudioEntity entity, CompoundTag script, @Nullable Hit hit) {
        return run(entity.movement().owner(), script, hit);
    }

    /** Runs Begin Play on the tree {@code owner} is in. */
    private static EsScriptRunner run(ESObject owner, CompoundTag script, @Nullable Hit hit) {
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(owner, null, 0.05f, hit), runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        return runner;
    }

    private static void then(CustomGraphModelImpl model, NodeModel from, NodeModel to) {
        GraphAuthoring.wire(model, from, "next", to, "trigger");
    }

    /**
     * <b>A graph aims the view and reads it back</b> — Set and Get Control Rotation, the absolute pair a cutscene or
     * a lock-on needs, on the body the script runs on. In an object rotation's degrees (doc 84), pitch first as
     * Unreal's rotator is: yaw 0 north, pitch positive up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphAimsTheViewAndReadsItBack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        CompoundTag script = beginPlay((model, begin) -> {
            NodeModel aim = controller(model, "setControlRotation", 300, 0);
            GraphAuthoring.setInputConstant(aim, "newRotation", new Vector3f(20f, 30f, 0f));
            then(model, begin, aim);
            NodeModel read = controller(model, "getControlRotation", 500, 200);
            NodeModel keep = setFrom(model, "aim", read, MemberNodes.RESULT, 600, 0);
            then(model, aim, keep);
            return keep;
        });
        EsScriptRunner runner = run(entity, script, null);
        assertEq(helper, "yaw 30 is thirty degrees west of north, the entity's 150", 150f, entity.getYRot(), 1e-3f);
        assertEq(helper, "and pitch 20 looks up, the entity's -20", -20f, entity.getXRot(), 1e-3f);
        assertEq(
                helper,
                "and the graph read back what it set, pitch first",
                new Vector3f(20f, 30f, 0f),
                runner.variable("aim"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * <b>Client Ignore Move Input on a body no player owns takes the lock where its input is made — here</b>, and
     * the locks stack: two taken, one given back, still locked; Reset Ignore Input Flags frees it. Nothing is sent
     * down a connection there is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLockOnABodyNoPlayerOwnsIsTakenHere(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        ControllerComponent steering = MoverPrefabs.controller(entity);
        assertTrue(helper, "the body has a controller", steering != null);
        CompoundTag script = beginPlay((model, begin) -> {
            NodeModel first = controller(model, "clientIgnoreMoveInput", 300, 0);
            GraphAuthoring.setInputConstant(first, "ignore", true);
            then(model, begin, first);
            NodeModel keepSent = setFrom(model, "sent", first, MemberNodes.RESULT, 450, 0);
            then(model, first, keepSent);
            NodeModel second = controller(model, "setIgnoreMoveInput", 600, 0);
            GraphAuthoring.setInputConstant(second, "newMoveInput", true);
            then(model, keepSent, second);
            NodeModel release = controller(model, "setIgnoreMoveInput", 800, 0);
            GraphAuthoring.setInputConstant(release, "newMoveInput", false);
            then(model, second, release);
            NodeModel asked = controller(model, "isMoveInputIgnored", 900, 200);
            NodeModel keepLocked = setFrom(model, "stillLocked", asked, MemberNodes.RESULT, 1000, 0);
            then(model, release, keepLocked);
            return keepLocked;
        });
        EsScriptRunner runner = run(entity, script, null);
        assertEq(helper, "taken, not dropped for want of a connection", true, runner.variable("sent"));
        assertEq(helper, "two taken and one given back is still locked", true, runner.variable("stillLocked"));
        assertTrue(helper, "on the body's own controller", steering.isMoveInputIgnored());

        run(
                entity,
                beginPlay((model, begin) -> {
                    NodeModel reset = controller(model, "resetIgnoreInputFlags", 300, 0);
                    then(model, begin, reset);
                    return reset;
                }),
                null);
        assertTrue(helper, "Reset Ignore Input Flags frees it however many were taken", !steering.isMoveInputIgnored());
        helper.succeed();
    }

    /**
     * <b>A body a player owns or drives, but is not, is locked here</b> — where its input is made, the server: a
     * tamed wolf's walk is its AI's, whatever its owner may call; a boat's controller is read here, its driver steering
     * through their own. A lock sent to the player's machine would stop nothing on either. Only a player's own body is
     * locked on theirs ({@code es_mp_input_lock}).
     *
     * <p>In the mock-player batch, with the player taken away after: a mock player is a broadcast target that can
     * receive nothing ({@link VanillaMovementGameTest#MOCK_PLAYER_BATCH}).
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLockOnABodyAPlayerOwnsOrDrivesIsTakenHere(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawn(EntityType.WOLF, new BlockPos(1, 2, 1));
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        try {
            wolf.tame(player);
            var wolfMover = MoverPrefabs.give(wolf);
            var boatMover = MoverPrefabs.give(boat);
            assertTrue(helper, "both carry the tree", wolfMover != null && boatMover != null);
            assertTrue(helper, "the player got aboard", player.startRiding(boat, true));
            assertEq(helper, "the wolf is the player's", player, ESEntityRuntime.owningPlayer(wolf));
            assertEq(helper, "and the boat is driven by them", player, ESEntityRuntime.controllingPlayer(boat));
            CompoundTag lock = beginPlay((model, begin) -> {
                NodeModel walk = controller(model, "clientIgnoreMoveInput", 300, 0);
                GraphAuthoring.setInputConstant(walk, "ignore", true);
                then(model, begin, walk);
                NodeModel look = controller(model, "clientIgnoreLookInput", 500, 0);
                GraphAuthoring.setInputConstant(look, "ignore", true);
                then(model, walk, look);
                return look;
            });
            for (var body : List.of(wolf, boat)) {
                ControllerComponent steering = MoverPrefabs.controller(body);
                assertTrue(helper, "the " + body.getType().getDescriptionId() + " has a controller", steering != null);
                EsScriptRunner runner = run(body == wolf ? wolfMover.owner() : boatMover.owner(), lock, null);
                assertTrue(
                        helper,
                        "the " + body.getType().getDescriptionId() + "'s walk is locked here",
                        steering.isMoveInputIgnored());
                assertTrue(helper, "and its view", steering.isLookInputIgnored());
                assertTrue(helper, "the script never gave up", !runner.hasFailed());
            }
        } finally {
            wolf.discard();
            boat.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * <b>A rider keeps their controller</b> — the view is still theirs to aim, read and lock while something else
     * carries them, as the input and {@code /es lock} find it: a graph on a body riding a pig aims its view and locks
     * it, rather than being told it has no controller.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRiderKeepsTheirController(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity rider = body(helper, new BlockPos(1, 2, 1));
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(3, 2, 1));
        assertTrue(helper, "the body rides the pig", rider.startRiding(pig, true) && rider.isPassenger());
        CompoundTag script = beginPlay((model, begin) -> {
            NodeModel aim = controller(model, "setControlRotation", 300, 0);
            GraphAuthoring.setInputConstant(aim, "newRotation", new Vector3f(20f, 30f, 0f));
            then(model, begin, aim);
            NodeModel read = controller(model, "getControlRotation", 500, 200);
            NodeModel keep = setFrom(model, "aim", read, MemberNodes.RESULT, 600, 0);
            then(model, aim, keep);
            NodeModel lock = controller(model, "setIgnoreLookInput", 800, 0);
            GraphAuthoring.setInputConstant(lock, "newLookInput", true);
            then(model, keep, lock);
            return lock;
        });
        EsScriptRunner runner = run(rider, script, null);
        assertEq(helper, "the rider's own yaw was turned", 150f, rider.getYRot(), 1e-3f);
        assertEq(helper, "and pitch", -20f, rider.getXRot(), 1e-3f);
        assertEq(
                helper, "the rider's view was aimed and read back", new Vector3f(20f, 30f, 0f), runner.variable("aim"));
        assertTrue(
                helper,
                "and locked, on the rider's own controller",
                MoverPrefabs.controller(rider).isLookInputIgnored());
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * <b>Unwired, a call answering a hit is aimed at the body the hit struck</b>, not the attacker whose script it
     * is — the movement nodes' rule, kept: "On Hit → lock its walk" stuns what was hit. Without a hit, the script's
     * own body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnwiredCallAnsweringAHitIsAimedAtTheBodyStruck(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity attacker = body(helper, new BlockPos(1, 2, 1));
        StudioEntity struck = body(helper, new BlockPos(3, 2, 1));
        CompoundTag stun = beginPlay((model, begin) -> {
            NodeModel lock = controller(model, "setIgnoreMoveInput", 300, 0);
            GraphAuthoring.setInputConstant(lock, "newMoveInput", true);
            then(model, begin, lock);
            return lock;
        });
        Hit hit = Hit.on(
                struck,
                null,
                struck.position(),
                new Vector3f(0f, 0f, 1f),
                false,
                AttackInfo.vanilla(attacker, attacker));
        run(attacker, stun, hit);
        assertTrue(
                helper,
                "the struck body is locked",
                MoverPrefabs.controller(struck).isMoveInputIgnored());
        assertTrue(
                helper,
                "the attacker is not",
                !MoverPrefabs.controller(attacker).isMoveInputIgnored());
        assertEq(
                helper,
                "which is the one rule, stated once",
                struck,
                ScriptTargets.bodyOf(ScriptContext.of(attacker.movement().owner(), null, 0f, hit)));

        run(attacker, stun, null);
        assertTrue(
                helper,
                "and with no hit to answer, the script's own",
                MoverPrefabs.controller(attacker).isMoveInputIgnored());
        helper.succeed();
    }

    /**
     * <b>Wired, the body that arrives is the one aimed at</b> — an entity found by a graph, here the nearest other
     * one — and a wire that brings nothing is not "me": the call is dropped.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWiredBodyIsTheOneAimedAtAndNothingWiredIsNobody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity self = body(helper, new BlockPos(1, 2, 1));
        StudioEntity other = body(helper, new BlockPos(3, 2, 1));
        Vec3 there = other.position();
        Consumer<Double> lookFor = radius -> run(
                self,
                beginPlay((model, begin) -> {
                    NodeModel level =
                            GraphAuthoring.addFunction(model, ScriptContext.class, "getLevel", new Vector2f(0, 300));
                    NodeModel me = GraphAuthoring.addFunction(
                            model, ScriptContext.class, "getHostEntity", new Vector2f(0, 400));
                    NodeModel near = GraphAuthoring.addNode(model, NearestEntityNode.class, new Vector2f(150, 300));
                    GraphAuthoring.wire(model, level, MemberNodes.RESULT, near, "level");
                    GraphAuthoring.wire(model, me, MemberNodes.RESULT, near, "exclude");
                    GraphAuthoring.setInputConstant(
                            near, "center", new Vector3f((float) there.x, (float) there.y, (float) there.z));
                    GraphAuthoring.setInputConstant(near, "radius", radius);
                    GraphAuthoring.setInputConstant(near, "livingOnly", false);
                    NodeModel lock = controller(model, "setIgnoreLookInput", 300, 0);
                    GraphAuthoring.setInputConstant(lock, "newLookInput", true);
                    GraphAuthoring.wire(model, near, "out", lock, ScriptTargets.PORT);
                    then(model, begin, lock);
                    return lock;
                }),
                null);

        // a block and a half: the centre is typed into Nearest Entity, whose pin keeps a typed value as floats (a wire
        // brings doubles), a block apart at a GameTest's far-out coordinates — the script's own, two blocks off, is
        // excluded by name whatever the radius
        lookFor.accept(1.5);
        assertTrue(
                helper,
                "the body the graph found is locked",
                MoverPrefabs.controller(other).isLookInputIgnored());
        assertTrue(
                helper, "not the script's own", !MoverPrefabs.controller(self).isLookInputIgnored());

        MoverPrefabs.controller(other).resetIgnoreInputFlags();
        // a radius nothing is inside: the wire brings no entity
        lookFor.accept(0.0);
        assertTrue(
                helper,
                "wired to nothing, nobody is locked — least of all the script's own",
                !MoverPrefabs.controller(other).isLookInputIgnored()
                        && !MoverPrefabs.controller(self).isLookInputIgnored());
        helper.succeed();
    }
}
