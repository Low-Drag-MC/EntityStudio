package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;

import java.util.List;

import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.WHITE;

/**
 * <b>Every pose source's section</b> — an animation component, an animation blueprint: whether it is
 * posing anything and whether the pose reaches the body. Shown above the blueprint's own section for a
 * blueprint, alone for a plain animation component.
 *
 * <p>Client only, and said so: the server does not run poses (doc 16 §4.1), so this is this machine's
 * copy — which is the copy the body is drawn from.
 */
public final class PoseSourceDebugger implements ComponentDebugger<PoseSourceComponent> {

    public static final PoseSourceDebugger INSTANCE = new PoseSourceDebugger();

    private PoseSourceDebugger() {
    }

    @Override
    public String titleKey() {
        return "es.debugger.section.pose_source";
    }

    @Override
    public void describe(DebugContext<PoseSourceComponent> context, List<DebugLine> into) {
        PoseSourceComponent source = context.local();
        if (source == null) {
            return;
        }
        Skeleton skeleton = source.poseSkeleton();
        if (skeleton == null) {
            into.add(new DebugLine("  no skeleton — nothing to pose", BAD));
            return;
        }
        into.add(new DebugLine("Pose", HEADING));
        int joints = skeleton.jointCount();
        int bound = source.boundBoneCount();
        // ⚠️ fewer bound than the skeleton has is a joint with no object to move — often deliberate (a
        // helper joint nothing hangs off), sometimes a rename that broke the binding; worth the colour
        into.add(new DebugLine("  " + joints + " joints, " + bound + " bound to objects",
                bound < joints ? MODIFIED : WHITE));
        into.add(new DebugLine("  pose #" + source.poseVersion(), DIM));
    }
}
