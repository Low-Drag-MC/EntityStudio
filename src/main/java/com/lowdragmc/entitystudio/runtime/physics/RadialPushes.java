package com.lowdragmc.entitystudio.runtime.physics;

import org.joml.Vector3dc;
import org.joml.Vector3f;

/** Chaos's radial push on one body, as a pose source's bodies and a Rigid Body node's take it. */
public final class RadialPushes {

    private RadialPushes() {}

    /**
     * The push on a body whose centre is at {@code centre}, as Chaos's {@code FChaosStateOps::AddRadialImpulse} and
     * {@code AddRadialForce}: away from the origin, {@code strength}, or faded linearly to nothing at the edge; none at
     * or past the edge; straight along x at the origin itself. False, and {@code dest} as it was, for none.
     */
    public static boolean push(
            Vector3dc centre,
            double ox,
            double oy,
            double oz,
            float radius,
            float strength,
            boolean linear,
            Vector3f dest) {
        double dx = centre.x() - ox, dy = centre.y() - oy, dz = centre.z() - oz;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!(distance < radius)) {
            return false;
        }
        float amount = linear ? strength * (float) ((radius - distance) / radius) : strength;
        if (distance < 1e-4) {
            dest.set(amount, 0, 0);
        } else {
            dest.set((float) (dx / distance), (float) (dy / distance), (float) (dz / distance))
                    .mul(amount);
        }
        return true;
    }
}
