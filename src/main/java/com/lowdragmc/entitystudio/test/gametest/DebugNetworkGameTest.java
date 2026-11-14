package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.debug.DebugPayloads;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The debugger's channel itself: who may watch, and the two messages on the wire. The readings in them are
 * {@code MoverDebugGameTest}'s and {@code AbilityDebugGameTest}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class DebugNetworkGameTest {

    private DebugNetworkGameTest() {}

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        ESGameTestHelpers.tick(entity);
        return entity;
    }

    /**
     * <b>A reading is information</b>, so only the host or an operator may watch — and one who stops being
     * an operator is <b>told</b>, not dropped in silence: dropped silently, their panels went on showing the
     * last numbers as the server's, for good.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyAnOperatorMayWatchAndOneDeoppedIsTold(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        List<ComponentAddress> watched = List.of(ComponentAddress.of(entity.movement()));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        UUID id = player.getUUID();
        // an op entry written with its level: PlayerList.op takes the server's operator level, which a game
        // test server has at 0 — an operator who may do nothing
        var ops = helper.getLevel().getServer().getPlayerList().getOps();
        var profile = player.getGameProfile();
        try {
            assertTrue(
                    helper,
                    "a test server has no singleplayer host, and the mock player is no operator",
                    !player.hasPermissions(2));
            DebugPayloads.Readings refused = DebugNetwork.subscribe(player, watched);
            assertTrue(helper, "a player who may not debug is refused", refused != null && refused.refused());
            assertEq(helper, "and watches nothing", List.of(), DebugNetwork.watchedBy(id));

            ops.add(new ServerOpListEntry(profile, 4, false));
            assertTrue(helper, "now an operator", player.hasPermissions(2));
            assertEq(
                    helper,
                    "made an operator, the same subscription is taken",
                    null,
                    DebugNetwork.subscribe(player, watched));
            assertEq(helper, "and kept", watched, DebugNetwork.watchedBy(id));
            DebugPayloads.Readings answer = DebugNetwork.answer(player, watched);
            assertTrue(
                    helper,
                    "a round's answer is the readings",
                    !answer.refused()
                            && answer.readings().size() == 1
                            && answer.readings().getFirst().get(MoverReading.INSTANCE) != null);

            ops.remove(profile);
            assertTrue(
                    helper,
                    "⭐ deopped mid-session, the next round is a refusal",
                    DebugNetwork.answer(player, watched).refused());
        } finally {
            ops.remove(profile);
            DebugNetwork.forget(id);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** Both messages round-trip whole, and the cap holds where a client's list is decoded. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void bothMessagesRoundTripAndTheCapHoldsOnDecode(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ComponentAddress mover = ComponentAddress.of(entity.movement());
        var registries = helper.getLevel().registryAccess();

        List<ComponentAddress> full = new ArrayList<>();
        for (int i = 0; i < DebugPayloads.MAX_WATCHED; i++) {
            full.add(new ComponentAddress(i, "body", mover.object(), mover.component()));
        }
        RegistryFriendlyByteBuf watch = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        DebugPayloads.Watch.STREAM_CODEC.encode(watch, new DebugPayloads.Watch(full));
        assertEq(
                helper,
                "a full subscription round-trips",
                full,
                DebugPayloads.Watch.STREAM_CODEC.decode(watch).components());

        // one over, written by hand — as a modified client would: the codec has to refuse it before any
        // of it becomes an object, or a million-address message is a million readings in one tick
        RegistryFriendlyByteBuf tooMany = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        tooMany.writeVarInt(DebugPayloads.MAX_WATCHED + 1);
        for (int i = 0; i <= DebugPayloads.MAX_WATCHED; i++) {
            ComponentAddress.STREAM_CODEC.encode(tooMany, mover);
        }
        boolean rejected;
        try {
            DebugPayloads.Watch.STREAM_CODEC.decode(tooMany);
            rejected = false;
        } catch (RuntimeException expected) {
            rejected = true;
        }
        assertTrue(helper, "⭐ one over the cap is not decoded", rejected);

        DebugPayloads.Readings readings =
                new DebugPayloads.Readings(DebugNetwork.read(helper.getLevel(), List.of(mover)), false);
        RegistryFriendlyByteBuf sent = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        DebugPayloads.Readings.STREAM_CODEC.encode(sent, readings);
        DebugPayloads.Readings back = DebugPayloads.Readings.STREAM_CODEC.decode(sent);
        ComponentReport one = back.readings().getFirst();
        assertTrue(
                helper,
                "the readings arrive as sent",
                !back.refused()
                        && one.found()
                        && one.get(MoverReading.INSTANCE)
                                .equals(readings.readings().getFirst().get(MoverReading.INSTANCE)));

        RegistryFriendlyByteBuf no = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        DebugPayloads.Readings.STREAM_CODEC.encode(no, DebugPayloads.Readings.refusal());
        DebugPayloads.Readings refusal = DebugPayloads.Readings.STREAM_CODEC.decode(no);
        assertTrue(
                helper,
                "and so does a refusal",
                refusal.refused() && refusal.readings().isEmpty());
        helper.succeed();
    }
}
