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
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    root.addComponent(new CharacterMovementComponent());
                    if (warping) {
                        root.addComponent(new MotionWarpingComponent());
                    }
                });
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "the entity's mover is on the same tree", ESEntityRuntime.mover(pig) != null);
        body = pig;
        return component;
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
}
