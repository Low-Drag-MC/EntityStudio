package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>{@code /es nav bench ...}</b> — the navigation bench in a world of one's own (doc 50 §5.16), round where the command
 * is run, in the chunks loaded there:
 * <ul>
 *   <li>{@code run <count> <near|mid|far|very_far> [radius]} — that many walkers, that band, the region graph on and off;</li>
 *   <li>{@code matrix [radius]} — 100, 500, 1000 and 2000 walkers, every band, on and off;</li>
 *   <li>{@code stop} — the session ended, its walkers gone;</li>
 *   <li>{@code clean} — every walker a bench left behind, gone.</li>
 * </ul>
 * The report goes to {@code nav-bench/} in the server's directory. Operators only: it adds thousands of entities.
 */
public final class NavBenchCommands {

    /** A square this many blocks round the player: within a server's usual simulation distance, where entities tick. */
    private static final int DEFAULT_RADIUS = 128;

    private NavBenchCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        LiteralArgumentBuilder<CommandSourceStack> run = Commands.literal("run");
        for (NavBench.Band band : NavBench.Band.values()) {
            String name = band.name().toLowerCase(Locale.ROOT);
            run.then(Commands.argument("count", IntegerArgumentType.integer(1, 5000))
                    .then(Commands.literal(name)
                            .executes(context -> run(
                                    context.getSource(),
                                    IntegerArgumentType.getInteger(context, "count"),
                                    band,
                                    DEFAULT_RADIUS))
                            .then(Commands.argument("radius", IntegerArgumentType.integer(16, 4096))
                                    .executes(context -> run(
                                            context.getSource(),
                                            IntegerArgumentType.getInteger(context, "count"),
                                            band,
                                            IntegerArgumentType.getInteger(context, "radius"))))));
        }
        return Commands.literal("bench")
                .requires(source -> source.hasPermission(2))
                .then(run)
                .then(Commands.literal("matrix")
                        .executes(context -> matrix(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(16, 4096))
                                .executes(context -> matrix(
                                        context.getSource(), IntegerArgumentType.getInteger(context, "radius")))))
                .then(Commands.literal("stop").executes(context -> {
                    boolean was = NavBench.stop();
                    context.getSource()
                            .sendSuccess(
                                    () -> Component.literal(was ? "nav bench stopped" : "no nav bench running"), false);
                    return was ? 1 : 0;
                }))
                .then(Commands.literal("clean").executes(context -> clean(context.getSource())));
    }

    private static int run(CommandSourceStack source, int count, NavBench.Band band, int radius) {
        return start(source, NavBench.Plan.one(count, band, 10, 30), radius);
    }

    private static int matrix(CommandSourceStack source, int radius) {
        return start(source, NavBench.Plan.matrix(new int[] {100, 500, 1000, 2000}, 10, 30, false), radius);
    }

    private static int start(CommandSourceStack source, NavBench.Plan plan, int radius) {
        ServerLevel level = source.getLevel();
        Vec3 at = source.getPosition();
        Path out = reportFile(source.getServer().getServerDirectory());
        boolean started = NavBench.start(
                level,
                (int) Math.floor(at.x),
                (int) Math.floor(at.z),
                radius,
                plan,
                out,
                text -> source.sendSuccess(() -> Component.literal(text), false),
                level.getSeed() ^ 0x5eedL,
                null);
        if (!started) {
            source.sendFailure(Component.literal("a nav bench is running already — /es nav bench stop"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.literal("nav bench started; the report goes to " + out.toAbsolutePath()), false);
        return 1;
    }

    static Path reportFile(Path serverDirectory) {
        return serverDirectory
                .resolve("nav-bench")
                .resolve(
                        "report-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".md");
    }

    private static int clean(CommandSourceStack source) {
        List<Entity> found = new ArrayList<>();
        for (ServerLevel level : source.getServer().getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity.getTags().contains(NavBenchWalker.TAG)) {
                    found.add(entity);
                }
            }
        }
        found.forEach(Entity::discard);
        source.sendSuccess(() -> Component.literal(found.size() + " bench walkers gone"), false);
        return found.size();
    }
}
