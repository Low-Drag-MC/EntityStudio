package com.lowdragmc.entitystudio.test.gametest;

import org.jetbrains.annotations.Nullable;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import org.joml.Vector2f;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * Programmatic graph construction + full-pipeline helpers for animgraph GameTests
 * (KGGameTestHelpers pattern — lives in main sources because GameTests register at mod load).
 * The full pipeline mirrors what AnimationBlueprintComponent does: blueprint → front-end IR →
 * core compile → bind against a tiny hand-built skeleton/clip set → run the instance.
 */
public final class ESGameTestHelpers {

    /**
     * Stone under a test that needs somewhere to walk, because {@code empty} is a single block.
     *
     * <p><b>Keep it small, and this is not tidiness.</b> {@code GameTestHelper.setBlock} takes a
     * position relative to the structure and does not clamp it to the structure's bounds, while
     * GameTest lays 1×1×1 tests out only a few blocks apart. A floor spanning x −2..10 and z −2..14
     * — which four test classes each had a private copy of — therefore paints stone across half a
     * dozen neighbouring tests' ground.
     *
     * <p>That was live: {@code StudioEntityGameTest.serverNeedsNoAssetsAtAll} spawns an entity with
     * no floor of its own and asserts it is still moving after a second, and it began failing the
     * moment two more movement tests were added and the stone reached it. Every movement test had
     * been doing this since it was written; the suite was green because no neighbour happened to
     * care yet. One copy, one comment, and a size that covers what the movers actually reach —
     * roughly two and a half blocks of travel from spawns at x 1..6.
     */
    public static void buildFloor(GameTestHelper helper) {
        for (int x = -1; x <= 8; x++) {
            for (int z = -1; z <= 7; z++) {
                helper.setBlock(new net.minecraft.core.BlockPos(x, 1, z),
                        net.minecraft.world.level.block.Blocks.STONE);
            }
        }
    }

    /**
     * ⚠️ <b>Has the level tick the entities between {@code from} and {@code to}</b> (relative) — for
     * a test that runs on the level's own ticks rather than {@link #tick}.
     *
     * <p>GameTest forces only the chunks under its structure, and {@code empty} is one block. An
     * entity a few blocks off it can be standing in the next chunk over, which is loaded but whose
     * entities the level does not tick — so where the grid put the test decided whether it passed.
     * Measured: a pig at (4, 2, 2) was ticked zero times in a hundred whenever the test's x fell 12
     * or more into its chunk, and the suite went red on whichever test the layout moved there.
     */
    public static void tickEntitiesIn(GameTestHelper helper, net.minecraft.core.BlockPos from,
                                      net.minecraft.core.BlockPos to) {
        net.minecraft.core.BlockPos a = helper.absolutePos(from);
        net.minecraft.core.BlockPos b = helper.absolutePos(to);
        for (int cx = Math.min(a.getX(), b.getX()) >> 4; cx <= Math.max(a.getX(), b.getX()) >> 4; cx++) {
            for (int cz = Math.min(a.getZ(), b.getZ()) >> 4; cz <= Math.max(a.getZ(), b.getZ()) >> 4; cz++) {
                helper.getLevel().setChunkForced(cx, cz, true);
            }
        }
    }

    private ESGameTestHelpers() {
    }

    // ---- graph construction

