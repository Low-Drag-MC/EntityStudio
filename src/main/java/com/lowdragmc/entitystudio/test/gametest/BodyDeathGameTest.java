package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyDeaths;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * A body's death (doc 52 §4.18.7): the ability system on a body that dies marks it {@code state.dead} and tells it
 * {@code event.death} from its killer; a dead body something on it still holds — a death ability holding
 * {@code state.dying} — stays in the world, for no longer than {@link BodyDeaths#MAX_HOLD_TICKS} past Minecraft's second.
 *
 * <p>World tests, on pigs carrying an ability system: the death is Minecraft's — a hit that takes the last of a body's
 * health — and the body going away is Minecraft's too ({@code LivingEntity.tickDeath}), ticked by the level as any mob's is.
 * Where it matters, an AI controller sits before the ability system on the same object, so that a death told to only the
 * first part, or a hold asked of only the first part, misses the ability system.
 */
@GameTestHolder(EntityStudio.MODID)
public class BodyDeathGameTest {

    private static final String BATCH = "body_death";
    /** An execution taking a thousand health. */
    private static final String DRAIN_ALL = "estest:death_drain_all";
    /** An execution giving fifty. */
    private static final String MEND = "estest:death_mend";

    private static final float EPS = 1e-4f;
    /** What the dying body was wearing as it died. */
    private static final GameplayTag WEARING = GameplayTag.of("estest.death.wearing");
    /** What its killer holds. */
    private static final GameplayTag KILLER = GameplayTag.of("estest.death.killer");
    /** What an attack of the killer's was, captured as it was made. */
    private static final GameplayTag ATTACK = GameplayTag.of("estest.death.attack");
    /** What the killing effect says of itself. */
    private static final GameplayTag BLOW = GameplayTag.of("estest.death.blow");
    /** Minecraft's: a dead body goes on the tick its {@code deathTime} reaches 20. */
    private static final int VANILLA_DEATH_TICKS = 20;

    private record Fixture(Pig pig, AbilitySystemComponent system, @Nullable AIControllerComponent ai) {}

    /** A pig with twenty health carrying an ability system, at ({@code x}, {@code z}); an AI controller before it with {@code withAi}. */
    private static Fixture body(GameTestHelper helper, int x, int z, boolean withAi) {
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(x, 2, z)));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), clipLibrary(), root -> {
            if (withAi) {
                root.addComponent(new AIControllerComponent());
            }
            root.addComponent(new AbilitySystemComponent());
        });
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
        // the ability system bridges to Minecraft once its body is in a world
        frameThenTick(pig);
        return new Fixture(pig, system, component.owner().getComponent(AIControllerComponent.class));
    }

    /**
     * A death ability: started by {@code event.death}, holding {@code state.dying} until something ends it — and
     * {@code ability.death}, the one kind a dead body starts.
     */
    private static AbilityDef dying(String name) {
        return dying(name, run -> {});
    }

    /** A death ability doing {@code onActivate} as it starts. */
    private static AbilityDef dying(String name, GameplayAbility onActivate) {
        return GameplayAbilities.register(
                "estest:death_" + name,
                new AbilitySettings(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_DEATH),
                        null,
                        GameplayTagContainer.of(EsGameplayTags.STATE_DYING),
                        null,
                        null,
                        "",
                        "",
                        null,
                        List.of(AbilityTrigger.onEvent(EsGameplayTags.EVENT_DEATH.name()))),
                () -> onActivate);
    }

    /** Takes the last of {@code f}'s health: a blow of 1000. */
    private static void kill(Fixture f, Pig killer) {
        f.pig.hurt(f.pig.damageSources().mobAttack(killer), 1000f);
    }

    private static List<GameplayEventData> listen(Fixture f) {
        List<GameplayEventData> heard = new ArrayList<>();
        f.system.addEventListener(EsGameplayTags.EVENT_DEATH, heard::add);
        return heard;
    }

    // ---- told ----

    /**
     * Dead, and told who killed it and how — Lyra's {@code GameplayEvent.Death}: the killer as instigator and the
     * killer's tags as its tags, the body as target and what it was wearing as it died, the killing blow as Minecraft took
     * it, through the armour, as the magnitude. {@code state.dead} — replicated — is held before the event goes, and is not
     * among what the body was wearing; the AI controller before the ability system was told too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeadBodyIsDeadAndToldWhoKilledItAndHow(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, true);
        Fixture killer = body(helper, 5, 5, false);
        killer.system.addLooseTag(KILLER);
        f.system.addLooseTag(WEARING);
        f.system.applyEffectToSelf(EffectDef.builder("estest:death_armour")
                .lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());
        List<GameplayEventData> heard = new ArrayList<>();
        List<Boolean> deadAsTold = new ArrayList<>();
        List<Boolean> steeredAsTold = new ArrayList<>();
        f.system.addEventListener(EsGameplayTags.EVENT_DEATH, event -> {
            heard.add(event);
            deadAsTold.add(f.system.hasTag(EsGameplayTags.STATE_DEAD));
            steeredAsTold.add(f.ai.isEnabled());
        });
        float[] taken = {Float.NaN};
        Consumer<LivingDamageEvent.Post> took = event -> {
            if (event.getEntity() == f.pig) {
                taken[0] = event.getNewDamage();
            }
        };
        assertTrue(helper, "not dead yet", !f.system.hasTag(EsGameplayTags.STATE_DEAD));
        assertTrue(helper, "an AI controller beside it, switched on", f.ai != null && f.ai.isEnabled());

        NeoForge.EVENT_BUS.addListener(took);
        try {
            kill(f, killer.pig);
        } finally {
            NeoForge.EVENT_BUS.unregister(took);
        }

        assertTrue(helper, "the body is dead", f.pig.isDeadOrDying());
        assertTrue(
                helper,
                "⭐ and holds state.dead, replicated",
                f.system.replicatedTags().hasTagExact(EsGameplayTags.STATE_DEAD));
        assertEq(helper, "⭐ told once", 1, heard.size());
        GameplayEventData event = heard.get(0);
        assertTrue(helper, "by its killer", event.instigator() == killer.pig);
        assertTrue(helper, "about itself", event.target() == f.pig);
        assertTrue(
                helper,
                "the armour took some of the blow — else the blow as taken and as dealt are one number: " + taken[0],
                taken[0] > 0f && taken[0] < 1000f);
        assertEq(helper, "⭐ the killing blow as Minecraft took it", taken[0], event.magnitude(), EPS);
        assertTrue(
                helper,
                "the killer's tags: " + event.instigatorTags(),
                event.instigatorTags().hasTagExact(KILLER));
        assertTrue(
                helper,
                "what it wore as it died: " + event.targetTags(),
                event.targetTags().hasTagExact(WEARING) && !event.targetTags().hasTagExact(EsGameplayTags.STATE_DEAD));
        assertEq(helper, "no effect of ours killed it", EffectContext.NONE, event.context());
        assertTrue(helper, "and it was already dead when told", deadAsTold.equals(List.of(true)));
        assertTrue(
                helper,
                "⭐ told while its controller still steered it — the controller, first in the prefab, lets go "
                        + "after the rest have heard",
                steeredAsTold.equals(List.of(true)));
        assertTrue(helper, "⭐ and then it let the body go", !f.ai.isEnabled());
        helper.succeed();
    }

    /**
     * An effect taking the last of the health is a death too — a plain −1000 modifier on {@code es:health}, not a
     * hit: Minecraft's {@code setHealth(0)} alone would leave the body to vanish a second later, unmarked and untold. Told by
     * the effect's instigator, in the effect's context, the modifier as the blow; its controller lets it go.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectTakingTheLastOfTheHealthIsADeath(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, true);
        Fixture killer = body(helper, 5, 5, false);
        EffectContext context = EffectContext.from(killer.pig, killer.pig).withAbility("estest:death_curse");
        EffectSpec spec = killer.system.makeOutgoingSpec(
                EffectDef.instant(
                        "estest:death_drain", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1000f)),
                1,
                context);
        List<GameplayEventData> heard = listen(f);

        f.system.applyEffect(spec, killer.pig.getId());

        assertTrue(helper, "the body is dead", f.pig.isDeadOrDying());
        assertTrue(helper, "⭐ marked dead", f.system.replicatedTags().hasTagExact(EsGameplayTags.STATE_DEAD));
        assertEq(helper, "⭐ told once", 1, heard.size());
        GameplayEventData event = heard.get(0);
        assertTrue(helper, "by the effect's instigator", event.instigator() == killer.pig);
        assertEq(helper, "in its context", context, event.context());
        assertEq(
                helper, "the modifier as the blow: twenty health less minus a thousand", 1000f, event.magnitude(), EPS);
        assertTrue(helper, "its controller let it go", !f.ai.isEnabled());
        helper.succeed();
    }

    /**
     * An execution taking the last of the health is a death as well — its output written straight into the base, where
     * the next tick used to take Minecraft's health back over it. Told once, by the effect's instigator, in its context;
     * the blow the health it had, as the base is bounded at zero before it is written. Health given it afterwards does
     * not raise it again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anExecutionTakingTheLastOfTheHealthIsADeath(GameTestHelper helper) {
        buildFloor(helper);
        Executions.register(DRAIN_ALL, (context, output) -> output.add(AttributeSets.HEALTH, -1000f));
        Executions.register(MEND, (context, output) -> output.add(AttributeSets.HEALTH, 50f));
        Fixture f = body(helper, 1, 1, true);
        Fixture killer = body(helper, 5, 5, false);
        EffectContext context = EffectContext.from(killer.pig, killer.pig).withAbility("estest:death_curse");
        EffectSpec spec = killer.system.makeOutgoingSpec(
                EffectDef.builder("estest:death_drain_execution")
                        .execution(DRAIN_ALL)
                        .build(),
                1,
                context);
        List<GameplayEventData> heard = listen(f);

        f.system.applyEffect(spec, killer.pig.getId());

        assertTrue(helper, "⭐ the body is dead at once", f.pig.isDeadOrDying());
        assertTrue(helper, "⭐ marked dead", f.system.replicatedTags().hasTagExact(EsGameplayTags.STATE_DEAD));
        assertEq(helper, "⭐ told once", 1, heard.size());
        GameplayEventData event = heard.get(0);
        assertTrue(helper, "by the effect's instigator", event.instigator() == killer.pig);
        assertEq(helper, "in its context", context, event.context());
        assertEq(helper, "the blow: the twenty it had", 20f, event.magnitude(), EPS);
        assertTrue(helper, "its controller let it go", !f.ai.isEnabled());

        f.system.applyEffect(
                killer.system.makeOutgoingSpec(
                        EffectDef.builder("estest:death_mend_execution")
                                .execution(MEND)
                                .build(),
                        1,
                        context),
                killer.pig.getId());
        assertEq(helper, "⭐ an execution's health on a dead body: left at nothing", 0f, f.pig.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * A body that dies inside a hit — an effect taking the last of its health from the hit's own damage event — dies
     * once, told by the effect's instigator, though Minecraft's {@code hurt} goes on to call {@code die} again; and the
     * totem in its hand, which that {@code hurt} looks for first, does not bring it back.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyKilledInsideAHitDiesOnce(GameTestHelper helper) {
        buildFloor(helper);
        Executions.register(DRAIN_ALL, (context, output) -> output.add(AttributeSets.HEALTH, -1000f));
        Fixture f = body(helper, 1, 1, true);
        Fixture killer = body(helper, 5, 5, false);
        f.pig.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        f.pig.setDropChance(EquipmentSlot.MAINHAND, 0f);
        EffectContext context = EffectContext.from(killer.pig, killer.pig).withAbility("estest:death_curse");
        EffectSpec spec = killer.system.makeOutgoingSpec(
                EffectDef.builder("estest:death_drain_execution")
                        .execution(DRAIN_ALL)
                        .build(),
                1,
                context);
        List<GameplayEventData> heard = listen(f);
        boolean[] drained = {false};
        Consumer<LivingDamageEvent.Post> drain = event -> {
            if (event.getEntity() == f.pig && !drained[0]) {
                drained[0] = true;
                f.system.applyEffect(spec, killer.pig.getId());
            }
        };

        Deaths deaths = new Deaths(f.pig);
        try {
            NeoForge.EVENT_BUS.addListener(drain);
            f.pig.hurt(f.pig.damageSources().generic(), 1f);
        } finally {
            NeoForge.EVENT_BUS.unregister(drain);
            deaths.stop();
        }

        assertTrue(helper, "drained from the hit's own event", drained[0]);
        assertEq(helper, "the hit's own die came", 1, deaths.refused);
        assertEq(helper, "⭐ one death, for every mod", 1, deaths.through);
        assertEq(helper, "⭐ told once", 1, heard.size());
        assertTrue(
                helper,
                "by the effect's instigator, the first to kill it",
                heard.get(0).instigator() == killer.pig);
        assertTrue(helper, "⭐ still dead: the totem did not bring it back", f.pig.isDeadOrDying());
        assertTrue(helper, "nor was it used", f.pig.getMainHandItem().is(Items.TOTEM_OF_UNDYING));
        helper.succeed();
    }

    /**
     * A player killed inside a hit dies once too: Minecraft's own check that a body dies once is not a player's, so the
     * hit's {@code die} would say it died, drop its experience and count the death a second time.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayerKilledInsideAHitDiesOnce(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.setGameMode(GameType.SURVIVAL);
            Stat<ResourceLocation> deathStat = Stats.CUSTOM.get(Stats.DEATHS);
            int before = player.getStats().getValue(deathStat);
            boolean[] killed = {false};
            Consumer<LivingDamageEvent.Post> kill = event -> {
                if (event.getEntity() == player && !killed[0]) {
                    killed[0] = true;
                    player.setHealth(0f);
                    player.die(player.damageSources().magic());
                }
            };

            Deaths deaths = new Deaths(player);
            try {
                NeoForge.EVENT_BUS.addListener(kill);
                player.hurt(player.damageSources().fellOutOfWorld(), 1f);
            } finally {
                NeoForge.EVENT_BUS.unregister(kill);
                deaths.stop();
            }

            assertTrue(helper, "killed from the hit's own event", killed[0]);
            assertEq(helper, "the hit's own die came", 1, deaths.refused);
            assertEq(helper, "⭐ one death", 1, deaths.through);
            assertEq(helper, "⭐ counted once", before + 1, player.getStats().getValue(deathStat));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A body brought back after it died — as a player is, its health set above nothing — and killed again within the
     * same tick dies again: only the hit it died inside is refused its second death.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyBroughtBackAndKilledAgainDiesAgain(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.setGameMode(GameType.SURVIVAL);
            Deaths deaths = new Deaths(player);
            try {
                player.hurt(player.damageSources().fellOutOfWorld(), 1000f);
                player.setHealth(20f);
                player.invulnerableTime = 0;
                player.hurt(player.damageSources().fellOutOfWorld(), 1000f);
            } finally {
                deaths.stop();
            }
            assertEq(helper, "⭐ both deaths went through", 2, deaths.through);
            assertEq(helper, "none refused", 0, deaths.refused);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** A totem saves a body from the hit that would kill it as it always has: only one already dead is refused it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTotemStillSavesABodyFromAHit(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        f.pig.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        Deaths deaths = new Deaths(f.pig);
        try {
            f.pig.hurt(f.pig.damageSources().generic(), 1000f);
        } finally {
            deaths.stop();
        }
        assertTrue(helper, "⭐ saved", !f.pig.isDeadOrDying());
        assertTrue(helper, "by the totem, used up", f.pig.getMainHandItem().isEmpty());
        assertEq(helper, "no death", 0, deaths.through + deaths.refused);
        helper.succeed();
    }

    /** {@code body}'s deaths as the last to hear of one sees them, from now until {@link #stop}. */
    private static final class Deaths {
        int through;
        int refused;
        private final Consumer<LivingDeathEvent> listener;

        Deaths(LivingEntity body) {
            listener = event -> {
                if (event.getEntity() == body) {
                    if (event.isCanceled()) {
                        refused++;
                    } else {
                        through++;
                    }
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, LivingDeathEvent.class, listener);
        }

        void stop() {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    /**
     * The killer is told it killed — {@code event.kill} to its ability system, the same event as the death: the killer
     * as instigator, the body as target, the killing blow as magnitude. The body that died is told no kill, and the
     * killer no death.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theKillerIsToldItKilled(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Fixture killer = body(helper, 5, 5, false);
        List<GameplayEventData> deaths = listen(f);
        List<GameplayEventData> kills = new ArrayList<>();
        killer.system.addEventListener(EsGameplayTags.EVENT_KILL, kills::add);
        List<GameplayEventData> victimKills = new ArrayList<>();
        f.system.addEventListener(EsGameplayTags.EVENT_KILL, victimKills::add);
        List<GameplayEventData> killerDeaths = new ArrayList<>();
        killer.system.addEventListener(EsGameplayTags.EVENT_DEATH, killerDeaths::add);

        kill(f, killer.pig);

        assertEq(helper, "the body was told its death", 1, deaths.size());
        assertEq(helper, "⭐ the killer is told once", 1, kills.size());
        GameplayEventData kill = kills.get(0);
        assertEq(helper, "under event.kill", EsGameplayTags.EVENT_KILL, kill.tag());
        assertTrue(helper, "⭐ by itself", kill.instigator() == killer.pig);
        assertTrue(helper, "⭐ about the body it killed", kill.target() == f.pig);
        assertEq(helper, "the killing blow", deaths.get(0).magnitude(), kill.magnitude(), EPS);
        assertTrue(helper, "the body is told no kill", victimKills.isEmpty());
        assertTrue(helper, "and the killer no death", killerDeaths.isEmpty());
        helper.succeed();
    }

    /**
     * A body with no ability system — a plain pig, as a vanilla zombie is — killed by one that has: the killer is told
     * all the same, once, with the plain body as target and the blow as Minecraft took it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theKillerOfABodyWithNoAbilitySystemIsToldItKilled(GameTestHelper helper) {
        buildFloor(helper);
        Pig plain = pig(helper, new BlockPos(1, 2, 1));
        Fixture killer = body(helper, 5, 5, false);
        assertTrue(helper, "the victim really has no ability system", AbilitySystems.of(plain) == null);
        List<GameplayEventData> kills = new ArrayList<>();
        killer.system.addEventListener(EsGameplayTags.EVENT_KILL, kills::add);

        plain.hurt(plain.damageSources().mobAttack(killer.pig), 1000f);

        assertTrue(helper, "the pig is dead", plain.isDeadOrDying());
        assertEq(helper, "the killer is told once", 1, kills.size());
        GameplayEventData kill = kills.get(0);
        assertTrue(helper, "by itself", kill.instigator() == killer.pig);
        assertTrue(helper, "about the body it killed", kill.target() == plain);
        assertEq(helper, "the killing blow", 1000f, kill.magnitude(), EPS);
        helper.succeed();
    }

    /**
     * The same, killed inside a hit — a second hit from the first one's own events — is still one kill: Minecraft sends
     * the death again as the first hit ends.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoAbilitySystemKilledInsideAHitIsOneKill(GameTestHelper helper) {
        buildFloor(helper);
        Pig plain = pig(helper, new BlockPos(1, 2, 1));
        Fixture killer = body(helper, 5, 5, false);
        List<GameplayEventData> kills = new ArrayList<>();
        killer.system.addEventListener(EsGameplayTags.EVENT_KILL, kills::add);
        boolean[] struck = {false};
        Consumer<LivingDamageEvent.Post> strike = event -> {
            if (event.getEntity() == plain && !struck[0]) {
                struck[0] = true;
                plain.hurt(plain.damageSources().mobAttack(killer.pig), 1000f);
            }
        };

        NeoForge.EVENT_BUS.addListener(strike);
        try {
            plain.hurt(plain.damageSources().mobAttack(killer.pig), 1f);
        } finally {
            NeoForge.EVENT_BUS.unregister(strike);
        }

        assertTrue(helper, "struck from the first hit's own event", struck[0]);
        assertTrue(helper, "the pig is dead", plain.isDeadOrDying());
        assertEq(helper, "⭐ one kill", 1, kills.size());
        helper.succeed();
    }

    /** A death nobody caused — a fall, the void, {@code /kill} — is told all the same, with no instigator. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeathNobodyCausedIsToldAllTheSame(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        List<GameplayEventData> heard = listen(f);

        f.pig.hurt(f.pig.damageSources().generic(), 1000f);

        assertTrue(helper, "the body is dead", f.pig.isDeadOrDying());
        assertEq(helper, "⭐ told once", 1, heard.size());
        GameplayEventData event = heard.get(0);
        assertTrue(helper, "by nobody", event.instigator() == null);
        assertTrue(helper, "with nobody's tags", event.instigatorTags().isEmpty());
        assertTrue(helper, "about itself", event.target() == f.pig);
        assertEq(helper, "the blow", 1000f, event.magnitude(), EPS);
        helper.succeed();
    }

    /**
     * Killed by an effect of ours: the instigator's tags are what the attack captured as it was made — not what the
     * killer holds now — with what the effect says of itself, and the context is the attack's. The killer is told the
     * same, so what it killed with can be asked of the tags.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void killedByAnEffectOfOursItIsToldTheAttacksTagsAndContext(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Fixture killer = body(helper, 5, 5, false);
        killer.system.addLooseTag(KILLER);
        EffectContext context = EffectContext.from(killer.pig, killer.pig).withAbility("estest:death_swing");
        EffectDef blow = EffectDef.builder("estest:death_blow")
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(BLOW)))
                .build();
        EffectSpec spec =
                killer.system.makeOutgoingSpec(blow, 1, context).captureSourceTags(GameplayTagContainer.of(ATTACK));
        List<GameplayEventData> heard = listen(f);
        List<GameplayEventData> kills = new ArrayList<>();
        killer.system.addEventListener(EsGameplayTags.EVENT_KILL, kills::add);

        EsDamage.deal(f.pig, 1000f, EsDamage.effectSource(f.pig, spec, killer.pig));

        assertTrue(helper, "the body is dead", f.pig.isDeadOrDying());
        assertEq(helper, "told once", 1, heard.size());
        GameplayEventData event = heard.get(0);
        assertTrue(helper, "by its killer", event.instigator() == killer.pig);
        assertTrue(
                helper,
                "⭐ the attack's tags: " + event.instigatorTags(),
                event.instigatorTags().hasTagExact(ATTACK)
                        && !event.instigatorTags().hasTagExact(KILLER));
        assertTrue(
                helper,
                "⭐ and what the effect says of itself: " + event.instigatorTags(),
                event.instigatorTags().hasTagExact(BLOW));
        assertEq(helper, "⭐ and its context", context, event.context());
        assertEq(helper, "the killer told once", 1, kills.size());
        assertEq(
                helper,
                "⭐ with the same tags",
                event.instigatorTags(),
                kills.get(0).instigatorTags());
        helper.succeed();
    }

    /**
     * A death something refuses is no death: another mod's revive — a death event cancelled before it arrives, the
     * body given its health back — leaves it unmarked and untold. The revive listens at LOW: anything but the last to hear
     * of a death would hear one it then refuses.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeathSomethingRefusesIsNoDeath(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        List<GameplayEventData> heard = listen(f);
        Consumer<LivingDeathEvent> revive = event -> {
            if (event.getEntity() == f.pig) {
                event.setCanceled(true);
                f.pig.setHealth(1f);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingDeathEvent.class, revive);
        try {
            kill(f, killer);
        } finally {
            NeoForge.EVENT_BUS.unregister(revive);
        }

        assertTrue(helper, "the body lives", !f.pig.isDeadOrDying());
        assertTrue(helper, "⭐ not marked dead", !f.system.hasTag(EsGameplayTags.STATE_DEAD));
        assertTrue(helper, "⭐ nor told", heard.isEmpty());
        helper.succeed();
    }

    /**
     * A body holding {@code state.invulnerable} takes no hit — a blow, an effect's damage — but the void's, which goes
     * through invulnerability as it does through creative mode (Lyra's {@code Gameplay.DamageImmunity}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anInvulnerableBodyTakesNoHitButTheVoids(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Fixture attacker = body(helper, 5, 5, false);
        f.system.addLooseTag(EsGameplayTags.STATE_INVULNERABLE);
        float before = f.pig.getHealth();

        f.pig.hurt(f.pig.damageSources().mobAttack(attacker.pig), 5f);
        assertEq(helper, "⭐ a blow takes nothing", before, f.pig.getHealth(), EPS);
        EffectSpec spec = attacker.system.makeOutgoingSpec(
                EffectDef.builder("estest:death_struck")
                        .execution(DamageExecution.ID)
                        .build(),
                1,
                EffectContext.from(attacker.pig, attacker.pig));
        spec.setByCaller(DamageExecution.DAMAGE_CALLER, 5f);
        f.system.applyEffect(spec, attacker.pig.getId());
        assertEq(helper, "⭐ nor does an effect's damage", before, f.pig.getHealth(), EPS);

        f.pig.invulnerableTime = 0;
        f.pig.hurt(f.pig.damageSources().fellOutOfWorld(), 5f);
        assertTrue(helper, "⭐ the void goes through: " + f.pig.getHealth(), f.pig.getHealth() < before);

        f.system.removeLooseTag(EsGameplayTags.STATE_INVULNERABLE);
        f.pig.invulnerableTime = 0;
        float now = f.pig.getHealth();
        f.pig.hurt(f.pig.damageSources().mobAttack(attacker.pig), 5f);
        assertTrue(helper, "the tag gone, a blow lands again", f.pig.getHealth() < now);
        helper.succeed();
    }

    /**
     * A dead body starts nothing but its death (es-builtin-res sheet): an ability that is no death ability is refused,
     * the refusal
     * naming {@code ability.activate_fail.is_dead}; one tagged {@code ability.death} still may.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeadBodyStartsNothingButItsDeath(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        int plain = f.system.grantAbility(
                GameplayAbilities.register(
                        "estest:death_plain", AbilitySettings.NONE, () -> run -> run.end(false, false)),
                1);
        int death = f.system.grantAbility(
                GameplayAbilities.register(
                        "estest:death_kind",
                        new AbilitySettings(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_DEATH),
                                null,
                                null,
                                null,
                                null,
                                "",
                                "",
                                null,
                                null),
                        () -> run -> run.end(false, false)),
                1);
        assertTrue(helper, "alive, it may start", f.system.whyNotActivate(plain) == null);

        kill(f, killer);

        GameplayTagContainer why = new GameplayTagContainer();
        assertTrue(helper, "⭐ dead, it is refused", !f.system.canActivateAbility(plain, null, null, why));
        assertTrue(
                helper, "the refusal says why: " + why, why.hasTagExact(AbilitySystemSettings.ACTIVATE_FAIL_IS_DEAD));
        assertTrue(helper, "⭐ a death ability still may", f.system.whyNotActivate(death) == null);
        helper.succeed();
    }

    /**
     * With Clear On Death on, an ability tagged {@code ability.behavior.survives_death} is left running
     * through the teardown — Lyra's {@code Ability.Behavior.SurvivesDeath} — and one without is cancelled.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatSurvivesDeathRunsOn(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        f.system.setClearsOnDeath(true);
        int ordinary = f.system.grantAbility(
                GameplayAbilities.register("estest:death_ordinary", AbilitySettings.NONE, () -> run -> {}), 1);
        int surviving = f.system.grantAbility(
                GameplayAbilities.register(
                        "estest:death_surviving",
                        new AbilitySettings(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_BEHAVIOR_SURVIVES_DEATH),
                                null,
                                null,
                                null,
                                null,
                                "",
                                "",
                                null,
                                null),
                        () -> run -> {}),
                1);
        f.system.tryActivateAbility(ordinary);
        f.system.tryActivateAbility(surviving);
        assertTrue(
                helper,
                "both running",
                f.system.ability(ordinary).isActive()
                        && f.system.ability(surviving).isActive());

        kill(f, killer);

        assertTrue(
                helper,
                "the ordinary one was cancelled",
                !f.system.ability(ordinary).isActive());
        assertTrue(
                helper,
                "⭐ the one that survives death runs on",
                f.system.ability(surviving).isActive());
        helper.succeed();
    }

    /**
     * With Clear On Death off, the effects stay as the body dies — but one tagged
     * {@code effect.remove_on_death} comes off (GASDocumentation's {@code Effect.RemoveOnDeath}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectThatEndsWithItsBodyGoesWhenItDies(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        f.system.setClearsOnDeath(false);
        GameplayTag kept = GameplayTag.of("estest.death.kept");
        f.system.applyEffectToSelf(EffectDef.builder("estest:death_kept")
                .lasting(60f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(kept)))
                .build());
        f.system.applyEffectToSelf(EffectDef.builder("estest:death_goes")
                .lasting(60f)
                .component(
                        new EffectComponents.AssetTags(GameplayTagContainer.of(EsGameplayTags.EFFECT_REMOVE_ON_DEATH)))
                .build());
        assertEq(helper, "two effects on it", 2, f.system.active().size());

        kill(f, killer);

        assertEq(helper, "⭐ one left", 1, f.system.active().size());
        assertTrue(
                helper,
                "the one that does not end with its body",
                f.system.active().getFirst().def().assetTags().hasTagExact(kept));
        helper.succeed();
    }

    /**
     * Clear On Death tears down before the death ability starts: the ability running is cancelled and the
     * effect is gone, and the death ability the event triggers — cancellable, as an ability is — runs on: started after the
     * teardown, not swept up by it. What the body wore as it died is what it wore before the teardown took it off.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theTeardownComesBeforeTheDeathAbility(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        f.system.setClearsOnDeath(true);
        int running = f.system.grantAbility(
                GameplayAbilities.register(
                        "estest:death_running",
                        new AbilitySettings(
                                null, null, GameplayTagContainer.of(WEARING), null, null, "", "", null, null),
                        () -> run -> {}),
                1);
        int death = f.system.grantAbility(dying("teardown"), 1);
        f.system.tryActivateAbility(running);
        f.system.applyEffectToSelf(EffectDef.builder("estest:death_buff")
                .lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());
        List<GameplayEventData> heard = listen(f);
        assertTrue(
                helper, "an ability running, worn", f.system.ability(running).isActive() && f.system.hasTag(WEARING));
        assertTrue(helper, "an effect on it", !f.system.active().isEmpty());

        kill(f, killer);

        assertTrue(
                helper,
                "the ability running was cancelled",
                !f.system.ability(running).isActive() && !f.system.hasTag(WEARING));
        assertTrue(helper, "the effect is gone", f.system.active().isEmpty());
        assertTrue(
                helper, "⭐ and the death ability runs", f.system.ability(death).isActive());
        assertTrue(helper, "holding state.dying", f.system.hasTag(EsGameplayTags.STATE_DYING));
        assertTrue(
                helper,
                "⭐ told what it wore before the teardown",
                heard.size() == 1 && heard.get(0).targetTags().hasTagExact(WEARING));
        helper.succeed();
    }

    /** Clear On Death is the prefab's: off in a new ability system, and ticked, saved with it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void clearOnDeathIsSavedWithThePrefab(GameTestHelper helper) {
        AbilitySystemComponent ticked = new AbilitySystemComponent();
        assertTrue(helper, "off in a new one", !ticked.clearsOnDeath());
        ticked.setClearsOnDeath(true);

        AbilitySystemComponent loaded = new AbilitySystemComponent();
        loaded.deserialize(ticked.serialize());

        assertTrue(helper, "⭐ ticked as it was saved", loaded.clearsOnDeath());
        helper.succeed();
    }

    // ---- held ----

    /** Nothing holding it, a dead body goes when Minecraft takes it: there at tick 18, gone by tick 21. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aDeadBodyNothingHoldsGoesAsMinecraftsDoes(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        kill(f, killer);
        helper.startSequence()
                .thenIdle(VANILLA_DEATH_TICKS - 2)
                .thenExecute(() -> assertTrue(helper, "still there at " + f.pig.deathTime, !f.pig.isRemoved()))
                .thenIdle(3)
                .thenExecute(() -> assertTrue(helper, "⭐ gone, as Minecraft's: " + f.pig.deathTime, f.pig.isRemoved()))
                .thenSucceed();
    }

    /**
     * A death ability keeps its body until it ends — past Minecraft's second, for as long as it holds
     * {@code state.dying}, though the AI controller before the ability system holds nothing; ended, the body goes on the
     * next tick.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDeathAbilityKeepsItsBodyUntilItEnds(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, true);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        int death = f.system.grantAbility(dying("keeps"), 1);
        kill(f, killer);
        assertTrue(helper, "the death ability started", f.system.ability(death).isActive());
        helper.startSequence()
                .thenIdle(VANILLA_DEATH_TICKS + 20)
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ still there past Minecraft's second: " + f.pig.deathTime, !f.pig.isRemoved());
                    assertTrue(helper, "and still counting", f.pig.deathTime > VANILLA_DEATH_TICKS + 10);
                    f.system.endAbility(death);
                    assertTrue(helper, "state.dying let go", !f.system.hasTag(EsGameplayTags.STATE_DYING));
                })
                .thenIdle(1)
                .thenExecute(() -> assertTrue(helper, "⭐ ended, it goes", f.pig.isRemoved()))
                .thenSucceed();
    }

    /**
     * A death ability ends itself on a dead body: its wait goes on ticking while the body is dead — two seconds, past
     * Minecraft's one — and its end lets the body go, nobody ending it by hand.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDeathAbilityEndsItselfAndItsBodyGoes(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        int death = f.system.grantAbility(
                dying("ends_itself", run -> {
                    WaitDelayTask wait = WaitDelayTask.waitDelay(run, 2f);
                    wait.onFinish.add(nothing -> run.endAbility());
                    run.beginTask(wait);
                }),
                1);
        kill(f, killer);
        assertTrue(helper, "the death ability started", f.system.ability(death).isActive());
        helper.startSequence()
                .thenIdle(VANILLA_DEATH_TICKS + 10)
                .thenExecute(() -> assertTrue(
                        helper,
                        "still there past Minecraft's second: " + f.pig.deathTime,
                        !f.pig.isRemoved() && f.system.ability(death).isActive()))
                .thenIdle(20)
                .thenExecute(() -> assertTrue(
                        helper, "⭐ its wait over, it ended and the body went: " + f.pig.deathTime, f.pig.isRemoved()))
                .thenSucceed();
    }

    /**
     * Held too long, it goes anyway: a death ability that never ends keeps its body {@link BodyDeaths#MAX_HOLD_TICKS}
     * past Minecraft's second and no longer.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 800)
    @PrefixGameTestTemplate(false)
    public static void aBodyHeldTooLongGoesAnyway(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        int death = f.system.grantAbility(dying("never_ends"), 1);
        kill(f, killer);
        helper.startSequence()
                .thenIdle(VANILLA_DEATH_TICKS + BodyDeaths.MAX_HOLD_TICKS - 5)
                .thenExecute(() -> {
                    assertTrue(helper, "still held: " + f.pig.deathTime, !f.pig.isRemoved());
                    assertTrue(
                            helper,
                            "by a death ability still running",
                            f.system.ability(death).isActive());
                })
                .thenIdle(10)
                .thenExecute(() -> assertTrue(helper, "⭐ gone at the limit: " + f.pig.deathTime, f.pig.isRemoved()))
                .thenSucceed();
    }
}
