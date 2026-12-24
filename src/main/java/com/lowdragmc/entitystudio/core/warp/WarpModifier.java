package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A modifier that warps toward a named target — Unreal's {@code URootMotionModifier_Warp}: the target lookup, the warp
 * point, the re-anchoring when the target moves, and the rotation half of the warp, which every warp shares. The
 * translation half is the subclass's ({@link SkewWarpModifier}).
 *
 * <p>Every field is one of Unreal's, by the same name where the language allows it; the two that differ are
 * {@link #ignoreVertical} ({@code bIgnoreZAxis}: our up is {@code Y}) and the absence of {@code bWarpToFeetLocation},
 * because a Minecraft entity's position is its feet.
 */
public abstract class WarpModifier extends RootMotionModifier {

    /** Which {@link WarpTarget} on the body this window lands on — {@code WarpTargetName}. */
    public final String warpTargetName;

    public final WarpPointProvider warpPointProvider;
    /** The warp point for {@link WarpPointProvider#STATIC}, model space — {@code WarpPointAnimTransform}. */
    public final Vector3f warpPointPosition;
    /** Its facing, degrees about {@code +Y} in the model's sense. */
    public final float warpPointYawDeg;
    /** The bone for {@link WarpPointProvider#BONE} — {@code WarpPointAnimBoneName}. */
    public final String warpPointBone;

    public final boolean warpTranslation;
    /** {@code bIgnoreZAxis}: the vertical stays the animation's; the target's height is ignored. */
    public final boolean ignoreVertical;
    /** How a window with no translation of its own adds it — {@code AddTranslationEasingFunc}. */
    public final AlphaBlendOption addTranslationEasing;

    @Nullable
    public final RichCurve addTranslationCurve;

    public final boolean warpRotation;
    public final WarpRotationType rotationType;
    public final WarpRotationMethod rotationMethod;
    /** Arrive when the animation ends rather than when the window does — {@code bSubtractRemainingRootMotion}. */
    public final boolean subtractRemainingRootMotion;
    /** Degrees added to the target facing — {@code AdditionalRotationOffset}'s yaw. */
    public final float additionalRotationOffset;
    /** Reach the facing in this fraction of the window — {@code WarpRotationTimeMultiplier}. */
    public final float warpRotationTimeMultiplier;
    /** Degrees per second for the rate-limited methods — {@code WarpMaxRotationRate}. */
    public final float warpMaxRotationRate;

    protected WarpModifier(Builder<?> b) {
        this.warpTargetName = b.warpTargetName == null ? "" : b.warpTargetName;
        this.warpPointProvider = b.warpPointProvider;
        this.warpPointPosition = new Vector3f(b.warpPointPosition);
        this.warpPointYawDeg = b.warpPointYawDeg;
        this.warpPointBone = b.warpPointBone == null ? "" : b.warpPointBone;
        this.warpTranslation = b.warpTranslation;
        this.ignoreVertical = b.ignoreVertical;
        this.addTranslationEasing = b.addTranslationEasing;
        this.addTranslationCurve = b.addTranslationCurve;
        this.warpRotation = b.warpRotation;
        this.rotationType = b.rotationType;
        this.rotationMethod = b.rotationMethod;
        this.subtractRemainingRootMotion = b.subtractRemainingRootMotion;
        this.additionalRotationOffset = b.additionalRotationOffset;
        this.warpRotationTimeMultiplier = b.warpRotationTimeMultiplier;
        this.warpMaxRotationRate = b.warpMaxRotationRate;
    }

    /** The shared settings, with Unreal's defaults. */
    @SuppressWarnings("unchecked")
    public abstract static class Builder<B extends Builder<B>> {
        String warpTargetName = "";
        WarpPointProvider warpPointProvider = WarpPointProvider.NONE;
        final Vector3f warpPointPosition = new Vector3f();
        float warpPointYawDeg;
        String warpPointBone = "";
        boolean warpTranslation = true;
        boolean ignoreVertical = true;
        AlphaBlendOption addTranslationEasing = AlphaBlendOption.DEFAULT;

        @Nullable
        RichCurve addTranslationCurve;

        boolean warpRotation = true;
        WarpRotationType rotationType = WarpRotationType.DEFAULT;
        WarpRotationMethod rotationMethod = WarpRotationMethod.SLERP;
        boolean subtractRemainingRootMotion;
        float additionalRotationOffset;
        float warpRotationTimeMultiplier = 1f;
        float warpMaxRotationRate;

        public B warpTargetName(String name) {
            this.warpTargetName = name;
            return (B) this;
        }

        public B warpPoint(WarpPointProvider provider) {
            this.warpPointProvider = provider == null ? WarpPointProvider.NONE : provider;
            return (B) this;
        }

        public B staticWarpPoint(float x, float y, float z, float yawDeg) {
            this.warpPointProvider = WarpPointProvider.STATIC;
            this.warpPointPosition.set(x, y, z);
            this.warpPointYawDeg = yawDeg;
            return (B) this;
        }

        public B boneWarpPoint(String bone) {
            this.warpPointProvider = WarpPointProvider.BONE;
            this.warpPointBone = bone;
            return (B) this;
        }

        public B warpTranslation(boolean on) {
            this.warpTranslation = on;
            return (B) this;
        }

        public B ignoreVertical(boolean on) {
            this.ignoreVertical = on;
            return (B) this;
        }

        public B addTranslationEasing(AlphaBlendOption easing, @Nullable RichCurve curve) {
            this.addTranslationEasing = easing == null ? AlphaBlendOption.DEFAULT : easing;
            this.addTranslationCurve = curve;
            return (B) this;
        }

        public B warpRotation(boolean on) {
            this.warpRotation = on;
            return (B) this;
        }

        public B rotationType(WarpRotationType type) {
            this.rotationType = type == null ? WarpRotationType.DEFAULT : type;
            return (B) this;
        }

        public B rotationMethod(WarpRotationMethod method) {
            this.rotationMethod = method == null ? WarpRotationMethod.SLERP : method;
            return (B) this;
        }

        public B subtractRemainingRootMotion(boolean on) {
            this.subtractRemainingRootMotion = on;
            return (B) this;
        }

        public B additionalRotationOffset(float degrees) {
            this.additionalRotationOffset = degrees;
            return (B) this;
        }

        public B warpRotationTimeMultiplier(float multiplier) {
            this.warpRotationTimeMultiplier = multiplier;
            return (B) this;
        }

        public B warpMaxRotationRate(float degreesPerSecond) {
            this.warpMaxRotationRate = degreesPerSecond;
            return (B) this;
        }
    }

    // ---- the state machine half ----

    /**
     * {@code TotalRootMotionWithinWindow} and, when asked for, {@code RootMotionRemainingAfterNotify} (Unreal fills
     * them in {@code OnStateChanged}).
     */
    @Override
    public void prepare(WarpContext ctx, State state) {
        WarpWindow window = ctx.window;
        ctx.extract(window.start(), window.end(), state.totalWithinWindow);
        if (subtractRemainingRootMotion) {
            ctx.extract(window.end(), ctx.montageLength, state.remainingAfterNotify);
        } else {
            Arrays.fill(state.remainingAfterNotify, 0f);
        }
        state.derivedReady = true;
    }

    /**
     * {@code URootMotionModifier_Warp::Update}: find the target or go quiet, take its pause bits, put the warp point's
     * offset on it, and re-anchor when what came out differs from last time.
     */
    @Override
    public void update(WarpContext ctx, State state) {
        if (state.phase == Phase.DISABLED) {
            return;
        }
        WarpTarget target = ctx.targets.find(warpTargetName);
        if (target == null) {
            state.phase = Phase.DISABLED;
            WarnOnce.warn(
                    "warp-no-target:" + ctx.window.source() + ":" + warpTargetName,
                    "a warp window on '{}' asks for a warp target named '{}' that the body does not have; "
                            + "the animation plays as authored",
                    ctx.window.source(),
                    warpTargetName);
            return;
        }
        if (!target.isResolved()) {
            // what it follows has not been found on this side: until it is, as authored, not off to the level's origin
            state.warpingPaused = true;
            state.rootMotionPaused = false;
            WarnOnce.warn(
                    "warp-target-unread:" + ctx.window.source() + ":" + warpTargetName,
                    "a warp window on '{}' follows an entity by the warp target '{}' that is not here; "
                            + "the animation plays as authored until it is",
                    ctx.window.source(),
                    warpTargetName);
            return;
        }
        state.warpingPaused = target.warpingPaused();
        state.rootMotionPaused = target.rootMotionPaused();

        double tx = target.x();
        double ty = target.y();
        double tz = target.z();
        float tyaw = target.yaw();
        if (warpPointProvider != WarpPointProvider.NONE) {
            if (!state.warpPointResolved) {
                state.warpPointResolved = true;
                resolveWarpPoint(ctx, state);
            }
            if (state.hasWarpPointOffset) {
                // the warp point goes to the target; the root goes where it sits relative to it
                // in the animation — CachedOffsetFromWarpPoint * WarpPointTransformGame
                Vector3f offset = WarpMath.modelToWorld(state.warpPointOffset, tyaw, ctx.modelScale, ctx.v1);
                tx += offset.x;
                ty += offset.y;
                tz += offset.z;
                tyaw = WarpMath.wrapDeg(tyaw + WarpMath.modelYawToBodyDeg(state.warpPointOffsetYaw));
            }
        }
        boolean changed = !state.hasCachedTarget
                || Math.abs(state.cachedTarget.x - tx) > 1e-4
                || Math.abs(state.cachedTarget.y - ty) > 1e-4
                || Math.abs(state.cachedTarget.z - tz) > 1e-4
                || Math.abs(WarpMath.deltaAngleDeg(state.cachedTargetYaw, tyaw)) > 1e-3f;
        if (changed) {
            state.hasCachedTarget = true;
            state.cachedTarget.set(tx, ty, tz);
            state.cachedTargetYaw = tyaw;
            onTargetTransformChanged(ctx, state);
        }
    }

    /**
     * {@code OnTargetTransformChanged}: the added-translation path lerps from here on, not from where the window
     * began.
     */
    protected void onTargetTransformChanged(WarpContext ctx, State state) {
        state.actualStartTime = ctx.from;
        state.start.set(ctx.body);
        state.startYaw = ctx.bodyYaw;
    }

    /**
     * {@code CalculateRootTransformRelativeToWarpPointAtTime}, at the end of the window: the root in the warp point's
     * frame.
     */
    private void resolveWarpPoint(WarpContext ctx, State state) {
        float[] out = ctx.scratch;
        boolean found;
        if (warpPointProvider == WarpPointProvider.BONE) {
            found = ctx.warpPoints.rootRelativeToBone(warpPointBone, ctx.window.end(), out);
        } else {
            found = ctx.warpPoints.rootAt(ctx.window.end(), out);
            if (found) {
                // root relative to the typed point: rotate the difference into the point's frame
                float pointYaw = (float) Math.toRadians(warpPointYawDeg);
                Vector3f rel = ctx.v1
                        .set(out[0], out[1], out[2])
                        .sub(warpPointPosition)
                        .rotateY(-pointYaw);
                out[0] = rel.x;
                out[1] = rel.y;
                out[2] = rel.z;
                out[3] = out[3] - pointYaw;
            }
        }
        if (!found) {
            WarnOnce.warn(
                    "warp-point:" + ctx.window.source() + ":" + warpPointProvider + ":" + warpPointBone,
                    "a warp window on '{}' names a {} warp point ('{}') the animation cannot answer; "
                            + "the root itself is used",
                    ctx.window.source(),
                    warpPointProvider,
                    warpPointBone);
            state.hasWarpPointOffset = false;
            return;
        }
        state.hasWarpPointOffset = true;
        state.warpPointOffset.set(out[0], out[1], out[2]);
        state.warpPointOffsetYaw = out[3];
    }

    // ---- the rotation half ----

    /** {@code GetTargetRotation}, body yaw degrees. */
    public float targetRotation(WarpContext ctx, State state) {
        float base = rotationType == WarpRotationType.FACING
                ? WarpMath.facingYaw(
                        (float) (state.cachedTarget.x - ctx.body.x), (float) (state.cachedTarget.z - ctx.body.z))
                : state.cachedTargetYaw;
        return WarpMath.wrapDeg(base + additionalRotationOffset);
    }

    /**
     * {@code URootMotionModifier_Warp::WarpRotation} on yaw: this tick's turn, body degrees, given the animation's own
     * turn this tick and its turn to the end of the window.
     *
     * <p>Transcribed term for term, including the one that reads oddly: for the rate-limited methods Unreal sets the
     * frame's rotation to an absolute {@code ±MaxAngle} about up ({@code RootMotionModifier.cpp:611-614}) rather than
     * to {@code total ± MaxAngle}, and takes the delta from the animation's total after that. With no turn in the
     * animation — every clip today — the two are the same constant rate, and where they differ Unreal's is what the
     * author tuned against.
     */
    public float warpRotation(WarpContext ctx, State state, float deltaYawDeg, float totalYawDeg) {
        if (state.rootMotionPaused) {
            return 0f;
        }
        if (state.warpingPaused) {
            return deltaYawDeg;
        }
        float current = ctx.bodyYaw;
        float remaining = WarpMath.modelYawToBodyDeg(state.remainingAfterNotify[3]);
        // Current⁻¹ * (Target * Remaining⁻¹): where the body has to end up, relative to now
        float targetRel = WarpMath.wrapDeg(targetRotation(ctx, state) - remaining - current);
        if (rotationMethod == WarpRotationMethod.SCALE) {
            float yawDiff = WarpMath.deltaAngleDeg(totalYawDeg, targetRel);
            float scale = Math.abs(totalYawDeg) < 1e-4f ? 0f : (totalYawDeg + yawDiff) / totalYawDeg;
            float max = Math.abs(warpMaxRotationRate * ctx.dt);
            return Math.max(-max, Math.min(max, deltaYawDeg * scale));
        }
        float timeRemaining = ctx.windowRemaining() * warpRotationTimeMultiplier;
        float adjustedDt = ctx.dt * ctx.playRate;
        float alpha = timeRemaining <= 0f ? 1f : Math.max(0f, Math.min(1f, adjustedDt / timeRemaining));
        float targetThisFrame = totalYawDeg + WarpMath.deltaAngleDeg(totalYawDeg, targetRel) * alpha;
        if (rotationMethod != WarpRotationMethod.SLERP) {
            float angleDeltaThisFrame = Math.abs(WarpMath.deltaAngleDeg(totalYawDeg, targetThisFrame));
            float maxAngle = Math.abs(adjustedDt * warpMaxRotationRate);
            float totalAngle = Math.abs(WarpMath.deltaAngleDeg(totalYawDeg, targetRel));
            if (rotationMethod == WarpRotationMethod.CONSTANT_RATE && totalAngle <= maxAngle) {
                targetThisFrame = targetRel;
            } else if (angleDeltaThisFrame > maxAngle || rotationMethod == WarpRotationMethod.CONSTANT_RATE) {
                float sign = Math.signum(WarpMath.deltaAngleDeg(totalYawDeg, targetRel));
                targetThisFrame = sign * maxAngle;
            }
        }
        float deltaOut = WarpMath.deltaAngleDeg(totalYawDeg, targetThisFrame);
        return WarpMath.wrapDeg(deltaOut + deltaYawDeg);
    }
}
