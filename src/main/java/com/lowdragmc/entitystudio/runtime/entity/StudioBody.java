package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Everything "a studio entity" is that is not a superclass, held by the entity rather than inherited.
 *
 * <p>A field, not a base class: {@link StudioEntity} is an {@code Entity} and {@link StudioLivingEntity} a
 * {@code LivingEntity}, and the second exists because of what its superclass brings. A common ancestor is impossible,
 * and the alternative is a second copy — and copies in this project have drifted apart silently before.
 *
 * <p>Almost everything a studio entity does is already entity-agnostic ({@link ESEntityRuntime}'s statics work on any
 * {@code Entity}; the mount plumbing is a mixin on {@code Entity}). What is held here is what arrives before the tree
 * exists: saved state and a spawn's blueprint.
 */
public final class StudioBody {

    private final Entity entity;

    /**
     * What was loaded, by mount id, each until that mount's tree has it ({@link #applyPendingToTree}) and saved as it
     * was read till then.
     */
    private CompoundTag savedState = new CompoundTag();

    /** What a spawn asked for, until a tick has a tree to put it on. */
    @Nullable
    private String pendingBlueprint;

    public StudioBody(Entity entity) {
        this.entity = entity;
    }

    /** The prefab this entity is, or null: the {@link ESMount#BODY} mount's. */
    @Nullable
    public ResourceLocation prefabRef() {
        ESMount body = IESEntity.of(entity).esMounts().stream()
                .filter(mount -> ESMount.BODY.equals(mount.id()))
                .findFirst()
                .orElse(null);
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
     * The character mover describing this entity, or null. Looked up rather than cached: a mount can arrive, be
     * repointed or go away, and a cache would go stale silently.
     */
    @Nullable
    public CharacterMovementComponent movement() {
        return ESEntityRuntime.mover(entity) instanceof CharacterMovementComponent character ? character : null;
    }

    /** Whose copy this is, as the mover sees it. */
    public MovementRole movementRole() {
        CharacterMovementComponent mover = movement();
        return mover == null ? MovementRole.unclaimed(entity.level().isClientSide) : mover.role();
    }

    /**
     * Puts what arrived before the tree existed onto the tree. Server side, from the tick. Saved state and a spawn's
     * blueprint are both set before the prefab is built (the tree comes with the following tick), so both wait here.
     *
     * <p>Each mount's saved state goes on once, the first tick its tree is there: kept per mount, so a mount still
     * without one (its prefab missing) holds back only its own. What then finds no component of its kind (the prefab
     * re-authored since) is dropped, not tried again — again would be every tick, putting back what the game has
     * changed since.
     */
    public void applyPendingToTree() {
        if (pendingBlueprint != null) {
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
            if (blueprint != null) {
                blueprint.setBlueprintRef(pendingBlueprint);
                pendingBlueprint = null;
            }
        }
        if (savedState.isEmpty()) {
            return;
        }
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        if (handle == null) {
            return;
        }
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        for (String mountId : List.copyOf(savedState.getAllKeys())) {
            if (mounts == null || mounts.find(mountId) == null) {
                savedState.remove(mountId);
                continue;
            }
            List<ESComponent> slots = handle.slotsOf(mountId);
            if (slots != null) {
                ESStateSync.restore(slots, savedState.getCompound(mountId));
                savedState.remove(mountId);
            }
        }
    }

    /**
     * Reads the components' persisted state, saved with the same schema that replicates them (in named form, see
     * {@link ESStateSync#capture}), so a new kind of component state needs no edit to the entity classes.
     *
     * <p>Restored on a tick after load, not here: the trees are built by {@link ESLevelRuntime}, and applied now the
     * state would address slots that do not exist yet — and the components would get it before their first tick, which
     * they are not written for.
     */
    public void read(CompoundTag tag) {
        savedState = tag.getCompound("state").copy();
    }

    /**
     * The components' state, by mount; for a mount whose tree does not have what was read yet, that instead. A body
     * never ticked — in a frozen world, or a chunk loaded but not ticking — would otherwise save its prefab's defaults,
     * or nothing.
     */
    public void write(CompoundTag tag) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null) {
            return;
        }
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        CompoundTag saved = new CompoundTag();
        for (ESMount mount : mounts.mounts()) {
            CompoundTag state;
            if (savedState.contains(mount.id(), Tag.TAG_COMPOUND)) {
                state = savedState.getCompound(mount.id()).copy();
            } else {
                List<ESComponent> slots = handle == null ? null : handle.slotsOf(mount.id());
                state = slots == null ? new CompoundTag() : ESStateSync.capture(slots);
            }
            if (!state.isEmpty()) {
                saved.put(mount.id(), state);
            }
        }
        if (!saved.isEmpty()) {
            tag.put("state", saved);
        }
    }

    /**
     * Play this blueprint instead of the prefab's own: written onto the component the moment there is one (it is the
     * component's state, and the component replicates it), held until then.
     */
    public void setBlueprintOverride(String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
        if (blueprint != null) {
            blueprint.setBlueprintRef(blueprintRef);
        } else {
            pendingBlueprint = blueprintRef;
        }
    }

    /** Which blueprint the body is playing, or empty. */
    public String blueprintOverride() {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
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
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
        if (blueprint == null) {
            return false;
        }
        edit.accept(blueprint.animContext());
        return true;
    }
}
