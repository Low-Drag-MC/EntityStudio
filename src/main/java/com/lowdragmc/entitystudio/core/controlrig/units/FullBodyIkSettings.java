package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.ik.pbik.PbikSolverSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigValueText;
import java.util.Map;

/**
 * Settings for a whole Full Body IK solve.
 *
 * <p>Written as text by its parts that are not the defaults, {@code iterations=40; rootBehavior=PIN_TO_INPUT}.
 *
 * @implNote Unreal's {@code FPBIKSolverSettings} (PBIKSolver.h:148) with its {@code FRootPrePullSettings} as parts of
 *     its own, named {@code prePull...}, and without the deprecated {@code bStartSolveFromInputPose}.
 */
public final class FullBodyIkSettings {

    /** Settings as a value of rig graphs. Declared here, by the class itself, so that it is registered. */
    public static final RigType<FullBodyIkSettings> TYPE = RigType.object(
                    "full_body_ik_settings",
                    FullBodyIkSettings.class,
                    FullBodyIkSettings::new,
                    FullBodyIkSettings::set,
                    FullBodyIkSettings::parse,
                    FullBodyIkSettings::text)
            .comparedBy(FullBodyIkSettings::sameAs);

    /** How many times every constraint is solved. More reaches tangled poses better and costs more. */
    public int iterations = 20;
    /** Iterations of the goals' chains alone, with everything else held still, before the main ones. */
    public int subIterations;
    /** Makes every bone heavier: stiffer joints that need more iterations. */
    public float massMultiplier = 1f;
    /** Whether bones may lengthen to reach their goals, for a cartoon stretch. */
    public boolean allowStretch;

    public FullBodyIkRootBehavior rootBehavior = FullBodyIkRootBehavior.PRE_PULL;
    /** 0 to 1: how much of the turn the goals make together the pre-pull gives the whole body. */
    public float prePullRotationAlpha;
    /** How much of that turn about the rig's x axis is kept. */
    public float prePullRotationAlphaX = 1f;

    public float prePullRotationAlphaY = 1f;
    public float prePullRotationAlphaZ = 1f;
    /** 0 to 1: how much of the move the goals make together the pre-pull gives the whole body. */
    public float prePullPositionAlpha = 1f;
    /** How much of that move along the rig's x axis is kept. */
    public float prePullPositionAlphaX = 1f;

    public float prePullPositionAlphaY = 1f;
    public float prePullPositionAlphaZ = 1f;
    /** 0 to 1: multiplies every goal's pull-chain alpha. */
    public float globalPullChainAlpha = 1f;
    /** The most, in degrees, one constraint turns a bone in one iteration. Lower it if the solve shakes apart. */
    public float maxAngle = 30f;
    /** 1 to 2: pushes each correction further than it asks, to converge sooner at some cost to stability. */
    public float overRelaxation = 1.3f;

    public FullBodyIkSettings iterations(int count) {
        iterations = count;
        return this;
    }

    public FullBodyIkSettings subIterations(int count) {
        subIterations = count;
        return this;
    }

    public FullBodyIkSettings massMultiplier(float multiplier) {
        massMultiplier = multiplier;
        return this;
    }

    public FullBodyIkSettings allowStretch(boolean allow) {
        allowStretch = allow;
        return this;
    }

    public FullBodyIkSettings rootBehavior(FullBodyIkRootBehavior behavior) {
        rootBehavior = behavior;
        return this;
    }

    /** The pre-pull's rotation alpha and how much of it about each of the rig's axes. */
    public FullBodyIkSettings prePullRotation(float alpha, float alphaX, float alphaY, float alphaZ) {
        prePullRotationAlpha = alpha;
        prePullRotationAlphaX = alphaX;
        prePullRotationAlphaY = alphaY;
        prePullRotationAlphaZ = alphaZ;
        return this;
    }

