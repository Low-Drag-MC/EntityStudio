package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageOf;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.rootMotionClip;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.ConditionContext;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpMath;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.notify.RootMotionScaleNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingWindowData;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListSizeNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.NearestEntityNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Motion warping on a body in the world (doc 34): a montage's lunge bent onto a warp target the
 * body carries, through the real component, the real notify and the real mover.
 *
 * <p>Every body here faces {@code +z} (yaw 0), so the model's {@code +x} (the lunge's direction) is the world's
 * {@code −x}, as {@code MontageMoverGameTest} checks. These are server entities, whose montages and mover both advance
 * by the tick, a twentieth per call, so a one-second lunge is twenty calls of travel; what is asserted is where the
 * body ended up.
 */
@GameTestHolder(EntityStudio.MODID)
public class MotionWarpingGameTest {

    private static final String MONTAGE_REF = "warp_m";
    private static final String TARGET = "target";

    private static AnimationBlueprint slotBlueprint() {
        return montageSlotBlueprint("idle");
    }

    /** A 1 s clip whose root travels four blocks along the model's +x. */
    private static Clip lunge() {
        return rootMotionClip("lunge", 4f);
    }

    private static Entity body;

    /** A pig with a mover, the slot blueprint and — when asked — a motion warping component, facing +z. */
    private static AnimationBlueprintComponent onAWarpingPig(
            GameTestHelper helper, Montage montage, boolean warping, Clip... clips) {
        return onAWarpingPig(helper, montage, warping, null, clips);
    }

    private static final String SCRIPT_REF = "warp_events_script";
    /** The script on the last body built with one, for a test to read its variables. */
    private static ScriptComponent scripted;

    /**
     * The same, carrying a script as well — for the three window events, which are user-facing nodes
     * and reach nothing else in any suite.
     */
    private static AnimationBlueprintComponent onAWarpingPig(
            GameTestHelper helper, Montage montage, boolean warping, @Nullable CompoundTag script, Clip... clips) {
        return onAWarpingPig(helper, montage, warping, script, false, clips);
    }

