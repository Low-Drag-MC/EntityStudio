package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.JumpImpulseMove;
import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.core.movement.layered.LaunchMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToDynamicMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToMove;
import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.core.movement.layered.RadialImpulseMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.BuiltInMoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Unreal's shipped layered moves, queued by name from a script</b> — {@link BuiltInMoveGraphs}.
 *
 * <p>The author's surface, the way {@code MovementModifierNodesGameTest} holds the modifier node to
 * it: every move Unreal ships is there and is its own Java class, picking one grows its pins, what
 * the pins carry reaches the move — an untouched one sending its declared default rather than its
 * type's zero — and it runs on a body with <b>no library behind it</b>, which is the whole reason it
 * is a built-in and not a graph asset.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BuiltInMoveGraphsGameTest {

    private BuiltInMoveGraphsGameTest() {
    }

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
        runner.execute(ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
    }

    /**
     * {@code Begin Play -> Queue Layered Move} naming {@code id}, with the pins at the given indices
     * filled in and every other one left as the node drew it.
     */
    private static CompoundTag queueScript(ResourceLocation id, Map<Integer, Object> pins) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue = GraphAuthoring.addNode(model, EsMovementNodes.QueueLayeredMove.class,
                new Vector2f(300, 0));
        // the option first: the pins do not exist until something names the move
        GraphAuthoring.setOption(queue, EsMovementNodes.QueueLayeredMove.GRAPH_OPTION, id.toString());
        pins.forEach((index, value) -> GraphAuthoring.setInputConstant(queue, EventParams.portId(index), value));
        GraphAuthoring.wire(model, begin, "next", queue, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** What a built-in's pins send when nobody touched them: each one's declared default. */
    private record Untouched(List<EventParams.Param> params) implements BuiltInMoveGraphs.Arguments {

        @Nullable
        private Object declared(String name) {
            for (EventParams.Param param : params) {
                if (param.name().equals(name)) {
                    return param.declaredDefault();
                }
            }
            throw new IllegalArgumentException("the entry reads a pin it does not declare: " + name);
        }

        @Override
        public float number(String name) {
            return declared(name) instanceof Number number ? number.floatValue() : 0f;
        }

        @Override
        public Vector3f vector(String name) {
            return declared(name) instanceof Vector3f vector ? new Vector3f(vector) : new Vector3f();
        }

        @Override
        public boolean flag(String name) {
            return declared(name) instanceof Boolean flag && flag;
        }

        @Nullable
        @Override
        public Entity entity(String name) {
            declared(name);
            return null;
        }

        @Override
        public String text(String name) {
            return declared(name) instanceof String text ? text : "";
        }

        @Nullable
        @Override
        public Entity body() {
            return null;
        }
    }

    /** Pins an author filled in, by name, on a body — and the zero of its kind for any other. */
    private record Given(Map<String, Object> values, @Nullable Entity body)
            implements BuiltInMoveGraphs.Arguments {

        @Override
        public float number(String name) {
            return values.get(name) instanceof Number number ? number.floatValue() : 0f;
        }

        @Override
        public Vector3f vector(String name) {
            return values.get(name) instanceof Vector3f vector ? new Vector3f(vector) : new Vector3f();
        }

        @Override
        public boolean flag(String name) {
            return values.get(name) instanceof Boolean flag && flag;
        }

        @Nullable
        @Override
        public Entity entity(String name) {
            return values.get(name) instanceof Entity entity ? entity : null;
        }

        @Override
        public String text(String name) {
            return values.get(name) instanceof String text ? text : "";
        }
    }

    private static LayeredMove create(ResourceLocation id, Map<String, Object> pins, @Nullable Entity body) {
        return BuiltInMoveGraphs.get(id.toString()).create(new Given(pins, body));
    }

    /** The value a node option holds, read the way the node reads it. */
    private static String optionOf(NodeModel node, String optionId) {
        for (var option : node.getNodeOptions()) {
            if (option.id.equals(optionId)) {
                var constant = node.getInputConstantsById().get(option.portModel.getUniqueName());
                return constant != null && constant.getValue() instanceof String value ? value : "";
            }
        }
        return "";
    }

    /**
     * ⭐⭐⭐ <b>Every move Unreal ships is offered, and each one is the Java class itself</b> — with
     * nothing in the library, which is the difference between a built-in and a graph asset.
     *
     * <p>⚠️ Read through the reference an author's script stores, so a registry that answered the ids
     * but not the strings would fail here and not on somebody's saved script.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyMoveUnrealShipsIsThereAsItsOwnClass(GameTestHelper helper) {
        Map<ResourceLocation, Class<? extends LayeredMove>> expected = new LinkedHashMap<>();
        expected.put(BuiltInMoveGraphs.LINEAR_VELOCITY, LinearVelocityMove.class);
        expected.put(BuiltInMoveGraphs.JUMP_IMPULSE, JumpImpulseMove.class);
        expected.put(BuiltInMoveGraphs.JUMP_TO, JumpToMove.class);
        expected.put(BuiltInMoveGraphs.MOVE_TO, MoveToMove.class);
        expected.put(BuiltInMoveGraphs.MOVE_TO_DYNAMIC, MoveToDynamicMove.class);
        expected.put(BuiltInMoveGraphs.RADIAL_IMPULSE, RadialImpulseMove.class);
        expected.put(BuiltInMoveGraphs.LAUNCH, LaunchMove.class);
        expected.put(BuiltInMoveGraphs.MULTI_JUMP, MultiJumpMove.class);
        assertEq(helper, "the built-ins are the moves Unreal ships", expected.keySet(),
                new LinkedHashSet<>(BuiltInMoveGraphs.ids()));

        for (var shipped : expected.entrySet()) {
            String ref = shipped.getKey().toString();
            BuiltInMoveGraphs.Entry entry = BuiltInMoveGraphs.get(ref);
            assertTrue(helper, ref + " answers by the string a script stores", entry != null);
            assertTrue(helper, ref + " resolves with no library behind it", MoveGraphAssets.resolves(ref));
            assertEq(helper, ref + " offers its own pins to the node", entry.parameters(),
                    MoveGraphAssets.parameters(ref, ""));
            LayeredMove move = entry.create(new Untouched(entry.parameters()));
            assertTrue(helper, ref + " builds a " + shipped.getValue().getSimpleName() + ", got "
                    + move.getClass().getSimpleName(), shipped.getValue().isInstance(move));
        }
        assertTrue(helper, "an asset reference is not taken for one",
                BuiltInMoveGraphs.get("move_graph(knock_up.es_movegraph)") == null);
        assertTrue(helper, "nor is an id nobody registered",
                BuiltInMoveGraphs.get(EntityStudio.MODID + ":no_such_move") == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Every pin lands on the field Unreal's property of that name is</b>, each set to something
     * that is not its default — so a pin wired to the wrong field, or to none, cannot pass by
     * coincidence.
     *
     * <p>⚠️ The two moves that start where the body stands are given a real one: Unreal's Blueprint
     * wires {@code StartLocation} from the actor, and a move that started at the origin would cross
     * the world to get anywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyPinLandsOnItsOwnField(GameTestHelper helper) {
        StudioEntity body = body(helper);
        StudioEntity actor = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));

        LinearVelocityMove linear = (LinearVelocityMove) create(BuiltInMoveGraphs.LINEAR_VELOCITY, Map.of(
                "Velocity", new Vector3f(1f, 2f, 3f), "Duration", 0.7f,
                "Velocity Start Relative", true), null);
        assertEq(helper, "Linear Velocity's velocity", new Vector3f(1f, 2f, 3f), linear.velocity);
        assertEq(helper, "its duration", 0.7f, linear.duration, EPS);
        assertEq(helper, "Start Relative", LinearVelocityMove.Space.START_RELATIVE, linear.space);
        assertEq(helper, "and Always Relative over it, as Unreal's flags read",
                LinearVelocityMove.Space.ALWAYS_RELATIVE,
                ((LinearVelocityMove) create(BuiltInMoveGraphs.LINEAR_VELOCITY, Map.of(
                        "Velocity Start Relative", true, "Velocity Always Relative", true), null)).space);

        JumpImpulseMove impulse = (JumpImpulseMove) create(BuiltInMoveGraphs.JUMP_IMPULSE, Map.of(
                "Upwards Speed", 5.5f, "Duration", 0.3f), null);
        assertEq(helper, "Jump Impulse's speed", 5.5f, impulse.upwardsSpeed, EPS);
        assertEq(helper, "and duration", 0.3f, impulse.duration, EPS);

        JumpToMove jumpTo = (JumpToMove) create(BuiltInMoveGraphs.JUMP_TO, Map.of(
                "Jump Distance", 6f, "Jump Height", 2.5f, "Duration", 1.2f,
                "Use Actor Rotation", false, "Jump Rotation", 45f), null);
        assertEq(helper, "Jump To's distance", 6f, jumpTo.jumpDistance, EPS);
        assertEq(helper, "height", 2.5f, jumpTo.jumpHeight, EPS);
        assertEq(helper, "duration", 1.2f, jumpTo.duration, EPS);
        assertTrue(helper, "the actor's rotation turned off", !jumpTo.useBodyYaw);
        assertEq(helper, "and the rotation used instead", 45f, jumpTo.jumpYaw, EPS);

        MoveToMove moveTo = (MoveToMove) create(BuiltInMoveGraphs.MOVE_TO, Map.of(
                "Target Location", new Vector3f(10f, 3f, -4f), "Duration", 2f,
                "Restrict Speed To Expected", true), body);
        assertEq(helper, "Move To starts where the body stands", body.getX(), moveTo.start.x, 1e-6);
        assertEq(helper, "at its height too", body.getY(), moveTo.start.y, 1e-6);
        assertEq(helper, "and goes to the target", 10.0, moveTo.target.x, 1e-6);
        assertEq(helper, "every axis of it", -4.0, moveTo.target.z, 1e-6);
        assertEq(helper, "over its duration", 2f, moveTo.duration, EPS);
        assertTrue(helper, "restricted to the expected speed", moveTo.restrictSpeedToExpected);

        MoveToDynamicMove dynamic = (MoveToDynamicMove) create(BuiltInMoveGraphs.MOVE_TO_DYNAMIC, Map.of(
                "Location Actor", actor, "Target Location", new Vector3f(10f, 3f, -4f), "Duration", 1.5f,
                "Restrict Speed To Expected", true), body);
        assertEq(helper, "Move To Dynamic follows the actor", actor.getId(), dynamic.locationEntity);
        assertEq(helper, "and starts off towards it rather than the pin's location", actor.getX(),
                dynamic.target.x, 1e-6);
        assertEq(helper, "from where the body stands", body.getZ(), dynamic.start.z, 1e-6);
        assertEq(helper, "over its duration", 1.5f, dynamic.duration, EPS);
        assertTrue(helper, "restricted to the expected speed", dynamic.restrictSpeedToExpected);

        RadialImpulseMove radial = (RadialImpulseMove) create(BuiltInMoveGraphs.RADIAL_IMPULSE, Map.of(
                "Location", new Vector3f(1f, 2f, 3f), "Radius", 4f, "Magnitude", 7f, "Is Push", false,
                "No Vertical Velocity", true, "Use Fixed World Direction", true,
                "Fixed World Yaw", 30f, "Fixed World Pitch", 10f, "Duration", 0.5f), null);
        assertEq(helper, "Radial Impulse's location", 3.0, radial.location.z, 1e-6);
        assertEq(helper, "radius", 4f, radial.radius, EPS);
        assertEq(helper, "magnitude", 7f, radial.magnitude, EPS);
        assertTrue(helper, "a pull, not a push", !radial.push);
        assertTrue(helper, "flattened", radial.noVerticalVelocity);
        assertTrue(helper, "in a fixed direction", radial.useFixedWorldDirection);
        assertEq(helper, "at that yaw", 30f, radial.fixedWorldYaw, EPS);
        assertEq(helper, "and pitch", 10f, radial.fixedWorldPitch, EPS);
        assertEq(helper, "over its duration", 0.5f, radial.duration, EPS);
        RadialImpulseMove fromActor = (RadialImpulseMove) create(BuiltInMoveGraphs.RADIAL_IMPULSE, Map.of(
                "Location", new Vector3f(1f, 2f, 3f), "Location Actor", actor), null);
        assertEq(helper, "and centred on an actor when it names one", actor.getId(), fromActor.locationEntity);
        assertEq(helper, "from where the actor stands", actor.getX(), fromActor.location.x, 1e-6);

        LaunchMove launch = (LaunchMove) create(BuiltInMoveGraphs.LAUNCH, Map.of(
                "Launch Velocity", new Vector3f(1f, 9f, -2f), "Force Movement Mode", "flying"), null);
        assertEq(helper, "Launch's velocity", new Vector3f(1f, 9f, -2f), launch.launchVelocity);
        assertEq(helper, "and the mode it forces", "flying", launch.forceMovementMode);

        MultiJumpMove multi = (MultiJumpMove) create(BuiltInMoveGraphs.MULTI_JUMP, Map.of(
                "Maximum In Air Jumps", 3, "Upwards Speed", 10f), null);
        assertEq(helper, "Multi Jump's jumps in the air", 3, multi.maximumInAirJumps);
        assertEq(helper, "and their speed", 10f, multi.upwardsSpeed, EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Picking one grows the pins its class declares</b>, named as Unreal's struct names them —
     * and a save writes them down, so a script naming a built-in some add-on registered keeps its
     * pins and their wires on a machine without that add-on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pickingOneGrowsItsOwnPinsAndTheSaveKeepsThem(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel queue = GraphAuthoring.addNode(model, EsMovementNodes.QueueLayeredMove.class,
                new Vector2f(0, 0));
        assertTrue(helper, "naming nothing, there is nothing to fill in",
                !queue.getInputsById().containsKey(EventParams.portId(0)));

        GraphAuthoring.setOption(queue, EsMovementNodes.QueueLayeredMove.GRAPH_OPTION,
                BuiltInMoveGraphs.LAUNCH.toString());
        var velocity = queue.getInputsById().get(EventParams.portId(0));
        assertTrue(helper, "Launch's first pin is its velocity",
                velocity != null && "Launch Velocity".equals(velocity.getDisplayName().getString()));
        assertEq(helper, "a vector pin, wire-compatible with the graph's vectors", KGTypeHandles.VEC3,
                velocity.getDataTypeHandle());
        var mode = queue.getInputsById().get(EventParams.portId(1));
        assertTrue(helper, "then the mode it forces",
                mode != null && "Force Movement Mode".equals(mode.getDisplayName().getString()));
        assertEq(helper, "named by id", TypeHandles.STRING, mode.getDataTypeHandle());
        assertTrue(helper, "and nothing else",
                !queue.getInputsById().containsKey(EventParams.portId(2)));

        GraphAuthoring.setOption(queue, EsMovementNodes.QueueLayeredMove.GRAPH_OPTION,
                BuiltInMoveGraphs.JUMP_TO.toString());
        List<String> labels = new ArrayList<>();
        for (int i = 0; queue.getInputsById().containsKey(EventParams.portId(i)); i++) {
            labels.add(queue.getInputsById().get(EventParams.portId(i)).getDisplayName().getString());
        }
        assertEq(helper, "picking another changes the pins with it",
                List.of("Jump Distance", "Jump Height", "Duration", "Use Actor Rotation", "Jump Rotation"),
                labels);

        EsMovementNodes.mirrorMoveGraphCallers(model);
        List<String> mirrored = new ArrayList<>();
        for (EventParams.Param param : EventParams.parse(
                optionOf(queue, EsMovementNodes.QueueLayeredMove.MIRROR_OPTION))) {
            mirrored.add(param.name());
        }
        assertEq(helper, "and a save writes them down", labels, mirrored);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A script launches a body with no library behind it</b>, at the speed on the pin.
     *
     * <p>⚠️ The move is read back before any tick, so a pin that never reached it fails on the value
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

        run(entity, queueScript(BuiltInMoveGraphs.LAUNCH, Map.of(0, new Vector3f(0f, 9f, 0f))));
        List<LayeredMove> moves = mover.state().layered.moves();
        assertEq(helper, "one move was queued", 1, moves.size());
        assertTrue(helper, "a launch, got " + moves.getFirst().getClass().getSimpleName(),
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
     * ⚠️⚠️⚠️ <b>An untouched pin sends the declared default, not its type's zero.</b>
     *
     * <p>An input pin nothing is wired to reads back as its type's zero, so a default that is not on
     * the pin never arrives — the mistake that once flew a knock-up at half the height it asked for.
     * Jump To is the one to hold it to: a jump of zero distance, zero height and zero duration is a
     * move that silently does nothing, and {@code Use Actor Rotation} is declared <b>true</b>, which
     * a missing default would turn into false.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUntouchedPinSendsTheDeclaredDefault(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        run(entity, queueScript(BuiltInMoveGraphs.JUMP_TO, Map.of()));
        List<LayeredMove> moves = entity.movement().state().layered.moves();
        assertEq(helper, "one move was queued", 1, moves.size());
        assertTrue(helper, "a Jump To, got " + moves.getFirst().getClass().getSimpleName(),
                moves.getFirst() instanceof JumpToMove);
        JumpToMove jump = (JumpToMove) moves.getFirst();
        assertEq(helper, "the declared distance", 4f, jump.jumpDistance, EPS);
        assertEq(helper, "the declared height", 1.5f, jump.jumpHeight, EPS);
        assertEq(helper, "the declared duration", 1f, jump.duration, EPS);
        assertTrue(helper, "and a flag declared true arrives true", jump.useBodyYaw);
        helper.succeed();
    }
}
