package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.CcdIk;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.TwoBoneIK;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import com.lowdragmc.entitystudio.core.rigvm.ValueRef;
import java.util.Arrays;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The solvers that bend a limb or a chain of a rig's elements to reach a goal, and the nodes that work along a
 * chain. All of them work in the rig's own space.
 *
 * <p>A chain is given as a list of elements, the end that stays put first. A list with an element the rig has not
 * got is left alone.
 *
 * @implNote Unreal's {@code RigUnit_TwoBoneIKSimple}, {@code _CCDIK}, {@code _SlideChain},
 *     {@code _DistributeRotation} and {@code _ChainInfo}. Where this departs from it:
 *     <ul>
 *       <li>The lists of elements are looked up again when the list or the rig changes; most of Unreal's keep the
 *           first they were given.
 *       <li>Basic IK: the lower bone keeps its own size, where Unreal's takes the upper bone's; a lower bone's
 *           length worked out from the rig goes by that bone's own stretch, where Unreal's goes by the upper bone's.
 *       <li>CCDIK does not write to the parent of the chain's first element, which it never turns, and whether the
 *           reaching end is put on the goal is a pin, as it is on FABRIK; the limits of single elements are two
 *           lists.
 *       <li>Slide Chain measures the chain as it is each time, slides the same in both directions (Unreal's is a
 *           segment out one way), aims the axis it is told rather than always x, and does nothing for a slide of
 *           nothing.
 *       <li>Distribute Rotation takes its rotations and where along the chain each is as two lists, sees them change
 *           while it runs, and with one rotation gives every element that one.
 *       <li>Chain Info gives its segment as pins of its own and draws nothing: the drawing nodes do that.
 *     </ul>
 */
public final class RigIkUnits {

    private RigIkUnits() {}

    private static final String CATEGORY = "IK";
    private static final float SMALL = 1e-8f;

    private static void write(
            RigHierarchy h, RigTransformElement element, Trs target, float weight, boolean propagate, Trs a, Trs b) {
        if (weight >= 1f - SMALL) {
            h.setGlobalTransform(element, target, propagate);
            return;
        }
        h.getGlobalTransform(element, a);
        b.lerp(a, target, Math.max(weight, 0f));
        h.setGlobalTransform(element, b, propagate);
    }

    // --------------------------------------------------------------------------------------- two bones

    /** What {@link #basicIk} remembers: the elements as last found, and room to work in. */
    public static final class TwoBone {
        final CachedRigElement a = new CachedRigElement();
        final CachedRigElement b = new CachedRigElement();
        final CachedRigElement effector = new CachedRigElement();
        final CachedRigElement poleSpace = new CachedRigElement();
        final RigIk.TwoBoneWork work = new RigIk.TwoBoneWork();
        final Trs boneA = new Trs();
        final Trs boneB = new Trs();
        final Trs end = new Trs();
        final Trs current = new Trs();
        final Trs other = new Trs();
        final Vector3f pole = new Vector3f();
        final Vector3f local = new Vector3f();
        final Vector3f localEnd = new Vector3f();
    }

    /** How long a bone is as the rig starts out, stretched as the bone is now. */
    private static float restLength(RigHierarchy h, RigTransformElement from, RigTransformElement to, TwoBone s) {
        h.getInitialGlobalTransform(from, s.current);
        h.getInitialGlobalTransform(to, s.other);
        Vector3f delta = s.local.set(s.other.translation).sub(s.current.translation);
        if (s.current.scale.lengthSquared() > SMALL) {
            Vector3f was = s.current.scale;
            Vector3f now = h.getGlobalTransform(from, s.other).scale;
            delta.mul(ratio(now.x, was.x), ratio(now.y, was.y), ratio(now.z, was.z));
        }
        return delta.length();
    }

    private static float ratio(float now, float was) {
        return Math.abs(was) > SMALL ? now / was : 1f;
    }

