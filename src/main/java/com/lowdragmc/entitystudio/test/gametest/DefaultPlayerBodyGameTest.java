package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.DefaultPlayerBody;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * The built-in player put on a player's first join ({@link DefaultPlayerBody}): once, as {@code body}, worn as a skin,
 * and never again once taken off; not over something already worn; not later for a player who first joined with the
 * setting off.
 *
 * <p>A mock player joins through the player list, so its login has already been through the first join, with the
 * setting the harness turned off ({@code test.HarnessDefaults}); each test starts the player over as never joined.
 */
@GameTestHolder(EntityStudio.MODID)
public final class DefaultPlayerBodyGameTest {

    private DefaultPlayerBodyGameTest() {}

    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBuiltInPlayerGoesOnAtTheFirstJoinOnly(GameTestHelper helper) {
        ServerPlayer player = newcomer(helper);
        IESEntity body = IESEntity.of(player);
        try {
            assertTrue(
                    helper, "the harness's own login put nothing on", !ESServerConfig.wearBuiltInPlayerOnFirstJoin());
            assertTrue(helper, "put on at the first join", DefaultPlayerBody.firstJoin(player, true));
            ESMount worn = body.esMount(DefaultPlayerBody.MOUNT);
            assertTrue(helper, "worn as body", worn != null);
            assertTrue(helper, "it is es:player", PlayerPrefab.ID.equals(worn.prefab()));
            assertTrue(helper, "worn as a skin, as its root says", worn.flags() == ESMountFlags.SKIN);
            assertTrue(helper, "a second login puts nothing on", !DefaultPlayerBody.firstJoin(player, true));
            body.removeESMount(DefaultPlayerBody.MOUNT);
            assertTrue(helper, "taken off, it is not put back", !DefaultPlayerBody.firstJoin(player, true));
            assertTrue(helper, "and nothing is worn", body.esMounts().isEmpty());
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFirstJoinWithTheSettingOffCountsAsTheFirstJoin(GameTestHelper helper) {
        ServerPlayer player = newcomer(helper);
        try {
            assertTrue(helper, "off: nothing put on", !DefaultPlayerBody.firstJoin(player, false));
            assertTrue(helper, "turned on later: still nothing", !DefaultPlayerBody.firstJoin(player, true));
            assertTrue(
                    helper, "nothing is worn", IESEntity.of(player).esMounts().isEmpty());
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void somethingAlreadyWornIsLeftAsItIs(GameTestHelper helper) {
        ServerPlayer player = newcomer(helper);
        IESEntity body = IESEntity.of(player);
        try {
            // what it is does not matter, only that something is worn: a prefab every server can build
            body.addESMount(new ESMount("hat", PlayerPrefab.ID, ESMountFlags.ADDITIVE));
            assertTrue(helper, "not put on over it", !DefaultPlayerBody.firstJoin(player, true));
            assertTrue(
                    helper,
                    "what was worn is all that is worn",
                    body.esMounts().size() == 1 && body.esMount("hat") != null);
            body.removeESMount("hat");
            assertTrue(helper, "and the first join is over", !DefaultPlayerBody.firstJoin(player, true));
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /** What every player is given is under the built-in player, unless it is a body of theirs itself. */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatEveryPlayerIsGivenGoesWithIt(GameTestHelper helper) {
        ServerPlayer player = newcomer(helper);
        IESEntity body = IESEntity.of(player);
        try {
            body.addESMount(new ESMount("by_type", BodyPresets.POISE, ESMountFlags.FALLBACK));
            assertTrue(helper, "⭐ put on beside it", DefaultPlayerBody.firstJoin(player, true));
            assertTrue(helper, "both worn", body.esMounts().size() == 2);

            player.removeData(ESAttachments.FIRST_JOIN_DONE);
            body.removeESMount(DefaultPlayerBody.MOUNT);
            body.updateESMount(
                    new ESMount("by_type", BodyPresets.POISE, ESMountFlags.HIDE_HOST_RENDER | ESMountFlags.FALLBACK));
            assertTrue(helper, "⭐ not beside one drawn for the player", !DefaultPlayerBody.firstJoin(player, true));
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A mock player as if it had never joined: its own join already happened, with the setting off. */
    private static ServerPlayer newcomer(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.removeData(ESAttachments.FIRST_JOIN_DONE);
        // a mount is sent to the player and to every player tracking it, mock players included, whose connections take
        // no attachments until told they do (as PlayerPrefabDataGameTest)
        for (ServerPlayer each : helper.getLevel().getServer().getPlayerList().getPlayers()) {
            ChannelAttributes.getOrCreateCommonChannels(each.connection.getConnection(), ConnectionProtocol.PLAY)
                    .add(SyncAttachmentsPayload.TYPE.id());
        }
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        IESEntity body = IESEntity.of(player);
        for (ESMount mount : List.copyOf(body.esMounts())) {
            body.removeESMount(mount.id());
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
