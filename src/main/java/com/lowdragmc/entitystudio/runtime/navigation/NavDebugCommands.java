package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavRegionHierarchy;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.bench.NavBench;
import com.lowdragmc.entitystudio.runtime.navigation.bench.NavBenchCommands;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /es nav ...} — navigation's console commands (doc 50 G1):
 * <ul>
 *   <li>{@code show [radius [air | regions [level]]]} — see the cells around you (and have them built while you look),
 *       coloured by their region with {@code regions}, or by their group at a coarser level of the region graph, 2 to
 *       5, with a level (doc 50 §5.12); with {@code air}, the air a body that flies can be in where it meets what it
 *       cannot (doc 59 §10.3);</li>
 *   <li>{@code hide};</li>
 *   <li>{@code cell} — the cell your feet are in, every field of it;</li>
 *   <li>{@code stats} — the block table, the workers, and this level's sections: how many, how long a build
 *       takes, how much memory;</li>
 *   <li>{@code rebuild} — every tracked section of this level built again;</li>
 *   <li>{@code bench ...} — {@link NavBenchCommands}, only where the bench is there at all
 *       ({@link NavBench#enabled}).</li>
 * </ul>
 */
public final class NavDebugCommands {

    private NavDebugCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        LiteralArgumentBuilder<CommandSourceStack> nav = navCommands();
        if (NavBench.enabled()) {
            nav.then(NavBenchCommands.create());
        }
        return nav;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> navCommands() {
        return Commands.literal("nav")
                .then(Commands.literal("show")
                        .executes(context -> show(context.getSource(), NavDebug.DEFAULT_RADIUS, 0))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(8, NavDebug.MAX_RADIUS))
                                .executes(context ->
                                        show(context.getSource(), IntegerArgumentType.getInteger(context, "radius"), 0))
                                .then(Commands.literal("air")
                                        .executes(context -> showAir(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "radius"))))
                                .then(Commands.literal("regions")
                                        .executes(context -> show(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "radius"),
                                                1))
                                        .then(Commands.argument(
                                                        "level", IntegerArgumentType.integer(1, NavRegionHierarchy.TOP))
                                                .executes(context -> show(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "radius"),
                                                        IntegerArgumentType.getInteger(context, "level")))))))
                .then(Commands.literal("hide").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    NavDebug.hide(player);
                    context.getSource().sendSuccess(() -> Component.literal("navigation hidden"), false);
                    return 1;
                }))
                .then(Commands.literal("cell").executes(context -> cell(context.getSource())))
                .then(Commands.literal("stats").executes(context -> stats(context.getSource())))
                .then(Commands.literal("rebuild").executes(context -> {
                    NavigationSystem.of(context.getSource().getLevel()).rebuildAll();
                    context.getSource()
                            .sendSuccess(
                                    () -> Component.literal("every tracked section of this level will be built again"),
                                    false);
                    return 1;
                }));
    }

    private static int show(CommandSourceStack source, int radius, int regions) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!NavDebug.mayView(player)) {
            source.sendFailure(
                    Component.literal("showing navigation needs a singleplayer world or operator permission"));
            return 0;
        }
        NavDebug.show(player, radius, regions);
        source.sendSuccess(
                () -> Component.literal("showing navigation within " + radius + " blocks"
                        + (regions == 1
                                ? ", coloured by region,"
                                : regions > 1
                                        ? ", coloured by the groups of region level " + regions + " (cells "
                                                + (16 << (regions - 1)) + " blocks a side),"
                                        : "")
                        + " — and building it there while you look, since nothing else may be asking for it"),
                false);
        return 1;
    }

    private static int showAir(CommandSourceStack source, int radius) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!NavDebug.mayView(player)) {
            source.sendFailure(
                    Component.literal("showing navigation needs a singleplayer world or operator permission"));
            return 0;
        }
        NavDebug.showAir(player, radius);
        source.sendSuccess(
                () -> Component.literal("showing the air within " + radius + " blocks where it meets what a"
                        + " body that flies cannot be in, coloured by its pieces"),
                false);
        return 1;
    }

    private static int cell(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = player.serverLevel();
        NavigationSystem system = NavigationSystem.of(level);
        BlockPos feet = BlockPos.containing(player.position());
        for (BlockPos at : new BlockPos[] {feet, feet.below()}) {
            NavSection section = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
            if (section == null) {
                continue;
            }
            int found = section.find(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
            if (found < 0) {
                continue;
            }
            long cell = section.cell(found);
            int opening = section.opening(found);
            source.sendSuccess(() -> Component.literal(describe(at, cell, opening)), false);
            return 1;
        }
        source.sendFailure(Component.literal("no cell at your feet — either nothing to stand on here, or this section"
                + " is not built (try /es nav show)"));
        return 0;
    }

    /** {@code opening}: the area of opening the door or gate here, an add-on's ({@link NavSection#opening}), or −1. */
    static String describe(BlockPos at, long cell, int opening) {
        List<String> flags = new ArrayList<>();
        if (NavCell.has(cell, NavCell.NO_FLOOR)) {
            flags.add("no floor");
        }
        if (NavCell.has(cell, NavCell.CLIMB)) {
            flags.add("climb");
        }
        if (NavCell.has(cell, NavCell.SCAFFOLD)) {
            flags.add("scaffolding");
        }
        if (NavCell.has(cell, NavCell.SWIM)) {
            flags.add("swim");
        }
        if (NavCell.has(cell, NavCell.DOOR)) {
            flags.add(NavCell.has(cell, NavCell.BY_HAND) ? "door" : "door no hand opens");
        }
        if (NavCell.has(cell, NavCell.GATE)) {
            flags.add(NavCell.has(cell, NavCell.BY_HAND) ? "gate" : "gate no hand opens");
        }
        if (NavCell.has(cell, NavCell.OPEN)) {
            flags.add("open");
        }
        if (NavCell.has(cell, NavCell.DOOR | NavCell.GATE)) {
            flags.add(NavCell.has(cell, NavCell.AXIS_X) ? "through along x" : "through along z");
        }
        if (opening >= 0) {
            flags.add("opened as " + NavAreas.byIndex(opening).id());
        }
        if (NavCell.has(cell, NavCell.EDGE_UNKNOWN)) {
            flags.add("next to an unloaded chunk");
        }
        return "cell " + at.getX() + " " + at.getY() + " " + at.getZ()
                + ": floor +" + NavCell.floor(cell) + "/16"
                + ", headroom "
                + (NavCell.headroom(cell) == 255 ? "≥ 15.9" : String.format("%.2f", NavCell.headroom(cell) / 16f))
                + ", " + NavAreas.byIndex(NavCell.area(cell)).id()
                + (NavCell.water(cell) > 0 ? ", water " + NavCell.water(cell) / 8f : "")
                + (NavCell.slow(cell) > 0 ? ", speed ×" + String.format("%.2f", 1f - NavCell.slow(cell) / 64f) : "")
                + (NavCell.profile(cell) != 0 ? ", entry profile " + NavCell.profile(cell) : "")
                + (flags.isEmpty() ? "" : ", " + String.join(", ", flags));
    }

    private static int stats(CommandSourceStack source) {
        NavBlockTable table = NavBlockTable.current();
        if (table == null) {
            source.sendFailure(Component.literal("no block table yet — it is built when the server's data loads"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.literal("block table #" + table.generation() + ": " + table.states()
                        + " states, " + table.colliding() + " collide, " + table.dynamic()
                        + " worked out per position, "
                        + (table.failed() > 0 ? table.failed() + " could not be classified (solid), " : "")
                        + table.profiles().size() + " entry profiles, built in " + table.buildNanos() / 1_000_000
                        + " ms"),
                false);
        int threads = NavWorkers.threads();
        source.sendSuccess(
                () -> Component.literal(
                        threads <= 0
                                ? "workers: none — building on the server thread within its budget"
                                : "workers: " + threads + " threads"),
                false);
        NavigationSystem.Stats stats = NavigationSystem.of(source.getLevel()).stats();
        source.sendSuccess(
                () -> Component.literal("this level: " + stats.invokers() + " invokers, "
                        + stats.tracked() + " sections tracked, " + stats.published() + " built (" + stats.withCells()
                        + " with cells, " + stats.cells() + " cells), " + stats.dirty() + " to build, "
                        + stats.inFlight()
                        + " building"),
                false);
        source.sendSuccess(
                () -> Component.literal("builds: " + stats.builds() + " published, " + stats.empties()
                        + " empty without one, " + stats.discarded() + " thrown away"
                        + (stats.failed() > 0 ? ", " + stats.failed() + " failed" : "")
                        + "; one build p50 " + stats.buildP50Nanos() / 1000 + " µs, p99 "
                        + stats.buildP99Nanos() / 1000 + " µs; " + stats.changesSeen() + " block changes seen"),
                false);
        source.sendSuccess(
                () -> Component.literal("memory " + stats.memoryBytes() / 1024 + " KiB; last tick "
                        + stats.lastTickNanos() / 1000 + " µs on the server thread (" + stats.lastCopies()
                        + " sections copied)"),
                false);
        source.sendSuccess(
                () -> Component.literal("region levels: " + stats.regionCells() + " cells over the"
                        + " sections (" + stats.regionSlots() + " places kept), " + stats.regionCellBytes() / 1024
                        + " KiB, "
                        + stats.regionCellsWaiting()
                        + " to make again" + (stats.regionRemaking() ? " (making some now)" : "") + "; "
                        + stats.regionCellsMade() + " made so far, "
                        + (stats.regionCellsMade() == 0 ? 0 : stats.regionMakeNanos() / stats.regionCellsMade() / 1000)
                        + " µs each on average"),
                false);
        if (stats.queries() > 0 || stats.pendingQueries() > 0) {
            source.sendSuccess(
                    () -> Component.literal("path queries: " + stats.queries() + " answered ("
                            + stats.queryNodes() + " nodes expanded in all), " + stats.pendingQueries()
                            + " waiting; one"
                            + " query p50 " + stats.queryP50Nanos() / 1000 + " µs, p99 " + stats.queryP99Nanos() / 1000
                            + " µs"),
                    false);
            long[] uses = stats.queryUses();
            source.sendSuccess(
                    () -> Component.literal("answered by: " + stats.queriesPlain()
                            + " cell by cell alone; region graph " + uses[0] + " showed out of reach, " + uses[1]
                            + " went for the nearest, " + uses[2] + " held to a corridor (" + uses[3]
                            + " under coarser levels, "
                            + uses[4] + " a leg at a time, " + uses[6] + " searched again without it); " + uses[5]
                            + " went on through ground not built yet"),
                    false);
        }
        return 1;
    }
}
