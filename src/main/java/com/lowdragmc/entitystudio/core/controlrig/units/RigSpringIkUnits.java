package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import java.util.ArrayList;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The solver that fills in the bones between two ends by letting them hang on springs: the first and last bone of a
 * chain are where they have been put, and every bone between is a weight on springs to its neighbours and to the
 * two ends, kept in the plane of a pole. A chain bent this way keeps an even curve and, left to run on from frame
 * to frame, sways and settles.
 *
 * @implNote Unreal's {@code RigUnit_SpringIK} and the point simulation under it ({@code FCRSimPointContainer}: the
 *     same springs, the same step sixty times a second, the same order within a step). Where this departs from it:
 *     <ul>
 *       <li>The chain's ends and the pole's space are named by key and found again when the rig or the names
 *           change, and the springs are made again when their strengths change; Unreal keeps all of them from the
 *           first time it ran.
 *       <li>A first bone the last does not hang under makes no chain; Unreal takes everything above the last.
 *       <li>Not left running, it takes exactly as many steps as it is told; Unreal's count can come out one more.
 *       <li>It draws nothing: the drawing nodes do that.
 *     </ul>
 */
public final class RigSpringIkUnits {

    private RigSpringIkUnits() {}

    private static final float STEP = 1f / 60f;
    private static final float SMALL = 1e-8f;
    /** The most steps one frame takes when left running: a frame so long it would need more is cut short. */
    private static final int MOST_STEPS = 256;

    /** What {@link #springIk} remembers: the chain, its weights and springs, and where the weights have got to. */
    public static final class Springs {
        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;

        @Nullable
        private RigElementKey start;

        @Nullable
        private RigElementKey end;

        private float hierarchyStrength = Float.NaN;
        private float effectorStrength;
        private float effectorRatio;
        private float rootStrength;
        private float rootRatio;

        /** The chain, the end that stays put first. */
        final ArrayList<RigTransformElement> bones = new ArrayList<>();

        final CachedRigElement poleSpace = new CachedRigElement();
        Vector3f[] position = new Vector3f[0];
        Vector3f[] previous = new Vector3f[0];
        Vector3f[] velocity = new Vector3f[0];
        Vector3f[] previousVelocity = new Vector3f[0];
        Vector3f[] force = new Vector3f[0];
        Trs[] transform = new Trs[0];
        int[] springA = new int[0];
        int[] springB = new int[0];
        float[] rest = new float[0];
        float[] coefficient = new float[0];
        int springs;
        final Vector3f planePoint = new Vector3f();
        final Vector3f planeNormal = new Vector3f();
        boolean plane;
        float timeLeft;
        boolean stepped;

        final Trs scratch = new Trs();
        final Trs other = new Trs();
        final Vector3f pole = new Vector3f();
        final Vector3f center = new Vector3f();
        final Vector3f axis = new Vector3f();
        final Vector3f current = new Vector3f();
        final Vector3f desired = new Vector3f();
        final Vector3f next = new Vector3f();
        final Vector3f target = new Vector3f();
        final Vector3f accumulated = new Vector3f();
        final Vector3f lastTarget = new Vector3f();
        final Quaternionf preRotation = new Quaternionf();
        final Quaternionf turn = new Quaternionf();

        boolean fixed(int point) {
            return point == 0 || point == bones.size() - 1;
        }
    }

