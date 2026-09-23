package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>Where a hit goes</b> — the Java side of doc 32 §3.4's "events are the trunk".
 *
 * <p>Two audiences, in this order:
 * <ol>
 *   <li>the attacker's own tree: every {@link HitReceiver} component on it — the script that runs
 *       {@code On Hit} lives there;</li>
 *   <li>the {@linkplain #addListener global listeners}: an addon that wants every hit in the game,
 *       a test that wants to see one, a debug overlay.</li>
 * </ol>
 *
 * <p>The listener list is copy-on-write because a single-player world is two threads — a client
 * and an integrated server — each producing hits of its own, and neither may see the other's
 * half-added listener. A listener that throws is logged and the rest still hear the hit: one
 * addon's bug must not silence a fight.
 *
 * <p>⚠️ <b>Both sides publish.</b> The client sweeps its own windows for what it may do on its
 * own — a spark, a sound. A listener that deals damage, or does anything else the server owns,
 * checks {@link Hit#authority()} first; nothing here does it for them, because the query is not
 * the decision (the same rule {@code CollisionQueries} states).
 */
public final class HitEvents {

    /** Somebody who wants every hit, on every side — see the class note about authority. */
    @FunctionalInterface
    public interface Listener {
        void onHit(Hit hit);

        /**
         * <b>A hit that a volume stopped</b>, told to everybody rather than only to the body that
         * stopped it.
         *
         * <p>⚠️ A default, so the commonest listener — one that counts hits — is still a lambda.
         * It was left off the first time, which meant a Java addon or a debug overlay could see
         * every hit in the game and not which of them were blocked, while a <i>script</i> on the
         * defending body could. The point of this layer is that neither route can do something the
         * other cannot.
         *
         * <p>⚠️⚠️ The hit is also delivered through {@link #onHit} — a block is a hit that landed on
         * a volume and was refused, not a separate event. A listener that counted both would count
         * it twice, which is why this one is named for the thing that is extra rather than being a
         * second stream.
         */
        default void onBlocked(Hit hit) {
        }
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private HitEvents() {
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    /**
     * The sink an opening window hands its hits to: the receivers on {@code tree} as they are
     * <b>now</b>, then the global listeners. Collected once per window rather than per hit, because
     * walking a tree for its components is not free and a window's tree does not change while it is
     * open.
     */
    public static AttackWindow.Sink sinkFor(@Nullable PrefabInstance tree) {
        List<HitReceiver> receivers = tree == null ? List.of()
                : tree.root().getComponentsInChildren(HitReceiver.class, new ArrayList<>(2));
        return hit -> {
            // ⚠️⚠️ The whole delivery is inside the hit's context, so that anything the handlers do
            // — an Apply Damage, an effect — is recognisable on the receiving side as <i>this</i>
            // swing rather than as damage from nowhere. That is the single reason a defender can ask
            // which window hit it, which part, and what the payload said; without it the graph on
            // the far end sees only a number arriving.
            try (var scope = HitContext.enter(HitContext.Origin.ATTACK_WINDOW, hit)) {
                for (int i = 0; i < receivers.size(); i++) {
                    deliver(receivers.get(i)::onHit, hit);
                }
                publishBlocked(hit);
                publish(hit);
            }
        };
    }

    /**
     * <b>Tells the body that stopped it</b>, when one did.
     *
     * <p>⚠️⚠️ The <b>target's</b> tree, looked up per hit — unlike the attacker's, which is found
     * once when the window opens. A window sweeps whatever it meets, so there is no one defender to
     * cache, and a shield that only heard about blocks from the last body hit would be worse than
     * silence.
     *
     * <p>⚠️ Blocked only. "Tell me about every hit against me" sounds like the same event and is
     * not: one that landed is {@code On Damaged}'s, which fires once the number is real. A hit that
     * was <i>stopped</i> never produces damage and would otherwise be reported by nothing at all.
     */
    private static void publishBlocked(Hit hit) {
        if (!hit.blocked()) {
            return;
        }
        PrefabInstance tree = hit.targetTree();
        if (tree != null) {
            for (HitReceiver receiver : tree.root().getComponentsInChildren(
                    HitReceiver.class, new ArrayList<>(2))) {
                try {
                    receiver.onBlocked(hit);
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.error("[es] a block receiver threw on {}", hit, e);
                }
            }
        }
        // ⚠️ Outside the tree check: a block by a body that rides no tree is still a block, and a
        // global listener has no reason to care whose volume stopped it.
        for (Listener listener : LISTENERS) {
            try {
                listener.onBlocked(hit);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a block listener threw on {}", hit, e);
            }
        }
    }

    /** Tells the global listeners only — what a hit that arrived from elsewhere (a packet) does. */
    public static void publish(Hit hit) {
        for (Listener listener : LISTENERS) {
            deliver(listener, hit);
        }
    }

    private static void deliver(Listener listener, Hit hit) {
        try {
            listener.onHit(hit);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] a hit listener threw on {}", hit, e);
        }
    }
}
