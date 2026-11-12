package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.fx.FX;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Starting an effect on a tree</b> — the one body of it, for the three things that start one:
 * an effect notify ({@code EffectNotifies}), a script's {@code Spawn FX}
 * ({@link ClientFxPlayback}) and the {@link PhotonFxPlayerComponent}.
 *
 * <p>They differ only in what they anchor to and who they say started it; what they share is the
 * whole of the mechanism — parse the id, build an {@link PhotonFxExecutor}, give it the
 * offset/rotation/scale in the anchor's frame, start it, and hand the handle to the tree's
 * {@link LivePhotonFx} so it can be found again and stopped when the tree goes. Written out three
 * times, one copy could drop the registration (an effect nothing can stop) or the degrees→radians
 * conversion (an effect turned by 57 times what the author typed) and no test of the other two
 * would notice.
 *
 * <p>⚠️ <b>Nothing here checks the side</b>, and it must not: by the time a caller has a level it
 * has already answered that question, and answering it twice in two places is how the two drift.
 * {@link #levelOf} is the question — a client's level, a preview's dummy level, or none.
 */
public final class FxSpawns {

    private static final Vector3f NO_OFFSET = new Vector3f();
    private static final Vector3f NO_ROTATION = new Vector3f();
    private static final Vector3f AUTHORED_SCALE = new Vector3f(1f, 1f, 1f);

    private FxSpawns() {}

    /**
     * <b>Where this tree's effects go</b>: the host entity's level in a world, the level a placed
     * tree stands in ({@link PrefabInstance#isPlaced}), the level a preview bound to the tree in an
     * editor ({@link LivePhotonFx#bindLevel}), else none.
     *
     * <p>⚠️ Asks {@link LivePhotonFx#existing} and not {@code of}: {@code of} <i>creates</i> the
     * registry and hangs a listener on the tree, and this is called from both sides of a
     * single-player game — an integrated server's script must not write the client's static map
     * from the server thread. A preview that has a level has already created its registry, because
     * binding the level is how it said so.
     */
    @Nullable
    public static Level levelOf(PrefabInstance tree) {
        Level level = tree.level();
        if (level != null) {
            return level;
        }
        LivePhotonFx effects = LivePhotonFx.existing(tree);
        return effects == null ? null : effects.previewLevel();
    }

    /**
     * Plays {@code fx} at {@code anchor} in {@code level}, registered with {@code tree} under
     * {@code source}. Null when the id names no {@code .fx} this client can load.
     *
     * @param attached         follow the anchor after spawning, or stay where it spawned
     * @param offset           in the anchor's frame
     * @param rotationDegrees  Euler XYZ, composed onto the anchor's rotation
     * @param tree             the body to register the handle with; null registers nowhere, and the
     *                         effect is then owned by nobody and plays itself out
     */
    @Nullable
    public static PhotonFxInstance spawn(
            Level level,
            String fx,
            FxAnchor anchor,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            PhotonFxSource source,
            @Nullable PrefabInstance tree) {
        return spawn(level, fx, anchor, attached, offset, rotationDegrees, scale, source, tree, 0L);
    }

    /**
     * The same, starting from a fixed random seed — {@code 0} for the level's own, which is what a
     * world always wants. See {@link PhotonFxExecutor#setRandomSeed}.
     */
    @Nullable
    public static PhotonFxInstance spawn(
            Level level,
            String fx,
            FxAnchor anchor,
            boolean attached,
            Vector3f offset,
            Vector3f rotationDegrees,
            Vector3f scale,
            PhotonFxSource source,
            @Nullable PrefabInstance tree,
            long seed) {
        FX effect = FxPickers.fxOf(fx);
        if (effect == null) {
            return null;
        }
        PhotonFxExecutor executor = new PhotonFxExecutor(effect, level, anchor, attached);
        if (seed != 0L) {
            executor.setRandomSeed(seed);
        }
        executor.setOffset(new Vector3f(offset));
        executor.setRotation(new Quaternionf()
                .rotationXYZ(
                        (float) Math.toRadians(rotationDegrees.x), (float) Math.toRadians(rotationDegrees.y), (float)
                                Math.toRadians(rotationDegrees.z)));
        executor.setScale(new Vector3f(scale));
        PhotonFxInstance instance = new PhotonFxInstance(executor, source);
        executor.start();
        if (tree != null) {
            LivePhotonFx.of(tree).register(instance);
        }
        return instance;
    }

    /** {@link #spawn} at the anchor itself: no offset, no added rotation, the author's own scale. */
    @Nullable
    public static PhotonFxInstance spawn(
            Level level,
            String fx,
            FxAnchor anchor,
            boolean attached,
            PhotonFxSource source,
            @Nullable PrefabInstance tree) {
        return spawn(level, fx, anchor, attached, NO_OFFSET, NO_ROTATION, AUTHORED_SCALE, source, tree);
    }
}
