package com.lowdragmc.entitystudio.core.retarget;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Compiled runtime solver for an {@link IKRetargeter} between a concrete source {@link Skeleton} and target
 * {@link Skeleton}.
 *
 * <p>Handles:
 * <ul>
 *   <li>Cross-naming and cross-bone-count semantic chains (N source bones → M target bones via normalized arc-length
 *       interpolation of component-space delta rotations).</li>
 *   <li>Target retarget pose offsets (e.g. aligning an A-Pose target to a T-Pose source).</li>
 *   <li>Retarget root rotation + height-scaled &amp; stride-scaled translation.</li>
 *   <li>Optional per-chain FABRIK IK effector matching in model space ({@code enableIk}).</li>
 * </ul>
 *
 * <p>Not thread-safe per instance (holds scratch poses/buffers for zero-allocation per-frame evaluation). Create one
 * instance per playing character / animation node, or synchronize externally.
 */
public final class IKRetargetSolver {

    private static final float EPS = 1e-4f;
    private static final int IK_ITERATIONS = 10;

    private record CompiledChain(
            int[] srcJoints,
            int[] tgtJoints,
            float[] srcParams,
            float[] tgtParams,
            float[] tgtBoneLengths,
            boolean enableFk,
            boolean enableIk,
            float blendToSource) {}

    private final Skeleton sourceSkeleton;
    private final Skeleton targetSkeleton;
    private final int srcRoot;
    private final int tgtRoot;
    private final float rootScale;
    private final float strideScale;

    private final Quaternionf[] srcBindModelRot;
    private final Vector3f srcBindRootPos;

    private final LocalPose tgtRetargetLocal;
    private final Quaternionf[] tgtRetargetModelRot;
    private final List<CompiledChain> chains;

    // Scratch buffers for zero-allocation retarget()
    private final ModelPose srcModelScratch;
    private final ModelPose tgtModelScratch;
    private final Quaternionf[] srcModelRotScratch;
    private final Quaternionf[] srcChainDeltaScratch;
    private final Quaternionf scratchQ1 = new Quaternionf();
    private final Quaternionf scratchQ2 = new Quaternionf();
    private final Quaternionf scratchQ3 = new Quaternionf();
    private final Vector3f scratchV1 = new Vector3f();
    private final Vector3f scratchV2 = new Vector3f();
    private final Vector3f scratchV3 = new Vector3f();
    private final Matrix4f scratchM = new Matrix4f();

    private IKRetargetSolver(
            Skeleton sourceSkeleton,
            Skeleton targetSkeleton,
            int srcRoot,
            int tgtRoot,
            float rootScale,
            float strideScale,
            Quaternionf[] srcBindModelRot,
            Vector3f srcBindRootPos,
            LocalPose tgtRetargetLocal,
            Quaternionf[] tgtRetargetModelRot,
            List<CompiledChain> chains) {
        this.sourceSkeleton = sourceSkeleton;
        this.targetSkeleton = targetSkeleton;
        this.srcRoot = srcRoot;
        this.tgtRoot = tgtRoot;
        this.rootScale = rootScale;
        this.strideScale = strideScale;
        this.srcBindModelRot = srcBindModelRot;
        this.srcBindRootPos = srcBindRootPos;
        this.tgtRetargetLocal = tgtRetargetLocal;
        this.tgtRetargetModelRot = tgtRetargetModelRot;
        this.chains = chains;
        this.srcModelScratch = new ModelPose(sourceSkeleton.jointCount());
        this.tgtModelScratch = new ModelPose(targetSkeleton.jointCount());
        this.srcModelRotScratch = new Quaternionf[sourceSkeleton.jointCount()];
        for (int i = 0; i < srcModelRotScratch.length; i++) {
            srcModelRotScratch[i] = new Quaternionf();
        }
        int maxChain = 1;
        for (CompiledChain c : chains) {
            maxChain = Math.max(maxChain, c.srcJoints.length);
        }
        this.srcChainDeltaScratch = new Quaternionf[maxChain];
        for (int i = 0; i < maxChain; i++) {
            srcChainDeltaScratch[i] = new Quaternionf();
        }
    }

