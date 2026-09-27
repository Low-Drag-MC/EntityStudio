package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;

/**
 * The two halves of root motion every pose player needs, shared so a Sequence Player and a Blend
 * Space cannot disagree about them (design doc 05 §4).
 *
 * <p>Import lifts a clip's travel — horizontal, and the height unless the source leaves it in the
 * pose — off the root joint into a {@link RootMotionTrack}, so the clip itself always plays in place.
 * What a player then does with that curve depends on the blueprint's {@code RootMotionMode}: either <b>contribute</b> the frame's delta to the instance so
 * the host moves the owner, or <b>restore</b> the accumulated travel back onto the root joint so the
 * character moves inside the component exactly as authored. A player that implements neither looks
 * fine in isolation and then silently refuses to move the moment the mode says it should.
 */
public final class RootMotionSupport {

    private RootMotionSupport() {
    }

    /**
     * Writes what was lifted back onto the root joint: the horizontal travel replaces the pose's,
     * the height is added to what the pose kept ({@link #travelInPose}), and the heading turns the
     * pose from the first key's, which is where the importer left it ({@code RootMotionTrack.turnAt}).
     *
     * <p>⚠️⚠️ <b>The heading too.</b> This used to put back the travel alone, so a clip played in the
     * pose kept its first frame's heading for the whole of it: mc_man's run swings its root ±26° and
     * starts at +26°, and ran turned 26° to the left the whole way. Unreal plays a clip it does not
     * extract from with its root exactly as authored — rotation included.
     */
    public static void applyToPose(ClipBinding binding, LocalPose out, Vector3f travelInPose,
                                   float turnInPose) {
        int joint = binding.rootJoint();
        if (joint < 0) {
            return;
        }
        // both halves meet in model space: the pose supplies the height it kept, the curve the
        // horizontal it took and whatever height it took on top, and the sum goes back onto the
        // joint in its own frame
        Vector3f model = binding.rootToModel(
                new Vector3f(out.tx(joint), out.ty(joint), out.tz(joint)), new Vector3f());
        model.set(travelInPose.x, model.y + travelInPose.y, travelInPose.z);
        binding.rootToLocal(model, model);
        out.setTranslation(joint, model.x, model.y, model.z);
        binding.addRootTurn(out, turnInPose);
    }

    /**
     * The curve at {@code time} as {@link #applyToPose} puts it back: the horizontal where
     * it is, the height as how far it has <b>risen</b> since the first key.
     *
     * <p>⚠️ Risen, not where it is, because the two imports split the height the other way round.
     * Lifting the horizontal only pins the curve's height and leaves the bob in the pose, so the
     * rise is zero and the pose's height stands; lifting the height too pins the pose at the first
     * key's height and moves the climb to the curve, so the rise is the climb. Either way pose plus
     * rise is the height the animator authored, and a blend of clips of both kinds adds up to the
     * blend of those heights.
     */
    public static Vector3f travelInPose(RootMotionTrack motion, float time, Vector3f dest) {
        motion.samplePosition(time, dest);
        dest.y -= motion.startHeight();
        return dest;
    }
}
