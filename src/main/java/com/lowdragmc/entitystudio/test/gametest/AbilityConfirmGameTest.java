package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityReplicatedDataCache;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a client sends about a run, and the waits that hear it</b> — doc 41 §17.10 G, Unreal's
 * replicated data cache ({@code FAbilityReplicatedDataCache}) and its confirm / cancel tasks.
 *
 * <p>The server's half, driven directly, as {@code AbilityNetGameTest}: a client's message is handed to
 * the handler it would reach. The round trip is {@code es_mp_ability_net}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityConfirmGameTest {

    private static final String MOCK_PLAYER = "esMockPlayer";
    private static final String NET = "ability_net";

    private static final String CONFIRMER = "estest:net_confirmer";
    private static final String CONFIRM_WAITER = "estest:net_confirm_waiter";
    private static final String HOLDER = "estest:net_holder";
    private static final String REWAITER = "estest:net_rewaiter";

    private static final AtomicInteger CONFIRMS = new AtomicInteger();
    private static final AtomicInteger CANCELS = new AtomicInteger();
    private static final AtomicInteger CONFIRMED_BY_SERVER = new AtomicInteger();
    private static final AtomicInteger WAITING_BEGUN = new AtomicInteger();
    private static final AtomicInteger WAITING_ENDED = new AtomicInteger();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();

    private AbilityConfirmGameTest() {}

    /** Waits for the player's confirm or cancel when told to — the wait starting after the ability did. */
    private static final class Confirmer implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
            WaitConfirmCancelTask task = WaitConfirmCancelTask.waitConfirmCancel(run);
            task.onConfirm.add(confirmed -> {
                CONFIRMS.incrementAndGet();
                run.end(false);
            });
            task.onCancel.add(cancelled -> {
                CANCELS.incrementAndGet();
                run.end(true);
            });
            run.beginTask(task);
            return true;
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }

        @Override
        public void onWaitingForConfirmInputBegin(AbilityActivation run) {
            WAITING_BEGUN.incrementAndGet();
        }

        @Override
        public void onWaitingForConfirmInputEnd(AbilityActivation run) {
            WAITING_ENDED.incrementAndGet();
        }
    }

    /** Waits for the server's confirmation at once. */
    private static final class ConfirmWaiter implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            WaitConfirmTask task = WaitConfirmTask.waitConfirm(run);
            task.onConfirm.add(confirmed -> CONFIRMED_BY_SERVER.incrementAndGet());
            run.beginTask(task);
        }
    }

    /** Waits for a confirm when told to and does not end on one — so a second wait in the same run can be asked. */
    private static final class Rewaiter implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
            WaitConfirmCancelTask task = WaitConfirmCancelTask.waitConfirmCancel(run);
            task.onConfirm.add(confirmed -> CONFIRMS.incrementAndGet());
            task.onCancel.add(cancelled -> CANCELS.incrementAndGet());
            run.beginTask(task);
            return true;
        }
    }

    /** Runs until ended, doing nothing — a run for messages to be about. */
    private static final class Holder implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}
    }

    private static void register() {
        GameplayAbilities.resetForTests();
        for (AtomicInteger counter :
                List.of(CONFIRMS, CANCELS, CONFIRMED_BY_SERVER, WAITING_BEGUN, WAITING_ENDED, CANCELLED_ENDS)) {
            counter.set(0);
        }
        GameplayAbilities.register(CONFIRMER, Confirmer::new);
        GameplayAbilities.register(CONFIRM_WAITER, ConfirmWaiter::new);
        GameplayAbilities.register(HOLDER, Holder::new);
        GameplayAbilities.register(REWAITER, Rewaiter::new);
    }

    private record Fixture(Entity body, AbilitySystemComponent system, @Nullable ServerPlayer driver) {

        int handle(String ref) {
            var spec = system.abilityNamed(ref);
            return spec == null ? -1 : spec.handle();
        }

        boolean running(String ref) {
            var spec = system.abilityNamed(ref);
            return spec != null && spec.isActive();
        }
    }

    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity) {
        var instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("confirm_body");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(CONFIRMER, CONFIRM_WAITER, HOLDER, REWAITER));
            root.addComponent(system);
            return root;
        });
        return instance == null ? null : instance.root().getComponent(AbilitySystemComponent.class);
    }

    /** A body no player steers: the player's own confirm is heard here. */
    private static Fixture mob(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        return new Fixture(pig, system, null);
    }

    /** A body a player drives: the server waits for what the player's client sends. */
    private static Fixture driven(GameTestHelper helper) {
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        AbilitySystemComponent system = mountSystem(boat);
        assertTrue(helper, "the tree built", system != null);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
        return new Fixture(boat, system, driver);
    }

    private static void cleanUp(GameTestHelper helper, Fixture f) {
        if (f.driver() != null) {
            f.driver().stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(f.driver());
        }
        f.body().discard();
    }

    private static PredictionKey clientKey(int key) {
        return new PredictionKey(key, 0, false);
    }

    /**
     * <b>A confirm the player sent before the server's run reached its wait is not lost</b> — Unreal's
     * {@code CallOrAddReplicatedDelegate}: the cache kept it, and the wait that starts later hears it at once.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aConfirmThatArrivedBeforeTheWaitIsHeardWhenItStarts(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(CONFIRMER);
            f.system().serverTryActivateAbility(handle, false, clientKey(1_100), null);
            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM, handle, clientKey(1_100), clientKey(1_101));
            assertTrue(
                    helper,
                    "it is kept for the run",
                    f.system()
                            .replicatedData(handle, clientKey(1_100))
                            .event(GenericReplicatedEvent.GENERIC_CONFIRM)
                            .triggered());
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            assertEq(helper, "the wait heard it at once", 1, CONFIRMS.get());
            assertTrue(helper, "and the run went on to end", !f.running(CONFIRMER));
            assertTrue(
                    helper,
                    "and the confirm's own key was acknowledged",
                    f.system().isAcknowledged(1_101));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A confirm that comes while the server waits is heard then</b> — and until it comes the server is
     * waiting on the player; a cancel ends it as a cancel.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void theServerWaitsForThePlayersConfirmOrCancel(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(CONFIRMER);
            f.system().serverTryActivateAbility(handle, false, clientKey(1_200), null);
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            assertEq(helper, "nothing yet", 0, CONFIRMS.get() + CANCELS.get());
            assertTrue(
                    helper,
                    "and nothing the player's own buttons do here counts",
                    !f.system().isGenericConfirmBound());
            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM, handle, clientKey(1_200), clientKey(1_201));
            assertEq(helper, "the confirm is heard", 1, CONFIRMS.get());

            f.system().serverTryActivateAbility(handle, false, clientKey(1_210), null);
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CANCEL, handle, clientKey(1_210), clientKey(1_211));
            assertEq(helper, "and a cancel as a cancel", 1, CANCELS.get());
            assertEq(helper, "which cancelled the run", 1, CANCELLED_ENDS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A server run waiting on the player is cancelled when the player's run ends</b> — Unreal's
     * {@code SetRemoteInstanceHasEnded} with a real wait, not a stand-in: nothing is coming.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aServerWaitingOnTheConfirmIsCancelledWhenThePlayersRunEnds(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(CONFIRMER);
            f.system().serverTryActivateAbility(handle, false, clientKey(1_300), null);
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            f.system().serverEndAbility(handle, clientKey(1_300), PredictionKey.NONE);
            assertTrue(helper, "it stopped", !f.running(CONFIRMER));
            assertEq(helper, "cancelled, neither confirmed nor ended plainly", 1, CANCELLED_ENDS.get());
            assertEq(helper, "and the wait never answered", 0, CONFIRMS.get() + CANCELS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>On the copy the player steers, their own confirm is heard — once</b>: Unreal's
     * {@code LocalInputConfirm} tells what waits and forgets it, and the ability is told it is waiting on the
     * player's confirm and when it stops.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void thePlayersOwnConfirmIsHeardOnce(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            int handle = f.handle(CONFIRMER);
            assertTrue(helper, "it starts", f.system().tryActivateAbility(handle));
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            assertTrue(
                    helper, "the player's confirm is listened for", f.system().isGenericConfirmBound());
            assertEq(helper, "and the ability was told", 1, WAITING_BEGUN.get());
            f.system().inputConfirm();
            assertEq(helper, "the confirm is heard", 1, CONFIRMS.get());
            assertTrue(
                    helper,
                    "once: nothing listens any more",
                    !f.system().isGenericConfirmBound() && !f.system().isGenericCancelBound());
            assertEq(helper, "and the ability was told it stopped", 1, WAITING_ENDED.get());
            f.system().inputConfirm();
            assertEq(helper, "a second confirm is nobody's", 1, CONFIRMS.get());

            // And by the ability system itself, not only by the wait letting go: whatever is bound hears
            // one confirm and is forgotten (Unreal's LocalInputConfirm clears the list before telling it)
            AtomicInteger heard = new AtomicInteger();
            f.system().addGenericLocalConfirmCallback(heard::incrementAndGet);
            f.system().inputConfirm();
            f.system().inputConfirm();
            assertEq(helper, "a bound callback hears one confirm", 1, heard.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A wait that has its answer lets go of the other button</b>, even in a run that goes on — Unreal's
     * task ends itself ({@code EndTask}) once it has broadcast, and its {@code OnDestroy} unbinds both.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aWaitThatHasItsAnswerLetsGoOfTheOtherButton(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            int handle = f.handle(REWAITER);
            assertTrue(helper, "it starts", f.system().tryActivateAbility(handle));
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            f.system().inputConfirm();
            assertEq(helper, "the confirm is heard", 1, CONFIRMS.get());
            assertTrue(helper, "the run goes on", f.running(REWAITER));
            assertTrue(helper, "but the wait let go of the cancel", !f.system().isGenericCancelBound());
            f.system().inputCancel();
            assertEq(helper, "so a cancel now is nobody's", 0, CANCELS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A confirm is used up by the wait that heard it</b> — Unreal's {@code ConsumeGenericReplicatedEvent}:
     * a second wait later in the same run does not hear the old one again.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aConfirmIsUsedUpByTheWaitThatHeardIt(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(REWAITER);
            f.system().serverTryActivateAbility(handle, false, clientKey(1_600), null);
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM, handle, clientKey(1_600), clientKey(1_601));
            assertEq(helper, "the first wait heard it", 1, CONFIRMS.get());
            f.system().activation(handle).callCustomScriptEvent("wait", null);
            assertEq(helper, "the second does not hear it again", 1, CONFIRMS.get());
            assertTrue(
                    helper,
                    "it waits on the player instead",
                    f.system().activation(handle) != null && f.running(REWAITER));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** <b>Wait Confirm answers at once on the server</b>, whose run is not predicting. */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void waitConfirmAnswersAtOnceWhereNothingIsPredicted(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle(CONFIRM_WAITER)));
            assertEq(helper, "and is confirmed at once", 1, CONFIRMED_BY_SERVER.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>The last aim sent wins, a cancel clears it, and a late listener is still told</b> — Unreal's
     * {@code ServerSetReplicatedTargetData} / {@code …Cancelled} / {@code CallReplicatedTargetDataDelegatesIfSet},
     * the three timings of the cache a {@code Wait Target Data} stands on.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void theLastAimWinsACancelClearsItAndALateListenerIsTold(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(HOLDER);
            PredictionKey key = clientKey(1_400);
            f.system().serverTryActivateAbility(handle, false, key, null);
            TargetDataHandle first = TargetDataHandle.fromActors(List.of(f.body()), false);
            TargetDataHandle second = TargetDataHandle.fromActors(List.of(f.body(), f.body()), false);
            f.system().serverSetReplicatedTargetData(handle, key, first, GameplayTag.NONE, clientKey(1_401));
            f.system().serverSetReplicatedTargetData(handle, key, second, GameplayTag.NONE, clientKey(1_402));

            List<TargetDataHandle> told = new ArrayList<>();
            List<PredictionKey> under = new ArrayList<>();
            f.system().addTargetDataSetListener(handle, key, (data, tag) -> {
                told.add(data);
                under.add(f.system().scopedPredictionKey());
            });
            assertTrue(
                    helper,
                    "a listener that came late is told",
                    f.system().callReplicatedTargetDataDelegatesIfSet(handle, key));
            assertEq(helper, "the last aim sent", List.of(second), told);
            assertEq(helper, "under the key it was sent with", List.of(clientKey(1_402)), under);

            AtomicInteger cancelled = new AtomicInteger();
            f.system().addTargetDataCancelledListener(handle, key, cancelled::incrementAndGet);
            f.system().serverSetReplicatedTargetDataCancelled(handle, key, clientKey(1_403));
            AbilityReplicatedDataCache cache = f.system().replicatedData(handle, key);
            assertEq(helper, "a cancel is told", 1, cancelled.get());
            assertTrue(
                    helper,
                    "and clears what was sent",
                    cache.targetData().isEmpty() && !cache.targetConfirmed() && cache.targetCancelled());

            f.system().endAbility(handle);
            assertTrue(
                    helper, "what was sent about a run goes with it", f.system().replicatedData(handle, key) == null);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A message about a run that is not running is not kept</b> — ours: Unreal files it anyway, and an
     * entry for a run that ended (or that the server refused) is one nothing ever deletes.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aMessageAboutARunThatIsNotRunningIsNotKept(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            int handle = f.handle(HOLDER);
            f.system()
                    .serverSetReplicatedTargetData(
                            handle,
                            clientKey(1_500),
                            TargetDataHandle.fromActors(List.of(f.body()), false),
                            GameplayTag.NONE,
                            clientKey(1_501));
            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM, handle, clientKey(1_500), clientKey(1_502));
            assertTrue(
                    helper,
                    "nothing kept for a run that never started",
                    f.system().replicatedData(handle, clientKey(1_500)) == null);
            assertTrue(
                    helper,
                    "and the client's keys are settled all the same",
                    f.system().isAcknowledged(1_501) && f.system().isAcknowledged(1_502));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }
}
