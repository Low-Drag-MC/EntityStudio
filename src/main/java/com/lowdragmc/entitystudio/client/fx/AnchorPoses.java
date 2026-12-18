package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.util.TransformChain;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/**
 * Where an anchor was the last few frames drawn, for a trail that samples between them (Photon's Fixed Rate and Frame
 * sampling, through {@link PhotonFxExecutor#sampleRootPose}).
 *
 * <p>An animation is evaluated once a frame, so between two frames the only real poses are the two frames' own; a
 * moment between them is blended from those two link by link ({@link TransformChain}), which puts a swung blade on the
 * arc its arm makes. Nothing is invented past the newest frame: a moment there is not known, as the animation has not
 * got there, and is answered with nothing, so the trail keeps the newest pose it saw. Times are the effect host's
 * clock, in ticks.
 *
 * <p>Each frame is kept measured from its own origin, near the anchor then ({@link FxAnchor#chain}), and answered
 * measured from it: the caller adds it back in doubles, so an answer far out is as precise as the frame's own matrix.
 */
final class AnchorPoses {

    /** Frames kept: a trail catching up asks a frame back or two; eight cover a slow frame of several ticks. */
    static final int CAPACITY = 8;
    /** Two frames this close (in ticks) are the same moment drawn twice; the later one stands. */
    static final double SAME_TIME = 1e-4;
    /**
     * Between two frames further apart than this (in ticks), half a second, nothing is blended: the body was out of
     * sight or the game stalled, and a turn blended across it is no truer than the line the trail draws by itself.
     */
    static final double MAX_SPAN = 10;

    private final TransformChain[] chains = new TransformChain[CAPACITY];
    private final double[] times = new double[CAPACITY];
    private TransformChain incoming = new TransformChain();
    private final Matrix4f sampled = new Matrix4f();
    private int newest = -1;
    private int count;
    private long frame = Long.MIN_VALUE;

    AnchorPoses() {
        for (int i = 0; i < CAPACITY; i++) {
            chains[i] = new TransformChain();
        }
    }

    /**
     * Keeps where {@code anchor} is drawn this frame, at {@code time}; once a frame however often asked. False when it
     * is nowhere this frame.
     */
    boolean record(FxAnchor anchor, long frame, double time, float partialTicks) {
        if (frame == this.frame) {
            return count > 0;
        }
        if (!anchor.chain(incoming, partialTicks) || !incoming.matrix(sampled).isFinite()) {
            return false;
        }
        if (count > 0 && time < times[newest] - SAME_TIME) {
            // the clock went back: another host, a level changed under the effect
            clear();
        }
        this.frame = frame;
        int slot;
        if (count > 0 && time <= times[newest] + SAME_TIME) {
            slot = newest;
        } else {
            slot = (newest + 1) % CAPACITY;
            newest = slot;
            count = Math.min(count + 1, CAPACITY);
        }
        TransformChain kept = chains[slot];
        chains[slot] = incoming;
        incoming = kept;
        times[slot] = time;
        return true;
    }

    /**
     * The anchor's matrix at {@code time}, measured from {@code origin} (set here): a frame's own exactly, between two
     * frames blended link by link. Null before the oldest frame kept, past the newest, between two frames too far
     * apart, and where the two frames cannot be blended ({@link TransformChain#blend}).
     */
    @Nullable
    Matrix4f at(double time, Vector3d origin) {
        if (count == 0 || time > times[newest] + SAME_TIME) {
            return null;
        }
        int later = newest;
        for (int k = 0; k < count; k++) {
            int slot = Math.floorMod(newest - k, CAPACITY);
            if (time >= times[slot] - SAME_TIME) {
                TransformChain chain = chains[slot];
                origin.set(chain.originX(), chain.originY(), chain.originZ());
                if (time <= times[slot] + SAME_TIME) {
                    return chain.matrix(sampled);
                }
                double span = times[later] - times[slot];
                if (span > MAX_SPAN) {
                    return null;
                }
                return chain.blend(chains[later], (float) ((time - times[slot]) / span), sampled);
            }
            later = slot;
        }
        return null;
    }

    void clear() {
        newest = -1;
        count = 0;
        frame = Long.MIN_VALUE;
    }
}
