package com.lowdragmc.entitystudio.gui.editor.example;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Which animation plays which part of a locomotion set, by name, for one source model: the whole of what changes
 * when the example is rebuilt on another character. Everything downstream is written against these roles, not a
 * file.
 *
 * <p>The nullable ones are real forks. A set with strafes gets a two-dimensional blend space over speed × direction,
 * so the character shuffles sideways instead of pirouetting to face every input; a set without them gets the
 * one-dimensional version and the character always faces where it is going. {@link #hasStrafe()} is the switch, and
 * {@code CharacterExample.Installed} reports which one was built.
 */
public record ClipSet(
        String idle,
        String walk,
        String run,
        String sprint,
        String crouchIdle,
        String crouchWalk,
        String jumpStart,
        String jumpLoop,
        @Nullable String jumpLand,
        @Nullable String swimIdle,
        @Nullable String swimForward,
        @Nullable String climb,
        @Nullable String flyIdle,
        @Nullable String flyForward,
        @Nullable String glide,
        @Nullable String walkBack,
        @Nullable String strafeLeft,
        @Nullable String strafeRight,
        @Nullable String crouchBack,
        @Nullable String attack,
        @Nullable String dodgeForward,
        @Nullable String dodgeBack,
        @Nullable String dodgeLeft,
        @Nullable String dodgeRight,
        List<String> animationSources) {

    /**
     * The default: a Minecraft character, already 1.02 × 2.01 blocks (a player's size), so nothing is scaled. The
     * attack and the four dodges are borrowed from {@code mc_man_fist}, a second export of the same rig.
     *
     * <p>Its rig has {@code Tool_L} / {@code Tool_R} in the hands: the socket is a joint, so a sword prefab parented
     * there needs no new concept (doc 17's "attaching a weapon is dragging it under {@code hand.R}").
     *
     * <p>Three gaps, handled rather than papered over:
     * <ul>
     *   <li>No strafe or backward set, so the locomotion is one-dimensional. Whether the character turns to face its
     *       travel or holds to the camera with sliding legs is not decided here but by
     *       {@code PlayerInputComponent.orientRotationToMovement} on the prefab: this record says what clips exist,
     *       nothing about feel.</li>
     *   <li>No landing clip, so the state machine leaves the landing state out rather than playing an idle for a fifth
     *       of a second and calling it a landing, which would look like a broken transition.</li>
     *   <li>No glide clip: Minecraft's own player has no elytra animation either (the pose is built in the renderer).
     *       {@code GlidingMode} still flies the body and the glide state is left out, so a body on an elytra plays the
     *       airborne loop: visibly wrong and visibly honest, which beats calling the creative-flight pose a glide.</li>
     * </ul>
     *
     * <p>{@code 跳} is the take-off (0.33s, once) and {@code 掉落} the airborne loop, the two-part split the state
     * machine wants; {@code 创造idle} and {@code 创造fly} are the hover and forward pose of creative flight.
     *
     * <p>{@code 攀爬} is used for climbing and {@code 攀爬跳跃} not at all. The names read as "climb" and "climb-jump"
     * and the files are within 3% of the same size, not enough to tell the steady haul from the lunge; rather than
     * derive what the author wanted from what the exporter named, the one whose name says "climb" plays, and swapping
     * them is a one-word edit below. {@code T} and {@code 死亡} are not locomotion.
     */
    public static final ClipSet MC_MAN = new ClipSet(
            "站立",
            "走路",
            "跑步",
            "跑步",
            "下蹲",
            "蹲走",
            "跳",
            "掉落",
            null,
            "浮起水面",
            "浮起水面",
            "攀爬",
            "创造idle",
            "创造fly",
            null,
            null,
            null,
            null,
            null,
            "ATK_1",
            "dodge_f",
            "dodge_b",
            "dodge_l",
            "dodge_r",
            List.of("mc_man_fist"));

    /**
     * Quaternius Universal Animation Library (CC0), 46 clips on a 53-joint humanoid. Complete along the body's own
     * facing, but no strafe or backward set (8-direction locomotion is in the paid tier), so 1D as well.
     */
    public static final ClipSet QUATERNIUS = new ClipSet(
            "Idle_Loop",
            "Walk_Loop",
            "Jog_Fwd_Loop",
            "Sprint_Loop",
            "Crouch_Idle_Loop",
            "Crouch_Fwd_Loop",
            "Jump_Start",
            "Jump_Loop",
            "Jump_Land",
            "Swim_Idle_Loop",
            "Swim_Fwd_Loop",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "Sword_Attack_RM",
            "Roll_RM",
            null,
            null,
            null,
            List.of());

    /**
     * KayKit Adventurers + Character Animations (CC0), on the 41-joint KayKit rig. Has the strafe set, so it builds
     * the 2D blend space: kept as the worked example of the second dimension even while nothing in the project ships
     * it. No swimming (planned on the author's roadmap).
     */
    public static final ClipSet KAYKIT = new ClipSet(
            "Idle",
            "Walking_A",
            "Running_A",
            "Running_A",
            "Crouching_Idle",
            "Crouching_A",
            "Jump_Start",
            "Jump_Idle",
            "Jump_Land",
            null,
            null,
            null,
            null,
            null,
            null,
            "Walking_Backwards",
            "Running_Strafe_Left",
            "Running_Strafe_Right",
            null,
            null,
            null,
            null,
            null,
            null,
            List.of());

    /**
     * The skirt character ({@code skirt.glb}, 118 joints, seven clips), which exists to carry {@link SkirtExample}'s
     * twelve cloth chains. Complete along its own facing; no strafe set, so one-dimensional.
     *
     * <p>{@code kneel} plays the take-off and the airborne loop, as a stand-in: this export has no jump. A kneel is
     * the first half of a jump and nothing like the second, so the character springs correctly and then holds a kneel
     * all the way up and down. A deliberate choice, not a guess at what the exporter meant ({@link #MC_MAN} argues the
     * opposite way about {@code 攀爬跳跃}), accepting the cost the landing note there describes (a substitute reads as a
     * broken transition). Swapping it is one word: export a jump and put its name on the two
     * lines below; the state machine is already built around it ({@code JumpStart → InAir}).
     *
     * <p>No landing clip, so no Land state: the airborne loop hands straight back to the ground on a longer blend,
     * {@link CharacterExample}'s designed path for a set without one.
     *
     * <p>{@code kneel} is also the crouch idle, which is what it actually is; two roles on one clip is honest here
     * and would not be if either had its own animation.
     *
     * <p>Creative flight is the idle, on purpose. Flying is a movement mode available whatever this record says
     * ({@code BuiltinInputs.TOGGLE_FLY} and the mover, not a clip); naming flight clips only decides whether the state
     * machine gets a Fly state. When they were null, a creative player flew about while the machine sat in its
     * airborne loop holding the kneel; a body hanging in the air in its idle is much closer to a hover.
     */
    public static final ClipSet SKIRT = new ClipSet(
            "human_standard_onehand_idle",
            "human_standard_onehand_walk",
            "human_standard_onehand_run",
            "human_run_morespeed",
            "human_standard_onehand_kneel",
            "human_standard_onehand_sneak",
            // the stand-in, both halves of it (see the note above)
            "human_standard_onehand_kneel",
            "human_standard_onehand_kneel",
            null,
            "human_standard_swim",
            "human_standard_swim",
            // no climb; the two flight samples are both the idle (see the note above)
            null,
            "human_standard_onehand_idle",
            "human_standard_onehand_idle",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of());

    /** Whether this set names a dodge for all four directions; the example only offers a dodge then. */
    public boolean hasDodge() {
        return dodgeForward != null && dodgeBack != null && dodgeLeft != null && dodgeRight != null;
    }

    /** Whether this source has an attack animation; without one the example plays a stand-in. */
    public boolean hasAttack() {
        return attack != null;
    }

    /** Whether this set can describe moving in a direction other than the one it faces. */
    public boolean hasStrafe() {
        return walkBack != null && strafeLeft != null && strafeRight != null;
    }

    /** Whether there is a landing to play, or whether the air state hands straight back to ground. */
    public boolean hasLanding() {
        return jumpLand != null;
    }

    /**
     * Whether there is a ladder pose, so the state machine gets a climbing state. One clip: it plays at a rate
     * proportional to how fast the body is going up, so hanging still freezes it and sliding down runs it backwards
     * (the sequence player's {@code playRate} pin).
     */
    public boolean hasClimb() {
        return climb != null;
    }

    /** Whether there is a hover and a forward pose, so creative flight gets a blend space. */
    public boolean hasFlight() {
        return flyIdle != null && flyForward != null;
    }

    /** Whether there is an elytra pose. Minecraft's own model has none — see {@link #MC_MAN}. */
    public boolean hasGlide() {
        return glide != null;
    }
}
