package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.DeadBlendingSettings;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Arrays;
import java.util.List;

/**
 * Dead Blending — Unreal's {@code FAnimNode_DeadBlending} ({@code AnimNode_DeadBlending.cpp}, UE 5.8), answering the
 * same requests as {@link InertializationNode}. Instead of fading out the difference it keeps the old pose moving: at
 * a request each bone carries on at the speed it had, that speed dying away (by half every
 * {@link DeadBlendingSettings#extrapolationHalfLife} or so, shorter when the bone was already heading away from the new
 * pose), and the output cross-fades from that moving old pose to the new animation over the requested time. Unlike
 * inertialization it cannot overshoot or come out with a pose that was in neither animation, which is why it suits big
 * jumps (a different weapon held in another place).
 *
 * <p>Without a request it changes nothing: the input bit for bit, at one pose copy per evaluation for the history.
 *
 * @implNote Not ported: the teleport check, {@code Tag}, {@code bShowExtrapolations}, the debug CVar, root motion
 *     (doc 92 §6), and {@code bForwardRequestsThroughSkippedCachedPoseNodes}, which is always on here. Curve
 *     extrapolation follows the velocity's sign; Unreal's {@code ExtrapolateCurve} clamps {@code Velocity / C} to a
 *     positive epsilon, so a falling curve rises (doc 92 §6 item 8).
 */
public final class DeadBlendingNode extends InertialBlendNode {

    private final DeadBlendingSettings settings;
    private final String[] extrapolationFilteredCurves;

    public DeadBlendingNode(
            AnimNode source,
            int defaultProfileSlot,
            List<String> filteredBones,
            List<String> filteredCurves,
            List<String> extrapolationFilteredCurves,
            DeadBlendingSettings settings,
            int stateSlot) {
        super(source, defaultProfileSlot, filteredBones, filteredCurves, settings.resetOnBecomingRelevant, stateSlot);
        this.settings = settings;
        this.extrapolationFilteredCurves = extrapolationFilteredCurves.toArray(new String[0]);
    }

    static final class State extends History {
        float time;
        float duration;
        float maxDuration;

        final float[] bt;
        final float[] br;
        final float[] brDir;
        final float[] bs;
        final float[] tv;
        final float[] rv;
        final float[] sv;
        final float[] thl;
        final float[] rhl;
        final float[] shl;

        float[] curveValue = new float[0];
        float[] curveVelocity = new float[0];
        float[] curveHalfLife = new float[0];
        /** Whether the curve is extrapolated from where the old pose had it, rather than blended in from 0. */
        boolean[] curveFromSource = new boolean[0];

        int curveCount;
        int[] noExtrapolation = new int[0];
        int noExtrapolationFor = -1;

        final float[] q0 = new float[4];
        final float[] q1 = new float[4];
        final float[] q2 = new float[4];
        final float[] v = new float[3];

        State(int joints, boolean[] boneFiltered) {
            super(joints, boneFiltered);
            bt = new float[joints * 3];
            br = new float[joints * 4];
            brDir = new float[joints * 4];
            bs = new float[joints * 3];
            tv = new float[joints * 3];
            rv = new float[joints * 3];
            sv = new float[joints * 3];
            thl = new float[joints * 3];
            rhl = new float[joints * 3];
            shl = new float[joints * 3];
        }
    }

    @Override
    History newHistory(int joints, boolean[] boneFiltered) {
        return new State(joints, boneFiltered);
    }

    @Override
    void deactivate(History history) {
        State s = (State) history;
        s.phase = INACTIVE;
        s.curveCount = 0;
    }

    /** Seconds into the blend in progress, for the tests. */
    public float time(AnimGraphInstance instance) {
        return ((State) history(instance)).time;
    }

