package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addEvent;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setInputConstant;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.EntityRiding;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The riding events of doc 90 §7 on vanilla entities: a passenger getting on and off, an entity getting on and off
 * something, the driver changing — told at the end of the level tick it happened in, heard from Java and by a script on
 * the vehicle's own prefab.
 *
 * <p>Pigs ride pigs here: a mob riding a mob that has its AI drives it ({@code Mob.getControllingPassenger}), so a
 * passenger getting on a pig is also told as its driver.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RidingEventsGameTest {

    private static final String BATCH = "es_riding_events";

    /**
     * A batch for each test with a script: each replaces the server's whole library, which nothing else should run
     * under — another script test's running script would take the new library's script up as a new graph.
     */
    private static final String SCRIPT_BATCH = "es_riding_events_script";

    private static final ResourceLocation SCRIPTED = ResourceLocation.fromNamespaceAndPath("estest", "riding_scripted");
    private static final String SCRIPT_REF = "estest:riding_script";
    private static final String MOUNT = "body";

    private RidingEventsGameTest() {}

    // ---- when it is told ----

    /**
     * A pig getting on another and off again: told at the end of the tick it happened in, not as it happened — the
     * vehicle that it was added and drives, the rider that it started riding — and getting off the same way. On and
     * off within one tick is told to nobody.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void gettingOnAndOffIsToldAtTheEndOfTheTickItHappenedIn(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        List<String> vehicleTold = listen(vehicle);
        List<String> riderTold = listen(rider);

        assertTrue(helper, "it got on", rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        assertEq(helper, "and drives it", rider, vehicle.getControllingPassenger());
        assertEq(helper, "not told as it happened", List.of(), vehicleTold);
        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "the vehicle told by the end of that tick",
                            List.of("added rider", "driver nobody -> rider"),
                            vehicleTold);
                    assertEq(helper, "and the rider", List.of("started vehicle"), riderTold);
                    rider.stopRiding();
                    assertTrue(helper, "it got off", rider.getVehicle() == null && !vehicle.isVehicle());
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "off: removed, then nobody drives",
                            List.of("added rider", "driver nobody -> rider", "removed rider", "driver rider -> nobody"),
                            vehicleTold);
                    assertEq(helper, "and the rider stopped", List.of("started vehicle", "stopped vehicle"), riderTold);
                    assertTrue(helper, "on", rider.startRiding(vehicle, true));
                    rider.stopRiding();
                    assertTrue(helper, "and off again in the same tick", rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "on and off within one tick: the vehicle told nothing", 4, vehicleTold.size());
                    assertEq(helper, "nor the rider", 2, riderTold.size());
                })
                .thenSucceed();
    }

    /**
     * Riding already when listened to is not a change: Java hears what changes from then on, so neither side is told
     * of it. Getting off after is.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void ridingAlreadyWhenListenedToIsNoChange(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        assertTrue(
                helper,
                "on before anybody listened",
                rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        List<String> vehicleTold = listen(vehicle);
        List<String> riderTold = listen(rider);

        helper.startSequence()
                .thenExecuteAfter(2, () -> {
                    assertEq(
                            helper,
                            "a passenger on as it was listened to is not told getting on",
                            List.of(),
                            vehicleTold);
                    assertEq(helper, "nor the rider that it rides", List.of(), riderTold);
                    rider.stopRiding();
                    assertTrue(helper, "it got off", rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "getting off is told",
                            List.of("removed rider", "driver rider -> nobody"),
                            vehicleTold);
                    assertEq(helper, "on both sides", List.of("stopped vehicle"), riderTold);
                })
                .thenSucceed();
    }

    // ---- what it is told, and in which order ----

    /**
     * Straight from one vehicle onto another within a tick: the rider is told it stopped riding the first, then started
     * riding the second; the first lost a passenger, the second gained one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void switchingVehiclesWithinATickIsStoppedThenStarted(GameTestHelper helper) {
        buildFloor(helper);
        Pig left = named(helper, 0, 1, "left");
        Pig right = named(helper, 4, 1, "right");
        Pig rider = named(helper, 2, 4, "rider");
        List<String> leftTold = listen(left);
        List<String> rightTold = listen(right);
        List<String> riderTold = listen(rider);
        assertTrue(helper, "on the left one", rider.startRiding(left, true));

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "riding the left one", List.of("started left"), riderTold);
                    assertTrue(
                            helper,
                            "straight onto the right one",
                            rider.startRiding(right, true) && rider.getVehicle() == right && !left.isVehicle());
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "off the one, then on the other",
                            List.of("started left", "stopped left", "started right"),
                            riderTold);
                    assertEq(
                            helper,
                            "the left one lost it",
                            List.of("added rider", "driver nobody -> rider", "removed rider", "driver rider -> nobody"),
                            leftTold);
                    assertEq(
                            helper,
                            "the right one gained it",
                            List.of("added rider", "driver nobody -> rider"),
                            rightTold);
                })
                .thenSucceed();
    }

    /**
     * Everything at once in one entity's tick — its passenger off, itself off its vehicle, another passenger on, itself
     * onto another vehicle, and so another driver — is told in that order: removed, stopped, added, started, driver.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void oneEntitysChangesWithinATickAreToldInOrder(GameTestHelper helper) {
        buildFloor(helper);
        Pig middle = named(helper, 2, 2, "middle");
        Pig oldMount = named(helper, 0, 0, "old_mount");
        Pig newMount = named(helper, 4, 0, "new_mount");
        Pig oldRider = named(helper, 0, 4, "old_rider");
        Pig newRider = named(helper, 4, 4, "new_rider");
        assertTrue(helper, "it rides one", middle.startRiding(oldMount, true));
        assertTrue(helper, "and carries another", oldRider.startRiding(middle, true));
        assertEq(helper, "which drives it", oldRider, middle.getControllingPassenger());
        List<String> told = listen(middle);

        oldRider.stopRiding();
        assertTrue(helper, "another gets on", newRider.startRiding(middle, true));
        assertTrue(helper, "and it moves onto another vehicle", middle.startRiding(newMount, true));
        assertTrue(
                helper,
                "all of it so",
                oldRider.getVehicle() == null
                        && middle.getVehicle() == newMount
                        && middle.getPassengers().equals(List.of(newRider)));
        assertEq(helper, "the new passenger drives it", newRider, middle.getControllingPassenger());
        helper.startSequence()
                .thenExecuteAfter(
                        1,
                        () -> assertEq(
                                helper,
                                "removed, stopped, added, started, driver",
                                List.of(
                                        "removed old_rider",
                                        "stopped old_mount",
                                        "added new_rider",
                                        "started new_mount",
                                        "driver old_rider -> new_rider"),
                                told))
                .thenSucceed();
    }

    // ---- who drives ----

    /**
     * Who drives is the vehicle's own rule: a saddled pig is driven by the player on it only while the player holds a
     * carrot on a stick. On empty-handed is no driver; each change after is told, from nobody and back, and the driver
     * getting off is told removed, then nobody driving.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSaddledPigIsDrivenOnlyWhileItsRiderHoldsTheStick(GameTestHelper helper) {
        buildFloor(helper);
        Pig saddled = named(helper, 3, 3, "saddled");
        saddled.equipSaddle(new ItemStack(Items.SADDLE), null);
        ServerPlayer player = SceneGameTest.player(helper);
        PLAYERS.add(player);
        String who = nameOf(player);
        String drives = "driver nobody -> " + who;
        String letGo = "driver " + who + " -> nobody";
        List<String> told = listen(saddled);
        assertTrue(helper, "saddled", saddled.isSaddled());
        assertTrue(helper, "the player got on", player.startRiding(saddled, true) && player.getVehicle() == saddled);
        assertTrue(helper, "and does not drive it empty-handed", saddled.getControllingPassenger() == null);

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "on, and nobody drives", List.of("added " + who), told);
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
                    assertEq(helper, "the stick in hand, it drives", player, saddled.getControllingPassenger());
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "told it drives, from nobody", List.of("added " + who, drives), told);
                    player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    assertTrue(helper, "the stick put away, nobody drives", saddled.getControllingPassenger() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "told nobody drives", List.of("added " + who, drives, letGo), told);
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "driving again", List.of("added " + who, drives, letGo, drives), told);
                    player.stopRiding();
                    assertTrue(helper, "the driver got off", player.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "the driver off: removed, then nobody drives",
                            List.of("added " + who, drives, letGo, drives, "removed " + who, letGo),
                            told);
                    leave(helper, player);
                })
                .thenSucceed();
    }

    /** A boat is driven by its first passenger: that one off, the next is told taking over from it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBoatIsDrivenByItsFirstPassenger(GameTestHelper helper) {
        buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 4));
        // away from the boat, which takes in a mob that comes near it of its own accord
        Pig first = named(helper, 0, 1, "first");
        Pig second = named(helper, 4, 1, "second");
        List<String> told = listen(boat);
        assertTrue(helper, "both got in", first.startRiding(boat, true) && second.startRiding(boat, true));
        assertEq(helper, "the first drives", first, boat.getControllingPassenger());

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "both in, the first driving",
                            List.of("added first", "added second", "driver nobody -> first"),
                            told);
                    first.stopRiding();
                    assertEq(helper, "the first out, the second drives", second, boat.getControllingPassenger());
                })
                .thenExecuteAfter(
                        1,
                        () -> assertEq(
                                helper,
                                "told the second took over from the first",
                                List.of(
                                        "added first",
                                        "added second",
                                        "driver nobody -> first",
                                        "removed first",
                                        "driver first -> second"),
                                told))
                .thenSucceed();
    }

    // ---- letting go ----

    /**
     * A vehicle thrown away with its rider on: each is told what changed as it went, and the one gone is watched no
     * more while the rider, still listened to, is. The rider's subscriptions closed, it is told nothing more, and its
     * next change lets it go too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void oneGoneIsToldThenForgottenAndOneNobodyHearsIsLetGo(GameTestHelper helper) {
        buildFloor(helper);
        Pig doomed = named(helper, 1, 1, "doomed");
        Pig rider = named(helper, 3, 1, "rider");
        Pig spare = named(helper, 4, 3, "spare");
        List<String> doomedTold = listen(doomed);
        List<Subscription> riderListening = new ArrayList<>();
        List<String> riderTold = listen(rider, riderListening);
        assertTrue(helper, "it got on", rider.startRiding(doomed, true));

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "on", List.of("added rider", "driver nobody -> rider"), doomedTold);
                    assertTrue(
                            helper,
                            "both watched while listened to",
                            watched(helper, doomed) && watched(helper, rider));
                    doomed.discard();
                    assertTrue(
                            helper, "thrown away, its rider put off", doomed.isRemoved() && rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "the one gone told its rider went",
                            List.of("added rider", "driver nobody -> rider", "removed rider", "driver rider -> nobody"),
                            doomedTold);
                    assertEq(
                            helper, "the rider told it is off", List.of("started doomed", "stopped doomed"), riderTold);
                    assertTrue(helper, "the one gone is forgotten", !watched(helper, doomed));
                    assertTrue(helper, "the rider, still listened to, is not", watched(helper, rider));
                    riderListening.forEach(Subscription::close);
                    assertTrue(helper, "the other still there", !spare.isRemoved());
                    assertTrue(helper, "onto another", rider.startRiding(spare, true));
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "its subscriptions closed, it is told nothing more", 2, riderTold.size());
                    assertTrue(
                            helper,
                            "and nobody listening, that change let it go (riding " + nameOf(rider.getVehicle())
                                    + ", spare removed " + spare.getRemovalReason() + ")",
                            !watched(helper, rider));
                })
                .thenSucceed();
    }

    /**
     * A listener joining one already listened to, after a change its tick has yet to tell: those listening already are
     * told it as the newcomer joins, and the newcomer, starting from how it is then, is not — so a script, told how it
     * rides by its replay, does not hear it again from the tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aListenerJoiningAfterAnUntoldChangeIsNotToldIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        List<String> first = listen(vehicle);

        assertTrue(helper, "it got on", rider.startRiding(vehicle, true));
        assertEq(helper, "not told yet", List.of(), first);
        List<String> second = listen(vehicle);
        assertEq(
                helper, "the first told as the second joined", List.of("added rider", "driver nobody -> rider"), first);
        assertEq(helper, "the second not, it joined after", List.of(), second);

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "nor told again by the tick", 2, first.size());
                    assertEq(helper, "the second still nothing", List.of(), second);
                    rider.stopRiding();
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "getting off told to both",
                            List.of("removed rider", "driver rider -> nobody"),
                            second);
                    assertEq(helper, "the first too", 4, first.size());
                })
                .thenSucceed();
    }

    // ---- listeners that change the riding as they are told ----

    /**
     * A listener that puts the passenger off as it hears it got on: the rest of that telling goes out as the tick saw
     * it, and the getting off is told by the next tick. The rider, looked at in its own turn, is told on and off in a
     * pair or not at all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aListenerPuttingThePassengerOffAsItHearsIsToldItOffNext(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        List<String> vehicleTold = listen(vehicle);
        List<String> riderTold = listen(rider);
        Subscription puttingOff =
                Body.of(vehicle).onPassengerAdded(added -> added.passenger().stopRiding());
        assertTrue(helper, "it got on", rider.startRiding(vehicle, true));

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "told it got on, and who drove as the tick saw it",
                            List.of("added rider", "driver nobody -> rider"),
                            vehicleTold);
                    assertTrue(helper, "put off by the listener", rider.getVehicle() == null && !vehicle.isVehicle());
                    puttingOff.close();
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "then told it got off",
                            List.of("added rider", "driver nobody -> rider", "removed rider", "driver rider -> nobody"),
                            vehicleTold);
                    assertTrue(
                            helper,
                            "the rider told on and off in a pair, or not at all: " + riderTold,
                            riderTold.isEmpty() || riderTold.equals(List.of("started vehicle", "stopped vehicle")));
                })
                .thenSucceed();
    }

    /**
     * A listener that throws the vehicle away as it hears a passenger got on: the rest of that telling goes out, and
     * the next tick tells the one gone that it lost its rider, then forgets it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aListenerThrowingTheVehicleAwayAsItHearsIsToldItGoneNext(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        List<String> vehicleTold = listen(vehicle);
        List<String> riderTold = listen(rider);
        Body.of(vehicle).onPassengerAdded(added -> vehicle.discard());
        assertTrue(helper, "it got on", rider.startRiding(vehicle, true));

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "told it got on, and who drove as the tick saw it",
                            List.of("added rider", "driver nobody -> rider"),
                            vehicleTold);
                    assertTrue(
                            helper,
                            "thrown away, its rider put off",
                            vehicle.isRemoved() && rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(
                            helper,
                            "the one gone told it lost its rider",
                            List.of("added rider", "driver nobody -> rider", "removed rider", "driver rider -> nobody"),
                            vehicleTold);
                    assertTrue(helper, "and forgotten", !watched(helper, vehicle));
                    assertTrue(
                            helper,
                            "the rider told on and off in a pair, or not at all: " + riderTold,
                            riderTold.isEmpty() || riderTold.equals(List.of("started vehicle", "stopped vehicle")));
                })
                .thenSucceed();
    }

    // ---- a script on the vehicle's own prefab ----

    /**
     * What these are for: a script on the vehicle's prefab hears passengers. One already on as the script began is
     * told once, right after Begin Play — not again by the ticks after, as it was there when the script listened — and
     * its getting off is told.
     */
    @GameTest(template = "empty", batch = SCRIPT_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptIsToldAPassengerAlreadyOnOnceThenItGettingOff(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        assertTrue(
                helper, "on before the script was", rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        EsScriptRunner runner = begun(helper, vehicle);
        assertEq(helper, "told once it began", 1f, floatOf(runner.variable("added")));
        assertTrue(helper, "of that rider", runner.variable("addedPassenger") == rider);

        helper.startSequence()
                .thenExecuteAfter(2, () -> {
                    assertEq(helper, "not again by the ticks after", 1f, floatOf(runner.variable("added")));
                    assertEq(helper, "and nothing got off", 0f, floatOf(runner.variable("removed")));
                    rider.stopRiding();
                    assertTrue(helper, "it got off", rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "getting off is heard", 1f, floatOf(runner.variable("removed")));
                    assertTrue(helper, "of that rider", runner.variable("removedPassenger") == rider);
                    assertEq(helper, "and getting on not heard again", 1f, floatOf(runner.variable("added")));
                })
                .thenSucceed();
    }

    /**
     * The rider's side and the driver: a script on a rider already on as it began is told it started riding, and one
     * on its vehicle that its driver changed, from nobody — once each, right after Begin Play, not again by the ticks
     * after. Getting off is told on both.
     */
    @GameTest(template = "empty", batch = SCRIPT_BATCH + "_rider_and_driver")
    @PrefixGameTestTemplate(false)
    public static void aScriptIsToldItsVehicleAndItsDriverAlreadyThereOnce(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        assertTrue(
                helper,
                "on before the scripts were",
                rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        assertEq(helper, "and drives it", rider, vehicle.getControllingPassenger());
        serve();
        EsScriptRunner onVehicle = begunServed(helper, vehicle);
        EsScriptRunner onRider = begunServed(helper, rider);
        assertTrue(helper, "still on", rider.getVehicle() == vehicle);
        assertEq(helper, "the rider's script told it rides, once", 1f, floatOf(onRider.variable("started")));
        assertTrue(helper, "that vehicle", onRider.variable("startedVehicle") == vehicle);
        assertEq(
                helper,
                "the vehicle's told its driver changed, once",
                1f,
                floatOf(onVehicle.variable("driverChanged")));
        assertTrue(
                helper,
                "from nobody to the rider",
                onVehicle.variable("previousDriver") == null && onVehicle.variable("driver") == rider);

        helper.startSequence()
                .thenExecuteAfter(2, () -> {
                    assertEq(helper, "not again by the ticks after", 1f, floatOf(onRider.variable("started")));
                    assertEq(helper, "on either", 1f, floatOf(onVehicle.variable("driverChanged")));
                    rider.stopRiding();
                    assertTrue(helper, "it got off", rider.getVehicle() == null);
                })
                .thenExecuteAfter(1, () -> {
                    assertEq(helper, "the rider's told it stopped riding", 1f, floatOf(onRider.variable("stopped")));
                    assertEq(
                            helper,
                            "the vehicle's told its driver changed",
                            2f,
                            floatOf(onVehicle.variable("driverChanged")));
                    assertTrue(
                            helper,
                            "from the rider to nobody",
                            onVehicle.variable("previousDriver") == rider && onVehicle.variable("driver") == null);
                })
                .thenSucceed();
    }

    /**
     * A passenger that gets off after the script listened — as its tree was built — and before its Begin Play, with
     * its replay still owed: the script is told it got on and off, or neither, never off alone.
     */
    @GameTest(template = "empty", batch = SCRIPT_BATCH + "_off_before_replay")
    @PrefixGameTestTemplate(false)
    public static void aPassengerOffBeforeItsReplayIsNeverToldOffAlone(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        assertTrue(
                helper, "on before the script was", rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        // told as the tree is built, after its script listened and before the tree's first tick runs Begin Play
        boolean[] listenedAsBuilt = {false};
        Subscription puttingOff = Body.of(vehicle).onMountBuilt(built -> {
            listenedAsBuilt[0] = watched(helper, vehicle);
            rider.stopRiding();
        });
        EsScriptRunner runner = begun(helper, vehicle);
        puttingOff.close();
        assertTrue(helper, "the script listened as its tree was built", listenedAsBuilt[0]);
        assertTrue(helper, "off before the script began", rider.getVehicle() == null);

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    float added = floatOf(runner.variable("added"));
                    float removed = floatOf(runner.variable("removed"));
                    assertTrue(
                            helper,
                            "told on and off in a pair, or neither: on " + added + ", off " + removed,
                            added == removed && added <= 1f);
                })
                .thenSucceed();
    }

    /**
     * A vehicle gone with its chunk — untracked alive, removed after, so ended by the level's sweep — has its script
     * ended before the tick tells who got off: the script hears none of it, as one on a vehicle killed, while Java,
     * still listening, does.
     */
    @GameTest(template = "empty", batch = SCRIPT_BATCH + "_chunk")
    @PrefixGameTestTemplate(false)
    public static void aScriptOnAVehicleGoneWithItsChunkHearsNoneOfItsRiding(GameTestHelper helper) {
        buildFloor(helper);
        Pig vehicle = named(helper, 1, 1, "vehicle");
        Pig rider = named(helper, 3, 1, "rider");
        assertTrue(helper, "on", rider.startRiding(vehicle, true) && rider.getVehicle() == vehicle);
        EsScriptRunner runner = begun(helper, vehicle);
        assertEq(helper, "the script told it is on", 1f, floatOf(runner.variable("added")));
        List<String> told = listen(vehicle);

        helper.startSequence()
                .thenExecuteAfter(1, () -> {
                    vehicle.setPos(vehicle.getX(), vehicle.getY(), vehicle.getZ() + 4096.0);
                    vehicle.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    assertTrue(helper, "gone, its rider put off", vehicle.isRemoved() && rider.getVehicle() == null);
                    assertTrue(helper, "its tree not ended yet", ESEntityRuntime.instance(vehicle, MOUNT) != null);
                })
                .thenExecuteAfter(1, () -> {
                    assertTrue(helper, "ended by the sweep", ESEntityRuntime.instance(vehicle, MOUNT) == null);
                    assertEq(
                            helper,
                            "Java told it lost its rider",
                            List.of("removed rider", "driver rider -> nobody"),
                            told);
                    assertEq(helper, "the script, ended first, none of it", 0f, floatOf(runner.variable("removed")));
                    assertEq(helper, "nor of its driver", 1f, floatOf(runner.variable("driverChanged")));
                })
                .thenSucceed();
    }

    // ---- registered ----

    /** Each is a script's to pick. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theEventsAreThereForScripts(GameTestHelper helper) {
        for (var event : List.of(
                EntityRiding.ON_PASSENGER_ADDED,
                EntityRiding.ON_PASSENGER_REMOVED,
                EntityRiding.ON_STARTED_RIDING,
                EntityRiding.ON_STOPPED_RIDING,
                EntityRiding.ON_DRIVER_CHANGED)) {
            assertTrue(helper, event.id() + " is registered", ESEvents.byId(event.id()) == event);
        }
        helper.succeed();
    }

    // ---- fixtures ----

    /**
     * A pig of this test, x and z 0 to 4. A test passing discards every entity within a block of its one-block
     * structure ({@code GameTestInfo.succeed}), and the next test of the batch stands 6 blocks along x, the next row 7
     * along z: a pig at x 5 or z 6 is thrown away whenever that one passes first.
     */
    private static Pig named(GameTestHelper helper, int x, int z, String name) {
        Pig pig = pig(helper, new BlockPos(x, 2, z));
        pig.setCustomName(Component.literal(name));
        return pig;
    }

    private static String nameOf(@Nullable Entity entity) {
        return entity == null ? "nobody" : entity.getName().getString();
    }

    private static List<String> listen(Entity entity) {
        return listen(entity, new ArrayList<>());
    }

    /**
     * Every riding event {@code entity} is told, in the order told: "added rider", "stopped vehicle", "driver nobody
     * -> rider". A payload naming another entity as the one told says so.
     */
    private static List<String> listen(Entity entity, List<Subscription> subscriptions) {
        List<String> told = new ArrayList<>();
        Body body = Body.of(entity);
        subscriptions.add(body.onPassengerAdded(
                added -> told.add("added " + nameOf(added.passenger()) + about(entity, added.vehicle()))));
        subscriptions.add(body.onPassengerRemoved(
                removed -> told.add("removed " + nameOf(removed.passenger()) + about(entity, removed.vehicle()))));
        subscriptions.add(body.onStartedRiding(
                started -> told.add("started " + nameOf(started.vehicle()) + about(entity, started.rider()))));
        subscriptions.add(body.onStoppedRiding(
                stopped -> told.add("stopped " + nameOf(stopped.vehicle()) + about(entity, stopped.rider()))));
        subscriptions.add(body.onDriverChanged(changed -> told.add("driver " + nameOf(changed.previous()) + " -> "
                + nameOf(changed.current()) + about(entity, changed.vehicle()))));
        return told;
    }

    private static String about(Entity listened, Entity named) {
        return named == listened ? "" : " (about " + nameOf(named) + ")";
    }

    /**
     * Whether the level's riding watch holds {@code entity}: private state, read by reflection as
     * {@code DamageGameTest} reads NeoForge's — no API says it, and none is added for a test.
     */
    private static boolean watched(GameTestHelper helper, Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(helper.getLevel());
        if (runtime == null) {
            return false;
        }
        try {
            Field riding = ESLevelRuntime.class.getDeclaredField("riding");
            riding.setAccessible(true);
            Object watch = riding.get(runtime);
            if (watch == null) {
                return false;
            }
            Field seen = watch.getClass().getDeclaredField("seen");
            seen.setAccessible(true);
            return ((Map<?, ?>) seen.get(watch)).containsKey(entity);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the riding watch has moved", e);
        }
    }

    private static final List<ServerPlayer> PLAYERS = new ArrayList<>();

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        PLAYERS.remove(player);
        player.stopRiding();
        SceneGameTest.leave(helper, player);
    }

    /** Out of the server, passed or failed: a structure's clearing leaves players be. */
    @AfterBatch(batch = BATCH)
    public static void removeMockPlayers(ServerLevel level) {
        for (ServerPlayer player : List.copyOf(PLAYERS)) {
            player.stopRiding();
            level.getServer().getPlayerList().remove(player);
        }
        PLAYERS.clear();
    }

    /** {@code entity} carrying the scripted prefab, ticked until its script has begun. */
    private static EsScriptRunner begun(GameTestHelper helper, Entity entity) {
        serve();
        return begunServed(helper, entity);
    }

    /**
     * {@link #begun} from the library already served: serving it again hands out a new script, which a script already
     * running takes up as a new graph.
     */
    private static EsScriptRunner begunServed(GameTestHelper helper, Entity entity) {
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, SCRIPTED, ESMountFlags.NONE));
        ESLevelRuntime.tick(entity);
        PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
        assertTrue(helper, "the tree built", tree != null);
        ScriptComponent script = tree.root().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "the script resolved and began", runner != null);
        return runner;
    }

    private static void serve() {
        CompoundTag script = script();
        ESAssets.installServer(ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.PREFAB, ref -> SCRIPTED.toString().equals(ref) ? prefab() : null))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                .build());
    }

    private static ESObject prefab() {
        ESObject root = new ESObject("scripted");
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(SCRIPT_REF);
        root.addComponent(script);
        return root;
    }

    /**
     * <pre>
     * Event(On Passenger Added)   → added += 1   → addedPassenger = passenger
     * Event(On Passenger Removed) → removed += 1 → removedPassenger = passenger
     * Event(On Started Riding)    → started += 1 → startedVehicle = vehicle
     * Event(On Stopped Riding)    → stopped += 1
     * Event(On Driver Changed)    → driverChanged += 1 → previousDriver = previous → driver = current
     * </pre>
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel added = addEvent(model, EntityRiding.ON_PASSENGER_ADDED, new Vector2f(0, 0));
        NodeModel countAdded = increment(model, "added", 400, 0);
        wire(model, added, "next", countAdded, "trigger");
        wire(model, countAdded, "next", setFrom(model, "addedPassenger", added, "passenger", 800, 0), "trigger");

        NodeModel removed = addEvent(model, EntityRiding.ON_PASSENGER_REMOVED, new Vector2f(0, 400));
        NodeModel countRemoved = increment(model, "removed", 400, 400);
        wire(model, removed, "next", countRemoved, "trigger");
        wire(
                model,
                countRemoved,
                "next",
                setFrom(model, "removedPassenger", removed, "passenger", 800, 400),
                "trigger");

        NodeModel started = addEvent(model, EntityRiding.ON_STARTED_RIDING, new Vector2f(0, 800));
        NodeModel countStarted = increment(model, "started", 400, 800);
        wire(model, started, "next", countStarted, "trigger");
        wire(model, countStarted, "next", setFrom(model, "startedVehicle", started, "vehicle", 800, 800), "trigger");

        NodeModel stopped = addEvent(model, EntityRiding.ON_STOPPED_RIDING, new Vector2f(0, 1200));
        wire(model, stopped, "next", increment(model, "stopped", 400, 1200), "trigger");

        NodeModel driver = addEvent(model, EntityRiding.ON_DRIVER_CHANGED, new Vector2f(0, 1600));
        NodeModel countDriver = increment(model, "driverChanged", 400, 1600);
        wire(model, driver, "next", countDriver, "trigger");
        NodeModel previous = setFrom(model, "previousDriver", driver, "previous", 800, 1600);
        wire(model, countDriver, "next", previous, "trigger");
        wire(model, previous, "next", setFrom(model, "driver", driver, "current", 1200, 1600), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code var = var + 1}, as a Set Var node to chain. */
    private static NodeModel increment(CustomGraphModelImpl model, String var, float x, float y) {
        var declared = (VariableDeclarationModelBase) model.createVariable(var, float.class, 0f, VariableKind.LOCAL);
        var read = model.createVariableNode(declared, new Vector2f(x - 150, y + 100), null, null);
        NodeModel add = addNode(model, AddNode.class, new Vector2f(x - 50, y + 100));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), read.getOutputPort());
        setInputConstant(add, PortIds.in(2), 1f);
        return setFrom(model, var, add, "out", x, y);
    }

    private static float floatOf(Object value) {
        return value instanceof Number number ? number.floatValue() : 0f;
    }
}
