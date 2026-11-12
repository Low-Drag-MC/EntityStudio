package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import java.util.List;
import java.util.Locale;

/** <b>A physics constraint's section</b> (doc 56 §21.7 #8): made, waiting for its bodies, or broken; how far it is pulled. */
public final class PhysicsConstraintDebugger implements ComponentDebugger<PhysicsConstraintComponent> {

    public static final PhysicsConstraintDebugger INSTANCE = new PhysicsConstraintDebugger();

    private PhysicsConstraintDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.physics_constraint";
    }

    @Override
    public void describe(DebugContext<PhysicsConstraintComponent> context, List<DebugLine> into) {
        PhysicsConstraintComponent constraint = context.local();
        if (constraint == null) {
            return;
        }
        into.add(new DebugLine("Joint", HEADING));
        if (constraint.isBroken()) {
            into.add(new DebugLine("  broken — given its components again, it is made again", BAD));
            return;
        }
        ConstraintJoint joint = constraint.joint();
        if (joint == null) {
            into.add(new DebugLine("  not made — a body it names is not made yet", BAD));
            return;
        }
        into.add(new DebugLine(
                String.format(
                        Locale.ROOT,
                        "  holding: %.3f blocks apart, %.1f° off",
                        joint.linearSeparation(),
                        Math.toDegrees(joint.angularSeparation())),
                WHITE));
        into.add(new DebugLine(
                String.format(
                        Locale.ROOT,
                        "  pulling with %.1f N",
                        constraint.getConstraintForce().linearForce().length()),
                WHITE));
        into.add(new DebugLine(
                String.format(
                        Locale.ROOT,
                        "  twist %.1f°, swing 1 %.1f°, swing 2 %.1f°",
                        constraint.getCurrentTwist(),
                        constraint.getCurrentSwing1(),
                        constraint.getCurrentSwing2()),
                WHITE));
        ConstraintProfile p = constraint.profile();
        if (p.angularPlasticity || p.linearPlasticity) {
            double bent = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(p.orientationTarget.w))));
            into.add(new DebugLine(
                    String.format(
                            Locale.ROOT,
                            "  stayed bent %d times: its drive pulls %.1f° and %.3f " + "blocks from where it was made",
                            constraint.plasticDeformations(),
                            bent,
                            p.linearPositionTarget.length()),
                    WHITE));
        }
        if (p.projection) {
            into.add(new DebugLine(
                    String.format(
                            Locale.ROOT,
                            "  projection: put back past %.2f blocks, alpha %.2f " + "linear / %.2f angular",
                            p.projectionLinearTolerance,
                            p.projectionLinearAlpha,
                            p.projectionAngularAlpha),
                    WHITE));
        }
    }
}
