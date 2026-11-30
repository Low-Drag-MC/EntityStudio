package com.lowdragmc.entitystudio.core.retarget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;

/**
 * Retargeting configuration between a source {@link IKRig} and a target {@link IKRig} (Unreal's
 * {@code UIKRetargeter}).
 *
 * <p>Supports cross-naming, cross-bone-count chains (e.g. 2-bone spine → 4-bone spine), per-bone retarget pose offsets
 * (for aligning A-Pose ↔ T-Pose), automatic or overridden root height scaling, stride scaling, and per-chain FK + IK
 * effector matching.
 */
public final class IKRetargeter {

    /**
     * Maps one source chain name to one target chain name with FK/IK controls.
     */
    public record ChainMapping(
            String sourceChain, String targetChain, boolean enableFk, boolean enableIk, float blendToSource) {
        public ChainMapping {
            sourceChain = sourceChain == null ? "" : sourceChain.trim();
            targetChain = targetChain == null ? "" : targetChain.trim();
            blendToSource = Math.max(0f, Math.min(1f, blendToSource));
        }

        public ChainMapping(String sourceChain, String targetChain) {
            this(sourceChain, targetChain, true, false, 1f);
        }
    }

    private final String sourceIkRigRef;
    private final String targetIkRigRef;
    private final List<ChainMapping> chainMappings;
    /**
     * Per-bone local rotation offset applied on top of the target skeleton's bind pose to form the target retarget
     * reference pose (e.g. rotating target arms from A-Pose into T-Pose to match the source).
     */
    private final Map<String, Quaternionf> targetRetargetPoseOffsets;
    /** {@code <= 0} means auto-compute {@code targetRootHeight / sourceRootHeight} from bind poses. */
    private final float rootHeightScaleOverride;
    /** Multiplier on horizontal root translation delta (default {@code 1.0}). */
    private final float strideScale;

    public IKRetargeter(
            String sourceIkRigRef,
            String targetIkRigRef,
            List<ChainMapping> chainMappings,
            Map<String, Quaternionf> targetRetargetPoseOffsets,
            float rootHeightScaleOverride,
            float strideScale) {
        this.sourceIkRigRef = sourceIkRigRef == null ? "" : sourceIkRigRef;
        this.targetIkRigRef = targetIkRigRef == null ? "" : targetIkRigRef;
        List<ChainMapping> cleaned = new ArrayList<>();
        if (chainMappings != null) {
            for (ChainMapping m : chainMappings) {
                if (m != null && !m.sourceChain().isEmpty() && !m.targetChain().isEmpty()) {
                    cleaned.add(m);
                }
            }
        }
        this.chainMappings = List.copyOf(cleaned);
        Map<String, Quaternionf> offsets = new LinkedHashMap<>();
        if (targetRetargetPoseOffsets != null) {
            for (var entry : targetRetargetPoseOffsets.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isEmpty() && entry.getValue() != null) {
                    offsets.put(entry.getKey(), new Quaternionf(entry.getValue()).normalize());
                }
            }
        }
        this.targetRetargetPoseOffsets = Collections.unmodifiableMap(offsets);
        this.rootHeightScaleOverride = rootHeightScaleOverride;
        this.strideScale = strideScale > 0f ? strideScale : 1f;
    }

    public static IKRetargeter empty() {
        return new IKRetargeter("", "", List.of(), Map.of(), 0f, 1f);
    }

    public String sourceIkRigRef() {
        return sourceIkRigRef;
    }

    public String targetIkRigRef() {
        return targetIkRigRef;
    }

    public List<ChainMapping> chainMappings() {
        return chainMappings;
    }

    public Map<String, Quaternionf> targetRetargetPoseOffsets() {
        return targetRetargetPoseOffsets;
    }

    public float rootHeightScaleOverride() {
        return rootHeightScaleOverride;
    }

    public float strideScale() {
        return strideScale;
    }

    public IKRetargeter withSourceIkRigRef(String ref) {
        return new IKRetargeter(
                ref, targetIkRigRef, chainMappings, targetRetargetPoseOffsets, rootHeightScaleOverride, strideScale);
    }

    public IKRetargeter withTargetIkRigRef(String ref) {
        return new IKRetargeter(
                sourceIkRigRef, ref, chainMappings, targetRetargetPoseOffsets, rootHeightScaleOverride, strideScale);
    }

    public IKRetargeter withChainMappings(List<ChainMapping> mappings) {
        return new IKRetargeter(
                sourceIkRigRef,
                targetIkRigRef,
                mappings,
                targetRetargetPoseOffsets,
                rootHeightScaleOverride,
                strideScale);
    }

    public IKRetargeter withTargetRetargetPoseOffsets(Map<String, Quaternionf> offsets) {
        return new IKRetargeter(
                sourceIkRigRef, targetIkRigRef, chainMappings, offsets, rootHeightScaleOverride, strideScale);
    }

    public IKRetargeter withRootHeightScaleOverride(float override) {
        return new IKRetargeter(
                sourceIkRigRef, targetIkRigRef, chainMappings, targetRetargetPoseOffsets, override, strideScale);
    }

    public IKRetargeter withStrideScale(float scale) {
        return new IKRetargeter(
                sourceIkRigRef,
                targetIkRigRef,
                chainMappings,
                targetRetargetPoseOffsets,
                rootHeightScaleOverride,
                scale);
    }
}
