package com.lowdragmc.entitystudio.core.skeleton;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.WeakHashMap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Immutable mapping and reference-pose correction table between a source {@link Skeleton} (the rig a clip was authored
 * on) and a target {@link Skeleton} (the rig playing it), matching Unreal's {@code FSkeletonRemapping} (doc 23 §2.2).
 *
 * <p>Matching is by joint name, except that joint {@code 0} (root) always maps to joint {@code 0} even if the two
 * skeletons name their root differently ({@code SkeletonRemapping.cpp:81}).
 *
 * <p>Rotation retargeting preserves the component-space (model-space) delta relative to bind pose:
 * <pre>
 *   L_target = (P_target⁻¹ · P_source) · L_source · (C_source⁻¹ · C_target)
 * </pre>
 * where {@code P} is the parent's model-space bind rotation and {@code C = P · R} is the joint's own model-space bind
 * rotation. When {@code L_source == R_source}, {@code L_target == R_target}.
 *
 * <p>Cached by {@code (source, target)} instance identity via weak references so re-imported skeletons are collected
 * and never return stale tables.
 */
public final class SkeletonRemapping {
    private static final float EPSILON = 1e-4f;
    private static final float ROT_EPSILON = 1e-5f;

    /** Two-level weak cache keyed by skeleton object identity. */
    private static final WeakHashMap<Skeleton, WeakHashMap<Skeleton, WeakReference<SkeletonRemapping>>> CACHE =
            new WeakHashMap<>();

    private final int[] sourceToTarget;
    private final int[] targetToSource;
    /** Per target joint: {@code P_target⁻¹ · P_source}. */
    private final Quaternionf[] parentToTarget;
    /** Per target joint: {@code C_source⁻¹ · C_target}. */
    private final Quaternionf[] boneToTarget;
    /** Per target joint: {@code |targetBindT| / |sourceBindT|} (or 1 when source length is near zero). */
    private final float[] translationScale;
    /** Per target joint: source bind translation (local), used by {@link TranslationRetarget#ANIMATION_RELATIVE}. */
    private final float[] sourceBindT;
    /** Per target joint: target bind translation (local), used by {@code SKELETON} and {@code ANIMATION_RELATIVE}. */
    private final float[] targetBindT;
    /** Per target joint: the target skeleton's {@link TranslationRetarget} mode. */
    private final TranslationRetarget[] modes;

    private final boolean identity;
    private final boolean needsRotationCorrection;
    private final boolean needsTranslationCorrection;

    private SkeletonRemapping(
            int[] sourceToTarget,
            int[] targetToSource,
            Quaternionf[] parentToTarget,
            Quaternionf[] boneToTarget,
            float[] translationScale,
            float[] sourceBindT,
            float[] targetBindT,
            TranslationRetarget[] modes,
            boolean identity,
            boolean needsRotationCorrection,
            boolean needsTranslationCorrection) {
        this.sourceToTarget = sourceToTarget;
        this.targetToSource = targetToSource;
        this.parentToTarget = parentToTarget;
        this.boneToTarget = boneToTarget;
        this.translationScale = translationScale;
        this.sourceBindT = sourceBindT;
        this.targetBindT = targetBindT;
        this.modes = modes;
        this.identity = identity;
        this.needsRotationCorrection = needsRotationCorrection;
        this.needsTranslationCorrection = needsTranslationCorrection;
    }

    /** Returns the cached remapping from {@code source} to {@code target}. */
    public static SkeletonRemapping between(Skeleton source, Skeleton target) {
        if (source == target) {
            return identityFor(target);
        }
        synchronized (CACHE) {
            WeakHashMap<Skeleton, WeakReference<SkeletonRemapping>> inner = CACHE.get(source);
            if (inner != null) {
                WeakReference<SkeletonRemapping> ref = inner.get(target);
                SkeletonRemapping cached = ref == null ? null : ref.get();
                if (cached != null) {
                    return cached;
                }
            }
        }
        SkeletonRemapping built = build(source, target);
        synchronized (CACHE) {
            CACHE.computeIfAbsent(source, k -> new WeakHashMap<>()).put(target, new WeakReference<>(built));
        }
        return built;
    }