    /** Compiles an {@link IKRetargeter} against concrete source/target rigs and skeletons. */
    public static IKRetargetSolver compile(
            IKRetargeter retargeter,
            IKRig sourceRig,
            Skeleton sourceSkeleton,
            IKRig targetRig,
            Skeleton targetSkeleton) {
        int srcRoot = resolveRoot(sourceRig, sourceSkeleton);
        int tgtRoot = resolveRoot(targetRig, targetSkeleton);

        LocalPose srcBind = new LocalPose(sourceSkeleton.jointCount());
        sourceSkeleton.copyBindPoseTo(srcBind);
        ModelPose srcBindModel = new ModelPose(sourceSkeleton.jointCount());
        srcBindModel.computeFrom(sourceSkeleton, srcBind);
        Quaternionf[] srcBindModelRot = extractModelRotations(srcBindModel);
        Vector3f srcRootPos =
                srcRoot >= 0 ? srcBindModel.matrix(srcRoot).getTranslation(new Vector3f()) : new Vector3f();

        // Build target retarget pose = bind pose + per-bone retarget pose offsets
        LocalPose tgtRetarget = new LocalPose(targetSkeleton.jointCount());
        targetSkeleton.copyBindPoseTo(tgtRetarget);
        Quaternionf localQ = new Quaternionf();
        for (var entry : retargeter.targetRetargetPoseOffsets().entrySet()) {
            int j = targetSkeleton.indexOf(entry.getKey());
            if (j >= 0) {
                tgtRetarget.getRotation(j, localQ);
                localQ.mul(entry.getValue()).normalize();
                tgtRetarget.setRotation(j, localQ.x, localQ.y, localQ.z, localQ.w);
            }
        }
        ModelPose tgtRetargetModel = new ModelPose(targetSkeleton.jointCount());
        tgtRetargetModel.computeFrom(targetSkeleton, tgtRetarget);
        Quaternionf[] tgtRetargetModelRot = extractModelRotations(tgtRetargetModel);
        Vector3f tgtRootPos =
                tgtRoot >= 0 ? tgtRetargetModel.matrix(tgtRoot).getTranslation(new Vector3f()) : new Vector3f();

        float rootScale = retargeter.rootHeightScaleOverride() > 0f
                ? retargeter.rootHeightScaleOverride()
                : (Math.abs(srcRootPos.y) > EPS ? Math.abs(tgtRootPos.y / srcRootPos.y) : 1f);

        List<CompiledChain> compiled = new ArrayList<>();
        for (IKRetargeter.ChainMapping mapping : retargeter.chainMappings()) {
            IKRig.Chain srcChain = sourceRig.chain(mapping.sourceChain());
            IKRig.Chain tgtChain = targetRig.chain(mapping.targetChain());
            if (srcChain == null || tgtChain == null) {
                continue;
            }
            int[] srcJoints = resolveChain(sourceSkeleton, srcChain.startBone(), srcChain.endBone());
            int[] tgtJoints = resolveChain(targetSkeleton, tgtChain.startBone(), tgtChain.endBone());
            if (srcJoints.length == 0 || tgtJoints.length == 0) {
                continue;
            }
            float[] srcParams = arcLengthParams(srcBindModel, srcJoints);
            float[] tgtParams = arcLengthParams(tgtRetargetModel, tgtJoints);
            float[] tgtLengths = boneLengths(tgtRetargetModel, tgtJoints);
            compiled.add(new CompiledChain(
                    srcJoints,
                    tgtJoints,
                    srcParams,
                    tgtParams,
                    tgtLengths,
                    mapping.enableFk(),
                    mapping.enableIk(),
                    mapping.blendToSource()));
        }

        return new IKRetargetSolver(
                sourceSkeleton,
                targetSkeleton,
                srcRoot,
                tgtRoot,
                rootScale,
                retargeter.strideScale(),
                srcBindModelRot,
                srcRootPos,
                tgtRetarget,
                tgtRetargetModelRot,
                List.copyOf(compiled));
    }

    public Skeleton sourceSkeleton() {
        return sourceSkeleton;
    }

    public Skeleton targetSkeleton() {
        return targetSkeleton;
    }

    public float rootScale() {
        return rootScale;
    }

