package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.fx.FX;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Starting an effect on a tree, in one place for everything that starts one: an effect notify
 * ({@code PhotonFxNotifies}), a script's {@code Spawn FX} ({@link ClientFxPlayback}), the
 * {@link PhotonFxPlayerComponent}, and a paused preview replaying its effects ({@code PreviewFxScrub}).
 *
 * <p>They differ only in what they anchor to and who they say started it. The mechanism is shared — parse the id,
 * build a {@link PhotonFxExecutor} with the offset / rotation / scale in the anchor's frame, start it, register the
 * handle with the tree's {@link LivePhotonFx} so it can be found again and stopped when the tree goes — because a
 * copy could drop the registration (an effect nothing can stop) or the degrees→radians conversion and no test of the
 * others would notice.
 *
 * <p>Nothing here checks the side, and it must not: a caller with a level has already answered that, and answering
 * it twice is how the two drift. {@link #levelOf} is the question — a client's level, a preview's dummy level, or
 * none.
 */
public final class FxSpawns {

    private static final Vector3f NO_OFFSET = new Vector3f();
    private static final Vector3f NO_ROTATION = new Vector3f();
    private static final Vector3f AUTHORED_SCALE = new Vector3f(1f, 1f, 1f);

    private FxSpawns() {}

    /**
     * Where this tree's effects go: the host entity's level in a world, the level a placed tree stands in
     * ({@link PrefabInstance#isPlaced}), the level a preview bound to the tree in an editor
     * ({@link LivePhotonFx#bindLevel}), else none.
     *
     * <p>Asks {@link LivePhotonFx#existing}, not {@code of}, which creates the registry and hangs a listener on the
     * tree: this is called from both sides of a single-player game, and an integrated server's script must not write
     * the client's static map from the server thread. A preview that has a level has already created its registry by
     * binding the level.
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
        executor.setTree(tree);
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
