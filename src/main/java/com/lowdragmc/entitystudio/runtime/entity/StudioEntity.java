package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * An entity that <b>is a prefab instance</b> (design doc 17 D1): it carries one prefab reference,
 * and the client instantiates that tree and renders it. Everything an entity can look like — which
 * meshes, which bone a sword hangs off, which blueprint drives it — is a property of the prefab,
 * not of this class.
 *
 * <p>Replication is graded, cheapest first: the <b>baseline</b> is {@link #prefabRef()} — the
 * overwhelming majority of entities are exactly their prefab, and for them one string is the whole
 * appearance — and on top of it sits <b>component state</b>, which is <b>opt-in</b> and carries only
 * what a client genuinely cannot derive ({@code ESComponent.replicatesState}). Replicating
 * everything by default is the standard route to a slow server.
 *
 * <p>Assets are never replicated and never touched by the server (doc 16 §4.1): every synched field
 * is a string or a small tag, and every mesh, clip and graph lives on the client that draws it.
 *
 * <p>Authored context values ride in one {@code CompoundTag}. Derived values (speed, grounded) are
 * deliberately <b>not</b> in there: each client recomputes them from entity state it already
 * receives (doc 16 §2.2).
 */
// IESEntity comes from the mixin on Entity at runtime; declared here so our own code can call it
// without the compiler needing to know about the mixin
public class StudioEntity extends Entity implements StudioBodied {


    /** Component type whose replicated state carries the blueprint an entity plays. */
    public static final String ANIMATION_BLUEPRINT = "animation_blueprint";

    /**
     * <b>The turn beyond its yaw</b> — the pitch and roll a body nothing drives has nowhere else to hold, and a
     * prefab spawned turned needs ({@code StudioEntities.spawn}). Identity for everything else, which is every
     * body spawned upright: they stand exactly as before.
     */
    private static final EntityDataAccessor<Quaternionf> TILT =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.QUATERNION);

    /** Sent to no player — Unreal's actor spawned on the server that does not replicate. See {@link #broadcastToPlayer}. */
    private boolean serverOnly;
    /** Written with its chunk. A body put up by a command is; one a script spawns for a moment is not. */
    private boolean saved = true;

    /**
     * <b>The box of a body a mover moves, when its prefab says no other</b> — Unreal's {@code ACharacter}, which has
     * its capsule whether or not anybody sized it. A {@code BodyShapeComponent} replaces it ({@code BodyShapes}).
     */
    public static final EntityDimensions CHARACTER_BOX = EntityDimensions.scalable(0.8f, 1.9f);

    public StudioEntity(EntityType<? extends StudioEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.noCulling = true;   // no box until something moves it — see refreshDimensions
    }

    // ---- its box: a character's, or none

    /**
     * <b>A body a mover moves has a box; any other has none</b> — Unreal's split between a character, whose
     * capsule is its root, and a plain actor, which collides with what its components say and nothing else. So a
     * vortex, a prop or an effect is not in the way, is not picked by the crosshair through a box of air, and does
     * not stop an arrow; its colliders do what colliders do. Asked again whenever its trees change
     * ({@code ESEntityRuntime.build}) and by the mover every tick ({@code BodyShapes.applyIfChanged}).
     */
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return esMovement() != null ? CHARACTER_BOX : super.getDimensions(pose);
    }

    /**
     * With no box there is nothing to cull by: not culled at all, as vanilla's {@code Display} with no culling size
     * is not ({@code Display.updateCulling}); with one, as any entity.
     */
    @Override
    public void refreshDimensions() {
        super.refreshDimensions();
        noCulling = !hasBox();
    }

    /**
     * Drawn out to where a body a block across would be — vanilla's {@code Display} at its default view range — when
     * there is no box to measure the distance by. ⚠️ Vanilla's own test scales with the box, and a box of nothing
     * is drawn at no distance at all.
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
     * ⚠️ With no box, lit from a little above its feet, not at them — where its eyes are: a body resting on the ground (a
     * crate, a post held at its foot) sits a hair into the block under it, and drawn by that block's light it is black.
     */
    @Override
    public net.minecraft.world.phys.Vec3 getLightProbePosition(float partialTicks) {
        net.minecraft.world.phys.Vec3 eyes = super.getLightProbePosition(partialTicks);
        return hasBox() ? eyes : eyes.add(0, 0.25, 0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TILT, new Quaternionf());
    }

    // ---- what a spawn says about it

    /** Its turn beyond its yaw — a copy. */
    public Quaternionf tilt() {
        return new Quaternionf(entityData.get(TILT));
    }

    public void setTilt(Quaternionf tilt) {
        entityData.set(TILT, new Quaternionf(tilt));
    }

    /** Whether no client is told about it. */
    public boolean isServerOnly() {
        return serverOnly;
    }

    /**
     * Keeps it on the server — set before it is added to the level, as {@code Marker} is kept there by its type
     * ({@code clientTrackingRange(0)}); this is the same, for one body rather than a kind.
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
     * Its yaw, then its {@link #tilt} — when nothing drives it. A mover that drives the body owns all three angles
     * and the tilt is not asked.
     */
    @Override
    public Quaternionf esLocalOrientation(float partialTicks, Quaternionf dest) {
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
     * The prefab this entity <b>is</b>, or empty.
     *
     * <p><b>Derived from the {@link ESMount#BODY} mount, not a field.</b> It was its own replicated
     * string, and the only thing that ever turned it into a tree was a client-side table — so an
     * entity's own prefab and a prefab attached to it were two mechanisms, the server had one of
     * them, and a component that needed to exist on both sides (a mover) could live in neither.
     * There is one mechanism now: prefabs are attached to entities, and this is the one that is the
     * entity.
     */
    @Nullable
    public ResourceLocation prefabRef() {
        return body.prefabRef();
    }

    public void setPrefabRef(@Nullable ResourceLocation prefabRef) {
        body.setPrefabRef(prefabRef);
    }

    // ---- client-side smoothing: NOT HERE ANY MORE ----
    //
    // Keeping vanilla's replicated position off a driven body is `EntityMixin.lerpTo` and
    // `LivingEntityMixin.lerpTo`; drawing a watched body is `MovementComponent.presentReplicated`, from
    // the server's frames; spending a correction's offset is `ESEntityTicker.smoothProxy`. All of them
    // apply to every entity rather than to this class.
    //
    // ⚠️ Keeping a copy here was not merely redundant — it was the reason the generic path was never
    // written. A mover is a component on a prefab, so a *player* wearing a character is the ordinary
    // case, and on every watching client that player's mover was drawn by a path only this class had.

    // ---- server-side behaviour

    /**
     * The movement component describing this entity, or null while nothing attached to it has one.
     *
     * <p><b>Found on an attached prefab, not held in a field.</b> It was a field, and the reason
     * given was that the server had no tree — which stopped being true when the server got trees
     * (doc 17 §3'). What the field cost was the whole shape of the framework: movement became
     * something {@code StudioEntity} had and no other entity could, so every capability built on it
     * was reachable only by spawning our own entity type. A mover is a component; something puts it
     * on a prefab, and something attaches that prefab here.
     *
     * <p>Looked up rather than cached because the trees change — a mount can arrive, be repointed,
     * or go away — and a cache of this would be invalidated by all three, silently.
     */
    @Nullable
    public CharacterMovementComponent movement() {
        return body.movement();
    }

    /**
     * <b>Nothing here ticks the mover.</b> The mover is a component on an attached prefab, and the
     * trees are pumped by {@link ESEntityTicker} on {@code EntityTickEvent.Post} — after this. So
     * this is where intent is <i>pushed</i>, and the tick that consumes it happens immediately
     * afterwards. Ticking it here as well is what "moving at twice the speed it animates at" looks
     * like from the outside.
     */
    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            return;
        }
        body.applyPendingToTree();
    }




    // ---- role and correction ----

    /** Whose copy this is, as the mover sees it. */
    public MovementRole movementRole() {
        return body.movementRole();
    }






    /**
     * The body's own step when its shape says one ({@code BodyShapeComponent.overridesStepHeight}), otherwise half a
     * block and a bit, so the entity can walk up a slab or a stair like anything else.
     *
     * <p>{@code Entity} returns 0 and only {@code LivingEntity} overrides it, so without this a
     * StudioEntity is stopped dead by a single step — which reads as "the movement component is
     * broken" rather than as "this class is not a LivingEntity". A living host takes the shape's step through
     * its {@code STEP_HEIGHT} attribute ({@code BodyShapes.applyStepHeight}); this one has no attributes, so it
     * reads the shape itself — before, it said 0.6 whatever the shape said, and a spider's 1.0 never reached it
     * (doc 50 §4.10 ①).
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
        return hasBox() || com.lowdragmc.entitystudio.runtime.collision.VanillaHits.aimsAtVolumes(this);
    }

    /**
     * <b>Persistence is the same bytes as replication.</b>
     *
     * <p>One representation, three uses: sent when it changes, sent in full to a player who starts
     * tracking, and written here. What was stored instead was two {@code CompoundTag}s that only this
     * class knew the shape of — so saving a new kind of component state meant editing this class,
     * which is the whole problem the component-owned form exists to remove.
     *
     * <p>Restored on the tick after load rather than here: the trees are built by
     * {@link ESLevelRuntime}, and a blob applied before there is anything to apply it to would
     * address slots that do not exist yet. {@link ESStateSync#restore} is idempotent and retried.
     */
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        body.read(tag);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        body.write(tag);
    }

    /**
     * ⚠️ Held rather than inherited — see {@link StudioBody}. There are two studio entity classes
     * and Java has one superclass.
     */
    private final StudioBody body = new StudioBody(this);

    /**
     * Play this blueprint instead of the prefab's own.
     *
     * <p>Written onto the component the moment there is one — it is the component's state, and the
     * component is what replicates it. This used to write a tag on the entity that the client then
     * matched back to a component by name.
     */
    public void setBlueprintOverride(String blueprintRef) {
        body.setBlueprintOverride(blueprintRef);
    }

    /** Which blueprint the body is playing, or empty. */
    public String blueprintOverride() {
        return body.blueprintOverride();
    }

    /**
     * Sets a variable the animation graph reads by name — "is rolling", "charge".
     *
     * <p>Straight onto the blueprint component's context, which is what replicates it — the
     * component's own, so a server that never builds a pose graph still carries and sends the
     * value. Unlike the blueprint reference there is nothing to defer to: by the time anything sets
     * one of these the entity has been in the world for at least a tick.
     *
     * @return false when this entity has no animation blueprint component, so a command can say so
     */
    public boolean setAnimVar(java.util.function.Consumer<AnimContext> edit) {
        return body.setAnimVar(edit);
    }
}
