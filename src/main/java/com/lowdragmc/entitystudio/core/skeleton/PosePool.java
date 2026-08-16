package com.lowdragmc.entitystudio.core.skeleton;

import java.util.ArrayDeque;

/**
 * A per-evaluator rental stack of {@link LocalPose} scratch buffers, all sized to one skeleton.
 * (Named PosePool and not PoseStack — the latter collides with Mojang's matrix stack.)
 *
 * <p>Borrowed poses have unspecified content; callers must fill them before reading.
 * Steady state is zero-allocation: capacity grows to the deepest concurrent borrow chain
 * (≈ pose-graph depth) and instances are reused thereafter. Borrow/release must stay balanced;
 * {@link #outstanding()} lets the evaluator assert balance at frame end.
 */
public final class PosePool {
    private final int jointCount;
    private final ArrayDeque<LocalPose> free = new ArrayDeque<>();
    private int outstanding;

    public PosePool(int jointCount) {
        if (jointCount <= 0) throw new IllegalArgumentException("joint count must be positive: " + jointCount);
        this.jointCount = jointCount;
    }

    public int jointCount() {
        return jointCount;
    }

    public LocalPose borrow() {
        outstanding++;
        LocalPose pose = free.poll();
        return pose != null ? pose : new LocalPose(jointCount);
    }

    public void release(LocalPose pose) {
        if (pose.size() != jointCount) {
            throw new IllegalStateException("released pose size " + pose.size() + " != pool joint count " + jointCount);
        }
        if (outstanding <= 0) {
            throw new IllegalStateException("release without matching borrow");
        }
        outstanding--;
        free.push(pose);
    }

    /** Number of borrowed-but-not-released poses; 0 when balanced. */
    public int outstanding() {
        return outstanding;
    }
}
