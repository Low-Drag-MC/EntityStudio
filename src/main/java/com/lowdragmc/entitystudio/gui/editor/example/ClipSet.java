package com.lowdragmc.entitystudio.gui.editor.example;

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
        @Nullable String walkBack,
        @Nullable String strafeLeft,
        @Nullable String strafeRight,
        @Nullable String crouchBack) {

    /**
     * <b>The default: a Minecraft character.</b> 472 triangles, 25 joints, 14 clips, and it is
     * already 1.02 × 2.01 blocks — the size a player is, so nothing has to be scaled.
     *
     * <p>Its rig has {@code Tool_L} / {@code Tool_R} in the hands, which is what doc 17 means by
     * "attaching a weapon is dragging it under {@code hand.R}": the socket is a joint, so a sword
     * prefab parented there needs no new concept.
     *
     * <p>Two gaps, both real, both handled rather than papered over:
     * <ul>
     *   <li><b>No strafe or backward set</b>, so the locomotion is one-dimensional: the only clip
     *       there is describes a body walking along its own facing. What a character <i>does</i>
     *       about that — turn to face the travel, or hold to the camera and accept sliding legs —
     *       is not decided here. It is {@code MoveSettings.bodyLookLeash}, authored on the prefab.
     *       This record says what clips exist and nothing about feel.</li>
     *   <li><b>No landing clip.</b> {@code jumpLand} is null and the state machine leaves the
     *       landing state out entirely rather than playing an idle for a fifth of a second and
     *       calling it a landing — a state that animates nothing is worse than no state, because
     *       it looks like the transition is broken.</li>
     * </ul>
     *
     * <p>{@code 跳} is the take-off (0.33s, once) and {@code 掉落} is the airborne loop, which is
     * exactly the two-part split the state machine wants. The remaining clips — {@code 攀爬},
     * {@code 死亡}, {@code 创造fly} — are not locomotion and are left for an author to use.
     */
    public static final ClipSet MC_MAN = new ClipSet(
            "站立", "走路", "跑步", "跑步",
            "下蹲", "蹲走",
            "跳", "掉落", null,
            "浮起水面", "浮起水面",
            null, null, null, null);

    /**
     * Quaternius <b>Universal Animation Library</b> (CC0), 46 clips on a 53-joint humanoid.
     *
     * <p>Complete for everything along the body's own facing — walk, jog, sprint, crouch, the three
     * parts of a jump, and swimming — and has <b>no strafe or backward set</b>, which is the one
     * thing the free tier does not carry (8-direction locomotion is in the paid one). So 1D as well.
     */
    public static final ClipSet QUATERNIUS = new ClipSet(
            "Idle_Loop", "Walk_Loop", "Jog_Fwd_Loop", "Sprint_Loop",
            "Crouch_Idle_Loop", "Crouch_Fwd_Loop",
            "Jump_Start", "Jump_Loop", "Jump_Land",
            "Swim_Idle_Loop", "Swim_Fwd_Loop",
            null, null, null, null);

    /**
     * KayKit <b>Adventurers</b> + <b>Character Animations</b> (CC0), on the 41-joint KayKit rig.
     *
     * <p>Has the strafe set, so this one builds the 2D blend space — kept as the worked example of
     * what the second dimension needs, even while nothing in the project ships it. No swimming:
     * the author's roadmap lists it as planned.
     */
    public static final ClipSet KAYKIT = new ClipSet(
            "Idle", "Walking_A", "Running_A", "Running_A",
            "Crouching_Idle", "Crouching_A",
            "Jump_Start", "Jump_Idle", "Jump_Land",
            null, null,
            "Walking_Backwards", "Running_Strafe_Left", "Running_Strafe_Right", null);

    /** Whether this set can describe moving in a direction other than the one it faces. */
    public boolean hasStrafe() {
        return walkBack != null && strafeLeft != null && strafeRight != null;
    }

    /** Whether there is a landing to play, or whether the air state hands straight back to ground. */
    public boolean hasLanding() {
        return jumpLand != null;
    }
}
