package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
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
    private static final String COST_REF = "estest:java_cost";
    private static final String BLOCKING_TAG = "state.stunned";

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

    private static void register() {
        GameplayAbilities.resetForTests();
        ACTIVATIONS.set(0);
        ENDS.set(0);
        CANCELLED_ENDS.set(0);
        GameplayAbilities.define(PLAIN, Swing::new);
        GameplayAbilities.define(WAITING, Waiting::new);
        // ⚠️ The settings are registered WITH it — Unreal's class defaults are set in the C++
        // constructor, and an ability that needed a companion asset to say what it costs would not
        // really be written in Java.
        GameplayAbilities.define(COSTLY, AbilitySettings.of(null, null, null, null, null,
                COST_REF, ""), Swing::new);
        GameplayAbilities.define(GATED, AbilitySettings.of(null,
                new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                        GameplayTagContainer.parse(BLOCKING_TAG), null),
                null, null, null, "", ""), Swing::new);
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
     * ⚠️⚠️ <b>A registration is not shadowed by a file.</b> The library answers for the same
     * reference with a graph-less definition, which is what "an ability that does nothing" used to
     * be; the registry must win.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetCannotShadowARegisteredAbility(GameTestHelper helper) {
        register();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withAbilities(clipLibrary(ref -> null, ref -> null),
                ref -> PLAIN.equals(ref) ? AbilityDef.of(PLAIN, null) : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(PLAIN));
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);

        var spec = system.abilityNamed(PLAIN);
        assertTrue(helper, "it was granted", spec != null);
        assertTrue(helper, "and the registered one runs", system.tryActivateAbility(spec.handle()));
        assertEq(helper, "its body ran", 1f, ACTIVATIONS.get(), EPS);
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
}