    public void retarget(LocalPose sourcePose, LocalPose targetOut) {
        if (sourcePose.size() != sourceSkeleton.jointCount()) {
            throw new IllegalArgumentException(
                    "sourcePose size " + sourcePose.size() + " != " + sourceSkeleton.jointCount());
        }
        if (targetOut.size() != targetSkeleton.jointCount()) {
            throw new IllegalArgumentException(
                    "targetOut size " + targetOut.size() + " != " + targetSkeleton.jointCount());
        }
        targetOut.copyFrom(tgtRetargetLocal);

        // Compute source model-space transforms & pure rotations
        srcModelScratch.computeFrom(sourceSkeleton, sourcePose);
        for (int i = 0; i < sourceSkeleton.jointCount(); i++) {
            Rotations.of(srcModelScratch.matrix(i), srcModelRotScratch[i]);
        }

        // 2. Retarget root rotation + scaled translation
        if (srcRoot >= 0 && tgtRoot >= 0) {
            // deltaModelRot = srcModelRot * srcBindModelRot^-1
            scratchQ1.set(srcBindModelRot[srcRoot]).conjugate();
            scratchQ2.set(srcModelRotScratch[srcRoot]).mul(scratchQ1).normalize();
            // desiredTgtModelRot = deltaModelRot * tgtRetargetModelRot
            scratchQ3.set(scratchQ2).mul(tgtRetargetModelRot[tgtRoot]).normalize();
            // Not writeModelRotationToLocal: tgtModelScratch is not computed yet this call — it holds the last call's
            // pose, or nothing on the first one, which turned the first baked frame of a clip half round. Above the
            // root everything is still in the retarget pose.
            int tgtRootParent = targetSkeleton.joint(tgtRoot).parent();
            if (tgtRootParent >= 0) {
                scratchQ3
                        .premul(scratchQ1
                                .set(tgtRetargetModelRot[tgtRootParent])
                                .conjugate())
                        .normalize();
            }
            targetOut.setRotation(tgtRoot, scratchQ3.x, scratchQ3.y, scratchQ3.z, scratchQ3.w);

            // Root translation delta in model space, scaled by rootScale (Y) and rootScale * strideScale (XZ)
            srcModelScratch.matrix(srcRoot).getTranslation(scratchV1);
            scratchV1.sub(srcBindRootPos);
            scratchV1.x *= rootScale * strideScale;
            scratchV1.y *= rootScale;
            scratchV1.z *= rootScale * strideScale;
            // Convert model-space delta into tgtRoot's parent space, its scale too: an armature exported in
            // centimetres is a parent scaled to 0.01
            if (tgtRootParent >= 0) {
                tgtModelScratch.computeFrom(targetSkeleton, targetOut);
                AffineInverse.of(tgtModelScratch.matrix(tgtRootParent), scratchM)
                        .transformDirection(scratchV1);
            }
            targetOut.setTranslation(
                    tgtRoot,
                    tgtRetargetLocal.tx(tgtRoot) + scratchV1.x,
                    tgtRetargetLocal.ty(tgtRoot) + scratchV1.y,
                    tgtRetargetLocal.tz(tgtRoot) + scratchV1.z);
        }

        // Refresh target model pose after root update
        tgtModelScratch.computeFrom(targetSkeleton, targetOut);

        // 3. FK pass for each mapped chain (supports both 1-to-1 and N-to-M chains)
        for (CompiledChain chain : chains) {
            if (!chain.enableFk) {
                continue;
            }
            int sLen = chain.srcJoints.length;
            for (int i = 0; i < sLen; i++) {
                int sj = chain.srcJoints[i];
                // Component-space delta rotation of source bone relative to its bind pose
                scratchQ1.set(srcBindModelRot[sj]).conjugate();
                srcChainDeltaScratch[i]
                        .set(srcModelRotScratch[sj])
                        .mul(scratchQ1)
                        .normalize();
            }

            int tLen = chain.tgtJoints.length;
            for (int j = 0; j < tLen; j++) {
                int tj = chain.tgtJoints[j];
                sampleChainDelta(chain.srcParams, sLen, chain.tgtParams[j], scratchQ2);
                // Desired model rotation = sampledDelta * tgtRetargetModelRot[tj]
                scratchQ3.set(scratchQ2).mul(tgtRetargetModelRot[tj]).normalize();
                writeModelRotationToLocal(targetOut, tj, scratchQ3);
                // Update model pose incrementally for children in the chain
                tgtModelScratch.computeFrom(targetSkeleton, targetOut);
            }
        }

        // 4. Optional IK pass (FABRIK in model space) for chains with enableIk = true
        for (CompiledChain chain : chains) {
            if (!chain.enableIk || chain.tgtJoints.length < 2) {
                continue;
            }
            solveChainIk(chain, targetOut);
        }
    }

