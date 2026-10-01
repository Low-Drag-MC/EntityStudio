package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>An ability written in Java is the same ability</b> — doc 33 §20.
 *
 * <h2>⚠️ What this file has to prove, and what it must not settle for</h2>
 *
 * <p>Not "Java code ran". That would pass for a second, parallel ability system bolted on beside the
 * real one. What matters is that a Java ability goes through <b>the same machinery in the same
 * order</b>: it is granted by reference like any other, its cost and cooldown and tag gates are
 * checked before it is entered, it is refused while it is already running, its {@code On End} runs
 * however it ended, and cancelling it sweeps up what it was waiting on.
 *
 * <p>⇒ Every test below asserts a <i>gate</i>, not an effect. The one that asserts the ability ran
 * at all is the first one.
 */
@GameTestHolder(EntityStudio.MODID)
public class JavaAbilityGameTest {

    private static final float EPS = 1e-4f;
    private static final String PLAIN = "estest:java_swing";
    private static final String COSTLY = "estest:java_costly";
    private static final String GATED = "estest:java_gated";
    private static final String WAITING = "estest:java_waiting";
    private static final String LISTENING = "estest:java_listening";
    /** Two that hold the SAME owned tag — see {@link #endingOneAbilityDoesNotTakeAnothersOwnedTag}. */
    private static final String HOLDER_A = "estest:java_holder_a";
    private static final String HOLDER_B = "estest:java_holder_b";
    private static final String HELD_TAG = "state.busy";
    /** One that throws out of its body, holding a tag while it does — see the wedging test. */
    private static final String EXPLODING = "estest:java_exploding";
    private static final String COST_REF = "estest:java_cost";
    private static final String BLOCKING_TAG = "state.stunned";
    /** Two under one asset tag that choose between themselves by a chain tag, and one under another. */
    private static final String OPENER = "estest:java_opener";
    private static final String FOLLOW_UP = "estest:java_follow_up";
    private static final String UNRELATED = "estest:java_unrelated";
    private static final String CHAIN_TAG = "state.chained";
    /** Started by an event — see {@link #anEventsTagsAreCheckedAgainstTheSourceAndTargetTags} and the three after it. */
    private static final String SIDED = "estest:java_sided";
    private static final String PICKY = "estest:java_picky";
    private static final String PICKY_STAYING = "estest:java_picky_staying";
    private static final String TOUCHY = "estest:java_touchy";
    private static final String PING = "event.java.ping";

    /**
     * How many times each kind of callback has run, so "it ended" has a reading.
     *
     * <p>⚠️ Static, and shared by every test here, which is only safe because <b>each of these runs
     * to completion inside one tick</b>: the fixture is built, the ability is activated and the
     * assertions are read without ever returning to the game loop. A test in this file that waited
     * for anything would have to stop sharing them.
     */
    private static final AtomicInteger ACTIVATIONS = new AtomicInteger();
    private static final AtomicInteger ENDS = new AtomicInteger();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();
    private static final AtomicInteger EVENTS = new AtomicInteger();
    /** How many times an ability was asked whether to respond to an event. */
    private static final AtomicInteger ASKED = new AtomicInteger();