    /**
     * Bends a limb of two bones so that its end reaches a goal: an arm to a hand's place, a leg to a foot's. The
     * upper bone stays where it is and turns; the elbow goes where the two lengths put it, on the side the pole
     * says.
     *
     * @param itemA               the upper bone
     * @param itemB               the lower bone, whose start is the elbow
     * @param effectorItem        what is at the end of the limb, if anything is to be put there: it is given the
     *                            goal's rotation and size, and the place the end comes to
     * @param effector            the goal, in the rig's space
     * @param primaryAxis         the axis of a bone's own that lies along it
     * @param secondaryAxis       the axis of a bone's own that faces the way the limb bends
     * @param secondaryAxisWeight how much of the turn that faces it that way is made
     * @param poleVector          what the elbow bends towards: a place
     * @param poleVectorKind      whether the pole is a place or a way to point; either is taken as a place, a way
     *                            to point only being turned and not moved out of the space it is given in
     * @param poleVectorSpace     the element the pole is given in the space of; none for the rig's own space
     * @param enableStretch       whether the bones lengthen as the goal comes out of reach
     * @param stretchStartRatio   how far out the goal is, as a share of the limb's length, when they start to
     * @param stretchMaximumRatio how many times their length they lengthen to at the most
     * @param weight              how much of the way the bones turn from how they were; the limb stays whole, so
     *                            with less than all of it the end is short of the goal
     * @param itemALength         the upper bone's length; nothing for what the rig has it as
     * @param itemBLength         the lower bone's length; nothing for what the rig has it as, which it can only be
     *                            told with something at the end of the limb
     * @param propagateToChildren whether what hangs under the bones moves with them
     */
    @RigUnit(id = "ik.basic_ik", name = "Basic IK", category = CATEGORY, keywords = "two bone,arm,leg,limb,reach")
    public static void basicIk(
            RigElementKey itemA,
            RigElementKey itemB,
            RigElementKey effectorItem,
            Trs effector,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc secondaryAxis,
            @RigUnit.Pin(value = "1") float secondaryAxisWeight,
            @RigUnit.Pin(value = "0, 0, 1") Vector3fc poleVector,
            @RigUnit.Pin(value = "DIRECTION") RigVectorKind poleVectorKind,
            RigElementKey poleVectorSpace,
            boolean enableStretch,
            @RigUnit.Pin(value = "0.75") float stretchStartRatio,
            @RigUnit.Pin(value = "1.25") float stretchMaximumRatio,
            @RigUnit.Pin(value = "1") float weight,
            float itemALength,
            float itemBLength,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State TwoBone state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigTransformElement a = state.a.setKey(itemA).resolveTransform(h);
        RigTransformElement b = state.b.setKey(itemB).resolveTransform(h);
        if (a == null || b == null || weight <= SMALL) {
            return;
        }
        RigTransformElement end = state.effector.setKey(effectorItem).resolveTransform(h);
        state.pole.set(poleVector);
        RigTransformElement space = state.poleSpace.setKey(poleVectorSpace).resolveTransform(h);
        if (space != null) {
            h.getGlobalTransform(space, state.current);
            state.current.rotation.transform(state.pole);
            if (poleVectorKind == RigVectorKind.LOCATION) {
                state.pole.add(state.current.translation);
            }
        }
        float lengthA = itemALength > SMALL ? itemALength : restLength(h, a, b, state);
        float lengthB = itemBLength > SMALL ? itemBLength : end == null ? 0f : restLength(h, b, end, state);
        if (lengthA < SMALL || lengthB < SMALL) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Basic IK: the lengths of the bones are not given, and there is nothing at the end of the limb"
                            + " to tell them by");
            return;
        }
        // the lower bone starts out turned as the upper one is, so that it rolls with it
        h.getGlobalTransform(a, state.boneA);
        h.getGlobalTransform(b, state.current);
        state.boneB.set(state.boneA);
        state.boneB.translation.set(state.current.translation);
        state.boneB.scale.set(state.current.scale);
        state.end.set(effector);
        RigIk.basicTwoBoneIk(
                state.boneA,
                state.boneB,
                state.end,
                state.pole,
                primaryAxis,
                secondaryAxis,
                secondaryAxisWeight,
                lengthA,
                lengthB,
                enableStretch,
                stretchStartRatio,
                stretchMaximumRatio,
                state.work);
        if (weight < 1f - SMALL) {
            // only the turning is blended: each bone carries the next as a bone does
            state.boneA.inverseTransformPosition(state.local.set(state.boneB.translation));
            state.boneB.inverseTransformPosition(state.localEnd.set(state.end.translation));
            h.getGlobalTransform(a, state.current).rotation.slerp(state.boneA.rotation, weight, state.boneA.rotation);
            h.getGlobalTransform(b, state.current).rotation.slerp(state.boneB.rotation, weight, state.boneB.rotation);
            if (end != null) {
                h.getGlobalTransform(end, state.current).rotation.slerp(state.end.rotation, weight, state.end.rotation);
            }
            state.boneB.translation.set(state.boneA.transformPosition(state.local));
            state.end.translation.set(state.boneB.transformPosition(state.localEnd));
        }
        h.setGlobalTransform(a, state.boneA, propagateToChildren);
        h.setGlobalTransform(b, state.boneB, propagateToChildren);
        if (end != null) {
            h.setGlobalTransform(end, state.end, propagateToChildren);
        }
    }

    /**
     * Where the elbow of a limb of two bones goes for its end to reach a goal, and where the end comes to: the
     * goal, or as near it as the limb reaches.
     *
     * @param root                where the limb starts
     * @param poleVector          a place the elbow bends towards
     * @param effector            the goal
     * @param enableStretch       whether the bones lengthen as the goal comes out of reach
     * @param stretchStartRatio   how far out the goal is, as a share of the limb's length, when they start to
     * @param stretchMaximumRatio how many times their length they lengthen to at the most
     * @param boneALength         the upper bone's length
     * @param boneBLength         the lower bone's length
     * @param elbow               where the elbow goes
     * @param result              where the end comes to
     */
    @RigUnit(
            id = "ik.basic_ik_positions",
            name = "Basic IK Positions",
            category = CATEGORY,
            keywords = "two bone,arm,leg,limb,reach",
            pure = true)
    public static void basicIkPositions(
            Vector3fc root,
            Vector3fc poleVector,
            Vector3fc effector,
            boolean enableStretch,
            @RigUnit.Pin(value = "0.75") float stretchStartRatio,
            @RigUnit.Pin(value = "1.25") float stretchMaximumRatio,
            @RigUnit.Pin(value = "1") float boneALength,
            @RigUnit.Pin(value = "1") float boneBLength,
            @RigUnit.Out Vector3f elbow,
            @RigUnit.Out Vector3f result,
            @RigUnit.State TwoBoneIK.Scratch state) {
        TwoBoneIK.solve(
                root,
                root,
                effector,
                poleVector,
                effector,
                boneALength,
                boneBLength,
                enableStretch,
                stretchStartRatio,
                stretchMaximumRatio,
                elbow,
                result,
                state);
    }

    /**
     * The three transforms of a limb of two bones bent to reach a goal: the root turned, the elbow placed and
     * turned, the end placed.
     *
     * @param root                the upper bone before it is bent
     * @param poleVector          a place the elbow bends towards
     * @param effector            the goal
     * @param primaryAxis         the axis of a bone's own that lies along it
     * @param secondaryAxis       the axis of a bone's own that faces the way the limb bends
     * @param secondaryAxisWeight how much of the turn that faces it that way is made
     * @param enableStretch       whether the bones lengthen as the goal comes out of reach
     * @param stretchStartRatio   how far out the goal is, as a share of the limb's length, when they start to
     * @param stretchMaximumRatio how many times their length they lengthen to at the most
     * @param boneALength         the upper bone's length
     * @param boneBLength         the lower bone's length
     * @param elbow               the lower bone before it is bent
     * @param rootResult          the upper bone, turned
     * @param elbowResult         the lower bone, placed and turned
     * @param effectorResult      the end: the goal's rotation and size where the end comes to
     */
    @RigUnit(
            id = "ik.basic_ik_transforms",
            name = "Basic IK Transforms",
            category = CATEGORY,
            keywords = "two bone,arm,leg,limb,reach",
            pure = true)
    public static void basicIkTransforms(
            Trs root,
            Vector3fc poleVector,
            Trs effector,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc secondaryAxis,
            @RigUnit.Pin(value = "1") float secondaryAxisWeight,
            boolean enableStretch,
            @RigUnit.Pin(value = "0.75") float stretchStartRatio,
            @RigUnit.Pin(value = "1.25") float stretchMaximumRatio,
            @RigUnit.Pin(value = "1") float boneALength,
            @RigUnit.Pin(value = "1") float boneBLength,
            Trs elbow,
            @RigUnit.Out Trs rootResult,
            @RigUnit.Out Trs elbowResult,
            @RigUnit.Out Trs effectorResult,
            @RigUnit.State RigIk.TwoBoneWork state) {
        rootResult.set(root);
        elbowResult.set(elbow);
        effectorResult.set(effector);
        RigIk.basicTwoBoneIk(
                rootResult,
                elbowResult,
                effectorResult,
                poleVector,
                primaryAxis,
                secondaryAxis,
                secondaryAxisWeight,
                boneALength,
                boneBLength,
                enableStretch,
                stretchStartRatio,
                stretchMaximumRatio,
                state);
    }

    // ---------------------------------------------------------------------------------------------- CCD

    /** What {@link #ccdik} remembers: the chain as last found, and the solver's own working room. */
    public static final class Ccd {
        final RigIk.Elements elements = new RigIk.Elements();
        final CcdIk.Chain chain = new CcdIk.Chain();
        final CcdIk.Scratch scratch = new CcdIk.Scratch();
        float[] limits = new float[0];
        final Trs global = new Trs();
        final Trs local = new Trs();
        final Trs previous = new Trs();
        final Trs blended = new Trs();
    }

    /**
     * Reaches a chain of elements for a goal by turning its joints one at a time, each so that the end swings
     * towards the goal, over and over: the chain curls onto the goal, which suits a finger, a tail, a neck. Each
     * joint can be kept from turning far.
     *
     * @param items                the chain, the end that stays put first and the end that reaches last; the last
     *                             is carried and does not turn
     * @param effectorTransform    where the reaching end should be, in the rig's space
     * @param precision            how near is near enough, in the rig's units
     * @param weight               how much of the solve to apply
     * @param maxIterations        the most passes to make over the chain
     * @param startFromTail        whether a pass goes from the reaching end back, so that the end does most of the
     *                             reaching, or from the other end out, so that the whole chain swings
     * @param baseRotationLimit    the most a joint turns in one pass, in degrees; and, when any joint is given a
     *                             limit of its own, the most each of the others turns in all
     * @param rotationLimitItems   the joints that have a limit of their own
     * @param rotationLimits       for each of those, the most it turns in all, in degrees
     * @param propagateToChildren  whether what hangs under the chain moves with it
     * @param setEffectorTransform whether the reaching end is then put where the goal is, turned and sized as the
     *                             goal is, even where the chain could not reach
     */
    @RigUnit(id = "ik.ccdik", name = "CCDIK", category = CATEGORY, keywords = "ik,reach,chain,solver,cyclic")
    public static void ccdik(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            Trs effectorTransform,
            @RigUnit.Pin(value = "0.01") float precision,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "10") int maxIterations,
            @RigUnit.Pin(value = "true") boolean startFromTail,
            @RigUnit.Pin(value = "30") float baseRotationLimit,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray rotationLimitItems,
            @RigUnit.Pin(elements = float.class) RigArray rotationLimits,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.Pin(value = "true") boolean setEffectorTransform,
            @RigUnit.State Ccd state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigIk.Elements elements = state.elements;
        if (weight <= SMALL || !elements.resolve(h, items, 1)) {
            return;
        }
        int count = elements.count;
        // the solver's first link is what the chain hangs under, which it turns everything else about
        CcdIk.Chain chain = state.chain;
        chain.clear();
        h.getParentTransform(elements.chain[0], false, state.previous);
        chain.add(state.previous, state.previous);
        for (int i = 0; i < count; i++) {
            h.getGlobalTransform(elements.chain[i], state.global);
            state.local.relativeTo(state.global, state.previous);
            chain.add(state.global, state.local);
            state.previous.set(state.global);
        }
        if (state.limits.length < count + 1) {
            state.limits = new float[count + 1];
        }
        Arrays.fill(state.limits, 0, count + 1, baseRotationLimit);
        for (int j = 0, n = rotationLimitItems.size(); j < n; j++) {
            RigElementKey key = rotationLimitItems.get(j);
            for (int i = 0; i < count; i++) {
                if (elements.keys[i].equals(key)) {
                    state.limits[i + 1] = j < rotationLimits.size()
                            ? rotationLimits.getFloat(j)
                            : CcdIk.DEFAULT_ROTATION_LIMIT_DEGREES;
                }
            }
        }
        boolean moved = CcdIk.solve(
                chain,
                effectorTransform.translation,
                precision,
                maxIterations,
                startFromTail,
                rotationLimitItems.size() > 0,
                state.limits,
                state.scratch);
        if (moved) {
            for (int i = 0; i < count; i++) {
                write(
                        h,
                        elements.chain[i],
                        chain.transform(i + 1),
                        weight,
                        propagateToChildren,
                        state.global,
                        state.blended);
            }
        }
        if (setEffectorTransform) {
            write(
                    h,
                    elements.chain[count - 1],
                    effectorTransform,
                    weight,
                    propagateToChildren,
                    state.global,
                    state.blended);
        }
    }

    // -------------------------------------------------------------------------------------- along a chain

    /** What a node that works along a chain remembers: the chain as last found, and room to work in. */
    public static final class Along {
        final RigIk.Elements elements = new RigIk.Elements();
        Trs[] transforms = new Trs[0];
        Trs[] blended = new Trs[0];
        float[] at = new float[0];
        float[] initialAt = new float[0];
        int[] order = new int[0];
        final Trs local = new Trs();
        final Trs other = new Trs();
        final Vector3f axis = new Vector3f();
        final Vector3f along = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        final Quaternionf from = new Quaternionf();
        final Quaternionf to = new Quaternionf();

        void ensure(int count) {
            if (transforms.length < count) {
                int had = transforms.length;
                transforms = Arrays.copyOf(transforms, count);
                blended = Arrays.copyOf(blended, count);
                for (int i = had; i < count; i++) {
                    transforms[i] = new Trs();
                    blended[i] = new Trs();
                }
                at = new float[count];
                initialAt = new float[count];
            }
        }

        /** Reads where the elements are and how far along the chain each is; gives the chain's length. */
        float measure(RigHierarchy h, boolean initial) {
            int count = elements.count;
            ensure(count);
            float[] far = initial ? initialAt : at;
            far[0] = 0f;
            for (int i = 0; i < count; i++) {
                Trs transform = initial ? other : transforms[i];
                if (initial) {
                    h.getInitialGlobalTransform(elements.chain[i], transform);
                } else {
                    h.getGlobalTransform(elements.chain[i], transform);
                }
                if (i > 0) {
                    far[i] = far[i - 1] + transform.translation.distance(local.translation);
                }
                local.translation.set(transform.translation);
            }
            return far[count - 1];
        }
    }

    /**
     * Slides a chain of elements along itself: each goes to where the chain was some way further along, towards the
     * end that stays put or away from it, and is turned to point down the chain as it is then. Past either end of
     * the chain they gather at that end.
     *
     * @param items               the chain, two elements or more
     * @param slideAmount         how far to slide, in lengths of the chain: more than nothing towards its first
     *                            element, less away from it
     * @param primaryAxis         the axis of an element's own that points at the next
     * @param propagateToChildren whether what hangs under the chain moves with it
     */
    @RigUnit(id = "ik.slide_chain", name = "Slide Chain", category = CATEGORY, keywords = "tail,spine,shift")
    public static void slideChain(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            float slideAmount,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Along state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (Math.abs(slideAmount) < SMALL || !state.elements.resolve(h, items, 2)) {
            return;
        }
        int count = state.elements.count;
        float length = state.measure(h, false);
        if (length < SMALL) {
            return;
        }
        float[] at = state.at;
        for (int i = 0; i < count; i++) {
            float to = Math.max(0f, Math.min(length, at[i] - slideAmount * length));
            int segment = 0;
            while (segment < count - 2 && at[segment + 1] < to) {
                segment++;
            }
            float span = at[segment + 1] - at[segment];
            state.blended[i].lerp(
                    state.transforms[segment],
                    state.transforms[segment + 1],
                    span > SMALL ? (to - at[segment]) / span : 0f);
        }
        for (int i = 0; i < count - 1; i++) {
            Trs bone = state.blended[i];
            bone.rotation.transform(primaryAxis, state.axis);
            state.along.set(state.blended[i + 1].translation).sub(bone.translation);
            if (IkMath.safeNormalize(state.axis) && IkMath.safeNormalize(state.along)) {
                IkMath.findBetweenNormals(state.axis, state.along, state.turn);
                state.turn.mul(bone.rotation, bone.rotation).normalize();
            }
        }
        for (int i = 0; i < count; i++) {
            h.setGlobalTransform(state.elements.chain[i], state.blended[i], propagateToChildren);
        }
    }

    /**
     * Spreads rotations along a chain of elements: each element is turned, in its own frame, by the rotation that
     * belongs to where along the chain it is, between the rotations given for the places either side of it. Because
     * each is turned in its own frame the turns add up down the chain: a twist given to the end of an arm, shared
     * out over the bones of the forearm.
     *
     * @param items            the chain; where along it an element is goes by its place in the list
     * @param rotations        the rotations
     * @param ratios           where along the chain each rotation belongs, from 0 at the first element to 1 at the
     *                         last; one with none given belongs at the first
     * @param rotationEaseType how the turn goes from one rotation to the next
     * @param weight           how much of the turn each element is given
     */
    @RigUnit(
            id = "ik.distribute_rotation",
            name = "Distribute Rotation",
            category = CATEGORY,
            keywords = "twist bones,spread,share,roll")
    public static void distributeRotation(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(elements = Quaternionf.class) RigArray rotations,
            @RigUnit.Pin(elements = float.class) RigArray ratios,
            RigEasingType rotationEaseType,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Along state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        int given = rotations.size();
        if (weight <= SMALL || given == 0 || !state.elements.resolve(h, items, 2)) {
            return;
        }
        // the rotations in the order of where along the chain they belong
        if (state.order.length < given) {
            state.order = new int[given];
        }
        int[] order = state.order;
        for (int i = 0; i < given; i++) {
            int j = i;
            for (float ratio = ratioAt(ratios, i); j > 0 && ratioAt(ratios, order[j - 1]) > ratio; j--) {
                order[j] = order[j - 1];
            }
            order[j] = i;
        }
        int count = state.elements.count;
        float share = Math.min(weight, 1f);
        for (int i = 0; i < count; i++) {
            float where = i / (count - 1f);
            int upper = 0;
            while (upper < given && ratioAt(ratios, order[upper]) <= where) {
                upper++;
            }
            // upper is the first rotation that belongs past this element
            Quaternionf turn = state.turn;
            if (upper == 0) {
                turn.set(rotations.<Quaternionf>get(order[0])).normalize();
            } else if (upper == given) {
                turn.set(rotations.<Quaternionf>get(order[given - 1])).normalize();
            } else {
                float before = ratioAt(ratios, order[upper - 1]);
                float after = ratioAt(ratios, order[upper]);
                float t = after - before > SMALL ? rotationEaseType.ease((where - before) / (after - before)) : 0f;
                state.from.set(rotations.<Quaternionf>get(order[upper - 1])).normalize();
                state.to.set(rotations.<Quaternionf>get(order[upper])).normalize();
                state.from.slerp(state.to, t, turn);
            }
            RigTransformElement element = state.elements.chain[i];
            h.getLocalTransform(element, state.local);
            state.local.rotation.mul(turn, state.to);
            state.local.rotation.slerp(state.to, share).normalize();
            h.setLocalTransform(element, state.local, true);
        }
    }

    private static float ratioAt(RigArray ratios, int index) {
        return index < ratios.size() ? Math.max(0f, Math.min(1f, ratios.getFloat(index))) : 0f;
    }

    /**
     * What there is to know of a place part of the way along a chain of elements: the transform there, between the
     * two elements either side of it, how long the chain is, and how much it is stretched from how the rig starts
     * out.
     *
     * @param items                 the chain, two elements or more
     * @param param                 how far along, from 0 at the first element to 1 at the last
     * @param calculateStretch      whether to work out how much the chain is stretched; otherwise that is given as
     *                              not at all
     * @param initial               whether to go by the chain as the rig starts out rather than as it is now
     * @param interpolatedTransform the transform at that place
     * @param chainLength           how long the chain is
     * @param paramLength           how far along the place is, as a length
     * @param chainStretchFactor    how many times its starting length the chain is
     * @param segmentIndex          which stretch between two elements the place is on, counted from zero
     * @param segmentLength         how long that stretch is
     * @param segmentParam          how far along that stretch the place is, from 0 to 1
     * @param segmentParamLength    the same as a length
     * @param segmentStartItem      the element that stretch starts at
     * @param segmentEndItem        the element it ends at
     * @param segmentStretchFactor  how many times its starting length that stretch is
     */
    @RigUnit(
            id = "ik.chain_info",
            name = "Chain Info",
            category = CATEGORY,
            keywords = "length,stretch,along,segment",
            pure = true)
    public static void chainInfo(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            float param,
            @RigUnit.Pin(value = "true") boolean calculateStretch,
            boolean initial,
            @RigUnit.Out Trs interpolatedTransform,
            @RigUnit.Out FloatRef chainLength,
            @RigUnit.Out FloatRef paramLength,
            @RigUnit.Out FloatRef chainStretchFactor,
            @RigUnit.Out IntRef segmentIndex,
            @RigUnit.Out FloatRef segmentLength,
            @RigUnit.Out FloatRef segmentParam,
            @RigUnit.Out FloatRef segmentParamLength,
            @RigUnit.Out ValueRef<RigElementKey> segmentStartItem,
            @RigUnit.Out ValueRef<RigElementKey> segmentEndItem,
            @RigUnit.Out FloatRef segmentStretchFactor,
            @RigUnit.State Along state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        interpolatedTransform.identity();
        chainLength.value = paramLength.value = segmentLength.value = segmentParam.value = 0f;
        segmentParamLength.value = 0f;
        chainStretchFactor.value = segmentStretchFactor.value = 1f;
        segmentIndex.value = 0;
        segmentStartItem.value = segmentEndItem.value = RigElementKey.NONE;
        if (!state.elements.resolve(h, items, 2)) {
            if (items.size() < 2) {
                context.report(RigContext.Severity.WARNING, "Chain Info: a chain is two elements or more");
            }
            return;
        }
        int count = state.elements.count;
        float startedAs = calculateStretch || initial ? state.measure(h, true) : 0f;
        float length = state.measure(h, false);
        float[] at = initial ? state.initialAt : state.at;
        if (initial) {
            length = startedAs;
        }
        float to = param * length;
        int segment = 0;
        while (segment < count - 2 && at[segment + 1] < to) {
            segment++;
        }
        float span = at[segment + 1] - at[segment];
        chainLength.value = length;
        paramLength.value = to;
        segmentIndex.value = segment;
        segmentLength.value = span;
        segmentParamLength.value = to - at[segment];
        segmentParam.value = span > SMALL ? (to - at[segment]) / span : 0f;
        segmentStartItem.value = state.elements.keys[segment];
        segmentEndItem.value = state.elements.keys[segment + 1];
        if (calculateStretch && !initial) {
            float spanStartedAs = state.initialAt[segment + 1] - state.initialAt[segment];
            chainStretchFactor.value = startedAs > SMALL ? length / startedAs : 1f;
            segmentStretchFactor.value = spanStartedAs > SMALL ? span / spanStartedAs : 1f;
        }
        RigTransformElement from = state.elements.chain[segment];
        RigTransformElement next = state.elements.chain[segment + 1];
        if (initial) {
            h.getInitialGlobalTransform(from, state.local);
            h.getInitialGlobalTransform(next, state.other);
        } else {
            h.getGlobalTransform(from, state.local);
            h.getGlobalTransform(next, state.other);
        }
        interpolatedTransform.lerp(state.local, state.other, segmentParam.value);
    }
}
