package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierGroup;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Everything about a mover that survives from one tick to the next — Unreal's {@code FMoverSyncState}: a small
 * universal core plus typed blocks that features bring with them.
 *
 * <p>All of it, with nothing left outside: a correction restores one of these and replays the inputs since, so state
 * living anywhere else (a field on a mode, a counter on the component) would survive the rollback and desynchronise
 * silently. That is why {@link MovementMode}s are stateless singletons that keep their memory in a
 * {@link MoveStateBlock} here.
 *
 * <p>Only what every mover has is a field (a velocity, the running mode, where the body is and which way it faces);
 * anything narrower is a block. Standing on a floor and a jump budget are facts about things with legs, and a
 * projectile carrying a jump count is how a struct starts collecting everybody's special cases. Unreal's predecessor,
 * {@code FSavedMove_Character}, a fixed struct mirroring {@code UCharacterMovementComponent}'s fields, is why adding
 * one predicted variable there means editing four places, and why almost nobody adds a movement mode.
 *
 * <p>The location is here. It is not a second copy of the world's: it is re-read from the entity at the start of
 * every tick and advanced by what each sweep achieved, so the world still establishes it. Having it here lets the
 * solver pull a body back onto its plane (without it a plane constraint was two halves, one of which could only run
 * where there was an entity), lets a rollback restore one state rather than a state plus a position kept beside it,
 * and lets it be relative to what the body stands on.
 *
 * <p>Relative to the movement base if there is one, world space otherwise, as on every field of Unreal's
 * {@code FMoverDefaultSyncState}: a body on a moving platform has a stable location while the platform travels, so a
 * correction that arrives three ticks late still says something true ("0.3 blocks forward of entity 57's middle,
 * which was there at the time") rather than naming a world point the platform has left.
 * {@link #updateCurrentMovementBase()} is the carry: re-capture where the platform is now, keep the offset, and the
 * world location moves by what the platform did, rotation included.
 *
 * <p>No sequence number: the frame a correction refers to is the backend's ({@code ReplayBackend}), and a copy here
 * could only disagree with it. (One that was here was never written by anything that simulates and travelled as a
 * zero.)
 */
public final class MoveState {

    /**
     * The one description of a mover's state on any wire: a rollback correction asks for
     * {@link ESStateSchema#allMask()}, a broadcast to watchers for {@link ESStateSchema#netMask()}. When there were two
     * encoders ({@code MoveStateCodec} walking the block registry into NBT for corrections, a hand-written pair on the
     * component for the broadcast), a block registered by another mod travelled in a correction and was silently
     * invisible in the broadcast.
     *
     * <p>Where the body is, how fast it goes and which way it points all carry {@code NET}: a watching client draws the
     * body as the server had it at one frame of its timeline ({@code ProxyTimeline}), and all of that has to be the
     * same frame's. Vanilla's position and motion packets cannot be: they leave before the entity ticks, every few
     * ticks, with no frame on them.
     *
     * <p>The orientation has no vanilla channel at all. Vanilla broadcasts {@code yRot}, where an entity is looking,
     * which is what every vanilla system means by facing (ray casts, aggro, {@code getLookAngle}). The body angle,
     * {@code yBodyRot}, is not replicated: each client re-derives it from the direction it sees the entity travel. The
     * point of this field is that the body may point away from its travel, so a receiver re-deriving it would rebuild
     * the behaviour being replaced; it travels instead, with pitch and roll, because an orientation replicated in one
     * axis is not an orientation. {@code SAVE} for the same reason: vanilla
     * rebuilds {@code yBodyRot} from the head angle on load, so a dragon that logged out banked would come back level.
     *
     * <p>Per mover kind, not one global schema: a mover declares what it keeps ({@code MovementComponent.stateBlocks},
     * the union over its modes), so a dragon that cannot jump has no jump budget in memory, on the wire, on disk or
     * against the {@link ESStateSchema#MAX_FIELDS} ceiling. (A global schema folded in every registered block, so
     * every mover wrote a character's floor and jump count everywhere, and every feature shared one ceiling of 64.)
     * That does not make the ends easier to desync: both build the same component class from the same prefab, as
     * every other component relies on, and {@code ESStateWire} sends the field count and a shape digest with every
     * full snapshot, so a disagreement is caught rather than decoded into the wrong fields.
     *
     * <p>Blocks are folded in {@linkplain MoveStateBlocks#sorted() id order}, not the caller's: the mask addresses
     * fields by position, and two installations that agree on every block can have loaded them in different orders.
     *
     * <p>Builds every time; the caching belongs to the caller and there must be only one. A second cache here, keyed by
     * block set, answered "has the registry moved" separately from {@code MovementComponent}'s generation check, so a
     * mover kept the old schema after an entry here was replaced and the two ends could write different shapes.
     */
    public static ESStateSchema<MoveState> schema(List<MoveStateBlockType<?>> blocks) {
        List<MoveStateBlockType<?>> ordered =
                MoveStateBlocks.sorted().stream().filter(blocks::contains).toList();
        int orientation = ESStateField.NET | ESStateField.SAVE;
        var builder = ESStateSchema.<MoveState>builder()
                // NET with the location, the base and the mode: what a watcher draws must be one frame's (see
                // above), as Unreal's FMoverDefaultSyncState carries location and velocity together. SAVE, unlike
                // the location: the mover reads its location back from the entity every tick, but nothing reads
                // vanilla's saved motion back into the velocity (which is the tick's displacement, not this anyway),
                // so a body loaded mid-fall or a car loaded at speed would start again from rest.
                .vec3f("velocity", ESStateField.NET | ESStateField.SAVE, state -> state.velocity)
                // Doubles, hence a custom field rather than three f32s: a coordinate runs to 30,000,000, where one
                // float step is two blocks, so a correction written in floats would move a body that was already
                // right (see MovementUtils.offPlane).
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
                // What the body is standing on, and where that was when the location was measured. Without the
                // captured transform the location means nothing: it is an offset from a platform, and read against
                // the platform's current position it would apply the platform's travel twice. NET with the
                // location, which it is half of.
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
                            // a decoded state has only the reference. Dropping the live object makes
                            // resolveMovementBase() look the platform up again; keeping the one held would have a
                            // corrected client carried by whatever it stood on before the correction
                            state.base = null;
                        })
                // NET: nothing else broadcasts what a body is trying to do. A watcher's animation graph and
                // orientation warping want it; without it they read the velocity, which is zero for a character
                // pushing against a wall.
                .vec3f("moveIntent", ESStateField.NET, state -> state.moveDirectionIntent)
                // NET: no vanilla channel carries the turn rate. A watcher blending a turn in place, and orientation
                // warping counter-rotating the feet, want the rate, not a difference of two replicated angles
                // divided by however long the packets happened to be apart.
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
                // A list of instances, so custom(). NET because a watcher blending a hit reaction has to know the
                // body was shoved rather than that it started moving; SAVE because a body logging out mid-dash
                // should not land having never dashed.
                .custom(
                        "layered",
                        ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.layered.write(out),
                        (state, in) -> state.layered.read(in))
                // The same flags and reasons: a slowed body replicated as unslowed is a proxy predicting the wrong
                // speed for as long as the slow lasts, and a debuff should survive a relog as a dash does.
                .custom(
                        "modifiers",
                        ESStateField.NET | ESStateField.SAVE,
                        (state, out) -> state.modifiers.write(out),
                        (state, in) -> state.modifiers.read(in))
                // NET because a watcher has to draw a body standing on a wall the right way up and cannot derive
                // which way that is; SAVE so a body in a flipped room does not fall out of the ceiling when the
                // chunk reloads. GravityOverrides says why this is state at all, which Unreal's is not.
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
                    // a mover that never needed this block answers with its defaults, which is what matches() means
                    // by a null slot. Creating a live one would give it a floor it never stood on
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
     * {@code AngularVelocityDegrees}. Written from the turn the tick applied, so it is the rate the body did turn at,
     * not the one asked for: a mode that hands half its tick away turned for half a tick.
     */
    public final Vector3f angularVelocityDegrees = new Vector3f();

    /**
     * Where the body is: relative to the movement base if there is one, world space otherwise (see the class
     * comment). Private, reached through {@link #locationX()} / {@link #setLocationWorld}: a caller reading the field
     * would get a platform-relative offset whenever there is a base.
     */
    private double x;

    private double y;
    private double z;

    /**
     * The live base, or null. Not serialised: the reference ({@link #baseKind}, {@link #baseKey}, {@link #basePart})
     * travels, and {@link #resolveMovementBase} turns it back into this.
     */
    @Nullable
    private transient MovementBase base;

    private int baseKind = BaseRef.NO_KIND;
    private long baseKey;
    private int basePart = BaseRef.NO_PART;

    /**
     * Whether the base carries the body, or is only what its location is measured against: the base it left into the
     * air, until it comes down ({@link #leaveMovementBase}). The air is not carried, but the base is kept, where Unreal
     * lets go of it off the ground: the two ends of a connection see a moving deck in different places, and bodies
     * each put in the air off its own deck agree only in the deck's frame. Measured there, a jump on a moving deck
     * that comes down on it again is never corrected, and a mid-air correction puts the body back off the deck as this
     * end sees it.
     */
    private boolean carriedByBase = true;
    /** Where on the base it left into the air, in the base's frame — what "still off its deck" is measured from. */
    private double leftX;

    private double leftY;
    private double leftZ;

    /**
     * Where the base was, and how it was turned, when this location was measured against it — Unreal's
     * {@code MovementBasePos} / {@code MovementBaseQuat}. Not where the base is: the difference is one tick of the
     * platform's travel, which is the carry, and {@link #updateCurrentMovementBase()} is where the one becomes the
     * other.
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
     * <p>Relative to the body's up (doc 43): about {@link #up}, in the frame {@link #worldToGravity} names; with the
     * world's up, every body whose gravity was never touched, the two are the same. {@link #orientation} is the world
     * orientation.
     *
     * <p>Owned here rather than read back from the entity as the position is. Position is re-read after every move
     * because the world can disagree with the request (a wall, a step, a shove); {@code setRotation} always succeeds,
     * so there is no second answer to reconcile, and a solver that may not read the world needs somewhere to keep a
     * facing it turns gradually. Being state also makes it roll back and travel in a correction: a mispredicted facing
     * that could never be corrected drifts further from the server's with every turn while position keeps agreeing.
     * Unreal's {@code FMoverDefaultSyncState} holds {@code Orientation} for the same reasons.
     */
    public float yaw;

    /**
     * Body pitch, degrees, positive nose-down — {@link Orientation}'s convention, which is
     * {@code Entity.getXRot}'s.
     *
     * <p>Nothing in Minecraft pitches a walking body, so walking leaves it alone; the glide tips it toward the view
     * ({@code GlidingMode}), and a turn generator or a movement graph can propose an angular pitch like any other turn.
     * State rather than a field on the entity for the reasons {@link #yaw} gives.
     */
    public float pitch;

    /**
     * Body roll, degrees, positive banking right side down — see {@link Orientation}.
     *
     * <p>The axis Minecraft does not have: an {@code Entity} carries two angles, so this field is the only place a
     * banked body exists. Our renderers read it from here and a vanilla-rendered body cannot show it, which makes the
     * entity's pair a projection of the orientation rather than the orientation.
     *
     * <p>No shipped mode banks a body (the glide levels it on the way out), so it moves only when a turn generator or a
     * movement graph proposes an angular roll. It is in {@link #schema} anyway, the shape corrections and watchers
     * decode against: four bytes now rather than a protocol break the day something banks.
     */
    public float roll;

    /**
     * The mode currently simulating this mover, by registry id.
     *
     * <p>Starts as {@link MovementModes#NONE}: the starting mode is a property of the {@link ModeTable}, and a mover
     * whose table has no {@code es:falling} would otherwise begin pointing at a mode it does not have.
     */
    public String modeId = MovementModes.NONE;

    /**
     * Whether {@link #modeId} was entered at the simulation's own request — a queued mode change
     * ({@code ChangeModeEffect}, Unreal's {@code QueueNextMode}), a mode an instant effect forced, or a layered move's
     * preferred mode — rather than by a mode's own rules or a client's suggestion. Every write of the mode says which.
     *
     * <p>Ours, for rules that are ours. A request may suggest a mode (Unreal's {@code SuggestedMovementMode}, queued
     * unchecked there); here every shipped mode brings a rule for leaving itself that a suggestion is put to first.
     * Most describe the world (walking's floor, swimming's water) and hold whoever entered; flying's is only a
     * permission, and a body the game put in flight for an ability or a montage has no creative flight. This lets that
     * rule tell it from a client asking. A client cannot make a request for the server: each end queues its own
     * instant effects, and the server's decide the server's state.
     *
     * <p>Broadcast, rolled back and corrected with the rest, so a watcher draws the right mode. Not saved: a body
     * reloaded mid-montage has no montage, so it comes back not requested and leaves by its rules.
     */
    public boolean modeRequested;

    /**
     * Feature state, indexed by {@link MoveStateBlockType#index()}. Created on first access, so a mover that only ever
     * flies never allocates the block that describes standing on a floor.
     */
    private MoveStateBlock[] blocks = new MoveStateBlock[0];

    /**
     * Which way the body is trying to go, world space, length 1 at full speed — Unreal's
     * {@code FMoverDefaultSyncState::MoveDirectionIntent}. Written from the tick's final proposal, so it is what the
     * body decided rather than what any one input said; {@link ProposedMove#directionIntent} says why it is not a
     * normalised velocity.
     */
    public final Vector3f moveDirectionIntent = new Vector3f();

    /**
     * The temporary contributions running on this mover — knockback, a dash, a montage's root motion.
     *
     * <p>In the state so a shove survives a rollback: a correction restores the group and the replay re-runs the
     * moves. The {@code addImpulse} this replaced added to {@link #velocity} directly, a call in none of the things a
     * replayed tick is reproduced from, so every shove vanished on the first correction after it.
     */
    public final LayeredMoveGroup layered = new LayeredMoveGroup();

    /**
     * What is changing the terms this body moves under — see {@code MovementModifier}. State for the reason
     * {@link #layered} is: a modifier kept outside it would apply in the original tick and not in its replay.
     */
    public final MovementModifierGroup modifiers = new MovementModifierGroup();

    /**
     * This mover's slice of the named kind, created if it does not have one yet.
     *
     * <p>Reached through a registered type rather than a caller-picked index, so two independently written modes
     * cannot claim the same storage, as they could in the fixed {@code float[8]} this replaced, with no symptom but a
     * value quietly resetting.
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

    /** Once a tick, before {@link #observeInput} — see {@link MoveStateBlock#beginTick}. The same blocks. */
    public void beginTick(MoveInput input, MoveEnv env) {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null) {
                blocks[i].beginTick(this, input, env);
            }
        }
    }

    /**
     * Lets every block this mover has fold in what was asked for this tick — see {@link MoveStateBlock#observeInput}.
     * Only blocks that already exist: creating them here would give every mover a character block on its first tick,
     * a jump budget for a flying sword.
     */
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
     * The slice, or null when this mover has never needed one.
     *
     * <p>Use this, not {@link #block}, for a reader that wants to know rather than to use: asking the creating way
     * makes the answer true. A mover with no legs deliberately allocates no {@link CharacterMoveBlock}
     * ({@code MovementGameTest} asserts it of a hovering mover; {@code MoveGraphContextTest} that reading does not
     * create one), so "was this body standing" must be answerable with "it has no legs".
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
     * Says where the body is, in world space. Called at the start of every tick with the entity's actual position,
     * which keeps this one number rather than a second: vanilla's collision, another entity's shove, a piston and a
     * teleport all move a body without asking.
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
     * Advances the location by a world-space displacement — what a sweep achieved. Through world space, not added to
     * the stored numbers: on a rotated base those are other axes, and a step along a boat turned 90° would go sideways.
     */
    public void moveByWorld(float dx, float dy, float dz) {
        setLocationWorld(locationX() + dx, locationY() + dy, locationZ() + dz);
    }

    /**
     * Where the body is as stored: in the base's frame, measured from where the base was captured, when there is one
     * (what two ends on the same base compare, however differently they see the base); world space when there is none.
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
     * Starts (or stops) measuring this body's position relative to {@code newBase}, keeping the world location:
     * stepping off a boat is not a teleport. Unreal's {@code SetTransforms_WorldSpace} takes a base for the same
     * reason: the caller says where the body is in the world and which base to express that against, never separately.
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
     * Off the base into the air: still measured against it, no longer carried by it — see {@link #carriedByBase}.
     * Landing, the body is put on what it lands on ({@link #setMovementBase}).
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
     * Re-captures where the base is now, keeping the same base-relative position — Unreal's
     * {@code UpdateCurrentMovementBase}, but for the departure below.
     *
     * <p>That is what carrying a rider is: the offset from the platform stays, the platform's transform moves, and
     * {@link #locationX()} answers somewhere else afterwards. Rotation comes for free (a turning boat swings its
     * passenger round the same arc), which adding a platform's velocity to a rider's step cannot express.
     *
     * <p>A base that has gone away is dropped with the world location preserved. Unreal clears the fields and leaves
     * the base-relative location meaning something else; here that would teleport the body to near the world origin
     * the instant a platform was destroyed under it.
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
     * Re-captures the base keeping the body's place on it, carried by it or not: a state measured against the base as
     * another end saw it, put where this end sees the base — a correction (the server's capture of a deck this client
     * draws elsewhere), a watched body's frame.
     *
     * @return whether there is still a base
     */
    public boolean catchUpWithMovementBase() {
        return catchUp();
    }

    /**
     * The same place on the same base, as {@code seen} saw the base: this state's place on its base kept, its capture
     * of the base replaced by {@code seen}'s — a server's state put the way this client saw the deck at the same frame,
     * so a correction lands the body on (or off) the deck this client draws. Nothing when the two are not measured
     * against the same base.
     */
    public void measureAgainstCaptureOf(MoveState seen) {
        if (baseKind == BaseRef.NO_KIND
                || baseKind != seen.baseKind
                || baseKey != seen.baseKey
                || basePart != seen.basePart) {
            return;
        }
        // and the facing with it: set against the deck as the other end had it turned, so it turns by the two ends'
        // disagreement, as the carry that used to follow the restore turned it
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
     * Re-attaches a decoded state to the live base it names: after a correction or a load (the reference arrived, the
     * live {@link #base} cannot), or once the handle held has gone invalid. A base that cannot be found (unloaded,
     * dead, out of range) is dropped with the world location preserved from the captured pose that came with the
     * state, so the body stands where it was rather than at an offset from a platform nobody has.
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
        // not setMovementBase, which would re-measure: the world location held is computed from the captured
        // transform that came with this state. Attaching recognises the base already measured against.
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
        // deep, never by reference: a snapshot sharing move objects with the live state would have the replay
        // advance the elapsed times it may need to restore from again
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
     * The body's orientation in the world: the three angles, relative to the body's up (doc 43), turned by
     * {@link #worldToGravity}. With no override that turn is nothing and this is the three angles as
     * {@link Orientation} composes them.
     */
    public Quaternionf orientation(Quaternionf dest) {
        Orientation.toQuaternion(yaw, pitch, roll, dest);
        if (!gravity.hasUp() && !gravity.hasGravity()) {
            return dest;
        }
        return dest.premul(worldToGravity(new Quaternionf()));
    }

    /**
     * This body's up — Unreal's {@code GetUpDirection}, from the state alone: how strongly the world pulls does not
     * change which way it pulls, which is always down.
     */
    public Vector3f up(Vector3f dest) {
        return gravity.upDirection(dest);
    }

    /**
     * The frame the three angles are measured in — Unreal's {@code GetWorldToGravityTransform}.
     *
     * <p>{@link #yaw}, {@link #pitch} and {@link #roll} are relative to the body's up: yaw turns about it, pitch and
     * roll tip away from it. Unreal keeps a world orientation and levels it into this frame on every use
     * ({@code ApplyGravityToOrientationIntent}); keeping it in this frame lets every mode, turn generator and policy
     * reason in yaw, pitch and roll whichever way is up, and only what leaves the simulation (a drawn body, a world
     * direction) turns by this.
     */
    public Quaternionf worldToGravity(Quaternionf dest) {
        if (!gravity.hasUp() && !gravity.hasGravity()) {
            return dest.identity();
        }
        return MovementUtils.worldToGravity(up(new Vector3f()), dest);
    }

    /**
     * Changes the gravity or up, and turns the body with it by the shortest arc from the old up to the new one, the
     * way a body stepping off the floor onto the wall ahead tips forward and ends up facing up the wall. The three
     * angles, measured against the up, stay what they were but for the turn about the new up that
     * {@link MovementUtils#twistDegrees} works out.
     *
     * <p>Deliberately not Unreal's rule. Unreal leaves a world orientation where it was and stands it up against the
     * new up on the next walking tick ({@code MakeFromZX(UpDirection, Forward)}): the forward is kept and projected.
     * For a small change the two agree to first order; for the change a wall-walker makes most, stepping onto the wall
     * it faces, the kept forward points along the new up, the projection has nothing left, and {@code MakeFromZX}
     * picks an axis of its own. The arc never runs out of direction. A flip onto the ceiling turns about the body's
     * own level forward, which is what Unreal's projection does there too.
     *
     * <p>The box stands along the up, so it turns too, about the feet, and may now be in what the body stood on: stood
     * up off a wall, its feet at the wall's face, half its width was in the wall. {@code turned} is handed the old up
     * when the up changed, to put the box where it fits ({@code InstantMoveEffect.Context.fitAfterTurn}).
     *
     * @return what {@code change} returned — whether anything changed
     */
    public boolean turningWithUp(BooleanSupplier change, Consumer<Vector3fc> turned) {
        Vector3f before = up(new Vector3f());
        boolean changed = change.getAsBoolean();
        if (changed) {
            Vector3f after = up(new Vector3f());
            if (!after.equals(before)) {
                yaw = MovementUtils.wrapDegrees(yaw + MovementUtils.twistDegrees(before, after, yaw));
                turned.accept(before);
            }
        }
        return changed;
    }

    public void stop() {
        velocity.zero();
    }

    /**
     * Exact equality, for asserting that a replay reproduced a state. Exact on purpose: replay divergence starts small
     * and compounds, and a tolerance would hide the first tick where it went wrong, the only one that explains
     * anything.
     *
     * <p>Everything {@link #copyFrom} copies, including {@link #layered}: the two must agree on what a state is. A
     * snapshot deep-copies the running moves, elapsed included, so a comparison that skipped them would call a replay
     * identical while one side was still being pushed by a knockback the other never started.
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
        // where the body is: the stored numbers and the captured base, not the world location. Two states measured
        // against the same platform at different moments of its travel can name the same world position and mean
        // different things, and a correction is about the platform-relative one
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
        // and the modifiers, which stand exactly where the layered moves do. Left out (it once was, when copyFrom was
        // updated and this was not), a client carrying a slow the server does not compares as identical, the
        // correction is never sent, and the body runs at the wrong speed for as long as the modifier lasts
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
                // one never needed this block: a difference only if the other holds something but its defaults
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
     * <p>Through each move's own {@link LayeredMove#write}, which by contract is everything needed to reconstruct the
     * move, elapsed included, so a new kind of move cannot forget to extend it. The type is compared by identity first:
     * two kinds may serialise to the same bytes. Not the group's own {@code write}, which puts the registry index on
     * the wire: this must work in a unit test that never bootstrapped the registry. It allocates; the only callers are
     * assertions.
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
