package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.ik.CcdIk;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a CCDIK node is told besides its two bones and its effector pin — Unreal's
 * {@code FAnimNode_CCDIK} ({@code AnimNode_CCDIK.h}), under Unreal's names.
 */
public final class CcdIkSettings {

    // ---- Effector ----

    /** Unreal's {@code EffectorLocationSpace}: the frame the effector pin is in. */
    @Configurable(name = "es.ccdik.effector_location_space", tips = "es.ccdik.effector_location_space.tips")
    public BoneControlSpace effectorLocationSpace = BoneControlSpace.ComponentSpace;

    /** Unreal's {@code EffectorTarget}: the bone the effector is relative to, for the two bone spaces. */
    @Configurable(name = "es.ccdik.effector_target", tips = "es.ccdik.effector_target.tips")
    public BoneName effectorTarget = BoneName.EMPTY;

    // ---- Solver ----

    /** Unreal's {@code Precision}: how near the goal counts as solved, in blocks. Must be above zero. */
    @Configurable(name = "es.ccdik.precision", tips = "es.ccdik.precision.tips")
    @ConfigNumber(
            range = {0.0001, 1},
            wheel = 0.001)
    public float precision = 0.01f;

    /** Unreal's {@code MaxIterations}: the ceiling on the solve's cost, per frame, per chain. */
    @Configurable(name = "es.ccdik.max_iterations", tips = "es.ccdik.max_iterations.tips")
    @ConfigNumber(range = {1, 100})
    public int maxIterations = 10;

    /**
     * Unreal's {@code bStartFromTail}: sweep from the joint nearest the tip down to the root, or
     * the other way. On (Unreal's default) the end of the chain does most of the reaching.
     */
    @Configurable(name = "es.ccdik.start_from_tail", tips = "es.ccdik.start_from_tail.tips")
    public boolean startFromTail = true;

    /**
     * Unreal's {@code bEnableRotationLimit}: whether {@link #rotationLimits} <b>accumulates</b>.
     *
     * <p>⚠️ Off does <b>not</b> mean "no limit". The per-joint angle clamps every single step
     * either way; this only decides whether a joint's running total over the whole solve is tracked
     * and then refused. Unreal reads it exactly this way, and the array is its step size.
     */
    @Configurable(name = "es.ccdik.enable_rotation_limit", tips = "es.ccdik.enable_rotation_limit.tips")
    public boolean enableRotationLimit = false;

    /**
     * Unreal's {@code RotationLimitPerJoints}, in degrees, root first, comma separated.
     *
     * <p>Unreal keeps an array sized to the chain and shown as a fixed-size list; a chain's length
     * is only known once the bones resolve, so this is the same list as text — the same shape every
     * other per-row setting on this line takes. <b>A joint past the end of the list gets Unreal's
     * default of 30°</b>, so leaving it blank is leaving every joint at 30.
     */
    @Configurable(name = "es.ccdik.rotation_limits", tips = "es.ccdik.rotation_limits.tips")
    public String rotationLimits = "";

    /** The list as degrees per joint, or {@code null} when it is blank (every joint at the default). */
    public float[] parsedRotationLimits() {
        String text = rotationLimits == null ? "" : rotationLimits.trim();
        if (text.isEmpty()) {
            return null;
        }
        String[] parts = text.split(",");
        float[] limits = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                limits[i] = Float.parseFloat(parts[i].trim());
            } catch (NumberFormatException notANumber) {
                // a typo in one entry must not freeze the joint it lands on, nor throw on a worker
                limits[i] = CcdIk.DEFAULT_ROTATION_LIMIT_DEGREES;
            }
        }
        return limits;
    }
}
