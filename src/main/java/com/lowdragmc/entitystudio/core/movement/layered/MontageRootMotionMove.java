package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

/**
 * A montage's root motion as a layered move — Unreal Mover 2.0's {@code FLayeredMove_AnimRootMotion}
 * ({@code AnimRootMotionLayeredMove.cpp:36-115}), the game-thread variant (doc 24 §4.4).
 *
 * <p><b>It is a pure function of the asset, a start position and elapsed time</b>, which is the
 * whole point of it being a move rather than the montage writing the body's position: it lives in
 * {@code MoveState.layered}, so it is snapshotted, replicated to simulated proxies, restored by a
 * correction and re-run by a replay, exactly like a knockback. What it reads is
 * {@code start + elapsed·rate} to {@code start + (elapsed + dt)·rate} of the montage's first slot
 * track, through {@link MontageRootMotion#accumulate} — the same extraction the player uses, so a
 * body carried by this and a mesh posed by the graph travel the same distance.
 *
 * <p>Two things it does not know, on purpose:
 * <ul>
 *   <li><b>Section links.</b> The position is linear; a montage that loops a section keeps playing
 *       on the mesh while this runs past the asset's end and contributes nothing more. Unreal's
 *       game-thread move has the same limit; its simulation-driven variant is the fix, and doc 24
 *       §4.4 lists it as the second step.</li>
 *   <li><b>Blend weight.</b> The travel is not scaled by the montage's weight during its blend
 *       out, as the game-thread move in Unreal does not scale it either.</li>
 * </ul>
 *
 * <p>{@link MoveMixMode#OVERRIDE_EXCEPT_VERTICAL_VELOCITY}, not {@code OverrideAll}: doc 19 §6.7
 * settled that a body keeps its mode's turning while a layered move carries it, and the same
 * applies here — so yaw root motion is not applied by this move (the turn is the mode's; the
 * importer produces no yaw curves today, so nothing is lost yet) — and the vertical is the mode's
 * too, for the reason the constructor gives.
 *
 * <p>{@link FinishVelocity#stop()}: a lunge ends where it lands, it does not slide on at the speed
 * of its last frame.
 */
public final class MontageRootMotionMove extends LayeredMove {

    public static final LayeredMoveType<MontageRootMotionMove> TYPE =
            LayeredMoves.register("es:montage_root_motion", MontageRootMotionMove::new);

    /** The montage, by the reference its side's library resolves — see {@link MontageAssets}. */
    public String montageRef = "";
    /** Montage position when this move started, seconds. */
    public float startPosition;
    /** The montage's play rate; negative plays it backwards. */
    public float playRate = 1f;
    /**
     * Model units to blocks — the prefab's own scale on this host, {@code PrefabInstance.hostScale()}.
     *
     * <p>⚠️ A clip's root motion is in the <b>mesh's</b> units, whatever the artist exported in: a
     * Khronos fox is a hundred units tall. The renderer scales the whole prefab by this when it
     * draws it, and the graph's own root motion is written in prefab-local space and so is scaled
     * with it. This move writes a <b>world</b> velocity, so it has to do the conversion itself, or
     * a fox's lunge would carry the body a hundred and forty times too far.
     *
     * <p>Captured when the move is made rather than read per tick: the height a scale is derived
     * from changes when an entity crouches, and a move whose distance depended on that would not
     * survive a replay.
     */
    public float modelScale = 1f;

    // the asset, re-resolved whenever the reference or the library changes; never on the wire
    @Nullable
    private transient Montage montage;
    @Nullable
    private transient Clip[] clips;
    @Nullable
    private transient MontageAssets boundTo;
    private transient String boundRef = "";
    private final transient float[] travel = new float[4];
    private final transient Vector3f scratch = new Vector3f();

    public MontageRootMotionMove() {
        // ⚠️ Except the vertical. The importer leaves an animation's vertical motion in the pose
        // and lifts only the horizontal travel, so this move's dy is always zero — overriding with
        // it would delete the mode's gravity and give nothing back, and a character who rolls off
        // a ledge would float until the montage ended. Unreal keeps the vertical for the same
        // reason (CharacterMovementComponent.cpp:2170-2188).
        mixMode = MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY;
        finish.stop();
    }

