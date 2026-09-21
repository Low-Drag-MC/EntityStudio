package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.List;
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


    /**
     * <b>The one description of a mover's state on any wire.</b>
     *
     * <p>A rollback correction asks for {@link ESStateSchema#allMask()}; a broadcast to watchers
     * asks for {@link ESStateSchema#netMask()}; both go through this. There used to be two encoders
     * — {@code MoveStateCodec} walking the block registry into NBT for corrections, and a hand-
     * written pair of {@code writeState}/{@code readState} on the component for the broadcast — and
     * the consequence was not merely duplication: a block registered by another mod travelled
     * perfectly in a correction and was <b>invisible</b> in the broadcast, silently, because only
     * one of the two was written to walk the registry.
     *
     * <p><b>Velocity carries no {@code NET} flag and the orientation does.</b> That asymmetry is the
     * point. Vanilla's entity tracker already broadcasts {@code deltaMovement} for anything with
     * {@code trackDeltas} and {@code SimulatedBackend} reads it straight out of the entity, so
     * sending it again would be paying for a second answer that can disagree with the first.
     *
     * <p>The orientation has no such donor. Vanilla broadcasts {@code yRot} — <b>where an entity is
     * looking</b>, which is a different quantity from where its body points, and the one every
     * vanilla system means by "facing" (ray casts, aggro, {@code getLookAngle}). The body angle is
     * {@code yBodyRot}, it is <b>not replicated at all</b>, and each client re-derives it locally
     * from the direction it observes the entity travelling in. That is fine for a cow and useless
     * here: the whole reason this field exists is that the body may deliberately point somewhere
     * other than the travel direction, and a receiver re-deriving it would reconstruct precisely the
     * behaviour we are replacing. So it travels, and both ends agree by being told rather than by
     * both guessing well. Pitch and roll travel with it, because an orientation replicated in one
     * axis is not an orientation.
     *
     * <p>{@code SAVE} for the same reason: a dragon that logs out banked and rolls back to level on
     * load has lost simulation state, and vanilla will not restore it — it rebuilds {@code yBodyRot}
     * from the head angle.
     *
     * <p>⚠️ <b>Per mover kind, not one global schema, and that is the whole point.</b> It used to
     * fold in <i>every</i> block anybody had registered, so a dragon's state carried a character's
     * grounded flag, floor normal and jump count — written as defaults on every correction, every
     * snapshot and every save, and counted against a {@link ESStateSchema#MAX_FIELDS} ceiling of 64
     * that every feature in the game shared. A mover now declares what it keeps
     * ({@code MovementComponent.stateBlocks}, the union over its modes), so a dragon that cannot
     * jump has no jump budget anywhere: not in memory, not on the wire, not on disk, and not in
     * anybody's field budget.
     *
     * <p><b>This does not make the two ends easier to desync.</b> A component's schema is built once
     * per component <i>class</i> ({@code ESComponent.stateSchema}), and both ends build the same
     * class for the same entity because both built it from the same prefab. That is the agreement
     * every other component already relies on, and {@code ESStateWire} sends the field count and a
     * shape digest with every full snapshot, so a disagreement is caught rather than decoded into
     * the wrong fields.
     *
     * <p>Blocks are folded in {@linkplain MoveStateBlocks#sorted() by id}, not in the order the
     * caller listed them: the mask addresses fields by position, and two installations that agree on
     * every block can still have loaded them in different orders.
     *
     * <p>⚠️ <b>Builds every time; the caching belongs to the caller and there must be exactly one
     * of it.</b> There was a second cache here, keyed by block set. Two caches meant two answers to
     * "has the registry moved since this was built": {@code MovementComponent} holds the schema it
     * was handed and re-asks only when <i>its</i> generation check fires, so an entry replaced here
     * changed nothing for a mover already holding the old one — and the two ends of a connection
     * could then be writing different shapes. It cost a whole multi-client scenario's remote pose to
     * find, because that is what a mover reading somebody else's field looks like from outside.
     */
    public static ESStateSchema<MoveState> schema(List<MoveStateBlockType<?>> blocks) {
        List<MoveStateBlockType<?>> ordered = MoveStateBlocks.sorted().stream()
                .filter(blocks::contains).toList();
        int orientation = ESStateField.NET | ESStateField.SAVE;
        var builder = ESStateSchema.<MoveState>builder()
                .vec3f("velocity", 0, state -> state.velocity)
                // ⚠️⚠️ NET, unlike the velocity above, and the asymmetry is the point: vanilla
                // broadcasts deltaMovement so the velocity has a donor, and nothing anywhere
                // broadcasts what a body is TRYING to do. A watcher's animation graph and its
                // orientation warping both want this, and without it they read the velocity —
                // which is zero for a character pushing against a wall.
                .vec3f("moveIntent", ESStateField.NET, state -> state.moveDirectionIntent)
                .f32("yaw", orientation, state -> state.yaw, (state, value) -> state.yaw = value)
                .f32("pitch", orientation, state -> state.pitch,
                        (state, value) -> state.pitch = value)
                .f32("roll", orientation, state -> state.roll,
                        (state, value) -> state.roll = value)
                .utf("mode", ESStateField.NET, state -> state.modeId,
                        (state, value) -> state.modeId = value)
                // A list of instances, so it cannot be fields — this is what custom() is for.
                // NET because a watcher blending a hit reaction has to know the body was shoved
                // rather than that it merely started moving; SAVE because a body logging out
                // mid-dash should not land having never dashed.
                .custom("layered", ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.layered.write(out),
                        (state, in) -> state.layered.read(in))
                // ⚠️ The same flags and the same reasoning, one channel over. NET because a
                // modifier changes what a watcher should expect the body to do — a slowed body
                // that replicated as unslowed is a proxy predicting the wrong speed for as long
                // as it lasts; SAVE because a debuff should survive a relog exactly as a dash does.
                .custom("modifiers", ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.modifiers.write(out),
                        (state, in) -> state.modifiers.read(in));
        for (MoveStateBlockType<?> type : ordered) {
            embed(builder, type);
        }
        return builder.build();
    }

    private static <T extends MoveStateBlock> void embed(ESStateSchema.Builder<MoveState> builder,
                                                         MoveStateBlockType<T> type) {
        builder.embed(type.id(), type.schema(), ESStateField.NET | ESStateField.SAVE,
                state -> state.block(type),
                state -> {
                    T block = state.peek(type);
                    // a mover that never needed this block answers with the block's defaults, which
                    // is exactly what matches() already means by a null slot. Handing over a live
                    // one instead would give it a floor it never stood on
                    return block == null ? type.defaults() : block;
                });
    }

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
     * Body pitch, degrees, positive nose-down — {@link Orientation}'s convention, which is
     * {@code Entity.getXRot}'s.
     *
     * <p>Written by nothing today: nothing in Minecraft pitches a walking body, so no mode proposes
     * an angular pitch and this stays wherever the mover was seeded. Present because leaving it out
     * means the wire format changes the day something flies — {@code MoveStateCodec} is what a
     * correction is made of, and it costs four bytes to not have that problem, the same trade
     * {@link MoveInput#tick} records.
     */
    public float pitch;

    /**
     * Body roll, degrees, positive banking <b>right side down</b> — see {@link Orientation}.
     *
     * <p><b>The axis Minecraft does not have.</b> An {@code Entity} carries two angles and there is
     * no third to write this into, so this field is the only place a banked body exists: our own
     * renderers read it from here and a vanilla-rendered body cannot show it at all. That makes the
     * entity's pair a <i>projection</i> of the orientation rather than the orientation, which is
     * worth saying out loud because it is the thing that would otherwise be discovered late.
     *
     * <p>Also written by nothing today, and here anyway. The alternative to carrying it now is
     * carrying it later, and "later" means changing {@link #schema()} — which is the shape a
     * correction is encoded against and the shape every watching client decodes. Doing that once,
     * before anything depends on it, costs four bytes; doing it afterwards costs a protocol break.
     */
    public float roll;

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
     * <b>Which way the body is trying to go</b>, world space, length 1 at full speed — Unreal's
     * {@code FMoverDefaultSyncState::MoveDirectionIntent}.
     *
     * <p>Written from the tick's final proposal, so it is what the body <i>decided</i> rather than
     * what any one input said. See {@link ProposedMove#directionIntent} for why it is not the same
     * thing as a normalised velocity.
     */
    public final Vector3f moveDirectionIntent = new Vector3f();

    /**
     * The temporary contributions running on this mover — knockback, a dash, a montage's root motion.
     *
     * <p><b>Here, in the state, and that is the whole design.</b> It is what makes a shove survive a
     * rollback: a correction restores a {@code MoveState}, so it restores the group, and the replay
     * re-runs the moves rather than losing them. The predecessor was an {@code addImpulse} that
     * added to {@link #velocity} directly, which is in none of the three things a replayed tick is
     * reproduced from and therefore vanished on the first correction after every shove.
     */
    public final LayeredMoveGroup layered = new LayeredMoveGroup();

    /**
     * What is changing the terms this body moves under — see {@code MovementModifier}.
     *
     * <p>State rather than a field on the mover, for the reason {@link #layered} is: a correction
     * rewinds it and a replay re-runs with it, and a modifier that lived outside the state would
     * be applied during the original tick and not during the replay of it.
     */
    public final com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierGroup modifiers =
            new com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierGroup();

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

    /**
     * The same slice, or null when this mover has never needed one — <b>without creating it</b>.
     *
     * <p>⚠️ For a reader that wants to know rather than to use: asking through {@link #block} makes
     * the answer true. A mover with no legs deliberately allocates no {@link CharacterMoveBlock},
     * and a guard exists to keep it that way — so "was this body standing" has to be a question that
     * can be answered "it has no legs".
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public <T extends MoveStateBlock> T blockIfPresent(MoveStateBlockType<T> type) {
        int index = type.index();
        return index >= 0 && index < blocks.length ? (T) blocks[index] : null;
    }

    /**
     * Lets every block this mover has fold in what was asked for this tick — see
     * {@link MoveStateBlock#observeInput}.
     *
     * <p>Only blocks that already exist. Creating one here would give every mover in the world a
     * character block on its first tick, which is the allocation the whole block mechanism exists to
     * avoid: a flying sword has no legs and should not carry a jump budget.
     */
    public void observeInput(MoveInput input) {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].observeInput(input);
            }
        }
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
        roll = other.roll;
        // deep, never by reference: a snapshot sharing move objects with the live state would have
        // the replay advance the very elapsed times it might need to restore from again
        moveDirectionIntent.set(other.moveDirectionIntent);
        layered.copyFrom(other.layered);
        modifiers.copyFrom(other.modifiers);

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

    /**
     * The three angles as one rotation — see {@link Orientation} for what they mean and in what
     * order they compose.
     */
    public org.joml.Quaternionf orientation(org.joml.Quaternionf dest) {
        return Orientation.toQuaternion(yaw, pitch, roll, dest);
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
     *
     * <p><b>Everything {@link #copyFrom} copies, including {@link #layered}.</b> The two have to
     * agree on what a state <i>is</i>: a snapshot deep-copies the running moves "elapsed included",
     * so a comparison that skipped them would call a replay identical while one side was still
     * being pushed by a knockback the other had never started.
     */
    public boolean matches(MoveState other) {
        if (!modeId.equals(other.modeId) || !velocity.equals(other.velocity, 0f)
                || yaw != other.yaw || pitch != other.pitch || roll != other.roll
                || !moveDirectionIntent.equals(other.moveDirectionIntent, 0f)) {
            return false;
        }
        if (!sameLayered(layered, other.layered)) {
            return false;
        }
        // ⚠️⚠️⚠️ And the modifiers, for the reason stated above about layered moves — the two
        // lists have exactly the same standing. Left out, a client carrying a slow the server does
        // not (or the other way round) compares as IDENTICAL, so the correction that would fix it
        // is never sent and the body runs at the wrong speed for as long as the modifier lasts.
        // It was left out once: `copyFrom` was updated and this was not, which is precisely the
        // disagreement about "what a state is" that this javadoc warns against.
        if (!modifiers.matches(other.modifiers)) {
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

    /**
     * Whether two groups are running the same moves, at the same point in each.
     *
     * <p>Through each move's own {@link LayeredMove#write} rather than a hand-written field list:
     * that method is contractually "everything this move needs to be reconstructed, elapsed
     * included", so it is the one description that a new kind of move cannot forget to extend. The
     * type is checked by identity first, because two kinds are free to serialise to the same bytes.
     *
     * <p>Not the group's own {@code write}: that one puts the registry index on the wire, and this
     * comparison must work in a unit test that never bootstrapped the registry. It allocates, which
     * is fine — the only callers are assertions.
     */
    private static boolean sameLayered(LayeredMoveGroup mine, LayeredMoveGroup theirs) {
        List<LayeredMove> ours = mine.moves();
        List<LayeredMove> others = theirs.moves();
        if (ours.size() != others.size()) {
            return false;
        }
        if (ours.isEmpty()) {
            return true;
        }
        ESStateBytes left = new ESStateBytes(32);
        ESStateBytes right = new ESStateBytes(32);
        for (int i = 0; i < ours.size(); i++) {
            LayeredMove a = ours.get(i);
            LayeredMove b = others.get(i);
            if (a.type() != b.type()) {
                return false;
            }
            left.clear();
            right.clear();
            a.write(left);
            b.write(right);
            if (!left.contentEquals(right.toByteArray())) {
                return false;
            }
        }
        return true;
    }
}
