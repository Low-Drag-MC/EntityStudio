package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.mixin.LivingEntityInvoker;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Dealing damage and reading where it came from — Unreal's {@code UGameplayStatics} damage functions and
 * {@code FDamageEvent::GetBestHitInfo}, over Minecraft's {@code hurt()} (doc 41 §8.2).
 *
 * <p>Every apply builds an {@link EsDamageSource} and hands it to {@code hurt()}, so the whole of Minecraft's sequence
 * runs — armour, shields, invulnerability frames, the death message, the kill credit — and every NeoForge damage event
 * can read the hit back with {@link #hitOf}.
 *
 * <p>The damage type is Minecraft's own registry ({@code minecraft:magic}, a mod's), not a class as in Unreal:
 * data-driven, and every vanilla rule already reads its tags ({@code bypasses_armor} …). Empty picks the attacker's own
 * kind — a player's {@code player_attack}, a mob's {@code mob_attack}, otherwise {@link #GENERIC}.
 *
 * <p>Server only, as Unreal's are {@code BlueprintAuthorityOnly}: health is the server's, and a call on a client is
 * said once and does nothing.
 */
public final class EsDamage {

    /** Unreal's nudge when a blast goes off exactly on a part's centre (0.01 cm), so the trace has a length. */
    private static final double NUDGE = 1.0E-4;

    /**
     * What an empty damage type is when no living body dealt the hit — one a body put on itself, a trap's, nobody's.
     * Not {@code minecraft:generic}: that one is tagged {@code bypasses_armor}, so who applied an effect decided whether
     * armour counted. Data in {@code data/es/damage_type}, with vanilla's generic death message, and in generic's
     * other tags — {@code no_knockback} (a trap's hit pushes nobody, as before) and {@code neoforge:is_physical} — but
     * not {@code bypasses_armor}, nor so {@code bypasses_shield}, which takes it in.
     */
    public static final ResourceKey<DamageType> GENERIC = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "generic"));

    private EsDamage() {}

    // ---- the type ----

    /**
     * @param id a registered damage type id, or empty for the attacker's own kind
     * @return never null; a type from a mod that is not installed falls back to the attacker's kind,
     *         said once — it should cost the flavour, not the hit
     */
    public static Holder<DamageType> type(Level level, @Nullable Entity attacker, @Nullable String id) {
        Registry<DamageType> registry = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        if (id != null && !id.isBlank()) {
            ResourceLocation location = ResourceLocation.tryParse(id.trim());
            Holder<DamageType> holder = location == null
                    ? null
                    : registry.getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, location))
                            .orElse(null);
            if (holder != null) {
                return holder;
            }
            WarnOnce.warn(
                    "damage-type-" + id,
                    "the damage type '{}' is not registered — falling back to the attacker's own kind",
                    id);
        }
        ResourceKey<DamageType> own = attacker instanceof Player
                ? DamageTypes.PLAYER_ATTACK
                : attacker instanceof LivingEntity ? DamageTypes.MOB_ATTACK : GENERIC;
        return registry.getHolderOrThrow(own);
    }

    // ---- dealing it ----

    /**
     * Unreal's {@code ApplyDamage}: damage with nothing aimed about it.
     *
     * @param instigator who is responsible — the kill credit, the death message, the aggro
     * @param causer     what did it (the arrow, the grenade); null is the instigator
     * @return what got through — see {@link #deal}
     */
    public static float apply(
            Entity target,
            float amount,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType) {
        return apply(target, amount, instigator, causer, damageType, false);
    }

    /**
     * The same, saying whether it hurts the instigator's teammates too ({@link EsDamageSource#hitsAllies()}) — refused
     * otherwise, unless the team lets its members hurt each other ({@code TeamDamageGate}).
     */
    public static float apply(
            Entity target,
            float amount,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType,
            boolean hitsAllies) {
        if (target == null) {
            return 0f;
        }
        return deal(
                target,
                amount,
                EsDamageSource.builder(type(target.level(), instigator, damageType))
                        .instigator(instigator)
                        .causer(causer == null ? instigator : causer)
                        .hitsAllies(hitsAllies)
                        .build());
    }

    /**
     * Unreal's {@code ApplyPointDamage}: damage that landed somewhere — the victim's damage events
     * read the part, the point and the direction.
     *
     * @param hitFromDirection which way the blow travelled; null works it out from the hit
     */
    public static float applyPoint(
            Entity target,
            float amount,
            @Nullable Vec3 hitFromDirection,
            HitResult hitInfo,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType) {
        return applyPoint(target, amount, hitFromDirection, hitInfo, instigator, causer, damageType, false);
    }

    /** The same, saying whether it hurts the instigator's teammates too — see {@link #apply(Entity, float, Entity,
     * Entity, String, boolean)}. */
    public static float applyPoint(
            Entity target,
            float amount,
            @Nullable Vec3 hitFromDirection,
            HitResult hitInfo,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType,
            boolean hitsAllies) {
        return point(target, amount, hitFromDirection, hitInfo, null, instigator, causer, damageType, hitsAllies);
    }

    /**
     * One of our attack's hits, dealt as point damage to what it struck: the victim hears which part,
     * and which attack (its window's Name).
     *
     * @param instigator who is responsible; null is the hit's attacker
     */
    public static float applyPoint(
            Hit hit, float amount, @Nullable Entity instigator, @Nullable Entity causer, @Nullable String damageType) {
        return applyPoint(hit, amount, instigator, causer, damageType, false);
    }

    /**
     * The same, saying whether it hurts the instigator's teammates too — on top of the attack's own Hit Allies, which
     * the hit carries ({@code TeamDamageGate}).
     */
    public static float applyPoint(
            Hit hit,
            float amount,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType,
            boolean hitsAllies) {
        Entity blame = instigator == null ? hit.attacker() : instigator;
        return point(
                hit.target(),
                amount,
                travel(hit.result(), hit.attacker()),
                hit.result(),
                hit.attack(),
                blame,
                causer,
                damageType,
                hitsAllies);
    }

    private static float point(
            @Nullable Entity target,
            float amount,
            @Nullable Vec3 direction,
            HitResult hitInfo,
            @Nullable AttackInfo attack,
            @Nullable Entity instigator,
            @Nullable Entity causer,
            @Nullable String damageType,
            boolean hitsAllies) {
        if (target == null) {
            return 0f;
        }
        return deal(
                target,
                amount,
                EsDamageSource.builder(type(target.level(), instigator, damageType))
                        .instigator(instigator)
                        .causer(causer == null ? instigator : causer)
                        .hit(hitInfo, direction == null ? travel(hitInfo, instigator) : direction)
                        .attack(attack)
                        .hitsAllies(hitsAllies)
                        .build());
    }

    /**
     * Unreal's {@code ApplyRadialDamage}: full damage at the centre, falling off linearly to nothing at
     * {@code radius} — or full everywhere with {@code fullDamage}.
     */
    public static List<Entity> applyRadial(
            Level level,
            float baseDamage,
            Vec3 origin,
            float radius,
            @Nullable String damageType,
            Collection<? extends Entity> ignore,
            @Nullable Entity causer,
            @Nullable Entity instigator,
            boolean fullDamage,
            @Nullable String preventionChannel) {
        return applyRadial(
                level,
                baseDamage,
                origin,
                radius,
                damageType,
                ignore,
                causer,
                instigator,
                fullDamage,
                preventionChannel,
                false);
    }

    /** The same, saying whether it hurts the instigator's teammates too — see {@link #applyRadialWithFalloff}. */
    public static List<Entity> applyRadial(
            Level level,
            float baseDamage,
            Vec3 origin,
            float radius,
            @Nullable String damageType,
            Collection<? extends Entity> ignore,
            @Nullable Entity causer,
            @Nullable Entity instigator,
            boolean fullDamage,
            @Nullable String preventionChannel,
            boolean hitsAllies) {
        // Unreal's ApplyRadialDamage, term for term: no minimum, no inner radius, a falloff of 0 for full damage and 1
        // (linear) otherwise
        return applyRadialWithFalloff(
                level,
                baseDamage,
                0f,
                origin,
                0f,
                radius,
                fullDamage ? 0f : 1f,
                damageType,
                ignore,
                causer,
                instigator,
                preventionChannel,
                hitsAllies);
    }

    /**
     * Unreal's {@code ApplyRadialDamageWithFalloff}:
     * <ol>
     *   <li>everything of every object type but the world's in a sphere of {@code outerRadius} — bodies and volumes
     *       alike; the causer and {@code ignore} left out;</li>
     *   <li>each part is struck only if a line from the epicentre to its centre on {@code preventionChannel}
     *       ({@code es:visibility} normally) meets nothing else first — a wall shelters what stands behind it; empty
     *       skips the test;</li>
     *   <li>per entity, the nearest part it reached decides: {@code Lerp(minimum, base, scale)} with Unreal's falloff
     *       ({@link RadialDamage.Params#damageAt}).</li>
     * </ol>
     *
     * <p>The instigator's teammates are left out as an entity that cannot be damaged is, unless {@code hitsAllies} or
     * the team lets its members hurt each other ({@code Teams.canCauseDamage}, doc 52 §4.19.20).
     *
     * @return every entity the blast reached and could damage — Unreal answers only whether there was one
     */
    public static List<Entity> applyRadialWithFalloff(
            Level level,
            float baseDamage,
            float minimumDamage,
            Vec3 origin,
            float innerRadius,
            float outerRadius,
            float falloff,
            @Nullable String damageType,
            Collection<? extends Entity> ignore,
            @Nullable Entity causer,
            @Nullable Entity instigator,
            @Nullable String preventionChannel) {
        return applyRadialWithFalloff(
                level,
                baseDamage,
                minimumDamage,
                origin,
                innerRadius,
                outerRadius,
                falloff,
                damageType,
                ignore,
                causer,
                instigator,
                preventionChannel,
                false);
    }

    /** The same, saying whether it hurts the instigator's teammates too. */
    public static List<Entity> applyRadialWithFalloff(
            Level level,
            float baseDamage,
            float minimumDamage,
            Vec3 origin,
            float innerRadius,
            float outerRadius,
            float falloff,
            @Nullable String damageType,
            Collection<? extends Entity> ignore,
            @Nullable Entity causer,
            @Nullable Entity instigator,
            @Nullable String preventionChannel,
            boolean hitsAllies) {
        if (level == null || origin == null || outerRadius <= 0f) {
            return List.of();
        }
        if (level.isClientSide()) {
            WarnOnce.warn(
                    "radial-damage-client",
                    "radial damage asked for on a client did nothing: " + "health is the server's");
            return List.of();
        }
        Entity[] left = ignore == null ? new Entity[0] : ignore.toArray(new Entity[0]);
        List<OverlapResult> overlaps = Collision.overlap(level, EsShape.sphere(outerRadius), Collision.NO_TURN, origin)
                .byObjectTypes(dynamicObjectTypes())
                .ignore(left)
                .ignore(causer)
                .multi();
        Map<Entity, List<HitResult>> reached = new LinkedHashMap<>();
        for (OverlapResult part : overlaps) {
            Entity victim = part.entity();
            if (victim == null || victim.isRemoved()) {
                continue;
            }
            HitResult hit = struckFrom(level, part, origin, causer, left, preventionChannel);
            if (hit != null) {
                // one blow per body, as Unreal's is one per actor: a vanilla part's counts for its owner
                reached.computeIfAbsent(Body.ownerOf(victim), e -> new ArrayList<>(2))
                        .add(hit);
            }
        }
        RadialDamage.Params params =
                new RadialDamage.Params(baseDamage, minimumDamage, innerRadius, outerRadius, falloff);
        List<Entity> victims = new ArrayList<>(reached.size());
        for (Map.Entry<Entity, List<HitResult>> each : reached.entrySet()) {
            List<HitResult> hits = each.getValue();
            hits.sort(Comparator.comparingDouble(hit -> hit.impactPoint().distanceToSqr(origin)));
            RadialDamage radial = new RadialDamage(origin, params, hits);
            Entity victim = each.getKey();
            EsDamageSource source = EsDamageSource.builder(type(level, instigator, damageType))
                    .instigator(instigator)
                    .causer(causer)
                    .at(origin)
                    .radial(radial)
                    .hitsAllies(hitsAllies)
                    .build();
            // Unreal leaves out an actor that cannot be damaged (CanBeDamaged); Minecraft's word for it is per source —
            // a creative player, an invulnerable mob, fire on the fireproof — and a teammate is one this blast may not
            // damage
            if (victim.isInvulnerableTo(source) || TeamDamageGate.refuses(source, victim)) {
                continue;
            }
            // through the nearest part: the owner weighs a blow by the part it came in by (EnderDragon.hurt)
            Entity nearest = hits.get(0).entity();
            deal(nearest != null ? nearest : victim, params.damageAt(radial.distance()), source);
            victims.add(victim);
        }
        return victims;
    }

    /**
     * Unreal's {@code ComponentIsDamageableFrom}: a line from the epicentre to the part's centre. Blocked by the part
     * itself — it is struck there; by anything else — sheltered; by nothing — struck at its own place, facing the
     * epicentre.
     */
    @Nullable
    private static HitResult struckFrom(
            Level level,
            OverlapResult part,
            Vec3 origin,
            @Nullable Entity causer,
            Entity[] ignore,
            @Nullable String channel) {
        Vec3 centre = part.volume() != null
                ? part.volume().worldPositionAbsolute()
                : part.entity().getBoundingBox().getCenter();
        if (channel != null && !channel.isBlank()) {
            Vec3 from = origin.distanceToSqr(centre) < NUDGE * NUDGE ? origin.add(0.0, NUDGE, 0.0) : origin;
            HitResult blocking = Collision.trace(level, from, centre)
                    .byChannel(channel)
                    .ignore(ignore)
                    .ignore(causer)
                    .single();
            if (blocking != null) {
                return blocking.entity() == part.entity() && blocking.volume() == part.volume() ? blocking : null;
            }
        }
        Vector3f facing = new Vector3f(
                (float) (origin.x - centre.x), (float) (origin.y - centre.y), (float) (origin.z - centre.z));
        if (facing.lengthSquared() > 1.0E-12f) {
            facing.normalize();
        } else {
            facing.set(0f, 1f, 0f);
        }
        return new HitResult(
                part.entity(),
                part.volume(),
                null,
                null,
                part.objectType(),
                centre,
                centre,
                facing,
                1f,
                origin.distanceTo(centre),
                origin,
                centre,
                false,
                false,
                null);
    }

    /** Unreal's {@code AllDynamicObjects}: every object type but the world's. */
    private static String[] dynamicObjectTypes() {
        List<String> types = new ArrayList<>(CollisionChannels.ids(CollisionChannels.Kind.OBJECT));
        types.remove(CollisionChannels.WORLD_ID);
        return types.toArray(new String[0]);
    }

    /**
     * The source an effect's damage is dealt with: the effect's instigator and causer, the damage type the effect names
     * ({@link EffectComponents.DamageType}; else the instigator's kind), and — when the effect was applied by a hit on
     * this very body — that hit, so the victim's events say which part and which attack. It does not shove
     * ({@link EsDamageSource#is}). The number dealt with it is the formula's raw one: the victim's armour, resistance and
     * enchantments reduce it in {@code hurt()} as they reduce any hit.
     *
     * <p>The hit rides the effect's context for as long as the effect lives, as Unreal's
     * {@code FGameplayEffectContext::HitResult} does: every bite of a poison a blade applied to the head names the
     * head. A hit on somebody else — a riposte the defender deals from inside the swing it answers — is not this
     * damage's.
     *
     * @param fallback who is responsible when the spec names nobody
     */
    public static EsDamageSource effectSource(Entity victim, @Nullable EffectSpec spec, @Nullable Entity fallback) {
        Level level = victim.level();
        Entity instigator = spec == null ? null : spec.context().instigator(level);
        if (instigator == null) {
            instigator = fallback;
        }
        Entity causer = spec == null ? null : spec.context().causer(level);
        // An effect a body put on itself — an ability's cost, which names its ability's body as Unreal's does — is not
        // an attack by it: dealt as one, Minecraft refuses a player's own cost when PvP is off or its team keeps
        // friendly fire off (ServerPlayer.hurt, canHarmPlayer), and credits the death to the body itself. So it is
        // dealt as nobody's.
        if (instigator == victim) {
            instigator = null;
        }
        if (causer == victim) {
            causer = null;
        }
        EffectComponents.DamageType named =
                spec == null ? null : EffectComponents.first(spec.def(), EffectComponents.DamageType.class);
        EsDamageSource.Builder source = EsDamageSource.builder(
                        type(level, instigator, named == null ? "" : named.damageType()))
                .instigator(instigator)
                .causer(causer == null ? instigator : causer)
                .origin(EsDamageSource.Origin.EFFECT)
                .spec(spec);
        KeptHit kept = spec == null ? null : spec.context().hit();
        if (kept != null && kept.isOn(victim)) {
            // rebuilt with whoever is still there — the context keeps ids, not bodies (KeptHit)
            Hit hit = kept.hit(level);
            HitResult result = hit != null ? hit.result() : kept.result(level);
            source.hit(result, travel(result, hit == null ? instigator : hit.attacker()));
            if (hit != null) {
                source.attack(hit.attack());
            }
        }
        return source.build();
    }

    /**
     * Hands {@code source} to {@code hurt()} — the one door every apply goes through.
     *
     * <p>Through a part when one was hit ({@link #partStruck}): {@code target} itself when it is a vanilla part, or
     * the part of {@code target} the source's hit met. The owner works out what a blow on that part is worth — a
     * dragon's head takes it whole, anywhere else a quarter and one, and the dragon itself takes it as its body does
     * ({@code EnderDragon.hurt}) — as it does for vanilla's melee and arrows, which hurt the part they met.
     *
     * @return what got through: for a living body what {@code LivingDamageEvent.Post} reported reaching
     *         the health bar, 0 when refused; for anything else {@code amount} if it accepted the hit.
     *         Unreal's {@code ApplyDamage} answers its {@code ActualDamage} the same way. Nothing is
     *         dealt for 0, as there (Unreal: {@code BaseDamage != 0.f}).
     */
    public static float deal(Entity target, float amount, EsDamageSource source) {
        if (target == null || source == null || amount == 0f) {
            return 0f;
        }
        if (Float.isNaN(amount)) {
            // a health of not-a-number is a body that can never die
            WarnOnce.warn("damage-nan", "damage of not-a-number asked for — nothing was dealt");
            return 0f;
        }
        if (target.level().isClientSide()) {
            WarnOnce.warn(
                    "damage-client",
                    "damage asked for on a client did nothing: health is the "
                            + "server's. Gate the graph on Has Authority, or on the hit's own authority pin.");
            return 0f;
        }
        source.resetDealt();
        Entity body = Body.ownerOf(target);
        boolean took = partStruck(target, source).hurt(source, amount);
        // an entity that answers false and lost health all the same (a mod's) took it
        source.recordAccepted(took || source.dealt() > 0f);
        if (body instanceof LivingEntity) {
            return source.dealt();
        }
        return took ? amount : 0f;
    }

    /** What a blow on {@code target} goes in by — see {@link #deal}. */
    private static Entity partStruck(Entity target, EsDamageSource source) {
        if (target instanceof PartEntity<?>) {
            return target;
        }
        HitResult hit = source.hit();
        Entity struck = hit == null ? null : hit.entity();
        return struck instanceof PartEntity<?> part && part.getParent() == target && !struck.isRemoved()
                ? struck
                : target;
    }

    /**
     * {@link #deal}, past the hurt cooldown and leaving it as it found it — how an effect's damage lands. Minecraft's
     * ten ticks of invulnerability are vanilla melee's rate limit, and an effect already has its own (an ability's
     * cooldown, an effect's period, an attack's re-hit time): left on, a poison ticking faster than twice a second is
     * silently eaten (doc 33 §4.7). Put back afterwards, the timer and the blow the next one is compared against, so the
     * effect opens no window of its own either: a zombie's punch the same tick lands whole, as it would have without
     * the effect.
     */
    public static float dealPastCooldown(LivingEntity target, float amount, EsDamageSource source) {
        LivingEntityInvoker body = (LivingEntityInvoker) target;
        int timer = target.invulnerableTime;
        float lastHurt = body.entitystudio$lastHurt();
        target.invulnerableTime = 0;
        try {
            return deal(target, amount, source);
        } finally {
            target.invulnerableTime = timer;
            body.entitystudio$setLastHurt(lastHurt);
        }
    }

    /**
     * Whose kill a death with no hit is — the last of a body's health written by an effect — noted as Minecraft's
     * {@code LivingEntity.hurt} notes a hit's attacker: the mob the body is angry at, and the player (or a tame
     * animal's owner) whose kill it is for the next 100 ticks, which experience, a player-kill-only drop, the killer's
     * statistics and advancements all read ({@code getKillCredit}, {@code dropAllDeathLoot}). Before {@code die}.
     */
    public static void creditKill(LivingEntity body, DamageSource source) {
        Entity attacker = source.getEntity();
        if (attacker instanceof LivingEntity angry
                && !source.is(DamageTypeTags.NO_ANGER)
                && (!source.is(DamageTypes.WIND_CHARGE)
                        || !body.getType().is(EntityTypeTags.NO_ANGER_FROM_WIND_CHARGE))) {
            body.setLastHurtByMob(angry);
        }
        LivingEntityInvoker credit = (LivingEntityInvoker) body;
        if (attacker instanceof Player player) {
            credit.entitystudio$setLastHurtByPlayerTime(100);
            credit.entitystudio$setLastHurtByPlayer(player);
        } else if (attacker instanceof TamableAnimal tame && tame.isTame()) {
            credit.entitystudio$setLastHurtByPlayerTime(100);
            credit.entitystudio$setLastHurtByPlayer(tame.getOwner() instanceof Player owner ? owner : null);
        }
    }

    /**
     * Minecraft's armour curve ({@code CombatRules.getDamageAfterAbsorb}) for any body, not only a living one — what a
     * body with no {@code hurt()} of its own is reduced by, so it takes what a living one in the same armour takes. The
     * weapon's enchantments still have their say on the armour's share (an armour-piercing one), as Minecraft's own
     * asks them.
     *
     * @param armour    the whole points, as Minecraft's {@code getArmorValue} gives them
     * @param toughness the armour toughness
     */
    public static float afterArmor(
            @Nullable Entity body, float damage, @Nullable DamageSource source, float armour, float toughness) {
        if (!(damage > 0f)) {
            return Math.max(0f, damage);
        }
        float effective = Mth.clamp(
                armour - damage / (CombatRules.BASE_ARMOR_TOUGHNESS + toughness / 4f),
                armour * CombatRules.MIN_ARMOR_RATIO,
                CombatRules.MAX_ARMOR);
        float share = effective / CombatRules.ARMOR_PROTECTION_DIVIDER;
        ItemStack weapon = source == null ? null : source.getWeaponItem();
        if (weapon != null && body != null && body.level() instanceof ServerLevel level) {
            share = Mth.clamp(EnchantmentHelper.modifyArmorEffectiveness(level, weapon, body, source, share), 0f, 1f);
        }
        return damage * (1f - share);
    }

    // ---- reading it ----

    /** Which of our doors a damage came through; {@code VANILLA} for anything that is not ours. */
    public static EsDamageSource.Origin origin(@Nullable DamageSource source) {
        return source instanceof EsDamageSource ours ? ours.origin() : EsDamageSource.Origin.VANILLA;
    }

    /**
     * Where the damage landed on {@code victim} — Unreal's {@code GetBestHitInfo}:
     * <ul>
     *   <li>ours: the point damage's hit, or the nearest part a blast reached;</li>
     *   <li>a vanilla arrow, snowball or trident: where its flight met the victim — a volume, or the body's box
     *       ({@code ProjectileUtilMixin});</li>
     *   <li>a vanilla player's melee: where the player's look meets the victim, found again on the server when the
     *       swing lands ({@link VanillaHits#onAttack});</li>
     * </ul>
     * null for the rest — a mob's melee, a fall, an explosion.
     *
     * <p>Unreal makes one up for plain damage (the victim's centre, from the instigator); this answers null instead,
     * because a made-up hit names a part nobody struck.
     */
    @Nullable
    public static HitResult hitOf(@Nullable DamageSource source, @Nullable Entity victim) {
        if (source instanceof EsDamageSource ours) {
            return ours.radial() != null ? ours.radial().closest() : ours.hit();
        }
        if (source == null) {
            return null;
        }
        Entity direct = source.getDirectEntity();
        // a player's aim is their swing's, and only their swing lands there: without this, thorns they dealt back in
        // the same tick named the part their blade had struck, and a head's doubling doubled the thorns
        if (direct instanceof Player && !source.is(DamageTypes.PLAYER_ATTACK)) {
            return null;
        }
        return VanillaHits.aimedHit(direct, victim);
    }

    /**
     * Which way the blow travelled — Unreal's {@code OutImpulseDir}: the shot direction, away from a
     * blast's epicentre, along a vanilla hit's flight, or from the instigator; zero when nothing says.
     */
    public static Vec3 directionOf(@Nullable DamageSource source, @Nullable Entity victim) {
        if (source instanceof EsDamageSource ours) {
            RadialDamage radial = ours.radial();
            HitResult closest = radial == null ? null : radial.closest();
            if (closest != null) {
                return safeNormal(closest.impactPoint().subtract(radial.origin()));
            }
            if (ours.shotDirection() != null) {
                return ours.shotDirection();
            }
        }
        HitResult hit = hitOf(source, victim);
        if (hit != null) {
            return travel(hit, source == null ? null : source.getEntity());
        }
        Entity from = source == null ? null : source.getEntity();
        return from == null || victim == null
                ? Vec3.ZERO
                : safeNormal(victim.position().subtract(from.position()));
    }

    // ---- where it came from, seen from the body it is arriving at ----

    /**
     * Where the damage came from — Minecraft's own {@code DamageSource.getSourcePosition}: the position it was given
     * (an explosion's centre), else where the thing that did it is (the zombie, the arrow). Null for what comes from
     * nowhere — a fall, starving, the void.
     */
    @Nullable
    public static Vec3 sourcePosition(@Nullable DamageSource source) {
        return source == null ? null : source.getSourcePosition();
    }

    /**
     * Where the damage came from, as an angle off the way {@code victim}'s body faces, in degrees: 0 straight ahead,
     * ±180 straight behind, positive to its right — the sign {@code Calculate Direction} gives a walk. Measured flat,
     * as Minecraft's shield measures it.
     *
     * <p>The body's facing ({@code yBodyRot}, which a mover writes every tick), not the head's. Minecraft's shield asks
     * where the head looks ({@code LivingEntity.isDamageSourceBlocked} reads {@code getYHeadRot}); a character whose
     * camera looks one way while its body holds its guard another is guarded where the body is.
     *
     * @return NaN when the damage says nowhere it came from, or came from exactly where the victim stands
     */
    public static float angleFrom(@Nullable DamageSource source, @Nullable Entity victim) {
        Vec3 from = sourcePosition(source);
        if (from == null || victim == null) {
            return Float.NaN;
        }
        double dx = from.x - victim.getX();
        double dz = from.z - victim.getZ();
        IESEntity body = IESEntity.of(victim);
        if (body.esTurnedUp() != null) {
            // its facing is measured about its own up
            Vector3f offset = new Vector3f((float) dx, (float) (from.y - victim.getY()), (float) dz);
            body.esGravityFrame(1f, new Quaternionf()).transformInverse(offset);
            dx = offset.x;
            dz = offset.z;
        }
        if (dx * dx + dz * dz < 1.0E-8) {
            return Float.NaN;
        }
        float facing = victim instanceof LivingEntity living ? living.yBodyRot : victim.getYRot();
        // Minecraft's yaw of a direction: 0 is +Z, and it grows turning right
        float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return Mth.wrapDegrees(toward - facing);
    }

    /**
     * Whether nothing held up in front could stop it — the two exceptions Minecraft's shield makes: a damage type
     * tagged {@code minecraft:bypasses_shield} (magic, starving, the void, a falling anvil…) and an arrow that pierces.
     */
    public static boolean bypassesGuard(@Nullable DamageSource source) {
        if (source == null) {
            return true;
        }
        if (source.is(DamageTypeTags.BYPASSES_SHIELD)) {
            return true;
        }
        return source.getDirectEntity() instanceof AbstractArrow arrow && arrow.getPierceLevel() > 0;
    }

    /**
     * Whether a guard held up in front of {@code victim} takes this — Minecraft's shield rule
     * ({@code LivingEntity.isDamageSourceBlocked}) without the shield: it came from somewhere, less than
     * {@code halfAngle} off the way the body faces, and nothing about it gets past a guard. A raised shield is
     * {@code 90}.
     */
    public static boolean isGuardable(@Nullable DamageSource source, @Nullable Entity victim, float halfAngle) {
        float angle = angleFrom(source, victim);
        return !Float.isNaN(angle) && Math.abs(angle) < halfAngle && !bypassesGuard(source);
    }

    /**
     * Minecraft's own knockback — the push taking a hit gives ({@code LivingEntity.knockback}), away from {@code from}
     * along the ground, with the body's knockback resistance and its ability system's dial on it as for any other.
     * A hit's own is {@code 0.4}; a raised shield's is {@code 0.5}, and vanilla gives it to the shield's holder, pushed
     * away from the striker ({@code LivingEntity.blockedByShield}).
     *
     * <p>And the client is told at once, as a hit's push is ({@code markHurt}): a push nobody sends reaches a player's
     * own client only when something else moves them.
     *
     * <p>A body in super armour ({@code state.super_armor}) is not pushed, as by any knockback
     * ({@code VanillaAttributeBridge.holdFirm}), and this says so.
     *
     * @return whether anything was pushed: false for a body that is not living, a server that is not
     *         this one, a strength of nothing, or a body in super armour
     */
    public static boolean knockBack(@Nullable Entity target, float strength, @Nullable Vec3 from) {
        if (!(target instanceof LivingEntity living)
                || from == null
                || !(strength > 0f)
                || target.level().isClientSide()
                || !target.isAlive()
                || BodyTags.has(target, EsGameplayTags.STATE_SUPER_ARMOR)) {
            return false;
        }
        // towards what it is pushed away from — Minecraft's argument order; one standing exactly on top of
        // it is pushed some random way, by knockback itself
        living.knockback(strength, from.x - target.getX(), from.z - target.getZ());
        living.hurtMarked = true;
        return true;
    }

    /** The attack of ours behind a damage — its window's Name, its tags — or null. */
    @Nullable
    public static AttackInfo attackOf(@Nullable DamageSource source) {
        return source instanceof EsDamageSource ours ? ours.attack() : null;
    }

    /** The blast behind a radial damage, or null. */
    @Nullable
    public static RadialDamage radialOf(@Nullable DamageSource source) {
        return source instanceof EsDamageSource ours ? ours.radial() : null;
    }

    /** Along the query that found it; from the attacker when it had no length (an overlap). */
    private static Vec3 travel(HitResult hit, @Nullable Entity attacker) {
        Vec3 along = hit.traceEnd().subtract(hit.traceStart());
        if (along.lengthSqr() > 1.0E-8) {
            return along.normalize();
        }
        return attacker == null ? Vec3.ZERO : safeNormal(hit.impactPoint().subtract(attacker.getEyePosition()));
    }

    private static Vec3 safeNormal(Vec3 v) {
        return v.lengthSqr() > 1.0E-12 ? v.normalize() : Vec3.ZERO;
    }
}
