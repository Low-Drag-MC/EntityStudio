package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Everything about a mover that survives from one tick to the next.
 *
 * <p><b>All of it, with nothing left outside.</b> That is not tidiness — it is the requirement that
 * makes rollback possible: a correction restores one of these and replays the inputs since, so any
 * state living somewhere else (a field on a mode, a counter on the component) would survive the
 * rollback and desynchronise silently. It is why {@link MovementMode} implementations are stateless
 * singletons and keep their memory in a {@link MoveStateBlock} here instead.
 *
 * <p><b>Only what every mover has is a field.</b> A velocity, which mode is running, and the tick
 * this is the result of — a flying sword, a lift and a walking character all have exactly those.
 * Anything narrower is a block: standing on a floor and having a jump budget are facts about
 * things with legs, and a projectile carrying a jump count is how a struct starts collecting
 * everybody's special cases.
 *
 * <p>This is Unreal's {@code FMoverSyncState}: a small universal core plus a collection of typed
 * blocks that features bring with them. Its predecessor — {@code FSavedMove_Character}, a fixed
 * struct hand-mirroring {@code UCharacterMovementComponent}'s fields — is why adding one predicted
 * variable in Unreal means editing four places and why almost nobody adds a movement mode.
 *
 * <p>Position is <b>not</b> here. The world owns that: the entity's own position is the truth, and
 * duplicating it would create a second one that can disagree.
 *
 * <p>Nor is a sequence number. There was one — "the anchor a correction refers to" — and it was
 * never written by anything that simulates, so it travelled in every correction as a zero and
 * {@link #matches} compared it as though it meant something. The anchor is the backend's own frame
 * number ({@code ReplayBackend}); a second copy of it here could only ever disagree with the first.
 */
public final class MoveState {

    /** Blocks per second, world space. */
    public final Vector3f velocity = new Vector3f();

    /**
     * Which way the body faces, in degrees, Minecraft's convention — 0 is +Z, 90 is −X.
     *
     * <p><b>Here and not left to the entity, which is the opposite of what was done with position</b>,
     * so the reason is worth writing down. Position is read back out of the world after every move
     * because the world can disagree with the request — a wall, a step, a shove. Rotation has no such
     * conversation: {@code setRotation} always succeeds, so there is no second answer to reconcile
     * with. What there <i>is</i> instead is a solver that may not read the world at all, so a facing
     * it has to turn gradually toward a target has nowhere else to come from.
     *
     * <p>Being state rather than a field on the entity is also what makes it survive a rollback and
     * travel in a correction, both for free — and a mispredicted facing that could never be corrected
     * is a body that drifts a little further from the server's every time it turns, silently, because
     * position keeps agreeing the whole time. This is Unreal's {@code FMoverDefaultSyncState}, which
     * holds {@code Orientation} for exactly these reasons.
     */
    public float yaw;

    /**
     * Body pitch, degrees. Written by nothing today.
     *
     * <p>Present because leaving it out means the wire format changes the day something flies:
     * {@code MoveStateCodec} is what a correction is made of, and it costs four bytes to not have
     * that problem — the same trade {@link MoveInput#tick} records. Nothing in Minecraft pitches a
     * walking body, so no mode proposes an angular pitch and this stays at whatever the entity was
     * spawned with.
     */
    public float pitch;

    /**
     * The mode currently simulating this mover, by registry id.
     *
     * <p>Starts as {@link MovementModes#NONE}: which mode a mover starts in is a property of its
     * {@link ModeTable}, not of this struct, and a mover whose table has no {@code es:falling} would
     * otherwise begin life pointing at a mode it does not have.
     */
    public String modeId = MovementModes.NONE;

    /**
     * Feature state, indexed by {@link MoveStateBlockType#index()}.
     *
     * <p>Created on first access rather than up front, so a mover that only ever flies never
     * allocates the block that describes standing on a floor.
     */
    private MoveStateBlock[] blocks = new MoveStateBlock[0];

    /**
     * This mover's slice of the named kind, created if it does not have one yet.
     *
     * <p>Typed, and reached through a registered type rather than an index the caller picked, so
     * two independently written modes cannot claim the same storage. That collision was possible
     * with the fixed {@code float[8]} this replaced, and it had no symptom beyond a value quietly
     * resetting.
     */
    @SuppressWarnings("unchecked")
    public <T extends MoveStateBlock> T block(MoveStateBlockType<T> type) {
        int index = type.index();
        if (index >= blocks.length) {
            MoveStateBlock[] grown = new MoveStateBlock[MoveStateBlocks.count()];
            System.arraycopy(blocks, 0, grown, 0, blocks.length);
            blocks = grown;
        }
        MoveStateBlock block = blocks[index];
        if (block == null) {
            block = type.create();
            blocks[index] = block;
        }
        return (T) block;
    }

    /** The slice, or null when this mover has never needed one. Avoids creating it just to look. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MoveStateBlock> T peek(MoveStateBlockType<T> type) {
        int index = type.index();
        return index < blocks.length ? (T) blocks[index] : null;
    }

    public void copyFrom(MoveState other) {
        velocity.set(other.velocity);
        modeId = other.modeId;
        yaw = other.yaw;
        pitch = other.pitch;

        if (blocks.length < other.blocks.length) {
            MoveStateBlock[] grown = new MoveStateBlock[other.blocks.length];
            System.arraycopy(blocks, 0, grown, 0, blocks.length);
            blocks = grown;
        }
        for (int i = 0; i < blocks.length; i++) {
            MoveStateBlock source = i < other.blocks.length ? other.blocks[i] : null;
            if (source == null) {
                // the source never needed this block; ours must not survive the copy, or a rollback
                // would restore a state the original run did not have
                blocks[i] = null;
                continue;
            }
            if (blocks[i] == null) {
                blocks[i] = MoveStateBlocks.byIndex(i).create();
            }
            blocks[i].copyFrom(source);
        }
    }

    public MoveState copy() {
        MoveState copy = new MoveState();
        copy.copyFrom(this);
        return copy;
    }

    /** Horizontal speed — the value locomotion blends on, and the reason it is not derived twice. */
    public float horizontalSpeed() {
        return (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
    }

    public void stop() {
        velocity.zero();
    }

    /**
     * Exact equality, for asserting that a replay reproduced a state.
     *
     * <p>Exact and not approximate on purpose: replay divergence starts small and compounds, so a
     * tolerance here would hide the first tick where it went wrong, which is the only tick that
     * explains anything.
     */
    public boolean matches(MoveState other) {
        if (!modeId.equals(other.modeId) || !velocity.equals(other.velocity, 0f)
                || yaw != other.yaw || pitch != other.pitch) {
            return false;
        }
        int width = Math.max(blocks.length, other.blocks.length);
        for (int i = 0; i < width; i++) {
            MoveStateBlock mine = i < blocks.length ? blocks[i] : null;
            MoveStateBlock theirs = i < other.blocks.length ? other.blocks[i] : null;
            if (mine == null || theirs == null) {
                // one of them never needed this block. That is only a difference if the other one
                // holds something other than its starting value.
                MoveStateBlock present = mine == null ? theirs : mine;
                if (present != null && !present.matches(MoveStateBlocks.byIndex(i).create())) {
                    return false;
                }
                continue;
            }
            if (!mine.matches(theirs)) {
                return false;
            }
        }
        return true;
    }
}
