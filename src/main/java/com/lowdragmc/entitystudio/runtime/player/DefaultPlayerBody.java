package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The built-in player ({@link PlayerPrefab}) put on a player the first time they join a world, as
 * {@code /es mount <player> body es:player} would: the server config's {@code players.wearBuiltInPlayerOnFirstJoin}.
 *
 * <p>Once per player, kept on the player ({@link ESAttachments#FIRST_JOIN_DONE}): taken off or replaced afterwards, it
 * is not put back, and a player who first joined with the setting off does not get it when it is turned on. A player
 * who already wears something on their first join (a datapack, another mod) is left as they are — but for what every
 * player is given ({@code DefaultMounts}) that is no body.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DefaultPlayerBody {

    /** The mount id, the one the documentation's {@code /es mount @s body es:player} uses. */
    public static final String MOUNT = "body";

    private DefaultPlayerBody() {}

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            firstJoin(player, ESServerConfig.wearBuiltInPlayerOnFirstJoin());
        }
    }

    /**
     * Puts the built-in player on {@code player} if this is their first join, {@code wear} says to and they wear
     * nothing yet; marks the first join done either way.
     *
     * @return whether it was put on
     */
    public static boolean firstJoin(ServerPlayer player, boolean wear) {
        if (Boolean.TRUE.equals(player.getExistingDataOrNull(ESAttachments.FIRST_JOIN_DONE))) {
            return false;
        }
        player.setData(ESAttachments.FIRST_JOIN_DONE, true);
        IESEntity body = IESEntity.of(player);
        if (!wear || !body.esMounts().stream().allMatch(DefaultPlayerBody::goesUnder)) {
            return false;
        }
        // as its root says it is worn (PlayerPrefab.build): over vanilla's player, which goes on moving it
        body.addESMount(new ESMount(MOUNT, PlayerPrefab.ID, ESMountFlags.SKIN));
        return true;
    }

    /** Whether the built-in player goes with {@code worn}: given to every player, and no body of theirs itself. */
    private static boolean goesUnder(ESMount worn) {
        return worn.givesWay() && !worn.standsForHost() && !worn.id().equals(MOUNT);
    }
}
