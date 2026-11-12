package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Putting a prefab into the level, on a body of its own</b> — Unreal's {@code SpawnActor} with its deferred
 * finish ({@code BeginDeferredActorSpawnFromClass} / {@code FinishSpawningActor}, {@code GameplayStatics.cpp:856,
 * :891}): a {@link StudioEntity} whose body is the prefab, standing where it is told and turned as it is told,
 * with what it was spawned with set on its tree before its first tick — which is where its scripts'
 * {@code Begin Play} runs.
 *
 * <p>A body because a body is what Minecraft tracks: it is sent to every player near it and to one who comes
 * near later, taken back when it goes, moved for them when it moves, and its components' state and calls go the
 * way every body's do. What keeps it light is what it leaves out — no box but what its prefab's body shape gives
 * it, and not saved unless asked ({@link Options}). A tree put in a level with no body at all
 * ({@code LocalPrefabs}) is for what only one machine ever sees.
 */
public final class StudioEntities {

    private StudioEntities() {}

    /**
     * How it is spawned.
     *
     * @param serverOnly told to no player — Unreal's actor that does not replicate ({@code bReplicates = false},
     *                   {@code Actor.cpp:289}); its prefab still runs on the server
     * @param saved      written with its chunk, and back when the world loads — a thing a script puts up for a
     *                   moment is not
     */
    public record Options(boolean serverOnly, boolean saved) {

        /** Seen by the players near it, gone with the session. */
        public static final Options DEFAULT = new Options(false, false);

        public Options withServerOnly(boolean serverOnly) {
            return new Options(serverOnly, saved);
        }

        public Options withSaved(boolean saved) {
            return new Options(serverOnly, saved);
        }
    }

    /**
     * Spawns {@code prefab} at {@code position}, turned by {@code rotation} (level space, as a tree put in the level
     * by itself is turned), and runs {@code beforeBeginPlay} on its tree before anything of it has ticked.
     *
     * @return the body, or null for a prefab this server has not got — nothing is left standing then
     */
    @Nullable
    public static StudioEntity spawn(
            ServerLevel level,
            ResourceLocation prefab,
            Vec3 position,
            Quaternionf rotation,
            Options options,
            @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(level);
        if (body == null) {
            return null;
        }
        float heading = heading(rotation);
        // Orientation.toQuaternion: a body's yaw is a turn of −yaw about up; what the rotation has beyond that is
        // its tilt, which the body holds for itself (StudioEntity.esLocalOrientation)
        body.moveTo(position.x, position.y, position.z, (float) -Math.toDegrees(heading), 0f);
        body.setTilt(new Quaternionf().rotationY(-heading).mul(rotation));
        body.setServerOnly(options.serverOnly());
        body.setSaved(options.saved());
        level.addFreshEntity(body);
        // after it is in the level: the prefab is a mount, a synced attachment, and one set on a body that is in
        // no level yet reaches nobody (see /es spawn)
        body.setPrefabRef(prefab);
        ESLevelRuntime.buildNow(body);
        PrefabInstance tree = ESEntityRuntime.instance(body, ESMount.BODY);
        if (tree == null) {
            body.discard();
            return null;
        }
        if (beforeBeginPlay != null) {
            beforeBeginPlay.accept(tree);
        }
        // and into play, before the spawn returns — Unreal's PostActorConstruction dispatches BeginPlay there
        // (Actor.cpp:4529). A client's copy begins on its first tick, once it has arrived, as Unreal's does after
        // its initial properties (:4699)
        tree.beginPlay();
        return body;
    }

    /**
     * The turn about up that {@code rotation} faces along — measured off where it sends the forward axis, or, for
     * a rotation that points that axis straight up or down, where it sends the right one.
     */
    static float heading(Quaternionf rotation) {
        Vector3f ahead = rotation.transform(new Vector3f(0f, 0f, 1f));
        if (ahead.x * ahead.x + ahead.z * ahead.z > 1e-6f) {
            return (float) Math.atan2(ahead.x, ahead.z);
        }
        Vector3f right = rotation.transform(new Vector3f(1f, 0f, 0f));
        return (float) Math.atan2(-right.z, right.x);
    }
}