    private void solveChainIk(CompiledChain chain, LocalPose targetOut) {
        int sEnd = chain.srcJoints[chain.srcJoints.length - 1];
        int tEnd = chain.tgtJoints[chain.tgtJoints.length - 1];

        srcModelScratch.matrix(sEnd).getTranslation(scratchV1);
        if (srcRoot >= 0 && tgtRoot >= 0) {
            srcModelScratch.matrix(srcRoot).getTranslation(scratchV2);
            scratchV1.sub(scratchV2);
            scratchV1.x *= rootScale * strideScale;
            scratchV1.y *= rootScale;
            scratchV1.z *= rootScale * strideScale;
            tgtModelScratch.matrix(tgtRoot).getTranslation(scratchV3);
            scratchV1.add(scratchV3);
        } else {
            scratchV1.mul(rootScale);
        }

        // Blend with FK end-effector position according to blendToSource
        tgtModelScratch.matrix(tEnd).getTranslation(scratchV2);
        Vector3f goal = new Vector3f(scratchV2).lerp(scratchV1, chain.blendToSource);

        int n = chain.tgtJoints.length;
        Vector3f[] pts = new Vector3f[n];
        for (int i = 0; i < n; i++) {
            pts[i] = tgtModelScratch.matrix(chain.tgtJoints[i]).getTranslation(new Vector3f());
        }
        Vector3f rootAnchor = new Vector3f(pts[0]);

        float totalLen = 0f;
        for (float len : chain.tgtBoneLengths) {
            totalLen += len;
        }
        Vector3f dir = new Vector3f();
        if (rootAnchor.distance(goal) >= totalLen - EPS) {
            dir.set(goal).sub(rootAnchor).normalize();
            for (int i = 0; i < n - 1; i++) {
                pts[i + 1].set(pts[i]).fma(chain.tgtBoneLengths[i], dir);
            }
        } else {
            for (int iter = 0; iter < IK_ITERATIONS; iter++) {
                if (pts[n - 1].distance(goal) < EPS) {
                    break;
                }
                // Backward
                pts[n - 1].set(goal);
                for (int i = n - 2; i >= 0; i--) {
                    dir.set(pts[i]).sub(pts[i + 1]);
                    float d = dir.length();
                    if (d > EPS) {
                        pts[i].set(pts[i + 1]).fma(chain.tgtBoneLengths[i] / d, dir);
                    }
                }
                // Forward
                pts[0].set(rootAnchor);
                for (int i = 0; i < n - 1; i++) {
                    dir.set(pts[i + 1]).sub(pts[i]);
                    float d = dir.length();
                    if (d > EPS) {
                        pts[i + 1].set(pts[i]).fma(chain.tgtBoneLengths[i] / d, dir);
                    }
                }
            }
        }

        // Apply swing rotations along the chain from root to tip
        Vector3f curDir = new Vector3f();
        Vector3f wantedDir = new Vector3f();
        Quaternionf swing = new Quaternionf();
        for (int i = 0; i < n - 1; i++) {
            int j = chain.tgtJoints[i];
            int next = chain.tgtJoints[i + 1];
            tgtModelScratch.matrix(j).getTranslation(scratchV1);
            tgtModelScratch.matrix(next).getTranslation(scratchV2);
            curDir.set(scratchV2).sub(scratchV1);
            wantedDir.set(pts[i + 1]).sub(pts[i]);
            if (curDir.lengthSquared() < EPS * EPS || wantedDir.lengthSquared() < EPS * EPS) {
                continue;
            }
            curDir.normalize();
            wantedDir.normalize();
            swing.rotationTo(curDir, wantedDir).normalize();
            Rotations.of(tgtModelScratch.matrix(j), scratchQ1);
            scratchQ2.set(swing).mul(scratchQ1).normalize();
            writeModelRotationToLocal(targetOut, j, scratchQ2);
            tgtModelScratch.computeFrom(targetSkeleton, targetOut);
        }
    }