    /**
     * Fills in the bones between the two ends of a chain by letting them hang on springs. The first and last bone
     * stay where they are: put the last where it is wanted first, and this bends the rest to it.
     *
     * @param startBone           the first bone of the chain, which stays put
     * @param endBone             the last, which stays put too; it has to hang under the first
     * @param hierarchyStrength   how stiff the springs between neighbouring bones are
     * @param effectorStrength    how stiff the springs from each bone to the last are
     * @param effectorRatio       how long those springs want to be, from nothing (0) to as far as the bone is from
     *                            the last as the rig starts out (1)
     * @param rootStrength        how stiff the springs from each bone to the first are
     * @param rootRatio           how long those want to be, likewise
     * @param damping             how much of its speed a bone loses each step, from none to all
     * @param poleVector          what the chain bends towards
     * @param flipPolePlane       whether it bends away from it instead
     * @param poleVectorKind      whether the pole is a way to point, from the middle of the chain, or a place
     * @param poleVectorSpace     the element the pole is given in the space of; none for the rig's own space
     * @param primaryAxis         the axis of a bone's own that lies along it
     * @param secondaryAxis       the axis of a bone's own that faces the pole
     * @param liveSimulation      whether the bones go on from where they were last frame, swaying and settling over
     *                            time, or are worked out afresh each frame
     * @param iterations          how many steps to take a frame; left running, how many times faster than time
     *                            it runs
     * @param limitLocalPosition  whether each bone is put back at its own length from the one before, so that the
     *                            chain does not stretch; the last bone too, which may then not be where it was put
     * @param propagateToChildren whether what hangs under the bones moves with them
     */
    @RigUnit(
            id = "ik.spring_ik",
            name = "Spring IK",
            category = "IK",
            keywords = "ik,chain,solver,simulation,rope,tail,sway")
    public static void springIk(
            RigElementKey startBone,
            RigElementKey endBone,
            @RigUnit.Pin(value = "256", constant = true) float hierarchyStrength,
            @RigUnit.Pin(value = "64", constant = true) float effectorStrength,
            @RigUnit.Pin(value = "0.5", constant = true) float effectorRatio,
            @RigUnit.Pin(value = "64", constant = true) float rootStrength,
            @RigUnit.Pin(value = "0.5", constant = true) float rootRatio,
            @RigUnit.Pin(value = "0.4", constant = true) float damping,
            @RigUnit.Pin(value = "0, 0, 1") Vector3fc poleVector,
            boolean flipPolePlane,
            @RigUnit.Pin(value = "DIRECTION") RigVectorKind poleVectorKind,
            RigElementKey poleVectorSpace,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc secondaryAxis,
            boolean liveSimulation,
            @RigUnit.Pin(value = "10", constant = true) int iterations,
            @RigUnit.Pin(value = "true") boolean limitLocalPosition,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Springs state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        resolve(h, startBone, endBone, state, context);
        int count = state.bones.size();
        if (count < 3) {
            return;
        }
        if (state.hierarchyStrength != hierarchyStrength
                || state.effectorStrength != effectorStrength
                || state.effectorRatio != effectorRatio
                || state.rootStrength != rootStrength
                || state.rootRatio != rootRatio) {
            state.hierarchyStrength = hierarchyStrength;
            state.effectorStrength = effectorStrength;
            state.effectorRatio = effectorRatio;
            state.rootStrength = rootStrength;
            state.rootRatio = rootRatio;
            makeSprings(h, state);
        }
        if (!liveSimulation) {
            state.timeLeft = 0f;
            state.stepped = false;
        }
        for (int i = 0; i < count; i++) {
            h.getGlobalTransform(state.bones.get(i), state.transform[i]);
            if (state.fixed(i) || !liveSimulation) {
                state.position[i].set(state.transform[i].translation);
            }
            if (!liveSimulation) {
                state.velocity[i].zero();
            }
        }

        Vector3f pole = state.pole.set(poleVector);
        RigTransformElement space = state.poleSpace.setKey(poleVectorSpace).resolveTransform(h);
        if (space != null) {
            h.getGlobalTransform(space, state.scratch);
            state.scratch.rotation.transform(pole);
            if (poleVectorKind == RigVectorKind.LOCATION) {
                pole.add(state.scratch.translation);
            }
        }
        Vector3f first = state.position[0];
        Vector3f last = state.position[count - 1];
        Vector3f center = state.center.set(first).add(last).mul(0.5f);
        if (poleVectorKind == RigVectorKind.DIRECTION) {
            pole.add(center);
        }

        // the plane through the two ends and the pole, which every bone between is kept in; and the bones turned
        // about the line between the ends to lie in it to begin with
        Quaternionf preRotation = state.preRotation.identity();
        state.current.set(pole).sub(last).cross(state.desired.set(pole).sub(first));
        if (state.current.lengthSquared() > SMALL) {
            state.planePoint.set(pole);
            state.planeNormal.set(state.current).normalize();
            state.plane = true;
            state.axis.set(first).sub(last);
            if (state.axis.lengthSquared() > SMALL) {
                state.axis.normalize();
                state.current
                        .set(first)
                        .add(state.position[2])
                        .mul(0.5f)
                        .sub(state.position[1])
                        .negate();
                state.desired.set(pole).sub(center);
                if (flipPolePlane) {
                    state.current.negate();
                }
                state.current.fma(-state.current.dot(state.axis), state.axis);
                state.desired.fma(-state.desired.dot(state.axis), state.axis);
                if (IkMath.safeNormalize(state.current) && IkMath.safeNormalize(state.desired)) {
                    IkMath.findBetweenNormals(state.current, state.desired, preRotation);
                    for (int i = 1; i < count - 1; i++) {
                        preRotation.transform(state.position[i].sub(center)).add(center);
                    }
                }
            }
        }

        int steps = Math.max(1, Math.min(iterations, 32));
        if (liveSimulation) {
            state.timeLeft -= context.deltaTime() * steps;
            for (int taken = 0; state.timeLeft < 0f && taken < MOST_STEPS; taken++) {
                state.timeLeft += STEP;
                step(state, damping);
            }
            if (state.timeLeft < 0f) {
                state.timeLeft = 0f;
            }
        } else {
            for (int i = 0; i < steps; i++) {
                step(state, damping);
            }
        }

        // the bones put where their weights are, each turned to point at the next and face the pole
        float blend = liveSimulation && state.stepped && state.timeLeft > SMALL ? 1f - state.timeLeft / STEP : 1f;
        state.accumulated.zero();
        state.lastTarget.zero();
        for (int i = 0; i < count; i++) {
            Trs transform = state.transform[i];
            RigTransformElement bone = state.bones.get(i);
            if (!state.fixed(i)) {
                point(state, i, blend, transform.translation);
            }
            if (i != count - 1) {
                preRotation.mul(transform.rotation, transform.rotation);
                transform.rotation.transform(primaryAxis, state.axis);
                point(state, i + 1, blend, state.next).sub(transform.translation);
                if (IkMath.safeNormalize(state.axis) && IkMath.safeNormalize(state.next)) {
                    IkMath.findBetweenNormals(state.axis, state.next, state.turn);
                    state.turn.mul(transform.rotation, transform.rotation).normalize();
                    if (i == 0) {
                        state.accumulated.set(pole).sub(transform.translation);
                    } else {
                        // the way to the pole carried along the chain, turned as each bone turns from the last
                        IkMath.findBetweenNormals(state.lastTarget, state.next, state.turn);
                        state.turn.transform(state.accumulated);
                    }
                    transform.rotation.transform(secondaryAxis, state.axis);
                    if (state.accumulated.lengthSquared() > SMALL && state.axis.lengthSquared() > SMALL) {
                        state.accumulated.fma(-state.accumulated.dot(state.next), state.next);
                        if (IkMath.safeNormalize(state.accumulated) && IkMath.safeNormalize(state.axis)) {
                            IkMath.findBetweenNormals(state.axis, state.accumulated, state.turn);
                            state.turn
                                    .mul(transform.rotation, transform.rotation)
                                    .normalize();
                        }
                    }
                    state.lastTarget.set(state.next);
                }
            }
            RigTransformElement parent = limitLocalPosition ? bone.firstParent() : null;
            if (parent != null) {
                float expected = h.getInitialGlobalTransform(bone, state.scratch)
                        .translation
                        .distance(h.getInitialGlobalTransform(parent, state.other).translation);
                Vector3f parentAt = h.getGlobalTransform(parent, state.other).translation;
                if (expected > SMALL && i < count - 1) {
                    atLength(transform.translation, parentAt, expected, state);
                }
                if (i == count - 2) {
                    // moved, the last bone but one is turned again to point at the end
                    transform.rotation.transform(primaryAxis, state.axis);
                    point(state, i + 1, blend, state.next).sub(transform.translation);
                    if (IkMath.safeNormalize(state.axis) && IkMath.safeNormalize(state.next)) {
                        IkMath.findBetweenNormals(state.axis, state.next, state.turn);
                        state.turn.mul(transform.rotation, transform.rotation).normalize();
                    }
                }
                if (expected > SMALL && i == count - 1) {
                    atLength(transform.translation, parentAt, expected, state);
                }
            }
            h.setGlobalTransform(bone, transform, propagateToChildren);
        }
    }

