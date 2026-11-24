package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigBake;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;

/**
 * The sequence a clip is edited in (doc 70 §13.14): one role, {@link #ROLE}, standing in for a body of the clip's
 * skeleton, with the clip as keys of a rig laid over its pose, as long as the clip. Saved, it is baked back into the
 * clip ({@link SequenceClipBake}).
 *
 * <p>The clip is read as authored ({@link ClipFrames#authoredPose}): the height and heading its import lifted off the
 * root are in the keys, so a body in the sequence moves as the clip does on the spot, and are taken off again when it
 * is baked back.
 *
 * @implNote Unreal's Edit in Sequencer on an Anim Sequence (ControlRigEditorModule.cpp:1641-1680): Edit With FK Control
 *     Rig, or Bake To Control Rig with a rig of the author's (:1259-1494), each a new level sequence with a spawned mesh
 *     and one Control Rig track. With a rig of the author's, Unreal drops the mesh's own animation; here an FK track with
 *     the clip lies under the rig, so a bone the rig does not drive keeps its animation.
 */
public final class LinkedClipSequence {

    /** The role the clip's body plays. */
    public static final String ROLE = "body";

    private LinkedClipSequence() {}

    /**
     * A clip to be edited bone by bone: an FK rig laid over the body's pose, absolutely, with the clip keyed into it a
     * frame at a time.
     *
     * @param standIn   the prefab the editor previews the role with
     * @param frameRate the sequence's, and the rate the clip is keyed at ({@link ClipFrames#rate})
     */
    public static Sequence fk(Clip clip, Skeleton skeleton, String standIn, float frameRate) {
        float rate = ClipFrames.rate(frameRate);
        return Sequence.builder()
                .duration(clip.duration())
                .frameRate(rate)
                .role(ROLE, standIn, body -> body.controlRig(keys -> underlay(keys, clip, skeleton, rate)))
                .build();
    }

    /**
     * A sequence for a clip linked to a rig asset, and how well the rig gives the clip back ({@link RigBake.Check}).
     */
    public record Linked(Sequence sequence, RigBake.Check check) {}

    /**
     * A clip to be edited through a rig asset: the rig's controls keyed from the clip ({@link RigBake}), laid over the
     * clip itself as an FK track underneath, so that a bone the rig leaves alone keeps the clip's animation.
     *
     * <p>The rig's track overrides: what it reads back from the pose under it ({@link ControlRigLayer.Blend#OVERRIDE})
     * is the clip, and every channel it keys replaces that. An absolute rig would keep the bones it does not drive too
     * (a rig's bones are handed the pose under it), but a control whose keys an author takes off would go back where
     * the rig starts it rather than follow the clip; an override one follows the clip there as well. An override layer
     * also goes after every absolute one, so the FK track always lies under it whatever the order says.
     *
     * @param rig       the rig asset, as a track names it
     * @param assets    where it is found, as a playback on this side would find it
     * @param tolerance the most a control's channel may be off where a key is left out; none for zero
     * @throws IllegalArgumentException for a rig that is not found, or one that cannot solve backwards
     * @throws IllegalStateException    for a rig that breaks while the clip is read into it
     */
    public static Linked rig(
            Clip clip,
            Skeleton skeleton,
            String standIn,
            float frameRate,
            String rig,
            ESAssets assets,
            float tolerance) {
        ControlRigDefinition definition =
                rig == null || rig.isEmpty() ? null : assets.get(ESAssetKinds.CONTROL_RIG, rig);
        if (definition == null) {
            throw new IllegalArgumentException("control rig '" + rig + "' is not here");
        }
        float rate = ClipFrames.rate(frameRate);
        RigBake.Baked baked = RigBake.bake(definition, clip, skeleton, rate);
        Sequence sequence = Sequence.builder()
                .duration(clip.duration())
                .frameRate(rate)
                .role(ROLE, standIn, body -> body.controlRig(keys -> underlay(keys, clip, skeleton, rate))
                        .controlRig(keys -> keys.rig(rig)
                                .blend(ControlRigLayer.Blend.OVERRIDE)
                                .bakeClip(baked, 0f, tolerance)))
                .build();
        return new Linked(sequence, baked.check());
    }

    private static void underlay(ControlRigTrack.Builder keys, Clip clip, Skeleton skeleton, float rate) {
        keys.fk().blend(ControlRigLayer.Blend.ABSOLUTE).loadClip(clip, skeleton, 0f, rate, true);
    }
}
