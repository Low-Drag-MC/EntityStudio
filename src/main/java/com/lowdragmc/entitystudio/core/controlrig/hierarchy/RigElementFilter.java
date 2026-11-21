package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * Which elements a search is for: those of one type, or every one.
 *
 * @implNote Unreal's {@code ERigElementType} as the pin of a search has it, where {@code All} is one of the choices.
 */
public enum RigElementFilter {
    ALL(RigElementType.ALL),
    BONE(RigElementType.BONE.mask),
    NULL(RigElementType.NULL.mask),
    CONTROL(RigElementType.CONTROL.mask),
    CURVE(RigElementType.CURVE.mask),
    REFERENCE(RigElementType.REFERENCE.mask),
    CONNECTOR(RigElementType.CONNECTOR.mask),
    SOCKET(RigElementType.SOCKET.mask);

    /** The types let through, as {@link RigElementType#mask}s. */
    public final int mask;

    RigElementFilter(int mask) {
        this.mask = mask;
    }

    public boolean accepts(RigElementType type) {
        return type.in(mask);
    }
}
