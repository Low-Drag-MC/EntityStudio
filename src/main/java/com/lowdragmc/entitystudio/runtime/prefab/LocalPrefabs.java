package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.List;
import java.util.function.Consumer;

/**
 * <b>A prefab standing in the world by itself, on one side, with no entity under it</b> — what Unreal gets
 * from spawning an actor that does not replicate: a target actor, its reticle, a placement ghost.
 * (⚠️ Nothing to do with the package name of the ability code that first needed it.)
 *
 * <p>⚠️ An entity would have been the easy answer and the wrong one. An entity has an id the other side must
 * agree on, is saved, is pushed, is picked by the crosshair, shows in every mod's entity list, and is sent to
 * every player; none of that is what "a circle on the ground under my aim" is. So the tree is its level's
 * ({@link ESLevelRuntime}): ticked with the level on either side, framed and drawn on a client, and taken down
 * with the level if nothing took it down before.
 *
 * <p>Spawning is Unreal's deferred spawn: the tree is made, {@code beforeBeginPlay} sets what it was spawned
 * with, and then it is put into play ({@link PrefabInstance#beginPlay()}) — so its scripts' {@code Begin Play}
 * already sees those values, and it is listening before anything tells it anything.
 */
public final class LocalPrefabs {

    private LocalPrefabs() {
    }

    /** Puts a fresh copy of {@code prefab} into {@code level}; null for a prefab this side has not got. */
    @Nullable
    public static PrefabInstance spawn(Level level, ResourceLocation prefab, Vec3 position, Quaternionf rotation,
                                       @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        PrefabInstance instance = PrefabInstance.placedIn(level, position, rotation).instantiate(prefab);
        if (instance == null) {
            WarnOnce.warn("local-prefab-missing:" + level.isClientSide() + ":" + prefab,
                    "No prefab '{}' on this side, so nothing stands where it would", prefab);
            return null;
        }
        return start(level, instance, beforeBeginPlay);
    }

    /** Puts a tree built in code into {@code level} — a class with no prefab behind it. */
    public static PrefabInstance spawn(Level level, ESObject tree, Vec3 position, Quaternionf rotation,
                                       @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        return start(level, PrefabInstance.placedIn(level, position, rotation).adopt(tree), beforeBeginPlay);
    }

    private static PrefabInstance start(Level level, PrefabInstance instance,
                                        @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        ESLevelRuntime.of(level).addPlaced(instance);
        if (beforeBeginPlay != null) {
            beforeBeginPlay.accept(instance);
        }
        instance.beginPlay();
        return instance;
    }

    /**
     * Takes it out of the world and frees its tree; safe to call twice. One the server sent to its clients
     * ({@link ReplicatedPrefabs}) is taken down there too.
     */
    public static void destroy(@Nullable PrefabInstance instance) {
        if (instance == null || instance.isDestroyed()) {
            return;
        }
        Level level = instance.level();
        if (level != null) {
            ESLevelRuntime.removePlaced(level, instance);
        }
        ReplicatedPrefabs.destroyed(instance);
        instance.destroy();
    }

    /** What stands in {@code level} now — the live list, for the passes that visit each. */
    public static List<PrefabInstance> in(@Nullable Level level) {
        return level == null ? List.of() : ESLevelRuntime.placed(level);
    }
}
