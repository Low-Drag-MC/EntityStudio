package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The debugger's ability-system reading</b> — {@link AbilitySystemReading} and {@link AbilityDebugSnapshot}.
 *
 * <p>⚠️⚠️ <b>A GameTest and not a unit test, because the whole point is what only the server has.</b>
 * The three things the debugger exists to show — the terms in an aggregator, an effect's clock, a
 * tag in the local layer — are exactly the three a client is never told, so a test that could run
 * without a world would be testing the half that was never the problem.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityDebugGameTest {

    private static final float EPS = 1e-4f;
    private static final String BUFF_REF = "estest:debug_buff";
    private static final String POISON_REF = "estest:debug_poison";
    private static final String BURNING = "state.burning";

    /** A lasting buff: +5 max health, and a tag, so the reading has something in every panel. */
    private static EffectDef buff() {
        return EffectDef.builder(BUFF_REF)
                .lasting(30f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .build();
    }

    private static AbilitySystemComponent body(GameTestHelper helper, BlockPos at) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, at));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    // ---- what only the server has ------------------------------------------------------------

    /**
     * ⭐ <b>The headline.</b> An attribute whose current is not its base, with the term that made it
     * so, naming the effect it came from — the question "why is this number 25" answered end to end.
     *
     * <p>⚠️ None of this crosses the wire on its own: the aggregator is not replicated at all, so on
     * a client {@code current} equals {@code base} for every attribute in the game.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingExplainsWhyANumberIsWhatItIs(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Attribute maxHealth = attribute(snapshot, AttributeSets.MAX_HEALTH);

        assertTrue(helper, "max health is there", maxHealth != null);
        assertEq(helper, "its base did not move", 20f, maxHealth.base(), EPS);
        assertEq(helper, "but its current did", 25f, maxHealth.current(), EPS);
        assertTrue(helper, "and the reading says it is modified", maxHealth.isModified());
        assertEq(helper, "by exactly one term", 1, maxHealth.modifiers().size());

        AbilityDebugSnapshot.Modifier term = maxHealth.modifiers().getFirst();
        assertEq(helper, "which adds five", 5f, term.magnitude(), EPS);
        assertEq(helper, "additively", ModOp.ADD_BASE, term.op());

        AbilityDebugSnapshot.Effect from = snapshot.effectOf(term);
        assertTrue(helper, "and names the effect that added it", from != null);
        assertEq(helper, "which is the buff", BUFF_REF, from.id());
        helper.succeed();
    }

    /**
     * ⚠️ The effect's clock, which is the other half of "what is happening to this body" and is also
     * not replicated — a client's effect list is empty, always.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingCarriesTheEffectsClock(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        assertEq(helper, "one effect", 1, snapshot.effects().size());
        AbilityDebugSnapshot.Effect effect = snapshot.effects().getFirst();
        assertEq(helper, "named", BUFF_REF, effect.id());
        assertEq(helper, "lasting thirty seconds", 30f, effect.duration(), EPS);
        assertTrue(helper, "with its clock running", effect.remaining() > 0f && effect.remaining() <= 30f);
        assertEq(helper, "one stack", 1, effect.stacks());
        assertTrue(helper, "and awake", !effect.inhibited());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The marker that keeps the panel honest.</b> An effect grants into the <b>local</b> tag
     * layer, which is not replicated — so this is a tag the body really has and no client has ever
     * heard of. A debugger that showed it without saying so would be claiming the client knew.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagAnEffectGrantedIsMarkedAsOneNoClientWasTold(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Tag burning = null;
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            if (tag.name().equals(BURNING)) {
                burning = tag;
            }
        }
        assertTrue(helper, "the tag the effect granted is in the reading", burning != null);
        assertTrue(helper, "marked as one the client was not told about", !burning.replicated());
        helper.succeed();
    }

    /** And the other layer is marked the other way, or the marker means nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedTagIsMarkedAsOneTheClientHas(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.addReplicatedTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.stunned"), 1);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Tag stunned = null;
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            if (tag.name().equals("state.stunned")) {
                stunned = tag;
            }
        }
        assertTrue(helper, "the tag is there", stunned != null);
        assertTrue(helper, "and marked as replicated", stunned.replicated());
        helper.succeed();
    }

    /**
     * ⚠️ A meta attribute is marked, because a non-zero one <b>between</b> executions is a bug and
     * the panel is where it would be seen.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void metaAndReplicationAreBothOnTheReading(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Attribute damage = attribute(snapshot, AttributeSets.DAMAGE);
        AbilityDebugSnapshot.Attribute health = attribute(snapshot, AttributeSets.HEALTH);

        assertTrue(helper, "the meta attribute is in the reading", damage != null);
        assertTrue(helper, "marked meta", damage.meta());
        assertTrue(helper, "and never replicated", !damage.replicated());
        assertTrue(helper, "health is not meta", !health.meta());
        assertTrue(helper, "and is replicated", health.replicated());
        helper.succeed();
    }

    /**
     * ⭐ <b>A reading is of the component it addresses</b>: the ability system's reading comes off the
     * ability system and nothing else on the body — the blueprint beside it on the same object gets no
     * ability reading, however ability-shaped its body is. The old debugger read "the body's ability
     * system", and a second one could never be shown.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityReadingIsOfTheAbilitySystemItAddresses(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);
        PoseSourceComponent neighbour = system.owner().getComponent(PoseSourceComponent.class);
        assertTrue(helper, "the blueprint is on the same object", neighbour != null);

        ComponentAddress address = ComponentAddress.of(system);
        assertTrue(helper, "the system has an address", address != null);
        assertTrue(helper, "which names it back", address.resolve(helper.getLevel()) == system);
        ComponentReport readings = ComponentReadings.collect(address, system);
        assertTrue(helper, "found", readings.found());
        AbilityDebugSnapshot snapshot = readings.get(AbilitySystemReading.INSTANCE);
        assertTrue(
                helper,
                "its reading is there, with the effect on it",
                snapshot != null && snapshot.effects().size() == 1);

        ComponentAddress beside = ComponentAddress.of(neighbour);
        ComponentReport other = ComponentReadings.collect(beside, neighbour);
        assertTrue(
                helper,
                "the blueprint's readings have no ability system in them: "
                        + other.readings().keySet(),
                other.get(AbilitySystemReading.INSTANCE) == null);
        helper.succeed();
    }

    // ---- what Unreal's showdebug abilitysystem says (doc 33 §38e) ----------------------------

    private static final String BLOCKED = "ability.test.debug_blocked";
    private static final String COOLING = "state.test.debug_cooling";

    /**
     * An ability that waits two seconds as it runs, binds to nothing else and, while it runs, keeps anything tagged
     * {@link #BLOCKED} from starting.
     */
    private static AbilityDef waiting() {
        return GameplayAbilities.define(
                "estest:debug_waiting",
                AbilitySettings.of(null, null, null, null, GameplayTagContainer.parse(BLOCKED), "", ""),
                () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {
                        run.beginTask(WaitDelayTask.waitDelay(run, 2f));
                    }
                });
    }

    /** One whose cooldown is whatever grants {@link #COOLING}. */
    private static AbilityDef resting() {
        return GameplayAbilities.define("estest:debug_resting", () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.end(false);
            }

            @Override
            public GameplayTagContainer getCooldownTags(AbilityActivation instance) {
                return GameplayTagContainer.parse(COOLING);
            }
        });
    }

    /**
     * ⭐⭐ <b>What an ability is doing</b>, as Unreal's {@code showdebug abilitysystem} says it
     * ({@code AbilitySystemComponent.cpp:2987-3062}): pressed on its input it runs — once, its input held, and the run
     * says what it waits on, its task describing itself; another says its cooldown, and its input is blocked; and while
     * the first runs, what it blocks is counted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSaysWhatEachAbilityIsDoing(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.grantAbility(waiting(), 2, 3);
        system.grantAbility(resting(), 1, 4);
        system.applyEffectToSelf(EffectDef.builder("estest:debug_cooldown")
                .lasting(3f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(COOLING)))
                .build());
        system.blockAbilityByInputId(4);
        system.abilityLocalInputPressed(3);

        // half a second in, so what is left of the delay and the cooldown is not what they began at
        helper.runAfterDelay(10, () -> {
            AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
            AbilityDebugSnapshot.Ability running = ability(snapshot, "estest:debug_waiting");
            assertTrue(helper, "the pressed one is there", running != null);
            assertEq(helper, "⭐ one run of it going", 1, running.activeCount());
            assertEq(helper, "at its level", 2, running.level());
            assertEq(helper, "on input three", 3, running.inputId());
            assertTrue(helper, "⭐ held", running.inputPressed());
            assertEq(helper, "one run", 1, running.runs().size());
            assertEq(
                    helper,
                    "the server's",
                    "AUTHORITY",
                    running.runs().getFirst().mode());
            List<String> tasks = running.runs().getFirst().tasks();
            assertEq(helper, "one task", 1, tasks.size());
            String prefix = "WaitDelay. Time: 2.00. TimeLeft: ";
            assertTrue(
                    helper,
                    "⭐⭐ waiting on its delay: " + tasks,
                    tasks.getFirst().startsWith(prefix));
            float left = Float.parseFloat(tasks.getFirst().substring(prefix.length()));
            assertTrue(
                    helper,
                    "⭐⭐ which says how long it has left, half a second gone: " + left,
                    left > 1.35f && left < 1.65f);

            AbilityDebugSnapshot.Ability resting = ability(snapshot, "estest:debug_resting");
            assertTrue(helper, "the other is there", resting != null);
            assertTrue(helper, "not running", !resting.active());
            assertTrue(
                    helper,
                    "⭐ its cooldown's time left, half a second gone: " + resting.cooldownRemaining(),
                    resting.cooldownRemaining() > 2.35f && resting.cooldownRemaining() < 2.65f);
            assertEq(helper, "⭐ and how long it is", 3f, resting.cooldownDuration(), EPS);
            assertTrue(helper, "⭐ its input blocked", resting.inputBlocked());
            assertTrue(helper, "not held", !resting.inputPressed());

            assertEq(
                    helper,
                    "⭐ what the running one blocks, counted, by an ability",
                    List.of(new AbilityDebugSnapshot.BlockedTag(BLOCKED, 1, false)),
                    snapshot.blockedAbilityTags());
            helper.succeed();
        });
    }

    /**
     * ⭐⭐ <b>What an effect is doing</b>, as Unreal lists it under each ({@code AbilitySystemComponent.cpp:2917-2941}): its
     * level, what it grants and what each of its modifiers is worth at that level — and what it keeps from starting,
     * counted, as an effect's; and the ability it granted names it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSaysWhatEachEffectIsDoing(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        GameplayAbilities.define("estest:debug_granted", () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}
        });
        com.lowdragmc.entitystudio.core.clip.ClipCurve byLevel = new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                "level", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR, new float[] {1f, 3f}, new float[] {
                    1f, 3f
                });
        EffectDef frenzy = EffectDef.builder("estest:debug_frenzy")
                .lasting(10f)
                .modifier(EffectModifier.of(
                        AttributeSets.MAX_HEALTH,
                        ModOp.ADD_BASE,
                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.scalable(2f, byLevel)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .component(new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse(BLOCKED)))
                .component(new EffectComponents.GrantAbilities(List.of(new EffectComponents.GrantAbilities.AbilityGrant(
                        "estest:debug_granted",
                        null,
                        -1,
                        EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY))))
                .build();
        int handle = system.applyEffect(system.makeOutgoingSpec(frenzy, 3, null), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Effect effect = snapshot.effectOf(handle);
        assertTrue(helper, "the effect is there", effect != null);
        assertEq(helper, "⭐ at level three", 3, effect.level());
        assertEq(helper, "⭐ granting its tag", List.of(BURNING), effect.grantedTags());
        assertEq(
                helper,
                "⭐ its modifier worth two times three",
                List.of(new AbilityDebugSnapshot.EffectMod(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 6f)),
                effect.mods());
        assertEq(
                helper,
                "⭐ what it blocks, counted, by an effect",
                List.of(new AbilityDebugSnapshot.BlockedTag(BLOCKED, 1, true)),
                snapshot.blockedAbilityTags());
        AbilityDebugSnapshot.Ability granted = ability(snapshot, "estest:debug_granted");
        assertTrue(helper, "the ability it granted is there", granted != null);
        assertEq(helper, "⭐ naming the effect that granted it", handle, granted.grantingEffect());
        assertEq(helper, "no input", -1, granted.inputId());
        helper.succeed();
    }

    /** ⭐ <b>The server's ability cheats</b>, as the reading was taken — off, and on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSaysWhichCheatsAreOn(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        assertTrue(helper, "none on", !AbilitySystemReading.of(system).cheats().anyOn());
        // set and put back inside this one call: nothing else runs between, and nothing else sees them
        AbilitySystemCheats.ignoreCosts = true;
        AbilitySystemCheats.globalAbilityScale = 0.5f;
        AbilityDebugSnapshot.Cheats on;
        try {
            on = AbilitySystemReading.of(system).cheats();
        } finally {
            AbilitySystemCheats.ignoreCosts = false;
            AbilitySystemCheats.globalAbilityScale = 1f;
        }
        assertEq(
                helper,
                "⭐ costs ignored and abilities at half",
                new AbilityDebugSnapshot.Cheats(false, true, 0.5f),
                on);
        helper.succeed();
    }

    private static AbilityDebugSnapshot.Ability ability(AbilityDebugSnapshot snapshot, String id) {
        for (AbilityDebugSnapshot.Ability ability : snapshot.abilities()) {
            if (ability.id().equals(id)) {
                return ability;
            }
        }
        return null;
    }

    // ---- the wire ----------------------------------------------------------------------------

    /**
     * ⚠️⚠️ <b>The codec is written by hand and nothing checks the field order at compile time.</b>
     * {@code StreamCodec.composite} stops at six fields; the attribute record has eight, the effect record twelve and
     * the ability record eleven, so all three are read and written by hand — and two fields in the wrong order decode
     * into a reading that is <i>plausible</i> rather than one that throws.
     *
     * <p>⚠️ So every pair of neighbours of one type is made to differ before the round trip — time is let pass, levels,
     * stacks and inputs are told apart — or a swap would come back equal to what went.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSurvivesTheWire(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(system.makeOutgoingSpec(buff(), 2, null), 0);
        system.applyEffect(
                system.makeOutgoingSpec(
                        EffectDef.builder("estest:debug_ticking")
                                .lasting(20f)
                                .every(1f, false)
                                .build(),
                        3,
                        null),
                0);
        system.addReplicatedTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.stunned"), 2);
        // every part of the reading with something in it: a run with a task, what it blocks, a cooldown, an input
        system.grantAbility(waiting(), 2, 3);
        system.grantAbility(resting(), 1, 4);
        system.applyEffectToSelf(
                EffectDef.builder("estest:debug_cooldown")
                        .lasting(3f)
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(COOLING)))
                        .build(),
                2);
        system.abilityLocalInputPressed(3);

        helper.runAfterDelay(5, () -> {
            AbilityDebugSnapshot sent;
            AbilitySystemCheats.ignoreCooldowns = true;
            try {
                sent = AbilitySystemReading.of(system);
            } finally {
                AbilitySystemCheats.ignoreCooldowns = false;
            }
            assertTrue(
                    helper,
                    "the reading has every part filled",
                    sent.cheats().anyOn()
                            && !sent.blockedAbilityTags().isEmpty()
                            && !sent.effects().getFirst().mods().isEmpty()
                            && !sent.effects().getFirst().grantedTags().isEmpty()
                            && sent.abilities().stream()
                                    .anyMatch(a -> !a.runs().isEmpty()
                                            && !a.runs().getFirst().tasks().isEmpty())
                            && sent.abilities().stream().anyMatch(a -> a.cooldownRemaining() > 0f));
            for (AbilityDebugSnapshot.Effect effect : sent.effects()) {
                assertTrue(
                        helper,
                        "time left and the length told apart: " + effect,
                        effect.remaining() != effect.duration());
                assertTrue(helper, "stacks and level told apart: " + effect, effect.stacks() != effect.level());
            }
            AbilityDebugSnapshot.Effect ticking = sent.effects().stream()
                    .filter(effect -> effect.id().equals("estest:debug_ticking"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(
                    helper,
                    "the period and the next tick told apart: " + ticking,
                    ticking.period() != ticking.untilNextTick());
            AbilityDebugSnapshot.Ability running = ability(sent, "estest:debug_waiting");
            assertTrue(
                    helper,
                    "level, runs and input told apart: " + running,
                    running.level() != running.activeCount()
                            && running.activeCount() != running.inputId()
                            && running.inputPressed() != running.inputBlocked());
            AbilityDebugSnapshot.Ability resting = ability(sent, "estest:debug_resting");
            assertTrue(
                    helper,
                    "the cooldown's time left and its length told apart: " + resting,
                    resting.cooldownRemaining() != resting.cooldownDuration());

            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            AbilityDebugSnapshot.STREAM_CODEC.encode(buffer, sent);
            AbilityDebugSnapshot back = AbilityDebugSnapshot.STREAM_CODEC.decode(buffer);

            assertEq(helper, "the whole reading came back", sent, back);
            assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
            helper.succeed();
        });
    }

    /**
     * ⭐ <b>A task that says too much, or nothing, costs its own line and nothing more</b>: cut short, or named — the
     * reading is still taken, and still crosses the wire.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskThatSaysTooMuchOrNothingCostsOnlyItsLine(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        AbilityDef chatty = GameplayAbilities.define("estest:debug_chatty", () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.beginTask(new com.lowdragmc.entitystudio.runtime.ability.AbilityTask() {
                    @Override
                    public void cancel() {}

                    @Override
                    public String debugString() {
                        return "x".repeat(40000);
                    }
                });
                run.beginTask(new com.lowdragmc.entitystudio.runtime.ability.AbilityTask() {
                    @Override
                    public void cancel() {}

                    @Override
                    public String debugString() {
                        return null;
                    }
                });
            }
        });
        int handle = system.grantAbility(chatty, 1);
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        List<String> tasks =
                ability(snapshot, "estest:debug_chatty").runs().getFirst().tasks();
        assertEq(helper, "two tasks", 2, tasks.size());
        assertEq(
                helper,
                "⭐ the long one cut short",
                AbilityDebugSnapshot.TASK_TEXT_CAP,
                tasks.get(0).length());
        assertTrue(
                helper, "⭐ the silent one named: " + tasks.get(1), tasks.get(1).endsWith("(says nothing)"));
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        AbilityDebugSnapshot.STREAM_CODEC.encode(buffer, snapshot);
        assertEq(
                helper, "and the reading crosses the wire", snapshot, AbilityDebugSnapshot.STREAM_CODEC.decode(buffer));
        helper.succeed();
    }

    private static AbilityDebugSnapshot.Attribute attribute(AbilityDebugSnapshot snapshot, String id) {
        for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
            if (attribute.id().equals(id)) {
                return attribute;
            }
        }
        return null;
    }
}
