package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;

/**
 * One compiled Save Cached Pose (design doc 06 §5.11): a named pose subtree evaluated at most
 * once per frame and shared by every Use Cached Pose that references it. The cache's update
 * weight is the max of last frame's users (one-frame lag, documented simplification);
 * evaluation is lazy on first use.
 */
public final class CachedPoseDef {
    private final String name;
    private final AnimNode root;

    public CachedPoseDef(String name, AnimNode root) {
        this.name = name;
        this.root = root;
    }

    public String name() {
        return name;
    }

    public AnimNode root() {
        return root;
    }
}
