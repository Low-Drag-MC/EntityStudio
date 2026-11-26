package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.JumpImpulseMove;
import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.core.movement.layered.LaunchMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToDynamicMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToMove;
import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.core.movement.layered.RadialImpulseMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.LayeredMoveClass;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Unreal's shipped layered moves, queued by name from a script — {@link MoveGraphs}.
 *
 * <p>The author's surface, the way {@code MovementModifierNodesGameTest} holds the modifier node to
 * it: every move Unreal ships is there and is its own Java class, picking one grows its pins, what
 * the pins carry reaches the move — an untouched one sending its declared default rather than its
 * type's zero — and it runs on a body with no library behind it, which is the whole reason it
 * is a built-in and not a graph asset.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoveGraphsGameTest {

    private MoveGraphsGameTest() {}

    private static final float EPS = 1e-4f;

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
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
     * {@code Begin Play -> Queue Layered Move} naming {@code id}, with the pins named filled in and every
     * other one left as the node drew it.
     */
    private static CompoundTag queueScript(ResourceLocation id, Map<String, Object> pins) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue =
                GraphAuthoring.addFunction(model, MovementComponent.class, "queueLayeredMove", new Vector2f(300, 0));
        // the option first: the pins do not exist until something names the move
        GraphAuthoring.setOption(queue, MOVE, id.toString());
        pins.forEach((name, value) -> GraphAuthoring.setInputConstant(queue, PinExpansions.pinId(MOVE, name), value));
        GraphAuthoring.wire(model, begin, "next", queue, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Queue Layered Move's move — the parameter, its option, and what its pins' ids begin with. */
    private static final String MOVE = "move";

    /** The labels of the pins the move drew on a node, in order. */
    private static List<String> parameterPins(NodeModel node) {
        List<String> labels = new ArrayList<>();
        for (var port : node.getInputsByDisplayOrder()) {
            if (port.getPortId().startsWith(MOVE + "/")) {
                labels.add(port.getDisplayName().getString());
            }
        }
        return labels;
    }

    /** What a built-in's pins send when nobody touched them: each one's declared default. */
    private record Untouched(List<EventParams.Param> params) implements MoveGraphs.Arguments {

        @Nullable
        @Override
        public Object value(String name) {
            for (EventParams.Param param : params) {
                if (param.name().equals(name)) {
                    return param.declaredDefault();
                }
            }
            throw new IllegalArgumentException("the entry reads a pin it does not declare: " + name);
        }

        @Nullable
        @Override
        public Entity body() {
            return null;
        }
    }

    /** Pins an author filled in, by name, on a body — and nothing on any other. */
    private record Given(Map<String, Object> values, @Nullable Entity body) implements MoveGraphs.Arguments {

        @Nullable
        @Override
        public Object value(String name) {
            return values.get(name);
        }
    }

    /** A built-in's declared pin by name. */
    private static EventParams.Param pin(ResourceLocation id, String name) {
        for (EventParams.Param param : MoveGraphs.get(id.toString()).parameters()) {
            if (param.name().equals(name)) {
                return param;
            }
        }
        throw new IllegalArgumentException(id + " has no pin named " + name);
    }

    private static LayeredMove create(ResourceLocation id, Map<String, Object> pins, @Nullable Entity body) {
        return MoveGraphs.get(id.toString()).create(new Given(pins, body));
    }

    /**
     * Every move Unreal ships is offered, and each one is the Java class itself — with
     * nothing in the library, which is the difference between a built-in and a graph asset.
     *
     * <p>Read through the reference an author's script stores, so a registry that answered the ids
     * but not the strings would fail here and not on somebody's saved script.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyMoveUnrealShipsIsThereAsItsOwnClass(GameTestHelper helper) {
        Map<ResourceLocation, Class<? extends LayeredMove>> expected = new LinkedHashMap<>();
        expected.put(MoveGraphs.LINEAR_VELOCITY, LinearVelocityMove.class);
        expected.put(MoveGraphs.JUMP_IMPULSE, JumpImpulseMove.class);
        expected.put(MoveGraphs.JUMP_TO, JumpToMove.class);
        expected.put(MoveGraphs.MOVE_TO, MoveToMove.class);
        expected.put(MoveGraphs.MOVE_TO_DYNAMIC, MoveToDynamicMove.class);
        expected.put(MoveGraphs.RADIAL_IMPULSE, RadialImpulseMove.class);
        expected.put(MoveGraphs.LAUNCH, LaunchMove.class);
        expected.put(MoveGraphs.MULTI_JUMP, MultiJumpMove.class);
        assertEq(
                helper,
                "the built-ins are the moves Unreal ships",
                expected.keySet().stream().map(ResourceLocation::toString).toList(),
                MoveGraphs.ids());

        for (var shipped : expected.entrySet()) {
            String ref = shipped.getKey().toString();
            MoveGraphs.Entry entry = MoveGraphs.get(ref);
            assertTrue(helper, ref + " answers by the string a script stores", entry != null);
            assertTrue(helper, ref + " resolves with no library behind it", MoveGraphAssets.resolves(ref));
            assertEq(
                    helper,
                    ref + " offers its own pins to the node",
                    entry.parameters(),
                    MoveGraphAssets.parameters(ref, ""));
            LayeredMove move = entry.create(new Untouched(entry.parameters()));
            assertTrue(
                    helper,
                    ref + " builds a " + shipped.getValue().getSimpleName() + ", got "
                            + move.getClass().getSimpleName(),
                    shipped.getValue().isInstance(move));
            for (String base : List.of(
                    MoveGraphs.MIX_MODE,
                    MoveGraphs.PRIORITY,
                    MoveGraphs.DURATION,
                    MoveGraphs.FINISH_VELOCITY_MODE,
                    MoveGraphs.FINISH_SET_VELOCITY,
                    MoveGraphs.FINISH_CLAMP_VELOCITY)) {
                long count = entry.parameters().stream()
                        .filter(p -> p.name().equals(base))
                        .count();
                assertEq(helper, ref + " has exactly one " + base + " pin, as every layered move does", 1L, count);
            }
        }
        // and each starts where a fresh move of its kind is, as Unreal's Make node starts at the
        // struct's constructor — not at the first constant of the enum
        assertEq(
                helper,
                "Jump To overrides",
                MoveMixMode.OVERRIDE_VELOCITY,
                pin(MoveGraphs.JUMP_TO, MoveGraphs.MIX_MODE).declaredDefault());
        assertEq(
                helper,
                "Radial Impulse adds",
                MoveMixMode.ADDITIVE_VELOCITY,
                pin(MoveGraphs.RADIAL_IMPULSE, MoveGraphs.MIX_MODE).declaredDefault());
        assertEq(
                helper,
                "Multi Jump runs until it ends itself",
                -1f,
                pin(MoveGraphs.MULTI_JUMP, MoveGraphs.DURATION).declaredDefault());
        assertEq(
                helper,
                "a finish keeps the last velocity",
                FinishVelocity.Mode.MAINTAIN,
                pin(MoveGraphs.LAUNCH, MoveGraphs.FINISH_VELOCITY_MODE).declaredDefault());
        // left alone, a pin must queue something that shows: a velocity held for one tick, or a push of nothing, did
        // not
        assertEq(
                helper,
                "Linear Velocity lasts a second, as Jump To does",
                1f,
                pin(MoveGraphs.LINEAR_VELOCITY, MoveGraphs.DURATION).declaredDefault());
        assertEq(
                helper,
                "Radial Impulse pushes at a jump's speed",
                8.4f,
                pin(MoveGraphs.RADIAL_IMPULSE, "Magnitude").declaredDefault());
        assertTrue(
                helper,
                "an asset reference is not taken for one",
                MoveGraphs.get("move_graph(knock_up.es_movegraph)") == null);
        assertTrue(
                helper, "nor is an id nobody registered", MoveGraphs.get(EntityStudio.MODID + ":no_such_move") == null);
        helper.succeed();
    }

    /**
     * Every pin lands on the field Unreal's property of that name is, each set to something
     * that is not its default — so a pin wired to the wrong field, or to none, cannot pass by
     * coincidence.
     *
     * <p>The two moves that start where the body stands are given a real one: Unreal's Blueprint
     * wires {@code StartLocation} from the actor, and a move that started at the origin would cross
     * the world to get anywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyPinLandsOnItsOwnField(GameTestHelper helper) {
        StudioEntity body = body(helper);
        StudioEntity actor = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));

        LinearVelocityMove linear = (LinearVelocityMove) create(
                MoveGraphs.LINEAR_VELOCITY,
                Map.of("Velocity", new Vector3f(1f, 2f, 3f), "Duration", 0.7f, "Velocity Start Relative", true),
                null);
        assertEq(helper, "Linear Velocity's velocity", new Vector3f(1f, 2f, 3f), linear.velocity);
        assertEq(helper, "its duration", 0.7f, linear.duration, EPS);
        assertEq(helper, "Start Relative", LinearVelocityMove.Space.START_RELATIVE, linear.space);
        assertEq(
                helper,
                "and Always Relative over it, as Unreal's flags read",
                LinearVelocityMove.Space.ALWAYS_RELATIVE,
                ((LinearVelocityMove) create(
                                MoveGraphs.LINEAR_VELOCITY,
                                Map.of("Velocity Start Relative", true, "Velocity Always Relative", true),
                                null))
                        .space);

        JumpImpulseMove impulse = (JumpImpulseMove)
                create(MoveGraphs.JUMP_IMPULSE, Map.of("Upwards Speed", 5.5f, "Duration", 0.3f), null);
        assertEq(helper, "Jump Impulse's speed", 5.5f, impulse.upwardsSpeed, EPS);
        assertEq(helper, "and duration", 0.3f, impulse.duration, EPS);

        JumpToMove jumpTo = (JumpToMove) create(
                MoveGraphs.JUMP_TO,
                Map.of(
                        "Jump Distance",
                        6f,
                        "Jump Height",
                        2.5f,
                        "Duration",
                        1.2f,
                        "Use Actor Rotation",
                        false,
                        "Jump Rotation",
                        45f),
                null);
        assertEq(helper, "Jump To's distance", 6f, jumpTo.jumpDistance, EPS);
        assertEq(helper, "height", 2.5f, jumpTo.jumpHeight, EPS);
        assertEq(helper, "duration", 1.2f, jumpTo.duration, EPS);
        assertTrue(helper, "the actor's rotation turned off", !jumpTo.useBodyYaw);
        assertEq(helper, "and the rotation used instead", 45f, jumpTo.jumpYaw, EPS);

        MoveToMove moveTo = (MoveToMove) create(
                MoveGraphs.MOVE_TO,
                Map.of(
                        "Target Location",
                        new Vector3f(10f, 3f, -4f),
                        "Duration",
                        2f,
                        "Restrict Speed To Expected",
                        true),
                body);
        assertEq(helper, "Move To starts where the body stands", body.getX(), moveTo.start.x, 1e-6);
        assertEq(helper, "at its height too", body.getY(), moveTo.start.y, 1e-6);
        assertEq(helper, "and goes to the target", 10.0, moveTo.target.x, 1e-6);
        assertEq(helper, "every axis of it", -4.0, moveTo.target.z, 1e-6);
        assertEq(helper, "over its duration", 2f, moveTo.duration, EPS);
        assertTrue(helper, "restricted to the expected speed", moveTo.restrictSpeedToExpected);

        MoveToDynamicMove dynamic = (MoveToDynamicMove) create(
                MoveGraphs.MOVE_TO_DYNAMIC,
                Map.of(
                        "Location Actor",
                        actor,
                        "Target Location",
                        new Vector3f(10f, 3f, -4f),
                        "Duration",
                        1.5f,
                        "Restrict Speed To Expected",
                        true),
                body);
        assertEq(helper, "Move To Dynamic follows the actor", actor.getId(), dynamic.locationEntity);
        assertEq(
                helper,
                "and starts off towards it rather than the pin's location",
                actor.getX(),
                dynamic.target.x,
                1e-6);
        assertEq(helper, "from where the body stands", body.getZ(), dynamic.start.z, 1e-6);
        assertEq(helper, "over its duration", 1.5f, dynamic.duration, EPS);
        assertTrue(helper, "restricted to the expected speed", dynamic.restrictSpeedToExpected);

        RadialImpulseMove radial = (RadialImpulseMove) create(
                MoveGraphs.RADIAL_IMPULSE,
                Map.of(
                        "Location",
                        new Vector3f(1f, 2f, 3f),
                        "Radius",
                        4f,
                        "Magnitude",
                        7f,
                        "Is Push",
                        false,
                        "No Vertical Velocity",
                        true,
                        "Use Fixed World Direction",
                        true,
                        "Fixed World Yaw",
                        30f,
                        "Fixed World Pitch",
                        10f,
                        "Duration",
                        0.5f),
                null);
        assertEq(helper, "Radial Impulse's location", 3.0, radial.location.z, 1e-6);
        assertEq(helper, "radius", 4f, radial.radius, EPS);
        assertEq(helper, "magnitude", 7f, radial.magnitude, EPS);
        assertTrue(helper, "a pull, not a push", !radial.push);
        assertTrue(helper, "flattened", radial.noVerticalVelocity);
        assertTrue(helper, "in a fixed direction", radial.useFixedWorldDirection);
        assertEq(helper, "at that yaw", 30f, radial.fixedWorldYaw, EPS);
        assertEq(helper, "and pitch", 10f, radial.fixedWorldPitch, EPS);
        assertEq(helper, "over its duration", 0.5f, radial.duration, EPS);
        RadialImpulseMove fromActor = (RadialImpulseMove) create(
                MoveGraphs.RADIAL_IMPULSE, Map.of("Location", new Vector3f(1f, 2f, 3f), "Location Actor", actor), null);
        assertEq(helper, "and centred on an actor when it names one", actor.getId(), fromActor.locationEntity);
        assertEq(helper, "from where the actor stands", actor.getX(), fromActor.location.x, 1e-6);

        LaunchMove launch = (LaunchMove) create(
                MoveGraphs.LAUNCH,
                Map.of("Launch Velocity", new Vector3f(1f, 9f, -2f), "Force Movement Mode", "flying"),
                null);
        assertEq(helper, "Launch's velocity", new Vector3f(1f, 9f, -2f), launch.launchVelocity);
        assertEq(helper, "and the mode it forces", "flying", launch.forceMovementMode);

        MultiJumpMove multi = (MultiJumpMove)
                create(MoveGraphs.MULTI_JUMP, Map.of("Maximum In Air Jumps", 3, "Upwards Speed", 10f), null);
        assertEq(helper, "Multi Jump's jumps in the air", 3, multi.maximumInAirJumps);
        assertEq(helper, "and their speed", 10f, multi.upwardsSpeed, EPS);

        // and the properties every layered move has, on a move that declares none of them itself
        LaunchMove based = (LaunchMove) create(
                MoveGraphs.LAUNCH,
                Map.of(
                        MoveGraphs.MIX_MODE,
                        MoveMixMode.ADDITIVE_VELOCITY,
                        MoveGraphs.PRIORITY,
                        5,
                        MoveGraphs.DURATION,
                        0.4f,
                        MoveGraphs.FINISH_VELOCITY_MODE,
                        FinishVelocity.Mode.CLAMP,
                        MoveGraphs.FINISH_SET_VELOCITY,
                        new Vector3f(0f, 2f, 0f),
                        MoveGraphs.FINISH_CLAMP_VELOCITY,
                        3.5f),
                null);
        assertEq(helper, "the mix mode", MoveMixMode.ADDITIVE_VELOCITY, based.mixMode);
        assertEq(helper, "the priority", 5, based.priority);
        assertEq(helper, "the duration Launch has no pin of its own for", 0.4f, based.duration, EPS);
        assertEq(helper, "the finish", FinishVelocity.Mode.CLAMP, based.finish.mode);
        assertEq(helper, "the finish's set velocity", new Vector3f(0f, 2f, 0f), based.finish.velocity);
        assertEq(helper, "and its clamp", 3.5f, based.finish.clamp, EPS);
        JumpToMove ownDuration = (JumpToMove) create(MoveGraphs.JUMP_TO, Map.of(MoveGraphs.DURATION, 2.5f), null);
        assertEq(helper, "a move with its own Duration pin reads it once", 2.5f, ownDuration.duration, EPS);
        helper.succeed();
    }

    /**
     * Picking one grows the pins its class declares, named as Unreal's struct names them. That a save keeps
     * them on a machine that cannot resolve the move — an add-on's built-in, without the add-on — is every expanded
     * parameter's, and {@code PinExpansionGameTest} holds it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pickingOneGrowsItsOwnPins(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel queue =
                GraphAuthoring.addFunction(model, MovementComponent.class, "queueLayeredMove", new Vector2f(0, 0));
        assertEq(helper, "naming nothing, there is nothing to fill in", List.of(), parameterPins(queue));

        GraphAuthoring.setOption(queue, MOVE, MoveGraphs.LAUNCH.toString());
        var velocity = queue.getInputsById().get(PinExpansions.pinId(MOVE, "Launch Velocity"));
        assertTrue(
                helper,
                "Launch's velocity is a pin",
                velocity != null
                        && "Launch Velocity".equals(velocity.getDisplayName().getString()));
        assertEq(
                helper,
                "a vector pin, wire-compatible with the graph's vectors",
                KGTypeHandles.VEC3,
                velocity.getDataTypeHandle());
        var mode = queue.getInputsById().get(PinExpansions.pinId(MOVE, "Force Movement Mode"));
        assertTrue(
                helper,
                "and the mode it forces",
                mode != null
                        && "Force Movement Mode".equals(mode.getDisplayName().getString()));
        assertEq(
                helper,
                "picked from the movers' modes, as every other mode pin is, not typed in",
                EsMovementTypeHandles.MOVEMENT_MODE,
                mode.getDataTypeHandle());
        // what every layered move has, under the names a movement graph's Proposed Move gives the same settings: the
        // pins' ids stay Unreal's (FINISH_VELOCITY_MODE…), which saved graphs are wired by
        assertEq(
                helper,
                "and then what every layered move has, Duration included since Launch has none",
                List.of(
                        "Launch Velocity",
                        "Force Movement Mode",
                        "Mix Mode",
                        "Priority",
                        "Duration",
                        "Finish Velocity",
                        "Settle Velocity",
                        "Settle Clamp"),
                parameterPins(queue));
        assertTrue(
                helper,
                "a pin keeps its id",
                queue.getInputsById().get(PinExpansions.pinId(MOVE, MoveGraphs.FINISH_SET_VELOCITY)) != null);
        assertEq(
                helper,
                "the mix mode a dropdown of Unreal's four",
                MoveMixMode.class,
                queue.getInputsById()
                        .get(PinExpansions.pinId(MOVE, MoveGraphs.MIX_MODE))
                        .getDataTypeHandle()
                        .resolve());

        GraphAuthoring.setOption(queue, MOVE, MoveGraphs.JUMP_TO.toString());
        assertEq(
                helper,
                "picking another changes the pins with it, and a Duration of its own is not repeated",
                List.of(
                        "Jump Distance",
                        "Jump Height",
                        "Duration",
                        "Use Actor Rotation",
                        "Jump Rotation",
                        "Mix Mode",
                        "Priority",
                        "Finish Velocity",
                        "Settle Velocity",
                        "Settle Clamp"),
                parameterPins(queue));
        helper.succeed();
    }

    /**
     * A move another mod registers, whose lang file names none of its pins: its own read as their names in words, not
     * as the keys they would be looked up under, and carry no tip; the settings every layered move has keep theirs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherModsPinsReadAsTheirNames(GameTestHelper helper) {
        String id = "gametest_addon:spin";
        MoveGraphs.register(id, new MoveGraphs.Entry() {
            @Override
            public List<EventParams.Param> parameters() {
                return List.of(new EventParams.Param("spin_rate", TypeHandles.FLOAT, 1f));
            }

            @Override
            public LayeredMove create(MoveGraphs.Arguments arguments) {
                return new LinearVelocityMove();
            }
        });
        try {
            EsScriptGraph graph = new EsScriptGraph();
            NodeModel queue = GraphAuthoring.addFunction(
                    graph.graphModel, MovementComponent.class, "queueLayeredMove", new Vector2f(0, 0));
            GraphAuthoring.setOption(queue, MOVE, id);
            assertEq(
                    helper,
                    "its own pin in words, then what every layered move has",
                    List.of(
                            "Spin Rate",
                            "Mix Mode",
                            "Priority",
                            "Duration",
                            "Finish Velocity",
                            "Settle Velocity",
                            "Settle Clamp"),
                    parameterPins(queue));
            assertTrue(helper, "no tip that is only a key", MoveGraphs.pinTips(id, "spin_rate") == null);
            assertTrue(helper, "the shared settings keep theirs", MoveGraphs.pinTips(id, MoveGraphs.MIX_MODE) != null);
        } finally {
            MoveGraphs.unregister(id);
        }
        helper.succeed();
    }

    /**
     * A script launches a body with no library behind it, at the speed on the pin.
     *
     * <p>The move is read back before any tick, so a pin that never reached it fails on the value
     * and not on a physics outcome something else could have produced.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptLaunchesABodyAtThePinsSpeed(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        for (int tick = 0; tick < 4; tick++) {
            ESGameTestHelpers.tick(entity);
        }
        double y = entity.getY();

        run(entity, queueScript(MoveGraphs.LAUNCH, Map.of("Launch Velocity", new Vector3f(0f, 9f, 0f))));
        List<LayeredMove> moves = mover.state().layered.moves();
        assertEq(helper, "one move was queued", 1, moves.size());
        assertTrue(
                helper,
                "a launch, got " + moves.getFirst().getClass().getSimpleName(),
                moves.getFirst() instanceof LaunchMove);
        LaunchMove launch = (LaunchMove) moves.getFirst();
        assertEq(helper, "at the pin's velocity", 9f, launch.launchVelocity.y, EPS);
        assertEq(helper, "forcing no mode, as the untouched pin says", "", launch.forceMovementMode);

        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the body leaves at the launch speed", 9f, mover.state().velocity.y, 1e-3f);
        assertTrue(helper, "and off the ground: " + (entity.getY() - y), entity.getY() - y > 0.4);
        helper.succeed();
    }

    /**
     * An untouched pin sends the declared default, not its type's zero.
     *
     * <p>An input pin nothing is wired to reads back as its type's zero, so a default that is not on
     * the pin never arrives — the mistake that once flew a knock-up at half the height it asked for.
     * Jump To is the one to hold it to: a jump of zero distance, zero height and zero duration is a
     * move that silently does nothing, and {@code Use Actor Rotation} is declared true, which
     * a missing default would turn into false.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUntouchedPinSendsTheDeclaredDefault(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        run(entity, queueScript(MoveGraphs.JUMP_TO, Map.of()));
        List<LayeredMove> moves = entity.movement().state().layered.moves();
        assertEq(helper, "one move was queued", 1, moves.size());
        assertTrue(
                helper,
                "a Jump To, got " + moves.getFirst().getClass().getSimpleName(),
                moves.getFirst() instanceof JumpToMove);
        JumpToMove jump = (JumpToMove) moves.getFirst();
        assertEq(helper, "the declared distance", 4f, jump.jumpDistance, EPS);
        assertEq(helper, "the declared height", 1.5f, jump.jumpHeight, EPS);
        assertEq(helper, "the declared duration", 1f, jump.duration, EPS);
        assertTrue(helper, "and a flag declared true arrives true", jump.useBodyYaw);
        // an enum pin with no default on it would arrive as the enum's first constant, which for the
        // mix mode is ADDITIVE_VELOCITY — a Jump To that stops overriding and falls under gravity
        assertEq(helper, "the mix mode Jump To has of its own", MoveMixMode.OVERRIDE_VELOCITY, jump.mixMode);
        assertEq(helper, "and the finish", FinishVelocity.Mode.MAINTAIN, jump.finish.mode);
        helper.succeed();
    }

    /**
     * From Java too, a parameter left out is what the move declares — {@code LayeredMoveClass.of}, the value
     * Queue Layered Move takes, with nothing set: Jump To's own distance, height and duration, not zeros.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveMadeInJavaWithNothingSetIsTheDeclaredOne(GameTestHelper helper) {
        LayeredMove made = LayeredMoveClass.of(MoveGraphs.JUMP_TO.toString())
                .with("Jump Height", 3f)
                .create(null);
        if (!(made instanceof JumpToMove jump)) {
            helper.fail("a Jump To, got " + made);
            return;
        }
        assertEq(helper, "the declared distance", 4f, jump.jumpDistance, EPS);
        assertEq(helper, "the height it was given", 3f, jump.jumpHeight, EPS);
        assertEq(helper, "the declared duration", 1f, jump.duration, EPS);
        assertTrue(helper, "and a flag declared true arrives true", jump.useBodyYaw);
        helper.succeed();
    }

    /**
     * The properties every layered move has go through the node, through a save and a load:
     * the dropdowns as the enum they show, the numbers as numbers, and Launch's mode as the id it picks.
     *
     * <p>Through {@code queueScript}, which serialises the graph and hands the bytes to the runner —
     * an enum a pin could hold but not write would load back as nothing and read as the move's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBasePropertiesGoThroughTheNodeAndASave(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        run(
                entity,
                queueScript(
                        MoveGraphs.LAUNCH,
                        Map.of(
                                "Launch Velocity",
                                new Vector3f(3f, 0f, 0f),
                                MoveGraphs.MIX_MODE,
                                MoveMixMode.ADDITIVE_VELOCITY,
                                MoveGraphs.PRIORITY,
                                7,
                                MoveGraphs.DURATION,
                                0.5f,
                                MoveGraphs.FINISH_VELOCITY_MODE,
                                FinishVelocity.Mode.SET,
                                MoveGraphs.FINISH_SET_VELOCITY,
                                new Vector3f(0f, 0f, 1f),
                                "Force Movement Mode",
                                MovementModes.FLYING)));
        List<LayeredMove> moves = entity.movement().state().layered.moves();
        assertEq(helper, "one move was queued", 1, moves.size());
        LayeredMove launch = moves.getFirst();
        assertEq(
                helper,
                "the mode picked on its pin, through the save",
                MovementModes.FLYING,
                ((LaunchMove) launch).forceMovementMode);
        assertEq(
                helper,
                "the mix mode picked, not Launch's own override",
                MoveMixMode.ADDITIVE_VELOCITY,
                launch.mixMode);
        assertEq(helper, "the priority", 7, launch.priority);
        assertEq(helper, "the duration", 0.5f, launch.duration, EPS);
        assertEq(helper, "the finish", FinishVelocity.Mode.SET, launch.finish.mode);
        assertEq(helper, "and the velocity it finishes at", new Vector3f(0f, 0f, 1f), launch.finish.velocity);
        helper.succeed();
    }
}
