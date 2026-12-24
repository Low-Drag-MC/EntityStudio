package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.EffectParameters;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.neoforged.neoforge.common.EffectCures;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The effects that ship (es-builtin-res sheet), each the standard tag it gives and the rules that make the tag
 * mean something: how
 * long they last when nobody says, what they hold back, what refuses them, what a cleanse takes off, a knock-up's
 * throw, a shared cooldown carrying each ability's own seconds and tags — and the parameters an editor lists for them.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StandardEffectsGameTest {

    private static final float EPS = 0.06f;

    private static final GameplayTag COOLING = GameplayTag.of("cooldown.estest.std_effects");
    private static final GameplayTag GRAPH_READS = GameplayTag.of("data.estest.std_graph_reads");

    private StandardEffectsGameTest() {}

    // ---- fixtures ----

    private record Body(Entity entity, AbilitySystemComponent system) {}

    private static Body body(GameTestHelper helper, BlockPos at) {
        buildFloor(helper);
        return systemOn(withPlayerHealth(pig(helper, at)));
    }

    private static Body systemOn(LivingEntity living) {
        var component = giveBlueprintUnresolved(
                living,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(ESGameTestHelpers.withStamina(new AbilitySystemComponent())));
        return new Body(living, component.owner().getComponent(AbilitySystemComponent.class));
    }

    private static Body body(GameTestHelper helper) {
        return body(helper, new BlockPos(2, 2, 2));
    }

    private static EffectDef standard(String id) {
        EffectDef def = GameplayEffects.def(id);
        if (def == null) {
            throw new IllegalStateException(id + " is not registered");
        }
        return def;
    }

    private static int apply(Body body, String id) {
        return body.system.applyEffect(EffectSpec.of(standard(id)), 0);
    }

    private static int apply(Body body, String id, GameplayTag parameter, float value) {
        return body.system.applyEffect(EffectSpec.of(standard(id)).setByCaller(parameter, value), 0);
    }

    private static int grant(Body body, String id, GameplayTag... assetTags) {
        AbilityDef def = GameplayAbilities.register(
                id,
                new AbilitySettings(GameplayTagContainer.of(assetTags), null, null, null, null, "", "", null, null),
                () -> run -> {});
        return body.system.grantAbility(def, 1);
    }

    /**
     * The timed state holds what its applier adds to that one application for its seconds, and nothing after — a tag
     * held for a while with no effect written for it.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTimedStateHoldsTheTagItIsGivenForItsSeconds(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        GameplayTag casting = GameplayTag.of("estest.std_fx.casting");
        EffectSpec spec =
                EffectSpec.of(standard(StandardEffects.TIMED_STATE)).setByCaller(EsGameplayTags.DATA_DURATION, 1f);
        spec.addDynamicGrantedTags(GameplayTagContainer.of(casting));
        assertTrue(helper, "it landed", body.system.applyEffect(spec, 0) > 0);
        assertTrue(helper, "⭐ holding the tag it was given", body.system.hasTag(casting));
        helper.runAfterDelay(30, () -> {
            assertTrue(helper, "⭐ and not once its second is up", !body.system.hasTag(casting));
            helper.succeed();
        });
    }

    // ---- poise ----

    /** A body given the es:poise set beside the defaults — what a project that wants poise does. */
    private static Body poised(GameTestHelper helper, BlockPos at) {
        return bodyWith(helper, at, AttributeSets.POISE_SET);
    }

    /** A body given {@code extra} beside the default sets. */
    private static Body bodyWith(GameTestHelper helper, BlockPos at, String extra) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, at));
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
                    AbilitySystemComponent system = new AbilitySystemComponent();
                    system.setAttributeSets(
                            List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA, extra));
                    root.addComponent(system);
                });
        return new Body(pig, component.owner().getComponent(AbilitySystemComponent.class));
    }

    private static float poise(Body body) {
        return body.system.attribute(AttributeSets.POISE);
    }

    /**
     * Worn by what each blow says, its own 10 when it says nothing; at 0, broken: the state and the event, the one who
     * broke it as the instigator — and nothing more, its movement free and its attack still allowed; not worn again
     * while broken; full again as the break runs out, after es:poise_broken's 3 seconds, the break a body naming none
     * takes.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void poiseIsWornAndBreaksAtNothing(GameTestHelper helper) {
        Body body = poised(helper, new BlockPos(3, 2, 3));
        assertEq(
                helper,
                "no break named: the built-in one",
                StandardEffects.POISE_BROKEN,
                body.system.poiseBreakEffect());
        int attack = grant(body, "estest:std_fx_poised_attack", EsGameplayTags.ABILITY_ATTACK);
        List<GameplayEventData> heard = new ArrayList<>();
        body.system.addEventListener(EsGameplayTags.EVENT_POISE_BROKEN, heard::add);
        assertEq(helper, "full to begin with", 100f, poise(body), EPS);

        apply(body, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 40f);
        assertEq(helper, "⭐ worn by what the blow says", 60f, poise(body), EPS);
        apply(body, StandardEffects.POISE_DAMAGE);
        assertEq(helper, "⭐ and by its own 10 unsaid", 50f, poise(body), EPS);
        assertTrue(helper, "not broken yet", !body.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));

        GameplayTag kind = GameplayTag.of("estest.poise.kind");
        body.system.applyEffect(
                EffectSpec.of(standard(StandardEffects.POISE_DAMAGE))
                        .setByCaller(EsGameplayTags.DATA_POISE_DAMAGE, 60f)
                        .addDynamicAssetTags(GameplayTagContainer.of(kind)),
                0);
        assertEq(helper, "worn to nothing, not below", 0f, poise(body), EPS);
        assertTrue(helper, "⭐ broken", body.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
        assertEq(helper, "⭐ and told so, once", 1, heard.size());
        assertTrue(
                helper,
                "⭐ with what broke it says of itself: " + heard.getFirst().instigatorTags(),
                heard.getFirst().instigatorTags().hasTagExact(kind));
        assertTrue(
                helper,
                "⭐ the state alone: its movement free",
                !body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        assertTrue(helper, "⭐ and its attack still allowed", body.system.whyNotActivate(attack) == null);

        apply(body, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 30f);
        assertEq(helper, "not worn again while broken, nor told again", 1, heard.size());

        // the break's own 3 seconds
        helper.runAfterDelay(
                50,
                () -> assertTrue(
                        helper, "⭐ still broken at 2.5", body.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN)));
        helper.runAfterDelay(70, () -> {
            assertTrue(helper, "⭐ the break over", !body.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
            assertEq(helper, "⭐ and full again", 100f, poise(body), EPS);
            helper.succeed();
        });
    }

    /**
     * A break that cannot go on is no break: refused by an immunity to debuffs, or worn to nothing while something else
     * already holds the body broken, poise is full again at once and nobody is told — never left at 0 for good.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBreakThatCannotGoOnRefillsPoiseAtOnce(GameTestHelper helper) {
        Body immune = poised(helper, new BlockPos(3, 2, 3));
        List<GameplayEventData> heard = new ArrayList<>();
        immune.system.addEventListener(EsGameplayTags.EVENT_POISE_BROKEN, heard::add);
        EffectDef debuffImmunity = EffectDef.builder("estest:std_fx_debuff_immunity")
                .infinite()
                .component(new EffectComponents.Immunity(
                        List.of(EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(EsGameplayTags.EFFECT_DEBUFF)))))
                .build();
        assertTrue(helper, "immune to debuffs", immune.system.applyEffect(EffectSpec.of(debuffImmunity), 0) > 0);
        apply(immune, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 100f);
        assertTrue(helper, "the break refused", !immune.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
        assertEq(helper, "⭐ full again at once", 100f, poise(immune), EPS);
        assertEq(helper, "⭐ and nobody told of a break", 0, heard.size());

        Body held = poised(helper, new BlockPos(6, 2, 6));
        held.system.addLooseTag(EsGameplayTags.STATE_POISE_BROKEN);
        held.system.attributes().setBase(AttributeSets.POISE, 0f);
        assertEq(helper, "⭐ broken by something else: full again at once", 100f, poise(held), EPS);
        helper.succeed();
    }

    private static final String LONG_BREAK = "estest:std_fx_long_break";

    /** What a project does for a longer break: es:poise_broken's shape, lasting 6 seconds. */
    private static EffectDef longBreak() {
        return GameplayEffects.register(EffectDef.builder(LONG_BREAK)
                .lasting(6f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.of(EsGameplayTags.STATE_POISE_BROKEN)))
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of(StandardEffects.POISE_REFILL)))
                .build());
    }

    /**
     * A break is the effect the body's ability system names: one lasting 6 seconds is put on in place of
     * es:poise_broken, told as any break is, and holds the body broken past the built-in 3 seconds, up to its own 6 —
     * full again as it ends. (The built-in 3 is {@link #poiseIsWornAndBreaksAtNothing}'s.)
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyNamingALongerBreakStaysBrokenForIt(GameTestHelper helper) {
        longBreak();
        // one body: a second at (6, 2, 6) was gone before its first tick in a full run, the tests laid out round this
        // one sharing the ground — the built-in 3 seconds are checked where its body is alone
        Body named = poised(helper, new BlockPos(3, 2, 3));
        named.system.setPoiseBreakEffect(LONG_BREAK);
        List<GameplayEventData> heard = new ArrayList<>();
        named.system.addEventListener(EsGameplayTags.EVENT_POISE_BROKEN, heard::add);

        apply(named, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 100f);
        assertTrue(
                helper,
                "⭐ broken by the effect it names",
                named.system.getGameplayEffectCount(LONG_BREAK) == 1
                        && named.system.getGameplayEffectCount(StandardEffects.POISE_BROKEN) == 0);
        assertTrue(helper, "holding the state", named.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
        assertEq(helper, "and told so", 1, heard.size());

        // 5 seconds in: the built-in break would be over
        helper.runAfterDelay(100, () -> {
            assertTrue(helper, "⭐ still broken", named.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
            assertEq(helper, "still at nothing", 0f, poise(named), EPS);
        });
        helper.runAfterDelay(130, () -> {
            assertTrue(helper, "⭐ over after its 6", !named.system.hasTag(EsGameplayTags.STATE_POISE_BROKEN));
            assertEq(helper, "⭐ and full again", 100f, poise(named), EPS);
            helper.succeed();
        });
    }

    /** The row is saved with the prefab; a save from before the row has the built-in break. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePoiseBreakEffectIsSavedWithThePrefab(GameTestHelper helper) {
        AbilitySystemComponent named = new AbilitySystemComponent();
        named.setPoiseBreakEffect(LONG_BREAK);
        CompoundTag saved = named.serialize();
        AbilitySystemComponent loaded = new AbilitySystemComponent();
        loaded.deserialize(saved);
        assertEq(helper, "⭐ named as it was saved", LONG_BREAK, loaded.poiseBreakEffect());

        assertTrue(helper, "the row's key", saved.contains("poiseBreakEffect"));
        CompoundTag old = saved.copy();
        old.remove("poiseBreakEffect");
        AbilitySystemComponent fromOld = new AbilitySystemComponent();
        fromOld.deserialize(old);
        assertEq(helper, "⭐ an old save: the built-in break", StandardEffects.POISE_BROKEN, fromOld.poiseBreakEffect());
        helper.succeed();
    }

    /**
     * With its regeneration on — which nothing but the game puts there — worn poise waits its delay before coming back:
     * 3 seconds, then 20 a second, up to full. A body without it stays worn: the framework regenerates nothing.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void poiseComesBackAfterItsDelayWhileItsRegenerationIsOn(GameTestHelper helper) {
        Body body = poised(helper, new BlockPos(3, 2, 3));
        Body without = poised(helper, new BlockPos(0, 2, 0));
        assertTrue(helper, "the regeneration on", apply(body, StandardEffects.POISE_REGEN) > 0);
        apply(body, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 30f);
        apply(without, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 30f);
        assertTrue(helper, "paused", body.system.hasTag(EsGameplayTags.STATE_REGEN_PAUSED_POISE));
        helper.runAfterDelay(40, () -> assertEq(helper, "⭐ still worn inside its delay", 70f, poise(body), EPS));
        helper.runAfterDelay(80, () -> {
            float at = poise(body);
            assertTrue(helper, "⭐ coming back after it: " + at, at > 80f && at < 100f);
        });
        helper.runAfterDelay(130, () -> {
            assertEq(helper, "⭐ and full, not past it", 100f, poise(body), EPS);
            assertEq(helper, "⭐ while one without the regeneration stays worn", 70f, poise(without), EPS);
            helper.succeed();
        });
    }

    /**
     * Stamina the same way: spent by an effect that pauses its coming back as a follow-up, it waits its second, then
     * comes back 4 a second while es:stamina_regen is on, up to full.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void staminaComesBackAfterItsDelayWhileItsRegenerationIsOn(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        assertTrue(helper, "the regeneration on", apply(body, StandardEffects.STAMINA_REGEN) > 0);
        EffectDef spend = EffectDef.builder("estest:std_fx_spend_stamina")
                .modifier(EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -10f))
                .component(
                        new EffectComponents.AdditionalEffects(List.of(StandardEffects.STAMINA_REGEN_PAUSE), List.of()))
                .build();
        body.system.applyEffect(EffectSpec.of(spend), 0);
        float spent = body.system.attribute(AttributeSets.STAMINA);
        assertEq(helper, "spent", 10f, spent, EPS);
        assertTrue(helper, "paused", body.system.hasTag(EsGameplayTags.STATE_REGEN_PAUSED_STAMINA));
        helper.runAfterDelay(
                10,
                () -> assertEq(
                        helper,
                        "⭐ still spent inside its second",
                        10f,
                        body.system.attribute(AttributeSets.STAMINA),
                        EPS));
        helper.runAfterDelay(50, () -> {
            float at = body.system.attribute(AttributeSets.STAMINA);
            assertTrue(helper, "⭐ coming back after it: " + at, at > 11f && at < 20f);
        });
        helper.runAfterDelay(120, () -> {
            assertEq(helper, "⭐ and full, not past it", 20f, body.system.attribute(AttributeSets.STAMINA), EPS);
            helper.succeed();
        });
    }

    /**
     * Mana: its cost takes what it is handed and pauses its coming back; back 5 a second after its second while
     * es:mana_regen is on; and an ability whose cost it cannot pay is refused, by the same numbers.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void manaIsSpentByItsCostAndComesBackAfterItsDelay(GameTestHelper helper) {
        Body body = bodyWith(helper, new BlockPos(3, 2, 3), AttributeSets.MANA_SET);
        Body without = body(helper, new BlockPos(0, 2, 0));
        assertTrue(helper, "the regeneration on", apply(body, StandardEffects.MANA_REGEN) > 0);
        apply(body, StandardEffects.MANA_COST, EsGameplayTags.DATA_COST, 30f);
        assertEq(helper, "⭐ thirty spent", 70f, body.system.attribute(AttributeSets.MANA), EPS);
        assertTrue(helper, "⭐ and its coming back paused", body.system.hasTag(EsGameplayTags.STATE_REGEN_PAUSED_MANA));
        int spell = body.system.grantAbility(
                GameplayAbilities.register(
                        "estest:std_fx_mana_spell",
                        AbilitySettings.NONE.withCost(EffectEntry.EMPTY
                                .withEffect(StandardEffects.MANA_COST)
                                .with(EsGameplayTags.DATA_COST, 80f)),
                        () -> run -> {}),
                1);
        assertTrue(helper, "⭐ eighty it cannot pay: refused", body.system.whyNotActivate(spell) != null);
        assertTrue(
                helper,
                "no mana on a body without the set",
                !without.system.attributes().has(AttributeSets.MANA));

        helper.runAfterDelay(
                10,
                () -> assertEq(
                        helper, "still spent inside its second", 70f, body.system.attribute(AttributeSets.MANA), EPS));
        helper.runAfterDelay(50, () -> {
            float at = body.system.attribute(AttributeSets.MANA);
            assertTrue(helper, "⭐ coming back after it: " + at, at > 71f && at < 100f);
            helper.succeed();
        });
    }

    /** Stamina's own cost: what it is handed off at once, its coming back paused. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void staminasCostTakesWhatItIsHanded(GameTestHelper helper) {
        Body body = bodyWith(helper, new BlockPos(3, 2, 3), AttributeSets.STAMINA_SET);
        apply(body, StandardEffects.STAMINA_COST, EsGameplayTags.DATA_COST, 5f);
        assertEq(helper, "⭐ five spent", 15f, body.system.attribute(AttributeSets.STAMINA), EPS);
        assertTrue(helper, "and paused", body.system.hasTag(EsGameplayTags.STATE_REGEN_PAUSED_STAMINA));
        helper.succeed();
    }

    /**
     * An ability set's effects go on with its abilities, each with the numbers its row hands it, and come off as the
     * set is taken back — the abilities with them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySetsEffectsGoOnAndComeOffWithIt(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        GameplayAbilities.register("estest:std_fx_set_ability", AbilitySettings.NONE, () -> run -> {});
        AbilitySetDef set = new AbilitySetDef(
                "estest:std_fx_set",
                List.of(new AbilitySetDef.Entry("estest:std_fx_set_ability", -1)),
                List.of(
                        EffectEntry.EMPTY.withEffect(StandardEffects.STAMINA_REGEN),
                        EffectEntry.EMPTY
                                .withEffect(StandardEffects.TIMED_STATE)
                                .with(EsGameplayTags.DATA_DURATION, 30f)));
        AbilitySystemComponent.AbilitySetHandles handles = body.system.giveAbilities(set);

        assertEq(helper, "the ability granted", 1, handles.abilities().size());
        assertEq(helper, "⭐ both effects on", 2, handles.effects().size());
        assertEq(
                helper,
                "⭐ each with its own numbers: the timed state's 30 seconds",
                30f,
                body.system.getActiveGameplayEffectRemainingDuration(
                        handles.effects().get(1)),
                EPS);

        body.system.takeAbilitySet(handles);
        assertTrue(
                helper,
                "⭐ taken back: the effects off",
                body.system.active().stream()
                        .noneMatch(effect -> handles.effects().contains(effect.handle())));
        assertTrue(
                helper,
                "⭐ and the ability",
                body.system.ability(handles.abilities().getFirst()) == null);
        helper.succeed();
    }

    /**
     * Invulnerable takes no blow, so no poise is worn; super armour keeps a body from reeling, not from wearing; a body
     * without the poise set has none to wear.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void poiseIsNotWornFromTheInvulnerableButIsFromSuperArmour(GameTestHelper helper) {
        Body invulnerable = poised(helper, new BlockPos(2, 2, 2));
        Body armoured = poised(helper, new BlockPos(5, 2, 5));
        Body plain = body(helper, new BlockPos(2, 2, 5));
        apply(invulnerable, StandardEffects.INVULNERABLE);
        apply(armoured, StandardEffects.SUPER_ARMOR);

        apply(invulnerable, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 40f);
        apply(armoured, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 40f);
        apply(plain, StandardEffects.POISE_DAMAGE, EsGameplayTags.DATA_POISE_DAMAGE, 40f);

        assertEq(helper, "⭐ invulnerable: not worn", 100f, poise(invulnerable), EPS);
        assertEq(helper, "⭐ super armour: worn all the same", 60f, poise(armoured), EPS);
        assertTrue(
                helper,
                "no poise on a body without the set",
                !plain.system.attributes().has(AttributeSets.POISE));
        helper.succeed();
    }

    // ---- crowd control ----

    /**
     * A stun nobody gave a duration lasts its own second; given one, as long as it says. While on, the body is stunned
     * and holds its own movement back, its attacks are refused, and what is marked usable while crowd-controlled, or
     * is a hit reaction, is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStunHoldsTheBodyForItsDefaultSecond(GameTestHelper helper) {
        Body body = body(helper);
        int attack = grant(body, "estest:std_fx_attack", EsGameplayTags.ABILITY_ATTACK);
        int cleanse = grant(
                body,
                "estest:std_fx_cleanse",
                EsGameplayTags.ABILITY_SKILL,
                EsGameplayTags.ABILITY_BEHAVIOR_USABLE_WHILE_CC);
        int reaction = grant(body, "estest:std_fx_reaction", EsGameplayTags.ABILITY_REACTION_HIT);

        int bare = apply(body, StandardEffects.STUN);
        assertTrue(helper, "it landed", bare > 0);
        assertEq(
                helper,
                "⭐ unsaid, its own second",
                1f,
                body.system.getActiveGameplayEffectRemainingDuration(bare),
                EPS);
        assertTrue(helper, "stunned", body.system.hasTag(EsGameplayTags.STATE_CC_STUNNED));
        assertTrue(helper, "holding its movement back", body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        assertTrue(helper, "⭐ an attack refused", body.system.whyNotActivate(attack) != null);
        assertTrue(
                helper,
                "⭐ a cleanse marked usable while controlled is not",
                body.system.whyNotActivate(cleanse) == null);
        assertTrue(helper, "nor a hit reaction", body.system.whyNotActivate(reaction) == null);

        int said = apply(body, StandardEffects.STUN, EsGameplayTags.DATA_DURATION, 3f);
        assertEq(
                helper,
                "⭐ given again, as long as it says — the clock over, the time not added",
                3f,
                body.system.getActiveGameplayEffectRemainingDuration(said),
                EPS);
        helper.succeed();
    }

    /**
     * A stun landing cancels the attack under way and spares a cleanse marked usable while crowd-controlled — the one
     * it lets start, it does not then cancel; not the first stun, nor the next one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStunSparesWhatItLetsThrough(GameTestHelper helper) {
        Body body = body(helper);
        int attack = grant(body, "estest:std_fx_attack_running", EsGameplayTags.ABILITY_ATTACK);
        int cleanse = grant(
                body,
                "estest:std_fx_cleanse_running",
                EsGameplayTags.ABILITY_SKILL,
                EsGameplayTags.ABILITY_BEHAVIOR_USABLE_WHILE_CC);
        body.system.tryActivateAbility(attack);
        body.system.tryActivateAbility(cleanse);
        assertTrue(
                helper,
                "both under way",
                body.system.ability(attack).isActive()
                        && body.system.ability(cleanse).isActive());

        apply(body, StandardEffects.STUN);
        assertTrue(
                helper, "⭐ the attack cancelled", !body.system.ability(attack).isActive());
        assertTrue(helper, "⭐ the cleanse runs on", body.system.ability(cleanse).isActive());

        apply(body, StandardEffects.STUN);
        assertTrue(
                helper,
                "⭐ and on through the next stun",
                body.system.ability(cleanse).isActive());
        helper.succeed();
    }

    /**
     * Super armour takes the blow, not the control: every built-in crowd control and the knockback are refused, so the
     * attack under way runs on, while a blow's damage lands. The tag alone does it — gone, a stun lands again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void superArmourRefusesEveryBuiltInControlAndTakesTheDamage(GameTestHelper helper) {
        Body body = body(helper);
        int attack = grant(body, "estest:std_fx_armoured_attack", EsGameplayTags.ABILITY_ATTACK);
        body.system.tryActivateAbility(attack);
        assertTrue(helper, "an attack under way", body.system.ability(attack).isActive());
        int armour = apply(body, StandardEffects.SUPER_ARMOR);
        assertTrue(helper, "in super armour", body.system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));

        for (String control : List.of(
                StandardEffects.STUN,
                StandardEffects.STAGGER,
                StandardEffects.KNOCKDOWN,
                StandardEffects.KNOCKUP,
                StandardEffects.ROOT,
                StandardEffects.SILENCE,
                StandardEffects.DISARM,
                StandardEffects.KNOCKBACK)) {
            assertTrue(helper, "⭐ " + control + " refused", apply(body, control) < 0);
        }
        assertTrue(helper, "no control held", !body.system.hasTag(EsGameplayTags.STATE_CC));
        assertTrue(helper, "nor its movement held", !body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        assertTrue(helper, "⭐ the attack runs on", body.system.ability(attack).isActive());

        LivingEntity living = (LivingEntity) body.entity;
        float before = living.getHealth();
        assertTrue(
                helper, "the damage lands", apply(body, StandardEffects.DAMAGE, EsGameplayTags.DATA_DAMAGE, 4f) >= 0);
        assertEq(helper, "⭐ and takes its health", before - 4f, living.getHealth(), EPS);

        body.system.removeActiveGameplayEffect(armour, -1);
        assertTrue(helper, "out of super armour", !body.system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        assertTrue(helper, "⭐ a stun lands again", apply(body, StandardEffects.STUN) > 0);
        assertTrue(
                helper, "⭐ and cancels the attack", !body.system.ability(attack).isActive());
        helper.succeed();
    }

    /**
     * The knock components leave a body in super armour where it is, on an effect of a project's own too, and the rest
     * of that effect lands — its damage: on a body with an ability system and on a plain one wearing it from a parked
     * effect, while the same effect shoves and throws the two without it.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void superArmourIsNeitherShovedNorThrownButTakesTheDamage(GameTestHelper helper) {
        // within x, z 0..4: a test beside this one that passes takes the bodies past that out of the world
        Body armoured = body(helper, new BlockPos(2, 2, 2));
        Body open = body(helper, new BlockPos(4, 2, 4));
        Pig plainArmoured = pig(helper, new BlockPos(1, 2, 4));
        Pig plainOpen = pig(helper, new BlockPos(4, 2, 0));
        apply(armoured, StandardEffects.SUPER_ARMOR);
        assertTrue(
                helper,
                "a plain body in super armour",
                PlainBodyTarget.of(plainArmoured, null).apply(EffectSpec.of(standard(StandardEffects.SUPER_ARMOR)), 0)
                        && PlainBodyEffects.hasTag(plainArmoured, EsGameplayTags.STATE_SUPER_ARMOR));

        EffectDef blow = EffectDef.builder("estest:std_armour_shove_and_throw")
                .execution(DamageExecution.ID)
                .component(new EffectComponents.Knockback(EffectMagnitude.constant(1.2f)))
                .component(new EffectComponents.Knockup(EffectMagnitude.constant(2f)))
                .build();
        List<LivingEntity> bodies =
                List.of((LivingEntity) armoured.entity, (LivingEntity) open.entity, plainArmoured, plainOpen);
        List<Double> grounds = bodies.stream().map(Entity::getY).toList();
        List<Float> healths = bodies.stream().map(LivingEntity::getHealth).toList();
        assertTrue(helper, "it lands in super armour", armoured.system.applyEffect(hit(blow), 0) >= 0);
        open.system.applyEffect(hit(blow), 0);
        assertTrue(
                helper,
                "and on a plain body in super armour",
                PlainBodyTarget.of(plainArmoured, null).apply(hit(blow), 0));
        PlainBodyTarget.of(plainOpen, null).apply(hit(blow), 0);

        for (int i = 0; i < bodies.size(); i++) {
            assertEq(
                    helper,
                    "⭐ the damage lands on body " + i,
                    healths.get(i) - 3f,
                    bodies.get(i).getHealth(),
                    EPS);
        }
        // across, not up: a body just spawned is not on the ground yet, and Minecraft's knockback lifts only
        // one that is
        for (LivingEntity shoved : List.of(bodies.get(1), plainOpen)) {
            assertTrue(
                    helper,
                    "the shove moves a body out of super armour: " + shoved.getDeltaMovement(),
                    shoved.getDeltaMovement().horizontalDistance() > 0.5);
        }
        for (LivingEntity firm : List.of(bodies.get(0), plainArmoured)) {
            assertTrue(
                    helper,
                    "⭐ not one in it: " + firm.getDeltaMovement(),
                    firm.getDeltaMovement().horizontalDistance() < 0.05);
        }
        helper.runAfterDelay(6, () -> {
            for (int i : new int[] {1, 3}) {
                assertTrue(
                        helper,
                        "the throw lifts body " + i + ": " + bodies.get(i).getY(),
                        bodies.get(i).getY() > grounds.get(i) + 1);
            }
            for (int i : new int[] {0, 2}) {
                // a body gone from the world would not rise either
                assertTrue(helper, "body " + i + " still here", bodies.get(i).isAlive());
                assertTrue(
                        helper,
                        "⭐ not body " + i + ", in super armour: "
                                + bodies.get(i).getY(),
                        bodies.get(i).getY() < grounds.get(i) + 0.3);
            }
            helper.succeed();
        });
    }

    /** {@code blow} worth 3 damage, from nobody. */
    private static EffectSpec hit(EffectDef blow) {
        return EffectSpec.of(blow).setByCaller(EsGameplayTags.DATA_DAMAGE, 3f);
    }

    /**
     * Immune to control: nothing that gives a {@code state.cc} tag lands — a stun, a root, a silence, a knock-up — and
     * what is not control, a burn, still does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void immunityToControlRefusesEveryControl(GameTestHelper helper) {
        Body body = body(helper);
        apply(body, StandardEffects.CC_IMMUNE);
        assertTrue(helper, "immune", body.system.hasTag(EsGameplayTags.STATE_CC_IMMUNE));

        for (String control : List.of(
                StandardEffects.STUN,
                StandardEffects.ROOT,
                StandardEffects.SILENCE,
                StandardEffects.DISARM,
                StandardEffects.KNOCKUP)) {
            assertTrue(helper, "⭐ " + control + " refused", apply(body, control) < 0);
        }
        assertTrue(helper, "no control held", !body.system.hasTag(EsGameplayTags.STATE_CC));
        assertTrue(helper, "⭐ a burn is not control", apply(body, StandardEffects.BURNING) > 0);
        helper.succeed();
    }

    /**
     * The tag alone does it, whatever put it on the body — here a loose one, no es:cc_immune: every built-in control is
     * refused while it is held, and lands again once it goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theImmunityTagAloneRefusesTheBuiltInControls(GameTestHelper helper) {
        Body body = body(helper);
        body.system.addLooseTag(EsGameplayTags.STATE_CC_IMMUNE);
        for (String control : List.of(
                StandardEffects.STUN,
                StandardEffects.STAGGER,
                StandardEffects.KNOCKDOWN,
                StandardEffects.KNOCKUP,
                StandardEffects.ROOT,
                StandardEffects.SILENCE,
                StandardEffects.DISARM)) {
            assertTrue(helper, "⭐ " + control + " refused by the tag alone", apply(body, control) < 0);
        }
        body.system.removeLooseTag(EsGameplayTags.STATE_CC_IMMUNE);
        assertTrue(helper, "⭐ the tag gone, a stun lands", apply(body, StandardEffects.STUN) > 0);
        helper.succeed();
    }

    /** A silence refuses skills alone; a root stops the body and refuses nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSilenceRefusesSkillsAndARootRefusesNothing(GameTestHelper helper) {
        Body body = body(helper);
        int attack = grant(body, "estest:std_fx_attack2", EsGameplayTags.ABILITY_ATTACK);
        int skill = grant(body, "estest:std_fx_skill2", EsGameplayTags.ABILITY_SKILL);

        int silence = apply(body, StandardEffects.SILENCE);
        assertTrue(helper, "⭐ silenced: a skill refused", body.system.whyNotActivate(skill) != null);
        assertTrue(helper, "an attack is not", body.system.whyNotActivate(attack) == null);
        assertTrue(helper, "and it may move", !body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        body.system.removeActiveGameplayEffect(silence, -1);

        apply(body, StandardEffects.ROOT);
        assertTrue(helper, "⭐ rooted: held still", body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        assertTrue(
                helper,
                "and free to act",
                body.system.whyNotActivate(attack) == null && body.system.whyNotActivate(skill) == null);
        helper.succeed();
    }

    /**
     * A disarm is silence the other way round: the attack under way is cut, attacks — a heavy one too — refused, skills
     * free, the body free to move. As it goes, an attack starts again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDisarmRefusesAttacksAlone(GameTestHelper helper) {
        Body body = body(helper);
        int attack = grant(body, "estest:std_fx_disarmed_attack", EsGameplayTags.ABILITY_ATTACK);
        int heavy = grant(body, "estest:std_fx_disarmed_heavy", EsGameplayTags.ABILITY_ATTACK_HEAVY);
        int skill = grant(body, "estest:std_fx_disarmed_skill", EsGameplayTags.ABILITY_SKILL);
        body.system.tryActivateAbility(attack);
        assertTrue(helper, "an attack under way", body.system.ability(attack).isActive());

        int disarm = apply(body, StandardEffects.DISARM);
        assertTrue(helper, "disarmed", disarm > 0 && body.system.hasTag(EsGameplayTags.STATE_CC_DISARMED));
        assertTrue(
                helper,
                "⭐ the attack under way cut",
                !body.system.ability(attack).isActive());
        assertTrue(helper, "⭐ an attack refused", body.system.whyNotActivate(attack) != null);
        assertTrue(helper, "⭐ a heavy one too", body.system.whyNotActivate(heavy) != null);
        assertTrue(helper, "⭐ a skill is not", body.system.whyNotActivate(skill) == null);
        assertTrue(helper, "⭐ and it may move", !body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));

        body.system.removeActiveGameplayEffect(disarm, -1);
        assertTrue(helper, "the disarm gone, an attack may start", body.system.whyNotActivate(attack) == null);
        helper.succeed();
    }

    /**
     * A cleanse takes the bad off and leaves the good: the stun and the burn go, the super armour stays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCleanseTakesTheDebuffsAndLeavesTheBuffs(GameTestHelper helper) {
        Body body = body(helper);
        apply(body, StandardEffects.STUN);
        apply(body, StandardEffects.BURNING);
        apply(body, StandardEffects.SUPER_ARMOR);

        apply(body, StandardEffects.CLEANSE);

        assertTrue(helper, "⭐ the stun gone", !body.system.hasTag(EsGameplayTags.STATE_CC_STUNNED));
        assertTrue(helper, "⭐ the burn gone", !body.system.hasTag(EsGameplayTags.STATE_BURNING));
        assertTrue(helper, "⭐ the super armour kept", body.system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        helper.succeed();
    }

    /**
     * A burn bites as it lands and then every second, for what it is given, through the damage meta attribute — the
     * body is hurt.
     */
    @GameTest(template = "empty", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aBurnBitesAsItLandsAndEverySecond(GameTestHelper helper) {
        Body body = body(helper);
        LivingEntity living = (LivingEntity) body.entity;
        float before = living.getHealth();
        EffectSpec spec = EffectSpec.of(standard(StandardEffects.BURNING))
                .setByCaller(EsGameplayTags.DATA_DAMAGE, 2f)
                .setByCaller(EsGameplayTags.DATA_DURATION, 3f);
        int handle = body.system.applyEffect(spec, 0);
        assertTrue(helper, "burning", handle > 0 && body.system.hasTag(EsGameplayTags.STATE_BURNING));
        assertEq(helper, "⭐ a bite of two as it lands", before - 2f, living.getHealth(), 0.01f);
        helper.runAfterDelay(25, () -> {
            assertEq(helper, "⭐ and another a second later", before - 4f, living.getHealth(), 0.01f);
            helper.succeed();
        });
    }

    /**
     * Left to run out, the built-in poison bites seven times and burning five: one as each lands, one every second
     * after, and one on the second it runs out — the last bite and the expiry fall on one tick, and the bite comes
     * first.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void poisonBitesSevenTimesAndBurningFive(GameTestHelper helper) {
        Body poisoned = body(helper, new BlockPos(1, 2, 1));
        Body burnt = body(helper, new BlockPos(3, 2, 4));
        int[] bites = {0, 0};
        Consumer<LivingDamageEvent.Post> listener = event -> {
            if (event.getEntity() == poisoned.entity) {
                bites[0]++;
            } else if (event.getEntity() == burnt.entity) {
                bites[1]++;
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        apply(poisoned, StandardEffects.POISON);
        apply(burnt, StandardEffects.BURNING);
        helper.runAfterDelay(140, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            assertTrue(helper, "the poison ran out", !poisoned.system.hasTag(EsGameplayTags.STATE_POISONED));
            assertTrue(helper, "and the burn", !burnt.system.hasTag(EsGameplayTags.STATE_BURNING));
            assertEq(helper, "⭐ six seconds of poison, seven bites", 7, bites[0]);
            assertEq(helper, "⭐ four seconds of burning, five bites", 5, bites[1]);
            helper.succeed();
        });
    }

    /**
     * A poison's bite is dealt as {@code es:poison} whoever applied it, which armour does not reduce, and still names
     * its applier, for the kill credit. Dealt as the applier's own attack, as it was, a mob's poison on a body with an
     * ability system came through twenty armour as a quarter of itself — the control, same body, same armour.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aPoisonBiteIgnoresArmourAndKeepsItsApplier(GameTestHelper helper) {
        Body body = body(helper);
        LivingEntity living = (LivingEntity) body.entity;
        living.getAttribute(Attributes.ARMOR).setBaseValue(20.0);
        Pig applier = pig(helper, new BlockPos(4, 2, 4));
        List<DamageSource> sources = new ArrayList<>();
        List<Float> dealt = new ArrayList<>();
        Consumer<LivingDamageEvent.Post> listener = event -> {
            if (event.getEntity() == living) {
                sources.add(event.getSource());
                dealt.add(event.getNewDamage());
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        EffectDef untyped = EffectDef.builder("estest:std_fx_untyped_bite").build();
        EsDamage.deal(
                living,
                2f,
                EsDamage.effectSource(
                        living, new EffectSpec(untyped, 1, EffectContext.from(applier, applier), null), null));
        assertEq(helper, "the control was heard", 1, dealt.size());
        assertTrue(helper, "and the armour took most of it: " + dealt.get(0), dealt.get(0) < 1f);

        EffectSpec poison = new EffectSpec(
                        standard(StandardEffects.POISON), 1, EffectContext.from(applier, applier), null)
                .setByCaller(EsGameplayTags.DATA_DAMAGE, 2f);
        body.system.applyEffect(poison, 0);
        helper.runAfterDelay(25, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            assertTrue(helper, "it bit", sources.size() > 1);
            DamageSource bite = sources.get(sources.size() - 1);
            assertTrue(
                    helper,
                    "as es:poison, got " + bite.typeHolder(),
                    bite.is(damageType(StandardEffects.POISON_DAMAGE_TYPE)));
            assertEq(helper, "not reduced by the armour", 2f, dealt.get(dealt.size() - 1), 0.01f);
            assertTrue(helper, "and still the applier's", bite.getEntity() == applier);
            helper.succeed();
        });
    }

    /**
     * Fire resistance refuses a burn: its bites are {@code es:burning}, a fire, and Minecraft's own hurt turns a fire
     * away from a body under the potion. A poison on the same body still bites, and a burn on a body without the potion
     * still bites — what this would also pass if burning bit nobody.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void fireResistanceRefusesABurnAndNotAPoison(GameTestHelper helper) {
        Body resistant = body(helper, new BlockPos(1, 2, 1));
        Body bare = body(helper, new BlockPos(3, 2, 4));
        LivingEntity resists = (LivingEntity) resistant.entity;
        resists.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 200));
        List<DamageSource> onResistant = new ArrayList<>();
        List<DamageSource> onBare = new ArrayList<>();
        Consumer<LivingDamageEvent.Post> listener = event -> {
            if (event.getEntity() == resists) {
                onResistant.add(event.getSource());
            } else if (event.getEntity() == bare.entity) {
                onBare.add(event.getSource());
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        apply(resistant, StandardEffects.BURNING);
        apply(resistant, StandardEffects.POISON);
        apply(bare, StandardEffects.BURNING);
        assertTrue(helper, "burning", resistant.system.hasTag(EsGameplayTags.STATE_BURNING));
        helper.runAfterDelay(25, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            var burning = damageType(StandardEffects.BURNING_DAMAGE_TYPE);
            var poison = damageType(StandardEffects.POISON_DAMAGE_TYPE);
            assertTrue(
                    helper,
                    "a burn bites a body without the potion",
                    onBare.stream().anyMatch(s -> s.is(burning)));
            assertTrue(
                    helper,
                    "the poison bit through the potion",
                    onResistant.stream().anyMatch(s -> s.is(poison)));
            assertTrue(helper, "and the burn did not", onResistant.stream().noneMatch(s -> s.is(burning)));
            helper.succeed();
        });
    }

    /**
     * The built-in wither is Minecraft's: its wither I, for ten seconds when nobody says, {@code state.withered} from
     * that, and Minecraft's wither bites, naming no applier. Given again, its ten seconds start over.
     */
    @GameTest(template = "empty", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void theBuiltInWitherIsMinecraftsOwn(GameTestHelper helper) {
        Body body = body(helper);
        LivingEntity living = (LivingEntity) body.entity;
        Pig applier = pig(helper, new BlockPos(4, 2, 4));
        int handle = body.system.applyEffect(
                new EffectSpec(standard(StandardEffects.WITHER), 1, EffectContext.from(applier, applier), null), 0);
        assertTrue(helper, "it landed", handle > 0);
        MobEffectInstance wither = living.getEffect(MobEffects.WITHER);
        assertTrue(helper, "⭐ Minecraft's wither on it", wither != null);
        assertEq(helper, "⭐ at its first level", 0, wither.getAmplifier());
        assertTrue(helper, "⭐ for ten seconds: " + wither.getDuration(), Math.abs(wither.getDuration() - 200) <= 1);
        assertTrue(helper, "⭐ withered as it lands", body.system.hasTag(EsGameplayTags.STATE_WITHERED));
        // the bites are dealt as the body ticks, from the next tick on
        List<DamageSource> bites = new ArrayList<>();
        Consumer<LivingDamageEvent.Post> listener = event -> {
            if (event.getEntity() == living) {
                bites.add(event.getSource());
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        helper.runAfterDelay(20, () -> {
            assertTrue(helper, "still withered", body.system.hasTag(EsGameplayTags.STATE_WITHERED));
            MobEffectInstance running = living.getEffect(MobEffects.WITHER);
            assertTrue(helper, "a second gone", running != null && running.getDuration() < 190);
            body.system.applyEffect(
                    new EffectSpec(standard(StandardEffects.WITHER), 1, EffectContext.from(applier, applier), null), 0);
            MobEffectInstance again = living.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ given again, ten seconds again: " + (again == null ? "none" : again.getDuration()),
                    again != null && again.getDuration() >= 195);
        });
        helper.runAfterDelay(70, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            List<DamageSource> withering =
                    bites.stream().filter(bite -> bite.is(DamageTypes.WITHER)).toList();
            assertTrue(helper, "⭐ Minecraft's wither bit: " + bites, !withering.isEmpty());
            assertTrue(helper, "⭐ naming no applier", withering.stream().allMatch(bite -> bite.getEntity() == null));
            assertTrue(
                    helper,
                    "⭐ and nothing was dealt in the applier's name",
                    bites.stream().noneMatch(bite -> bite.getEntity() == applier));
            done(helper, living, applier);
        });
    }

    /**
     * A wither of three seconds is Minecraft's for three; a cleanse takes it off and the tag with it at once. A stronger
     * wither of Minecraft's own beside it is Minecraft's to keep — the cleanse takes what the effect gave and nothing
     * else.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aCleanseTakesTheWitherTheEffectGave(GameTestHelper helper) {
        Body given = body(helper, new BlockPos(1, 2, 1));
        Body potion = body(helper, new BlockPos(3, 2, 4));
        LivingEntity givenBody = (LivingEntity) given.entity;
        LivingEntity potionBody = (LivingEntity) potion.entity;
        apply(given, StandardEffects.WITHER, EsGameplayTags.DATA_DURATION, 3f);
        MobEffectInstance three = givenBody.getEffect(MobEffects.WITHER);
        assertTrue(
                helper, "⭐ three seconds: " + shown(three), three != null && Math.abs(three.getDuration() - 60) <= 1);
        assertTrue(helper, "withered", given.system.hasTag(EsGameplayTags.STATE_WITHERED));
        potionBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 400, 1));
        apply(potion, StandardEffects.WITHER);
        helper.runAfterDelay(3, () -> {
            apply(given, StandardEffects.CLEANSE);
            apply(potion, StandardEffects.CLEANSE);
            assertTrue(helper, "⭐ the wither gone", !givenBody.hasEffect(MobEffects.WITHER));
            assertTrue(
                    helper, "⭐ and withered no longer, at once", !given.system.hasTag(EsGameplayTags.STATE_WITHERED));
            assertTrue(helper, "the effect cleansed from the potion's body too", !withering(potion));
            MobEffectInstance kept = potionBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the potion's wither II kept, for what it had left: " + shown(kept),
                    kept != null && kept.getAmplifier() == 1 && Math.abs(kept.getDuration() - 397) <= 3);
            assertTrue(helper, "⭐ still withered by the potion", potion.system.hasTag(EsGameplayTags.STATE_WITHERED));
            done(helper, givenBody, potionBody);
        });
    }

    /**
     * A wither the body has from elsewhere goes on when the built-in one ends, for what it had left: one given before
     * it, one longer given after it, one shorter given after it. The built-in one's own time does not come back after
     * the shorter.
     */
    @GameTest(template = "empty", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void aWitherFromElsewhereGoesOnWhenTheBuiltInOneEnds(GameTestHelper helper) {
        Body before = body(helper, new BlockPos(1, 2, 1));
        Body longer = body(helper, new BlockPos(4, 2, 4));
        Body shorter = body(helper, new BlockPos(4, 2, 1));
        LivingEntity beforeBody = (LivingEntity) before.entity;
        LivingEntity longerBody = (LivingEntity) longer.entity;
        LivingEntity shorterBody = (LivingEntity) shorter.entity;
        beforeBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 200));
        apply(before, StandardEffects.WITHER, EsGameplayTags.DATA_DURATION, 2f);
        apply(longer, StandardEffects.WITHER);
        longerBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 400));
        apply(shorter, StandardEffects.WITHER);
        shorterBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 100));
        helper.runAfterDelay(10, () -> {
            apply(longer, StandardEffects.CLEANSE);
            apply(shorter, StandardEffects.CLEANSE);
            MobEffectInstance kept = longerBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the longer one kept, for what it had left: " + shown(kept),
                    kept != null && kept.getAmplifier() == 0 && Math.abs(kept.getDuration() - 390) <= 3);
            MobEffectInstance back = shorterBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the shorter one given back, for what it had left: " + shown(back),
                    back != null && back.getAmplifier() == 0 && Math.abs(back.getDuration() - 90) <= 3);
            assertTrue(
                    helper,
                    "both still withered",
                    longer.system.hasTag(EsGameplayTags.STATE_WITHERED)
                            && shorter.system.hasTag(EsGameplayTags.STATE_WITHERED));
        });
        helper.runAfterDelay(50, () -> {
            assertTrue(helper, "the built-in two seconds over", !withering(before));
            MobEffectInstance on = beforeBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the one it had before goes on: " + shown(on),
                    on != null && on.getAmplifier() == 0 && Math.abs(on.getDuration() - 150) <= 3);
            assertTrue(helper, "⭐ still withered", before.system.hasTag(EsGameplayTags.STATE_WITHERED));
        });
        helper.runAfterDelay(110, () -> {
            assertTrue(
                    helper,
                    "⭐ the shorter one's time up, and nothing of the built-in one's after it: "
                            + shown(shorterBody.getEffect(MobEffects.WITHER)),
                    !shorterBody.hasEffect(MobEffects.WITHER));
            assertTrue(helper, "nor withered", !shorter.system.hasTag(EsGameplayTags.STATE_WITHERED));
            done(helper, beforeBody, longerBody, shorterBody);
        });
    }

    /**
     * A stronger, shorter wither from elsewhere over the built-in one hides it, as Minecraft has it. Cleansed, the
     * stronger is left for what it had and nothing comes after it. Not cleansed, the built-in one is there again when
     * the stronger runs out, till its own time is up, and nothing after that.
     */
    @GameTest(template = "empty", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aStrongerWitherFromElsewhereHidesTheBuiltInOne(GameTestHelper helper) {
        Body cleansed = body(helper, new BlockPos(1, 2, 1));
        Body waited = body(helper, new BlockPos(4, 2, 4));
        LivingEntity cleansedBody = (LivingEntity) cleansed.entity;
        LivingEntity waitedBody = (LivingEntity) waited.entity;
        apply(cleansed, StandardEffects.WITHER);
        cleansedBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
        apply(waited, StandardEffects.WITHER, EsGameplayTags.DATA_DURATION, 4f);
        waitedBody.addEffect(new MobEffectInstance(MobEffects.WITHER, 40, 1));
        MobEffectInstance over = waitedBody.getEffect(MobEffects.WITHER);
        assertTrue(helper, "the stronger one on top: " + shown(over), over != null && over.getAmplifier() == 1);
        helper.runAfterDelay(5, () -> {
            apply(cleansed, StandardEffects.CLEANSE);
            MobEffectInstance kept = cleansedBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the stronger one kept, for what it had left: " + shown(kept),
                    kept != null && kept.getAmplifier() == 1 && Math.abs(kept.getDuration() - 55) <= 3);
        });
        helper.runAfterDelay(55, () -> {
            MobEffectInstance under = waitedBody.getEffect(MobEffects.WITHER);
            assertTrue(
                    helper,
                    "⭐ the stronger one out, the built-in one there again: " + shown(under),
                    under != null && under.getAmplifier() == 0);
            assertTrue(helper, "still withered", waited.system.hasTag(EsGameplayTags.STATE_WITHERED));
        });
        helper.runAfterDelay(95, () -> {
            assertTrue(
                    helper,
                    "⭐ cleansed: nothing after the stronger one: " + shown(cleansedBody.getEffect(MobEffects.WITHER)),
                    !cleansedBody.hasEffect(MobEffects.WITHER));
            assertTrue(helper, "nor withered", !cleansed.system.hasTag(EsGameplayTags.STATE_WITHERED));
            assertTrue(helper, "the built-in four seconds over", !withering(waited));
            assertTrue(
                    helper,
                    "⭐ not cleansed: nothing after the built-in one: " + shown(waitedBody.getEffect(MobEffects.WITHER)),
                    !waitedBody.hasEffect(MobEffects.WITHER));
            assertTrue(helper, "nor withered", !waited.system.hasTag(EsGameplayTags.STATE_WITHERED));
            done(helper, cleansedBody, waitedBody);
        });
    }

    /**
     * Milk takes Minecraft's wither off, and state.withered with it, and leaves the built-in wither, as it leaves every
     * effect here. Given again, the wither is back.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void milkTakesTheWitherAndLeavesTheBuiltInOne(GameTestHelper helper) {
        Body body = body(helper);
        LivingEntity living = (LivingEntity) body.entity;
        apply(body, StandardEffects.WITHER);
        assertTrue(helper, "withered", body.system.hasTag(EsGameplayTags.STATE_WITHERED));
        living.removeEffectsCuredBy(EffectCures.MILK);
        assertTrue(helper, "⭐ milk took the wither off", !living.hasEffect(MobEffects.WITHER));
        helper.runAfterDelay(2, () -> {
            assertTrue(helper, "⭐ withered no longer", !body.system.hasTag(EsGameplayTags.STATE_WITHERED));
            assertTrue(helper, "⭐ the built-in one still on", withering(body));
            apply(body, StandardEffects.WITHER);
            assertTrue(helper, "⭐ given again, the wither is back", living.hasEffect(MobEffects.WITHER));
            assertTrue(helper, "⭐ and withered at once", body.system.hasTag(EsGameplayTags.STATE_WITHERED));
            done(helper, living);
        });
    }

    /**
     * On a body Minecraft does not let wither — a wither skeleton — the built-in wither lands and does nothing: no
     * wither and no state.withered. On a pig without an ability system it is Minecraft's wither, withered at once.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void theBuiltInWitherOnABodyMinecraftDoesNotWither(GameTestHelper helper) {
        buildFloor(helper);
        WitherSkeleton skeleton = helper.spawn(EntityType.WITHER_SKELETON, new BlockPos(1, 2, 1));
        skeleton.goalSelector.removeAllGoals(goal -> true);
        skeleton.targetSelector.removeAllGoals(goal -> true);
        Body immune = systemOn(skeleton);
        Pig plain = pig(helper, new BlockPos(4, 2, 4));
        assertTrue(helper, "it landed on the skeleton", apply(immune, StandardEffects.WITHER) > 0);
        assertTrue(helper, "⭐ no wither on it", !skeleton.hasEffect(MobEffects.WITHER));
        assertTrue(helper, "⭐ nor withered", !immune.system.hasTag(EsGameplayTags.STATE_WITHERED));
        assertTrue(
                helper,
                "it landed on the plain pig",
                PlainBodyTarget.of(plain, null).apply(EffectSpec.of(standard(StandardEffects.WITHER)), 0));
        assertTrue(helper, "⭐ Minecraft's wither on the plain pig", plain.hasEffect(MobEffects.WITHER));
        assertTrue(helper, "⭐ withered as it lands", PlainBodyEffects.hasTag(plain, EsGameplayTags.STATE_WITHERED));
        helper.runAfterDelay(5, () -> {
            assertTrue(
                    helper,
                    "⭐ the skeleton still not withered",
                    !skeleton.hasEffect(MobEffects.WITHER) && !immune.system.hasTag(EsGameplayTags.STATE_WITHERED));
            assertTrue(helper, "the plain pig still", PlainBodyEffects.hasTag(plain, EsGameplayTags.STATE_WITHERED));
            done(helper, skeleton, plain);
        });
    }

    /** Whether the built-in wither is still on {@code body}. */
    private static boolean withering(Body body) {
        return !body.system
                .getActiveEffects(EffectQuery.ofDefinition(StandardEffects.WITHER))
                .isEmpty();
    }

    private static String shown(@Nullable MobEffectInstance instance) {
        return instance == null ? "none" : "level " + instance.getAmplifier() + " for " + instance.getDuration();
    }

    /** Passed, with its bodies taken out: a wither left on one goes on biting it after the test, to its death. */
    private static void done(GameTestHelper helper, Entity... bodies) {
        for (Entity body : bodies) {
            body.discard();
        }
        helper.succeed();
    }

    /** The built-in costs carry {@code effect.cost}, as the built-in cooldown carries {@code effect.cooldown}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInCostsAreTaggedAsCosts(GameTestHelper helper) {
        for (String cost : List.of(StandardEffects.STAMINA_COST, StandardEffects.MANA_COST)) {
            EffectComponents.AssetTags tags = EffectComponents.first(standard(cost), EffectComponents.AssetTags.class);
            assertTrue(
                    helper,
                    "⭐ " + cost + " is an effect.cost",
                    tags != null && tags.tags().hasTag(EsGameplayTags.EFFECT_COST));
        }
        EffectComponents.AssetTags cooldown =
                EffectComponents.first(standard(StandardEffects.COOLDOWN), EffectComponents.AssetTags.class);
        assertTrue(
                helper,
                "as the cooldown is an effect.cooldown",
                cooldown != null && cooldown.tags().hasTag(EsGameplayTags.EFFECT_COOLDOWN));
        helper.succeed();
    }

    private static ResourceKey<DamageType> damageType(String id) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(id));
    }

    /**
     * A knock-up throws the body up and holds it in the air for the throw — airborne, its movement held — then lets
     * it land; the height is the one it was given.
     */
    @GameTest(template = "empty", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aKnockupThrowsTheBodyAndHoldsItForTheFlight(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        double ground = body.entity.getY();
        int handle = apply(body, StandardEffects.KNOCKUP, EsGameplayTags.DATA_KNOCKUP, 2f);
        assertTrue(helper, "it landed", handle > 0);
        assertTrue(helper, "⭐ airborne", body.system.hasTag(EsGameplayTags.STATE_CC_AIRBORNE));
        // measured, not worked out: the tick it is back on the ground against the tick it stops being airborne
        int[] ticks = {0};
        int[] landed = {-1};
        int[] released = {-1};
        helper.onEachTick(() -> {
            ticks[0]++;
            if (ticks[0] > 3 && landed[0] < 0 && body.entity.getY() < ground + 0.05) {
                landed[0] = ticks[0];
            }
            if (released[0] < 0 && !body.system.hasTag(EsGameplayTags.STATE_CC_AIRBORNE)) {
                released[0] = ticks[0];
            }
        });
        helper.runAfterDelay(6, () -> {
            assertTrue(helper, "⭐ thrown up: " + ground + " -> " + body.entity.getY(), body.entity.getY() > ground + 1);
        });
        helper.runAfterDelay(40, () -> {
            assertTrue(
                    helper, "landed, and let go: " + landed[0] + ", " + released[0], landed[0] > 0 && released[0] > 0);
            assertTrue(
                    helper,
                    "⭐ airborne exactly as long as the flight: down on tick " + landed[0] + ", let go on tick "
                            + released[0],
                    Math.abs(landed[0] - released[0]) <= 1);
            helper.succeed();
        });
    }

    /**
     * A body Minecraft keeps from harm is not thrown, so the knock-up does not land at all — not airborne and held on the
     * ground for a flight it never takes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKnockupDoesNotLandOnABodyMinecraftKeepsFromHarm(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        body.entity.setInvulnerable(true);
        assertTrue(helper, "⭐ refused", apply(body, StandardEffects.KNOCKUP) < 0);
        assertTrue(helper, "not airborne", !body.system.hasTag(EsGameplayTags.STATE_CC_AIRBORNE));
        assertTrue(helper, "nor held", !body.system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        helper.succeed();
    }

    /**
     * Invulnerable takes no hit, the shove and the throw in it included: the standard knockback and knock-up are
     * refused, and an effect of its own with the two components moves an invulnerable body not at all — while the same
     * effect throws a body that is not.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void invulnerableIsNeitherShovedNorThrown(GameTestHelper helper) {
        Body guarded = body(helper, new BlockPos(2, 2, 2));
        Body open = body(helper, new BlockPos(4, 2, 4));
        apply(guarded, StandardEffects.INVULNERABLE);
        assertTrue(helper, "invulnerable", guarded.system.hasTag(EsGameplayTags.STATE_INVULNERABLE));
        assertTrue(helper, "⭐ the standard shove refused", apply(guarded, StandardEffects.KNOCKBACK) < 0);
        assertTrue(helper, "⭐ the standard knock-up refused", apply(guarded, StandardEffects.KNOCKUP) < 0);
        assertTrue(helper, "not airborne", !guarded.system.hasTag(EsGameplayTags.STATE_CC_AIRBORNE));

        EffectDef raw = EffectDef.builder("estest:std_raw_shove_and_throw")
                .component(new EffectComponents.Knockback(EffectMagnitude.constant(1.2f)))
                .component(new EffectComponents.Knockup(EffectMagnitude.constant(2f)))
                .build();
        double guardedGround = guarded.entity.getY();
        double openGround = open.entity.getY();
        guarded.system.applyEffect(EffectSpec.of(raw), 0);
        open.system.applyEffect(EffectSpec.of(raw), 0);
        // across, not up: a body just spawned is not on the ground yet, and Minecraft's knockback lifts only
        // one that is
        assertTrue(
                helper,
                "the shove moves an open body: " + open.entity.getDeltaMovement(),
                open.entity.getDeltaMovement().horizontalDistance() > 0.5);
        assertTrue(
                helper,
                "⭐ not an invulnerable one: " + guarded.entity.getDeltaMovement(),
                guarded.entity.getDeltaMovement().horizontalDistance() < 0.05);
        helper.runAfterDelay(6, () -> {
            assertTrue(
                    helper, "the throw lifts an open body: " + open.entity.getY(), open.entity.getY() > openGround + 1);
            assertTrue(
                    helper,
                    "⭐ not an invulnerable one: " + guarded.entity.getY(),
                    guarded.entity.getY() < guardedGround + 0.3);
            helper.succeed();
        });
    }

    // ---- the shared cooldown ----

    /**
     * One cooldown effect for every ability: an ability that says only its seconds and its tag is put on the built-in
     * cooldown for as long as it says, cooling down by its own tag, and refused until it is off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSharedCooldownCarriesEachAbilitysSecondsAndTags(GameTestHelper helper) {
        Body body = body(helper);
        AbilitySettings settings = new AbilitySettings(null, null, null, null, null, "", "", null, null)
                .withCooldown(GameplayTagContainer.of(COOLING), 2f);
        assertEq(helper, "the built-in cooldown", StandardEffects.COOLDOWN, settings.cooldownEffectRef());
        AbilityDef def = GameplayAbilities.register("estest:std_fx_cooled", settings, () -> run -> {
            run.commitAbility();
            run.endAbility();
        });
        int handle = body.system.grantAbility(def, 1);
        assertTrue(helper, "it starts", body.system.tryActivateAbility(handle));

        assertTrue(helper, "⭐ cooling down by its own tag", body.system.hasTag(COOLING));
        assertEq(
                helper,
                "⭐ for its own seconds",
                2f,
                body.system.cooldownTimeRemaining(handle).remaining(),
                EPS);
        assertTrue(helper, "⭐ refused while it is", body.system.whyNotActivate(handle) != null);
        helper.succeed();
    }

    // ---- numbers handed to an effect a setting names ----

    /** What the shared cost below takes off stamina. */
    private static final GameplayTag COST_AMOUNT = GameplayTag.of("data.estest.std_cost");

    /**
     * One cost effect for every ability: each hands it its own amount — its cost and its additional costs alike — pays
     * that on commit, and is refused when the body cannot pay it, checked with the same numbers it pays (a bare spec
     * reads 0 and would pass anything). Each cost is checked on its own against what the body has, as Unreal's are.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSharedCostIsCheckedAndPaidWithEachAbilitysAmount(GameTestHelper helper) {
        GameplayEffects.register(EffectDef.instant(
                "estest:std_fx_cost",
                EffectModifier.of(
                        AttributeSets.STAMINA, ModOp.ADD_BASE, EffectMagnitude.setByCaller(COST_AMOUNT, -1f))));
        AbilitySystemComponent system = loaded(ESGameTestHelpers.withStamina(new AbilitySystemComponent()));
        system.attributes().setBase(AttributeSets.STAMINA, 20f);
        int paid = system.grantAbility(costing("paid", 8f, 4f), 1);
        assertTrue(helper, "it starts", system.tryActivateAbility(paid));
        assertEq(helper, "⭐ it paid its own amounts, 8 and 4 of 20", 8f, system.attribute(AttributeSets.STAMINA), EPS);
        assertEq(
                helper,
                "⭐ a cost of 10 with 8 left: refused — the check reads the amount it is handed",
                "cannot afford the cost",
                system.whyNotActivate(system.grantAbility(costing("dear", 10f, 0f), 1)));
        assertEq(
                helper,
                "⭐ and an additional cost of 10: refused too — it is handed its own",
                "cannot afford the cost",
                system.whyNotActivate(system.grantAbility(costing("dear_extra", 1f, 10f), 1)));
        assertTrue(
                helper,
                "a cost of exactly 8: it may",
                system.whyNotActivate(system.grantAbility(costing("even", 8f, 0f), 1)) == null);
        helper.succeed();
    }

    /** An ability that commits at once, paying the shared cost {@code amount}, and besides it {@code extra} if any. */
    private static AbilityDef costing(String name, float amount, float extra) {
        AbilitySettings settings = new AbilitySettings(null, null, null, null, null, "", "", null, null)
                .withCost(EffectEntry.of("estest:std_fx_cost").with(COST_AMOUNT, amount));
        if (extra > 0f) {
            settings = settings.withAdditionalCosts(
                    List.of(EffectEntry.of("estest:std_fx_cost").with(COST_AMOUNT, extra)));
        }
        return GameplayAbilities.register("estest:std_fx_" + name, settings, () -> run -> {
            run.commitAbility();
            run.endAbility();
        });
    }

    // ---- what an editor lists ----

    /** The library a test asks: the registry, and one drawn calculation. */
    private static EffectParameters.Library library(Map<String, CompoundTag> calculations) {
        return new EffectParameters.Library() {
            @Nullable
            @Override
            public EffectDef effect(String ref) {
                return GameplayEffects.def(ref);
            }

            @Nullable
            @Override
            public CompoundTag calculation(String ref) {
                return calculations.get(ref);
            }

            @Override
            public String nameOf(String ref) {
                return ref;
            }
        };
    }

    /**
     * What each effect reads, as the attack window lists it: a stun its duration, which has a default; the damage its
     * damage, which falls back to attack power; a knock-up its height — through its flight time and its throw — and
     * not a duration; a knockback its strength.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theParametersEachStandardEffectReads(GameTestHelper helper) {
        EffectParameters.Library library = library(Map.of());
        EffectParameters.Reads stun = EffectParameters.of(StandardEffects.STUN, library);
        assertEq(helper, "⭐ a stun reads its duration", List.of(EsGameplayTags.DATA_DURATION), stun.tags());
        assertTrue(helper, "which has a default", !stun.needs(EsGameplayTags.DATA_DURATION));

        EffectParameters.Reads damage = EffectParameters.of(StandardEffects.DAMAGE, library);
        assertEq(helper, "⭐ the damage reads its damage", List.of(EsGameplayTags.DATA_DAMAGE), damage.tags());
        assertTrue(helper, "which falls back to attack power", !damage.needs(EsGameplayTags.DATA_DAMAGE));

        EffectParameters.Reads knockup = EffectParameters.of(StandardEffects.KNOCKUP, library);
        assertEq(helper, "⭐ a knock-up reads its height", List.of(EsGameplayTags.DATA_KNOCKUP), knockup.tags());
        assertEq(
                helper,
                "twice: its flight and its throw",
                2,
                knockup.of(EsGameplayTags.DATA_KNOCKUP).size());

        EffectParameters.Reads knockback = EffectParameters.of(StandardEffects.KNOCKBACK, library);
        assertEq(helper, "⭐ a knockback reads its strength", List.of(EsGameplayTags.DATA_KNOCKBACK), knockback.tags());
        assertTrue(helper, "which has a default", !knockback.needs(EsGameplayTags.DATA_KNOCKBACK));

        EffectParameters.Reads wither = EffectParameters.of(StandardEffects.WITHER, library);
        assertEq(helper, "⭐ a wither reads its duration", List.of(EsGameplayTags.DATA_DURATION), wither.tags());
        assertTrue(helper, "which has a default", !wither.needs(EsGameplayTags.DATA_DURATION));

        EffectParameters.Reads healing = EffectParameters.of(StandardEffects.HEALING, library);
        assertTrue(
                helper, "⭐ a heal needs its amount — there is no default", healing.needs(EsGameplayTags.DATA_HEALING));
        assertTrue(
                helper,
                "nothing unlisted",
                stun.unlisted().isEmpty() && knockup.unlisted().isEmpty());
        helper.succeed();
    }

    /**
     * A drawn calculation's reads are found in its graph: a Get Parameter node with its tag typed in is listed, with its
     * default; one whose tag arrives on a wire cannot be, and says so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrawnCalculationsReadsAreFoundInItsGraph(GameTestHelper helper) {
        EsCalculationGraph graph = new EsCalculationGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsCalculationNodes.OnCalculate.class, new Vector2f(0, 0));
        NodeModel typed = GraphAuthoring.addFunction(
                model, ExecutionContext.class, "getSetByCallerMagnitude", new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(typed, "dataTag", GRAPH_READS.name());
        GraphAuthoring.setInputConstant(typed, "defaultIfNotFound", 5f);
        CompoundTag payload = CalculationCodec.write(
                new CalculationDef("", model.serializeNBT(Platform.getFrozenRegistry()), CalculationSettings.NONE));

        EffectDef effect = EffectDef.builder("estest:std_fx_drawn")
                .execution(ExecutionDef.of("estest:std_fx_formula"))
                .build();
        EffectParameters.Reads reads = EffectParameters.of(effect, library(Map.of("estest:std_fx_formula", payload)));

        assertEq(helper, "⭐ the typed tag listed", List.of(GRAPH_READS), reads.tags());
        assertTrue(helper, "⭐ with its default, so unset is fine", !reads.needs(GRAPH_READS));

        EffectParameters.Reads missing = EffectParameters.of(effect, library(Map.of()));
        assertTrue(
                helper,
                "⭐ a calculation not in the library is said to be",
                missing.unlisted().size() == 1);
        helper.succeed();
    }

    /** A knockback on a lasting effect shoves once, as the effect lands — not again for as long as it stays on. */
    @GameTest(template = "empty", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aLastingKnockbackShovesOnceAsItLands(GameTestHelper helper) {
        Body body = body(helper, new BlockPos(3, 2, 3));
        EffectDef lasting = EffectDef.builder("estest:std_lasting_shove")
                .lasting(5f)
                .component(new EffectComponents.Knockback(EffectMagnitude.constant(1f)))
                .build();
        int handle = body.system.applyEffect(EffectSpec.of(lasting), 0);
        assertTrue(helper, "on", handle > 0);
        assertEq(
                helper,
                "⭐ shoved as it landed",
                1f,
                (float) body.entity.getDeltaMovement().horizontalDistance(),
                1e-3f);
        body.entity.setDeltaMovement(0, 0, 0);
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "still on", body.system.getActiveGameplayEffectRemainingDuration(handle) > 0);
            assertTrue(
                    helper,
                    "⭐ and not again while it stays: " + body.entity.getDeltaMovement(),
                    body.entity.getDeltaMovement().horizontalDistance() < 0.05);
            helper.succeed();
        });
    }
}
