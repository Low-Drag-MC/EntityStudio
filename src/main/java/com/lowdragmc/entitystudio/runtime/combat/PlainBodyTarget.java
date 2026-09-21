package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>A gameplay effect landing on a body that has no ability system</b> — a zombie, a cow, another
 * mod's boss.
 *
 * <h2>⚠️⚠️⚠️ Why this has to exist</h2>
 *
 * <p>Because otherwise the whole point of an effect-on-hit evaporates the first time anybody swings
 * at something. In Unreal every actor that fights has an ASC, so a damage GameplayEffect always has
 * somewhere to land; in Minecraft <b>almost nothing does</b> — a character authored here is
 * surrounded by mobs that know nothing about any of this. An attack window that named an effect and
 * silently did nothing to a zombie would be a feature that only works against other authored
 * characters, which is the same mistake {@link PlainBodies} exists to have already not made one
 * layer down ("a window that could only hit our own bodies would look broken the first time anybody
 * tried it").
 *
 * <h2>What it is</h2>
 *
 * <p>A throwaway {@link EffectComponent.EffectTarget} over a vanilla {@code LivingEntity}: its
 * attributes are <b>read out of Minecraft's</b> — armour, toughness, health, attack damage — so a
 * damage formula that captures {@code es:armor} off the target gets the zombie's real armour, and
 * the answer goes back out through {@code hurt()}.
 *
 * <h2>⚠️⚠️ Two lifetimes</h2>
 *
 * <p>{@link #of} builds the throwaway one, for an instant hit. {@link #parked} builds the one
 * {@link PlainBodyEffects} keeps and ticks, because a duration needs an active list, a clock and
 * somewhere to live — and a damage-over-time that worked on authored characters and silently did
 * nothing to a zombie would be a feature with a hole in it the shape of every mob in the game.
 * Routing is {@link #apply}'s, not the caller's: a lasting spec handed to a throwaway parks itself.
 *
 * <h2>⚠️⚠️ What it still cannot do</h2>
 *
 * <ul>
 *   <li><b>Cancel abilities.</b> It has none.</li>
 *   <li><b>Survive a restart.</b> Nothing here is saved, and nothing here is replicated — see
 *       {@link PlainBodyEffects}.</li>
 * </ul>
 */
public final class PlainBodyTarget implements EffectComponent.EffectTarget {

    /**
     * <b>The hit this class is delivering right now</b>, so that Minecraft's own mitigations can be
     * stood down for it — see {@link #isOurComputedHit}.
     *
     * <p>⚠️ Static and unguarded because the whole window is one synchronous {@code hurt()} call on
     * the server thread, exactly like {@code AbilitySystemComponent}'s own marker. A field on the
     * instance would not do: the bridge has no way to reach the instance, which is the point of the
     * instance being throwaway.
     */
    @Nullable
    private static DamageSource computing;

    private final LivingEntity body;
    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);
    private final GameplayTagCountContainer tags = new GameplayTagCountContainer();
    /** Whether {@link PlainBodyEffects} is holding and ticking this one — see {@link #apply}. */
    private final boolean parked;
    /**
     * Who landed the hit this was built for.
     *
     * <p>⚠️ Only a fallback once parked: a parked body is shared by everything that has poisoned it,
     * so {@link #damage} reads the instigator off the spec that is executing and comes here only when
     * that spec names nobody.
     */
    @Nullable
    private final Entity attacker;

    private PlainBodyTarget(LivingEntity body, @Nullable Entity attacker, boolean parked) {
        this.body = body;
        this.attacker = attacker;
        this.parked = parked;
        attributes.grant(AttributeSets.get(AttributeSets.VITALS));
        attributes.grant(AttributeSets.get(AttributeSets.COMBAT));
        reseed();
    }

    /**
     * ⚠️ Read from Minecraft, not from our own defaults, because these are the numbers a formula is
     * about to capture — seeding them from ours would give every zombie in the game a player's
     * armour.
     */
    private void reseed() {
        seed(AttributeSets.MAX_HEALTH, body.getMaxHealth());
        seed(AttributeSets.HEALTH, body.getHealth());
        seed(AttributeSets.ARMOR, (float) body.getArmorValue());
        seed(AttributeSets.ARMOR_TOUGHNESS, read(Attributes.ARMOR_TOUGHNESS));
        seed(AttributeSets.ATTACK_POWER, read(Attributes.ATTACK_DAMAGE));
        seed(AttributeSets.KNOCKBACK_RESISTANCE, read(Attributes.KNOCKBACK_RESISTANCE));
    }

    /**
     * <b>Whether this hit is one we worked out ourselves</b>, on a body with no ability system.
     *
     * <h2>⚠️⚠️⚠️ Why Minecraft's mitigations stand down for it</h2>
     *
     * <p>Because this class <b>seeded the formula with Minecraft's own numbers</b>. A zombie's
     * {@code es:armor} is its real armour value, read out of its attribute map a moment ago — so a
     * formula that captured it has already taken the armour off, and letting {@code actuallyHurt}
     * take it off again reduces the same hit twice. Measured, not reasoned: nine damage against
     * three armour came out as 5.856 instead of 6.
     *
     * <p>⚠️ On a body that <i>has</i> an ability system this is a choice rather than a bug — both
     * armour systems are on by default and {@code es:vanilla_armor} is the dial that turns
     * Minecraft's off. A plain body has no dials, so the framework has to pick, and the only
     * defensible pick is "the formula that just ran with your numbers is the answer".
     */
    public static boolean isOurComputedHit(@Nullable DamageSource source) {
        return computing != null && computing == source;
    }

    /** @return null when there is no plain body here — it is one of ours, or not alive */
    @Nullable
    public static PlainBodyTarget of(@Nullable Entity victim, @Nullable Entity attacker) {
        return victim instanceof LivingEntity living && living.isAlive()
                ? new PlainBodyTarget(living, attacker, false) : null;
    }

    /** The one {@link PlainBodyEffects} keeps and ticks. Call that, not this. */
    static PlainBodyTarget parked(LivingEntity body, @Nullable Entity attacker) {
        return new PlainBodyTarget(body, attacker, true);
    }

    /**
     * Applies {@code spec} to this body.
     *
     * <p>⚠️⚠️ <b>A lasting spec parks itself</b> rather than being refused, and the routing is here
     * rather than at the call sites because there is more than one of them and a future one would
     * have to remember. A throwaway hands the spec to {@link PlainBodyEffects}; the parked body it
     * gets back is the one that keeps it.
     *
     * @return whether anything landed
     */
    public boolean apply(EffectSpec spec, int sourceId) {
        if (spec == null || spec.def() == null) {
            return false;
        }
        if (!parked && spec.def().duration().lasts()) {
            PlainBodyTarget holder = PlainBodyEffects.park(body, attacker);
            if (holder == null) {
                // the only way back here is a client level or a body that died between the sweep
                // and the apply — neither is an authoring mistake worth warning about
                return false;
            }
            return holder.apply(spec, sourceId);
        }
        return effects.apply(spec, sourceId) >= 0;
    }

    /**
     * One tick of the effects parked on this body — {@link PlainBodyEffects} drives it.
     *
     * <p>⚠️⚠️ <b>Minecraft's numbers are re-read first</b>, every tick. They were read once at
     * construction because a throwaway lives for one hit; a parked body outlives the hit that made
     * it, and a periodic formula that captures {@code es:health} would otherwise go on reading the
     * health the mob had when the plague landed — so a poison would compute its bite against a full
     * health bar for its whole duration.
     */
    void tick(float seconds) {
        reseed();
        effects.tick(seconds);
    }

    /** Whether the body is still somewhere this can reach. */
    boolean isAlive() {
        return body.isAlive() && !body.isRemoved();
    }

    /** Nothing left to tick and nothing left to say — the parked entry can go. */
    boolean holdsNothing() {
        return effects.list().isEmpty() && tags.isEmpty();
    }

    private float read(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
        var instance = body.getAttribute(attribute);
        return instance == null ? 0f : (float) instance.getValue();
    }

    private void seed(String id, float value) {
        if (attributes.has(id)) {
            attributes.setBase(id, value);
        }
    }

    @Override
    public AttributeContainer attributes() {
        return attributes;
    }

    /**
     * ⚠️ Real on both lifetimes, and the throwaway one is not pointless: a conditional component
     * reading a tag its own effect just granted has to see it. What the throwaway does not do is
     * outlive the hit, so the tag goes when the object does.
     */
    @Override
    public GameplayTagContainer ownedTags() {
        return tags.explicitTags();
    }

    @Override
    public void addTag(GameplayTag tag, int count) {
        tags.updateCount(tag, count);
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        tags.updateCount(tag, -count);
    }

    /** An additional or conditional effect on a plain body lands on the same body. */
    @Override
    public boolean apply(EffectSpec spec) {
        return apply(spec, 0);
    }

    /** Curing works here too — it is what a parked plague is removed by. */
    @Override
    public int removeMatching(GameplayTagQuery query) {
        return effects.removeMatching(query);
    }

    @Override
    public int cancelAbilities(GameplayTagContainer tags) {
        return 0;
    }

    @Override
    public float random() {
        return body.getRandom().nextFloat();
    }

    @Override
    public List<ActiveEffect> active() {
        return effects.list();
    }

    @Override
    public Level level() {
        return body.level();
    }

    /**
     * ⚠️ The same bridge {@code AbilitySystemComponent} has, and for the same reason: for a
     * {@code LivingEntity} Minecraft owns the health, so damage goes out through {@code hurt()} with
     * the attacker on it — the death message, the kill credit and the aggro all come from there.
     */
    @Override
    public void damage(float amount, EffectSpec spec) {
        Level level = body.level();
        if (level == null) {
            return;
        }
        body.invulnerableTime = 0;
        // ⚠️ The spec's instigator first: a parked body is shared by everything that has poisoned it,
        // so the attacker field names whoever landed the FIRST bite and the kill credit would go to
        // them for ever.
        Entity from = spec == null ? attacker : spec.context().instigator(level);
        DamageSource source = DamageSources.of(level, from == null ? attacker : from, "");
        DamageSource previous = computing;
        computing = source;
        try {
            body.hurt(source, amount);
        } finally {
            computing = previous;
        }
        seed(AttributeSets.HEALTH, body.getHealth());
    }

    @Override
    public void heal(float amount, EffectSpec spec) {
        body.heal(amount);
        seed(AttributeSets.HEALTH, body.getHealth());
    }

    /**
     * ⚠️ A plain body gets the author's shove too, and Minecraft's own is <b>not</b> suppressed here:
     * the suppression lives on an ability system's knockback event handler, and this body has none.
     * So an authored knockback on a vanilla mob lands <i>on top of</i> vanilla's 0.4.
     *
     * <p>Said out loud rather than quietly different, because it is the one place the rule bends.
     * Closing it would mean a global handler keyed on the entity, which is a second source of truth
     * about "whose shove is this" for the sake of a case that reads as slightly-too-much knockback
     * on mobs that have no ability system.
     */
    @Override
    public void knockback(float amount, EffectSpec spec) {
        Level level = body.level();
        if (level == null || amount <= 0f) {
            return;
        }
        Entity from = spec == null ? null : spec.context().instigator(level);
        double dx = from == null ? 0d : from.getX() - body.getX();
        double dz = from == null ? 0d : from.getZ() - body.getZ();
        body.knockback(amount, dx, dz);
    }

    /** Writing {@code es:health} writes the health bar, as it does for one of ours. */
    @Override
    public void writeBase(String attributeId, float value) {
        if (AttributeSets.HEALTH.equals(attributeId)) {
            body.setHealth(value);
            seed(AttributeSets.HEALTH, body.getHealth());
            return;
        }
        EffectComponent.EffectTarget.super.writeBase(attributeId, value);
    }
}
