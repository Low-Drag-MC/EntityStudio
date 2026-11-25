package com.lowdragmc.entitystudio.runtime.sequence.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What a Control Rig track is made of and how its layers line up (doc 70 §13.13), the played half aside. */
class ControlRigTrackTest {

    @Test
    void aRigIsSteppedByTheTimePlayedAndByNoneFromBeforeTheStartOrBackwards() {
        assertEquals(0.25f, ControlRigTrack.stepOf(1.25f, 1f), 1e-6f);
        assertEquals(0f, ControlRigTrack.stepOf(0f, -1f), "from before the start: a playback's marker, not a time");
        assertEquals(0f, ControlRigTrack.stepOf(0.3f, -1f));
        assertEquals(0f, ControlRigTrack.stepOf(1f, 2f), "a seek back");
        assertEquals(0f, ControlRigTrack.stepOf(1f, 1f));
    }

    @Test
    void layersLineUpAbsoluteFirstThenByOrderThenByWhichBeganFirst() {
        long absoluteLate = ControlRigTrack.priorityOf(ControlRigLayer.Blend.ABSOLUTE, Integer.MAX_VALUE, 9);
        long additiveEarly = ControlRigTrack.priorityOf(ControlRigLayer.Blend.ADDITIVE, Integer.MIN_VALUE, 0);
        assertTrue(absoluteLate < additiveEarly, "every absolute one first, whatever their orders");
        assertTrue(ControlRigTrack.priorityOf(ControlRigLayer.Blend.OVERRIDE, -5, 7)
                < ControlRigTrack.priorityOf(ControlRigLayer.Blend.ADDITIVE, 3, 0));
        assertTrue(
                ControlRigTrack.priorityOf(ControlRigLayer.Blend.OVERRIDE, 2, 1)
                        < ControlRigTrack.priorityOf(ControlRigLayer.Blend.OVERRIDE, 2, 2),
                "the same order: the earlier track");
        assertTrue(ControlRigTrack.priorityOf(ControlRigLayer.Blend.ADDITIVE, Integer.MAX_VALUE, 0x3FFFFFFF) > 0L);
    }

    @Test
    void aKeyOnAChannelTheKindHasNotGotOrOfAnotherKindIsRefused() {
        ControlRigTrack.Builder builder = ControlRigTrack.builder().fk();
        assertThrows(IllegalArgumentException.class, () -> builder.key("arm", RigControlType.POSITION, 3, 0f, 1f));
        builder.key("arm", RigControlType.POSITION, 2, 0f, 1f);
        assertThrows(IllegalArgumentException.class, () -> builder.key("arm", RigControlType.FLOAT, 0, 0f, 1f));
    }

    @Test
    void aTrackBuiltIsLeftAsItIsWhateverTheBuilderGoesOnToDo() {
        ControlRigTrack.Builder builder = ControlRigTrack.builder()
                .fk()
                .key("arm", RigControlType.FLOAT, 0, 0f, 1f)
                .weight(0f, 1f);
        ControlRigTrack first = builder.build();
        builder.key("arm", RigControlType.FLOAT, 0, 1f, 5f).weight(1f, 0f).smooth();
        ControlRigTrack again = builder.build();
        assertEquals(1, first.controls().getFirst().channels().getFirst().numKeys());
        assertEquals(1, first.weight().numKeys());
        assertNotEquals(first, again);
        assertEquals(again, builder.build(), "built twice, the same track: not eased twice");
    }

    /**
     * Review B3: a control keyed with the channels it was keyed with last frame is no change, though the value read
     * back from the rig never equals them (a transform's angles out of its quaternion, a number held to its limits):
     * a lazy rig keyed by a paused sequence rests. Each keying writes the control all the same.
     */
    @Test
    void keyingAControlWithTheSameChannelsAgainIsNoChange() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    h.addControl("Hand", null, new RigControlSettings(RigControlType.TRANSFORM), null, null, null);
                    RigControlSettings grip = new RigControlSettings(RigControlType.FLOAT);
                    grip.limitEnabled[0].set(true, true);
                    grip.minimumValue.setFloat(0f);
                    grip.maximumValue.setFloat(1f);
                    h.addControl("Grip", null, grip, null, null, null);
                })
                .build());
        rig.constructIfRequired();
        RigControlElement hand = rig.hierarchy().findControl("Hand");
        RigControlElement grip = rig.hierarchy().findControl("Grip");
        RigControlValue value = new RigControlValue();
        float nan = Float.NaN;
        float[] handKeys = {1f, 2f, 3f, 30f, 45f, 10f, nan, nan, nan};
        float[] gripKeys = {1.2f, nan, nan, nan, nan, nan, nan, nan, nan};
        float[] handLast = new float[RigControlChannels.MAX];
        float[] gripLast = new float[RigControlChannels.MAX];
        Arrays.fill(handLast, nan);
        Arrays.fill(gripLast, nan);

        assertTrue(ControlRigTrack.key(rig, hand, handKeys, handLast, value), "keyed the first time");
        assertTrue(ControlRigTrack.key(rig, grip, gripKeys, gripLast, value), "keyed the first time");
        assertFalse(ControlRigTrack.key(rig, hand, handKeys, handLast, value), "⭐ the same angles again");
        assertFalse(ControlRigTrack.key(rig, grip, gripKeys, gripLast, value), "⭐ the same number past its limit");
        assertEquals(1f, rig.getControlValue(grip, value).getFloat(), 1e-6f, "held to its limit");

        handKeys[4] = 50f;
        assertTrue(ControlRigTrack.key(rig, hand, handKeys, handLast, value), "a key that moved");
        rig.setControlValue(grip, new RigControlValue().setFloat(0.25f), null);
        assertFalse(ControlRigTrack.key(rig, grip, gripKeys, gripLast, value));
        assertEquals(1f, rig.getControlValue(grip, value).getFloat(), 1e-6f, "written again over what moved it");
    }

    @Test
    void aTrackGivenNoWeightHasNone() {
        ControlRigTrack track =
                new ControlRigTrack("", true, null, null, 0, null, List.of(), SequenceTrack.WhenFinished.RESTORE);
        assertTrue(track.weight().isEmpty());
        assertEquals(ControlRigLayer.Blend.ABSOLUTE, track.blend());
    }
}
