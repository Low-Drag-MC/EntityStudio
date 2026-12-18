package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab's tree ending, told to whoever listens (doc 90 §7): {@link PrefabInstance#onEndPlay} and
 * {@link PrefabInstance#onDestroyed} in Java, these two in a script. Every tree that has begun play is told its end, on
 * both sides — one riding an entity, one placed by itself (a reticle, a placement ghost), one spawned on a body of its
 * own — so a script that spawned a prefab can bind to the root it got back and hear it go, wherever it went. One taken
 * away before it began (built and removed within a tick) is told only that it was destroyed, if it was.
 *
 * @implNote Unreal's actor {@code OnEndPlay} and {@code OnDestroyed}, a tree standing in for the actor. An entity's own
 *     ({@code EntityLifecycle}) are told first when the entity is what ends.
 */
public final class PrefabEvents {

    private PrefabEvents() {}

    /** One tree leaving play: {@code root} still stands, its components still running. */
    public record Ended(ESObject root, String prefab, EndPlayReason reason) {}

    /** One tree destroyed for good. */
    public record Destroyed(ESObject root, String prefab) {}

    /**
     * The prefab — the script's own, or the one whose object is bound to — is leaving play: thrown away, its mount
     * taken off, its entity ending, its level going, reloaded. Told before any of its components stops, so a script on
     * it still hears it.
     */
    public static final ESEvent<ESObject, Ended> ON_END_PLAY = event(
                    "es:prefab/end_play", "es.event.prefab.end_play", Ended.class)
            .subscriber((object, listener) -> {
                PrefabInstance tree = object.tree();
                return tree == null ? Subscription.NONE : tree.onEndPlay(listener);
            })
            .param("root", ESObject.class, "es.event.param.root", Ended::root)
            .param("prefab", String.class, "es.event.param.prefab", Ended::prefab)
            .param("reason", EndPlayReason.class, "es.event.param.end_play_reason", Ended::reason)
            .build();

    /**
     * The prefab is destroyed for good — thrown away, its mount taken off, its entity destroyed — not unloaded or
     * reloaded. Told right after {@link #ON_END_PLAY}; alone for one destroyed before it began play.
     */
    public static final ESEvent<ESObject, Destroyed> ON_DESTROYED = event(
                    "es:prefab/destroyed", "es.event.prefab.destroyed", Destroyed.class)
            .subscriber((object, listener) -> {
                PrefabInstance tree = object.tree();
                return tree == null ? Subscription.NONE : tree.onDestroyed(listener);
            })
            .param("root", ESObject.class, "es.event.param.root", Destroyed::root)
            .param("prefab", String.class, "es.event.param.prefab", Destroyed::prefab)
            .build();

    private static <P> ESEvent.Builder<ESObject, P> event(String id, String key, Class<P> payload) {
        return ESEvent.builder(id, key, ESObject.class, payload)
                .docs(key)
                .category("es.event.category.lifecycle")
                .providedBy("es.event.provider.prefab")
                .side(ESEvent.Side.BOTH)
                .locator(ESEventLocators.single(ESObject::root, "es.event.locator.own_prefab"));
    }

    /**
     * Tells {@code tree}'s listeners it is ending if it has begun play, as Unreal's {@code RouteEndPlay} calls
     * {@code EndPlay} only on an actor that has; and destroyed if that is why, begun or not, as Unreal's
     * {@code Destroyed} is.
     */
    static void ended(PrefabInstance tree, EndPlayReason reason) {
        MulticastDelegate<Ended> endPlay = tree.hasBegunPlay() ? tree.endPlayListeners : null;
        MulticastDelegate<Destroyed> destroyed = tree.destroyedListeners;
        boolean destroying = reason == EndPlayReason.DESTROYED;
        if (endPlay == null && (destroyed == null || !destroying)) {
            return;
        }
        String prefab = name(tree.prefabRef());
        if (endPlay != null) {
            endPlay.broadcast(new Ended(tree.root(), prefab, reason));
        }
        if (destroying && destroyed != null) {
            destroyed.broadcast(new Destroyed(tree.root(), prefab));
        }
    }

    private static String name(@Nullable ResourceLocation prefab) {
        return prefab == null ? "" : prefab.toString();
    }
}
