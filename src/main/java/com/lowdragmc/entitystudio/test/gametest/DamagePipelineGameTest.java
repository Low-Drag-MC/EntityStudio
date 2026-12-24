package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.BuiltInEffects;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.combat.UnlivingTarget;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * One damage pipeline for every body and every kind of hit, as a table.
 *
 * <p>The same iron armour on three bodies: a pig with an ability system (15 points), a plain zombie (15 and its own 2)
 * and a {@code StudioEntity} prop with an ability system and {@code es:armor} 15, which has no {@code hurt()} of its
 * own. Each row lands one kind of hit under one condition on a fresh copy of each, and reads what its health lost.
 * Every reading is taken before the table fails, so a broken step shows as the whole column it breaks.
 *
 * <p>The numbers are Minecraft's armour curve, {@code d × (1 − clamp(a − d/2, a/5, 20) / 25)} for toughness 0, worked
 * out by hand: an effect's 10 through 15 points is 6, through 17 is 5.2; a mob's 3 through 15 is 1.38, through 17 is
 * 1.14. NaN where a row does not apply: a plain body has no dials and no incoming effect, and a prop is never hit by
 * {@code hurt()}.
 */
@GameTestHolder(EntityStudio.MODID)
public class DamagePipelineGameTest {

    private static final float EPS = 1e-3f;
    private static final float NA = Float.NaN;

    private static final String HALVE = "estest:pipeline_halve";
    private static final String NEGATE = "estest:pipeline_negate";
    private static final String FLAT = "estest:pipeline_flat";
    private static final String HALVING_EFFECT = "estest:pipeline_incoming_halved";
    private static final String NEGATING_EFFECT = "estest:pipeline_incoming_negated";
    /** An incoming effect that writes no damage at all — a mistake the body warns of and leaves the number alone. */
    private static final String MUTE_EFFECT = "estest:pipeline_incoming_mute";

    /**
     * Whether each run of the halving incoming effect carried {@code effect.damage.vanilla}, in order — cleared before
     * each hit. Static, as an execution is a registration; the table runs in one call, on the server thread.
     */
    private static final List<Boolean> SAW_VANILLA = new ArrayList<>();

