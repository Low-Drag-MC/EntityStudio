package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>{@code /es nav show}: a player sees the navigation cells around them</b> — Unreal's "show
 * navigation" and the Gameplay Debugger's navmesh category, for a voxel world.
 *
 * <p>The server streams the published sections within a radius of each viewer and tells them to forget
 * the ones that left it or were dropped. A viewer is also an invoker while they look, so the sections
 * around them are built — that is what makes the command useful before any agent exists, and it is said
 * so in the command's reply.
 *
 * <p>⚠️ Gated as the debugger is ({@code DebugNetwork.mayDebug}): a singleplayer host or an operator.
 * The cells say where a body can go, which on a server is information.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavDebug {

    public static final int DEFAULT_RADIUS = 32;
    public static final int MAX_RADIUS = 128;
    private static final int PERIOD_TICKS = 2;
    /** Sections per message: a few hundred kilobytes at the very most, usually far less. */
    private static final int SECTIONS_PER_MESSAGE = 32;

    private static final Map<UUID, Viewer> VIEWERS = new LinkedHashMap<>();

    private static final class Viewer {
        final int radius;
        /**
         * The player object the invoker follows. ⚠️ Respawning, or coming back from the End, makes a new
         * one under the same id; the invoker of the old one stops being valid and is dropped, so a new
         * object is a new attachment.
         */
        @Nullable
        ServerPlayer player;
        @Nullable
        ServerLevel level;
        @Nullable
        NavInvoker invoker;
        /** What this viewer has, by key — the very section object, so a rebuild is a different one. */
        final Long2ObjectOpenHashMap<NavSection> sent = new Long2ObjectOpenHashMap<>();

        Viewer(int radius) {
            this.radius = radius;
        }
    }

    private NavDebug() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(NavDebugPayloads.Sections.TYPE, NavDebugPayloads.Sections.STREAM_CODEC,
                NavDebugView::receive);
        registrar.playToClient(NavDebugPayloads.Forget.TYPE, NavDebugPayloads.Forget.STREAM_CODEC,
                NavDebugView::receive);
    }

    /** Whether this player may be shown the cells: a singleplayer host or an operator. */
    public static boolean mayView(ServerPlayer player) {
        var server = player.getServer();
        return server != null && (server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2));
    }

    /** Starts (or restarts, with a new radius) showing {@code player} the cells around them. */
    public static void show(ServerPlayer player, int radius) {
        hide(player);
        VIEWERS.put(player.getUUID(), new Viewer(Mth.clamp(radius, 8, MAX_RADIUS)));
        ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
    }

    public static boolean isViewing(ServerPlayer player) {
        return VIEWERS.containsKey(player.getUUID());
    }

    public static void hide(ServerPlayer player) {
        Viewer viewer = VIEWERS.remove(player.getUUID());
        if (viewer == null) {
            return;
        }
        detach(viewer);
        ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
    }

    private static void detach(Viewer viewer) {
        if (viewer.level != null && viewer.invoker != null) {
            NavigationSystem system = NavigationSystem.existing(viewer.level);
            if (system != null) {
                system.removeInvoker(viewer.invoker);
            }
        }
        viewer.player = null;
        viewer.level = null;
        viewer.invoker = null;
        viewer.sent.clear();
    }

    /** The server is going away: nobody is viewing anything on the next one. */
    static void reset() {
        VIEWERS.clear();
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        Viewer viewer = VIEWERS.remove(event.getEntity().getUUID());
        if (viewer != null) {
            detach(viewer);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (VIEWERS.isEmpty() || event.getServer().getTickCount() % PERIOD_TICKS != 0) {
            return;
        }
        List<UUID> gone = null;
        for (Map.Entry<UUID, Viewer> entry : VIEWERS.entrySet()) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || !mayView(player)) {
                (gone == null ? gone = new ArrayList<>() : gone).add(entry.getKey());
                detach(entry.getValue());
                if (player != null) {
                    // lost the permission: what they were shown goes too
                    ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
                }
                continue;
            }
            update(player, entry.getValue());
        }
        if (gone != null) {
            gone.forEach(VIEWERS::remove);
        }
    }

    private static void update(ServerPlayer player, Viewer viewer) {
        ServerLevel level = player.serverLevel();
        if (viewer.level != level || viewer.player != player) {
            detach(viewer);
            viewer.player = player;
            viewer.level = level;
            ServerLevel here = level;
            viewer.invoker = NavInvoker.following(player::position, viewer.radius + 16.0, viewer.radius + 48.0,
                    () -> !player.isRemoved() && player.level() == here);
            NavigationSystem.of(level).addInvoker(viewer.invoker);
            ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
        }
        NavigationSystem system = NavigationSystem.of(level);
        int radius = viewer.radius;
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        int reach = radius / 16 + 1;
        int cx = Mth.floor(px) >> 4;
        int cy = Mth.floor(py) >> 4;
        int cz = Mth.floor(pz) >> 4;
        List<NavDebugPayloads.SectionCells> batch = new ArrayList<>();
        Long2ObjectOpenHashMap<NavSection> inRange = new Long2ObjectOpenHashMap<>();
        for (int sy = Math.max(level.getMinSection(), cy - reach); sy <= Math.min(level.getMaxSection() - 1, cy + reach); sy++) {
            for (int sz = cz - reach; sz <= cz + reach; sz++) {
                for (int sx = cx - reach; sx <= cx + reach; sx++) {
                    double dx = (sx << 4) + 8 - px;
                    double dy = (sy << 4) + 8 - py;
                    double dz = (sz << 4) + 8 - pz;
                    if (dx * dx + dy * dy + dz * dz > (radius + 14.0) * (radius + 14.0)) {
                        continue;
                    }
                    NavSection section = system.section(sx, sy, sz);
                    if (section != null) {
                        inRange.put(section.key(), section);
                    }
                }
            }
        }
        LongArrayList forget = new LongArrayList();
        ObjectIterator<Long2ObjectMap.Entry<NavSection>> had = viewer.sent.long2ObjectEntrySet().fastIterator();
        while (had.hasNext()) {
            long key = had.next().getLongKey();
            if (!inRange.containsKey(key)) {
                had.remove();
                forget.add(key);
            }
        }
        for (Long2ObjectMap.Entry<NavSection> each : Long2ObjectMaps.fastIterable(inRange)) {
            if (batch.size() >= SECTIONS_PER_MESSAGE) {
                break;
            }
            NavSection section = each.getValue();
            if (viewer.sent.get(each.getLongKey()) == section) {
                continue;
            }
            viewer.sent.put(each.getLongKey(), section);
            long[] cells = new long[section.size()];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = section.cell(i);
            }
            batch.add(new NavDebugPayloads.SectionCells(section.key(), cells));
        }
        if (!forget.isEmpty()) {
            ESPackets.sendTo(player, new NavDebugPayloads.Forget(forget.toLongArray(), false));
        }
        if (!batch.isEmpty()) {
            ESPackets.sendTo(player, new NavDebugPayloads.Sections(batch));
        }
    }
}
