package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a side that draws offers scripts about FX: spawning one, finding the ones a body is playing, stopping them
 * all. Installed by the client ({@link FxPlaybacks#install}); absent on a dedicated server, where
 * {@link FxPlaybacks#current()} is null and every FX node does nothing.
 *
 * <p>An interface in common code because the nodes must be: a script graph is one asset that runs on the server and
 * every client, so its nodes must load everywhere. The client's implementation is {@code ClientFxPlayback}, over
 * {@code LivePhotonFx}.
 *
 * <p>How an effect ends once its body is gone is the handle's ({@link FxHandle#setForcedDeath}).
 */
public interface FxPlayback {

    /**
     * Plays {@code fx} at an object of a tree — it follows the object while {@code attached}.
     * Null when the FX does not exist or the tree has no level to play into.
     */
    @Nullable
    FxHandle spawnAt(
            ESObject object,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag);

    /**
     * Plays {@code fx} at a bone of the body an animated object belongs to — the pose's bone by
     * name, the body when it has none. Null as above.
     */
    @Nullable
    FxHandle spawnAtBone(
            ESObject body,
            String bone,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag);

    /**
     * Plays {@code fx} just above the body a tree is, upright, and larger over a wider body — it follows the body while
     * {@code attached}, and is not shown while the body is invisible. Null as above.
     */
    @Nullable
    FxHandle spawnAbove(
            PrefabInstance tree,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag);

    /**
     * Plays {@code fx} at the feet of the body a tree is, upright and facing where it faces, and larger for a larger
     * body — for one that goes round it or before it. It follows the body while {@code attached}, and is not shown while
     * the body is invisible. Null as above.
     */
    @Nullable
    FxHandle spawnAround(
            PrefabInstance tree,
            String fx,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag);

    /**
     * Plays {@code fx} at a place in the tree's world — Unreal's {@code SpawnSystemAtLocation}: it stays there.
     * {@code normal} turns the FX's up out of a surface; zero leaves it upright. Null as above.
     */
    @Nullable
    FxHandle spawnAtLocation(
            PrefabInstance tree,
            String fx,
            Vec3 position,
            Vector3f normal,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            String tag);

    /** The effects a notify with this label started on the tree and still playing. */
    List<FxHandle> ofNotify(PrefabInstance tree, String label);

    /** The effects a script started under this tag on the tree and still playing. */
    List<FxHandle> ofTag(PrefabInstance tree, String tag);

    /** Whether an effect started on the tree still plays, one let go of and draining too. */
    default boolean isPlaying(PrefabInstance tree) {
        return false;
    }

    /** Stops every effect on the tree. */
    void stopAll(PrefabInstance tree, boolean force);
}