    /** The pre-pull's position alpha and how much of it along each of the rig's axes. */
    public FullBodyIkSettings prePullPosition(float alpha, float alphaX, float alphaY, float alphaZ) {
        prePullPositionAlpha = alpha;
        prePullPositionAlphaX = alphaX;
        prePullPositionAlphaY = alphaY;
        prePullPositionAlphaZ = alphaZ;
        return this;
    }

    public FullBodyIkSettings globalPullChainAlpha(float alpha) {
        globalPullChainAlpha = alpha;
        return this;
    }

    public FullBodyIkSettings maxAngle(float degrees) {
        maxAngle = degrees;
        return this;
    }

    public FullBodyIkSettings overRelaxation(float amount) {
        overRelaxation = amount;
        return this;
    }

    public FullBodyIkSettings set(FullBodyIkSettings other) {
        iterations = other.iterations;
        subIterations = other.subIterations;
        massMultiplier = other.massMultiplier;
        allowStretch = other.allowStretch;
        rootBehavior = other.rootBehavior;
        prePullRotationAlpha = other.prePullRotationAlpha;
        prePullRotationAlphaX = other.prePullRotationAlphaX;
        prePullRotationAlphaY = other.prePullRotationAlphaY;
        prePullRotationAlphaZ = other.prePullRotationAlphaZ;
        prePullPositionAlpha = other.prePullPositionAlpha;
        prePullPositionAlphaX = other.prePullPositionAlphaX;
        prePullPositionAlphaY = other.prePullPositionAlphaY;
        prePullPositionAlphaZ = other.prePullPositionAlphaZ;
        globalPullChainAlpha = other.globalPullChainAlpha;
        maxAngle = other.maxAngle;
        overRelaxation = other.overRelaxation;
        return this;
    }

    /** Every part the same, a number the same as another when they are equal, nothing and minus nothing included. */
    public boolean sameAs(FullBodyIkSettings other) {
        return iterations == other.iterations
                && subIterations == other.subIterations
                && massMultiplier == other.massMultiplier
                && allowStretch == other.allowStretch
                && rootBehavior == other.rootBehavior
                && prePullRotationAlpha == other.prePullRotationAlpha
                && prePullRotationAlphaX == other.prePullRotationAlphaX
                && prePullRotationAlphaY == other.prePullRotationAlphaY
                && prePullRotationAlphaZ == other.prePullRotationAlphaZ
                && prePullPositionAlpha == other.prePullPositionAlpha
                && prePullPositionAlphaX == other.prePullPositionAlphaX
                && prePullPositionAlphaY == other.prePullPositionAlphaY
                && prePullPositionAlphaZ == other.prePullPositionAlphaZ
                && globalPullChainAlpha == other.globalPullChainAlpha
                && maxAngle == other.maxAngle
                && overRelaxation == other.overRelaxation;
    }

    void copyTo(PbikSolverSettings settings) {
        settings.iterations = iterations;
        settings.subIterations = subIterations;
        settings.massMultiplier = massMultiplier;
        settings.allowStretch = allowStretch;
        settings.rootBehavior = rootBehavior.solverType();
        settings.prePullRotationAlpha = prePullRotationAlpha;
        settings.prePullRotationAlphaX = prePullRotationAlphaX;
        settings.prePullRotationAlphaY = prePullRotationAlphaY;
        settings.prePullRotationAlphaZ = prePullRotationAlphaZ;
        settings.prePullPositionAlpha = prePullPositionAlpha;
        settings.prePullPositionAlphaX = prePullPositionAlphaX;
        settings.prePullPositionAlphaY = prePullPositionAlphaY;
        settings.prePullPositionAlphaZ = prePullPositionAlphaZ;
        settings.globalPullChainAlpha = globalPullChainAlpha;
        settings.maxAngle = maxAngle;
        settings.overRelaxation = overRelaxation;
    }