    private static SkeletonRemapping identityFor(Skeleton skeleton) {
        int n = skeleton.jointCount();
        int[] id = new int[n];
        for (int i = 0; i < n; i++) {
            id[i] = i;
        }
        return new SkeletonRemapping(
                id,
                id,
                new Quaternionf[0],
                new Quaternionf[0],
                new float[0],
                new float[0],
                new float[0],
                new TranslationRetarget[0],
                true,
                false,
                false);
    }

    private static SkeletonRemapping build(Skeleton source, Skeleton target) {
        int srcCount = source.jointCount();
        int tgtCount = target.jointCount();
        int[] s2t = new int[srcCount];
        int[] t2s = new int[tgtCount];
        Arrays.fill(s2t, -1);
        Arrays.fill(t2s, -1);

        // Root always maps to root, regardless of name (UE SkeletonRemapping.cpp:81)
        if (srcCount > 0 && tgtCount > 0) {
            s2t[0] = 0;
            t2s[0] = 0;
        }
        for (int s = 1; s < srcCount; s++) {
            int t = target.indexOf(source.joint(s).name());
            if (t >= 0 && t2s[t] < 0) {
                s2t[s] = t;
                t2s[t] = s;
            }
        }

        // Compute model-space bind rotations for both skeletons (pure rotation chain, scale-free)
        LocalPose srcBind = new LocalPose(srcCount);
        source.copyBindPoseTo(srcBind);
        Quaternionf[] srcModelRot = modelBindRotations(source, srcBind);

        LocalPose tgtBind = new LocalPose(tgtCount);
        target.copyBindPoseTo(tgtBind);
        Quaternionf[] tgtModelRot = modelBindRotations(target, tgtBind);

        Quaternionf[] parentToTarget = new Quaternionf[tgtCount];
        Quaternionf[] boneToTarget = new Quaternionf[tgtCount];
        float[] translationScale = new float[tgtCount];
        float[] sourceBindT = new float[tgtCount * 3];
        float[] targetBindT = new float[tgtCount * 3];
        TranslationRetarget[] modes = new TranslationRetarget[tgtCount];

        Quaternionf idQ = new Quaternionf();
        boolean needsRot = false;
        boolean needsTrans = false;
        boolean sameIndices = srcCount == tgtCount;

        for (int t = 0; t < tgtCount; t++) {
            int s = t2s[t];
            if (s != t) {
                sameIndices = false;
            }
            modes[t] = target.translationRetarget(t);
            if (s < 0) {
                parentToTarget[t] = idQ;
                boneToTarget[t] = idQ;
                translationScale[t] = 1f;
                continue;
            }

            int sp = source.joint(s).parent();
            int tp = target.joint(t).parent();
            Quaternionf ps = sp >= 0 ? srcModelRot[sp] : idQ;
            Quaternionf pt = tp >= 0 ? tgtModelRot[tp] : idQ;
            Quaternionf cs = srcModelRot[s];
            Quaternionf ct = tgtModelRot[t];

            // parentToTarget = Pt⁻¹ · Ps
            Quaternionf p2t = new Quaternionf(pt).conjugate().mul(ps).normalize();
            // boneToTarget = Cs⁻¹ · Ct
            Quaternionf b2t = new Quaternionf(cs).conjugate().mul(ct).normalize();
            parentToTarget[t] = p2t;
            boneToTarget[t] = b2t;

            boolean pIdent = isIdentityRotation(p2t);
            boolean bIdent = isIdentityRotation(b2t);
            if (!pIdent || !bIdent) {
                needsRot = true;
            }

            float stx = srcBind.tx(s);
            float sty = srcBind.ty(s);
            float stz = srcBind.tz(s);
            float ttx = tgtBind.tx(t);
            float tty = tgtBind.ty(t);
            float ttz = tgtBind.tz(t);
            sourceBindT[t * 3] = stx;
            sourceBindT[t * 3 + 1] = sty;
            sourceBindT[t * 3 + 2] = stz;
            targetBindT[t * 3] = ttx;
            targetBindT[t * 3 + 1] = tty;
            targetBindT[t * 3 + 2] = ttz;

            float srcLen = (float) Math.sqrt(stx * stx + sty * sty + stz * stz);
            float tgtLen = (float) Math.sqrt(ttx * ttx + tty * tty + ttz * ttz);
            translationScale[t] = srcLen > EPSILON ? tgtLen / srcLen : 1f;

            if (!pIdent || modes[t] != TranslationRetarget.ANIMATION) {
                needsTrans = true;
            }
        }

        boolean isIdentity = sameIndices && !needsRot && !needsTrans;
        return new SkeletonRemapping(
                s2t,
                t2s,
                parentToTarget,
                boneToTarget,
                translationScale,
                sourceBindT,
                targetBindT,
                modes,
                isIdentity,
                needsRot,
                needsTrans);
    }

