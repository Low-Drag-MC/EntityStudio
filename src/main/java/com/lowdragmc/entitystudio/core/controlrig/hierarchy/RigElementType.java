package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * What an element of a {@link RigHierarchy} is.
 *
 * <p>A bone is one of the skeleton's joints (or one the rig added); a null is an empty frame to parent things under
 * and to switch spaces with; a control is what an animator or a script moves; a curve is one named number; a
 * reference takes its transform from outside the rig (the world, for the built-in world space); a socket is a named
 * attachment frame under one parent; a connector is a slot a module is plugged in by, and has no transform.
 *
 * @implNote Unreal's {@code ERigElementType}. Its {@code Physics} member is hidden and unused there and has no
 *     counterpart here.
 */
public enum RigElementType {
    BONE("Bone", true),
    NULL("Null", true),
    CONTROL("Control", true),
    CURVE("Curve", false),
    REFERENCE("Reference", true),
    CONNECTOR("Connector", false),
    SOCKET("Socket", true);

    private static final RigElementType[] VALUES = values();

    /** Every type, as a mask for the calls that filter by one. */
    public static final int ALL = (1 << VALUES.length) - 1;
    /** The types that have a transform. */
    public static final int TRANSFORMS = BONE.mask | NULL.mask | CONTROL.mask | REFERENCE.mask | SOCKET.mask;

    private final String label;
    private final boolean transform;
    public final int mask;

    RigElementType(String label, boolean transform) {
        this.label = label;
        this.transform = transform;
        this.mask = 1 << ordinal();
    }

    /** The name a key is written with: {@code Bone(spine)}. */
    public String label() {
        return label;
    }

    public boolean hasTransform() {
        return transform;
    }

    public boolean in(int mask) {
        return (mask & this.mask) != 0;
    }

    public static int count() {
        return VALUES.length;
    }

    public static RigElementType of(int ordinal) {
        return VALUES[ordinal];
    }

    /** By the name a key is written with, or null. */
    public static RigElementType byLabel(String label) {
        for (RigElementType type : VALUES) {
            if (type.label.equals(label)) {
                return type;
            }
        }
        return null;
    }
}
