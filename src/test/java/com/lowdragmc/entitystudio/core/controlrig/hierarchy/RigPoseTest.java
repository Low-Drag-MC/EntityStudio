package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Finding an element in a pose, which a pose filled and searched every frame does without making anything. */
class RigPoseTest {

    @Test
    void anElementIsFoundWhereItIsHoweverThePoseIsFilledAndEmptied() {
        RigPose pose = new RigPose();
        assertEquals(-1, pose.indexOf(RigElementKey.bone("e0")), "nothing in it yet");
        // enough of them to outgrow what it starts with several times over, two types sharing every name
        for (int i = 0; i < 300; i++) {
            pose.add(RigElementKey.bone("e" + i));
            pose.add(RigElementKey.control("e" + i));
        }
        for (int i = 0; i < 300; i++) {
            assertEquals(2 * i, pose.indexOf(RigElementKey.bone("e" + i)));
            assertEquals(2 * i + 1, pose.indexOf(RigElementKey.control("e" + i)));
        }
        assertEquals(-1, pose.indexOf(RigElementKey.nul("e0")));
        assertEquals(-1, pose.indexOf(RigElementKey.NONE));

        // added after the pose was searched: found as well
        int late = pose.add(RigElementKey.nul("late"));
        assertEquals(late, pose.indexOf(RigElementKey.nul("late")));
        // in the pose twice: found where it is first
        pose.add(RigElementKey.bone("e7"));
        assertEquals(14, pose.indexOf(RigElementKey.bone("e7")));

        // emptied and filled with less: nothing of what was there is found
        pose.clear();
        assertEquals(-1, pose.indexOf(RigElementKey.bone("e0")));
        pose.add(RigElementKey.bone("only"));
        assertEquals(0, pose.indexOf(RigElementKey.bone("only")));
        assertEquals(-1, pose.indexOf(RigElementKey.bone("e0")));
        assertEquals(-1, pose.indexOf(RigElementKey.control("e299")));

        // a copy finds its own
        RigPose copy = new RigPose().set(pose);
        assertEquals(0, copy.indexOf(RigElementKey.bone("only")));
        assertEquals(-1, copy.indexOf(RigElementKey.bone("e1")));
    }
}
