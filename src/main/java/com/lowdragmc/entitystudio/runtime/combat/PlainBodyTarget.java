package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge;
import com.lowdragmc.entitystudio.runtime.ability.VanillaMobEffectHolds;
import com.lowdragmc.entitystudio.runtime.ability.VanillaStates;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A gameplay effect landing on a body that has no ability system — a zombie, a cow, another mod's boss.
 *
 * <p>Without it an effect-on-hit means nothing the first time anybody swings at something. In Unreal every actor that
 * fights has an ASC, so a damage GameplayEffect always has somewhere to land; in Minecraft almost nothing does — a
 * character authored here is surrounded by mobs that know nothing about any of this. An attack window that named an
 * effect and silently did nothing to a zombie would be a feature that only works against other authored characters,
 * the mistake the collision layer's bodies (doc 41 §3.4) exist to avoid one layer down.
 *
 * <p>A throwaway {@link EffectComponent.EffectTarget} over a vanilla {@code LivingEntity}: its attributes are read out
 * of Minecraft's — armour, toughness, health, attack damage — so a damage formula that captures {@code es:armor} off
 * the target gets the zombie's real armour, and the answer goes back out through {@code hurt()}, where Minecraft's
 * armour reduces it as it reduces any hit on any body.
 *
 * <p>Two lifetimes. {@link #parked} builds the one {@link PlainBodyEffects} keeps and ticks, because a duration needs
 * an active list, a clock and somewhere to live; {@link #of} hands that one out while the body has it, so an instant hit
 * sees what the lasting effects made of the body, and otherwise builds a throwaway for the one hit. Routing is
 * {@link #apply}'s, not the caller's: a lasting spec handed to a throwaway parks itself.
 *
 * <p>The parked one stands for the body as an ability system would: what its effects make of the attributes is pushed
 * onto Minecraft's ({@link VanillaAttributeBridge}), its {@code state.invulnerable} refuses hits
 * ({@code VanillaDamageBridge}, through {@link BodyTags}) and its {@code state.super_armor} pushes
 * ({@link VanillaAttributeBridge#holdFirm}), its
 * {@code es:damage_taken} scales what gets through the armour, and taking the last of its health is a death. What its
 * effects block and cancel reaches what the body does on its own, all of which counts as an attack
 * ({@link VanillaActions}); and Minecraft's own states of it are its tags too ({@link VanillaStates}).
 *
 * <p>Its effects' cues and the tags a parked one holds are told to the clients ({@link PlainBodySync}). What it still
 * cannot do is survive a restart: nothing here is saved.
 */
public final class PlainBodyTarget implements EffectComponent.EffectTarget {

    private final LivingEntity body;
    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);
    private final GameplayTagCountContainer tags = new GameplayTagCountContainer();
    /** The share of {@link #tags} its effects' cues hold, which each client counts for itself. */
    private final GameplayTagCountContainer cueTags = new GameplayTagCountContainer();

    private final PlainBodySync sync;
    /** What its effects block, counted — as an ability system's {@code effectBlockedAbilityTags}. */
    private final GameplayTagCountContainer blockedAbilityTags = new GameplayTagCountContainer();
    /** What its effects block with an exception, one entry per awake effect — as an ability system's. */
    private final List<AbilitySystemComponent.ExceptedBlock> exceptedBlocks = new ArrayList<>(0);
    /** Which of Minecraft's own states it is in, as {@link #tags}. */
    private final VanillaStates.Held vanillaStates = new VanillaStates.Held();
    /** What everybody but us has on the body's attributes, kept from one tick to the next. */
    private final VanillaAttributeBridge.Totals totals = new VanillaAttributeBridge.Totals();

    private final VanillaMobEffectHolds vanillaMobEffects;
    /** Whether {@link PlainBodyEffects} is holding and ticking this one — see {@link #apply}. */
    private final boolean parked;
    /** Whether the last {@link #tick} pushed because its effects held a modifier. */
    private boolean pushed;
    /**
     * Who landed the hit this was built for, when its effect's spec names nobody. Null once parked: that is shared by
     * everything on the body, and outlives who first struck it.
     */
    @Nullable
    private final Entity attacker;

    private PlainBodyTarget(LivingEntity body, @Nullable Entity attacker, boolean parked) {
        this.body = body;
        this.attacker = attacker;
        this.parked = parked;
        this.sync = new PlainBodySync(body, parked ? this : null);
        effects.setListener(sync);
        this.vanillaMobEffects = new VanillaMobEffectHolds(() -> body, this::reconcileVanillaStates);
        attributes.grant(AttributeSets.get(AttributeSets.VITALS));
        attributes.grant(AttributeSets.get(AttributeSets.COMBAT));
        reseed();
        if (parked) {
            // what its lasting effects make of it is Minecraft's too while they last, as on a body with an ability
            // system: a zombie an effect took armour from has less armour against a sword, and a slowed one walks
            // slower
            attributes.addListener((owner, def, before, now) ->
                    VanillaAttributeBridge.onChanged(attributes, body, def.id(), true, totals));
            // and its super armour holds Minecraft's knockback resistance from the moment it comes to the moment it
            // goes
            tags.addListener(
                    EsGameplayTags.STATE_SUPER_ARMOR,
                    GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                    (tag, count, was) -> holdFirm());
            // any count: a tag a cue holds too comes and goes with neither crossing zero
            tags.addListener(
                    GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE, (tag, count, was) -> sync.tagsMoved());
            // the states of Minecraft's it was in already
            sync.tagsMoved();
        }
    }

    /** {@link VanillaAttributeBridge#holdFirm} as this holds super armour now. */
    private void holdFirm() {
        VanillaAttributeBridge.holdFirm(body, tags.hasTag(EsGameplayTags.STATE_SUPER_ARMOR) && isAlive());
    }

    /**
     * Read from Minecraft, not from our own defaults, because these are the numbers a formula is about to capture —
     * seeding them from ours would give every zombie in the game a player's armour. What everybody but us makes them
     * ({@link VanillaAttributeBridge#withoutOurs}): a parked body's own effects are on Minecraft's numbers too, and
     * reading them back into the base would count them twice.
     */
    private void reseed() {
        seed(AttributeSets.MAX_HEALTH, read(AttributeSets.MAX_HEALTH));
        seed(AttributeSets.HEALTH, body.getHealth());
        seed(AttributeSets.ARMOR, read(AttributeSets.ARMOR));
        seed(AttributeSets.ARMOR_TOUGHNESS, read(AttributeSets.ARMOR_TOUGHNESS));
        seed(AttributeSets.ATTACK_POWER, read(AttributeSets.ATTACK_POWER));
        seed(AttributeSets.KNOCKBACK_RESISTANCE, read(AttributeSets.KNOCKBACK_RESISTANCE));
        reconcileVanillaStates();
    }

    private void reconcileVanillaStates() {
        vanillaStates.reconcile(body, (tag, held) -> tags.updateCount(tag, held ? 1 : -1));
    }

    /**
     * The body's lasting effects when it has some — so an instant hit sees what they made of it, the armour a debuff
     * took and the tags they hold — or else a throwaway for this one hit.
     *
     * @return null when there is no plain body here — it is one of ours, not alive, or a client's copy
     */
    @Nullable
    public static PlainBodyTarget of(@Nullable Entity victim, @Nullable Entity attacker) {
        if (!(victim instanceof LivingEntity living)
                || !living.isAlive()
                || living.level().isClientSide()) {
            return null;
        }
        PlainBodyTarget parked = PlainBodyEffects.of(living);
        return parked != null ? parked : new PlainBodyTarget(living, attacker, false);
    }

    /**
     * Applies {@code spec} to a body with no ability system: a living one through this, anything else through
     * {@link UnlivingTarget} — an end crystal, a boat — which takes an instant effect's damage and keeps nothing.
     *
     * @return whether anything landed
     */
    public static boolean applyTo(@Nullable Entity victim, @Nullable Entity attacker, EffectSpec spec, int sourceId) {
        return landOn(victim, attacker, spec, sourceId) >= 0;
    }

    /** {@link #applyTo}, answering what {@link ActiveEffects#apply} does: a handle, 0 for an instant one, -1 for none. */
    public static int landOn(@Nullable Entity victim, @Nullable Entity attacker, EffectSpec spec, int sourceId) {
        PlainBodyTarget living = of(victim, attacker);
        if (living != null) {
            return living.land(spec, sourceId);
        }
        UnlivingTarget thing = UnlivingTarget.of(victim, attacker);
        return thing != null && thing.apply(spec, sourceId) ? 0 : -1;
    }

    /** The one {@link PlainBodyEffects} keeps and ticks. Call that, not this. */
    static PlainBodyTarget parked(LivingEntity body) {
        return new PlainBodyTarget(body, null, true);
    }

    /**
     * Applies {@code spec} to this body.
     *
     * <p>A lasting spec parks itself rather than being refused, and the routing is here rather than at the call sites
     * because there is more than one of them and a future one would have to remember. A throwaway hands the spec to
     * {@link PlainBodyEffects}; the parked body it gets back is the one that keeps it.
     *
     * @return whether anything landed
     */
    @Override
    public boolean apply(EffectSpec spec, int sourceId) {
        return land(spec, sourceId) >= 0;
    }

    private int land(EffectSpec spec, int sourceId) {
        if (spec == null || spec.def() == null) {
            return -1;
        }
        if (!parked && spec.def().duration().lasts()) {
            PlainBodyTarget holder = PlainBodyEffects.park(body);
            if (holder == null) {
                // the only way back here is a client level or a body that died between the sweep and the apply —
                // neither is an authoring mistake worth warning about
                return -1;
            }
            return holder.land(spec, sourceId);
        }
        if (parked) {
            // the numbers as they are now, for the formula about to capture them — not as they were at the last tick
            reseed();
        }
        return effects.apply(spec, sourceId);
    }

    /**
     * One tick of the effects parked on this body — {@link PlainBodyEffects} drives it.
     *
     * <p>Minecraft's numbers are re-read first, every tick. They were read once at construction because a throwaway
     * lives for one hit; a parked body outlives the hit that made it, and a periodic formula that captures
     * {@code es:health} would otherwise go on reading the health the mob had when the plague landed — so a poison would
     * compute its bite against a full health bar for its whole duration.
     *
     * <p>And ours pushed again, every tick its effects hold a modifier and one more after the last went: a change of
     * Minecraft's that leaves our number where it was (armour put on under an effect holding it at 0) tells nobody, and
     * the push has to follow it. Not otherwise — a body parked for a state alone (every fight parks both sides, for
     * {@code state.in_combat}) has nothing of ours on Minecraft's numbers to push.
     */
    void tick(float seconds) {
        reseed();
        boolean holding = attributes.hasModifiers();
        if (holding || pushed) {
            VanillaAttributeBridge.pushAll(attributes, body, totals);
        }
        pushed = holding;
        holdFirm();
        effects.tick(seconds);
    }

    @Override
    public LivingEntity body() {
        return body;
    }

    /** Whether the body is still somewhere this can reach. */
    boolean isAlive() {
        return body.isAlive() && !body.isRemoved();
    }

    /**
     * Nothing left to tick and nothing left to say — the parked entry can go. Minecraft's own states do not keep it: a
     * mob that shrugs off fire would otherwise stay parked for as long as it stood in lava.
     */
    boolean holdsNothing() {
        if (!effects.list().isEmpty()) {
            return false;
        }
        boolean[] ours = {false};
        tags.forEachExplicit((tag, count) -> ours[0] |= count > vanillaStates.count(tag));
        return !ours[0];
    }

    /** The parked entry is going: what its effects pushed onto Minecraft's attributes goes with it, super armour's too. */
    void release() {
        VanillaAttributeBridge.withdraw(body);
        sync.release();
    }

    PlainBodySync sync() {
        return sync;
    }

    public VanillaMobEffectHolds vanillaMobEffects() {
        return vanillaMobEffects;
    }

    @Nullable
    ActiveEffect effect(int handle) {
        return effects.byHandle(handle);
    }

    /** What it holds, but for what only its effects' cues hold. */
    GameplayTagContainer tagsBesideCues() {
        if (cueTags.isEmpty()) {
            return ownedTags().frozenCopy();
        }
        GameplayTagContainer own = new GameplayTagContainer();
        tags.forEachExplicit((tag, count) -> {
            if (count > cueTags.explicitCount(tag)) {
                own.add(tag);
            }
        });
        return own.frozenCopy();
    }

    /** The number of Minecraft's that {@code ours} drives, as everybody but us makes it. */
    private float read(String ours) {
        return VanillaAttributeBridge.withoutOurs(body, ours, totals);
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
     * Real on both lifetimes, and the throwaway one is not pointless: a conditional component reading a tag its own
     * effect just granted has to see it. What the throwaway does not do is outlive the hit, so the tag goes when the
     * object does.
     */
    @Override
    public GameplayTagContainer ownedTags() {
        return tags.explicitTags();
    }

    /** {@link ActiveEffects#timeRemaining(GameplayTag, int)} of the effects on it. */
    float secondsLeft(GameplayTag tag) {
        return effects.timeRemaining(tag, tags.count(tag));
    }

    @Override
    public Subscription onTagNewOrRemoved(GameplayTag tag, Runnable changed) {
        GameplayTagCountContainer.Registration registration =
                tags.addListener(tag, GameplayTagCountContainer.EventType.NEW_OR_REMOVED, (moved, now, was) -> {
                    if (gathered != null) {
                        gathered.add(changed);
                    } else {
                        changed.run();
                    }
                });
        return () -> tags.removeListener(registration);
    }

    /** Who the tags coming off together tell ({@link #removeTags}), gathered as their counts move — or null. */
    @Nullable
    private List<Runnable> gathered;

    /**
     * As one change, as the ability system's: an effect's granted tags coming off are told once all of them are off
     * (Unreal's {@code UpdateTagMap_Internal} takes a container off as one). Told one at a time, an effect requiring
     * one of them and ignoring another woke for a moment between the two.
     */
    @Override
    public void removeTags(GameplayTagContainer tags) {
        if (gathered != null) {
            for (GameplayTag tag : tags) {
                removeTag(tag, 1);
            }
            return;
        }
        List<Runnable> held = new ArrayList<>(0);
        gathered = held;
        try {
            for (GameplayTag tag : tags) {
                removeTag(tag, 1);
            }
        } finally {
            gathered = null;
        }
        for (Runnable telling : held) {
            telling.run();
        }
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
    public void addCueTag(GameplayTag tag) {
        cueTags.updateCount(tag, 1);
        addTag(tag, 1);
    }

    @Override
    public void removeCueTag(GameplayTag tag) {
        cueTags.updateCount(tag, -1);
        removeTag(tag, 1);
    }

    /** Curing works here too — it is what a parked plague is removed by. */
    @Override
    public int removeMatching(EffectQuery query, @Nullable String sparedId) {
        return effects.removeMatching(query, sparedId);
    }

    /** Takes the effect with this handle off; whether there was one. */
    public boolean remove(int handle) {
        return effects.remove(handle);
    }

    /** What the body is doing on its own is interrupted ({@link VanillaActions#cancel}). */
    @Override
    public int cancelAbilities(GameplayTagContainer tags, GameplayTagContainer except) {
        return VanillaActions.cancel(body, tags, except);
    }

    @Override
    public void blockAbilitiesWithTags(GameplayTagContainer tags, GameplayTagContainer except, boolean block) {
        if (except == null || except.isEmpty()) {
            blockedAbilityTags.updateCounts(tags, block ? 1 : -1);
        } else if (block) {
            exceptedBlocks.add(new AbilitySystemComponent.ExceptedBlock(tags, except));
        } else {
            exceptedBlocks.remove(new AbilitySystemComponent.ExceptedBlock(tags, except));
        }
    }

    /** Whether its effects block an ability with these asset tags — an ability system's question, asked the same way. */
    public boolean areAbilityTagsBlocked(@Nullable GameplayTagContainer assetTags) {
        if (assetTags == null) {
            return false;
        }
        if (assetTags.hasAny(blockedAbilityTags.explicitTags())) {
            return true;
        }
        for (AbilitySystemComponent.ExceptedBlock block : exceptedBlocks) {
            if (block.blocks(assetTags)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public float random() {
        return body.getRandom().nextFloat();
    }

    /** A zombie slowed by a frost hit is Slowness to vanilla too — held as a body with an ability system holds it. */
    @Override
    public void addVanillaMobEffect(String effectId, int amplifier, @Nullable ActiveEffect source) {
        vanillaMobEffects.add(effectId, amplifier, source);
    }

    @Override
    public void removeVanillaMobEffect(String effectId, int amplifier, ActiveEffect source) {
        vanillaMobEffects.remove(effectId, amplifier, source);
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

    /**
     * The same bridge {@code AbilitySystemComponent} has, and for the same reason: for a {@code LivingEntity}
     * Minecraft owns the health, so damage goes out through {@code hurt()} with the attacker on it — the death message,
     * the kill credit and the aggro all come from there.
     */
    @Override
    public boolean damage(float amount, EffectSpec spec) {
        if (body.level() == null) {
            return false;
        }
        EsDamageSource source = EsDamage.effectSource(body, spec, attacker);
        EsDamage.dealPastCooldown(body, amount, source);
        seed(AttributeSets.HEALTH, body.getHealth());
        return source.accepted();
    }

    @Override
    public void heal(float amount, EffectSpec spec) {
        HealsUnderWay.heal(body, amount, spec);
        seed(AttributeSets.HEALTH, body.getHealth());
    }

    /**
     * The only shove a plain body gets from an effect: an effect's damage is dealt unshoved
     * ({@link EsDamageSource#is}). That rule lives on the source rather than in a knockback handler because this body
     * has no ability system to keep one — when it did, a beam that strikes five times a second pushed what it struck
     * out of its own far end. Not a body that refuses it as an ability system's would ({@link #refusesDisplacement}:
     * kept from harm, or invulnerable through a lasting effect), nor one in super armour ({@link #standsFirm}).
     */
    @Override
    public void knockback(float amount, EffectSpec spec) {
        Level level = body.level();
        if (level == null || amount <= 0f || refusesDisplacement() || standsFirm()) {
            return;
        }
        Entity from = spec == null ? null : spec.context().instigator(level);
        double dx = from == null ? 0d : from.getX() - body.getX();
        double dz = from == null ? 0d : from.getZ() - body.getZ();
        Vec3 before = body.getDeltaMovement();
        body.knockback(amount, dx, dz);
        // a player is sent their own velocity only when marked (ServerEntity.sendChanges); hurt() marks it, and an
        // effect's shove comes with no hurt(). Only a shove that moved it: marked for nothing, the server's stale
        // velocity would be sent over the player's own
        if (!body.getDeltaMovement().equals(before)) {
            body.hurtMarked = true;
        }
    }

    @Override
    public void knockup(float height, EffectSpec spec) {
        if (!refusesDisplacement() && !standsFirm()) {
            Knockups.launch(body, height);
        }
    }

    /** As an ability system's: a body kept from harm, or one holding {@code state.invulnerable}. */
    @Override
    public boolean refusesDisplacement() {
        return Knockups.keptFromHarm(body)
                || ownedTags().hasTag(EsGameplayTags.STATE_INVULNERABLE)
                || PlainBodyEffects.hasTag(body, EsGameplayTags.STATE_INVULNERABLE);
    }

    /**
     * Super armour, as an ability system's: the push skipped, the rest of the effect landing. Read off the parked
     * effects too — a throwaway for an instant hit holds none of the tags the body carries.
     */
    private boolean standsFirm() {
        return ownedTags().hasTag(EsGameplayTags.STATE_SUPER_ARMOR)
                || PlainBodyEffects.hasTag(body, EsGameplayTags.STATE_SUPER_ARMOR);
    }

    /**
     * Writing {@code es:health} writes the health bar, as it does for one of ours — and taking the last of it is a
     * death as it is there: Minecraft's {@code setHealth(0)} alone dies without dying, with no death event, no loot and
     * no kill for whoever did it, the body gone a second later. From the effect writing it, when one is, and the kill
     * its instigator's ({@link EsDamage#creditKill}). No totem saves it: writing the number is not a hit, as
     * {@code /kill} is not. A dead body's is left at nothing, and a NaN refused, as an ability system does.
     */
    @Override
    public void writeBase(String attributeId, float value) {
        if (AttributeSets.HEALTH.equals(attributeId)) {
            float before = body.getHealth();
            if (before <= 0f || Float.isNaN(value)) {
                seed(AttributeSets.HEALTH, before);
                return;
            }
            body.setHealth(value);
            seed(AttributeSets.HEALTH, body.getHealth());
            if (body.isDeadOrDying() && !body.level().isClientSide()) {
                ActiveEffects.ModCallback writing = effects.currentModCallback(AttributeSets.HEALTH);
                DamageSource source = writing == null
                        ? body.damageSources().generic()
                        : EsDamage.effectSource(body, writing.spec(), attacker);
                VanillaDamageBridge.recordPlainBlow(source, before - body.getHealth());
                EsDamage.creditKill(body, source);
                body.die(source);
            }
            return;
        }
        EffectComponent.EffectTarget.super.writeBase(attributeId, value);
    }
}
