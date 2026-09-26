package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.core.warp.WarpMath;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsMotionWarpingNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.notify.RootMotionScaleNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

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
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * Motion warping on a body in the world (doc 34): a montage's lunge bent onto a warp target the
 * body carries, through the real component, the real notify and the real mover.
 *
 * <p>Every body here faces {@code +z} (yaw 0), so the model's {@code +x} — the lunge's direction —
 * is the world's {@code −x}, as {@code MontageMoverGameTest} checks. The driver advances the
 * montage a sixtieth and the mover a twentieth per call, so a one-second lunge is twenty calls of
 * travel; what is asserted is where the body ended up.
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
    private static AnimationBlueprintComponent onAWarpingPig(GameTestHelper helper, Montage montage, boolean warping,
                                                              Clip... clips) {
        return onAWarpingPig(helper, montage, warping, null, clips);
    }

    private static final String SCRIPT_REF = "warp_events_script";
    /** The script on the last body built with one, for a test to read its variables. */
    private static ScriptComponent scripted;

    /**
     * The same, carrying a script as well — for the three window events, which are user-facing nodes
     * and reach nothing else in any suite.
     */
    private static AnimationBlueprintComponent onAWarpingPig(GameTestHelper helper, Montage montage, boolean warping,
                                                             @org.jetbrains.annotations.Nullable CompoundTag script,
                                                             Clip... clips) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(6, 2, 3));
        pig.setYRot(0f);
        if (pig instanceof net.minecraft.world.entity.LivingEntity living) {
            living.yBodyRot = 0f;
            living.yBodyRotO = 0f;
        }
        var component = giveBlueprint(pig, slotBlueprint(),
                clipLibrary(ref -> {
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
                        root.addComponent(carried);
                    }
                });
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "the entity's mover is on the same tree", ESEntityRuntime.mover(pig) != null);
        body = pig;
        scripted = component.owner().getComponent(ScriptComponent.class);
        return component;
    }

    /**
     * A script that records each of the three window events — {@code On Warp Begin / Update / End},
     * Unreal's {@code OnWarpBegin/Update/End} on the notify.
     *
     * <p>Begin and end filter on the target's name, so a window aimed at something else is not heard;
     * update takes every window, so the empty filter is exercised too.
     */
    private static CompoundTag warpEventScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_BEGIN, new Vector2f(0, 0));
        setOption(begin, EsMotionWarpingNodes.NAME_PIN, TARGET);
        wire(model, begin, "next", setFrom(model, "begunOn", begin, "target", 300, 0), "trigger");

        NodeModel update = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_UPDATE, new Vector2f(0, 240));
        wire(model, update, "next", setFrom(model, "updatedFrom", update, "source", 300, 240), "trigger");

        NodeModel end = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_END, new Vector2f(0, 480));
        setOption(end, EsMotionWarpingNodes.NAME_PIN, TARGET);
        wire(model, end, "next", setFrom(model, "endedOn", end, "target", 300, 480), "trigger");

        NodeModel elsewhere = GraphAuthoring.addEvent(model, WarpEvents.ON_WARP_BEGIN, new Vector2f(0, 720));
        setOption(elsewhere, EsMotionWarpingNodes.NAME_PIN, "somebody_else");
        wire(model, elsewhere, "next", setFrom(model, "wrong", elsewhere, "target", 300, 720), "trigger");

        // ⚠️ So that "no warp event arrived" and "this graph never ran at all" are different
        // failures rather than the same null
        NodeModel tick = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.Tick.class,
                new Vector2f(0, 960));
        wire(model, tick, "next", setFrom(model, "ticked", tick, "deltaSeconds", 300, 960), "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    @org.jetbrains.annotations.Nullable
    private static Object scriptVariable(String name) {
        var runner = scripted == null ? null : scripted.runner();
        return runner == null ? null : runner.variable(name);
    }

    /**
     * Ticks until the script's graph is resolved and running.
     *
     * <p>⚠️ A script resolves its asset <b>on a tick</b>, not when the tree is built. Playing the
     * montage before that raises the window's begin into a component that has nothing to run yet and
     * drops it — which is not a defect (there is genuinely nothing to run) but is a way for a test to
     * be about the wrong thing. The {@code ticked} variable is written by a {@code Tick} entry, so it
     * separates "the graph is loaded" from "the graph is running".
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
        assertTrue(helper, "and queued its move",
                mover.state().layered.moves().stream().anyMatch(m -> m instanceof MontageRootMotionMove));
    }

    private static void runTheLunge() {
        for (int i = 0; i < 24; i++) {
            frameThenTick(body);
        }
    }

    /**
     * The unwarped lunge on this harness, as blocks per authored block: the test driver's frame and
     * tick clocks do not agree exactly ({@code MontageMoverGameTest} allows the same slack), so
     * every warped distance below is measured against a control run on the same body rather than
     * against the authored number.
     */
    private static float controlUnit(AnimationBlueprintComponent component, Montage montage, GameTestHelper helper) {
        double x0 = body.getX();
        double y0 = body.getY();
        double z0 = body.getZ();
        play(component, montage, helper);
        runTheLunge();
        float travelled = (float) (x0 - body.getX());
        assertTrue(helper, "the control lunge went about four blocks along −x: " + travelled,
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
        // ⚠️ Doubles all the way: a test world sits thirteen million blocks out, where a float
        // holds a position to a whole block — the reason every world position in the warp is a double
        assertTrue(helper, "the target was set", warping.addOrUpdateWarpTargetFromLocation(TARGET,
                x0 - 8, body.getY(), z0 + 2));

        play(component, montage, helper);
        frameThenTick(body);
        MovementComponent mover = ESEntityRuntime.mover(body);
        MontageRootMotionMove move = (MontageRootMotionMove) mover.state().layered.moves().stream()
                .filter(m -> m instanceof MontageRootMotionMove).findFirst().orElse(null);
        assertTrue(helper, "the move found the window", move != null && move.warping().windows().size() == 1);
        assertTrue(helper, "and is warping", move.warping().isWarping());
        assertTrue(helper, "the mover sampled the target into its env",
                mover.stateEnvWarpTargetsForTest().find(TARGET) != null);

        runTheLunge();
        assertEq(helper, "twice as far as the control lunge, along −x", -8f * unit, (float) (body.getX() - x0), 0.3f);
        assertEq(helper, "and two blocks to the side of it", 2f * unit, (float) (body.getZ() - z0), 0.3f);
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
        assertTrue(helper, "the target follows the other pig", warping.addOrUpdateWarpTargetFromEntity(TARGET, other,
                "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 0f), 0f));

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

    /** The resolved target, as the mover's last sample saw it, sits where the offset put it. */
    private static void WarpTargetOnTheMove(GameTestHelper helper, double expectedX) {
        var resolved = ESEntityRuntime.mover(body).stateEnvWarpTargetsForTest().find(TARGET);
        assertTrue(helper, "the following target was resolved for the solver", resolved != null && resolved.isFollowing());
        assertTrue(helper, "a block short of the other pig, on our side: " + resolved.x() + " vs " + expectedX,
                Math.abs(resolved.x() - expectedX) < 0.05);
    }

    /** A rotation warp of type Facing turns the body toward the target by the end of the window. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFacingWarpTurnsTheBodyTowardTheTarget(GameTestHelper helper) {
        Clip lunge = lunge();
        NotifyEvent window = NotifyEvent.state(1, 0f, 1f, 0,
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
        assertTrue(helper, "the body turned from " + before + " to " + mover.state().yaw + ", target at " + expected,
                Math.abs(WarpMath.deltaAngleDeg(mover.state().yaw, expected)) < 6f);
        helper.succeed();
    }

    /** A Root Motion Scale window doubles the travel, with no target involved. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScaleWindowDoublesTheTravel(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_scale", lunge,
                NotifyEvent.state(1, 0f, 1f, 0, new RootMotionScaleNotify(2f, 1f, 1f)));
        var component = onAWarpingPig(helper, montage, false, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        runTheLunge();
        assertEq(helper, "twice the four-block lunge", -8f, (float) (body.getX() - x0), 0.35f);
        helper.succeed();
    }

    /** A distance condition that pauses root motion within a block stops the body there. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDistanceConditionPausesTheLungeNearTheTarget(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_lunge_pause", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, lunge);
        MotionWarpingComponent warping = MotionWarpings.of(body);
        double x0 = body.getX();
        warping.addOrUpdateWarpTargetFromLocation(TARGET, x0 - 6, body.getY(), body.getZ());
        warping.addSwitchOffCondition(TARGET, new DistanceCondition(SwitchOffEffect.PAUSE_ROOT_MOTION,
                DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.IGNORE_VERTICAL, 1.5f));

        play(component, montage, helper);
        runTheLunge();
        float travelled = (float) (x0 - body.getX());
        assertTrue(helper, "stopped a block and a half short of the target, not on it: " + travelled,
                travelled > 3.9f && travelled < 4.9f);
        assertTrue(helper, "the target says root motion is paused",
                warping.findWarpTarget(TARGET).rootMotionPaused());
        helper.succeed();
    }

    /**
     * <b>The component the mover warps against is looked up per entity, and the answer is
     * remembered</b> ({@code MovementComponent.refreshWarpSources}) — so this is the test that the
     * memo cannot go stale.
     *
     * <p>Three ways the answer changes, and only the first one moves the entity's shape epoch:
     * a component is <b>added</b> to the live tree; a component is <b>switched off</b>
     * ({@code Set Component Enabled} is a script node, so a body can lose its warping mid-fight);
     * and it is switched back <b>on</b>. The last two change no structure at all, which is why only
     * a running answer is remembered and an absent one is not remembered at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRememberedWarpingComponentFollowsTheEntity(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_pairing", lunge, translationWindow());
        onAWarpingPig(helper, montage, false, lunge);   // a mover, and no warping component yet
        MovementComponent mover = ESEntityRuntime.mover(body);
        frameThenTick(body);
        assertTrue(helper, "nothing to pair with yet", mover.warpComponentForTest() == null);

        // added to a live tree: a structural change, so the shape epoch moves
        MotionWarpingComponent added = new MotionWarpingComponent();
        mover.owner().addComponent(added);
        frameThenTick(body);
        assertEq(helper, "paired with the one that arrived", added, mover.warpComponentForTest());
        // and it is really the one being sampled, not just the one remembered
        added.addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 3, body.getY(), body.getZ());
        frameThenTick(body);
        assertEq(helper, "whose targets reach the solver", 1,
                mover.stateEnvWarpTargetsForTest().all().size());

        // ⚠️ No structural change whatsoever: the shape epoch is the same before and after
        added.setEnabled(false);
        frameThenTick(body);
        assertTrue(helper, "a switched-off component is let go of", mover.warpComponentForTest() == null);
        assertEq(helper, "and its targets stop reaching the solver", 0,
                mover.stateEnvWarpTargetsForTest().all().size());

        added.setEnabled(true);
        frameThenTick(body);
        assertEq(helper, "switched back on, it is found again", added, mover.warpComponentForTest());
        assertEq(helper, "targets and all", 1, mover.stateEnvWarpTargetsForTest().all().size());
        helper.succeed();
    }

    /**
     * A body carrying <b>two</b> warping components says so once. {@code ESEntityRuntime.find} ranks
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
        assertEq(helper, "and the one on the root is still the one used",
                root.getComponent(MotionWarpingComponent.class), mover.warpComponentForTest());
        helper.succeed();
    }

    /**
     * A component that <b>outranks</b> the remembered one replaces it, though the remembered one is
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
        assertEq(helper, "the only one there is, however deep", onTheChild, mover.warpComponentForTest());

        MotionWarpingComponent onTheRoot = new MotionWarpingComponent();
        root.addComponent(onTheRoot);
        frameThenTick(body);
        assertTrue(helper, "the child's is still running, so nothing about it says to look again",
                onTheChild.isActive());
        assertEq(helper, "and yet the nearer one is what the search returns now", onTheRoot,
                mover.warpComponentForTest());
        helper.succeed();
    }

    /**
     * <b>A script hears a window begin, update and end</b> — the three entry nodes end to end, which
     * nothing else in any suite reaches.
     *
     * <p>The name filter is part of the claim: a handler aimed at another target's name never runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsAWindowBeginUpdateAndEnd(GameTestHelper helper) {
        Clip lunge = lunge();
        // the window is the first half, so the playhead leaves it while the montage plays on
        Montage montage = montageOf("warp_events", lunge,
                NotifyEvent.state(1, 0f, 0.5f, 0, new MotionWarpNotify(TARGET).setWarpRotation(false)));
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET,
                body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        runTheLunge();
        assertEq(helper, "On Warp Begin ran, and knows which target the window was aimed at",
                TARGET, scriptVariable("begunOn"));
        assertEq(helper, "On Warp Update ran, and knows which asset the window came off",
                montage.name(), scriptVariable("updatedFrom"));
        assertEq(helper, "On Warp End ran when the playhead left the window", TARGET, scriptVariable("endedOn"));
        assertTrue(helper, "and the handler filtered to another name never ran",
                scriptVariable("wrong") == null);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>An interrupted montage still ends its open windows.</b>
     *
     * <p>A window ends by itself when the playhead leaves it — which a montage that is cut short
     * never reaches. The animation layer cancels the whole root-motion move on a montage ending, so
     * without {@code LayeredMove.onRemoved} the begin was heard and the end never was: a script that
     * takes something on begin and gives it back on end (invulnerability during a lunge is the
     * obvious one) keeps it for ever the first time the player is staggered mid-lunge.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInterruptedMontageStillEndsItsOpenWindows(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_interrupted", lunge, translationWindow());   // the whole clip
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET,
                body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        boolean everWarped = false;
        for (int i = 0; i < 6; i++) {
            frameThenTick(body);
            for (var move : ESEntityRuntime.mover(body).state().layered.moves()) {
                everWarped |= move instanceof MontageRootMotionMove m && m.warping().isWarping();
            }
        }
        assertTrue(helper, "the window was open at some point", everWarped);
        assertEq(helper, "the window is open and the script heard it", TARGET, scriptVariable("begunOn"));
        assertTrue(helper, "and has not heard it end, because it has not", scriptVariable("endedOn") == null);

        // ⚠️ Not the same tick: the montage's end is dispatched by the animation update, which runs
        // after the mover has already drained this tick's events, so the end lands on the next one
        component.montages().stop(0f, montage);
        for (int i = 0; i < 4 && scriptVariable("endedOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "cutting the montage short ends the window", TARGET, scriptVariable("endedOn"));
        assertTrue(helper, "and the move is gone with it",
                ESEntityRuntime.mover(body).state().layered.moves().stream()
                        .noneMatch(move -> move instanceof MontageRootMotionMove));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>And so does a body whose moves are cleared out from under it</b> — the same claim as
     * the test above, through the <b>other</b> door.
     *
     * <p>That one cuts the montage; this one runs what the shipped {@code Cancel Movement Effects}
     * node runs, {@code MovementComponent.clearLayeredMoves}. They read like the same path and were
     * not: a cancel is a request that the group's flush carries out, and flush is where a move is
     * told it is going — while clearing used to empty the list directly and skip all of it. A lunge
     * ended that way fired {@code On Warp Begin} and never {@code On Warp End}, and nothing was
     * logged, because from the group's side a move that has been removed is just a move that is not
     * there.
     *
     * <p>⚠️ Two branches that never met: the deferred cancel and {@code clearLayeredMoves} came from
     * the movement line, {@code onRemoved} from the ability line. Each was right alone. Nothing
     * failed when they were merged, which is why this test exists rather than a fix on its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void clearingEveryMoveAlsoEndsAnOpenWindow(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf("warp_cleared", lunge, translationWindow());
        var component = onAWarpingPig(helper, montage, true, warpEventScript(), lunge);
        letTheScriptResolve(helper);
        MotionWarpings.of(body).addOrUpdateWarpTargetFromLocation(TARGET,
                body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        for (int i = 0; i < 6 && scriptVariable("begunOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "the window is open and the script heard it", TARGET, scriptVariable("begunOn"));
        assertTrue(helper, "and has not heard it end, because it has not", scriptVariable("endedOn") == null);

        assertTrue(helper, "there is something to clear",
                ESEntityRuntime.mover(body).clearLayeredMoves());
        // the cancel is a request; the flush that carries it out is the next generate
        for (int i = 0; i < 4 && scriptVariable("endedOn") == null; i++) {
            frameThenTick(body);
        }
        assertEq(helper, "clearing every move ends the window too", TARGET, scriptVariable("endedOn"));
        assertTrue(helper, "and the move is gone with it",
                ESEntityRuntime.mover(body).state().layered.moves().stream()
                        .noneMatch(move -> move instanceof MontageRootMotionMove));
        helper.succeed();
    }
}
