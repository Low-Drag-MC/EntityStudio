package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.animation.*;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector4f;

/**
 * A variable that holds a mover — design doc 14 §7.4, through the real nodes.
 *
 * <p>{@code ReferenceVariableTest} covers what {@code core} can be held to alone: the layout and the refusals. This
 * covers what the editor and node library build — the pin a reference variable mints, whether two reference types can
 * be wired together, and the value travelling from the reference lane through a Get into a read node.
 *
 * <p>A reference has no authored value; it is set at runtime by whatever decides which object the graph is about, so
 * the tests set it as a host would, with {@link AnimGraphInstance#setRef}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ReferenceVariableGameTest {

    private ReferenceVariableGameTest() {}

    private static final float EPS = 1e-4f;

    /**
     * {@code Get Variable("Mover") → Get Ground Speed's Target → Set Variable("Speed")}.
     *
     * <p>The target pin is wired here, the difference from {@code MovementNodesGameTest}: there the graph asks what it
     * is animating, here it is told.
     */
    private static AnimationBlueprint blueprintReadingVariable() {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(pose, SequencePlayerEditorNode.class);
        ESGameTestHelpers.setOption(sequence, "clip", "a");
        ESGameTestHelpers.wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        blueprint.renameVariable(blueprint.addVariable(EsVarTypes.MOVEMENT), "Mover");
        // the Get pin is typed from the variable table, so it has to settle after the rename
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        NodeModel getMover = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-660, 0));
        ESGameTestHelpers.setOption(getMover, "var", "Mover");
        NodeModel speed =
                GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed", new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Speed");
        ESGameTestHelpers.wire(event, getMover, "out", speed, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, speed, MemberNodes.RESULT, set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    private static NodeModel findCustom(GraphModel model, Class<? extends Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in the graph");
    }

    /** A mover moving a body — one that moves nothing is nothing to read ({@link #aReferenceToAMoverMovingNoBodyReadsZero}). */
    private static CharacterMovementComponent moverAt(float speed) {
        return MovementNodesGameTest.moverAt(speed);
    }

    /**
     * Installs the blueprint, puts {@code mover} in the reference lane, runs an update, and hands
     * back what the graph wrote into {@code Speed}.
     *
     * @param mover null to leave the reference empty, which is what an unset one is
     */
    private static float run(GameTestHelper helper, @Nullable MovementView mover) {
        AnimationBlueprint blueprint = blueprintReadingVariable();
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());

        ESObject root = new ESObject();
        // the blueprint's own mover on the tree, at a speed no variable here holds: a reference that fell back to it
        // would read 9 instead of what it holds, or of nothing
        root.addComponent(moverAt(9f));
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);

        component.resolveNow();
        component.advance(1f / 20f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);
        assertTrue(helper, "the blueprint declares a reference variable", instance.refCount() == 1);

        int index = instance.refIndex("Mover");
        assertTrue(helper, "the reference has a lane index", index >= 0);
        instance.setRef(index, mover);
        component.advance(1f / 20f);
        return instance.getParam(instance.paramIndex("Speed"));
    }

    /**
     * The value travels: reference lane → Get → read node. The Get could read the float lane, the pin could be minted
     * from a width and refuse the wire, the read node could ignore what it was handed; any of those reads zero, which is
     * why the mover's speed is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsTheMoverItsVariableWasGiven(GameTestHelper helper) {
        assertEq(helper, "the graph read what was put in the variable", 4.25f, run(helper, moverAt(4.25f)), EPS);
        helper.succeed();
    }

    /**
     * Nothing in the variable is nothing to read — not an error, and not somebody else's mover: the blueprint's own
     * mover on the tree moves at 9, which a fallback would read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEmptyReferenceReadsZero(GameTestHelper helper) {
        assertEq(helper, "an unset reference reads as nothing", 0f, run(helper, null), EPS);
        helper.succeed();
    }

    /**
     * A mover in the variable that moves no body is nothing to read either — as Get Owning Movement answers nothing
     * for one: an unticked mover reports the airborne numbers it was built with, and builds its mode table on first
     * use, which a graph on a worker must not be the one to do.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferenceToAMoverMovingNoBodyReadsZero(GameTestHelper helper) {
        CharacterMovementComponent idle = new CharacterMovementComponent();
        idle.state().velocity.set(0f, 0f, 5f);
        assertEq(helper, "a mover moving nothing reads as nothing", 0f, run(helper, idle), EPS);
        helper.succeed();
    }

    /**
     * The pin a reference variable mints is the value class's own, so a Get wires straight into a read node's target.
     * Minted from a width, it would look right in the editor and connect to nothing, with no error to say so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferencePinIsItsValueClassesPin(GameTestHelper helper) {
        TypeHandle fromVariable = EsTypeHandles.forVarType(EsVarTypes.MOVEMENT);
        TypeHandle fromNodeField = TypeHandleHelpers.fromType(MovementView.class);
        assertTrue(helper, "a Movement variable's pin is a MovementView pin", fromVariable.equals(fromNodeField));
        assertEq(
                helper,
                "and it maps back to the type it came from",
                EsVarTypes.MOVEMENT,
                EsTypeHandles.varTypeOf(fromVariable));
        helper.succeed();
    }

    /**
     * Two different reference types must not be interchangeable. All are width zero, so the numeric rule alone would
     * let a mover be wired into a pin expecting something else, where the reading end's cast yields null forever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoDifferentReferenceTypesDoNotWireTogether(GameTestHelper helper) {
        // derived, not registered: a reference type is its value class, which is what the pin is minted from
        VarType other = EsVarTypes.of(EsVarTypes.handleFor(Runnable.class));

        TypeHandle movement = EsTypeHandles.forVarType(EsVarTypes.MOVEMENT);
        TypeHandle unrelated = EsTypeHandles.forVarType(other);

        assertTrue(helper, "a reference is compatible with itself", EsTypeHandles.widthsCompatible(movement, movement));
        assertTrue(
                helper,
                "two unrelated references are not compatible despite both being width 0",
                !EsTypeHandles.widthsCompatible(movement, unrelated));
        assertTrue(
                helper,
                "and a reference is not compatible with a number",
                !EsTypeHandles.widthsCompatible(movement, EsTypeHandles.forVarType(VarType.FLOAT)));
        helper.succeed();
    }

    /**
     * A reference variable's getter is its own node, in either kind of graph.
     *
     * <p>Until doc 39 §8 the drop was refused in a pose graph: the getter was chosen by shape (width 3 a vector, BOOLEAN
     * a checkbox, else a float), so a width-zero reference got a Float getter that wires into a blend alpha and reads
     * whatever is laid out where the reference is not. {@link AbpVariableNodes#getterFor} now answers a reference before
     * asking about width, and a pose graph has somewhere to keep an object (the reference lane) and something to plug it
     * into (a node setting promoted to an asset-typed port).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferenceGetsItsOwnGetterInEitherGraph(GameTestHelper helper) {
        AnimGraph pose = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(pose);
        var mover = blueprint.addVariable(EsVarTypes.MOVEMENT);
        blueprint.renameVariable(mover, "Mount");
        var speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, "Speed");

        NodeModel inPose = AbpVariableNodes.create(pose.graphModel, mover, new Vector2f(0, 0), false);
        assertTrue(helper, "a reference gets a getter in a pose graph now", inPose != null);
        // the node class, not just "a node": a test that only counted nodes would pass the Float getter the shape-based
        // chain used to hand back
        assertTrue(
                helper,
                "and it is the reference getter, never the float one",
                inPose instanceof ICustomNodeModel poseCustom
                        && poseCustom.getNode() instanceof GetVariableEditorNodes.GetRef);
        // and the ordinary case is untouched — the choice must be about the type, not about drops
        assertTrue(
                helper,
                "a float still gets its getter there",
                AbpVariableNodes.create(pose.graphModel, speed, new Vector2f(0, 40), false) != null);

        NodeModel inEvent = AbpVariableNodes.create(blueprint.eventGraph().graphModel, mover, new Vector2f(0, 0), true);
        assertTrue(helper, "an Event Graph gets a getter for it", inEvent != null);
        assertTrue(
                helper,
                "and it is the node that can carry an object",
                inEvent instanceof ICustomNodeModel custom && custom.getNode() instanceof EsEventNodes.GetVariable);
        helper.succeed();
    }

    /**
     * A getter for a multi-component variable can build its pin — building the {@code Constant} behind it, which needs a
     * default value for the type to seed it from.
     *
     * <p>The shape that once took the screen down with an NPE: a vector pin asks for a constant editor, which reads
     * {@code .x} off a default the type never declared. LDLib2 caches a handle's default lazily per handle instance, so
     * whether it is there depends on load order — real in a GameTest.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorVariablesGetterCanBuildItsPin(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        blueprint.renameVariable(blueprint.addVariable(VarType.VECTOR), "Velocity");
        blueprint.renameVariable(blueprint.addVariable(EsVarTypes.handleFor(Vector4f.class)), "Custom4");

        var event = blueprint.eventGraph().graphModel;
        NodeModel getVelocity = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class, new Vector2f(0, 0));
        ESGameTestHelpers.setOption(getVelocity, "var", "Velocity");
        NodeModel getCustom = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class, new Vector2f(0, 60));
        ESGameTestHelpers.setOption(getCustom, "var", "Custom4");
        blueprint.refreshVariableTypedNodes();

        assertTrue(
                helper,
                "a Vector3 variable's type has a default to seed a constant from",
                blueprint.variable("Velocity").getDataTypeHandle().getDefaultValue() != null);
        assertTrue(
                helper,
                "and so does a Vector4 one",
                blueprint.variable("Custom4").getDataTypeHandle().getDefaultValue() != null);
        // the round trip is where the pins are defined again from scratch
        blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        helper.succeed();
    }

    /**
     * A blueprint declares a variable of a type the animation system was never told about, and it survives the bake —
     * design doc 39 §4.1. Neither type is registered with {@code VarType}: the lane is derived from the
     * {@code TypeHandle} — an {@code ItemStack} is not a bundle of numbers, so a reference; a {@code Vector4f} is four,
     * so four slots.
     *
     * <p>The float after them carries a distinctive number: a wrong width has no symptom on the variable itself, only on
     * whatever was laid out after it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anyTypeTheEventGraphCarriesCanBeAnAbpVariable(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);

        TypeHandle stack = EsVarTypes.handleFor(ItemStack.class);
        TypeHandle wide = EsVarTypes.handleFor(Vector4f.class);
        assertTrue(
                helper,
                "the blackboard offers types at all, which is what opens the table",
                !blueprint.eventGraph().graphModel.getVariableSupportTypes().isEmpty());

        blueprint.renameVariable(blueprint.addVariable(stack), "Held");
        blueprint.renameVariable(blueprint.addVariable(wide), "Tint");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "After");
        EsVariableDefaults.set(blueprint.variable("After"), 7.5f);

        var params = AnimGraphIRCodec.read(AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint)));
        assertEq(helper, "all three variables were baked", 3, params.variables().size());
        assertTrue(
                helper,
                "an ItemStack variable is a reference",
                params.variables().get(0).type().isReference());
        assertEq(
                helper,
                "a Vector4f variable is four float slots",
                4,
                params.variables().get(1).type().width());
        assertEq(
                helper,
                "and the variable laid out after them keeps its own value",
                7.5f,
                params.variables().get(2).defaultValue(),
                EPS);
        helper.succeed();
    }

    /**
     * A binding does not hold the component that built it. A binding keeps its asset resolvers (a driven Clip pin looks a
     * name up while the graph runs), and a shareable one is cached under (blueprintRef, skeletonRef), outliving the
     * entity that built it: a resolver written as {@code this::…} would pin that entity's whole tree. The library is fine
     * to hold; the binding already refers to its assets.
     *
     * <p>Asked of the captured fields rather than the garbage collector, so it answers the same every run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBindingDoesNotHoldTheComponentThatBuiltIt(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintAssets("bp", ir, new ListTag())
                        .build())
                .editor(true)
                .adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();
        var instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);

        List<String> held = new ArrayList<>();
        for (String field : new String[] {"resolver", "blendSpaceResolver"}) {
            collectCaptured(instance.binding(), field, held);
        }
        assertTrue(
                helper,
                "the binding's resolvers capture: " + held,
                held.stream()
                        .noneMatch(name -> name.contains("AnimationBlueprintComponent")
                                || name.contains("ESObject")
                                || name.contains("PrefabInstance")));
        helper.succeed();
    }

    /** Class names of everything the named resolver field's lambda closed over. */
    private static void collectCaptured(Object binding, String fieldName, List<String> into) {
        try {
            var field = binding.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            Object resolver = field.get(binding);
            if (resolver == null) {
                return;
            }
            for (var captured : resolver.getClass().getDeclaredFields()) {
                captured.setAccessible(true);
                Object value = captured.get(resolver);
                into.add(value == null ? "null" : value.getClass().getName());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot inspect " + fieldName, e);
        }
    }

    /**
     * Swapping a clip on the component reaches the graph — design doc 39 §6 V2: pick a blueprint, replace the
     * animations it exposes. Through the real asset path, not a live document: the override rows exist because an author
     * sets them where nothing is running, so a live IR would skip the only part that is new.
     *
     * <p>The last assertion catches the silent failure: everything before it passes when the override is stored, saved
     * and never applied — the component has the value and the character still plays the old clip.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverriddenClipReachesTheGraph(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        var walk = blueprint.addVariable(EsAssetTypeHandles.of(ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        // explicit, because a variable is LOCAL until an author widens it (Unreal's "Instance Editable"), and the scope
        // is what gates the override layer
        walk.setScope(VariableScope.EXPOSED);

        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        ListTag exposed = ExposedVariables.write(blueprint.variables());
        assertEq(helper, "the blueprint exposes its Clip variable to whoever holds it", 1, exposed.size());

        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintAssets("bp", ir, exposed).build())
                .editor(true)
                .adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();

        assertEq(
                helper,
                "the blueprint's exposed variable reached the component",
                1,
                component.exposedVariables().size());
        component.setVariable("Walk", "b");
        assertEq(helper, "and the component remembers what it was set to", "b", component.variableOverride("Walk"));

        AnimGraphInstance inst = component.instance();
        assertTrue(helper, "the graph built", inst != null);
        int lane = inst.refIndex("Walk");
        assertTrue(helper, "the Clip variable has a reference lane index", lane >= 0);
        assertEq(helper, "and the override is IN the lane the graph reads", "b", inst.getRef(lane));
        helper.succeed();
    }

    /**
     * A node dragged out of the blackboard reads the variable's real value — design doc 39 §4.8 / V5, what the
     * seed/harvest exists for (the Event Graph refused to create these nodes until it did).
     *
     * <p>LDLib2's {@code VariableNodeModel} reads KilaGraph's {@code VariableStore}, while an ABP variable lives in the
     * {@code AnimGraphInstance}'s float block; unseeded, such a node reads the declaration's default for ever. So the
     * default is 0 and the value 4.25: a variable defaulting to what it was set to would pass while proving nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlackboardNodeReadsTheRealValue(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        var speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, "Speed");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Echo");

        var event = blueprint.eventGraph().graphModel;
        assertTrue(helper, "the graph no longer refuses to make one", event.canCreateVariableNode(speed, event));

        NodeModel get = event.createVariableNode(speed, new Vector2f(-300, 0), null, null);
        assertTrue(helper, "the blackboard's own node was created", get != null);
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, 0));
        ESGameTestHelpers.setOption(set, "var", "Echo");
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        ESGameTestHelpers.wire(event, get, "main", set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");

        AnimGraphInstance instance = runWith(helper, blueprint, inst -> inst.setFloat(inst.paramIndex("Speed"), 4.25f));
        assertEq(
                helper,
                "the blackboard node read the block, not the declaration's default",
                4.25f,
                instance.getParam(instance.paramIndex("Echo")),
                EPS);
        helper.succeed();
    }

    /**
     * A blackboard node sees a write made earlier in the same run — the other half of V5. The seed happens once, before
     * the run, so a value ES's own {@code Set Variable} writes during it is not in the store unless something
     * republishes it. The Event Graph guarantees this ordering for its own {@code Get} nodes; it has to hold across
     * families, or "the statement above me ran" depends on which panel the author dragged from.
     *
     * <p>1 → 6 → 6, not 1 → 6 → 1: starting at 1 gives the failure a distinct value rather than a zero from anywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlackboardNodeSeesAWriteFromEarlierInTheRun(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        var source = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(source, "Source");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Echo");

        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        // 1. ES's own Set writes Source = 6, straight into the parameter block
        NodeModel setSource = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, 0));
        ESGameTestHelpers.setOption(setSource, "var", "Source");
        ESGameTestHelpers.setInputConstant(setSource, "value", 6f);
        ESGameTestHelpers.wire(event, entry, "next", setSource, "trigger");

        // 2. then the BLACKBOARD's own getter reads it, and ES's Set stores what it saw
        NodeModel blackboardGet = event.createVariableNode(source, new Vector2f(0, 0), null, null);
        assertTrue(helper, "the blackboard's node was created", blackboardGet != null);
        NodeModel setEcho = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(300, 0));
        ESGameTestHelpers.setOption(setEcho, "var", "Echo");
        ESGameTestHelpers.wire(event, blackboardGet, "main", setEcho, "value");
        ESGameTestHelpers.wire(event, setSource, "next", setEcho, "trigger");

        AnimGraphInstance instance = runWith(helper, blueprint, inst -> inst.setFloat(inst.paramIndex("Source"), 1f));
        assertEq(
                helper,
                "the statement above it ran, and the blackboard node saw that",
                6f,
                instance.getParam(instance.paramIndex("Echo")),
                EPS);
        helper.succeed();
    }

    /**
     * Installs a blueprint, lets a caller set values on the fresh instance, runs one update.
     *
     * @param prime runs after the graph is built and before the Event Graph has ever run, which is where a value the
     *              graph is supposed to read has to be put
     */
    private static AnimGraphInstance runWith(
            GameTestHelper helper, AnimationBlueprint blueprint, Consumer<AnimGraphInstance> prime) {
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());

        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);

        component.resolveNow();
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);
        prime.accept(instance);
        component.advance(1f / 20f);
        return instance;
    }

    /**
     * A dedicated server can read the Replicate ticks off a blueprint file — design doc 39 §7. The server decides what
     * goes on the wire, and once could not answer: its library deliberately loads neither the pose graph nor the Event
     * Graph (a server draws nothing), this segment fell through the same way, and every blueprint replicated nothing
     * outside the editor.
     *
     * <p>Through a real file and the real server library, because anything cheaper misses it: the component-level test
     * hands the projection over directly, and the editor's bridge always had it. What was missing was a reader that
     * works where no editor class can be loaded.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerReadsTheReplicateTicksOffTheFile(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var armed = blueprint.addVariable(VarType.BOOL);
        blueprint.renameVariable(armed, "Armed");
        blueprint.setReplicated(armed, true);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");

        CompoundTag data = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        File file = new File(LDLib2.getAssetsDir(), "entitystudio/gametest/ServerReplicateProbe.es_abp.nbt");
        assertTrue(helper, "the asset was written", AssetFile.write(file, ExposedVariables.ASSET_TYPE, data));
        String ref = AssetFile.refFor(file);
        assertTrue(helper, "and it has a reference under the assets directory", ref != null);

        var server = ESAssets.forServer();
        var exposed = server.get(ESAssetKinds.BLUEPRINT_EXPOSED, ref);
        assertTrue(helper, "the server found the projection", exposed != null);
        assertTrue(helper, "the file carries a pose graph too", data.contains(ESAssetKinds.BLUEPRINT_IR_SEGMENT));
        assertTrue(helper, "which a server does not load", server.get(ESAssetKinds.BLUEPRINT_IR, ref) == null);
        var names = ExposedVariables.replicatedNames(exposed);
        assertTrue(helper, "and read Armed out of it", names.contains("Armed"));
        assertTrue(helper, "and only Armed", names.size() == 1);
        file.delete();
        helper.succeed();
    }

    /**
     * A component takes its replicate set from the blueprint asset, with no overrides and no graph — design doc 39 §7,
     * and the case a server is. Reading the projection once happened only in {@code applyVariableOverrides}, which
     * returns early for a component that overrides nothing and is not reached on a side that builds no graph instance;
     * a server is both, so it ticked the box and sent nothing.
     *
     * <p>In a running game only a second client sees it ({@code es_mp_sword} waits for a blade out on everyone else's
     * screen), so the gate is asserted here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComponentTakesItsReplicateSetFromTheAsset(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var armed = blueprint.addVariable(VarType.BOOL);
        blueprint.renameVariable(armed, "Armed");
        assertTrue(helper, "the tick was accepted", blueprint.setReplicated(armed, true));
        // left LOCAL on purpose, the sword's shape: nothing outside the graph sets Armed, so it is nobody's to
        // override, and it still has to reach the other client
        var quiet = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(quiet, "Speed");

        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        ListTag exposed = ExposedVariables.write(blueprint.variables());

        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintAssets("bp", ir, exposed).build())
                .editor(true)
                .adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();

        // nobody called setVariable, so applyVariableOverrides returns early, and the set still has to be there
        assertTrue(
                helper,
                "no override was authored",
                component.overriddenVariables().isEmpty());

        component.animContext().setBool("Armed", true).setFloat("Speed", 7f);
        var wire = new ESStateBytes();
        component.animContext().write(wire);
        var got = new AnimContext();
        got.read(ESStateBytes.reading(wire.toByteArray()));

        assertTrue(helper, "the ticked one is on the wire", got.getBool("Armed", false));
        assertTrue(helper, "and the unticked one is not", Math.abs(got.getFloat("Speed", -1f) + 1f) < 1e-6f);
        helper.succeed();
    }

    /**
     * The replicate tick lives on the declaration and survives a reload — design doc 39 §7.2. {@code GraphModel}
     * honoured {@code getVariableDeclarationModelType()} when a variable was created but hard-coded the base class when
     * one was read back, so before LDLib2 {@code 2.2.41.1} the reload half failed: a flag ticked, saved and lost, with
     * nothing logged.
     *
     * <p>The rename is here because the tick was once a name-keyed set re-keyed by hand, so a variable renamed after
     * ticking quietly stopped being sent.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theReplicateTickRidesOnTheDeclaration(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, "Speed");
        assertTrue(helper, "the tick was accepted", blueprint.setReplicated(speed, true));
        assertTrue(helper, "and reads back at once", blueprint.isReplicated(speed));

        // a rename carries it, because it is part of the variable rather than beside it
        blueprint.renameVariable(speed, "GroundSpeed");
        assertTrue(helper, "the tick followed the rename", blueprint.isReplicated(blueprint.variable("GroundSpeed")));

        // and the half that needed the LDLib2 fix: through the graph model's own round trip
        CompoundTag saved = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(saved);
        var reloaded = loaded.variable("GroundSpeed");
        assertTrue(helper, "the variable came back", reloaded != null);
        assertTrue(helper, "still ticked", loaded.isReplicated(reloaded));

        // an untouched variable is not ticked — the flag is a value, not a default
        var other = loaded.addVariable(VarType.FLOAT);
        assertTrue(helper, "a fresh variable replicates nothing until asked", !loaded.isReplicated(other));
        helper.succeed();
    }

    /**
     * An asset reference survives the wire — design doc 39 §7, wire tag 4. A GameTest because the encoder is LDLib2's,
     * and {@code AccessorRegistries.init()} scans {@code ModList}: a bare JVM would fail for want of a registry, not of
     * the feature.
     *
     * <p>Without this tag the editor offered "replicate" for a Clip variable and {@code AnimContext} dropped it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedAssetReferenceSurvivesTheWire(GameTestHelper helper) {
        VarType clip = EsVarTypes.of(EsAssetTypeHandles.of(ESAssetKinds.CLIP));
        var sent = new AnimContext();
        sent.set("Walk", AnimContext.Value.ofObject(clip, "file(walk.es_animation.nbt)"));
        sent.setFloat("Speed", 2f);
        sent.setReplicated(Set.of("Walk", "Speed"));

        var wire = new ESStateBytes();
        sent.write(wire);
        var got = new AnimContext();
        got.read(ESStateBytes.reading(wire.toByteArray()));

        var value = got.get("Walk");
        assertTrue(helper, "the clip reference arrived at all", value != null);
        assertEq(helper, "and it is the path the author picked", "file(walk.es_animation.nbt)", value.object());
        assertEq(helper, "the numeric half is unaffected", 2f, got.getFloat("Speed", -1f), EPS);
        helper.succeed();
    }

    /**
     * Which variables may be ticked "replicate" — design doc 39 §7. A GameTest on purpose: the rule's second arm asks
     * {@code AccessorRegistries}, which cannot initialise outside a launched game, and in a bare JVM every non-numeric
     * type answers "not replicable", so the last assertion would pass because nothing is registered.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyAnEncodableTypeMayBeReplicated(GameTestHelper helper) {
        assertTrue(
                helper,
                "a float, which never meets a codec at all",
                EsVarTypes.canReplicate(EsVarTypes.handleFor(float.class)));
        assertTrue(
                helper,
                "a String — which is what every asset reference is",
                EsVarTypes.canReplicate(EsVarTypes.handleFor(String.class)));
        assertTrue(
                helper,
                "and so a Clip variable can be replicated",
                EsVarTypes.canReplicate(EsAssetTypeHandles.of(ESAssetKinds.CLIP)));

        assertTrue(
                helper,
                "but a live mover cannot — there is nothing to hand the other side",
                !EsVarTypes.canReplicate(EsVarTypes.handleFor(MovementView.class)));
        helper.succeed();
    }

    /**
     * "Which clip does this play" is declarable as a variable — design doc 39 §6, the precondition for overriding it on
     * a component. An asset handle's value is the library path, a plain {@code String}, so it lands in the reference
     * lane like anything that is not a bundle of numbers, with the library's picker attached
     * ({@code EsAssetTypeHandles}).
     *
     * <p>The "offered" assertion is the load-bearing one: the type works either way, but whether an author can declare
     * one is whether the blackboard's picker lists it, a different method from the one that types pins.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipIsADeclarableVariableType(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        TypeHandle clip = EsAssetTypeHandles.of(ESAssetKinds.CLIP);

        assertTrue(
                helper,
                "the blackboard's type picker offers a Clip",
                blueprint.eventGraph().graphModel.getVariableSupportTypes().contains(clip));

        blueprint.renameVariable(blueprint.addVariable(clip), "Walk");
        VarType type = AnimationBlueprint.typeOf(blueprint.variable("Walk"));
        assertTrue(helper, "and a Clip variable lands in the reference lane", type.isReference());
        assertEq(helper, "taking no slot in the float block", 0, type.width());

        var baked = AnimGraphIRCodec.read(AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint)));
        assertEq(
                helper,
                "it survives the bake as the same type",
                type,
                baked.variables().getFirst().type());
        helper.succeed();
    }

    /**
     * An object picked for a blueprint's variable is what every instance's graph reads, its own copy of
     * it: copies keep their ids (doc 42 §2.5). Through the library's real instantiate path.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectOverrideReachesTheGraphOfEveryInstance(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var target = blueprint.addVariable(EsScriptTypeHandles.OBJECT);
        blueprint.renameVariable(target, "Target");
        target.setScope(VariableScope.EXPOSED);
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        ListTag exposed = ExposedVariables.write(blueprint.variables());

        // the template, authored the way the editor authors it: on a live tree
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("estest", "abp_object_override");
        ESObject template = new ESObject("root");
        ESObject hand = new ESObject("hand");
        template.addChild(hand);
        // a blueprint name of its own: a binding is cached under (blueprint, skeleton) and shared, and the other tests
        // here call theirs "bp", whose one reference lane is named "Walk"
        String blueprintRef = "bp_object_override";
        var library = ESGameTestHelpers.blueprintAssets(blueprintRef, ir, exposed)
                .put(ESAssetKinds.PREFAB, id.toString(), template)
                .build();
        AnimationBlueprintComponent authored = new AnimationBlueprintComponent();
        authored.setBlueprintRef(blueprintRef);
        authored.setSkeletonRef("s");
        template.addComponent(authored);
        PrefabInstance.in(library).editor(true).adopt(template);
        authored.resolveNow();
        AnimGraphInstance authoredGraph = authored.instance();
        assertTrue(helper, "the template's graph built", authoredGraph != null);
        assertTrue(
                helper,
                "and has a reference lane for the variable (IR variables "
                        + AnimGraphIRCodec.read(ir).variables() + ", refs " + authoredGraph.refCount() + ")",
                authoredGraph.refIndex("Target") >= 0);
        authored.setVariable("Target", hand);
        assertTrue(
                helper,
                "the author's pick is kept as a reference: " + authored.variableOverride("Target"),
                authored.variableOverride("Target") instanceof ESObjectRef);
        assertTrue(
                helper,
                "and the template's own graph reads it",
                authoredGraph.getRef(authoredGraph.refIndex("Target")) == hand);

        // an entity's tree: the library's copy of that template
        PrefabInstance instance = PrefabInstance.in(library).instantiate(id);
        assertTrue(helper, "the prefab instantiated", instance != null);
        AnimationBlueprintComponent copied = instance.root().getComponent(AnimationBlueprintComponent.class);
        copied.resolveNow();
        AnimGraphInstance graph = copied.instance();
        assertTrue(helper, "the copy's graph built", graph != null);
        int lane = graph.refIndex("Target");
        assertTrue(helper, "the variable has a reference lane", lane >= 0);
        ESObject copiedHand = instance.root().findByName("hand");
        assertTrue(
                helper,
                "the copy's graph reads the copy's own hand — not the template's, not nothing: " + graph.getRef(lane),
                graph.getRef(lane) == copiedHand && copiedHand != hand);
        helper.succeed();
    }
}
