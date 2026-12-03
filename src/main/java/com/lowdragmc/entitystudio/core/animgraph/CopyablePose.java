package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;

/** What a Copy Pose From Mesh node reads of another rig (doc 76 §10.5): its skeleton, its pose and its curves. */
public interface CopyablePose {

    @Nullable
    Skeleton poseSkeleton();

    /** This frame's pose, relative to the rig's own object; nothing while it poses nothing. */
    @Nullable
    ModelPose modelPose();

    /** The graph whose named curves a copy can take, or nothing. */
    @Nullable
    default AnimGraphInstance curveGraph() {
        return null;
    }
}
