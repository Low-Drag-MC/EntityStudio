package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavRegionHierarchy;
import com.lowdragmc.entitystudio.core.navigation.NavSearchTrace;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.NavVolume;
import com.lowdragmc.entitystudio.core.navigation.NavVolumeRegions;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import it.unimi.dsi.fastutil.chars.CharArrayList;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The navigation debug view, the server's half</b> — Unreal's "show navigation" and the Gameplay Debugger's
 * navmesh and path categories, for a voxel world (doc 50 G1, §5.6). A player sees:
 * <ul>
 *   <li>the cells around them ({@code /es nav show}, or F3+R's second setting): the published sections within a
 *       radius are streamed to them, and they are told to forget the ones that left it or were dropped. A viewer of
 *       the cells is also an invoker while they look, so the sections around them are built — what makes the view
 *       useful before any agent exists, and it is said so in the command's reply;</li>
 *   <li>the paths being followed around them (F3+R): every body with a running {@code path_following} within
 *       {@value #PATHS_RADIUS} blocks — its path, where it is steered, its goal and how it ended its last move —
 *       looked at every {@value #PATHS_PERIOD_TICKS} ticks and sent whole when anything in it changed;</li>
 *   <li>and what the search of the body nearest their crosshair went through — Unreal's navigation testing actor's
 *       "Gather Detailed Info". The nearest bodies around a viewer, and the one looked at, keep what their searches
 *       go through while they are there ({@link PathFollowingComponent#setRecordingSearches}); nobody's are kept
 *       when nobody looks.</li>
 * </ul>
 * Every change to what a player is shown is told to them ({@link NavDebugPayloads.Showing}), so their F3+R goes on
 * from where the view really is — after a command, a refusal, or the permission taken away.
 *
 * <p>⚠️ Gated as the debugger is ({@code DebugNetwork.mayDebug}): a singleplayer host or an operator.
 * Where a body can go and where it is going are information, on a server.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavDebug {

    public static final int DEFAULT_RADIUS = 32;
    public static final int MAX_RADIUS = 128;
    /** How far from a viewer the paths are shown — as far as the cells are drawn. */
    public static final int PATHS_RADIUS = 64;

    private static final int PERIOD_TICKS = 2;
    /** Five times a second, as the debugger's readings: faster than anybody reads a path. */
    private static final int PATHS_PERIOD_TICKS = 4;
    /** A body farther off the crosshair than this is not the one looked at. */
    private static final double FOCUS_CONE_COS = Math.cos(Math.toRadians(45.0));
    /**
     * The nearest this many bodies around a viewer keep what their searches go through — so one looked at next has
     * its last search to show at once — and the one looked at. Not all of them: a crowd's would be tens of megabytes.
     */
    private static final int RECORDED_BODIES = 32;
    /** Sections per message: a few hundred kilobytes at the very most, usually far less. */
    private static final int SECTIONS_PER_MESSAGE = 32;
    /** Path points in one message, every body's together: two hundred kilobytes at the most. */
    static final int POINTS_PER_MESSAGE = 8192;

    private static final Map<UUID, Viewer> VIEWERS = new LinkedHashMap<>();
    /** What a viewer is taken to have of a section to be sent again: no section the level publishes. */
    private static final NavSection RESEND = NavSection.empty(0, 0, 0, -1L, -1);
    /** The bodies keeping what their searches go through: within some viewer's reach at the last look. */
    private static final ReferenceOpenHashSet<PathFollowingComponent> RECORDING = new ReferenceOpenHashSet<>();

    private static final class Viewer {
        /** How far the cells are shown; 0 when they are not. */
        int cells;
        /**
         * Which level of the region graph the cells are coloured by (doc 50 §5.12), 1 its first; 0 for their ground —
         * sent with each cell's region or group at that level then.
         */
        int regions;
        /**
         * Whether the cells shown are the air's (doc 59 §9.5): the blocks a body that flies can be in that are next to
         * one it cannot, coloured by their piece of the section's air.
         */
        boolean air;
        /** Whether the paths, and the search looked at, are shown. */
        boolean paths;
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
        /** By key, the stamp of the coarse cell whose groups a section was sent coloured by; −1 sent by its ground. */
        final Long2LongOpenHashMap sentStamp = new Long2LongOpenHashMap();
        /** The body looked at, by entity id, and the search of it this viewer was sent; −1 and null for none. */
        int focus = -1;

        @Nullable
        PathFollowingComponent.SearchRecord searchSent;
        /** The last paths sent, folded into a number — the same again is not sent — and whether any were. */
        long pathsSent;

        boolean pathsSentAny;
    }

    /**
     * What a viewer's look found: the bodies with a running path following within {@link #PATHS_RADIUS}, nearest
     * first, and the one nearest the crosshair — within 45° of it, never the viewer's own body — or null.
     */
    public record Survey(List<Seen> nearestFirst, @Nullable Seen focus) {}

    /** A body with a path following near a viewer, and how far — squared. */
    public record Seen(Entity body, PathFollowingComponent following, double distanceSqr) {}

    private NavDebug() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(
                NavDebugPayloads.Sections.TYPE, NavDebugPayloads.Sections.STREAM_CODEC, NavDebugView::receive);
        registrar.playToClient(
                NavDebugPayloads.Forget.TYPE, NavDebugPayloads.Forget.STREAM_CODEC, NavDebugView::receive);
        registrar.playToClient(NavDebugPayloads.Paths.TYPE, NavDebugPayloads.Paths.STREAM_CODEC, NavDebugView::receive);
        registrar.playToClient(NavDebugPayloads.Trace.TYPE, NavDebugPayloads.Trace.STREAM_CODEC, NavDebugView::receive);
        registrar.playToClient(
                NavDebugPayloads.Showing.TYPE, NavDebugPayloads.Showing.STREAM_CODEC, NavDebugView::receive);
        registrar.playToServer(NavDebugPayloads.Show.TYPE, NavDebugPayloads.Show.STREAM_CODEC, NavDebug::onShow);
    }

    /** Whether this player may be shown the navigation: a singleplayer host or an operator. */
    public static boolean mayView(ServerPlayer player) {
        var server = player.getServer();
        return server != null && (server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2));
    }

    /** F3+R: one of {@link NavDebugPayloads#SHOW_NOTHING} and the three after it. */
    private static void onShow(NavDebugPayloads.Show payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (payload.what() == NavDebugPayloads.SHOW_NOTHING) {
            hide(player);
            return;
        }
        if (!mayView(player)) {
            // ⚠️ said to them, not swallowed: the client asks the same of itself first, so this is a client that
            // thinks otherwise — a permission taken away a moment ago
            player.sendSystemMessage(
                    Component.literal("[es] showing navigation needs a singleplayer world or operator permission"));
            hide(player);
            return;
        }
        Viewer was = VIEWERS.get(player.getUUID());
        boolean withCells = payload.what() == NavDebugPayloads.SHOW_PATHS_AND_CELLS
                || payload.what() == NavDebugPayloads.SHOW_PATHS_AND_REGIONS;
        int cells = !withCells ? 0 : was != null && was.cells > 0 ? was.cells : DEFAULT_RADIUS;
        // by region: at the level a command chose, if it did — the first, if not
        int regions = payload.what() != NavDebugPayloads.SHOW_PATHS_AND_REGIONS
                ? 0
                : was != null && was.regions > 0 ? was.regions : 1;
        configure(player, cells, true, regions);
    }

    /**
     * Starts (or restarts, with a new radius) showing {@code player} the cells around them, coloured by their region at
     * level {@code regions} of the region graph (doc 50 §5.12), or by their ground at 0 — the paths as they were.
     */
    public static void show(ServerPlayer player, int radius, int regions) {
        Viewer was = VIEWERS.get(player.getUUID());
        configure(
                player,
                Mth.clamp(radius, 8, MAX_RADIUS),
                was != null && was.paths,
                Mth.clamp(regions, 0, NavRegionHierarchy.TOP));
        air(player, false);
    }

    /**
     * Shows {@code player} the air around them instead of the ground (doc 59 §9.5): within {@code radius}, the blocks a
     * body that flies can be in next to ones it cannot, a square under each, coloured by their piece of the section.
     */
    public static void showAir(ServerPlayer player, int radius) {
        Viewer was = VIEWERS.get(player.getUUID());
        configure(player, Mth.clamp(radius, 8, MAX_RADIUS), was != null && was.paths, 1);
        air(player, true);
    }

    private static void air(ServerPlayer player, boolean air) {
        Viewer viewer = VIEWERS.get(player.getUUID());
        if (viewer != null && viewer.air != air) {
            viewer.air = air;
            for (Long2ObjectMap.Entry<NavSection> sent : viewer.sent.long2ObjectEntrySet()) {
                sent.setValue(RESEND);
            }
        }
    }

    /** The level of the region graph {@code player} is shown the cells coloured by; 0 for none. */
    public static int viewingRegions(ServerPlayer player) {
        Viewer viewer = VIEWERS.get(player.getUUID());
        return viewer != null && viewer.cells > 0 ? viewer.regions : 0;
    }

    public static boolean isViewing(ServerPlayer player) {
        return VIEWERS.containsKey(player.getUUID());
    }

    /** Whether {@code player} is being shown the paths around them. */
    public static boolean isViewingPaths(ServerPlayer player) {
        Viewer viewer = VIEWERS.get(player.getUUID());
        return viewer != null && viewer.paths;
    }

    /** Stops showing {@code player} anything, and has them forget what they were shown. */
    public static void hide(ServerPlayer player) {
        Viewer viewer = VIEWERS.remove(player.getUUID());
        if (viewer != null) {
            detach(viewer);
        }
        forgetAll(player);
    }

    /**
     * Shows {@code player} the cells within {@code cells} (0: none), coloured by their region at level {@code regions} (0:
     * by their ground), and the paths or not; what stops being shown is forgotten on their side — and only that — and
     * they are told what they are shown now.
     */
    private static void configure(ServerPlayer player, int cells, boolean paths, int regions) {
        if (cells <= 0 && !paths) {
            hide(player);
            return;
        }
        Viewer viewer = VIEWERS.computeIfAbsent(player.getUUID(), id -> new Viewer());
        if (cells <= 0) {
            regions = 0;
        }
        if (viewer.cells != cells) {
            dropCells(viewer);
            viewer.cells = cells;
            ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
        } else if (viewer.regions != regions) {
            // the same cells, with their regions or without: every section sent again — its key kept, so one that
            // leaves
            // the radius before it is sent again is still forgotten on the viewer's side (G4a review R1)
            for (Long2ObjectMap.Entry<NavSection> sent : viewer.sent.long2ObjectEntrySet()) {
                sent.setValue(RESEND);
            }
        }
        viewer.regions = regions;
        if (viewer.paths && !paths) {
            dropPaths(viewer);
            ESPackets.sendTo(player, new NavDebugPayloads.Paths(List.of()));
            ESPackets.sendTo(player, NavDebugPayloads.Trace.none());
        }
        viewer.paths = paths;
        ESPackets.sendTo(player, new NavDebugPayloads.Showing(paths, cells, regions));
    }

    private static void forgetAll(ServerPlayer player) {
        ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
        ESPackets.sendTo(player, new NavDebugPayloads.Paths(List.of()));
        ESPackets.sendTo(player, NavDebugPayloads.Trace.none());
        ESPackets.sendTo(player, new NavDebugPayloads.Showing(false, 0, 0));
    }

    private static void detach(Viewer viewer) {
        dropCells(viewer);
        dropPaths(viewer);
        viewer.player = null;
        viewer.level = null;
    }

    private static void dropCells(Viewer viewer) {
        if (viewer.level != null && viewer.invoker != null) {
            NavigationSystem system = NavigationSystem.existing(viewer.level);
            if (system != null) {
                system.removeInvoker(viewer.invoker);
            }
        }
        viewer.invoker = null;
        viewer.sent.clear();
        viewer.sentStamp.clear();
    }

    private static void dropPaths(Viewer viewer) {
        viewer.focus = -1;
        viewer.searchSent = null;
        viewer.pathsSentAny = false;
    }

    /** The server is going away: nobody is viewing anything on the next one, and the bodies go with this one. */
    static void reset() {
        VIEWERS.clear();
        RECORDING.clear();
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
        if (VIEWERS.isEmpty() && RECORDING.isEmpty()) {
            return;
        }
        int tick = event.getServer().getTickCount();
        boolean cellsDue = tick % PERIOD_TICKS == 0;
        // the bodies keeping their searches after this look; the ones that were and are not let them go
        ReferenceOpenHashSet<PathFollowingComponent> watched =
                tick % PATHS_PERIOD_TICKS == 0 ? new ReferenceOpenHashSet<>() : null;
        if (!cellsDue && watched == null) {
            return;
        }
        List<UUID> gone = null;
        for (Map.Entry<UUID, Viewer> entry : VIEWERS.entrySet()) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || !mayView(player)) {
                (gone == null ? gone = new ArrayList<>() : gone).add(entry.getKey());
                detach(entry.getValue());
                if (player != null) {
                    // lost the permission: what they were shown goes too, and they are told so
                    forgetAll(player);
                }
                continue;
            }
            update(player, entry.getValue(), cellsDue, watched);
        }
        if (gone != null) {
            gone.forEach(VIEWERS::remove);
        }
        if (watched != null) {
            recordSearchesOf(watched);
        }
    }

    private static void update(
            ServerPlayer player,
            Viewer viewer,
            boolean cellsDue,
            @Nullable ReferenceOpenHashSet<PathFollowingComponent> watched) {
        ServerLevel level = player.serverLevel();
        if (viewer.level != level || viewer.player != player) {
            // another level, or a new player object (respawned): start over, from nothing on their side
            detach(viewer);
            viewer.player = player;
            viewer.level = level;
            ESPackets.sendTo(player, new NavDebugPayloads.Forget(new long[0], true));
            ESPackets.sendTo(player, new NavDebugPayloads.Paths(List.of()));
            ESPackets.sendTo(player, NavDebugPayloads.Trace.none());
        }
        if (viewer.cells > 0 && viewer.invoker == null) {
            ServerLevel here = level;
            viewer.invoker = NavInvoker.following(
                    player::position,
                    viewer.cells + 16.0,
                    viewer.cells + 48.0,
                    () -> !player.isRemoved() && player.level() == here);
            NavigationSystem.of(level).addInvoker(viewer.invoker);
        }
        if (viewer.cells > 0 && cellsDue) {
            sendCells(player, viewer, level);
        }
        if (viewer.paths && watched != null) {
            sendPaths(player, viewer, level, watched);
        }
    }

    /**
     * {@code section}'s air as cells to draw: each block a body that flies can be in with one beside it in the section it
     * cannot, a square at its floor, its region its piece.
     */
    private static NavDebugPayloads.SectionCells airCells(NavSection section) {
        NavVolume volume = section.volume();
        NavVolumeRegions pieces = section.volumeRegions(false);
        LongArrayList cells = new LongArrayList();
        CharArrayList regions = new CharArrayList();
        if (!volume.allOpen(false) && pieces.count() > 0) {
            for (int i = 0; i < 4096; i++) {
                int lx = i & 15;
                int lz = i >> 4 & 15;
                int ly = i >> 8;
                int piece = pieces.region(lx, ly, lz);
                if (piece < 0
                        || !(closed(pieces, lx - 1, ly, lz)
                                || closed(pieces, lx + 1, ly, lz)
                                || closed(pieces, lx, ly - 1, lz)
                                || closed(pieces, lx, ly + 1, lz)
                                || closed(pieces, lx, ly, lz - 1)
                                || closed(pieces, lx, ly, lz + 1))) {
                    continue;
                }
                cells.add(NavCell.of(i, 0, 16, 0, 0, 0, 0, 0L));
                regions.add((char) piece);
            }
        }
        return new NavDebugPayloads.SectionCells(section.key(), cells.toLongArray(), regions.toCharArray());
    }

    private static boolean closed(NavVolumeRegions pieces, int lx, int ly, int lz) {
        return lx >= 0 && lx < 16 && ly >= 0 && ly < 16 && lz >= 0 && lz < 16 && pieces.region(lx, ly, lz) < 0;
    }

    private static void sendCells(ServerPlayer player, Viewer viewer, ServerLevel level) {
        NavigationSystem system = NavigationSystem.of(level);
        int radius = viewer.cells;
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        int reach = radius / 16 + 1;
        int cx = Mth.floor(px) >> 4;
        int cy = Mth.floor(py) >> 4;
        int cz = Mth.floor(pz) >> 4;
        List<NavDebugPayloads.SectionCells> batch = new ArrayList<>();
        Long2ObjectOpenHashMap<NavSection> inRange = new Long2ObjectOpenHashMap<>();
        for (int sy = Math.max(level.getMinSection(), cy - reach);
                sy <= Math.min(level.getMaxSection() - 1, cy + reach);
                sy++) {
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
        ObjectIterator<Long2ObjectMap.Entry<NavSection>> had =
                viewer.sent.long2ObjectEntrySet().fastIterator();
        while (had.hasNext()) {
            long key = had.next().getLongKey();
            if (!inRange.containsKey(key)) {
                had.remove();
                viewer.sentStamp.remove(key);
                forget.add(key);
            }
        }
        for (Long2ObjectMap.Entry<NavSection> each : Long2ObjectMaps.fastIterable(inRange)) {
            if (batch.size() >= SECTIONS_PER_MESSAGE) {
                break;
            }
            NavSection section = each.getValue();
            // by a coarser level: its groups, and the stamp of the cell over the section they are that cell's in — a
            // cell
            // made again numbers its groups again, and the section is sent again with them
            int[] groups = null;
            long[] stamp = {0L};
            if (viewer.regions >= 2) {
                groups = system.regionGroups(section, viewer.regions, stamp);
                if (groups == null) {
                    // not under cells made of it yet: sent coloured by its ground, and again once it is
                    stamp[0] = -1L;
                }
            }
            if (viewer.sent.get(each.getLongKey()) == section
                    && (viewer.regions < 2 || viewer.sentStamp.get(each.getLongKey()) == stamp[0])) {
                continue;
            }
            viewer.sent.put(each.getLongKey(), section);
            viewer.sentStamp.put(each.getLongKey(), stamp[0]);
            if (viewer.air) {
                batch.add(airCells(section));
                continue;
            }
            long[] cells = new long[section.size()];
            boolean byRegion = viewer.regions == 1 || groups != null;
            char[] regions = new char[byRegion ? cells.length : 0];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = section.cell(i);
                if (byRegion) {
                    int region = section.regions().region(i);
                    regions[i] = (char) (groups == null ? region : groups[region]);
                }
            }
            batch.add(new NavDebugPayloads.SectionCells(section.key(), cells, regions));
        }
        if (!forget.isEmpty()) {
            ESPackets.sendTo(player, new NavDebugPayloads.Forget(forget.toLongArray(), false));
        }
        if (!batch.isEmpty()) {
            ESPackets.sendTo(player, new NavDebugPayloads.Sections(batch));
        }
    }

    /**
     * The paths followed around {@code player}, when anything in them changed since they were last sent; and the
     * search of the one nearest their crosshair, when it is not the one they were last sent.
     */
    private static void sendPaths(
            ServerPlayer player,
            Viewer viewer,
            ServerLevel level,
            ReferenceOpenHashSet<PathFollowingComponent> watched) {
        Survey survey = survey(level, player.position(), player.getEyePosition(), player.getLookAngle(), player);
        List<Seen> seen = survey.nearestFirst();
        for (int i = 0; i < Math.min(RECORDED_BODIES, seen.size()); i++) {
            watched.add(seen.get(i).following());
        }
        long now = level.getGameTime();
        List<NavDebugPayloads.BodyPath> read = new ArrayList<>(Math.min(seen.size(), NavDebugPayloads.MAX_BODIES));
        for (int i = 0; i < Math.min(seen.size(), NavDebugPayloads.MAX_BODIES); i++) {
            read.add(bodyPath(seen.get(i).body(), seen.get(i).following(), now));
        }
        List<NavDebugPayloads.BodyPath> bodies = budgeted(read);
        long folded = fold(bodies);
        if (!viewer.pathsSentAny || folded != viewer.pathsSent) {
            viewer.pathsSent = folded;
            viewer.pathsSentAny = true;
            ESPackets.sendTo(player, new NavDebugPayloads.Paths(bodies));
        }
        Seen focus = survey.focus();
        int focusedId = focus == null ? -1 : focus.body().getId();
        PathFollowingComponent.SearchRecord search =
                focus == null ? null : focus.following().lastSearch();
        if (focus != null) {
            watched.add(focus.following());
        }
        if (focusedId != viewer.focus || search != viewer.searchSent) {
            viewer.focus = focusedId;
            viewer.searchSent = search;
            ESPackets.sendTo(player, search == null ? NavDebugPayloads.Trace.none() : trace(focusedId, search));
        }
    }

    /**
     * <b>What a viewer at {@code at}, their eyes at {@code eye} looking along {@code look}, has around them</b>: every
     * body with a running path following within {@link #PATHS_RADIUS}, nearest first, and the one nearest the
     * crosshair within 45° of it — never {@code viewer} itself, whose own body may follow paths too.
     */
    public static Survey survey(ServerLevel level, Vec3 at, Vec3 eye, Vec3 look, @Nullable Entity viewer) {
        List<Seen> seen = new ArrayList<>();
        Seen focus = null;
        double nearest = FOCUS_CONE_COS;
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(level)) {
            Entity body = runtime.entity();
            double distance = body.position().distanceToSqr(at);
            if (body.isRemoved() || distance > (double) PATHS_RADIUS * PATHS_RADIUS) {
                continue;
            }
            PathFollowingComponent following = runtime.find(PathFollowingComponent.class);
            if (following == null) {
                continue;
            }
            Seen each = new Seen(body, following, distance);
            seen.add(each);
            if (body == viewer) {
                continue;
            }
            Vec3 toward = body.getBoundingBox().getCenter().subtract(eye);
            double length = toward.length();
            double cos = length < 1.0E-6 ? 1.0 : toward.dot(look) / length;
            if (cos > nearest) {
                nearest = cos;
                focus = each;
            }
        }
        seen.sort((a, b) -> Double.compare(a.distanceSqr(), b.distanceSqr()));
        return new Survey(seen, focus);
    }

    /**
     * {@code nearestFirst} as one message carries it: at most {@link NavDebugPayloads#MAX_BODIES}, and their paths'
     * points {@link #POINTS_PER_MESSAGE} in all — the farthest, past that, go with what they are doing and no path.
     */
    public static List<NavDebugPayloads.BodyPath> budgeted(List<NavDebugPayloads.BodyPath> nearestFirst) {
        List<NavDebugPayloads.BodyPath> bodies =
                new ArrayList<>(Math.min(nearestFirst.size(), NavDebugPayloads.MAX_BODIES));
        int points = POINTS_PER_MESSAGE;
        for (NavDebugPayloads.BodyPath read : nearestFirst) {
            if (bodies.size() == NavDebugPayloads.MAX_BODIES) {
                break;
            }
            int size = read.points().length / 3;
            if (size > points) {
                read = new NavDebugPayloads.BodyPath(
                        read.entityId(),
                        read.status(),
                        read.requestId(),
                        read.ownPath(),
                        read.partial(),
                        read.direct(),
                        read.onSearchedPath(),
                        read.pathSize(),
                        new double[0],
                        new byte[0],
                        read.segmentEnd(),
                        read.aim(),
                        read.goal(),
                        read.reach(),
                        read.lastCode(),
                        read.lastFlags(),
                        read.lastTick());
                size = 0;
            }
            points -= size;
            bodies.add(read);
        }
        return bodies;
    }

    /** {@code bodies} folded into a number: two readings that fold the same say the same. */
    private static long fold(List<NavDebugPayloads.BodyPath> bodies) {
        long hash = bodies.size();
        for (NavDebugPayloads.BodyPath body : bodies) {
            hash = hash * 31 + body.entityId();
            hash = hash * 31 + body.status();
            hash = hash * 31 + body.requestId();
            hash = hash * 31
                    + (body.ownPath() ? 1 : 0)
                    + (body.partial() ? 2 : 0)
                    + (body.direct() ? 4 : 0)
                    + (body.onSearchedPath() ? 8 : 0);
            hash = hash * 31 + body.pathSize();
            hash = hash * 31 + Arrays.hashCode(body.points());
            hash = hash * 31 + Arrays.hashCode(body.kinds());
            hash = hash * 31 + body.segmentEnd();
            hash = hash * 31 + Arrays.hashCode(body.aim());
            hash = hash * 31 + Arrays.hashCode(body.goal());
            hash = hash * 31 + Float.floatToIntBits(body.reach());
            hash = hash * 31 + body.lastCode();
            hash = hash * 31 + body.lastFlags();
            hash = hash * 31 + body.lastTick();
        }
        return hash;
    }

    /** {@code following}'s move as the debug view draws it — at {@code now}, the level's game time. */
    public static NavDebugPayloads.BodyPath bodyPath(Entity body, PathFollowingComponent following, long now) {
        PathFollowingStatus status = following.status();
        NavPath path = status == PathFollowingStatus.IDLE ? null : following.path();
        double[] points = points(path);
        byte[] kinds = new byte[points.length / 3];
        for (int i = 0; i < kinds.length; i++) {
            kinds[i] = path.kind(i);
        }
        PathFollower.Goal goal = following.goal();
        Vec3 aim = status == PathFollowingStatus.IDLE ? null : following.currentTargetLocation();
        MoveRequest request = following.currentRequest();
        PathFollowingComponent.SearchRecord search = following.lastSearch();
        PathFollowingResult last = following.lastResult();
        return new NavDebugPayloads.BodyPath(
                body.getId(),
                status.ordinal(),
                following.currentRequestId(),
                following.isFollowingOwnPath(),
                following.hasPartialPath(),
                request != null && !request.usePathfinding(),
                path != null && search != null && search.path() == path,
                path == null ? 0 : path.size(),
                points,
                kinds,
                following.currentSegmentEnd(),
                aim == null ? new double[0] : new double[] {aim.x, aim.y, aim.z},
                goal == null ? new double[0] : new double[] {goal.x(), goal.y(), goal.z()},
                (float) following.reachRadius(),
                last == null ? -1 : last.code().ordinal(),
                last == null ? 0 : last.flags(),
                last == null ? 0L : following.lastResultTick());
    }

    /** {@code search}, the body {@code entityId}'s, as the debug view draws it. */
    public static NavDebugPayloads.Trace trace(int entityId, PathFollowingComponent.SearchRecord search) {
        NavSearchTrace explored = search.explored();
        return new NavDebugPayloads.Trace(
                entityId,
                search.status().ordinal(),
                explored.footprint(),
                explored.reached(),
                explored.expanded(),
                explored.x(),
                explored.z(),
                explored.stand16(),
                explored.cost(),
                explored.closed(),
                points(search.path()),
                new double[] {
                    search.from().x, search.from().y, search.from().z, search.to().x, search.to().y, search.to().z
                });
    }

    /** {@code path}'s points, x y z each — as many as a message takes; none without one. */
    private static double[] points(@Nullable NavPath path) {
        int size = path == null ? 0 : Math.min(path.size(), NavDebugPayloads.MAX_POINTS);
        double[] points = new double[size * 3];
        for (int i = 0; i < size; i++) {
            points[i * 3] = path.x(i);
            points[i * 3 + 1] = path.y(i);
            points[i * 3 + 2] = path.z(i);
        }
        return points;
    }

    /**
     * <b>The bodies whose searches are kept from now on</b> ({@link PathFollowingComponent#setRecordingSearches}):
     * {@code watched}, and no others — those that were let go of theirs.
     */
    public static void recordSearchesOf(Collection<PathFollowingComponent> watched) {
        ReferenceOpenHashSet<PathFollowingComponent> next = new ReferenceOpenHashSet<>(watched);
        for (PathFollowingComponent each : RECORDING) {
            if (!next.contains(each)) {
                each.setRecordingSearches(false);
            }
        }
        for (PathFollowingComponent each : next) {
            each.setRecordingSearches(true);
        }
        RECORDING.clear();
        RECORDING.addAll(next);
    }
}
