package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;

/**
 * What the clip editor's viewport does with a clip's extracted root motion — Unreal's two
 * independent viewport radio groups, copied ({@code AnimViewportShowCommands.cpp:18-24}).
 *
 * <h2>Why this exists at all</h2>
 *
 * <p>Import is <b>destructive</b>: it splits the root joint's translation into a curve pinned
 * horizontally (which stays in the pose) and a travel curve (which becomes the clip's
 * {@link com.lowdragmc.entitystudio.core.clip.RootMotionTrack}). Afterwards the two are independent
 * halves, not two copies of one thing — so nothing goes stale, and re-extracting would be wrong.
 *
 * <p>What was wrong is that the travel half was <b>invisible</b>. The editor previews with
 * {@code AnimationComponent}, which never consumes a root motion track, and no panel showed the
 * curve — so a clip that walks across a room and a clip that walks on the spot looked identical
 * here, and an author who dragged the root joint sideways added motion that double-counts against a
 * curve they had no way to know existed.
 *
 * <p>Unreal's answer is not a timeline row — there is no {@code AnimTimelineTrack_RootMotion}, and
 * its editor shows no bone curves at all. It is <b>two viewport controls</b>: let the preview mesh
 * consume the motion, and draw the path. Both are here.
 */
public final class RootMotionPreview {

    private RootMotionPreview() {
    }

    /**
     * Where the preview's root sits at this instant — the whole of what {@link Process} means, as a
     * function, so it can be checked without a viewport.
     *
     * <p>⚠️ <b>Both times are RAW playback time, not the normalized playhead.</b>
     * {@code RootMotionTrack.deltaBetween} counts laps with
     * {@code floor(cur/duration) - floor(prev/duration)}, so it needs the monotonic clock the
     * component keeps ({@code AnimationComponent.getTime}); handing it the wrapped playhead makes
     * every lap boundary read as a jump <i>backwards</i> across the whole clip, and a full lap of
     * frames then sums to exactly zero — the character walks on the spot in the one mode whose
     * entire purpose is that it does not. This signature takes the {@link Clip} rather than the
     * three things it would otherwise need, so nobody can pass a mismatched trio.
     *
     * @param accumulated {@link Process#LOOP}'s running total, <b>advanced in place</b>. The other
     *                    two modes zero it, so switching to LOOP starts walking from where the mesh
     *                    already is instead of jumping to wherever a stale total had reached.
     * @param dest        receives the offset to put on the root object
     */
    public static org.joml.Vector3f offset(Process mode, @org.jetbrains.annotations.Nullable Clip clip,
                                           float prevRawTime, float rawTime,
                                           org.joml.Vector3f accumulated, org.joml.Vector3f dest) {
        RootMotionTrack motion = clip == null ? null : clip.rootMotion();
        if (mode == Process.IGNORE || motion == null) {
            accumulated.set(0f);
            return dest.set(0f);
        }
        if (mode == Process.LOOP_AND_RESET) {
            accumulated.set(0f);
            // ⚠️ Relative to the curve's own start, not absolute. The importer pins the travel curve
            // at whatever the root joint's first key happened to be, which for a rig authored away
            // from the origin is not zero — taking the absolute value would drop the preview that
            // far off the grid on frame one and read as "root motion is broken".
            org.joml.Vector3f start = motion.samplePosition(0f, new org.joml.Vector3f());
            return motion.samplePosition(clip.normalizeTime(rawTime), dest).sub(start);
        }
        // LOOP: per-frame deltas, which is what makes a wrapping frame contribute a whole lap
        // instead of teleporting back to the start — the same call the Sequence Player makes.
        accumulated.add(motion.deltaBetween(prevRawTime, rawTime, clip.loop(), new org.joml.Vector3f()));
        return dest.set(accumulated);
    }

    /**
     * What the preview mesh does with the motion — Unreal's {@code DoNotProcessRootMotion} /
     * {@code ProcessRootMotionLoopAndReset} / {@code ProcessRootMotionLoop}.
     */
    public enum Process {
        /** "Ignore": preview mesh will not consume root motion. The clip plays on the spot. */
        IGNORE("es.clip.root_motion.process.ignore"),
        /**
         * "Loop and Reset": consume it, snapping back to the origin every time the clip loops.
         *
         * <p>The offset is the travel at the playhead, so scrubbing shows where the character is at
         * that instant and the lap boundary puts it back at zero. This is the one that answers "how
         * far does this clip actually move me", which is the question an author has while authoring.
         */
        LOOP_AND_RESET("es.clip.root_motion.process.loop_reset"),
        /**
         * "Loop": consume it continually, so laps accumulate and the character walks away.
         *
         * <p>Driven from per-frame deltas ({@code RootMotionTrack.deltaBetween}) rather than from
         * the absolute curve, which is what makes a wrapping frame contribute a whole lap instead of
         * teleporting back to the start — the same call the Sequence Player makes in game.
         */
        LOOP("es.clip.root_motion.process.loop");

        private final String key;

        Process(String key) {
            this.key = key;
        }

        public String translationKey() {
            return key;
        }
    }

    /**
     * What gets drawn — Unreal's {@code DoNotVisualizeRootMotion} /
     * {@code VisualizeRootMotionTrajectory}.
     *
     * <p>⚠️ Unreal has a third, {@code VisualizeRootMotionTrajectoryAndOrientation}, and it is
     * deliberately <b>not</b> here. Our {@link com.lowdragmc.entitystudio.core.clip.RootMotionTrack}
     * can carry a yaw curve and nothing produces one yet — the importer passes null because the
     * heading split needs a swing-twist decomposition about the model's up axis (doc 05, open). An
     * option whose two settings cannot differ is worse than an absent one: it reads as a broken
     * feature rather than a missing one. It goes in when there is a yaw curve to draw.
     */
    public enum Visualize {
        /** "None". */
        NONE("es.clip.root_motion.show.none"),
        /** "Visualize Trajectory": the travel curve drawn as a path on the ground. */
        TRAJECTORY("es.clip.root_motion.show.trajectory");

        private final String key;

        Visualize(String key) {
            this.key = key;
        }

        public String translationKey() {
            return key;
        }
    }
}
