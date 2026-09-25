package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.FloorCheckResult;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * <b>Jumps without touching the ground — a double jump</b> — Unreal's {@code FLayeredMove_MultiJump}
 * ({@code MultiJumpLayeredMove.cpp}), rule for rule.
 *
 * <p>Queued when the jump is pressed, on the ground or in the air, and runs until the body stands on
 * a walkable floor again or has no jumps left — no duration of its own ({@code -1}), ended by
 * setting it to 0, as Unreal's is. Its first slice on a walkable floor is the jump from the ground
 * and nothing else; after that each fresh press is a jump in the air, one of
 * {@link #maximumInAirJumps}. A slice without a press adds nothing, so the air is the air mode's.
 *
 * <p>Reads {@code MoveInput.jumpJustPressed}, Unreal's {@code bIsJumpJustPressed}, and the floor the
 * last tick left on the blackboard ({@link CommonBlackboard#LAST_FLOOR_RESULT}), as Unreal's reads
 * its {@code LastFloorResult} — or, where a correction has just forgotten it, the legs' own word,
 * which Unreal's does not have. A jump that overrides the velocity keeps the velocity of the platform
 * it leaves, as Unreal's does ({@code MultiJumpLayeredMove.cpp:138-150}; see
 * {@code MoveEnv.baseVelocity}).
 */
public final class MultiJumpMove extends LayeredMove {

    public static final LayeredMoveType<MultiJumpMove> TYPE =
            LayeredMoves.register("es:multi_jump", MultiJumpMove::new);

    /** Jumps in the air before the body stands again — Unreal's {@code MaximumInAirJumps}, default 1. */
    public int maximumInAirJumps = 1;

    /**
     * Blocks per second along the body's up — Unreal's {@code UpwardsSpeed}. 8.4 is vanilla's jump,
     * where Unreal's 800 cm/s is its own.
     */
    public float upwardsSpeed = 8.4f;

    /** Unreal's {@code JumpsInAirRemaining} — set on the first slice, so -1 until then. */
    public int jumpsInAirRemaining = -1;

    /**
     * The frame of the last jump — Unreal's {@code TimeOfLastJumpMS}, on our clock: a frame is the
     * tick the request names ({@code MoveInput.tick}), the same on both ends and on a replay. What it
     * is for is refusing a second jump in the same frame, when a mode change splits it in two.
     */
    public int lastJumpFrame = Integer.MIN_VALUE;

    public MultiJumpMove() {
        duration = -1f;
        mixMode = MoveMixMode.OVERRIDE_VELOCITY;
    }

    public static MultiJumpMove of(int maximumInAirJumps, float upwardsSpeed) {
        MultiJumpMove move = new MultiJumpMove();
        move.maximumInAirJumps = Math.max(1, maximumInAirJumps);
        move.upwardsSpeed = Math.max(0f, upwardsSpeed);
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        FloorCheckResult floor = env.blackboard.tryGet(CommonBlackboard.LAST_FLOOR_RESULT,
                FloorCheckResult.class);
        // ⚠️ With nothing on the board, what the legs say — which is ours, not Unreal's: a correction
        // forgets the board, so the first tick it replays found no floor where the tick it replays
        // had one, took a jump off the ground for one in the air, and was corrected again for it.
        // The legs are in the state, which the correction put back.
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        boolean onWalkableFloor = floor != null ? floor.walkableFloor : legs != null && legs.grounded;
        // Unreal's StartSimTimeMs == BaseSimTimeMs: the move's first slice
        boolean first = elapsed <= Float.MIN_VALUE;
        if (first) {
            jumpsInAirRemaining = maximumInAirJumps;
        }

        boolean jumped = false;
        if (input.jumpJustPressed) {
            if (first && onWalkableFloor) {
                // the first jump, from a floor: the jump from walking, and out, so it is not also
                // counted as one in the air
                return performJump(state, input, env, settings, out);
            }
            // ⚠️ "not the frame of the last jump", where Unreal's is "later than it": our frames can
            // start again lower — a server that begins running a client's requests numbers by them
            if (input.tick != lastJumpFrame && jumpsInAirRemaining > 0) {
                jumpsInAirRemaining--;
                jumped = performJump(state, input, env, settings, out);
            } else {
                // nothing added, so the air mode's own control is what the body gets
                out.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
            }
        } else {
            out.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        }

        // standing on a floor it did not start on, or out of jumps: done
        if ((onWalkableFloor && !first) || jumpsInAirRemaining <= 0) {
            duration = 0f;
        }
        return jumped;
    }

    private boolean performJump(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                                ProposedMove out) {
        lastJumpFrame = input.tick;
        out.requestMode(settings.airMode(), 0f);
        // in the body's frame, as a move is asked inside the solver (doc 43): up is +y
        switch (mixMode) {
            case ADDITIVE_VELOCITY -> out.velocity.set(0f, upwardsSpeed, 0f);
            // the jump replaces the vertical and keeps the rest, which is what makes a jump taken at
            // a run go somewhere — and the platform it leaves, whose velocity it keeps
            case OVERRIDE_VELOCITY, OVERRIDE_ALL -> {
                out.velocity.set(state.velocity.x, upwardsSpeed, state.velocity.z);
                if (env.baseVelocity.lengthSquared() > 0f) {
                    out.velocity.add(com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(
                            env.up, new org.joml.Vector3f(env.baseVelocity)));
                }
            }
            default -> {
                WarnOnce.warn("multi-jump-mix-mode",
                        "a Multi Jump layered move was queued as {} and did nothing", mixMode);
                return false;
            }
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.varInt(maximumInAirJumps);
        out.f32(upwardsSpeed);
        out.varInt(jumpsInAirRemaining);
        out.varInt(lastJumpFrame);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        maximumInAirJumps = in.varInt();
        upwardsSpeed = in.f32();
        jumpsInAirRemaining = in.varInt();
        lastJumpFrame = in.varInt();
    }

    @Override
    public LayeredMove copy() {
        MultiJumpMove copy = copyBase(new MultiJumpMove());
        copy.maximumInAirJumps = maximumInAirJumps;
        copy.upwardsSpeed = upwardsSpeed;
        copy.jumpsInAirRemaining = jumpsInAirRemaining;
        copy.lastJumpFrame = lastJumpFrame;
        return copy;
    }
}
