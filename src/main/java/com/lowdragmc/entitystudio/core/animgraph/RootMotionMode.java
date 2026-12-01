package com.lowdragmc.entitystudio.core.animgraph;

import java.util.Locale;

/**
 * How a blueprint treats the root motion its clips carry — Unreal's {@code ERootMotionMode} on the Animation
 * Blueprint's class defaults, same four options and same default.
 *
 * <p>The importer always lifts the root joint's horizontal travel and yaw (and its height, unless the source leaves
 * that in the pose) out of a clip into a {@link com.lowdragmc.entitystudio.core.clip.RootMotionTrack} (design doc 05
 * §4). This setting decides what happens to it afterwards, and the two columns below are independent, which is the
 * surprising part:
 *
 * <table>
 *   <caption>mode behaviour</caption>
 *   <tr><th>mode</th><th>root in the pose</th><th>drives the owner</th></tr>
 *   <tr><td>{@link #NO_ROOT_MOTION_EXTRACTION}</td><td>put back, animates as authored</td><td>no</td></tr>
 *   <tr><td>{@link #IGNORE_ROOT_MOTION}</td><td>stays on the spot</td><td>no</td></tr>
 *   <tr><td>{@link #ROOT_MOTION_FROM_EVERYTHING}</td><td>stays on the spot</td><td>yes</td></tr>
 *   <tr><td>{@link #ROOT_MOTION_FROM_MONTAGES_ONLY}</td><td>put back, animates as authored</td><td>no</td></tr>
 * </table>
 *
 * <p>"On the spot" and "drives the owner" are for a clip whose own Enable Root Motion is on: a graph-played clip without
 * it keeps its travel in the pose and never moves the owner, under any mode, as Unreal extracts root motion only from a
 * sequence with {@code bEnableRootMotion} ({@link #takesOutOfPose}).
 *
 * <p>The table is for what the pose graph plays itself. A montage's travel is handled on the montage path (the Slot
 * node, {@code MontagePose}, the animation component), which reads this mode too: only the two extracting modes move
 * the owner by it, and No Extraction leaves it in the pose. So under the default no graph-played clip drives the owner and each keeps its
 * travel in the pose — a walk cycle visibly walks away, as in Unreal under that mode. The editor preview has its own
 * in-place toggle (Persona's "Process Root Motion") so authoring does not have to fight this.
 */
public enum RootMotionMode {
    /** Leave the motion in the animation: the root bone animates as authored. */
    NO_ROOT_MOTION_EXTRACTION,
    /** Take it out of the pose and throw it away — plays on the spot, owner never moves. */
    IGNORE_ROOT_MOTION,
    /** Every playing animation with Enable Root Motion on contributes root motion to the owner. */
    ROOT_MOTION_FROM_EVERYTHING,
    /** Only montage-driven animation contributes — the Unreal default, and ours. */
    ROOT_MOTION_FROM_MONTAGES_ONLY;

    public static final RootMotionMode DEFAULT = ROOT_MOTION_FROM_MONTAGES_ONLY;

    /**
     * Whether a graph-played clip's travel is taken out of its pose (its root held on the spot): under a mode that
     * extracts from what the graph plays (Everything, Ignore), and only for a clip whose own Enable Root Motion is on.
     * Anything else keeps its travel in the pose. Force Root Lock holds a root whatever this says.
     *
     * @implNote Unreal resets the root when {@code ExtractionContext.bExtractRootMotion && bEnableRootMotion}, or for
     *     {@code bForceRootLock} ({@code AnimSequence.cpp:1862}, {@code AnimationDecompression.cpp:274}); a sequence
     *     player's {@code bExtractRootMotion} is {@code ShouldExtractRootMotion()}, Everything or Ignore
     *     ({@code AnimNode_SequencePlayer.cpp:137}, {@code AnimInstance.h:446}).
     */
    public boolean takesOutOfPose(boolean enableRootMotion) {
        return enableRootMotion && !keepsInPose();
    }

    /** Whether a graph-played clip's motion moves the owner this mode (one with Enable Root Motion on). */
    public boolean drivesOwner() {
        // MONTAGES_ONLY excludes everything the graph plays; a montage's travel is the montage path's
        return this == ROOT_MOTION_FROM_EVERYTHING;
    }

    /**
     * Whether the motion is written back onto the root joint whatever the clip says. True exactly when the mode
     * does not treat these animations as a root motion source: what is not extracted stays in the
     * pose, which is what makes the character travel inside its own component. Under the other two a clip
     * without Enable Root Motion keeps its travel in the pose too ({@link #takesOutOfPose}).
     */
    public boolean keepsInPose() {
        return this == NO_ROOT_MOTION_EXTRACTION || this == ROOT_MOTION_FROM_MONTAGES_ONLY;
    }

    /** Parses the persisted form, falling back to {@link #DEFAULT} for anything unrecognised. */
    public static RootMotionMode parse(String raw) {
        if (raw != null && !raw.isEmpty()) {
            try {
                return valueOf(raw.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // fall through: an unknown mode must not lose the rest of the document
            }
        }
        return DEFAULT;
    }
}
