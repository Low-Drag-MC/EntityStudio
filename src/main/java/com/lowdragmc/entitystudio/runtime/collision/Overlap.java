package com.lowdragmc.entitystudio.runtime.collision;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One overlap, from one side of it — what an overlap delegate and an overlap node are handed (doc 41 §6.1). Each
 * side is told with itself first: {@code volume}/{@code self} are the side being told,
 * {@code other}/{@code otherVolume} the thing it met.
 *
 * <ul>
 *   <li>Volume level, Unreal's {@code OnComponentBeginOverlap}: {@code volume} is set; {@code otherVolume} is the other
 *       volume, or null when what was met is an entity's body.</li>
 *   <li>Entity level, Unreal's {@code OnActorBeginOverlap}: {@code volume} and {@code otherVolume} are both null. Sent
 *       for the first pair between two entities and ended with the last, never between an entity and itself.</li>
 * </ul>
 *
 * @param self  the entity the told side belongs to; null only for a volume on a tree that rides no
 *              entity (an editor preview), which then hears volume-level overlaps and nothing else
 * @param other what it met — still handed over on an end whose cause was that entity leaving the
 *              world, so a count taken on the begin can be taken back
 */
public record Overlap(
        @Nullable ColliderComponent volume,
        @Nullable Entity self,
        Entity other,
        @Nullable ColliderComponent otherVolume) {

    /** Whether this is the entity-level event rather than one volume's. */
    public boolean entityLevel() {
        return volume == null;
    }
}