    static String text(FullBodyIkSettings s) {
        RigValueText.Fields out = new RigValueText.Fields();
        if (s.iterations != 20) {
            out.add("iterations", Integer.toString(s.iterations));
        }
        if (s.subIterations != 0) {
            out.add("subIterations", Integer.toString(s.subIterations));
        }
        FullBodyIkEffector.number(out, "massMultiplier", s.massMultiplier, 1f);
        if (s.allowStretch) {
            out.add("allowStretch", "true");
        }
        if (s.rootBehavior != FullBodyIkRootBehavior.PRE_PULL) {
            out.add("rootBehavior", s.rootBehavior.name());
        }
        FullBodyIkEffector.number(out, "prePullRotationAlpha", s.prePullRotationAlpha, 0f);
        FullBodyIkEffector.number(out, "prePullRotationAlphaX", s.prePullRotationAlphaX, 1f);
        FullBodyIkEffector.number(out, "prePullRotationAlphaY", s.prePullRotationAlphaY, 1f);
        FullBodyIkEffector.number(out, "prePullRotationAlphaZ", s.prePullRotationAlphaZ, 1f);
        FullBodyIkEffector.number(out, "prePullPositionAlpha", s.prePullPositionAlpha, 1f);
        FullBodyIkEffector.number(out, "prePullPositionAlphaX", s.prePullPositionAlphaX, 1f);
        FullBodyIkEffector.number(out, "prePullPositionAlphaY", s.prePullPositionAlphaY, 1f);
        FullBodyIkEffector.number(out, "prePullPositionAlphaZ", s.prePullPositionAlphaZ, 1f);
        FullBodyIkEffector.number(out, "globalPullChainAlpha", s.globalPullChainAlpha, 1f);
        FullBodyIkEffector.number(out, "maxAngle", s.maxAngle, 30f);
        FullBodyIkEffector.number(out, "overRelaxation", s.overRelaxation, 1.3f);
        return out.toString();
    }

    static FullBodyIkSettings parse(String text) {
        FullBodyIkSettings s = new FullBodyIkSettings();
        for (Map.Entry<String, String> field : RigValueText.readFields(text).entrySet()) {
            String value = field.getValue();
            switch (field.getKey()) {
                case "iterations" -> s.iterations = RigType.INT.parse(value);
                case "subIterations" -> s.subIterations = RigType.INT.parse(value);
                case "massMultiplier" -> s.massMultiplier = RigType.FLOAT.parse(value);
                case "allowStretch" -> s.allowStretch = RigType.BOOL.parse(value);
                case "rootBehavior" -> s.rootBehavior = FullBodyIkRootBehavior.valueOf(value.trim());
                case "prePullRotationAlpha" -> s.prePullRotationAlpha = RigType.FLOAT.parse(value);
                case "prePullRotationAlphaX" -> s.prePullRotationAlphaX = RigType.FLOAT.parse(value);
                case "prePullRotationAlphaY" -> s.prePullRotationAlphaY = RigType.FLOAT.parse(value);
                case "prePullRotationAlphaZ" -> s.prePullRotationAlphaZ = RigType.FLOAT.parse(value);
                case "prePullPositionAlpha" -> s.prePullPositionAlpha = RigType.FLOAT.parse(value);
                case "prePullPositionAlphaX" -> s.prePullPositionAlphaX = RigType.FLOAT.parse(value);
                case "prePullPositionAlphaY" -> s.prePullPositionAlphaY = RigType.FLOAT.parse(value);
                case "prePullPositionAlphaZ" -> s.prePullPositionAlphaZ = RigType.FLOAT.parse(value);
                case "globalPullChainAlpha" -> s.globalPullChainAlpha = RigType.FLOAT.parse(value);
                case "maxAngle" -> s.maxAngle = RigType.FLOAT.parse(value);
                case "overRelaxation" -> s.overRelaxation = RigType.FLOAT.parse(value);
                default -> throw new IllegalArgumentException("the settings have no " + field.getKey());
            }
        }
        return s;
    }

    @Override
    public String toString() {
        return text(this);
    }
}
