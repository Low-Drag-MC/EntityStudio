package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.EntityStudio;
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
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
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
 * code. Those that ship ({@link StandardCues}) give way to any other.
 *
 * <p>The target is the body: any object of a tree stands for its root, Unreal's actor. Played only on a copy that is
 * drawn — a client's, or a tree with no body in a world (an editor's preview). A server's copy never plays: its clients
 * play their own, from what they are sent.
 */
public final class GameplayCueManager {

    private static final Map<GameplayTag, GameplayCueNotify> REGISTERED = new ConcurrentHashMap<>();
    /** Counts what changes {@link #REGISTERED}, for the index made of it. */
    private static final AtomicInteger REGISTRATIONS = new AtomicInteger();
    /** A tick. */
    private static final long INDEX_KEPT_NANOS = 50_000_000L;

    @Nullable
    private static volatile Indexed indexed;

    /**
     * One body's instanced notifies, by the tag each answers — Unreal's per-target notify actors. By the tag and not by
     * the notify: another may come to answer it while this one plays, and its removal is still for this one.
     *
     * <p>Released by {@link #endCuesFor} — which the body's tree calls as it is destroyed ({@link #HOOKED}), and its
     * ability system as it stops — and by each instance's own {@link GameplayCueEvent#REMOVED}; not by weak keys,
     * which an instance holding its body and FX holding the tree would defeat.
     */
    private static final Map<ESObject, Map<GameplayTag, Running>> INSTANCES = new HashMap<>();
    /**
     * The bodies whose tree tells {@link #endCuesFor} it is going — one with no ability system too, whose montage put a
     * loop on it: Unreal's notify actor hears its target's {@code OnDestroyed}. Once a body, however often its loops
     * start again.
     */
    private static final Set<ESObject> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());
    /** The cue tags held on each body without an ability system's word. Guarded by {@link #INSTANCES}, as {@link #HOOKED} is. */
    private static final Map<ESObject, Holds> HELD = new WeakHashMap<>();

    /**
     * Counted apart, so that a script's Remove without an Add does not stop an effect's cue; a cue goes on while either
     * has it.
     *
     * @param effects the effects on a body with no system
     * @param local   what was {@linkplain #addNonReplicated put on here alone}: a montage's loop, a script's
     */
    private record Holds(GameplayTagCountContainer effects, GameplayTagCountContainer local) {
        Holds() {
            this(new GameplayTagCountContainer(), new GameplayTagCountContainer());
        }
    }

    private GameplayCueManager() {}

    /** Makes {@code notify} play {@code tag} (and its children no notify of their own plays), on every side. */
    public static void register(GameplayTag tag, GameplayCueNotify notify) {
        if (tag != null && tag.isValid() && notify != null) {
            REGISTERED.put(tag, notify);
            REGISTRATIONS.incrementAndGet();
        }
    }

    public static void unregister(GameplayTag tag) {
        if (tag != null && REGISTERED.remove(tag) != null) {
            REGISTRATIONS.incrementAndGet();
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
        handle(target, tags, List.of(event), parameters);
    }

    /** {@link #handle} for several events, one after the other. */
    public static void handle(
            @Nullable ESObject target,
            @Nullable GameplayTagContainer tags,
            List<GameplayCueEvent> events,
            GameplayCueParameters parameters) {
        ESObject body = bodyOf(target);
        if (body == null || tags == null || tags.isEmpty() || events.isEmpty() || !playsOn(body)) {
            return;
        }
        Map<GameplayTag, GameplayCueNotify> index = index(libraryOf(body));
        for (GameplayCueEvent event : events) {
            for (GameplayTag tag : tags) {
                route(body, index, tag, event, parameters);
            }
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
        GameplayTagContainer tags = GameplayTagContainer.of(tag);
        count(target, tags, 1, true);
        handle(target, tags, List.of(GameplayCueEvent.ON_ACTIVE, GameplayCueEvent.WHILE_ACTIVE), parameters);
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
        count(target, GameplayTagContainer.of(tag), -1, true);
        handle(target, tag, GameplayCueEvent.REMOVED, parameters);
    }

    /**
     * Holds {@code tags} for an effect on a body with no ability system: {@link GameplayCueEvent#REMOVED} does not stop a
     * notify whose tag is still held. Plays nothing. Each is to be {@linkplain #letGo let go of} once.
     */
    public static void hold(@Nullable ESObject target, GameplayTagContainer tags) {
        count(target, tags, 1, false);
    }

    /** Takes back one {@link #hold}; before the {@link GameplayCueEvent#REMOVED} it is for. */
    public static void letGo(@Nullable ESObject target, GameplayTagContainer tags) {
        count(target, tags, -1, false);
    }

    private static void count(@Nullable ESObject target, GameplayTagContainer tags, int by, boolean local) {
        ESObject body = bodyOf(target);
        if (body == null || !playsOn(body)) {
            return;
        }
        synchronized (INSTANCES) {
            Holds mine = by > 0 ? HELD.computeIfAbsent(body, b -> new Holds()) : HELD.get(body);
            if (mine == null) {
                return;
            }
            (local ? mine.local : mine.effects).updateCounts(tags, by);
            if (mine.local.isEmpty() && mine.effects.isEmpty()) {
                HELD.remove(body);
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
        for (GameplayTag tag : tags) {
            for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
                Running running = runningAt(body, at);
                if (running != null && !holds(body, at)) {
                    forget(body, at, running);
                    end(at, running);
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
        Map<GameplayTag, GameplayCueNotify> index = index(assets);
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            GameplayCueNotify found = index.get(at);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Every notify that plays when {@code tag} does: the nearest, and past one that is no override, its parents'. */
    public static List<GameplayCueNotify> notifiesFor(ESAssets assets, @Nullable GameplayTag tag) {
        List<GameplayCueNotify> found = new ArrayList<>();
        Map<GameplayTag, GameplayCueNotify> index = index(assets);
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            GameplayCueNotify notify = index.get(at);
            if (notify != null) {
                found.add(notify);
                if (notify.isOverride()) {
                    break;
                }
            }
        }
        return found;
    }

    /**
     * Stops what the instanced notifies on {@code target}'s body are playing — the body is going. Unreal's
     * {@code EndGameplayCuesFor}.
     */
    public static void endCuesFor(@Nullable ESObject target) {
        ESObject body = bodyOf(target);
        Map<GameplayTag, Running> mine;
        synchronized (INSTANCES) {
            mine = body == null ? null : INSTANCES.remove(body);
        }
        if (mine != null) {
            mine.forEach(GameplayCueManager::end);
        }
    }

    /** One that throws leaves the others to be ended: nothing would find them again. */
    private static void end(GameplayTag tag, Running running) {
        try {
            running.instance.end();
        } catch (Exception | LinkageError e) {
            EntityStudio.LOGGER.error("[es] the cue notify for {} threw as it was ended", tag.name(), e);
        }
    }

    /** How many instanced notifies are running on {@code target}'s body — what a test asks. */
    public static int runningOn(@Nullable ESObject target) {
        ESObject body = bodyOf(target);
        synchronized (INSTANCES) {
            Map<GameplayTag, Running> mine = body == null ? null : INSTANCES.get(body);
            return mine == null ? 0 : mine.size();
        }
    }

    // ---- routing ----

    /** An instanced notify playing on a body, and the notify it was made by. */
    private record Running(GameplayCueNotify handler, GameplayCueNotify.Instance instance) {}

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
            Map<GameplayTag, GameplayCueNotify> index,
            GameplayTag tag,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        boolean overridden = false;
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            Running running = runningAt(body, at);
            // what plays hears of its cue to the end, whichever notify has come to answer it since
            GameplayCueNotify notify = running != null ? running.handler : overridden ? null : index.get(at);
            if (notify == null) {
                continue;
            }
            dispatch(body, at, notify, running, event, parameters.tagged(at, tag));
            if (notify.isOverride()) {
                if (event != GameplayCueEvent.REMOVED) {
                    return;
                }
                // one for a parent tag may have been started before the override was there
                overridden = true;
            }
        }
    }

    private static void dispatch(
            ESObject body,
            GameplayTag at,
            GameplayCueNotify notify,
            @Nullable Running running,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        if (running == null) {
            // nothing of it here to remove — a static notify still hears it; an instanced one has nothing to stop
            GameplayCueNotify.Instance made = event == GameplayCueEvent.REMOVED ? null : notify.instantiate(body);
            if (made == null) {
                notify.handle(body, event, parameters);
                return;
            }
            running = new Running(notify, made);
            synchronized (INSTANCES) {
                INSTANCES.computeIfAbsent(body, b -> new HashMap<>()).put(at, running);
            }
            endWithTree(body);
        }
        // Not while the body still holds the tag: two effects playing one cue keep it on until the last of them comes
        // off — Unreal's GameplayCueNotifyTagCheckOnRemove, in AGameplayCueNotify_Actor::HandleGameplayCue
        if (event == GameplayCueEvent.REMOVED && holds(body, at)) {
            return;
        }
        if (running.instance.handle(event, parameters)) {
            forget(body, at, running);
        }
    }

    @Nullable
    private static Running runningAt(ESObject body, GameplayTag tag) {
        synchronized (INSTANCES) {
            Map<GameplayTag, Running> mine = INSTANCES.get(body);
            return mine == null ? null : mine.get(tag);
        }
    }

    /** Drops {@code running}, unless another has taken its place. */
    private static void forget(ESObject body, GameplayTag tag, Running running) {
        synchronized (INSTANCES) {
            Map<GameplayTag, Running> mine = INSTANCES.get(body);
            if (mine != null && mine.get(tag) == running) {
                mine.remove(tag);
                if (mine.isEmpty()) {
                    INSTANCES.remove(body);
                }
            }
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
            Holds mine = HELD.get(body);
            return mine != null && (mine.effects.hasTag(tag) || mine.local.hasTag(tag));
        }
    }

    /** What {@link #index} last made: for one library, with what was registered then. */
    private record Indexed(
            WeakReference<ESAssets> assets,
            int registrations,
            long madeAt,
            Map<GameplayTag, GameplayCueNotify> index) {}

    /**
     * Every notify this side can play, by tag. Made afresh a tick after the last one, so an asset just saved plays; a
     * crowd that burns asks for all its bodies in one tick.
     */
    private static Map<GameplayTag, GameplayCueNotify> index(ESAssets assets) {
        int registrations = REGISTRATIONS.get();
        long now = System.nanoTime();
        Indexed last = indexed;
        if (last != null
                && assets != null
                && last.registrations == registrations
                && now - last.madeAt < INDEX_KEPT_NANOS
                && last.assets.refersTo(assets)) {
            return last.index;
        }
        Map<GameplayTag, GameplayCueNotify> index = makeIndex(assets);
        indexed = new Indexed(new WeakReference<>(assets), registrations, now, index);
        return index;
    }

    private static Map<GameplayTag, GameplayCueNotify> makeIndex(ESAssets assets) {
        Map<GameplayTag, GameplayCueNotify> index = new HashMap<>();
        Map<GameplayTag, GameplayCueNotify> standard = new HashMap<>();
        Map<GameplayTag, String> firsts = new HashMap<>();
        if (assets != null) {
            for (String ref : assets.refs(ESAssetKinds.GAMEPLAY_CUE)) {
                GameplayCueNotifyDef def = assets.get(ESAssetKinds.GAMEPLAY_CUE, ref);
                if (def == null || !def.cueTag().isValid()) {
                    continue;
                }
                if (StandardCues.contains(ref, def.cueTag())) {
                    standard.put(def.cueTag(), def);
                    continue;
                }
                index.putIfAbsent(def.cueTag(), def);
                String first = firsts.putIfAbsent(def.cueTag(), ref);
                if (first != null) {
                    WarnOnce.warn(
                            "cue-tag-shared-" + def.cueTag().name() + "-" + ref,
                            "the cue assets '{}' and '{}' both answer '{}': only '{}', listed first, plays",
                            first,
                            ref,
                            def.cueTag().name(),
                            first);
                }
            }
        }
        standard.forEach(index::putIfAbsent);
        index.putAll(REGISTERED);
        return index;
    }
}
