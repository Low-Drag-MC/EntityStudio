package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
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
     * <p><b>Where the body is, how fast it goes and which way it points all carry {@code NET}</b>: a
     * watching client draws the body as the server had it at one frame of its timeline
     * ({@code ProxyTimeline}), and all of that has to be the same frame's. Vanilla's position and
     * motion packets cannot be: they leave before the entity ticks, every few ticks, with no frame
     * on them.
     *
     * <p>The orientation never had a vanilla donor at all. Vanilla broadcasts {@code yRot} — <b>where an entity is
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
        List<MoveStateBlockType<?>> ordered =
                MoveStateBlocks.sorted().stream().filter(blocks::contains).toList();
        int orientation = ESStateField.NET | ESStateField.SAVE;
        var builder = ESStateSchema.<MoveState>builder()
                // ⭐ NET, with the location and the base below: a watching client draws this body as
                // the server had it at a frame of the timeline (ProxyTimeline), and what it draws has
                // to be one frame's — where it was, how fast it was going, in which mode — rather than
                // vanilla's position packet, which leaves before the entity ticks and so is a frame
                // older than everything else said here, every second or third tick, with no frame on
                // it. Unreal's sync state carries location and velocity together for the same reason
                // (FMoverDefaultSyncState). Not SAVE: vanilla saves an entity's position and motion.
                .vec3f("velocity", ESStateField.NET, state -> state.velocity)
                // ⚠️⚠️⚠️ DOUBLES, and that is why this is a custom field rather than three f32s.
                // A Minecraft coordinate runs to 30,000,000 and a float has 24 bits of mantissa:
                // out there one float step is two blocks, so a correction written in floats would
                // not only be imprecise, it would be a correction that moves a body that was
                // already right. The plane constraint learned this the expensive way — see
                // MovementUtils.offPlane.
                .custom(
                        "location",
                        ESStateField.NET,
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
                // CURRENT position would apply the platform's travel twice. NET with the location,
                // which it is half of.
                .custom(
                        "movementBase",
                        ESStateField.NET,
                        (state, out) -> {
                            BaseRef.write(out, state.baseKind, state.baseKey, state.basePart);
                            if (state.baseKind != BaseRef.NO_KIND) {
                                out.bool(state.carriedByBase);
                                if (!state.carriedByBase) {
                                    out.f64(state.leftX);
                                    out.f64(state.leftY);
                                    out.f64(state.leftZ);
                                }
                                out.f64(state.baseX);
                                out.f64(state.baseY);
                                out.f64(state.baseZ);
                                out.f64(state.baseQx);
                                out.f64(state.baseQy);
                                out.f64(state.baseQz);
                                out.f64(state.baseQw);
                            }
                        },
                        (state, in) -> {
                            state.baseKind = BaseRef.readKind(in);
                            if (state.baseKind == BaseRef.NO_KIND) {
                                state.baseKey = 0;
                                state.basePart = BaseRef.NO_PART;
                                state.carriedByBase = true;
                                state.leftX = state.leftY = state.leftZ = 0;
                                state.baseX = state.baseY = state.baseZ = 0;
                                state.setBaseRotation(0, 0, 0, 1);
                            } else {
                                state.baseKey = in.varLong();
                                state.basePart = BaseRef.readPart(in);
                                state.carriedByBase = in.bool();
                                if (state.carriedByBase) {
                                    state.leftX = state.leftY = state.leftZ = 0;
                                } else {
                                    state.leftX = in.f64();
                                    state.leftY = in.f64();
                                    state.leftZ = in.f64();
                                }
                                state.baseX = in.f64();
                                state.baseY = in.f64();
                                state.baseZ = in.f64();
                                double qx = in.f64(), qy = in.f64(), qz = in.f64(), qw = in.f64();
                                if (Double.isFinite(qx + qy + qz + qw) && (qx != 0 || qy != 0 || qz != 0 || qw != 0)) {
                                    state.setBaseRotation(qx, qy, qz, qw);
                                } else {
                                    state.setBaseRotation(0, 0, 0, 1); // not a rotation: from no capture of ours
                                }
                            }
                            // ⚠️ The live object is NOT the reference, and a decoded state has only the
                            // reference. Dropping it here is what forces resolveMovementBase() to look the
                            // platform up again; keeping the one we happened to be holding would have a
                            // corrected client carried by whatever it was standing on before the correction.
                            state.base = null;
                        })
                // ⚠️⚠️ NET: nothing anywhere broadcasts what a body is TRYING to do. A watcher's
                // animation graph and its orientation warping both want this, and without it they
                // read the velocity — which is zero for a character pushing against a wall.
                .vec3f("moveIntent", ESStateField.NET, state -> state.moveDirectionIntent)
                // ⚠️ NET: no vanilla channel carries how fast a body is TURNING. A watcher blending a
                // turn in place, and orientation warping deciding how far to counter-rotate the feet,
                // both want the rate rather than a difference of two replicated angles — which is the
                // same number divided by however long the packets happened to be apart.
                .vec3f("angularVelocity", ESStateField.NET, state -> state.angularVelocityDegrees)
                .f32("yaw", orientation, state -> state.yaw, (state, value) -> state.yaw = value)
                .f32("pitch", orientation, state -> state.pitch, (state, value) -> state.pitch = value)
                .f32("roll", orientation, state -> state.roll, (state, value) -> state.roll = value)
                .utf("mode", ESStateField.NET, state -> state.modeId, (state, value) -> state.modeId = value)
                // NET and not SAVE: see modeRequested
                .bool(
                        "modeRequested",
                        ESStateField.NET,
                        state -> state.modeRequested,
                        (state, value) -> state.modeRequested = value)
                // A list of instances, so it cannot be fields — this is what custom() is for.
                // NET because a watcher blending a hit reaction has to know the body was shoved
                // rather than that it merely started moving; SAVE because a body logging out
                // mid-dash should not land having never dashed.
                .custom(
                        "layered",
                        ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.layered.write(out),
                        (state, in) -> state.layered.read(in))
                // ⚠️ The same flags and the same reasoning, one channel over. NET because a
                // modifier changes what a watcher should expect the body to do — a slowed body
                // that replicated as unslowed is a proxy predicting the wrong speed for as long
                // as it lasts; SAVE because a debuff should survive a relog exactly as a dash does.
                .custom(
                        "modifiers",
                        ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.modifiers.write(out),
                        (state, in) -> state.modifiers.read(in))
                // NET because a watcher has to draw a body standing on a wall the right way up, and
                // cannot derive which way that is; SAVE because a body in a flipped room should not
                // fall out of the ceiling when the chunk reloads. See GravityOverrides for why this
                // is state at all, which Unreal's is not.
                .custom(
                        "gravity",
                        ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.gravity.write(out),
                        (state, in) -> state.gravity.read(in));
        for (MoveStateBlockType<?> type : ordered) {
            embed(builder, type);
        }
        return builder.build();
    }

    private static <T extends MoveStateBlock> void embed(
            ESStateSchema.Builder<MoveState> builder, MoveStateBlockType<T> type) {
        builder.embed(
                type.id(), type.schema(), ESStateField.NET | ESStateField.SAVE, state -> state.block(type), state -> {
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
     * The live base, or null. <b>Not serialised</b> — the reference ({@link #baseKind}, {@link #baseKey},
     * {@link #basePart}) is what travels, and {@link #resolveMovementBase} is what turns it back into this.
     */
    @Nullable
    private transient MovementBase base;

    private int baseKind = BaseRef.NO_KIND;
    private long baseKey;
    private int basePart = BaseRef.NO_PART;

    /**
     * Whether the base carries the body, or is only what its location is measured against: <b>the base it left into
     * the air</b>, until it comes down ({@link #leaveMovementBase}). The air is not carried (Unreal lets go of the base
     * off the ground) — but the two ends of a connection see a moving deck apart, and a body each put in the air off
     * its own deck is where the other's is only in the deck's frame: kept there, a jump on a moving deck that comes down
     * on it again is never corrected, and a correction made mid-air puts the body back off the deck as this end sees it.
     */
    private boolean carriedByBase = true;
    /** Where on the base it left into the air, in the base's frame — what "still off its deck" is measured from. */
    private double leftX;

    private double leftY;
    private double leftZ;

    /**
     * Where the base was, and how it was turned, <b>when this location was measured against it</b> — Unreal's
     * {@code MovementBasePos} / {@code MovementBaseQuat}.
     *
     * <p>⚠️ Not "where the base is": the difference between the two is precisely one tick of the
     * platform's travel, which is the carry. {@link #updateCurrentMovementBase()} is the moment
     * the second becomes the first.
     */
    private double baseX;

    private double baseY;
    private double baseZ;
    private double baseQx;
    private double baseQy;
    private double baseQz;
    private double baseQw = 1;

    /** The captured rotation as a matrix, row by row: re-worked only when the rotation changes. */
    private transient double m00 = 1;

    private transient double m01;
    private transient double m02;
    private transient double m10;
    private transient double m11 = 1;
    private transient double m12;
    private transient double m20;
    private transient double m21;
    private transient double m22 = 1;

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
     * <p>⚠️ <b>Broadcast</b>, and rolled back and corrected with the rest: the mode a watcher draws
     * comes with it. Not saved: a body reloaded mid-montage has no montage, so it comes back not
     * requested and leaves by its rules.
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

    /** Where the body is, world space: on a base, the captured pose applied to the stored offset. */
    public double locationX() {
        return baseKind == BaseRef.NO_KIND ? x : baseX + m00 * x + m01 * y + m02 * z;
    }

    public double locationY() {
        return baseKind == BaseRef.NO_KIND ? y : baseY + m10 * x + m11 * y + m12 * z;
    }

    public double locationZ() {
        return baseKind == BaseRef.NO_KIND ? z : baseZ + m20 * x + m21 * y + m22 * z;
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
        if (baseKind == BaseRef.NO_KIND) {
            x = worldX;
            y = worldY;
            z = worldZ;
            return;
        }
        double dx = worldX - baseX;
        double dy = worldY - baseY;
        double dz = worldZ - baseZ;
        // the transpose: the inverse of a rotation
        x = m00 * dx + m10 * dy + m20 * dz;
        y = m01 * dx + m11 * dy + m21 * dz;
        z = m02 * dx + m12 * dy + m22 * dz;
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

    /**
     * Where the body is <b>as stored</b>: in the base's frame, measured from where the base was captured, when there
     * is one — what two ends standing on the same base compare, however differently they see the base — and world
     * space when there is none.
     */
    public double relativeX() {
        return x;
    }

    public double relativeY() {
        return y;
    }

    public double relativeZ() {
        return z;
    }

    // ---- what the body is standing on ----

    public boolean hasMovementBase() {
        return baseKind != BaseRef.NO_KIND;
    }

    /** The base this state is measured against, by reference — {@link BaseRef#NONE} when none. */
    public BaseRef movementBase() {
        return baseKind == BaseRef.NO_KIND ? BaseRef.NONE : new BaseRef(baseKind, baseKey, basePart);
    }

    public int movementBaseKind() {
        return baseKind;
    }

    public long movementBaseKey() {
        return baseKey;
    }

    public int movementBasePart() {
        return basePart;
    }

    /** The live base, once resolved; null when there is none or it has not been found on this end. */
    @Nullable
    public MovementBase liveMovementBase() {
        return base;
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

    public Quaterniond capturedBaseRotation(Quaterniond dest) {
        return dest.set(baseQx, baseQy, baseQz, baseQw);
    }

    /** Whether {@code candidate} is the base this state is already measured against. */
    public boolean isOnMovementBase(@Nullable MovementBase candidate) {
        return candidate == null
                ? baseKind == BaseRef.NO_KIND
                : baseKind == candidate.kind() && baseKey == candidate.key() && basePart == candidate.part();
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
        if (newBase == null && baseKind == BaseRef.NO_KIND) {
            // the ordinary case, every tick, for every body in the air: nothing is standing on nothing
            base = null;
            return false;
        }
        double worldX = locationX();
        double worldY = locationY();
        double worldZ = locationZ();
        base = newBase;
        carriedByBase = true;
        if (newBase == null) {
            baseKind = BaseRef.NO_KIND;
        } else {
            baseKind = newBase.kind();
            baseKey = newBase.key();
            basePart = newBase.part();
        }
        boolean captured = captureBase();
        setLocationWorld(worldX, worldY, worldZ);
        return captured;
    }

    /** Whether there is a base and it carries the body — not one the body left into the air ({@link #leaveMovementBase}). */
    public boolean isCarriedByBase() {
        return baseKind != BaseRef.NO_KIND && carriedByBase;
    }

    /**
     * <b>Off the base into the air</b>: still measured against it, no longer carried by it — see
     * {@link #carriedByBase}. Landing, the body is put on what it lands on ({@link #setMovementBase}).
     */
    public void leaveMovementBase() {
        if (baseKind != BaseRef.NO_KIND && carriedByBase) {
            carriedByBase = false;
            leftX = x;
            leftY = y;
            leftZ = z;
        }
    }

    /**
     * How far a body in the air off its base has gone from where it left it, squared, in the base's frame; 0 for one
     * carried or on none.
     */
    public double distanceFromWhereItLeftSquared() {
        if (baseKind == BaseRef.NO_KIND || carriedByBase) {
            return 0;
        }
        double dx = x - leftX;
        double dy = y - leftY;
        double dz = z - leftZ;
        return dx * dx + dy * dy + dz * dz;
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
     * <p>A base the body only left into the air does not carry it: re-captured, the body keeps its place in the world
     * and its place on the base follows ({@link #carriedByBase}).
     *
     * @return whether there is still a base
     */
    public boolean updateCurrentMovementBase() {
        if (base != null && base.isValidBase()) {
            if (carriedByBase) {
                captureBase();
            } else {
                double worldX = locationX();
                double worldY = locationY();
                double worldZ = locationZ();
                captureBase();
                setLocationWorld(worldX, worldY, worldZ);
            }
            return true;
        }
        if (baseKind != BaseRef.NO_KIND) {
            setMovementBase(null);
        }
        return false;
    }

    /**
     * Re-captures the base keeping the body's place on it, carried by it or not — <b>a state measured against the base
     * as another end saw it</b>, put where this end sees the base: a correction (the server's capture of a deck this
     * client draws elsewhere), a watched body's frame.
     *
     * @return whether there is still a base
     */
    public boolean catchUpWithMovementBase() {
        return catchUp();
    }

    /**
     * <b>The same place on the same base, as {@code seen} saw the base</b>: this state's place on its base kept, its
     * capture of the base replaced by {@code seen}'s — a server's state put the way this client saw the deck at the same
     * frame, so a correction lands the body on (or off) the deck this client draws. Nothing when the two are not
     * measured against the same base.
     */
    public void measureAgainstCaptureOf(MoveState seen) {
        if (baseKind == BaseRef.NO_KIND
                || baseKind != seen.baseKind
                || baseKey != seen.baseKey
                || basePart != seen.basePart) {
            return;
        }
        // and the facing with it: turned against the deck as the other end had it turned, it is turned by the two ends'
        // disagreement here — as the carry that used to follow the restore turned it
        Quaterniond turn = new Quaterniond(seen.baseQx, seen.baseQy, seen.baseQz, seen.baseQw)
                .mul(new Quaterniond(baseQx, baseQy, baseQz, baseQw).conjugate());
        yaw = MovementUtils.wrapDegrees(yaw
                + MovementUtils.twistYawDegrees(turn.x, turn.y, turn.z, turn.w, gravity.upDirection(new Vector3f())));
        baseX = seen.baseX;
        baseY = seen.baseY;
        baseZ = seen.baseZ;
        setBaseRotation(seen.baseQx, seen.baseQy, seen.baseQz, seen.baseQw);
    }

    private boolean catchUp() {
        if (base != null && base.isValidBase()) {
            captureBase();
            return true;
        }
        if (baseKind != BaseRef.NO_KIND) {
            setMovementBase(null);
        }
        return false;
    }

    /**
     * Re-attaches a decoded state to the live base it names.
     *
     * <p>Only ever does anything after a correction or a load — the reference arrived over the wire
     * and {@link #base} did not, because a live object is not a thing bytes can carry — or once the
     * handle held has gone invalid. A base that
     * cannot be found — unloaded, dead, out of range — is dropped, with the world location
     * preserved (the captured pose that came with the state), so the body stands where it was rather
     * than where an offset from a platform nobody has says.
     */
    public void resolveMovementBase(MovementBaseResolver resolver) {
        if (baseKind == BaseRef.NO_KIND || base != null && base.isValidBase()) {
            return;
        }
        // a handle gone invalid is looked up again by its reference too: the same base made again under the same key (a
        // rigid body's replica rebuilt when its shapes change) is still the base, not one to fall off
        MovementBase found = resolver.resolve(baseKind, baseKey, basePart);
        if (found == null) {
            setMovementBase(null);
            return;
        }
        // ⚠️ NOT setMovementBase: that preserves the world location, and the world location we hold
        // is the one computed from the captured transform that came WITH this state. Attaching is
        // recognising the base we were already measured against, not moving onto a new one.
        base = found;
    }

    /**
     * Holds {@code same}, the base this state is already measured against, found again as another object — an
     * entity the client re-spawned under the same id, a kind that hands out a new handle — without re-measuring
     * against it, as {@link #resolveMovementBase} does. Anything else is refused.
     */
    public void rebindMovementBase(MovementBase same) {
        if (baseKind == BaseRef.NO_KIND || !isOnMovementBase(same)) {
            throw new IllegalArgumentException("not the base this state is on: " + BaseRef.of(same));
        }
        base = same;
    }

    private static final ThreadLocal<Vector3d> SCRATCH_POSITION = ThreadLocal.withInitial(Vector3d::new);
    private static final ThreadLocal<Quaterniond> SCRATCH_ROTATION = ThreadLocal.withInitial(Quaterniond::new);

    private boolean captureBase() {
        if (base != null && base.isValidBase()) {
            Vector3d p = SCRATCH_POSITION.get();
            Quaterniond q = SCRATCH_ROTATION.get();
            base.pose(p, q);
            baseX = p.x;
            baseY = p.y;
            baseZ = p.z;
            // normalised here and only here, where a kind hands it over: a float rotation's rounding would otherwise
            // scale a rider's offset — and normalising again on a copy or a decode is not a no-op in floating point
            double length = Math.sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w);
            if (length > 0 && Double.isFinite(length)) {
                setBaseRotation(q.x / length, q.y / length, q.z / length, q.w / length);
            } else {
                setBaseRotation(0, 0, 0, 1);
            }
            return true;
        }
        base = null;
        baseKind = BaseRef.NO_KIND;
        baseKey = 0;
        basePart = BaseRef.NO_PART;
        carriedByBase = true;
        baseX = 0;
        baseY = 0;
        baseZ = 0;
        setBaseRotation(0, 0, 0, 1);
        return false;
    }

    /** Exactly as given — {@link #captureBase} normalised it once; a copy and a decode keep its bits. */
    private void setBaseRotation(double qx, double qy, double qz, double qw) {
        if (qx == baseQx && qy == baseQy && qz == baseQz && qw == baseQw) {
            return; // a still platform, every tick
        }
        baseQx = qx;
        baseQy = qy;
        baseQz = qz;
        baseQw = qw;
        double xx = qx * qx, yy = qy * qy, zz = qz * qz;
        double xy = qx * qy, xz = qx * qz, yz = qy * qz;
        double wx = qw * qx, wy = qw * qy, wz = qw * qz;
        m00 = 1 - 2 * (yy + zz);
        m01 = 2 * (xy - wz);
        m02 = 2 * (xz + wy);
        m10 = 2 * (xy + wz);
        m11 = 1 - 2 * (xx + zz);
        m12 = 2 * (yz - wx);
        m20 = 2 * (xz - wy);
        m21 = 2 * (yz + wx);
        m22 = 1 - 2 * (xx + yy);
    }

    public void copyFrom(MoveState other) {
        velocity.set(other.velocity);
        angularVelocityDegrees.set(other.angularVelocityDegrees);
        x = other.x;
        y = other.y;
        z = other.z;
        base = other.base;
        baseKind = other.baseKind;
        baseKey = other.baseKey;
        basePart = other.basePart;
        carriedByBase = other.carriedByBase;
        leftX = other.leftX;
        leftY = other.leftY;
        leftZ = other.leftZ;
        baseX = other.baseX;
        baseY = other.baseY;
        baseZ = other.baseZ;
        setBaseRotation(other.baseQx, other.baseQy, other.baseQz, other.baseQw);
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
        if (!modeId.equals(other.modeId)
                || modeRequested != other.modeRequested
                || !velocity.equals(other.velocity, 0f)
                || yaw != other.yaw
                || pitch != other.pitch
                || roll != other.roll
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
        if (x != other.x
                || y != other.y
                || z != other.z
                || baseKind != other.baseKind
                || baseKey != other.baseKey
                || basePart != other.basePart
                || carriedByBase != other.carriedByBase
                || !carriedByBase && (leftX != other.leftX || leftY != other.leftY || leftZ != other.leftZ)
                || baseX != other.baseX
                || baseY != other.baseY
                || baseZ != other.baseZ
                || baseQx != other.baseQx
                || baseQy != other.baseQy
                || baseQz != other.baseQz
                || baseQw != other.baseQw) {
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
                if (present != null
                        && !present.matches(MoveStateBlocks.byIndex(i).create())) {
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
