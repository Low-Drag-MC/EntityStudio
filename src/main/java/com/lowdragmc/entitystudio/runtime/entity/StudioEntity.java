package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.ship.ShipCargo;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An entity that is a prefab instance (design doc 17 D1): its {@link ESMount#BODY} mount names one prefab, and both
 * sides build that tree. Everything it can look like (which meshes, which bone a sword hangs off, which blueprint drives
 * it) is the prefab's, not this class's.
 *
 * <p>Replication is graded, cheapest first: the baseline is {@link #prefabRef()} (most entities are exactly their
 * prefab, and one name is their whole appearance); on top sits component state, opt-in and carrying only what a client
 * cannot derive ({@code ESComponent.replicatesState}). Replicating everything by default is the route to a slow server.
 * Assets themselves never travel (doc 16 §4.1).
 */
// IESEntity comes from the mixin on Entity at runtime; declared here so our own code can call it
// without the compiler needing to know about the mixin
public class StudioEntity extends Entity implements StudioBodied {

    /** Component type whose replicated state carries the blueprint an entity plays. */
    public static final String ANIMATION_BLUEPRINT = "animation_blueprint";

    /**
     * The turn beyond its yaw: the pitch and roll a prefab spawned turned needs ({@code StudioEntities.spawn}) and a
     * body nothing drives has nowhere else to hold. Identity for every body spawned upright.
     */
    private static final EntityDataAccessor<Quaternionf> TILT =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.QUATERNION);

    /** Its {@link ShipCargo.Seat}. */
    private static final EntityDataAccessor<Long> SHIP =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.LONG);

    private static final EntityDataAccessor<Vector3f> SHIP_AT =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.VECTOR3);

    private static final EntityDataAccessor<Quaternionf> SHIP_TURN =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.QUATERNION);

    /** What another mod's ship has to do with it, while nothing else moves it. */
    private final ShipCargo cargo = new ShipCargo(this);

    /** Sent to no player — Unreal's actor spawned on the server that does not replicate. See {@link #broadcastToPlayer}. */
    private boolean serverOnly;
    /** Written with its chunk. A body put up by a command is; one a script spawns for a moment is not. */
    private boolean saved = true;

    /**
     * The box of a body a mover moves, when its prefab says no other — as Unreal's {@code ACharacter} has its capsule
     * whether or not anybody sized it. A {@code BodyShapeComponent} replaces it ({@code BodyShapes}).
     */
    public static final EntityDimensions CHARACTER_BOX = EntityDimensions.scalable(0.8f, 1.9f);

    public StudioEntity(EntityType<? extends StudioEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.noCulling = true; // no box until something moves it — see refreshDimensions
    }

    // ---- its box: a character's, or none

    /**
     * A body a mover moves has a box; any other has none — Unreal's split between a character, whose capsule is its
     * root, and a plain actor, which collides only where its components say. So a vortex, a prop or an effect is not in
     * the way, not picked by the crosshair through a box of air, and does not stop an arrow; its colliders still work.
     * Asked again whenever its trees change ({@code ESEntityRuntime.build}) and by the mover every tick
     * ({@code BodyShapes.applyIfChanged}).
     */
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return esMovement() != null ? CHARACTER_BOX : super.getDimensions(pose);
    }

    /**
     * With no box there is nothing to cull by, so it is not culled, as vanilla's {@code Display} with no culling size is
     * not ({@code Display.updateCulling}); with one, as any entity.
     */
    @Override
    public void refreshDimensions() {
        super.refreshDimensions();
        noCulling = !hasBox();
    }

    /**
     * With no box, drawn out to where a body a block across would be (vanilla's {@code Display} at its default view
     * range): vanilla's own test scales with the box, and a box of nothing would be drawn at no distance at all.
     */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        if (hasBox()) {
            return super.shouldRenderAtSqrDistance(distance);
        }
        double range = 64.0 * getViewScale();
        return distance < range * range;
    }

    /** Whether it has a box at all. */
    public boolean hasBox() {
        return getBbWidth() > 0f && getBbHeight() > 0f;
    }

    /**
     * With no box, lit from a little above its feet (where its eyes are): a body resting on the ground (a crate, a post
     * held at its foot) sits a hair into the block under it, and lit by that block it is black.
     */
    @Override
    public Vec3 getLightProbePosition(float partialTicks) {
        Vec3 eyes = super.getLightProbePosition(partialTicks);
        return hasBox() ? eyes : eyes.add(0, 0.25, 0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TILT, new Quaternionf());
        builder.define(SHIP, ShipCargo.Seat.NONE.ship());
        builder.define(SHIP_AT, new Vector3f());
        builder.define(SHIP_TURN, new Quaternionf());
    }

    // ---- on a ship

    public ShipCargo cargo() {
        return cargo;
    }

    public ShipCargo.Seat seat() {
        return new ShipCargo.Seat(entityData.get(SHIP), entityData.get(SHIP_AT), entityData.get(SHIP_TURN));
    }

    public void setSeat(ShipCargo.Seat seat) {
        entityData.set(SHIP, seat.ship());
        entityData.set(SHIP_AT, seat.at());
        entityData.set(SHIP_TURN, seat.turn());
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (!cargo.heard(x, y, z, yRot, xRot)) {
            super.lerpTo(x, y, z, yRot, xRot, steps);
        }
    }

    // ---- what a spawn says about it

    /** Its turn beyond its yaw — a copy. */
    public Quaternionf tilt() {
        return new Quaternionf(entityData.get(TILT));
    }

    public void setTilt(Quaternionf tilt) {
        entityData.set(TILT, new Quaternionf(tilt));
        cargo.tilted(tilt);
    }

    /** Whether no client is told about it. */
    public boolean isServerOnly() {
        return serverOnly;
    }

    /**
     * Keeps it on the server; set before it is added to the level. As {@code Marker} is kept there by its type
     * ({@code clientTrackingRange(0)}), for one body rather than a kind.
     */
    public void setServerOnly(boolean serverOnly) {
        this.serverOnly = serverOnly;
    }

    public boolean isSaved() {
        return saved;
    }

    public void setSaved(boolean saved) {
        this.saved = saved;
    }

    /** Vanilla asks this of each player as it decides who tracks the body ({@code ChunkMap.TrackedEntity.updatePlayer}). */
    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return !serverOnly && super.broadcastToPlayer(player);
    }

    @Override
    public boolean shouldBeSaved() {
        return saved && super.shouldBeSaved();
    }

    /**
     * Its yaw, then its {@link #tilt}, when nothing drives it; a driving mover owns all three angles and the tilt is not
     * asked. On a ship, as the ship turns it.
     */
    @Override
    public Quaternionf esLocalOrientation(float partialTicks, Quaternionf dest) {
        if (cargo.aboard()) {
            return cargo.orientation(partialTicks, dest);
        }
        StudioBodied.super.esLocalOrientation(partialTicks, dest);
        if (esDrivingMovement() == null) {
            Quaternionf tilt = entityData.get(TILT);
            if (tilt.x != 0f || tilt.y != 0f || tilt.z != 0f) {
                dest.mul(tilt);
            }
        }
        return dest;
    }

    // ---- tier 1: the prefab

    /**
     * The prefab this entity is, or null. Derived from the {@link ESMount#BODY} mount, not a field: as its own
     * replicated string, turned into a tree only by a client-side table, it made an entity's own prefab and an attached
     * one two mechanisms, and a component needed on both sides (a mover) could live in neither.
     */
    @Nullable
    public ResourceLocation prefabRef() {
        return body.prefabRef();
    }

    public void setPrefabRef(@Nullable ResourceLocation prefabRef) {
        body.setPrefabRef(prefabRef);
    }

    @Override
    protected Component getTypeName() {
        // null while a superclass's constructor is still telling others of it, who may ask what it is called
        Component name = body == null ? null : body.typeName();
        return name != null ? name : super.getTypeName();
    }

    // ---- client-side smoothing lives elsewhere, for every entity ----
    //
    // Keeping vanilla's replicated position off a driven body is `EntityMixin.lerpTo` and
    // `LivingEntityMixin.lerpTo`; drawing a watched body is `MovementComponent.presentReplicated`, from
    // the server's frames; spending a correction's offset is `ESEntityTicker.smoothProxy`. A copy here
    // once kept the generic path from being written, and a player wearing a character (the ordinary case)
    // was drawn by a path only this class had.

    // ---- server-side behaviour

    /**
     * The character mover describing this entity, or null while nothing attached to it has one. Found on an attached
     * prefab, not held in a field (see {@link ESEntityRuntime#mover}), so any entity can move, not only ours; looked up
     * rather than cached because a mount can arrive, be repointed or go away.
     */
    @Nullable
    public CharacterMovementComponent movement() {
        return body.movement();
    }

    /**
     * Nothing here ticks the mover: the trees are pumped by {@link ESEntityTicker} on {@code EntityTickEvent.Post},
     * right after this. Ticking it here as well would move the body at twice the speed it animates at. Server side, it
     * hands the tree the blueprint a spawn asked for before it existed ({@link StudioBody#applyPendingBlueprint}).
     */
    @Override
    public void tick() {
        super.tick();
        cargo.tick();
        if (level().isClientSide) {
            return;
        }
        body.applyPendingBlueprint();
    }

    // ---- role and correction ----

    /** Whose copy this is, as the mover sees it. */
    public MovementRole movementRole() {
        return body.movementRole();
    }

    /**
     * The body's own step when its shape says one ({@code BodyShapeComponent.overridesStepHeight}), otherwise 0.6, so
     * it walks up a slab or a stair. {@code Entity} returns 0 (only {@code LivingEntity} overrides it), and a single step
     * would stop it dead, which reads as a broken mover. A living host takes the shape's step through its
     * {@code STEP_HEIGHT} attribute ({@code BodyShapes.applyStepHeight}); this one has no attributes, so it reads the
     * shape itself.
     */
    @Override
    public float maxUpStep() {
        MovementComponent mover = DrivenEntities.drivingMover(this);
        BodyShapeComponent shape = mover == null ? null : mover.bodyShape();
        return shape != null && shape.isActive() && shape.overridesStepHeight() ? shape.stepHeight() : 0.6f;
    }

    /**
     * The crosshair, a melee swing and an arrow find it by its box — or by its volumes, when they answer vanilla's
     * aim ({@code VanillaHits.aimsAtVolumes}): a body with no box is found only where it has something to hit.
     */
    @Override
    public boolean isPickable() {
        return hasBox() || VanillaHits.aimsAtVolumes(this);
    }

    // ---- riding: answered by its prefab's Rideable, else vanilla's (doc 80 §4.1)

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        Boolean answer = body.canAddPassenger(passenger);
        return answer != null ? answer : super.canAddPassenger(passenger);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        body.passengerAdded(passenger);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        body.passengerRemoved(passenger);
    }

    @Override
    @Nullable
    public LivingEntity getControllingPassenger() {
        return body.controllingPassenger();
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction place) {
        if (!body.positionRider(passenger, place)) {
            super.positionRider(passenger, place);
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        body.passengerTurned(passenger);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 answer = body.dismountLocation(passenger);
        return answer != null ? answer : super.getDismountLocationForPassenger(passenger);
    }

    /** Vanilla asks this only to save a body with the player riding it instead of with the level. */
    @Override
    public boolean hasExactlyOnePlayerPassenger() {
        return super.hasExactlyOnePlayerPassenger() && body.savedWithPlayer();
    }

    @Override
    public boolean shouldRiderSit() {
        return body.ridersSit();
    }

    /** The ship it is on; its mounts' saved state is an attachment ({@link MountStates}), as on any entity. */
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        cargo.load(tag);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        cargo.save(tag);
    }

    /** Held rather than inherited: there are two studio entity classes and Java has one superclass. */
    private final StudioBody body = new StudioBody(this);

    /**
     * Play this blueprint instead of the prefab's own. Written onto the blueprint component the moment there is one:
     * it is the component's state, and the component replicates it.
     */
    public void setBlueprintOverride(String blueprintRef) {
        body.setBlueprintOverride(blueprintRef);
    }

    /** Which blueprint the body is playing, or empty. */
    public String blueprintOverride() {
        return body.blueprintOverride();
    }

    /**
     * Sets a variable the animation graph reads by name ("is rolling", "charge"), straight onto the blueprint
     * component's context, which replicates it: a server that never builds a pose graph still carries and sends it.
     * Not deferred like the blueprint reference: by the time anything sets one the entity has been in the world a tick.
     *
     * @return false when this entity has no animation blueprint component, so a command can say so
     */
    public boolean setAnimVar(Consumer<AnimContext> edit) {
        return body.setAnimVar(edit);
    }
}