    private static Quaternionf[] modelBindRotations(Skeleton skeleton, LocalPose bind) {
        int n = skeleton.jointCount();
        Quaternionf[] out = new Quaternionf[n];
        Quaternionf local = new Quaternionf();
        for (int i = 0; i < n; i++) {
            bind.getRotation(i, local).normalize();
            int parent = skeleton.joint(i).parent();
            if (parent < 0) {
                out[i] = new Quaternionf(local);
            } else {
                out[i] = new Quaternionf(out[parent]).mul(local).normalize();
            }
        }
        return out;
    }

    private static boolean isIdentityRotation(Quaternionf q) {
        return Math.abs(Math.abs(q.w) - 1f) <= ROT_EPSILON
                && Math.abs(q.x) <= ROT_EPSILON
                && Math.abs(q.y) <= ROT_EPSILON
                && Math.abs(q.z) <= ROT_EPSILON;
    }

    /** True when source and target are identical in indices, reference rotations and translation modes. */
    public boolean isIdentity() {
        return identity;
    }

    public boolean needsRotationCorrection() {
        return needsRotationCorrection;
    }

    public boolean needsTranslationCorrection() {
        return needsTranslationCorrection;
    }

    /** Target joint index for a source joint index, or {@code -1} if unmapped. */
    public int targetJoint(int sourceJoint) {
        return sourceJoint >= 0 && sourceJoint < sourceToTarget.length ? sourceToTarget[sourceJoint] : -1;
    }

    /** Source joint index for a target joint index, or {@code -1} if unmapped. */
    public int sourceJoint(int targetJoint) {
        return targetJoint >= 0 && targetJoint < targetToSource.length ? targetToSource[targetJoint] : -1;
    }

    public void retargetRotation(int targetJoint, Quaternionf rotation) {
        if (!needsRotationCorrection || targetJoint < 0 || targetJoint >= parentToTarget.length) {
            return;
        }
        if (targetToSource[targetJoint] < 0) {
            return;
        }
        rotation.premul(parentToTarget[targetJoint]).mul(boneToTarget[targetJoint]);
        if (rotation.lengthSquared() < 1e-12f) {
            rotation.identity();
        } else {
            rotation.normalize();
        }
    }

    public void retargetTranslation(int targetJoint, Vector3f translation) {
        if (!needsTranslationCorrection || targetJoint < 0 || targetJoint >= modes.length) {
            return;
        }
        if (targetToSource[targetJoint] < 0) {
            return;
        }
        int base = targetJoint * 3;
        switch (modes[targetJoint]) {
            case SKELETON -> translation.set(targetBindT[base], targetBindT[base + 1], targetBindT[base + 2]);
            case ANIMATION -> parentToTarget[targetJoint].transform(translation);
            case ANIMATION_SCALED -> {
                parentToTarget[targetJoint].transform(translation);
                translation.mul(translationScale[targetJoint]);
            }
            case ANIMATION_RELATIVE -> {
                translation.sub(sourceBindT[base], sourceBindT[base + 1], sourceBindT[base + 2]);
                parentToTarget[targetJoint].transform(translation);
                translation.add(targetBindT[base], targetBindT[base + 1], targetBindT[base + 2]);
            }
        }
    }
}
