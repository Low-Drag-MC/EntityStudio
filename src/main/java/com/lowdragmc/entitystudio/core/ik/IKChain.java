package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A leg as a chain of joints that reaches for a goal</b> — Unreal's {@code FIKChain}
 * ({@code AnimNode_LegIK.cpp:218-804}), the solver under Leg IK.
 *
 * <p>Links run <b>from the foot to the hip</b>: link 0 is the end effector, the last link is the
 * root, and each link's {@code length} is the bone from it to its parent (the root's is 0). Three
 * ways to reach, chosen by the chain and the goal ({@code ReachTarget}):
 * <ul>
 *   <li>two links or fewer, or a goal out of reach without soft IK: every link laid along the
 *       straight line to the goal;</li>
 *   <li>exactly three links: the two-bone solve, with the <b>remembered bend direction</b> —
 *       when the leg is nearly straight the pose cannot say which way the knee goes, so the last
 *       direction that could is reused, re-oriented by the hinge axis. Unreal does this instead of
 *       asking for a pole vector "so we carry over the pole vector that animators use", and it is
 *       exactly the case of a character standing on a block's edge with the leg locked;</li>
 *   <li>more: FABRIK, with the minimum-angle constraints and the averaged forward/backward pull.</li>
 * </ul>
 *
 * <p>The console variables Unreal reads are constants here at their defaults:
 * {@code TargetReachStepPercent} 0.7, {@code PullDistribution} 0.5, {@code AveragePull} on,
 * {@code EnableTwoBone} on.
 *
 * <p>Per graph instance, because the remembered bend direction is state; the arrays are sized on
 * first use and kept, so a frame allocates nothing — the two scratch chains the averaged pull
 * needs (Unreal copies the chain twice per iteration) are members too.
 */
public final class IKChain {

    private static final float TARGET_REACH_STEP_PERCENT = 0.7f;
    private static final float PULL_DISTRIBUTION = 0.5f;

    private Vector3f[] location = new Vector3f[0];
    private float[] length = new float[0];
    private Vector3f[] linkAxisZ = new Vector3f[0];
    private Vector3f[] realBendDir = new Vector3f[0];
    private Vector3f[] baseBendDir = new Vector3f[0];
    private int numLinks;
    private float totalChainLength;
    private final Vector3f hingeRotationAxis = new Vector3f();
    private boolean enableRotationLimit;
    private float minRotationAngleRadians;
    private boolean initialized;

    // scratch
    private final Vector3f a = new Vector3f();
    private final Vector3f b = new Vector3f();
    private final Vector3f c = new Vector3f();
    private final Vector3f d = new Vector3f();
    private final Vector3f e = new Vector3f();
    private final Quaternionf q = new Quaternionf();
    private final Vector3f rootTarget = new Vector3f();
    private final Vector3f finalTarget = new Vector3f();
    private IKChain forwardPull;
    private IKChain backwardPull;

    public int numLinks() {
        return numLinks;
    }

    public Vector3f location(int link) {
        return location[link];
    }

    public float length(int link) {
        return length[link];
    }

    public float maximumReach() {
        return totalChainLength;
    }

    /**
     * {@code InitializeFromLegData}: the links from the leg's current component-space positions,
     * foot first, root last; the lengths measured from that pose.
     *
     * @param positions        the leg's bones, foot first, root last
     * @param count            how many of them
     * @param hingeAxis        the hinge axis in component space, or zero for none
     * @param rotationLimit    whether the minimum-angle constraint applies
     * @param minRotationAngle degrees, clamped to 0..90
     */
    public void initialize(
            Vector3f[] positions, int count, Vector3fc hingeAxis, boolean rotationLimit, float minRotationAngle) {
        if (location.length != count) {
            location = grow(count);
            linkAxisZ = grow(count);
            realBendDir = grow(count);
            baseBendDir = grow(count);
            length = new float[count];
        }
        totalChainLength = 0f;
        for (int i = 0; i < count - 1; i++) {
            float boneLength = positions[i].distance(positions[i + 1]);
            location[i].set(positions[i]);
            length[i] = boneLength;
            totalChainLength += boneLength;
        }
        location[count - 1].set(positions[count - 1]);
        length[count - 1] = 0f;
        numLinks = count;
        enableRotationLimit = rotationLimit;
        if (rotationLimit) {
            float clamped = minRotationAngle < 0f ? 0f : Math.min(minRotationAngle, 90f);
            minRotationAngleRadians = (float) Math.toRadians(clamped);
        }
        hingeRotationAxis.set(hingeAxis);
        initialized = true;
    }

