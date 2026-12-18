package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToMove;
import com.lowdragmc.entitystudio.core.movement.layered.RadialImpulseMove;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTypes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

/**
 * <b>A place twenty million blocks out keeps its fraction</b> on every path a script's position takes: a world position
 * read and written, a layered move's target, a remote call, a saved variable, a state tree's binding. Out there a float
 * is two blocks apart, so each of these, carried as floats, would be off by the 0.37 every place here has.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FarFromOriginGameTest {

    private static final double FAR_X = 20_000_000.37;
    private static final double FAR_Y = 64.25;
    private static final double FAR_Z = -19_999_999.81;

    private FarFromOriginGameTest() {}

    private static Vector3d far(double dx, double dy, double dz) {
        return new Vector3d(FAR_X + dx, FAR_Y + dy, FAR_Z + dz);
    }

    /** What a float would make of {@link #FAR_X}: the premise every test here rests on. */
    private static void floatsLoseIt(GameTestHelper helper) {
        assertTrue(
                helper,
                "a float cannot hold this place, or this tests nothing",
                Math.abs((double) (float) FAR_X - FAR_X) > 0.3);
    }

    /**
     * An object on a tree standing out there says where it is, and is put where it is told, to the millimetre — both
     * from Java and through a script's Get / Set World Position, whose pins are doubles.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectFarOutSaysAndTakesItsPlaceWhole(GameTestHelper helper) {
        floatsLoseIt(helper);
        ESObject root = new ESObject("far");
        ESObject child = new ESObject("child");
        child.transform().localPosition(0.25f, 1.5f, -0.125f);
        root.addChild(child);
        PrefabInstance placed = PrefabInstance.placedIn(
                        helper.getLevel(), new Vec3(FAR_X, FAR_Y, FAR_Z), new Quaternionf())
                .adopt(root);
        try {
            ESObject part = placed.root().childObjects().getFirst();
            assertEq(
                    helper,
                    "the root is where the tree was put",
                    0.0,
                    placed.root().transform().levelPosition().distance(far(0, 0, 0)),
                    1e-6);
            assertEq(
                    helper,
                    "and its part where it hangs off it",
                    0.0,
                    part.transform().levelPosition().distance(far(0.25, 1.5, -0.125)),
                    1e-4);

            assertTrue(helper, "a world write is taken", part.transform().setLevelPosition(far(3.5, 2, -2.25), false));
            assertEq(
                    helper,
                    "and lands where it was aimed",
                    0.0,
                    part.transform().levelPosition().distance(far(3.5, 2, -2.25)),
                    1e-4);

            // the same through a script: read, write, read again
            EsScriptGraph graph = new EsScriptGraph();
            CustomGraphModelImpl model = graph.graphModel;
            NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
            NodeModel read = GraphAuthoring.addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f());
            assertEq(
                    helper,
                    "Get World Position answers on a double pin",
                    KGTypeHandles.VEC3D,
                    GraphAuthoring.port(read, MemberNodes.RESULT, false).getDataTypeHandle());
            NodeModel before = setFrom(model, "before", read, 300);
            GraphAuthoring.wire(model, begin, "next", before, "trigger");
            NodeModel put =
                    GraphAuthoring.addFunction(model, ESTransform.class, "setWorldPosition", new Vector2f(600, 0));
            assertEq(
                    helper,
                    "and Set World Position takes one",
                    KGTypeHandles.VEC3D,
                    GraphAuthoring.port(put, "position", true).getDataTypeHandle());
            GraphAuthoring.setInputConstant(put, "position", far(-1.37, 4.5, 0.81));
            GraphAuthoring.wire(model, before, "next", put, "trigger");
            NodeModel again = GraphAuthoring.addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f());
            NodeModel after = setFrom(model, "after", again, 900);
            GraphAuthoring.wire(model, put, "next", after, "trigger");
            // saved and loaded, as an asset is: the typed-in place goes through the graph's own codec
            CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());
            EsScriptRunner runner = EsScriptRunner.of(saved);
            runner.execute(
                    ScriptContext.of(part, null, 0f, null), runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
            assertTrue(
                    helper,
                    "read where Java put it: " + runner.variable("before"),
                    runner.variable("before") instanceof Vector3d at && at.distance(far(3.5, 2, -2.25)) < 1e-4);
            assertTrue(
                    helper,
                    "and where the script put it: " + runner.variable("after"),
                    runner.variable("after") instanceof Vector3d at && at.distance(far(-1.37, 4.5, 0.81)) < 1e-4);
        } finally {
            placed.destroy();
        }
        helper.succeed();
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, float x) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, 0));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, MemberNodes.RESULT, set, "value");
        return set;
    }

    /**
     * A built-in layered move takes a place whole: Move To's and Move To Dynamic's target and Radial Impulse's
     * location are double pins, and a float one wired in is still read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBuiltInMoveTakesAFarPlaceWhole(GameTestHelper helper) {
        floatsLoseIt(helper);
        for (var id : new Object[] {MoveGraphs.MOVE_TO, MoveGraphs.MOVE_TO_DYNAMIC}) {
            assertEq(helper, id + "'s target is a double pin", KGTypeHandles.VEC3D, pin(id, "Target Location"));
        }
        assertEq(
                helper,
                "Radial Impulse's place is one",
                KGTypeHandles.VEC3D,
                pin(MoveGraphs.RADIAL_IMPULSE, "Location"));
        assertEq(helper, "a velocity stays a float", KGTypeHandles.VEC3, pin(MoveGraphs.LAUNCH, "Launch Velocity"));

        Vector3d target = far(5, 1, -3);
        var moveTo = (MoveToMove) MoveGraphs.get(MoveGraphs.MOVE_TO.toString())
                .create(new Given(Map.of("Target Location", new Vector3d(target))));
        assertEq(helper, "Move To goes to the place itself", 0.0, moveTo.target.distance(target), 1e-9);
        var radial = (RadialImpulseMove) MoveGraphs.get(MoveGraphs.RADIAL_IMPULSE.toString())
                .create(new Given(Map.of("Location", new Vector3d(target))));
        assertEq(helper, "Radial Impulse pushes from it", 0.0, radial.location.distance(target), 1e-9);
        // what a float pin wired in brings: read, at its own precision
        var fromFloat = (MoveToMove) MoveGraphs.get(MoveGraphs.MOVE_TO.toString())
                .create(new Given(Map.of("Target Location", new Vector3f(1.5f, 2f, -3.25f))));
        assertEq(helper, "a float place is still read", 0.0, fromFloat.target.distance(1.5, 2, -3.25), 1e-9);
        helper.succeed();
    }

    private static Object pin(Object id, String name) {
        for (EventParams.Param param : MoveGraphs.get(id.toString()).parameters()) {
            if (param.name().equals(name)) {
                return param.type();
            }
        }
        return "no pin " + name;
    }

    private record Given(Map<String, Object> values) implements MoveGraphs.Arguments {
        @Nullable
        @Override
        public Object value(String name) {
            return values.get(name);
        }

        @Nullable
        @Override
        public Entity body() {
            return null;
        }
    }

    /** A remote call's double vector is sent as doubles, and each precision takes the other's value of its width. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRemoteCallCarriesAFarPlaceWhole(GameTestHelper helper) {
        floatsLoseIt(helper);
        RpcArgs args = RpcArgs.of(RpcArgTypes.VEC3D, RpcArgTypes.VEC3D, RpcArgTypes.VEC3);
        ESStateBytes out = new ESStateBytes();
        args.write(out, new Object[] {far(0, 0, 0), new Vector3f(1.5f, 2f, 3f), new Vector3d(1.5, 2, 3)});
        Object[] back = args.read(ESStateBytes.reading(out.toByteArray()));
        assertEq(helper, "the place, to the last digit", far(0, 0, 0), back[0]);
        assertEq(helper, "a float handed to a double one, widened", new Vector3d(1.5, 2, 3), back[1]);
        assertEq(helper, "a double handed to a float one, narrowed", new Vector3f(1.5f, 2f, 3f), back[2]);

        // the two and four wide ones, the same way
        RpcArgs wide = RpcArgs.of(RpcArgTypes.VEC2D, RpcArgTypes.VEC4D, RpcArgTypes.VEC2, RpcArgTypes.VEC4);
        ESStateBytes wideOut = new ESStateBytes();
        wide.write(wideOut, new Object[] {
            new Vector2d(FAR_X, FAR_Z),
            new Vector4f(1.5f, 2f, 3f, 4f),
            new Vector2d(1.5, -2),
            new Vector4d(FAR_X, FAR_Y, FAR_Z, 1)
        });
        Object[] wideBack = wide.read(ESStateBytes.reading(wideOut.toByteArray()));
        assertEq(helper, "two doubles, to the last digit", new Vector2d(FAR_X, FAR_Z), wideBack[0]);
        assertEq(helper, "four floats widened", new Vector4d(1.5, 2, 3, 4), wideBack[1]);
        assertEq(helper, "two doubles narrowed", new Vector2f(1.5f, -2f), wideBack[2]);
        assertEq(
                helper,
                "four doubles narrowed",
                new Vector4f((float) FAR_X, (float) FAR_Y, (float) FAR_Z, 1f),
                wideBack[3]);
        helper.succeed();
    }

    /**
     * A variable's saved value survives its declaration changing precision: what a prefab overrode as a Vector3 loads
     * into a variable since made a double one, and back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedVectorLoadsIntoADeclarationOfTheOtherPrecision(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        var asFloat = (VariableDeclarationModelBase)
                model.createVariable("asFloat", Vector3f.class, new Vector3f(), VariableKind.LOCAL);
        var asDouble = (VariableDeclarationModelBase)
                model.createVariable("asDouble", Vector3d.class, new Vector3d(), VariableKind.LOCAL);

        Tag savedFloat = ScriptVariableKinds.save(ScriptVariableKinds.DEFAULT, new Vector3f(1.5f, -2f, 3.25f), asFloat);
        assertEq(
                helper,
                "a float override loads into the double variable",
                new Vector3d(1.5, -2, 3.25),
                ScriptVariableKinds.DEFAULT.load(savedFloat, asDouble));
        Tag savedDouble = ScriptVariableKinds.save(ScriptVariableKinds.DEFAULT, far(0, 0, 0), asDouble);
        assertEq(
                helper,
                "a double one, to the last digit, into its own",
                far(0, 0, 0),
                ScriptVariableKinds.DEFAULT.load(savedDouble, asDouble));
        assertEq(
                helper,
                "and into a float variable as a cast would",
                far(0, 0, 0).get(new Vector3f()),
                ScriptVariableKinds.DEFAULT.load(savedDouble, asFloat));
        assertEq(
                helper,
                "a Java caller's float, stored at the declared precision",
                new Vector3d(1.5, -2, 3.25),
                ScriptVariableKinds.DEFAULT.stored(new Vector3f(1.5f, -2f, 3.25f), null, asDouble));
        helper.succeed();
    }

    /**
     * A state tree takes a graph's double vector as a place — {@code Vec3}, what every position in a tree is — so it
     * binds to Move To's destination; an animation blueprint keeps one in three floats, its machine's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTreeTakesADoubleVectorAsAPlaceAndABlueprintAsThreeFloats(GameTestHelper helper) {
        assertEq(
                helper,
                "a state tree property of Vec3",
                Vec3.class,
                StateTreeGraphTypes.propertyType(KGTypeHandles.VEC3D).type());
        Object inTree = StateTreeGraphTypes.toTree(far(0, 0, 0), KGTypeHandles.VEC3D);
        assertTrue(
                helper,
                "carried across whole: " + inTree,
                inTree instanceof Vec3 at && at.distanceTo(new Vec3(FAR_X, FAR_Y, FAR_Z)) < 1e-9);
        assertEq(
                helper,
                "and back",
                far(0, 0, 0),
                StateTreeGraphTypes.toGraph(new Vec3(FAR_X, FAR_Y, FAR_Z), KGTypeHandles.VEC3D));
        assertEq(
                helper,
                "a Vector3's tree property is unchanged",
                Vector3f.class,
                StateTreeGraphTypes.propertyType(KGTypeHandles.VEC3).type());
        // a Vector3 variable a graph set from a sum with a place in it holds doubles: the tree's property is floats
        assertEq(
                helper,
                "a Vector3 variable holding doubles reaches its tree as floats",
                new Vector3f(1.5f, -2.25f, 3.125f),
                StateTreeGraphTypes.toTree(new Vector3d(1.5, -2.25, 3.125), KGTypeHandles.VEC3));

        var lane = EsVarTypes.of(KGTypeHandles.VEC3D);
        assertTrue(helper, "a blueprint's double vector is numbers", !lane.isReference());
        assertEq(helper, "three of them", 3, lane.width());
        helper.succeed();
    }

    /**
     * A spawner's value of the other precision still lands on the field it names: a float field given doubles, from a
     * sum with a place in it, is not left at its class's value.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnParameterOfTheOtherPrecisionLands(GameTestHelper helper) {
        ESObject root = new ESObject("Reticle");
        root.addComponent(new RadiusTargetActor());
        PrefabInstance placed = PrefabInstance.placedIn(helper.getLevel(), Vec3.ZERO, new Quaternionf())
                .adopt(root);
        try {
            SpawnParameters.apply(placed, Map.of("reticleAoeScale", new Vector3d(1.5, 2.25, 3.125)));
            Object landed = SpawnParameters.of(placed.root(), ESAssets.server()).stream()
                    .filter(parameter -> parameter.name().equals("reticleAoeScale"))
                    .findFirst()
                    .map(SpawnParameters.Parameter::classDefault)
                    .orElse(null);
            assertEq(helper, "the scale, as floats", new Vector3f(1.5f, 2.25f, 3.125f), landed);
        } finally {
            placed.destroy();
        }
        helper.succeed();
    }
}
