package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * The Control Rig node's own settings: how the pose crosses into the rig.
 *
 * @implNote Unreal's {@code FAnimNode_ControlRigBase} and {@code FAnimNode_ControlRig}:
 *     {@code bResetInputPoseToInitial}, {@code bTransferInputPose}, {@code bTransferInputCurves} and
 *     {@code bSetRefPoseFromSkeleton}.
 */
public final class ControlRigNodeSettings {

    @Configurable(
            name = "es.control_rig_node.reset_input_pose_to_initial",
            tips = "es.control_rig_node.reset_input_pose_to_initial.tips")
    public boolean resetInputPoseToInitial = true;

    @Configurable(
            name = "es.control_rig_node.transfer_input_pose",
            tips = "es.control_rig_node.transfer_input_pose.tips")
    public boolean transferInputPose = true;

    @Configurable(
            name = "es.control_rig_node.transfer_input_curves",
            tips = "es.control_rig_node.transfer_input_curves.tips")
    public boolean transferInputCurves = true;

    @Configurable(
            name = "es.control_rig_node.set_initial_transforms_from_skeleton",
            tips = "es.control_rig_node.set_initial_transforms_from_skeleton.tips")
    public boolean setInitialTransformsFromSkeleton = false;
}
