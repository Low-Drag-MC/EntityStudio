package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * <b>A place, a turn and a size</b> — Unreal's {@code FTransform} ({@code Math/TransformNonVectorized.h}): a rotation, a
 * translation and a scale per axis; a new one is the identity. What Make Transform works out and Break Transform takes
 * apart. The translation is a place in the world, as a state tree's every position is ({@link Vec3}, doubles).
 */
@StateTreeStruct
public final class StateTreeTransform {

    /** A scale of 1 on every axis. */
    public static final Vec3 ONE = new Vec3(1, 1, 1);

    @Configurable(name = "es.state_tree.property.rotation")
    public Quaternionf rotation = new Quaternionf();

    @Configurable(name = "es.state_tree.property.translation")
    public Vec3 translation = Vec3.ZERO;

    @Configurable(name = "es.state_tree.property.scale")
    public Vec3 scale3D = ONE;

    public StateTreeTransform() {}

    /** Unreal's {@code FTransform(InRotation, InTranslation)}: the scale 1. */
    public StateTreeTransform(Quaternionf rotation, Vec3 translation) {
        this.rotation = new Quaternionf(rotation);
        this.translation = translation;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeTransform other
                && rotation.equals(other.rotation)
                && translation.equals(other.translation)
                && scale3D.equals(other.scale3D);
    }

    @Override
    public int hashCode() {
        return Objects.hash(rotation, translation, scale3D);
    }

    @Override
    public String toString() {
        return "Transform(" + translation + ", " + rotation + ", " + scale3D + ")";
    }
}
