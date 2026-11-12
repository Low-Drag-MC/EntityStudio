package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.inputs;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeTask.Comparison;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>The ability tasks as script members</b> (doc 47 §13) — what they took on from Unreal's signatures when they stopped
 * being hand-written nodes: another body to watch, an attribute change asked which effect made it, tasks found by their
 * instance name, and Wait Target Data's class drawn as Unreal's spawn pins. Through the Java API each one is: the
 * factory, a listener on the delegate, the run.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityTasksGameTest {

    private static final String SET = "estest:task_power_set";
    private static final String POWER = "estest:task_power";
    private static final GameplayTag FIRE = GameplayTag.of("test.tasks.fire");
    private static final GameplayTag WAITED = GameplayTag.of("test.tasks.waited");

    static {
        AttributeSets.define(AttributeSetDef.of(SET, AttributeDef.atLeast(POWER, 0f, 0f)));
    }

    private AbilityTasksGameTest() {}

    /** A body with an ability system holding {@link #POWER}. */
    private static AbilitySystemComponent body(GameTestHelper helper, Entity pig) {
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
                    AbilitySystemComponent system = new AbilitySystemComponent();
                    system.setAttributeSets(List.of(SET));
                    root.addComponent(system);
                });
        frameThenTick(pig);
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /** An ability that does nothing but run, for tasks to be started in. */
    private static AbilityActivation running(GameTestHelper helper, AbilitySystemComponent system) {
        AbilityDef idle =
                GameplayAbilities.define("estest:task_idle", AbilitySettings.NONE, () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {}
                });
        int handle = system.grantAbility(idle, 1);
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));
        return system.activation(handle);
    }

    /** Adds {@code amount} to {@link #POWER} by an instant effect, carrying {@code tag} as its own when not null. */
    private static void power(AbilitySystemComponent system, float amount, GameplayTag tag) {
        var spec = system.makeOutgoingSpec(
                EffectDef.instant("estest:task_power_up", EffectModifier.of(POWER, ModOp.ADD_BASE, amount)), 1, null);
        if (tag != null) {
            spec.addDynamicAssetTags(GameplayTagContainer.of(tag));
        }
        system.applyEffect(spec, 0);
    }

    /** ⭐ A tag wait watches another body when it is handed one — Unreal's {@code InOptionalExternalTarget}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagWaitWatchesTheBodyItIsHanded(GameTestHelper helper) {
        Entity mine = pig(helper, new BlockPos(1, 2, 1));
        Entity theirs = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent own = body(helper, mine);
        AbilitySystemComponent other = body(helper, theirs);
        AbilityActivation run = running(helper, own);
        AtomicInteger heardOther = new AtomicInteger();
        AtomicInteger heardOwn = new AtomicInteger();
        WaitGameplayTagAddedTask watching = WaitGameplayTagAddedTask.waitGameplayTagAdd(run, WAITED, theirs, false);
        watching.added.add(added -> heardOther.incrementAndGet());
        run.beginTask(watching);
        WaitGameplayTagAddedTask self = WaitGameplayTagAddedTask.waitGameplayTagAdd(run, WAITED, null, false);
        self.added.add(added -> heardOwn.incrementAndGet());
        run.beginTask(self);

        own.addLooseTag(WAITED);
        assertEq(helper, "the tag on its own body is not the other's", 0, heardOther.get());
        assertEq(helper, "unwired, it watches its own", 1, heardOwn.get());
        other.addLooseTag(WAITED);
        assertEq(helper, "⭐ the other body's tag is heard", 1, heardOther.get());
        run.end(true);
        assertEq(helper, "and the ability ending lets go of the other body", 0, other.tagListenerCount());
        mine.discard();
        theirs.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ An attribute wait asks the effect whose execution moved it — Unreal's {@code WithSrcTag} /
     * {@code WithoutSrcTag} against {@code GEModData} — and a change no execution made fails a {@code With} tag and
     * passes a {@code Without} one; with a comparison, only a value that passes it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttributeWaitAsksTheEffectThatMovedIt(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        AttributeRef power = AttributeRef.of(POWER);
        List<String> heard = new ArrayList<>();
        WaitAttributeChangeTask withFire =
                WaitAttributeChangeTask.waitForAttributeChange(run, power, FIRE, GameplayTag.NONE, false, null);
        withFire.onChange.add(changed -> heard.add("with"));
        run.beginTask(withFire);
        WaitAttributeChangeTask withoutFire =
                WaitAttributeChangeTask.waitForAttributeChange(run, power, GameplayTag.NONE, FIRE, false, null);
        withoutFire.onChange.add(changed -> heard.add("without"));
        run.beginTask(withoutFire);
        WaitAttributeChangeTask aboveFive = WaitAttributeChangeTask.waitForAttributeChangeWithComparison(
                run, power, GameplayTag.NONE, GameplayTag.NONE, Comparison.GREATER_THAN, 5f, true, null);
        aboveFive.onChange.add(changed -> heard.add("above"));
        run.beginTask(aboveFive);

        power(system, 1f, FIRE);
        assertEq(
                helper, "a fire effect's change: the With wait hears it, the Without does not", List.of("with"), heard);
        heard.clear();
        power(system, 1f, null);
        assertEq(helper, "a plain effect's: the other way round", List.of("without"), heard);
        heard.clear();
        system.attributes().setBase(POWER, 3f);
        assertEq(helper, "⭐ a change no execution made fails With and passes Without", List.of("without"), heard);
        heard.clear();
        power(system, 3f, null);
        assertEq(helper, "6 passes Greater Than 5", List.of("without", "above"), heard);
        heard.clear();
        power(system, 1f, null);
        assertEq(helper, "and a wait that triggers once has gone", List.of("without"), heard);
        assertTrue(helper, "off the run's list", !run.hasTask(aboveFive) && run.hasTask(withFire));
        run.end(true);
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ A tag wait answered at once whose answer ends the ability leaves no listener behind — the answer runs before the
     * wait would start listening, and the ability ending took the task with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagWaitWhoseFirstAnswerEndsItsAbilityLeavesNoListener(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        int before = system.tagListenerCount();
        var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask.waitGameplayTagRemove(
                run, WAITED, null, false);
        AtomicInteger heard = new AtomicInteger();
        wait.removed.add(removed -> {
            heard.incrementAndGet();
            run.end(true);
        });
        run.beginTask(wait);
        assertEq(helper, "answered at once — the tag is not there", 1, heard.get());
        assertEq(helper, "⭐ and no listener outlives the ability", before, system.tagListenerCount());
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ Once is once: a wait whose answer sets it off again inside the broadcast — an event wait that sends its own event —
     * answers the first time only.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitThatAnswersOnceAnswersOnceWhenItsAnswerSetsItOffAgain(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.waitGameplayEvent(
                run, WAITED, null, true, true);
        AtomicInteger heard = new AtomicInteger();
        wait.eventReceived.add(received -> {
            heard.incrementAndGet();
            system.handleGameplayEvent(com.lowdragmc.entitystudio.core.ability.GameplayEventData.of(WAITED));
        });
        run.beginTask(wait);
        system.handleGameplayEvent(com.lowdragmc.entitystudio.core.ability.GameplayEventData.of(WAITED));
        assertEq(helper, "⭐ heard once", 1, heard.get());
        assertTrue(helper, "and over", !run.hasTask(wait));
        run.end(true);
        pig.discard();
        helper.succeed();
    }

    /** An attribute wait handed a body with no ability system watches its own, as Unreal's {@code GetFocusedASC}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttributeWaitOnABodyWithoutAnAbilitySystemWatchesItsOwn(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        Entity plain = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        var wait = WaitAttributeChangeTask.waitForAttributeChange(
                run, AttributeRef.of(POWER), GameplayTag.NONE, GameplayTag.NONE, true, plain);
        AtomicInteger heard = new AtomicInteger();
        wait.onChange.add(changed -> heard.incrementAndGet());
        run.beginTask(wait);
        power(system, 1f, null);
        assertEq(helper, "its own attribute moving is heard", 1, heard.get());
        run.end(true);
        pig.discard();
        plain.discard();
        helper.succeed();
    }

    /** Wait Target Data with no class picked waits on nothing, and says so in its own words. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void waitTargetDataWithNoClassSaysSo(GameTestHelper helper) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.forget();
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        WaitTargetDataTask wait =
                WaitTargetDataTask.waitTargetData(run, "", WaitTargetDataTask.ConfirmationType.INSTANT, null);
        run.beginTask(wait);
        assertTrue(
                helper,
                "it said there was no class",
                com.lowdragmc.entitystudio.core.util.WarnOnce.said("wait-target-data-no-class"));
        assertTrue(helper, "and is over", !run.hasTask(wait));
        run.end(true);
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ A task is offered where a run can hold one — an ability's graph and a character script's — and not in a
     * calculation's, which runs through and is gone, as Unreal offers no latent node in a function.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tasksAreOfferedWhereARunCanHoldThem(GameTestHelper helper) {
        assertTrue(
                helper,
                "in an ability's graph",
                com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.holdsTasks(EsAbilityGraph.class));
        assertTrue(
                helper,
                "in a character script's",
                com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.holdsTasks(
                        com.lowdragmc.entitystudio.runtime.script.EsScriptGraph.class));
        assertTrue(
                helper,
                "not in a calculation's",
                !com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.holdsTasks(
                        com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph.class));
        helper.succeed();
    }

    /** A task with a name, which counts what the ability does to it. */
    private static final class Named implements AbilityTask {
        private final String name;
        int confirmed;
        int externallyCancelled;
        int cancelled;

        Named(String name) {
            this.name = name;
        }

        @Override
        public String instanceName() {
            return name;
        }

        @Override
        public void externalConfirm() {
            confirmed++;
        }

        @Override
        public void externalCancel() {
            externallyCancelled++;
        }

        @Override
        public void cancel() {
            cancelled++;
        }
    }

    /**
     * ⭐ The ability finds its tasks by instance name — Unreal's {@code ConfirmTaskByInstanceName} now, and
     * {@code EndTaskByInstanceName} / {@code CancelTaskByInstanceName} on the next tick; others are left alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityFindsItsTasksByName(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(helper, pig);
        AbilityActivation run = running(helper, system);
        Named aim = new Named("aim");
        Named other = new Named("other");
        run.beginTask(aim);
        run.beginTask(other);

        run.confirmTaskByInstanceName("aim", false);
        assertEq(helper, "confirmed now", 1, aim.confirmed);
        assertTrue(helper, "and still held", run.hasTask(aim));
        run.confirmTaskByInstanceName("aim", true);
        assertTrue(helper, "confirmed and ended when asked", !run.hasTask(aim) && aim.confirmed == 2);
        assertEq(helper, "the other untouched", 0, other.confirmed);

        Named second = new Named("aim");
        run.beginTask(second);
        run.endTaskByInstanceName("aim");
        assertTrue(helper, "an end by name waits for the next tick", run.hasTask(second));
        run.timers().tick(0.05f);
        assertTrue(helper, "⭐ then ends it, not cancels it", !run.hasTask(second) && second.externallyCancelled == 0);

        run.cancelTaskByInstanceName("other");
        run.timers().tick(0.05f);
        assertTrue(
                helper,
                "⭐ a cancel by name is told, then ended",
                !run.hasTask(other) && other.externallyCancelled == 1 && other.cancelled >= 1);

        Named both = new Named("aim");
        run.beginTask(both);
        run.cancelTaskByInstanceName("AIM");
        run.endTaskByInstanceName("aim");
        run.timers().tick(0.05f);
        assertTrue(
                helper,
                "⭐ cancelled and ended in one tick: ended first, as Unreal's, so it is never told it was "
                        + "cancelled — and the name is matched case aside",
                !run.hasTask(both) && both.externallyCancelled == 0);

        Named unnamed = new Named("");
        run.beginTask(unnamed);
        run.endTaskByInstanceName("");
        run.timers().tick(0.05f);
        assertTrue(helper, "no name is the name of every unnamed task, as NAME_None", !run.hasTask(unnamed));
        run.end(true);
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ Wait Target Data's class is picked on the node, and its spawn parameters are the pins in the class parameter's
     * place — Unreal's class pin and {@code ExposeOnSpawn} pins — each with its Details row's tooltip.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void waitTargetDataDrawsTheClassItsNodePicked(GameTestHelper helper) {
        var model = new EsAbilityGraph().graphModel;
        NodeModel node = GraphAuthoring.addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f());
        assertEq(
                helper,
                "no class, no spawn pins",
                List.of("trigger", "taskInstanceName", "confirmationType"),
                inputs(node));
        GraphAuthoring.setOption(node, "targetClass", TargetActorClasses.RADIUS.toString());
        List<String> pins = inputs(node);
        String radius = PinExpansions.pinId("targetClass", "radius");
        assertEq(
                helper,
                "the class's parameters follow, under the parameter's name",
                List.of("trigger", "taskInstanceName", "confirmationType"),
                pins.subList(0, 3));
        assertTrue(helper, "the radius among them: " + pins, pins.contains(radius));
        PortModel port = GraphAuthoring.port(node, radius, true);
        assertTrue(
                helper, "⭐ with the Details row's tooltip", !port.getTooltips().isEmpty());
        helper.succeed();
    }
}