    /** Spawn a registered (non-orphan) node into the given graph model. */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass) {
        return GraphAuthoring.addNode(model, nodeClass);
    }

    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass,
                                    org.joml.Vector2f position) {
        return GraphAuthoring.addNode(model, nodeClass, position);
    }

    /** Set a node option's embedded value and re-define (dynamic ports follow options). */
    public static void setOption(NodeModel node, String optionId, Object value) {
        GraphAuthoring.setOption(node, optionId, value);
    }

    /** Set an unconnected input port's embedded constant. */
    public static void setInputConstant(NodeModel node, String portId, Object value) {
        GraphAuthoring.setInputConstant(node, portId, value);
    }

    public static PortModel port(NodeModel node, String portId, boolean input) {
        return GraphAuthoring.port(node, portId, input);
    }

    /** Wire node A's output port to node B's input port (routes through the graph model). */
    public static void wire(CustomGraphModelImpl model, NodeModel from, String fromPort, NodeModel to, String toPort) {
        GraphAuthoring.wire(model, from, fromPort, to, toPort);
    }

    /**
     * {@code var = from.port} — a {@code Set Var} node wired to one output, which is how every
     * script suite makes what a graph did observable.
     *
     * <p>Five suites had a byte-identical private copy of this; the others can take a static import
     * of this one whenever they are next touched.
     *
     * @return the Set Var node, so the caller can chain its {@code trigger}
     */
    public static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                    float x, float y) {
        NodeModel set = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class,
                new org.joml.Vector2f(x, y));
        setOption(set, "varName", var);
        wire(model, from, port, set, "value");
        return set;
    }

    // ---- core fixtures (same shapes as the JUnit suite: root → spine → arm, identity bind)

    public static Skeleton skeleton3() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3));
    }

    /** Constant translation-x clip on one joint. */
    public static Clip constX(String name, String joint, float value, float duration, boolean loop) {
        Track track = new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, duration}, new float[]{value, 0, 0, value, 0, 0});
        return new Clip(name, duration, loop, new Track[]{track}, Clip.NO_NOTIFIES, null);
    }

    /**
     * A 1 s clip with no tracks whose <b>root travels {@code dx} blocks along the model's +x</b>,
     * offered as root motion. Three montage suites each had a byte-identical private copy of this
     * called {@code lunge()}; only the name and the distance were ever going to differ.
     */
    public static Clip rootMotionClip(String name, float dx) {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, dx, 0, 0});
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES,
                new com.lowdragmc.entitystudio.core.clip.RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    public static ClipResolver resolver(Clip... clips) {
        Map<String, Clip> byName = new HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        return byName::get;
    }

    // ---- full pipeline

    /** Wraps a bare graph as a variable-less blueprint — the compilation unit is the ABP. */
    public static AnimationBlueprint blueprint(AnimGraph mainGraph) {
        return new AnimationBlueprint(mainGraph);
    }

    /** {@code SequencePlayer(clipRef) → Output}: the smallest graph that poses anything. */
    public static AnimationBlueprint clipBlueprint(String clipRef) {
        return clipBlueprint(clipRef, null);
    }

    /**
     * {@code SequencePlayer(clipRef) → Slot(slotName) → Output} — the shape every montage suite
     * needs, because a montage reaches a pose only through a Slot node.
     *
     * <p>Five suites had a copy of this, differing only in the clip, whether there was a Slot at
     * all and whether the Slot was named; the identical four fifths was the hunt for the Output
     * node, which {@link #findCustom} already does.
     *
     * @param slotName {@code null} for no Slot node at all, {@code ""} for one left at its default
     *                 slot, otherwise the slot to name
     */
    public static AnimationBlueprint clipBlueprint(String clipRef, @org.jetbrains.annotations.Nullable String slotName) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-600, 0));
        setOption(player, "clip", clipRef);
        if (slotName == null) {
            wire(model, player, "pose", output, "result");
        } else {
            NodeModel slot = addNode(model,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode.class,
                    new Vector2f(-300, 0));
            if (!slotName.isEmpty()) {
                setOption(slot, "slotName", slotName);
            }
            wire(model, player, "pose", slot, "source");
            wire(model, slot, "pose", output, "result");
        }
        return blueprint(main);
    }

    /**
     * {@code SequencePlayer(clipRef) → Slot(DefaultSlot) → Output}: the shape a montage needs, in
     * one spelling. ⚠️ Naming the slot explicitly and leaving the Slot node's option at its
     * declared default are the same thing — {@code SlotEditorNode}'s default value <i>is</i>
     * {@link com.lowdragmc.entitystudio.core.montage.MontageSlotTrack#DEFAULT_SLOT} — but the
     * montage suites spelled it both ways, which read like a difference that mattered.
     */
    public static AnimationBlueprint montageSlotBlueprint(String clipRef) {
        return clipBlueprint(clipRef, com.lowdragmc.entitystudio.core.montage.MontageSlotTrack.DEFAULT_SLOT);
    }

    /** Declares one float variable and hands the blueprint back — the Event Graph's observable. */
    public static AnimationBlueprint withFloatVariable(AnimationBlueprint blueprint, String name) {
        blueprint.renameVariable(blueprint.addVariable(
                com.lowdragmc.entitystudio.core.animgraph.ir.VarType.FLOAT), name);
        return blueprint;
    }

    /**
     * One segment of {@code clipRef}, {@code length} long, on the default slot.
     *
     * <p>The four montage suites each wrote this constructor out; what actually differed between
     * them was the name, the sections, the blend out and the notifies, so those stay arguments and
     * the eleven-argument call does not have to be read four times to see that.
     */
    public static com.lowdragmc.entitystudio.core.montage.Montage montageOf(
            String name, String clipRef, float length,
            java.util.List<com.lowdragmc.entitystudio.core.montage.MontageSection> sections,
            com.lowdragmc.entitystudio.core.montage.MontageBlend blendOut, boolean autoBlendOut,
            com.lowdragmc.entitystudio.core.notify.NotifyEvent... notifies) {
        return new com.lowdragmc.entitystudio.core.montage.Montage(name,
                com.lowdragmc.entitystudio.core.montage.Montage.DEFAULT_GROUP,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSlotTrack(
                        com.lowdragmc.entitystudio.core.montage.MontageSlotTrack.DEFAULT_SLOT,
                        java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSegment(
                                clipRef, 0f, length)))),
                sections, noBlend(), blendOut, -1f, autoBlendOut, "", 0, notifies);
    }

    /** {@link #montageOf} with tags on it — what a script entry can filter a whole class of montages by. */
    public static com.lowdragmc.entitystudio.core.montage.Montage taggedMontageOf(
            String name, String clipRef, float length, java.util.List<String> tags,
            com.lowdragmc.entitystudio.core.notify.NotifyEvent... notifies) {
        return new com.lowdragmc.entitystudio.core.montage.Montage(name,
                com.lowdragmc.entitystudio.core.montage.Montage.DEFAULT_GROUP,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSlotTrack(
                        com.lowdragmc.entitystudio.core.montage.MontageSlotTrack.DEFAULT_SLOT,
                        java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSegment(
                                clipRef, 0f, length)))),
                com.lowdragmc.entitystudio.core.montage.Montage.defaultSections(), noBlend(), noBlend(), -1f, true,
                "", 0, notifies, new com.lowdragmc.entitystudio.core.notify.NotifyTrack[0],
                new com.lowdragmc.entitystudio.core.clip.ClipCurve[0], tags);
    }

    /** {@link #montageOf(String, String, float, java.util.List, com.lowdragmc.entitystudio.core.montage.MontageBlend, boolean, com.lowdragmc.entitystudio.core.notify.NotifyEvent...)} over a whole clip. */
    public static com.lowdragmc.entitystudio.core.montage.Montage montageOf(
            String name, Clip clip,
            java.util.List<com.lowdragmc.entitystudio.core.montage.MontageSection> sections,
            com.lowdragmc.entitystudio.core.montage.MontageBlend blendOut, boolean autoBlendOut,
            com.lowdragmc.entitystudio.core.notify.NotifyEvent... notifies) {
        return montageOf(name, clip.name(), clip.duration(), sections, blendOut, autoBlendOut, notifies);
    }

    /** The plainest one: the whole clip, one section, no blending and no automatic blend out. */
    public static com.lowdragmc.entitystudio.core.montage.Montage montageOf(
            String name, Clip clip, com.lowdragmc.entitystudio.core.notify.NotifyEvent... notifies) {
        return montageOf(name, clip, com.lowdragmc.entitystudio.core.montage.Montage.defaultSections(),
                noBlend(), false, notifies);
    }

    /** An instant blend: what a test that is not measuring blending wants at both ends. */
    public static com.lowdragmc.entitystudio.core.montage.MontageBlend noBlend() {
        return new com.lowdragmc.entitystudio.core.montage.MontageBlend(0f,
                com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, "");
    }

    /** Front-end translate + core compile; fails the test on compiler errors. */
    public static CompiledAnimGraph compile(GameTestHelper helper, AnimationBlueprint blueprint, String label) {
        CompileResult result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint));
        if (!result.success()) {
            helper.fail(label + ": compile failed: " + result.report().errors());
        }
        return result.graph();
    }

    public static AnimGraphInstance instantiate(CompiledAnimGraph compiled, Clip... clips) {
        return AnimGraphBinding.bind(compiled, skeleton3(), resolver(clips)).newInstance();
    }

    /** Update + evaluate, returning the spine joint's translation-x. */
    public static float spineX(AnimGraphInstance instance, float dt) {
        instance.update(dt);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    // ---- assertions

    public static void assertEq(GameTestHelper helper, String label, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(label + ": expected " + expected + ", got " + actual);
        }
    }

    /**
     * ⚠️ <b>Negated, rather than {@code if (Math.abs(...) > epsilon) fail}.</b> Every comparison
     * against NaN is false, so the straightforward form <i>passes</i> on a NaN — the one value a
     * measurement most needs to be caught producing, and one this suite can really produce (a
     * joint nothing posed, a rate divided by a zero delta, a pose read off an instance that has
     * none). Asking for {@code <= epsilon} and failing when that is not true rejects NaN along
     * with everything else that is not close enough.
     */
    public static void assertEq(GameTestHelper helper, String label, float expected, float actual, float epsilon) {
        if (!(Math.abs(expected - actual) <= epsilon)) {
            helper.fail(label + ": expected " + expected + " (±" + epsilon + "), got " + actual);
        }
    }

    /**
     * The same in double, for a world coordinate.
     *
     * <p>⚠️ Not an overload for tidiness: a {@code float} version silently narrows both sides, and a
     * measurement about whether a level position survived its arithmetic would then be made with the
     * very conversion it is checking for. Negated for NaN exactly as above.
     */
    public static void assertEq(GameTestHelper helper, String label, double expected, double actual,
                                double epsilon) {
        if (!(Math.abs(expected - actual) <= epsilon)) {
            helper.fail(label + ": expected " + expected + " (±" + epsilon + "), got " + actual);
        }
    }

    public static void assertTrue(GameTestHelper helper, String label, boolean condition) {
        if (!condition) {
            helper.fail(label + ": expected true");
        }
    }

    /**
     * <b>A library holding exactly one prefab and no assets at all.</b>
     *
     * <p>{@code PrefabAssets.Resolver} makes every asset method abstract on purpose — so that adding
     * one forces every implementer to answer — which means a test that only wants to hand over a
     * tree has to write eight methods to say "nothing". Three of them had, separately.
     *
     * <p>Everything but the template is delegated to {@link PrefabAssets#NONE}, so adding an asset
     * kind still breaks this one place rather than being silently answered null.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver oneTree(
            com.lowdragmc.entitystudio.runtime.prefab.ESObject template) {
        var none = com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.NONE;
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
                return none.mesh(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
                return none.material(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
                return none.clip(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
                return none.skeleton(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
                return none.blendSpace(ref);
            }

            @Override
            public net.minecraft.nbt.CompoundTag blueprintIr(String ref) {
                return none.blueprintIr(ref);
            }

            @Override
            public net.minecraft.nbt.CompoundTag blueprintEventGraph(String ref) {
                return none.blueprintEventGraph(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation ref) {
                return template;   // Resolver.instantiate deep-copies it
            }
        };
    }

    /**
     * A pig with <b>no goals</b> — the standard movement subject and the standard control.
     *
     * <p>⚠️ <b>Never {@code helper.spawn(EntityType.PIG, …)} directly in a movement test.</b> A pig
     * out of the box strolls, panics and jumps, and every one of those writes {@code deltaMovement}
     * from outside the solver. Since the external-push channel landed
     * ({@code MovementComponent.absorbExternalPush}) that write is <i>absorbed into the mover</i> as
     * an additive layered move — so an idle pig does not merely add noise to a measurement, it
     * accelerates the thing being measured. Observed as three different intermittent failures over
     * twenty runs: a control that moved 3.63 blocks where the note said 6.61, a walk of 6.67 against
     * an authored 4.317, and two side-by-side pigs 4.8 blocks apart when the whole assertion was
     * that they are identical.
     *
     * <p>⚠️ <b>Goals, not {@code setNoAi(true)}.</b> {@code Mob.isEffectiveAi()} is
     * {@code super.isEffectiveAi() && !isNoAi()} (Mob.java:1421) and {@code LivingEntity.aiStep}
     * gates {@code travel()} on it — so a no-AI pig never applies {@code deltaMovement} at all. That
     * is harmless for a pig our mover moves (the mover writes through {@code Entity.move} directly)
     * and <b>wrong</b> for a plain vanilla control, which then cannot be knocked back and reads a
     * flat 0.00. Removing the goals takes away the wandering and leaves vanilla's physics running,
     * which is correct for both.
     */
    public static net.minecraft.world.entity.animal.Pig pig(GameTestHelper helper,
                                                            net.minecraft.core.BlockPos at) {
        clearStanding(helper, at);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, at);
        pig.goalSelector.removeAllGoals(goal -> true);
        return pig;
    }

    /**
     * <b>Ground under the body and air where the body goes.</b>
     *
     * <p>⚠️⚠️⚠️ These bodies have been <b>suffocating</b> for as long as they have existed: one suite
     * run logged 148 {@code inWall} hits across 24 pigs, some standing in the structure's barrier
     * wall and some sinking into the floor. Nothing could see it, because {@code es:health} used to
     * be a private number Minecraft could not reach — the moment it became a view of the real health
     * bar (M3b-2), eleven gameplay tests started quietly measuring suffocation instead of whatever
     * they were about.
     *
     * <p>⚠️ Ground and air rather than {@code setNoGravity} or invulnerability: a floating body is
     * not what any of these tests mean, and an invulnerable one cannot be hurt by the effects they
     * are about either — that would replace a wrong reading with no reading.
     *
     * <p>⚠️⚠️ <b>Only where it is actually wrong.</b> An earlier cut set stone below and air at the
     * body unconditionally and broke {@code aBubbleColumnLiftsADrivenBody} — that test's pig stands
     * in water over a magma block <b>on purpose</b>. So: ground only where there is none, and air
     * only where the block would suffocate. Water does not, and magma is not air.
     */
    private static void clearStanding(GameTestHelper helper, net.minecraft.core.BlockPos at) {
        if (helper.getBlockState(at.below()).isAir()) {
            helper.setBlock(at.below(), net.minecraft.world.level.block.Blocks.STONE);
        }
        clearIfSuffocating(helper, at);
        clearIfSuffocating(helper, at.above());
    }

    private static void clearIfSuffocating(GameTestHelper helper, net.minecraft.core.BlockPos at) {
        if (helper.getBlockState(at).isSuffocating(helper.getLevel(), helper.absolutePos(at))) {
            helper.setBlock(at, net.minecraft.world.level.block.Blocks.AIR);
        }
    }

    /**
     * <b>A test body with a player's twenty health</b>, set on Minecraft's attribute so that both
     * sides of the bridge agree about it.
     *
     * <p>⚠️⚠️⚠️ This is a <b>declaration</b>, where it used to be an assumption. The gameplay tests
     * have said "starts at 20, took one, now 19" since M1, and the bodies they say it about are
     * pigs, who have ten — {@code es:health} simply never had to agree with anybody. Once it became a
     * view of the real health bar (M3b-2) the fiction had to go one way or the other: either every
     * assertion learns a different opaque number, or the fixture says out loud what it always meant.
     * This is the second.
     *
     * <p>⚠️ On the vanilla attribute and then healed: raising a ceiling does not raise what is under
     * it, so a body given 20 max health would otherwise stand there with 10 of 20.
     */
    public static <T extends net.minecraft.world.entity.LivingEntity> T withPlayerHealth(T living) {
        var maxHealth = living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.setBaseValue(20d);
        }
        living.setHealth(living.getMaxHealth());
        return living;
    }

    /**
     * <b>One rendered frame, then one simulation tick</b> — the order a client actually runs them
     * in, and the only order in which an input script produces anything.
     *
     * <p>⚠️ {@link #tick} alone is not enough for anything driven by a {@code PlayerInputComponent}.
     * The author's handlers run on the <b>frame</b> pass and write a cache; the tick pass only
     * assembles that cache into a request. A test that ticks without ever framing is asking a
     * component that has never been given a chance to decide anything, and gets a body that stands
     * still — which reads exactly like the feature being broken.
     *
     * <p>Below about 20 fps a real tick can contain no frame, which is why the two are separable at
     * all; a test that wants to model that calls {@link #tick} on its own, deliberately.
     */
    public static void frameThenTick(net.minecraft.world.entity.Entity entity) {
        var handle = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity);
        if (handle != null) {
            handle.updateFrame(++frameId, 1f / 60f, true);
            handle.afterFrame(frameId, 1f / 60f);   // the join the real driver does before this
        }
        tick(entity);
    }

    /** Monotonic, because {@code ESEntityRuntime.updateFrame} ignores a frame it already ran. */
    private static int frameId = 1_000_000;

    /**
     * One tick of an entity <b>and of the prefabs attached to it</b>.
     *
     * <p>In the world those are two things: {@code Entity.tick()}, and then {@code ESEntityTicker}
     * pumping the trees on {@code EntityTickEvent.Post}. A test that drives an entity by hand only
     * does the first, which used to be enough because the mover was a field on the entity and ticked
     * itself. It is a component on an attached prefab now, so a hand-driven tick that skips the pump
     * is an entity whose mover never runs — and the symptom is every movement assertion reading zero.
     */
    public static void tick(net.minecraft.world.entity.Entity entity) {
        entity.tick();
        var handle = com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        // and publish what the components decided, which is the third thing ESEntityTicker does —
        // a hand-driven tick that skips it is an entity whose state is never captured or saved
        if (handle != null && !entity.level().isClientSide) {
            com.lowdragmc.entitystudio.runtime.entity.ESStateSync.tick(entity, handle);
        }
    }

    /**
     * Attaches a prefab playing a real, compiled graph that declares {@code variables}.
     *
     * <p>The way an entity gets a blueprint in the world — a prefab carrying an
     * {@code animation_blueprint} component — rather than a component conjured beside the entity. The
     * difference matters for anything asserting that a value <i>arrived</i>: a component held by the
     * test is one the framework never had to deliver anything to.
     *
     * <p>The IR is handed over live and the tree's library is swapped for {@link #clipLibrary()}
     * afterwards, because a server tree's own resolver answers structure and refuses geometry (which
     * is the point of {@code ServerPrefabAssets}) — so a graph would have no skeleton to bind to and
     * no animator would ever be built.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent
            giveBlueprintReading(net.minecraft.world.entity.Entity entity, String... variables) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = null;
        for (var node : pose.getNodeModels()) {
            if (node instanceof NodeModel model
                    && node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && custom.getNode() instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode) {
                output = model;
            }
        }
        NodeModel sequence = addNode(pose, com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode.class);
        setOption(sequence, "clip", "a");
        wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = blueprint(main);
        for (String name : variables) {
            blueprint.renameVariable(blueprint.addVariable(
                    com.lowdragmc.entitystudio.core.animgraph.ir.VarType.FLOAT), name);
        }
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                AnimGraphFrontend.translate(blueprint));

        var instance = MoverPrefabs.giveBody(entity, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
            var fresh = new com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent();
            fresh.setSkeletonRef("s");
            root.addComponent(fresh);
            return root;
        });
        // reached through the instantiated tree, not the template: instantiation copies a prefab
        // through NBT, and a live-IR supplier is a Java reference that does not survive that
        var component = instance.root().getComponent(
                com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(clipLibrary())
                .host(entity).controlledBy(() -> true).adopt(instance.root());
        component.setLiveIr(() -> ir);
        component.resolveNow();
        // ⚠️⚠️ Asked for by name, because a variable is off the wire until an author ticks Replicate.
        // A real component reads that set out of its blueprint's `exposed` projection; this one has
        // no asset behind it — it is handed live IR — so the set is handed over the same way. Every
        // caller of this helper is testing the state channel and needs its vehicle to travel; a test
        // that wanted to prove the gate would tick nothing and assert the value does NOT arrive,
        // which is what AnimContextTest#nothingIsSentUntilSomebodyTicksIt does.
        component.animContext().setReplicated(new java.util.LinkedHashSet<>(
                java.util.Arrays.asList(variables)));
        return component;
    }

    /**
     * An author's blueprint — pose graph AND Event Graph — on a real entity, driven live, over a
     * clip library of the test's choosing.
     *
     * <p>Unlike {@link #giveBlueprintReading}, which builds its own one-player blueprint, this
     * takes the test's: a notify test needs a handler in the Event Graph and a clip that carries
     * the notify, and the only honest way to prove the world delivers it is to put both on an
     * entity and drive frames through {@link #frameThenTick} — the chain a user's character walks.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent giveBlueprint(
            net.minecraft.world.entity.Entity entity, AnimationBlueprint blueprint,
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver assets) {
        return giveBlueprint(entity, blueprint, assets, root -> { });
    }

    /**
     * The same, with {@code decorate} adding whatever else the prefab's root should carry — a
     * script component beside the blueprint, for a test of the two talking to each other.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent giveBlueprint(
            net.minecraft.world.entity.Entity entity, AnimationBlueprint blueprint,
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver assets,
            java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.prefab.ESObject> decorate) {
        return giveBlueprint(entity, blueprint, assets, decorate, true);
    }

    /**
     * {@link #giveBlueprint} without resolving the graph — the shape a <b>server</b> has: the
     * component, its montages and its variables, and no animator ever. A test on what the component
     * does before or without a graph (a script writing a variable it has to carry to the wire) wants
     * this one; a test on the pose wants the other.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent giveBlueprintUnresolved(
            net.minecraft.world.entity.Entity entity, AnimationBlueprint blueprint,
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver assets,
            java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.prefab.ESObject> decorate) {
        return giveBlueprint(entity, blueprint, assets, decorate, false);
    }

    private static com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent giveBlueprint(
            net.minecraft.world.entity.Entity entity, AnimationBlueprint blueprint,
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver assets,
            java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.prefab.ESObject> decorate,
            boolean resolve) {
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                AnimGraphFrontend.translate(blueprint));
        CompoundTag eventTag = blueprint.eventGraph().graphModel.serializeNBT(
                com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        // ⚠️⚠️ The library goes in with the mount rather than being swapped in afterwards. This used
        // to re-adopt the same root into a second PrefabInstance carrying `assets`, which left the
        // component on a tree that ESEntityRuntime does not tick — so its TIMERS never advanced and
        // every latent node inside it waited for ever, silently. See MoverPrefabs.BuiltResolver.
        var instance = MoverPrefabs.giveBody(entity,
                com.lowdragmc.entitystudio.runtime.entity.ESMountFlags.CONTROL_ONLY, assets, () -> {
                    var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
                    var fresh = new com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent();
                    fresh.setSkeletonRef("s");
                    root.addComponent(fresh);
                    decorate.accept(root);
                    return root;
                });
        var component = instance.root().getComponent(
                com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> eventTag);
        if (resolve) {
            component.resolveNow();
        }
        return component;
    }

    /**
     * A library holding the two clips and the skeleton the graph tests use, and nothing else.
     *
     * <p>Shared because two suites now build a resolved {@code AnimationBlueprintComponent} on a
     * hand-made tree, and a second copy of this would be a second thing to keep in step with the
     * clip names the fixtures compile against.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver clipLibrary() {
        return clipLibrary(ref -> "a".equals(ref) ? constX("a", "spine", 1f, 1f, true)
                : constX("b", "spine", 3f, 1f, true));
    }

    /** {@link #clipLibrary()} over the clips a test hands it; the skeleton is {@link #skeleton3()}. */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver clipLibrary(
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.clip.Clip> clips) {
        return clipLibrary(clips, ref -> null);
    }

    /** The same, also answering script references — what a notify with an {@code es:script} handler needs. */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver clipLibrary(
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.clip.Clip> clips,
            java.util.function.Function<String, CompoundTag> scripts) {
        return clipLibrary(clips, scripts, ref -> null);
    }

    /**
     * {@link #clipLibrary()} that also answers <b>mesh</b> references — what a renderer with morph
     * targets resolves through (doc 31). Named rather than another {@code clipLibrary} overload:
     * two {@code Function<String, ?>} parameters erase to the same signature.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver meshLibrary(
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.clip.Clip> clips,
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.mesh.Mesh> meshes) {
        var inner = clipLibrary(clips);
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
                return meshes.apply(ref);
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
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation ref) {
                return inner.prefabTemplate(ref);
            }
        };
    }

    /** Any resolver, plus gameplay abilities — what a granted ability reference resolves through. */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withAbilities(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner,
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.ability.AbilityDef> abilities) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
                return abilities.apply(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
                return inner.effect(ref);
            }

            @Override
            public CompoundTag script(String ref) {
                return inner.script(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return inner.montage(ref);
            }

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
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation id) {
                return inner.prefabTemplate(id);
            }
        };
    }

    /**
     * {@link #clipLibrary()} that also answers a <b>saved blueprint</b> — its compiled IR and the
     * exposed variables a component may override.
     *
     * <p>The component's override rows are read from the asset, not from a running graph, so a test
     * that handed it a live IR ({@code setLiveIr}) would skip the path an author actually uses.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver blueprintLibrary(
            String blueprintRef, CompoundTag ir, net.minecraft.nbt.ListTag exposed) {
        var inner = clipLibrary();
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
                return blueprintRef.equals(ref) ? ir : inner.blueprintIr(ref);
            }

            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return inner.blueprintEventGraph(ref);
            }

            @Override
            public net.minecraft.nbt.ListTag blueprintExposedVariables(String ref) {
                return blueprintRef.equals(ref) ? exposed : inner.blueprintExposedVariables(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation ref) {
                return inner.prefabTemplate(ref);
            }
        };
    }

    /**
     * Any resolver, plus gameplay effects — what an {@code Apply Effect} node resolves through.
     *
     * <p>A wrapper rather than another {@code clipLibrary} overload: those already collide on
     * erasure ({@code Function<String, ?>} twice), and adding a third kind would mean a fourth
     * overload for every combination of the three.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withEffects(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner,
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.effects.EffectDef> effects) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
                return effects.apply(ref);
            }

            @Override
            public CompoundTag script(String ref) {
                return inner.script(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return inner.montage(ref);
            }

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
            public CompoundTag calculation(String ref) {
                return inner.calculation(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation id) {
                return inner.prefabTemplate(id);
            }
        };
    }

    /**
     * The same, answering {@code es_calculation} references — an authored damage formula's graph.
     *
     * <p>⚠️ Wrapped rather than folded into {@link #withEffects}: a test that gives a body an effect
     * and no formula is the ordinary case, and one that proves an <b>authored</b> formula ran has to
     * be able to say so on its own.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withCalculations(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner,
            java.util.function.Function<String, CompoundTag> calculations) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public CompoundTag calculation(String ref) {
                CompoundTag mine = calculations.apply(ref);
                return mine != null ? mine : inner.calculation(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
                return inner.effect(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
                return inner.ability(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
                return inner.attributeSet(ref);
            }

            @Override
            public CompoundTag script(String ref) {
                return inner.script(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return inner.montage(ref);
            }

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
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation id) {
                return inner.prefabTemplate(id);
            }
        };
    }

    /**
     * The same, answering {@code es_targeting_preset} references — and forwarding every other kind, so it
     * can wrap any of the resolvers above.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withTargetingPresets(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner,
            java.util.function.Function<String, com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset> presets) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
                var mine = presets.apply(ref);
                return mine != null ? mine : inner.targetingPreset(ref);
            }

            @Override
            public CompoundTag calculation(String ref) {
                return inner.calculation(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
                return inner.effect(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
                return inner.ability(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
                return inner.attributeSet(ref);
            }

            @Override
            public CompoundTag script(String ref) {
                return inner.script(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return inner.montage(ref);
            }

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
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation id) {
                return inner.prefabTemplate(id);
            }
        };
    }

    /** The same, also answering montage references — what a {@code Play Montage} node resolves through. */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver clipLibrary(
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.clip.Clip> clips,
            java.util.function.Function<String, CompoundTag> scripts,
            java.util.function.Function<String, com.lowdragmc.entitystudio.core.montage.Montage> montages) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public CompoundTag script(String ref) {
                return scripts.apply(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return montages.apply(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
                return clips.apply(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
                return skeleton3();
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
                return null;
            }

            @Override
            public CompoundTag blueprintIr(String ref) {
                return null;
            }

            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(ResourceLocation ref) {
                return null;
            }
        };
    }

    // ---- state machines, authored the way the editor authors them
    //
    // ⚠️ Shared rather than private to one test class. These are the ONLY route from an author's
    // click to the IR — a state's body, a transition wire, its rule graph, the options on its Result
    // node — so a test that hand-built the IR instead is blind to exactly the joins that break: an
    // option written under one key on the editor side and read under another by the front-end.

    public static NodeModel findCustom(GraphModel model, Class<? extends Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    public static <T> T findModel(GraphModel model, Class<T> modelClass) {
        for (var node : model.getNodeModels()) {
            if (modelClass.isInstance(node)) {
                return modelClass.cast(node);
            }
        }
        return null;
    }

    /** The one wire between two states — a transition, as opposed to Entry's wire into the first. */
    public static WireModel findTransition(GraphModel smModel) {
        for (WireModel wire : smModel.getWireModels()) {
            if (wire != null && wire.getFromPort() != null && wire.getToPort() != null
                    && wire.getFromPort().getNodeModel() instanceof StateNodeModel
                    && wire.getToPort().getNodeModel() instanceof StateNodeModel) {
                return wire;
            }
        }
        return null;
    }

    /** A state whose body plays one clip. */
    public static NodeModel addState(AnimStateMachineGraphModel smModel, String name, String clip) {
        AnimGraph body = new AnimGraph(true);
        smModel.addLocalSubgraph(body.graphModel);
        var state = smModel.createNodeWithType(StateNodeModel.class, name, new Vector2f(), null,
                n -> n.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
        state.defineNode();
        NodeModel seq = addNode(body.graphModel, SequencePlayerEditorNode.class);
        setOption(seq, "clip", clip);
        wire(body.graphModel, seq, "pose", findCustom(body.graphModel, OutputPoseEditorNode.class),
                "result");
        return state;
    }

    /**
     * A State Machine node in {@code root}: Entry → A({@code clipA}), A → B({@code clipB}) with a
     * transition. Left unwired — callers hook its pose output wherever the test needs it.
     *
     * @param rule receives the transition's rule graph and its Result node, so the caller can write
     *             the condition and the transition's own options (duration, blend profile) onto them
     */
    public static NodeModel addStateMachineNode(
            GameTestHelper helper, AnimGraph root, String clipA, String clipB,
            java.util.function.BiConsumer<CustomGraphModelImpl, NodeModel> rule) {
        var rootModel = root.graphModel;
        AnimStateMachineGraph sm = new AnimStateMachineGraph(true);
        rootModel.addLocalSubgraph(sm.graphModel);
        var smNode = rootModel.createNodeWithType(StateMachineNodeModel.class, "SM", new Vector2f(),
                null, n -> n.setLocalSubgraph(sm.graphModel), SpawnFlags.DEFAULT);
        smNode.defineNode();

        var smModel = (AnimStateMachineGraphModel) sm.graphModel;
        NodeModel a = addState(smModel, "A", clipA);
        NodeModel b = addState(smModel, "B", clipB);
        wire(smModel, findCustom(smModel, EntryEditorNode.class), "out", a, "in");
        wire(smModel, a, "out", b, "in");

        WireModel transition = findTransition(smModel);
        if (transition == null) {
            helper.fail("transition wire missing after creation");
            throw new IllegalStateException();
        }
        GraphModel ruleModel = smModel.ruleGraphFor(transition.getUid());
        if (ruleModel == null) {
            helper.fail("rule graph was not eagerly created with the transition wire");
            throw new IllegalStateException();
        }
        var ruleImpl = (CustomGraphModelImpl) ruleModel;
        rule.accept(ruleImpl, findCustom(ruleImpl, RuleResultEditorNode.class));
        return smNode;
    }

    // ---- a script event's arguments ----

    /** Arguments carrying one int parameter {@code n} — what the event tests send and read back. */
    public static java.util.Map<String, Object> argsOf(int n) {
        return java.util.Map.of("n", n);
    }

    /** What an event's {@code n} pin published, or -1 for nothing — a null and a non-number alike. */
    public static int argN(@Nullable Object published) {
        return published instanceof Number number ? number.intValue() : -1;
    }

    /** A Custom Event node declaring one int parameter {@code n} — its pin is {@code p0}. */
    public static void declareIntParam(com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel event) {
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(event,
                com.lowdragmc.entitystudio.runtime.script.EventParams.OPTION,
                com.lowdragmc.entitystudio.runtime.script.EventParams.write(java.util.List.of(
                        new com.lowdragmc.entitystudio.runtime.script.EventParams.Param("n",
                                com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.INT))));
    }
}