    /** The blend's duration, for the tests. */
    public float duration(AnimGraphInstance instance) {
        return ((State) history(instance)).duration;
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        source.evaluate(instance, out);
        State s = (State) history(instance);

        if (!s.hasCurr) {
            // nothing recorded yet, so there is no jump to hide
            s.queue.clear();
        }
        int requests = s.queue.size();
        if (requests > 0) {
            InertializationRequest shortest = s.queue.getFirst();
            for (int r = 1; r < requests; r++) {
                if (s.queue.get(r).duration() < shortest.duration()) {
                    shortest = s.queue.get(r);
                }
            }
            float multiplier = settings.blendTimeMultiplier;
            s.time = 0f;
            if (settings.alwaysUseDefaultBlendSettings) {
                s.duration = multiplier * settings.defaultBlendDuration;
                Arrays.fill(s.durationPerBone, s.duration);
                s.maxDuration = s.duration;
            } else {
                s.duration = multiplier * shortest.duration();
                fillDurations(instance, shortest, s.duration, s.durationPerBone);
                s.maxDuration = Math.max(s.duration, max(s.durationPerBone));
            }
            initFrom(instance, s, out);
            s.phase = ACTIVE;
            s.queue.clear();
        }

        if (s.phase == ACTIVE) {
            s.time += s.deltaTime;
            if (s.time >= s.maxDuration) {
                deactivate(s);
            }
        }
        if (s.phase == ACTIVE) {
            applyTo(instance, s, out);
        }
        record(instance, s, out);
    }