    /** Puts a place at a length from another, the way it already lies from it. */
    private static void atLength(Vector3f place, Vector3fc from, float length, Springs state) {
        state.target.set(place).sub(from);
        if (state.target.lengthSquared() > SMALL) {
            place.set(from).fma(length / state.target.length(), state.target);
        }
    }

    /** Where a weight is, between the last step and this one when a frame ends part of the way through a step. */
    private static Vector3f point(Springs state, int index, float blend, Vector3f dest) {
        if (blend >= 1f || state.fixed(index)) {
            return dest.set(state.position[index]);
        }
        return state.previous[index].lerp(state.position[index], blend, dest);
    }

    /** One step of a sixtieth of a second: the springs pull, the weights move, and are put back in the plane. */
    private static void step(Springs s, float damping) {
        int count = s.bones.size();
        for (int i = 0; i < count; i++) {
            s.previous[i].set(s.position[i]);
            s.previousVelocity[i].set(s.velocity[i]);
            s.force[i].zero();
        }
        for (int k = 0; k < s.springs; k++) {
            int a = s.springA[k];
            int b = s.springB[k];
            boolean movesA = !s.fixed(a);
            boolean movesB = !s.fixed(b);
            if (!movesA && !movesB) {
                continue;
            }
            // two weights share a spring's pull; one weight and an end, the weight takes all of it
            float shareA = movesA ? (movesB ? 0.5f : 1f) : 0f;
            float shareB = movesB ? (movesA ? 0.5f : 1f) : 0f;
            s.target.set(s.previous[a]).sub(s.previous[b]);
            float distance = s.target.length();
            if (distance < SMALL) {
                continue;
            }
            float pull = (s.rest[k] - distance) / distance * s.coefficient[k];
            s.force[a].fma(pull * shareA, s.target);
            s.force[b].fma(-pull * shareB, s.target);
        }
        for (int i = 0; i < count; i++) {
            if (s.fixed(i)) {
                continue;
            }
            Vector3f velocity = s.velocity[i];
            velocity.set(s.previousVelocity[i]).fma(STEP, s.force[i]).fma(-damping, s.previousVelocity[i]);
            s.position[i].set(s.previous[i]).fma(STEP, velocity);
            if (s.plane) {
                float off = s.target.set(s.position[i]).sub(s.planePoint).dot(s.planeNormal);
                s.position[i].fma(-off, s.planeNormal);
            }
        }
        s.stepped = true;
    }

