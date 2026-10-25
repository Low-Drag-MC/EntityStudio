package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * <b>The warp targets the steering client resolved for this tick</b>, carried in its request — Unreal's
 * {@code FMoverMotionWarpingInputs} ({@code AnimRootMotionWarpingTypes.h:42-59}): "populated from
 * UMotionWarpingComponent on the locally-controlled machine and forwarded to all participants via the input
 * command collection so every endpoint uses consistent targets during root motion warping"
 * ({@code ChaosMoverBackend.cpp:565-583} fills it, {@code ChaosMoverStateMachine.cpp:653-656} hands it to the
 * warp).
 *
 * <h2>Why the targets ride the request</h2>
 *
 * <p>A target that follows a body — the enemy a lunge closes on, the one it turns to face — is read off the world
 * every tick, and the two ends of the connection do not have the same world: the client draws everybody else as
 * the server had them a few frames ago ({@code ProxyTimeline}), the server has them now. Each resolving its own,
 * the client warped toward where the enemy was and the server toward where it is, and the server corrected the
 * client for the difference every tick the lunge ran (measured 2026-10-25, a ninety-second fight against the
 * wither queen: 136 corrections blamed on the facing, most of the rest on the warp's travel). With the targets in
 * the request, the client's own run of the tick, its replays of it and the server's run of it all warp toward the
 * same points.
 *
 * <p>⚠️ <b>This overturns doc 34's Q1</b> ("the server does not take a client's targets", 2026-09-15), by the user's
 * ruling of 2026-10-25 ("照 UE 用客户端的目标"). The server still holds them to its own — {@link #hold}, which is
 * stricter than Unreal, which takes them as they come.
 *
 * <h2>What it carries</h2>
 *
 * <p>What the warp reads and nothing it resolves from: each target's name, where it was resolved to and which way
 * it faces, its two pause bits — Unreal's {@code FMoverResolvedWarpTarget} has the name and the transform — and the
 * entity it follows; and the frame of the timeline the client drew that entity at ({@link #viewFrame}), which is
 * how far behind the server the client saw it. A block that is present and empty is a statement — "I have none" —
 * and one that is absent is the absence of one: the tick resolves its own.
 */
public final class MotionWarpingIntentBlock implements MoveIntentBlock {

    /** {@link #viewFrame} when the client had no timeline to draw anybody on. */
    public static final long NO_FRAME = Long.MIN_VALUE;

    /** All of it travels: a request has one channel and the server reproduces a simulation the client already ran. */
    public static final ESStateSchema<MotionWarpingIntentBlock> SCHEMA =
            ESStateSchema.<MotionWarpingIntentBlock>builder()
                    .custom("targets", ESStateField.NET, MotionWarpingIntentBlock::writeTargets,
                            MotionWarpingIntentBlock::readTargets)
                    .custom("viewFrame", ESStateField.NET, (block, out) -> {
                        out.bool(block.viewFrame != NO_FRAME);
                        if (block.viewFrame != NO_FRAME) {
                            out.varLong(block.viewFrame);
                        }
                    }, (block, in) -> block.viewFrame = in.bool() ? in.varLong() : NO_FRAME)
                    .build();

    public static final MoveIntentBlockType<MotionWarpingIntentBlock> TYPE =
            MoveIntentBlocks.register("es:motion_warping", MotionWarpingIntentBlock::new, SCHEMA);

    /** This request's targets, or null when it carries none and the tick resolves its own. */
    @org.jetbrains.annotations.Nullable
    public static MotionWarpingIntentBlock of(MoveIntent intent) {
        return intent.peek(TYPE);
    }

    /** The targets, resolved — what {@code MoveEnv.warpTargets} is set to for the tick. */
    public final WarpTargetSet targets = new WarpTargetSet();

    /**
     * The server frame the client was drawing the bodies it watches at when it resolved {@link #targets}
     * ({@code ProxyTimeline.frame()}), or {@link #NO_FRAME}: what a server measures how far those bodies can have gone
     * since against.
     */
    public long viewFrame = NO_FRAME;

    @Override
    public void copyFrom(MoveIntentBlock other) {
        MotionWarpingIntentBlock them = (MotionWarpingIntentBlock) other;
        targets.copyFrom(them.targets);
        viewFrame = them.viewFrame;
    }

    /** What travels, compared: a target's name, transform, pause bits and entity, and the frame. */
    @Override
    public boolean matches(MoveIntentBlock other) {
        if (!(other instanceof MotionWarpingIntentBlock them) || viewFrame != them.viewFrame
                || targets.size() != them.targets.size()) {
            return false;
        }
        for (int i = 0; i < targets.size(); i++) {
            WarpTarget mine = targets.get(i);
            WarpTarget theirs = them.targets.get(i);
            if (!mine.name().equals(theirs.name()) || mine.x() != theirs.x() || mine.y() != theirs.y()
                    || mine.z() != theirs.z() || mine.yaw() != theirs.yaw() || mine.entityId() != theirs.entityId()
                    || mine.warpingPaused() != theirs.warpingPaused()
                    || mine.rootMotionPaused() != theirs.rootMotionPaused()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void reset() {
        targets.removeAll();
        viewFrame = NO_FRAME;
    }

    /** A target whose transform is not a number is dropped: it would be a warp toward nowhere for ever. */
    @Override
    public void sanitise() {
        targets.replaceAll(target -> Double.isFinite(target.x()) && Double.isFinite(target.y())
                && Double.isFinite(target.z()) && Float.isFinite(target.yaw()) ? target : null);
    }

    // ---- what a server takes of it ----

    /** What {@link #hold} asks of the world it runs in. */
    public interface Judge {

        /**
         * How far the client's target may be from where this side has it, blocks — when it follows the body
         * {@code entityId} (0 for none), as far as that body can have gone since the client drew it.
         */
        double margin(int entityId);

        /** Where this side has the body {@code entityId}, into {@code at} (x, y, z); false when it has none such. */
        boolean locate(int entityId, double[] at);
    }

    /**
     * How far a target this side has none of may lie from the body it follows and still be taken, blocks — what a
     * target is put off its body by ({@code Add Or Update Warp Target From Entity}'s offset; the snow sword stops
     * 1.4 short), with room.
     */
    public static final double OFFSET_SLACK = 2.0;

    /**
     * <b>The client's targets as a server takes them</b> (doc 54 §4):
     * <ul>
     *   <li>one this side has its own of the same name is taken when it is no further from ours than
     *       {@link Judge#margin} — else ours stands;</li>
     *   <li>one this side has none of yet — the client's script ran ahead of the server's — is taken only when it
     *       follows a body this side has and lies within the margin plus {@link #OFFSET_SLACK} of it; else it is
     *       dropped, and its window plays as authored;</li>
     *   <li>one only this side has is dropped: the client's set is what it simulated, and a target the server puts on
     *       the body by itself reaches the client and comes back in its request a round trip later.</li>
     * </ul>
     */
    public static void hold(WarpTargetSet theirs, WarpTargetSet ours, Judge judge, WarpTargetSet out) {
        out.removeAll();
        double[] at = new double[3];
        for (int i = 0; i < theirs.size(); i++) {
            WarpTarget them = theirs.get(i);
            WarpTarget own = ours.find(them.name());
            if (own != null) {
                out.addOrUpdate(within(them, own.x(), own.y(), own.z(), judge.margin(own.entityId())) ? them : own);
            } else if (them.entityId() > 0 && judge.locate(them.entityId(), at)
                    && within(them, at[0], at[1], at[2], judge.margin(them.entityId()) + OFFSET_SLACK)) {
                out.addOrUpdate(them);
            }
        }
    }

    private static boolean within(WarpTarget target, double x, double y, double z, double margin) {
        double dx = target.x() - x;
        double dy = target.y() - y;
        double dz = target.z() - z;
        return dx * dx + dy * dy + dz * dz <= margin * margin;
    }

    // ---- the wire ----

    private static void writeTargets(MotionWarpingIntentBlock block, ESStateOut out) {
        WarpTargetSet targets = block.targets;
        out.varInt(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            WarpTarget target = targets.get(i);
            out.utf(target.name());
            out.f64(target.x());
            out.f64(target.y());
            out.f64(target.z());
            out.f32(target.yaw());
            out.varInt(target.entityId());
            out.i8((target.warpingPaused() ? 1 : 0) | (target.rootMotionPaused() ? 2 : 0));
        }
    }

    /**
     * ⚠️ Every entry is decoded and the surplus dropped afterwards, as {@link WarpTargetSet#read} does and for its
     * reason: nothing frames this field, so stopping early would leave the rest of the request read from the wrong
     * place.
     */
    private static void readTargets(MotionWarpingIntentBlock block, ESStateIn in) {
        WarpTargetSet targets = block.targets;
        targets.removeAll();
        // bounded by what is left to read, as every reader here is: a count past it is a broken frame
        int count = Math.max(0, Math.min(in.varInt(), in.remaining()));
        for (int i = 0; i < count; i++) {
            String name = in.utf();
            double x = in.f64();
            double y = in.f64();
            double z = in.f64();
            float yaw = in.f32();
            int entityId = Math.max(0, in.varInt());
            int paused = in.i8();
            if (i < WarpTargetSet.MAX) {
                targets.addOrUpdate(new WarpTarget(name.isEmpty() ? "?" : name, x, y, z, yaw, false, entityId, "",
                        OffsetDirection.TARGET_FORWARD, null, 0f, (paused & 1) != 0, (paused & 2) != 0, null));
            }
        }
    }
}
