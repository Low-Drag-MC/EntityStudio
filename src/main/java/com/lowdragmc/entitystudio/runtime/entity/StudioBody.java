package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Everything "a studio entity" is that is not a superclass, held by the entity rather than inherited.
 *
 * <p>A field, not a base class: {@link StudioEntity} is an {@code Entity} and {@link StudioLivingEntity} a
 * {@code LivingEntity}, and the second exists because of what its superclass brings. A common ancestor is impossible,
 * and the alternative is a second copy — and copies in this project have drifted apart silently before.
 *
 * <p>Almost everything a studio entity does is already entity-agnostic ({@link ESEntityRuntime}'s statics work on any
 * {@code Entity}; the mount plumbing is a mixin on {@code Entity}, its saved state an attachment, {@link MountStates}).
 * What is held here is what a spawn asks for before the tree exists, its blueprint, and the riding methods the two
 * classes override alike ({@link Rideable}).
 */
public final class StudioBody {

    private final Entity entity;

    /** The name of {@link #namedFor}, kept: a renderer asks for it at every body it draws, whether it shows or not. */
    @Nullable
    private Component typeName;

    @Nullable
    private ResourceLocation namedFor;

    /** What a spawn asked for, until a tick has a tree to put it on. */
    @Nullable
    private String pendingBlueprint;

    public StudioBody(Entity entity) {
        this.entity = entity;
    }

    /** The prefab this entity is, or null: the {@link ESMount#BODY} mount's. */
    @Nullable
    public ResourceLocation prefabRef() {
        ESMount body = IESEntity.of(entity).esMount(ESMount.BODY);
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
     * What this entity is called where nobody named it (a death message, {@code /kill}): its prefab, since its type says
     * only that it is one. The translation is {@code entity.<namespace>.<path>}, as for an entity type; without one,
     * the file's name in words. Null with no prefab: the type's name stands.
     */
    @Nullable
    public Component typeName() {
        ResourceLocation prefab = prefabRef();
        if (prefab == null) return null;
        if (!prefab.equals(namedFor)) {
            String path = prefab.getPath();
            typeName = Component.translatableWithFallback(
                    Util.makeDescriptionId("entity", prefab),
                    MemberDocs.words(path.substring(path.lastIndexOf('/') + 1)));
            namedFor = prefab;
        }
        return typeName;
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
     * Puts the blueprint a spawn asked for onto the tree, once there is one: it is asked for before the prefab is built
     * (the tree comes with the following tick), so it waits here. Server side, from the tick.
     */
    public void applyPendingBlueprint() {
        if (pendingBlueprint != null) {
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
            if (blueprint != null) {
                blueprint.setBlueprintRef(pendingBlueprint);
                pendingBlueprint = null;
            }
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

    // ---- vanilla's riding methods, answered by the prefab's Rideable; null or false for vanilla's own answer

    @Nullable
    public Boolean canAddPassenger(Entity passenger) {
        Rideable rideable = Rideable.of(entity);
        return rideable == null ? null : rideable.canAddPassenger(entity, passenger);
    }

    public void passengerAdded(Entity passenger) {
        Rideable rideable = Rideable.of(entity);
        if (rideable != null) {
            rideable.passengerAdded(entity, passenger);
        }
    }

    public void passengerRemoved(Entity passenger) {
        Rideable rideable = Rideable.of(entity);
        if (rideable != null) {
            rideable.passengerRemoved(entity, passenger);
        }
    }

    /** Vanilla asks it many times a tick, so a body nobody rides answers before its prefabs are looked through. */
    @Nullable
    public LivingEntity controllingPassenger() {
        if (entity.getPassengers().isEmpty()) {
            return null;
        }
        Rideable rideable = Rideable.of(entity);
        return rideable == null ? null : rideable.controllingPassenger(entity);
    }

    public boolean positionRider(Entity passenger, Entity.MoveFunction place) {
        Rideable rideable = Rideable.of(entity);
        return rideable != null && rideable.positionRider(entity, passenger, place);
    }

    public void passengerTurned(Entity passenger) {
        Rideable rideable = Rideable.of(entity);
        if (rideable != null) {
            rideable.passengerTurned(entity, passenger);
        }
    }

    @Nullable
    public Vec3 dismountLocation(LivingEntity passenger) {
        Rideable rideable = Rideable.of(entity);
        return rideable == null ? null : rideable.dismountLocation(entity, passenger);
    }

    public boolean savedWithPlayer() {
        Rideable rideable = Rideable.of(entity);
        return rideable == null || rideable.savedWithPlayer(entity);
    }

    public boolean ridersSit() {
        Rideable rideable = Rideable.of(entity);
        return rideable == null || rideable.ridersSit(entity);
    }
}
