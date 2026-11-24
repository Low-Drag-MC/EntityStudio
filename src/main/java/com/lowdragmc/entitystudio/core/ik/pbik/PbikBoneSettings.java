package com.lowdragmc.entitystudio.core.ik.pbik;

/**
 * How one solved bone behaves: how stiff it is, how far it may turn about each of its axes, and which way it prefers
 * to bend. Angles are in degrees, and a joint's angles are measured about the child bone's own axes as they are in
 * the reference pose (what the bones were added with), from how the joint is there.
 *
 * @implNote Unreal's {@code PBIK::FBoneSettings}; the preferred angles are this project's Euler angles (x, y, z
 *     composed {@code Rx · Ry · Rz}) where Unreal's are a rotator.
 */
public final class PbikBoneSettings {

    /** 0 to 1: at higher values the bone resists turning, and others turn for it. */
    public float rotationStiffness;
    /** 0 to 1: at higher values the bone resists being moved. */
    public float positionStiffness;

    public PbikLimitType x = PbikLimitType.FREE;
    public float minX;
    public float maxX;
    public PbikLimitType y = PbikLimitType.FREE;
    public float minY;
    public float maxY;
    public PbikLimitType z = PbikLimitType.FREE;
    public float minZ;
    public float maxZ;

    /** Whether the bone is turned towards {@link #preferredX} and the others when its chain is squashed. */
    public boolean usePreferredAngles;

    public float preferredX;
    public float preferredY;
    public float preferredZ;

    public PbikBoneSettings set(PbikBoneSettings other) {
        rotationStiffness = other.rotationStiffness;
        positionStiffness = other.positionStiffness;
        x = other.x;
        minX = other.minX;
        maxX = other.maxX;
        y = other.y;
        minY = other.minY;
        maxY = other.maxY;
        z = other.z;
        minZ = other.minZ;
        maxZ = other.maxZ;
        usePreferredAngles = other.usePreferredAngles;
        preferredX = other.preferredX;
        preferredY = other.preferredY;
        preferredZ = other.preferredZ;
        return this;
    }

    /** Back to the defaults: free, not stiff, no preferred angles. */
    public PbikBoneSettings reset() {
        rotationStiffness = 0f;
        positionStiffness = 0f;
        x = PbikLimitType.FREE;
        y = PbikLimitType.FREE;
        z = PbikLimitType.FREE;
        minX = maxX = minY = maxY = minZ = maxZ = 0f;
        usePreferredAngles = false;
        preferredX = preferredY = preferredZ = 0f;
        return this;
    }

    /** Whether every axis turns freely. */
    public boolean isFree() {
        return x == PbikLimitType.FREE && y == PbikLimitType.FREE && z == PbikLimitType.FREE;
    }
}
