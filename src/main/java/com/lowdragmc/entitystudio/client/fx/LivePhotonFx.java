package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The effects alive on one prefab tree, by who started them.
 *
 * <p>The answer to "what is playing on this body": a notify's effect found again by its notify's name, a component's
 * by the component, each told when the tree goes. Unreal gets this from the actor's component tree, where a spawned
 * particle component is an attached child; a Photon runtime is in no tree (its particles hold it inside the particle
 * engine), so this list stands in for that.
 *
 * <p>The particle engine owns the particles and ticks them. A {@link PhotonFxInstance} is a handle and owns nothing.
 * This registry owns the handles of one tree: it drops a handle whose runtime has ended whenever it is next asked
 * anything, and all of them when the tree is destroyed ({@link PrefabInstance#onDestroyed}). Nothing here runs per
 * frame on its own account.
 *
 * <p>Client only, one per tree, released only by {@link PrefabInstance#destroy()}. The map is plain, not weak,
 * because a weak one would release nothing: the value reaches the key ({@link PhotonFxInstance} →
 * {@link PhotonFxExecutor} → {@link FxAnchor} → the {@code ESObject} whose {@code tree()} is the key).
 */
public final class LivePhotonFx {

    private static final Map<PrefabInstance, LivePhotonFx> BY_TREE = new IdentityHashMap<>();

    private final List<PhotonFxInstance> live = new ArrayList<>();
    /** The level an editor preview plays this tree's effects into; null for a tree that rides an entity. */
    @Nullable
    private Level previewLevel;

    @Nullable
    private Predicate<ESObject> hiddenInEditor;

    private LivePhotonFx() {}

    /**
     * The level a preview draws this tree in — a {@code TrackedDummyWorld} carrying a Photon
     * particle manager ({@code PreviewPhotonFx.attach}). A tree that rides an entity has the
     * entity's level and needs none; a preview's tree rides nothing, and whoever built the
     * preview says here where its effects go.
     */
    public void bindLevel(@Nullable Level level) {
        previewLevel = level;
    }

    @Nullable
    public Level previewLevel() {
        return previewLevel;
    }

    /**
     * What an editor's view of this tree hides for the session, as the render walk is told
     * ({@code PrefabRenderContext.hiddenInEditor}): an effect is drawn by the particle engine, which no walk reaches.
     */
    public void bindHidden(@Nullable Predicate<ESObject> hidden) {
        hiddenInEditor = hidden;
    }

    /** Whether the editor hides {@code object} or anything it is under. */
    public boolean isHiddenInEditor(ESObject object) {
        if (hiddenInEditor == null) {
            return false;
        }
        for (ESObject at = object; at != null; at = at.parent()) {
            if (hiddenInEditor.test(at)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The registry of {@code tree}, made on first use — and, on that first use, the release: the
     * tree's own end tells every effect registered here ({@link PhotonFxInstance#bodyGone}) and forgets
     * this registry. Nothing else removes an entry, so anything that only wants to look asks {@link #existing}.
     */
    public static LivePhotonFx of(PrefabInstance tree) {
        LivePhotonFx found = BY_TREE.get(tree);
        if (found == null) {
            found = new LivePhotonFx();
            BY_TREE.put(tree, found);
            LivePhotonFx registered = found;
            tree.afterDestroyed(() -> {
                // another of the same body starts its own in their place
                boolean replaced = tree.endingFor() == EndPlayReason.REPLACED;
                for (PhotonFxInstance instance : List.copyOf(registered.live)) {
                    if (replaced) {
                        instance.stop(true);
                    } else {
                        instance.bodyGone();
                    }
                }
                registered.live.clear();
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