    private static Vector3f[] grow(int count) {
        Vector3f[] array = new Vector3f[count];
        for (int i = 0; i < count; i++) {
            array[i] = new Vector3f();
        }
        return array;
    }

    /** {@code ReachTarget}: moves the links so the foot reaches (or reaches for) the goal. */
    public void reachTarget(
            Vector3fc target, float reachPrecision, int maxIterations, float softPercentLength, float softAlpha) {
        if (!initialized) {
            return;
        }
        Vector3f root = location[numLinks - 1];
        // optionally soften the goal so the knee does not pop at full extension
        finalTarget.set(target);
        boolean usingSoftIK = softPercentLength < 1f && softAlpha > 0f;
        if (usingSoftIK) {
            IkMath.softenEffector(root, totalChainLength, softPercentLength, softAlpha, finalTarget, a);
        }
        boolean reachable = root.distanceSquared(target) < totalChainLength * totalChainLength;
        boolean twoOrFewer = numLinks <= 2;
        if (twoOrFewer || (!reachable && !usingSoftIK)) {
            // out of reach: straight towards it
            a.set(target).sub(root);
            IkMath.safeNormalize(a);
            orientAllLinksToDirection(a);
        } else if (numLinks == 3) {
            solveTwoBoneIK(finalTarget);
        } else {
            solveFABRIK(finalTarget, reachPrecision, maxIterations);
        }
    }

    /** {@code ApplyTwistOffset}: turns the middle links about the foot→root line by {@code degrees}. */
    public void applyTwistOffset(float degrees) {
        Vector3f head = location[0];
        a.set(location[numLinks - 1]).sub(head);
        IkMath.safeNormalize(a);
        q.rotationAxis((float) Math.toRadians(degrees), a);
        for (int i = 1; i < numLinks - 1; i++) {
            Vector3f link = location[i];
            b.set(link).sub(head);
            q.transform(b);
            link.set(head).add(b);
        }
    }

    private void orientAllLinksToDirection(Vector3fc direction) {
        for (int i = numLinks - 2; i >= 0; i--) {
            location[i].set(location[i + 1]).fma(length[i], direction);
        }
    }