    /**
     * Unreal's {@code InitFrom} ({@code :284–508}): where every bone was, how fast it was going (capped), and how fast
     * that speed dies away.
     */
    private void initFrom(AnimGraphInstance instance, State s, LocalPose pose) {
        LocalPose curr = s.curr;
        LocalPose prev = s.hasPrev ? s.prev : s.curr;
        float dt = s.currDt;
        boolean timed = dt > InertialMath.SMALL_NUMBER;
        boolean linearScales = settings.linearlyInterpolateScales;
        float halfLife = settings.extrapolationHalfLife;
        float min = settings.extrapolationHalfLifeMin;
        float max = settings.extrapolationHalfLifeMax;
        float maxRotation = (float) Math.toRadians(settings.maximumRotationVelocity);
        float[] q = s.q0;
        float[] inv = s.q1;
        float[] v = s.v;
        for (int j = 0, n = pose.size(); j < n; j++) {
            int j3 = j * 3;
            int j4 = j * 4;
            s.bt[j3] = curr.tx(j);
            s.bt[j3 + 1] = curr.ty(j);
            s.bt[j3 + 2] = curr.tz(j);
            s.br[j4] = curr.rx(j);
            s.br[j4 + 1] = curr.ry(j);
            s.br[j4 + 2] = curr.rz(j);
            s.br[j4 + 3] = curr.rw(j);
            s.bs[j3] = curr.sx(j);
            s.bs[j3 + 1] = curr.sy(j);
            s.bs[j3 + 2] = curr.sz(j);
            s.brDir[j4] = 0f;
            s.brDir[j4 + 1] = 0f;
            s.brDir[j4 + 2] = 0f;
            s.brDir[j4 + 3] = 1f;
            Arrays.fill(s.tv, j3, j3 + 3, 0f);
            Arrays.fill(s.rv, j3, j3 + 3, 0f);
            Arrays.fill(s.sv, j3, j3 + 3, 0f);
            Arrays.fill(s.thl, j3, j3 + 3, min);
            Arrays.fill(s.rhl, j3, j3 + 3, min);
            Arrays.fill(s.shl, j3, j3 + 3, min);
            if (!timed) {
                continue;
            }

            s.tv[j3] = (curr.tx(j) - prev.tx(j)) / dt;
            s.tv[j3 + 1] = (curr.ty(j) - prev.ty(j)) / dt;
            s.tv[j3 + 2] = (curr.tz(j) - prev.tz(j)) / dt;
            clampToMaxSize(s.tv, j3, settings.maximumTranslationVelocity);

            InertializationNode.quat(curr, j, q);
            InertializationNode.quat(prev, j, inv);
            InertialMath.conjugate(inv);
            InertialMath.mul(q, inv, q);
            InertialMath.shortestArcWithIdentity(q);
            InertialMath.toRotationVector(q, v);
            s.rv[j3] = v[0] / dt;
            s.rv[j3 + 1] = v[1] / dt;
            s.rv[j3 + 2] = v[2] / dt;
            clampToMaxSize(s.rv, j3, maxRotation);

            if (linearScales) {
                s.sv[j3] = (curr.sx(j) - prev.sx(j)) / dt;
                s.sv[j3 + 1] = (curr.sy(j) - prev.sy(j)) / dt;
                s.sv[j3 + 2] = (curr.sz(j) - prev.sz(j)) / dt;
            } else {
                s.sv[j3] = logSafe(curr.sx(j) / Math.max(prev.sx(j), InertialMath.SMALL_NUMBER)) / dt;
                s.sv[j3 + 1] = logSafe(curr.sy(j) / Math.max(prev.sy(j), InertialMath.SMALL_NUMBER)) / dt;
                s.sv[j3 + 2] = logSafe(curr.sz(j) / Math.max(prev.sz(j), InertialMath.SMALL_NUMBER)) / dt;
            }
            clampToMaxSize(s.sv, j3, settings.maximumScaleVelocity);

            s.thl[j3] = InertialMath.decayHalfLife(pose.tx(j) - curr.tx(j), s.tv[j3], halfLife, min, max);
            s.thl[j3 + 1] = InertialMath.decayHalfLife(pose.ty(j) - curr.ty(j), s.tv[j3 + 1], halfLife, min, max);
            s.thl[j3 + 2] = InertialMath.decayHalfLife(pose.tz(j) - curr.tz(j), s.tv[j3 + 2], halfLife, min, max);

            InertializationNode.quat(pose, j, q);
            InertializationNode.quat(curr, j, inv);
            InertialMath.conjugate(inv);
            InertialMath.mul(q, inv, q);
            InertialMath.shortestArcWithIdentity(q);
            InertialMath.toRotationVector(q, v);
            s.rhl[j3] = InertialMath.decayHalfLife(v[0], s.rv[j3], halfLife, min, max);
            s.rhl[j3 + 1] = InertialMath.decayHalfLife(v[1], s.rv[j3 + 1], halfLife, min, max);
            s.rhl[j3 + 2] = InertialMath.decayHalfLife(v[2], s.rv[j3 + 2], halfLife, min, max);

            // Unreal's scale difference is the ratio, linear scales or not
            s.shl[j3] = InertialMath.decayHalfLife(
                    pose.sx(j) / Math.max(curr.sx(j), InertialMath.SMALL_NUMBER), s.sv[j3], halfLife, min, max);
            s.shl[j3 + 1] = InertialMath.decayHalfLife(
                    pose.sy(j) / Math.max(curr.sy(j), InertialMath.SMALL_NUMBER), s.sv[j3 + 1], halfLife, min, max);
            s.shl[j3 + 2] = InertialMath.decayHalfLife(
                    pose.sz(j) / Math.max(curr.sz(j), InertialMath.SMALL_NUMBER), s.sv[j3 + 2], halfLife, min, max);
        }

        int count = instance.curveCount();
        if (s.curveValue.length < count) {
            s.curveValue = new float[count];
            s.curveVelocity = new float[count];
            s.curveHalfLife = new float[count];
            s.curveFromSource = new boolean[count];
        }
        float[] prevCurves = s.hasPrev ? s.prevCurves : s.currCurves;
        boolean[] prevPlayed = s.hasPrev ? s.prevCurvePlayed : s.currCurvePlayed;
        int prevCount = s.hasPrev ? s.prevCurveCount : s.currCurveCount;
        float maxCurve = settings.maximumCurveVelocity;
        for (int c = 0; c < count; c++) {
            boolean inSource = c < s.currCurveCount
                    && s.currCurvePlayed[c]
                    && !curveFiltered(instance, s, c)
                    && !extrapolationFiltered(instance, s, c);
            s.curveFromSource[c] = inSource;
            if (!inSource) {
                continue;
            }
            float value = s.currCurves[c];
            float velocity = 0f;
            if (timed && c < prevCount && prevPlayed[c]) {
                velocity = (value - prevCurves[c]) / dt;
                velocity = velocity < -maxCurve ? -maxCurve : velocity > maxCurve ? maxCurve : velocity;
            }
            s.curveValue[c] = value;
            s.curveVelocity[c] = velocity;
            s.curveHalfLife[c] =
                    InertialMath.decayHalfLife(instance.curveValue(c) - value, velocity, halfLife, min, max);
        }
        s.curveCount = count;
    }

