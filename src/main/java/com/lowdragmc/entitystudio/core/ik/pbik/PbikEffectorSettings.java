package com.lowdragmc.entitystudio.core.ik.pbik;

/**
 * How one goal pulls on its bone.
 *
 * @implNote Unreal's {@code PBIK::FEffectorSettings}.
 */
public final class PbikEffectorSettings {

    /** 0 to 1: from the bone's place in the pose coming in (0) to the goal's (1). */
    public float positionAlpha = 1f;
    /** 0 to 1: from the bone's rotation in the pose coming in (0) to the goal's (1). */
    public float rotationAlpha = 1f;
    /**
     * 0 to 1: how hard the goal pulls. At 0 it does not pull at all, but the bones between it and the root still
     * resist being moved by other goals a little.
     */
    public float strengthAlpha = 1f;
    /**
     * How many bones up from this one its chain is. 0 has the chain end at the nearest bone that branches or has a
     * goal of its own. The chain is what preferred angles, pulling the chain along and the sub-iterations work on.
     */
    public int chainDepth;
    /** 0 to 1: how much the chain is turned and moved as a whole towards the goal before the solve. */
    public float pullChainAlpha = 1f;
    /** 0 to 1: how much the bone takes on the goal's rotation (1) rather than keeping its own (0). */
    public float pinRotation = 1f;

    public PbikEffectorSettings set(PbikEffectorSettings other) {
        positionAlpha = other.positionAlpha;
        rotationAlpha = other.rotationAlpha;
        strengthAlpha = other.strengthAlpha;
        chainDepth = other.chainDepth;
        pullChainAlpha = other.pullChainAlpha;
        pinRotation = other.pinRotation;
        return this;
    }
}
