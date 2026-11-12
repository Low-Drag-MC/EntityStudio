package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.IMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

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

    private MovementNodesGameTest() {}

    private static final float EPS = 1e-4f;

    /**
     * A blueprint whose event graph writes {@code Get Ground Speed} into a variable called {@code Speed}.
     *
     * <p><b>{@code Get Owning Movement} → {@code Target}, wired</b> — the only way to the mover the graph animates:
     * the Target has no default (doc 14 §7.4.3), which {@link #anUnwiredTargetReadsNothingRatherThanTheOwningMover}
     * holds.
     */
    private static AnimationBlueprint speedReadingBlueprint() {
        return speedReadingBlueprint(true);
    }

    /** @param wireTarget false leaves the Target pin bare — see the unwired-target test. */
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
        NodeModel owning = GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                "getOwningMovement",
                new Vector2f(-660, 0));
        NodeModel speed =
                GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed", new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Speed");
        if (wireTarget) {
            ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, speed, ScriptTargets.PORT);
        }
        ESGameTestHelpers.wire(event, speed, MemberNodes.RESULT, set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    /**
     * {@link #speedReadingBlueprint} with the Target wired from a mover <b>variable</b> nothing ever set — a rider's
     * "my mount", with no mount.
     */
    private static AnimationBlueprint speedOfAnEmptyVariableBlueprint() {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(pose, SequencePlayerEditorNode.class);
        ESGameTestHelpers.setOption(sequence, "clip", "a");
        ESGameTestHelpers.wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        blueprint.renameVariable(
                blueprint.addVariable(com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.MOVEMENT), "Mount");
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        NodeModel mount = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-660, 0));
        ESGameTestHelpers.setOption(mount, "var", "Mount");
        NodeModel speed =
                GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed", new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Speed");
        ESGameTestHelpers.wire(event, mount, "out", speed, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, speed, MemberNodes.RESULT, set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    /** A blueprint whose event graph writes {@code Has Gameplay Tag(tag, exact)} of the owning mover into {@code Held}. */
    private static AnimationBlueprint tagReadingBlueprint(String tag, boolean exact) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(pose, SequencePlayerEditorNode.class);
        ESGameTestHelpers.setOption(sequence, "clip", "a");
        ESGameTestHelpers.wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Held");

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        NodeModel owning = GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                "getOwningMovement",
                new Vector2f(-660, 0));
        NodeModel has =
                GraphAuthoring.addFunction(event, MovementComponent.class, "hasGameplayTag", new Vector2f(-400, 0));
        ESGameTestHelpers.setInputConstant(has, "tagToFind", tag);
        ESGameTestHelpers.setInputConstant(has, "exactMatch", exact);
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Held");
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, has, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, has, MemberNodes.RESULT, set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }

    static NodeModel findCustom(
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

    /**
     * A mover carrying a velocity somebody set by hand, with a body that goes nowhere.
     *
     * <p>⚠️ <b>The body is not decoration.</b> A mover that has never found anything to move answers
     * false to {@link com.lowdragmc.entitystudio.runtime.movement.MovementView#hasBody()} and the
     * graph declines to read it — because an unticked mover reports its table's <i>starting</i> mode
     * ({@code es:falling}) and a floor it has never stood on, which is a complete and entirely wrong
     * description of a character standing still. The tests below are about <b>which</b> mover the
     * graph resolves; giving the scaffolding a body leaves every one of those claims exactly as it
     * was, and the tree's own host is still null, which is the property they are actually about.
     */
    static CharacterMovementComponent moverAt(float speed) {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setTarget(new StationaryBody());
        mover.state().velocity.set(0f, 0f, speed);
        return mover;
    }

    /**
     * Something to be the mover's body, which does nothing and goes nowhere.
     *
     * <p>Deliberately not an entity: {@code IMovementTarget}'s own javadoc says the interface exists
     * so a mover's output has somewhere to land that is not necessarily one — "the editor previews a
     * prefab with no entity anywhere". This is that case, with the sweep refusing every displacement
     * so a mover holding one cannot drift while a test is looking away.
     */
    private static final class StationaryBody implements IMovementTarget {

        @Override
        public void sweep(org.joml.Vector3f delta, SweepResult out) {
            out.reset();
        }

        @Override
        public double x() {
            return 0;
        }

        @Override
        public double y() {
            return 0;
        }

        @Override
        public double z() {
            return 0;
        }

        @Override
        public float yaw() {
            return 0f;
        }

        @Override
        public float pitch() {
            return 0f;
        }

        @Override
        public void setLookRotation(float yaw, float pitch) {}

        @Override
        public void teleportTo(double x, double y, double z) {}
    }

    /** Builds the graph on a tree with no host entity, runs one update, and hands back what it wrote. */
    private static float runOnTree(GameTestHelper helper, ESObject root) {
        return runOnTree(helper, root, null);
    }

    /**
     * The same on a tree that <b>is</b> running on an entity.
     *
     * <p>Worth being able to say, because "the graph reads its own tree's mover" and "the graph reads
     * whatever mover it can find" are indistinguishable on a tree with no host. Half the tests here
     * exist to tell those two apart.
     */
    private static float runOnTree(
            GameTestHelper helper,
            ESObject root,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity host) {
        return runBlueprintOnTree(helper, root, speedReadingBlueprint(), host);
    }

    /** The same, for a caller that wants to edit the graph before it runs. */
    private static float runBlueprintOnTree(GameTestHelper helper, ESObject root, AnimationBlueprint blueprint) {
        return runBlueprintOnTree(helper, root, blueprint, null);
    }

    private static float runBlueprintOnTree(
            GameTestHelper helper,
            ESObject root,
            AnimationBlueprint blueprint,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity host) {
        return runBlueprintOnTree(helper, root, blueprint, host, "Speed");
    }

    /** @param variable which of the blueprint's variables to hand back — the graph's answer. */
    private static float runBlueprintOnTree(
            GameTestHelper helper,
            ESObject root,
            AnimationBlueprint blueprint,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity host,
            String variable) {
        AnimationBlueprintComponent component = installOnTree(root, blueprint, host);
        component.advance(1f / 20f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "the graph built", instance != null);
        return instance.getParam(instance.paramIndex(variable));
    }

    /** The blueprint as a component on {@code root}'s tree, resolved and not yet run. */
    static AnimationBlueprintComponent installOnTree(
            ESObject root,
            AnimationBlueprint blueprint,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity host) {
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint));
        CompoundTag event =
                blueprint.eventGraph().graphModel.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());

        PrefabInstance.in(ESGameTestHelpers.clipLibrary())
                .editor(true)
                .host(host)
                .adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> event);
        root.addComponent(component);

        component.resolveNow();
        return component;
    }

    /**
     * <b>A graph reads the mover it was authored beside.</b>
     *
     * <p>The hole this whole change exists to close. The tree is not running on anything — its
     * the tree's host is null — so the only thing that can produce a non-zero speed is the
     * mover sitting next to the blueprint on the same object. Before this, the node's only route to a
     * mover was {@code host.entity().esMovement()}, so the answer was zero and a prefab carrying its
     * own movement component was computing into the void.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsTheMoverItWasAuthoredBeside(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(4.25f));
        assertEq(helper, "the graph read the mover on its own tree", 4.25f, runOnTree(helper, root), EPS);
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

    /**
     * <b>And past the top of a nested prefab</b> (doc 42 §7.1): a graph inside a nested model reads
     * the mover of the character the model is nested in — the composition nesting is for, a
     * character that owns the mover with its model nested inside. The search used to stop at the
     * model's top, and the graph read nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphInANestedModelFindsTheCharactersMover(GameTestHelper helper) {
        ESObject character = new ESObject("character");
        character.addComponent(moverAt(3.5f));
        ESObject model = PrefabUtility.instantiatePrefab(
                character,
                ResourceLocation.fromNamespaceAndPath("estest", "movement_nested_model"),
                ref -> new ESObject("model"));
        assertTrue(
                helper,
                "the model was placed as a nested prefab",
                model != null && PrefabUtility.isPartOfPrefabInstance(model));
        assertEq(helper, "a graph inside it reads the character's mover", 3.5f, runOnTree(helper, model), EPS);
        helper.succeed();
    }

    /**
     * <b>A mover with no body is not something the graph reads.</b>
     *
     * <p>The bug this rule exists for, reported from the editor: open a character prefab, press Play
     * Scene, and the character sits in its airborne state for ever. Nothing was wrong with the state
     * machine, the blend spaces or the clips. The prefab's mover <i>was</i> found — it is right there
     * on the tree — and it was reporting, quite consistently, that the body was falling and not on
     * the ground. It had simply never ticked, because there is no entity in the editor, so what the
     * graph was reading were the values a fresh {@code CharacterMovementComponent} is constructed
     * with.
     *
     * <p><b>"Is there a mover" was the wrong question.</b> The right one is "is there a mover about
     * something", and the answer is whether {@code Get Owning Movement} hands back a mover — what a
     * graph's Not Null (Unreal's Is Valid) stops writing its variables on when there is nothing behind them, and which
     * was answering yes.
     *
     * <p>The velocity is set deliberately: this reads 4.25 rather than 0 the day the check is lost.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverWithNoBodyIsNotSomethingTheGraphReads(GameTestHelper helper) {
        CharacterMovementComponent bodyless = new CharacterMovementComponent();
        bodyless.state().velocity.set(0f, 0f, 4.25f);
        ESObject root = new ESObject();
        root.addComponent(bodyless);

        assertTrue(helper, "and it says so itself", !bodyless.hasBody());
        assertEq(helper, "a mover with nothing to move is nothing to read", 0f, runOnTree(helper, root), EPS);
        helper.succeed();
    }

    /**
     * <b>And what it would have said, which is the reason the rule is worth having.</b>
     *
     * <p>An unticked mover is not silent and it is not obviously broken — it is <i>plausible</i>.
     * This is the editor's own shape: a tree whose host is null, ticked
     * every tick because the viewport's transport is playing. The tick fills in the table's starting
     * mode — {@code es:falling}, "start airborne; the first tick finds the floor" — and then returns
     * without simulating anything, because there is no body. The legged state that would report a
     * floor is never allocated, so there is no floor either.
     *
     * <p>Both are honest answers to "what were you constructed as" and both are wrong answers to
     * "what is this character doing". Asserted rather than described, so the day either changes,
     * whoever changes it sees why they mattered.
     *
     * <p>⚠️ The mode is filled by the <i>tick</i>, not by construction: a component straight out of
     * {@code new} reports {@code MovementModes.NONE}. It was worth finding out, because it means the
     * trap needs the editor to be <b>playing</b> to spring — which is exactly when it was reported.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUntickedMoverOnAHostlessTreeDescribesAFallingBody(GameTestHelper helper) {
        ESObject root = new ESObject();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        root.addComponent(mover);
        PrefabInstance tree =
                PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);

        tree.updateTick(); // what the editor's Play Scene does, and all it does

        assertEq(
                helper,
                "its table's starting mode, which is airborne",
                com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING,
                mover.modeId());
        assertTrue(helper, "and no floor, because it has never stood on one", !mover.isGrounded());
        assertTrue(helper, "which is exactly what nothing should be reading", !mover.hasBody());
        helper.succeed();
    }

    /**
     * The other side of the same question: on a real entity there <b>is</b> a body.
     *
     * <p>A mover finds it at its first tick — that is when a prefab tree learns which entity it is
     * running on. Both halves in one test because either alone is satisfied by a method that always
     * returns the same thing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverOnARealEntityHasABodyAndOneInTheEditorDoesNot(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        CharacterMovementComponent onAnEntity = MoverPrefabs.give(entity);
        ESGameTestHelpers.tick(entity);

        ESObject hostless = new ESObject();
        CharacterMovementComponent inTheEditor = new CharacterMovementComponent();
        hostless.addComponent(inTheEditor);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary())
                .editor(true)
                .adopt(hostless)
                .updateTick();

        assertTrue(helper, "a mover on an entity has a body", onAnEntity.hasBody());
        assertTrue(helper, "and one the editor is previewing does not", !inTheEditor.hasBody());
        helper.succeed();
    }

    /**
     * <b>An animation graph asks the mover for a tag</b> — the question Unreal's own
     * {@code ABP_MannyExtended} asks for the crouch. Loosely a parent is found, exactly it is not,
     * and a tag the body does not hold is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphAsksTheMoverForATag(GameTestHelper helper) {
        assertEq(
                helper,
                "a falling body holds mover.is_falling",
                1f,
                heldByAFallingBody(helper, "mover.is_falling", true),
                EPS);
        assertEq(helper, "and, loosely, its parent", 1f, heldByAFallingBody(helper, "mover", false), EPS);
        assertEq(helper, "but not exactly", 0f, heldByAFallingBody(helper, "mover", true), EPS);
        assertEq(
                helper, "nor a tag it does not hold", 0f, heldByAFallingBody(helper, "mover.is_on_ground", false), EPS);
        helper.succeed();
    }

    /** What the graph answers for {@code tag}, beside a mover in the falling mode. */
    private static float heldByAFallingBody(GameTestHelper helper, String tag, boolean exact) {
        ESObject root = new ESObject();
        CharacterMovementComponent mover = moverAt(0f);
        mover.state().modeId = com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING;
        root.addComponent(mover);
        return runBlueprintOnTree(helper, root, tagReadingBlueprint(tag, exact), null, "Held");
    }

    /** With no mover anywhere on the tree and no entity, the honest answer is zero. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNoMoverAnywhereItReadsZero(GameTestHelper helper) {
        assertEq(helper, "nothing to read", 0f, runOnTree(helper, new ESObject()), EPS);
        helper.succeed();
    }

    /**
     * <b>An unwired Target reads nothing, even with a mover right there</b> — the pin has no default (doc 14 §7.4.3,
     * the user's ruling), as Unreal's Target on a {@code UMoverComponent} function in an Animation Blueprint has no
     * self to fall back on. The mover on the tree is deliberately non-zero, so this fails loudly if a default comes
     * back: it would read 3.75 instead of 0.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnwiredTargetReadsNothingRatherThanTheOwningMover(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(3.75f));
        assertEq(
                helper,
                "an unwired target is not a request to guess",
                0f,
                runBlueprintOnTree(helper, root, speedReadingBlueprint(false)),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A Target wired to nothing reads nothing, even with a mover right there</b> — the hazard the "no default"
     * rule was made for (design doc 14 §7.4.3): a fallback that fires on a {@code null} turns "read my mount" into
     * "read myself" the moment the mount is gone, a different real object with plausible numbers. Here a rider's
     * Mount variable is empty and the mover on the tree is deliberately non-zero, so a fallback would read 3.75.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTargetWiredToNothingReadsNothingRatherThanTheOwningMover(GameTestHelper helper) {
        ESObject root = new ESObject();
        root.addComponent(moverAt(3.75f));
        assertEq(
                helper,
                "an empty mount is not a request to read myself",
                0f,
                runBlueprintOnTree(helper, root, speedOfAnEmptyVariableBlueprint()),
                EPS);
        helper.succeed();
    }

    /**
     * <b>The entity's mover is not a second route in.</b>
     *
     * <p>The graph's tree has no mover; the entity the tree is running on has one, moving at 3.5.
     * The honest answer is zero, and the reason is worth more than the assertion: it used to answer
     * 3.5. The node resolved in three steps — this tree, then the host entity, then a velocity
     * differenced out of where the entity was observed to be — and every step after the first is a
     * <i>different object</i> answering a question that named this one. A prefab whose mover failed
     * to load, or that never had one, read plausible numbers from its host and looked like a working
     * graph. Nothing threw, nothing logged, and which mover was being read depended on what happened
     * to be attached.
     *
     * <p>The entity is deliberately moving at a speed nothing else here produces, so the day the
     * fallback comes back this reads 3.5 instead of 0.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHostEntitysMoverIsNotASecondRouteIn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        entity.movement().state().velocity.set(0f, 0f, 3.5f);

        assertEq(
                helper,
                "a tree with no mover reads nothing, host or no host",
                0f,
                runOnTree(helper, new ESObject(), entity),
                EPS);
        helper.succeed();
    }

    /**
     * The mover on the graph's own tree is the answer, and the entity's is not consulted at all.
     *
     * <p>Two movers, deliberately at different speeds, so "it read one of them" cannot pass by
     * accident. This is the same shape as the test above and the positive half of it: a wing mounted
     * on a pig that carries its own movement component is describing the wing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphReadsItsOwnTreesMoverAndNotItsHosts(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        entity.movement().state().velocity.set(0f, 0f, 9f);

        ESObject root = new ESObject();
        root.addComponent(moverAt(1.25f));
        assertEq(helper, "the mover on the tree is the only answer", 1.25f, runOnTree(helper, root, entity), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The controller's lock and aim functions are in the menu a script graph offers</b> — in a character's
     * script and in an ability's alike.
     *
     * <p>⚠️⚠️⚠️ This is the assertion this project learned to write the expensive way. {@code Is
     * Finished} compiled, was documented, had a passing unit test built on hand-written IR — and
     * <b>no author could place it</b>, because its {@code graphTypes} named a graph type the
     * movement editor does not use. A node's behaviour and a node's reachability are two different
     * properties, and only the menu's list answers the second.
     *
     * <p>The behaviour is held elsewhere: {@code InputLockTest} for the counting, {@code MovementGameTest} for a
     * locked body not walking, {@code ControllerScriptGameTest} for the functions from a graph.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theInputLockFunctionsCanActuallyBePlaced(GameTestHelper helper) {
        for (Class<?> graphType : java.util.List.of(
                com.lowdragmc.entitystudio.runtime.script.EsScriptGraph.class,
                com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph.class)) {
            java.util.List<com.lowdragmc.entitystudio.runtime.script.member.Member> offered =
                    new java.util.ArrayList<>();
            com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.byCategory(graphType)
                    .values()
                    .forEach(offered::addAll);
            var controller = com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.of(
                    com.lowdragmc.entitystudio.runtime.control.ControllerComponent.class);
            // ⚠️ the aim among them: they reach the view from a graph that is not an input handler, the whole of
            // what makes a cutscene or an ability able to aim a camera
            for (String name : java.util.List.of(
                    "setIgnoreMoveInput",
                    "setIgnoreLookInput",
                    "resetIgnoreInputFlags",
                    "clientIgnoreMoveInput",
                    "clientIgnoreLookInput",
                    "clientResetIgnoreInputFlags",
                    "setControlRotation",
                    "getControlRotation")) {
                var function = controller.function(name);
                assertTrue(
                        helper,
                        name + " is offered in " + graphType.getSimpleName(),
                        function != null && offered.contains(function));
            }
            // ⚠️ and what makes "this attack may be steered, that one may not" expressible at all — without it the
            // setting is authoring-time only and there is no per-montage answer
            var settings = com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.of(
                    com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings.class);
            var turn = settings.property("allowTurnDuringRootMotion");
            assertTrue(
                    helper,
                    "and Set Allow Turn During Root Motion in " + graphType.getSimpleName(),
                    turn != null && !turn.readOnly() && offered.contains(turn));
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ Calculate Direction

    /**
     * <b>Which way the body is travelling, relative to the way it faces</b> — Unreal's
     * {@code UKismetAnimationLibrary::CalculateDirection}, and the number Orientation Warping is
     * driven by.
     *
     * <p>⚠️⚠️ <b>The sign is the whole test.</b> The magnitude is 90 whichever side the character
     * strafes to, so an implementation with its sign inverted produces a character whose legs point
     * at the far side of its travel and every reading taken with an absolute value agrees with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void travelToTheBodysRightIsPositiveAndToItsLeftIsNegative(GameTestHelper helper) {
        // facing +Z (yaw 0) — Orientation.forward's own convention — the body's right is −X
        assertEq(helper, "travelling right reads +90", 90f, directionOf(helper, -4f, 0f, 0f), 0.5f);
        assertEq(helper, "travelling left reads −90", -90f, directionOf(helper, 4f, 0f, 0f), 0.5f);
        assertEq(helper, "travelling forward reads 0", 0f, directionOf(helper, 0f, 4f, 0f), 0.5f);
        assertTrue(
                helper,
                "and travelling backwards reads a half turn either way",
                Math.abs(Math.abs(directionOf(helper, 0f, -4f, 0f)) - 180f) < 0.5f);
        helper.succeed();
    }

    /**
     * And it is measured off the <b>body's</b> facing, not the world's — the difference between a
     * blend space that strafes and one that plays the same walk whichever way the character has
     * turned. A node that dropped the yaw would read 0 here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDirectionIsMeasuredOffTheBodysOwnFacing(GameTestHelper helper) {
        // the body faces −X (yaw 90) while travelling +Z, which is 90° to its left
        assertEq(
                helper,
                "the same world travel reads differently once the body has turned",
                -90f,
                directionOf(helper, 0f, 4f, 90f),
                0.5f);
        helper.succeed();
    }

    /**
     * ⚠️ Zero while standing, not "whatever it was last frame". A body with no velocity has no
     * direction, and holding the last one leaves a character's legs turned after it has stopped.
     * Unreal returns 0 here too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void astandingBodyHasNoDirectionRatherThanItsLastOne(GameTestHelper helper) {
        assertEq(helper, "a body going nowhere reads 0", 0f, directionOf(helper, 0f, 0f, 135f), EPS);
        helper.succeed();
    }

    /**
     * <b>And the last millimetre of momentum is nothing too</b> — the {@code deadZone} pin, reached
     * through a real graph rather than by calling the arithmetic with the number by hand.
     *
     * <p>⚠️⚠️⚠️ <b>This is the only test that can see the pin at all.</b> The test above it drives a
     * velocity of exactly zero, so it answers 0 down the {@code == 0} branch whatever the dead zone
     * is, and {@code CalculateDirectionTest} passes {@code 0.01f} straight to the static helper —
     * which is a number the graph would only send if the pin actually carried it. It did not: an
     * unwired primitive pin arrives as its type's zero, not as "unset", so the fallback beside
     * {@code ctx.getFloat} was dead code and every shipped graph ran with no dead zone.
     *
     * <p>5 mm/s: inside the 0.01 threshold, and far enough outside floating-point noise that a node
     * with no dead zone answers a confident −135° instead.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void avelocityInsideTheDeadZoneReadsZero(GameTestHelper helper) {
        assertEq(
                helper,
                "a body with 5 mm/s left in it is standing still",
                0f,
                directionOf(helper, 0.005f, 0f, 0f),
                EPS);
        helper.succeed();
    }

    /** The angle {@code Calculate Direction} gives for a body moving this way while facing that way. */
    private static float directionOf(GameTestHelper helper, float velocityX, float velocityZ, float yaw) {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setTarget(new StationaryBody());
        mover.state().velocity.set(velocityX, 0f, velocityZ);
        mover.state().yaw = yaw;
        ESObject root = new ESObject();
        root.addComponent(mover);
        return runBlueprintOnTree(helper, root, directionReadingBlueprint(), null, "Direction");
    }

    /**
     * {@link #speedReadingBlueprint()} with {@code Calculate Direction} in place of the speed node —
     * and, deliberately, <b>the composition an author writes</b> rather than one node: the velocity
     * and the yaw come off {@code Get Owning Movement} through {@code Get Velocity} and
     * {@code Get Actor Yaw}, exactly as {@code SwordCharacterExample} wires them.
     *
     * <p>⚠️ There WAS a single node doing the fetching, and it registered under the same name as
     * this one — so a graph built with either got the other's pins. {@code CalculateDirectionTest}
     * covers the arithmetic on its own; this covers it reaching a real mover.
     */
    private static AnimationBlueprint directionReadingBlueprint() {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(pose, SequencePlayerEditorNode.class);
        ESGameTestHelpers.setOption(sequence, "clip", "a");
        ESGameTestHelpers.wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Direction");

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = findCustom(event, EsEventNodes.Entry.class);
        NodeModel owning = GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                "getOwningMovement",
                new Vector2f(-920, 0));
        NodeModel velocity =
                GraphAuthoring.addFunction(event, MovementComponent.class, "getVelocity", new Vector2f(-660, -80));
        NodeModel yaw =
                GraphAuthoring.addFunction(event, MovementComponent.class, "getActorYaw", new Vector2f(-660, 80));
        NodeModel direction = GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary.class,
                "calculateDirection",
                new Vector2f(-400, 0));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(set, "var", "Direction");
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, velocity, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, yaw, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, velocity, MemberNodes.RESULT, direction, "velocity");
        ESGameTestHelpers.wire(event, yaw, MemberNodes.RESULT, direction, "facing");
        ESGameTestHelpers.wire(event, direction, MemberNodes.RESULT, set, "value");
        ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        return blueprint;
    }
}
