package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the motion warping component a thing belongs to — the same three "looking out" rules
 * {@code AbilitySystems.of} follows (README §3.0): up this object's tree, across the entity's
 * mounts, then anywhere below the root. Unreal reaches it with
 * {@code GetComponentByClass<UMotionWarpingComponent>()} on the actor; a prefab tree needs the
 * walk.
 */
public final class MotionWarpings {

    private MotionWarpings() {
    }

    @Nullable
    public static MotionWarpingComponent of(@Nullable Object host) {
        if (host instanceof ESTarget target) {
            host = target.targetObject();
        }
        if (host instanceof Entity entity) {
            return of(entity);
        }
        if (!(host instanceof ESObject object)) {
            return null;
        }
        MotionWarpingComponent found = object.getComponentInParent(MotionWarpingComponent.class);
        if (found != null) {
            return found;
        }
        PrefabInstance tree = object.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        if (entity != null) {
            found = entity.find(MotionWarpingComponent.class);
            if (found != null) {
                return found;
            }
        }
        return object.root().getComponentInChildren(MotionWarpingComponent.class);
    }

    @Nullable
    public static MotionWarpingComponent of(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        return runtime == null ? null : runtime.find(MotionWarpingComponent.class);
    }
}