    /** The three-link case, with the remembered bend direction — {@code FIKChain::SolveTwoBoneIK}. */
    private void solveTwoBoneIK(Vector3fc target) {
        Vector3f pA = location[0]; // foot
        Vector3f pB = location[1]; // knee
        Vector3f pC = location[2]; // hip / root

        // move the foot directly to the goal
        pA.set(target);

        Vector3f hipToFoot = a.set(pA).sub(pC);
        // the law of cosines: the goal is reachable and the leg is already in the right plane
        float upper = length[1]; // hip to knee
        float reach = hipToFoot.length(); // hip to foot
        float lower = length[0]; // knee to foot
        float twoAB = 2f * upper * reach;
        float cosC = Math.abs(twoAB) > IkMath.SMALL ? (upper * upper + reach * reach - lower * lower) / twoAB : 0f;
        float angleC = (float) Math.acos(cosC < -1f ? -1f : Math.min(cosC, 1f));

        // project the knee onto the hip→foot line
        Vector3f hipToFootDir = b;
        if (Math.abs(reach) > IkMath.SMALL) {
            hipToFootDir.set(hipToFoot).div(reach);
        } else {
            hipToFootDir.set(0f, 0f, 0f);
        }
        Vector3f hipToKnee = c.set(pB).sub(pC);
        float alongLine = hipToKnee.dot(hipToFootDir);
        Vector3f projKnee = d.set(pC).fma(alongLine, hipToFootDir);
        Vector3f bendDir = e.set(pB).sub(projKnee);
        if (bendDir.lengthSquared() < IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            bendDir.set(0f, 0f, 0f);
        } else {
            bendDir.normalize();
        }

        // With a hinge axis the bend direction is remembered, for the frames the pose cannot say —
        // "we do this instead of using an explicit one, so we carry over the pole vector that
        // animators use"
        if (hingeRotationAxis.lengthSquared() > 0f
                && hipToFootDir.lengthSquared() > 0f
                && Math.abs(upper) > IkMath.SMALL) {
            float kneeBendDot = hipToKnee.dot(hipToFootDir) / upper;
            Vector3f cachedReal = realBendDir[1];
            Vector3f cachedBase = baseBendDir[1];
            if (bendDir.lengthSquared() > 0f && kneeBendDot < 0.99f) {
                // a real bend: remember it, and the frame it was measured in
                cachedReal.set(bendDir);
                hingeRotationAxis.cross(hipToFootDir, cachedBase);
            } else if (cachedReal.lengthSquared() > 0f) {
                // too straight to tell: the remembered direction, re-oriented as the hinge turned
                Vector3f currentBase = c; // hipToKnee is not needed past this point
                hingeRotationAxis.cross(hipToFootDir, currentBase);
                // ⚠️ Handed on as they come, the way Unreal hands on its own
                // HingeRotationAxis ^ HipToFootDir (AnimNode_LegIK.cpp:389-391): FindBetweenNormals
                // wants unit vectors and turns by less than the full angle when given shorter ones,
                // and that under-turn is part of how the remembered bend direction behaves there.
                IkMath.findBetweenNormals(cachedBase, currentBase, q);
                bendDir.set(cachedReal);
                q.transform(bendDir);
            }
        }

        // NewKnee = hip + a × (dir × cos C + bend × sin C)
        pB.set(pC).fma(upper * cosC, hipToFootDir).fma(upper * (float) Math.sin(angleC), bendDir);
    }

    // ---- FABRIK, for legs of more than two bones

    private void solveFABRIK(Vector3fc target, float reachPrecisionIn, int maxIterationsIn) {
        float reachPrecision = Math.max(reachPrecisionIn, IkMath.KINDA_SMALL);
        rootTarget.set(location[numLinks - 1]);

        float slop = location[0].distance(target);
        if (!(slop > reachPrecision || enableRotationLimit)) {
            return;
        }
        if (enableRotationLimit) {
            // the foot was already aligned with the goal, so this is a 2D solve on one plane
            Vector3f planeNormal = findPlaneNormal(rootTarget, target, a);
            for (int i = 1; i < numLinks - 1; i++) {
                Vector3f childAxisX = b.set(location[i - 1]).sub(location[i]);
                IkMath.safeNormalize(childAxisX);
                Vector3f childAxisY = planeNormal.cross(childAxisX, c);
                Vector3f parentAxisX = d.set(location[i + 1]).sub(location[i]);
                IkMath.safeNormalize(parentAxisX);
                // orient Z so that childAxisY points 'up' and gives positive sines
                if (parentAxisX.dot(childAxisY) > 0f) {
                    linkAxisZ[i].set(planeNormal);
                } else {
                    linkAxisZ[i].set(planeNormal).negate();
                }
            }
        }

        // re-position the limb to distribute the pull between foot and hip
        Vector3f pull = a.set(target)
                .sub(location[0])
                .mul(PULL_DISTRIBUTION)
                .fma(1f - PULL_DISTRIBUTION, b.set(rootTarget).sub(location[numLinks - 1]));
        for (int i = 0; i < numLinks; i++) {
            location[i].add(pull);
        }

        int iteration = 1;
        int maxIterations = Math.max(maxIterationsIn, 1);
        do {
            float previousSlop = slop;
            // pull averaging only shows on more than two bones
            if (numLinks > 3 && slop > 1f) {
                forwardPull = copyInto(forwardPull);
                forwardPull.forwardReach(target);
                backwardPull = copyInto(backwardPull);
                backwardPull.backwardReach(rootTarget);
                for (int i = 0; i < numLinks; i++) {
                    location[i]
                            .set(forwardPull.location[i])
                            .add(backwardPull.location[i])
                            .mul(0.5f);
                }
            } else {
                forwardReach(target);
                backwardReach(rootTarget);
            }
            slop = location[0].distance(target) + location[numLinks - 1].distance(rootTarget);
            // not getting closer: a deadlock, stop
            if (slop > previousSlop) {
                break;
            }
        } while (slop > reachPrecision && ++iteration < maxIterations);

        // the root goes back where it was
        if (!IkMath.nearlyEqual(location[numLinks - 1], rootTarget, IkMath.KINDA_SMALL)) {
            backwardReach(rootTarget);
        }
        // reached: land exactly
        if (slop <= reachPrecision) {
            location[0].set(target);
        }
    }

