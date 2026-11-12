package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.navigation.NavDebug;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugPayloads;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * <b>F3+R: the navigation debug view</b> (doc 50 §5.6) — each press the next of: nothing; the paths being followed
 * around the player and the search of the body they look at; those and the navigation cells; those with the cells
 * coloured by their region (§5.12). Said in the chat, as vanilla's own F3 combos say theirs.
 *
 * <p>It goes on from what is really shown, as the server last said ({@link NavDebugView#showingPaths()}) — a
 * {@code /es nav show} or {@code hide} in between, or a permission taken away, included: cells a command put up
 * stay up under the paths. The server streams what is drawn ({@code NavDebug}); this asks it to — and asks itself
 * first whether it would be let, by the server's own rule (a singleplayer host or an operator), so a player who may
 * not is told at once rather than shown nothing.
 */
public final class NavDebugToggle {

    private NavDebugToggle() {}

    /**
     * The next setting, asked of the server and said in the chat.
     *
     * @return what was said; nothing outside a world
     */
    public static Component cycle() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientPacketListener connection = minecraft.getConnection();
        if (player == null || connection == null) {
            return Component.empty();
        }
        boolean paths = NavDebugView.showingPaths();
        int cells = NavDebugView.showingCells();
        boolean regions = cells > 0 && NavDebugView.showingRegions() > 0;
        int next = !paths
                ? cells == 0
                        ? NavDebugPayloads.SHOW_PATHS
                        : regions ? NavDebugPayloads.SHOW_PATHS_AND_REGIONS : NavDebugPayloads.SHOW_PATHS_AND_CELLS
                : cells == 0
                        ? NavDebugPayloads.SHOW_PATHS_AND_CELLS
                        : !regions ? NavDebugPayloads.SHOW_PATHS_AND_REGIONS : NavDebugPayloads.SHOW_NOTHING;
        String said;
        if (!connection.hasChannel(NavDebugPayloads.Show.TYPE)) {
            // a server without this mod: nothing would answer
            said = "es.nav_debug.unavailable";
        } else if (next != NavDebugPayloads.SHOW_NOTHING
                && !minecraft.hasSingleplayerServer()
                && !player.hasPermissions(2)) {
            said = "es.nav_debug.refused";
        } else {
            PacketDistributor.sendToServer(new NavDebugPayloads.Show(next));
            if (next == NavDebugPayloads.SHOW_NOTHING) {
                // gone now, not when the server's word comes back
                NavDebugView.reset();
            } else {
                // ahead of the server's word, so a second press straight after goes on from this one
                boolean withCells = next == NavDebugPayloads.SHOW_PATHS_AND_CELLS
                        || next == NavDebugPayloads.SHOW_PATHS_AND_REGIONS;
                NavDebugView.setShowing(
                        true,
                        withCells ? cells > 0 ? cells : NavDebug.DEFAULT_RADIUS : 0,
                        next != NavDebugPayloads.SHOW_PATHS_AND_REGIONS
                                ? 0
                                : regions ? NavDebugView.showingRegions() : 1);
            }
            said = switch (next) {
                case NavDebugPayloads.SHOW_PATHS -> "es.nav_debug.paths";
                case NavDebugPayloads.SHOW_PATHS_AND_CELLS -> "es.nav_debug.paths_and_cells";
                case NavDebugPayloads.SHOW_PATHS_AND_REGIONS -> "es.nav_debug.paths_and_regions";
                default -> "es.nav_debug.off";
            };
        }
        Component message = Component.translatable(said);
        // vanilla's KeyboardHandler.debugFeedbackTranslated, which is private
        minecraft
                .gui
                .getChat()
                .addMessage(Component.empty()
                        .append(Component.translatable("debug.prefix")
                                .withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                        .append(CommonComponents.SPACE)
                        .append(message));
        return message;
    }
}
