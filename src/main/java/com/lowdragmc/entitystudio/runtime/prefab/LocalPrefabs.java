package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * <b>A prefab standing in the world by itself, on one side, with no entity under it</b> — what Unreal gets
 * from spawning an actor on the one machine that will ever see it: a client's reticle, a placement ghost, a
 * target actor where it is aimed. The tree is its level's ({@link ESLevelRuntime}): ticked with the level on
 * either side, framed and drawn on a client, and taken down with the level if nothing took it down before.
 *
 * <p>⚠️ <b>Nobody else ever hears of it</b>: no player is told, nothing of it is sent. What a server puts in the
 * level for the players to see stands on a body of its own ({@code StudioEntities}), which Minecraft already
 * tracks, sends to whoever comes near and takes back — a tree here once did that by hand and missed everyone
 * who came near later. It is nobody's copy, so it is its own authority wherever it is, as an actor Unreal
 * spawns is ({@code ScriptContext.role()}).
 *
 * <p>Spawning is Unreal's deferred spawn: the tree is made, {@code beforeBeginPlay} sets what it was spawned
 * with, and then it is put into play ({@link PrefabInstance#beginPlay()}) — so its scripts' {@code Begin Play}
 * already sees those values, and it is listening before anything tells it anything.
 */
public final class LocalPrefabs {

    private LocalPrefabs() {}

    /** Puts a fresh copy of {@code prefab} into {@code level}; null for a prefab this side has not got. */
    @Nullable
    public static PrefabInstance spawn(
            Level level,
            ResourceLocation prefab,
            Vec3 position,
            Quaternionf rotation,
            @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        PrefabInstance instance =
                PrefabInstance.placedIn(level, position, rotation).instantiate(prefab);
        if (instance == null) {
            WarnOnce.warn(
                    "local-prefab-missing:" + level.isClientSide() + ":" + prefab,
                    "No prefab '{}' on this side, so nothing stands where it would",
                    prefab);
            return null;
        }
        return start(level, instance, beforeBeginPlay);
    }

    /** Puts a tree built in code into {@code level} — a class with no prefab behind it. */
    public static PrefabInstance spawn(
            Level level,
            ESObject tree,
            Vec3 position,
            Quaternionf rotation,
            @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        return start(level, PrefabInstance.placedIn(level, position, rotation).adopt(tree), beforeBeginPlay);
    }

    private static PrefabInstance start(
            Level level, PrefabInstance instance, @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        ESLevelRuntime.of(level).addPlaced(instance);
        if (beforeBeginPlay != null) {
            beforeBeginPlay.accept(instance);
        }
        instance.beginPlay();
        return instance;
    }

    /** Takes it out of the world and frees its tree; safe to call twice. */
    public static void destroy(@Nullable PrefabInstance instance) {
        if (instance == null || instance.isDestroyed()) {
            return;
        }
        Level level = instance.level();
        if (level != null) {
            ESLevelRuntime.removePlaced(level, instance);
        }
        instance.destroy();
    }

    /** What stands in {@code level} now — the live list, for the passes that visit each. */
    public static List<PrefabInstance> in(@Nullable Level level) {
        return level == null ? List.of() : ESLevelRuntime.placed(level);
    }
}
