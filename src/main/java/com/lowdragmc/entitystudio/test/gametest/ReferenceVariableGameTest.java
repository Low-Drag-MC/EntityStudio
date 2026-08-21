package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariable;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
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
        MovementProfiles.registerDefaults();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setSettings(MovementProfiles.create(MovementProfiles.HUMANOID));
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
        root.setContext(new PrefabContext(() -> true, true, null, ESGameTestHelpers.clipLibrary()));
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
        VarType other = VarType.get("test:gametest_other") != null
                ? VarType.get("test:gametest_other")
                : VarType.register(VarType.reference(
                        "test:gametest_other", "Other", Runnable.class, 0xFF00FF00));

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
     * Dragging a reference variable onto a pose graph gives you <b>nothing</b>, not a Float getter.
     *
     * <p>The getter is chosen by shape — width 3 is a vector, BOOLEAN is a checkbox, everything else
     * is a float — and width zero falls through that chain to "everything else". So the obvious
     * gesture would have produced a node that looks entirely reasonable, wires into a blend alpha,
     * and reads whichever variable happens to be laid out where the reference is not. The compiler
     * refuses that graph, but by then the author has drawn it; refusing the drop is where the answer
     * is cheap. In an Event Graph the same drag has to work, and produce the node that can carry an
     * object rather than the pose graph's float getter.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReferenceCannotBeDroppedIntoAPoseGraph(GameTestHelper helper) {
        AnimGraph pose = new AnimGraph(true);
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(pose);
        AbpVariable mover = blueprint.addVariable(EsVarTypes.MOVEMENT);
        blueprint.renameVariable(mover, "Mount");
        AbpVariable speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, "Speed");

        assertTrue(helper, "a reference has no getter in a pose graph",
                AbpVariableNodes.create(pose.graphModel, mover, new Vector2f(0, 0), false) == null);
        // and the ordinary case is untouched — the refusal must be about the type, not about drops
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
}