    /** A copy of this chain's links and constants, into a scratch chain that is made once. */
    private IKChain copyInto(IKChain scratch) {
        if (scratch == null) {
            scratch = new IKChain();
        }
        if (scratch.location.length != numLinks) {
            scratch.location = grow(numLinks);
            scratch.linkAxisZ = grow(numLinks);
            scratch.realBendDir = grow(numLinks);
            scratch.baseBendDir = grow(numLinks);
            scratch.length = new float[numLinks];
        }
        for (int i = 0; i < numLinks; i++) {
            scratch.location[i].set(location[i]);
            scratch.linkAxisZ[i].set(linkAxisZ[i]);
            scratch.length[i] = length[i];
        }
        scratch.numLinks = numLinks;
        scratch.enableRotationLimit = enableRotationLimit;
        scratch.minRotationAngleRadians = minRotationAngleRadians;
        scratch.initialized = true;
        return scratch;
    }

    private Vector3f findPlaneNormal(Vector3fc root, Vector3fc target, Vector3f dest) {
        Vector3f axisX = b.set(target).sub(root);
        IkMath.safeNormalize(axisX);
        for (int i = numLinks - 2; i >= 0; i--) {
            Vector3f axisY = c.set(location[i]).sub(root);
            IkMath.safeNormalize(axisY);
            axisX.cross(axisY, dest);
            if (dest.lengthSquared() > IkMath.SMALL) {
                return dest.normalize();
            }
        }
        // every link on one line
        return dest.set(0f, 1f, 0f);
    }

    /** {@code FABRIK_ForwardReach}: the foot goes to the goal and the chain follows it up. */
    private void forwardReach(Vector3fc target) {
        Vector3f toTarget = a.set(target).sub(location[0]);
        float size = toTarget.length();
        Vector3f dir = size > 0f ? toTarget.div(size) : toTarget.set(0f, 0f, 0f);
        // compressing the chain: limit the step, or a target pushed past a parent flips the bone
        float displacement = size;
        for (int i = 1; i < numLinks; i++) {
            Vector3f toParent = b.set(location[i]).sub(location[0]);
            float parentDisplacement = toParent.dot(dir);
            if (parentDisplacement > 0f) {
                displacement = Math.min(displacement, parentDisplacement * TARGET_REACH_STEP_PERCENT);
            }
        }
        location[0].fma(displacement, dir);
        for (int i = 1; i < numLinks; i++) {
            Vector3f child = location[i - 1];
            Vector3f current = location[i];
            Vector3f along = b.set(current).sub(child);
            IkMath.safeNormalize(along);
            current.set(child).fma(length[i - 1], along);
            if (enableRotationLimit) {
                applyLinkConstraintsForward(i);
            }
        }
    }

