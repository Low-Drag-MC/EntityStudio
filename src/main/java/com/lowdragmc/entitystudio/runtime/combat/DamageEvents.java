package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Damage arriving — to the body that took it, and to the one that dealt it.
 *
 * <p>Beside {@link HitEvents} because a hit is "a swing found somebody", and only our own attacks produce one. Damage
 * is every way health goes down: a vanilla zombie hitting an authored character, fall damage, a creeper, another mod's
 * spell, our own sword. Without this a zombie's hit reached no graph anywhere — the ability system moved a number and
 * nobody was told. Unreal has {@code OnTakeAnyDamage} on every actor, and {@code InstigatedAnyDamage} on whoever dealt
 * it, for exactly this.
 *
 * <p>Two moments, on purpose:
 *
 * <ul>
 *   <li>{@link Incoming} — before, and it can be refused or changed. Minecraft's own
 *       {@code LivingIncomingDamageEvent} is this moment; in Unreal it is an override of {@code TakeDamage}
 *       ({@code APawn::ShouldTakeDamage}), which is C++ there and a graph here.</li>
 *   <li>{@link Info} — after, when the health bar already says it. This is the only moment {@code getHealth()} is the
 *       number a player can see.</li>
 * </ul>
 *
 * <p>Not one event with a flag: "I want to refuse this" and "I want to react to this" need different moments, and a
 * single one would make a reaction that plays a sound either fire for damage that was then cancelled, or arrive too
 * late to stop anything.
 *
 * <p>Changing the amount is not a second armour. Minecraft's mitigations, {@code es:damage_taken} and a body's own
 * incoming effect ({@code incomingDamage}) still work on whatever arrives, later in the same sequence; what an incoming
 * listener changes is what arrives — a headshot doubles the blow, the armour then takes its share of the doubled one.
 * The same for every hit: an effect's formula has worked out the raw number before it arrives here and taken no armour
 * off it.
 *
 * <p>Where the hit is: on the {@link DamageSource} ({@link EsDamageSource}) for ours, and remembered from vanilla's
 * own aiming for an arrow or a player's swing — {@link EsDamage#hitOf} reads both. The rest of the world listens on
 * NeoForge's own {@code LivingIncomingDamageEvent} / {@code LivingDamageEvent.Post} and asks {@link EsDamage} the same
 * questions.
 *
 * <p>Server only. Both Minecraft events these ride on are server-side, so unlike hits and overlaps there is no side to
 * check — if one of these arrives, it is real.
 */
public final class DamageEvents {

    /**
     * One arrival of damage.
     *
     * @param victim a living body, or one with an ability system and no {@code hurt()} — a {@code StudioEntity} prop,
     *               told {@link Incoming} by its ability system ({@code AbilitySystemComponent.damage}) — or something
     *               not alive an effect's damage reached, told by {@link UnlivingTarget}
     * @param amount what arrived — before this body's own mitigations for {@link Incoming}, what got
     *               through them after
     * @param hit    where it landed on the victim ({@link EsDamage#hitOf}); null for a creeper, for fall
     *               damage, for a mob's melee
     */
    public record Info(Entity victim, DamageSource source, float amount, @Nullable HitResult hit) {

        public static Info of(Entity victim, DamageSource source, float amount) {
            return new Info(victim, source, amount, EsDamage.hitOf(source, victim));
        }

        /** Who is responsible — Unreal's instigator, the source's causing entity: an arrow's shooter. */
        @Nullable
        public Entity attacker() {
            return source.getEntity();
        }

        /** What did it — Unreal's {@code DamageCauser}, the source's direct entity: the arrow itself. */
        @Nullable
        public Entity causer() {
            return source.getDirectEntity();
        }

        public EsDamageSource.Origin origin() {
            return EsDamage.origin(source);
        }

        /** The damage type's id — {@code minecraft:arrow}, {@code minecraft:player_attack}. */
        public String damageType() {
            return source.typeHolder()
                    .unwrapKey()
                    .map(key -> key.location().toString())
                    .orElse("");
        }

        /** The struck volume's object name — {@code Head}, {@code Chest} — or empty. */
        public String partName() {
            return hit == null ? "" : hit.partName();
        }

        /** The attack of ours behind it, or null. */
        @Nullable
        public AttackInfo attack() {
            return EsDamage.attackOf(source);
        }

        /** That attack's Name — the window's — or empty. */
        public String window() {
            AttackInfo attack = attack();
            return attack == null ? "" : attack.name();
        }

        @Nullable
        public RadialDamage radial() {
            return EsDamage.radialOf(source);
        }

        /** A blast's: Unreal's {@code FRadialDamageEvent}. */
        public boolean isRadial() {
            return radial() != null;
        }

