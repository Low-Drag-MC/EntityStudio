package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** Where a move window's settings go: the mover that drives the body a montage plays on. */
final class MoveWindowHosts {

    private MoveWindowHosts() {
    }

    /**
     * The <b>driving</b> mover of the entity {@code host}'s tree hangs on, or null — a preview, which has no entity, or
     * a body nothing moves. The driving one, as a montage's travel is queued on: a mover on a second prefab the entity
     * wears only observes, and a lock taken there would hold back nothing.
     */
    @Nullable
    static MovementComponent moverOf(@Nullable Object host) {
        Entity entity = host instanceof Entity e ? e : null;
        if (entity == null && host instanceof ESObject object) {
            PrefabInstance tree = object.tree();
            entity = tree == null ? null : tree.host();
        }
        return entity == null ? null : ESEntityRuntime.drivingMover(entity);
    }
}
