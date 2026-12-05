package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A gameplay effect landing on something that is not alive and has no ability system — an end crystal, a boat, a
 * minecart, an item frame, a painting. Vanilla's melee hurts whatever it meets, and so does an effect's damage: the
 * formula runs here, as its {@code es:damage} has to be written somewhere, and what it comes to goes to the entity's own
 * {@code hurt()}, which decides what a blow is to it — a crystal explodes at any, a boat breaks after enough.
 *
 * <p>Instant effects only, built per hit and thrown away with it. There is no health and there are no attributes of the
 * entity's own, so a lasting effect has nothing to hold or tick — as vanilla's potions do not go on these either — and
 * is not kept; a heal or an attribute's change is nothing to it. A living body without an ability system is
 * {@link PlainBodyTarget}'s.
 *
 * <p>The blow is refused as a living body's is before it lands — by the entity ({@code isInvulnerableTo}), by the
 * attacker's side ({@link TeamDamageGate}), by its On Damage Incoming — and told once it landed (On Any Damage, the
 * attacker's On Instigated Any Damage): for a living body those come with its {@code hurt()}'s events, which only a
 * living body's {@code hurt()} sends.
 */
public final class UnlivingTarget implements EffectComponent.EffectTarget {

    private final Entity body;

    @Nullable
    private final Entity attacker;

    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);
    private final GameplayTagCountContainer tags = new GameplayTagCountContainer();

    private UnlivingTarget(Entity body, @Nullable Entity attacker) {
        this.body = body;
        this.attacker = attacker;
        // where a formula writes its es:damage; none of the numbers are the entity's
        attributes.grant(AttributeSets.get(AttributeSets.COMBAT));
    }

    /**
     * @return null for a living body ({@link PlainBodyTarget}'s), one that is gone, or on a client — damage is the
     *         server's
     */
    @Nullable
    public static UnlivingTarget of(@Nullable Entity victim, @Nullable Entity attacker) {
        if (victim == null
                || victim instanceof LivingEntity
                || victim.isRemoved()
                || victim.level().isClientSide()) {
            return null;
        }
        return new UnlivingTarget(victim, attacker);
    }

    /**
     * Applies {@code spec} to the entity — an instant one; a lasting one is not kept (see the class).
     *
     * @return whether anything landed
     */
    public boolean apply(EffectSpec spec, int sourceId) {
        if (spec == null || spec.def() == null || spec.def().duration().lasts()) {
            return false;
        }
        return effects.apply(spec, sourceId) >= 0;
    }

    @Override
    public void damage(float amount, EffectSpec spec) {
        EsDamageSource source = EsDamage.effectSource(body, spec, attacker);
        // the refusals in a living body's order: the entity's own, as hurt() asks first, then the team's
        if (body.isInvulnerableTo(source) || TeamDamageGate.refuses(source, body)) {
            return;
        }
        var incoming = new DamageEvents.Incoming(DamageEvents.Info.of(body, source, amount));
        if (DamageEvents.publishIncoming(incoming)) {
            return;
        }
        float arriving = incoming.amount();
        if (!(arriving > 0f)) {
            return;
        }
        float dealt = EsDamage.deal(body, arriving, source);
        if (dealt > 0f) {
            DamageEvents.publishDamaged(DamageEvents.Info.of(body, source, dealt));
        }
    }

    /** Nothing to heal. */
    @Override
    public void heal(float amount, EffectSpec spec) {}

    @Override
    public AttributeContainer attributes() {
        return attributes;
    }

    /** What the effect being applied granted, for its own conditional components to read; gone with this object. */
    @Override
    public GameplayTagContainer ownedTags() {
        return tags.explicitTags();
    }

    @Override
    public Runnable onTagNewOrRemoved(GameplayTag tag, Runnable changed) {
        GameplayTagCountContainer.Registration registration = tags.addListener(
                tag, GameplayTagCountContainer.EventType.NEW_OR_REMOVED, (moved, now, was) -> changed.run());
        return () -> tags.removeListener(registration);
    }

    @Override
    public void addTag(GameplayTag tag, int count) {
        tags.updateCount(tag, count);
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        tags.updateCount(tag, -count);
    }

    /** An additional or conditional effect lands on the same entity. */
    @Override
    public boolean apply(EffectSpec spec) {
        return apply(spec, 0);
    }

    @Override
    public int removeMatching(EffectQuery query, @Nullable String sparedId) {
        return effects.removeMatching(query, sparedId);
    }

    @Override
    public int cancelAbilities(GameplayTagContainer tags, GameplayTagContainer except) {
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

    /** As an ability system's: the instigator's ability system's tags as they are now; none for one that has none. */
    @Override
    @Nullable
    public GameplayTagContainer instigatorTags(EffectContext context) {
        if (context.instigatorId() == 0) {
            return null;
        }
        var from = AbilitySystems.of(context.instigator(body.level()));
        return from == null ? new GameplayTagContainer() : from.ownedTags();
    }
}
