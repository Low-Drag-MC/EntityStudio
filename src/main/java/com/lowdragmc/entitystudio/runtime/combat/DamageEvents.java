package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>Damage arriving, from the receiving body's point of view</b> — the half {@link HitEvents} is
 * not.
 *
 * <h2>⚠️⚠️⚠️ Why both exist</h2>
 *
 * <p>{@code HitEvents} answers <i>"my swing found somebody"</i> and is delivered to the
 * <b>attacker's</b> tree ({@code sinkFor}, whose own note says "We are the attacker here"). Nothing
 * delivered anything to the body being hit, so for one round a graph could be written for every
 * attack a character makes and <b>none</b> of the attacks made against it: no hit reaction, no
 * poise, no stagger, no parry, no aggro, no hit effect.
 *
 * <p>And it was worse than a missing event, because the half that did exist only fired for
 * <i>our</i> attacks. A vanilla zombie hitting an authored character produced nothing at all
 * anywhere — the ability system moved a number and no graph was told. Unreal has
 * {@code OnTakeAnyDamage} / {@code OnTakePointDamage} on every actor for exactly this.
 *
 * <h2>Two moments, on purpose</h2>
 *
 * <ul>
 *   <li>{@link Incoming} — <b>before</b>, and it can be refused. Minecraft's own
 *       {@code LivingIncomingDamageEvent} is cancellable and this is that moment.</li>
 *   <li>{@link Info} — <b>after</b>, when the health bar already says it. This is the only moment
 *       {@code getHealth()} is the number a player can see.</li>
 * </ul>
 *
 * <p>⚠️ They are not one event with a flag. "I want to refuse this" and "I want to react to this"
 * need different moments, and a single one would make a reaction that plays a sound either fire for
 * damage that was then cancelled, or arrive too late to stop anything.
 *
 * <p>⚠️⚠️ <b>Read-only apart from the refusal.</b> There is deliberately no "set the amount": the
 * number is the effect formula's to decide ({@code incomingDamage}, the vanilla mitigation dials),
 * and a second place to change it would be two subsystems quietly disagreeing about a body's armour.
 * Unreal's {@code OnTakeAnyDamage} is read-only for the same reason; mitigation there is a C++
 * override, here it is the formula.
 *
 * <h2>Server only</h2>
 *
 * <p>Damage is the authority's. Both Minecraft events these ride on are server-side, so unlike
 * {@code HitEvents} and {@code CollisionEvents} there is no side to check — if one of these arrives,
 * it is real.
 */
public final class DamageEvents {

    /**
     * One arrival of damage.
     *
     * @param origin what produced it — {@link HitContext.Origin#VANILLA} for the world's own
     * @param hit    the attack window's hit behind it, when there was one. Null for a creeper, for
     *               fall damage, and for an effect nobody swung for.
     */
    public record Info(LivingEntity victim, @Nullable Entity attacker, float amount,
                       HitContext.Origin origin, @Nullable Hit hit, DamageSource source) {

        /** The hurt volume's object name, when an attack window named one — {@code Head}, {@code Chest}. */
        public String partName() {
            return hit == null ? "" : hit.targetPartName();
        }
    }

    /** {@link Info} before it happens, which can still be refused. */
    public static final class Incoming {
        private final Info info;
        private boolean cancelled;

        public Incoming(Info info) {
            this.info = info;
        }

        public Info info() {
            return info;
        }

        /** Refuses the damage outright — Minecraft's own event is cancelled. */
        public void cancel() {
            cancelled = true;
        }

        public boolean cancelled() {
            return cancelled;
        }
    }

    /** A component on the receiving body's own tree — what {@code ScriptComponent} implements. */
    public interface Receiver {
        void onDamageIncoming(Incoming incoming);

        void onDamaged(Info info);
    }

    /** Somebody who wants every arrival in the game — an addon, a debug overlay, a test. */
    public interface Listener {
        default void onDamageIncoming(Incoming incoming) {
        }

        default void onDamaged(Info info) {
        }
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private DamageEvents() {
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

    /** @return whether anything refused it */
    public static boolean publishIncoming(Incoming incoming) {
        for (Receiver receiver : receiversOf(incoming.info().victim())) {
            try {
                receiver.onDamageIncoming(incoming);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a damage receiver threw", e);
            }
        }
        for (Listener listener : LISTENERS) {
            try {
                listener.onDamageIncoming(incoming);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a damage listener threw", e);
            }
        }
        return incoming.cancelled();
    }

    public static void publishDamaged(Info info) {
        for (Receiver receiver : receiversOf(info.victim())) {
            try {
                receiver.onDamaged(info);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a damage receiver threw", e);
            }
        }
        for (Listener listener : LISTENERS) {
            try {
                listener.onDamaged(info);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a damage listener threw", e);
            }
        }
    }

    /**
     * ⚠️ Every tree the body is wearing, not just the one carrying an ability system: a character
     * can be hit and want to react without having a single attribute on it, and tying this to the
     * ability system would have made "react to being hit" a GAS feature.
     */
    private static List<Receiver> receiversOf(@Nullable LivingEntity victim) {
        ESEntityRuntime runtime = victim == null ? null : ESEntityRuntime.of(victim);
        return runtime == null ? List.of() : runtime.findAll(Receiver.class, new ArrayList<>(1));
    }
}