    static {
        Executions.register(HALVE, (context, output) -> {
            SAW_VANILLA.add(context.spec().allAssetTags().hasTag(BuiltInEffects.VANILLA_DAMAGE));
            output.add(AttributeSets.DAMAGE, context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f) * 0.5f);
        });
        Executions.register(
                NEGATE,
                (context, output) ->
                        output.add(AttributeSets.DAMAGE, -context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f)));
        // a project's own armour maths: flat subtraction of the whole armour number, with Minecraft's curve dialled off
        Executions.register(
                FLAT,
                (context, output) -> output.add(
                        AttributeSets.DAMAGE,
                        Math.max(
                                0f,
                                context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f)
                                        - context.captureTarget(AttributeSets.ARMOR))));
    }

    private static final EffectDef HALVING =
            EffectDef.builder(HALVING_EFFECT).execution(HALVE).build();
    private static final EffectDef NEGATING =
            EffectDef.builder(NEGATING_EFFECT).execution(NEGATE).build();
    private static final EffectDef MUTE = EffectDef.builder(MUTE_EFFECT).build();
    /** The shipped formula, worth what the caller sets. No damage type. */
    private static final EffectDef BLOW = EffectDef.builder("estest:pipeline_blow")
            .execution(DamageExecution.ID)
            .build();

    private static final EffectDef FLAT_BLOW =
            EffectDef.builder("estest:pipeline_flat_blow").execution(FLAT).build();

    private static final EffectDef FRAGILE = EffectDef.builder("estest:pipeline_fragile")
            .lasting(60f)
            .modifier(EffectModifier.of(AttributeSets.DAMAGE_TAKEN, ModOp.ADD_BASE, 0.5f))
            .build();

    private static EffectDef armour(float by, float seconds) {
        return EffectDef.builder("estest:pipeline_armour")
                .lasting(seconds)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, by))
                .build();
    }

    private static EffectDef toughness(float by, float seconds) {
        return EffectDef.builder("estest:pipeline_toughness")
                .lasting(seconds)
                .modifier(EffectModifier.of(AttributeSets.ARMOR_TOUGHNESS, ModOp.ADD_BASE, by))
                .build();
    }

    private static EffectDef standard(String id) {
        EffectDef def = GameplayEffects.def(id);
        if (def == null) {
            throw new IllegalStateException(id + " is not registered");
        }
        return def;
    }

    // ---- bodies ----

    /** A body in the table. */
    private interface Target {
        Entity entity();

        /** Its ability system, null for a body with none. */
        @Nullable
        AbilitySystemComponent system();

        float health();

        /** A lasting effect on it: through its ability system, or parked on it as on any mob. */
        void wear(EffectDef lasting);
    }

    private record AscBody(Pig pig, AbilitySystemComponent system) implements Target {
        @Override
        public Entity entity() {
            return pig;
        }

        @Override
        public float health() {
            return pig.getHealth();
        }

        @Override
        public void wear(EffectDef lasting) {
            system.applyEffect(EffectSpec.of(lasting), 0);
        }
    }

    private record PlainBody(Zombie zombie) implements Target {
        @Override
        public Entity entity() {
            return zombie;
        }

        @Override
        @Nullable
        public AbilitySystemComponent system() {
            return null;
        }

        @Override
        public float health() {
            return zombie.getHealth();
        }

        @Override
        public void wear(EffectDef lasting) {
            PlainBodyTarget.of(zombie, null).apply(EffectSpec.of(lasting), 0);
        }
    }

    private record Prop(StudioEntity prop, AbilitySystemComponent system) implements Target {
        @Override
        public Entity entity() {
            return prop;
        }

        @Override
        public float health() {
            return system.attribute(AttributeSets.HEALTH);
        }

        @Override
        public void wear(EffectDef lasting) {
            system.applyEffect(EffectSpec.of(lasting), 0);
        }
    }

    private static ESAssets library() {
        return withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case HALVING_EFFECT -> HALVING;
            case NEGATING_EFFECT -> NEGATING;
            case MUTE_EFFECT -> MUTE;
            default -> null;
        });
    }

    private static void wearIron(Mob mob) {
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
    }

    /** A hundred health, so that no row's hits come near a death. */
    private static void withHundredHealth(LivingEntity living) {
        living.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100d);
        living.setHealth(100f);
    }

    /**
     * A pig with an ability system. Ticked once with its armour on: Minecraft puts worn armour's points on as the body
     * ticks, and the ability system takes Minecraft's number into {@code es:armor} as it installs on that same tick.
     */
    private static AscBody ascBody(GameTestHelper helper, BlockPos at, boolean iron) {
        Pig pig = pig(helper, at);
        if (iron) {
            wearIron(pig);
        }
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), library(), root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
            root.addComponent(system);
        });
        frameThenTick(pig);
        // after the install, which starts the body at its sets' 20 (VanillaAttributeBridge.startVitals); the ability
        // system takes Minecraft's 100 in on its next tick
        withHundredHealth(pig);
        frameThenTick(pig);
        return new AscBody(pig, component.owner().getComponent(AbilitySystemComponent.class));
    }

    /** A zombie with no ability system, its goals taken out so that it stands still. */
    private static PlainBody zombie(GameTestHelper helper, BlockPos at, boolean iron) {
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, at);
        zombie.goalSelector.removeAllGoals(goal -> true);
        zombie.targetSelector.removeAllGoals(goal -> true);
        if (iron) {
            wearIron(zombie);
        }
        withHundredHealth(zombie);
        tick(zombie);
        return new PlainBody(zombie);
    }

    private static Prop prop(GameTestHelper helper, BlockPos at, float armour) {
        StudioEntity prop = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(prop, ESMountFlags.CONTROL_ONLY, library(), () -> {
            ESObject root = new ESObject();
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
            root.addComponent(system);
            return root;
        });
        AbilitySystemComponent system = tree.root().getComponent(AbilitySystemComponent.class);
        system.attributes().setBase(AttributeSets.ARMOR, armour);
        // a hundred, as the living bodies have
        system.attributes().setBase(AttributeSets.MAX_HEALTH, 100f);
        system.attributes().setBase(AttributeSets.HEALTH, 100f);
        return new Prop(prop, system);
    }

    /** Who swings: a pig with an ability system, and a prop with one — something that is not alive. */
    private record Bench(AscBody swordsman, Prop prop) {}

    private enum Column {
        ABILITY_SYSTEM,
        ZOMBIE,
        PROP;

        Target make(GameTestHelper helper) {
            return switch (this) {
                case ABILITY_SYSTEM -> ascBody(helper, new BlockPos(1, 2, 1), true);
                case ZOMBIE -> zombie(helper, new BlockPos(4, 2, 1), true);
                case PROP -> prop(helper, new BlockPos(1, 2, 4), 15f);
            };
        }
    }

    // ---- hits ----

    @FunctionalInterface
    private interface Hit {
        /** Lands on {@code target}, and answers what its health lost. */
        float land(Bench bench, Target target);
    }

    private static float lost(Target target, Runnable hit) {
        float before = target.health();
        hit.run();
        return before - target.health();
    }

    /** {@code def} worth {@code raw}, from {@code by}'s ability system — an effect's damage. */
    private static void effectHit(Target by, Entity target, EffectDef def, float raw) {
        AbilitySystemComponent system = by.system();
        system.applySpecToTargets(
                TargetDataHandle.fromActor(target),
                system.makeOutgoingSpec(def, 1, EffectContext.from(by.entity(), by.entity()))
                        .setByCaller(DamageExecution.DAMAGE_CALLER, raw),
                null);
    }

    private static LivingEntity living(Target target) {
        return (LivingEntity) target.entity();
    }

    private static void mobHit(Bench bench, Target target) {
        living(target)
                .hurt(
                        target.entity()
                                .damageSources()
                                .mobAttack(bench.swordsman().pig()),
                        3f);
    }

    private static final Hit EFFECT = (bench, t) -> lost(t, () -> effectHit(bench.swordsman(), t.entity(), BLOW, 10f));
    /** A mob's blow, past the hurt cooldown an earlier row's hit might have left. */
    private static final Hit MOB = (bench, t) -> lost(t, () -> {
        living(t).invulnerableTime = 0;
        mobHit(bench, t);
    });
    /** A script's Apply Damage, with its damage type left empty. */
    private static final Hit SCRIPT = (bench, t) -> lost(t, () -> {
        living(t).invulnerableTime = 0;
        EsDamage.apply(t.entity(), 10f, bench.swordsman().pig(), null, null);
    });

    private static final Hit FLAT_HIT =
            (bench, t) -> lost(t, () -> effectHit(bench.swordsman(), t.entity(), FLAT_BLOW, 20f));
    /** An effect's 10, read as what the body's On Any Damage was told of it. */
    private static final Hit HEARD = (bench, t) -> {
        float[] heard = {0f};
        try (Subscription ignored = Body.of(t.entity()).onAnyDamage(info -> heard[0] += info.amount())) {
            effectHit(bench.swordsman(), t.entity(), BLOW, 10f);
        }
        return heard[0];
    };
    /** The same, read as what the swordsman's On Instigated Any Damage was told of it. */
    private static final Hit HEARD_BY_THE_ATTACKER = (bench, t) -> {
        float[] heard = {0f};
        try (Subscription ignored = Body.of(bench.swordsman().pig()).onInstigatedAnyDamage(info -> {
            if (info.victim() == t.entity()) {
                heard[0] += info.amount();
            }
        })) {
            effectHit(bench.swordsman(), t.entity(), BLOW, 10f);
        }
        return heard[0];
    };

    private static final Hit EFFECT_50 =
            (bench, t) -> lost(t, () -> effectHit(bench.swordsman(), t.entity(), BLOW, 50f));
    private static final Hit EFFECT_100 =
            (bench, t) -> lost(t, () -> effectHit(bench.swordsman(), t.entity(), BLOW, 100f));
    private static final Hit FROM_A_PROP = (bench, t) -> lost(t, () -> effectHit(bench.prop(), t.entity(), BLOW, 10f));
    private static final Hit ON_ITSELF = (bench, t) -> lost(t, () -> effectHit(t, t.entity(), BLOW, 10f));
    /** An effect's 10, then in the same tick a mob's 3 with no cooldown cleared: the reading is the 3's. */
    private static final Hit EFFECT_THEN_MOB = (bench, t) -> {
        effectHit(bench.swordsman(), t.entity(), BLOW, 10f);
        return lost(t, () -> mobHit(bench, t));
    };

    private static final GameplayTag SIDE = GameplayTag.of("team.test.pipeline");

    /** {@code hit} with the swordsman and the body on one team, which keeps friendly fire off as a team does. */
    private static Hit fromATeammate(Hit hit) {
        return (bench, t) -> {
            Teams.setTeam(bench.swordsman().pig(), SIDE);
            Teams.setTeam(t.entity(), SIDE);
            try {
                return hit.land(bench, t);
            } finally {
                Teams.setTeam(bench.swordsman().pig(), null);
            }
        };
    }

    // ---- the table ----

    private record Row(
            String hit,
            String under,
            Consumer<Target> setup,
            Hit how,
            float abilitySystem,
            float zombie,
            float prop,
            @Nullable Boolean tagged) {
        float expected(Column column) {
            return switch (column) {
                case ABILITY_SYSTEM -> abilitySystem;
                case ZOMBIE -> zombie;
                case PROP -> prop;
            };
        }
    }

    private static Row row(
            String hit, String under, Consumer<Target> setup, Hit how, float asc, float zombie, float prop) {
        return new Row(hit, under, setup, how, asc, zombie, prop, null);
    }

    private static Row tagged(
            String hit, String under, Consumer<Target> setup, Hit how, float asc, float prop, boolean vanilla) {
        return new Row(hit, under, setup, how, asc, NA, prop, vanilla);
    }

    private static final Consumer<Target> NOTHING = t -> {};

    private static Consumer<Target> wearing(EffectDef lasting) {
        return t -> t.wear(lasting);
    }

    private static Consumer<Target> dial(VanillaRule rule, float value) {
        return t -> t.system().attributes().setBase(rule.attribute(), value);
    }

    private static final Consumer<Target> HALVING_INCOMING = t -> t.system().setIncomingDamageEffect(HALVING_EFFECT);
    private static final Consumer<Target> NEGATING_INCOMING = t -> t.system().setIncomingDamageEffect(NEGATING_EFFECT);
    private static final Consumer<Target> MUTE_INCOMING = t -> t.system().setIncomingDamageEffect(MUTE_EFFECT);

    private static List<Row> table() {
        Consumer<Target> weaker = wearing(armour(-8f, 60f));
        Consumer<Target> stronger = wearing(armour(8f, 60f));
        Consumer<Target> fragile = wearing(FRAGILE);
        Consumer<Target> vanillaTaken = dial(VanillaRule.DAMAGE_TAKEN, 2f);
        Consumer<Target> invulnerable = wearing(standard(StandardEffects.INVULNERABLE));
        Consumer<Target> doubling = t -> Body.of(t.entity()).onDamageIncoming(in -> in.setAmount(in.amount() * 2f));
        Consumer<Target> refusing = t -> Body.of(t.entity()).onDamageIncoming(DamageEvents.Incoming::cancel);
        Consumer<Target> belowNothing = t -> Body.of(t.entity()).onDamageIncoming(in -> in.setAmount(-5f));
        return List.of(
                // the curve, once, for every kind of hit
                row("an effect's 10", "nothing", NOTHING, EFFECT, 6f, 5.2f, 6f),
                row("a mob's 3", "nothing", NOTHING, MOB, 1.38f, 1.14f, NA),
                row("a script's 10", "nothing", NOTHING, SCRIPT, 6f, 5.2f, NA),
                // a lasting armour change reaches the one armour number: 7 / 9 points, 23 / 25
                row("an effect's 10", "8 armour taken", weaker, EFFECT, 9.2f, 8.4f, 9.2f),
                row("a mob's 3", "8 armour taken", weaker, MOB, 2.34f, 2.1f, NA),
                row("an effect's 10", "8 armour given", stronger, EFFECT, 2.8f, 2f, 2.8f),
                row("a mob's 3", "8 armour given", stronger, MOB, 0.6f, 0.6f, NA),
                // es:damage_taken 1.5, after the armour, for every kind
                row("an effect's 10", "es:damage_taken 1.5", fragile, EFFECT, 9f, 7.8f, 9f),
                row("a mob's 3", "es:damage_taken 1.5", fragile, MOB, 2.07f, 1.71f, NA),
                row("a script's 10", "es:damage_taken 1.5", fragile, SCRIPT, 9f, 7.8f, NA),
                // es:vanilla_damage_taken 2: a hit ES did not deal only, before the armour (6 through 15 is 3.12)
                row("an effect's 10", "es:vanilla_damage_taken 2", vanillaTaken, EFFECT, 6f, NA, 6f),
                row("a mob's 3", "es:vanilla_damage_taken 2", vanillaTaken, MOB, 3.12f, NA, NA),
                row("a script's 10", "es:vanilla_damage_taken 2", vanillaTaken, SCRIPT, 6f, NA, NA),
                // the incoming effect has every hit, and only Minecraft's carries effect.damage.vanilla
                tagged("an effect's 10", "a halving incoming effect", HALVING_INCOMING, EFFECT, 3f, 3f, false),
                tagged("a mob's 3", "a halving incoming effect", HALVING_INCOMING, MOB, 0.69f, NA, true),
                tagged("a script's 10", "a halving incoming effect", HALVING_INCOMING, SCRIPT, 3f, NA, false),
                // a project's own armour maths: the curve dialled off, 20 − the whole armour
                row("a flat 20 − es:armor", "es:vanilla_armor 0", dial(VanillaRule.ARMOR, 0f), FLAT_HIT, 5f, NA, 5f),
                // no damage type and nobody alive behind it: still through the armour
                row("an effect's 10, no damage type", "from a prop", NOTHING, FROM_A_PROP, 6f, 5.2f, 6f),
                row("an effect's 10, no damage type", "put on itself", NOTHING, ON_ITSELF, 6f, NA, 6f),
                // an effect's hit leaves the hurt cooldown as it found it
                row("a mob's 3 the tick an effect's 10 landed", "nothing", NOTHING, EFFECT_THEN_MOB, 1.38f, 1.14f, NA),
                // what got through is told, a prop's as a living body's
                row("an effect's 10, as On Any Damage heard it", "nothing", NOTHING, HEARD, 6f, 5.2f, 6f),
                row(
                        "an effect's 10, as On Instigated Any Damage heard it",
                        "nothing",
                        NOTHING,
                        HEARD_BY_THE_ATTACKER,
                        6f,
                        5.2f,
                        6f),
                // the entity's own refusal: Minecraft's Invulnerable flag, a prop's too
                row("an effect's 10", "Invulnerable", t -> t.entity().setInvulnerable(true), EFFECT, 0f, 0f, 0f),
                // a lasting es:invulnerable, a plain body's and a prop's too
                row("an effect's 10", "es:invulnerable", invulnerable, EFFECT, 0f, 0f, 0f),
                row("a mob's 3", "es:invulnerable", invulnerable, MOB, 0f, 0f, NA),
                // a teammate's hit refused, a prop's included
                row("an effect's 10", "from a teammate", NOTHING, fromATeammate(EFFECT), 0f, 0f, 0f),
                row("a mob's 3", "from a teammate", NOTHING, fromATeammate(MOB), 0f, 0f, NA),
                // On Damage Incoming's Set Damage before the armour (20 through 15 is 16, through 17 is 14.4; 6 through
                // 15 is 3.12, through 17 is 2.64), and its Cancel
                row("an effect's 10", "On Damage Incoming doubling it", doubling, EFFECT, 16f, 14.4f, 16f),
                row("a mob's 3", "On Damage Incoming doubling it", doubling, MOB, 3.12f, 2.64f, NA),
                row("an effect's 10", "On Damage Incoming cancelling it", refusing, EFFECT, 0f, 0f, 0f),
                row("a mob's 3", "On Damage Incoming cancelling it", refusing, MOB, 0f, 0f, NA),
                // armour past Minecraft's 30 is 30 on every body (50 through 30: the floor, 6 points, 24% — 38; 100:
                // 76),
                // toughness past 20 is 20 (50 through 15 and 20 is 34.29, through 17 is 30.29)
                row("an effect's 50", "25 armour given (40)", wearing(armour(25f, 60f)), EFFECT_50, 38f, 38f, 38f),
                row("an effect's 100", "185 armour given (200)", wearing(armour(185f, 60f)), EFFECT_100, 76f, 76f, 76f),
                row(
                        "an effect's 50",
                        "50 toughness given",
                        wearing(toughness(50f, 60f)),
                        EFFECT_50,
                        34.2857f,
                        30.2857f,
                        34.2857f),
                // a hit never heals: a Set Damage below nothing, an incoming effect that turns it below nothing, or
                // one that writes no damage and leaves the number as it was
                row("an effect's 10", "On Damage Incoming setting −5", belowNothing, EFFECT, 0f, 0f, 0f),
                row("a mob's 3", "On Damage Incoming setting −5", belowNothing, MOB, 0f, 0f, NA),
                row("an effect's 10", "a negating incoming effect", NEGATING_INCOMING, EFFECT, 0f, NA, 0f),
                row("a mob's 3", "a negating incoming effect", NEGATING_INCOMING, MOB, 0f, NA, NA),
                row("an effect's 10", "an incoming effect writing no damage", MUTE_INCOMING, EFFECT, 6f, NA, 6f),
                row("a mob's 3", "an incoming effect writing no damage", MUTE_INCOMING, MOB, 1.38f, NA, NA));
    }

    /**
     * The table. First that the three bodies wear what the table says: Minecraft's number is the whole armour, and an
     * ability system's {@code es:armor} is the same number.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void everyHitTakesOneRouteOnEveryBody(GameTestHelper helper) {
        buildFloor(helper);
        Bench bench = new Bench(ascBody(helper, new BlockPos(6, 2, 5), false), prop(helper, new BlockPos(4, 2, 5), 0f));

        AscBody asc = (AscBody) Column.ABILITY_SYSTEM.make(helper);
        PlainBody plain = (PlainBody) Column.ZOMBIE.make(helper);
        assertEq(helper, "the pig wears 15", 15, asc.pig().getArmorValue());
        assertEq(helper, "⭐ which is its es:armor", 15f, asc.system().attribute(AttributeSets.ARMOR), EPS);
        assertEq(helper, "the zombie wears 17", 17, plain.zombie().getArmorValue());
        asc.pig().discard();
        plain.zombie().discard();

        List<String> wrong = new ArrayList<>();
        int read = 0;
        for (Row row : table()) {
            for (Column column : Column.values()) {
                float expected = row.expected(column);
                if (Float.isNaN(expected)) {
                    continue;
                }
                Target target = column.make(helper);
                try {
                    row.setup().accept(target);
                    SAW_VANILLA.clear();
                    float lost = row.how().land(bench, target);
                    read++;
                    String what = row.hit() + " under " + row.under() + " on " + column;
                    if (!(Math.abs(lost - expected) <= EPS)) {
                        wrong.add(what + ": expected " + expected + ", lost " + lost);
                    }
                    if (row.tagged() != null && target.system() != null && !SAW_VANILLA.equals(List.of(row.tagged()))) {
                        wrong.add(what + ": the incoming effect ran " + SAW_VANILLA
                                + " (effect.damage.vanilla per run), expected [" + row.tagged() + "]");
                    }
                } finally {
                    target.entity().discard();
                }
            }
        }
        if (!wrong.isEmpty()) {
            helper.fail(wrong.size() + " of " + read + " readings wrong:\n" + String.join("\n", wrong));
        }
        helper.succeed();
    }

    // ---- whether it was taken ----

    /**
     * What a body answers an effect's damage with — what the effect's cues are played by: false when it was refused,
     * true when it was taken, for however little.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodySaysWhetherItTookAnEffectsDamage(GameTestHelper helper) {
        buildFloor(helper);
        Bench bench = new Bench(ascBody(helper, new BlockPos(6, 2, 5), false), prop(helper, new BlockPos(4, 2, 5), 0f));
        Consumer<Target> golden = t -> {
            if (t.entity() instanceof LivingEntity living) {
                living.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(40d);
                living.setAbsorptionAmount(40f);
            }
        };
        Consumer<Target> teammate = t -> {
            Teams.setTeam(bench.swordsman().pig(), SIDE);
            Teams.setTeam(t.entity(), SIDE);
        };
        record Asked(String under, Consumer<Target> setup, boolean taken) {}
        List<Asked> table = List.of(
                new Asked("nothing", NOTHING, true),
                new Asked("golden hearts", golden, true),
                new Asked("Set Damage 0", t -> Body.of(t.entity()).onDamageIncoming(in -> in.setAmount(0f)), true),
                new Asked(
                        "On Damage Incoming's Cancel",
                        t -> Body.of(t.entity()).onDamageIncoming(DamageEvents.Incoming::cancel),
                        false),
                new Asked("Invulnerable", t -> t.entity().setInvulnerable(true), false),
                new Asked("es:invulnerable", wearing(standard(StandardEffects.INVULNERABLE)), false),
                new Asked("a teammate's", teammate, false));

        List<String> wrong = new ArrayList<>();
        for (Asked row : table) {
            for (Column column : Column.values()) {
                Target target = column.make(helper);
                try {
                    row.setup().accept(target);
                    EffectSpec spec = new EffectSpec(
                            BLOW,
                            1,
                            EffectContext.from(
                                    bench.swordsman().pig(), bench.swordsman().pig()),
                            null);
                    boolean taken = target.system() != null
                            ? target.system().damage(10f, spec)
                            : PlainBodyTarget.of(living(target), null).damage(10f, spec);
                    if (taken != row.taken()) {
                        wrong.add(row.under() + " on " + column + " answered " + taken);
                    }
                } finally {
                    Teams.setTeam(bench.swordsman().pig(), null);
                    target.entity().discard();
                }
            }
        }
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(1, 2, 1));
        EffectSpec blow = EffectSpec.of(BLOW);
        if (!UnlivingTarget.of(boat, null).damage(1f, blow)) {
            wrong.add("a boat refused a blow");
        }
        boat.setInvulnerable(true);
        if (UnlivingTarget.of(boat, null).damage(1f, blow)) {
            wrong.add("an invulnerable boat took one");
        }
        boat.discard();
        if (!wrong.isEmpty()) {
            helper.fail(String.join("\n", wrong));
        }
        helper.succeed();
    }

    // ---- what is not a number ----

    private static void still(Entity body) {
        body.setDeltaMovement(Vec3.ZERO);
        body.hasImpulse = false;
    }

    private static float moved(Entity body) {
        return (float) body.getDeltaMovement().horizontalDistance();
    }

    /**
     * Super armour, on a body with an ability system and on a plain zombie holding it from a lasting effect: a zombie's
     * blow and a script's Apply Damage with knockback move neither, and both hits land in full. The same two without it
     * move both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void superArmourIsMovedByNoKnockbackAndStillTakesTheHit(GameTestHelper helper) {
        buildFloor(helper);
        AscBody swordsman = ascBody(helper, new BlockPos(6, 2, 5), false);
        Zombie brute = zombie(helper, new BlockPos(7, 2, 2), false).zombie();
        EffectDef superArmour = standard(StandardEffects.SUPER_ARMOR);

        List<Target> bodies = List.of(
                ascBody(helper, new BlockPos(1, 2, 1), true),
                zombie(helper, new BlockPos(4, 2, 1), true),
                ascBody(helper, new BlockPos(1, 2, 4), true),
                zombie(helper, new BlockPos(4, 2, 4), true));
        float[] blow = {1.38f, 1.14f, 1.38f, 1.14f};
        float[] script = {6f, 5.2f, 6f, 5.2f};
        for (int i = 0; i < 2; i++) {
            bodies.get(i).wear(superArmour);
        }
        assertTrue(
                helper,
                "a plain zombie in super armour",
                PlainBodyEffects.hasTag(bodies.get(1).entity(), EsGameplayTags.STATE_SUPER_ARMOR));

        for (int i = 0; i < bodies.size(); i++) {
            Target body = bodies.get(i);
            boolean firm = i < 2;
            String which = (firm ? "in super armour, " : "out of it, ") + (i % 2 == 0 ? "ability system" : "zombie");

            still(body.entity());
            living(body).invulnerableTime = 0;
            float before = body.health();
            assertTrue(helper, "the zombie's blow lands on " + which, brute.doHurtTarget(body.entity()));
            assertEq(helper, "⭐ and takes all of it, " + which, blow[i], before - body.health(), EPS);
            assertTrue(
                    helper,
                    (firm ? "⭐ the blow moves nothing " : "the blow moves the body ") + which + ": "
                            + moved(body.entity()),
                    firm ? moved(body.entity()) < 1e-3f : moved(body.entity()) > 0.1f);

            still(body.entity());
            living(body).invulnerableTime = 0;
            before = body.health();
            CombatLibrary.applyDamage(
                    ScriptContext.of(null, null, 0f, null),
                    body.entity(),
                    10f,
                    swordsman.pig(),
                    null,
                    "",
                    1f,
                    true,
                    false);
            assertEq(helper, "⭐ Apply Damage takes all of it, " + which, script[i], before - body.health(), EPS);
            assertTrue(
                    helper,
                    (firm ? "⭐ and its knockback moves nothing " : "and its knockback moves the body ") + which + ": "
                            + moved(body.entity()),
                    firm ? moved(body.entity()) < 1e-3f : moved(body.entity()) > 0.1f);
        }
        helper.succeed();
    }

    /**
     * An arrow flown into {@code body} from 1.5 blocks along x, out of {@code bow}: Minecraft's own flight, hit, hurt
     * knockback and — from a Punch bow — {@code AbstractArrow.doKnockback}'s extra push, which has no event.
     *
     * @return how far it was set moving along the ground
     */
    private static float arrowInto(GameTestHelper helper, Entity body, ItemStack bow) {
        still(body);
        if (body instanceof LivingEntity living) {
            living.invulnerableTime = 0;
        }
        Arrow arrow = new Arrow(
                helper.getLevel(),
                body.getX() - 1.5,
                body.getY() + body.getBbHeight() / 2,
                body.getZ(),
                new ItemStack(Items.ARROW),
                bow);
        arrow.setDeltaMovement(1.5, 0.0, 0.0);
        for (int i = 0; i < 4 && !arrow.isRemoved(); i++) {
            arrow.tick();
        }
        return moved(body);
    }

    private static ItemStack bow(GameTestHelper helper, int punch) {
        ItemStack bow = new ItemStack(Items.BOW);
        if (punch > 0) {
            bow.enchant(
                    helper.getLevel()
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.PUNCH),
                    punch);
        }
        return bow;
    }

    @Nullable
    private static AttributeModifier firmModifier(LivingEntity body) {
        return body.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getModifier(VanillaAttributeBridge.SUPER_ARMOR_ID);
    }

    /**
     * A Punch II arrow's extra push, which comes with no event, moves no body in super armour — an ability system's,
     * or a plain zombie's from a lasting effect — as its knockback resistance is held at 1 by a modifier of its own,
     * not shown as {@code es:knockback_resistance}. Out of the same bow the same arrow pushes a body without it further
     * than a plain arrow does, so the push is there to stop. Once super armour is over, the modifier is gone and the
     * Punch arrow pushes again.
     */
    @GameTest(template = "empty", timeoutTicks = 80)
    @PrefixGameTestTemplate(false)
    public static void aPunchArrowDoesNotMoveSuperArmour(GameTestHelper helper) {
        buildFloor(helper);
        ItemStack plain = bow(helper, 0);
        ItemStack punch = bow(helper, 2);
        Pig bare = pig(helper, new BlockPos(4, 2, 0));
        Pig punched = pig(helper, new BlockPos(4, 2, 2));
        AscBody firm = ascBody(helper, new BlockPos(4, 2, 4), false);
        Zombie zombie = zombie(helper, new BlockPos(4, 2, 6), false).zombie();
        EffectDef superArmour = standard(StandardEffects.SUPER_ARMOR);
        firm.wear(superArmour);
        PlainBodyTarget.of(zombie, null).apply(EffectSpec.of(superArmour), 0);

        for (LivingEntity body : List.of(firm.pig(), zombie)) {
            String which = body == zombie ? "the zombie" : "the ability system's body";
            assertTrue(helper, "⭐ super armour holds " + which + "'s knockback resistance", firmModifier(body) != null);
            assertEq(helper, "at 1", 1f, (float) body.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), EPS);
        }
        assertEq(
                helper,
                "⭐ which is not es:knockback_resistance",
                0f,
                firm.system().attribute(AttributeSets.KNOCKBACK_RESISTANCE),
                EPS);
        assertTrue(
                helper,
                "nor the zombie's",
                PlainBodyEffects.of(zombie).attributes().current(AttributeSets.KNOCKBACK_RESISTANCE) < 0.1f);

        float hurtOnly = arrowInto(helper, bare, plain);
        float withPunch = arrowInto(helper, punched, punch);
        assertTrue(helper, "a plain arrow pushes a bare body: " + hurtOnly, hurtOnly > 0.1f);
        assertTrue(
                helper,
                "⭐ and a Punch II arrow further: " + withPunch + " against " + hurtOnly,
                withPunch > hurtOnly + 0.5f);
        for (LivingEntity body : List.of(firm.pig(), zombie)) {
            String which = body == zombie ? "the zombie" : "the ability system's body";
            float before = body.getHealth();
            float moved = arrowInto(helper, body, punch);
            assertTrue(helper, "the Punch arrow hits " + which, before - body.getHealth() > 0f);
            assertTrue(helper, "⭐ and moves " + which + " not at all: " + moved, moved < 1e-3f);
        }

        // es:super_armor's own second
        helper.runAfterDelay(30, () -> {
            for (LivingEntity body : List.of(firm.pig(), zombie)) {
                String which = body == zombie ? "the zombie's" : "the ability system's body's";
                assertTrue(helper, "⭐ super armour over: " + which + " modifier gone", firmModifier(body) == null);
                assertEq(
                        helper,
                        "and its knockback resistance its own again",
                        0f,
                        (float) body.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE),
                        0.06f);
            }
            assertTrue(helper, "nothing parked on the zombie", PlainBodyEffects.of(zombie) == null);
            float moved = arrowInto(helper, firm.pig(), punch);
            assertTrue(helper, "⭐ and the Punch arrow pushes it again: " + moved, moved > hurtOnly + 0.5f);
            helper.succeed();
        });
    }

    private static final EffectDef UNMAKE = EffectDef.instant(
            "estest:pipeline_unmake", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1000f));

    /**
     * A plain zombie an effect writes to no health dies as a hit would kill it: Minecraft's death event, the kill the
     * body's that applied the effect, as its blow's would be, and {@code event.kill} to that body, once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aZombieAnEffectTakesToNothingDies(GameTestHelper helper) {
        buildFloor(helper);
        AscBody killer = ascBody(helper, new BlockPos(6, 2, 5), false);
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 2), true).zombie();
        List<GameplayEventData> kills = new ArrayList<>();
        killer.system().addEventListener(EsGameplayTags.EVENT_KILL, kills::add);
        List<LivingEntity> deaths = new ArrayList<>();
        Consumer<LivingDeathEvent> spy = event -> {
            if (event.getEntity() == zombie) {
                deaths.add(event.getEntity());
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDeathEvent.class, spy);
        try {
            effectHit(killer, zombie, UNMAKE, 0f);
        } finally {
            NeoForge.EVENT_BUS.unregister(spy);
        }

        assertTrue(helper, "it is dead", zombie.isDeadOrDying());
        assertEq(helper, "⭐ Minecraft was told of its death once", 1, deaths.size());
        assertTrue(
                helper,
                "⭐ Minecraft's kill is the pig's, as its blow's would be",
                zombie.getKillCredit() == killer.pig());
        assertEq(helper, "⭐ its killer was told once", 1, kills.size());
        assertTrue(helper, "by itself", kills.get(0).instigator() == killer.pig());
        assertTrue(helper, "about the zombie", kills.get(0).target() == zombie);
        helper.succeed();
    }

    private static boolean dropped(GameTestHelper helper, LivingEntity body, Item what) {
        return !helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, body.getBoundingBox().inflate(3), item -> item.getItem()
                        .is(what))
                .isEmpty();
    }

    private static boolean droppedExperience(GameTestHelper helper, LivingEntity body) {
        return !helper.getLevel()
                .getEntitiesOfClass(ExperienceOrb.class, body.getBoundingBox().inflate(3))
                .isEmpty();
    }

    /**
     * A player's effect writing a body's health to nothing is the player's kill, as the player's blow would be: what
     * only a player's kill drops — experience, and the equipment a mob drops only then (a chance of 1, not past it) —
     * on a plain zombie and on a pig with an ability system alike.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayersEffectTakingABodyToNothingIsThePlayersKill(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absoluteVec(new Vec3(4, 2, 8)));
            Zombie zombie = zombie(helper, new BlockPos(2, 2, 2), false).zombie();
            zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BLAZE_ROD));
            zombie.setDropChance(EquipmentSlot.MAINHAND, 1f);
            AscBody pig = ascBody(helper, new BlockPos(6, 2, 2), false);

            PlainBodyTarget.of(zombie, player)
                    .apply(new EffectSpec(UNMAKE, 1, EffectContext.from(player, player), null), player.getId());
            pig.system()
                    .applyEffect(new EffectSpec(UNMAKE, 1, EffectContext.from(player, player), null), player.getId());

            assertTrue(helper, "the zombie is dead", zombie.isDeadOrDying());
            assertTrue(helper, "⭐ the player's kill", zombie.getKillCredit() == player);
            assertTrue(helper, "⭐ it dropped its experience", droppedExperience(helper, zombie));
            assertTrue(helper, "⭐ and what it held", dropped(helper, zombie, Items.BLAZE_ROD));
            assertTrue(helper, "the pig is dead", pig.pig().isDeadOrDying());
            assertTrue(helper, "⭐ the player's kill too", pig.pig().getKillCredit() == player);
            assertTrue(helper, "⭐ it dropped its experience too", droppedExperience(helper, pig.pig()));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * What a lasting effect on a plain zombie did to Minecraft's armour goes when the effect does, and so does the
     * zombie's entry: nothing of ours is left on it.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aZombiesLastingEffectGivesItsArmourBack(GameTestHelper helper) {
        buildFloor(helper);
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 2), true).zombie();
        PlainBodyTarget.of(zombie, null).apply(EffectSpec.of(armour(-8f, 0.25f)), 0);
        assertEq(helper, "⭐ Minecraft sees the 8 taken", 9, zombie.getArmorValue());

        helper.runAfterDelay(15, () -> {
            assertEq(helper, "⭐ and its 17 again once the effect is over", 17, zombie.getArmorValue());
            assertTrue(
                    helper,
                    "with nothing of ours on it",
                    !zombie.getAttribute(Attributes.ARMOR).hasModifier(VanillaAttributeBridge.ID));
            assertTrue(helper, "and nothing parked on it", PlainBodyEffects.of(zombie) == null);
            helper.succeed();
        });
    }

    private static final EffectDef HALF_ARMOUR = EffectDef.builder("estest:pipeline_half_armour")
            .lasting(60f)
            .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.MULTIPLY_ADDITIVE, 0.5f))
            .build();

    /** Another mod's ×{@code 1 + by} on Minecraft's armour, under an id of its own. */
    private static void anotherModMultiplies(LivingEntity body, double by) {
        body.getAttribute(Attributes.ARMOR)
                .addTransientModifier(new AttributeModifier(
                        ResourceLocation.fromNamespaceAndPath("othermod", "armour"),
                        by,
                        AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private static float vanillaArmour(LivingEntity body) {
        return (float) body.getAttributeValue(Attributes.ARMOR);
    }

    /**
     * Under another mod's multiplier on Minecraft's armour, Minecraft's armour is still the body's one armour number:
     * 15 worn × 1.5 is 22.5, and an effect's +4 makes both 26.5 (not 28.5), its −50% 11.25 (not 3.75 under) — on a body
     * with an ability system and on a plain zombie (17 worn, 25.5). Under a ×0 nothing can be pushed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherModsArmourMultiplierKeepsOneArmourNumber(GameTestHelper helper) {
        buildFloor(helper);
        AscBody added = ascBody(helper, new BlockPos(1, 2, 1), true);
        AscBody halved = ascBody(helper, new BlockPos(3, 2, 1), true);
        AscBody nothing = ascBody(helper, new BlockPos(5, 2, 1), true);
        Zombie zombie = zombie(helper, new BlockPos(1, 2, 4), true).zombie();
        anotherModMultiplies(added.pig(), 0.5);
        anotherModMultiplies(halved.pig(), 0.5);
        anotherModMultiplies(nothing.pig(), -1.0);
        anotherModMultiplies(zombie, 0.5);
        for (AscBody body : List.of(added, halved, nothing)) {
            frameThenTick(body.pig());
        }
        assertEq(
                helper,
                "the mod's ×1.5 over 15 worn is es:armor",
                22.5f,
                added.system().attribute(AttributeSets.ARMOR),
                EPS);

        added.wear(armour(4f, 60f));
        halved.wear(HALF_ARMOUR);
        nothing.wear(armour(4f, 60f));
        PlainBodyTarget.of(zombie, null).apply(EffectSpec.of(armour(4f, 60f)), 0);
        for (AscBody body : List.of(added, halved, nothing)) {
            frameThenTick(body.pig());
        }

        assertEq(helper, "+4: es:armor 26.5", 26.5f, added.system().attribute(AttributeSets.ARMOR), EPS);
        assertEq(helper, "⭐ and Minecraft's armour 26.5 with it", 26.5f, vanillaArmour(added.pig()), EPS);
        assertEq(helper, "−50%: es:armor 11.25", 11.25f, halved.system().attribute(AttributeSets.ARMOR), EPS);
        assertEq(helper, "⭐ and Minecraft's armour 11.25 with it", 11.25f, vanillaArmour(halved.pig()), EPS);
        assertEq(helper, "⭐ the zombie's +4 is Minecraft's 29.5", 29.5f, vanillaArmour(zombie), EPS);
        assertEq(helper, "under a ×0 Minecraft's armour is 0", 0f, vanillaArmour(nothing.pig()), EPS);
        assertTrue(
                helper,
                "⭐ with nothing of ours pushed under it",
                !nothing.pig().getAttribute(Attributes.ARMOR).hasModifier(VanillaAttributeBridge.ID));
        helper.succeed();
    }

    private static final EffectDef MORE_ARMOUR = EffectDef.builder("estest:pipeline_more_armour")
            .lasting(30f)
            .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
            .build();

    /**
     * A player with no ability system keeps its lasting effects through a portal: its one entry goes with it to the
     * other dimension, another effect there lands in that same entry, and Minecraft's armour is what both give — with
     * nothing left in the dimension it came from pushing what the first gave over it.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aPlayersLastingEffectsGoThroughAPortalWithIt(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        if (nether == null) {
            helper.fail("no Nether on this server: a change of dimension cannot be driven");
            return;
        }
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absoluteVec(new Vec3(2, 2, 2)));
            PlainBodyTarget.of(player, null).apply(EffectSpec.of(armour(8f, 30f)), 0);
            PlainBodyTarget parked = PlainBodyEffects.of(player);
            assertTrue(helper, "parked", parked != null);
            assertEq(helper, "8 armour given", 8, player.getArmorValue());

            player.changeDimension(new DimensionTransition(
                    nether, new Vec3(0.5, 130, 0.5), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
            assertTrue(helper, "in the Nether", player.level() == nether);
            assertTrue(helper, "⭐ its entry went with it", PlainBodyEffects.of(player) == parked);
            PlainBodyTarget.of(player, null).apply(EffectSpec.of(MORE_ARMOUR), 0);
            assertTrue(helper, "⭐ and another effect there lands in it", PlainBodyEffects.of(player) == parked);
            assertEq(helper, "12 armour", 12, player.getArmorValue());
        } catch (RuntimeException e) {
            helper.getLevel().getServer().getPlayerList().remove(player);
            throw e;
        }
        helper.runAfterDelay(10, () -> {
            try {
                assertEq(helper, "⭐ still 12 ten ticks on", 12, player.getArmorValue());
            } finally {
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });
    }

    private static final EffectDef KILL_BLOW = EffectDef.builder("estest:pipeline_kill_blow")
            .execution(DamageExecution.ID)
            .component(new EffectComponents.DamageType("minecraft:generic_kill"))
            .build();

    private static final EffectDef UNHARMED = EffectDef.builder("estest:pipeline_unharmed")
            .lasting(60f)
            .modifier(EffectModifier.of(AttributeSets.DAMAGE_TAKEN, ModOp.ADD_BASE, -1f))
            .build();

    /**
     * What a body holds against its hits — {@code es:damage_taken} 0, {@code es:vanilla_damage_taken} 0, an incoming
     * effect that turns every hit to nothing — keeps a blow off, and not the void or {@code /kill}, as
     * {@code state.invulnerable} does not: on a body with an ability system, a plain zombie and a prop.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void nothingABodyHoldsOutlastsTheVoidOrKill(GameTestHelper helper) {
        buildFloor(helper);
        Bench bench = new Bench(ascBody(helper, new BlockPos(6, 2, 5), false), prop(helper, new BlockPos(4, 2, 5), 0f));
        Consumer<Target> unharmed = t -> {
            t.wear(UNHARMED);
            if (t.system() != null) {
                t.system().attributes().setBase(VanillaRule.DAMAGE_TAKEN.attribute(), 0f);
                t.system().setIncomingDamageEffect(NEGATING_EFFECT);
            }
        };
        for (Column column : Column.values()) {
            Target target = column.make(helper);
            unharmed.accept(target);
            assertEq(helper, "an effect's 10 does nothing to the " + column, 0f, EFFECT.land(bench, target), EPS);
            if (target.entity() instanceof LivingEntity living) {
                living.invulnerableTime = 0;
                float before = target.health();
                living.hurt(living.damageSources().fellOutOfWorld(), 4f);
                assertEq(helper, "⭐ the void takes its 4 off the " + column, 4f, before - target.health(), EPS);
                living.kill();
                assertTrue(helper, "⭐ and /kill kills the " + column, living.isDeadOrDying());
            } else {
                effectHit(bench.swordsman(), target.entity(), KILL_BLOW, 1000f);
                assertTrue(helper, "⭐ an effect typed as /kill's takes the prop to nothing", target.health() <= 0f);
            }
        }
        helper.succeed();
    }

    /**
     * A hit with no damage type that no living body dealt — a trap's Apply Damage, or nobody's — pushes nobody, as
     * Minecraft's generic does not: {@code es:generic} carries generic's tags but the armour one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTrapsTypelessHitPushesNobody(GameTestHelper helper) {
        buildFloor(helper);
        Holder<DamageType> generic = helper.getLevel()
                .registryAccess()
                .registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(EsDamage.GENERIC);
        assertTrue(helper, "⭐ es:generic is no_knockback", generic.is(DamageTypeTags.NO_KNOCKBACK));
        assertTrue(helper, "and physical", generic.is(Tags.DamageTypes.IS_PHYSICAL));
        assertTrue(helper, "but the armour takes it", !generic.is(DamageTypeTags.BYPASSES_ARMOR));
        assertTrue(helper, "and a shield", !generic.is(DamageTypeTags.BYPASSES_SHIELD));
        for (String tick : List.of("poison", "burning")) {
            Holder<DamageType> type = helper.getLevel()
                    .registryAccess()
                    .registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(ResourceKey.create(
                            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, tick)));
            assertTrue(
                    helper,
                    "⭐ es:" + tick + " pushes nobody, as magic and on_fire",
                    type.is(DamageTypeTags.NO_KNOCKBACK));
        }

        Prop trap = prop(helper, new BlockPos(1, 2, 4), 0f);
        for (Entity from : Arrays.asList(trap.prop(), null)) {
            String whose = from == null ? "nobody's" : "a trap's";
            Zombie zombie = zombie(helper, new BlockPos(4, 2, 1), false).zombie();
            try {
                still(zombie);
                float before = zombie.getHealth();
                EsDamage.apply(zombie, 4f, from, null, null);
                // through the zombie's own 2 armour: the floor, 0.4 points, 1.6%
                assertEq(helper, whose + " hit lands", 3.936f, before - zombie.getHealth(), EPS);
                assertTrue(helper, "⭐ and " + whose + " pushes nothing: " + moved(zombie), moved(zombie) < 1e-4f);
            } finally {
                zombie.discard();
            }
        }
        helper.succeed();
    }

    /**
     * A plain zombie invulnerable through a lasting effect refuses an effect's shove and throw, as an ability system's
     * body does; the same effect shoves and throws a zombie without it.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aZombieWearingInvulnerabilityIsNeitherShovedNorThrown(GameTestHelper helper) {
        buildFloor(helper);
        PlainBody guarded = zombie(helper, new BlockPos(1, 2, 1), false);
        PlainBody open = zombie(helper, new BlockPos(5, 2, 5), false);
        guarded.wear(standard(StandardEffects.INVULNERABLE));
        // apart: a knock-up turns a body that refuses it away from the whole effect (Knockup.canApply), which would
        // keep the shove beside it from ever being asked
        EffectDef shove = EffectDef.builder("estest:pipeline_shove")
                .component(new EffectComponents.Knockback(EffectMagnitude.constant(1.2f)))
                .build();
        EffectDef throwUp = EffectDef.builder("estest:pipeline_throw")
                .component(new EffectComponents.Knockup(EffectMagnitude.constant(2f)))
                .build();
        double guardedGround = guarded.zombie().getY();
        double openGround = open.zombie().getY();
        still(guarded.zombie());
        still(open.zombie());
        guarded.wear(shove);
        open.wear(shove);
        assertTrue(helper, "the shove moves an open zombie: " + moved(open.zombie()), moved(open.zombie()) > 0.5f);
        assertTrue(
                helper,
                "⭐ not one wearing invulnerability: " + moved(guarded.zombie()),
                moved(guarded.zombie()) < 0.05f);
        guarded.wear(throwUp);
        open.wear(throwUp);
        helper.runAfterDelay(6, () -> {
            assertTrue(
                    helper,
                    "the throw lifts an open zombie: " + open.zombie().getY(),
                    open.zombie().getY() > openGround + 1);
            assertTrue(
                    helper,
                    "⭐ not one wearing invulnerability: " + guarded.zombie().getY(),
                    guarded.zombie().getY() < guardedGround + 0.3);
            helper.succeed();
        });
    }
}
