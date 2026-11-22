package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsync;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitAttributeChanged;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayEffectApplied;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayEvent;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagAdded;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagCountChanged;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagRemoved;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagQueryTask.TriggerCondition;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Waiting on a body's ability system from any script</b> — Unreal's six {@code UAbilityAsync} actions
 * ({@code GameplayAbilities/Public/Abilities/Async/}), read off in Java through a run that holds them as an async node's
 * run does: begun, activated, let go of as it ends. What each tells, when it tells it relative to the node going on (an
 * answer at activation is before {@code Then}), that once is once, that ending takes its listener back, and that a body
 * with no ability system — or one that goes — ends the action telling nothing.
 *
 * <p>The menus: offered wherever a run can hold a task — a body's script, an ability's graph, a state tree task's and
 * evaluator's — and not in a condition's, a consideration's or a calculation's, which hold none (Unreal's functions hold
 * no latent node).
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityAsyncGameTest {

    private static final String BATCH = "ability_async";
    private static final GameplayTag SIGNAL = GameplayTag.of("event.async.signal");
    private static final GameplayTag SIGNAL_CHILD = GameplayTag.of("event.async.signal.child");
    private static final GameplayTag STUNNED = GameplayTag.of("state.async.stunned");
    private static final GameplayTag MARK = GameplayTag.of("effect.async.mark");

    private AbilityAsyncGameTest() {}

    /** A run holding its actions as an async node's run does: begun and activated, let go of as each ends. */
    static final class Host implements ScriptTaskHost {
        final List<ScriptTask> held = new ArrayList<>();

        @Override
        public boolean beginTask(ScriptTask task) {
            held.add(task);
            task.activate();
            return true;
        }

        @Override
        public void endTask(ScriptTask task) {
            if (held.remove(task)) {
                task.cancel();
            }
        }

        @Override
        public boolean hasTask(ScriptTask task) {
            return held.contains(task);
        }

        @Override
        public void fireTask(NodeModel node, Object extra) {}
    }

    /** A living body whose prefab holds an ability system, at {@code x}. */
    private static AbilitySystemComponent system(GameTestHelper helper, int x) {
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Body");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.STAMINA_SET, AttributeSets.COMBAT));
            root.addComponent(system);
            return root;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        AbilitySystemComponent system = tree.root().getComponent(AbilitySystemComponent.class);
        helper.assertTrue(system != null && system.hostEntity() == entity, "its ability system is on it");
        return system;
    }

    private static <T extends AbilityAsync> T begin(Host host, T action) {
        host.beginTask(action);
        return action;
    }

    private static void send(AbilitySystemComponent system, GameplayTag tag) {
        system.handleGameplayEvent(GameplayEventData.of(tag));
    }

    // ---- the menus ----

    /** Offered where a run can hold a task, and nowhere else — the factories' hidden host parameter is the whole rule. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theyAreOfferedWhereARunCanHoldATask(GameTestHelper helper) {
        List<String> names = List.of(
                "waitGameplayEventToActor",
                "waitGameplayTagAddToActor",
                "waitGameplayTagRemoveFromActor",
                "waitGameplayTagCountChangedOnActor",
                "waitGameplayTagQueryOnActor",
                "waitForAttributeChanged",
                "waitGameplayEffectAppliedToActor");
        for (Class<?> graph : List.of(
                EsScriptGraph.class,
                EsAbilityGraph.class,
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get().getClass(),
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.EVALUATOR)
                        .get()
                        .getClass())) {
            List<String> offered = offered(graph);
            for (String name : names) {
                helper.assertTrue(offered.contains(name), graph.getSimpleName() + " offers " + name);
            }
        }
        for (Class<?> graph : List.of(
                EsCalculationGraph.class,
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.CONDITION)
                        .get()
                        .getClass(),
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.CONSIDERATION)
                        .get()
                        .getClass())) {
            List<String> offered = offered(graph);
            for (String name : names) {
                helper.assertFalse(offered.contains(name), graph.getSimpleName() + " does not offer " + name);
            }
        }
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .map(Member::name)
                .toList();
    }

    // ---- Wait Gameplay Event To Actor ----

    /**
     * Every event until ended, only the tag itself when exact; ended, its listener is taken back and nothing more is told;
     * not exact, a tag under it is heard too, with its own tag in the payload.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEventIsHeardUntilTheActionEnds(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.eventListenerCount();
        Host host = new Host();
        List<GameplayTag> heard = new ArrayList<>();
        AbilityAsyncWaitGameplayEvent exact = begin(
                host,
                AbilityAsyncWaitGameplayEvent.waitGameplayEventToActor(host, system.hostEntity(), SIGNAL, false, true));
        exact.eventReceived.add(received -> heard.add(received.payload().tag()));
        helper.assertTrue(heard.isEmpty() && exact.isActive(), "nothing told as it starts, and it waits");
        send(system, SIGNAL);
        send(system, SIGNAL);
        send(system, SIGNAL_CHILD);
        helper.assertTrue(
                heard.equals(List.of(SIGNAL, SIGNAL)),
                "every one of its own, and not one under it when exact: " + heard);
        exact.endAction();
        send(system, SIGNAL);
        helper.assertTrue(
                heard.size() == 2
                        && !exact.isActive()
                        && !host.hasTask(exact)
                        && system.eventListenerCount() == listeners,
                "ended: let go of, its listener back, nothing more told");

        List<GameplayTag> under = new ArrayList<>();
        AbilityAsyncWaitGameplayEvent loose = begin(
                host,
                AbilityAsyncWaitGameplayEvent.waitGameplayEventToActor(
                        host, system.hostEntity(), SIGNAL, false, false));
        loose.eventReceived.add(received -> under.add(received.payload().tag()));
        send(system, SIGNAL_CHILD);
        helper.assertTrue(
                under.equals(List.of(SIGNAL_CHILD)),
                "not exact: one under it is heard, its own tag handed over: " + under);
        loose.endAction();
        helper.succeed();
    }

    /** Only once: the first, and a chain that sends the same event again inside the broadcast reaches it ended. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEventHeardOnceIsHeardOnceEvenFromItsOwnChain(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.eventListenerCount();
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayEvent once =
                AbilityAsyncWaitGameplayEvent.waitGameplayEventToActor(host, system.hostEntity(), SIGNAL, true, true);
        once.eventReceived.add(received -> {
            told[0]++;
            send(system, SIGNAL);
        });
        begin(host, once);
        send(system, SIGNAL);
        helper.assertTrue(told[0] == 1, "told once: " + told[0]);
        helper.assertTrue(
                !once.isActive() && !host.hasTask(once) && system.eventListenerCount() == listeners,
                "and ended by it, its listener back");
        helper.succeed();
    }

    // ---- Wait Gameplay Tag Add / Remove ----

    /**
     * A body already stunned answers at once, before the node would go on; then every time it comes on again — and the
     * listener is there before that first answer, so a chain that takes the tag off and puts it back is heard.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTagAlreadyOnAnswersAtOnceAndThenEachTimeItComes(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.tagListenerCount();
        system.addLooseTag(STUNNED);
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayTagAdded added =
                AbilityAsyncWaitGameplayTagAdded.waitGameplayTagAddToActor(host, system.hostEntity(), STUNNED, false);
        added.added.add(ignored -> {
            told[0]++;
            if (told[0] == 1) {
                // inside the first answer: off and on again, which only a listener already there can hear
                system.removeLooseTag(STUNNED);
                system.addLooseTag(STUNNED);
            }
        });
        begin(host, added);
        helper.assertTrue(told[0] == 2, "at once, and again for what its own answer did: " + told[0]);
        system.removeLooseTag(STUNNED);
        system.addLooseTag(STUNNED);
        helper.assertTrue(told[0] == 3, "and each time it comes on again: " + told[0]);
        added.endAction();
        helper.assertTrue(system.tagListenerCount() == listeners, "ended: its listener back");
        helper.succeed();
    }

    /** Waiting for a tag to go from a body that has not got it: answered at once, and once ends it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTagNotOnAnswersARemovedWaitAtOnce(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.tagListenerCount();
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayTagRemoved removed = AbilityAsyncWaitGameplayTagRemoved.waitGameplayTagRemoveFromActor(
                host, system.hostEntity(), STUNNED, true);
        removed.removed.add(ignored -> told[0]++);
        begin(host, removed);
        helper.assertTrue(
                told[0] == 1 && !removed.isActive() && system.tagListenerCount() == listeners,
                "told at once, and ended: " + told[0]);

        // and on a body that has it: told as it goes
        system.addLooseTag(STUNNED);
        AbilityAsyncWaitGameplayTagRemoved later = AbilityAsyncWaitGameplayTagRemoved.waitGameplayTagRemoveFromActor(
                host, system.hostEntity(), STUNNED, true);
        later.removed.add(ignored -> told[0]++);
        begin(host, later);
        helper.assertTrue(told[0] == 1 && later.isActive(), "it has it: nothing yet");
        system.removeLooseTag(STUNNED);
        helper.assertTrue(told[0] == 2 && !later.isActive(), "told as it went, and ended");
        helper.succeed();
    }

    // ---- Wait Gameplay Tag Count Changed On Actor ----

    /** Nothing as it starts; then every count, up and down; ended, its listener back. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTagCountIsToldEachTimeItChanges(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.tagListenerCount();
        system.addLooseTag(STUNNED);
        Host host = new Host();
        List<Integer> counts = new ArrayList<>();
        AbilityAsyncWaitGameplayTagCountChanged changed =
                AbilityAsyncWaitGameplayTagCountChanged.waitGameplayTagCountChangedOnActor(
                        host, system.hostEntity(), STUNNED);
        changed.tagCountChanged.add(count -> counts.add(count.tagCount()));
        begin(host, changed);
        helper.assertTrue(counts.isEmpty(), "nothing as it starts: " + counts);
        system.addLooseTag(STUNNED);
        system.removeLooseTag(STUNNED);
        system.removeLooseTag(STUNNED);
        helper.assertTrue(counts.equals(List.of(2, 1, 0)), "every count: " + counts);
        changed.endAction();
        helper.assertTrue(system.tagListenerCount() == listeners, "ended: its listener back");
        helper.succeed();
    }

    // ---- Wait Gameplay Tag Query On Actor ----

    /**
     * A query already met triggers at once when waiting for it to be met; waiting for it to stop, it triggers as it
     * stops; an empty one ends the action as it starts, nothing listened to.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aQueryTriggersAsItCrossesAndAnEmptyOneEnds(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.tagListenerCount();
        system.addLooseTag(STUNNED);
        Host host = new Host();
        int[] met = {0};
        AbilityAsyncWaitGameplayTagQuery whenTrue = AbilityAsyncWaitGameplayTagQuery.waitGameplayTagQueryOnActor(
                host, system.hostEntity(), GameplayTagQuery.matchingTag(STUNNED), TriggerCondition.WHEN_TRUE, false);
        whenTrue.triggered.add(ignored -> met[0]++);
        begin(host, whenTrue);
        helper.assertTrue(met[0] == 1, "already met: at once — " + met[0]);
        int[] stopped = {0};
        AbilityAsyncWaitGameplayTagQuery whenFalse = AbilityAsyncWaitGameplayTagQuery.waitGameplayTagQueryOnActor(
                host, system.hostEntity(), GameplayTagQuery.matchingTag(STUNNED), TriggerCondition.WHEN_FALSE, true);
        whenFalse.triggered.add(ignored -> stopped[0]++);
        begin(host, whenFalse);
        helper.assertTrue(stopped[0] == 0, "met, waiting for it to stop: nothing yet");
        system.removeLooseTag(STUNNED);
        helper.assertTrue(stopped[0] == 1 && !whenFalse.isActive(), "it stopped: triggered, and once ended it");
        system.addLooseTag(STUNNED);
        helper.assertTrue(met[0] == 2, "and the first, crossing back: " + met[0]);
        whenTrue.endAction();

        AbilityAsyncWaitGameplayTagQuery empty = AbilityAsyncWaitGameplayTagQuery.waitGameplayTagQueryOnActor(
                host, system.hostEntity(), GameplayTagQuery.EMPTY, TriggerCondition.WHEN_TRUE, false);
        begin(host, empty);
        helper.assertTrue(!empty.isActive() && !host.hasTask(empty), "an empty query: ended as it starts");
        helper.assertTrue(system.tagListenerCount() == listeners, "and every listener back");
        helper.succeed();
    }

    // ---- Wait For Attribute Changed ----

    /** The current value moving, with what it was. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttributeChangeHandsOverItsNewAndOldValue(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        Host host = new Host();
        List<float[]> changes = new ArrayList<>();
        AbilityAsyncWaitAttributeChanged wait = AbilityAsyncWaitAttributeChanged.waitForAttributeChanged(
                host, system.hostEntity(), AttributeRef.of(AttributeSets.STAMINA), true);
        wait.changed.add(changed -> changes.add(new float[] {changed.newValue(), changed.oldValue()}));
        begin(host, wait);
        float before = system.attributes().current(AttributeSets.STAMINA);
        system.attributes().setBase(AttributeSets.STAMINA, before - 5f);
        system.attributes().setBase(AttributeSets.STAMINA, before - 7f);
        helper.assertTrue(
                changes.size() == 1 && changes.getFirst()[0] == before - 5f && changes.getFirst()[1] == before,
                "told once, the new value and the old: "
                        + changes.stream().map(Arrays::toString).toList());
        helper.assertTrue(!wait.isActive(), "and ended");
        helper.succeed();
    }

    // ---- Wait Gameplay Effect Applied To Actor ----

    /** An effect that passes the asset tag requirement is told, one that does not is not. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectAppliedIsToldThroughItsFilters(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        Host host = new Host();
        List<String> told = new ArrayList<>();
        GameplayTagRequirements marked =
                new GameplayTagRequirements(GameplayTagContainer.of(MARK), GameplayTagContainer.EMPTY, null);
        AbilityAsyncWaitGameplayEffectApplied wait =
                AbilityAsyncWaitGameplayEffectApplied.waitGameplayEffectAppliedToActor(
                        host,
                        system.hostEntity(),
                        null,
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        marked,
                        new GameplayTagRequirements(),
                        false,
                        false);
        wait.onApplied.add(applied -> told.add(applied.specHandle().def().id()));
        begin(host, wait);
        system.applyEffectToSelf(EffectDef.builder("estest:async_plain")
                .duration(EffectDuration.INSTANT)
                .build());
        system.applyEffectToSelf(EffectDef.builder("estest:async_marked")
                .duration(EffectDuration.INSTANT)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(MARK)))
                .build());
        helper.assertTrue(told.equals(List.of("estest:async_marked")), "the marked one only: " + told);
        wait.endAction();
        helper.succeed();
    }

    // ---- no ability system ----

    /** A body with none: the action ends as it starts, nothing told, and the node would go on. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoAbilitySystemEndsTheActionAtOnce(GameTestHelper helper) {
        Entity pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayTagRemoved removed =
                AbilityAsyncWaitGameplayTagRemoved.waitGameplayTagRemoveFromActor(host, pig, STUNNED, false);
        removed.removed.add(ignored -> told[0]++);
        begin(host, removed);
        helper.assertTrue(
                told[0] == 0 && !removed.isActive() && !host.hasTask(removed),
                "ended at once, telling nothing — a tag a body without one has not got is not news");
        helper.succeed();
    }

    /** Its ability system gone: no longer active, and the next news ends it telling nothing and lets it go. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemThatGoesEndsItsActions(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayEvent wait = begin(
                host,
                AbilityAsyncWaitGameplayEvent.waitGameplayEventToActor(host, system.hostEntity(), SIGNAL, false, true));
        wait.eventReceived.add(received -> told[0]++);
        helper.assertTrue(wait.isActive(), "waiting");
        system.hostEntity().discard();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isDestroyed(), "its ability system destroyed"))
                .thenExecute(() -> {
                    helper.assertTrue(!wait.isActive() && host.hasTask(wait), "no longer active, not yet let go");
                    // news reaching it all the same — a listener the gone system still holds
                    send(system, SIGNAL);
                    helper.assertTrue(told[0] == 0 && !host.hasTask(wait), "told nothing, and ended: let go of");
                })
                .thenSucceed();
    }

    /** A wait given no tag, once answered and ended, takes its listener back like any other. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWaitGivenNoTagLeavesNoListenerBehind(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        int listeners = system.tagListenerCount();
        Host host = new Host();
        AbilityAsyncWaitGameplayTagRemoved removed = begin(
                host,
                AbilityAsyncWaitGameplayTagRemoved.waitGameplayTagRemoveFromActor(
                        host, system.hostEntity(), GameplayTag.NONE, true));
        helper.assertTrue(!removed.isActive(), "no tag is no tag on the body: answered and ended");
        helper.assertTrue(
                system.tagListenerCount() == listeners,
                "its listener back: " + system.tagListenerCount() + " of " + listeners);
        AbilityAsyncWaitGameplayTagCountChanged counted = begin(
                host,
                AbilityAsyncWaitGameplayTagCountChanged.waitGameplayTagCountChangedOnActor(
                        host, system.hostEntity(), GameplayTag.NONE));
        counted.endAction();
        helper.assertTrue(system.tagListenerCount() == listeners, "nor a count watch's");
        helper.succeed();
    }

    /** Trigger Once: the first that passes, and the action ends. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectAppliedOnceEndsTheAction(GameTestHelper helper) {
        AbilitySystemComponent system = system(helper, 1);
        Host host = new Host();
        int[] told = {0};
        AbilityAsyncWaitGameplayEffectApplied wait =
                AbilityAsyncWaitGameplayEffectApplied.waitGameplayEffectAppliedToActor(
                        host,
                        system.hostEntity(),
                        null,
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        true,
                        false);
        wait.onApplied.add(applied -> told[0]++);
        begin(host, wait);
        EffectDef effect = EffectDef.builder("estest:async_once")
                .duration(EffectDuration.INSTANT)
                .build();
        system.applyEffectToSelf(effect);
        system.applyEffectToSelf(effect);
        helper.assertTrue(told[0] == 1 && !wait.isActive() && !host.hasTask(wait), "told once, and ended: " + told[0]);
        helper.succeed();
    }
}
