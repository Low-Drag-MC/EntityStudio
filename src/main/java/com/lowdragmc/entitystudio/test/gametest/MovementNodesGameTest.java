package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>What an Animation Blueprint reads about movement, through the real nodes.</b>
 *
 * <p>These nodes had no test of any kind. They were written, registered, and never once evaluated —
 * which is how a mover authored onto a prefab came to compute a velocity every tick that nothing
 * could read: the only route to a mover went through the <i>entity</i>, and a prefab mounted on a
 * pig is on an entity that has none. Every assertion below would have been available to notice that,
 * and none of them existed.
 *
 * <p>The graph is built, compiled and run exactly as a world entity runs one — a frozen event graph
 * on an instance, updated at the tick rate — because the thing being tested is the resolution the
 * node performs at evaluation time, and a test that called the resolver directly would prove the
 * resolver works while the node still asked something else.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementNodesGameTest {

    private MovementNodesGameTest() {
    }

    private static final float EPS = 1e-4f;

    /**
     * A blueprint whose event graph writes {@code es_get_speed} into a variable called {@code Speed}.
     *
     * <p><b>{@code es_get_owning_movement} → {@code target}, wired.</b> The {@code target} pin has no
     * implicit default: unwired means nothing to read, not "work it out yourself". So the chain these
     * tests are about — the mover on this tree, then the entity's, then an estimate — is reached by
     * asking for it, which is the only way to reach it. Leaving the pin bare would make every
     * assertion below read zero, and would be testing the pin rather than the chain.
     */
    private static AnimationBlueprint speedReadingBlueprint() {
        return speedReadingBlueprint(true);
    }

    /** @param wireTarget false leaves the {@code target} pin bare — see the unwired-target test. */
    private static AnimationBlueprint speedReadingBlueprint(boolean wireTarget) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(pose, SequencePlayerEditorNode.class);
        ESGameTestHelpers.setOption(sequence, "clip", "a");
        ESGameTestHelpers.wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        NodeModel owning = ESGameTestHelpers.addNode(event, EsMovementNodes.GetOwningMovement.class,
                new Vector2f(-660, 0));
        NodeModel speed = ESGameTestHelpers.addNode(event, EsMovementNodes.GetSpeed.class,
                new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Speed");
        if (wireTarget) {
            ESGameTestHelpers.wire(event, owning, "out", speed, "target");
        }
        ESGameTestHelpers.wire(event, speed, "out", set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    private static NodeModel findCustom(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in the graph");
    }

    /** A mover that is not on anything, carrying a velocity somebody set by hand. */
    private static CharacterMovementComponent moverAt(float speed) {
        MovementProfiles.registerDefaults();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setSettings(MovementProfiles.create(MovementProfiles.HUMANOID));
        mover.state().velocity.set(0f, 0f, speed);
        return mover;
    }

    /** Builds the graph on a tree, runs one update, and hands back what it wrote. */
    private static float runOnTree(GameTestHelper helper, ESObject root) {
        return runBlueprintOnTree(helper, root, speedReadingBlueprint());
    }

    /** The same, for a caller that wants to edit the graph before it runs. */
    private static float runBlueprintOnTree(GameTestHelper helper, ESObject root,
                                            AnimationBlueprint blueprint) {
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());

        root.setContext(new PrefabContext(() -> true, true, null,
                ESGameTestHelpers.clipLibrary()));
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);

        component.resolveNow();
        component.advance(1f / 20f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);
        return instance.getParam(instance.paramIndex("Speed"));
    }

    /**
     * <b>A graph reads the mover it was authored beside.</b>
     *
     * <p>The hole this whole change exists to close. There is no entity anywhere in this test — the
     * tree is not on anything — so the only thing that can produce a non-zero speed is the mover
     * sitting next to the blueprint on the same object. Before this, the node's only route to a
     * mover was {@code host.entity().esMovement()}, so the answer was zero and a prefab carrying its
     * own movement component was computing into the void.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsTheMoverItWasAuthoredBeside(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(4.25f));
        assertEq(helper, "the graph read the mover on its own tree", 4.25f,
                runOnTree(helper, root), EPS);
        helper.succeed();
    }

    /** And it finds one on an ancestor, not only on its own object — Unity's GetComponentInParent. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphFindsAMoverOnAnAncestor(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(2.5f));
        ESObject child = new ESObject();
        child.setParent(root, false);
        assertEq(helper, "a mover above the graph counts", 2.5f, runOnTree(helper, child), EPS);
        helper.succeed();
    }

    /** With no mover anywhere on the tree and no entity, the honest answer is zero. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNoMoverAnywhereItReadsZero(GameTestHelper helper) {
        assertEq(helper, "nothing to read", 0f, runOnTree(helper, new ESObject()), EPS);
        helper.succeed();
    }

    /**
     * <b>An unwired {@code target} reads nothing, even with a mover right there.</b>
     *
     * <p>The pin has no implicit default (design doc 14 §7.4). It used to fall back to the owning
     * mover, which read well until a reference variable could feed the pin: the fallback fires on a
     * {@code null} too, so "read my mount" became "read myself" the moment the mount was gone — a
     * different real object, plausible numbers, no error.
     *
     * <p>The mover on the tree is deliberately non-zero, so this fails loudly if the default ever
     * comes back: it would read 3.75 instead of 0.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnwiredTargetReadsNothingRatherThanTheOwningMover(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(3.75f));

        // the pin left bare — the case every graph written before this rule is in, and the one
        // whose answer changed
        assertEq(helper, "an unwired target is not a request to guess", 0f,
                runBlueprintOnTree(helper, root, speedReadingBlueprint(false)), EPS);
        helper.succeed();
    }

    /**
     * The entity's own mover, when the tree has none — which is the {@code StudioEntity} case.
     *
     * <p>Driven through the real component chain rather than by setting the host by hand: the claim
     * is that a graph drawn on an entity reads that entity's movement without anybody wiring
     * anything, and setting the host directly would be assuming the half that has to be proved.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphOnAnEntityReadsThatEntitysMover(GameTestHelper helper) {
        MovementProfiles.registerDefaults();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setMovementProfile(MovementProfiles.HUMANOID);
        entity.movement().state().velocity.set(0f, 0f, 3.5f);

        ESObject root = new ESObject();
        AnimationBlueprint blueprint = speedReadingBlueprint();
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        root.setContext(new PrefabContext(() -> true, true, null,
                ESGameTestHelpers.clipLibrary()));
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);
        component.resolveNow();
        component.advance(1f / 20f);

        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);
        // the host is what a renderer or the tree pump sets; the tree itself has no mover
        instance.setHost(new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity));
        component.advance(1f / 20f);

        assertEq(helper, "with nothing on the tree it falls back to the entity", 3.5f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }

    /**
     * The tree's mover wins over the entity's.
     *
     * <p>Two movers, deliberately at different speeds, so "it read one of them" cannot pass by
     * accident. The prefab is the more specific answer: a wing mounted on a pig that carries its own
     * movement component is describing the wing, not the pig.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTreesMoverWinsOverTheEntitys(GameTestHelper helper) {
        MovementProfiles.registerDefaults();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setMovementProfile(MovementProfiles.HUMANOID);
        entity.movement().state().velocity.set(0f, 0f, 9f);

        ESObject root = new ESObject();
        root.addComponent(moverAt(1.25f));

        AnimationBlueprint blueprint = speedReadingBlueprint();
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint));
        CompoundTag event = blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        root.setContext(new PrefabContext(() -> true, true, null,
                ESGameTestHelpers.clipLibrary()));
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);
        component.resolveNow();
        component.advance(1f / 20f);
        component.instance().setHost(
                new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity));
        component.advance(1f / 20f);

        AnimGraphInstance instance = component.instance();
        assertEq(helper, "the mover on the tree is the more specific answer", 1.25f,
                instance.getParam(instance.paramIndex("Speed")), EPS);
        helper.succeed();
    }
}
