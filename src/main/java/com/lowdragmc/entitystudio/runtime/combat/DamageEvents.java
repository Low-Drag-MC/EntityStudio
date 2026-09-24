package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Damage arriving</b> — to the body that took it, and to the one that dealt it.
 *
 * <h2>⚠️⚠️⚠️ Why this exists beside {@link HitEvents}</h2>
 *
 * <p>A hit is <i>"a swing found somebody"</i> and only our own attacks produce one. Damage is every
 * way health goes down: a vanilla zombie hitting an authored character, fall damage, a creeper,
 * another mod's spell, our own sword. For one round a zombie's hit reached no graph anywhere — the
 * ability system moved a number and nobody was told. Unreal has {@code OnTakeAnyDamage} on every
 * actor, and {@code InstigatedAnyDamage} on whoever dealt it, for exactly this.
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
 * <p>Damage is the authority's. Both Minecraft events these ride on are server-side, so unlike hits
 * and overlaps there is no side to check — if one of these arrives, it is real.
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

    private DamageEvents() {
    }

    /**
     * Damage about to arrive: the victim's {@code Body#onDamageIncoming} listeners, then the bus.
     *
     * <p>⚠️ Subscribed on the victim's <b>entity</b>, not on a tree: every tree it wears hears it, and
     * so does a plain Minecraft mob anybody subscribed to — a character can want a hit reaction
     * without a single attribute on it, which is why this is not a feature of the ability system.
     *
     * @return whether anything refused it
     */
    public static boolean publishIncoming(Incoming incoming) {
        BodyEvents victim = Body.events(incoming.info().victim());
        if (victim != null) {
            victim.damageIncoming.broadcast(incoming);
        }
        BodyEvents.post(new EsDamageEvent.Incoming(incoming));
        return incoming.cancelled();
    }

    /**
     * Damage that arrived: the victim's {@code Body#onAnyDamage}, then the attacker's
     * {@code Body#onInstigatedAnyDamage} — Unreal tells both (the victim's {@code OnTakeAnyDamage} and
     * the instigating controller's {@code InstigatedAnyDamage}, {@code Actor.cpp:3468–3477}) — then
     * the bus.
     *
     * <p>⚠️ <b>Nothing got through, nobody is told</b> — Unreal's {@code if (ActualDamage != 0.f)}
     * ({@code Actor.cpp:3470}). Minecraft posts its own event for a hit a raised shield or absorption
     * hearts took all of, and a hit reaction that plays on that is a flinch at nothing.
     */
    public static void publishDamaged(Info info) {
        if (info.amount() == 0f) {
            return;
        }
        BodyEvents victim = Body.events(info.victim());
        if (victim != null) {
            victim.anyDamage.broadcast(info);
        }
        BodyEvents attacker = Body.events(info.attacker());
        if (attacker != null) {
            attacker.instigatedAnyDamage.broadcast(info);
        }
        BodyEvents.post(new EsDamageEvent.Post(info));
    }
}
