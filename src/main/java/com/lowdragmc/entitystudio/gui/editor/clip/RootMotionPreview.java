package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What the clip editor's viewport does with a clip's extracted root motion — Unreal's two independent viewport radio
 * groups ({@code FAnimViewportShowCommands}), copied.
 *
 * <p>Import is destructive: it splits the root joint's translation into a curve pinned horizontally (which stays in
 * the pose) and a travel curve (the clip's {@link com.lowdragmc.entitystudio.core.clip.RootMotionTrack}). The two are
 * then independent halves, not two copies of one thing, so nothing goes stale and re-extracting would be wrong.
 *
 * <p>The travel half used to be invisible: the preview's {@code AnimationComponent} never consumes a root motion
 * track and no panel showed the curve, so a clip that walks across a room looked like one that walks on the spot,
 * and an author who dragged the root joint sideways added motion that double-counts against a curve they could not
 * know existed.
 *
 * <p>Unreal's answer is not a timeline row (there is no {@code AnimTimelineTrack_RootMotion}, and its editor shows no
 * bone curves at all) but two viewport controls: let the preview mesh consume the motion, and draw the path. Both are
 * here.
 */
public final class RootMotionPreview {

    private RootMotionPreview() {}

    /**
     * Where the preview's root sits at this instant — the whole of what {@link Process} means, as a function, so it
     * can be checked without a viewport.
     *
     * <p>Both times are raw playback time, not the normalized playhead. {@code RootMotionTrack} counts laps with
     * {@code floor(cur/duration) - floor(prev/duration)}, so it needs the monotonic clock the component keeps
     * ({@code AnimationComponent.getTime}); given the wrapped playhead, every lap boundary reads as a jump backwards
     * across the whole clip, a full lap sums to exactly zero, and the character walks on the spot in the one mode whose
     * purpose is that it does not. Takes the {@link Clip} rather than the three things it needs from it, so nobody can
     * pass a mismatched trio.
     *
     * <p>What it answers is the body's placement less what the pose already shows: the preview's player puts the
     * lifted height and heading back on the root joint ({@code AnimationComponent.applyPose}, {@link
     * RootMotionTrack#riseAt} and {@link RootMotionTrack#turnAt}), so the root object carrying them as well would rise
     * twice as high and turn twice as far.
     *
     * @param accumulated {@link Process#LOOP}'s running total, the body's own placement, advanced in place. The other
     *                    two modes zero it, so switching to LOOP starts walking from where the mesh already is instead
     *                    of jumping to wherever a stale total had reached.
     * @param dest        receives the placement to put on the root object
     */
    public static Placement place(
            Process mode,
            @Nullable Clip clip,
            float prevRawTime,
            float rawTime,
            Placement accumulated,
            Placement dest) {
        RootMotionTrack motion = clip == null ? null : clip.rootMotion();
        if (mode == Process.IGNORE || motion == null) {
            accumulated.clear();
            return dest.clear();
        }
        float t = clip.normalizeTime(rawTime);
        if (mode == Process.LOOP_AND_RESET) {
            accumulated.clear();
            // Relative to the curve's own start, not absolute: the importer pins the travel curve at the root joint's
            // first key, which for a rig authored away from the origin is not zero, and the absolute value would drop
            // the preview that far off the grid on frame one. Within one lap the clip's space is the path a body
            // starting at heading 0 walks, turn included.
            Vector3f start = motion.samplePosition(0f, new Vector3f());
            motion.samplePosition(t, dest.position).sub(start);
            dest.yaw = motion.turnAt(t);
        } else {
            // LOOP: per-frame steps as a body takes them (SequencePlayerNode), each in the heading reached so far. The
            // clip-space delta would leave every lap after the first unturned: a clip turning 90 degrees a lap would
            // walk a straight line here and a square in the game.
            Vector3f step = motion.localDeltaBetween(prevRawTime, rawTime, clip.loop(), new Vector3f());
            accumulated.position.add(step.rotateY(accumulated.yaw));
            accumulated.yaw = RootMotionTrack.wrapAngle(
                    accumulated.yaw + motion.deltaYawBetween(prevRawTime, rawTime, clip.loop()));
            dest.set(accumulated);
        }
        // a locked clip's player holds the root at the first frame instead (Clip.forceRootLock)
        if (!clip.forceRootLock()) {
            dest.position.y -= motion.riseAt(t);
            dest.yaw = RootMotionTrack.wrapAngle(dest.yaw - motion.turnAt(t));
        }
        return dest;
    }

    /** An offset and a heading about +Y (radians, {@link RootMotionTrack#yawOf}'s sense). */
    public static final class Placement {
        public final Vector3f position = new Vector3f();
        public float yaw;

        public Placement clear() {
            position.set(0f);
            yaw = 0f;
            return this;
        }

        public Placement set(Placement other) {
            position.set(other.position);
            yaw = other.yaw;
            return this;
        }
    }

    /**
     * What the preview mesh does with the motion — Unreal's {@code DoNotProcessRootMotion} /
     * {@code ProcessRootMotionLoopAndReset} / {@code ProcessRootMotionLoop}.
     */
    public enum Process {
        /** "Ignore": preview mesh will not consume root motion. The clip plays on the spot. */
        IGNORE("es.clip.root_motion.process.ignore"),
        /**
         * "Loop and Reset": consume it, snapping back to the origin every time the clip loops. The offset is the
         * travel at the playhead, so scrubbing shows where the character is at that instant and the lap boundary puts
         * it back at zero: it answers "how far does this clip move me", the question an author has while authoring.
         */
        LOOP_AND_RESET("es.clip.root_motion.process.loop_reset"),
        /**
         * "Loop": consume it continually, so laps accumulate and the character walks away. Driven from per-frame
         * deltas ({@code RootMotionTrack.localDeltaBetween} and {@code deltaYawBetween}, what the runtime applies)
         * rather than the absolute curve, which makes a wrapping frame contribute a whole lap instead of teleporting
         * back to the start.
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
     * What gets drawn — Unreal's {@code DoNotVisualizeRootMotion} / {@code VisualizeRootMotionTrajectory}.
     *
     * <p>Unreal's third, {@code VisualizeRootMotionTrajectoryAndOrientation}, is missing rather than declined. It was
     * declined while nothing produced a yaw curve (an option whose two settings cannot differ reads as broken), but
     * {@code GltfImporter.extractHeading} produces one now, so a clip that turns has a heading this preview draws
     * nothing of. Adding it means drawing an arrow per sample along the existing path; not done yet.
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
