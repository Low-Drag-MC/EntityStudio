package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.ControllerDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The debugger's controller reading</b> — {@link ControllerReading}: the lock counters the server's copy of a
 * controller holds. A GameTest because those counters are the server's and are never replicated: the client half
 * of the section ({@code InputDebuggersTest}) can only be told them.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControllerDebugGameTest {

    private ControllerDebugGameTest() {}

    private static ControllerComponent controller(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        ControllerComponent controller = MoverPrefabs.controller(entity);
        assertTrue(helper, "the body carries a controller", controller != null);
        return controller;
    }

    /**
     * ⭐ <b>Counts, not a yes/no</b>: "locked twice, released once" is a body that still cannot walk, and the boolean
     * a script reads says only that it is locked. And {@code Client Ignore Move Input} on a body that is not a player
     * is taken here — its input is made on the server — so it is in the server's reading.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingCountsTheLocksTheServersCopyHolds(GameTestHelper helper) {
        ControllerComponent controller = controller(helper);
        assertEq(
                helper, "nothing held", new ControllerDebugSnapshot(0, 0), ControllerReading.INSTANCE.read(controller));

        controller.setIgnoreMoveInput(true);
        controller.setIgnoreMoveInput(true);
        controller.setIgnoreLookInput(true);
        assertEq(
                helper,
                "two locks on walking, one on the view",
                new ControllerDebugSnapshot(2, 1),
                ControllerReading.INSTANCE.read(controller));

        controller.setIgnoreMoveInput(false);
        assertEq(
                helper,
                "one given back leaves one",
                new ControllerDebugSnapshot(1, 1),
                ControllerReading.INSTANCE.read(controller));
        assertTrue(helper, "which the boolean cannot tell from two", controller.isMoveInputIgnored());

        controller.resetIgnoreInputFlags();
        assertEq(
                helper,
                "reset frees every one",
                new ControllerDebugSnapshot(0, 0),
                ControllerReading.INSTANCE.read(controller));

        assertTrue(
                helper, "a body that is not a player is locked where it runs", controller.clientIgnoreMoveInput(true));
        assertEq(
                helper,
                "so the server's copy holds it",
                new ControllerDebugSnapshot(1, 0),
                ControllerReading.INSTANCE.read(controller));
        helper.succeed();
    }

    /**
     * The reading is one a subscribed client is sent: registered at common setup for every controller, and the same
     * after the wire.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theReadingIsRegisteredAndSurvivesTheWire(GameTestHelper helper) {
        assertTrue(
                helper,
                "registered at common setup for every controller",
                ComponentReadings.forClass(ControllerComponent.class).contains(ControllerReading.INSTANCE));
        ControllerComponent controller = controller(helper);
        controller.setIgnoreLookInput(true);
        controller.setIgnoreLookInput(true);
        controller.setIgnoreLookInput(true);

        ComponentAddress address = ComponentAddress.of(controller);
        assertTrue(helper, "the controller has an address", address != null);
        ComponentReport sent = ComponentReadings.collect(address, controller);
        assertEq(
                helper,
                "the report carries it",
                new ControllerDebugSnapshot(0, 3),
                sent.get(ControllerReading.INSTANCE));

        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ComponentReport.STREAM_CODEC.encode(buffer, sent);
        ComponentReport back = ComponentReport.STREAM_CODEC.decode(buffer);
        assertEq(helper, "the whole reading came back", sent, back);
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        helper.succeed();
    }
}
