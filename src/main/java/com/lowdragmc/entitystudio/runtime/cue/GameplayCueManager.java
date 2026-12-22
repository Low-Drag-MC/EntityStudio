package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * Which notify plays a cue tag, and the ones still playing — Unreal's {@code UGameplayCueManager}
 * ({@code HandleGameplayCues} through {@code RouteGameplayCue}) with its {@code UGameplayCueSet}
 * ({@code BuildAccelerationMap_Internal}).
 *
 * <p>A tag is answered by the notify for it, or else by the notify for its nearest parent that has one: a cue tagged
 * {@code cue.hit.fire} with only a {@code cue.hit} notify plays that. A notify that is not an
 * {@linkplain GameplayCueNotify#isOverride() override} lets the next parent's play as well.
 *
 * <p>Notifies come from two places: the library's {@code es_gameplay_cue} assets, read for their tags, and the ones
 * registered from Java ({@link #register}), which win a tag both have — Java first, as everywhere an asset can also be
 * code.
 *
 * <p>The target is the body: any object of a tree stands for its root, Unreal's actor. Played only on a copy that is
 * drawn — a client's, or a tree with no body in a world (an editor's preview). A server's copy never plays: its clients
 * play their own, from what they are sent.
 */
public final class GameplayCueManager {

    private static final Map<GameplayTag, GameplayCueNotify> REGISTERED = new ConcurrentHashMap<>();
    /**
     * One body's instanced notifies, by the notify's key — Unreal's per-target notify actors.
     *
     * <p>Released by {@link #endCuesFor} — which the body's tree calls as it is destroyed ({@link #HOOKED}), and its
     * ability system as it stops — and by each instance's own {@link GameplayCueEvent#REMOVED}; not by weak keys,
     * which an instance holding its body and FX holding the tree would defeat.
     */
    private static final Map<ESObject, Map<String, GameplayCueNotify.Instance>> INSTANCES = new HashMap<>();
    /**
     * The bodies whose tree tells {@link #endCuesFor} it is going — one with no ability system too, whose montage put a
     * loop on it: Unreal's notify actor hears its target's {@code OnDestroyed}. Once a body, however often its loops
     * start again.
     */
    private static final Set<ESObject> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());
    /**
     * The cue tags held on each body by what plays here without an ability system's word: a montage's loop, the effects
     * on a body with no system. Counted together, so that one cue two of them play stays on until both let go. Guarded
     * by {@link #INSTANCES}, as {@link #HOOKED} is.
     */
    private static final Map<ESObject, GameplayTagCountContainer> HELD = new WeakHashMap<>();

    private GameplayCueManager() {}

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
     * Plays one event of each tag on {@code target}'s body — Unreal's {@code HandleGameplayCues}. Nothing on a server's
     * copy. The notify assets are found in the body's library.
     */
    public static void handle(
            @Nullable ESObject target,
            @Nullable GameplayTagContainer tags,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        ESObject body = bodyOf(target);
        if (body == null || tags == null || tags.isEmpty() || !playsOn(body)) {
            return;
        }
        Map<GameplayTag, Found> index = index(libraryOf(body));
        for (GameplayTag tag : tags) {
            route(body, index, tag, event, parameters);
        }
    }

    /** {@link #handle} for one tag — Unreal's {@code HandleGameplayCue}. */
    public static void handle(
            @Nullable ESObject target,
            @Nullable GameplayTag tag,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        if (tag != null && tag.isValid()) {
            handle(target, GameplayTagContainer.of(tag), event, parameters);
        }
    }

    // ---- played here alone (Unreal's *_NonReplicated) ----

    /**
     * Plays a cue's execution on this copy alone — Unreal's {@code ExecuteGameplayCue_NonReplicated}: what a montage's
     * cue notify does on each copy that plays the montage.
     */
    public static void executeNonReplicated(
            @Nullable ESObject target, @Nullable GameplayTag tag, GameplayCueParameters parameters) {
        handle(target, tag, GameplayCueEvent.EXECUTED, parameters);
    }

    /**
     * Puts a cue on, on this copy alone — Unreal's {@code AddGameplayCue_NonReplicated}: the body, and its ability system
     * if it has one, holds the tag (so a looping notify keeps going while another holder has it), then
     * {@link GameplayCueEvent#ON_ACTIVE} and {@link GameplayCueEvent#WHILE_ACTIVE}.
     */
    public static void addNonReplicated(
            @Nullable ESObject target, @Nullable GameplayTag tag, GameplayCueParameters parameters) {
        if (tag == null || !tag.isValid()) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system != null) {
            system.addLocalCueTag(tag);
        }
        hold(target, GameplayTagContainer.of(tag));
        handle(target, tag, GameplayCueEvent.ON_ACTIVE, parameters);
        handle(target, tag, GameplayCueEvent.WHILE_ACTIVE, parameters);
    }

    /** Takes a cue off, on this copy alone — Unreal's {@code RemoveGameplayCue_NonReplicated}. */
    public static void removeNonReplicated(
            @Nullable ESObject target, @Nullable GameplayTag tag, GameplayCueParameters parameters) {
        if (tag == null || !tag.isValid()) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system != null) {
            system.removeLocalCueTag(tag);
        }
        letGo(target, GameplayTagContainer.of(tag));
        handle(target, tag, GameplayCueEvent.REMOVED, parameters);
    }

    /**
     * Marks {@code tags} as on, on this copy's body, once more: {@link GameplayCueEvent#REMOVED} does not stop a notify
     * whose tag is still held. Plays nothing. Each is to be {@linkplain #letGo let go of} once.
     */
    public static void hold(@Nullable ESObject target, GameplayTagContainer tags) {
        ESObject body = bodyOf(target);
        if (body == null || tags.isEmpty() || !playsOn(body)) {
            return;
        }
        synchronized (INSTANCES) {
            HELD.computeIfAbsent(body, b -> new GameplayTagCountContainer()).updateCounts(tags, 1);
        }
    }

    /** Takes back one {@link #hold}; before the {@link GameplayCueEvent#REMOVED} it is for. */
    public static void letGo(@Nullable ESObject target, GameplayTagContainer tags) {
        ESObject body = bodyOf(target);
        synchronized (INSTANCES) {
            GameplayTagCountContainer mine = body == null ? null : HELD.get(body);
            if (mine != null) {
                mine.updateCounts(tags, -1);
                if (mine.isEmpty()) {
                    HELD.remove(body);
                }
            }
        }
    }

    /**
     * Stops the instanced notifies {@code tags} play on {@code target}'s body, but those something still holds: the cues
     * go on elsewhere. {@link #endCuesFor} for these alone, and as abrupt.
     */
    public static void endCues(@Nullable ESObject target, GameplayTagContainer tags) {
        ESObject body = bodyOf(target);
        if (body == null || runningOn(body) == 0) {
            return;
        }
        Map<GameplayTag, Found> index = index(libraryOf(body));
        for (GameplayTag tag : tags) {
            for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
                Found found = index.get(at);
                if (found == null) {
                    continue;
                }
                if (!holds(body, at)) {
                    GameplayCueNotify.Instance running = forget(body, found.key(), null);
                    if (running != null) {
                        running.end();
                    }
                }
                if (found.handler().isOverride()) {
                    break;
                }
            }
        }
    }

    /** Whether cues play on this copy: anything but a body in a server's world. */
    public static boolean playsOn(@Nullable ESObject target) {
        PrefabInstance tree = target == null ? null : target.tree();
        var host = tree == null ? null : tree.host();
        return target != null && (host == null || host.level().isClientSide());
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
     * Stops what the instanced notifies on {@code target}'s body are playing — the body is going. Unreal's
     * {@code EndGameplayCuesFor}.
     */
    public static void endCuesFor(@Nullable ESObject target) {
        ESObject body = bodyOf(target);
        Map<String, GameplayCueNotify.Instance> mine;
        synchronized (INSTANCES) {
            mine = body == null ? null : INSTANCES.remove(body);
        }
        if (mine != null) {
            mine.values().forEach(GameplayCueNotify.Instance::end);
        }
    }

    /** How many instanced notifies are running on {@code target}'s body — what a test asks. */
    public static int runningOn(@Nullable ESObject target) {
        ESObject body = bodyOf(target);
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = body == null ? null : INSTANCES.get(body);
            return mine == null ? 0 : mine.size();
        }
    }

    // ---- routing ----

    /** A notify, and what it is kept under on a body: its asset's reference, or the tag it was registered for. */
    private record Found(String key, GameplayCueNotify handler) {}

    /** The body an object belongs to — its tree's root, Unreal's actor. */
    @Nullable
    private static ESObject bodyOf(@Nullable ESObject object) {
        return object == null ? null : object.root();
    }

    private static ESAssets libraryOf(ESObject body) {
        PrefabInstance tree = body.tree();
        return tree == null ? ESAssets.NONE : tree.assets();
    }

    private static void route(
            ESObject body,
            Map<GameplayTag, Found> index,
            GameplayTag tag,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            Found found = index.get(at);
            if (found == null) {
                continue;
            }
            dispatch(body, found, event, parameters.tagged(at, tag));
            if (found.handler().isOverride()) {
                return;
            }
        }
    }

    private static void dispatch(ESObject body, Found found, GameplayCueEvent event, GameplayCueParameters parameters) {
        GameplayCueNotify notify = found.handler();
        GameplayCueNotify.Instance running;
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(body);
            running = mine == null ? null : mine.get(found.key());
        }
        if (running == null && event == GameplayCueEvent.REMOVED) {
            // nothing of it here — a static notify still hears it; an instanced one has nothing to stop
            notify.handle(body, event, parameters);
            return;
        }
        if (running == null) {
            running = notify.instantiate(body);
            if (running == null) {
                notify.handle(body, event, parameters);
                return;
            }
            synchronized (INSTANCES) {
                INSTANCES.computeIfAbsent(body, b -> new HashMap<>()).put(found.key(), running);
            }
            endWithTree(body);
        }
        // Not while the body still holds the tag: two effects playing one cue keep it on until the last of them comes
        // off — Unreal's GameplayCueNotifyTagCheckOnRemove, in AGameplayCueNotify_Actor::HandleGameplayCue
        if (event == GameplayCueEvent.REMOVED && holds(body, parameters.matchedTagName())) {
            return;
        }
        if (running.handle(event, parameters)) {
            forget(body, found.key(), running);
        }
    }

    /**
     * Drops the notify running on {@code body} under {@code key}.
     *
     * @param only the one it has to be; null for whichever it is
     * @return the one dropped, or null
     */
    @Nullable
    private static GameplayCueNotify.Instance forget(
            ESObject body, String key, @Nullable GameplayCueNotify.Instance only) {
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(body);
            GameplayCueNotify.Instance running = mine == null ? null : mine.get(key);
            if (running == null || (only != null && running != only)) {
                return null;
            }
            mine.remove(key);
            if (mine.isEmpty()) {
                INSTANCES.remove(body);
            }
            return running;
        }
    }

    private static void endWithTree(ESObject body) {
        PrefabInstance tree = body.tree();
        if (tree == null) {
            return;
        }
        synchronized (INSTANCES) {
            if (!HOOKED.add(body)) {
                return;
            }
        }
        tree.afterDestroyed(() -> {
            synchronized (INSTANCES) {
                HOOKED.remove(body);
            }
            endCuesFor(body);
        });
    }

    /**
     * Whether the body holds the tag — Unreal's {@code IGameplayTagAssetInterface}: its ability system, or what holds
     * cues on this copy ({@link #hold}).
     */
    private static boolean holds(ESObject body, GameplayTag tag) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null && system.ownedTags().hasTag(tag)) {
            return true;
        }
        synchronized (INSTANCES) {
            GameplayTagCountContainer mine = HELD.get(body);
            return mine != null && mine.hasTag(tag);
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
                    Found first = index.putIfAbsent(def.cueTag(), new Found(ref, def));
                    if (first != null) {
                        WarnOnce.warn(
                                "cue-tag-shared-" + def.cueTag().name() + "-" + ref,
                                "the cue assets '{}' and '{}' both answer '{}': only '{}', listed first, plays",
                                first.key(),
                                ref,
                                def.cueTag().name(),
                                first.key());
                    }
                }
            }
        }
        REGISTERED.forEach((tag, notify) -> index.put(tag, new Found("java:" + tag.name(), notify)));
        return index;
    }
}
