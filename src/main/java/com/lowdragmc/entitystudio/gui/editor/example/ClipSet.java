package com.lowdragmc.entitystudio.gui.editor.example;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which animation plays which part of a locomotion set</b>, by name, for one source model.
 *
 * <p>The whole of what changes when the example is rebuilt on a different character. Everything
 * downstream — blend spaces, states, transitions, the event graph — is written against these roles
 * rather than against a file, so swapping the model is this record and nothing else.
 *
 * <p><b>The nullable ones are real forks, not politeness.</b> A set with strafes gets a
 * two-dimensional blend space over speed × direction, which is what makes a character shuffle
 * sideways instead of pirouetting to face every input — the difference between "there is an
 * animation playing" and locomotion. A set without them gets the one-dimensional version and the
 * character always faces where it is going. {@link #hasStrafe()} is the switch, and
 * {@code CharacterExample.Installed} reports which one was built rather than leaving it to be
 * guessed from the result.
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
     * <b>The default: a Minecraft character.</b> 472 triangles, 25 joints, 14 clips, and it is
     * already 1.02 × 2.01 blocks — the size a player is, so nothing has to be scaled.
     *
     * <p>Its rig has {@code Tool_L} / {@code Tool_R} in the hands, which is what doc 17 means by
     * "attaching a weapon is dragging it under {@code hand.R}": the socket is a joint, so a sword
     * prefab parented there needs no new concept.
     *
     * <p>Three gaps, all real, all handled rather than papered over:
     * <ul>
     *   <li><b>No strafe or backward set</b>, so the locomotion is one-dimensional: the only clip
     *       there is describes a body walking along its own facing. What a character <i>does</i>
     *       about that — turn to face the travel, or hold to the camera and accept sliding legs —
     *       is not decided here. It is {@code PlayerInputComponent.orientRotationToMovement},
     *       authored on the prefab.
     *       This record says what clips exist and nothing about feel.</li>
     *   <li><b>No landing clip.</b> {@code jumpLand} is null and the state machine leaves the
     *       landing state out entirely rather than playing an idle for a fifth of a second and
     *       calling it a landing — a state that animates nothing is worse than no state, because
     *       it looks like the transition is broken.</li>
     *   <li><b>No glide clip.</b> Minecraft's own player has no elytra <i>animation</i> either —
     *       the pose is built in the renderer — so there was nothing for this model's author to
     *       export. {@code GlidingMode} still flies the body, and the state machine leaves the
     *       glide state out, so a body on an elytra plays the airborne loop while it flies. That is
     *       visibly wrong and visibly honest, which beats playing the creative-flight pose and
     *       calling it a glide.</li>
     * </ul>
     *
     * <p>{@code 跳} is the take-off (0.33s, once) and {@code 掉落} is the airborne loop, which is
     * exactly the two-part split the state machine wants. {@code 创造idle} and {@code 创造fly} are
     * the hover and the forward pose of creative flight, which is exactly the two-sample blend space
     * {@code FlyingMode} wants.
     *
     * <p>⚠️ <b>{@code 攀爬} is used for climbing and {@code 攀爬跳跃} is not used at all.</b> Their
     * names read as "climb" and "climb-jump" and their files are within 3% of the same size, which
     * is not enough to tell which is the steady haul and which is the lunge. Guessing is exactly the
     * mistake this project has made before — deriving what an author wanted from what an exporter
     * happened to name — so the one whose name says "climb" is the one that plays, and swapping
     * them is a one-word edit on the line below. {@code T} and {@code 死亡} are not locomotion.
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
     * Quaternius <b>Universal Animation Library</b> (CC0), 46 clips on a 53-joint humanoid.
     *
     * <p>Complete for everything along the body's own facing — walk, jog, sprint, crouch, the three
     * parts of a jump, and swimming — and has <b>no strafe or backward set</b>, which is the one
     * thing the free tier does not carry (8-direction locomotion is in the paid one). So 1D as well.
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
     * KayKit <b>Adventurers</b> + <b>Character Animations</b> (CC0), on the 41-joint KayKit rig.
     *
     * <p>Has the strafe set, so this one builds the 2D blend space — kept as the worked example of
     * what the second dimension needs, even while nothing in the project ships it. No swimming:
     * the author's roadmap lists it as planned.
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
     * The <b>skirt</b> character — {@code skirt.glb}, 118 joints, seven clips, and the one set here
     * whose character exists to carry {@link SkirtExample}'s twelve cloth chains.
     *
     * <p>Complete along its own facing: idle, walk, run and a faster run for the sprint, plus a
     * crouch pair and a swim. No strafe set, so the locomotion is one-dimensional.
     *
     * <p>⚠️⚠️ <b>{@code kneel} plays the take-off and the airborne loop, and it is a stand-in.</b>
     * This export has no jump at all. A kneel is a body crouching to spring, which is the first half
     * of a jump and nothing like the second — so the character springs correctly off the ground and
     * then holds a kneeling pose all the way up and down. That is a deliberate choice and not a
     * guess at what the exporter meant: {@link #MC_MAN} argues the opposite way about {@code 攀爬跳跃}
     * and this class's own note says a substitute reads as a broken transition, which is the cost
     * being accepted here. ⭐ Swapping it is one word: export a jump, put its name on the two lines
     * below, and the state machine is already built around it ({@code JumpStart → InAir}).
     *
     * <p>⚠️ No landing clip, so no Land state — the airborne loop hands straight back to the ground
     * on a longer blend, which is {@link CharacterExample}'s designed path for a set without one.
     *
     * <p>⚠️ {@code kneel} is also the crouch idle, which is what it actually is. Two roles on one
     * clip is honest here and would not be if either had its own animation.
     *
     * <p>⚠️⚠️ <b>Creative flight is the idle, on purpose.</b> Flying is a movement mode and is
     * available whatever this record says — double-tapping space in creative goes through
     * {@code BuiltinInputs.TOGGLE_FLY} and the mover, not through any clip. What naming a flight clip
     * decides is only whether the state machine gets a <b>Fly state</b>, and with these two left null
     * it did not: a creative player flew about while the machine sat in its airborne loop, holding the
     * kneel. A body hanging in the air in its idle is what a hover looks like for a model with no
     * flight pose, and it is a great deal closer than a kneel.
     */
    public static final ClipSet SKIRT = new ClipSet(
            "human_standard_onehand_idle",
            "human_standard_onehand_walk",
            "human_standard_onehand_run",
            "human_run_morespeed",
            "human_standard_onehand_kneel",
            "human_standard_onehand_sneak",
            // ⚠️ the stand-in, both halves of it — see the note above
            "human_standard_onehand_kneel",
            "human_standard_onehand_kneel",
            null,
            "human_standard_swim",
            "human_standard_swim",
            // ⚠️ no climb; the two flight samples are both the idle — see the note above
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

    /** Whether this set can describe moving in a direction other than the one it faces. */
    /** Whether this set names a dodge for all four directions; the example only offers a dodge then. */
    public boolean hasDodge() {
        return dodgeForward != null && dodgeBack != null && dodgeLeft != null && dodgeRight != null;
    }

    /** Whether this source has an attack animation; without one the example plays a stand-in. */
    public boolean hasAttack() {
        return attack != null;
    }

    public boolean hasStrafe() {
        return walkBack != null && strafeLeft != null && strafeRight != null;
    }

    /** Whether there is a landing to play, or whether the air state hands straight back to ground. */
    public boolean hasLanding() {
        return jumpLand != null;
    }

    /**
     * Whether there is a ladder pose, so the state machine gets a climbing state.
     *
     * <p>One clip and not two: the climb is played at a rate proportional to how fast the body is
     * actually going up, so hanging still freezes it and sliding down runs it backwards. That is one
     * animation doing the work of three, and it is what the {@code playRate} pin on a sequence
     * player is for.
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
