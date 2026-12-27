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

    /** The furthest any prefab on {@code entity} is seen, blocks; 0 when each leaves it to Minecraft. */
    public static float of(Entity entity) {
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        return trees == null ? 0f : furthest(entity, trees);
    }

    /** {@link #of} within what the server allows. */
    public static double allowed(Entity entity) {
        return Math.min(of(entity), ESServerConfig.farVisibilityLimit());
    }

    static float furthest(Entity entity, ESEntityRuntime trees) {
        List<ESMount> mounts = ESMounts.of(entity).mounts();
        float furthest = 0f;
        for (int i = 0; i < mounts.size(); i++) {
            PrefabInstance tree = trees.instance(mounts.get(i).id());
            if (tree != null && tree.root().isEnabled()) {
                furthest = Math.max(furthest, tree.root().visibleDistance());
            }
        }
        return furthest;
    }

    /**
     * How far away anything of {@code entity} is seen when all it shows is prefabs with a distance of their own; 0 when
     * something it shows has none.
     *
     * @param hasModel whether it has a model of its own, drawn unless a prefab takes its place
     */
    public static float ofAllShown(Entity entity, boolean hasModel) {
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        if (trees == null) {
            return 0f;
        }
        ESMounts all = ESMounts.of(entity);
        List<ESMount> mounts = all.mounts();
        float furthest = 0f;
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            PrefabInstance tree = trees.instance(mount.id());
            if (tree == null || !tree.root().isEnabled() || !all.draws(mount)) {
                continue;
            }
            float distance = tree.root().visibleDistance();
            if (distance == 0f) {
                return 0f;
            }
            furthest = Math.max(furthest, distance);
            hasModel &= !all.hidesHostRender(mount);
        }
        return hasModel ? 0f : furthest;
    }
}
