package com.lowdragmc.entitystudio.core.retarget;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Semantic description of a skeleton for cross-skeleton, cross-topology animation retargeting (Unreal's
 * {@code UIKRigDefinition}).
 *
 * <p>Names the retarget root (typically pelvis/hips) and a list of semantic bone chains (e.g. {@code Spine},
 * {@code LeftArm}, {@code RightLeg}, {@code Head}) from start bone to end bone, with an optional IK goal name.
 */
public final class IKRig {

    /**
     * One semantic chain on this skeleton, ordered from ancestor ({@code startBone}) to descendant ({@code endBone}).
     */
    public record Chain(String name, String startBone, String endBone, String ikGoal) {
        public Chain {
            name = name == null ? "" : name.trim();
            startBone = startBone == null ? "" : startBone.trim();
            endBone = endBone == null ? "" : endBone.trim();
            ikGoal = ikGoal == null ? "" : ikGoal.trim();
        }

        public Chain(String name, String startBone, String endBone) {
            this(name, startBone, endBone, "");
        }

        public boolean hasIkGoal() {
            return !ikGoal.isEmpty();
        }
    }

    private final String skeletonRef;
    private final String retargetRoot;
    private final List<Chain> chains;

    public IKRig(String skeletonRef, String retargetRoot, List<Chain> chains) {
        this.skeletonRef = skeletonRef == null ? "" : skeletonRef;
        this.retargetRoot = retargetRoot == null ? "" : retargetRoot;
        List<Chain> cleaned = new ArrayList<>();
        if (chains != null) {
            for (Chain c : chains) {
                if (c != null && !c.name().isEmpty()) {
                    cleaned.add(c);
                }
            }
        }
        this.chains = List.copyOf(cleaned);
    }

    public static IKRig empty() {
        return new IKRig("", "", List.of());
    }

    public String skeletonRef() {
        return skeletonRef;
    }

    public String retargetRoot() {
        return retargetRoot;
    }

    public List<Chain> chains() {
        return chains;
    }

    @Nullable
    public Chain chain(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (Chain c : chains) {
            if (c.name().equals(name)) {
                return c;
            }
        }
        return null;
    }

    public IKRig withSkeletonRef(String ref) {
        return new IKRig(ref, retargetRoot, chains);
    }

    public IKRig withRetargetRoot(String root) {
        return new IKRig(skeletonRef, root, chains);
    }

    public IKRig withChains(List<Chain> replacement) {
        return new IKRig(skeletonRef, retargetRoot, replacement);
    }
}