    /** The same, the script riding a child object of the body — as a weapon's does — when {@code onAWeapon}. */
    private static AnimationBlueprintComponent onAWarpingPig(
            GameTestHelper helper,
            Montage montage,
            boolean warping,
            @Nullable CompoundTag script,
            boolean onAWeapon,
            Clip... clips) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(6, 2, 3));
        pig.setYRot(0f);
        if (pig instanceof LivingEntity living) {
            living.yBodyRot = 0f;
            living.yBodyRotO = 0f;
        }
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> {
                            if ("idle".equals(ref)) {
                                return constX("idle", "spine", 1f, 1f, true);
                            }
                            for (Clip clip : clips) {
                                if (clip.name().equals(ref)) {
                                    return clip;
                                }
                            }
                            return null;
                        },
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    root.addComponent(new CharacterMovementComponent());
                    if (warping) {
                        root.addComponent(new MotionWarpingComponent());
                    }
                    if (script != null) {
                        ScriptComponent carried = new ScriptComponent();
                        carried.setScriptRef(SCRIPT_REF);
                        if (onAWeapon) {
                            ESObject weapon = new ESObject("weapon");
                            weapon.addComponent(carried);
                            root.addChild(weapon);
                        } else {
                            root.addComponent(carried);
                        }
                    }
                });
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "the entity's mover is on the same tree", ESEntityRuntime.mover(pig) != null);
        body = pig;
        scripted = component.owner().getComponentInChildren(ScriptComponent.class);
        return component;
    }

    /**
     * A script that records each of the three window events — {@code On Warp Begin / Update / End},
     * Unreal's {@code OnWarpBegin/Update/End} on the notify.
     *
     * <p>Begin and end filter on the target's name, so a window aimed at something else is not heard;
     * update takes every window, so the empty filter is exercised too. {@code VanillaRootMotionGameTest} hears a body
     * with no mover through it.
     */
    static CompoundTag warpEventScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_BEGIN, new Vector2f(0, 0));
        GraphAuthoring.setFilter(begin, "target", TARGET);
        wire(model, begin, "next", setFrom(model, "begunOn", begin, "target", 300, 0), "trigger");

        NodeModel update = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_UPDATE, new Vector2f(0, 240));
        wire(model, update, "next", setFrom(model, "updatedFrom", update, "source", 300, 240), "trigger");

        NodeModel end = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_END, new Vector2f(0, 480));
        GraphAuthoring.setFilter(end, "target", TARGET);
        wire(model, end, "next", setFrom(model, "endedOn", end, "target", 300, 480), "trigger");

        NodeModel elsewhere = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_BEGIN, new Vector2f(0, 720));
        GraphAuthoring.setFilter(elsewhere, "target", "somebody_else");
        wire(model, elsewhere, "next", setFrom(model, "wrong", elsewhere, "target", 300, 720), "trigger");

        // so that "no warp event arrived" and "this graph never ran at all" are different failures, not the same null
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 960));
        wire(model, tick, "next", setFrom(model, "ticked", tick, "deltaSeconds", 300, 960), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    @Nullable
    private static Object scriptVariable(String name) {
        var runner = scripted == null ? null : scripted.runner();
        return runner == null ? null : runner.variable(name);
    }

    /**
     * Ticks until the script's graph is resolved and running.
     *
     * <p>A script resolves its asset on a tick, not when the tree is built. Playing the montage before that raises
     * the window's begin into a component with nothing to run yet, which drops it: not a defect, but a way for a test
     * to be about the wrong thing. The {@code ticked} variable is written by a {@code Tick} entry, so it separates
     * "the graph is loaded" from "the graph is running".
     */
    private static void letTheScriptResolve(GameTestHelper helper) {
        assertTrue(helper, "the script component rides beside the blueprint", scripted != null);
        for (int i = 0; i < 20 && scriptVariable("ticked") == null; i++) {
            frameThenTick(body);
        }
        assertTrue(helper, "its graph resolved and its Tick entry has run", scriptVariable("ticked") != null);
    }

    /** A warp window over the whole lunge, warping translation only. */
    private static NotifyEvent translationWindow() {
        return NotifyEvent.state(1, 0f, 1f, 0, new MotionWarpNotify(TARGET).setWarpRotation(false));
    }

    private static void play(AnimationBlueprintComponent component, Montage montage, GameTestHelper helper) {
        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        MovementComponent mover = ESEntityRuntime.mover(body);
        assertTrue(
                helper,
                "and queued its move",
                mover.state().layered.moves().stream().anyMatch(m -> m instanceof MontageRootMotionMove));
    }

    private static void runTheLunge() {
        for (int i = 0; i < 24; i++) {
            frameThenTick(body);
        }
    }

    /**
     * The unwarped lunge on this harness, as blocks per authored block. Every warped distance below is measured against
     * this control run on the same body rather than against the authored number, so the comparison holds whatever the
     * harness does to the unwarped travel.
     */
    private static float controlUnit(AnimationBlueprintComponent component, Montage montage, GameTestHelper helper) {
        double x0 = body.getX();
        double y0 = body.getY();
        double z0 = body.getZ();
        play(component, montage, helper);
        runTheLunge();
        float travelled = (float) (x0 - body.getX());
        assertTrue(
                helper,
                "the control lunge went about four blocks along −x: " + travelled,
                travelled > 3.3f && travelled < 4.3f);
        assertEq(helper, "and nothing sideways", 0f, (float) (body.getZ() - z0), 0.2f);
        body.setPos(x0, y0, z0);
        ESEntityRuntime.mover(body).state().stop();
        return travelled / 4f;
    }

    /** The lunge bent onto a target twice as far and off to the side; the window's own state on the move. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowBendsTheLungeOntoTheTarget(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        assertTrue(helper, "the body carries a motion warping component", warping != null);
        // first without a target: the window goes quiet and the lunge is the animation's
        float unit = controlUnit(component, montage, helper);
        double x0 = body.getX();
        double z0 = body.getZ();
        // facing +z, the lunge goes −x; the target is twice as far along it and two blocks to +z
        // Doubles all the way: a test world sits thirteen million blocks out, where a float holds a position to a
        // whole block, which is why every world position in the warp is a double
        assertTrue(
                helper,
                "the target was set",
                warping.addOrUpdateWarpTargetFromLocation(TARGET, x0 - 8, body.getY(), z0 + 2));

        play(component, montage, helper);
        frameThenTick(body);
        MovementComponent mover = ESEntityRuntime.mover(body);
        MontageRootMotionMove move = (MontageRootMotionMove) mover.state().layered.moves().stream()
                .filter(m -> m instanceof MontageRootMotionMove)
                .findFirst()
                .orElse(null);
        assertTrue(
                helper,
                "the move found the window",
                move != null && move.warping().windows().size() == 1);
        assertTrue(helper, "and is warping", move.warping().isWarping());
        assertTrue(
                helper,
                "the mover sampled the target into its env",
                mover.stateEnvWarpTargetsForTest().find(TARGET) != null);

        runTheLunge();
        assertEq(helper, "twice as far as the control lunge, along −x", -8f * unit, (float) (body.getX() - x0), 0.3f);
        assertEq(helper, "and two blocks to the side of it", 2f * unit, (float) (body.getZ() - z0), 0.3f);
        helper.succeed();
    }

    /**
     * A sequence's animation section puts its warp target on the body as it begins — at another of the sequence's
     * objects, followed — so the lunge lands on that object wherever it stands; ended, the section takes it off. The
     * body is the server's to move (no client steers it), so the server plays the section alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequencesAnimationIsBentOntoAnotherOfItsObjects(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_sequenced", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        float unit = controlUnit(component, montage, helper);
        double x0 = body.getX();
        double z0 = body.getZ();
        Pig victim = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
        victim.setNoGravity(true);
        victim.moveTo(x0 - 8 * unit, body.getY(), z0 + 2 * unit, 0f, 0f);

        AnimationTrack.Section section = AnimationTrack.Section.montage(MONTAGE_REF, 0f, 1.2f)
                .withWarps(List.of(AnimationTrack.Warp.at(TARGET, SequenceBinding.idOf("victim"))));
        Sequence sequence = Sequence.builder()
                .duration(1.5f)
                .role("attacker", attacker -> attacker.animation("", track -> track.section(section)))
                .role("victim", victimTracks -> {})
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("attacker", body)
                .bind("victim", victim)
                .origin(body.position(), 0f)
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        WarpTarget put = warping.findWarpTarget(TARGET);
        assertTrue(
                helper,
                "⭐ the section put its warp target on the body, following the victim",
                put != null && put.entityId() == victim.getId() && put.follow());

        runTheLunge();
        assertEq(helper, "⭐ the lunge landed on the victim, along −x", -8f * unit, (float) (body.getX() - x0), 0.3f);
        assertEq(helper, "and two blocks to the side, where it stands", 2f * unit, (float) (body.getZ() - z0), 0.3f);

        playing.stop();
        assertTrue(helper, "⭐ ended, the section takes its warp target off", warping.findWarpTarget(TARGET) == null);
        victim.discard();
        helper.succeed();
    }

    /** No component: nothing to warp toward, the window says so once, and the lunge is the animation's. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutAComponentTheLungeIsTheAnimations(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_plain", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, false, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        runTheLunge();
        assertEq(helper, "the four-block lunge, unwarped", -4f, (float) (body.getX() - x0), 0.35f);
        helper.succeed();
    }

    /** A target made from an entity is read every tick, stops short by its offset, and follows it when it moves. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFollowingTargetIsReadEveryTickAndStopsShortByItsOffset(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_follow", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        float unit = controlUnit(component, montage, helper);
        double x0 = body.getX();
        double z0 = body.getZ();
        // a second pig six blocks along the lunge; stop one block short of it, on our side
        var other = pig(helper, new BlockPos(0, 2, 3));
        other.setPos(x0 - 6, other.getY(), z0);
        assertTrue(
                helper,
                "the target follows the other pig",
                warping.addOrUpdateWarpTargetFromEntity(
                        TARGET, other, "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 0f), 0f));

        play(component, montage, helper);
        for (int i = 0; i < 10; i++) {
            frameThenTick(body);
        }
        WarpTargetOnTheMove(helper, x0 - 5f);
        // halfway through, the other pig steps two blocks further along the line
        other.setPos(x0 - 8, other.getY(), z0);
        for (int i = 0; i < 14; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "one block short of where the target went", -7f * unit, (float) (body.getX() - x0), 0.4f);
        assertEq(helper, "and on its line", 0f, (float) (body.getZ() - z0), 0.35f);
        helper.succeed();
    }

    /** Whom a finishing move is bent toward is dead by then, and there all the same until removed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFollowingTargetIsReadOffABodyThatHasDied(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_dead", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        double x0 = body.getX();
        var other = pig(helper, new BlockPos(0, 2, 3));
        other.setPos(x0 - 6, other.getY(), body.getZ());
        MotionWarpings.of(body)
                .addOrUpdateWarpTargetFromEntity(
                        TARGET, other, "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 0f), 0f);
        other.setHealth(0f);
        assertTrue(helper, "the other pig is dead, and not gone", !other.isAlive() && !other.isRemoved());

        play(component, montage, helper);
        for (int i = 0; i < 10; i++) {
            frameThenTick(body);
        }
        WarpTargetOnTheMove(helper, x0 - 5f);
        helper.succeed();
    }

    /** The resolved target, as the mover's last sample saw it, sits where the offset put it. */
    private static void WarpTargetOnTheMove(GameTestHelper helper, double expectedX) {
        var resolved = ESEntityRuntime.mover(body).stateEnvWarpTargetsForTest().find(TARGET);
        assertTrue(
                helper, "the following target was resolved for the solver", resolved != null && resolved.isFollowing());
        assertTrue(
                helper,
                "a block short of the other pig, on our side: " + resolved.x() + " vs " + expectedX,
                Math.abs(resolved.x() - expectedX) < 0.05);
    }

    /** A rotation warp of type Facing turns the body toward the target by the end of the window. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFacingWarpTurnsTheBodyTowardTheTarget(GameTestHelper helper) {
        Clip lunge = lunge();
        NotifyEvent window = NotifyEvent.state(
                1,
                0f,
                1f,
                0,
                new MotionWarpNotify(TARGET).setWarpTranslation(false).setRotationType(WarpRotationType.FACING));
        Montage montage = montageOf("warp_lunge_face", lunge, window);
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        double tx = body.getX() + 5;
        double tz = body.getZ() + 5;
        warping.addOrUpdateWarpTargetFromLocation(TARGET, tx, body.getY(), tz);
        MovementComponent mover = ESEntityRuntime.mover(body);
        float before = mover.state().yaw;

        play(component, montage, helper);
        runTheLunge();
        // the body moved along −x while turning; it faces where the target is from where it ended
        float expected = WarpMath.facingYaw(body.getX(), body.getZ(), tx, tz);
        assertTrue(
                helper,
                "the body turned from " + before + " to " + mover.state().yaw + ", target at " + expected,
                Math.abs(WarpMath.deltaAngleDeg(mover.state().yaw, expected)) < 6f);
        helper.succeed();
    }

    /** A Root Motion Scale window doubles the travel, with no target involved. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScaleWindowDoublesTheTravel(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf(
                "warp_lunge_scale", lunge, NotifyEvent.state(1, 0f, 1f, 0, new RootMotionScaleNotify(2f, 1f, 1f)));
        var component = onAWarpingPig(helper, montage, false, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        runTheLunge();
        assertEq(helper, "twice the four-block lunge", -8f, (float) (body.getX() - x0), 0.35f);
        helper.succeed();
    }

    /**
     * Remove All Warp Targets takes the targets' conditions with them, and only theirs: a condition waiting on a name
     * no target has yet stays for when one is added, as Unreal's {@code RemoveAllWarpTargets}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void removingEveryTargetKeepsAConditionWaitingForOne(GameTestHelper helper) {
        MotionWarpingComponent warping = new MotionWarpingComponent();
        warping.addOrUpdateWarpTargetFromLocation("here", 1, 2, 3);
        warping.addSwitchOffCondition(
                "here",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_ROOT_MOTION,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        1.5f));
        warping.addSwitchOffCondition(
                "later",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_ROOT_MOTION,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        1.5f));
        assertEq(helper, "one target removed", 1, warping.removeAllWarpTargets());
        assertTrue(
                helper,
                "and its condition with it",
                warping.switchOffConditions().of("here").isEmpty());
        assertEq(
                helper,
                "the one waiting for a target stays",
                1,
                warping.switchOffConditions().of("later").size());
        helper.succeed();
    }

    /** A distance condition that pauses root motion short of the target stops the body there. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDistanceConditionPausesTheLungeNearTheTarget(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_pause", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        double x0 = body.getX();
        warping.addOrUpdateWarpTargetFromLocation(TARGET, x0 - 6, body.getY(), body.getZ());
        // 1.6, not 1.5: the warped lunge's 0.3 a tick lands exactly 1.5 short, and a body stopped on the threshold
        // is let go by the slightest push outward, after the montage has ended with nothing to bring it back
        warping.addSwitchOffCondition(
                TARGET,
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_ROOT_MOTION,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        1.6f));

        play(component, montage, helper);
        runTheLunge();
        // the unwarped lunge goes four blocks: a window that never warped stops near here too
        assertEq(
                helper,
                "stopped the first tick within the distance, a block and a half short of the target",
                4.5f,
                (float) (x0 - body.getX()),
                0.05f);
        assertTrue(
                helper,
                "the target says root motion is paused",
                warping.findWarpTarget(TARGET).rootMotionPaused());
        helper.succeed();
    }

    /**
     * The component the mover warps against is looked up per entity and the answer remembered
     * ({@code MovementComponent.refreshWarpSources}); this is the test that the memo cannot go stale.
     *
     * <p>Three ways the answer changes, and only the first moves the entity's shape epoch: a component is added to
     * the live tree; a component is switched off ({@code Set Component Enabled} is a script node, so a body can lose
     * its warping mid-fight); and it is switched back on. The last two change no structure, which is why only a
     * running answer is remembered and an absent one is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRememberedWarpingComponentFollowsTheEntity(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_pairing", lunge, translationWindow());
        onAWarpingPig(helper, montage, false, lunge); // a mover, and no warping component yet
        MovementComponent mover = ESEntityRuntime.mover(body);
        frameThenTick(body);
        assertTrue(helper, "nothing to pair with yet", mover.warpSource() == null);

        // added to a live tree: a structural change, so the shape epoch moves
        MotionWarpingComponent added = new MotionWarpingComponent();
        mover.owner().addComponent(added);
        frameThenTick(body);
        assertEq(helper, "paired with the one that arrived", added, mover.warpSource());
        // and it is really the one being sampled, not just the one remembered
        added.addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 3, body.getY(), body.getZ());
        frameThenTick(body);
        assertEq(
                helper,
                "whose targets reach the solver",
                1,
                mover.stateEnvWarpTargetsForTest().all().size());

        // No structural change whatsoever: the shape epoch is the same before and after
        added.setEnabled(false);
        frameThenTick(body);
        assertTrue(helper, "a switched-off component is let go of", mover.warpSource() == null);
        assertEq(
                helper,
                "and its targets stop reaching the solver",
                0,
                mover.stateEnvWarpTargetsForTest().all().size());

        added.setEnabled(true);
        frameThenTick(body);
        assertEq(helper, "switched back on, it is found again", added, mover.warpSource());
        assertEq(
                helper,
                "targets and all",
                1,
                mover.stateEnvWarpTargetsForTest().all().size());
        helper.succeed();
    }

    /**
     * A body carrying two warping components says so once. {@code ESEntityRuntime.find} ranks
     * the controlling mount first and returns one, silently; the other's targets are never read, and
     * a script writing to it would look like a warp that does nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyCarryingTwoWarpingComponentsSaysSoOnce(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_two", lunge, translationWindow());
        onAWarpingPig(helper, montage, true, lunge);
        MovementComponent mover = ESEntityRuntime.mover(body);
        // names this test owns, so the key cannot have been said by an earlier one
        ESObject root = mover.owner();
        root.setName("WarpPairOuter");
        String key = MovementComponent.warpComponentsKey("WarpPairOuter, WarpPairSpare");
        assertTrue(helper, "nothing said yet", !WarnOnce.said(key));
        frameThenTick(body);
        assertTrue(helper, "one component is not a problem", !WarnOnce.said(key));

        ESObject spare = new ESObject("WarpPairSpare");
        spare.addComponent(new MotionWarpingComponent());
        root.addChild(spare);
        frameThenTick(body);
        assertTrue(helper, "two of them says so, naming where they sit", WarnOnce.said(key));
        assertEq(
                helper,
                "and the one on the root is still the one used",
                root.getComponent(MotionWarpingComponent.class),
                mover.warpSource());
        helper.succeed();
    }

    /**
     * A component that outranks the remembered one replaces it, though the remembered one is
     * still running — the half of the memo's key that a liveness check cannot cover.
     *
     * <p>The search returns the nearest match from the mount's root downwards, so one added to the
     * root outranks one already sitting on a child. Nothing about the child's component changed:
     * only the entity's shape did, which is the whole reason the shape is in the key.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNearerWarpingComponentReplacesTheRememberedOne(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_rank", lunge, translationWindow());
        onAWarpingPig(helper, montage, false, lunge);
        MovementComponent mover = ESEntityRuntime.mover(body);
        ESObject root = mover.owner();
        ESObject deep = new ESObject("WarpRankDeep");
        MotionWarpingComponent onTheChild = new MotionWarpingComponent();
        deep.addComponent(onTheChild);
        root.addChild(deep);
        frameThenTick(body);
        assertEq(helper, "the only one there is, however deep", onTheChild, mover.warpSource());

        MotionWarpingComponent onTheRoot = new MotionWarpingComponent();
        root.addComponent(onTheRoot);
        frameThenTick(body);
        assertTrue(
                helper, "the child's is still running, so nothing about it says to look again", onTheChild.isActive());
        assertEq(helper, "and yet the nearer one is what the search returns now", onTheRoot, mover.warpSource());
        helper.succeed();
    }

    /**
     * A script hears a window begin, update and end: the three entry nodes end to end, which
     * nothing else in any suite reaches.
     *
     * <p>The name filter is part of the claim: a handler aimed at another target's name never runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsAWindowBeginUpdateAndEnd(GameTestHelper helper) {
        Clip lunge = lunge();
        // the window is the first half, so the playhead leaves it while the montage plays on
        Montage montage = montageOf(
                "warp_events",
                lunge,
                NotifyEvent.state(1, 0f, 0.5f, 0, new MotionWarpNotify(TARGET).setWarpRotation(false)));
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        runTheLunge();
        assertEq(
                helper,
                "On Warp Begin ran, and knows which target the window was aimed at",
                TARGET,
                scriptVariable("begunOn"));
        assertEq(
                helper,
                "On Warp Update ran, and knows which asset the window came off",
                montage.name(),
                scriptVariable("updatedFrom"));
        assertEq(helper, "On Warp End ran when the playhead left the window", TARGET, scriptVariable("endedOn"));
        assertTrue(helper, "and the handler filtered to another name never ran", scriptVariable("wrong") == null);
        helper.succeed();
    }

    /**
     * An interrupted montage still ends its open windows.
     *
     * <p>A window ends by itself when the playhead leaves it, which a montage cut short never reaches. The animation
     * layer cancels the whole root-motion move on a montage ending, so without {@code LayeredMove.onRemoved} the begin
     * is heard and the end never is: a script that takes something on begin and gives it back on end (invulnerability
     * during a lunge) keeps it for ever the first time the player is staggered mid-lunge.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInterruptedMontageStillEndsItsOpenWindows(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_interrupted", lunge, translationWindow()); // the whole clip
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        boolean everWarped = false;
        for (int i = 0; i < 6; i++) {
            frameThenTick(body);
            for (var move : ESEntityRuntime.mover(body).state().layered.moves()) {
                everWarped |=
                        move instanceof MontageRootMotionMove m && m.warping().isWarping();
            }
        }
        assertTrue(helper, "the window was open at some point", everWarped);
        assertEq(helper, "the window is open and the script heard it", TARGET, scriptVariable("begunOn"));
        assertTrue(helper, "and has not heard it end, because it has not", scriptVariable("endedOn") == null);

        // Not the same tick: the montage's end is dispatched by the animation update, which runs
        // after the mover has already drained this tick's events, so the end lands on the next one
        component.montages().stop(0f, montage);
        for (int i = 0; i < 4 && scriptVariable("endedOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "cutting the montage short ends the window", TARGET, scriptVariable("endedOn"));
        assertTrue(
                helper,
                "and the move is gone with it",
                ESEntityRuntime.mover(body).state().layered.moves().stream()
                        .noneMatch(move -> move instanceof MontageRootMotionMove));
        helper.succeed();
    }

    /**
     * And so does a body whose moves are cleared out from under it: the same claim as the test above, through the
     * other door.
     *
     * <p>That one cuts the montage; this one runs what the shipped {@code Cancel Movement Effects} node runs,
     * {@code MovementComponent.clearLayeredMoves}. They read like the same path and were not: a cancel is a request
     * that the group's flush carries out, and flush is where a move is told it is going, while clearing used to empty
     * the list directly and skip all of it. A lunge ended that way fired {@code On Warp Begin} and never
     * {@code On Warp End}, silently. The deferred cancel and {@code onRemoved} were each right alone and nothing
     * failed when they met, which is why this test exists rather than only a fix.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void clearingEveryMoveAlsoEndsAnOpenWindow(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_cleared", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        for (int i = 0; i < 6 && scriptVariable("begunOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "the window is open and the script heard it", TARGET, scriptVariable("begunOn"));
        assertTrue(helper, "and has not heard it end, because it has not", scriptVariable("endedOn") == null);

        assertTrue(
                helper,
                "there is something to clear",
                ESEntityRuntime.mover(body).clearLayeredMoves());
        // the cancel is a request; the flush that carries it out is the next generate
        for (int i = 0; i < 4 && scriptVariable("endedOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "clearing every move ends the window too", TARGET, scriptVariable("endedOn"));
        assertTrue(
                helper,
                "and the move is gone with it",
                ESEntityRuntime.mover(body).state().layered.moves().stream()
                        .noneMatch(move -> move instanceof MontageRootMotionMove));
        helper.succeed();
    }

    // ---- from a script: the component's own functions (doc 47) ----

    /** How far the aiming script's switch-off condition lets the target get. */
    private static final float GIVE_UP = 12f;

    /**
     * The sword's aim, every tick: the last target dropped (its conditions with it), the nearest living thing but the
     * body made the target — followed, stopped a block short of on the line back — with a condition giving it up past
     * {@link #GIVE_UP} blocks; then read back through the target's own function. The drop at the head is what keeps a
     * tick's condition from piling onto the last one's.
     */
    private static CompoundTag aimScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel drop = GraphAuthoring.addFunction(
                model, MotionWarpingComponent.class, "removeWarpTarget", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(drop, "name", TARGET);
        wire(model, tick, "next", drop, "trigger");

        NodeModel me = GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 300));
        NodeModel world = GraphAuthoring.addFunction(model, ScriptContext.class, "getLevel", new Vector2f(0, 400));
        NodeModel about = addNode(model, EntityInfoNode.class, new Vector2f(300, 300));
        wire(model, me, MemberNodes.RESULT, about, "target");
        NodeModel where = GraphAuthoring.addBlock(model, about, EntityInfoBlocks.Position.class);
        NodeModel nearest = addNode(model, NearestEntityNode.class, new Vector2f(600, 300));
        wire(model, world, MemberNodes.RESULT, nearest, "level");
        wire(model, where, "value", nearest, "center");
        wire(model, me, MemberNodes.RESULT, nearest, "exclude");
        GraphAuthoring.setInputConstant(nearest, "radius", 5.0);
        GraphAuthoring.setInputConstant(nearest, "livingOnly", true);

        NodeModel add = GraphAuthoring.addFunction(
                model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromEntity", new Vector2f(600, 0));
        GraphAuthoring.setInputConstant(add, "name", TARGET);
        GraphAuthoring.setInputConstant(add, "follow", true);
        GraphAuthoring.setInputConstant(add, "direction", OffsetDirection.TARGET_TO_OWNER);
        GraphAuthoring.setInputConstant(add, "offset", new Vector3f(1f, 0f, 0f));
        wire(model, nearest, "out", add, "entity");
        wire(model, drop, "next", add, "trigger");

        NodeModel tooFar = GraphAuthoring.addFunction(
                model, MotionWarpings.class, "createSwitchOffDistanceCondition", new Vector2f(600, 600));
        GraphAuthoring.setInputConstant(tooFar, "effect", SwitchOffEffect.CANCEL_WARPING);
        GraphAuthoring.setInputConstant(tooFar, "operator", DistanceCondition.Op.GREATER_THAN);
        GraphAuthoring.setInputConstant(tooFar, "axes", DistanceCondition.Axes.IGNORE_VERTICAL);
        GraphAuthoring.setInputConstant(tooFar, "distance", GIVE_UP);
        NodeModel giveUp = GraphAuthoring.addFunction(
                model, MotionWarpingComponent.class, "addSwitchOffCondition", new Vector2f(900, 0));
        GraphAuthoring.setInputConstant(giveUp, "targetName", TARGET);
        wire(model, tooFar, MemberNodes.RESULT, giveUp, "condition");
        wire(model, add, "next", giveUp, "trigger");

        NodeModel found = GraphAuthoring.addFunction(
                model, MotionWarpingComponent.class, "findWarpTarget", new Vector2f(900, 300));
        GraphAuthoring.setInputConstant(found, "name", TARGET);
        NodeModel following =
                GraphAuthoring.addFunction(model, WarpTarget.class, "isWarpTargetFollowing", new Vector2f(1200, 300));
        wire(model, found, MemberNodes.RESULT, following, "target");
        NodeModel keep = setFrom(model, "following", following, MemberNodes.RESULT, 1200, 0);
        // Find Warp Target has execution pins, as Unreal's: it runs in the line, and what it found is read after
        wire(model, giveUp, "next", found, "trigger");
        wire(model, found, "next", keep, "trigger");
        wire(model, keep, "next", setFrom(model, "ticked", tick, "deltaSeconds", 1500, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A weapon's script aims its wearer's lunge: Unreal's {@code AddOrUpdateWarpTargetFromComponent},
     * {@code CreateSwitchOffDistanceCondition} and {@code AddSwitchOffCondition} as the component's own functions, the
     * target pin unwired: the body's Motion Warping component is found from the child object the script is on, as
     * the sword's lunge needs it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWeaponsScriptAimsItsWearersWarp(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_aimed", lunge, translationWindow());
        onAWarpingPig(helper, montage, true, aimScript(), true, lunge);
        var other = pig(helper, new BlockPos(3, 2, 3));
        letTheScriptResolve(helper);
        frameThenTick(body);

        MotionWarpingComponent warping = MotionWarpings.of(body);
        WarpTarget target = warping.findWarpTarget(TARGET);
        assertTrue(helper, "the script put the target on the wearer's component", target != null);
        assertEq(helper, "on the other pig", other.getId(), target.entityId());
        assertTrue(helper, "following it", target.isFollowing());
        assertEq(
                helper,
                "stopping short on the line back to the body",
                OffsetDirection.TARGET_TO_OWNER,
                target.offsetDirection());
        assertEq(helper, "a block short", 1f, target.locationOffset().x, 1e-6f);
        List<SwitchOffCondition> conditions = warping.switchOffConditions().of(TARGET);
        assertEq(
                helper,
                "one condition however many ticks it ran — the drop takes the last one's",
                1,
                conditions.size());
        assertTrue(helper, "a distance condition", conditions.get(0) instanceof DistanceCondition);
        DistanceCondition tooFar = (DistanceCondition) conditions.get(0);
        assertEq(helper, "what the pins said: farther than", DistanceCondition.Op.GREATER_THAN, tooFar.op);
        assertEq(helper, "horizontally", DistanceCondition.Axes.IGNORE_VERTICAL, tooFar.axes);
        assertEq(helper, "twelve blocks", GIVE_UP, tooFar.distance, 1e-6f);
        assertEq(helper, "cancelling the warp", SwitchOffEffect.CANCEL_WARPING, tooFar.effect);
        assertTrue(
                helper,
                "measured against the target it sits on — the pin's own default",
                tooFar.useWarpTargetAsLocation);
        assertEq(helper, "and read back through the target's own function", true, scriptVariable("following"));
        helper.succeed();
    }

    /** A body with no Motion Warping component: the script's calls are dropped, and it is said, once, what to add. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithoutWarpingIsToldWhatToAdd(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Montage montage = montageOf("warp_unaimed", lunge, translationWindow());
        onAWarpingPig(helper, montage, false, aimScript(), true, lunge);
        pig(helper, new BlockPos(3, 2, 3));
        letTheScriptResolve(helper);
        assertTrue(
                helper,
                "the drop said the body has no warping",
                WarnOnce.said("target-none:Remove Warp Target:weapon"));
        assertTrue(
                helper,
                "and so did the add",
                WarnOnce.said("target-none:Add Or Update Warp Target From Entity:weapon"));
        assertEq(helper, "the script ran on past them", false, scriptVariable("following"));
        helper.succeed();
    }

    /**
     * The two questions a warp asks a script — Unreal's {@code BP_ProcessRootMotion} and {@code BP_Check} — each
     * answered by its entry's run through the call's own function; asked of another event, nobody answers; and the
     * answer given outside an entry reaches nothing and says so.
     */
    private static CompoundTag answeringScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel bend = GraphAuthoring.addEvent(model, WarpEvents.ON_ROOT_MOTION, new Vector2f(0, 0));
        GraphAuthoring.setFilter(bend, "event", "bend");
        NodeModel travel = GraphAuthoring.addFunction(
                model, WarpEvents.RootMotionCall.class, "setRootMotion", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(travel, "travel", new Vector3f(1f, 2f, 3f));
        GraphAuthoring.setInputConstant(travel, "yaw", 45f);
        wire(model, bend, "next", travel, "trigger");

        NodeModel judge = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_CONDITION, new Vector2f(0, 300));
        GraphAuthoring.setFilter(judge, "event", "judge");
        NodeModel holds = GraphAuthoring.addFunction(
                model, WarpEvents.ConditionCall.class, "setWarpCondition", new Vector2f(300, 300));
        GraphAuthoring.setInputConstant(holds, "holds", true);
        wire(model, judge, "next", holds, "trigger");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 600));
        NodeModel stray = GraphAuthoring.addFunction(
                model, WarpEvents.RootMotionCall.class, "setRootMotion", new Vector2f(300, 600));
        wire(model, tick, "next", stray, "trigger");
        wire(model, stray, "next", setFrom(model, "ticked", tick, "deltaSeconds", 600, 600), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptAnswersTheWarpsQuestions(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Montage montage = montageOf("warp_answered", lunge, translationWindow());
        onAWarpingPig(helper, montage, true, answeringScript(), lunge);
        letTheScriptResolve(helper);
        WarpEvents events = ESEntityRuntime.mover(body).warpEvents();

        WarpContext tick = new WarpContext();
        tick.dt = 0.05f;
        tick.yawDeltaDeg = 5f;
        tick.body.set(body.getX(), body.getY(), body.getZ());
        float[] delta = {0.5f, 0f, 0f};
        assertTrue(helper, "On Root Motion answered", events.process("bend", tick, delta));
        assertEq(helper, "with the travel Set Root Motion was given", 1f, delta[0], 1e-6f);
        assertEq(helper, "all of it", 2f, delta[1], 1e-6f);
        assertEq(helper, "every axis", 3f, delta[2], 1e-6f);
        assertEq(helper, "and the turn", 45f, tick.yawDeltaDeg, 1e-6f);
        float[] untouched = {0.5f, 0f, 0f};
        assertTrue(helper, "another event is nobody's to answer", !events.process("sway", tick, untouched));
        assertEq(helper, "and its travel stands", 0.5f, untouched[0], 1e-6f);

        ConditionContext judged = new ConditionContext(new Vector3d(), 0f, new Vector3d(1, 0, 0), 0f, null);
        assertTrue(helper, "On Warp Condition answered that it holds", events.check("judge", judged));
        assertTrue(helper, "another event does not hold", !events.check("weigh", judged));
        assertTrue(
                helper,
                "Set Root Motion outside an entry reached nothing, and said so",
                WarnOnce.said("target-none:Set Root Motion:" + scripted.owner().name()));
        helper.succeed();
    }

    /**
     * A script reads what a montage would do before it plays it: Unreal's {@code UMotionWarpingUtilities} as script
     * functions, the montage named by reference and resolved through
     * the script's own library, its clips with it: how far the lunge carries the body, how far it turns it, and its
     * windows. The snow sword aims every move this way (where it would land, then a target looked for there).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptReadsWhereAMontageWouldLand(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        NotifyEvent other = NotifyEvent.state(2, 0.5f, 0.25f, 0, new MotionWarpNotify("somebody_else"));
        Montage montage = montageOf("warp_read", lunge, translationWindow(), other);
        onAWarpingPig(helper, montage, true, readingScript(), lunge);
        letTheScriptResolve(helper);

        assertEq(
                helper,
                "Extract Root Motion From Animation: the whole lunge is four blocks",
                4f,
                ((Number) scriptVariable("reach")).floatValue(),
                1e-3f);
        assertEq(helper, "and half of it two", 2f, ((Number) scriptVariable("halfway")).floatValue(), 1e-3f);
        assertEq(
                helper,
                "Extract Root Motion Yaw From Animation: a lunge that never turns turns nothing",
                0f,
                ((Number) scriptVariable("turn")).floatValue(),
                1e-3f);
        assertEq(
                helper,
                "Get Motion Warping Windows From Animation: both windows",
                2,
                ((Number) scriptVariable("windows")).intValue());
        assertEq(
                helper,
                "… For Warp Target: the one toward the target",
                1,
                ((Number) scriptVariable("toTarget")).intValue());
        assertEq(
                helper,
                "and it is the one over the whole lunge",
                1f,
                ((Number) scriptVariable("toTargetEnds")).floatValue(),
                1e-3f);
        assertEq(
                helper,
                "a montage the library does not have carries nothing",
                0f,
                ((Number) scriptVariable("nowhere")).floatValue(),
                1e-6f);
        assertTrue(
                helper,
                "and that is said",
                WarnOnce.said("warp-utility-montage:Extract Root Motion From Animation:no_such_montage"));
        helper.succeed();
    }

    /** On every tick: the four utilities on {@link #MONTAGE_REF}, and the first on a montage nobody has. */
    private static CompoundTag readingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));

        NodeModel whole = extract(model, MONTAGE_REF, 1f, 0, 300);
        NodeModel reach = length(model, whole, 300, 300);
        NodeModel half = extract(model, MONTAGE_REF, 0.5f, 0, 600);
        NodeModel halfway = length(model, half, 300, 600);
        NodeModel turn = GraphAuthoring.addFunction(
                model, MotionWarpings.class, "extractRootMotionYawFromAnimation", new Vector2f(0, 900));
        GraphAuthoring.setInputConstant(turn, "animation", MONTAGE_REF);
        GraphAuthoring.setInputConstant(turn, "startTime", 0f);
        GraphAuthoring.setInputConstant(turn, "endTime", 1f);
        NodeModel all = GraphAuthoring.addFunction(
                model, MotionWarpings.class, "getMotionWarpingWindowsFromAnimation", new Vector2f(0, 1200));
        GraphAuthoring.setInputConstant(all, "animation", MONTAGE_REF);
        NodeModel windows = size(model, all, 300, 1200);
        NodeModel toTarget = GraphAuthoring.addFunction(
                model,
                MotionWarpings.class,
                "getMotionWarpingWindowsForWarpTargetFromAnimation",
                new Vector2f(0, 1500));
        GraphAuthoring.setInputConstant(toTarget, "animation", MONTAGE_REF);
        GraphAuthoring.setInputConstant(toTarget, "warpTargetName", TARGET);
        NodeModel targeted = size(model, toTarget, 300, 1500);
        // the element type first: the output is defined from it
        NodeModel first = addNode(model, ListGetNode.class, new Vector2f(300, 1700));
        setOption(first, "type", MotionWarpingWindowData.class.getName());
        wire(model, toTarget, MemberNodes.RESULT, first, "list");
        GraphAuthoring.setInputConstant(first, "index", 0);
        NodeModel ends = GraphAuthoring.addBreak(model, MotionWarpingWindowData.class, new Vector2f(600, 1700));
        wire(model, first, "value", ends, MemberNodes.STRUCT);
        NodeModel missing = extract(model, "no_such_montage", 1f, 0, 1900);
        NodeModel nowhere = length(model, missing, 300, 1900);

        // with execution pins, as Unreal's: each runs in the line, and what it answered is read after
        NodeModel last = tick;
        for (NodeModel call : new NodeModel[] {whole, half, turn, all, toTarget, missing}) {
            wire(model, last, "next", call, "trigger");
            last = call;
        }
        NodeModel set = setFrom(model, "reach", reach, "out", 900, 0);
        wire(model, last, "next", set, "trigger");
        last = set;
        Object[][] rest = {
            {"halfway", halfway, "out"},
            {"turn", turn, MemberNodes.RESULT},
            {"windows", windows, "size"},
            {"toTarget", targeted, "size"},
            {"toTargetEnds", ends, "endTime"},
            {"nowhere", nowhere, "out"},
            {"ticked", tick, "deltaSeconds"}
        };
        for (int i = 0; i < rest.length; i++) {
            NodeModel next = setFrom(
                    model, (String) rest[i][0], (NodeModel) rest[i][1], (String) rest[i][2], 900 + 300 * (i + 1), 0);
            wire(model, last, "next", next, "trigger");
            last = next;
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel extract(CustomGraphModelImpl model, String montage, float to, float x, float y) {
        NodeModel node = GraphAuthoring.addFunction(
                model, MotionWarpings.class, "extractRootMotionFromAnimation", new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, "animation", montage);
        GraphAuthoring.setInputConstant(node, "startTime", 0f);
        GraphAuthoring.setInputConstant(node, "endTime", to);
        return node;
    }

    private static NodeModel length(CustomGraphModelImpl model, NodeModel vector, float x, float y) {
        NodeModel node = addNode(model, VectorNodes.Length.class, new Vector2f(x, y));
        wire(model, vector, MemberNodes.RESULT, node, "in");
        return node;
    }

    private static NodeModel size(CustomGraphModelImpl model, NodeModel list, float x, float y) {
        NodeModel node = addNode(model, ListSizeNode.class, new Vector2f(x, y));
        wire(model, list, MemberNodes.RESULT, node, "list");
        return node;
    }
}