        /** Landed somewhere and not a blast: Unreal's {@code FPointDamageEvent}. */
        public boolean isPoint() {
            return hit != null && !isRadial();
        }

        /** Which way it travelled — {@link EsDamage#directionOf}. */
        public Vec3 direction() {
            return EsDamage.directionOf(source, victim);
        }
    }

    /**
     * {@link Info} before it happens, which can still be refused or changed. A script's {@code On Damage Incoming} run
     * is where its functions are offered: Unreal does this in a {@code TakeDamage} override.
     */
    @ScriptClass(category = "es_combat")
    public static final class Incoming {
        private final Info info;
        private float amount;
        private boolean cancelled;

        public Incoming(Info info) {
            this.info = info;
            this.amount = info.amount();
        }

        public Info info() {
            return info;
        }

        /**
         * What is about to arrive, with every Set Damage so far — this graph's own included. The event's Amount pin
         * keeps the number this graph's run started with.
         */
        @ScriptCallable(name = "getDamage", pure = true)
        public float amount() {
            return amount;
        }

        /**
         * Changes what arrives — Minecraft's own event is given the new number. Not-a-number is refused: a health of
         * NaN is a body that can never die.
         */
        public void setAmount(float amount) {
            if (Float.isNaN(amount)) {
                WarnOnce.warn("damage-nan", "a damage listener set the amount to not-a-number — ignored");
                return;
            }
            this.amount = amount;
        }

        /**
         * Changes the damage being offered: a headshot doubling the blow, a guard halving it.
         *
         * <p>Not a second armour: Minecraft's mitigations, this body's damage taken and its own incoming effect still
         * work on the new number, after this. Never below zero — a negative blow would heal.
         *
         * @param amount what arrives instead. Read the entry's Amount to scale it
         */
        @ScriptCallable(name = "setDamage")
        public void setDamageFromScript(float amount) {
            setAmount(Math.max(0f, amount));
        }

        /** Whether a listener changed the number. */
        public boolean changed() {
            return amount != info.amount();
        }

        /**
         * Refuses the damage being offered outright — Minecraft's own event is cancelled.
         *
         * @implNote A function rather than a second exec pin on the entry, because refusing is a decision the graph
         * reaches — after a tag check, a stamina check, a parry window — and an entry pin would have to be wired before
         * any of that could be asked.
         */
        @ScriptCallable(name = "cancelDamage")
        public void cancel() {
            cancelled = true;
        }

        public boolean cancelled() {
            return cancelled;
        }
    }

    private DamageEvents() {}

    /**
     * Damage about to arrive: the victim's {@code Body#onDamageIncoming} listeners.
     *
     * <p>Subscribed on the victim's entity, not on a tree: every tree it wears hears it, and so does a plain Minecraft
     * mob anybody subscribed to — a character can want a hit reaction without a single attribute on it, which is why
     * this is not a feature of the ability system.
     *
     * <p>And an attack, refused or not: both sides are put in combat as the tick ends ({@link InCombat}).
     *
     * @return whether anything refused it
     */
    public static boolean publishIncoming(Incoming incoming) {
        BodyEvents victim = Body.events(incoming.info().victim());
        if (victim != null) {
            victim.damageIncoming.broadcast(incoming);
        }
        InCombat.attacked(incoming.info());
        return incoming.cancelled();
    }

    /**
     * Damage that arrived, in Unreal's order ({@code AActor::TakeDamage}): the victim's {@code Body#onPointDamage} or
     * {@code Body#onRadialDamage} when it was one, then its {@code Body#onAnyDamage}, then the attacker's
     * {@code Body#onInstigatedAnyDamage}.
     *
     * <p>Nothing got through, nobody is told — Unreal's {@code if (ActualDamage != 0.f)} in the same function.
     * Minecraft posts its own event for a hit a raised shield or absorption hearts took all of, and a hit reaction that
     * plays on that is a flinch at nothing.
     */
    public static void publishDamaged(Info info) {
        if (info.amount() == 0f) {
            return;
        }
        BodyEvents victim = Body.events(info.victim());
        if (victim != null) {
            if (info.isRadial()) {
                victim.radialDamage.broadcast(info);
            } else if (info.isPoint()) {
                victim.pointDamage.broadcast(info);
            }
            victim.anyDamage.broadcast(info);
        }
        BodyEvents attacker = Body.events(info.attacker());
        if (attacker != null) {
            attacker.instigatedAnyDamage.broadcast(info);
        }
        // a living body's number comes from Minecraft's own event, which also tells what absorption took
        DamageNumbers.damagedUnliving(info);
    }
}
