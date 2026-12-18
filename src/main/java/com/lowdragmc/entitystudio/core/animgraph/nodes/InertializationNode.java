package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.InertializationSettings;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.List;

/**
 * Inertialization — Unreal's {@code FAnimNode_Inertialization} ({@code AnimNode_Inertialization.cpp}, UE 5.8). Passes
 * its input through, remembering the last two outputs; when asked for a blend (a layer switching implementation, see
 * {@link LinkedAnimLayerNode#requestBlend}) it takes the difference between where the pose was heading and where it
 * now is, bone by bone, and lets that difference die away over the requested time on a quintic that starts at the old
 * pose's velocity and never overshoots. The new animation plays from the first frame; only the jump is smoothed.
 *
 * <p>Without a request it changes nothing: the output is the input bit for bit, at the price of one pose copy per
 * evaluation for the history.
 *
 * @implNote Not ported: the teleport check and the world-space corrections (a pose here is local and the body's facing
 *     is applied after this node), {@code Tag}, the debug CVars, and root motion, which is summed while the graph
 *     updates here rather than carried on the pose (design doc 92 §6). Curve velocities use
 *     {@code (prev1 − prev2) / dt}; Unreal's line subtracts the current value once more (doc 92 §6 item 8).
 */
public final class InertializationNode extends InertialBlendNode {

    static final int PENDING = 1;

    public InertializationNode(
            AnimNode source,
            int defaultProfileSlot,
            List<String> filteredBones,
            List<String> filteredCurves,
            InertializationSettings settings,
            int stateSlot) {
        super(source, defaultProfileSlot, filteredBones, filteredCurves, settings.resetOnBecomingRelevant, stateSlot);
    }

    static final class State extends History {
        float elapsed;
        float duration;
        float maxDuration;
        float deficit;
        final float[] requestDurations;

        final float[] tDir;
        final float[] tMag;
        final float[] tSpeed;
        final float[] rAxis;
        final float[] rAngle;
        final float[] rSpeed;
        final float[] sAxis;
        final float[] sMag;
        final float[] sSpeed;
        float[] curveDelta = new float[0];
        float[] curveDerivative = new float[0];
        int curveDiffCount;

        final float[] q0 = new float[4];
        final float[] q1 = new float[4];

        State(int joints, boolean[] boneFiltered) {
            super(joints, boneFiltered);
            requestDurations = new float[joints];
            tDir = new float[joints * 3];
            tMag = new float[joints];
            tSpeed = new float[joints];
            rAxis = new float[joints * 3];
            rAngle = new float[joints];
            rSpeed = new float[joints];
            sAxis = new float[joints * 3];
            sMag = new float[joints];
            sSpeed = new float[joints];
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
        s.curveDiffCount = 0;
        s.elapsed = 0f;
        s.duration = 0f;
        s.maxDuration = 0f;
        s.deficit = 0f;
    }

    /** Seconds into the blend in progress, for the tests. */
    public float elapsed(AnimGraphInstance instance) {
        return ((State) history(instance)).elapsed;
    }

    /** The blend's duration after merging and deficit, for the tests. */
    public float duration(AnimGraphInstance instance) {
        return ((State) history(instance)).duration;
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        source.evaluate(instance, out);
        State s = (State) history(instance);

        int requests = s.queue.size();
        if (requests > 0 && s.hasCurr) {
            float appliedDeficit = 0f;
            if (s.phase == ACTIVE) {
                // interrupted: keep the time it lost and take it off the next one, so a run of interruptions does not
                // leave the pose chasing a target that never holds still
                boolean apply = s.deficit > 0f;
                s.deficit = s.duration - s.elapsed;
                appliedDeficit = apply ? s.deficit : 0f;
            }
            s.phase = PENDING;
            s.elapsed = 0f;
            InertializationRequest first = s.queue.getFirst();
            s.duration = Math.max(first.duration() - appliedDeficit, 0f);
            fillDurations(instance, first, s.duration, s.durationPerBone);
            for (int r = 1; r < requests; r++) {
                InertializationRequest request = s.queue.get(r);
                float duration = Math.max(request.duration() - appliedDeficit, 0f);
                if (duration < s.duration) {
                    s.duration = duration;
                }
                // Unreal's merge: a later request without a profile is its duration on every bone, not the default's
                if (request.hasProfile()) {
                    request.fillDurations(duration, s.requestDurations);
                    for (int j = 0; j < s.durationPerBone.length; j++) {
                        s.durationPerBone[j] = Math.min(s.durationPerBone[j], s.requestDurations[j]);
                    }
                } else {
                    for (int j = 0; j < s.durationPerBone.length; j++) {
                        s.durationPerBone[j] = Math.min(s.durationPerBone[j], duration);
                    }
                }
            }
            s.maxDuration = Math.max(s.duration, max(s.durationPerBone));
        }
        s.queue.clear();

        if (s.phase != INACTIVE) {
            s.elapsed += s.deltaTime;
            if (s.elapsed >= s.duration) {
                s.deficit = 0f;
            } else {
                s.deficit -= Math.min(s.deficit, s.deltaTime);
            }
            if (s.elapsed >= s.maxDuration) {
                deactivate(s);
            }
        }
        if (s.phase == PENDING) {
            initFrom(instance, s, out);
            s.phase = ACTIVE;
        }
        if (s.phase == ACTIVE) {
            applyTo(instance, s, out);
        }
        record(instance, s, out);
    }

