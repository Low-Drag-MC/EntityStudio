package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * <b>Everything "a studio entity" is, that is not a superclass</b> — held by the entity rather than
 * inherited, because there are two of them and Java has one superclass.
 *
 * <h2>⚠️ Why this is a field and not a base class</h2>
 *
 * <p>{@link StudioEntity} is an {@code Entity} and {@link StudioLivingEntity} is a
 * {@code LivingEntity}, and the second one exists precisely <i>because</i> of what its superclass
 * brings — health, an attribute map, a {@code hurt()} that means something. So the shared part
 * cannot be a common ancestor, and the alternative is a second copy.
 *
 * <p>This project has been bitten by the second copy enough times to name them:
 * {@code ColliderGizmo} against {@code ColliderOutlines}, and the two montage renderers. Both drifted
 * and both drifted <b>silently</b>. Sixty lines held once is cheaper than sixty lines held twice.
 *
 * <p>⚠️ Almost everything a studio entity does is already entity-agnostic —
 * {@link ESEntityRuntime}'s statics work on any {@code Entity}, and the mount plumbing comes from a
 * mixin on {@code Entity} itself. What is actually <b>held</b> is the two things that arrive before
 * the tree exists, which is what this class is.
 */
public final class StudioBody {

    private final Entity entity;

    /** What was loaded, until a tick has a tree to put it on. */
    private CompoundTag savedState = new CompoundTag();

    /** What a spawn asked for, until a tick has a tree to put it on. */
    @Nullable
    private String pendingBlueprint;

    public StudioBody(Entity entity) {
        this.entity = entity;
    }

    /**
     * The prefab this entity <b>is</b>, or empty.
     *
     * <p><b>Derived from the {@link ESMount#BODY} mount, not a field.</b> There is one mechanism:
     * prefabs are attached to entities, and this is the one that <i>is</i> the entity.
     */
    @Nullable
    public ResourceLocation prefabRef() {
        ESMount body = IESEntity.of(entity).esMounts().stream()
                .filter(mount -> ESMount.BODY.equals(mount.id())).findFirst().orElse(null);
        return body == null ? null : body.prefab();
    }

    public void setPrefabRef(@Nullable ResourceLocation prefabRef) {
        if (prefabRef == null) {
            IESEntity.of(entity).removeESMount(ESMount.BODY);
        } else {
            IESEntity.of(entity).addESMount(ESMount.body(prefabRef));
        }
    }

    /**
     * The movement component describing this entity, or null while nothing attached to it has one.
     *
     * <p>Looked up rather than cached because the trees change — a mount can arrive, be repointed,
     * or go away — and a cache of this would be invalidated by all three, silently.
     */
    @Nullable
    public CharacterMovementComponent movement() {
        return ESEntityRuntime.mover(entity) instanceof CharacterMovementComponent character
                ? character : null;
    }

    /** Whose copy this is, as the mover sees it. */
    public MovementRole movementRole() {
        CharacterMovementComponent mover = movement();
        return mover == null ? MovementRole.unclaimed(entity.level().isClientSide) : mover.role();
    }

    /**
     * Puts what arrived before the tree existed onto the tree. Server side, from the tick.
     *
     * <p>Two things land in that gap and they are the same shape: a saved blob, and the blueprint a
     * spawn command asked for. Both are set on an entity whose prefab has not been instantiated yet
     * — the mount is a synced attachment, and the tree is built by the tick that follows — so both
     * wait here rather than being lost.
     */
    public void applyPendingToTree() {
        if (pendingBlueprint != null) {
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(
                    entity, AnimationBlueprintComponent.class);
            if (blueprint != null) {
                blueprint.setBlueprintRef(pendingBlueprint);
                pendingBlueprint = null;
            }
        }
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        if (!savedState.isEmpty() && handle != null
                && ESStateSync.restore(handle.replicating(), savedState)) {
            savedState = new CompoundTag();
        }
    }

    /**
     * <b>Persistence is the same bytes as replication.</b> One representation, three uses: sent when
     * it changes, sent in full to a player who starts tracking, and written here.
     *
     * <p>Restored on the tick after load rather than at read time: the trees are built by
     * {@link ESLevelRuntime}, and a blob applied before there is anything to apply it to would
     * address slots that do not exist yet. {@link ESStateSync#restore} is idempotent and retried.
     */
    public void read(CompoundTag tag) {
        savedState = tag.getCompound("state");
    }

    public void write(CompoundTag tag) {
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        CompoundTag saved = handle == null ? new CompoundTag()
                : ESStateSync.capture(handle.replicating());
        if (!saved.isEmpty()) {
            tag.put("state", saved);
        }
    }

    /**
     * Play this blueprint instead of the prefab's own.
     *
     * <p>Written onto the component the moment there is one — it is the component's state, and the
     * component is what replicates it.
     */
    public void setBlueprintOverride(String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(
                entity, AnimationBlueprintComponent.class);
        if (blueprint != null) {
            blueprint.setBlueprintRef(blueprintRef);
        } else {
            pendingBlueprint = blueprintRef;
        }
    }

    /** Which blueprint the body is playing, or empty. */
    public String blueprintOverride() {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(
                entity, AnimationBlueprintComponent.class);
        if (blueprint != null && !blueprint.blueprintRef().isEmpty()) {
            return blueprint.blueprintRef();
        }
        return pendingBlueprint == null ? "" : pendingBlueprint;
    }

    /**
     * Sets a variable the animation graph reads by name — "is rolling", "charge".
     *
     * @return false when this entity has no animation blueprint component, so a command can say so
     */
    public boolean setAnimVar(Consumer<AnimContext> edit) {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(
                entity, AnimationBlueprintComponent.class);
        if (blueprint == null) {
            return false;
        }
        edit.accept(blueprint.animContext());
        return true;
    }
}
