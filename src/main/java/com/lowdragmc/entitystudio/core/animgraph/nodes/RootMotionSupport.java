package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;

/**
 * The two halves of root motion every pose player needs, shared so a Sequence Player and a Blend Space cannot disagree
 * about them (design doc 05 §4).
 *
 * <p>Import lifts a clip's travel (horizontal, and the height unless the source leaves it in the pose) off the root
 * joint into a {@link RootMotionTrack}, so the clip itself always plays in place. Depending on the blueprint's
 * {@code RootMotionMode} a player either contributes the frame's delta to the instance so the host moves the owner, or
 * restores the accumulated travel onto the root joint so the character moves inside the component as authored. A
 * player that implements neither looks fine in isolation and silently refuses to move once the mode says it should.
 */
public final class RootMotionSupport {

    private RootMotionSupport() {}

    /**
     * Writes what was lifted back onto the root joint: the horizontal travel replaces the pose's, the height is added
     * to what the pose kept ({@link #travelInPose}), and the heading turns the pose from the first key's, which is
     * where the importer left it ({@code RootMotionTrack.turnAt}).
     *
     * <p>The heading too: Unreal plays a clip it does not extract from with its root exactly as authored, rotation
     * included. Restoring the travel alone kept the first frame's heading throughout (a run whose root swings ±26° and
     * starts at +26° ran turned 26° to the left the whole way).
     */
    public static void applyToPose(ClipBinding binding, LocalPose out, Vector3f travelInPose, float turnInPose) {
        int joint = binding.rootJoint();
        if (joint < 0) {
            return;
        }
        // both halves meet in model space: the pose supplies the height it kept, the curve the horizontal it took and
        // whatever height it took on top, and the sum goes back onto the joint in its own frame
        Vector3f model = binding.rootToModel(new Vector3f(out.tx(joint), out.ty(joint), out.tz(joint)), new Vector3f());
        model.set(travelInPose.x, model.y + travelInPose.y, travelInPose.z);
        binding.rootToLocal(model, model);
        out.setTranslation(joint, model.x, model.y, model.z);
        binding.addRootTurn(out, turnInPose);
    }

    /**
     * The curve at {@code time} as {@link #applyToPose} puts it back: the horizontal where it is, the height as how
     * far it has risen since the first key.
     *
     * <p>Risen, because the two imports split the height the other way round. Lifting the horizontal only pins the
     * curve's height and leaves the bob in the pose, so the rise is zero; lifting the height too pins the pose at the
     * first key's height and moves the climb to the curve, so the rise is the climb. Either way pose plus rise is the
     * authored height, and a blend of clips of both kinds adds up to the blend of those heights.
     */
    public static Vector3f travelInPose(RootMotionTrack motion, float time, Vector3f dest) {
        motion.samplePosition(time, dest);
        dest.y -= motion.startHeight();
        return dest;
    }
}
