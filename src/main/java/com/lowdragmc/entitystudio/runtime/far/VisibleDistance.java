package com.lowdragmc.entitystudio.runtime.far;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.world.entity.Entity;

/** How far away an entity is seen as the roots of the prefabs on it say ({@link ESObject#visibleDistance()}). */
public final class VisibleDistance {

    private VisibleDistance() {}

    /** The furthest any prefab drawn on {@code entity} is seen, blocks; 0 when each leaves it to Minecraft. */
    public static float of(Entity entity) {
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        return trees == null ? 0f : furthest(entity, trees, true);
    }

    /** {@link #of} within what the server allows. */
    public static double allowed(Entity entity) {
        return Math.min(of(entity), ESServerConfig.farVisibilityLimit());
    }

    /** With those not drawn: one may be drawn again without a word to who asks this. */
    static float furthest(Entity entity, ESEntityRuntime trees) {
        return furthest(entity, trees, false);
    }

    private static float furthest(Entity entity, ESEntityRuntime trees, boolean drawnOnly) {
        ESMounts all = ESMounts.of(entity);
        List<ESMount> mounts = all.mounts();
        float furthest = 0f;
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            PrefabInstance tree = trees.instance(mount.id());
            if (tree != null && tree.root().isEnabled() && (!drawnOnly || all.draws(mount))) {
                furthest = Math.max(furthest, tree.root().visibleDistance());
            }
        }
        return furthest;
    }

    /**
     * Whether all {@code entity} shows is prefabs with a distance of their own.
     *
     * @param hasModel whether it has a model of its own, drawn unless a prefab takes its place
     */
    public static boolean isAllItShows(Entity entity, boolean hasModel) {
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        if (trees == null) {
            return false;
        }
        ESMounts all = ESMounts.of(entity);
        List<ESMount> mounts = all.mounts();
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            PrefabInstance tree = trees.instance(mount.id());
            if (tree == null || !tree.root().isEnabled() || !all.draws(mount)) {
                continue;
            }
            if (tree.root().visibleDistance() == 0f) {
                return false;
            }
            hasModel &= !all.hidesHostRender(mount);
        }
        return !hasModel;
    }
}
