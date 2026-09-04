package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;

/**
 * The two halves of root motion every pose player needs, shared so a Sequence Player and a Blend
 * Space cannot disagree about them (design doc 05 §4).
 *
 * <p>Import lifts a clip's horizontal travel off the root joint into a {@link RootMotionTrack}, so
 * the clip itself always plays in place. What a player then does with that curve depends on the
 * blueprint's {@code RootMotionMode}: either <b>contribute</b> the frame's delta to the instance so
 * the host moves the owner, or <b>restore</b> the accumulated travel back onto the root joint so the
 * character moves inside the component exactly as authored. A player that implements neither looks
 * fine in isolation and then silently refuses to move the moment the mode says it should.
 */
public final class RootMotionSupport {

    private RootMotionSupport() {
    }

    /**
     * Writes model-space horizontal travel back onto the root joint, keeping whatever vertical the
     * pose itself supplies (the curve holds horizontal only — the bob stays in the animation).
     */
    public static void applyTravelToPose(ClipBinding binding, LocalPose out, Vector3f modelTravel) {
        int joint = binding.rootJoint();
        if (joint < 0) {
            return;
        }
        // both halves meet in model space: the pose supplies the vertical it kept, the curve the
        // horizontal it took, and the sum goes back onto the joint in its own frame
        Vector3f model = binding.rootToModel(
                new Vector3f(out.tx(joint), out.ty(joint), out.tz(joint)), new Vector3f());
        model.set(modelTravel.x, model.y, modelTravel.z);
        binding.rootToLocal(model, model);
        out.setTranslation(joint, model.x, model.y, model.z);
    }

    /** Travel at a normalized-to-clip time, or zero when the clip carries no extracted motion. */
    static Vector3f travelAt(RootMotionTrack motion, float time, Vector3f dest) {
        return motion == null ? dest.set(0f) : motion.samplePosition(time, dest);
    }
}
