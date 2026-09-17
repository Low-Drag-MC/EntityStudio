package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * One handle of a Spline IK curve — Unreal's {@code ControlPoints} entry
 * ({@code FAnimNode_SplineIK}), a transform <b>added to</b> the bind pose's point.
 *
 * <p>⚠️ An offset, not a position: the curve starts as the chain's own bind pose, and these move it
 * from there. All zeroes means the chain lies exactly where the rig put it, which is why a freshly
 * added Spline IK node changes nothing until a handle is dragged.
 */
public final class SplineControlPoint {

    /** Moved from the bind-pose point, in the rig's own space. */
    @Configurable(name = "es.spline_ik.point_translation", tips = "es.spline_ik.point_translation.tips")
    public Vector3f translation = new Vector3f();

    /** Turned from the bind-pose point, Euler degrees about X, then Y, then Z. */
    @Configurable(name = "es.spline_ik.point_rotation", tips = "es.spline_ik.point_rotation.tips")
    public Vector3f rotation = new Vector3f();

    /** Scaled from the bind-pose point. */
    @Configurable(name = "es.spline_ik.point_scale", tips = "es.spline_ik.point_scale.tips")
    public Vector3f scale = new Vector3f(1f, 1f, 1f);

    public static SplineControlPoint parse(String text) {
        return SettingsRowCodec.parse(text, new SplineControlPoint());
    }

    public static String write(SplineControlPoint point) {
        return SettingsRowCodec.write(point);
    }

    public SplineControlPoint copy() {
        return parse(write(this));
    }
}
