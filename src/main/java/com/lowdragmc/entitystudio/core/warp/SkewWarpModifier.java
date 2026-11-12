package com.lowdragmc.entitystudio.core.warp;

import org.joml.Vector3f;

/**
 * The default warp — Unreal's {@code URootMotionModifier_SkewWarp}
 * ({@code RootMotionModifier_SkewWarp.cpp:31-274}).
 *
 * <p>Two ways of reaching the target, chosen by whether the window has any translation of its own:
 * <ul>
 *   <li><b>The animation moves</b>: each tick's travel is put into a frame whose first axis points
 *       where the animation would end up, then <i>scaled</i> along it so the end lands on the
 *       target's distance and <i>sheared</i> sideways and vertically so it lands on the target's
 *       direction ({@link #warpTranslation}). The animation's own timing and shape survive; only
 *       where it ends changes. Re-solved every tick from where the body actually is, so a body
 *       that was pushed still arrives.</li>
 *   <li><b>The animation stands still</b>: a translation is <i>added</i>, eased over the window
 *       from where the body was when the window opened to the target.</li>
 * </ul>
 *
 * <p>{@link #maxSpeedClampRatio} bounds the first: a target ten times further than the lunge
 * would make the body ten times faster, and a project can say how much faster than the
 * animation is still believable.
 */
public final class SkewWarpModifier extends WarpModifier {

    /** Unreal's threshold on the window's total, "larger than KINDA_SMALL_NUMBER" ({@code :186}). */
    public static final float ROOT_MOTION_THRESHOLD = 2e-4f;

    /**
     * How much faster than the animation the warped body may move; 0 is unclamped —
     * {@code MaxSpeedClampRatio} ({@code RootMotionModifier_SkewWarp.h:48-55}).
     */
    public final float maxSpeedClampRatio;

