package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>A variable that holds a mover</b> — design doc 14 §7.4, through the real nodes.
 *
 * <p>{@code ReferenceVariableTest} covers the half {@code core} can be held to on its own: the
 * layout, and the refusals. What needs a world is everything the editor and the node library build —
 * the pin a reference variable mints, whether two different reference types can be wired together,
 * and the value actually travelling from the reference lane through a Get into a read node.
 *
 * <p>Nothing here fills the variable from an asset: a reference has no authored value, it is set at
 * runtime by whatever decides which object the graph is about. So the tests set it the way a host
 * would, with {@link AnimGraphInstance#setRef}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ReferenceVariableGameTest {

    private ReferenceVariableGameTest() {
    }

    private static final float EPS = 1e-4f;

    /**
     * {@code Get Variable("Mover") → Get Speed.target → Set Variable("Speed")}.
     *
     * <p>The target pin is <b>wired</b> here, which is the whole difference from
     * {@code MovementNodesGameTest}: there the graph asks what it is animating, here it is told.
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
        NodeModel getMover = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-660, 0));
        ESGameTestHelpers.setOption(getMover, "var", "Mover");
        NodeModel speed = ESGameTestHelpers.addNode(event, EsMovementNodes.GetSpeed.class,
                new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Speed");
        ESGameTestHelpers.wire(event, getMover, "out", speed, "target");
        ESGameTestHelpers.wire(event, speed, "out", set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    private static NodeModel findCustom(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in the graph");
    }

    private static CharacterMovementComponent moverAt(float speed) {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.state().velocity.set(0f, 0f, speed);
        return mover;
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
     * <b>The value travels: reference lane → Get → read node.</b>
     *
     * <p>Everything between is a place it could be lost — the Get could read the float lane and
     * publish a number, the pin could be minted from a width and refuse the wire, the read node
     * could ignore what it was handed. Any of those reads zero, which is why the mover's speed is
     * deliberately not zero.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsTheMoverItsVariableWasGiven(GameTestHelper helper) {
        assertEq(helper, "the graph read what was put in the variable", 4.25f,
                run(helper, moverAt(4.25f)), EPS);
        helper.succeed();
    }

    /** Nothing in the variable is nothing to read — not an error, and not somebody else's mover. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEmptyReferenceReadsZero(GameTestHelper helper) {
        assertEq(helper, "an unset reference reads as nothing", 0f, run(helper, null), EPS);
        helper.succeed();
    }

    /**
     * The pin a reference variable mints is the value class's own, so a Get wires straight into a
     * read node's target.
     *
     * <p>If it were minted from a width instead, the Get would produce a pin that looks correct in
     * the editor and connects to nothing — and there is no compile error for "the author could not
     * draw the wire", only an author giving up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferencePinIsItsValueClassesPin(GameTestHelper helper) {
        TypeHandle fromVariable = EsTypeHandles.forVarType(EsVarTypes.MOVEMENT);
        TypeHandle fromNodeField = TypeHandleHelpers.fromType(MovementView.class);
        assertTrue(helper, "a Movement variable's pin is a MovementView pin",
                fromVariable.equals(fromNodeField));
        assertEq(helper, "and it maps back to the type it came from",
                EsVarTypes.MOVEMENT, EsTypeHandles.varTypeOf(fromVariable));
        helper.succeed();
    }

    /**
     * Two different reference types must not be interchangeable.
     *
     * <p>They are all width zero, so the numeric compatibility rule declares every reference
     * compatible with every other — and would happily let a mover be wired into a pin expecting
     * something else entirely, where the reading end's cast then yields null forever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoDifferentReferenceTypesDoNotWireTogether(GameTestHelper helper) {
        // Derived, not registered — there is no registry to put it in any more, and none needed:
        // a reference type is its value class, and that is what the pin is minted from.
        VarType other = EsVarTypes.of(EsVarTypes.handleFor(Runnable.class));

        TypeHandle movement = EsTypeHandles.forVarType(EsVarTypes.MOVEMENT);
        TypeHandle unrelated = EsTypeHandles.forVarType(other);

        assertTrue(helper, "a reference is compatible with itself",
                EsTypeHandles.widthsCompatible(movement, movement));
        assertTrue(helper, "two unrelated references are not compatible despite both being width 0",
                !EsTypeHandles.widthsCompatible(movement, unrelated));
        assertTrue(helper, "and a reference is not compatible with a number",
                !EsTypeHandles.widthsCompatible(movement, EsTypeHandles.forVarType(VarType.FLOAT)));
        helper.succeed();
    }

    /**
     * A reference variable's getter is <b>its own node</b>, in either kind of graph.
     *
     * <p>⚠️⚠️⚠️ <b>This test asserted the opposite until doc 39 §8.</b> The drop was refused in a
     * pose graph, and the reasoning was sound at the time: the getter is chosen by SHAPE — width 3
     * is a vector, BOOLEAN is a checkbox, everything else is a float — so a width-zero reference
     * fell through to "everything else" and produced a Float getter that looks entirely reasonable,
     * wires into a blend alpha, and reads whichever variable happens to be laid out where the
     * reference is not. Refusing was cheaper than letting the compiler say so later.
     *
     * <p>What changed is that {@link AbpVariableNodes#getterFor} now answers a reference BEFORE it
     * asks about width, so the wrong-node trap is gone — and a pose graph now has both somewhere to
     * keep an object (the instance's reference lane) and something to plug one into (a node setting
     * promoted to an asset-typed port). The refusal's only remaining effect was an author dragging a
     * Clip variable onto the canvas and watching nothing happen.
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
        // ⚠️ The node CLASS, not just "a node". The whole reason the drop used to be refused was
        // that the shape-based chain handed back a Float getter, and a test that only counted nodes
        // would score that identically.
        assertTrue(helper, "and it is the reference getter, never the float one",
                inPose instanceof ICustomNodeModel poseCustom
                        && poseCustom.getNode() instanceof com.lowdragmc.entitystudio.gui.editor
                                .animgraph.nodes.GetVariableEditorNodes.GetRef);
        // and the ordinary case is untouched — the choice must be about the type, not about drops
        assertTrue(helper, "a float still gets its getter there",
                AbpVariableNodes.create(pose.graphModel, speed, new Vector2f(0, 40), false) != null);

        NodeModel inEvent = AbpVariableNodes.create(
                blueprint.eventGraph().graphModel, mover, new Vector2f(0, 0), true);
        assertTrue(helper, "an Event Graph gets a getter for it", inEvent != null);
        assertTrue(helper, "and it is the node that can carry an object",
                inEvent instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.GetVariable);
        helper.succeed();
    }

    /**
     * <b>A getter for a multi-component variable can build its pin</b> — which means building the
     * {@code Constant} behind it, which means the type having a default value to seed it from.
     *
     * <p>⚠️ This is the shape that "used to take the whole screen down with an NPE" (the note in
     * {@code EsFixtures}): a vector pin asks for a constant editor and the editor reads {@code .x}
     * off a default the type never declared. LDLib2 caches a handle's default <b>lazily, per handle
     * instance</b>, so whether it is there at all depends on load order — and a GameTest is the
     * cheapest place that order is real.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorVariablesGetterCanBuildItsPin(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        blueprint.renameVariable(blueprint.addVariable(VarType.VECTOR), "Velocity");
        blueprint.renameVariable(blueprint.addVariable(
                EsVarTypes.handleFor(org.joml.Vector4f.class)), "Custom4");

        var event = blueprint.eventGraph().graphModel;
        NodeModel getVelocity = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(0, 0));
        ESGameTestHelpers.setOption(getVelocity, "var", "Velocity");
        NodeModel getCustom = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(0, 60));
        ESGameTestHelpers.setOption(getCustom, "var", "Custom4");
        blueprint.refreshVariableTypedNodes();

        assertTrue(helper, "a Vector3 variable's type has a default to seed a constant from",
                blueprint.variable("Velocity").getDataTypeHandle().getDefaultValue() != null);
        assertTrue(helper, "and so does a Vector4 one",
                blueprint.variable("Custom4").getDataTypeHandle().getDefaultValue() != null);
        // the round trip is where the pins are defined again from scratch
        blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        helper.succeed();
    }

    /**
     * <b>A blueprint declares a variable of a type the animation system was never told about, and it
     * survives the bake</b> — design doc 39 §4.1, and the gate for the whole change.
     *
     * <p>Neither of these was ever {@code VarType.register}ed and neither could have been declared
     * before: the ABP's table only offered the four types {@code core} defines. They work because
     * the lane is <b>derived</b> from the {@code TypeHandle} — an {@code ItemStack} is not a bundle
     * of numbers, so it is a reference; a {@code Vector4f} is four of them, so it takes four slots.
     *
     * <p>The float variable after them carries a distinctive number on purpose: getting a width
     * wrong has no symptom on the variable itself, only on whatever was laid out after it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anyTypeTheEventGraphCarriesCanBeAnAbpVariable(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);

        TypeHandle stack = EsVarTypes.handleFor(net.minecraft.world.item.ItemStack.class);
        TypeHandle wide = EsVarTypes.handleFor(org.joml.Vector4f.class);
        assertTrue(helper, "the blackboard offers types at all, which is what opens the table",
                !blueprint.eventGraph().graphModel.getVariableSupportTypes().isEmpty());

        blueprint.renameVariable(blueprint.addVariable(stack), "Held");
        blueprint.renameVariable(blueprint.addVariable(wide), "Tint");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "After");
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults
                .set(blueprint.variable("After"), 7.5f);

        var params = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec
                .read(AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint)));
        assertEq(helper, "all three variables were baked", 3, params.variables().size());
        assertTrue(helper, "an ItemStack variable is a reference",
                params.variables().get(0).type().isReference());
        assertEq(helper, "a Vector4f variable is four float slots", 4,
                params.variables().get(1).type().width());
        assertEq(helper, "and the variable laid out after them keeps its own value", 7.5f,
                params.variables().get(2).defaultValue(), EPS);
        helper.succeed();
    }

    /**
     * <b>Swapping a clip on the component reaches the graph</b> — design doc 39 §6 V2, and the
     * whole point of the change: pick a blueprint, replace the animations it exposes, done.
     *
     * <p>Through the real asset path, not a live document: the override rows exist precisely
     * because an author sets them where nothing is running, so a test that handed the component a
     * live IR would skip the only part that is new.
     *
     * <p>⚠️ The last assertion is the one that would catch a silent failure. Everything before it
     * passes just as happily when the override is stored, saved and never applied — which is what
     * "the value is on the component but the character still plays the old clip" looks like.
     */
    /**
     * <b>A binding does not hold the component that built it</b>.
     *
     * <p>⚠️⚠️ A binding keeps its asset resolvers now — a driven Clip pin has to look a name up
     * while the graph runs — and a shareable one is cached under (blueprintRef, skeletonRef) and
     * outlives whichever entity happened to build it. A resolver written as {@code this::…} would
     * pin that entity's whole object tree for as long as the cache holds the binding. The library
     * is fine to hold: the binding already refers to its assets.
     *
     * <p>Asked of the captured fields rather than of the garbage collector, so it answers the same
     * way every run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBindingDoesNotHoldTheComponentThatBuiltIt(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintLibrary("bp", ir, new net.minecraft.nbt.ListTag()))
                .editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();
        var instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);

        java.util.List<String> held = new java.util.ArrayList<>();
        for (String field : new String[]{"resolver", "blendSpaceResolver"}) {
            collectCaptured(instance.binding(), field, held);
        }
        assertTrue(helper, "the binding's resolvers capture: " + held,
                held.stream().noneMatch(name -> name.contains("AnimationBlueprintComponent")
                        || name.contains("ESObject") || name.contains("PrefabInstance")));
        helper.succeed();
    }

    /** Class names of everything the named resolver field's lambda closed over. */
    private static void collectCaptured(Object binding, String fieldName, java.util.List<String> into) {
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

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverriddenClipReachesTheGraph(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        var walk = blueprint.addVariable(
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP));
        blueprint.renameVariable(walk, "Walk");
        // ⚠️ Said out loud, because a variable is LOCAL until an author widens it — Unreal's
        // "Instance Editable". The override layer is exactly the thing that scope gates, so a test
        // of it that did not set the scope would be testing the default rather than the feature.
        walk.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable
                .VariableScope.EXPOSED);

        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        net.minecraft.nbt.ListTag exposed =
                com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                        .write(blueprint.variables());
        assertEq(helper, "the blueprint exposes its Clip variable to whoever holds it",
                1, exposed.size());

        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintLibrary("bp", ir, exposed))
                .editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();

        assertEq(helper, "the blueprint's exposed variable reached the component",
                1, component.exposedVariables().size());
        component.setVariable("Walk", "b");
        assertEq(helper, "and the component remembers what it was set to",
                "b", component.variableOverride("Walk"));

        AnimGraphInstance inst = component.instance();
        assertTrue(helper, "the graph built", inst != null);
        int lane = inst.refIndex("Walk");
        assertTrue(helper, "the Clip variable has a reference lane index", lane >= 0);
        assertEq(helper, "and the override is IN the lane the graph reads",
                "b", inst.getRef(lane));
        helper.succeed();
    }

    /**
     * <b>A node dragged out of the blackboard reads the variable's real value</b> — design doc 39
     * §4.8 / V5, and the assertion the whole seed/harvest exists for.
     *
     * <p>⚠️ <b>4.25 is chosen, and 0 is the failure.</b> LDLib2's {@code VariableNodeModel} reads
     * KilaGraph's {@code VariableStore}; an ABP variable lives in the {@code AnimGraphInstance}'s
     * float block. Before the store was seeded from the block, such a node missed every value,
     * fell back to the declaration's default and read <b>that same number for ever</b> — so a test
     * whose variable happened to default to what it was set to would pass while proving nothing.
     * The default here is 0 and the value is 4.25 precisely so the two cannot be confused.
     *
     * <p>The Event Graph refused to create these nodes at all rather than ship that. This is what
     * lifting the refusal has to be worth.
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
        assertTrue(helper, "the graph no longer refuses to make one",
                event.canCreateVariableNode(speed, event));

        NodeModel get = event.createVariableNode(speed, new Vector2f(-300, 0), null, null);
        assertTrue(helper, "the blackboard's own node was created", get != null);
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(0, 0));
        ESGameTestHelpers.setOption(set, "var", "Echo");
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        ESGameTestHelpers.wire(event, get, "main", set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");

        AnimGraphInstance instance = runWith(helper, blueprint, inst ->
                inst.setFloat(inst.paramIndex("Speed"), 4.25f));
        assertEq(helper, "the blackboard node read the block, not the declaration's default",
                4.25f, instance.getParam(instance.paramIndex("Echo")), EPS);
        helper.succeed();
    }

    /**
     * <b>A blackboard node sees a write made earlier in the same run</b> — the other half of V5.
     *
     * <p>The seed happens once, before the run. So a value ES's own {@code Set Variable} writes
     * <i>during</i> the run is not in the store unless something republishes it — and a blackboard
     * node reading it afterwards would hand on the value from before the statement above it ran.
     * That is the ordering guarantee the Event Graph already makes for its own {@code Get} nodes;
     * it has to hold across families or "the statement above me ran" stops being true depending on
     * which panel the author dragged from.
     *
     * <p>⚠️ 1 → 6 → 6, not 1 → 6 → 1. The variable starts at 1 so the failure has a distinct value
     * rather than a zero that could come from anywhere.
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
        NodeModel setSource = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-300, 0));
        ESGameTestHelpers.setOption(setSource, "var", "Source");
        ESGameTestHelpers.setInputConstant(setSource, "value", 6f);
        ESGameTestHelpers.wire(event, entry, "next", setSource, "trigger");

        // 2. then the BLACKBOARD's own getter reads it, and ES's Set stores what it saw
        NodeModel blackboardGet = event.createVariableNode(source, new Vector2f(0, 0), null, null);
        assertTrue(helper, "the blackboard's node was created", blackboardGet != null);
        NodeModel setEcho = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(300, 0));
        ESGameTestHelpers.setOption(setEcho, "var", "Echo");
        ESGameTestHelpers.wire(event, blackboardGet, "main", setEcho, "value");
        ESGameTestHelpers.wire(event, setSource, "next", setEcho, "trigger");

        AnimGraphInstance instance = runWith(helper, blueprint, inst ->
                inst.setFloat(inst.paramIndex("Source"), 1f));
        assertEq(helper, "the statement above it ran, and the blackboard node saw that",
                6f, instance.getParam(instance.paramIndex("Echo")), EPS);
        helper.succeed();
    }

    /**
     * Installs a blueprint, lets a caller set values on the fresh instance, runs one update.
     *
     * @param prime runs after the graph is built and before the Event Graph has ever run, which is
     *              where a value the graph is supposed to READ has to be put
     */
    private static AnimGraphInstance runWith(GameTestHelper helper, AnimationBlueprint blueprint,
                                             java.util.function.Consumer<AnimGraphInstance> prime) {
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel
                .serializeNBT(Platform.getFrozenRegistry());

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
     * <b>A dedicated server can read the Replicate ticks off a blueprint file</b> — design doc 39 §7.
     *
     * <p>⚠️⚠️⚠️ The server is the side that decides what goes on the wire, and it was the one side
     * that could not answer the question. {@code ServerPrefabAssets} deliberately returns null for
     * the pose graph and the Event Graph — a server draws nothing — and this segment was left to
     * fall through the same way, so every blueprint replicated <b>nothing</b> outside the editor.
     *
     * <p>⚠️ Through a real file and the real resolver, because everything cheaper misses it: the
     * component-level test above hands the projection over directly, and the editor's own bridge
     * has always implemented this. What was missing was a reader that works where no editor class
     * can be loaded.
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
        java.io.File file = new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "entitystudio/gametest/ServerReplicateProbe.es_abp.nbt");
        assertTrue(helper, "the asset was written", com.lowdragmc.entitystudio.runtime.asset
                .AssetFile.write(file, com.lowdragmc.entitystudio.runtime.animation
                        .ExposedVariables.ASSET_TYPE, data));
        String ref = com.lowdragmc.entitystudio.runtime.asset.AssetFile.refFor(file);
        assertTrue(helper, "and it has a reference under the assets directory", ref != null);

        var server = new com.lowdragmc.entitystudio.runtime.prefab.ServerPrefabAssets();
        var exposed = server.blueprintExposedVariables(ref);
        assertTrue(helper, "the server found the projection", exposed != null);
        var names = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                .replicatedNames(exposed);
        assertTrue(helper, "and read Armed out of it", names.contains("Armed"));
        assertTrue(helper, "and only Armed", names.size() == 1);
        file.delete();
        helper.succeed();
    }

    /**
     * <b>A component takes its replicate set from the blueprint ASSET, with no overrides and no
     * graph</b> — design doc 39 §7.
     *
     * <p>⚠️⚠️⚠️ This is the half nothing covered, and it is the half a server is. Reading the
     * projection used to happen in one place only — {@code applyVariableOverrides} — which returns
     * early for a component that overrides nothing and is not reached at all on a side that builds
     * no graph instance. A server is both. The gap was invisible while an untold context fell back
     * to "every number goes"; the moment that fallback was removed for being history-dependent, a
     * server ticked the box and sent nothing.
     *
     * <p>Only a second client can witness it in a running game — {@code es_mp_sword} waits ten
     * seconds for a blade that is out on everybody else's screen — so the gate is asserted here,
     * where it costs twenty seconds instead of four minutes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComponentTakesItsReplicateSetFromTheAsset(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var armed = blueprint.addVariable(VarType.BOOL);
        blueprint.renameVariable(armed, "Armed");
        assertTrue(helper, "the tick was accepted", blueprint.setReplicated(armed, true));
        // ⚠️ Left LOCAL on purpose: this is the sword's shape. Nothing outside the graph sets Armed,
        // so it is nobody's to override — and it still has to reach the other client.
        var quiet = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(quiet, "Speed");

        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        net.minecraft.nbt.ListTag exposed =
                com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                        .write(blueprint.variables());

        ESObject root = new ESObject();
        PrefabInstance.in(ESGameTestHelpers.blueprintLibrary("bp", ir, exposed))
                .editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setBlueprintRef("bp");
        component.setSkeletonRef("s");
        root.addComponent(component);
        component.resolveNow();

        // nobody called setVariable, so applyVariableOverrides returns early — the set still has to
        // be there, which is the whole point
        assertTrue(helper, "no override was authored",
                component.overriddenVariables().isEmpty());

        component.animContext().setBool("Armed", true).setFloat("Speed", 7f);
        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        component.animContext().write(wire);
        var got = new com.lowdragmc.entitystudio.runtime.animation.AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));

        assertTrue(helper, "the ticked one is on the wire", got.getBool("Armed", false));
        assertTrue(helper, "and the unticked one is not",
                Math.abs(got.getFloat("Speed", -1f) + 1f) < 1e-6f);
        helper.succeed();
    }

    /**
     * <b>The replicate tick lives on the declaration and survives a reload</b> — design doc 39 §7.2.
     *
     * <p>⚠️ This is the assertion the whole LDLib2 fix exists for. {@code GraphModel} honoured
     * {@code getVariableDeclarationModelType()} when a variable was <i>created</i> and hard-coded
     * the base class when one was <i>read back</i>, so before {@code 2.2.41.1} the second half of
     * this test failed while the first half passed — a flag an author ticked, saw ticked, saved,
     * and lost, with nothing logged.
     *
     * <p>The rename is here for the same reason: the tick used to be a name-keyed set that had to
     * be re-keyed by hand, so a variable renamed after ticking quietly stopped being sent.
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
        assertTrue(helper, "the tick followed the rename",
                blueprint.isReplicated(blueprint.variable("GroundSpeed")));

        // and the half that needed the LDLib2 fix: through the graph model's own round trip
        CompoundTag saved = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        AnimationBlueprint loaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(saved);
        var reloaded = loaded.variable("GroundSpeed");
        assertTrue(helper, "the variable came back", reloaded != null);
        assertTrue(helper, "still ticked", loaded.isReplicated(reloaded));

        // an untouched variable is not ticked — the flag is a value, not a default
        var other = loaded.addVariable(VarType.FLOAT);
        assertTrue(helper, "a fresh variable replicates nothing until asked",
                !loaded.isReplicated(other));
        helper.succeed();
    }

    /**
     * <b>An asset reference survives the wire</b> — design doc 39 §7, wire tag 4.
     *
     * <p>⚠️ A GameTest because the encoder is LDLib2's, and {@code AccessorRegistries.init()} scans
     * {@code ModList} — so in a bare JVM this would fail for want of a registry rather than for
     * want of the feature.
     *
     * <p>This is the tag that makes the tick honest for a Clip variable. Before it, the editor
     * offered "replicate" for one and {@code AnimContext} dropped it on the floor: a checkbox that
     * read like a feature, which is the exact failure the tick's own javadoc warns about.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedAssetReferenceSurvivesTheWire(GameTestHelper helper) {
        VarType clip = EsVarTypes.of(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles
                .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP));
        var sent = new com.lowdragmc.entitystudio.runtime.animation.AnimContext();
        sent.set("Walk", com.lowdragmc.entitystudio.runtime.animation.AnimContext.Value
                .ofObject(clip, "file(walk.es_animation.nbt)"));
        sent.setFloat("Speed", 2f);
        sent.setReplicated(java.util.Set.of("Walk", "Speed"));

        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        var got = new com.lowdragmc.entitystudio.runtime.animation.AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));

        var value = got.get("Walk");
        assertTrue(helper, "the clip reference arrived at all", value != null);
        assertEq(helper, "and it is the path the author picked",
                "file(walk.es_animation.nbt)", value.object());
        assertEq(helper, "the numeric half is unaffected", 2f, got.getFloat("Speed", -1f), EPS);
        helper.succeed();
    }

    /**
     * <b>Which variables may be ticked "replicate"</b> — design doc 39 §7.
     *
     * <p>⚠️ A GameTest rather than a unit test, and that is the point of it: the rule's second arm
     * asks {@code AccessorRegistries}, whose {@code init()} scans {@code ModList} and cannot run
     * outside a launched game. In a bare JVM every non-numeric type answers "not replicable", so
     * the assertion below would pass because nothing is registered rather than because the answer
     * is right — which is the shape of a test that guards nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyAnEncodableTypeMayBeReplicated(GameTestHelper helper) {
        assertTrue(helper, "a float, which never meets a codec at all",
                EsVarTypes.canReplicate(EsVarTypes.handleFor(float.class)));
        assertTrue(helper, "a String — which is what every asset reference is",
                EsVarTypes.canReplicate(EsVarTypes.handleFor(String.class)));
        assertTrue(helper, "and so a Clip variable can be replicated",
                EsVarTypes.canReplicate(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles
                        .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP)));

        assertTrue(helper, "but a live mover cannot — there is nothing to hand the other side",
                !EsVarTypes.canReplicate(EsVarTypes.handleFor(MovementView.class)));
        helper.succeed();
    }

    /**
     * <b>"Which clip does this play" is declarable as a variable</b> — design doc 39 §6, the
     * precondition for overriding it on a component.
     *
     * <p>An asset handle's value is the library path, a plain {@code String}, so it lands in the
     * reference lane by the same arithmetic as anything else that is not a bundle of numbers — and
     * it arrives with that library's picker already attached ({@code EsAssetTypeHandles}), which is
     * the row an author edits.
     *
     * <p>⚠️ The <b>offered</b> assertion is the load-bearing one. The type works either way; what
     * decides whether an author can ever declare one is whether the blackboard's picker lists it,
     * and that list is a different method from the one that types pins.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipIsADeclarableVariableType(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        TypeHandle clip = com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP);

        assertTrue(helper, "the blackboard's type picker offers a Clip",
                blueprint.eventGraph().graphModel.getVariableSupportTypes().contains(clip));

        blueprint.renameVariable(blueprint.addVariable(clip), "Walk");
        VarType type = AnimationBlueprint.typeOf(blueprint.variable("Walk"));
        assertTrue(helper, "and a Clip variable lands in the reference lane", type.isReference());
        assertEq(helper, "taking no slot in the float block", 0, type.width());

        var baked = AnimGraphIRCodec.read(AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint)));
        assertEq(helper, "it survives the bake as the same type", type,
                baked.variables().getFirst().type());
        helper.succeed();
    }

    /**
     * <b>An object an author picked for a blueprint's variable is what the graph of every entity
     * built from the prefab reads</b> — its own copy of that object.
     *
     * <p>⚠️ It was what none of them read. The override names the object by uuid; instantiating used
     * to give every copy new uuids and leave each component to rewrite its own references afterwards.
     * The Script did; the Animation Blueprint, holding the same kind of override, never did — so on
     * every entity in the world the override named the template's object and the graph read nothing,
     * while the editor, whose document is not a copy, looked perfect. Copies keep their ids now
     * (doc 42 §2.5). This goes through the library's real instantiate path, so it catches either half
     * coming back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectOverrideReachesTheGraphOfEveryInstance(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var target = blueprint.addVariable(com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles.OBJECT);
        blueprint.renameVariable(target, "Target");
        target.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        net.minecraft.nbt.ListTag exposed =
                com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.write(blueprint.variables());

        // the template, authored the way the editor authors it: on a live tree
        net.minecraft.resources.ResourceLocation id =
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("estest", "abp_object_override");
        ESObject template = new ESObject("root");
        ESObject hand = new ESObject("hand");
        template.addChild(hand);
        // ⚠️ A blueprint name of its own: a binding is cached under (blueprint, skeleton) and shared,
        // and the other tests here call theirs "bp" — whose one reference lane is named "Walk"
        String blueprintRef = "bp_object_override";
        var library = withTemplate(ESGameTestHelpers.blueprintLibrary(blueprintRef, ir, exposed), id, template);
        AnimationBlueprintComponent authored = new AnimationBlueprintComponent();
        authored.setBlueprintRef(blueprintRef);
        authored.setSkeletonRef("s");
        template.addComponent(authored);
        PrefabInstance.in(library).editor(true).adopt(template);
        authored.resolveNow();
        AnimGraphInstance authoredGraph = authored.instance();
        assertTrue(helper, "the template's graph built", authoredGraph != null);
        assertTrue(helper, "and has a reference lane for the variable (IR variables "
                        + AnimGraphIRCodec.read(ir).variables() + ", refs " + authoredGraph.refCount() + ")",
                authoredGraph.refIndex("Target") >= 0);
        authored.setVariable("Target", hand);
        assertTrue(helper, "the author's pick is kept as a reference: " + authored.variableOverride("Target"),
                authored.variableOverride("Target") instanceof com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef);
        assertTrue(helper, "and the template's own graph reads it",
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
        assertTrue(helper, "the copy's graph reads the copy's own hand — not the template's, not nothing: "
                        + graph.getRef(lane),
                graph.getRef(lane) == copiedHand && copiedHand != hand);
        helper.succeed();
    }

    /** {@code inner}, which also knows one prefab: {@code template} under {@code id}. */
    private static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withTemplate(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner,
            net.minecraft.resources.ResourceLocation id, ESObject template) {
        // ⚠️ every method forwarded, the defaults included: a stub that left one to its default
        // would answer null where the library it wraps has an answer, and the blueprint's exposed
        // variables are exactly such a default
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
                return inner.mesh(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
                return inner.material(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
                return inner.clip(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
                return inner.skeleton(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
                return inner.blendSpace(ref);
            }

            @Override
            public CompoundTag blueprintIr(String ref) {
                return inner.blueprintIr(ref);
            }

            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return inner.blueprintEventGraph(ref);
            }

            @Override
            public net.minecraft.nbt.ListTag blueprintExposedVariables(String ref) {
                return inner.blueprintExposedVariables(ref);
            }

            @Override
            public ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
                return id.equals(ref) ? template : inner.prefabTemplate(ref);
            }

            @Override
            public String displayName(String ref) {
                return inner.displayName(ref);
            }
        };
    }
}
