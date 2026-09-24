package com.lowdragmc.entitystudio.gui.editor.example;

import java.util.List;
import java.util.Map;

/**
 * <b>Which animation plays which part of a four-way locomotion set</b>, by name, for one source
 * model — {@link ClipSet}'s counterpart for a character that moves sideways and backwards with
 * animations of its own rather than by turning to face wherever it is going.
 *
 * <p>Seventeen clips: movement, a dodge, one light chain, the four heavies that finish it, two skills
 * of their own and the stagger a blocked blow throws it into. A role this character has no verb for is
 * a role it does not name — the block set, the death and the rest of the boss's skills are in the same
 * file and deliberately unused here.
 *
 * <h2>⚠️ It is the first set in the project that fills the second axis</h2>
 *
 * <p>{@link ClipSet#hasStrafe()} has existed since the blend space did, and every set that ships
 * answers it {@code false} — {@link ClipSet#KAYKIT} is kept as the worked example of what the second
 * dimension needs and nothing builds it. This is the first source that actually carries
 * {@code walk_b} / {@code walk_l} / {@code walk_r}, which is why it is also the first character whose
 * body can be locked to the camera ({@code player_input}'s {@code orientRotationToMovement = false})
 * without its legs pointing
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
 * @param light        the clip the light chain is <b>cut out of</b> — see {@link Stage}
 * @param lightStages  one per stage, in order, as slices of {@link #light}
 * @param heavies      <b>one per number of light stages bought before it</b>: element 0 is the heavy
 *                     pressed on its own, element 1 the one that follows a single light, and so on.
 *                     ⚠️ Exactly {@code lightStages.size() + 1} long — a chain of three stages can be
 *                     followed from four places (0, 1, 2 or 3 lights in), and a list that does not
 *                     cover all four would leave a click with nothing to play
 * @param skills       standalone skills, one key each, in the order
 *                     {@link com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample#SKILL_KEYS}
 *                     binds them
 * @param weaponJoint  the joint the attack volume hangs on — see {@link #STRIKES} for why this one
 * @param strikes      <b>where each attack's blows land</b>, in clip seconds, by clip name: what the
 *                     attack windows are opened around. A clip with no entry has no blow to open one
 *                     on — see {@link #STRIKES}
 * @param recoil       what the character plays when a blow of its own is blocked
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
        String dodgeRight,
        String light,
        List<Stage> lightStages,
        List<String> heavies,
        List<String> skills,
        String weaponJoint,
        Map<String, List<Float>> strikes,
        String recoil) {

    /**
     * <b>One stage of a combo that lives inside a longer clip</b> — an animator's four-hit flourish
     * exported as one 5.35 s take rather than as four files.
     *
     * <p>Cutting it up needs no new assets: {@code MontageSegment} carries {@code animStart} /
     * {@code animEnd} (Unreal's {@code FAnimSegment}), so four segments of one clip laid end to end
     * on a track <i>are</i> four sections. Which of the clip's blows fall in a stage is what
     * {@link WitheredSet#strikes} says about the clip, cut at the same seconds.
     *
     * @param from first clip second of this stage
     * @param to   last clip second; the next stage starts here, so the pose is continuous across
     *             the boundary and a jump to the next stage cannot pop
     */
    public record Stage(float from, float to) {
        public float length() {
            return to - from;
        }

        /** Whether a blow at clip second {@code at} belongs to this stage. */
        public boolean holds(float at) {
            return at >= from && at < to;
        }
    }

    /** The blows of {@code clip}, in clip seconds; empty for a clip that has none. */
    public List<Float> strikesOf(String clip) {
        return strikes.getOrDefault(clip, List.of());
    }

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
    /**
     * <b>Where {@code skills5}'s four blows are</b>, found by measuring rather than by watching.
     *
     * <p>The clip is one 5.350 s take and the file says nothing about it containing four attacks. Two
     * independent signals were read off it and they agree, which is why these numbers are trusted:
     *
     * <ul>
     *   <li><b>The root's own speed</b> — four lunges, each ending in a dead stop:
     *       1.00–1.15 (peak 14.6 u/s), 1.75–1.95 (14.4), 2.30–2.75 (6.2, a long slide),
     *       3.15–3.35 (<b>27.8</b>, the big one). Between them the root is still to within 1 u/s.</li>
     *   <li><b>How hard the whole rig is moving relative to the root</b> — four spikes, at
     *       1.10, 1.85, 2.85 and 3.25, each three to ten times the quiet level around it.</li>
     * </ul>
     *
     * <p>⚠️ There is a <b>fifth</b> bump at 4.30, and it is not a fifth attack: the root moves half a
     * unit through it and the rig's motion is less than half a real blow's. It is the body returning
     * to stance, so it belongs to stage 4's recovery.
     *
     * <p>⚠️ Stage 1 starts at <b>0.40 and not 0</b>. The clip opens already travelling — the root is
     * doing 4.7 u/s on its first frame and only settles at 0.40 — so it was authored to be entered
     * from another animation. Beginning a combo there would read as a jump cut; 0.40 is the first
     * instant the body is its own.
     *
     * <p>⚠️⚠️ <b>Three stages, not four — the last two blows are one stage.</b> They are 0.30 s apart,
     * which is a flourish rather than two things a player chooses between: split, the third stage had
     * almost no recovery of its own and leaned entirely on the blend-out, and the fourth opened with
     * a windup the player had not asked for. The measurement below still describes four <i>blows</i>,
     * because that is what the animation has; what changed is how many of them a click buys.
     */
    private static final List<Stage> LIGHT_STAGES = List.of(
            new Stage(0.40f, 1.70f),
            new Stage(1.70f, 2.28f),
            // ⚠️ Two blows, at 2.85 and 3.25 — see STRIKES
            new Stage(2.28f, 4.60f));

    /**
     * <b>Where every attack's blows land</b>, measured off the {@code Weapon} joint rather than watched.
     *
     * <p>⭐ The file has exactly two joints that are not tendrils: {@code Root}, and {@code Weapon} under
     * {@code Bone001_All}. {@code Weapon} is a socket the animator drives directly — there is no mesh on
     * it — and its speed has a spike at <b>every</b> blow and nowhere else: in {@code skills5} at 1.08,
     * 1.88, 2.84 and 3.20–3.28 (35, 25, 24 and 37 units a second, against 1–3 between them), the same
     * four moments the root's lunges and the rig's own motion were already known to put them at. So it
     * is where the blow <i>is</i>, and the attack volume hangs on it.
     *
     * <p>Each number below is the middle of one such spike, from the file. What is <b>not</b> here:
     * {@code skills2}, whose socket never moves faster than a walk — it is a cast, not a blow, and
     * a hit window on it would cut whatever stood near a body that is not swinging anything.
     */
    private static final Map<String, List<Float>> STRIKES = Map.of(
            "skills5", List.of(1.10f, 1.86f, 2.84f, 3.25f),
            "attacka1", List.of(0.96f),
            // a flurry: three blows inside half a second
            "attacka2", List.of(0.26f, 0.45f, 0.60f),
            "skills1", List.of(0.72f, 1.80f),
            "skills3", List.of(1.12f),
            "skillsx", List.of(1.37f, 1.54f, 1.88f, 2.08f, 5.64f, 8.31f));

    /**
     * <b>The heavy, by how many lights came before it</b> — the combo table, as four clips.
     *
     * <p>{@code attacka1} on its own, {@code attacka2} after one light, and then the set's own two
     * big skills as the chain gets longer, so what a click buys goes up with what it cost to get
     * there. The index <b>is</b> the montage's section name, which is what lets the script pick one
     * by writing the number down rather than by choosing between four branches.
     *
     * <p>⚠️ The file has {@code attacka3} and {@code attacka4_a}/{@code attacka4_b} as well and this
     * list does not name them: the chain is three stages long, so there are four places to finish
     * from and a fifth clip would have no press that reaches it.
     */
    private static final List<String> HEAVIES =
            List.of("attacka1", "attacka2", "skills1", "skills3");

    /**
     * <b>The two standalone skills</b>, in the order their keys are bound.
     *
     * <p>Not part of the chain and not reachable from it: a skill is its own montage section played
     * from a key of its own, which is why these two are the only clips in the set that answer to
     * nothing but their own press.
     */
    private static final List<String> SKILLS = List.of("skills2", "skillsx");

    public static final WitheredSet WITHERED = new WitheredSet(
            "idle",
            "walk_f", "walk_b", "walk_l", "walk_r",
            "dodge_f", "dodge_b", "dodge_l", "dodge_r",
            "skills5", LIGHT_STAGES,
            HEAVIES, SKILLS,
            "Weapon", STRIKES,
            // the stagger: a blow stopped by a shield throws the arm back, and this is the take of it
            "stiffness");
}
