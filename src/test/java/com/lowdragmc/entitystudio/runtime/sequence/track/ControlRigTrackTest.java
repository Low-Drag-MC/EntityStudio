package com.lowdragmc.entitystudio.runtime.sequence.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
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

    @Test
    void aTrackGivenNoWeightHasNone() {
        ControlRigTrack track =
                new ControlRigTrack("", true, null, null, 0, null, List.of(), SequenceTrack.WhenFinished.RESTORE);
        assertTrue(track.weight().isEmpty());
        assertEquals(ControlRigLayer.Blend.ABSOLUTE, track.blend());
    }
}
