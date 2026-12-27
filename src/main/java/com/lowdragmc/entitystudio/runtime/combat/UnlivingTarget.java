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
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A gameplay effect landing on something that is not alive and has no ability system — an end crystal, a boat, a
 * minecart, an item frame. As vanilla's melee does, the blow goes to the entity's own {@code hurt()}, which decides
 * what it is: a crystal explodes at any, a boat breaks after enough.
 *
 * <p>Instant effects only, built per hit and thrown away with it: there is no health and no attribute of the entity's
 * own for a lasting effect to hold or tick (vanilla's potions do not go on these either). A living body without an
 * ability system is {@link PlainBodyTarget}'s.
 *
 * <p>The refusals and events a living body gets from its {@code hurt()} are sent here, as no non-living
 * {@code hurt()} sends them: invulnerability, the team gate and On Damage Incoming before the blow, On Any Damage
 * after. A player's effect also passes the gates of a player's own melee first ({@link #playerMayAttack}); anybody
 * else's reaches what vanilla's mobs never hit, as an explosion does (decided in doc 33, the end crystal fix).
 *
 * <p>Its cues play on the entity as on any body ({@link PlainBodySync}), unless the blow took it out of the world: a
 * client has nothing left to play them on.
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
        effects.setListener(new PlainBodySync(body, null));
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
    @Override
    public boolean apply(EffectSpec spec, int sourceId) {
        if (spec == null || spec.def() == null || spec.def().duration().lasts()) {
            return false;
        }
        return effects.apply(spec, sourceId) >= 0;
    }

    @Override
    public boolean damage(float amount, EffectSpec spec) {
        if (!(amount > 0f)) {
            return false;
        }
        EsDamageSource source = EsDamage.effectSource(body, spec, attacker);
        if (source.getEntity() instanceof Player player && !playerMayAttack(player)) {
            return false;
        }
        if (body.isInvulnerableTo(source) || TeamDamageGate.refuses(source, body)) {
            return false;
        }
        var incoming = new DamageEvents.Incoming(DamageEvents.Info.of(body, source, amount));
        if (DamageEvents.publishIncoming(incoming)) {
            return false;
        }
        float arriving = incoming.amount();
        if (!(arriving > 0f)) {
            return true; // taken for nothing: as a living body answers a blow a graph set to 0
        }
        float dealt = EsDamage.deal(body, arriving, source);
        if (dealt > 0f) {
            DamageEvents.publishDamaged(DamageEvents.Info.of(body, source, dealt));
        }
        return source.accepted();
    }

    /**
     * The gates a player's own melee passes before it reaches a thing ({@code Player.attack}): the
     * {@link AttackEntityEvent} protection mods cancel, the entity's {@code isAttackable}, and spawn protection on what
     * hangs on a block ({@code BlockAttachedEntity.skipAttackInteraction}). Not {@code CommonHooks.onPlayerAttackTarget},
     * which also left-clicks the item in the player's hand.
     */
    private boolean playerMayAttack(Player player) {
        if (NeoForge.EVENT_BUS.post(new EffectAttack(player, body)).isCanceled() || !body.isAttackable()) {
            return false;
        }
        return !(body instanceof BlockAttachedEntity hanging) || body.level().mayInteract(player, hanging.getPos());
    }

    /**
     * The gate a player's effect asks of a thing, told apart from a click: what listens for a player's own melee (a
     * protection mod) hears it as one, and what is about the click itself ({@code VanillaRule.MELEE}, a swing's hit
     * on the thing) lets it by.
     */
    public static final class EffectAttack extends AttackEntityEvent {
        public EffectAttack(Player player, Entity target) {
            super(player, target);
        }
    }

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
    public Subscription onTagNewOrRemoved(GameplayTag tag, Runnable changed) {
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
    public Entity body() {
        return body;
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
