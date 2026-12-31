package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.*;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.montage.*;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.*;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.entity.*;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Helpers every GameTest shares: graph construction, fixtures, the animgraph pipeline, and the harness traps written
 * down once. In main sources because GameTests register at mod load. The full pipeline mirrors what
 * AnimationBlueprintComponent does: blueprint → front-end IR → core compile → bind against a tiny hand-built
 * skeleton/clip set → run the instance.
 */
public final class ESGameTestHelpers {

    /**
     * Stone under a test that needs somewhere to walk, because {@code empty} is a single block.
     *
     * <p>Small on purpose: {@code GameTestHelper.setBlock} does not clamp to the structure's bounds, and GameTest lays
     * 1×1×1 tests out only a few blocks apart, so a bigger floor paints stone over neighbouring tests' ground. One of
     * x −2..10, z −2..14 did, and broke {@code StudioEntityGameTest.serverNeedsNoAssetsAtAll}, which asserts its
     * entity is still moving after a second. This size covers what the movers reach: about two and a half blocks of
     * travel from spawns at x 1..6.
     */
    public static void buildFloor(GameTestHelper helper) {
        for (int x = -1; x <= 8; x++) {
            for (int z = -1; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private ESGameTestHelpers() {}

    // ---- graph construction

    /** Spawn a registered (non-orphan) node into the given graph model. */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass) {
        return GraphAuthoring.addNode(model, nodeClass);
    }

    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass, Vector2f position) {
        return GraphAuthoring.addNode(model, nodeClass, position);
    }

    /** A script function's {@code Call Function} node — see {@link GraphAuthoring#addFunction}. */
    public static NodeModel addFunction(CustomGraphModelImpl model, Class<?> owner, String name, Vector2f position) {
        return GraphAuthoring.addFunction(model, owner, name, position);
    }

    /** The pin an Apply Gameplay Effect function names its effect on. */
    public static final String EFFECT_CLASS_PIN = "gameplayEffectClass";

    /**
     * Apply Gameplay Effect To Self — the script's own body's ability system, applying to itself; the effect goes on
     * its {@link #EFFECT_CLASS_PIN}. Its result is the active effect's handle, -1 when nothing went on.
     */
    public static NodeModel addApplyEffectToSelf(CustomGraphModelImpl model, Vector2f position) {
        return addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf", position);
    }

    /** An {@code Event} entry for a declared event — see {@link GraphAuthoring#addEvent}. */
    public static NodeModel addEvent(CustomGraphModelImpl model, ESEvent<?, ?> event, Vector2f position) {
        return GraphAuthoring.addEvent(model, event, position);
    }

    /** Set a node option's embedded value and re-define (dynamic ports follow options). */
    public static void setOption(NodeModel node, String optionId, Object value) {
        GraphAuthoring.setOption(node, optionId, value);
    }

    /** Set an unconnected input port's embedded constant. */
    public static void setInputConstant(NodeModel node, String portId, Object value) {
        GraphAuthoring.setInputConstant(node, portId, value);
    }

    /** Set an event node's filter pin, by the filter's own name — see {@link GraphAuthoring#setFilter}. */
    public static void setFilter(NodeModel eventNode, String filterName, String value) {
        GraphAuthoring.setFilter(eventNode, filterName, value);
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
     * @return the Set Var node, so the caller can chain its {@code trigger}
     */
    public static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", var);
        wire(model, from, port, set, "value");
        return set;
    }

    /** A script's {@code Play Montage} — its task — at {@code x, y}, its montage left to the caller. */
    public static NodeModel playMontage(CustomGraphModelImpl model, float x, float y) {
        return GraphAuthoring.addFunction(model, PlayMontageTask.class, "playMontage", new Vector2f(x, y));
    }

    /**
     * What a montage task says of its play — {@code instanceId}, {@code length}, {@code key} — read off its
     * {@code Async Task} by a Get placed under it; the value is on {@code MemberNodes.VALUE}.
     */
    public static NodeModel played(CustomGraphModelImpl model, NodeModel task, String property) {
        NodeModel get = GraphAuthoring.addGetter(
                model, PlayMontageTask.class, property, new Vector2f(task.getPosition()).add(0, 260));
        wire(model, task, MemberNodes.RESULT, get, ScriptTargets.PORT);
        return get;
    }

    /** Sets {@code var} to what a montage task says of its play — see {@link #played}. */
    public static NodeModel setPlayed(
            CustomGraphModelImpl model, String var, NodeModel task, String property, float x, float y) {
        return setFrom(model, var, played(model, task, property), MemberNodes.VALUE, x, y);
    }

    // ---- core fixtures (same shapes as the JUnit suite: root → spine → arm, identity bind)

    public static Skeleton skeleton3() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3));
    }

    private record ConstX(String name, String joint, float value, float duration, boolean loop) {}

    private static final Map<ConstX, Clip> CONST_X = new ConcurrentHashMap<>();

    /**
     * Constant translation-x clip on one joint. The same object for the same values, so a library may answer with a
     * call of this: to what plays a clip, another object under its name is that clip saved again ({@link AssetSource}).
     */
    public static Clip constX(String name, String joint, float value, float duration, boolean loop) {
        return CONST_X.computeIfAbsent(new ConstX(name, joint, value, duration, loop), key -> {
            Track track = new Track(
                    joint, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                        value, 0, 0, value, 0, 0
                    });
            return new Clip(name, duration, loop, new Track[] {track}, Clip.NO_NOTIFIES, null);
        });
    }

    /**
     * A 1 s clip with no tracks whose <b>root travels {@code dx} blocks along the model's +x</b>,
     * offered as root motion.
     */
    public static Clip rootMotionClip(String name, float dx) {
        Track travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1f}, new float[] {0, 0, 0, dx, 0, 0
                });
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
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
     * @param slotName {@code null} for no Slot node at all, {@code ""} for one left at its default
     *                 slot, otherwise the slot to name
     */
    public static AnimationBlueprint clipBlueprint(String clipRef, @Nullable String slotName) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-600, 0));
        setOption(player, "clip", clipRef);
        if (slotName == null) {
            wire(model, player, "pose", output, "result");
        } else {
            NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(-300, 0));
            if (!slotName.isEmpty()) {
                setOption(slot, "slotName", slotName);
            }
            wire(model, player, "pose", slot, "source");
            wire(model, slot, "pose", output, "result");
        }
        return blueprint(main);
    }

    /**
     * {@code SequencePlayer(clipRef) → Slot(DefaultSlot) → Output}: the shape a montage needs. Naming
     * the slot explicitly and leaving the Slot node's option at its default are the same thing —
     * {@code SlotEditorNode}'s default value <i>is</i>
     * {@link com.lowdragmc.entitystudio.core.montage.MontageSlotTrack#DEFAULT_SLOT}.
     */
    public static AnimationBlueprint montageSlotBlueprint(String clipRef) {
        return clipBlueprint(clipRef, MontageSlotTrack.DEFAULT_SLOT);
    }

    /** Declares one float variable and hands the blueprint back — the Event Graph's observable. */
    public static AnimationBlueprint withFloatVariable(AnimationBlueprint blueprint, String name) {
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        return blueprint;
    }

    /** One segment of {@code clipRef}, {@code length} long, on the default slot. */
    public static Montage montageOf(
            String name,
            String clipRef,
            float length,
            List<MontageSection> sections,
            MontageBlend blendOut,
            boolean autoBlendOut,
            NotifyEvent... notifies) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clipRef, 0f, length)))),
                sections,
                noBlend(),
                blendOut,
                -1f,
                autoBlendOut,
                "",
                0,
                notifies);
    }

    /** {@link #montageOf} with tags on it — what a script entry can filter a whole class of montages by. */
    public static Montage taggedMontageOf(
            String name, String clipRef, float length, List<String> tags, NotifyEvent... notifies) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clipRef, 0f, length)))),
                Montage.defaultSections(),
                noBlend(),
                noBlend(),
                -1f,
                true,
                "",
                0,
                notifies,
                new NotifyTrack[0],
                new ClipCurve[0],
                tags);
    }

    /** {@link #montageOf(String, String, float, java.util.List, com.lowdragmc.entitystudio.core.montage.MontageBlend, boolean, com.lowdragmc.entitystudio.core.notify.NotifyEvent...)} over a whole clip. */
    public static Montage montageOf(
            String name,
            Clip clip,
            List<MontageSection> sections,
            MontageBlend blendOut,
            boolean autoBlendOut,
            NotifyEvent... notifies) {
        return montageOf(name, clip.name(), clip.duration(), sections, blendOut, autoBlendOut, notifies);
    }

    /** The plainest one: the whole clip, one section, no blending and no automatic blend out. */
    public static Montage montageOf(String name, Clip clip, NotifyEvent... notifies) {
        return montageOf(name, clip, Montage.defaultSections(), noBlend(), false, notifies);
    }

    /** An instant blend: what a test that is not measuring blending wants at both ends. */
    public static MontageBlend noBlend() {
        return new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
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
     * Negated, rather than {@code if (Math.abs(...) > epsilon) fail}: every comparison against NaN
     * is false, so that form <i>passes</i> on a NaN, which this suite can really produce (a joint
     * nothing posed, a rate divided by a zero delta). Failing unless {@code <= epsilon} rejects it.
     */
    public static void assertEq(GameTestHelper helper, String label, float expected, float actual, float epsilon) {
        if (!(Math.abs(expected - actual) <= epsilon)) {
            helper.fail(label + ": expected " + expected + " (±" + epsilon + "), got " + actual);
        }
    }

    /**
     * The same in double, for a world coordinate.
     *
     * <p>Not an overload for tidiness: the {@code float} version narrows both sides, so a check that
     * a level position survived its arithmetic would be made with the very conversion it is checking
     * for. Negated for NaN as above.
     */
    public static void assertEq(GameTestHelper helper, String label, double expected, double actual, double epsilon) {
        if (!(Math.abs(expected - actual) <= epsilon)) {
            helper.fail(label + ": expected " + expected + " (±" + epsilon + "), got " + actual);
        }
    }

    public static void assertTrue(GameTestHelper helper, String label, boolean condition) {
        if (!condition) {
            helper.fail(label + ": expected true");
        }
    }

    /** A library holding exactly one prefab, under every name, and no other asset. */
    public static ESAssets oneTree(ESObject template) {
        return ESAssets.of(AssetSource.of(ESAssetKinds.PREFAB, ref -> template));
    }

    /**
     * A pig with <b>no goals</b> — the standard movement subject and the standard control.
     *
     * <p><b>Never {@code helper.spawn(EntityType.PIG, …)} directly in a movement test.</b> A pig out
     * of the box strolls, panics and jumps, each a {@code deltaMovement} write from outside the
     * solver, which {@code MovementComponent.absorbExternalPush} takes into the mover as an additive
     * layered move: an idle pig does not add noise to a measurement, it accelerates the thing being
     * measured (intermittently: two side-by-side pigs once ended 4.8 blocks apart).
     *
     * <p><b>Goals, not {@code setNoAi(true)}.</b> {@code Mob.isEffectiveAi()} is false for a no-AI
     * mob and {@code LivingEntity.aiStep} gates {@code travel()} on it, so a no-AI pig never applies
     * {@code deltaMovement}. Harmless for a pig our mover moves (it writes through
     * {@code Entity.move}), wrong for a vanilla control, which then cannot be knocked back. Removing
     * the goals stops the wandering and leaves vanilla's physics running, correct for both.
     */
    public static Pig pig(GameTestHelper helper, BlockPos at) {
        clearStanding(helper, at);
        var pig = helper.spawn(EntityType.PIG, at);
        pig.goalSelector.removeAllGoals(goal -> true);
        return pig;
    }

    /**
     * <b>Ground under the body and air where the body goes.</b>
     *
     * <p>Without it test bodies <b>suffocate</b>, standing in the structure's barrier wall or sunk
     * into the floor, and since {@code es:health} is a view of the real health bar a gameplay test
     * then quietly measures suffocation instead of whatever it is about.
     *
     * <p>Ground and air rather than {@code setNoGravity} or invulnerability: a floating body is not
     * what these tests mean, and an invulnerable one cannot be hurt by the effects they are about —
     * a wrong reading replaced with no reading.
     *
     * <p><b>Only where it is actually wrong:</b> {@code aBubbleColumnLiftsADrivenBody}'s pig stands in
     * water over a magma block on purpose. So ground only where there is none, and air only where the
     * block would suffocate. Water does not, and magma is not air.
     */
    private static void clearStanding(GameTestHelper helper, BlockPos at) {
        if (helper.getBlockState(at.below()).isAir()) {
            helper.setBlock(at.below(), Blocks.STONE);
        }
        clearIfSuffocating(helper, at);
        clearIfSuffocating(helper, at.above());
    }

    private static void clearIfSuffocating(GameTestHelper helper, BlockPos at) {
        if (helper.getBlockState(at).isSuffocating(helper.getLevel(), helper.absolutePos(at))) {
            helper.setBlock(at, Blocks.AIR);
        }
    }

    /**
     * {@code system} given the default sets and stamina, which no default grants — for a test that spends it, as
     * nearly every cost in these tests does.
     */
    public static <T extends AbilitySystemComponent> T withStamina(T system) {
        system.setAttributeSets(
                List.of(AttributeSets.VITALS, AttributeSets.STAMINA_SET, AttributeSets.COMBAT, AttributeSets.VANILLA));
        return system;
    }

    /**
     * <b>A test body with a player's twenty health</b>, set on Minecraft's attribute so that both
     * sides of the bridge agree about it.
     *
     * <p>The gameplay tests count in a player's health ("starts at 20, took one, now 19") on pigs,
     * who have ten; with {@code es:health} a view of the real health bar, the fixture says so out
     * loud rather than every assertion learning a different number.
     *
     * <p>Healed after raising the attribute: raising a ceiling does not raise what is under it, so
     * the body would otherwise stand at 10 of 20.
     */
    public static <T extends LivingEntity> T withPlayerHealth(T living) {
        var maxHealth = living.getAttribute(Attributes.MAX_HEALTH);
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
     * <p>{@link #tick} alone is not enough for anything driven by a {@code PlayerInputComponent}: the
     * author's handlers run on the <b>frame</b> pass and write a cache, and the tick pass only
     * assembles that cache into a request. Ticking without framing gets a body that stands still,
     * which reads exactly like the feature being broken.
     *
     * <p>Below about 20 fps a real tick can contain no frame, which is why the two are separable at
     * all; a test that wants to model that calls {@link #tick} on its own, deliberately.
     */
    public static void frameThenTick(Entity entity) {
        var handle = ESEntityRuntime.of(entity);
        if (handle != null) {
            handle.updateFrame(++frameId, 1f / 60f, true);
            handle.afterFrame(frameId, 1f / 60f); // the join the real driver does before this
        }
        tick(entity);
    }

    /**
     * The components' state in an entity's save, by mount ({@code MountStates}): the save's own compound, so changing
     * it changes the save. Empty when there is none.
     */
    public static CompoundTag savedState(CompoundTag save) {
        return save.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY).getCompound(EntityStudio.MODID + ":state");
    }

    /** Monotonic, because {@code ESEntityRuntime.updateFrame} ignores a frame it already ran. */
    private static int frameId = 1_000_000;

    /**
     * One tick of an entity <b>and of the prefabs attached to it</b>.
     *
     * <p>In the world those are two things: {@code Entity.tick()}, then {@code ESEntityTicker}
     * pumping the trees on {@code EntityTickEvent.Post}. A hand-driven {@code entity.tick()} alone
     * never runs the mover, which is a component on an attached prefab, and every movement assertion
     * reads zero.
     */
    public static void tick(Entity entity) {
        entity.tick();
        // as the tick event runs the trees: pending saved state put on, run, what the components decided published
        ESEntityTicker.tickTrees(entity);
    }

    /** What {@code times} ticks do to the effects parked on {@code body}, and to those of no other. */
    public static void tickParked(Entity body, int times) {
        for (int i = 0; i < times; i++) {
            PlainBodyEffects.tick(body);
            PlainBodyEffects.sweep(body.level());
        }
    }

    /**
     * <b>Tells a watched copy what the server's mover said at {@code frame}</b>, the way a message
     * arrives: an authority's state as {@code said} leaves it, written as the broadcast is (its
     * {@code NET} fields), read into {@code proxy} and filed under the frame — and the frame heard by
     * the level's timeline, which is what the copy is drawn from.
     *
     * <p>A fresh authority each call, so anything {@code said} does not set is that mover's
     * default — the location included, which is the origin. Say where the body is.
     *
     * <p>The timeline is the level's, and GameTests share a level. Do the hearing, the advancing
     * and the ticking in one synchronous run, and start {@link #clearFrame} past whatever an earlier
     * test left.
     */
    public static ProxyTimeline tellProxy(MovementComponent proxy, Level level, long frame, Consumer<MoveState> said) {
        var authority = new CharacterMovementComponent();
        authority.settleState();
        said.accept(authority.state());
        var schema = authority.stateSchema();
        var wire = new ESStateBytes();
        schema.write(authority, schema.netMask(), wire);
        var into = proxy.stateSchema();
        into.read(proxy, into.netMask(), ESStateBytes.reading(wire.toByteArray()));
        proxy.stateReceived(frame);
        var timeline = ESLevelRuntime.of(level).timeline();
        timeline.heard(frame);
        return timeline;
    }

    /** A frame clear of anything an earlier test told {@code level}'s timeline — see {@link #tellProxy}. */
    public static long clearFrame(Level level) {
        var timeline = ESLevelRuntime.of(level).timeline();
        return Math.max(timeline.latest(), level.getGameTime()) + 100;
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
     * afterwards, because a server tree's own library has no clip or skeleton a test made — so a
     * graph would have no skeleton to bind to and no animator would ever be built.
     */
    public static AnimationBlueprintComponent giveBlueprintReading(Entity entity, String... variables) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = null;
        for (var node : pose.getNodeModels()) {
            if (node instanceof NodeModel model
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                output = model;
            }
        }
        NodeModel sequence = addNode(pose, SequencePlayerEditorNode.class);
        setOption(sequence, "clip", "a");
        wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = blueprint(main);
        for (String name : variables) {
            blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        }
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));

        var instance = MoverPrefabs.giveBody(entity, () -> {
            var root = new ESObject();
            var fresh = new AnimationBlueprintComponent();
            fresh.setSkeletonRef("s");
            root.addComponent(fresh);
            return root;
        });
        // reached through the instantiated tree, not the template: instantiation copies a prefab
        // through NBT, and a live-IR supplier is a Java reference that does not survive that
        var component = instance.root().getComponent(AnimationBlueprintComponent.class);
        PrefabInstance.in(clipLibrary()).host(entity).controlledBy(() -> true).adopt(instance.root());
        component.setLiveIr(() -> ir);
        component.resolveNow();
        // Asked for by name, because a variable is off the wire until an author ticks Replicate. A
        // real component reads that set out of its blueprint's `exposed` projection; this one is
        // handed live IR, so the set is handed over the same way. Every caller tests the state
        // channel and needs its vehicle to travel; the gate itself is
        // AnimContextTest#nothingIsSentUntilSomebodyTicksIt.
        component.animContext().setReplicated(new LinkedHashSet<>(Arrays.asList(variables)));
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
    public static AnimationBlueprintComponent giveBlueprint(
            Entity entity, AnimationBlueprint blueprint, ESAssets assets) {
        return giveBlueprint(entity, blueprint, assets, root -> {});
    }

    /**
     * The same, with {@code decorate} adding whatever else the prefab's root should carry — a
     * script component beside the blueprint, for a test of the two talking to each other.
     */
    public static AnimationBlueprintComponent giveBlueprint(
            Entity entity, AnimationBlueprint blueprint, ESAssets assets, Consumer<ESObject> decorate) {
        return giveBlueprint(entity, blueprint, assets, decorate, true);
    }

    /**
     * {@link #giveBlueprint} without resolving the graph — the shape a <b>server</b> has: the
     * component, its montages and its variables, and no animator ever. A test on what the component
     * does before or without a graph (a script writing a variable it has to carry to the wire) wants
     * this one; a test on the pose wants the other.
     */
    public static AnimationBlueprintComponent giveBlueprintUnresolved(
            Entity entity, AnimationBlueprint blueprint, ESAssets assets, Consumer<ESObject> decorate) {
        return giveBlueprint(entity, blueprint, assets, decorate, false);
    }

    private static AnimationBlueprintComponent giveBlueprint(
            Entity entity,
            AnimationBlueprint blueprint,
            ESAssets assets,
            Consumer<ESObject> decorate,
            boolean resolve) {
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        CompoundTag eventTag = blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        // The library goes in with the mount rather than being swapped in afterwards: re-adopting the
        // root into a second PrefabInstance carrying `assets` leaves the component on a tree that
        // ESEntityRuntime does not tick, so its timers never advance and every latent node inside it
        // waits for ever, silently. See MoverPrefabs.giveBody.
        var instance = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            var root = new ESObject();
            var fresh = new AnimationBlueprintComponent();
            fresh.setSkeletonRef("s");
            root.addComponent(fresh);
            decorate.accept(root);
            return root;
        });
        var component = instance.root().getComponent(AnimationBlueprintComponent.class);
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> eventTag);
        if (resolve) {
            component.resolveNow();
        }
        return component;
    }

    /**
     * A library holding the two clips and the skeleton the graph tests use, and nothing else; one
     * copy, kept in step with the clip names the fixtures compile against.
     */
    public static ESAssets clipLibrary() {
        return clipAssets(ESGameTestHelpers::twoClips, ref -> null, ref -> null).build();
    }

    /** {@link #clipLibrary()} over the clips a test hands it; the skeleton is {@link #skeleton3()}. */
    public static ESAssets clipLibrary(Function<String, Clip> clips) {
        return clipAssets(clips, ref -> null, ref -> null).build();
    }

    /** The same, also answering script references — what a notify with an {@code es:script} handler needs. */
    public static ESAssets clipLibrary(Function<String, Clip> clips, Function<String, CompoundTag> scripts) {
        return clipAssets(clips, scripts, ref -> null).build();
    }

    /** The same, also answering montage references — what a {@code Play Montage} node resolves through. */
    public static ESAssets clipLibrary(
            Function<String, Clip> clips, Function<String, CompoundTag> scripts, Function<String, Montage> montages) {
        return clipAssets(clips, scripts, montages).build();
    }

    /**
     * {@link #clipLibrary()} that also answers <b>mesh</b> references — what a renderer with morph
     * targets resolves through (doc 31). Named rather than another {@code clipLibrary} overload:
     * two {@code Function<String, ?>} parameters erase to the same signature.
     */
    public static ESAssets meshLibrary(Function<String, Clip> clips, Function<String, Mesh> meshes) {
        return clipAssets(clips, ref -> null, ref -> null)
                .source(AssetSource.of(ESAssetKinds.MESH, meshes))
                .build();
    }

    /** {@code inner}, plus gameplay abilities — what a granted ability reference resolves through. */
    public static ESAssets withAbilities(ESAssets inner, Function<String, AbilityDef> abilities) {
        return inFrontOf(inner, ESAssetKinds.ABILITY, abilities);
    }

    /** {@code inner}, plus ability sets — what an Ability System's set references resolve through. */
    public static ESAssets withAbilitySets(ESAssets inner, Function<String, AbilitySetDef> sets) {
        return inFrontOf(inner, ESAssetKinds.ABILITY_SET, sets);
    }

    /** {@code inner}, plus gameplay effects — what an {@code Apply Effect} node resolves through. */
    public static ESAssets withEffects(ESAssets inner, Function<String, EffectDef> effects) {
        return inFrontOf(inner, ESAssetKinds.EFFECT, effects);
    }

    /**
     * {@code inner}, plus authored damage formulas' graphs. Separate from {@link #withEffects}: a
     * test that proves an <b>authored</b> formula ran has to be able to say so on its own.
     */
    public static ESAssets withCalculations(ESAssets inner, Function<String, CompoundTag> calculations) {
        return inFrontOf(inner, ESAssetKinds.CALCULATION, calculations);
    }

    /** {@code inner}, plus targeting presets. */
    public static ESAssets withTargetingPresets(ESAssets inner, Function<String, TargetingPreset> presets) {
        return inFrontOf(inner, ESAssetKinds.TARGETING_PRESET, presets);
    }

    /** {@code inner}, plus combo graphs — what an ability with a combo graph resolves its graph through. */
    public static ESAssets withComboGraphs(ESAssets inner, Function<String, ComboGraph> graphs) {
        return inFrontOf(inner, ESAssetKinds.COMBO_GRAPH, graphs);
    }

    /** {@code inner} with {@code kind}'s references asked of {@code lookup} first. */
    private static <K> ESAssets inFrontOf(ESAssets inner, ESAssetKind<K> kind, Function<String, ? extends K> lookup) {
        return ESAssets.builder()
                .source(AssetSource.of(kind, lookup))
                .source(asSource(inner))
                .build();
    }

    /**
     * How far round its structure a test's scene reaches, in blocks: its floor and the entities on and off it.
     *
     * <p>Every chunk that far out is forced, and ticking entities, before one of this mod's tests starts
     * ({@code GameTestInfoMixin}; {@code TestSceneGameTest} checks it). Vanilla waits only for the chunks under the
     * structure, and {@code empty} is one block, while {@link #buildFloor} and the bodies on it reach a dozen blocks
     * out. A body in the next chunk over was in no lookup or scan, never ticked, or never tracked (so no
     * {@code EntityLeaveLevelEvent} when it was discarded), in whichever test the batch's layout put near a chunk's
     * edge. Ticking, not merely loaded: waiting only for full chunks brought the misses straight back.
     */
    public static final int SCENE_REACH = 12;

    /** A whole library as one source — for a test library composed in front of another. */
    public static AssetSource asSource(ESAssets library) {
        return new AssetSource() {
            @Nullable
            @Override
            public <T> T find(ESAssetKind<T> kind, String ref) {
                return library.get(kind, ref);
            }

            @Override
            public List<String> refs(ESAssetKind<?> kind) {
                return library.refs(kind);
            }
        };
    }

    /**
     * {@link #clipLibrary()} that also holds a <b>saved blueprint</b> — its compiled IR and the
     * exposed variables a component may override.
     *
     * <p>The component's override rows are read from the asset, not from a running graph, so a test
     * that handed it a live IR ({@code setLiveIr}) would skip the path an author actually uses.
     */
    public static ESAssets.Builder blueprintAssets(String blueprintRef, CompoundTag ir, ListTag exposed) {
        CompoundTag asset = new CompoundTag();
        asset.put(ESAssetKinds.BLUEPRINT_IR_SEGMENT, ir);
        asset.put(ExposedVariables.SEGMENT, exposed);
        return clipAssets(ESGameTestHelpers::twoClips, ref -> null, ref -> null)
                .put(ESAssetKinds.BLUEPRINT, blueprintRef, asset);
    }

    /** {@link #clipLibrary} still open, for a test that adds a kind of its own. */
    public static ESAssets.Builder clipAssets(
            Function<String, Clip> clips, Function<String, CompoundTag> scripts, Function<String, Montage> montages) {
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.CLIP, clips))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> skeleton3()))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, scripts))
                .source(AssetSource.of(ESAssetKinds.MONTAGE, montages));
    }

    private static Clip twoClips(String ref) {
        return "a".equals(ref) ? constX("a", "spine", 1f, 1f, true) : constX("b", "spine", 3f, 1f, true);
    }

    // ---- state machines, authored the way the editor authors them
    //
    // Shared, because the editor's models are the only route from an author's click to the IR — a
    // state's body, a transition wire, its rule graph, the options on its Result node. A test that
    // hand-built the IR is blind to exactly the joins that break: an option written under one key
    // by the editor and read under another by the front-end.

    public static NodeModel findCustom(GraphModel model, Class<? extends Node> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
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
            if (wire != null
                    && wire.getFromPort() != null
                    && wire.getToPort() != null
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
        var state = smModel.createNodeWithType(
                StateNodeModel.class,
                name,
                new Vector2f(),
                null,
                n -> n.setLocalSubgraph(body.graphModel),
                SpawnFlags.DEFAULT);
        state.defineNode();
        NodeModel seq = addNode(body.graphModel, SequencePlayerEditorNode.class);
        setOption(seq, "clip", clip);
        wire(body.graphModel, seq, "pose", findCustom(body.graphModel, OutputPoseEditorNode.class), "result");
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
            GameTestHelper helper,
            AnimGraph root,
            String clipA,
            String clipB,
            BiConsumer<CustomGraphModelImpl, NodeModel> rule) {
        var rootModel = root.graphModel;
        AnimStateMachineGraph sm = new AnimStateMachineGraph(true);
        rootModel.addLocalSubgraph(sm.graphModel);
        var smNode = rootModel.createNodeWithType(
                StateMachineNodeModel.class,
                "SM",
                new Vector2f(),
                null,
                n -> n.setLocalSubgraph(sm.graphModel),
                SpawnFlags.DEFAULT);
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
    public static Map<String, Object> argsOf(int n) {
        return Map.of("n", n);
    }

    /** What an event's {@code n} pin published, or -1 for nothing — a null and a non-number alike. */
    public static int argN(@Nullable Object published) {
        return published instanceof Number number ? number.intValue() : -1;
    }

    /** A Custom Script Event node declaring one int parameter {@code n} — its pin is {@code p0}. */
    public static void declareIntParam(NodeModel event) {
        GraphAuthoring.setOption(
                event, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("n", TypeHandles.INT))));
    }
}