    /** {@code FABRIK_BackwardReach}: the root goes back to the hip and the chain follows it down. */
    private void backwardReach(Vector3fc rootTargetLocation) {
        Vector3f rootLink = location[numLinks - 1];
        Vector3f toTarget = a.set(rootTargetLocation).sub(rootLink);
        float size = toTarget.length();
        Vector3f dir = size > 0f ? toTarget.div(size) : toTarget.set(0f, 0f, 0f);
        float displacement = size;
        // ⚠️ Unreal's loop reads the same link every iteration (Links[NumLinks - 2]); ported as is
        for (int i = numLinks - 2; i >= 0; i--) {
            Vector3f rootToChild = b.set(location[numLinks - 2]).sub(rootLink);
            float childDisplacement = rootToChild.dot(dir);
            if (childDisplacement > 0f) {
                displacement = Math.min(displacement, childDisplacement * TARGET_REACH_STEP_PERCENT);
            }
        }
        rootLink.fma(displacement, dir);
        for (int i = numLinks - 1; i >= 1; i--) {
            Vector3f current = location[i];
            Vector3f child = location[i - 1];
            Vector3f along = b.set(child).sub(current);
            IkMath.safeNormalize(along);
            child.set(current).fma(length[i - 1], along);
            if (enableRotationLimit) {
                applyLinkConstraintsBackward(i);
            }
        }
    }

    private void applyLinkConstraintsForward(int link) {
        if (link <= 0 || link >= numLinks - 1) {
            return;
        }
        Vector3f child = location[link - 1];
        Vector3f current = location[link];
        Vector3f parent = location[link + 1];
        Vector3f childAxisX = b.set(child).sub(current);
        IkMath.safeNormalize(childAxisX);
        Vector3f childAxisY = linkAxisZ[link].cross(childAxisX, c);
        Vector3f parentAxisX = d.set(parent).sub(current);
        IkMath.safeNormalize(parentAxisX);
        float parentCos = parentAxisX.dot(childAxisX);
        float parentSin = parentAxisX.dot(childAxisY);
        boolean needsReorient = parentSin < 0f || parentCos > Math.cos(minRotationAngleRadians);
        if (needsReorient) {
            if (parentCos > 0f) {
                // folding over itself: enforce the minimum angle
                float cos = (float) Math.cos(minRotationAngleRadians);
                float sin = (float) Math.sin(minRotationAngleRadians);
                parent.set(current).fma(length[link] * cos, childAxisX).fma(length[link] * sin, childAxisY);
            } else {
                // opening up: a full straight line is allowed
                parent.set(current).fma(-length[link], childAxisX);
            }
        }
    }

    private void applyLinkConstraintsBackward(int link) {
        if (link <= 0 || link >= numLinks - 1) {
            return;
        }
        Vector3f child = location[link - 1];
        Vector3f current = location[link];
        Vector3f parent = location[link + 1];
        Vector3f parentAxisX = b.set(parent).sub(current);
        IkMath.safeNormalize(parentAxisX);
        Vector3f parentAxisY = linkAxisZ[link].cross(parentAxisX, c);
        Vector3f childAxisX = d.set(child).sub(current);
        IkMath.safeNormalize(childAxisX);
        float childCos = childAxisX.dot(parentAxisX);
        float childSin = childAxisX.dot(parentAxisY);
        boolean needsReorient = childSin > 0f || childCos > Math.cos(minRotationAngleRadians);
        if (needsReorient) {
            if (childCos > 0f) {
                float cos = (float) Math.cos(minRotationAngleRadians);
                float sin = (float) Math.sin(minRotationAngleRadians);
                child.set(current).fma(length[link - 1] * cos, parentAxisX).fma(-length[link - 1] * sin, parentAxisY);
            } else {
                child.set(current).fma(-length[link - 1], parentAxisX);
            }
        }
    }
}
