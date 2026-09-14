package com.lowdragmc.entitystudio.gui.editor.example;

/**
 * <b>Which animation plays which part of a four-way locomotion set</b>, by name, for one source
 * model — {@link ClipSet}'s counterpart for a character that moves sideways and backwards with
 * animations of its own rather than by turning to face wherever it is going.
 *
 * <p>Nine clips and nothing else: this example is movement and a dodge, so a role it has no state
 * for is a role it does not name. The attack set, the block set and the boss's seven skills are in
 * the same file and deliberately unused here.
 *
 * <h2>⚠️ It is the first set in the project that fills the second axis</h2>
 *
 * <p>{@link ClipSet#hasStrafe()} has existed since the blend space did, and every set that ships
 * answers it {@code false} — {@link ClipSet#KAYKIT} is kept as the worked example of what the second
 * dimension needs and nothing builds it. This is the first source that actually carries
 * {@code walk_b} / {@code walk_l} / {@code walk_r}, which is why it is also the first character whose
 * body can be locked to the camera ({@code MoveSettings.bodyLookLeash = 0}) without its legs pointing
 * somewhere it is not going.
 *
 * @param idle         the pose at speed 0 — laid across <b>every</b> direction column of the blend
 *                     space, because standing still is the same pose whichever way the stick was
 *                     last pointing
 * @param walkForward  direction 0
 * @param walkBack     direction ±180
 * @param walkLeft     direction −90 ({@code Orientation}: +X is left)
 * @param walkRight    direction +90
 * @param dodgeForward the four dodges, one montage section each; all four carry root motion
 */
public record WitheredSet(
        String idle,
        String walkForward,
        String walkBack,
        String walkLeft,
        String walkRight,
        String dodgeForward,
        String dodgeBack,
        String dodgeLeft,
        String dodgeRight) {

    /**
     * <b>withered.glb</b> — a wither queen: 20 760 triangles on a 117-joint rig, one 1024² texture,
     * 43 clips.
     *
     * <h2>⚠️ It floats. Nothing in this set plants a foot.</h2>
     *
     * <p>Measured rather than assumed, because it decides how the whole set is tuned. In the rest
     * pose the left ankle sits at {@code y = 0.37}; in <b>every</b> locomotion clip it sits between
     * {@code y = 1.0} and {@code y = 1.3}, while the lowest vertex of the mesh stays at {@code y ≈
     * 0.1} — the robe and the tendrils sweep the floor and the legs hang above it. Over a whole
     * {@code walk_f} cycle each foot moves <b>0.088 units</b> horizontally (4 cm at import scale);
     * {@code dash}, as a control, moves one 11.5 units. So:
     *
     * <ul>
     *   <li><b>There is no stride</b>, so there is no speed at which the feet "match" and no foot
     *       sliding to avoid. How fast the body travels is a free choice — see
     *       {@code WitheredExample.WALK_SPEED} for what it was set to and why.</li>
     *   <li><b>The side cycles being half the cadence of the forward ones</b> ({@code walk_l} and
     *       {@code walk_r} are 2.683 s against {@code walk_f}'s 1.350 s) does not matter for the same
     *       reason. On a walking character it would be the first thing to fix.</li>
     * </ul>
     *
     * <h2>The dodges travel, and not by equal amounts</h2>
     *
     * <p>Root travel in the file: forward 5.15, back 4.27, left 10.07, right 9.89 units — so the two
     * sideways dodges cover <b>twice</b> the ground of the forward one, over 1.18 s against 0.85 s.
     * That is what the animator authored and it is imported as authored; shortening a dodge is an
     * edit on its clip in the montage, not a number here.
     *
     * <h2>⚠️ The file was cleaned before it was imported</h2>
     *
     * <p>The export carried <b>73</b> animations: these 43, plus 30 older takes of the same actions
     * under a second naming scheme ({@code wither_queen_idle} beside
     * {@code wither_queen|wither_queen_idle}), one frame shorter, with the tendril simulation baked
     * from a different run — and {@code attacka3} four times over. The 30 were dropped and the
     * {@code wither_queen|wither_queen_} prefix stripped from the rest
     * ({@code tools/glb_strip_anims.py}; the original is kept as {@code withered.glb.bak}), which is
     * why the names below are bare. Importing both sets would have put 73 clips in the library, 30 of
     * them subtly wrong and none of them distinguishable at a glance.
     */
    public static final WitheredSet WITHERED = new WitheredSet(
            "idle",
            "walk_f", "walk_b", "walk_l", "walk_r",
            "dodge_f", "dodge_b", "dodge_l", "dodge_r");
}
