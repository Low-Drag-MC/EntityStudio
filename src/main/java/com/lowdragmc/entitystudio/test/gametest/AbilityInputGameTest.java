package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputPressTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitNetSyncTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The input a grant answers to, Unreal's {@code InputID}: a press starts what is not running and tells what
 * is, the confirm input goes to what waits on it, a block stops an input starting anything, and the input tasks
 * wait for it — on the owner's client for its own press, on the server for the client's word.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityInputGameTest {

    private static final String BATCH = "ability_input";
    private static final String CHARGE = "estest:input_charge";
    private static final String START_OVER = "estest:input_start_over";
    private static final String SERVER_BEGUN = "estest:input_server_begun";
    private static final AtomicInteger PRESSES = new AtomicInteger();
    private static final AtomicInteger RELEASES = new AtomicInteger();

    private AbilityInputGameTest() {}

    /** An ability that runs until ended and counts what its input hooks hear. */
    private static AbilityDef charge() {
        PRESSES.set(0);
        RELEASES.set(0);
        return GameplayAbilities.register(CHARGE, AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void onInputPressed(AbilityActivation run) {
                PRESSES.incrementAndGet();
            }

            @Override
            public void onInputReleased(AbilityActivation run) {
                RELEASES.incrementAndGet();
            }
        });
    }

    /**
     * A press starts every grant answering to it, and tells the ones running: Unreal's
     * {@code AbilityLocalInputPressed}. A release tells them and never starts anything.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPressStartsWhatAnswersToItAndTellsWhatRuns(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        int first = body.grantAbility(def, 1, 3);
        int second = body.grantAbility(def, 1, 3);
        int other = body.grantAbility(def, 1, 4);

        body.abilityLocalInputPressed(3);
        assertTrue(
                helper,
                "both grants on the input started",
                body.ability(first).isActive() && body.ability(second).isActive());
        assertTrue(
                helper, "the one on another input did not", !body.ability(other).isActive());
        assertTrue(helper, "and the input is held", body.ability(first).isInputPressed());
        assertEq(helper, "starting is not a press they hear", 0, PRESSES.get());

        body.abilityLocalInputPressed(3);
        assertEq(helper, "running, each hears the press", 2, PRESSES.get());
        body.abilityLocalInputReleased(3);
        assertEq(helper, "and the release", 2, RELEASES.get());
        assertTrue(helper, "which lets go of the input", !body.ability(first).isInputPressed());

        body.endAbility(first);
        body.endAbility(second);
        body.abilityLocalInputReleased(3);
        assertTrue(helper, "a release starts nothing", !body.ability(first).isActive());
        assertEq(helper, "and tells nothing that is not running", 2, RELEASES.get());

        body.grantAbility(def, 1);
        assertEq(
                helper,
                "the grants on an input are found by it",
                2,
                body.findAllAbilitySpecsFromInputID(3).size());
        assertTrue(
                helper,
                "and no input is no input: -1 finds nothing",
                body.findAllAbilitySpecsFromInputID(-1).isEmpty());
        helper.succeed();
    }

    /**
     * An ability set grants each row bound to its input, as Unreal's {@code UGameplayAbilitySet::GiveAbilities}:
     * level 1, the row's input, in order; a row naming nothing the library has is skipped rather than failing the
     * rest; and only the server grants, so a client's copy of the same tree is given nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAbilitySetGrantsEachRowOnItsInput(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySetDef set = AbilitySetDef.of(
                "estest:input_set",
                new AbilitySetDef.Entry(CHARGE, 3),
                new AbilitySetDef.Entry("estest:no_such_ability", 3),
                new AbilitySetDef.Entry(CHARGE, AbilitySpec.NO_INPUT),
                new AbilitySetDef.Entry(CHARGE, 3));
        var library = withAbilitySets(clipLibrary(), ref -> set.id().equals(ref) ? set : null);

        AbilitySystemComponent body = new AbilitySystemComponent();
        body.setAbilitySetRefs(List.of(set.id()));
        adopt(library, body);
        assertEq(
                helper,
                "every row the library has was granted, and only those",
                3,
                body.abilities().size());
        assertEq(
                helper,
                "the two on input 3 are found by it",
                2,
                body.findAllAbilitySpecsFromInputID(3).size());
        assertEq(
                helper,
                "the row with no input is on none",
                AbilitySpec.NO_INPUT,
                body.abilities().get(1).inputId());
        assertTrue(
                helper,
                "each at level 1, as Unreal's set gives them",
                body.abilities().stream()
                        .allMatch(spec -> spec.level() == 1 && spec.def().id().equals(def.id())));

        body.abilityLocalInputPressed(3);
        assertEq(helper, "and the input starts what the set bound to it", 2, (int)
                body.findAllAbilitySpecsFromInputID(3).stream()
                        .filter(AbilitySpec::isActive)
                        .count());
        assertTrue(
                helper,
                "and not the grant on no input",
                !body.abilities().get(1).isActive());

        Copy client = new Copy(true);
        client.setAbilitySetRefs(List.of(set.id()));
        adopt(library, client);
        assertTrue(
                helper,
                "a client's copy grants nothing — the server's grants reach it",
                client.abilities().isEmpty());
        helper.succeed();
    }

    /**
     * An input tag reaches the grants answering to it — Lyra's {@code AbilityInputTagPressed}: a press starts what is
     * not running and tells what is; a release tells and starts nothing. Only the very tag: a tag under it is another
     * key. Nothing at all while the body holds {@code state.ability_input_blocked}. Whether it is down is known while it
     * is, and the grants are found by it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anInputTagReachesTheGrantsAnsweringToItExactly(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        GameplayTag attack = GameplayTag.of("input.estest_tag.attack");
        GameplayTag heavy = GameplayTag.of("input.estest_tag.attack.heavy");
        int light =
                body.grantAbility(AbilitySpec.Grant.of(def).withDynamicSpecSourceTags(GameplayTagContainer.of(attack)));
        int strong =
                body.grantAbility(AbilitySpec.Grant.of(def).withDynamicSpecSourceTags(GameplayTagContainer.of(heavy)));

        body.abilityInputTagPressed(heavy);
        assertTrue(helper, "the heavy's grant started", body.ability(strong).isActive());
        assertTrue(
                helper,
                "⭐ not the attack's: a tag under it is another key",
                !body.ability(light).isActive());
        assertTrue(
                helper,
                "it is down",
                body.isInputTagHeld(heavy) && body.ability(strong).isInputPressed());
        assertEq(helper, "starting is not a press it hears", 0, PRESSES.get());
        body.abilityInputTagReleased(heavy);
        assertEq(helper, "running, it hears the release", 1, RELEASES.get());
        assertTrue(
                helper,
                "and it is up",
                !body.isInputTagHeld(heavy) && !body.ability(strong).isInputPressed());
        body.abilityInputTagPressed(heavy);
        assertEq(helper, "and a press", 1, PRESSES.get());
        body.abilityInputTagReleased(heavy);

        body.endAbility(strong);
        body.abilityInputTagReleased(heavy);
        assertTrue(helper, "a release starts nothing", !body.ability(strong).isActive());

        body.addLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        body.abilityInputTagPressed(attack);
        assertTrue(
                helper,
                "⭐ input blocked: the press reaches nothing",
                !body.ability(light).isActive() && !body.isInputTagHeld(attack));
        body.removeLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        body.abilityInputTagPressed(attack);
        assertTrue(helper, "unblocked, it starts", body.ability(light).isActive());

        assertEq(
                helper,
                "the grants on a tag are found by it",
                1,
                body.findAllAbilitySpecsFromInputTag(attack).size());
        assertTrue(
                helper,
                "and none by a tag nothing answers to",
                body.findAllAbilitySpecsFromInputTag(GameplayTag.of("input.estest_tag.nothing"))
                        .isEmpty());
        helper.succeed();
    }

    /**
     * The confirm tag goes to what waits on a confirm, as the confirm input id does, and starts nothing then; with
     * nothing waiting it is an ordinary tag. The cancel tag likewise. Either can be set to another tag.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theConfirmTagGoesToWhatWaitsOnAConfirm(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        int onConfirm = body.grantAbility(AbilitySpec.Grant.of(def)
                .withDynamicSpecSourceTags(GameplayTagContainer.of(EsGameplayTags.INPUT_CONFIRM)));
        int[] heard = new int[2];
        body.addGenericLocalConfirmCallback(() -> heard[0]++);
        body.addGenericLocalCancelCallback(() -> heard[1]++);

        body.abilityInputTagPressed(EsGameplayTags.INPUT_CONFIRM);
        assertEq(helper, "⭐ the confirm went to what waited", 1, heard[0]);
        assertTrue(helper, "and started nothing", !body.ability(onConfirm).isActive());
        body.abilityInputTagReleased(EsGameplayTags.INPUT_CONFIRM);
        body.abilityInputTagPressed(EsGameplayTags.INPUT_CANCEL);
        assertEq(helper, "the cancel likewise", 1, heard[1]);

        body.abilityInputTagPressed(EsGameplayTags.INPUT_CONFIRM);
        assertTrue(
                helper,
                "nothing waiting: an ordinary tag",
                body.ability(onConfirm).isActive());
        assertEq(helper, "and told nobody", 1, heard[0]);

        GameplayTag other = GameplayTag.of("input.estest_tag.accept");
        body.setGenericConfirmInputTag(other);
        body.addGenericLocalConfirmCallback(() -> heard[0]++);
        body.abilityInputTagPressed(other);
        assertEq(helper, "set to another tag, that one confirms", 2, heard[0]);
        helper.succeed();
    }

    /**
     * The Ability System's own list grants each row as an ability set's row is — its input id and its input tags — so
     * a key reaches a grant the list gave.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theAbilitySystemsOwnRowsGrantWithTheirInputs(GameTestHelper helper) {
        AbilityDef def = charge();
        GameplayTag skill = GameplayTag.of("input.estest_tag.skill");
        AbilitySystemComponent body = new AbilitySystemComponent();
        body.setAbilityEntries(List.of(
                new AbilitySetDef.Entry(CHARGE, 5, GameplayTagContainer.of(skill)),
                new AbilitySetDef.Entry(CHARGE, AbilitySpec.NO_INPUT)));
        adopt(clipLibrary(), body);
        assertEq(helper, "both rows granted", 2, body.abilities().size());
        assertEq(
                helper,
                "the first on its input id",
                1,
                body.findAllAbilitySpecsFromInputID(5).size());
        assertEq(
                helper,
                "and on its tag",
                1,
                body.findAllAbilitySpecsFromInputTag(skill).size());
        body.abilityInputTagPressed(skill);
        assertTrue(
                helper,
                "⭐ the tag starts it",
                body.findAllAbilitySpecsFromInputTag(skill).getFirst().isActive());
        assertTrue(
                helper, "and not the row on nothing", !body.abilities().get(1).isActive());
        assertEq(
                helper,
                "the rows read back as written",
                def.id(),
                body.abilityEntries().getFirst().ability());
        helper.succeed();
    }

    private static void adopt(ESAssets library, AbilitySystemComponent system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        PrefabInstance.in(library).editor(true).adopt(root);
    }

    /**
     * <b>A server signal for a run that waits on its grant is kept</b> — the activation the server told of starts
     * when the grant arrives, and a Wait Net Sync in it waits for the signal sent meanwhile; one for a run that is
     * neither running nor coming is dropped.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSignalForARunWaitingOnItsGrantIsKept(GameTestHelper helper) {
        Copy owner = loaded(new Copy(true));
        PredictionKey key = new PredictionKey(71_000, 0, true);
        owner.clientActivateAbilitySucceed(4242, key, null);
        assertEq(helper, "the activation waits for its grant", 1, owner.pendingActivationCount());
        owner.clientSetReplicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, 4242, key);
        var kept = owner.replicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, 4242, key);
        assertTrue(helper, "its signal is kept for it", kept != null && kept.triggered());
        owner.clientSetReplicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, 4343, key);
        assertTrue(
                helper,
                "one for no run at all is not",
                owner.replicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, 4343, key) == null);
        helper.succeed();
    }

    /**
     * <b>The confirm input goes to what waits on a confirm</b> — Unreal's {@code GenericConfirmInputID}: while
     * something listens it is the confirm, and nothing on that input starts; while nothing does it is an input.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theConfirmInputGoesToWhatWaitsOnIt(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        int handle = body.grantAbility(def, 1, 7);
        body.setGenericConfirmInputId(7);
        AtomicInteger confirmed = new AtomicInteger();
        body.addGenericLocalConfirmCallback(confirmed::incrementAndGet);

        body.abilityLocalInputPressed(7);
        assertEq(helper, "the waiting confirm heard it", 1, confirmed.get());
        assertTrue(
                helper,
                "and the grant on that input did not start",
                !body.ability(handle).isActive());
        body.abilityLocalInputPressed(7);
        assertTrue(
                helper,
                "with nothing waiting it is an ordinary input",
                body.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * A blocked input starts nothing, and still reaches what runs: Unreal checks the block where an activation is
     * asked for ({@code UGameplayAbility::CanActivateAbility}), not where the press arrives. The owner's client is
     * told the blocks, and each grant's input.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockedInputStartsNothingButStillReachesWhatRuns(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy owner = loaded(new Copy(true));
        int running = server.grantAbility(def, 1, 3);
        int idle = server.grantAbility(def, 1, 3);
        assertTrue(helper, "one is running before the block", server.tryActivateAbility(running));

        server.blockAbilityByInputId(3);
        server.blockAbilityByInputId(3);
        server.abilityLocalInputPressed(3);
        assertTrue(
                helper,
                "the blocked input starts nothing",
                !server.ability(idle).isActive());
        assertEq(helper, "and says why", "its input is blocked", server.whyNotActivate(idle));
        assertEq(helper, "but the running one still heard the press", 1, PRESSES.get());

        tell(server, owner);
        assertTrue(helper, "the owner is told the block", owner.isAbilityInputBlocked(3));
        assertEq(
                helper,
                "and each grant's input",
                2,
                owner.findAllAbilitySpecsFromInputID(3).size());

        server.unblockAbilityByInputId(3);
        assertTrue(helper, "one block of two taken off still blocks", server.isAbilityInputBlocked(3));
        server.unblockAbilityByInputId(3);
        tell(server, owner);
        assertTrue(helper, "both off, it is free", !server.isAbilityInputBlocked(3) && !owner.isAbilityInputBlocked(3));
        server.abilityLocalInputPressed(3);
        assertTrue(helper, "and starts what answers to it", server.ability(idle).isActive());
        helper.succeed();
    }

    /**
     * <b>The input tasks, where the input is</b> — a body steered here hears its own presses: Wait Input Release
     * fires on the release, Wait Input Press with the test fires at once while held, and without it waits for the
     * next press.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theInputTasksHearThePressesWhereTheInputIs(GameTestHelper helper) {
        AbilityDef def = charge();
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        int handle = body.grantAbility(def, 1, 2);
        body.abilityLocalInputPressed(2);
        AbilityActivation run = body.activation(handle);
        AtomicInteger heard = new AtomicInteger();

        releaseWait(run, true, heard, 1);
        assertEq(helper, "held, a release test does not fire", 0, heard.get());
        pressWait(run, true, heard, 10);
        assertEq(helper, "held, a press test fires at once", 10, heard.get());
        pressWait(run, false, heard, 100);
        assertEq(helper, "without the test it waits", 10, heard.get());

        body.abilityLocalInputReleased(2);
        assertEq(helper, "the release reaches its wait", 11, heard.get());
        body.abilityLocalInputPressed(2);
        assertEq(helper, "and the next press its own", 111, heard.get());
        body.abilityLocalInputPressed(2);
        assertEq(helper, "each wait fires once", 111, heard.get());
        helper.succeed();
    }

    /**
     * <b>The server's run of a player's body waits for the client's word</b> — Unreal's {@code IsForRemoteClient}
     * branch: a press sent before the wait began is waiting for it, one sent after resumes it, and until then the
     * run is waiting on the player.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theServerWaitsForTheClientsWord(GameTestHelper helper) {
        AbilityDef def = charge();
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        var instance = MoverPrefabs.giveBody(boat, () -> {
            ESObject root = new ESObject("input_body");
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        assertTrue(helper, "the boat's tree built", instance != null);
        AbilitySystemComponent system = instance.root().getComponent(AbilitySystemComponent.class);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            int handle = system.grantAbility(def, 1, 5);
            PredictionKey key = new PredictionKey(70_000, 0, false);
            system.serverTryActivateAbility(handle, false, key, null);
            AbilityActivation run = system.activation(handle);
            assertTrue(helper, "the client's activation runs here", run != null && run.isForRemoteClient());
            assertTrue(
                    helper,
                    "and its input counts as held",
                    system.ability(handle).isInputPressed());

            AtomicInteger heard = new AtomicInteger();
            system.serverSetReplicatedEvent(GenericReplicatedEvent.INPUT_RELEASED, handle, key, PredictionKey.NONE);
            releaseWait(run, false, heard, 1);
            assertEq(helper, "a release that came before the wait is waiting for it", 1, heard.get());

            WaitInputPressTask late = pressWait(run, false, heard, 10);
            assertTrue(helper, "a press not yet come is waited on the player for", late.isWaitingOnRemotePlayerData());
            system.serverSetReplicatedEvent(GenericReplicatedEvent.INPUT_PRESSED, handle, key, PredictionKey.NONE);
            assertEq(helper, "and resumes it when it comes", 11, heard.get());
            assertTrue(helper, "no longer waiting", !late.isWaitingOnRemotePlayerData());

            // ---- Wait Net Sync, on the same run: the server waits for the client's signal ----
            WaitNetSyncTask both = syncWait(run, WaitNetSyncTask.SyncType.BOTH_WAIT, heard, 100);
            assertTrue(helper, "both waiting, the server waits on the player", both.isWaitingOnRemotePlayerData());
            system.serverSetReplicatedEvent(
                    GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT, handle, key, PredictionKey.NONE);
            assertEq(helper, "and goes on at the client's signal", 111, heard.get());
            syncWait(run, WaitNetSyncTask.SyncType.ONLY_CLIENT_WAIT, heard, 1000);
            assertEq(helper, "when only the client waits, the server goes on at once", 1111, heard.get());
            system.serverSetReplicatedEvent(
                    GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT, handle, key, PredictionKey.NONE);
            syncWait(run, WaitNetSyncTask.SyncType.ONLY_SERVER_WAIT, heard, 10000);
            assertEq(helper, "a signal that came first is waiting for the wait", 11111, heard.get());
        } finally {
            PredictionKeyDelegates.clear();
            driver.stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(driver);
            boat.discard();
        }
        helper.succeed();
    }

    /**
     * <b>Who steers a body gets off it with the key down</b>: nothing of theirs reaches it from then on, so on the server
     * the input comes up by itself — for the wait there is, and for one its run comes to only later — and what waits for
     * anything else from them is cancelled. An ability of the body's own runs on.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDriverGettingOffLetsGoOfWhatTheyHeld(GameTestHelper helper) {
        AbilityDef def = charge();
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        var instance = MoverPrefabs.giveBody(boat, () -> {
            ESObject root = new ESObject("input_body");
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        AbilitySystemComponent system = instance.root().getComponent(AbilitySystemComponent.class);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        try {
            int own = system.grantAbility(def, 1, 9);
            assertTrue(helper, "the body's own starts", system.tryActivateAbility(own));
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            system.updateTick(0.05f);
            AbilityActivation[] theirs = new AbilityActivation[3];
            for (int i = 0; i < theirs.length; i++) {
                int handle = system.grantAbility(def, 1, i + 1);
                system.serverTryActivateAbility(handle, false, new PredictionKey(71_000 + i, 0, false), null);
                theirs[i] = system.activation(handle);
                assertTrue(helper, "started by their client", theirs[i] != null && theirs[i].isForRemoteClient());
            }
            AbilityActivation waiting = theirs[0];
            AbilityActivation windingUp = theirs[1];
            AbilityActivation pressing = theirs[2];
            AtomicInteger heard = new AtomicInteger();
            releaseWait(waiting, false, heard, 1).onRelease.add(released -> waiting.end(false, true));
            pressWait(pressing, false, heard, 100);
            system.updateTick(0.05f);
            assertEq(helper, "held, all of them wait", 0, heard.get());

            driver.stopRiding();
            system.updateTick(0.05f);
            assertEq(helper, "off, the key comes up", 1, heard.get());
            assertTrue(helper, "and its run is over", waiting.hasEnded() && !waiting.wasCancelled());
            assertTrue(helper, "a press that cannot come is not waited for", pressing.wasCancelled());
            assertTrue(helper, "one that waits for nothing yet runs on", !windingUp.hasEnded());
            assertTrue(helper, "its input not held", !windingUp.spec().isInputPressed());
            releaseWait(windingUp, false, heard, 10);
            assertEq(helper, "until it waits for the release", 11, heard.get());
            assertTrue(helper, "the body's own runs on", system.activation(own) != null);

            assertTrue(helper, "somebody gets on again", driver.startRiding(boat, true));
            system.updateTick(0.05f);
            assertTrue(helper, "which ends nothing", system.activation(own) != null);
        } finally {
            PredictionKeyDelegates.clear();
            driver.stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(driver);
            boat.discard();
        }
        helper.succeed();
    }

    /**
     * <b>What only a driver could answer is cancelled once they are gone</b> — off, or another in their place within the
     * tick — whichever side began the run, and whether it waits as they go or comes to it later, though the server steers
     * the body by itself from then on. A wait of the body's own, and one of who drives it now, stay.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void nothingWaitsForADriverWhoIsGone(GameTestHelper helper) {
        AbilityDef predicted = charge();
        AbilityDef serverBegun = GameplayAbilities.register(
                SERVER_BEGUN,
                AbilitySettings.NONE.withNet(
                        AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)),
                () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {}
                });
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        var instance = MoverPrefabs.giveBody(boat, () -> {
            ESObject root = new ESObject("input_body");
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        AbilitySystemComponent system = instance.root().getComponent(AbilitySystemComponent.class);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        ServerPlayer next = helper.makeMockServerPlayerInLevel();
        try {
            AbilityActivation own = begun(system, predicted, 0);
            own.beginTask(WaitConfirmCancelTask.waitConfirmCancel(own));
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            system.updateTick(0.05f);

            AbilityActivation confirming = begun(system, predicted, 72_001);
            confirming.beginTask(WaitConfirmCancelTask.waitConfirmCancel(confirming));
            AbilityActivation cancelling = begun(system, predicted, 72_002);
            cancelling.beginTask(WaitCancelTask.waitCancel(cancelling));
            AbilityActivation confirmingLater = begun(system, predicted, 72_003);
            AbilityActivation cancellingLater = begun(system, predicted, 72_004);
            AbilityActivation serversOwn = begun(system, serverBegun, 0);
            serversOwn.beginTask(WaitConfirmCancelTask.waitConfirmCancel(serversOwn));
            AbilityActivation serversLater = begun(system, serverBegun, 0);
            system.updateTick(0.05f);
            assertTrue(helper, "all of it waits while they drive", !confirming.hasEnded() && !serversOwn.hasEnded());

            driver.stopRiding();
            assertTrue(helper, "another gets on", next.startRiding(boat, true));
            AbilityActivation theirs = begun(system, predicted, 72_005);
            theirs.beginTask(WaitConfirmCancelTask.waitConfirmCancel(theirs));
            system.updateTick(0.05f);
            assertTrue(helper, "a confirm that cannot come", confirming.wasCancelled());
            assertTrue(helper, "nor a cancel", cancelling.wasCancelled());
            assertTrue(helper, "nor what the server began for them", serversOwn.wasCancelled());
            assertTrue(
                    helper, "what waits for nothing goes on", !confirmingLater.hasEnded() && !serversLater.hasEnded());
            assertTrue(helper, "and what the next one began", !theirs.hasEnded());
            assertTrue(helper, "and the body's own", !own.hasEnded());

            confirmingLater.beginTask(WaitConfirmCancelTask.waitConfirmCancel(confirmingLater));
            assertTrue(helper, "until it asks, whoever drives now", confirmingLater.wasCancelled());
            next.stopRiding();
            system.updateTick(0.05f);
            assertTrue(helper, "the next one gone too", theirs.wasCancelled());
            cancellingLater.beginTask(WaitCancelTask.waitCancel(cancellingLater));
            assertTrue(helper, "or nobody does", cancellingLater.wasCancelled());
            serversLater.beginTask(WaitConfirmCancelTask.waitConfirmCancel(serversLater));
            assertTrue(helper, "whichever side began it", serversLater.wasCancelled());
            assertTrue(helper, "the body's own hears its server", !own.hasEnded() && system.isGenericConfirmBound());
        } finally {
            PredictionKeyDelegates.clear();
            for (ServerPlayer player : List.of(driver, next)) {
                player.stopRiding();
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            boat.discard();
        }
        helper.succeed();
    }

    /** A run of {@code def}: asked for by the driver's client under {@code key}, or begun here for 0. */
    private static AbilityActivation begun(AbilitySystemComponent system, AbilityDef def, int key) {
        int handle = system.grantAbility(def, 1);
        if (key == 0) {
            system.tryActivateAbility(handle);
        } else {
            system.serverTryActivateAbility(handle, false, new PredictionKey(key, 0, false), null);
        }
        return system.activation(handle);
    }

    /**
     * <b>A running ability's own input pressed again is a press its run hears, never a second start</b> (doc 94, gap
     * 11) — Unreal's {@code AbilityLocalInputPressed} asks only whether it runs, so the retrigger switch is not read
     * here, for a Per Actor ability or a Per Execution one. "Pressed again, start over" is the run's to ask for: it waits
     * on the press and starts its ability again, and that start is what the switch is about — a Per Actor ability that
     * retriggers ends the run and starts over on its one instance, a Per Execution one runs a second beside it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void pressedAgainARunHearsItAndStartsOverOnlyByStartingItself(GameTestHelper helper) {
        for (InstancingPolicy policy :
                List.of(InstancingPolicy.INSTANCED_PER_ACTOR, InstancingPolicy.INSTANCED_PER_EXECUTION)) {
            AtomicInteger starts = new AtomicInteger();
            AtomicInteger ends = new AtomicInteger();
            AtomicInteger presses = new AtomicInteger();
            boolean[] startsOver = {false};
            AbilityDef def = GameplayAbilities.register(
                    START_OVER,
                    AbilitySettings.NONE.withNet(AbilityNetSettings.DEFAULT
                            .withInstancingPolicy(policy)
                            .withRetriggerInstancedAbility(true)),
                    () -> new GameplayAbility() {
                        @Override
                        public void onActivate(AbilityActivation run) {
                            starts.incrementAndGet();
                            if (startsOver[0]) {
                                WaitInputPressTask again = WaitInputPressTask.waitInputPress(run, false);
                                again.onPress.add(pressed -> run.system()
                                        .tryActivateAbility(run.spec().handle()));
                                run.beginTask(again);
                            }
                        }

                        @Override
                        public void onInputPressed(AbilityActivation run) {
                            presses.incrementAndGet();
                        }

                        @Override
                        public void onEnd(AbilityActivation run, boolean cancelled) {
                            ends.incrementAndGet();
                        }
                    });
            String which = policy.name().toLowerCase(Locale.ROOT) + ": ";
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            int handle = body.grantAbility(def, 1, 6);

            body.abilityLocalInputPressed(6);
            body.abilityLocalInputReleased(6);
            body.abilityLocalInputPressed(6);
            assertEq(helper, which + "⭐ pressed again, it is not started again", 1, starts.get());
            assertEq(helper, which + "nor ended", 0, ends.get());
            assertEq(helper, which + "the run hears the press", 1, presses.get());
            body.abilityLocalInputReleased(6);
            body.cancelAbilityHandle(handle);

            startsOver[0] = true;
            starts.set(0);
            ends.set(0);
            body.abilityLocalInputPressed(6);
            body.abilityLocalInputReleased(6);
            body.abilityLocalInputPressed(6);
            assertEq(helper, which + "⭐ waiting on its press, the run starts it again", 2, starts.get());
            if (policy == InstancingPolicy.INSTANCED_PER_ACTOR) {
                assertEq(helper, which + "⭐ a retrigger: the run it was ended", 1, ends.get());
                assertEq(
                        helper,
                        which + "one run at a time",
                        1,
                        body.ability(handle).activeCount());
            } else {
                assertEq(helper, which + "⭐ the switch unread: the first goes on", 0, ends.get());
                assertEq(
                        helper,
                        which + "beside the second",
                        2,
                        body.ability(handle).activeCount());
            }
            body.abilityLocalInputReleased(6);
            body.cancelAbilityHandle(handle);
        }
        helper.succeed();
    }

    /** <b>Wait Net Sync with nobody on the other side</b> goes on at once — a body the server steers itself. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNetSyncWithNobodyOnTheOtherSideGoesOnAtOnce(GameTestHelper helper) {
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        int handle = body.grantAbility(charge(), 1);
        assertTrue(helper, "it runs here", body.tryActivateAbility(handle));
        AbilityActivation run = body.activation(handle);
        AtomicInteger synced = new AtomicInteger();
        for (WaitNetSyncTask.SyncType type : WaitNetSyncTask.SyncType.values()) {
            syncWait(run, type, synced, 1);
        }
        assertEq(helper, "every kind went on at once", 3, synced.get());
        helper.succeed();
    }

    // ---- the tasks as Java starts them: the factory, a listener on the delegate, the run ----

    private static WaitInputReleaseTask releaseWait(
            AbilityActivation run, boolean test, AtomicInteger heard, int amount) {
        WaitInputReleaseTask task = WaitInputReleaseTask.waitInputRelease(run, test);
        task.onRelease.add(released -> heard.addAndGet(amount));
        run.beginTask(task);
        return task;
    }

    private static WaitInputPressTask pressWait(AbilityActivation run, boolean test, AtomicInteger heard, int amount) {
        WaitInputPressTask task = WaitInputPressTask.waitInputPress(run, test);
        task.onPress.add(pressed -> heard.addAndGet(amount));
        run.beginTask(task);
        return task;
    }

    private static WaitNetSyncTask syncWait(
            AbilityActivation run, WaitNetSyncTask.SyncType type, AtomicInteger heard, int amount) {
        WaitNetSyncTask task = WaitNetSyncTask.waitNetSync(run, type);
        task.onSync.add(synced -> heard.addAndGet(amount));
        run.beginTask(task);
        return task;
    }
}
