package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * <b>A prefab standing in the world on this client alone, with no entity under it</b> — what Unreal gets
 * from spawning an actor that does not replicate: a reticle, a placement ghost, a marker only the player
 * aiming needs to see.
 *
 * <p>⚠️ An entity would have been the easy answer and the wrong one. An entity has an id the server did
 * not give it, is saved, is pushed, is picked by the crosshair, shows in every mod's entity list, and
 * belongs to a level's tick that a client-made one does not survive; none of that is what "a circle on the
 * ground under my aim" is. So the tree is ticked, drawn and destroyed here, by the client
 * ({@link #install}); on a server, where nothing is drawn, there are none.
 */
public final class LocalPrefabs {

    /** One prefab standing in the world: its tree, where it stands, and taking it down. */
    public interface LocalPrefab {
        PrefabInstance instance();

        Vec3 position();

        Quaternionf rotation();

        void setTransform(Vec3 position, Quaternionf rotation);

        /** Takes it out of the world and frees its tree; safe to call twice. */
        void destroy();

        boolean isDestroyed();
    }

    /** What the client supplies. */
    @FunctionalInterface
    public interface Backend {
        @Nullable
        LocalPrefab spawn(Level level, ResourceLocation prefab, Vec3 position, Quaternionf rotation);
    }

    @Nullable
    private static volatile Backend backend;

    private LocalPrefabs() {
    }

    public static void install(Backend installed) {
        backend = installed;
    }

    /**
     * Puts {@code prefab} into {@code level} on this client, or answers null — on a server, with no client
     * installed, or for a prefab this client has not got.
     */
    @Nullable
    public static LocalPrefab spawn(Level level, ResourceLocation prefab, Vec3 position, Quaternionf rotation) {
        Backend installed = backend;
        return installed == null || level == null || !level.isClientSide() ? null
                : installed.spawn(level, prefab, position, rotation);
    }
}