    /** Unreal's {@code ApplyTo} ({@code :511–700}), filtered bones and curves left at the new pose. */
    private void applyTo(AnimGraphInstance instance, State s, LocalPose pose) {
        float time = s.time;
        AlphaBlendOption mode = settings.defaultBlendMode;
        RichCurve shape = settings.defaultCustomBlendCurve;
        boolean linearScales = settings.linearlyInterpolateScales;
        float[] q = s.q0;
        float[] diff = s.q1;
        float[] p = s.q2;
        float[] v = s.v;
        for (int j = 0, n = pose.size(); j < n; j++) {
            if (s.boneFiltered[j]) {
                continue;
            }
            int j3 = j * 3;
            int j4 = j * 4;

            float ex = s.bt[j3];
            float ey = s.bt[j3 + 1];
            float ez = s.bt[j3 + 2];
            if (squaredLength(s.tv, j3) > InertialMath.SMALL_NUMBER) {
                ex += InertialMath.decayedTravel(s.tv[j3], s.thl[j3], time);
                ey += InertialMath.decayedTravel(s.tv[j3 + 1], s.thl[j3 + 1], time);
                ez += InertialMath.decayedTravel(s.tv[j3 + 2], s.thl[j3 + 2], time);
            }

            q[0] = s.br[j4];
            q[1] = s.br[j4 + 1];
            q[2] = s.br[j4 + 2];
            q[3] = s.br[j4 + 3];
            if (squaredLength(s.rv, j3) > InertialMath.SMALL_NUMBER) {
                InertialMath.fromRotationVector(
                        InertialMath.decayedTravel(s.rv[j3], s.rhl[j3], time),
                        InertialMath.decayedTravel(s.rv[j3 + 1], s.rhl[j3 + 1], time),
                        InertialMath.decayedTravel(s.rv[j3 + 2], s.rhl[j3 + 2], time),
                        diff);
                InertialMath.mul(diff, q, q);
            }

            float esx = s.bs[j3];
            float esy = s.bs[j3 + 1];
            float esz = s.bs[j3 + 2];
            if (squaredLength(s.sv, j3) > InertialMath.SMALL_NUMBER) {
                float dx = InertialMath.decayedTravel(s.sv[j3], s.shl[j3], time);
                float dy = InertialMath.decayedTravel(s.sv[j3 + 1], s.shl[j3 + 1], time);
                float dz = InertialMath.decayedTravel(s.sv[j3 + 2], s.shl[j3 + 2], time);
                if (linearScales) {
                    esx += dx;
                    esy += dy;
                    esz += dz;
                } else {
                    esx *= (float) Math.exp(dx);
                    esy *= (float) Math.exp(dy);
                    esz *= (float) Math.exp(dz);
                }
            }

            // keep the blend on the side it started on: the extrapolated rotation can wander far from the new pose
            InertializationNode.quat(pose, j, p);
            diff[0] = -p[0];
            diff[1] = -p[1];
            diff[2] = -p[2];
            diff[3] = p[3];
            InertialMath.mul(q, diff, diff);
            q[0] = s.brDir[j4];
            q[1] = s.brDir[j4 + 1];
            q[2] = s.brDir[j4 + 2];
            q[3] = s.brDir[j4 + 3];
            InertialMath.shortestArcWith(diff, q);
            s.brDir[j4] = diff[0];
            s.brDir[j4 + 1] = diff[1];
            s.brDir[j4 + 2] = diff[2];
            s.brDir[j4 + 3] = diff[3];

            float alpha = 1f
                    - mode.apply(clampAlpha(time / Math.max(s.durationPerBone[j], InertialMath.SMALL_NUMBER)), shape);
            if (alpha == 0f) {
                continue;
            }
            pose.setTranslation(
                    j,
                    pose.tx(j) + (ex - pose.tx(j)) * alpha,
                    pose.ty(j) + (ey - pose.ty(j)) * alpha,
                    pose.tz(j) + (ez - pose.tz(j)) * alpha);
            InertialMath.toRotationVector(diff, v);
            InertialMath.fromRotationVector(v[0] * alpha, v[1] * alpha, v[2] * alpha, q);
            InertialMath.mul(q, p, q);
            pose.setRotation(j, q[0], q[1], q[2], q[3]);
            if (linearScales) {
                pose.setScale(
                        j,
                        pose.sx(j) + (esx - pose.sx(j)) * alpha,
                        pose.sy(j) + (esy - pose.sy(j)) * alpha,
                        pose.sz(j) + (esz - pose.sz(j)) * alpha);
            } else {
                eerp(pose, j, esx, esy, esz, alpha);
            }
        }

        float curveAlpha = 1f - mode.apply(clampAlpha(time / Math.max(s.duration, InertialMath.SMALL_NUMBER)), shape);
        if (curveAlpha == 0f) {
            return;
        }
        for (int c = 0, count = instance.curveCount(); c < count; c++) {
            boolean fromSource = c < s.curveCount && s.curveFromSource[c];
            boolean played = instance.curveShares(c) > 0;
            if (!fromSource && (!played || curveFiltered(instance, s, c))) {
                continue;
            }
            float dest = instance.curveValue(c);
            float extrapolated = 0f;
            if (fromSource) {
                extrapolated = s.curveValue[c];
                float velocity = s.curveVelocity[c];
                if (velocity * velocity > InertialMath.SMALL_NUMBER) {
                    extrapolated += InertialMath.decayedTravel(velocity, s.curveHalfLife[c], time);
                }
            }
            float value = dest + (extrapolated - dest) * curveAlpha;
            if (value != dest) {
                instance.workCurve(c, value);
            }
        }
    }