    private SkewWarpModifier(Builder b) {
        super(b);
        this.maxSpeedClampRatio = Math.max(0f, b.maxSpeedClampRatio);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder extends WarpModifier.Builder<Builder> {
        float maxSpeedClampRatio;

        public Builder maxSpeedClampRatio(float ratio) {
            this.maxSpeedClampRatio = ratio;
            return this;
        }

        public SkewWarpModifier build() {
            return new SkewWarpModifier(this);
        }
    }

    @Override
    public String kind() {
        return "skew warp";
    }

    /** {@code ProcessRootMotion} ({@code RootMotionModifier_SkewWarp.cpp:137-274}). */
    @Override
    public void process(WarpContext ctx, State state, float[] delta) {
        WarpWindow window = ctx.window;
        float[] total = ctx.scratch;
        float[] inWindow = ctx.scratch2;
        float[] extra = ctx.scratch3;
        ctx.extract(ctx.from, window.end(), total);
        ctx.extract(ctx.from, Math.min(ctx.to, window.end()), inWindow);
        if (ctx.to > window.end()) {
            ctx.extract(window.end(), ctx.to, extra);
        } else {
            extra[0] = extra[1] = extra[2] = extra[3] = 0f;
        }

        if (warpTranslation) {
            if (state.rootMotionPaused) {
                delta[0] = delta[1] = delta[2] = 0f;
            } else if (!state.warpingPaused) {
                warpTranslation(ctx, state, total, inWindow, extra, delta);
            }
        }

        if (warpRotation) {
            float deltaYaw = WarpMath.modelYawToBodyDeg(inWindow[3]);
            float totalYaw = WarpMath.modelYawToBodyDeg(total[3]);
            float extraYaw = WarpMath.modelYawToBodyDeg(extra[3]);
            ctx.yawDeltaDeg = WarpMath.wrapDeg(extraYaw + warpRotation(ctx, state, deltaYaw, totalYaw));
        }
    }

    private void warpTranslation(
            WarpContext ctx, State state, float[] total, float[] inWindow, float[] extra, float[] delta) {
        // the target relative to the body: the one place the world's doubles become a float
        Vector3f toTarget = ctx.fromBody(state.cachedTarget.x, state.cachedTarget.y, state.cachedTarget.z, ctx.v1);
        if (ignoreVertical) {
            toTarget.y = 0f;
        }
        if (!WarpMath.nearlyZero(
                state.totalWithinWindow[0],
                state.totalWithinWindow[1],
                state.totalWithinWindow[2],
                ROOT_MOTION_THRESHOLD)) {
            // the animation moves: warp what it does this tick
            if (WarpMath.nearlyZero(inWindow[0], inWindow[1], inWindow[2], ROOT_MOTION_THRESHOLD)) {
                return; // a tick with nothing to warp keeps what was extracted
            }
            // the target into the animation's space, then less what the animation will still do
            // after the window when it is meant to arrive at the animation's end
            Vector3f targetModel = WarpMath.worldToModel(toTarget, ctx.bodyYaw, ctx.modelScale, ctx.v3);
            targetModel.sub(
                    state.remainingAfterNotify[0], state.remainingAfterNotify[1], state.remainingAfterNotify[2]);
            if (ignoreVertical) {
                targetModel.y = 0f;
            }
            Vector3f warped = warpTranslation(
                    new Vector3f(inWindow[0], inWindow[1], inWindow[2]),
                    new Vector3f(total[0], total[1], total[2]),
                    targetModel,
                    new Vector3f());
            warped.add(extra[0], extra[1], extra[2]);
            if (maxSpeedClampRatio > 0f) {
                clampToAnimationSpeed(warped, inWindow);
            }
            delta[0] = warped.x;
            delta[1] = warped.y;
            delta[2] = warped.z;
            return;
        }
        // the animation stands still: add the travel, eased from where the window opened
        if (toTarget.lengthSquared() < 1e-8f) {
            delta[0] = delta[1] = delta[2] = 0f;
            return;
        }
        float span = ctx.window.end() - state.actualStartTime;
        float alpha = span <= 0f ? 1f : Math.max(0f, Math.min(1f, (ctx.to - state.actualStartTime) / span));
        alpha = addTranslationEasing.apply(alpha, addTranslationCurve);
        // everything relative to the body: where the window opened, and where the lerp says to be
        Vector3f startRel = ctx.fromBody(state.start.x, state.start.y, state.start.z, ctx.v2);
        if (ignoreVertical) {
            startRel.y = 0f;
        }
        Vector3f next = ctx.v3.set(startRel).lerp(toTarget, alpha);
        float length = next.length();
        // the step is toward the target from where the body IS, at the length the lerp asked for
        Vector3f stepWorld = new Vector3f(toTarget).normalize().mul(length);
        Vector3f stepModel = WarpMath.worldToModel(stepWorld, ctx.bodyYaw, ctx.modelScale, new Vector3f());
        delta[0] = stepModel.x + extra[0];
        delta[1] = stepModel.y + extra[1];
        delta[2] = stepModel.z + extra[2];
    }

    /** {@code GetClampedToMaxSize2D} / {@code GetClampedToMaxSize} against the animation's own speed times the ratio. */
    private void clampToAnimationSpeed(Vector3f warped, float[] inWindow) {
        if (ignoreVertical) {
            float animation = (float) Math.sqrt(inWindow[0] * inWindow[0] + inWindow[2] * inWindow[2]);
            float max = animation * maxSpeedClampRatio;
            float horizontal = (float) Math.sqrt(warped.x * warped.x + warped.z * warped.z);
            if (horizontal > max && horizontal > 0f) {
                float scale = max / horizontal;
                warped.x *= scale;
                warped.z *= scale;
            }
        } else {
            float max =
                    (float) Math.sqrt(inWindow[0] * inWindow[0] + inWindow[1] * inWindow[1] + inWindow[2] * inWindow[2])
                            * maxSpeedClampRatio;
            float length = warped.length();
            if (length > max && length > 0f) {
                warped.mul(max / length);
            }
        }
    }

    /**
     * {@code URootMotionModifier_SkewWarp::WarpTranslation} ({@code RootMotionModifier_SkewWarp.cpp:31-135}),
     * with the frame built from vectors rather than from a rotation matrix so that it is the same
     * arithmetic in a {@code Y}-up world.
     *
     * <p>Everything goes into a frame whose first axis is where the animation ends up
     * ({@code total}). In it the target is {@code (x, y, z)} and the animation's end is
     * {@code (|total|, 0, 0)}, so landing on the target is a scale of {@code x / |total|} along
     * the first axis, a shear of the first axis toward the second by {@code y / x} and toward the
     * third by {@code z / x}. That matrix is applied to this tick's {@code delta} and the result
     * put back. When the target is exactly beside the animation's line ({@code x = 0}) there is
     * nothing to scale, and the tick's travel is pointed straight at the target instead, scaled
     * by how much further it is.
     *
     * <p>Applied to the whole of {@code total} at once it gives exactly {@code target}; applied
     * tick by tick to a straight-line animation it gives the same, because every tick's delta is a
     * fraction of the same line — the property {@code SkewWarpModifierTest} pins.
     *
     * @param delta  this tick's travel, model space
     * @param total  the travel left to the end of the window, model space
     * @param target where the end should be, model space, relative to the body
     */
    public static Vector3f warpTranslation(Vector3f delta, Vector3f total, Vector3f target, Vector3f dest) {
        if (WarpMath.nearlyZero(delta.x, delta.y, delta.z, 1e-8f)) {
            return dest.set(0f);
        }
        float totalLength = total.length();
        if (totalLength < 1e-6f) {
            return dest.set(delta); // nothing left to warp: the animation's own step
        }
        // the frame: along the animation, then the most-upward axis not along it, then sideways
        Vector3f along = new Vector3f(total).div(totalLength);
        Vector3f reference = Math.abs(along.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(0f, 0f, -1f);
        Vector3f up = new Vector3f(reference)
                .sub(new Vector3f(along).mul(reference.dot(along)))
                .normalize();
        Vector3f side = new Vector3f(along).cross(up).normalize();

        float dx = delta.dot(along);
        float dy = delta.dot(side);
        float dz = delta.dot(up);
        float tx = target.dot(along);
        float ty = target.dot(side);
        float tz = target.dot(up);

        float ox;
        float oy;
        float oz;
        float projectedScale = tx / totalLength;
        if (projectedScale != 0f) {
            float shearSide = ty / tx;
            float shearUp = tz / tx;
            float scaled = dx * projectedScale;
            ox = scaled;
            oy = dy + scaled * shearSide;
            oz = dz + scaled * shearUp;
        } else if (target.lengthSquared() > 0f) {
            // the target is beside the line: step toward it, by the ratio of the two distances
            float scale = target.length() / totalLength;
            float step = delta.length();
            float targetLength = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            ox = tx / targetLength * scale * step;
            oy = ty / targetLength * scale * step;
            oz = tz / targetLength * scale * step;
        } else {
            ox = oy = oz = 0f;
        }
        return dest.set(along).mul(ox).add(side.mul(oy)).add(up.mul(oz));
    }
}