    /** Finds the chain again when the rig or its ends have changed. */
    private static void resolve(
            RigHierarchy h, RigElementKey startKey, RigElementKey endKey, Springs s, RigContext context) {
        if (s.hierarchy == h && s.topology == h.topologyVersion() && startKey.equals(s.start) && endKey.equals(s.end)) {
            return;
        }
        s.hierarchy = h;
        s.topology = h.topologyVersion();
        s.start = startKey;
        s.end = endKey;
        s.bones.clear();
        s.hierarchyStrength = Float.NaN;
        s.plane = false;
        s.timeLeft = 0f;
        s.stepped = false;
        RigTransformElement top = h.findTransform(startKey);
        RigTransformElement at = h.findTransform(endKey);
        if (top == null || at == null) {
            return;
        }
        while (at != null && at != top) {
            s.bones.add(0, at);
            at = at.firstParent();
        }
        if (at == null) {
            s.bones.clear();
            context.report(RigContext.Severity.WARNING, "Spring IK: " + endKey + " does not hang under " + startKey);
            return;
        }
        s.bones.add(0, top);
        int count = s.bones.size();
        if (count < 3) {
            s.bones.clear();
            context.report(RigContext.Severity.WARNING, "Spring IK: a chain is three bones or more");
            return;
        }
        // grown, never made again: a Java caller sharing one Springs over several chains switches chain every call
        // (a node in a graph loop gets a state of its own per turn)
        if (s.position.length < count) {
            s.position = grown(s.position, count);
            s.previous = grown(s.previous, count);
            s.velocity = grown(s.velocity, count);
            s.previousVelocity = grown(s.previousVelocity, count);
            s.force = grown(s.force, count);
            Trs[] transform = Arrays.copyOf(s.transform, count);
            for (int i = s.transform.length; i < count; i++) {
                transform[i] = new Trs();
            }
            s.transform = transform;
        }
        for (int i = 0; i < count; i++) {
            s.position[i].set(h.getGlobalTransform(s.bones.get(i), s.scratch).translation);
            s.previous[i].set(s.position[i]);
            s.velocity[i].zero();
            s.previousVelocity[i].zero();
        }
        int most = 3 * count;
        if (s.springA.length < most) {
            s.springA = new int[most];
            s.springB = new int[most];
            s.rest = new float[most];
            s.coefficient = new float[most];
        }
    }

    private static Vector3f[] grown(Vector3f[] points, int count) {
        Vector3f[] more = Arrays.copyOf(points, count);
        for (int i = points.length; i < count; i++) {
            more[i] = new Vector3f();
        }
        return more;
    }

    /** The springs: each bone to the next, and each bone between the ends to the first and to the last. */
    private static void makeSprings(RigHierarchy h, Springs s) {
        int count = s.bones.size();
        s.springs = 0;
        for (int i = 0; i < count - 1; i++) {
            Vector3f here = h.getInitialGlobalTransform(s.bones.get(i), s.scratch).translation;
            spring(s, i, i + 1, here.distance(initial(h, s, i + 1)), s.hierarchyStrength);
            if (i > 1 && s.rootStrength > SMALL && s.hierarchyStrength > SMALL) {
                float ratio = Math.max(0f, Math.min(1f, s.rootRatio));
                spring(s, i, 0, here.distance(initial(h, s, 0)) * ratio, s.rootStrength);
            }
            if (i > 0 && i < count - 2 && s.effectorStrength > SMALL && s.hierarchyStrength > SMALL) {
                float ratio = Math.max(0f, Math.min(1f, s.effectorRatio));
                spring(s, i, count - 1, here.distance(initial(h, s, count - 1)) * ratio, s.effectorStrength);
            }
        }
    }

    private static Vector3f initial(RigHierarchy h, Springs s, int bone) {
        return h.getInitialGlobalTransform(s.bones.get(bone), s.other).translation;
    }

    private static void spring(Springs s, int a, int b, float rest, float coefficient) {
        s.springA[s.springs] = a;
        s.springB[s.springs] = b;
        s.rest[s.springs] = rest;
        s.coefficient[s.springs] = coefficient;
        s.springs++;
    }
}