    private void writeModelRotationToLocal(LocalPose targetOut, int joint, Quaternionf desiredModelRot) {
        int parent = targetSkeleton.joint(joint).parent();
        if (parent < 0) {
            targetOut.setRotation(joint, desiredModelRot.x, desiredModelRot.y, desiredModelRot.z, desiredModelRot.w);
            return;
        }
        Rotations.of(tgtModelScratch.matrix(parent), scratchQ1).conjugate();
        scratchQ1.mul(desiredModelRot).normalize();
        targetOut.setRotation(joint, scratchQ1.x, scratchQ1.y, scratchQ1.z, scratchQ1.w);
    }

    private void sampleChainDelta(float[] srcParams, int sLen, float u, Quaternionf out) {
        if (sLen == 1 || u <= srcParams[0]) {
            out.set(srcChainDeltaScratch[0]);
            return;
        }
        if (u >= srcParams[sLen - 1]) {
            out.set(srcChainDeltaScratch[sLen - 1]);
            return;
        }
        for (int i = 0; i < sLen - 1; i++) {
            float u0 = srcParams[i];
            float u1 = srcParams[i + 1];
            if (u <= u1) {
                float span = u1 - u0;
                float alpha = span > EPS ? (u - u0) / span : 0f;
                out.set(srcChainDeltaScratch[i])
                        .slerp(srcChainDeltaScratch[i + 1], alpha)
                        .normalize();
                return;
            }
        }
        out.set(srcChainDeltaScratch[sLen - 1]);
    }

    private static int resolveRoot(IKRig rig, Skeleton skeleton) {
        if (!rig.retargetRoot().isEmpty()) {
            int idx = skeleton.indexOf(rig.retargetRoot());
            if (idx >= 0) {
                return idx;
            }
        }
        return skeleton.jointCount() > 0 ? 0 : -1;
    }

    private static int[] resolveChain(Skeleton skeleton, String startBone, String endBone) {
        int start = skeleton.indexOf(startBone);
        int end = skeleton.indexOf(endBone);
        if (start < 0 || end < 0) {
            return new int[0];
        }
        int depth = skeleton.chainLength(end, start);
        if (depth == 0) {
            return new int[0];
        }
        int[] joints = new int[depth];
        skeleton.fillChain(end, depth, joints);
        return joints;
    }

    private static Quaternionf[] extractModelRotations(ModelPose model) {
        int n = model.size();
        Quaternionf[] rots = new Quaternionf[n];
        for (int i = 0; i < n; i++) {
            rots[i] = Rotations.of(model.matrix(i), new Quaternionf());
        }
        return rots;
    }

    private static float[] boneLengths(ModelPose model, int[] joints) {
        int segs = Math.max(0, joints.length - 1);
        float[] lengths = new float[segs];
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        for (int i = 0; i < segs; i++) {
            model.matrix(joints[i]).getTranslation(a);
            model.matrix(joints[i + 1]).getTranslation(b);
            lengths[i] = a.distance(b);
        }
        return lengths;
    }

    private static float[] arcLengthParams(ModelPose model, int[] joints) {
        int n = joints.length;
        float[] params = new float[n];
        if (n <= 1) {
            return params;
        }
        float[] lengths = boneLengths(model, joints);
        float total = 0f;
        for (float l : lengths) {
            total += l;
        }
        if (total <= EPS) {
            for (int i = 0; i < n; i++) {
                params[i] = (float) i / (n - 1);
            }
            return params;
        }
        float acc = 0f;
        params[0] = 0f;
        for (int i = 0; i < lengths.length; i++) {
            acc += lengths[i];
            params[i + 1] = acc / total;
        }
        params[n - 1] = 1f;
        return params;
    }
}
