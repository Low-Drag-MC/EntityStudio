package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

/**
 * Reads a named pose cache (design doc 06 §5.11) — the only sanctioned way to fan a pose out
 * to multiple consumers. Update just accumulates this consumer's weight into the cache's
 * next-frame gate; evaluate copies the lazily-computed cache result.
 */
public final class UseCachedPoseNode extends AnimNode {
    private final int cacheIndex;

    public UseCachedPoseNode(int cacheIndex) {
        super(-1);
        this.cacheIndex = cacheIndex;
    }

    public int cacheIndex() {
        return cacheIndex;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        instance.markCacheUse(cacheIndex, weight);
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        instance.evaluateCache(cacheIndex, out);
    }
}
