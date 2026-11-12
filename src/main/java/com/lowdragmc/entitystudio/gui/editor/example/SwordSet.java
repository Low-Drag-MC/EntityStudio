package com.lowdragmc.entitystudio.gui.editor.example;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which animation plays which part of a sword character</b>, by name, for one source model —
 * {@link ClipSet}'s counterpart for a character that carries a weapon, and the whole of what
 * changes when {@link SwordCharacterExample} is rebuilt on another export.
 *
 * <p>Two locomotion sets, because the body stands differently with the blade out: a sheathed one
 * and an armed one, and the two clips that carry the body from one to the other. Attacks are a
 * <b>light chain</b> — each stage a clip that starts from the pose the previous stage has at its
 * cancel point, which is the timing {@link #comboWindows} records — plus a heavy and, optionally, a
 * finisher out of the first light stage. Dodges are forward and back.
 *
 * <p>The numbers are measured, not tuned: a combo window is the moment the previous stage's pose
 * matches the next stage's first frame, a hit is the moment the blade moves fastest. Both were read
 * off the file and they belong to it, so they live next to its clip names.
 *
 * @param bodyMesh       the mesh the player's skin goes on — the one whose UVs are the 64×64 skin layout
 * @param upperBodyRoot  the joint the upper body hangs from — the draw and the sheathe play on the
 *                       bones under it only (a Layered Blend Per Bone branch filter), so the legs
 *                       go on walking under them; the weapon joints must hang under it too
 * @param comboWindows   per light stage, seconds into the stage from which the next stage may start;
 *                       unused on a stage nothing follows
 * @param lightHits      per light stage, seconds into the stage at which the blade is fastest
 * @param finisherWindow seconds into the <b>first</b> light stage from which the finisher may start
 */
public record SwordSet(
        String bodyMesh,
        String upperBodyRoot,
        /**
         * The joint the blade is skinned to — where the attack volume goes (doc 32 §3.8). Per export,
         * like every other name here: the katana of {@link #HF_MAN} hangs on {@code Tool_R}.
         */
        String bladeJoint,
        String sheathedIdle,
        String sheathedWalk,
        String armedIdle,
        String armedWalk,
        String armedRun,
        String draw,
        String sheathe,
        @Nullable String jumpUp,
        @Nullable String jumpDown,
        List<String> lightCombo,
        List<Float> comboWindows,
        List<Float> lightHits,
        @Nullable String heavy,
        float heavyHit,
        @Nullable String finisher,
        float finisherWindow,
        float finisherHit,
        String dodgeForward,
        String dodgeBack,
        /**
         * The pelvis the legs hang from and, per leg, the IK marker at the shin's tail and the
         * shin it is the tail of — what a Foot Placement and a Leg IK are wired onto (doc 36 §9.6).
         * An empty list is a set whose rig has no legs to place, and the graph gets neither node.
         */
        String pelvisBone,
        List<LegBones> legs,
        /**
         * How fast the walk clip's feet walk the ground at play rate 1, in blocks a second — what
         * Stride Warping divides the body's real speed by to know how much more stride to ask for.
         *
         * <p>⚠️ Measured, not declared, and measured <b>twice</b>: {@code tools/glb_stride.py} reads
         * the IK markers' own translation keys out of the file and reports the backward plateau —
         * 0.897 a second in the units the file is authored in — and the scenario then reads what the
         * feet do in the world, which is what pins the number at 1.0 blocks. ⚠️ The first conversion
         * between those two was wrong by the scale the other way round (0.83), and the symptom was
         * the feet sliding <i>more</i> when the warp was allowed to go further, not less: past the
         * body's speed the foot slides forwards instead of backwards, and the reading is a magnitude.
         *
         * <p>The number the blend space is laid out on ({@code CharacterExample.WALK_SPEED}, 1.6) is
         * a <b>declaration</b> and does not agree with the clip. That disagreement is the sliding
         * doc 36 §9.6 measured, and this field is what corrects for it.
         */
        float walkStrideSpeed) {

    /**
     * One leg: the IK marker at the shin's tail, the shin itself, and the thigh the leg hangs from.
     * The thigh is what Stride Warping scales that foot's stride about — each leg about its own hip,
     * not about the body's centre.
     */
    public record LegBones(String marker, String shin, String thigh) {}

    public SwordSet {
        if (lightCombo.isEmpty()) {
            throw new IllegalArgumentException("a sword set needs at least one light attack");
        }
        if (comboWindows.size() != lightCombo.size() || lightHits.size() != lightCombo.size()) {
            throw new IllegalArgumentException("one combo window and one hit time per light stage");
        }
    }

    /**
     * <b>hf_man</b>: a Minecraft-shaped body (472 triangles on the 64×64 skin layout, 1 unit = 1
     * block) with a katana skinned to the tool joints — the scabbard on {@code Tool_L}, the blade
     * on {@code Tool_R} — so drawing and sheathing are pure bone animation and the whole weapon is
     * one mesh with two materials. 38 joints, 104 clips, of which these are used.
     *
     * <p>What the file does not have, and what is done about it:
     * <ul>
     *   <li><b>No sheathed run.</b> The sheathed set walks, and the walk's play rate follows the
     *       speed ({@link SwordCharacterExample#WALK_RATE}); a clip played faster is a jog, a clip
     *       replaced by the armed run would put the blade in the hand.</li>
     *   <li><b>No jump without the blade.</b> Sheathed, the body keeps its locomotion pose in the
     *       air, which is what a vanilla player does.</li>
     *   <li><b>No crouch, swim, climb or flight</b>, so no such states — a state fed a stand-in is
     *       worse than none (see {@link ClipSet#MC_MAN}).</li>
     *   <li>⚠️ <b>26 clips were exported with their root joint 5 blocks below the floor</b> — the
     *       locomotion loops among them. The file was corrected in place
     *       ({@code tools/glb_lift_root.py}, the original kept as {@code .bak}); a re-export from
     *       Blender should have the root where it belongs.</li>
     * </ul>
     *
     * <p>Windows and hits, in seconds into each stage, read off the file: the light stages hand
     * over at 0.383 / 0.433 / 0.367 (pose distance 0.60 / 0.00 / 0.84 to the next stage's first
     * frame) and the blade peaks at 0.35 / 0.30 / 0.20 / 0.70; the heavy peaks at 0.90, the finisher
     * — {@code XY拆}, the back half of {@code XY} from the first stage's cancel point, an exact
     * match at 0.500 — at 0.85. The {@code .001} variants are different takes, not duplicates.
     */
    public static final SwordSet HF_MAN = new SwordSet(
            "Cube",
            // Root → Torso → Chest → shoulders → hands → Tool_L / Tool_R: the whole upper body and
            // both weapon joints; the thighs hang from Root beside it
            "Torso",
            "Tool_R", // the blade; Tool_L is the scabbard
            "收刀待机",
            "收刀走路",
            "持刀待机",
            "持刀走路",
            "持刀跑步(无切换待机)",
            "待机过渡持刀",
            "收刀待机过渡",
            "跳持刀上40",
            "跳持刀下40",
            List.of("X", "XX", "XXX", "XXXX"),
            List.of(0.383f, 0.433f, 0.367f, 0f),
            List.of(0.35f, 0.30f, 0.20f, 0.70f),
            "Y",
            0.90f,
            "XY拆",
            0.50f,
            0.85f,
            "闪避前",
            "闪避",
            // Root is the pelvis (the thighs hang from it); each leg is Thigh → Leg (a leaf at the
            // knee) with the Blender IK marker Leg_ik at the shin's tail — see doc 36 §7 Q3
            "Root",
            List.of(new LegBones("Leg_ik_L", "Leg_L", "Thigh_L"), new LegBones("Leg_ik_R", "Leg_R", "Thigh_R")),
            1.0f);

    /** Whether the armed set can leave the ground with its own clips. */
    public boolean hasJump() {
        return jumpUp != null && jumpDown != null;
    }

    public boolean hasHeavy() {
        return heavy != null;
    }

    /** A finisher needs the heavy montage to live in. */
    public boolean hasFinisher() {
        return heavy != null && finisher != null;
    }
}
