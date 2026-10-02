package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Which notify plays a cue tag, and the ones still playing</b> — Unreal's {@code UGameplayCueManager}
 * ({@code GameplayCueManager.cpp:120-251}) with its {@code UGameplayCueSet} ({@code GameplayCueSet.cpp:397-455}).
 *
 * <p>A tag is answered by the notify for it, or else by the notify for its nearest parent that has one: a cue tagged
 * {@code gameplaycue.hit.fire} with only a {@code gameplaycue.hit} notify plays that. A notify that is not an
 * {@linkplain GameplayCueNotify#isOverride() override} lets the next parent's play as well.
 *
 * <p>Notifies come from two places: the library's {@code es_gameplay_cue} assets, read for their tags, and the ones
 * registered from Java ({@link #register}), which win a tag both have — Java first, as everywhere an asset can also be
 * code.
 *
 * <p>⚠️ Played only on a copy that is drawn — a client's, or a tree with no body in a world (an editor's preview). A
 * server's copy never plays: its clients play their own, from the effects they are sent.
 */
public final class GameplayCueManager {

    private static final Map<GameplayTag, GameplayCueNotify> REGISTERED = new ConcurrentHashMap<>();
    /**
     * One body's instanced notifies, by the notify's key — Unreal's per-target notify actors.
     *
     * <p>⚠️ Released by {@link #endCuesFor}, which the body's {@code onDisable} calls, and by each instance's own
     * {@link GameplayCueEvent#REMOVED} — not by weak keys, which an instance holding its body and FX holding the tree
     * would defeat.
     */
    private static final Map<AbilitySystemComponent, Map<String, GameplayCueNotify.Instance>> INSTANCES =
            new HashMap<>();

    private GameplayCueManager() {
    }

    /** Makes {@code notify} play {@code tag} (and its children no notify of their own plays), on every side. */
    public static void register(GameplayTag tag, GameplayCueNotify notify) {
        if (tag != null && tag.isValid() && notify != null) {
            REGISTERED.put(tag, notify);
        }
    }

    public static void unregister(GameplayTag tag) {
        if (tag != null) {
            REGISTERED.remove(tag);
        }
    }

    /**
     * Plays one event of each tag on {@code target} — Unreal's {@code HandleGameplayCues}. Nothing on a server's copy.
     *
     * @param assets the library the body's tree loads from, where the notify assets are found
     */
    public static void handle(AbilitySystemComponent target, ESAssets assets, GameplayTagContainer tags,
                              GameplayCueEvent event, GameplayCueParameters parameters) {
        if (target == null || tags == null || tags.isEmpty() || !playsOn(target)) {
            return;
        }
        Map<GameplayTag, Found> index = index(assets);
        for (GameplayTag tag : tags) {
            route(target, index, tag, event, parameters);
        }
    }

    /** Whether cues play on this copy: anything but a body in a server's world. */
    public static boolean playsOn(AbilitySystemComponent target) {
        var tree = target.owner() == null ? null : target.owner().tree();
        var host = tree == null ? null : tree.host();
        return host == null || host.level().isClientSide();
    }

    /**
     * The notify that answers {@code tag} here — its own, or its nearest parent's — or null. What
     * {@link #handle} plays first.
     */
    @Nullable
    public static GameplayCueNotify notifyFor(ESAssets assets, GameplayTag tag) {
        Map<GameplayTag, Found> index = index(assets);
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            Found found = index.get(at);
            if (found != null) {
                return found.handler();
            }
        }
        return null;
    }

    /**
     * Stops what the instanced notifies on {@code target} are playing — the body is going. Unreal's
     * {@code EndGameplayCuesFor}.
     */
    public static void endCuesFor(AbilitySystemComponent target) {
        Map<String, GameplayCueNotify.Instance> mine;
        synchronized (INSTANCES) {
            mine = INSTANCES.remove(target);
        }
        if (mine != null) {
            mine.values().forEach(GameplayCueNotify.Instance::end);
        }
    }

    /** How many instanced notifies are running on {@code target} — what a test asks. */
    public static int runningOn(AbilitySystemComponent target) {
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(target);
            return mine == null ? 0 : mine.size();
        }
    }

    // ---- routing ----

    /** A notify, and what it is kept under on a body: its asset's reference, or the tag it was registered for. */
    private record Found(String key, GameplayCueNotify handler) {
    }

    private static void route(AbilitySystemComponent target, Map<GameplayTag, Found> index, GameplayTag tag,
                              GameplayCueEvent event, GameplayCueParameters parameters) {
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            Found found = index.get(at);
            if (found == null) {
                continue;
            }
            dispatch(target, found, event, parameters.tagged(at, tag));
            if (found.handler().isOverride()) {
                return;
            }
        }
    }

    private static void dispatch(AbilitySystemComponent target, Found found, GameplayCueEvent event,
                                 GameplayCueParameters parameters) {
        GameplayCueNotify notify = found.handler();
        GameplayCueNotify.Instance running;
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(target);
            running = mine == null ? null : mine.get(found.key());
        }
        if (running == null && event == GameplayCueEvent.REMOVED) {
            // nothing of it here — a static notify still hears it; an instanced one has nothing to stop
            notify.handle(target, event, parameters);
            return;
        }
        if (running == null) {
            running = notify.instantiate(target);
            if (running == null) {
                notify.handle(target, event, parameters);
                return;
            }
            synchronized (INSTANCES) {
                INSTANCES.computeIfAbsent(target, t -> new HashMap<>()).put(found.key(), running);
            }
        }
        // ⚠️ Not while the body still holds the tag: two effects playing one cue keep it on until the last of them
        // comes off — Unreal's GameplayCueNotifyTagCheckOnRemove (GameplayCueNotify_Actor.cpp:249-258)
        if (event == GameplayCueEvent.REMOVED && target.ownedTags().hasTag(parameters.matchedTag())) {
            return;
        }
        if (running.handle(event, parameters)) {
            synchronized (INSTANCES) {
                Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(target);
                if (mine != null && mine.get(found.key()) == running) {
                    mine.remove(found.key());
                    if (mine.isEmpty()) {
                        INSTANCES.remove(target);
                    }
                }
            }
        }
    }

    /**
     * Every notify this side can play, by tag — asked afresh each time, so an asset just saved plays at once. A
     * library of a handful of cue notifies is a handful of lookups.
     */
    private static Map<GameplayTag, Found> index(ESAssets assets) {
        Map<GameplayTag, Found> index = new LinkedHashMap<>();
        if (assets != null) {
            for (String ref : assets.refs(ESAssetKinds.GAMEPLAY_CUE)) {
                GameplayCueNotifyDef def = assets.get(ESAssetKinds.GAMEPLAY_CUE, ref);
                if (def != null && def.cueTag().isValid()) {
                    index.putIfAbsent(def.cueTag(), new Found(ref, def));
                }
            }
        }
        REGISTERED.forEach((tag, notify) -> index.put(tag, new Found("java:" + tag.name(), notify)));
        return index;
    }
}