    /**
     * Unreal's {@code InitFrom} ({@code :761–1028}) with {@code Prev1} the newer snapshot and {@code Prev2} the older
     * (the newer again when there is only one, so every velocity is 0).
     */
    private void initFrom(AnimGraphInstance instance, State s, LocalPose pose) {
        LocalPose p1 = s.curr;
        LocalPose p2 = s.hasPrev ? s.prev : s.curr;
        float[] p2Curves = s.hasPrev ? s.prevCurves : s.currCurves;
        int p2CurveCount = s.hasPrev ? s.prevCurveCount : s.currCurveCount;
        float dt = s.currDt;
        boolean timed = dt > InertialMath.KINDA_SMALL_NUMBER;
        float[] q = s.q0;
        float[] inv = s.q1;
        for (int j = 0, n = pose.size(); j < n; j++) {
            // translation
            float tx = p1.tx(j) - pose.tx(j);
            float ty = p1.ty(j) - pose.ty(j);
            float tz = p1.tz(j) - pose.tz(j);
            float mag = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            float dx = 0f, dy = 0f, dz = 0f, speed = 0f;
            if (mag > InertialMath.KINDA_SMALL_NUMBER) {
                dx = tx / mag;
                dy = ty / mag;
                dz = tz / mag;
                if (timed) {
                    float prevMag =
                            (p2.tx(j) - pose.tx(j)) * dx + (p2.ty(j) - pose.ty(j)) * dy + (p2.tz(j) - pose.tz(j)) * dz;
                    speed = (mag - prevMag) / dt;
                }
            }
            s.tDir[j * 3] = dx;
            s.tDir[j * 3 + 1] = dy;
            s.tDir[j * 3 + 2] = dz;
            s.tMag[j] = mag;
            s.tSpeed[j] = speed;

            // rotation: Q = prev1 * pose⁻¹ as axis and angle, the angle unwound and made positive
            quat(p1, j, q);
            quat(pose, j, inv);
            InertialMath.conjugate(inv);
            InertialMath.mul(q, inv, q);
            float w = Math.max(-1f, Math.min(1f, q[3]));
            float angle = InertialMath.unwindRadians(2f * (float) Math.acos(w));
            float sq = q[0] * q[0] + q[1] * q[1] + q[2] * q[2];
            float ax = 1f, ay = 0f, az = 0f;
            if (sq >= InertialMath.SMALL_NUMBER) {
                float scale = (float) (1.0 / Math.sqrt(sq));
                ax = q[0] * scale;
                ay = q[1] * scale;
                az = q[2] * scale;
            }
            if (angle < 0f) {
                ax = -ax;
                ay = -ay;
                az = -az;
                angle = -angle;
            }
            float rotSpeed = 0f;
            if (timed && angle > InertialMath.KINDA_SMALL_NUMBER) {
                quat(p2, j, q);
                InertialMath.mul(q, inv, q);
                // GetTwistAngle about the axis
                float xyz = ax * q[0] + ay * q[1] + az * q[2];
                float prevAngle = InertialMath.unwindRadians(2f * (float) Math.atan2(xyz, q[3]));
                rotSpeed = InertialMath.unwindRadians(angle - prevAngle) / dt;
            }
            s.rAxis[j * 3] = ax;
            s.rAxis[j * 3 + 1] = ay;
            s.rAxis[j * 3 + 2] = az;
            s.rAngle[j] = angle;
            s.rSpeed[j] = rotSpeed;

            // scale, as translation
            float sx = p1.sx(j) - pose.sx(j);
            float sy = p1.sy(j) - pose.sy(j);
            float sz = p1.sz(j) - pose.sz(j);
            float smag = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            float bx = 0f, by = 0f, bz = 0f, sspeed = 0f;
            if (smag > InertialMath.KINDA_SMALL_NUMBER) {
                bx = sx / smag;
                by = sy / smag;
                bz = sz / smag;
                if (timed) {
                    float prevMag =
                            (p2.sx(j) - pose.sx(j)) * bx + (p2.sy(j) - pose.sy(j)) * by + (p2.sz(j) - pose.sz(j)) * bz;
                    sspeed = (smag - prevMag) / dt;
                }
            }
            s.sAxis[j * 3] = bx;
            s.sAxis[j * 3 + 1] = by;
            s.sAxis[j * 3 + 2] = bz;
            s.sMag[j] = smag;
            s.sSpeed[j] = sspeed;
        }

        int count = instance.curveCount();
        if (s.curveDelta.length < count) {
            s.curveDelta = new float[count];
            s.curveDerivative = new float[count];
        }
        for (int c = 0; c < count; c++) {
            if (curveFiltered(instance, s, c)) {
                s.curveDelta[c] = 0f;
                s.curveDerivative[c] = 0f;
                continue;
            }
            float prev1 = curveOf(s.currCurves, s.currCurveCount, c);
            s.curveDelta[c] = prev1 - instance.curveValue(c);
            s.curveDerivative[c] = timed ? (prev1 - curveOf(p2Curves, p2CurveCount, c)) / dt : 0f;
        }
        s.curveDiffCount = count;
    }

