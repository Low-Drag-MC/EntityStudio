package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;

/**
 * Takes a spark profile of a full animation frame at crowd size, and prints the viewer link.
 *
 * <p><b>Why a scenario rather than "start the game and type it".</b> The interesting frame is 1510
 * entities all evaluating, which takes a specific world state to set up; doing it by hand is both
 * slow and not reproducible. This spawns exactly what {@code es_bench} spawns, profiles for twenty
 * seconds, and logs whatever spark replies with — normally a URL anyone can open.
 *
 * <p>Not part of the {@code entitystudio} group: it is a tool, not a check. Nothing here asserts
 * anything about performance, because a wall-clock assertion is flaky on a busy machine and
 * meaningless on a fast one. Run it deliberately:
 * {@code gradlew runClient -PldTest=es_spark}.
 *
 * <p>spark is a {@code localRuntime} dependency, so it exists in a dev run and in nothing else.
 * If it is absent the scenario says so and stops rather than failing obscurely.
 */
@LDLRegisterClient(name = "es_spark", group = "entitystudio_tools", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SparkProfileScenario implements UIScenario {

    /**
     * What spark said. Static because the command has to run on the SERVER thread (a client
     * player's command source has no server behind it), and the step that reports runs on the
     * client — there is no per-scenario state that spans both.
     */
    private static final List<String> REPLY_LOG = java.util.Collections.synchronizedList(new ArrayList<>());

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "perf", "tool").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.step("close the editor, we want the world", ctx -> ctx.mc().setScreen(null));

        s.check("spark is on the classpath", ctx -> {
            try {
                Class.forName("me.lucko.spark.neoforge.NeoForgeSparkMod");
                return true;
            } catch (ClassNotFoundException e) {
                ctx.log("spark is not loaded — add it to localRuntime in build.gradle");
                return false;
            }
        });

        // the same subject and crowd the bench uses, so the profile is of the frame we argue about
        EsUiTest.esCommand(s, "clear");
        s.settleMs(500);
        EsUiTest.esCommand(s, "bench 2000");
        s.settleMs(6000).step("let the crowd settle into a steady frame", ctx -> {
        });

        s.server("spark profiler start", sc -> run(sc.server(), sc.player(),
                        "spark profiler start --thread * --interval 4"))
                // A CLIENT step, not just a settle: a settle between two server steps is not a
                // wait, and the first attempt profiled for sixty milliseconds and uploaded nothing
                // worth reading.
                .settleMs(20_000)
                .step("hold a steady frame while the profiler samples", ctx -> {
                })
                .settleMs(1000)
                .server("spark profiler stop", sc -> run(sc.server(), sc.player(), "spark profiler stop"))
                .step("report", ctx -> {
                    for (String line : REPLY_LOG) {
                        ctx.log("[spark] " + line);
                    }
                })
                .screenshot("70_spark_crowd");

        s.teardownServer("clear the crowd", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es clear"));
    }

    /**
     * Runs a command and collects what it says back.
     *
     * <p>The reply is the whole point here — spark answers with the viewer link — so this cannot use
     * the suppressed-output source every other scenario uses.
     */
    private static void run(MinecraftServer server, net.minecraft.server.level.ServerPlayer player,
                            String command) {
        if (server == null || player == null) {
            REPLY_LOG.add("no integrated server");
            return;
        }
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                REPLY_LOG.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = new CommandSourceStack(sink, player.position(), player.getRotationVector(),
                player.serverLevel(), 4, player.getName().getString(), player.getDisplayName(), server, player);
        server.getCommands().performPrefixedCommand(source, command);
    }
}
