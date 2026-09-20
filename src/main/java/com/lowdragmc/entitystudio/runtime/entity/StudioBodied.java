package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * <b>An entity that <i>is</i> a studio prefab</b> — the public face of {@link StudioBody}, so that a
 * caller can hold one without knowing whether it is alive (doc 33 §22).
 *
 * <p>{@link StudioEntity} and {@link StudioLivingEntity} both delegate every method here to their
 * own {@code StudioBody}. The body is a field rather than a base class because Java has one
 * superclass and the second type exists precisely for what <i>its</i> superclass brings; this
 * interface is the other half of that decision — without it every caller that does not care about
 * the difference would have to branch on the class, and those branches are the second copy arriving
 * by a different door.
 *
 * <p>⚠️ This is <b>not</b> "anything with a prefab on it". Any entity at all can carry mounts, and
 * that is {@link IESEntity}. This is the narrower thing: an entity the studio spawned, whose body is
 * the prefab.
 */
public interface StudioBodied extends IESEntity {

    /** The prefab this entity <b>is</b>, or null. */
    @Nullable
    ResourceLocation prefabRef();

    void setPrefabRef(@Nullable ResourceLocation prefabRef);

    /** The mover describing this entity, or null while nothing attached to it has one. */
    @Nullable
    CharacterMovementComponent movement();

    /** Whose copy this is, as the mover sees it. */
    MovementRole movementRole();

    /** Play this blueprint instead of the prefab's own. */
    void setBlueprintOverride(String blueprintRef);

    /** Which blueprint the body is playing, or empty. */
    String blueprintOverride();

    /** @return false when this entity has no animation blueprint component, so a command can say so */
    boolean setAnimVar(Consumer<AnimContext> edit);
}