    /** Unreal's {@code ApplyTo} ({@code :1030–1120}), filtered bones and curves left at the new pose. */
    private void applyTo(AnimGraphInstance instance, State s, LocalPose pose) {
        float t = s.elapsed;
        float[] q = s.q0;
        float[] r = s.q1;
        for (int j = 0, n = pose.size(); j < n; j++) {
            if (s.boneFiltered[j]) {
                continue;
            }
            float duration = s.durationPerBone[j];
            float off = InertialMath.calcInertialFloat(s.tMag[j], s.tSpeed[j], t, duration);
            if (off != 0f) {
                pose.setTranslation(
                        j,
                        pose.tx(j) + s.tDir[j * 3] * off,
                        pose.ty(j) + s.tDir[j * 3 + 1] * off,
                        pose.tz(j) + s.tDir[j * 3 + 2] * off);
            }
            float angle = InertialMath.calcInertialFloat(s.rAngle[j], s.rSpeed[j], t, duration);
            InertialMath.fromAxisAngle(s.rAxis[j * 3], s.rAxis[j * 3 + 1], s.rAxis[j * 3 + 2], angle, q);
            quat(pose, j, r);
            InertialMath.mul(q, r, r);
            // Unreal's NormalizeRotations, which runs over the whole pose once a blend is active
            float len = (float) Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2] + r[3] * r[3]);
            if (len > 0f) {
                pose.setRotation(j, r[0] / len, r[1] / len, r[2] / len, r[3] / len);
            }
            float soff = InertialMath.calcInertialFloat(s.sMag[j], s.sSpeed[j], t, duration);
            if (soff != 0f) {
                pose.setScale(
                        j,
                        pose.sx(j) + s.sAxis[j * 3] * soff,
                        pose.sy(j) + s.sAxis[j * 3 + 1] * soff,
                        pose.sz(j) + s.sAxis[j * 3 + 2] * soff);
            }
        }
        int count = Math.min(s.curveDiffCount, instance.curveCount());
        for (int c = 0; c < count; c++) {
            float delta = s.curveDelta[c];
            float derivative = s.curveDerivative[c];
            if (delta == 0f && derivative == 0f) {
                continue;
            }
            float off = InertialMath.calcInertialFloat(delta, derivative, t, s.duration);
            if (off != 0f) {
                instance.workCurve(c, instance.curveValue(c) + off);
            }
        }
    }

    static void quat(LocalPose pose, int joint, float[] out) {
        out[0] = pose.rx(joint);
        out[1] = pose.ry(joint);
        out[2] = pose.rz(joint);
        out[3] = pose.rw(joint);
    }
}
