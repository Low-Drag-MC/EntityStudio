package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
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
import net.minecraft.world.entity.animal.Pig;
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
    private static final float EPS = 1e-4f;
    /** What the dying body was wearing as it died. */
    private static final GameplayTag WEARING = GameplayTag.of("estest.death.wearing");
    /** What its killer holds. */
    private static final GameplayTag KILLER = GameplayTag.of("estest.death.killer");
    /** What an attack of the killer's was, captured as it was made. */
    private static final GameplayTag ATTACK = GameplayTag.of("estest.death.attack");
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

    /** A death ability: started by {@code event.death}, holding {@code state.dying} until something ends it. */
    private static AbilityDef dying(String name) {
        return dying(name, run -> {});
    }

    /** A death ability doing {@code onActivate} as it starts. */
    private static AbilityDef dying(String name, GameplayAbility onActivate) {
        return GameplayAbilities.define(
                "estest:death_" + name,
                new AbilitySettings(
                        null,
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
     * killer holds now — and the context is the attack's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void killedByAnEffectOfOursItIsToldTheAttacksTagsAndContext(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Fixture killer = body(helper, 5, 5, false);
        killer.system.addLooseTag(KILLER);
        EffectContext context = EffectContext.from(killer.pig, killer.pig).withAbility("estest:death_swing");
        EffectSpec spec = killer.system
                .makeOutgoingSpec(EffectDef.instant("estest:death_blow"), 1, context)
                .captureSourceTags(GameplayTagContainer.of(ATTACK));
        List<GameplayEventData> heard = listen(f);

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
        assertEq(helper, "⭐ and its context", context, event.context());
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
     * {@code es:clear_on_death} tears down before the death ability starts: the ability running is cancelled and the
     * effect is gone, and the death ability the event triggers — cancellable, as an ability is — runs on: started after the
     * teardown, not swept up by it. What the body wore as it died is what it wore before the teardown took it off.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theTeardownComesBeforeTheDeathAbility(GameTestHelper helper) {
        buildFloor(helper);
        Fixture f = body(helper, 1, 1, false);
        Pig killer = pig(helper, new BlockPos(5, 2, 5));
        f.system.attributes().setBase(VanillaRule.CLEAR_ON_DEATH.attribute(), 1f);
        int running = f.system.grantAbility(
                GameplayAbilities.define(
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
