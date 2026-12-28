package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Puts a prefab into the level on a body of its own — Unreal's {@code SpawnActor} with its deferred finish
 * ({@code BeginDeferredActorSpawnFromClass} / {@code FinishSpawningActor}): a {@link StudioEntity} whose body is the
 * prefab, placed and turned as told, with what it was spawned with set on its tree before its scripts' Begin Play.
 *
 * <p>A body because a body is what Minecraft tracks: sent to every player near it now or later, taken back when it
 * goes, moved for them when it moves, and its components' state and calls go the way every body's do. It stays light
 * by what it leaves out: no box but what its prefab's body shape gives, and not saved unless asked ({@link Options}). A
 * tree put in a level with no body at all ({@code LocalPrefabs}) is for what only one machine ever sees.
 */
public final class StudioEntities {

    private StudioEntities() {}

    /**
     * How it is spawned.
     *
     * @param serverOnly told to no player — Unreal's actor that does not replicate ({@code bReplicates = false}); its
     *                   prefab still runs on the server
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
     * Spawns {@code prefab} at {@code position}, its root turned by {@code rotation} in the level as a tree put there by
     * itself is (zero faces north, doc 84), and runs {@code beforeBeginPlay} on its tree before anything of it has
     * ticked. A position among a ship's blocks puts it on the ship there, turned as the ship is.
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
        Quaternionf own = Orientation.asBody(rotation, new Quaternionf());
        float heading = heading(own);
        // Orientation.toQuaternion: a body's yaw is a turn of −yaw about up; what the rotation has beyond that is
        // its tilt, which the body holds for itself (StudioEntity.esLocalOrientation)
        body.moveTo(position.x, position.y, position.z, (float) -Math.toDegrees(heading), 0f);
        body.setTilt(new Quaternionf().rotationY(-heading).mul(own));
        Ship ship = Ships.holding(level, position);
        if (ship != null) {
            body.cargo().put(ship, position, new Quaterniond(own));
        }
        body.setServerOnly(options.serverOnly());
        body.setSaved(options.saved());
        return finish(level, body, prefab, beforeBeginPlay) ? body : null;
    }

    /**
     * {@link #spawn}, on a body that is alive ({@link StudioLivingEntity}): health, a {@code hurt()} that kills it, an
     * attribute map for an ability system to bridge to. It stands upright: it takes the rotation's heading as its yaw,
     * body and head, and nothing of a tilt, as a living body turns by its yaw alone and leans by its mover.
     *
     * @return the body, or null for a prefab this server has not got — nothing is left standing then
     */
    @Nullable
    public static StudioLivingEntity spawnLiving(
            ServerLevel level,
            ResourceLocation prefab,
            Vec3 position,
            Quaternionf rotation,
            Options options,
            @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        StudioLivingEntity body = ESEntities.STUDIO_LIVING.get().create(level);
        if (body == null) {
            return null;
        }
        Quaternionf own = Orientation.asBody(rotation, new Quaternionf());
        Ship ship = Ships.holding(level, position);
        if (ship != null) {
            // among a ship's blocks: where that is, and turned as the ship is
            position = Ships.toWorld(ship.pose(), position);
            own.premul(new Quaternionf(ship.pose().rotation(new Quaterniond())));
        }
        float yaw = (float) -Math.toDegrees(heading(own));
        body.moveTo(position.x, position.y, position.z, yaw, 0f);
        // its body and head that way too, as vanilla's own spawning does (EntityType.create)
        body.setYBodyRot(yaw);
        body.setYHeadRot(yaw);
        body.setServerOnly(options.serverOnly());
        body.setSaved(options.saved());
        return finish(level, body, prefab, beforeBeginPlay) ? body : null;
    }

    /** Puts a made body in the level, its prefab on it and into play; false, and the body gone, when it did not build. */
    private static boolean finish(
            ServerLevel level,
            StudioBodied body,
            ResourceLocation prefab,
            @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        Entity self = body.esSelf();
        level.addFreshEntity(self);
        // after it is in the level: the prefab is a mount, a synced attachment, and one set on a body in no level yet
        // reaches nobody
        body.setPrefabRef(prefab);
        ESLevelRuntime.buildNow(self);
        PrefabInstance tree = ESEntityRuntime.instance(self, ESMount.BODY);
        if (tree == null) {
            self.discard();
            return false;
        }
        if (beforeBeginPlay != null) {
            beforeBeginPlay.accept(tree);
        }
        // into play before the spawn returns, as Unreal's PostActorConstruction dispatches BeginPlay. A client's copy
        // begins in its first tick once it has arrived, before any of it ticks — and before the state the server sent
        // with it is applied, which comes after that tick (ESEntityTicker); Unreal's begins after its initial
        // properties
        tree.beginPlay();
        return true;
    }

    /**
     * The turn about up that a body's own rotation (+Z ahead) faces along — measured off where it sends the forward
     * axis, or, for a rotation that points that axis straight up or down, where it sends the right one.
     */
    public static float heading(Quaternionf rotation) {
        Vector3f ahead = rotation.transform(new Vector3f(0f, 0f, 1f));
        if (ahead.x * ahead.x + ahead.z * ahead.z > 1e-6f) {
            return (float) Math.atan2(ahead.x, ahead.z);
        }
        Vector3f right = rotation.transform(new Vector3f(1f, 0f, 0f));
        return (float) Math.atan2(-right.z, right.x);
    }
}
