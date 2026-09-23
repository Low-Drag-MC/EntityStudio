package com.lowdragmc.entitystudio.runtime.collision;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One thing an overlap found</b> — Unreal's {@code FOverlapResult} (doc 41 §5.2).
 *
 * @param entity     the entity; null for a block
 * @param volume     its volume; null when the entity was found as its own box, or for a block
 * @param blockPos   the block; null otherwise
 * @param objectType the object channel of what was found
 * @param blocking   whether the two sides agreed on {@code BLOCK} rather than {@code OVERLAP}
 */
public record OverlapResult(@Nullable Entity entity, @Nullable ColliderComponent volume,
                            @Nullable BlockPos blockPos, String objectType, boolean blocking) {

    public boolean isBody() {
        return entity != null && volume == null;
    }

    public boolean isBlock() {
        return blockPos != null;
    }

    /**
     * The entities in a list of results, each once, in order — Unreal's {@code ...OverlapActors} answer,
     * where the list itself has a row per volume.
     */
    public static List<Entity> entities(List<OverlapResult> results) {
        List<Entity> out = new ArrayList<>(results.size());
        for (OverlapResult each : results) {
            if (each.entity() != null && !out.contains(each.entity())) {
                out.add(each.entity());
            }
        }
        return out;
    }
}
