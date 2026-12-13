package com.lowdragmc.entitystudio.core.warp;

import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Where an entity, or a bone of it, is right now — what a following {@link WarpTarget} and a
 * condition measured against another entity ask the world. The runtime answers from the level;
 * {@code core} only knows the id.
 */
@FunctionalInterface
public interface EntityLocator {

    /** Answers nothing: every following target stays where it was. */
    EntityLocator NONE = (entityId, bone, out) -> false;

    /**
     * @param bone the bone wanted, or empty for the entity's own position
     * @param out  {@code [x, y, z, yaw]}: world blocks (doubles, see {@link WarpTarget}) and body yaw degrees
     * @return false when the entity is not there (nothing written)
     */
    boolean locate(int entityId, String bone, double[] out);

    /**
     * The same, at an object of the entity's mount when {@code object} names one ({@link WarpTarget#object}): its place
     * and its facing; false when the entity has no such object here. A locator that knows no prefabs answers for the
     * bone.
     */
    default boolean locate(int entityId, String bone, String mount, @Nullable UUID object, double[] out) {
        return locate(entityId, bone, out);
    }
}
