package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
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
 *
 * <p>An entity with no ability system — a vanilla mob, bare or wearing a prefab with none — is a target too, played on
 * through the notifies' own overloads with this side's installed library: an effect that lands on one has its cues sent
 * by the server ({@code PlainBodyCues}). Its instances are kept by the entity, whatever it wears when each event comes,
 * and a notify plays on the prefab it is ({@link #wornBody}) when it has one.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class GameplayCueManager {

    private static final Map<GameplayTag, GameplayCueNotify> REGISTERED = new ConcurrentHashMap<>();
    /**
     * One target's instanced notifies, by the notify's key — Unreal's per-target notify actors. A target is a body, or
     * an entity with no ability system.
     *
     * <p>Released by {@link #endCuesFor} — which the body's tree calls as it is destroyed ({@link #HOOKED}), its
     * ability system as it stops, and an entity with no ability system as it leaves its level — and by each instance's
     * own {@link GameplayCueEvent#REMOVED}; not by weak keys, which an instance holding its body and FX holding the
     * tree would defeat.
     */
    private static final Map<Object, Map<String, GameplayCueNotify.Instance>> INSTANCES = new HashMap<>();
    /**
     * The bodies whose tree tells {@link #endCuesFor} it is going — one with no ability system too, whose montage put a
     * loop on it: Unreal's notify actor hears its target's {@code OnDestroyed}. Once a body, however often its loops
     * start again.
     */
    private static final Set<ESObject> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());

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
        Target on = new OnBody(body);
        for (GameplayTag tag : tags) {
            route(on, index, tag, event, parameters);
        }
    }

    /**
     * {@link #handle(ESObject, GameplayTagContainer, GameplayCueEvent, GameplayCueParameters)} on an entity with no
     * ability system — a vanilla mob an effect landed on ({@code PlainBodyCues}). Only on a client's copy; the notifies
     * are found in the library this side installed, the one every body in its world is built from.
     */
    public static void handle(
            @Nullable Entity target,
            @Nullable GameplayTagContainer tags,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        handle(target, tags, event, parameters, null);
    }

    /**
     * The same, told what the entity still holds.
     *
     * @param stillHeld the entity's tags as its server has them, for a removal: an instanced notify whose tag one of
     *                  them matches goes on playing, as on a body whose ability system still holds it; null for none
     */
    public static void handle(
            @Nullable Entity target,
            @Nullable GameplayTagContainer tags,
            GameplayCueEvent event,
            GameplayCueParameters parameters,
            @Nullable GameplayTagContainer stillHeld) {
        if (target == null || tags == null || tags.isEmpty() || !target.level().isClientSide()) {
            return;
        }
        Map<GameplayTag, Found> index = index(ESAssets.installed(true));
        Target on = new OnEntity(target, stillHeld == null ? GameplayTagContainer.EMPTY : stillHeld);
        for (GameplayTag tag : tags) {
            route(on, index, tag, event, parameters);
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
     * Puts a cue on, on this copy alone — Unreal's {@code AddGameplayCue_NonReplicated}: the body's ability system, if
     * it has one, holds the tag (so a looping notify keeps going while another holder has it), then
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
        handle(target, tag, GameplayCueEvent.REMOVED, parameters);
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
        end(bodyOf(target));
    }

    /** {@link #endCuesFor(ESObject)} for an entity with no ability system — it left its level. */
    public static void endCuesFor(@Nullable Entity target) {
        end(target);
    }

    private static void end(@Nullable Object target) {
        Map<String, GameplayCueNotify.Instance> mine;
        synchronized (INSTANCES) {
            mine = target == null ? null : INSTANCES.remove(target);
        }
        if (mine != null) {
            mine.values().forEach(GameplayCueNotify.Instance::end);
        }
    }

    /** How many instanced notifies are running on {@code target}'s body — what a test asks. */
    public static int runningOn(@Nullable ESObject target) {
        return running(bodyOf(target));
    }

    /** How many instanced notifies are running on an entity with no ability system. */
    public static int runningOn(@Nullable Entity target) {
        return running(target);
    }

    private static int running(@Nullable Object target) {
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = target == null ? null : INSTANCES.get(target);
            return mine == null ? 0 : mine.size();
        }
    }

    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        // a body's loops end with its tree; an entity with none has only this to say it is gone
        if (event.getLevel().isClientSide()) {
            end(event.getEntity());
        }
    }

    /** And whatever of a client level's entities is still here as the level goes: nothing may keep it alive. */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        List<Object> gone = new ArrayList<>(0);
        synchronized (INSTANCES) {
            for (Object key : INSTANCES.keySet()) {
                if (key instanceof Entity entity && entity.level() == event.getLevel()) {
                    gone.add(key);
                }
            }
        }
        gone.forEach(GameplayCueManager::end);
    }

    // ---- routing ----

    /** A notify, and what it is kept under on a body: its asset's reference, or the tag it was registered for. */
    private record Found(String key, GameplayCueNotify handler) {}

    /**
     * What a cue plays on: a body, or an entity with no ability system. The key its instances are kept under is the
     * body, or the entity.
     */
    private sealed interface Target permits OnBody, OnEntity {

        Object key();

        void handle(GameplayCueNotify notify, GameplayCueEvent event, GameplayCueParameters parameters);

        @Nullable
        GameplayCueNotify.Instance instantiate(GameplayCueNotify notify);

        /** Whether it still holds {@code tag} — what keeps a loop going while a second effect plays it. */
        boolean holds(GameplayTag tag);

        /** Ends its instances when it goes. */
        void endWhenGone();
    }

    private record OnBody(ESObject body) implements Target {

        @Override
        public Object key() {
            return body;
        }

        @Override
        public void handle(GameplayCueNotify notify, GameplayCueEvent event, GameplayCueParameters parameters) {
            notify.handle(body, event, parameters);
        }

        @Nullable
        @Override
        public GameplayCueNotify.Instance instantiate(GameplayCueNotify notify) {
            return notify.instantiate(body);
        }

        /** Unreal's {@code IGameplayTagAssetInterface}: its ability system's tags; a body with none holds none. */
        @Override
        public boolean holds(GameplayTag tag) {
            AbilitySystemComponent system = AbilitySystems.of(body);
            return system != null && system.ownedTags().hasTag(tag);
        }

        @Override
        public void endWhenGone() {
            endWithTree(body);
        }
    }

    /**
     * Kept by the entity, not by the prefab it wears: a loop told before the prefab was built here (a newcomer is told
     * its loops as the entity comes into view) has to be the one its removal stops. A client's copy of such an entity
     * has no tags of its own; what it holds is what the server sent with the event ({@code PlainBodyCues}).
     */
    private record OnEntity(Entity entity, GameplayTagContainer held) implements Target {

        @Override
        public Object key() {
            return entity;
        }

        @Override
        public void handle(GameplayCueNotify notify, GameplayCueEvent event, GameplayCueParameters parameters) {
            notify.handle(entity, event, parameters);
        }

        @Nullable
        @Override
        public GameplayCueNotify.Instance instantiate(GameplayCueNotify notify) {
            return notify.instantiate(entity);
        }

        /** Hierarchically, as an ability system's: a child still held keeps a loop its parent's notify plays. */
        @Override
        public boolean holds(GameplayTag tag) {
            return held.hasTag(tag);
        }

        @Override
        public void endWhenGone() {
            // onLeaveLevel
        }
    }

    /** The body an object belongs to — its tree's root, Unreal's actor. */
    @Nullable
    private static ESObject bodyOf(@Nullable ESObject object) {
        return object == null ? null : object.root();
    }

    /**
     * The prefab {@code entity} is drawn as ({@link ESEntityRuntime#bodyTree}), as its root, or null: what a cue on an
     * entity with no ability system plays on when it has one. Not whatever else it wears: a cue on a mob with a hat on
     * plays on the mob.
     */
    @Nullable
    static ESObject wornBody(@Nullable Entity entity) {
        PrefabInstance tree = ESEntityRuntime.bodyTree(entity);
        return tree == null ? null : tree.root();
    }

    private static ESAssets libraryOf(ESObject body) {
        PrefabInstance tree = body.tree();
        return tree == null ? ESAssets.NONE : tree.assets();
    }

    private static void route(
            Target on,
            Map<GameplayTag, Found> index,
            GameplayTag tag,
            GameplayCueEvent event,
            GameplayCueParameters parameters) {
        for (GameplayTag at = tag; at != null && at.isValid(); at = at.parent()) {
            Found found = index.get(at);
            if (found == null) {
                continue;
            }
            dispatch(on, found, event, parameters.tagged(at, tag));
            if (found.handler().isOverride()) {
                return;
            }
        }
    }

    private static void dispatch(Target on, Found found, GameplayCueEvent event, GameplayCueParameters parameters) {
        GameplayCueNotify notify = found.handler();
        Object key = on.key();
        GameplayCueNotify.Instance running;
        synchronized (INSTANCES) {
            Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(key);
            running = mine == null ? null : mine.get(found.key());
        }
        if (running == null && event == GameplayCueEvent.REMOVED) {
            // nothing of it here — a static notify still hears it; an instanced one has nothing to stop
            on.handle(notify, event, parameters);
            return;
        }
        if (running == null) {
            running = on.instantiate(notify);
            if (running == null) {
                on.handle(notify, event, parameters);
                return;
            }
            synchronized (INSTANCES) {
                INSTANCES.computeIfAbsent(key, b -> new HashMap<>()).put(found.key(), running);
            }
            on.endWhenGone();
        }
        // Not while the body still holds the tag: two effects playing one cue keep it on until the last of them comes
        // off — Unreal's GameplayCueNotifyTagCheckOnRemove, in AGameplayCueNotify_Actor::HandleGameplayCue
        if (event == GameplayCueEvent.REMOVED && on.holds(parameters.matchedTagName())) {
            return;
        }
        if (running.handle(event, parameters)) {
            synchronized (INSTANCES) {
                Map<String, GameplayCueNotify.Instance> mine = INSTANCES.get(key);
                if (mine != null && mine.get(found.key()) == running) {
                    mine.remove(found.key());
                    if (mine.isEmpty()) {
                        INSTANCES.remove(key);
                    }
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
