package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>Where "something walked into this volume" goes</b> — Unreal's
 * {@code OnComponentBeginOverlap} / {@code OnComponentEndOverlap}, as a pair.
 *
 * <h2>⚠️⚠️⚠️ Why this exists rather than being another kind of hit</h2>
 *
 * <p>Because a hit and an overlap are different shapes and only one of them was here. An attack
 * window reports <b>an event that happened</b> — a blade met a body, once, and there is nothing
 * afterwards to report. An overlap is <b>a state</b>: it starts, it lasts, it stops. For one round
 * this layer had only the first, which made {@code On Hit} the sole way to hear about collision at
 * all, and anything that is a state — standing in fire, holding a beam on a target, a trigger you
 * are still inside — had to be faked as a stream of pulses with no way to know when it ended.
 *
 * <p>⚠️ <b>The end is the half that is easy to lose.</b> Unreal says so in a comment on the line
 * that does it: a volume whose events are switched off, or which leaves the world, ends every
 * overlap it was holding. See {@code ColliderComponent.updateOverlaps}.
 *
 * <h2>⚠️ Both sides publish</h2>
 *
 * <p>Colliders are placed on the client and the server alike, so both produce these. A listener
 * that does anything the server owns checks the side itself — the same rule {@code HitEvents}
 * states, and for the same reason: the query is not the decision.
 */
public final class CollisionEvents {

    /** Somebody who wants every overlap in the game — a debug overlay, an addon, a test. */
    public interface Listener {
        void onOverlapBegin(ColliderComponent volume, Entity other);

        void onOverlapEnd(ColliderComponent volume, Entity other);
    }

    /**
     * A component on a volume's own tree that hears its overlaps — what {@code ScriptComponent}
     * implements so a graph's {@code On Overlap} entries can run.
     */
    public interface OverlapReceiver {
        void onOverlapBegin(ColliderComponent volume, Entity other);

        void onOverlapEnd(ColliderComponent volume, Entity other);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private CollisionEvents() {
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** How many global listeners there are — how a leak here would be noticed. */
    public static int listenerCount() {
        return LISTENERS.size();
    }

    public static void publishBegin(ColliderComponent volume, Entity other) {
        publish(volume, other, true);
    }

    public static void publishEnd(ColliderComponent volume, Entity other) {
        publish(volume, other, false);
    }

    /**
     * ⚠️ The receivers are collected <b>per event</b>, not cached per volume as {@code HitEvents}
     * does per window. A window is open for a few frames and its tree cannot change underneath it;
     * a collider reports overlaps for as long as it exists, and a script component added or removed
     * in between would otherwise be heard or not heard for ever after.
     */
    private static void publish(ColliderComponent volume, Entity other, boolean begin) {
        if (volume == null || other == null) {
            return;
        }
        for (OverlapReceiver receiver : receiversOf(volume)) {
            deliver(receiver, volume, other, begin);
        }
        for (Listener listener : LISTENERS) {
            try {
                if (begin) {
                    listener.onOverlapBegin(volume, other);
                } else {
                    listener.onOverlapEnd(volume, other);
                }
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] an overlap listener threw", e);
            }
        }
    }

    private static List<OverlapReceiver> receiversOf(ColliderComponent volume) {
        ESObject owner = volume.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null) {
            return List.of();
        }
        return tree.root().getComponentsInChildren(OverlapReceiver.class, new ArrayList<>(2));
    }

    private static void deliver(OverlapReceiver receiver, ColliderComponent volume,
                                @Nullable Entity other, boolean begin) {
        try {
            if (begin) {
                receiver.onOverlapBegin(volume, other);
            } else {
                receiver.onOverlapEnd(volume, other);
            }
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] an overlap receiver threw", e);
        }
    }
}
