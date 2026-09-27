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
 * <h2>⭐⭐⭐ Where the body is, is here</h2>
 *
 * <p>It was not, and the argument for leaving it out was that the world owns a position and a
 * second copy could disagree with the first. That is true of a <i>duplicate</i> and this is not
 * one: the location here is re-read from the entity at the start of every tick and advanced by
 * exactly what each sweep achieved, so there is one number and the world is still what establishes
 * it. What having it here buys is everything the absence cost —
 *
 * <ul>
 *   <li>the solver can say "you have drifted off your plane, come back", which it could not, so a
 *       plane constraint had to be <b>two halves</b> in two files, one of which could only run
 *       where there was an entity;</li>
 *   <li>a rollback restores a state and is done, instead of a state plus a position kept beside it
 *       in {@code MoveSnapshot} and a third copy on the wire in {@code MoveCorrection};</li>
 *   <li>and it can be <b>relative to what the body is standing on</b>, which is the whole of the
 *       next paragraph.</li>
 * </ul>
 *
 * <h2>⭐ Relative to the movement base if there is one, world space otherwise</h2>
 *
 * <p>Every comment on {@code FMoverDefaultSyncState}'s fields says exactly this, and the reason is
 * not tidiness: a body standing on a moving platform has a <b>stable</b> location while the
 * platform travels, so a correction that arrives three ticks late still says something true. Told
 * "you were at world (12.5, 64, 8.1)" the client would put the body where the platform no longer
 * is; told "you were 0.3 blocks forward of the middle of entity 57, whose middle was there at the
 * time" it can reconstruct both the moment and the present. {@link #updateCurrentMovementBase()} is
 * what turns the second into motion: re-capture where the platform is now, keep the base-relative
 * offset, and the world location has moved by exactly what the platform did — rotation included.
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
                // ⚠️⚠️⚠️ DOUBLES, and that is why this is a custom field rather than three f32s.
                // A Minecraft coordinate runs to 30,000,000 and a float has 24 bits of mantissa:
                // out there one float step is two blocks, so a correction written in floats would
                // not only be imprecise, it would be a correction that moves a body that was
                // already right. The plane constraint learned this the expensive way — see
                // MovementUtils.offPlane.
                //
                // ⚠️ No NET and no SAVE, exactly like the velocity above and for the same reason:
                // vanilla already broadcasts and saves an entity's position, so a second copy on
                // those two channels could only disagree with the first. It travels in a
                // CORRECTION, which asks for allMask() — and a correction is the one message where
                // our number is the authority.
                .custom("location", 0,
                        (state, out) -> {
                            out.f64(state.x);
                            out.f64(state.y);
                            out.f64(state.z);
                        },
                        (state, in) -> {
                            state.x = in.f64();
                            state.y = in.f64();
                            state.z = in.f64();
                        })
                // What the body is standing on, and where that was when this location was measured.
                // ⚠️ Without the captured transform the location above means nothing: it is an
                // offset from a platform, and a receiver that read it against the platform's
                // CURRENT position would apply the platform's travel twice.
                .custom("movementBase", 0,
                        (state, out) -> {
                            out.i32(state.baseId);
                            out.f64(state.baseX);
                            out.f64(state.baseY);
                            out.f64(state.baseZ);
                            out.f32(state.baseYaw);
                        },
                        (state, in) -> {
                            state.baseId = in.i32();
                            state.baseX = in.f64();
                            state.baseY = in.f64();
                            state.baseZ = in.f64();
                            state.setBaseYaw(in.f32());
                            // ⚠️ The live object is NOT the id, and a decoded state has only the
                            // id. Dropping it here is what forces resolveMovementBase() to look the
                            // platform up again; keeping the one we happened to be holding would
                            // have a corrected client carried by whatever it was standing on before
                            // the correction.
                            state.base = null;
                        })
                // ⚠️⚠️ NET, unlike the velocity above, and the asymmetry is the point: vanilla
                // broadcasts deltaMovement so the velocity has a donor, and nothing anywhere
                // broadcasts what a body is TRYING to do. A watcher's animation graph and its
                // orientation warping both want this, and without it they read the velocity —
                // which is zero for a character pushing against a wall.
                .vec3f("moveIntent", ESStateField.NET, state -> state.moveDirectionIntent)
                // ⚠️ NET, and the asymmetry with the velocity above is the same one, reversed: no
                // vanilla channel carries how fast a body is TURNING. A watcher blending a turn in
                // place, and orientation warping deciding how far to counter-rotate the feet, both
                // want the rate rather than a difference of two replicated angles — which is the
                // same number divided by however long the packets happened to be apart.
                .vec3f("angularVelocity", ESStateField.NET, state -> state.angularVelocityDegrees)
                .f32("yaw", orientation, state -> state.yaw, (state, value) -> state.yaw = value)
                .f32("pitch", orientation, state -> state.pitch,
                        (state, value) -> state.pitch = value)
                .f32("roll", orientation, state -> state.roll,
                        (state, value) -> state.roll = value)
                .utf("mode", ESStateField.NET, state -> state.modeId,
                        (state, value) -> state.modeId = value)
                // NET and not SAVE: see modeRequested
                .bool("modeRequested", ESStateField.NET, state -> state.modeRequested,
                        (state, value) -> state.modeRequested = value)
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
                        (state, in) -> state.modifiers.read(in))
                // NET because a watcher has to draw a body standing on a wall the right way up, and
                // cannot derive which way that is; SAVE because a body in a flipped room should not
                // fall out of the ceiling when the chunk reloads. See GravityOverrides for why this
                // is state at all, which Unreal's is not.
                .custom("gravity", ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.gravity.write(out),
                        (state, in) -> state.gravity.read(in));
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
     * What this body's gravity and up are overridden to — Unreal's {@code SetGravityOverride} and
     * {@code SetUpDirectionOverride}, kept in the state; see {@link GravityOverrides}. The solver
     * resolves it into {@link MoveEnv#up} at the top of every step.
     */
    public final GravityOverrides gravity = new GravityOverrides();

    /**
     * How fast the body is turning, degrees per second, as (pitch, yaw, roll) — Unreal's
     * {@code AngularVelocityDegrees}.
     *
     * <p>Written from the turn the tick actually applied, so it is the rate the body <i>did</i>
     * turn at rather than the one anything asked for. A mode that hands half its tick away turned
     * for half a tick and this says so.
     */
    public final Vector3f angularVelocityDegrees = new Vector3f();

    /** {@link #movementBaseId()} when the body is standing on nothing — the ordinary case. */
    public static final int NO_BASE = -1;

    /**
     * Where the body is: <b>relative to the movement base if there is one, world space
     * otherwise</b>. See the class javadoc for why it is here at all.
     *
     * <p>Private, and reached through {@link #locationX()} / {@link #setLocationWorld}, because the
     * two spaces are the entire point: a caller that read the field would get a platform-relative
     * offset roughly half the time and would be right about it roughly half the time.
     */
    private double x;
    private double y;
    private double z;

    /**
     * The live base, or null. <b>Not serialised</b> — {@link #baseId} is what travels, and
     * {@link #resolveMovementBase} is what turns it back into this.
     */
    @Nullable
    private transient MovementBase base;

    private int baseId = NO_BASE;

    /**
     * Where the base was <b>when this location was measured against it</b>.
     *
     * <p>⚠️ Not "where the base is": the difference between the two is precisely one tick of the
     * platform's travel, which is the carry. {@link #updateCurrentMovementBase()} is the moment
     * the second becomes the first.
     */
    private double baseX;
    private double baseY;
    private double baseZ;
    private float baseYaw;

    /**
     * {@link #baseYaw} as a rotation, kept because every conversion needs both and the field is
     * written once per tick and read several times.
     */
    private transient double baseCos = 1;
    private transient double baseSin;

    /**
     * Which way the body faces, in degrees, Minecraft's convention — 0 is +Z, 90 is −X.
     *
     * <p>⚠️ <b>Relative to the body's up</b> (doc 43): about {@link #up} rather than about the
     * world's, and in the frame {@link #worldToGravity} names. With the world's up the two are the
     * same, which is every body whose gravity has never been touched. {@link #orientation} is the
     * world orientation.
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
     * <p>Nothing in Minecraft pitches a walking body, so walking leaves it alone; the glide tips it
     * toward the view ({@code GlidingMode}), and a turn generator or a movement graph can propose an
     * angular pitch like any other turn. It is state rather than a field on the entity for the
     * reasons {@link #yaw} gives: {@code MoveStateCodec} is what a correction is made of.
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
     * <p>No shipped mode banks a body — the glide levels it on the way out — so it moves only when a turn
     * generator or a movement graph proposes an angular roll. It is in {@link #schema()} anyway,
     * because that is the shape a correction is encoded against and every watching client decodes:
     * four bytes now rather than a protocol break the day something banks.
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
     * <b>Whether {@link #modeId} was entered at the simulation's own request</b> — a queued mode
     * change ({@code ChangeModeEffect}, Unreal's {@code QueueNextMode}), a mode an instant effect
     * forced, or a layered move's preferred mode — rather than by one of the modes' own rules or by
     * a client's suggestion. Every write of the mode says which.
     *
     * <p>⚠️ <b>Ours, and it exists for the rules that are ours.</b> A request may suggest a mode
     * (Unreal's {@code SuggestedMovementMode}, queued unchecked there), so here every shipped mode
     * brings a rule for leaving itself that a suggestion is put to first. Most of those describe the
     * world — walking's floor, swimming's water — and hold whoever entered. Flying's is a
     * permission and nothing else, and a body the game put in flight for an ability or a montage
     * has none of the creative kind; this is what lets that rule tell it from a client asking. A
     * request is never on the wire from a client — each end queues its own instant effects, and the
     * server's own decide the server's state — so a client cannot make one for the server.
     *
     * <p>⚠️ <b>Broadcast</b>, and rolled back and corrected with the rest: a watcher forward-predicts
     * a body carried by a layered move through the whole solver, rules included
     * ({@code ForwardPredictBackend}), and without the flag every watcher took a montage's flight away
     * on the first tick it predicted — the body rose for its owner and stayed down for everybody else.
     * Not saved: a body reloaded mid-montage has no montage, so it comes back not requested and leaves
     * by its rules.
     */
    public boolean modeRequested;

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
     * Lets every block this mover has fold in what was asked for this tick — see
     * {@link MoveStateBlock#observeInput}.
     *
     * <p>Only blocks that already exist. Creating one here would give every mover in the world a
     * character block on its first tick, which is the allocation the whole block mechanism exists to
     * avoid: a flying sword has no legs and should not carry a jump budget.
     */
    /** Once a tick, before {@link #observeInput} — see {@link MoveStateBlock#beginTick}. The same blocks. */
    public void beginTick(MoveInput input, MoveEnv env) {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].beginTick(this, input, env);
            }
        }
    }

    public void observeInput(MoveInput input, MoveEnv env) {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].observeInput(this, input, env);
            }
        }
    }

    /** …and what the move made of it — see {@link MoveStateBlock#observeMove}. The same blocks. */
    public void observeMove(MoveInput input, MoveExecutor.SweepResult moved) {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].observeMove(this, input, moved);
            }
        }
    }

    /**
     * The slice, or null when this mover has never needed one. Avoids creating it just to look.
     *
     * <p>⚠️ Use this, not {@link #block}, for a reader that wants to <b>know</b> rather than to use:
     * asking the creating way makes the answer true. A mover with no legs deliberately allocates no
     * {@link CharacterMoveBlock} and {@code MovementBackendGameTest} asserts it, so "was this body
     * standing" has to be a question that can be answered "it has no legs".
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MoveStateBlock> T peek(MoveStateBlockType<T> type) {
        int index = type.index();
        return index >= 0 && index < blocks.length ? (T) blocks[index] : null;
    }

    // ---- where the body is ----
    //
    // Unreal's Get/Set..._WorldSpace pairs on FMoverDefaultSyncState, with the same contract: the
    // storage is base-relative when there is a base, every caller works in world space, and the
    // conversion is nobody else's business.

    /** Where the body is, world space. */
    public double locationX() {
        return baseId == NO_BASE ? x : baseX + x * baseCos - z * baseSin;
    }

    public double locationY() {
        return baseId == NO_BASE ? y : baseY + y;
    }

    public double locationZ() {
        return baseId == NO_BASE ? z : baseZ + x * baseSin + z * baseCos;
    }

    /**
     * Says where the body is, in world space.
     *
     * <p>Called at the start of every tick with whatever the entity's position actually is, which
     * is what keeps this one number rather than a second one: vanilla's collision, another entity's
     * shove, a piston and a teleport all move a body without asking, and the next thing that reads
     * a location should see where it really went.
     */
    public void setLocationWorld(double worldX, double worldY, double worldZ) {
        if (baseId == NO_BASE) {
            x = worldX;
            y = worldY;
            z = worldZ;
            return;
        }
        double dx = worldX - baseX;
        double dz = worldZ - baseZ;
        x = dx * baseCos + dz * baseSin;
        y = worldY - baseY;
        z = -dx * baseSin + dz * baseCos;
    }

    /**
     * Advances the location by a world-space displacement — what a sweep achieved.
     *
     * <p>⚠️ Through world space rather than added to the stored numbers, because on a rotated base
     * those are not the same axes. A body facing along a boat that has turned 90° would have its
     * step applied sideways.
     */
    public void moveByWorld(float dx, float dy, float dz) {
        setLocationWorld(locationX() + dx, locationY() + dy, locationZ() + dz);
    }

    // ---- what the body is standing on ----

    /** The base's id, or {@link #NO_BASE}. */
    public int movementBaseId() {
        return baseId;
    }

    /** Where the base was when this state's location was measured against it. */
    public double capturedBaseX() {
        return baseX;
    }

    public double capturedBaseY() {
        return baseY;
    }

    public double capturedBaseZ() {
        return baseZ;
    }

    public float capturedBaseYaw() {
        return baseYaw;
    }

    /** Whether {@code candidate} is the base this state is already measured against. */
    public boolean isOnMovementBase(@Nullable MovementBase candidate) {
        return candidate == null ? baseId == NO_BASE : baseId == candidate.id();
    }

    /**
     * Starts (or stops) measuring this body's position relative to {@code newBase}.
     *
     * <p><b>The world location is preserved across the change.</b> Standing on a boat and stepping
     * off it is not a teleport, and Unreal's {@code SetTransforms_WorldSpace} takes a base for
     * exactly this reason: the caller says where the body is in the world and which base to express
     * that against, never both separately.
     *
     * @return whether the base's transform could be captured — false when there is no base, or when
     *         the one offered has already gone away
     */
    public boolean setMovementBase(@Nullable MovementBase newBase) {
        if (newBase == null && baseId == NO_BASE) {
            // ⚠️ The ordinary case, every tick, for every body in the air — and without this it
            // costs a pair of trigonometry calls and three conversions to arrive back where it
            // started. Nothing is standing on nothing.
            base = null;
            return false;
        }
        double worldX = locationX();
        double worldY = locationY();
        double worldZ = locationZ();
        base = newBase;
        baseId = newBase == null ? NO_BASE : newBase.id();
        boolean captured = captureBase();
        setLocationWorld(worldX, worldY, worldZ);
        return captured;
    }

    /**
     * <b>Re-captures where the base is now, keeping the same base-relative position</b> — Unreal's
     * {@code UpdateCurrentMovementBase}, but for the one departure below.
     *
     * <p>Which is what carrying a rider <i>is</i>: the offset from the platform does not change, the
     * platform's own transform does, and {@link #locationX()} therefore answers somewhere else
     * afterwards. Rotation comes with it for free — a boat that turns swings its passenger around
     * the same arc it travels — and that is the whole difference from adding a platform's velocity
     * to a rider's step, which cannot express turning at all.
     *
     * <p>⚠️ A base that has gone away is <b>dropped with the world location preserved</b>, not
     * simply forgotten. Unreal clears the fields and leaves the (now base-relative) location
     * meaning something else entirely; here that would teleport the body to within a few blocks of
     * the world origin the instant a platform was destroyed under it.
     *
     * @return whether there is still a base
     */
    public boolean updateCurrentMovementBase() {
        if (base != null && base.isValidBase()) {
            captureBase();
            return true;
        }
        if (baseId != NO_BASE) {
            setMovementBase(null);
        }
        return false;
    }

    /**
     * Re-attaches a decoded state to the live base it names.
     *
     * <p>Only ever does anything after a correction or a load: {@link #baseId} arrived over the wire
     * and {@link #base} did not, because a live object is not a thing bytes can carry. A base that
     * cannot be found — unloaded, dead, out of range — is dropped, with the world location
     * preserved, so the body stands where it was rather than where an offset from a platform nobody
     * has says.
     */
    public void resolveMovementBase(MovementBaseResolver resolver) {
        if (baseId == NO_BASE || base != null) {
            return;
        }
        MovementBase found = resolver.resolve(baseId);
        if (found == null) {
            setMovementBase(null);
            return;
        }
        // ⚠️ NOT setMovementBase: that preserves the world location, and the world location we hold
        // is the one computed from the captured transform that came WITH this state. Attaching is
        // recognising the base we were already measured against, not moving onto a new one.
        base = found;
    }

    private boolean captureBase() {
        if (base != null && base.isValidBase()) {
            baseX = base.baseX();
            baseY = base.baseY();
            baseZ = base.baseZ();
            setBaseYaw(base.baseYaw());
            return true;
        }
        base = null;
        baseId = NO_BASE;
        baseX = 0;
        baseY = 0;
        baseZ = 0;
        setBaseYaw(0f);
        return false;
    }

    private void setBaseYaw(float yaw) {
        if (yaw == baseYaw) {
            return;   // the cached pair already describes it — and a still platform is every tick
        }
        baseYaw = yaw;
        // StrictMath: both ends measure a rider against this, and Math's may differ by an ulp
        double radians = StrictMath.toRadians(yaw);
        baseCos = StrictMath.cos(radians);
        baseSin = StrictMath.sin(radians);
    }

    public void copyFrom(MoveState other) {
        velocity.set(other.velocity);
        angularVelocityDegrees.set(other.angularVelocityDegrees);
        x = other.x;
        y = other.y;
        z = other.z;
        base = other.base;
        baseId = other.baseId;
        baseX = other.baseX;
        baseY = other.baseY;
        baseZ = other.baseZ;
        setBaseYaw(other.baseYaw);
        modeId = other.modeId;
        modeRequested = other.modeRequested;
        yaw = other.yaw;
        pitch = other.pitch;
        roll = other.roll;
        // deep, never by reference: a snapshot sharing move objects with the live state would have
        // the replay advance the very elapsed times it might need to restore from again
        moveDirectionIntent.set(other.moveDirectionIntent);
        layered.copyFrom(other.layered);
        modifiers.copyFrom(other.modifiers);
        gravity.copyFrom(other.gravity);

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
     * <b>The body's orientation in the world</b>: the three angles, which are relative to the body's
     * up (doc 43), turned by {@link #worldToGravity}. With the world's up — no override — that turn
     * is nothing and this is the three angles as one rotation, as {@link Orientation} composes them.
     */
    public org.joml.Quaternionf orientation(org.joml.Quaternionf dest) {
        Orientation.toQuaternion(yaw, pitch, roll, dest);
        if (!gravity.hasUp() && !gravity.hasGravity()) {
            return dest;
        }
        return dest.premul(worldToGravity(new org.joml.Quaternionf()));
    }

    /**
     * <b>This body's up</b> — Unreal's {@code GetUpDirection}, from the state alone: how strongly the
     * world pulls does not change which way it pulls, which is always down.
     */
    public Vector3f up(Vector3f dest) {
        return gravity.upDirection(dest);
    }

    /**
     * <b>The frame the three angles are measured in</b> — Unreal's {@code GetWorldToGravityTransform}.
     *
     * <p>⚠️ {@link #yaw}, {@link #pitch} and {@link #roll} are <b>relative to the body's up</b>: yaw
     * turns about it, pitch and roll tip away from it. Unreal keeps a world orientation and levels it
     * into this frame on every use ({@code ApplyGravityToOrientationIntent}); keeping it in this
     * frame means every mode, turn generator and policy that reasons in yaw, pitch and roll keeps
     * doing so whichever way is up, and only what leaves the simulation — a drawn body, a world
     * direction — turns by this.
     */
    public org.joml.Quaternionf worldToGravity(org.joml.Quaternionf dest) {
        if (!gravity.hasUp() && !gravity.hasGravity()) {
            return dest.identity();
        }
        return MovementUtils.worldToGravity(up(new Vector3f()), dest);
    }

    /**
     * <b>Changes the gravity or up, and turns the body with it</b> — by the shortest arc from the
     * old up to the new one, the way a body stepping off the floor onto the wall ahead tips forward
     * onto it and ends up facing up the wall. The three angles, being measured against the up,
     * therefore stay what they were, but for the turn about the new up that
     * {@link MovementUtils#twistDegrees} works out.
     *
     * <p>⚠️ <b>Not Unreal's rule, and the difference is deliberate.</b> Unreal leaves a world
     * orientation where it was and then stands it up against the new up on the next tick
     * ({@code WalkingMode.cpp:185-189}, {@code MakeFromZX(UpDirection, Forward)}): the forward is kept
     * and projected. For a small change the two agree to first order; for the change a wall-walker
     * makes most — stepping onto the wall it is facing — the kept forward points straight along the
     * new up, the projection has nothing left to keep, and {@code MakeFromZX} picks an axis of its
     * own. Turning with the arc never runs out of direction. A flip onto the ceiling turns about the
     * body's own level forward, which is exactly what Unreal's projection does there too.
     *
     * @return what {@code change} returned — whether anything changed
     */
    public boolean turningWithUp(java.util.function.BooleanSupplier change) {
        Vector3f before = up(new Vector3f());
        boolean changed = change.getAsBoolean();
        if (changed) {
            Vector3f after = up(new Vector3f());
            if (!after.equals(before)) {
                yaw = MovementUtils.wrapDegrees(yaw + MovementUtils.twistDegrees(before, after, yaw));
            }
        }
        return changed;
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
        if (!modeId.equals(other.modeId) || modeRequested != other.modeRequested
                || !velocity.equals(other.velocity, 0f)
                || yaw != other.yaw || pitch != other.pitch || roll != other.roll
                || !moveDirectionIntent.equals(other.moveDirectionIntent, 0f)
                || !angularVelocityDegrees.equals(other.angularVelocityDegrees, 0f)) {
            return false;
        }
        // ⭐ And where the body is, which is the whole reason a replay can now be checked by
        // comparing two states instead of comparing two states AND two positions kept elsewhere.
        // ⚠️ The stored numbers and the captured base together, not the world location: two states
        // measured against the same platform at different moments of its travel can name the same
        // world position and mean different things, and it is the platform-relative one a
        // correction is about.
        if (x != other.x || y != other.y || z != other.z || baseId != other.baseId
                || baseX != other.baseX || baseY != other.baseY || baseZ != other.baseZ
                || baseYaw != other.baseYaw) {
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
        if (!gravity.matches(other.gravity)) {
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
