package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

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
 * {@link FxInstance} is a handle and owns nothing. This registry owns the handles of one tree:
 * it drops a handle whose runtime has ended whenever it is next asked anything, and stops every
 * effect when the tree is destroyed ({@link PrefabInstance#onDestroyed}). Nothing here runs per
 * frame on its own account.
 *
 * <p>Client only, one per tree, kept weakly: a tree that was dropped without {@code destroy()}
 * takes its list with it, and its effects — held by nobody — play out or are wiped with the level.
 */
public final class LiveEffects {

    private static final Map<PrefabInstance, LiveEffects> BY_TREE = new WeakHashMap<>();

    private final List<FxInstance> live = new ArrayList<>();
    /** The level an editor preview plays this tree's effects into; null for a tree that rides an entity. */
    @Nullable
    private net.minecraft.world.level.Level previewLevel;

    private LiveEffects() {
    }

    /**
     * The level a preview draws this tree in — a {@code TrackedDummyWorld} carrying a Photon
     * particle manager ({@code PreviewEffects.attach}). A tree that rides an entity has the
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

    /** The registry of {@code tree}, made on first use. */
    public static LiveEffects of(PrefabInstance tree) {
        LiveEffects found = BY_TREE.get(tree);
        if (found == null) {
            found = new LiveEffects();
            BY_TREE.put(tree, found);
            LiveEffects registered = found;
            tree.onDestroyed(() -> {
                registered.stopAll(true);
                BY_TREE.remove(tree);
            });
        }
        return found;
    }

    /** The registry of {@code tree} if anything ever registered there; null otherwise. */
    @Nullable
    public static LiveEffects existing(PrefabInstance tree) {
        return BY_TREE.get(tree);
    }

    /** Keeps {@code instance} until it dies; returns it for chaining. */
    public FxInstance register(FxInstance instance) {
        prune();
        live.add(instance);
        return instance;
    }

    /** Every effect still alive, in the order they were started. */
    public List<FxInstance> all() {
        prune();
        return List.copyOf(live);
    }

    public int size() {
        prune();
        return live.size();
    }

    /** The effects a notify with this label started — every window and every crossing still playing. */
    public List<FxInstance> ofNotify(String label) {
        return matching(source -> source instanceof EffectSource.Notify notify && notify.label().equals(label));
    }

    /** The effects a script started under this tag. */
    public List<FxInstance> ofTag(String tag) {
        return matching(source -> source instanceof EffectSource.Script script && script.tag().equals(tag));
    }

    /** The one effect this component owns right now, or null. */
    @Nullable
    public FxInstance ofComponent(ESComponent component) {
        List<FxInstance> found = matching(source ->
                source instanceof EffectSource.Component owner && owner.component() == component);
        return found.isEmpty() ? null : found.get(0);
    }

    /** The effects whose source passes {@code test}. */
    public List<FxInstance> matching(Predicate<EffectSource> test) {
        prune();
        List<FxInstance> found = new ArrayList<>();
        for (FxInstance instance : live) {
            if (test.test(instance.source())) {
                found.add(instance);
            }
        }
        return found;
    }

    /** Stops every effect: at once with {@code force}, else letting what is in the air drain. */
    public void stopAll(boolean force) {
        for (FxInstance instance : List.copyOf(live)) {
            instance.stop(force);
        }
        prune();
    }

    private void prune() {
        live.removeIf(instance -> !instance.isAlive());
    }
}
