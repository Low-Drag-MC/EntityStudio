package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An entity that is a studio prefab — the public face of {@link StudioBody}, so a caller can hold one without knowing
 * whether it is alive (doc 33 §22). {@link StudioEntity} and {@link StudioLivingEntity} delegate every method here to
 * their own {@code StudioBody}; without this interface every caller that does not care would branch on the class.
 *
 * <p>Not "anything with a prefab on it": any entity can carry mounts ({@link IESEntity}). This is the narrower thing,
 * an entity the studio spawned, whose body is the prefab.
 */
public interface StudioBodied extends IESEntity {

    /** The prefab this entity is, or null. */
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
