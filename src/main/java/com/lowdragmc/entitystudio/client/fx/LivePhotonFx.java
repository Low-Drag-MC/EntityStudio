package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The effects alive on one prefab tree</b>, by who started them.
 *
 * <p>The answer to "what is playing on this body": a notify's effect found again by its notify's
 * name, a component's by the component, everything stopped when the tree goes. Unreal gets this
 * from the actor's component tree, where a spawned particle component is an attached child; a
 * Photon runtime is not in any tree — it is held by its own particles inside the particle engine
 * — so this is the list that stands in for that.
 *
 * <p><b>Who owns what.</b> The particle engine owns the particles and ticks them. A
 * {@link PhotonFxInstance} is a handle and owns nothing. This registry owns the handles of one tree:
 * it drops a handle whose runtime has ended whenever it is next asked anything, and stops every
 * effect when the tree is destroyed ({@link PrefabInstance#onDestroyed}). Nothing here runs per
 * frame on its own account.
 *
 * <p>Client only, one per tree. <b>{@link PrefabInstance#destroy()} is what releases it</b> — the
 * listener registered below stops every effect and drops the entry. It used to be said here that
 * the map was weak and a tree dropped without {@code destroy()} took its list with it; that was
 * false, and quietly so. The value reaches the key: an entry holds an {@link PhotonFxInstance}, which
 * holds its {@link PhotonFxExecutor}, which holds its {@link FxAnchor}, which holds the
 * {@code ESObject} whose {@code tree()} is the key. A weak map cannot collect a key its own value
 * points at, so nothing was ever released that way. The map is plain now and says what it does.
 */
public final class LivePhotonFx {

    private static final Map<PrefabInstance, LivePhotonFx> BY_TREE = new IdentityHashMap<>();

    private final List<PhotonFxInstance> live = new ArrayList<>();
    /** The level an editor preview plays this tree's effects into; null for a tree that rides an entity. */
    @Nullable
    private net.minecraft.world.level.Level previewLevel;

    private LivePhotonFx() {}

    /**
     * The level a preview draws this tree in — a {@code TrackedDummyWorld} carrying a Photon
     * particle manager ({@code PreviewPhotonFx.attach}). A tree that rides an entity has the
     * entity's level and needs none; a preview's tree rides nothing, and whoever built the
     * preview says here where its effects go.
     */
    public void bindLevel(@Nullable net.minecraft.world.level.Level level) {
        previewLevel = level;
    }

    @Nullable
    public net.minecraft.world.level.Level previewLevel() {
        return previewLevel;
    }

    /**
     * The registry of {@code tree}, made on first use — and, on that first use, the release: the
     * tree's own end stops every effect registered here and forgets this registry. Nothing else
     * removes an entry, so anything that only wants to <i>look</i> asks {@link #existing}.
     */
    public static LivePhotonFx of(PrefabInstance tree) {
        LivePhotonFx found = BY_TREE.get(tree);
        if (found == null) {
            found = new LivePhotonFx();
            BY_TREE.put(tree, found);
            LivePhotonFx registered = found;
            tree.onDestroyed(() -> {
                registered.stopAll(true);
                BY_TREE.remove(tree);
            });
        }
        return found;
    }

    /** The registry of {@code tree} if anything ever registered there; null otherwise. */
    @Nullable
    public static LivePhotonFx existing(PrefabInstance tree) {
        return BY_TREE.get(tree);
    }

    /** Keeps {@code instance} until it dies; returns it for chaining. */
    public PhotonFxInstance register(PhotonFxInstance instance) {
        prune();
        live.add(instance);
        return instance;
    }

    /** Every effect still alive, in the order they were started. */
    public List<PhotonFxInstance> all() {
        prune();
        return List.copyOf(live);
    }

    public int size() {
        prune();
        return live.size();
    }

    /** The effects a notify with this label started — every window and every crossing still playing. */
    public List<PhotonFxInstance> ofNotify(String label) {
        return matching(source ->
                source instanceof PhotonFxSource.Notify notify && notify.label().equals(label));
    }

    /** The effects a script started under this tag. */
    public List<PhotonFxInstance> ofTag(String tag) {
        return matching(source ->
                source instanceof PhotonFxSource.Script script && script.tag().equals(tag));
    }

    /** The one effect this component owns right now, or null. */
    @Nullable
    public PhotonFxInstance ofComponent(ESComponent component) {
        List<PhotonFxInstance> found =
                matching(source -> source instanceof PhotonFxSource.Component owner && owner.component() == component);
        return found.isEmpty() ? null : found.get(0);
    }

    /** The effects whose source passes {@code test}. */
    private List<PhotonFxInstance> matching(Predicate<PhotonFxSource> test) {
        prune();
        List<PhotonFxInstance> found = new ArrayList<>();
        for (PhotonFxInstance instance : live) {
            if (test.test(instance.source())) {
                found.add(instance);
            }
        }
        return found;
    }

    /** Stops every effect: at once with {@code force}, else letting what is in the air drain. */
    public void stopAll(boolean force) {
        for (PhotonFxInstance instance : List.copyOf(live)) {
            instance.stop(force);
        }
        prune();
    }

    private void prune() {
        live.removeIf(instance -> !instance.isAlive());
    }
}