    /**
     * <b>The ability, as a project would write one.</b> Commit, do the thing, end — the three lines
     * the graph's {@code Commit Ability} / {@code Apply Effect} / {@code End Ability} draw.
     */
    private static class Swing implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            if (!run.system().commitAbility(run.spec().handle())) {
                run.end(true);
                return;
            }
            run.system().attributes().addToBase(AttributeSets.HEALTH, -1f);
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }
    }

    /** One that does not end itself — for "reaching the end of onActivate does not end it". */
    private static class Waiting implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }
    }

    /** One whose body throws — for "a broken ability does not wedge the body for ever". */
    private static class Exploding implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            throw new IllegalStateException("an unwired pin, as a graph would throw");
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }
    }

    /** One with an event, so that "an ended ability refuses its events" has a reading. */
    private static class Listening implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }

        @Override
        public boolean onCustomScriptEvent(AbilityActivation run, String name, java.util.Map<String, Object> args) {
            EVENTS.incrementAndGet();
            return true;
        }
    }

    /** One that ends itself, so every event that starts it is a reading. */
    private static class Quick implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }
    }

    /** One that answers only to an event of magnitude one or more. */
    private static class Picky extends Quick {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            return payload.magnitude() >= 1f;
        }
    }

    /** The same answer, from one that stays running. */
    private static class PickyStaying extends Waiting {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            return payload.magnitude() >= 1f;
        }
    }

    /** One whose answer throws. */
    private static class Touchy extends Quick {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            throw new IllegalStateException("an unwired pin, as a graph would throw");
        }
    }

    private static void register() {
        GameplayAbilities.resetForTests();
        ACTIVATIONS.set(0);
        ENDS.set(0);
        CANCELLED_ENDS.set(0);
        EVENTS.set(0);
        ASKED.set(0);
        AbilitySettings onPing = AbilitySettings.triggeredBy(AbilityTrigger.onEvent(PING));
        GameplayAbilities.define(SIDED, onPing
                .withSourceRequirements(new GameplayTagRequirements(GameplayTagContainer.parse("team.red"),
                        GameplayTagContainer.parse("state.disguised"), null))
                .withTargetRequirements(new GameplayTagRequirements(GameplayTagContainer.parse("state.exposed"),
                        GameplayTagContainer.EMPTY, null)), Quick::new);
        GameplayAbilities.define(PICKY, onPing, Picky::new);
        GameplayAbilities.define(PICKY_STAYING, onPing.withNet(new AbilityNetSettings(null, null, true, true, false)),
                PickyStaying::new);
        GameplayAbilities.define(TOUCHY, onPing, Touchy::new);
        GameplayAbilities.define(PLAIN, Swing::new);
        GameplayAbilities.define(WAITING, Waiting::new);
        GameplayAbilities.define(LISTENING, Listening::new);
        // ⚠️ Both hold the same tag, and neither ends itself — which is the only shape in which a
        // count of two is reachable, and therefore the only one in which a double removal shows.
        GameplayAbilities.define(EXPLODING, AbilitySettings.of(null, null,
                GameplayTagContainer.parse(HELD_TAG), null, null, "", ""), Exploding::new);
        for (String ref : List.of(HOLDER_A, HOLDER_B)) {
            GameplayAbilities.define(ref, AbilitySettings.of(null, null,
                    GameplayTagContainer.parse(HELD_TAG), null, null, "", ""), Waiting::new);
        }
        // ⚠️ The settings are registered WITH it — Unreal's class defaults are set in the C++
        // constructor, and an ability that needed a companion asset to say what it costs would not
        // really be written in Java.
        GameplayAbilities.define(COSTLY, AbilitySettings.of(null, null, null, null, null,
                COST_REF, ""), Swing::new);
        GameplayAbilities.define(GATED, AbilitySettings.of(null,
                new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                        GameplayTagContainer.parse(BLOCKING_TAG), null),
                null, null, null, "", ""), Swing::new);
        GameplayAbilities.define(OPENER, AbilitySettings.of(GameplayTagContainer.parse("ability.swing.opener"),
                new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.parse(CHAIN_TAG), null),
                null, null, null, "", ""), Waiting::new);
        GameplayAbilities.define(FOLLOW_UP, AbilitySettings.of(GameplayTagContainer.parse("ability.swing.follow_up"),
                new GameplayTagRequirements(GameplayTagContainer.parse(CHAIN_TAG), GameplayTagContainer.EMPTY, null),
                null, null, null, "", ""), Waiting::new);
        GameplayAbilities.define(UNRELATED, AbilitySettings.of(GameplayTagContainer.parse("ability.cast"),
                null, null, null, null, "", ""), Waiting::new);
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, AbilitySystemComponent system) {
    }

    private static Fixture body(GameTestHelper helper, String... granted) {
        register();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null),
                ref -> COST_REF.equals(ref)
                        ? EffectDef.instant(COST_REF,
                                EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -4f))
                        : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(granted));
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);
        return new Fixture(pig, system);
    }

    private static int handle(Fixture f, String ref) {
        var spec = f.system.abilityNamed(ref);
        return spec == null ? -1 : spec.handle();
    }

    /**
     * ⭐ <b>The exit gate.</b> An ability nobody drew is granted by reference, activates, pays,
     * changes the world and ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWrittenInJavaIsGrantedAndRuns(GameTestHelper helper) {
        Fixture f = body(helper, PLAIN);
        int handle = handle(f, PLAIN);
        assertTrue(helper, "it was granted by reference, like any other", handle > 0);

        assertTrue(helper, "and it activated", f.system.tryActivateAbility(handle));

        assertEq(helper, "its body ran once", 1f, ACTIVATIONS.get(), EPS);
        assertEq(helper, "it took a health", 19f, f.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and its On End ran", 1f, ENDS.get(), EPS);
        assertEq(helper, "as a completion, not a cancellation", 0f, CANCELLED_ENDS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Reaching the end of {@code onActivate} does not end it</b> — Unreal's contract, and the
     * reason is waiting. An ability that ended when its body returned could not wait for anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void returningFromOnActivateDoesNotEndIt(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));

        assertEq(helper, "and nothing has ended", 0f, ENDS.get(), EPS);
        assertTrue(helper, "it is still running", f.system.abilityNamed(WAITING).isActive());
        assertTrue(helper, "so a second press is refused", !f.system.tryActivateAbility(handle));
        assertEq(helper, "and the body did not run twice", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /** And it can be cancelled from outside, which its {@code On End} is told about. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneStillRunningCanBeCancelledAndIsToldSo(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);
        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));

        assertTrue(helper, "and it was cancelled", f.system.endAbility(handle, true));

        assertEq(helper, "its On End ran", 1f, ENDS.get(), EPS);
        assertEq(helper, "and knew it was a cancellation", 1f, CANCELLED_ENDS.get(), EPS);
        assertTrue(helper, "and it can run again afterwards", f.system.tryActivateAbility(handle));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>The cost is checked before it is entered and paid when it commits</b> — the same
     * two-step the graph gets, from the same settings, declared in Java.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsCostIsCheckedAndPaidLikeAnyOthers(GameTestHelper helper) {
        Fixture f = body(helper, COSTLY);
        int handle = handle(f, COSTLY);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        assertEq(helper, "and paid", 16f, f.system.attribute(AttributeSets.STAMINA), EPS);

        // ⚠️ Four left and the cost is four: the fifth must be refused BEFORE the body runs.
        f.system.attributes().setBase(AttributeSets.STAMINA, 2f);
        int before = ACTIVATIONS.get();
        assertTrue(helper, "and is refused when it cannot pay", !f.system.tryActivateAbility(handle));
        assertEq(helper, "without its body running at all", before, ACTIVATIONS.get(), EPS);
        assertEq(helper, "and without charging", 2f, f.system.attribute(AttributeSets.STAMINA), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ And the tag gates, declared in Java, are checked in the same place — an ability blocked by
     * {@code state.stunned} does not get to run its first line.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsTagGatesAreCheckedBeforeItIsEntered(GameTestHelper helper) {
        Fixture f = body(helper, GATED);
        int handle = handle(f, GATED);
        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BLOCKING_TAG));

        assertTrue(helper, "it is refused while stunned", !f.system.tryActivateAbility(handle));
        assertEq(helper, "and its body never ran", 0f, ACTIVATIONS.get(), EPS);

        f.system.removeLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BLOCKING_TAG));
        assertTrue(helper, "and runs once it is not", f.system.tryActivateAbility(handle));
        assertEq(helper, "with its body running", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>By tag: what the abilities are, not which</b> — Unreal's {@code TryActivateAbilitiesByTag}. Two
     * abilities under {@code ability.swing} choose between themselves by a chain tag: only the one whose
     * requirements hold is tried, the one under another tag is never touched, and nothing is found by no tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abilitiesByTagStartOnlyThoseUnderItWhoseTagsHold(GameTestHelper helper) {
        Fixture f = body(helper, OPENER, FOLLOW_UP, UNRELATED);
        var swing = GameplayTagContainer.parse("ability.swing");

        assertTrue(helper, "nothing is found by no tags", !f.system.tryActivateAbilitiesByTag(GameplayTagContainer.EMPTY, true));
        assertTrue(helper, "a swing starts", f.system.tryActivateAbilitiesByTag(swing, true));
        assertTrue(helper, "and it is the opener, whose tags hold", f.system.abilityNamed(OPENER).isActive()
                && !f.system.abilityNamed(FOLLOW_UP).isActive());
        assertTrue(helper, "and nothing under another tag", !f.system.abilityNamed(UNRELATED).isActive());

        f.system.endAbility(handle(f, OPENER), false);
        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CHAIN_TAG));
        assertTrue(helper, "chained, a swing starts again", f.system.tryActivateAbilitiesByTag(swing, true));
        assertTrue(helper, "and now it is the follow-up", f.system.abilityNamed(FOLLOW_UP).isActive()
                && !f.system.abilityNamed(OPENER).isActive());
        assertTrue(helper, "a tag must be carried whole: ability.swing.opener finds only the opener",
                f.system.activatableAbilitiesWithAllTags(GameplayTagContainer.parse("ability.swing.opener"), false)
                        .stream().allMatch(spec -> OPENER.equals(spec.def().id())));
        f.system.removeLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CHAIN_TAG));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A registration is not shadowed by a file.</b> The library answers for the same
     * reference, and the registry must win.
     *
     * <h3>⚠️⚠️⚠️ What this test asserts, and what it used to assert by mistake</h3>
     *
     * <p>It used to name {@code PLAIN}, let the library offer a graph-less def under that name, and
     * assert "its body ran". <b>That passes either way</b>, and a mutation proved it: which
     * {@code AbilityDef} wins decides the <i>settings</i>, while which <i>body</i> runs is decided
     * separately by {@code AbilityActivation.of}, which asks the registry itself. So the reading was
     * of something the precedence does not control.
     *
     * <p>⇒ The reading is now the <b>cost</b>. {@code COSTLY} is registered with one; the library
     * offers a same-named def with none. If a file could shadow a registration, the swing would be
     * free — and "the ability worked" would still be true, which is exactly why that is not the
     * question to ask.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetCannotShadowARegisteredAbility(GameTestHelper helper) {
        register();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withAbilities(withEffects(clipLibrary(ref -> null, ref -> null),
                        ref -> COST_REF.equals(ref)
                                ? EffectDef.instant(COST_REF,
                                        EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -4f))
                                : null),
                // the impostor: same name, no gates at all
                ref -> COSTLY.equals(ref) ? AbilityDef.of(COSTLY, null, AbilitySettings.NONE) : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(COSTLY));
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);

        var spec = system.abilityNamed(COSTLY);
        assertTrue(helper, "it was granted", spec != null);
        float before = system.attribute(AttributeSets.STAMINA);
        assertTrue(helper, "and it runs", system.tryActivateAbility(spec.handle()));
        assertEq(helper, "its body ran", 1f, ACTIVATIONS.get(), EPS);
        assertEq(helper, "and it was charged what the REGISTRATION says, not what the file says",
                before - 4f, system.attribute(AttributeSets.STAMINA), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability whose body throws does not wedge the body for ever.</b>
     *
     * <p>{@code tryActivateAbility} adds the owned tags, applies the cancel/block sets and marks the
     * grant running, and only then calls {@code activation.start()} — with <b>no try/finally</b>.
     * A graph that threw (an unwired pin is enough) left every one of those in place: the tag stayed
     * on the body for the rest of its life, everything blocked by that tag stayed blocked, and
     * {@code spec.isActive()} stayed true so the ability could never be activated again.
     *
     * <p>⚠️ The asymmetry is what gave it away — {@code AbilityActivation.end} already guards
     * {@code onEnd} with a finally, so nobody decided that start should not be guarded.
     *
     * <p>⚠️⚠️ The exception still propagates. Swallowing it would turn "a node in your ability is
     * broken" into "your ability quietly does nothing", which is the failure mode this whole layer
     * keeps being bitten by. What is fixed is the wreckage it left behind, not the noise it makes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWhoseBodyThrowsLetsGoOfWhatItWasHolding(GameTestHelper helper) {
        Fixture f = body(helper, EXPLODING);
        GameplayTag held = GameplayTag.of(HELD_TAG);
        int handle = handle(f, EXPLODING);

        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            threw = true;
        }

        assertTrue(helper, "the body threw, as a broken graph would", threw);
        assertEq(helper, "and it did run", 1f, ACTIVATIONS.get(), EPS);
        assertTrue(helper, "⚠️ the tag it was holding is back", !f.system.hasTag(held));
        assertTrue(helper, "and the grant is ready again rather than stuck running",
                !f.system.ability(handle).isActive());

        // the proof that "ready again" is not just a flag: it can actually be activated
        boolean second = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            second = true;
        }
        assertTrue(helper, "so a second press reaches it at all", second);
        assertEq(helper, "and ran it again", 2f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Ending one ability does not take a tag another one is still holding.</b>
     *
     * <p>{@code finish(handle)} ran <b>twice</b> for every end: {@code endAbility} calls
     * {@code activation.end(…)}, which calls back into {@code onActivationEnded} → {@code finish},
     * and then calls {@code finish} itself. Its javadoc said "Safe to call twice" and it was not —
     * {@code activations.remove} and {@code setActive(false)} are idempotent, the
     * {@code removeLooseTag} loop is not.
     *
     * <p>⚠️ Invisible with one holder, because the count container clamps at zero. It only shows
     * when the count is two or more — i.e. exactly when the tag is doing something.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingOneAbilityDoesNotTakeAnothersOwnedTag(GameTestHelper helper) {
        Fixture f = body(helper, HOLDER_A, HOLDER_B);
        GameplayTag held = GameplayTag.of(HELD_TAG);

        assertTrue(helper, "the first runs", f.system.tryActivateAbility(handle(f, HOLDER_A)));
        assertTrue(helper, "and the second", f.system.tryActivateAbility(handle(f, HOLDER_B)));
        assertEq(helper, "two holders, two counts", 2f, f.system.tagCount(held), EPS);

        f.system.endAbility(handle(f, HOLDER_A), false);

        assertEq(helper, "ending one gives back exactly one", 1f, f.system.tagCount(held), EPS);
        assertTrue(helper, "so the one still running keeps its tag", f.system.hasTag(held));

        f.system.endAbility(handle(f, HOLDER_B), false);
        assertEq(helper, "and ending the other gives back the last", 0f, f.system.tagCount(held), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability that has ended does not answer its own events.</b>
     *
     * <p>Unreal's rule, and ours: {@code end()} is the point after which a cast cannot do anything
     * else, which is what makes cancelling one mean something. An event arriving afterwards — a
     * montage callback, a hit, another ability calling it — must find it closed.
     *
     * <p>⚠️ This test exists because <b>two mutations survived without it</b>: removing the gate on
     * either route changed nothing any test could see. The gate had been carefully written, moved
     * intact through a refactor, and never once read.
     *
     * <p>⚠️⚠️ The two routes answer differently <b>on purpose</b> and that is asserted here too: a
     * graph knows its events up front, so it can still say "yes I have one, but I did not run it";
     * a Java ability cannot — {@code onEvent} <i>is</i> the lookup — so it reports "not handled".
     * See {@code AbilityBody#onEvent}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndedAbilityRefusesItsOwnEvents(GameTestHelper helper) {
        Fixture f = body(helper, LISTENING);
        int handle = handle(f, LISTENING);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        var run = f.system.activation(handle);
        assertTrue(helper, "and it is still running", run != null && !run.hasEnded());
        assertTrue(helper, "an event reaches it while it runs", run.callCustomScriptEvent("ping", null));
        assertEq(helper, "and was delivered", 1f, EVENTS.get(), EPS);

        run.end(true);

        assertTrue(helper, "after it ends the event is refused", !run.callCustomScriptEvent("ping", null));
        assertEq(helper, "and nothing else was delivered", 1f, EVENTS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One instance per activation</b>, like Unreal's {@code InstancedPerActor} — so an ability
     * may keep per-cast state in fields. A registry that handed out one shared object would make two
     * casts tread on each other, which is the kind of thing that only shows up under load.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachActivationGetsItsOwnInstance(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        Object first = f.system.activation(handle).written();
        assertTrue(helper, "it ended", f.system.endAbility(handle, false));
        assertTrue(helper, "and again", f.system.tryActivateAbility(handle));
        Object second = f.system.activation(handle).written();

        assertTrue(helper, "both casts had an ability object", first != null && second != null);
        assertTrue(helper, "and they are not the same one", first != second);
        helper.succeed();
    }

    private static GameplayEventData ping(String instigatorTags, String targetTags) {
        return new GameplayEventData(GameplayTag.of(PING), null, null, 0f, GameplayTagContainer.parse(instigatorTags),
                GameplayTagContainer.parse(targetTags), null, null, null, null);
    }

    /**
     * ⭐⭐ <b>An event's two tag containers are checked against the ability's source and target tags</b> — Unreal's
     * Source/Target Required/Blocked Tags, read off {@code InstigatorTags} and {@code TargetTags}
     * ({@code GameplayAbility.cpp:409-427}): required means every one, blocked means any one.
     *
     * <p>⚠️ Only when an event starts it. Activated by name there is no source or target to check, and Unreal passes
     * none — so the same ability that refused the bare event starts.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void anEventsTagsAreCheckedAgainstTheSourceAndTargetTags(GameTestHelper helper) {
        Fixture f = body(helper, SIDED);
        int handle = handle(f, SIDED);

        assertEq(helper, "⚠️ an event carrying no tags lacks what both sides require", 0f,
                f.system.handleGameplayEvent(ping("", "")), EPS);
        assertTrue(helper, "and says which side", "the event's instigator does not meet its source tags"
                .equals(f.system.whyNotActivate(handle, ping("", "state.exposed"))));
        assertTrue(helper, "or the other", "the event's target does not meet its target tags"
                .equals(f.system.whyNotActivate(handle, ping("team.red", ""))));
        assertEq(helper, "nothing ran", 0f, ACTIVATIONS.get(), EPS);

        assertEq(helper, "⭐ both sides met, it starts", 1f,
                f.system.handleGameplayEvent(ping("team.red", "state.exposed")), EPS);
        assertEq(helper, "a blocked tag on the instigator refuses it", 0f,
                f.system.handleGameplayEvent(ping("team.red state.disguised", "state.exposed")), EPS);
        assertEq(helper, "so one cast so far", 1f, ACTIVATIONS.get(), EPS);

        assertTrue(helper, "⚠️ by name there is no event to check, and it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "two casts", 2f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Java ability answers whether an event starts it</b> — Unreal's {@code ShouldAbilityRespondToEvent}
     * ({@code GameplayAbility.cpp:578}): asked with the event, refusing means not starting, and an activation by name
     * is never asked.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilityAnswersWhetherAnEventStartsIt(GameTestHelper helper) {
        Fixture f = body(helper, PICKY);
        int handle = handle(f, PICKY);
        GameplayTag ping = GameplayTag.of(PING);

        assertEq(helper, "too small: refused", 0f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 0.5f)), EPS);
        assertEq(helper, "it was asked", 1f, ASKED.get(), EPS);
        assertEq(helper, "and did not run", 0f, ACTIVATIONS.get(), EPS);

        assertEq(helper, "⭐ big enough: it starts", 1f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)), EPS);
        assertEq(helper, "asked again", 2f, ASKED.get(), EPS);
        assertEq(helper, "and ran", 1f, ACTIVATIONS.get(), EPS);

        assertTrue(helper, "by name it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "⚠️ without being asked", 2f, ASKED.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>An event refused does not end the run it would have retriggered.</b> Unreal asks before it ends the
     * running instance to start again ({@code AbilitySystemComponent_Abilities.cpp:1800} before {@code :1838}), so a
     * refusal leaves the cast that is running alone — and an event it does answer ends it and starts the next.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aRefusedEventLeavesTheRunItWouldHaveRetriggered(GameTestHelper helper) {
        Fixture f = body(helper, PICKY_STAYING);
        int handle = handle(f, PICKY_STAYING);
        GameplayTag ping = GameplayTag.of(PING);

        assertEq(helper, "it starts", 1f, f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)), EPS);
        var first = f.system.activation(handle);
        assertEq(helper, "refused while running", 0f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 0f)), EPS);
        assertTrue(helper, "⚠️ and the running one was left alone", f.system.activation(handle) == first
                && !first.hasEnded());
        assertEq(helper, "nothing ended", 0f, ENDS.get(), EPS);

        assertEq(helper, "answered while running: retriggered", 1f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)), EPS);
        assertTrue(helper, "the first one ended", first.hasEnded() && ENDS.get() == 1);
        assertTrue(helper, "and a second runs", f.system.activation(handle) != first && ACTIVATIONS.get() == 2);
        helper.succeed();
    }

    /** ⚠️ <b>An answer that throws is a no</b> — and the body is not left wedged: by name it still starts. */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void anAnswerThatThrowsRefusesTheEvent(GameTestHelper helper) {
        Fixture f = body(helper, TOUCHY);
        int handle = handle(f, TOUCHY);

        assertEq(helper, "refused", 0f,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 2f)), EPS);
        assertTrue(helper, "after asking, without running", ASKED.get() == 1 && ACTIVATIONS.get() == 0);
        assertTrue(helper, "by name it still starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "and ran", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }
}
