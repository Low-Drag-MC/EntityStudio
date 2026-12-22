package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityCheatsNetwork;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayAnimAndWaitTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.collision.CollisionDebug;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The ability system's cheats (doc 33 §37.13): ignoring cooldowns and costs where Unreal's
 * {@code ShouldIgnoreCooldowns} / {@code ShouldIgnoreCosts} are asked in {@code UGameplayAbility}, the global ability
 * scale as the tasks that read it are made ({@code UAbilitySystemGlobals::NonShipping_ApplyGlobalAbilityScaler_Rate} /
 * {@code _Duration}), the {@code /es ability} and {@code /es effect} commands as
 * {@code AbilitySystemCheatManagerExtension.cpp}, and the switches as they are sent to a client.
 *
 * <p>The switches are one process's: every test puts them back in a {@code finally}, and does all it does with them on
 * in the tick it starts in, so no other test running beside it ever sees them on.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityCheatsGameTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag COOLING = GameplayTag.of("test.cheats.cooling");
    private static final String SWING = "estest:cheats_swing";
    private static final String MONTAGE = "estest:cheats_montage";
    private static final Clip SWING_CLIP = constX(SWING, "spine", 1f, 1f, false);
    private static final Montage MONTAGE_ASSET = new Montage(
            "cheats",
            Montage.DEFAULT_GROUP,
            List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(SWING, 0f, 1f)))),
            Montage.defaultSections(),
            ESGameTestHelpers.noBlend(),
            ESGameTestHelpers.noBlend(),
            -1f,
            true,
            "",
            0,
            new NotifyEvent[0]);

    private AbilityCheatsGameTest() {}

    // ---- fixtures, defined as they are asked for: a registry reset between batches would lose static ones ----

    /** Ten stamina, paid at once. */
    private static EffectDef cost() {
        return GameplayEffects.register(EffectDef.instant(
                "estest:cheats_cost",
                EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, EffectMagnitude.constant(-10f))));
    }

    /** {@link #COOLING} for five seconds. */
    private static EffectDef cooldown() {
        return GameplayEffects.register(EffectDef.builder("estest:cheats_cooldown")
                .lasting(5f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
                .build());
    }

    /** Lasting, and changing nothing. */
    private static EffectDef stain() {
        return GameplayEffects.register(
                EffectDef.builder("estest:cheats_stain").lasting(30f).build());
    }

    /** An ability that pays {@link #cost} and cools down by {@link #cooldown}, and runs until something ends it. */
    private static AbilityDef paid() {
        return GameplayAbilities.register(
                "estest:cheats_paid",
                AbilitySettings.of(
                        null, null, null, null, null, cost().id(), cooldown().id()),
                () -> run -> {});
    }

    private static AbilityDef idle(String name, AbilitySettings settings) {
        return GameplayAbilities.register("estest:" + name, settings, () -> run -> {});
    }

    /** A body of its own with twenty stamina — no entity, and a library the cost and cooldown are read from. */
    private static AbilitySystemComponent body() {
        AbilitySystemComponent system = loaded(ESGameTestHelpers.withStamina(new AbilitySystemComponent()));
        system.attributes().setBase(AttributeSets.STAMINA, 20f);
        return system;
    }

    private static int cooldowns(AbilitySystemComponent system) {
        int count = 0;
        for (ActiveEffect effect : system.effects().list()) {
            if (effect.def().id().equals(cooldown().id())) {
                count++;
            }
        }
        return count;
    }

    private static void allOff() {
        AbilitySystemCheats.ignoreCooldowns = false;
        AbilitySystemCheats.ignoreCosts = false;
        AbilitySystemCheats.globalAbilityScale = 1f;
    }

    // ---- ignoring cooldowns and costs ----

    /**
     * Ignoring cooldowns, an ability cooling down starts, and its commit still starts a cooldown: Unreal's
     * {@code CanActivateAbility} and {@code CommitCheck} skip the check while {@code CommitExecute} applies the cooldown
     * all the same; committing the cooldown alone ({@code CommitAbilityCooldown}) goes through starting none, and Check
     * Ability Cooldown ({@code K2_CheckAbilityCooldown}) says yes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ignoringCooldownsAnAbilityCoolingDownStartsAndItsCommitStillStartsOne(GameTestHelper helper) {
        try {
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(paid(), 1);
            assertTrue(helper, "it starts", system.tryActivateAbility(handle));
            AbilityActivation run = system.activation(handle);
            assertTrue(helper, "and commits", system.commitAbility(run));
            run.end(false);
            assertEq(helper, "cooling down: refused", "on cooldown", system.whyNotActivate(handle));

            AbilitySystemCheats.ignoreCooldowns = true;
            assertTrue(helper, "⭐ ignoring cooldowns: it starts", system.tryActivateAbility(handle));
            AbilityActivation again = system.activation(handle);
            int before = cooldowns(system);
            assertTrue(helper, "⭐ its commit goes through", system.commitAbility(again));
            assertEq(
                    helper,
                    "⭐ and still starts a cooldown, as Unreal's CommitExecute does",
                    before + 1,
                    cooldowns(system));
            assertTrue(
                    helper, "⭐ committing the cooldown alone goes through", again.commitAbilityCooldown(false, false));
            assertEq(helper, "⭐ starting none", before + 1, cooldowns(system));
            assertTrue(
                    helper,
                    "⭐ and Check Ability Cooldown says it may, of the run and of the grant",
                    again.checkAbilityCooldown() && system.checkAbilityCooldown(handle));
            again.end(false);
        } finally {
            allOff();
        }
        helper.succeed();
    }

    /**
     * Ignoring costs, an ability the body cannot pay for starts, and its commit still pays: the same places as for the
     * cooldown, with {@code CommitAbilityCost} and {@code K2_CheckAbilityCost}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ignoringCostsAnAbilityTheBodyCannotPayForStartsAndItsCommitStillPays(GameTestHelper helper) {
        try {
            AbilitySystemComponent system = body();
            system.attributes().setBase(AttributeSets.STAMINA, 5f);
            int handle = system.grantAbility(paid(), 1);
            assertEq(
                    helper,
                    "five stamina for a cost of ten: refused",
                    "cannot afford the cost",
                    system.whyNotActivate(handle));

            AbilitySystemCheats.ignoreCosts = true;
            assertTrue(helper, "⭐ ignoring costs: it starts", system.tryActivateAbility(handle));
            AbilityActivation run = system.activation(handle);
            assertTrue(helper, "⭐ its commit goes through", system.commitAbility(run));
            float afterCommit = system.attribute(AttributeSets.STAMINA);
            assertTrue(helper, "⭐ and still pays, as Unreal's CommitExecute does: " + afterCommit, afterCommit < 5f);
            assertTrue(helper, "⭐ committing the cost alone goes through", run.commitAbilityCost(false));
            assertEq(helper, "⭐ paying nothing", afterCommit, system.attribute(AttributeSets.STAMINA), EPS);
            assertTrue(
                    helper,
                    "⭐ and Check Ability Cost says it may, of the run and of the grant",
                    run.checkAbilityCost() && system.checkAbilityCost(handle));
            run.end(false);
        } finally {
            allOff();
        }
        helper.succeed();
    }

    // ---- the global ability scale ----

    /**
     * The global ability scale shortens a wait and speeds up a montage as the task is made, in Unreal's
     * {@code WaitDelay} and {@code PlayMontageAndWait} factories: one made before the scale changed keeps its own; a
     * scale of 0 divides nothing; Play Anim And Wait reads none of it, as Unreal's does not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theGlobalAbilityScaleShortensWaitsAndSpeedsUpMontagesAsTheyAreMade(GameTestHelper helper) {
        try {
            AbilitySystemComponent system = animated();
            AbilityActivation run = start(system, idle("cheats_scaled", AbilitySettings.NONE));
            List<String> heard = new ArrayList<>();
            AbilitySystemCheats.globalAbilityScale = 2f;
            WaitDelayTask fast = WaitDelayTask.waitDelay(run, 1f);
            fast.onFinish.add(nothing -> heard.add("fast"));
            AbilitySystemCheats.globalAbilityScale = 4f;
            WaitDelayTask madeAt4 = WaitDelayTask.waitDelay(run, 1f);
            madeAt4.onFinish.add(nothing -> heard.add("made at four"));
            AbilitySystemCheats.globalAbilityScale = 0f;
            WaitDelayTask atZero = WaitDelayTask.waitDelay(run, 1f);
            atZero.onFinish.add(nothing -> heard.add("at zero"));
            AbilitySystemCheats.globalAbilityScale = 1f;
            run.beginTask(fast);
            run.beginTask(madeAt4);
            run.beginTask(atZero);
            tick(run, 0.3f);
            assertEq(helper, "⭐ a quarter of a second for one made at four", List.of("made at four"), heard);
            tick(run, 0.3f);
            assertEq(
                    helper,
                    "⭐ half a second for one made at two — the scale it was made under, not the one now",
                    List.of("made at four", "fast"),
                    heard);
            tick(run, 0.5f);
            assertEq(
                    helper,
                    "⭐ and a whole second at zero, which divides nothing",
                    List.of("made at four", "fast", "at zero"),
                    heard);

            AbilitySystemCheats.globalAbilityScale = 2f;
            PlayMontageAndWaitTask montage = PlayMontageAndWaitTask.playMontageAndWait(
                    run,
                    "",
                    MONTAGE,
                    1f,
                    "",
                    true,
                    0f,
                    false,
                    system.owner(),
                    true,
                    0,
                    MoveMixMode.OVERRIDE_ALL,
                    RootMotionTurn.MOVER_SETTING);
            run.beginTask(montage);
            MontageInstance played = run.currentMontagePlay();
            assertEq(helper, "⭐ Play Montage And Wait sped up", 2f, played == null ? 0f : played.playRate(), EPS);
            run.beginTask(PlayAnimAndWaitTask.playAnimAndWait(
                    run, "", SWING, MontageSlotTrack.DEFAULT_SLOT, 0f, 0f, 1f, 0f, true, 1f));
            MontageInstance anim = run.currentMontagePlay();
            assertEq(helper, "⭐ Play Anim And Wait not, as Unreal's", 1f, anim == null ? 0f : anim.playRate(), EPS);
            run.end(false);
        } finally {
            allOff();
        }
        helper.succeed();
    }

    /** A body with an animation blueprint, over a library with {@link #MONTAGE} in it. */
    private static AbilitySystemComponent animated() {
        ESAssets library = clipLibrary(
                ref -> SWING.equals(ref) ? SWING_CLIP : null,
                ref -> null,
                ref -> MONTAGE.equals(ref) ? MONTAGE_ASSET : null);
        AbilitySystemComponent system = ESGameTestHelpers.withStamina(new AbilitySystemComponent());
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(library).editor(true).adopt(root);
        return system;
    }

    private static AbilityActivation start(AbilitySystemComponent system, AbilityDef ability) {
        int handle = system.grantAbility(ability, 1);
        if (!system.tryActivateAbility(handle)) {
            throw new IllegalStateException(ability.id() + " did not start");
        }
        return system.activation(handle);
    }

    private static void tick(AbilityActivation run, float seconds) {
        for (float done = 0f; done < seconds - EPS; done += 0.05f) {
            run.timers().tick(0.05f);
        }
    }

    // ---- the commands ----

    /** Runs {@code /es <command>} as the server's own console does, keeping what it said. */
    private static List<String> es(GameTestHelper helper, String command) {
        List<String> said = new ArrayList<>();
        CommandSource listener = new CommandSource() {
            @Override
            public void sendSystemMessage(Component component) {
                said.add(component.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        var server = helper.getLevel().getServer();
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack().withSource(listener).withLevel(helper.getLevel()),
                        "es " + command);
        return said;
    }

    private static boolean anyHolds(List<String> said, String text) {
        for (String line : said) {
            if (line.contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** An ability system on {@code entity}, in a prefab of its own. */
    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity) {
        PrefabInstance instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("cheats_body");
            root.addComponent(ESGameTestHelpers.withStamina(new AbilitySystemComponent()));
            return root;
        });
        return instance == null ? null : instance.root().getComponent(AbilitySystemComponent.class);
    }

    /**
     * {@code /es ability} grants, activates, cancels and lists, as Unreal's cheat manager extension's
     * {@code AbilityGrant}, {@code AbilityActivate}, {@code AbilityCancel} and {@code AbilityListGranted}: a name found
     * by the text it holds; not granted twice; activated by name, by a tag it carries, and granted for one run when it
     * was not granted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esAbilityGrantsActivatesCancelsAndLists(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        AbilityDef idle = idle("cheatcmd_idle", AbilitySettings.NONE);
        AbilityDef tagged = idle(
                "cheatcmd_tagged",
                AbilitySettings.of(GameplayTagContainer.parse("test.cheats.tagged"), null, null, null, null, "", ""));
        AbilityDef once = idle("cheatcmd_once", AbilitySettings.NONE);
        AbilityDef picky = idle(
                "cheatcmd_picky",
                AbilitySettings.of(
                        GameplayTagContainer.parse("test.cheats.picky"),
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse("test.cheats.ready"), GameplayTagContainer.EMPTY, null),
                        null,
                        null,
                        null,
                        "",
                        ""));
        String who = pig.getStringUUID();

        List<String> said = es(helper, "ability grant " + who + " cheatcmd_idle");
        assertTrue(
                helper,
                "⭐ granted, found by the text its name holds: " + said,
                system.abilityNamed(idle.id()) != null && anyHolds(said, "granted '" + idle.id() + "'"));
        said = es(helper, "ability grant " + who + " cheatcmd_idle");
        assertTrue(
                helper,
                "⭐ not twice: " + said,
                anyHolds(said, "already granted") && system.abilities().size() == 1);
        said = es(helper, "ability list " + who);
        assertTrue(helper, "listed, not running: " + said, anyHolds(said, idle.id()) && !anyHolds(said, "**ACTIVE**"));

        said = es(helper, "ability activate " + who + " cheatcmd_idle");
        assertTrue(
                helper,
                "⭐ activated by name: " + said,
                system.abilityNamed(idle.id()).isActive());
        assertTrue(helper, "and listed running", anyHolds(es(helper, "ability list " + who), "**ACTIVE**"));
        said = es(helper, "ability cancel " + who + " cheatcmd_idle");
        assertTrue(
                helper,
                "⭐ cancelled: " + said,
                !system.abilityNamed(idle.id()).isActive() && anyHolds(said, "cancelled '" + idle.id() + "'"));

        system.grantAbility(tagged, 1);
        said = es(helper, "ability activate " + who + " test.cheats.tagged");
        assertTrue(
                helper,
                "⭐ activated by a tag it carries: " + said,
                system.abilityNamed(tagged.id()).isActive() && anyHolds(said, "started one of " + tagged.id()));

        system.grantAbility(picky, 1);
        said = es(helper, "ability activate " + who + " test.cheats.picky");
        assertTrue(
                helper,
                "⭐ a tag whose ability's requirements do not hold: listed, said so, and not started, as "
                        + "Unreal's TryActivateAbilitiesByTag: " + said,
                !system.abilityNamed(picky.id()).isActive()
                        && anyHolds(said, "was to start one of " + picky.id())
                        && anyHolds(said, "requirements are not met"));

        said = es(helper, "ability activate " + who + " cheatcmd_once");
        assertTrue(
                helper,
                "⭐ not granted: granted for the one run, and started: " + said,
                anyHolds(said, "granted, then started '" + once.id() + "'")
                        && system.abilityNamed(once.id()) != null
                        && system.abilityNamed(once.id()).isActive());

        said = es(helper, "ability grant " + who + " nothing_named_like_this");
        assertTrue(helper, "a name nothing holds: said so", anyHolds(said, "could not find a gameplay ability"));
        Entity bare = pig(helper, new BlockPos(3, 2, 3));
        said = es(helper, "ability list " + bare.getStringUUID());
        assertTrue(helper, "a body with no ability system: said so — " + said, anyHolds(said, "has no ability system"));
        bare.discard();
        pig.discard();
        helper.succeed();
    }

    /**
     * {@code /es effect} applies, lists and removes, as Unreal's {@code EffectApply}, {@code EffectListActive} and
     * {@code EffectRemove}: applied from the body itself, at a level; listed with its handle and stacks; removed by its
     * handle, or by the text its name holds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esEffectAppliesListsAndRemoves(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        EffectDef stain = stain();
        String who = pig.getStringUUID();

        List<String> said = es(helper, "effect apply " + who + " cheats_stain 3");
        ActiveEffect applied = system.effectNamed(stain.id());
        assertTrue(helper, "⭐ applied: " + said, applied != null && anyHolds(said, "applied '" + stain.id() + "'"));
        assertEq(helper, "⭐ at the level it was told", 3, applied.spec().level());
        assertTrue(helper, "⭐ from the body itself", applied.spec().context().instigatorId() == pig.getId());
        said = es(helper, "effect list " + who);
        assertTrue(
                helper,
                "⭐ listed with its handle and stacks: " + said,
                anyHolds(said, "[" + applied.handle() + "] " + stain.id() + ": Active (Stack: 1)"));
        said = es(helper, "effect remove " + who + " " + applied.handle());
        assertTrue(helper, "⭐ removed by its handle: " + said, system.effectNamed(stain.id()) == null);

        es(helper, "effect apply " + who + " cheats_stain");
        assertEq(
                helper,
                "a level left out is 1",
                1,
                system.effectNamed(stain.id()).spec().level());
        es(helper, "effect apply " + who + " cheats_stain");
        said = es(helper, "effect remove " + who + " stain");
        assertTrue(helper, "⭐ and by the text its name holds: " + said, system.effectNamed(stain.id()) == null);
        assertEq(helper, "⭐ every match, each said — the list taken off as it is walked: " + said, 2, (int)
                said.stream().filter(line -> line.startsWith("removed [")).count());
        said = es(helper, "effect remove " + who + " stain");
        assertTrue(helper, "nothing left to remove: said so", anyHolds(said, "found no active gameplay effect"));
        pig.discard();
        helper.succeed();
    }

    /** The same on a body with no ability system, whose lasting effects are kept beside it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esEffectWorksOnABodyWithNoAbilitySystem(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        assertTrue(helper, "it has none", AbilitySystems.of(pig) == null);
        String who = pig.getStringUUID();

        List<String> said = es(helper, "effect list " + who);
        assertTrue(helper, "nothing on it yet: " + said, !anyHolds(said, "Active (Stack"));
        said = es(helper, "effect apply " + who + " \"es:stun\" 2");
        PlainBodyTarget kept = PlainBodyEffects.of(pig);
        assertTrue(helper, "⭐ applied: " + said, kept != null && kept.active().size() == 1);
        ActiveEffect stun = kept.active().getFirst();
        assertTrue(
                helper,
                "⭐ and said, with its handle: " + said,
                anyHolds(said, "applied 'es:stun'") && anyHolds(said, "[" + stun.handle() + "]"));
        assertEq(helper, "⭐ at the level it was told", 2, stun.spec().level());
        assertTrue(helper, "⭐ it does what it does", PlainBodyEffects.hasTag(pig, EsGameplayTags.STATE_CC_STUNNED));
        said = es(helper, "effect list " + who);
        assertTrue(helper, "⭐ listed: " + said, anyHolds(said, "[" + stun.handle() + "] ") && anyHolds(said, "stun"));
        said = es(helper, "effect remove " + who + " " + stun.handle());
        assertTrue(
                helper,
                "⭐ removed by its handle: " + said,
                !PlainBodyEffects.hasTag(pig, EsGameplayTags.STATE_CC_STUNNED));

        es(helper, "effect apply " + who + " \"es:stun\"");
        es(helper, "effect apply " + who + " \"es:root\"");
        es(helper, "effect remove " + who + " stun");
        assertTrue(
                helper,
                "⭐ and by the text its name holds, that one alone",
                !PlainBodyEffects.hasTag(pig, EsGameplayTags.STATE_CC_STUNNED)
                        && PlainBodyEffects.hasTag(pig, EsGameplayTags.STATE_CC_ROOTED));
        pig.discard();
        helper.succeed();
    }

    /** Whole, on such a body: the effects it brings with it, and what it takes from the numbers of the one giving it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esEffectAppliesAllOfAnEffectToABodyWithNoAbilitySystem(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = (Pig) pig(helper, new BlockPos(1, 2, 1));
        GameplayTag brought = GameplayTag.of("test.cheats.brought");
        EffectDef extra = GameplayEffects.register(EffectDef.builder("estest:cheatcmd_brought")
                .lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(brought)))
                .build());
        GameplayEffects.register(EffectDef.builder("estest:cheatcmd_brings")
                .component(new EffectComponents.AdditionalEffects(List.of(extra.id()), List.of()))
                .build());
        GameplayEffects.register(EffectDef.builder("estest:cheatcmd_doubles")
                .lasting(30f)
                .modifier(EffectModifier.of(
                        AttributeSets.MAX_HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                1f,
                                AttributeCapture.of(AttributeSets.MAX_HEALTH, AttributeCapture.Side.SOURCE, true),
                                0f,
                                0f)))
                .build());
        String who = pig.getStringUUID();

        List<String> said = es(helper, "effect apply " + who + " cheatcmd_brings");
        assertTrue(helper, "an instant one is said to be: " + said, anyHolds(said, "executed (instant)"));
        assertTrue(helper, "⭐ the effect it brings is there", PlainBodyEffects.hasTag(pig, brought));

        float before = pig.getMaxHealth();
        es(helper, "effect apply " + who + " cheatcmd_doubles");
        assertEq(helper, "⭐ worked out from its own numbers", before * 2f, pig.getMaxHealth(), 1e-3f);
        pig.discard();
        helper.succeed();
    }

    /**
     * {@code /es ability activate} on a combo ability says it was not started and why — a combo starts from a press,
     * and with none it cancels itself at once — rather than "started"; granted or not, by name or by its tag. A plain
     * ability beside it still starts: the control.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esAbilityActivateRefusesAComboAbilitySayingWhy(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        AbilityDef combo = idle(
                "cheatcmd_combo",
                AbilitySettings.of(GameplayTagContainer.parse("test.cheats.combo"), null, null, null, null, "", "")
                        .withComboGraph("estest:cheatcmd_combo_graph"));
        idle("cheatcmd_plain", AbilitySettings.NONE);
        String who = pig.getStringUUID();

        List<String> said = es(helper, "ability activate " + who + " cheatcmd_combo");
        assertTrue(
                helper,
                "⭐ not granted: refused, saying it starts from a press — " + said,
                anyHolds(said, "is a combo ability") && !anyHolds(said, "started '"));
        assertTrue(helper, "and not granted on the way", system.abilityNamed(combo.id()) == null);

        system.grantAbility(combo, 1);
        said = es(helper, "ability activate " + who + " cheatcmd_combo");
        assertTrue(
                helper,
                "⭐ granted: refused the same — " + said,
                anyHolds(said, "is a combo ability") && !anyHolds(said, "started '"));
        said = es(helper, "ability activate " + who + " test.cheats.combo");
        assertTrue(helper, "⭐ by its tag: refused the same — " + said, anyHolds(said, "matched only combo abilities"));

        said = es(helper, "ability activate " + who + " cheatcmd_plain");
        assertTrue(helper, "a plain ability still starts: " + said, anyHolds(said, "started '"));
        pig.discard();
        helper.succeed();
    }

    /**
     * {@code /es collision tracetag} takes a tag with a namespace, as the targeting log tells you to type it — a
     * single word stopped at the colon — and without one turns drawing off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void esCollisionTracetagTakesANamespacedTag(GameTestHelper helper) {
        String was = CollisionDebug.traceTag();
        try {
            List<String> said = es(helper, "collision tracetag " + Targeting.TRACE_TAG);
            assertEq(helper, "⭐ the whole tag taken: " + said, Targeting.TRACE_TAG, CollisionDebug.traceTag());
            es(helper, "collision tracetag");
            assertEq(helper, "and none without one", "", CollisionDebug.traceTag());
        } finally {
            CollisionDebug.setTraceTag(was);
        }
        helper.succeed();
    }

    /**
     * {@code /es ability ignorecooldowns|ignorecosts|globalscale} set the switches, and say them, as Unreal's
     * {@code AbilitySystem.IgnoreCooldowns}, {@code IgnoreCosts} and {@code GlobalAbilityScale}; and what a client is sent
     * of them carries all three, and is taken as it is — a scale that is not a number as none.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSwitchesAreSetSaidAndSentWhole(GameTestHelper helper) {
        try {
            List<String> said = es(helper, "ability ignorecooldowns true");
            assertTrue(
                    helper,
                    "⭐ ignoring cooldowns: " + said,
                    AbilitySystemCheats.ignoreCooldowns && anyHolds(said, "ignore cooldowns true"));
            es(helper, "ability ignorecosts true");
            assertTrue(helper, "⭐ ignoring costs", AbilitySystemCheats.ignoreCosts);
            es(helper, "ability globalscale 2.5");
            assertEq(helper, "⭐ the scale", 2.5f, AbilitySystemCheats.globalAbilityScale, EPS);
            es(helper, "ability ignorecooldowns false");
            assertTrue(helper, "and switched off again", !AbilitySystemCheats.ignoreCooldowns);
            said = es(helper, "ability ignorecosts");
            assertTrue(
                    helper,
                    "asked, it says each as it stands: " + said,
                    anyHolds(said, "ignore cooldowns false")
                            && anyHolds(said, "ignore costs true")
                            && anyHolds(said, "global ability scale 2.5"));

            AbilityCheatsNetwork.CheatsPayload sent = AbilityCheatsNetwork.current();
            RegistryFriendlyByteBuf wire = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            AbilityCheatsNetwork.CheatsPayload.STREAM_CODEC.encode(wire, sent);
            AbilityCheatsNetwork.CheatsPayload arrived = AbilityCheatsNetwork.CheatsPayload.STREAM_CODEC.decode(wire);
            assertEq(helper, "⭐ what a client is sent: all three, as they stand", sent, arrived);
            assertTrue(
                    helper,
                    "as they stand",
                    !arrived.ignoreCooldowns()
                            && arrived.ignoreCosts()
                            && Math.abs(arrived.globalAbilityScale() - 2.5f) < EPS);
            allOff();
            AbilityCheatsNetwork.apply(arrived);
            assertTrue(
                    helper,
                    "⭐ and taken as it is",
                    !AbilitySystemCheats.ignoreCooldowns
                            && AbilitySystemCheats.ignoreCosts
                            && Math.abs(AbilitySystemCheats.globalAbilityScale - 2.5f) < EPS);
            AbilityCheatsNetwork.apply(new AbilityCheatsNetwork.CheatsPayload(true, false, Float.NaN));
            assertEq(helper, "a scale that is not a number is none", 1f, AbilitySystemCheats.globalAbilityScale, EPS);

            AbilityCheatsNetwork.forgetServer();
            assertTrue(
                    helper,
                    "⭐ leaving that server, what it said goes — they never follow a player into their own " + "world",
                    !AbilitySystemCheats.ignoreCooldowns
                            && !AbilitySystemCheats.ignoreCosts
                            && AbilitySystemCheats.globalAbilityScale == 1f);
            AbilitySystemCheats.ignoreCosts = true;
            AbilityCheatsNetwork.forgetServer();
            assertTrue(
                    helper,
                    "⭐ while a world this process hosted, told nothing, keeps its own as it is left",
                    AbilitySystemCheats.ignoreCosts);
        } finally {
            AbilityCheatsNetwork.forgetServer();
            allOff();
        }
        helper.succeed();
    }
}
