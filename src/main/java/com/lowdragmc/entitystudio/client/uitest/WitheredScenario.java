package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredSet;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The four-way character: built, worn, walked in every direction, and dodged.</b>
 *
 * <p>{@link CharacterScenario} is the acceptance test for a character that turns to face wherever it
 * is going. This is the acceptance test for the other arrangement — the body held to the camera, the
 * travel direction expressed as a blend rather than as a turn — which nothing in this project could
 * test before, because no source carried sideways clips (see {@link WitheredSet#WITHERED}).
 *
 * <h2>What is actually under test, and what would be a tautology</h2>
 *
 * <p><b>{@code Direction} against the key that is held</b>, with the body's yaw pinned to the
 * camera's. Those two facts together are the whole of what {@code orientToMovement = false} plus a 2D blend
 * space buys, and each is worthless without the other: a {@code Direction} that swept correctly
 * while the body turned underneath it would mean the character was pirouetting after all, and a body
 * glued to the camera with {@code Direction} stuck at 0 would mean it was moonwalking. Neither shows
 * up in a screenshot.
 *
 * <p>Asserting which <i>clip</i> the blend space picked would be a tautology — it picks by
 * coordinates, and the coordinates are what is asserted. Asserting the pose would be asserting that
 * four clips differ.
 *
 * <p>⚠️ <b>Third person throughout, and not for the screenshots.</b> The context is filtered to it
 * ({@code WitheredInputExample}), so in first person this prefab contributes no input at all — a
 * scenario that forgot the camera type would find a character that never moves and no assertion
 * would say why.
 */
@LDLRegisterClient(name = "es_withered", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WitheredScenario implements UIScenario {

    /** The source model, as it appears in the Resources panel. */
    private static final String SOURCE = "withered";
    /** What the generated assets are called. */
    private static final String NAME = "Withered";
    private static final String MOUNT = "body";

    private static final String BUILT = "es.withered.built";
    private static final String START_XZ = "es.withered.start_xz";
    private static final String DODGE_FROM = "es.withered.dodge_from";
    /** The furthest the camera got from the body while a dodge played. */
    private static final String MAX_CAMERA = "es.withered.max_camera";
    private static final String HAD_ROOT_MOTION = "es.withered.dodge_had_root_motion";
    /** The furthest the dodge ever got the body, which is not where it left it. */
    private static final String PEAK_DODGE = "es.withered.peak_dodge";
    /** {@code (Speed, Direction, WalkRate)} per poll across a dodge and the hand-back after it. */
    private static final String DIRECTION_TRACE = "es.withered.direction_trace";
    private static final String GROUND_Y = "es.withered.ground_y";
    private static final String PEAK_JUMP = "es.withered.peak_jump";
    private static final String RISE_GROUND = "es.withered.rise_ground";
    private static final String RISE_STATE = "es.withered.rise_state";
    private static final String RISE_PEAK = "es.withered.rise_peak";
    private static final String RISE_FLEW = "es.withered.rise_flew";
    private static final String RISE_CORRECTIONS = "es.withered.rise_corrections";
    private static final String BLADE_DRAWN = "es.withered.blade_drawn";
    /**
     * How far up the heavy opener has to carry the body, in blocks — well under what
     * {@code attacka1} climbs in the file, well over what a jump's worth of noise would be.
     */
    private static final double RISE_MIN = 0.3;
    /** How far into a stage the combo is clicked — comfortably inside its window, far from its end. */
    private static final float CLICK_INTO_STAGE = 0.15f;
    /** Where the body was, and which way it faced, when a heavy took over. */
    private static final String HEAVY_FROM = "es.withered.heavy_from";
    /** Where the body was when a chain's last stage parked and its blend-out began. */
    private static final String FADE_FROM = "es.withered.fade_from";
    /**
     * How far a montage's blend-out may carry a body that is standing still, in blocks.
     *
     * <p>Nothing is animating it and nothing is asking it to move, so the honest number is zero;
     * the slack is for the tick the move takes to end and the mode to take over. The defect this
     * guards moved it <b>0.78 blocks</b>, which is five times this.
     */
    private static final double FADE_DRIFT_SLACK = 0.15;
    /**
     * How far backwards a heavy may leave the body, in blocks.
     *
     * <p>Not zero: the attack's own lunge is forward and the hand-back to locomotion settles over a
     * few ticks, so a fraction of a block either way is the measurement rather than a step. The
     * defect this guards moved the body <b>0.45 blocks backwards</b>, which is an order out.
     */
    private static final double HEAVY_STEP_BACK_SLACK = 0.1;
    /**
     * How much of a stage its combo window must leave alone at the end, as a fraction.
     *
     * <p>Deliberately weaker than {@code WitheredExample.COMBO_TAIL}, which is the number that sets
     * it: this asserts the shape ("the window is genuinely shorter than the stage") rather than the
     * value, so tuning the feel does not mean editing the test that guards it.
     */
    private static final float MIN_COMBO_TAIL = 0.15f;
    private static final String REACHED_IN_STAGE = "es.withered.reached_in_stage";
    /** How far the light chain's playhead got while a direction was held. */
    private static final String ATTACK_REACHED = "es.withered.attack_reached";
    /** Where the body was, sample by sample, through a whole light chain. */
    private static final String PATH_TRACE = "es.withered.path_trace";
    /**
     * How far short of a stage's end the playhead may be when the hand-over happens.
     *
     * <p>One poll's worth and a little: the section changes on the sub-step that crosses the
     * boundary, and the assertion is only ever asking "did it get near the end" against a click made
     * hundreds of milliseconds earlier.
     */
    private static final float HANDOVER_SLACK = 0.15f;
    /** Where the dodge's playhead was the last poll it still existed — how it ended, in its own clock. */
    private static final String LAST_DODGE_POSITION = "es.withered.last_dodge_position";

    /**
     * How far {@code Direction} may be from the cardinal the key names.
     *
     * <p>Generous on purpose: the axis is smoothed ({@code BlendSpace.Axis.smoothing}) and the value
     * is read whenever the poll happens, so the number is somewhere along an approach rather than at
     * its end. 35° still separates the four quadrants with room to spare, which is the only thing
     * this has to do.
     */
    private static final float DIRECTION_TOLERANCE = 35f;

    /**
     * How many times to dodge and then attack out of it.
     *
     * <p>⚠️ More than one because the report this exists for says <i>"很低的几率"</i>. A defect that
     * needs two montages' start and end to land in a particular order does not reproduce on demand,
     * and a single attempt that passes says only that this particular interleaving was fine.
     */
    private static final int DODGE_INTO_ATTACK_ATTEMPTS = 5;

    /** How much later each attempt clicks, sweeping from inside the dodge to well past its end. */
    private static final int DODGE_SWEEP_STEP_MS = 150;

    /** The worst {@code Speed} seen during a chain, and the fewest montage moves carried at once. */
    private static final String ATTACK_DRIVE = "es.withered.attack_drive";

    /** How many times the mashing poll has run, so it can alternate press and release. */
    private static final String MASH_POLLS = "es.withered.mash_polls";

    /**
     * How many press/release polls the dodge-then-mash runs for before it gives up and reports.
     *
     * <p>⚠️⚠️⚠️ <b>A poll is a frame, not a tick, and 80 of them was measuring through a keyhole.</b>
     * At the 120 fps this client runs at, eighty polls is <b>two thirds of a second</b> — less than
     * half of the chain's first stage — and the chain advances by {@code Set Next Section}, which
     * queues: the section only changes at the stage's boundary, well after the run had stopped
     * looking. So the group reported a chain that never left stage one and a lunge that had gone
     * missing, and both were the window. Measured: the same run at eighty polls saw
     * {@code [27:1]} and 0.73 blocks, and the numbers it was being judged against
     * ({@link #LUNGE_MIN}) came from a full 1.3 s stage.
     *
     * <p>It is a safety net rather than the schedule — the run ends when the chain does, see the
     * exit in {@code heldDodgeThenMash} — so it is generous on purpose.
     */
    private static final int DODGE_MASH_POLLS = 900;

    /**
     * How far a <b>mashed</b> light chain must carry the body, in blocks, before its lunge counts as
     * present.
     *
     * <p>One stage from a standstill is about 1.45 ({@code attackTravel}); a mash that walks the
     * chain measured 7.03, 7.06 and 7.07 in the three runs of the group below, which is two full
     * chains. Two blocks is therefore "it got past its first stage" with a wide margin either side —
     * deliberately not close to seven, because how many chains a run completes depends on where the
     * last press landed.
     *
     * <p>⚠️ It used to be 1.0 against travel measured over two thirds of a second; see
     * {@link #DODGE_MASH_POLLS} for why that number could not mean anything.
     */
    private static final double LUNGE_MIN = 2.0;

    /** How far a mashed chain out of a held dodge carried the body, free and held. */
    private static final String HELD_MASH_FREE = "es.withered.held_mash_free";
    private static final String HELD_MASH_HELD = "es.withered.held_mash_held";
    /** The control: the same mash, the same held direction, with no dodge in front of it. */
    private static final String HELD_MASH_ALONE = "es.withered.held_mash_alone";

    /** Every section the light chain was seen in, in the order it was seen. */
    private static final String SECTION_TRACE = "es.withered.section_trace";

    /** How much the view swung in total — the control on the scripted mouse. */
    private static final String SPUN_TOTAL = "es.withered.spun_total";

    /** Walking straight back while the view swings: frames run, sign changes seen, and the worst of each. */
    private static final String SWING_POLLS = "es.withered.swing_polls";
    private static final String SWING_FLIPS = "es.withered.swing_flips";
    private static final String SWING_LAST_SIGN = "es.withered.swing_last_sign";
    private static final String SWING_WORST_OFF_BACK = "es.withered.swing_worst_off_back";
    private static final String SWING_MOST_FORWARD = "es.withered.swing_most_forward";

    /** How far one attack carried the body with nothing held, and with forward held. */
    private static final String ATTACK_TRAVEL_FREE = "es.withered.attack_travel_free";
    private static final String ATTACK_TRAVEL_HELD = "es.withered.attack_travel_held";

    /**
     * How much further the held run may travel before it counts as the keys driving the body.
     *
     * <p>Not zero: the body carries whatever velocity the walk left it with into the attack's first
     * tick, and the two runs poll on different frames.
     *
     * <p>⚠️⚠️⚠️ <b>A FRACTION of what was measured, not a fixed quarter block.</b> It was 0.25
     * absolute, against a measurement that is nothing like that stable: two runs of this scenario
     * minutes apart read 2.87 and 6.82 blocks for the same free run, because how far a mashed chain
     * carries a body depends on which stage each press lands in. A fixed slack against a number
     * that swings by four is a coin flip, and it has come up red twice while nothing was wrong —
     * once in the middle of chasing a real montage bug, where it cost an afternoon of suspecting
     * the wrong change.
     *
     * <p>⚠️⚠️⚠️ <b>And making the slack proportional did not fix that — the bug was the
     * MEASUREMENT, not the threshold.</b> Five runs of the mash group say so:
     * <pre>
     *   free  2.727  4.732  4.737  (and once above 6.1)
     *   held  6.842  6.832  6.808   — three samples, spread 0.03
     * </pre>
     * The held run is <i>rock stable</i>; only the free one swings. Both readings are
     * {@code max distance from where the run started}, and this flourish's chain <b>steps
     * backwards</b> in places: with nothing held the body swings out and returns, so its maximum
     * is decided by which stage the chain happened to stop in, while a held direction walks the
     * whole chain forward and the maximum just grows. <b>The two numbers do not measure the same
     * thing</b>, so no slack can make comparing them sound — the check passed by luck, roughly
     * half the time. Scaling a threshold is never the answer to a bimodal reading; find the
     * quantity that is not bimodal.
     *
     * <p>⚠️⚠️ Path-while-live per <i>frame</i> was the next thing tried and was bimodal too —
     * {@code 0.0094 / 0.0094 / 0.0132} free against {@code 0.0101 / 0.0101 / 0.0135} held, with
     * the mode landing on a different run each time. The live frame count barely moves (857–883 of
     * 900) while the path does (8.3 or 11.6), and the recorded {@code .stages} say why:
     * {@code [37:1, 37:2, 37:3, 38:1, 38:2, 38:3]} is <b>two whole chains, six stages</b>, and the
     * high mode is eight. Same seconds on screen, two more stages of lunge in them. Which stages a
     * mash gets through is decided by whether each press lands inside the combo window, and that
     * is frame timing — so <b>every whole-run total is bimodal, and always will be</b>.
     *
     * <p>⭐⭐⭐ The quantity that is not is {@link #perStageTravel}: the path walked while an attack
     * was live, <b>per completed stage</b>. 8.3/6 and 11.6/8 are 1.38 and 1.46 — the same number,
     * and the one {@link #LUNGE_MIN} already records a stage as being worth. Dividing by the stage
     * count is what cancels the mode out; banking a stage's path only when the <i>next</i> begins
     * is what keeps the run's final half-played stage from dragging the average down.
     *
     * <p>Also used, unchanged, by the single-attack-from-a-standstill pair
     * ({@link #ATTACK_TRAVEL_FREE}/{@link #ATTACK_TRAVEL_HELD}). That comparison was always sound:
     * one attack, one clip, both runs starting from rest.
     */
    private static final double ATTACK_TRAVEL_SLACK_FRACTION = 0.12;
    /** A floor, for the case where the free run barely moved at all. */
    private static final double ATTACK_TRAVEL_SLACK_MIN = 0.25;

    /**
     * How little of its own section's travel a stage may deliver before it counts as <b>dead</b>.
     *
     * <p>Half. Deliberately nowhere near 1: a stage cut short by the next press delivers part of
     * its section honestly, and the defect this separates that from is not a near miss — a stage
     * whose move was never re-anchored delivers <b>0.009 of 3.43</b>, which is a quarter of one
     * percent. See {@code MontagePlayer.setPositionOf} for what put it there.
     */
    private static final double DEAD_STAGE_FRACTION = 0.5;

    /**
     * What {@code Speed} may reach while nothing at all is held.
     *
     * <p>Small rather than zero only because the value is sampled while the gate's own ramp is
     * closing. A tenth of a block per second is two orders below the walk, and far below anything
     * the blend space would pose as a step.
     */
    private static final float IDLE_SPEED = 0.1f;



    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "animation")
                .guiScale(2).scenarioTimeoutMs(600_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the four-way character", ctx -> {
            // 0 = the body holds the camera, which is what the sideways clips are for. See
            // WitheredExample's class javadoc; the other two examples pass 180 and say why there.
            WitheredExample.Installed built =
                    WitheredExample.install(SOURCE, WitheredSet.WITHERED, NAME, false);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef());
            ctx.log("blueprint " + built.blueprintRef());
            ctx.log("locomotion " + built.locomotionSpaceRef());
            ctx.log("dodge " + built.dodgeMontageRef());
        });

        s.group("it built what it says it built", g -> g
                .check("a prefab", ctx -> built(ctx).prefabRef() != null)
                .check("a blueprint", ctx -> !built(ctx).blueprintRef().isEmpty())
                .check("a locomotion blend space", ctx -> !built(ctx).locomotionSpaceRef().isEmpty())
                .check("a dodge montage", ctx -> !built(ctx).dodgeMontageRef().isEmpty())
                .check("a light chain", ctx -> !built(ctx).lightMontageRef().isEmpty())
                .check("a heavy with one section per length of chain", ctx ->
                        !built(ctx).heavyMontageRef().isEmpty())
                .check("a skill montage", ctx -> !built(ctx).skillsMontageRef().isEmpty())
                .check("a key for every skill the set names", ctx ->
                        built(ctx).input().skillActionRefs().size()
                                == WitheredSet.WITHERED.skills().size())
                // ⚠️ This is the one authored flag that decides the feel, and a value that silently
                // reverted to the framework's default would read as an animation bug — legs
                // pointing somewhere the character is not going — rather than as a lost setting.
                .check("and the body is locked to the camera", ctx -> {
                    ctx.log("orients to movement: " + built(ctx).orientToMovement());
                    return !built(ctx).orientToMovement();
                }));

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        // ---- worn, in third person, driven by a keyboard ----

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player up facing +Z", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear the character", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s " + MOUNT + " " + built(sc).prefabRef() + " replace"));

        s.step("behind the shoulder", ctx ->
                ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("the player takes the controls", g -> {
            g.timeoutMs(20_000).waitUntil("the client is steering its own body",
                    ctx -> EsUiTest.playerMover(ctx) != null
                            && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(20_000).waitUntil("and its copy of the graph resolves", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(5_000).waitUntil("and its Event Graph runs on the animation workers",
                    ctx -> EsUiTest.eventGraphOnWorkers(ctx, EsUiTest.blueprintOf(ctx.mc().player)));
            g.timeoutMs(20_000).waitUntil("standing in the one state there is",
                    ctx -> WitheredExample.GROUND.equals(activeState(ctx)));
            g.screenshot("70_withered_idle");
        });

        // ---- the four directions ----
        //
        // ⚠️ Each direction gets a WAIT rather than a settle, for the reason CharacterScenario spells
        // out at length: a settle is wall clock, so under load the world ticks fewer times inside it
        // and the value being asserted is a measure of how busy the machine was. The question here is
        // "did Direction reach the quadrant", and a wait asks exactly that.

        walk(s, "forward", 1f, 0f, 0f, "71_withered_walk_f");
        walk(s, "left", 0f, 1f, -90f, "72_withered_walk_l");
        walk(s, "right", 0f, -1f, 90f, "73_withered_walk_r");
        walk(s, "backward", -1f, 0f, 180f, "74_withered_walk_b");

        // ---- straight back while the view swings ----
        //
        // ⚠️⚠️⚠️ The walk above holds the view still, and its `near` compares through wrapDegrees —
        // the test's own comparison was wrapped while the product's smoothing was not, so it could
        // never see this. The report: "按住 S 后退，鼠标一动就一卡一卡，WAD 没事". Straight back is +180
        // or −180 on a rounding error, the sign changes as the view turns, and a Direction axis that
        // does not wrap smooths the long way between them — through walk_r, walk_f and walk_l. Measured
        // before the fix, over this same drive: 28 flips in 360 frames, the smoothed Direction anywhere
        // in [−145, 180], walk_f at up to 0.98 of the pose.
        s.group("walking straight back while the view swings stays on the backwards walk", g -> {
            g.step("hold S", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, -1f, 0f, false);
                }
                ctx.put(SWING_POLLS, 0);
                ctx.put(SWING_FLIPS, 0);
                ctx.put(SWING_LAST_SIGN, 0f);
                ctx.put(SWING_WORST_OFF_BACK, 0f);
                ctx.put(SWING_MOST_FORWARD, 0f);
            });
            g.timeoutMs(20_000).waitUntil("and it is sampling the backwards walk at full speed", ctx -> {
                float[] at = filteredLocomotion(ctx);
                return at != null && at[0] > WitheredExample.WALK_SPEED * 0.9f && 180f - Math.abs(at[1]) < 5f;
            });
            g.timeoutMs(60_000).waitUntil("swing the view back and forth while it walks", ctx -> {
                LocalPlayer player = ctx.mc().player;
                int polls = ctx.<Integer>get(SWING_POLLS);
                if (player != null) {
                    // ±30° at a degree a frame: a person looking around, through vanilla's own
                    // mouse path (Entity.turn scales by 0.15)
                    player.turn(((polls / 30) % 2 == 0 ? 1f : -1f) / 0.15f, 0);
                }
                float direction = graphFloat(ctx, CharacterExample.DIRECTION);
                float sign = Math.signum(direction);
                if (Math.abs(direction) > 170f && sign != 0f) {
                    float last = ctx.get(SWING_LAST_SIGN);
                    if (last != 0f && last != sign) {
                        ctx.put(SWING_FLIPS, ctx.<Integer>get(SWING_FLIPS) + 1);
                    }
                    ctx.put(SWING_LAST_SIGN, sign);
                }
                float[] at = filteredLocomotion(ctx);
                if (at != null) {
                    ctx.put(SWING_WORST_OFF_BACK, Math.max(ctx.<Float>get(SWING_WORST_OFF_BACK),
                            180f - Math.abs(at[1])));
                }
                ctx.put(SWING_MOST_FORWARD, Math.max(ctx.<Float>get(SWING_MOST_FORWARD), forwardWalkWeight(ctx)));
                ctx.put(SWING_POLLS, polls + 1);
                return polls + 1 >= 360;
            });
            // the control: the drive has to have put Direction on both sides of the seam, or the
            // two checks after it pass on a walk that never reached it
            g.check("Direction really did cross the seam while the view turned", ctx -> {
                ctx.log("Direction changed sign " + ctx.<Integer>get(SWING_FLIPS) + " times in 360 frames");
                return ctx.<Integer>get(SWING_FLIPS) > 0;
            });
            g.check("the blend space kept sampling straight back", ctx -> {
                float worst = ctx.get(SWING_WORST_OFF_BACK);
                ctx.log("the smoothed Direction strayed at most " + worst + "° from straight back");
                return worst < 10f;
            });
            g.check("and the forward walk never came into the pose", ctx -> {
                float forward = ctx.get(SWING_MOST_FORWARD);
                ctx.log("walk_f's largest share of the pose: " + forward);
                return forward < 0.02f;
            });
            g.step("let go", ctx -> release(ctx));
            g.settleMs(300).step("and come to a stop", ctx -> { });
        });

        // ---- the dodge ----

        s.group("shift dodges in the direction being held", g -> {
            g.step("let go of everything", ctx -> release(ctx));
            g.settleMs(400).step("settle", ctx -> { });
            g.step("remember where the player was", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(DODGE_FROM, player == null
                        ? new double[]{Double.NaN, Double.NaN}
                        : new double[]{player.getX(), player.getZ()});
            });
            g.step("hold A and press shift", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, true);
                }
            });
            g.timeoutMs(10_000).waitUntil("the dodge plays, and it is the LEFT section", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                if (instances == null || instances.isEmpty()) {
                    return false;
                }
                ctx.log("playing " + instances.get(0).currentSection());
                return CharacterExample.DODGE_L.equals(instances.get(0).currentSection());
            });
            // ⚠️ That it MOVED, not merely that it played. The travel is the one thing a dodge is
            // for and the one thing that silently does not happen: the importer lifts the root's
            // travel into a track, but a clip only hands it to the mover once somebody turns Root
            // Motion on (WitheredExample.writeDodgeMontage). Without that the montage plays, the
            // notifies fire, the section is right — and the body does not go anywhere.
            g.timeoutMs(10_000).waitUntil("and it carried the body with it",
                    ctx -> dodged(ctx) > 1.0);
            g.check("how far the dodge travelled", ctx -> {
                ctx.log("dodged " + dodged(ctx) + " blocks");
                return dodged(ctx) > 1.0;
            });
            g.screenshot("75_withered_dodge_l");
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️⚠️ The user's report: "我dodge时，相机不跟着动". A dodge is the fastest the body ever
        // travels — WitheredSet.WITHERED measures the sideways ones at 10 units of root motion, about
        // 4.8 blocks, most of it in the first half second — so it is where a lagged camera pulls
        // furthest behind. The camera's distance from the body is the whole of the complaint: it
        // should stay at the arm's length whatever the body does.
        s.group("the camera keeps up with a dodge", g -> {
            g.timeoutMs(10_000).waitUntil("the previous dodge is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(400).step("stand still", ctx -> { });
            g.step("start watching how far the camera is", ctx -> {
                ctx.put(MAX_CAMERA, 0.0);
                LocalPlayer player = ctx.mc().player;
                ctx.put(DODGE_FROM, player == null
                        ? new double[]{Double.NaN, Double.NaN}
                        : new double[]{player.getX(), player.getZ()});
            });
            g.step("dodge left", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, true);
                }
            });
            g.step("and let the key go, so the dodge is all that moves it", ctx -> release(ctx));
            // ⚠️ The gate AnimationBlueprintComponent asks before it queues a move at all
            // (`instance.hasRootMotion()`), which is a clip's `enableRootMotion` on any slot track — the
            // travel itself is read from the first track's extracted tracks. Asked here because "the
            // body did not move" has two completely different causes — no travel authored, or travel
            // not applied — and the fix for one is not the fix for the other.
            g.timeoutMs(10_000).waitUntil("the montage is up and it says it carries travel", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                if (instances == null || instances.isEmpty()) {
                    return false;
                }
                ctx.put(HAD_ROOT_MOTION, instances.get(0).hasRootMotion());
                return true;
            });
            g.check("the dodge montage carries root motion", ctx -> {
                ctx.log("hasRootMotion = " + ctx.<Boolean>get(HAD_ROOT_MOTION));
                return Boolean.TRUE.equals(ctx.get(HAD_ROOT_MOTION));
            });
            // and the other half: a montage that says it carries travel, on a mover that put a move
            // in for it. CharacterScenario asserts exactly this pair for mc_man's roll.
            g.check("and the mover took a layered move for it", ctx -> {
                var mover = EsUiTest.playerMover(ctx);
                var moves = mover == null ? null : mover.state().layered.moves();
                ctx.log("role " + (mover == null ? "?" : mover.role())
                        + ", steeredByRequests " + (mover != null && mover.isSteeredByRequests())
                        + ", layered moves " + moves);
                return moves != null && moves.stream()
                        .anyMatch(move -> move instanceof com.lowdragmc.entitystudio.core.movement
                                .layered.MontageRootMotionMove);
            });
            // ⚠️⚠️ Sample until the montage is GONE, and nothing else. This exited on
            // `position() > 0.55` for one round, and the montage's playhead is in <b>montage</b>
            // seconds — the L section starts at 1.567 of a four-section montage, so the condition
            // was already true on the first poll and the loop measured the camera exactly once,
            // standing still. It reported 3.44 against an arm of 3.40 and passed, which is the
            // shape of a green test that never ran.
            // ⚠️ The last layer, read through the SOLVER's own library rather than the graph's:
            // MontageRootMotionMove re-derives travel from the montage reference using
            // `tree.assets()`, and multiplies it by `modelToBlocks()`. A zero in either is a body
            // that does not move while every check above still says it should.
            g.check("the solver can see the travel it is supposed to apply", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var tree = player == null ? null
                        : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(player, MOUNT);
                var library = tree == null ? null : tree.assets();
                if (library == null) {
                    ctx.log("no tree or no library");
                    return false;
                }
                ctx.log("modelToBlocks = " + tree.modelToBlocks());
                var montage = library.get(ESAssetKinds.MONTAGE, built(ctx).dodgeMontageRef());
                if (montage == null) {
                    ctx.log("the solver's library cannot find the dodge montage at all");
                    return false;
                }
                var segments = montage.slotTrack(0).segments();
                boolean any = false;
                for (int i = 0; i < segments.size(); i++) {
                    var clip = library.get(ESAssetKinds.CLIP, segments.get(i).clipName());
                    boolean offers = clip != null && clip.enableRootMotion() && clip.rootMotion() != null;
                    any |= offers;
                    // ⚠️ How far the track actually GOES, not merely that there is one. A track
                    // object exists whenever the importer extracted anything at all — including
                    // when it picked a joint that does not travel — so "track != null" is not the
                    // question a dodge cares about.
                    String travel = "-";
                    if (offers) {
                        var delta = new org.joml.Vector3f();
                        clip.rootMotion().deltaBetween(0f, clip.duration(), false, delta);
                        travel = String.format("(%.3f, %.3f, %.3f) lifted from joint '%s'",
                                delta.x, delta.y, delta.z, clip.rootMotion().jointName());
                    }
                    ctx.log("  segment " + i + " '" + montage.sectionName(i) + "' -> "
                            + (clip == null ? "UNRESOLVED" : "clip '" + clip.name() + "'")
                            + ", enableRootMotion=" + (clip != null && clip.enableRootMotion())
                            + ", track=" + (clip != null && clip.rootMotion() != null)
                            + ", whole-clip travel " + travel);
                }
                return any && tree.modelToBlocks() > 0f;
            });
            // ⚠️⚠️ And that a track GOES somewhere. Every check above passed while all four tracks
            // held nothing but zeros — the importer had lifted the travel from the armature object
            // above the real root, which carries a translation channel and never moves (see
            // GltfImporter's `travels`). "There is a root motion track" is not "the dodge moves the
            // body", and this is the assertion that tells the two apart.
            g.check("and the L section's track actually goes somewhere", ctx -> {
                var clip = dodgeClip(ctx, 2);
                if (clip == null || clip.rootMotion() == null) {
                    return false;
                }
                var delta = new org.joml.Vector3f();
                clip.rootMotion().deltaBetween(0f, clip.duration(), false, delta);
                ctx.log("dodge_l travels " + delta.length() + " blocks over its whole clip, lifted from '"
                        + clip.rootMotion().jointName() + "'");
                return delta.length() > 1f;
            });
            g.step("and start watching how far it got", ctx -> ctx.put(PEAK_DODGE, 0.0));
            g.timeoutMs(10_000).waitUntil("the dodge plays out, sampling the camera every poll", ctx -> {
                ctx.put(MAX_CAMERA, Math.max(ctx.<Double>get(MAX_CAMERA), cameraDistance(ctx)));
                // ⚠️ The PEAK, not the end. "Never moved" and "moved and was dragged back by a
                // correction" both read as zero at the end and are completely different defects —
                // the second is the server failing to reproduce the client's prediction.
                ctx.put(PEAK_DODGE, Math.max(ctx.<Double>get(PEAK_DODGE), dodged(ctx)));
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            // ⚠️ The travel FIRST, because the camera check below is vacuously true when the body
            // never moves — which is exactly how a dodge that went nowhere passed for five runs.
            g.check("the dodge carried the body", ctx -> {
                ctx.log("the dodge peaked at " + ctx.<Double>get(PEAK_DODGE) + " blocks");
                return ctx.<Double>get(PEAK_DODGE) > 1.5;
            });
            g.check("it never fell more than half a block behind the arm", ctx -> {
                double worst = ctx.get(MAX_CAMERA);
                double arm = WitheredExample.CAMERA_DISTANCE;
                ctx.log("furthest the camera got: " + worst + " blocks, arm is " + arm
                        + "; the dodge peaked at " + ctx.<Double>get(PEAK_DODGE)
                        + " blocks and left the body " + dodged(ctx) + " from where it started");
                // ⚠️ Against the ARM, not against a number that happens to pass: the camera sits one
                // arm length from the body by construction, so anything past it is the pivot having
                // been left behind. Half a block is about what a player notices.
                return worst < arm + 0.5;
            });
        });

        // ⚠️⚠️ The other half of the user's report: "和移动的衔接动画似乎不太smooth有点那种快速插值
        // 动画到移动的闪烁感". The blend space is two-dimensional, so the pose does not only depend on
        // how fast the body is going but on WHICH WAY relative to its facing — and Direction is
        // derived from the velocity, which is exactly the quantity a dodge seizes and then hands back.
        // If it swings while the body is still moving, the space walks across unrelated samples on
        // its way back and that is what a flicker is.
        /*
         * ⭐⭐⭐ <b>The strafe axis means the same thing whichever way the body faces.</b>
         *
         * Direction is the angle between where the body faces and where it is going, so holding A
         * is −90 at every facing, by definition. Every other check in this file that reads it does
         * so at one facing, and a facing-dependent fault therefore could not be seen: the facing
         * vector the graph built was {@code (+sin, cos)} where Minecraft's is {@code (−sin, cos)},
         * which is a mirror across Z. At north and south the two agree; at east and west they are
         * opposite, so A and D swapped; at a diagonal they are ninety degrees apart, so A and D
         * played the forward walk and walking forward played the strafes.
         *
         * <p>Reported, in full, before any test here noticed: "面向 west 和 east 就反了…面向斜 45
         * 度 a 和 d 直接是正面行走的动画". Four facings, because two of them are the ones that were
         * right all along.
         */
        s.group("the strafe axis reads the same whichever way the body faces", g -> {
            for (float facing : new float[]{0f, 90f, 180f, -90f, 45f}) {
                // ⚠️ Turned through vanilla's own mouse path rather than written with setYRot: the
                // mover puts the simulated orientation back onto the body every tick, so a yaw
                // assigned from a step is gone again before the next one — measured, the facing
                // never changed and this waited out its whole timeout at the second facing.
                g.timeoutMs(20_000).waitUntil("turn to face " + facing, ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player == null) {
                        return false;
                    }
                    float off = net.minecraft.util.Mth.wrapDegrees(facing - player.getYRot());
                    if (Math.abs(off) < 1f) {
                        return true;
                    }
                    player.turn(Math.max(-8f, Math.min(8f, off)) / 0.15f, 0);
                    return false;
                });
                g.step("hold A at " + facing, ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player != null) {
                        HeldKeys.hold(player, 0f, 1f, false);   // A, and keep holding it
                    }
                });
                g.timeoutMs(20_000).waitUntil("it is walking left at " + facing + " too", ctx -> {
                    float direction = graphFloat(ctx, CharacterExample.DIRECTION);
                    float speed = graphFloat(ctx, CharacterExample.SPEED);
                    if (near(direction, -90f) && speed > 2f) {
                        return true;
                    }
                    // ⚠️ Once. A wait that times out says only that it did, and "Direction is 90
                    // instead of -90" and "the body never got moving" are different faults.
                    String said = "said." + facing;
                    if (ctx.get(said) == null) {
                        ctx.put(said, true);
                        LocalPlayer player = ctx.mc().player;
                        ctx.log("at facing " + facing + " (body " + (player == null ? "?" : player.getYRot())
                                + "): Direction = " + direction + ", Speed = " + speed);
                    }
                    return false;
                });
                g.check("A reads as strafing left at " + facing, ctx -> {
                    float direction = graphFloat(ctx, CharacterExample.DIRECTION);
                    ctx.log("facing " + facing + ": Direction = " + direction);
                    return near(direction, -90f);
                });
            }
            g.step("let go", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
        });

        s.group("Direction does not swing while a dodge hands back to walking", g -> {
            g.timeoutMs(10_000).waitUntil("the previous dodge is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.step("walk left and keep holding it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, false);
                }
            });
            g.timeoutMs(20_000).waitUntil("it is walking left",
                    ctx -> near(graphFloat(ctx, CharacterExample.DIRECTION), -90f)
                            && graphFloat(ctx, CharacterExample.SPEED) > 2f);
            g.step("start the trace", ctx -> {
                ctx.put(DIRECTION_TRACE, new java.util.ArrayList<float[]>());
                ctx.put(LAST_DODGE_POSITION, 0f);
            });
            g.step("dodge left without letting go of A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, true);
                }
            });
            g.step("release shift, keep walking left", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, false);
                }
            });
            // sample for a fixed span that covers the dodge AND the hand-back after it
            g.timeoutMs(4_000).waitUntil("trace the dodge and the second after it", ctx -> {
                java.util.List<float[]> trace = ctx.get(DIRECTION_TRACE);
                trace.add(new float[]{graphFloat(ctx, CharacterExample.SPEED),
                        graphFloat(ctx, CharacterExample.DIRECTION),
                        graphFloat(ctx, WitheredExample.WALK_RATE)});
                // where the playhead was the last time there was one — the montage's own clock, so
                // this does not depend on how fast the machine polled
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                if (instances != null && !instances.isEmpty()) {
                    ctx.put(LAST_DODGE_POSITION, instances.get(0).position());
                }
                return trace.size() > 90;
            });
            // ⚠️⚠️ The first half of the user's report — "闪避完后会有个很短暂的停顿感才能继续移动" —
            // measured rather than assumed. A held direction inside the CancelWindow has to CUT the
            // dodge, so the playhead must stop well before the L section's end; without the window
            // it runs to the end and then fades, and those last 0.65 s are the pause.
            g.check("and the held direction cut the dodge short instead of waiting it out", ctx -> {
                float last = ctx.get(LAST_DODGE_POSITION);
                var clip = dodgeClip(ctx, 2);
                // F + B are the two sections before L, so L ends at their lengths plus its own
                float lEnd = dodgeClip(ctx, 0).duration() + dodgeClip(ctx, 1).duration()
                        + (clip == null ? 0f : clip.duration());
                float opens = lEnd - (clip == null ? 0f : clip.duration())
                        + (clip == null ? 0f : clip.duration()) * WitheredExample.DODGE_CANCEL_AFTER;
                ctx.log("the dodge's playhead stopped at " + last + "; its section ends at " + lEnd
                        + " and its cancel window opens at " + opens);
                return last > opens - 0.1f && last < lEnd - 0.2f;
            });
            // ⚠️⚠️ <b>The locomotion underneath a montage must not be whirring.</b> Speed is the
            // body's measured speed, and a dodge's root motion IS body speed — so while the dodge
            // plays, the blend space below it is being told the character is sprinting, and its Play
            // Rate goes with it. Nobody sees that until the montage blends out, and then a walk cycle
            // running at several times speed is revealed and decays back to 1: "快速插值动画到移动的
            // 闪烁感". The rate is what makes it a flicker rather than merely a cut.
            g.check("and the walk underneath never ran away", ctx -> {
                java.util.List<float[]> trace = ctx.get(DIRECTION_TRACE);
                float fastestRate = 0f;
                float fastestSpeed = 0f;
                for (float[] sample : trace) {
                    fastestSpeed = Math.max(fastestSpeed, sample[0]);
                    fastestRate = Math.max(fastestRate, sample[2]);
                }
                // ⚠️ The bound is DERIVED, not a number tuned until it passed: Speed is capped at the
                // mode's ceiling, so the rate cannot exceed ceiling ÷ the speed the walk ring is laid
                // out at. Measured, that is 5.6 ÷ 4.317 ≈ 1.3 — the ratio between "as fast as this
                // mode can go" and "as fast as the walk cycle is". Before the cap it hit the rate's
                // own clamp of 3, which is what the flicker was.
                var mover = EsUiTest.playerMover(ctx);
                float ceiling = mover == null ? 0f : mover.maxSpeed();
                float bound = ceiling / WitheredExample.WALK_SPEED + 0.05f;
                ctx.log("across the dodge, Speed peaked at " + fastestSpeed
                        + " and the blend space's Play Rate at " + fastestRate
                        + "; the mode's ceiling is " + ceiling + " so the rate cannot pass " + bound);
                return ceiling > 0f && fastestRate <= bound
                        && fastestRate < WitheredExample.MAX_WALK_RATE;
            });
            g.check("Direction stayed in the left quadrant for every sample the body was moving", ctx -> {
                java.util.List<float[]> trace = ctx.get(DIRECTION_TRACE);
                float worst = 0f;
                int moving = 0;
                for (float[] sample : trace) {
                    if (sample[0] < 1f) {
                        continue;   // standing still: the idle sits on every column, so it cannot show
                    }
                    moving++;
                    worst = Math.max(worst,
                            Math.abs(net.minecraft.util.Mth.wrapDegrees(sample[1] - (-90f))));
                }
                ctx.log("traced " + trace.size() + " samples, " + moving + " of them moving; the "
                        + "furthest Direction got from -90 while moving was " + worst + "°");
                return moving > 10 && worst < DIRECTION_TOLERANCE;
            });
            g.step("let go", ctx -> release(ctx));
        });

        s.group("standing still it hops backwards", g -> {
            g.timeoutMs(10_000).waitUntil("the previous dodge is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.step("press shift with nothing held", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 0f, true);
                }
            });
            g.timeoutMs(10_000).waitUntil("it is the BACK section", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                if (instances == null || instances.isEmpty()) {
                    return false;
                }
                ctx.log("playing " + instances.get(0).currentSection());
                return CharacterExample.DODGE_B.equals(instances.get(0).currentSection());
            });
            // and shift did NOT also crouch: nothing in this context binds Sneak, and
            // LocalPlayerMixin makes isShiftKeyDown the mover's answer rather than the key's. A
            // dodge that also ducked is the reason InputExample put its own roll on V.
            g.check("and the body did not crouch", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.log("isShiftKeyDown = " + (player != null && player.isShiftKeyDown()));
                return player != null && !player.isShiftKeyDown();
            });
            g.step("let go", ctx -> release(ctx));
        });

        // Jump: a flag and no animation at all. The interesting half is the second assertion — that
        // the character does NOT acquire an airborne state it has no clip for, which is what
        // "跳跃不需要特殊动画" means and what a state fed a stand-in would quietly undo.
        s.group("space jumps, and nothing about the animation changes", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(500).step("stand still", ctx -> release(ctx));
            g.step("remember the ground", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(GROUND_Y, player == null ? Double.NaN : player.getY());
            });
            g.step("hold space", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.jump(player);
                }
            });
            // ⚠️ The APEX, sampled until the body starts coming down — not "the first time it was
            // above a threshold", which is a point on the way up and says nothing about how high the
            // jump is. The first version of this check reported 1.02 for a jump that reaches 1.6.
            g.step("start watching the height", ctx -> ctx.put(PEAK_JUMP, 0.0));
            g.timeoutMs(10_000).waitUntil("it rises and starts to come down", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return false;
                }
                double up = player.getY() - ctx.<Double>get(GROUND_Y);
                double best = Math.max(ctx.<Double>get(PEAK_JUMP), up);
                ctx.put(PEAK_JUMP, best);
                return best > 0.5 && up < best - 0.05;
            });
            g.check("how high it got", ctx -> {
                double up = ctx.get(PEAK_JUMP);
                ctx.log("jumped " + up + " blocks (a vanilla player reaches about 1.25)");
                // above a player and below the two blocks that would change what it can walk onto
                return up > 1.35 && up < 2.0;
            });
            g.check("and the graph is still in the one state this character has", ctx -> {
                ctx.log("state in the air: " + activeState(ctx));
                return WitheredExample.GROUND.equals(activeState(ctx));
            });
            g.screenshot("76_withered_jump");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and it comes back down", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.onGround();
            });
        });

        // ⚠️⚠️ The user's other report: "第一个攻击 montage 时候，模型渲染在原地小范围漂移乱动". A lunge
        // driven by root motion should be a smooth travel in one direction; drifting back and forth
        // in place is what a predicted move and a server correction fighting each other looks like.
        // Measured on the BODY rather than by eye: every step backwards along the lunge's own
        // direction is a tick the body went the wrong way.
        s.group("the first attack's lunge travels one way instead of shuffling", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(600).step("stand completely still", ctx -> release(ctx));
            g.step("start the path trace", ctx -> ctx.put(PATH_TRACE, new java.util.ArrayList<double[]>()));
            // ⚠️ The WHOLE chain, not one attack: the report is about the stage reached after two
            // hand-overs ("跳完之后的，第三次攻击"), and a hand-over is where the root-motion move is
            // re-anchored on each copy — which is exactly where two copies can disagree.
            click(g, "attack from standing");
            int stages = WitheredSet.WITHERED.lightStages().size();
            for (int stage = 1; stage < stages; stage++) {
                float clickAt = stageStartTrackTime(stage - 1) + CLICK_INTO_STAGE;
                g.timeoutMs(10_000).waitUntil("stage " + stage + " is under way", ctx -> {
                    tracePath(ctx);
                    return lightPosition(ctx) > clickAt;
                });
                click(g, "chain into stage " + (stage + 1));
            }
            g.timeoutMs(10_000).waitUntil("trace the body through the whole chain", ctx -> {
                tracePath(ctx);
                java.util.List<double[]> path = ctx.get(PATH_TRACE);
                return lightInstance(ctx) == null && path.size() > 20;
            });
            g.check("the body never doubled back on itself between samples", ctx -> {
                java.util.List<double[]> path = ctx.get(PATH_TRACE);
                // ⚠️⚠️ REVERSALS, not "distance travelled against net displacement". The chain turns
                // as it swings, so its path is legitimately much longer than the straight line
                // between its ends — the first version of this check measured that and called a
                // perfectly smooth 3.6-block chain "68% longer than it got", which says nothing.
                // Shuffling in place is a step one way followed by a step back, every tick, and the
                // only thing that sees it is the angle between consecutive steps.
                int reversals = 0;
                double worst = 0;
                double previousX = 0;
                double previousZ = 0;
                for (int i = 1; i < path.size(); i++) {
                    double dx = path.get(i)[0] - path.get(i - 1)[0];
                    double dz = path.get(i)[1] - path.get(i - 1)[1];
                    double step = Math.hypot(dx, dz);
                    // a step too small to have a direction is noise, not a reversal
                    if (step < 1e-3) {
                        continue;
                    }
                    if (previousX != 0 || previousZ != 0) {
                        double dot = dx * previousX + dz * previousZ;
                        if (dot < 0) {
                            reversals++;
                            worst = Math.max(worst, step);
                        }
                    }
                    previousX = dx / step;
                    previousZ = dz / step;
                }
                ctx.log("across " + path.size() + " samples the body reversed direction "
                        + reversals + " times, the largest such step being " + worst + " blocks");
                // A real animation turns, so a handful of reversals across a whole chain is the
                // animation; a prediction fighting a correction reverses on most ticks.
                return reversals < path.size() / 8;
            });
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️ The structural half, and it is the claim worth pinning: the four stages are four
        // SLICES of one clip, not four clip assets. If somebody ever "fixes" this by cutting the
        // animation up, the montage still plays and the combo still chains — and the library quietly
        // grows four copies of a 5.35 s take.
        s.group("the chain is three slices of one clip", g -> g
                .check("one clip, four segments, each starting later in it than the last", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    var tree = player == null ? null
                            : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(player, MOUNT);
                    var library = tree == null ? null : tree.assets();
                    var montage = library == null ? null
                            : library.get(ESAssetKinds.MONTAGE, built(ctx).lightMontageRef());
                    if (montage == null || montage.slotTrackCount() == 0) {
                        return false;
                    }
                    var segments = montage.slotTrack(0).segments();
                    float previous = -1f;
                    boolean oneClip = true;
                    boolean rising = true;
                    for (var segment : segments) {
                        oneClip &= segment.clipName().equals(segments.get(0).clipName());
                        rising &= segment.animStart() > previous;
                        previous = segment.animStart();
                        ctx.log("  segment " + segment.clipName() + " clip[" + segment.animStart()
                                + ", " + segment.animEnd() + "] at track " + segment.startPos());
                    }
                    return segments.size() == WitheredSet.WITHERED.lightStages().size()
                            && oneClip && rising;
                })
                // ⚠️ The window used to run to the last frame of its stage, which left nothing to be
                // right about — any press at all continued the chain ("light 的 combo 的窗口有点点长
                // 了"). Asserted as a fraction of the stage rather than against the constant that
                // sets it, so it says "genuinely shorter than the stage" rather than restating the
                // number.
                .check("each combo window leaves the tail of its stage alone", ctx -> {
                    var montage = lightMontageAsset(ctx);
                    if (montage == null || montage.notifyCount() == 0) {
                        ctx.log("no notifies on the light montage at all");
                        return false;
                    }
                    var stages = WitheredSet.WITHERED.lightStages();
                    boolean ok = true;
                    for (int i = 0; i < montage.notifyCount(); i++) {
                        var notify = montage.notify(i);
                        float closes = notify.time() + notify.duration();
                        int stage = stageContaining(notify.time());
                        if (stage < 0) {
                            ctx.log("  a notify at " + notify.time() + " is on no stage at all");
                            ok = false;
                            continue;
                        }
                        float ends = stageEndTrackTime(stage);
                        float spare = ends - closes;
                        ctx.log("  stage " + (stage + 1) + " window closes at " + closes
                                + ", stage ends at " + ends + " (" + spare + " spare)");
                        ok &= spare > stages.get(stage).length() * MIN_COMBO_TAIL;
                    }
                    return ok;
                }));

        s.group("left click chains every stage", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(400).step("stand still", ctx -> release(ctx));
            click(g, "the first click");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing",
                    ctx -> "1".equals(lightSection(ctx)));
            int last = WitheredSet.WITHERED.lightStages().size();
            for (int stage = 1; stage < last; stage++) {
                int next = stage + 1;
                // ⚠️ Clicked EARLY in the stage, not near its end — which is what queueing invites and
                // what makes the assertion below say something: the click happens hundreds of
                // milliseconds before the hand-over, so "the stage played out" and "the stage was cut
                // at the click" are far apart rather than a rounding difference.
                float clickAt = stageStartTrackTime(stage - 1) + CLICK_INTO_STAGE;
                g.timeoutMs(10_000).waitUntil("stage " + stage + " is under way (track " + clickAt + ")",
                        ctx -> lightPosition(ctx) > clickAt);
                click(g, "click again for stage " + next);
                final int current = stage;
                g.step("watch how the hand-over happens", ctx -> ctx.put(REACHED_IN_STAGE, 0f));
                g.timeoutMs(10_000).waitUntil("it is stage " + next, ctx -> {
                    if (String.valueOf(current).equals(lightSection(ctx))) {
                        ctx.put(REACHED_IN_STAGE,
                                Math.max(ctx.<Float>get(REACHED_IN_STAGE), lightPosition(ctx)));
                        return false;
                    }
                    ctx.log("section now " + lightSection(ctx) + " at " + lightPosition(ctx));
                    return String.valueOf(next).equals(lightSection(ctx));
                });
                // ⚠️⚠️ The whole of "连招的动画…当前的动画直接不播了就跳到下个动画去了". A QUEUED
                // continuation leaves the stage playing and follows the link at its end; a JUMPED one
                // cuts it where the click landed. Both arrive at the same section, so only WHERE THE
                // PLAYHEAD GOT TO before handing over tells them apart — and the click is deliberately
                // made well before the stage's end so the two answers are far apart.
                float ends = stageEndTrackTime(stage - 1);
                g.check("stage " + stage + " played out before handing over, rather than being cut", ctx -> {
                    float reached = ctx.get(REACHED_IN_STAGE);
                    ctx.log("stage " + current + " reached " + reached + " of its " + ends
                            + "; it was clicked at about " + clickAt);
                    return reached > ends - HANDOVER_SLACK;
                });
            }
            g.check("it reached the last stage", ctx -> String.valueOf(last).equals(lightSection(ctx)));
            g.screenshot("77_withered_combo_last");
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️⚠️⚠️ <b>A chain that stops at a stage must not be carried by the stage after it.</b>
        //
        // Reported as: hold a direction, click once, and when the first blow finishes the body
        // "往前闪现瞬移一小段，然后往前走" — intermittently, because it only happens when the chain
        // is NOT continued. It is the same defect as the heavy's step back, wearing the other
        // symptom: MontageRootMotionMove walks the track linearly, so once stage 1's section parks
        // with nothing linked, the move read on into stage 2's slice of the same take for the whole
        // blend-out. Measured off the file: skills5 travels 1.633 model units — about 0.78 blocks —
        // in the 0.3 s after stage 1 ends, which is stage 2's lunge carrying a body that is playing
        // no such thing.
        //
        // ⚠️ Asserted with NOTHING held, unlike the report: the leak does not need an input (the
        // move overrides velocity outright), and a held key would put walking into the number this
        // is measuring.
        s.group("a chain that stops at its first stage does not lurch as it fades", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over",
                    WitheredScenario::nothingPlaying);
            g.settleMs(400).step("stand still, and keep standing still", ctx -> release(ctx));
            click(g, "one click, and no second one");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing", ctx -> "1".equals(lightSection(ctx)));
            // the instant the playhead parks: "ran off the end with nowhere to go", which is when
            // the move used to start reading somebody else's slice
            g.timeoutMs(12_000).waitUntil("its stage has run out", ctx -> {
                var light = lightInstance(ctx);
                return light != null && !light.isPlaying();
            });
            g.step("mark where the body is", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.require("the player is there", player != null);
                ctx.put(FADE_FROM, new double[]{player.getX(), player.getZ()});
            });
            g.timeoutMs(12_000).waitUntil("and it has faded out", WitheredScenario::nothingPlaying);
            g.settleMs(200).check("the fade carried the body nowhere", ctx -> {
                double drift = moved(ctx, ctx.get(FADE_FROM));
                ctx.log("between the stage parking and the montage going the body moved "
                        + drift + " blocks");
                return drift < FADE_DRIFT_SLACK;
            });
        });

        // ⚠️⚠️ <b>The same key, four different attacks.</b> What is worth asserting about the heavy
        // is only the dependency — a heavy that always played its opener would look right in every
        // screenshot and in any check that merely asked whether something was playing.
        //
        // ⚠️⚠️⚠️ And the pair of two-light cases below is what pins the design. The chain
        // <b>queues</b>, so a second click early in stage 1 leaves the playhead in stage 1 for up to
        // 1.3 s; the heavy then cancels that queued stage, so it never plays and must not be paid
        // for. Clicked twice and finished at once, the answer is the ONE-light heavy; waited for and
        // finished in stage 2, it is the two-light one. A counter of clicks passes the second and
        // fails the first.
        s.group("right click plays the heavy that matches how many lights it cost", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over",
                    WitheredScenario::nothingPlaying);
            g.settleMs(400).step("stand still", ctx -> release(ctx));

            tap(g, "right click on its own", WitheredInputExample.HEAVY_KEY);
            g.timeoutMs(10_000).waitUntil("a heavy is playing", ctx -> heavyInstance(ctx) != null);
            g.check("and it is the opener", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(0).equals(heavySection(ctx));
            });
            g.screenshot("78_withered_heavy_opener");
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);

            click(g, "one light");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing", ctx -> "1".equals(lightSection(ctx)));
            heavyOutOf(g, 0);
            g.check("it is the one that follows a single light", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(1).equals(heavySection(ctx));
            });
            // ⚠️⚠️⚠️ The second report: "attacka2 放完后会往后退一步，为啥啊？动画里面似乎没有这个
            // 东西". It is not in the animation — it was the next SEGMENT's. The heavy lays four
            // clips end to end and MontageRootMotionMove reads the track linearly, so when
            // attacka2's section ended and the montage parked to blend out, the move walked on into
            // skills1's opening, which hops backwards 1.4 model units. Measured along the body's own
            // facing, because "it moved" is true of the lunge as well.
            g.step("note where the body is and which way it faces", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.require("the player is there", player != null);
                ctx.put(HEAVY_FROM, new double[]{player.getX(), player.getZ(),
                        Math.toRadians(player.getYRot())});
            });
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);
            g.settleMs(400).check("and the body did not step backwards as it ended", ctx -> {
                double along = alongFacing(ctx, ctx.get(HEAVY_FROM));
                ctx.log("the heavy carried the body " + along + " blocks along its facing");
                return along > -HEAVY_STEP_BACK_SLACK;
            });

            click(g, "one light again");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing", ctx -> "1".equals(lightSection(ctx)));
            click(g, "and a second, which is QUEUED rather than jumped to");
            g.settleMs(200).step("note where the chain actually is", ctx ->
                    ctx.log("the playhead is still in section '" + lightSection(ctx)
                            + "' while a second light has been clicked for"));
            // ⚠️⚠️ And now BOTH are queued onto the same boundary — a light stage and a heavy. The
            // heavy is what plays there, which is the whole of "优先级比触发下一段 light 高".
            heavyOutOf(g, 0);
            // ⚠️⚠️⚠️ ONE light, not two: the second was only queued, and the heavy cancelled it —
            // so it never played and must not be paid for. Reported as "理论上应该是放 attacka2 才
            // 对，但是会变成直接跳过二段 light，直接 skill1 了", which is what counting CLICKS gives.
            g.check("it follows the light that PLAYED, not the one only clicked for", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(1).equals(heavySection(ctx));
            });
            // ⚠️ "Stopped", not "gone" and not "not playing": the boundary DID hand over to the
            // stage the second click had queued — the heavy is played on top of it in the same
            // instant and asks it to blend out, and an interrupted montage goes on saying it is
            // playing for the length of that fade. What says the heavy won is that the stage was
            // told to stop as it started.
            g.check("and the light stage queued behind it was stopped as it began", ctx -> {
                var light = lightInstance(ctx);
                ctx.log("light instance after the heavy took the boundary: "
                        + (light == null ? "gone"
                        : light.currentSection() + ", stopped=" + light.isStopped()));
                return light == null || light.isStopped();
            });
            g.screenshot("79_withered_heavy_after_two");
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);

            // ⚠️ Two lights that both PLAY, which is what actually buys the third heavy — "前提是要
            // 把第二次平a放完先". Waiting for stage 2 is the whole difference from the case above.
            click(g, "light one of two");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing", ctx -> "1".equals(lightSection(ctx)));
            click(g, "light two of two");
            g.timeoutMs(10_000).waitUntil("and the chain has actually reached stage 2",
                    ctx -> "2".equals(lightSection(ctx)));
            heavyOutOf(g, 1);
            g.check("now it is the one that follows two lights", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(2).equals(heavySection(ctx));
            });
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);

            // the whole chain, and then the finisher only a whole chain can reach
            click(g, "light one of three");
            g.timeoutMs(10_000).waitUntil("stage 1 is playing", ctx -> "1".equals(lightSection(ctx)));
            click(g, "light two of three");
            // ⚠️ Aimed by stage 1's own clock, not by seeing stage 2. Stage 2's window is 0.325 s —
            // six or seven ticks — and a loaded client runs up to ten ticks in a frame: the first
            // frame that shows stage 2 can already be past its window, and a click aimed at "stage 2
            // is playing" then buys nothing (red in a full parallel sweep only, 2026-10-04). A press
            // in stage 1's last quarter second comes after stage 1's own window has shut (0.06 +
            // 0.25 × 1.30 = 0.385 s before its end, WitheredExample), so it does not link 1 → 2 a
            // second time: it is kept for ATTACK_BUFFER_SECONDS (0.4 s) and spent the instant stage
            // 2's window opens, 0.05 s into the stage — the press a player aims at the end of a
            // stage, which is what the buffer is for. From there to the end of stage 2's window is
            // 0.625 s, twelve ticks and more, so no frame steps over all of it.
            float stageOneEnds = stageEndTrackTime(0);
            g.timeoutMs(10_000).waitUntil("the chain is in stage 1's last moments, or past them", ctx -> {
                String section = lightSection(ctx);
                return "2".equals(section)
                        || "1".equals(section) && lightPosition(ctx) > stageOneEnds - 0.25f;
            });
            click(g, "light three of three");
            g.timeoutMs(10_000).waitUntil("the chain has reached stage 2", ctx -> {
                String section = lightSection(ctx);
                return "2".equals(section) || "3".equals(section);
            });
            g.timeoutMs(10_000).waitUntil("and stage 3", ctx -> "3".equals(lightSection(ctx)));
            heavyOutOf(g, 2);
            g.check("it is the finisher of a full chain", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(3).equals(heavySection(ctx));
            });
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);

            // ⚠️ And back to the opener: the chain is over, so the next press is a heavy pressed on
            // its own rather than a finisher for a chain that stopped playing. This is the half of
            // the count that On Montage Ended is responsible for, and a leftover would show up here
            // as the wrong attack rather than as anything visibly broken.
            tap(g, "right click once more, with no chain behind it",
                    WitheredInputExample.HEAVY_KEY);
            g.timeoutMs(10_000).waitUntil("a heavy is playing", ctx -> heavyInstance(ctx) != null);
            g.check("the count went back to nothing", ctx -> {
                ctx.log("heavy section " + heavySection(ctx));
                return WitheredExample.heavySection(0).equals(heavySection(ctx));
            });
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);
        });

        s.group("X and C each play a skill of their own", g -> {
            for (int i = 0; i < WitheredSet.WITHERED.skills().size(); i++) {
                String section = WitheredSet.WITHERED.skills().get(i);
                String key = WitheredInputExample.SKILL_KEYS.get(i);
                g.timeoutMs(20_000).waitUntil("whatever was playing is over",
                        WitheredScenario::nothingPlaying);
                tap(g, "press " + key, key);
                g.timeoutMs(10_000).waitUntil("a skill is playing", ctx -> skillInstance(ctx) != null);
                g.check(key + " plays " + section, ctx -> {
                    ctx.log("skill section " + skillSection(ctx));
                    return section.equals(skillSection(ctx));
                });
            }
            g.screenshot("80_withered_skill");
            g.timeoutMs(20_000).waitUntil("it plays itself out", WitheredScenario::nothingPlaying);
        });

        // ⚠️⚠️ The user's report: "角色可能飞在天上，但是bodyshape似乎仍然在地上？只有x和z轴的变化".
        // The source is imported with its height as travel and the heavies are played in flight
        // (WitheredInputExample.flightBlock), so the BODY is what goes up — measured off the
        // player's own position, which is the collision box and the camera, not the mesh.
        s.group("a heavy that rises takes the body up with it, and puts it back down", g -> {
            g.timeoutMs(20_000).waitUntil("whatever was playing is over", WitheredScenario::nothingPlaying);
            // ⚠️ Down, not merely done: a montage that ends above the ground leaves the body to fall
            // from there, and a ground noted on the way down is one the landing below never reaches
            g.timeoutMs(10_000).waitUntil("the skill before it has come down", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var mover = EsUiTest.playerMover(ctx);
                return player != null && player.onGround() && mover != null
                        && MovementModes.WALKING.equals(mover.modeId());
            });
            g.settleMs(400).step("stand still and note the ground", ctx -> {
                release(ctx);
                LocalPlayer player = ctx.mc().player;
                ctx.require("the player is there", player != null);
                var mover = EsUiTest.playerMover(ctx);
                ctx.require("the player has a mover", mover != null);
                ctx.put(RISE_GROUND, player.getY());
                ctx.put(RISE_PEAK, 0.0);
                ctx.put(RISE_FLEW, false);
                ctx.put(RISE_CORRECTIONS, new double[]{mover.correctionsApplied(), mover.correctionDistance()});
            });
            tap(g, "right click on its own", WitheredInputExample.HEAVY_KEY);
            g.timeoutMs(10_000).waitUntil("a heavy is playing", ctx -> heavyInstance(ctx) != null);
            g.timeoutMs(20_000).waitUntil("watch it to the end", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var mover = EsUiTest.playerMover(ctx);
                if (player != null) {
                    ctx.put(RISE_PEAK, Math.max(ctx.<Double>get(RISE_PEAK),
                            player.getY() - ctx.<Double>get(RISE_GROUND)));
                }
                if (mover != null && MovementModes.FLYING.equals(mover.modeId())) {
                    ctx.put(RISE_FLEW, true);
                }
                return nothingPlaying(ctx);
            });
            g.check("the body went up with the animation", ctx -> {
                var mover = EsUiTest.playerMover(ctx);
                double[] before = ctx.get(RISE_CORRECTIONS);
                ctx.log("the heavy opener lifted the body " + ctx.<Double>get(RISE_PEAK)
                        + " blocks; corrections during it: "
                        + (mover == null ? "?" : (mover.correctionsApplied() - (int) before[0])
                        + " for " + (mover.correctionDistance() - before[1]) + " blocks"));
                return ctx.<Double>get(RISE_PEAK) > RISE_MIN;
            });
            g.check("flying while it did", ctx -> ctx.<Boolean>get(RISE_FLEW));
            g.timeoutMs(5_000).waitUntil("and it lands and walks again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var mover = EsUiTest.playerMover(ctx);
                if (player != null && mover != null) {
                    // what it is waiting on, whenever it changes — a timeout says where it stopped
                    String state = mover.modeId() + " " + String.format("%.2f", player.getY() - ctx.<Double>get(RISE_GROUND));
                    if (!state.equals(ctx.get(RISE_STATE))) {
                        ctx.put(RISE_STATE, state);
                        ctx.log("mode and height above the ground: " + state);
                    }
                }
                return player != null && mover != null
                        && MovementModes.WALKING.equals(mover.modeId())
                        && Math.abs(player.getY() - ctx.<Double>get(RISE_GROUND)) < 0.05;
            });
        });

        // ⚠️⚠️ The user's report: "F3+B 下攻击时武器的碰撞箱…用完后不会消失，只有再下次触发攻击或者切换
        // prefab 的时候才会消失". The window closed and the blade left the world on time; what stayed
        // was its OUTLINE — drawn faded while switched off, at the place its last placement gave it,
        // frozen where the swing ended. Unreal draws a shape only while its collision is enabled.
        s.group("F3+B draws the blade while it swings and not after", g -> {
            g.timeoutMs(20_000).waitUntil("whatever was playing is over", WitheredScenario::nothingPlaying);
            g.settleMs(300).step("stand still", ctx -> {
                release(ctx);
                ctx.put(BLADE_DRAWN, false);
            });
            click(g, "one light");
            g.timeoutMs(20_000).waitUntil("the attack plays out, the blade watched", ctx -> {
                for (var blade : attackVolumes(ctx.mc().player)) {
                    if (com.lowdragmc.entitystudio.client.render.ColliderOutlines.shows(blade)) {
                        ctx.put(BLADE_DRAWN, true);
                    }
                }
                return lightInstance(ctx) == null && nothingPlaying(ctx);
            });
            g.check("it was drawn during the swing", ctx -> ctx.<Boolean>get(BLADE_DRAWN));
            g.settleMs(300).check("and is not drawn now the attack is over", ctx -> {
                var blades = attackVolumes(ctx.mc().player);
                StringBuilder state = new StringBuilder();
                boolean hidden = !blades.isEmpty();
                for (var blade : blades) {
                    state.append(String.format(" [on %s, in world %s, drawn %s]", blade.isCollisionEnabled(),
                            blade.isInWorld(), com.lowdragmc.entitystudio.client.render.ColliderOutlines.shows(blade)));
                    hidden &= !com.lowdragmc.entitystudio.client.render.ColliderOutlines.shows(blade);
                }
                ctx.log(blades.size() + " attack volume(s):" + state + "; open windows here "
                        + openWindowsHere(ctx).size());
                return hidden && openWindowsHere(ctx).isEmpty();
            });
        });

        // ⚠️⚠️ The user's report: "我攻击的时候按移动键会怪怪的，经常闪一下…树数据同步问题吗？". Two
        // things can make an attack flash while a direction is held, and they need different fixes:
        //   1. the montage being CUT by the movement handler — a Stop Montage with a very short fade
        //      between this character's two most distant poses. The light chain no longer opens a
        //      cancel window, so this path should now be unreachable during an attack.
        //   2. the locomotion UNDERNEATH swinging. Direction is the angle from the body's facing to
        //      its VELOCITY, and during an attack the velocity is the lunge's, not the player's — so
        //      the blend space below the montage can be walking somewhere the player is not, and the
        //      hand-back lands on it.
        s.group("an attack with a direction held does not disturb the locomotion under it", g -> {
            g.timeoutMs(10_000).waitUntil("whatever was playing is over", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.step("walk left and keep holding it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, false);
                }
            });
            g.timeoutMs(20_000).waitUntil("it is walking left",
                    ctx -> near(graphFloat(ctx, CharacterExample.DIRECTION), -90f)
                            && graphFloat(ctx, CharacterExample.SPEED) > 2f);
            g.step("start the trace", ctx -> {
                ctx.put(DIRECTION_TRACE, new java.util.ArrayList<float[]>());
                ctx.put(ATTACK_REACHED, 0f);
            });
            click(g, "attack while still holding A");
            g.step("keep holding A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 0f, 1f, false);
                }
            });
            g.timeoutMs(6_000).waitUntil("trace the attack and the second after it", ctx -> {
                java.util.List<float[]> trace = ctx.get(DIRECTION_TRACE);
                trace.add(new float[]{graphFloat(ctx, CharacterExample.SPEED),
                        graphFloat(ctx, CharacterExample.DIRECTION),
                        graphFloat(ctx, WitheredExample.WALK_RATE)});
                // ⚠️ How far the attack GOT, which is what "the movement key cut it short" means
                // observably. Asking the instance's `interrupted` flag instead looks more direct and
                // is not: the flag is read some frames after whatever set it, by which time a Stop
                // Montage has already closed the windows that would say who did it — so it can
                // report a cut without being able to name one, which is worse than not asking.
                var instance = lightInstance(ctx);
                if (instance != null) {
                    ctx.put(ATTACK_REACHED,
                            Math.max(ctx.<Float>get(ATTACK_REACHED), instance.position()));
                }
                // ⚠️ Until the montage is GONE, not until a sample count. Stopping at a fixed number
                // of samples reported "the attack reached 1.10 of its 1.30" for an attack that was
                // never cut — the loop simply stopped looking first, and the number read exactly
                // like a defect.
                return instance == null && trace.size() > 60;
            });
            g.check("the attack played to its end with the direction held", ctx -> {
                float reached = ctx.get(ATTACK_REACHED);
                float ends = stageEndTrackTime(0);
                ctx.log("the attack reached " + reached + " of its " + ends
                        + " with A held throughout");
                return reached > ends - HANDOVER_SLACK;
            });
            g.check("and the locomotion under it never pointed anywhere but left", ctx -> {
                java.util.List<float[]> trace = ctx.get(DIRECTION_TRACE);
                float worst = 0f;
                int moving = 0;
                for (float[] sample : trace) {
                    if (sample[0] < 1f) {
                        continue;
                    }
                    moving++;
                    worst = Math.max(worst,
                            Math.abs(net.minecraft.util.Mth.wrapDegrees(sample[1] - (-90f))));
                }
                ctx.log("across the attack, " + moving + " moving samples; Direction's worst "
                        + "departure from -90 was " + worst + "°");
                return moving > 10 && worst < DIRECTION_TOLERANCE;
            });
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️⚠️ Reported: attacking out of a dash occasionally leaves the character moving. Attacking out of a
        // dash sometimes leaves the character walking and attacking at once. Two things could mean:
        // the BODY keeps travelling (the dodge's layered move survived the attack that replaced it),
        // or the POSE keeps walking (the blend space under the slot is still being driven). Both are
        // measured here with no movement key held, because with one held walking IS the right answer.
        //
        // ⚠️⚠️⚠️ The click is swept across the dodge's tail rather than repeated at one moment. A
        // report that says 很低的几率 is a report about an interleaving, and five attempts that all
        // click at the same point are one attempt run five times — which is exactly the shape of
        // measurement that has fooled me repeatedly on this character.
        s.group("attacking out of a dodge does not leave the character moving", g -> {
            for (int attempt = 0; attempt < DODGE_INTO_ATTACK_ATTEMPTS; attempt++) {
                String at = "attempt " + (attempt + 1);
                g.timeoutMs(10_000).waitUntil(at + ": nothing is playing", ctx -> {
                    var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    return instances == null || instances.isEmpty();
                });
                g.settleMs(600).step(at + ": stand still", ctx -> release(ctx));
                g.step(at + ": dodge", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player != null) {
                        HeldKeys.hold(player, 0f, 0f, true);
                    }
                });
                g.settleMs(120).step(at + ": let shift go", ctx -> release(ctx));
                // Waiting for the window first guarantees the attack is ACCEPTED — before it opens
                // the gate blocks one — so the sweep below varies the timing without also varying
                // whether anything happened at all.
                g.timeoutMs(8_000).waitUntil(at + ": the dodge is cancelable", ctx -> {
                    var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                    return blueprint != null
                            && blueprint.montages().isWindowOpen(CharacterExample.CANCEL_WINDOW);
                });
                // 0 → in the dodge, later ones → its blend-out and past its end ("冲刺完")
                g.settleMs(attempt * DODGE_SWEEP_STEP_MS).step(at + ": wait "
                        + (attempt * DODGE_SWEEP_STEP_MS) + "ms into the tail", ctx -> {});
                click(g, at + ": attack out of it");
                g.timeoutMs(8_000).waitUntil(at + ": the attack is up", ctx ->
                        lightInstance(ctx) != null);
                g.step(at + ": watch the whole chain", ctx ->
                        ctx.put(ATTACK_DRIVE, new float[]{Float.MAX_VALUE, 0f}));
                g.timeoutMs(12_000).waitUntil(at + ": the chain is over", ctx -> {
                    float[] worst = ctx.get(ATTACK_DRIVE);
                    var mover = EsUiTest.playerMover(ctx);
                    var moves = mover == null ? null : mover.state().layered.moves();
                    long carrying = moves == null ? 0 : moves.stream()
                            .filter(move -> move instanceof MontageRootMotionMove)
                            .count();
                    // ⚠️ the WORST is the FEWEST, not the most: a chain with NO montage move is the
                    // defect being hunted — with nothing overriding it, horizontal velocity falls
                    // back to the walking mode's own, and the keys move the body while the attack
                    // plays. Unreal gets this by construction (PhysWalking skips CalcVelocity while
                    // HasAnimRootMotion()); we get it only for as long as the move is actually on.
                    worst[0] = Math.min(worst[0], carrying);
                    worst[1] = Math.max(worst[1], graphFloat(ctx, CharacterExample.SPEED));
                    return lightInstance(ctx) == null;
                });
                // Two propositions, and they fail for different reasons. The move count is the body:
                // no move means horizontal velocity falls back to the walking mode and the keys
                // drive it. Speed is the pose: the locomotion layer must read as standing still
                // when nothing is being asked for, however fast the montage is throwing the body
                // around — Unreal gates on acceleration for exactly this, and root motion never
                // writes acceleration.
                //
                // ⚠️ It has to be asserted HERE rather than at the end: the slot freezes the
                // locomotion underneath at full weight, so a dirty Speed is only visible on the
                // frames the montage blends out, and a reading taken once at the end would miss it.
                g.check(at + ": the attack owns the body, and nothing asks the legs to walk", ctx -> {
                    float[] worst = ctx.get(ATTACK_DRIVE);
                    ctx.log("attacking out of a dodge: the fewest montage moves carrying the body at "
                            + "any point was " + (int) worst[0] + "; Speed peaked at " + worst[1]
                            + " with nothing held");
                    return worst[0] == 1f && worst[1] < IDLE_SPEED;
                });
            }
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️⚠️⚠️ The literal reading of the report: does holding a direction through an attack
        // move the body? Unreal answers no by construction — PhysWalking skips CalcVelocity entirely
        // while HasAnimRootMotion() (CharacterMovementComponent.cpp, the
        // `!HasAnimRootMotion() && !CurrentRootMotion.HasOverrideVelocity()` guard), so input cannot
        // become velocity while a root-motion montage plays. Ours is supposed to come out the same
        // way, through MontageRootMotionMove's OVERRIDE_ALL replacing the whole proposal in
        // MovementMixer.mixProposedMoves.
        //
        // An A/B rather than a threshold: the same attack is run twice and the two travels compared,
        // so the number this asserts on is the attack's OWN lunge, whatever that happens to be, and
        // nothing has to be hard-coded or re-measured when the montage changes.
        s.group("holding a direction through an attack does not drive the body", g -> {
            attackTravel(g, "hands off", 0f, ATTACK_TRAVEL_FREE);
            attackTravel(g, "holding forward", 1f, ATTACK_TRAVEL_HELD);
            g.check("the held run really was walking when it attacked", ctx -> {
                double approached = ctx.get(ATTACK_TRAVEL_HELD + ".approach");
                double stood = ctx.get(ATTACK_TRAVEL_FREE + ".approach");
                ctx.log("before the click, the held run had walked " + approached
                        + " blocks and the free run " + stood);
                return approached > 1.0 && stood < 0.1;
            });
            g.check("the same attack travels the same distance either way", ctx -> {
                double free = ctx.get(ATTACK_TRAVEL_FREE);
                double held = ctx.get(ATTACK_TRAVEL_HELD);
                ctx.log("the attack carried the body " + free + " blocks with nothing held and "
                        + held + " with forward held");
                return held <= free + Math.max(ATTACK_TRAVEL_SLACK_MIN,
                        Math.abs(free) * ATTACK_TRAVEL_SLACK_FRACTION);
            });
            g.check("the attack covers the locomotion underneath it", ctx -> {
                ctx.log("the attack's weight peaked at " + ctx.<Float>get(ATTACK_TRAVEL_HELD + ".peak")
                        + " and then dipped to " + ctx.<Float>get(ATTACK_TRAVEL_HELD + ".dip")
                        + " (hands off: peak " + ctx.<Float>get(ATTACK_TRAVEL_FREE + ".peak")
                        + ", dip " + ctx.<Float>get(ATTACK_TRAVEL_FREE + ".dip") + ")");
                return ctx.<Float>get(ATTACK_TRAVEL_HELD + ".peak") > 0.9f;
            });
            g.step("let go", ctx -> release(ctx));
        });

        // ⚠️⚠️⚠️ <b>The standard the whole prediction arrangement is held to.</b> A correction is not
        // a feature that fires now and then — it is the answer to "the two sides computed different
        // things from the same inputs", and with a lossless loopback connection and deterministic
        // code that must never happen. Unreal's tolerance is the same as ours to the millimetre
        // ({@code MAXPOSITIONERRORSQUARED = 3} → 1.73 cm, against our 0.017 blocks), and Unreal does
        // not stutter, because in Unreal the two sides agree.
        //
        // <p>Measured from a real session before this existed: <b>20 corrections in 77 seconds</b>,
        // the worst 1.13 blocks — a visible snap every four seconds. So this starts red on purpose,
        // and the number it reports is the thing to drive to zero.
        s.group("ordinary play never makes the server correct the client", g -> {
            g.timeoutMs(10_000).waitUntil("nothing is playing", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(400).step("start counting", ctx -> {
                release(ctx);
                MoveDebug.reset();
                // on for the run, so a red here comes with the line that says what diverged
                MoveDebug.logCorrections = true;
                ctx.put(SPUN_TOTAL, 0f);
            });
            // walking while turning, both ways, as a person does
            spinWhileHolding(g, "walk out turning right", 1f, 0f, 3f, 25);
            spinWhileHolding(g, "strafe turning left", 0f, 1f, -4f, 25);
            spinWhileHolding(g, "back up turning right", -1f, 0f, 2f, 25);
            // and then the two things that carry the body by root motion rather than by locomotion,
            // which is where a facing that disagrees turns into a position that disagrees
            g.step("dodge", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, 1f, 0f, true);
                }
            });
            g.settleMs(120).step("let shift go", ctx -> release(ctx));
            spinWhileHolding(g, "turn through the dodge", 0f, 0f, 5f, 30);
            click(g, "attack");
            spinWhileHolding(g, "turn through the attack", 0f, 0f, -5f, 40);
            g.step("stop", ctx -> release(ctx));
            g.check("the view really did swing during all that", ctx -> {
                float spun = ctx.get(SPUN_TOTAL);
                ctx.log("the view turned " + spun + "° in total during the run");
                return spun > 180f;
            });
            g.settleMs(600).check("the server never had to correct anybody", ctx -> {
                int corrections = MoveDebug.serverCorrections();
                ctx.log("across a walk, a dodge and an attack on a loopback connection the server "
                        + "issued " + corrections + " correction(s); this client applied "
                        + MoveDebug.clientCorrections());
                return corrections == 0;
            });
        });

        // ⚠️⚠️⚠️ What a player actually does, and what every check above carefully avoids doing:
        // mash the button. Reported as a three-stage chain skipping one or two of its stages.
        // Every other attack check here clicks once, waits, and looks — which exercises the chain
        // one deliberate press at a time and can never see what happens when presses arrive faster
        // than the chain advances.
        s.group("mashing the button walks the chain in order and never skips a stage", g -> {
            g.timeoutMs(10_000).waitUntil("nothing is playing", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                return instances == null || instances.isEmpty();
            });
            g.settleMs(400).step("stand still and start recording", ctx -> {
                release(ctx);
                ctx.put(SECTION_TRACE, new java.util.ArrayList<String>());
                ctx.put(MASH_POLLS, 0);
            });
            g.timeoutMs(15_000).waitUntil("mash it until the chain is over", ctx -> {
                // ⚠️ Press and RELEASE, alternating: the attack is bound to Started, so a button
                // held down is one press however long it is held. Holding it was the first attempt
                // and it advanced the chain exactly once — which looks like the chain being stuck
                // rather than like the test never mashing anything.
                int poll = ctx.<Integer>get(MASH_POLLS) + 1;
                ctx.put(MASH_POLLS, poll);
                if ((poll & 1) == 0) {
                    release(ctx);
                } else {
                    HeldKeys.raw(WitheredInputExample.ATTACK_KEY);
                }
                java.util.List<String> seen = ctx.get(SECTION_TRACE);
                String section = lightSection(ctx);
                if (!section.isEmpty() && (seen.isEmpty() || !seen.get(seen.size() - 1).equals(section))) {
                    seen.add(section);
                }
                return seen.size() >= WitheredSet.WITHERED.lightStages().size() || seen.size() > 6;
            });
            g.step("stop mashing", ctx -> release(ctx));
            g.check("the sections it visited were 1, 2, 3 with nothing skipped", ctx -> {
                java.util.List<String> seen = ctx.get(SECTION_TRACE);
                ctx.log("mashing walked the chain through " + seen);
                for (int i = 0; i < seen.size(); i++) {
                    if (!String.valueOf(i + 1).equals(seen.get(i))) {
                        return false;
                    }
                }
                return seen.size() == WitheredSet.WITHERED.lightStages().size();
            });
            g.settleMs(2_500).step("let it finish", ctx -> release(ctx));
        });

        // ⚠️⚠️⚠️ The report, reproduced literally: a direction held, a dodge, and the attack mashed. Three at once,
        // and every earlier group in this file has at most two of them — the dodge-into-attack
        // sweep lets go of every key, the mashing group never dodges, and the held-direction A/B
        // never cuts a dodge short. That gap is why three real defects were found and fixed by
        // reading rather than by reproducing, and why none of them can be said to be THIS one.
        //
        // <p>What holding a direction changes is not incidental: it is what makes the dodge end
        // early, through its own cancel window. So the attack starts while the dodge is being cut,
        // which is the one moment two montages are handing the body's travel between them.
        s.group("mashing an attack out of a dodge with a direction held does not drive the body", g -> {
            heldDodgeThenMash(g, "hands off", 0f, HELD_MASH_FREE, true);
            heldDodgeThenMash(g, "holding forward", 1f, HELD_MASH_HELD, true);
            // ⚠️⚠️⚠️ The control this group did not have, and without which its numbers cannot be
            // read: the same mash, at the same cadence, with the same direction held, and NO dodge
            // in front of it. Everything above varies two things at once — "out of a dodge" and
            // "mashed" — so a chain that stopped on its first stage could be blamed on either.
            heldDodgeThenMash(g, "no dodge", 1f, HELD_MASH_ALONE, false);
            g.check("mashing reaches the later stages when no dodge came first", ctx -> {
                ctx.log("no dodge:   " + mashSummary(ctx, HELD_MASH_ALONE));
                ctx.log("after one: " + mashSummary(ctx, HELD_MASH_HELD));
                return ctx.<java.util.List<String>>get(HELD_MASH_ALONE + ".stages").size() > 1;
            });
            g.check("an attack actually played in both runs", ctx -> {
                int free = ctx.get(HELD_MASH_FREE + ".live");
                int held = ctx.get(HELD_MASH_HELD + ".live");
                ctx.log("an attack was live for " + free + " polls of "
                        + ctx.<Integer>get(HELD_MASH_FREE + ".polls") + " free, and " + held + " of "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".polls") + " held");
                return free > 0 && held > 0;
            });
            // ⭐⭐⭐ What each section of the chain is WORTH, straight out of the asset through the
            // solver's own extraction. Without it a section that carries the body nowhere reads the
            // same as a section whose travel the solver lost, and those are opposite bugs.
            g.check("every section of the chain has travel of its own to give", ctx -> {
                var travel = sectionTravel(ctx);
                ctx.log("the light montage's sections offer " + travel + " model units of travel");
                return travel.size() == 3 && travel.stream().allMatch(d -> d > 0.1);
            });
            g.check("the held run really was asking to move the whole time", ctx -> {
                double asked = ctx.get(HELD_MASH_HELD + ".asked");
                ctx.log("the held run's requested move summed to " + asked
                        + " over the chain; the free run's " + ctx.<Double>get(HELD_MASH_FREE + ".asked"));
                return asked > 5.0 && ctx.<Double>get(HELD_MASH_FREE + ".asked") < 1.0;
            });
            // ⚠️⚠️⚠️ The invariant is that the attack KEEPS ITS LUNGE, not that the held run stays
            // put. Read the report the wrong way round and it looks like held travel is the fault;
            // the numbers say otherwise — a chain out of a dodge carries the body 7.03 with the
            // keys down and 7.06 with them up, and a mash with no dodge in front of it does 7.07.
            // What a player reports as "the attack plays on the spot and I walk through it" is the
            // lunge going missing, not the keys adding anything.
            //
            // ⚠️ Those three numbers replaced 1.46 / 0.19 / "about 1.45", which were taken over
            // two thirds of a second and are what made this check unreadable — DODGE_MASH_POLLS.
            g.check("the chain kept its lunge in both runs", ctx -> {
                double free = ctx.get(HELD_MASH_FREE);
                double held = ctx.get(HELD_MASH_HELD);
                ctx.log("re-anchors: " + ctx.<Integer>get(HELD_MASH_FREE + ".reanchors") + " free, "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".reanchors") + " held; worst lag behind"
                        + " the playhead: " + ctx.<Float>get(HELD_MASH_FREE + ".lag") + " free, "
                        + ctx.<Float>get(HELD_MASH_HELD + ".lag") + " held");
                ctx.log("out of a dodge the chain carried the body " + free + " free and " + held
                        + " held; the fewest montage moves carrying it while an attack was live was "
                        + ctx.<Integer>get(HELD_MASH_FREE + ".carry") + " free and "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".carry") + " held; last move free="
                        + ctx.<String>get(HELD_MASH_FREE + ".move") + " held="
                        + ctx.<String>get(HELD_MASH_HELD + ".move"));
                ctx.log("instance:section as it went — free "
                        + ctx.<java.util.List<String>>get(HELD_MASH_FREE + ".stages") + ", held "
                        + ctx.<java.util.List<String>>get(HELD_MASH_HELD + ".stages")
                        + "; the ComboWindow was open on " + ctx.<Integer>get(HELD_MASH_FREE + ".combo")
                        + " polls free and " + ctx.<Integer>get(HELD_MASH_HELD + ".combo") + " held");
                ctx.log("a CancelWindow was open on " + ctx.<Integer>get(HELD_MASH_FREE + ".cancel")
                        + " polls free and " + ctx.<Integer>get(HELD_MASH_HELD + ".cancel")
                        + " held; the chain was live but fading on "
                        + ctx.<Integer>get(HELD_MASH_FREE + ".cut") + " free and "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".cut") + " held");
                return free >= LUNGE_MIN && held >= LUNGE_MIN;
            });
            g.check("and the chain carried it no further for it", ctx -> {
                double free = perStageTravel(ctx, HELD_MASH_FREE);
                double held = perStageTravel(ctx, HELD_MASH_HELD);
                ctx.log("one completed stage of the chain carried the body " + free + " blocks free "
                        + ctx.<java.util.List<Double>>get(HELD_MASH_FREE + ".stagePaths")
                        + " over " + ctx.<java.util.List<Integer>>get(HELD_MASH_FREE + ".stagePollCounts")
                        + " polls, and " + held + " held "
                        + ctx.<java.util.List<Double>>get(HELD_MASH_HELD + ".stagePaths")
                        + " over " + ctx.<java.util.List<Integer>>get(HELD_MASH_HELD + ".stagePollCounts"));
                ctx.log("every anchor that carried each stage — free "
                        + ctx.<java.util.List<String>>get(HELD_MASH_FREE + ".stageAnchorSets")
                        + ", held " + ctx.<java.util.List<String>>get(HELD_MASH_HELD + ".stageAnchorSets"));
                ctx.log("whole-run readings, for diagnosis only — path while live "
                        + ctx.<Double>get(HELD_MASH_FREE + ".livePath") + " free over "
                        + ctx.<Integer>get(HELD_MASH_FREE + ".live") + " of "
                        + ctx.<Integer>get(HELD_MASH_FREE + ".polls") + " polls, "
                        + ctx.<Double>get(HELD_MASH_HELD + ".livePath") + " held over "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".live") + " of "
                        + ctx.<Integer>get(HELD_MASH_HELD + ".polls")
                        + "; furthest from the start " + ctx.<Double>get(HELD_MASH_FREE)
                        + " free and " + ctx.<Double>get(HELD_MASH_HELD) + " held — see"
                        + " ATTACK_TRAVEL_SLACK_FRACTION for why neither pair is what is judged");
                return held <= free * (1 + ATTACK_TRAVEL_SLACK_FRACTION);
            });
            // ⭐⭐⭐ The check that catches the real defect, and the reason the per-stage numbers
            // were worth building. Every completed stage must carry the body SOMETHING: a stage
            // that plays its animation and moves the body nowhere is the reported "第三段 light
            // 只有动画但原地不动", and it is invisible in any total — six stages of which one is
            // dead still add up to a run that looks like it travelled.
            //
            // ⚠️ Against the ASSET rather than a constant: `sectionTravel` says what each section
            // is worth, so a stage that delivers a fraction of its own section is caught without
            // anybody having to keep a number here in step with the animation.
            g.check("and no stage played its animation without carrying the body", ctx -> {
                var offered = sectionTravel(ctx);
                boolean ok = true;
                for (String run : new String[]{HELD_MASH_FREE, HELD_MASH_HELD}) {
                    java.util.List<Double> paths = ctx.get(run + ".stagePaths");
                    java.util.List<String> stages = ctx.get(run + ".stages");
                    for (int i = 0; i < paths.size(); i++) {
                        // stages[i] is "instance:section"; the section names are 1-based
                        int section = Integer.parseInt(
                                stages.get(i).substring(stages.get(i).indexOf(':') + 1)) - 1;
                        double should = section < offered.size() ? offered.get(section) : 0;
                        if (should > 0.1 && paths.get(i) < should * DEAD_STAGE_FRACTION) {
                            ctx.log("stage " + stages.get(i) + " of the " + run + " run carried "
                                    + paths.get(i) + " where its section offers " + should
                                    + "; the anchors it was carried by were "
                                    + ctx.<java.util.List<String>>get(run + ".stageAnchorSets").get(i));
                            ok = false;
                        }
                    }
                }
                return ok;
            });
            g.step("let go", ctx -> release(ctx));
        });

        s.teardown("give the keyboard back", ctx -> release(ctx));
        s.teardown("back to first person", ctx ->
                ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("take the character off", sc -> sc.server().getCommands()
                .performPrefixedCommand(sc.player().createCommandSourceStack().withPermission(4)
                        .withSuppressedOutput(), "es unmount @s " + MOUNT));
    }

    /**
     * Holds one direction and asserts the two halves of "the body strafes": {@code Direction} lands
     * in the quadrant the key names, and the body's yaw is still the camera's.
     *
     * @param forward   {@code Input}'s own sign — W positive
     * @param strafe    positive is LEFT, which is {@code leftImpulse} and {@code Orientation}'s +X
     * @param expected  where {@code Direction} should end up, degrees
     */
    /**
     * One attack, from a standstill, with {@code forward} held throughout — and how far the body
     * travelled from the frame the attack appeared to the frame it ended.
     *
     * <p>⚠️ Measured from when the montage EXISTS, not from the click: with a direction held the
     * character is already walking when the click lands, and counting that walk would put the two
     * halves of the A/B on different footings.
     */
    private static void attackTravel(ScenarioBuilder g, String label, float forward, String into) {
        g.timeoutMs(10_000).waitUntil(label + ": nothing is playing", ctx -> {
            var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances == null || instances.isEmpty();
        });
        g.settleMs(600).step(label + ": settle", ctx -> release(ctx));
        g.step(label + ": hold", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.hold(player, forward, 0f, false);
            }
            ctx.put(into + ".before", player == null
                    ? new double[]{0, 0} : new double[]{player.getX(), player.getZ()});
        });
        // with forward held, long enough to be walking at full speed before the attack starts
        g.settleMs(700).step(label + ": get going", ctx -> {});
        click(g, label + ": attack");
        g.timeoutMs(8_000).waitUntil(label + ": the attack is up", ctx -> lightInstance(ctx) != null);
        g.step(label + ": mark", ctx -> {
            LocalPlayer player = ctx.mc().player;
            // ⚠️⚠️ The control, and without it this whole group proves nothing: two runs that agree
            // to the last decimal are what "the input changed nothing" looks like AND what "the key
            // never went down" looks like. This is how the two are told apart.
            ctx.put(into + ".approach", moved(ctx, ctx.get(into + ".before")));
            ctx.put(into + ".from", player == null
                    ? new double[]{0, 0} : new double[]{player.getX(), player.getZ()});
            ctx.put(into, 0d);
            ctx.put(into + ".peak", 0f);
            ctx.put(into + ".dip", 1f);
        });
        g.timeoutMs(12_000).waitUntil(label + ": the attack is over", ctx -> {
            ctx.put(into, Math.max(ctx.get(into), moved(ctx, ctx.get(into + ".from"))));
            // ⚠️ What decides whether the pose underneath can be seen at all. SlotNode only updates
            // its source while sourceWeight is relevant, and with one montage on the slot
            // sourceWeight is 1 − this. At full weight the locomotion below is frozen, exactly as
            // Unreal freezes it (bAlwaysUpdateSourcePose defaults to false), and a dirty Speed
            // cannot show. Anywhere this dips mid-chain is a window where it can.
            var instance = lightInstance(ctx);
            if (instance != null) {
                float w = instance.weight();
                ctx.put(into + ".peak", Math.max(ctx.<Float>get(into + ".peak"), w));
                if (ctx.<Float>get(into + ".peak") > 0.9f) {
                    ctx.put(into + ".dip", Math.min(ctx.<Float>get(into + ".dip"), w));
                }
            }
            return lightInstance(ctx) == null;
        });
        g.step(label + ": release", ctx -> release(ctx));
    }

    /**
     * Holds a direction and <b>swings the view</b> for a while — the thing a person does and a
     * scripted walk does not.
     *
     * <p>⚠️⚠️ The mouse is in here on purpose. A first attempt at this group held keys with the view
     * locked and came out clean, which proves only that a body walking in a straight line agrees
     * with itself. The body's facing is what root motion is rotated by and what
     * {@code CharacterIntentBlock} measures its stick deflection against, so a view that moves is
     * the difference between the two sides having the same input and merely having the same keys.
     *
     * <p>Turned inside the poll rather than once per step, because a single large jump is one tick's
     * worth of divergence and a person produces one every frame for as long as they are turning.
     */
    private static void spinWhileHolding(ScenarioBuilder g, String label, float forward, float strafe,
                                         float degreesPerPoll, int polls) {
        g.step(label, ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.hold(player, forward, strafe, false);
            }
            ctx.put(label + ".polls", 0);
        });
        g.timeoutMs(20_000).waitUntil(label + " — and look around", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                float was = player.getYRot();
                // vanilla's own mouse path: Entity.turn scales by 0.15, so this is the same
                // arithmetic a real flick goes through, mixin and input clock included
                player.turn(degreesPerPoll / 0.15f, 0);
                // ⚠️ Accumulated so the group can prove the view actually moved. A scripted turn
                // that silently does nothing looks exactly like a turn that caused no divergence.
                ctx.put(SPUN_TOTAL, ctx.<Float>get(SPUN_TOTAL)
                        + Math.abs(net.minecraft.util.Mth.wrapDegrees(player.getYRot() - was)));
            }
            int done = ctx.<Integer>get(label + ".polls") + 1;
            ctx.put(label + ".polls", done);
            return done >= polls;
        });
    }

    private static void walk(ScenarioBuilder s, String label, float forward, float strafe,
                             float expected, String screenshot) {
        s.group("walking " + label + " reads as direction " + (int) expected, g -> {
            g.step("remember where the player was", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(START_XZ, player == null
                        ? new double[]{Double.NaN, Double.NaN}
                        : new double[]{player.getX(), player.getZ()});
            });
            g.step("hold it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.hold(player, forward, strafe, false);
                }
            });
            g.timeoutMs(20_000).waitUntil("it is moving", ctx -> travelled(ctx) > 1.5);
            g.timeoutMs(20_000).waitUntil("and Direction reaches " + (int) expected + "°",
                    ctx -> near(graphFloat(ctx, CharacterExample.DIRECTION), expected));
            g.check("Direction, and the speed it was read at", ctx -> {
                float direction = graphFloat(ctx, CharacterExample.DIRECTION);
                ctx.log("direction " + direction + "° (wanted " + expected + "), speed "
                        + graphFloat(ctx, CharacterExample.SPEED));
                return near(direction, expected);
            });
            // ⚠️ The other half, and the one that makes the first half mean anything: with
            // orientToMovement off the body must NOT have turned toward the travel. If it had,
            // Direction would be heading back to 0 and this character would be CharacterScenario's
            // with extra clips.
            g.check("and the body is still facing the camera, not the travel", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var mover = EsUiTest.playerMover(ctx);
                if (player == null || mover == null) {
                    return false;
                }
                float off = net.minecraft.util.Mth.wrapDegrees(mover.yaw() - player.getYRot());
                ctx.log("body " + mover.yaw() + "° vs view " + player.getYRot() + "°, off by " + off);
                return Math.abs(off) < 5f;
            });
            // the walk is what the blend space is playing, so the rate it plays at is 1 until
            // something pushes the body past WALK_SPEED — nothing here does
            g.check("and the walk is playing at its authored rate", ctx -> {
                float rate = graphFloat(ctx, WitheredExample.WALK_RATE);
                ctx.log("walk rate " + rate);
                return Math.abs(rate - 1f) < 0.05f;
            });
            g.screenshot(screenshot);
            g.step("let go", ctx -> release(ctx));
            g.settleMs(300).step("and come to a stop", ctx -> { });
        });
    }

    private static boolean near(float actual, float expected) {
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(actual - expected)) < DIRECTION_TOLERANCE;
    }

    /**
     * A dodge taken with {@code forward} held — so the hold cuts it short through its cancel window
     * — and the attack button mashed from that moment on, for as long as the chain runs.
     *
     * <p>Records how far the body travelled from the frame the first attack appeared, and how much
     * movement was being <b>asked for</b> over the same span. The second is the control: two runs
     * that travel the same distance prove nothing if the held one was not actually holding.
     *
     * @param dodge false for the control run, which mashes the same way with nothing in front of it
     */
    private static void heldDodgeThenMash(ScenarioBuilder g, String label, float forward, String into,
                                          boolean dodge) {
        g.timeoutMs(10_000).waitUntil(label + ": nothing is playing", ctx -> {
            var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances == null || instances.isEmpty();
        });
        g.settleMs(600).step(label + ": settle", ctx -> release(ctx));
        // the dodge, taken with the direction already down: shift and the direction together
        g.step(label + (dodge ? ": dodge while holding" : ": take the direction, no dodge"), ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.hold(player, forward, 0f, dodge);
            }
        });
        g.settleMs(120).step(label + ": shift up, direction stays", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.hold(player, forward, 0f, false);
            }
            ctx.put(into + ".polls", 0);
            ctx.put(into + ".asked", 0d);
            ctx.put(into, 0d);
            // ⚠️ An empty array rather than null: the context stores values, not absences.
            ctx.put(into + ".from", new double[0]);
            ctx.put(into + ".live", 0);
            // ⭐⭐⭐ The phase-free half of the travel reading — see ATTACK_TRAVEL_SLACK_FRACTION.
            // Path walked ACROSS CONSECUTIVE LIVE POLLS, so neither the chain's backsteps nor the
            // walking between chains can reach it; `.from` measures neither.
            ctx.put(into + ".livePath", 0d);
            ctx.put(into + ".lastLive", new double[0]);
            ctx.put(into + ".stagePath", 0d);
            ctx.put(into + ".stagePaths", new java.util.ArrayList<Double>());
            // ⚠️⚠️⚠️ The control that makes a stage's path readable at all. "Stage 3 carried the
            // body 0.009" has two causes that no distance can tell apart — travel that went
            // missing, and a stage that only got five frames on screen — and this is which.
            ctx.put(into + ".stagePolls", 0);
            ctx.put(into + ".stagePollCounts", new java.util.ArrayList<Integer>());
            // ⚠️ EVERY anchor that carried the stage, not the one that happened to be there as it
            // ended — by then the next montage's move is already in the list, and sampling that
            // reported a stage as carried by a move anchored in a section it had left.
            ctx.put(into + ".stageAnchors", new java.util.LinkedHashSet<Float>());
            ctx.put(into + ".stageAnchorSets", new java.util.ArrayList<String>());
            ctx.put(into + ".carry", Integer.MAX_VALUE);
            ctx.put(into + ".anchor", Float.NaN);
            ctx.put(into + ".reanchors", 0);
            ctx.put(into + ".lag", 0f);
            ctx.put(into + ".move", "");
            // ⚠️⚠️⚠️ What the travel number cannot tell apart, and the reason this group was read
            // wrong for a day. A chain that ADVANCED through its stages and one that RESTARTED
            // stage one over and over both come out as "less than a stage's lunge" — the stages of
            // this flourish do not all travel the same way — so the distance alone cannot say which
            // happened. `instance:section` says it outright: one id walking 1, 2, 3 is a chain; a
            // new id on every press is the chain being replayed from its start; one id stuck on 1
            // is what a window too short to reach a section boundary looks like.
            ctx.put(into + ".stages", new java.util.ArrayList<String>());
            // and the two gates the chain is advanced through, so a stalled chain can be told from a
            // shut window without guessing which it was
            ctx.put(into + ".combo", 0);
            ctx.put(into + ".cancel", 0);
            ctx.put(into + ".cut", 0);
        });
        // mash from inside the dodge onwards — the presses land while it is being cut short
        g.timeoutMs(20_000).waitUntil(label + ": mash through it", ctx -> {
            LocalPlayer player = ctx.mc().player;
            int poll = ctx.<Integer>get(into + ".polls") + 1;
            ctx.put(into + ".polls", poll);
            if (player != null) {
                // ⚠️⚠️ RELEASE first, then put the direction back. HeldKeys.hold writes the movement
                // keys and leaves the mouse alone, so alternating hold/raw pressed the attack once
                // and then held it down for ever — one Started trigger, spent while the dodge was
                // still blocking, and an attack that never played at all. 80 polls of that reported
                // a perfectly matched pair of zeroes.
                release(ctx);
                HeldKeys.hold(player, forward, 0f, false);
                if ((poll & 1) == 1) {
                    HeldKeys.raw(WitheredInputExample.ATTACK_KEY);
                }
            }
            var mover = EsUiTest.playerMover(ctx);
            if (mover != null) {
                ctx.put(into + ".asked", ctx.<Double>get(into + ".asked")
                        + mover.requestedMove(new org.joml.Vector3f()).length());
            }
            // ⚠️ Length, not null: the context stores values rather than absences, so "not marked
            // yet" is the empty array. Comparing it against null instead left the mark unset for
            // ever and every travel reading came out 0.00 — a pair of numbers that agreed
            // perfectly and measured nothing.
            double[] from = ctx.get(into + ".from");
            var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
            if (blueprint != null && blueprint.montages().isWindowOpen(WitheredExample.COMBO_WINDOW)) {
                ctx.put(into + ".combo", ctx.<Integer>get(into + ".combo") + 1);
            }
            if (blueprint != null && blueprint.montages().isWindowOpen(CharacterExample.CANCEL_WINDOW)) {
                ctx.put(into + ".cancel", ctx.<Integer>get(into + ".cancel") + 1);
            }
            var light = lightInstance(ctx);
            if (light != null && !light.isPlaying()) {
                // there but fading: the chain is still listed, and Montage Is Playing — which the
                // script's "can I advance" reads — already answers no for it
                ctx.put(into + ".cut", ctx.<Integer>get(into + ".cut") + 1);
            }
            if (light != null) {
                java.util.List<String> stages = ctx.get(into + ".stages");
                String stage = light.instanceId() + ":" + light.currentSection();
                if (stages.isEmpty() || !stages.get(stages.size() - 1).equals(stage)) {
                    // ⭐ The stage that just ended is a COMPLETE one, so its path can be compared
                    // with any other complete stage. The one still running is banked here only
                    // when the next begins, which is what leaves the run's final, half-played
                    // stage out of the reckoning — see ATTACK_TRAVEL_SLACK_FRACTION.
                    if (!stages.isEmpty()) {
                        ctx.<java.util.List<Double>>get(into + ".stagePaths")
                                .add(ctx.<Double>get(into + ".stagePath"));
                        ctx.<java.util.List<Integer>>get(into + ".stagePollCounts")
                                .add(ctx.<Integer>get(into + ".stagePolls"));
                        ctx.<java.util.List<String>>get(into + ".stageAnchorSets")
                                .add(ctx.get(into + ".stageAnchors").toString());
                    }
                    ctx.put(into + ".stageAnchors", new java.util.LinkedHashSet<Float>());
                    ctx.put(into + ".stagePath", 0d);
                    ctx.put(into + ".stagePolls", 0);
                    stages.add(stage);
                }
                ctx.put(into + ".stagePolls", ctx.<Integer>get(into + ".stagePolls") + 1);
                ctx.put(into + ".live", ctx.<Integer>get(into + ".live") + 1);
                // ⚠️ The answer to "why was the lunge missing": travel comes from a layered move,
                // so a chain that stayed put either never had one or lost it.
                var carrying = mover == null ? null : mover.state().layered.moves();
                int moves = carrying == null ? 0 : (int) carrying.stream()
                        .filter(m -> m instanceof MontageRootMotionMove).count();
                ctx.put(into + ".carry", Math.min(ctx.<Integer>get(into + ".carry"), moves));
                // ⚠️ The move's own words — its anchor, its rate and how far into it the extraction
                // has got. A move that exists and carries nothing is anchored somewhere the clip
                // has no travel left, and only these numbers say where.
                if (carrying != null && !carrying.isEmpty()) {
                    ctx.put(into + ".move", String.valueOf(carrying));
                }
                // ⚠️⚠️⚠️ The two numbers that say whether re-anchoring is the fault. A move reads
                // the clip from {@code startPosition + elapsed}; the montage plays from its own
                // playhead. While the two agree the travel comes out whole. If a re-anchor lands a
                // tick late — the request rides the NEXT tick, by which time the playhead has moved
                // on — the move is put back to ground the montage has already covered, and every
                // press during a mash costs one tick of travel.
                for (var move : carrying == null ? java.util.List.<Object>of() : carrying) {
                    if (!(move instanceof MontageRootMotionMove root)) {
                        continue;
                    }
                    float anchor = root.startPosition;
                    ctx.<java.util.Set<Float>>get(into + ".stageAnchors").add(anchor);
                    if (Float.compare(anchor, ctx.<Float>get(into + ".anchor")) != 0) {
                        ctx.put(into + ".anchor", anchor);
                        ctx.put(into + ".reanchors", ctx.<Integer>get(into + ".reanchors") + 1);
                    }
                    var live = lightInstance(ctx);
                    if (live != null) {
                        float lag = live.position() - (anchor + root.elapsed);
                        ctx.put(into + ".lag", Math.max(ctx.<Float>get(into + ".lag"), lag));
                    }
                }
                if (from.length == 0 && player != null) {
                    from = new double[]{player.getX(), player.getZ()};
                    ctx.put(into + ".from", from);
                }
                if (from.length == 2) {
                    ctx.put(into, Math.max(ctx.<Double>get(into), moved(ctx, from)));
                }
                // the same two frames the attack was live for, end to end — a step of the path
                double[] wasLive = ctx.get(into + ".lastLive");
                if (wasLive.length == 2) {
                    double step = moved(ctx, wasLive);
                    ctx.put(into + ".livePath", ctx.<Double>get(into + ".livePath") + step);
                    ctx.put(into + ".stagePath", ctx.<Double>get(into + ".stagePath") + step);
                }
                if (player != null) {
                    ctx.put(into + ".lastLive", new double[]{player.getX(), player.getZ()});
                }
            } else {
                // ⚠️ The chain is between stages or over: this frame's movement is walking, and
                // joining across it would put the walk back into the attack's own path.
                ctx.put(into + ".lastLive", new double[0]);
            }
            // ⚠️ Bounded by polls rather than only by "the chain is over": a wait that times out
            // reports an ERROR and no numbers, and the numbers are the whole point. Giving up
            // after MASH_POLLS lets the checks below say what was actually seen — including
            // "no attack ever started", which is a finding rather than a broken test.
            // ⚠️⚠️ A chain that was seen ONCE is not a chain. The first version stopped on "an
            // attack existed and now does not", and a mash during a dodge produces exactly that —
            // one flash of an attack that dies immediately — so the travel was measured over a
            // window with no attack in it and reported a confident 0.00.
            return poll >= DODGE_MASH_POLLS
                    || (ctx.<Integer>get(into + ".live") >= 8 && lightInstance(ctx) == null);
        });
        g.step(label + ": release", ctx -> release(ctx));
    }

    /**
     * How far one <b>completed</b> stage of the chain carried the body, averaged over the stages a
     * mash run got through — the quantity the two mash runs are judged by, and the only one of this
     * helper's readings that two runs can be compared on at all.
     *
     * <p>See {@link #ATTACK_TRAVEL_SLACK_FRACTION} for the measurements that ruled the others out.
     */
    private static double perStageTravel(TestContext ctx, String into) {
        java.util.List<Double> paths = ctx.get(into + ".stagePaths");
        return paths.isEmpty() ? 0
                : paths.stream().mapToDouble(Double::doubleValue).sum() / paths.size();
    }

    /** Everything one mash run recorded, on one line — the numbers two runs are compared by. */
    private static String mashSummary(TestContext ctx, String into) {
        return "carried " + ctx.<Double>get(into) + " through "
                + ctx.<java.util.List<String>>get(into + ".stages") + ", live "
                + ctx.<Integer>get(into + ".live") + "/" + ctx.<Integer>get(into + ".polls")
                + " polls, ComboWindow open " + ctx.<Integer>get(into + ".combo")
                + ", fading " + ctx.<Integer>get(into + ".cut")
                + ", fewest carrying " + ctx.<Integer>get(into + ".carry")
                + ", last move " + ctx.<String>get(into + ".move");
    }

    /**
     * One click: the press and the release as two steps.
     *
     * <p>⚠️ Two steps because a key that goes down and up inside one of them is one frame's worth of
     * both, and the action's {@code Started} is an edge. It is also why a <i>held</i> button cannot
     * chain a combo on its own — which is the behaviour wanted.
     */
    private static void click(ScenarioBuilder g, String label) {
        tap(g, label, WitheredInputExample.ATTACK_KEY);
    }

    /** One press of any raw key, as the same two steps a click is. */
    private static void tap(ScenarioBuilder g, String label, String key) {
        g.step(label, ctx -> HeldKeys.raw(key));
        g.settleMs(120).step(label + " :let go", ctx -> release(ctx));
    }

    /**
     * Right click during the chain, and wait for the heavy to take the stage boundary — recording
     * how far the stage got before it did.
     *
     * <p>⚠️⚠️ <b>That recording is the assertion.</b> "A heavy played" is true of the cut-in version
     * too, which is what this replaced: the right button used to stop the light attack where the
     * click landed. The two are only told apart by <b>where the light chain's playhead got to</b>,
     * and the click is made early in the stage so the two answers are hundreds of milliseconds
     * apart rather than a rounding difference.
     *
     * @param stageIndex the stage the press is made in, 0-based, whose end it should wait for
     */
    private static void heavyOutOf(ScenarioBuilder g, int stageIndex) {
        tap(g, "then right click", WitheredInputExample.HEAVY_KEY);
        g.step("watch how far the stage gets", ctx -> ctx.put(REACHED_IN_STAGE, 0f));
        g.timeoutMs(10_000).waitUntil("the heavy takes over", ctx -> {
            if (heavyInstance(ctx) == null) {
                ctx.put(REACHED_IN_STAGE,
                        Math.max(ctx.<Float>get(REACHED_IN_STAGE), lightPosition(ctx)));
                return false;
            }
            return true;
        });
        float ends = stageEndTrackTime(stageIndex);
        g.check("the light attack played out before the heavy took over", ctx -> {
            float reached = ctx.get(REACHED_IN_STAGE);
            ctx.log("the light chain reached " + reached + ", its stage ends at " + ends);
            return reached > ends - HANDOVER_SLACK;
        });
    }

    /** Which stage a track time falls in, or −1. */
    private static int stageContaining(float trackTime) {
        var stages = WitheredSet.WITHERED.lightStages();
        for (int i = 0; i < stages.size(); i++) {
            if (trackTime >= stageStartTrackTime(i) && trackTime < stageEndTrackTime(i)) {
                return i;
            }
        }
        return -1;
    }

    /** The light montage as the running character resolves it, or null when it cannot be reached. */
    @Nullable
    private static com.lowdragmc.entitystudio.core.montage.Montage lightMontageAsset(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var tree = player == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(player, MOUNT);
        var library = tree == null ? null : tree.assets();
        return library == null ? null : library.get(ESAssetKinds.MONTAGE, built(ctx).lightMontageRef());
    }

    /** Where the light chain's playhead is, in track seconds, or −1 when it is not playing. */
    private static float lightPosition(TestContext ctx) {
        var instance = lightInstance(ctx);
        return instance == null ? -1f : instance.position();
    }

    private static String lightSection(TestContext ctx) {
        var instance = lightInstance(ctx);
        return instance == null ? "" : instance.currentSection();
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.montage.MontageInstance lightInstance(TestContext ctx) {
        return instanceOf(ctx, WitheredExample.LIGHT);
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.montage.MontageInstance heavyInstance(TestContext ctx) {
        return instanceOf(ctx, WitheredExample.HEAVY);
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.montage.MontageInstance skillInstance(TestContext ctx) {
        return instanceOf(ctx, WitheredExample.SKILLS);
    }

    /** Which section of the heavy is playing, or "" when it is not. */
    private static String heavySection(TestContext ctx) {
        var instance = heavyInstance(ctx);
        return instance == null ? "" : instance.currentSection();
    }

    private static String skillSection(TestContext ctx) {
        var instance = skillInstance(ctx);
        return instance == null ? "" : instance.currentSection();
    }

    /** Nothing at all is playing — not even a montage on its way out. */
    private static boolean nothingPlaying(TestContext ctx) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var instances = blueprint == null ? null : blueprint.montages().instances();
        return instances == null || instances.isEmpty();
    }

    /** The instance of {@code <NAME><suffix>}, by the montage's own name. */
    @Nullable
    private static com.lowdragmc.entitystudio.core.montage.MontageInstance instanceOf(
            TestContext ctx, String suffix) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var instances = blueprint == null ? null : blueprint.montages().instances();
        if (instances == null) {
            return null;
        }
        for (var instance : instances) {
            if ((NAME + suffix).equals(instance.montage().name())) {
                return instance;
            }
        }
        return null;
    }

    /**
     * When stage {@code index}'s blow lands, in <b>track</b> seconds — the stages are laid end to end
     * so this is the lengths before it plus how far into its own slice the strike is.
     *
     * <p>Derived from the same table the montage was built from, so a retimed stage moves both.
     */
    /** Where stage {@code index} starts, in track seconds — the stages are laid end to end. */
    private static float stageStartTrackTime(int index) {
        var stages = WitheredSet.WITHERED.lightStages();
        float at = 0f;
        for (int i = 0; i < index; i++) {
            at += stages.get(i).length();
        }
        return at;
    }

    /** Where stage {@code index} ends, in track seconds. */
    private static float stageEndTrackTime(int index) {
        return stageStartTrackTime(index) + WitheredSet.WITHERED.lightStages().get(index).length();
    }

    /** One sample of where the body is, for {@link #PATH_TRACE}. */
    private static void tracePath(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        java.util.List<double[]> path = ctx.get(PATH_TRACE);
        if (player != null && path != null) {
            path.add(new double[]{player.getX(), player.getZ()});
        }
    }

    /** Every {@code es:attack} volume on {@code entity}'s trees, on this side. */
    private static java.util.List<com.lowdragmc.entitystudio.runtime.collision.ColliderComponent> attackVolumes(
            @Nullable net.minecraft.world.entity.Entity entity) {
        java.util.List<com.lowdragmc.entitystudio.runtime.collision.ColliderComponent> found = new java.util.ArrayList<>();
        var runtime = entity == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity);
        if (runtime == null) {
            return found;
        }
        java.util.List<com.lowdragmc.entitystudio.runtime.collision.ColliderComponent> all = new java.util.ArrayList<>();
        for (var tree : runtime.all()) {
            tree.root().getComponentsInChildren(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.class, all);
        }
        for (var volume : all) {
            if (com.lowdragmc.entitystudio.core.collision.CollisionChannels.ATTACK_ID.equals(volume.objectType())) {
                found.add(volume);
            }
        }
        return found;
    }

    /** The attack windows open on this client's level — what F3+B draws red. */
    private static java.util.List<com.lowdragmc.entitystudio.runtime.combat.AttackWindow> openWindowsHere(TestContext ctx) {
        java.util.List<com.lowdragmc.entitystudio.runtime.combat.AttackWindow> here = new java.util.ArrayList<>();
        for (var window : com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows.view()) {
            var attacker = window.info().attacker();
            if (attacker != null && attacker.level() == ctx.mc().level) {
                here.add(window);
            }
        }
        return here;
    }

    private static void release(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.release(player);
        }
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode locomotionNode(TestContext ctx) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var instance = blueprint == null ? null : blueprint.instance();
        return instance == null ? null : instance.debugFindBlendSpaceNode();
    }

    /** Where the locomotion blend space is actually sampling — after its smoothing, on its axes. */
    @Nullable
    private static float[] filteredLocomotion(TestContext ctx) {
        var node = locomotionNode(ctx);
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        return node == null || blueprint == null ? null : node.debugFilteredPosition(blueprint.instance());
    }

    /**
     * walk_f's share of the pose right now: the weight on the sample straight ahead at walking speed,
     * found in the asset rather than by its position in the list.
     */
    private static float forwardWalkWeight(TestContext ctx) {
        var node = locomotionNode(ctx);
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var space = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.findByRef(
                com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource.INSTANCE,
                built(ctx).locomotionSpaceRef());
        if (node == null || blueprint == null || space == null) {
            return Float.NaN;
        }
        float[] weights = node.debugSampleWeights(blueprint.instance());
        for (int i = 0; i < space.sampleCount() && i < weights.length; i++) {
            var sample = space.sample(i);
            if (sample.y() == 0f && sample.x() == WitheredExample.WALK_SPEED) {
                return weights[i];
            }
        }
        return Float.NaN;
    }

    private static WitheredExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    /** The same from a server step, which carries its own context type. */
    private static WitheredExample.Installed built(
            com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    private static String activeState(TestContext ctx) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var instance = blueprint == null ? null : blueprint.instance();
        return instance == null ? "" : instance.activeStateName();
    }

    /** How far the player has moved on the ground since {@code START_XZ} was remembered. */
    private static double travelled(TestContext ctx) {
        return moved(ctx, ctx.get(START_XZ));
    }

    private static double dodged(TestContext ctx) {
        return moved(ctx, ctx.get(DODGE_FROM));
    }

    /**
     * How far the body has moved <b>along the way it was facing</b> since {@code from} was taken,
     * in blocks — negative is backwards.
     *
     * <p>⚠️ Along the facing rather than as a distance: every attack here travels, so "it moved" is
     * true whatever happened, and the question is only which way.
     *
     * @param from {@code {x, z, yaw in radians}}, as {@link #HEAVY_FROM} holds it
     */
    private static double alongFacing(TestContext ctx, double[] from) {
        LocalPlayer player = ctx.mc().player;
        if (player == null || from == null) {
            return 0;
        }
        // Minecraft's yaw: 0 faces +Z and it turns the other way round to the maths convention
        double forwardX = -Math.sin(from[2]);
        double forwardZ = Math.cos(from[2]);
        return (player.getX() - from[0]) * forwardX + (player.getZ() - from[1]) * forwardZ;
    }

    private static double moved(TestContext ctx, double[] from) {
        LocalPlayer player = ctx.mc().player;
        if (player == null || from == null) {
            return 0;
        }
        return Math.hypot(player.getX() - from[0], player.getZ() - from[1]);
    }

    /**
     * How far each section of the light montage carries the body, in model units, read with
     * {@code MontageRootMotion.accumulate} — <b>the very call the solver's move makes</b>, over the
     * very range {@code MontageRootMotionMove} clamps itself to.
     *
     * <p>⭐⭐⭐ It is the control for the mash group's per-stage readings. "The body did not move
     * during stage 3" has two opposite causes — a section that was authored to stay put, and a
     * section whose travel the solver failed to extract — and the measured distance alone cannot
     * tell them apart. This can: it asks the asset directly.
     */
    private static java.util.List<Double> sectionTravel(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var tree = player == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(player, MOUNT);
        var library = tree == null ? null : tree.assets();
        var montage = library == null ? null : library.get(ESAssetKinds.MONTAGE, built(ctx).lightMontageRef());
        java.util.List<Double> travelled = new java.util.ArrayList<>();
        if (montage == null || montage.slotTrackCount() == 0) {
            return travelled;
        }
        var segments = montage.slotTrack(0).segments();
        com.lowdragmc.entitystudio.core.montage.MontageRootMotion.SegmentClips clips = i ->
                i < 0 || i >= segments.size() ? null : library.get(ESAssetKinds.CLIP, segments.get(i).clipName());
        float[] out = new float[4];
        var scratch = new org.joml.Vector3f();
        for (int section = 0; section < montage.sectionCount(); section++) {
            java.util.Arrays.fill(out, 0f);
            // ⚠️ In steps rather than one call spanning the section: the extraction integrates a
            // path, and asking for the whole section at once would report the straight line between
            // its ends — a section that lunges and recovers would come back as zero.
            float start = montage.sectionStart(section);
            float end = montage.sectionEnd(section);
            double path = 0;
            for (float at = start; at < end; at += 0.05f) {
                java.util.Arrays.fill(out, 0f);
                float to = Math.min(at + 0.05f, end);
                com.lowdragmc.entitystudio.core.montage.MontageRootMotion
                        .accumulate(montage, clips, at, to, out, scratch);
                path += Math.hypot(out[0], out[2]);
            }
            travelled.add(path);
        }
        return travelled;
    }

    /** A segment's clip on the dodge montage's first slot track, through the solver's own library. */
    @Nullable
    private static com.lowdragmc.entitystudio.core.clip.Clip dodgeClip(TestContext ctx, int segment) {
        LocalPlayer player = ctx.mc().player;
        var tree = player == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(player, MOUNT);
        var library = tree == null ? null : tree.assets();
        var montage = library == null ? null : library.get(ESAssetKinds.MONTAGE, built(ctx).dodgeMontageRef());
        if (montage == null || montage.slotTrackCount() == 0
                || montage.slotTrack(0).segments().size() <= segment) {
            return null;
        }
        return library.get(ESAssetKinds.CLIP, montage.slotTrack(0).segments().get(segment).clipName());
    }

    /**
     * How far the camera is from the body it is following, horizontally, in blocks.
     *
     * <p>Horizontal because the arm's own vertical component depends on where the player is looking
     * and this has to mean the same thing at any pitch. With the camera behind a standing body it is
     * the arm length (shortened by vanilla's collision sweep when there is a wall, which the flat
     * test world has none of); anything beyond that is the pivot having been left behind.
     */
    private static double cameraDistance(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return 0;
        }
        var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
        return Math.hypot(camera.x - player.getX(), camera.z - player.getZ());
    }

    private static float graphFloat(TestContext ctx, String variable) {
        return graphFloatOf(EsUiTest.blueprintOf(ctx.mc().player), variable);
    }

    private static float graphFloatOf(@Nullable AnimationBlueprintComponent blueprint,
                                      String variable) {
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return Float.NaN;
        }
        int slot = instance.paramIndex(variable);
        return slot < 0 ? Float.NaN : instance.getParam(slot);
    }
}
