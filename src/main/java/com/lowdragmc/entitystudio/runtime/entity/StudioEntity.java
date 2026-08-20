package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend;
import com.lowdragmc.entitystudio.runtime.movement.StandaloneBackend;
import net.minecraft.util.Mth;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAttachment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * An entity that <b>is a prefab instance</b> (design doc 17 D1): it carries one prefab reference,
 * and the client instantiates that tree and renders it. Everything an entity can look like — which
 * meshes, which bone a sword hangs off, which blueprint drives it — is a property of the prefab,
 * not of this class.
 *
 * <p>Replication is graded exactly as doc 17 §3'.3 prescribes, cheapest tier first:
 * <ol>
 *   <li><b>baseline</b> — {@link #prefabRef()}. The overwhelming majority of entities are exactly
 *       their prefab, and for them one string is the whole appearance.</li>
 *   <li><b>structural deltas</b> — {@link PrefabAttachment}s: "additionally, a sword on hand.R".
 *       A small idempotent set, re-sent whole, not a stream of edits.</li>
 *   <li><b>component state</b> — <b>opt-in</b>, and only what a client genuinely cannot derive
 *       ({@code ESComponent.replicatesState}). Replicating everything by default is the standard
 *       route to a slow server.</li>
 * </ol>
 *
 * <p>Assets are still never replicated and never touched by the server (doc 16 §4.1): all four
 * synched fields are strings and small tags, and every mesh, clip and graph lives on the client
 * that draws it.
 *
 * <p>Authored context values ride in one {@code CompoundTag}. Derived values (speed, grounded) are
 * deliberately <b>not</b> in there: each client recomputes them from entity state it already
 * receives (doc 16 §2.2).
 */
// IESEntity comes from the mixin on Entity at runtime; declared here so our own code can call it
// without the compiler needing to know about the mixin
public class StudioEntity extends Entity implements IESEntity {

    private static final EntityDataAccessor<String> PREFAB_REF =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<CompoundTag> STRUCTURE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> COMPONENT_STATE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> AUTHORED =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);
    /** Which kind of mover this is, by id. A string, so the server resolves it without an asset. */
    private static final EntityDataAccessor<String> MOVEMENT_PROFILE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.STRING);
    /**
     * Which mode the server has this mover in.
     *
     * <p>The one part of a mover's state a client genuinely cannot derive. Velocity it can — vanilla
     * already broadcasts {@code deltaMovement} — and grounded arrives in every movement packet, but
     * "walking or swimming" is a decision, and a client guessing at it animates the wrong thing.
     *
     * <p>Cheap because it changes rarely: {@code SynchedEntityData} sends an entry when it changes,
     * and a mover changes mode a handful of times a minute. Putting it in the per-tick component
     * state tag instead would re-send that whole tag every tick.
     */
    private static final EntityDataAccessor<String> MOVEMENT_MODE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.STRING);

    /** Authored float that makes the server walk this entity forward, in blocks per second. */
    public static final String WALK_SPEED = "WalkSpeed";
    /** Component type whose replicated state carries the blueprint an entity plays. */
    public static final String ANIMATION_BLUEPRINT = "animation_blueprint";

    /** Client-side interpolation target — see {@link #lerpTo}. */
    private double lerpX, lerpY, lerpZ;
    private float lerpYRot;
    private int lerpSteps;

    /**
     * Whose copy this is. Server copies are authoritative; a client sets its own.
     *
     * <p>Not replicated — it is a fact about <i>this</i> connection, and the same entity is
     * simultaneously authoritative, autonomous and simulated depending on who is asking.
     *
     * <p>Seeded from the side rather than defaulted to {@link MovementRole#AUTHORITY} and repaired
     * later: a client copy that starts out claiming authority builds the wrong backend for its first
     * tick and answers the wrong thing to anything that asks it in between. See
     * {@link MovementRole#unclaimed}.
     */
    private MovementRole movementRole;

    /**
     * How far behind its own simulation the <b>rendered</b> body is, and shrinking.
     *
     * <p>What a correction costs visually, spent slowly instead of all at once. The simulation snaps
     * to the corrected position immediately — anything else would have collision, animation and the
     * next prediction all reading a position that is a lie — and this offset is added back at draw
     * time and decayed away.
     *
     * <p>This is exactly what Unreal does, and the detail worth copying is <i>which</i> thing moves:
     * {@code SmoothClientPosition_UpdateVisuals} sets {@code Mesh->SetRelativeLocation}, leaving the
     * capsule where the correction put it. Smoothing the simulation instead is the mistake that makes
     * a character walk through walls it has already been corrected out of.
     */
    private double offsetX, offsetY, offsetZ;
    private double prevOffsetX, prevOffsetY, prevOffsetZ;

    /** Fraction of the offset that survives a tick. 0.7 spends about 90% of it in seven ticks. */
    private static final double OFFSET_DECAY = 0.7;
    /** Beyond this a correction is a teleport, and pretending otherwise is a body sliding across a room. */
    private static final double MAX_OFFSET = 2.0;

    public StudioEntity(EntityType<? extends StudioEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.movementRole = MovementRole.unclaimed(level.isClientSide);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PREFAB_REF, "");
        builder.define(STRUCTURE, new CompoundTag());
        builder.define(COMPONENT_STATE, new CompoundTag());
        builder.define(AUTHORED, new CompoundTag());
        builder.define(MOVEMENT_PROFILE, "");
        builder.define(MOVEMENT_MODE, "");
    }

    // ---- tier 1: the prefab (a path only; resolution is the client's problem)

    public String prefabRef() {
        return entityData.get(PREFAB_REF);
    }

    public void setPrefabRef(String prefabRef) {
        entityData.set(PREFAB_REF, prefabRef);
    }

    // ---- tier 2: structural attachments

    public CompoundTag structure() {
        return entityData.get(STRUCTURE);
    }

    /** Adds or replaces an attachment. Re-sending an identical one changes nothing on the client. */
    public void attach(PrefabAttachment attachment) {
        CompoundTag tag = structure().copy();
        tag.put(attachment.id(), attachment.serialize());
        entityData.set(STRUCTURE, tag);
    }

    public boolean detach(String id) {
        CompoundTag tag = structure().copy();
        if (!tag.contains(id)) {
            return false;
        }
        tag.remove(id);
        entityData.set(STRUCTURE, tag);
        return true;
    }

    // ---- tier 3: opt-in component state

    public CompoundTag componentState() {
        return entityData.get(COMPONENT_STATE);
    }

    /**
     * Overrides one component's state on one object of the instantiated tree.
     *
     * @param objectName name of the object in the prefab, or empty for the root
     * @param type       the component's registry type
     */
    public void setComponentState(String objectName, String type, CompoundTag state) {
        CompoundTag all = componentState().copy();
        CompoundTag perObject = all.getCompound(objectName);
        perObject.put(type, state);
        all.put(objectName, perObject);
        entityData.set(COMPONENT_STATE, all);
    }

    /** Convenience for the common case: play this blueprint instead of the prefab's own. */
    public void setBlueprintOverride(String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        CompoundTag state = new CompoundTag();
        state.putString("blueprint", blueprintRef);
        setComponentState("", ANIMATION_BLUEPRINT, state);
    }

    public String blueprintOverride() {
        return componentState().getCompound("").getCompound(ANIMATION_BLUEPRINT).getString("blueprint");
    }

    // ---- authored context slots

    public CompoundTag authored() {
        return entityData.get(AUTHORED);
    }

    public void setAuthoredFloat(String name, float value) {
        CompoundTag tag = authored().copy();
        tag.putFloat(name, value);
        entityData.set(AUTHORED, tag);
    }

    public void setAuthoredBool(String name, boolean value) {
        CompoundTag tag = authored().copy();
        tag.putBoolean(name, value);
        entityData.set(AUTHORED, tag);
    }

    public float authoredFloat(String name, float fallback) {
        CompoundTag tag = authored();
        return tag.contains(name, Tag.TAG_FLOAT) ? tag.getFloat(name) : fallback;
    }

    /**
     * Merges every authored slot into {@code context}.
     *
     * <p>Types come from the tag's own ids rather than from a schema, because the slice has no
     * schema yet (doc 16 Q1 — deliberately deferred until there is something to design against).
     */
    public void mergeAuthoredInto(AnimContext context) {
        CompoundTag tag = authored();
        for (String key : tag.getAllKeys()) {
            byte id = tag.getTagType(key);
            if (id == Tag.TAG_FLOAT || id == Tag.TAG_DOUBLE) {
                context.setFloat(key, tag.getFloat(key));
            } else if (id == Tag.TAG_BYTE) {
                context.setBool(key, tag.getBoolean(key));
            } else if (id == Tag.TAG_INT) {
                context.setInt(key, tag.getInt(key));
            }
        }
    }

    // ---- client-side smoothing

    /**
     * Vanilla sends an entity's position every {@code updateInterval} ticks and {@link Entity}'s
     * own {@code lerpTo} applies it in one jump — which is visible as stutter the moment the
     * entity moves fast, and is why a fall looked like a slideshow. {@code LivingEntity} and the
     * vehicles override this for the same reason; a rendered entity has to as well.
     *
     * <p>It also repairs the input the animation reads: a teleporting position makes per-frame
     * deltas meaningless, which had the client deriving 0.5 blocks/s for an entity genuinely
     * moving at 4 (doc 16 §7.1).
     */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (movementRole == MovementRole.AUTONOMOUS) {
            // this copy computed its own position this tick and the server's is a round trip behind.
            // Corrections arrive on their own channel, carrying the move they refer to; a position
            // with no sequence attached cannot be told from one that has already been superseded.
            return;
        }
        lerpYRot = yRot;
        lerpSteps = Math.max(1, steps);

        if (movement == null) {
            lerpX = x;
            lerpY = y;
            lerpZ = z;
            return;
        }

        // With a mover there is something carrying the position forward between packets, so this is
        // the answer rather than a target to ease toward — and easing toward it is pure lag. Spread
        // over three ticks it is a low-pass filter on a body that is already moving correctly, worth
        // a measured 0.6 of a tick and no smoothness at all: what it used to smooth was the gap
        // between packets, and the drift smooths that now.
        //
        // The difference goes on the visual offset instead, which is the same mechanism a correction
        // uses and for the same reason — the simulation should be where the server says it is, and
        // only the drawing should take its time about agreeing.
        movement.notePositionReplicated();
        double wasX = getX();
        double wasY = getY();
        double wasZ = getZ();
        setPos(x, y, z);
        noteVisualDisplacement(wasX, wasY, wasZ);
        // rotation keeps the interpolation: nothing computes an angular velocity yet, so there is
        // nothing to carry it forward with and the packet really is the only source
    }

    /**
     * One step of the interpolation. Public so it can be exercised without a client: the caller in
     * {@link #tick()} is behind an {@code isClientSide} guard, and a GameTest server never takes
     * that branch.
     *
     * <p>Rotation always; position only when there is no mover to carry it. A copy with one was
     * already put exactly where the server said in {@link #lerpTo}, and easing it toward a target it
     * has since drifted away from would pull it backwards.
     */
    public void clientLerpStep() {
        if (lerpSteps <= 0) {
            return;
        }
        setYRot(getYRot() + net.minecraft.util.Mth.wrapDegrees(lerpYRot - getYRot()) / lerpSteps);
        if (movement == null) {
            setPos(getX() + (lerpX - getX()) / lerpSteps,
                    getY() + (lerpY - getY()) / lerpSteps,
                    getZ() + (lerpZ - getZ()) / lerpSteps);
        }
        lerpSteps--;
    }

    // ---- server-side behaviour

    /**
     * The movement component driving this entity, or null while it has none.
     *
     * <p>Held directly rather than found on the prefab tree, because the server has no tree
     * (design doc 16 §4.1) and movement is the first thing that genuinely has to run on both sides.
     * Its numbers come from a {@link com.lowdragmc.entitystudio.runtime.movement.MovementProfiles}
     * id, which is a string, so nothing here reads an asset.
     */
    @Nullable
    private CharacterMovementComponent movement;

    @Nullable
    public CharacterMovementComponent movement() {
        return movement;
    }

    /** What the animation seam reads — see {@link IESEntity#esMovement()}. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.runtime.movement.MovementView esMovement() {
        return movement;
    }

    /** Gives this entity a mover of the named kind. Replaces whatever it had. Server side. */
    public void setMovementProfile(String profileId) {
        installMover(profileId);
        entityData.set(MOVEMENT_PROFILE, profileId);
    }

    /**
     * Builds the mover for a profile id. <b>Both sides run this</b>, and they build the same thing.
     *
     * <p>Separate from {@link #setMovementProfile} because only the server may write the synched
     * field: a client calling that would set its own copy of a replicated value and then have it
     * overwritten, which looks like the mover being rebuilt at random.
     */
    private void installMover(String profileId) {
        if (profileId.isEmpty()) {
            movement = null;
            return;
        }
        CharacterMovementComponent component = new CharacterMovementComponent();
        component.setSettings(MovementProfiles.create(profileId));
        component.setTarget(new EntityMovementTarget(this));
        component.setRole(movementRole);
        component.setBackend(switch (movementRole) {
            case AUTHORITY -> StandaloneBackend.INSTANCE;
            case AUTONOMOUS -> new com.lowdragmc.entitystudio.runtime.movement.ReplayBackend();
            case SIMULATED -> SimulatedBackend.INSTANCE;
        });
        movement = component;
    }

    public String movementProfile() {
        return entityData.get(MOVEMENT_PROFILE);
    }

    @Override
    public void tick() {
        super.tick();
        if (movement == null && !movementProfile().isEmpty()) {
            // both sides now. The client needs one too — see MovementRole.SIMULATED for why an
            // entity nobody is driving still benefits from having a mover to be asked about
            installMover(movementProfile());
        }
        if (level().isClientSide) {
            clientMovementTick();
            return;
        }
        if (movement != null) {
            // A driven entity is simulated by its driver's requests instead — once for each that has
            // arrived, which is not always one. Possession owns the whole of that tick because the
            // number of times a mover runs is the thing being kept equal between the two ends.
            //
            // The authored push is skipped for the same reason. The client predicts by applying
            // exactly the possession intent and has no idea this exists, so adding it here would put
            // the two ends permanently out of step and produce a correction every tick. They are
            // alternatives by intent anyway: WalkSpeed is how a command drives an entity nobody is
            // holding the controls of.
            if (!com.lowdragmc.entitystudio.runtime.control.ESPossession.driveTick(this, movement)) {
                driveFromAuthoredWalk();
                movement.tickMovement();   // held directly, so this entity is its only driver
            }
            publishMode();
            return;
        }
        legacyWalk();
    }

    /**
     * The client's half of the tick.
     *
     * <p>Two shapes, and the difference is who owns the position. An autonomous copy computed it
     * itself this tick and must not have vanilla drag it toward a position that is a round trip old;
     * a simulated copy did not compute anything, so vanilla's interpolation is the truth and the
     * mover only absorbs what was replicated.
     */
    private void clientMovementTick() {
        prevOffsetX = offsetX;
        prevOffsetY = offsetY;
        prevOffsetZ = offsetZ;
        offsetX *= OFFSET_DECAY;
        offsetY *= OFFSET_DECAY;
        offsetZ *= OFFSET_DECAY;

        if (movement == null) {
            clientLerpStep();
            return;
        }
        if (movementRole == MovementRole.AUTONOMOUS) {
            // driven from the client tick instead, so that reading the keys and simulating them
            // happen in a fixed order. Both of those would otherwise be inside level.tickEntities(),
            // where the order two entities tick in is whatever the iteration produced — so the
            // prediction would consume this tick's input or last tick's depending on where the
            // player happened to sit in the list, and it would differ between worlds.
            return;
        }
        movement.state().modeId = movementMode();
        movement.tickMovement();
        clientLerpStep();
    }

    /** Publishes the mode when it changes. Server side; {@code SynchedEntityData} does the rest. */
    private void publishMode() {
        String mode = movement.modeId();
        if (!mode.equals(entityData.get(MOVEMENT_MODE))) {
            entityData.set(MOVEMENT_MODE, mode);
        }
    }

    public String movementMode() {
        return entityData.get(MOVEMENT_MODE);
    }

    // ---- role and correction ----

    public MovementRole movementRole() {
        return movementRole;
    }

    /**
     * Says whose copy this is, and gives the mover the driver that role implies.
     *
     * <p>A fresh {@code ReplayBackend} each time a copy becomes autonomous: its history describes a
     * possession that has ended, and a correction naming a move from the previous one would restore
     * a state belonging to a different session.
     */
    public void setMovementRole(MovementRole role) {
        if (movementRole == role) {
            return;
        }
        movementRole = role;
        if (role == MovementRole.AUTONOMOUS) {
            // whatever vanilla was interpolating toward is a round trip old and this copy is now
            // ahead of it; leaving the target armed would drag the body backwards on the next tick
            lerpSteps = 0;
        }
        if (movement != null) {
            movement.setRole(role);
            movement.setBackend(switch (role) {
                case AUTHORITY -> StandaloneBackend.INSTANCE;
                case AUTONOMOUS -> new com.lowdragmc.entitystudio.runtime.movement.ReplayBackend();
                case SIMULATED -> SimulatedBackend.INSTANCE;
            });
        }
    }

    /**
     * Records that something moved this body without it moving itself, so the render can lag behind
     * and catch up rather than jumping.
     *
     * @param fromX where it was standing a moment ago, before the correction
     */
    public void noteVisualDisplacement(double fromX, double fromY, double fromZ) {
        double dx = offsetX + (fromX - getX());
        double dy = offsetY + (fromY - getY());
        double dz = offsetZ + (fromZ - getZ());
        if (dx * dx + dy * dy + dz * dz > MAX_OFFSET * MAX_OFFSET) {
            // too far to be a correction — a teleport, a respawn, a dimension change. Smoothing it
            // would draw the body sliding across the intervening ground
            offsetX = 0;
            offsetY = 0;
            offsetZ = 0;
            prevOffsetX = 0;
            prevOffsetY = 0;
            prevOffsetZ = 0;
            return;
        }
        offsetX = dx;
        offsetY = dy;
        offsetZ = dz;

        // and stop the renderer interpolating across the move as well. It lerps from the position
        // captured at the start of this tick to wherever the body is now, which spans the whole
        // correction — so without this the drawn body travels the jump AND carries the offset that
        // exists to hide it, arriving at roughly twice the error in the wrong direction. Vanilla's
        // own Entity.moveTo pairs every discontinuous reposition with exactly this call.
        setOldPosAndRot();
    }

    /** What to add to the drawn position this frame. Zero unless a correction just happened. */
    public Vec3 visualOffset(float partialTicks) {
        if (offsetX == 0 && offsetY == 0 && offsetZ == 0
                && prevOffsetX == 0 && prevOffsetY == 0 && prevOffsetZ == 0) {
            return Vec3.ZERO;
        }
        return new Vec3(Mth.lerp(partialTicks, prevOffsetX, offsetX),
                Mth.lerp(partialTicks, prevOffsetY, offsetY),
                Mth.lerp(partialTicks, prevOffsetZ, offsetZ));
    }

    /**
     * Turns the authored {@code WalkSpeed} into an intent, so one command still drives the entity.
     *
     * <p>The command sets a speed, the component decides what that produces — which is the whole
     * point of the split: {@code WalkSpeed} was previously a velocity assignment, and now it is a
     * request that acceleration, friction and the mode machine all get to act on.
     */
    private void driveFromAuthoredWalk() {
        float walk = authoredFloat(WALK_SPEED, 0f);
        if (walk <= 0f) {
            return;
        }
        Vec3 forward = Vec3.directionFromRotation(0f, getYRot());
        // Magnitude is meaningful, so a walk speed below the mover's maximum asks for less than full
        // — and the maximum that "full" means is the ground walk speed, NOT movement.maxSpeed().
        //
        // maxSpeed() is the current mode's ceiling, which exists to normalise an animation play rate
        // (MovementView.maxSpeed). Using it to invert a speed request made the authored number mean
        // three different things: walking returns maxWalkSpeed * sprintMultiplier, so an authored
        // 4.317 came out as 3.32 and no value could ever reach 4.317; falling returns maxWalkSpeed,
        // so the entity sped up by 30% the instant it stepped off a ledge; swimming returns
        // swimSpeed, a third divisor. WalkSpeed is documented as blocks per second, and legacyWalk
        // delivers exactly that, so installing a mover silently changed what an author's number meant.
        float fraction = Math.min(1f, walk / Math.max(0.01f, movement.settings().maxWalkSpeed));
        movement.addInputVector((float) forward.x * fraction, 0f, (float) forward.z * fraction);
    }

    /**
     * What this entity did before it could have a movement component.
     *
     * <p>Kept for entities spawned without a profile: a prefab that is scenery should not need a
     * mover to exist. It is deliberately crude — a velocity assignment and vanilla's own gravity
     * constants — and it is the thing {@link #setMovementProfile} replaces.
     */
    private void legacyWalk() {
        float walk = authoredFloat(WALK_SPEED, 0f);
        if (walk > 0f) {
            Vec3 forward = Vec3.directionFromRotation(0f, getYRot()).scale(walk / 20.0);
            setDeltaMovement(forward.x, getDeltaMovement().y, forward.z);
        } else {
            setDeltaMovement(0, getDeltaMovement().y, 0);
        }
        if (!onGround() && !isNoGravity()) {
            setDeltaMovement(getDeltaMovement().subtract(0, 0.08, 0).multiply(1, 0.98, 1));
        } else if (onGround()) {
            setDeltaMovement(getDeltaMovement().x, 0, getDeltaMovement().z);
        }
        move(net.minecraft.world.entity.MoverType.SELF, getDeltaMovement());
    }

    /**
     * Half a block, so the entity can walk up a slab or a stair like anything else.
     *
     * <p>{@code Entity} returns 0 and only {@code LivingEntity} overrides it, so without this a
     * StudioEntity is stopped dead by a single step — which reads as "the movement component is
     * broken" rather than as "this class is not a LivingEntity".
     */
    @Override
    public float maxUpStep() {
        return 0.6f;
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(PREFAB_REF, tag.getString("prefabRef"));
        entityData.set(STRUCTURE, tag.getCompound("structure"));
        entityData.set(COMPONENT_STATE, tag.getCompound("componentState"));
        entityData.set(AUTHORED, tag.getCompound("authored"));
        entityData.set(MOVEMENT_PROFILE, tag.getString("movementProfile"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("prefabRef", prefabRef());
        tag.put("structure", structure());
        tag.put("componentState", componentState());
        tag.put("authored", authored());
        tag.putString("movementProfile", movementProfile());
    }
}