    private boolean extrapolationFiltered(AnimGraphInstance instance, State s, int index) {
        if (extrapolationFilteredCurves.length == 0) {
            return false;
        }
        if (s.noExtrapolationFor != instance.curveCount()) {
            s.noExtrapolationFor = instance.curveCount();
            s.noExtrapolation = new int[extrapolationFilteredCurves.length];
            for (int i = 0; i < extrapolationFilteredCurves.length; i++) {
                s.noExtrapolation[i] = instance.curveIndex(extrapolationFilteredCurves[i]);
            }
        }
        for (int filtered : s.noExtrapolation) {
            if (filtered == index) {
                return true;
            }
        }
        return false;
    }

    /** Unreal's {@code VectorEerp}: scales blended multiplicatively, linearly when the two are about equal. */
    private static void eerp(LocalPose pose, int j, float wx, float wy, float wz, float alpha) {
        float vx = pose.sx(j);
        float vy = pose.sy(j);
        float vz = pose.sz(j);
        float dx = vx - wx;
        float dy = vy - wy;
        float dz = vz - wz;
        float eps = InertialMath.SMALL_NUMBER;
        if (dx * dx + dy * dy + dz * dz < eps) {
            pose.setScale(
                    j,
                    lerp(Math.max(vx, eps), Math.max(wx, eps), alpha),
                    lerp(Math.max(vy, eps), Math.max(wy, eps), alpha),
                    lerp(Math.max(vz, eps), Math.max(wz, eps), alpha));
        } else {
            pose.setScale(j, pow(vx, wx, alpha), pow(vy, wy, alpha), pow(vz, wz, alpha));
        }
    }

    private static float pow(float v, float w, float alpha) {
        float eps = InertialMath.SMALL_NUMBER;
        return (float) (Math.pow(Math.max(v, eps), 1f - alpha) * Math.pow(Math.max(w, eps), alpha));
    }

    private static float lerp(float a, float b, float alpha) {
        return a + (b - a) * alpha;
    }

    private static float logSafe(float x) {
        return (float) Math.log(Math.max(x, InertialMath.SMALL_NUMBER));
    }

    private static float squaredLength(float[] values, int at) {
        return values[at] * values[at] + values[at + 1] * values[at + 1] + values[at + 2] * values[at + 2];
    }

    /** Unreal's {@code GetClampedToMaxSize}: zero under a limit of about 0. */
    private static void clampToMaxSize(float[] values, int at, float maxSize) {
        if (maxSize < InertialMath.KINDA_SMALL_NUMBER) {
            values[at] = 0f;
            values[at + 1] = 0f;
            values[at + 2] = 0f;
            return;
        }
        float sq = squaredLength(values, at);
        if (sq > maxSize * maxSize) {
            float scale = maxSize / (float) Math.sqrt(sq);
            values[at] *= scale;
            values[at + 1] *= scale;
            values[at + 2] *= scale;
        }
    }
}