    /**
     * The move for a montage that just started playing.
     *
     * <p>Its duration is how long the montage has left at this rate, so a move whose montage
     * ended without anybody cancelling it — an entity unloaded mid-lunge, a listener that never
     * ran — cannot carry the body forever. The player cancels it earlier when the montage ends.
     *
     * @param montageLength the asset's length, seconds
     */
    public static MontageRootMotionMove of(String montageRef, float startPosition, float playRate,
                                           float montageLength, float modelScale) {
        MontageRootMotionMove move = new MontageRootMotionMove();
        move.montageRef = montageRef;
        move.startPosition = startPosition;
        move.playRate = playRate;
        move.modelScale = modelScale;
        if (playRate > 0f) {
            move.duration = Math.max(0f, (montageLength - startPosition) / playRate);
        } else if (playRate < 0f) {
            move.duration = Math.max(0f, startPosition / -playRate);
        } else {
            move.duration = -1f;   // parked: until the montage is stopped
        }
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                MoveSettings settings, ProposedMove out) {
        float dt = input.dt;
        if (dt <= 0f || !bind(env.assets)) {
            return false;
        }
        float from = startPosition + elapsed * playRate;
        float to = from + dt * playRate;
        travel[0] = travel[1] = travel[2] = travel[3] = 0f;
        if (!MontageRootMotion.accumulate(montage, segmentClips, from, to, travel, scratch)) {
            return false;
        }
        // model space → the world: the model's half turn, then the body's facing (the same two
        // turns the renderer applies to the mesh — PrefabInstance.toHostSpace and the body yaw)
        out.velocity.set(travel[0], travel[1], travel[2])
                .mul(modelScale)
                .rotateY((float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN - state.yaw))
                .div(dt);
        return true;
    }

    @Nullable
    private Clip clipAt(int segment) {
        Clip[] bound = clips;
        return bound == null || segment >= bound.length ? null : bound[segment];
    }

    /** Bound once: a method reference made per tick per moving entity is an allocation per tick. */
    private final MontageRootMotion.SegmentClips segmentClips = this::clipAt;

    /**
     * Resolves the montage and its first slot's clips, once per (library, reference). ⚠️ Not
     * re-asked every tick: a resolver that decodes per call would make every tick a re-bind, and a
     * clip the library happened not to answer on one of them would be a tick of travel lost — so
     * a montage saved over mid-lunge is finished with the segments the lunge started with, which
     * is a second of the old asset at most.
     */
    private boolean bind(@Nullable MontageAssets assets) {
        if (assets == null || montageRef.isEmpty()) {
            return false;
        }
        if (assets == boundTo && montageRef.equals(boundRef) && montage != null) {
            return true;
        }
        boundTo = assets;
        boundRef = montageRef;
        montage = assets.montage(montageRef);
        clips = null;
        if (montage == null || montage.slotTrackCount() == 0) {
            montage = null;
            return false;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        Clip[] resolved = new Clip[segments.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = assets.clip(segments.get(i).clipName());
        }
        clips = resolved;
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.utf(montageRef);
        out.f32(startPosition);
        out.f32(playRate);
        out.f32(modelScale);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        montageRef = in.utf();
        startPosition = in.f32();
        playRate = in.f32();
        modelScale = in.f32();
    }

    @Override
    public LayeredMove copy() {
        MontageRootMotionMove copy = copyBase(new MontageRootMotionMove());
        copy.montageRef = montageRef;
        copy.startPosition = startPosition;
        copy.playRate = playRate;
        copy.modelScale = modelScale;
        return copy;
    }

    @Override
    public String toString() {
        return "MontageRootMotionMove[" + montageRef + " from " + startPosition + " x" + playRate
                + ", elapsed " + elapsed + "/" + duration + "]";
    }
}
