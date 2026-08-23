package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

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
public class StudioEntity extends Entity implements IESEntity {


    /** Component type whose replicated state carries the blueprint an entity plays. */
    public static final String ANIMATION_BLUEPRINT = "animation_blueprint";

    public StudioEntity(EntityType<? extends StudioEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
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
    @org.jetbrains.annotations.Nullable
    public net.minecraft.resources.ResourceLocation prefabRef() {
        ESMount body = esMounts().stream()
                .filter(mount -> ESMount.BODY.equals(mount.id())).findFirst().orElse(null);
        return body == null ? null : body.prefab();
    }

    public void setPrefabRef(@org.jetbrains.annotations.Nullable
                             net.minecraft.resources.ResourceLocation prefabRef) {
        if (prefabRef == null) {
            removeESMount(ESMount.BODY);
        } else {
            addESMount(ESMount.body(prefabRef));
        }
    }

    /**
     * The client's half of the tick.
     *
     * <p>An autonomous copy computed its position itself this tick and is driven from the client
     * tick instead, so that reading the keys and simulating them happen in a fixed order. A
     * simulated copy did not compute anything, so all that is left is spending the visual offset and
     * stepping the rotation toward what was replicated.
     *
     * <p>Nothing here reads a movement mode any more: the mover is told its mode by its own
     * replicated state, which arrives as bytes addressed at the component rather than as a string on
     * this class.
     */
    private void clientMovementTick() {
        CharacterMovementComponent mover = movement();
        if (mover == null) {
            return;
        }
        mover.decayVisualOffset();
        if (mover.role() != MovementRole.AUTONOMOUS) {
            clientLerpStep();
        }
    }

    // ---- client-side smoothing ----

    /**
     * Hands a replicated position to the mover, which owns the smoothing.
     *
     * <p>Everything this used to do itself — the lerp target, the visual offset, the decision not to
     * take a position at all while this copy is autonomous — lives on {@link MovementComponent} now.
     * It is a movement concern: it exists because a mover's answer and the server's differ.
     *
     * <p>Falls through to vanilla when there is no mover, which snaps. That is the same rule as
     * everything else here — no mover, no movement — and scenery that the server never moves cannot
     * tell the difference.
     */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        CharacterMovementComponent mover = movement();
        if (mover != null) {
            // the mover decides, and refusing is one of its answers — vanilla gets no say either way
            mover.absorbReplicatedPosition(this, x, y, z, yRot, steps);
            return;
        }
        super.lerpTo(x, y, z, yRot, xRot, steps);
    }

    /**
     * One step of the interpolation. Public so it can be exercised without a client: the caller in
     * {@link #tick()} is behind an {@code isClientSide} guard, and a GameTest server never takes
     * that branch.
     */
    public void clientLerpStep() {
        CharacterMovementComponent mover = movement();
        if (mover != null) {
            mover.clientLerpStep(this);
        }
    }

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
        return ESEntityInstances.mover(this) instanceof CharacterMovementComponent character
                ? character : null;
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
            clientMovementTick();
            return;
        }
        applyPendingToTree();
    }




    // ---- role and correction ----

    /** Whose copy this is, as the mover sees it. */
    public MovementRole movementRole() {
        CharacterMovementComponent mover = movement();
        return mover == null ? MovementRole.unclaimed(level().isClientSide) : mover.role();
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

    /**
     * <b>Persistence is the same bytes as replication.</b>
     *
     * <p>One representation, three uses: sent when it changes, sent in full to a player who starts
     * tracking, and written here. What was stored instead was two {@code CompoundTag}s that only this
     * class knew the shape of — so saving a new kind of component state meant editing this class,
     * which is the whole problem the component-owned form exists to remove.
     *
     * <p>Restored on the tick after load rather than here: the trees are built by
     * {@link ESEntityInstances}, and a blob applied before there is anything to apply it to would
     * address slots that do not exist yet. {@link ESStateSync#restore} is idempotent and retried.
     */
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        savedState = tag.getCompound("state");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        ESEntityInstances.Handle handle = ESEntityInstances.handle(this);
        CompoundTag saved = handle == null ? new CompoundTag()
                : ESStateSync.capture(handle.replicating());
        if (!saved.isEmpty()) {
            tag.put("state", saved);
        }
    }

    /** What was loaded, until a tick has a tree to put it on. */
    private CompoundTag savedState = new CompoundTag();

    /** What a spawn asked for, until a tick has a tree to put it on. */
    @Nullable
    private String pendingBlueprint;

    /**
     * Puts what arrived before the tree existed onto the tree. Server side, from the tick.
     *
     * <p>Two things land in that gap and they are the same shape: a saved blob, and the blueprint a
     * spawn command asked for. Both are set on an entity whose prefab has not been instantiated yet
     * — the mount is a synced attachment, and the tree is built by the tick that follows — so both
     * wait here rather than being lost.
     */
    private void applyPendingToTree() {
        if (pendingBlueprint != null) {
            AnimationBlueprintComponent blueprint = ESEntityInstances.find(
                    this, AnimationBlueprintComponent.class);
            if (blueprint != null) {
                blueprint.setBlueprintRef(pendingBlueprint);
                pendingBlueprint = null;
            }
        }
        ESEntityInstances.Handle handle = ESEntityInstances.handle(this);
        if (!savedState.isEmpty() && handle != null
                && ESStateSync.restore(handle.replicating(), savedState)) {
            savedState = new CompoundTag();
        }
    }

    /**
     * Play this blueprint instead of the prefab's own.
     *
     * <p>Written onto the component the moment there is one — it is the component's state, and the
     * component is what replicates it. This used to write a tag on the entity that the client then
     * matched back to a component by name.
     */
    public void setBlueprintOverride(String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        AnimationBlueprintComponent blueprint = ESEntityInstances.find(
                this, AnimationBlueprintComponent.class);
        if (blueprint != null) {
            blueprint.setBlueprintRef(blueprintRef);
        } else {
            pendingBlueprint = blueprintRef;
        }
    }

    /** Which blueprint the body is playing, or empty. */
    public String blueprintOverride() {
        AnimationBlueprintComponent blueprint = ESEntityInstances.find(
                this, AnimationBlueprintComponent.class);
        if (blueprint != null && !blueprint.blueprintRef().isEmpty()) {
            return blueprint.blueprintRef();
        }
        return pendingBlueprint == null ? "" : pendingBlueprint;
    }

    /**
     * Sets a variable the animation graph reads by name — "is rolling", "charge".
     *
     * <p>Straight onto the blueprint component's context, which is what replicates it. Unlike the
     * blueprint reference there is nothing to defer to: by the time anything sets one of these the
     * entity has been in the world for at least a tick.
     *
     * @return false when this entity is not playing a graph, so a command can say so
     */
    public boolean setAnimVar(java.util.function.Consumer<AnimContext> edit) {
        AnimationBlueprintComponent blueprint = ESEntityInstances.find(
                this, AnimationBlueprintComponent.class);
        AnimContext context = blueprint == null ? null : blueprint.animContext();
        if (context == null) {
            return false;
        }
        edit.accept(context);
        return true;
    }
}
