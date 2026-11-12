package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.List;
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
 * <b>Which copy runs an ability, and how the server answers a client</b> — doc 41 §17.10, Unreal's
 * {@code TryActivateAbility} / {@code InternalServerTryActivateAbility} / {@code RemoteEndOrCancelAbility}.
 *
 * <p>The server's half, driven directly: a GameTest has no client, so what a client would send is
 * handed to the handler it would reach, and what the server would send back is read off the state it
 * leaves — which run is running under which key, and which keys it acknowledged. The client's half is
 * {@code es_mp_ability_net}'s.
 *
 * <p>Two bodies, the two answers to "is this copy steered here": a pig, whose AI is on the server, and a
 * boat a (mock) player is driving, which is steered from that player's client.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityNetGameTest {

    /** The mock player's batch: its player is removed at the end of every test that makes one. */
    private static final String MOCK_PLAYER = "esMockPlayer";
    /** The rest: their own batch, so the default one's layout — and its neighbours — stay as they were. */
    private static final String NET = "ability_net";

    private static final String PREDICTED = "estest:net_predicted";
    private static final String LOCAL_ONLY = "estest:net_local_only";
    private static final String SERVER_INITIATED = "estest:net_server_initiated";
    private static final String SERVER_ONLY = "estest:net_server_only";
    private static final String SERVER_STARTS = "estest:net_server_only_execution";
    private static final String SERVER_ENDS = "estest:net_server_only_termination";
    private static final String STUBBORN = "estest:net_no_remote_cancel";
    /** {@link #STUBBORN} on one instance kept for the grant. */
    private static final String STUBBORN_ONE = "estest:net_no_remote_cancel_one";
    /** {@link WaitsForPlayer} on one instance kept for the grant. */
    private static final String WAITS_ONE = "estest:net_waits_for_player_one";
    /** Server initiated, Per Execution, hearing its input. */
    private static final String HEARING = "estest:net_hearing";

    private static final String GATED = "estest:net_gated";
    private static final String WAITS_FOR_PLAYER = "estest:net_waits_for_player";
    private static final String TRIGGERED_PREDICTED = "estest:net_triggered_predicted";
    private static final String TRIGGERED_SERVER = "estest:net_triggered_server";
    private static final String EVENT = "event.net_probe";
    private static final String STUNNED = "state.stunned";

    private static final AtomicInteger ACTIVATIONS = new AtomicInteger();
    private static final AtomicInteger ENDS = new AtomicInteger();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();
    private static final AtomicInteger PRESSES = new AtomicInteger();

    private AbilityNetGameTest() {}

    /** One that runs until something ends it — so what ended it is the reading. */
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

    /** A task waiting on what the player's client has to send — Wait Target Data's server half. */
    private static final class WaitingOnPlayer implements AbilityTask {
        @Override
        public void cancel() {}

        @Override
        public boolean isWaitingOnRemotePlayerData() {
            return true;
        }
    }

    /** A task whose check of whether it waits on the player's data throws — a mod's that breaks. */
    private static final class WaitCheckBreaks implements AbilityTask {
        @Override
        public void cancel() {}

        @Override
        public boolean isWaitingOnRemotePlayerData() {
            throw new WaitCheckBroke();
        }
    }

    private static final class WaitCheckBroke extends IllegalStateException {
        WaitCheckBroke() {
            super("a check of whether it waits on the player's data that breaks");
        }
    }

    /** Runs until ended, counting the presses of its input it hears while it runs. */
    private static final class Hearing extends Waiting {
        @Override
        public void onInputPressed(AbilityActivation run) {
            PRESSES.incrementAndGet();
        }
    }

    /** One whose run waits on the player at once, as a server run of Wait Target Data does. */
    private static final class WaitsForPlayer extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.beginTask(new WaitingOnPlayer());
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    private static AbilitySettings net(
            NetExecutionPolicy execution, NetSecurityPolicy security, boolean respectsRemoteCancellation) {
        return AbilitySettings.NONE.withNet(new AbilityNetSettings(
                execution,
                security,
                respectsRemoteCancellation,
                false,
                false,
                InstancingPolicy.INSTANCED_PER_EXECUTION));
    }

    /** The same settings on one instance kept for the grant — one run at a time. */
    private static AbilitySettings perActor(AbilitySettings settings) {
        return settings.withNet(settings.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    private static void register() {
        GameplayAbilities.resetForTests();
        ACTIVATIONS.set(0);
        ENDS.set(0);
        CANCELLED_ENDS.set(0);
        GameplayAbilities.define(PREDICTED, Waiting::new);
        GameplayAbilities.define(
                LOCAL_ONLY, net(NetExecutionPolicy.LOCAL_ONLY, NetSecurityPolicy.CLIENT_OR_SERVER, true), Waiting::new);
        GameplayAbilities.define(
                SERVER_INITIATED,
                net(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER, true),
                Waiting::new);
        GameplayAbilities.define(
                SERVER_ONLY,
                net(NetExecutionPolicy.SERVER_ONLY, NetSecurityPolicy.CLIENT_OR_SERVER, true),
                Waiting::new);
        GameplayAbilities.define(
                SERVER_STARTS,
                net(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.SERVER_ONLY_EXECUTION, true),
                Waiting::new);
        GameplayAbilities.define(
                SERVER_ENDS,
                net(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.SERVER_ONLY_TERMINATION, true),
                Waiting::new);
        GameplayAbilities.define(
                STUBBORN,
                net(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER, false),
                Waiting::new);
        GameplayAbilities.define(
                STUBBORN_ONE,
                perActor(net(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER, false)),
                Waiting::new);
        GameplayAbilities.define(WAITS_ONE, perActor(AbilitySettings.NONE), WaitsForPlayer::new);
        PRESSES.set(0);
        GameplayAbilities.define(
                HEARING,
                net(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER, true),
                Hearing::new);
        GameplayAbilities.define(
                GATED,
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.parse(STUNNED), null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                Waiting::new);
        GameplayAbilities.define(WAITS_FOR_PLAYER, WaitsForPlayer::new);
        GameplayAbilities.define(
                TRIGGERED_PREDICTED, AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT)), Waiting::new);
        GameplayAbilities.define(
                TRIGGERED_SERVER,
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT))
                        .withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)),
                Waiting::new);
    }

    private record Fixture(Entity body, AbilitySystemComponent system, @Nullable ServerPlayer driver) {

        int handle(String ref) {
            var spec = system.abilityNamed(ref);
            return spec == null ? -1 : spec.handle();
        }

        @Nullable
        AbilityActivation run(String ref) {
            return system.activation(handle(ref));
        }

        boolean running(String ref) {
            var spec = system.abilityNamed(ref);
            return spec != null && spec.isActive();
        }
    }

    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity, String... granted) {
        var instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("net_body");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(granted));
            root.addComponent(system);
            return root;
        });
        return instance == null ? null : instance.root().getComponent(AbilitySystemComponent.class);
    }

    /** A body no player steers — its AI is here, so it runs everything here. */
    private static Fixture mob(GameTestHelper helper, BlockPos at, String... granted) {
        buildFloor(helper);
        var pig = pig(helper, at);
        AbilitySystemComponent system = mountSystem(pig, granted);
        assertTrue(helper, "the body's tree built with its ability system", system != null);
        assertTrue(helper, "and a body nobody steers is steered here", system.isLocallyControlled());
        return new Fixture(pig, system, null);
    }

    /** A body a player drives — steered from that player's client, not here. */
    private static Fixture driven(GameTestHelper helper, String... granted) {
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        AbilitySystemComponent system = mountSystem(boat, granted);
        assertTrue(helper, "the boat's tree built with its ability system", system != null);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
        assertTrue(helper, "and a body a player drives is not steered on the server", !system.isLocallyControlled());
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
     * <b>A body no player steers runs its abilities here</b>, whatever their policy — Unreal's
     * {@code IsLocallyControlled} for a pawn with no player controller is "am I the authority" — and
     * under a key the server made, because nobody predicted it.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aBodyNoPlayerSteersRunsItsAbilitiesHereUnderAServerKey(GameTestHelper helper) {
        register();
        Fixture f = mob(helper, new BlockPos(1, 2, 1), PREDICTED);
        assertTrue(helper, "a locally predicted ability starts", f.system().tryActivateAbility(f.handle(PREDICTED)));
        assertTrue(helper, "and runs here", f.running(PREDICTED));
        AbilityActivation run = f.run(PREDICTED);
        assertEq(helper, "as the authority", AbilityActivation.ActivationMode.AUTHORITY, run.mode());
        assertTrue(
                helper,
                "under a key the server made, " + run.activationKey(),
                run.activationKey().isServerInitiated());
        assertTrue(helper, "which no client can end: nobody here asked", !run.canBeEndedByOtherInstance());
        f.body().discard();
        helper.succeed();
    }

    /**
     * <b>A player's locally predicted ability is handed to their client</b> — Unreal's
     * {@code ClientTryActivateAbility}: asked on the server, it does not run here; the player's client
     * runs it and asks back. Refused outright when remote activation is not allowed.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aPlayersLocallyPredictedAbilityIsHandedToTheirClient(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED, LOCAL_ONLY);
        try {
            assertTrue(
                    helper,
                    "not refused without remote activation? it must be",
                    !f.system().tryActivateAbility(f.handle(PREDICTED), false));
            assertTrue(helper, "sent to the client", f.system().tryActivateAbility(f.handle(PREDICTED)));
            assertTrue(helper, "and not run here", !f.running(PREDICTED));
            assertTrue(
                    helper,
                    "nor one that only ever runs locally",
                    f.system().tryActivateAbility(f.handle(LOCAL_ONLY)) && !f.running(LOCAL_ONLY));
            assertEq(helper, "nothing ran on the server", 0, ACTIVATIONS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>A switched-off ability system sends nothing to its client to start</b> — it begins nothing while it is off,
     * and a start sent from it would be one it had let go of. Ours: Unreal's component switch does not touch abilities.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffAbilitySystemSendsNothingToStart(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED);
        try {
            f.system().setEnabled(false);
            assertTrue(helper, "⭐ not sent to the client", !f.system().tryActivateAbility(f.handle(PREDICTED)));
            f.system().setEnabled(true);
            assertTrue(helper, "switched on, it is", f.system().tryActivateAbility(f.handle(PREDICTED)));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A server-initiated ability runs here first</b>, under a key the server made, and its run may be
     * ended by the client's (Unreal's {@code bServerRespectsRemoteAbilityCancellation}, on by default).
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aServerInitiatedAbilityRunsHereUnderItsOwnKey(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, SERVER_INITIATED, SERVER_ONLY);
        try {
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle(SERVER_INITIATED)));
            AbilityActivation run = f.run(SERVER_INITIATED);
            assertTrue(helper, "here", run != null && f.running(SERVER_INITIATED));
            assertEq(helper, "as the authority", AbilityActivation.ActivationMode.AUTHORITY, run.mode());
            assertTrue(helper, "under the server's key", run.activationKey().isServerInitiated());
            assertTrue(helper, "and the client's run may end it", run.canBeEndedByOtherInstance());
            assertTrue(
                    helper,
                    "a server-only one runs here too",
                    f.system().tryActivateAbility(f.handle(SERVER_ONLY)) && f.running(SERVER_ONLY));
            assertTrue(
                    helper,
                    "and nothing the client ends reaches it: the client never ran it",
                    !f.run(SERVER_ONLY).canBeEndedByOtherInstance());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>The server runs what a client predicted under the client's key, and acknowledges it</b> —
     * Unreal's {@code InternalServerTryActivateAbility}: a window under the key the request carried, the
     * run started under that same key (so everything both sides file under it matches), and the key in
     * the ring the owner's client reads when the window closes.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void theServerRunsWhatTheClientPredictedUnderItsKeyAndAcknowledgesIt(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED);
        try {
            f.system().serverTryActivateAbility(f.handle(PREDICTED), false, clientKey(777), null);
            AbilityActivation run = f.run(PREDICTED);
            assertTrue(helper, "it runs on the server", run != null && f.running(PREDICTED));
            assertEq(helper, "as the authority", AbilityActivation.ActivationMode.AUTHORITY, run.mode());
            assertEq(helper, "under the client's key", clientKey(777), run.activationKey());
            assertTrue(helper, "which the client's end may end", run.canBeEndedByOtherInstance());
            assertTrue(helper, "and the key was acknowledged", f.system().isAcknowledged(777));
            assertTrue(
                    helper,
                    "with nothing left in force once the window closed",
                    !f.system().scopedPredictionKey().isValidKey());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>What the security policy forbids is refused before anything is opened</b>, and so never
     * acknowledged — Unreal refuses {@code ServerOnlyExecution} ahead of its window — while what the
     * gates refuse is refused inside the window, and is.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aForbiddenRequestIsNeverAcknowledgedAndARefusedOneIs(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, SERVER_STARTS, GATED);
        try {
            f.system().serverTryActivateAbility(f.handle(SERVER_STARTS), false, clientKey(801), null);
            assertTrue(helper, "a client may not start a server-only-execution ability", !f.running(SERVER_STARTS));
            assertTrue(helper, "and its key is not acknowledged", !f.system().isAcknowledged(801));

            f.system().addLooseTag(GameplayTag.of(STUNNED));
            f.system().serverTryActivateAbility(f.handle(GATED), false, clientKey(802), null);
            assertTrue(helper, "a gate refused the other", !f.running(GATED));
            assertTrue(
                    helper,
                    "and that key is acknowledged all the same, as Unreal's",
                    f.system().isAcknowledged(802));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A client's end stops only the run started under its key</b> — Unreal's
     * {@code RemoteEndOrCancelAbility} compares activation keys, so an end that is late for one run
     * cannot stop the next — and the end's own key is acknowledged.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aClientsEndStopsOnlyTheRunStartedUnderItsKey(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED);
        try {
            int handle = f.handle(PREDICTED);
            f.system().serverTryActivateAbility(handle, false, clientKey(900), null);
            f.system().serverEndAbility(handle, clientKey(899), PredictionKey.NONE);
            assertTrue(helper, "an end for another run changes nothing", f.running(PREDICTED));
            f.system().serverEndAbility(handle, new PredictionKey(900, 0, true), PredictionKey.NONE);
            assertTrue(helper, "nor one naming a server key with the same number", f.running(PREDICTED));

            f.system().serverEndAbility(handle, clientKey(900), clientKey(905));
            assertTrue(helper, "the right one ends it", !f.running(PREDICTED));
            assertEq(helper, "once", 1, ENDS.get());
            assertEq(helper, "as an end, not a cancellation", 0, CANCELLED_ENDS.get());
            assertTrue(
                    helper, "and the end's own key was acknowledged", f.system().isAcknowledged(905));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A Per Execution ability the client predicts twice runs twice on the server</b>, each run under the key its
     * request carried — and an end or a cancel stops only the run it names: Unreal matches each instance's activation
     * key ({@code AbilitySystemComponent_Abilities.cpp:2181-2208}).
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void twoPredictedRunsOfOneGrantAreToldApartByTheirKeys(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED);
        try {
            int handle = f.handle(PREDICTED);
            f.system().serverTryActivateAbility(handle, false, clientKey(1001), null);
            f.system().serverTryActivateAbility(handle, false, clientKey(1002), null);
            var runs = f.system().activations(handle);
            assertEq(helper, "both run", 2, runs.size());
            assertTrue(
                    helper,
                    "each under its own key",
                    runs.get(0).activationKey().equals(clientKey(1001))
                            && runs.get(1).activationKey().equals(clientKey(1002)));

            f.system().serverEndAbility(handle, clientKey(1001), PredictionKey.NONE);
            runs = f.system().activations(handle);
            assertTrue(
                    helper,
                    "the first one's end stops the first alone",
                    runs.size() == 1 && runs.get(0).activationKey().equals(clientKey(1002)));
            f.system().serverCancelAbility(handle, clientKey(1002));
            assertTrue(helper, "and the second one's cancel stops it", !f.running(PREDICTED));
            assertEq(helper, "two ends", 2, ENDS.get());
            assertEq(helper, "the second a cancellation", 1, CANCELLED_ENDS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** And a Per Actor one asked for while it runs is refused, its run left as it was. */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aPerActorAbilityAskedForWhileItRunsIsRefused(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, STUBBORN_ONE);
        try {
            int handle = f.handle(STUBBORN_ONE);
            f.system().serverTryActivateAbility(handle, false, clientKey(1101), null);
            f.system().serverTryActivateAbility(handle, false, clientKey(1102), null);
            var runs = f.system().activations(handle);
            assertTrue(
                    helper,
                    "one run, the first",
                    runs.size() == 1 && runs.get(0).activationKey().equals(clientKey(1101)));
            assertTrue(
                    helper,
                    "on the grant's one instance",
                    runs.get(0) == f.system().primaryInstance(handle));
            assertEq(helper, "and the body ran once", 1, ACTIVATIONS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Actor instance's next run does not inherit the last one's ended other half</b> — Unreal's
     * {@code PreActivate} resets {@code RemoteInstanceEnded} ({@code GameplayAbility.cpp:970}). Left set, the next run
     * of a body waiting on its player would be cancelled the moment it began to wait.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aKeptInstancesNextRunForgetsTheLastRunsOtherHalf(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, WAITS_ONE);
        try {
            int handle = f.handle(WAITS_ONE);
            f.system().serverTryActivateAbility(handle, false, clientKey(1201), null);
            assertTrue(helper, "it waits on its player", f.running(WAITS_ONE));
            f.system().serverEndAbility(handle, clientKey(1201), PredictionKey.NONE);
            assertTrue(
                    helper,
                    "the player's run ended, so this one, waiting on it, was cancelled",
                    !f.running(WAITS_ONE) && CANCELLED_ENDS.get() == 1);

            f.system().serverTryActivateAbility(handle, false, clientKey(1202), null);
            assertTrue(helper, "⭐ the next run waits on its player as the first did", f.running(WAITS_ONE));
            assertEq(helper, "nothing more was cancelled", 1, CANCELLED_ENDS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>The owner's client tells its runs of one grant apart by their keys</b> — a server-initiated Per Execution
     * ability the server started twice runs twice there, each under the key it came with: a press reaches both, the
     * other side's end and a refusal each stop only the run they name ({@code AbilitySystemComponent_Abilities.cpp:2181-2208,
     * 2324-2332, 2914-2935}).
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void theOwnersClientTellsItsRunsApartByTheirKeys(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Copy owner = AbilityCopies.loaded(new AbilityCopies.Copy(true));
        int handle = server.grantAbility(GameplayAbilities.def(HEARING), 1, 5);
        AbilityCopies.tell(server, owner);
        PredictionKey first = new PredictionKey(1301, 0, true);
        PredictionKey second = new PredictionKey(1302, 0, true);

        owner.clientActivateAbilitySucceed(handle, first, null);
        owner.clientActivateAbilitySucceed(handle, second, null);
        assertEq(helper, "both runs started here", 2, owner.activations(handle).size());
        owner.abilityLocalInputPressed(5);
        assertEq(helper, "a press reached both", 2, PRESSES.get());

        owner.remoteEndOrCancelAbility(handle, first, false);
        var left = owner.activations(handle);
        assertTrue(
                helper,
                "⭐ the first one's end stopped the first alone",
                left.size() == 1 && left.get(0).activationKey().equals(second));
        owner.clientActivateAbilityFailed(handle, second.current());
        assertTrue(
                helper,
                "and a refusal of the second stopped it",
                owner.activations(handle).isEmpty() && !owner.ability(handle).isActive());
        assertEq(helper, "two ends, neither a cancellation", 2, ENDS.get());
        assertEq(helper, "none cancelled", 0, CANCELLED_ENDS.get());
        helper.succeed();
    }

    /** <b>A client's cancel is a cancellation</b> on the server's run too. */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aClientsCancelCancelsTheServersRun(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, PREDICTED);
        try {
            int handle = f.handle(PREDICTED);
            f.system().serverTryActivateAbility(handle, false, clientKey(910), null);
            f.system().serverCancelAbility(handle, clientKey(910));
            assertTrue(helper, "it stopped", !f.running(PREDICTED));
            assertEq(helper, "cancelled", 1, CANCELLED_ENDS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>What only the server may end, a client cannot</b> ({@code ServerOnlyTermination}); and a run
     * whose ability does not respect the client's cancellation goes on — told only that its other half
     * is gone.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void whatOnlyTheServerMayEndOutlivesTheClientsEnd(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, SERVER_ENDS, STUBBORN);
        try {
            f.system().serverTryActivateAbility(f.handle(SERVER_ENDS), false, clientKey(920), null);
            f.system().serverEndAbility(f.handle(SERVER_ENDS), clientKey(920), PredictionKey.NONE);
            f.system().serverCancelAbility(f.handle(SERVER_ENDS), clientKey(920));
            assertTrue(helper, "a server-only-termination ability is not ended by a client", f.running(SERVER_ENDS));
            assertTrue(
                    helper,
                    "nor even told its other half ended",
                    !f.run(SERVER_ENDS).hasRemoteInstanceEnded());

            f.system().serverTryActivateAbility(f.handle(STUBBORN), false, clientKey(921), null);
            f.system().serverEndAbility(f.handle(STUBBORN), clientKey(921), PredictionKey.NONE);
            assertTrue(helper, "one that does not respect remote cancellation runs on", f.running(STUBBORN));
            assertTrue(
                    helper,
                    "knowing its client's run has ended",
                    f.run(STUBBORN).hasRemoteInstanceEnded());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A run waiting on the player's data is cancelled when the player's run ends</b> — Unreal's
     * {@code SetRemoteInstanceHasEnded}: nothing is coming. And the other order: a task that starts
     * waiting after the client's run already ended cancels the run on the spot.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aRunWaitingOnThePlayerIsCancelledWhenTheirRunEnds(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, WAITS_FOR_PLAYER, STUBBORN);
        try {
            f.system().serverTryActivateAbility(f.handle(WAITS_FOR_PLAYER), false, clientKey(930), null);
            assertTrue(helper, "it waits", f.running(WAITS_FOR_PLAYER));
            f.system().remoteEndOrCancelAbility(f.handle(WAITS_FOR_PLAYER), clientKey(930), false);
            assertTrue(helper, "and is cancelled when the client's run ends", !f.running(WAITS_FOR_PLAYER));
            assertEq(helper, "as a cancellation", 1, CANCELLED_ENDS.get());

            // a run the client's end cannot stop, which starts waiting after that end arrived
            f.system().serverTryActivateAbility(f.handle(STUBBORN), false, clientKey(931), null);
            AbilityActivation stubborn = f.run(STUBBORN);
            f.system().serverEndAbility(f.handle(STUBBORN), clientKey(931), PredictionKey.NONE);
            assertTrue(helper, "still running", f.running(STUBBORN));
            stubborn.beginTask(new WaitingOnPlayer());
            stubborn.notifyTaskWaitingOnPlayerData();
            assertTrue(helper, "until it waits on a player who has already stopped", !f.running(STUBBORN));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>A task whose check of whether it waits on the player throws is a no, and the run still hears the player's
     * end</b> — the task after it, which does wait, cancels the run; said once by the ability, where the throw used to come
     * out of the player's end and leave the run neither ended nor cancelled.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aTaskWhoseCheckOfWaitingOnThePlayerThrowsIsANo(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, STUBBORN);
        try {
            f.system().serverTryActivateAbility(f.handle(STUBBORN), false, clientKey(940), null);
            AbilityActivation run = f.run(STUBBORN);
            run.beginTask(new WaitCheckBreaks());
            run.beginTask(new WaitingOnPlayer());
            boolean threw = false;
            try {
                f.system().serverEndAbility(f.handle(STUBBORN), clientKey(940), PredictionKey.NONE);
            } catch (RuntimeException | Error unexpected) {
                threw = true;
            }
            assertTrue(
                    helper,
                    "⭐ nothing came out of the player's end, and the run waiting on them was cancelled",
                    !threw && !f.running(STUBBORN));
            assertTrue(
                    helper,
                    "the check said by its ability",
                    com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                            "ability-task-check-threw-server-" + STUBBORN + "#" + WaitCheckBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A trigger starts an ability only where it may run</b> — Unreal's
     * {@code HasNetworkAuthorityToActivateTriggeredAbility}: an event only the server sees does not start
     * a player's locally predicted ability (their client starts it, or it is marked server-initiated),
     * and does start a server-initiated one.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aTriggerStartsAnAbilityOnlyWhereItMayRun(GameTestHelper helper) {
        register();
        Fixture f = driven(helper, TRIGGERED_PREDICTED, TRIGGERED_SERVER);
        try {
            int answered =
                    f.system().handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT), f.body(), f.body(), 1f));
            assertEq(helper, "one ability answered", 1, answered);
            assertTrue(helper, "not the locally predicted one", !f.running(TRIGGERED_PREDICTED));
            // ⚠️ Not even tried: the activation would refuse it too (a second gate), and saying why every
            // time the server saw such an event would be the only thing that told the two apart
            assertTrue(
                    helper,
                    "which the server did not even try to start",
                    !com.lowdragmc.entitystudio.core.util.WarnOnce.said("ability-not-local-" + TRIGGERED_PREDICTED));
            assertTrue(helper, "the server-initiated one", f.running(TRIGGERED_SERVER));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>The owner's client is told the grants, and what waited for one runs when it arrives</b> —
     * Unreal's owner-only {@code ActivatableAbilities} and {@code OnRep_ActivateAbilities}: the
     * server's handles are the client's, a grant the server takes back ends the client's run of it, and
     * an activation the server sent before its grant arrived gets its second chance — once.
     *
     * <p>⚠️ Read into a second ability system through the same field the owner's client reads, because
     * a GameTest has no client; what that client then does with a grant is {@code es_mp_ability_net}'s.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void theGrantsReachTheOwnerAndWhatWaitedForOneRuns(GameTestHelper helper) {
        register();
        Fixture server = mob(helper, new BlockPos(1, 2, 1), PREDICTED, SERVER_INITIATED);
        Fixture owner = mob(helper, new BlockPos(3, 2, 3));
        int handle = server.handle(PREDICTED);

        owner.system().clientTryActivateAbility(handle);
        owner.system().clientActivateAbilitySucceed(4040, PredictionKey.NONE, null);
        assertEq(
                helper,
                "two activations wait for grants that have not arrived",
                2,
                owner.system().pendingActivationCount());

        copyOwnerState(server.system(), owner.system());
        assertEq(
                helper,
                "the owner holds the server's grants",
                server.system().abilities().size(),
                owner.system().abilities().size());
        assertTrue(
                helper,
                "under the server's handles",
                owner.system().ability(handle) != null
                        && owner.system().ability(handle).def().id().equals(PREDICTED));
        assertTrue(helper, "and the one that waited for it ran", owner.running(PREDICTED));
        assertEq(
                helper,
                "the one whose grant never came was given up on",
                0,
                owner.system().pendingActivationCount());

        server.system().revokeAbility(handle);
        copyOwnerState(server.system(), owner.system());
        assertTrue(helper, "a grant taken back is gone", owner.system().ability(handle) == null);
        assertEq(helper, "and its run was ended", 1, ENDS.get());
        // Unreal's OnRemoveAbility on both copies (AbilitySystemComponent_Abilities.cpp:645-650, PreReplicatedRemove)
        assertEq(helper, "⚠️ not cancelled, as revokeAbility ends the server's run", 0, CANCELLED_ENDS.get());
        server.body().discard();
        owner.body().discard();
        helper.succeed();
    }

    /**
     * <b>An acknowledgement lets go of what was predicted under the key</b> — Unreal's ring
     * ({@code FReplicatedPredictionKeyItem::OnRep}): the key and what depends on it are caught up, and a
     * key further back than {@code MaxStaleKeysBeforeAck} is dropped without running anything.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anAcknowledgementLetsGoOfWhatWasPredicted(GameTestHelper helper) {
        register();
        Fixture server = mob(helper, new BlockPos(1, 2, 1), PREDICTED);
        Fixture owner = mob(helper, new BlockPos(3, 2, 3));
        AtomicInteger caughtUp = new AtomicInteger();
        AtomicInteger stale = new AtomicInteger();
        int key = 60_000;
        PredictionKeyDelegates.newCaughtUpDelegate(key, caughtUp::incrementAndGet);
        PredictionKeyDelegates.newRejectOrCaughtUpDelegate(
                key - AbilitySystemComponent.MAX_STALE_KEYS - 1, stale::incrementAndGet);
        PredictionKeyDelegates.newCaughtUpDelegate(key - 3, caughtUp::incrementAndGet);
        try {
            server.system().serverTryActivateAbility(server.handle(PREDICTED), false, clientKey(key), null);
            copyOwnerState(server.system(), owner.system());
            assertEq(helper, "the acknowledged key was caught up, and nothing else", 1, caughtUp.get());
            assertTrue(
                    helper,
                    "a key further back than the lag allows is forgotten",
                    !PredictionKeyDelegates.isPending(key - AbilitySystemComponent.MAX_STALE_KEYS - 1));
            assertEq(helper, "without running what it held", 0, stale.get());
            assertTrue(
                    helper,
                    "a recent one waits for its own acknowledgement",
                    PredictionKeyDelegates.isPending(key - 3));
        } finally {
            PredictionKeyDelegates.clear();
            server.body().discard();
            owner.body().discard();
        }
        helper.succeed();
    }

    /** What the owner's client would be sent, read into {@code owner} — the owner-only fields alone. */
    private static void copyOwnerState(AbilitySystemComponent from, AbilitySystemComponent owner) {
        var schema = from.stateSchema();
        ESStateBytes bytes = new ESStateBytes();
        schema.write(from, schema.ownerMask(), bytes);
        schema.read(owner, schema.ownerMask(), ESStateBytes.reading(bytes.toByteArray()));
    }
}
