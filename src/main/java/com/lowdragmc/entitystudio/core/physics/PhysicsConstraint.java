package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A joint between two bodies of the asset — UE's {@code UPhysicsConstraintTemplate}: its two frames, its default profile
 * and its named ones. Not necessarily parent and child in the skeleton (UE's two-ends-pinned rope).
 *
 * <p>The child frame is in the child body's (bone's) space, the parent frame in the parent body's; the twist turns about
 * the child frame's x axis. By default the joint sits at the child bone's origin with the child frame unturned, and the
 * parent frame is the child bone relative to the parent in the bind pose (UE's {@code SnapTransformsToDefault}).
 */
public final class PhysicsConstraint {

    /** UE's joint name; the child bone's by default */
    public String name = "";

    public String childBone = "";
    public String parentBone = "";

    @Configurable(name = "es.physics.constraint.child_position", tips = "es.physics.constraint.child_position.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    public final Vector3f childPosition = new Vector3f();

    public final Quaternionf childRotation = new Quaternionf();

    @Configurable(name = "es.physics.constraint.parent_position", tips = "es.physics.constraint.parent_position.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    public final Vector3f parentPosition = new Vector3f();

    public final Quaternionf parentRotation = new Quaternionf();
    /** UE's {@code bScaleLinearLimits}: on a body made bigger or smaller, the linear limit with it */
    @Configurable(
            name = "es.physics.constraint.scale_linear_limits",
            tips = "es.physics.constraint.scale_linear_limits.tips")
    public boolean scaleLinearLimits = true;
    /** What it does when no named profile is applied */
    public final ConstraintProfile profile = new ConstraintProfile();
    /** By name; a constraint in none of the asset's profiles keeps {@link #profile} when one is applied (UE) */
    public final Map<String, ConstraintProfile> profiles = new LinkedHashMap<>();

    public final Provenance provenance = new Provenance();

    public PhysicsConstraint() {}

    public PhysicsConstraint(String childBone, String parentBone) {
        this.name = childBone;
        this.childBone = childBone;
        this.parentBone = parentBone;
    }

    /** The named profile, or the default one for none or an unknown name. */
    public ConstraintProfile profile(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            return profile;
        }
        return profiles.getOrDefault(name, profile);
    }

    public boolean joins(String boneA, String boneB) {
        return childBone.equals(boneA) && parentBone.equals(boneB)
                || childBone.equals(boneB) && parentBone.equals(boneA);
    }

    public PhysicsConstraint set(PhysicsConstraint o) {
        name = o.name;
        childBone = o.childBone;
        parentBone = o.parentBone;
        childPosition.set(o.childPosition);
        childRotation.set(o.childRotation);
        parentPosition.set(o.parentPosition);
        parentRotation.set(o.parentRotation);
        scaleLinearLimits = o.scaleLinearLimits;
        profile.set(o.profile);
        profiles.clear();
        o.profiles.forEach((key, value) -> profiles.put(key, value.copy()));
        provenance.set(o.provenance);
        return this;
    }

    public PhysicsConstraint copy() {
        return new PhysicsConstraint().set(this);
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof PhysicsConstraint o
                && name.equals(o.name)
                && childBone.equals(o.childBone)
                && parentBone.equals(o.parentBone)
                && childPosition.equals(o.childPosition)
                && childRotation.equals(o.childRotation)
                && parentPosition.equals(o.parentPosition)
                && parentRotation.equals(o.parentRotation)
                && scaleLinearLimits == o.scaleLinearLimits
                && profile.equals(o.profile)
                && profiles.equals(o.profiles)
                && provenance.equals(o.provenance);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, childBone, parentBone);
    }

    @Override
    public String toString() {
        return "PhysicsConstraint[" + name + ": " + childBone + " to " + parentBone + "]";
    }
}
