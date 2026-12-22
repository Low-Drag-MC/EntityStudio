package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.ShadingModel;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * <b>What a shader graph costs under a shader pack</b> (doc 85): the same {@value #COUNT} spheres on {@code es:lit}, on
 * a lit graph, on {@code es:unlit}, on an unlit graph the pack draws, and on the same graph writing no depth, which our
 * own program draws after the pack, as it drew every graph before a pack's programs took one.
 *
 * <p>Once each for the longest frame while a graph's programs are built, and what the render thread was doing in it:
 * the graphs are new to the driver in every run, or its cache would answer. Then {@value #ROUNDS} rounds in turn for
 * the frame time, so what the machine does by itself lands on all of them: the best round is the one to compare.
 *
 * <p>A tool, as {@code es_iris_bench} is: it logs numbers and asserts only that each was drawn.
 */
@LDLRegisterClient(
        name = "es_iris_graph_bench",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphBenchScenario implements UIScenario {

    static final int COUNT = 600;
    static final int ROUNDS = 3;
    private static final int ACROSS = 30;

    private static final String LIT = "es_uitest:bench_lit";
    private static final String UNLIT = "es_uitest:bench_unlit";
    private static final String UNLIT_LATE = "es_uitest:bench_unlit_late";

    /** @param shader of the spheres' material, or null for no spheres */
    private record Case(String name, @Nullable String shader, boolean late) {}

    private static final List<Case> CASES = List.of(
            new Case("nothing", null, false),
            new Case("es:lit", BuiltinShaders.LIT_ID, false),
            new Case("a lit graph", LIT, false),
            new Case("es:unlit", BuiltinShaders.UNLIT_ID, false),
            new Case("an unlit graph", UNLIT, false),
            new Case("an unlit graph after the pack", UNLIT_LATE, true));

    private static final String PLACED = "es.iris_graph_bench.placed";
    private static final String FPS_LIMIT = "es.iris_graph_bench.fps_limit";
    private static final String VSYNC = "es.iris_graph_bench.vsync";

    private record Measured(double frameMs, double oursMs, int draws, int late) {}

    private final Map<String, List<Measured>> measured = new LinkedHashMap<>();
    private final Frames frames = new Frames();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf", "tool", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        Consumer<RenderFrameEvent.Pre> listener = event -> frames.next();
        s.teardown("the spheres and the graphs gone, the frame cap back", ctx -> {
            NeoForge.EVENT_BUS.unregister(listener);
            frames.stop();
            LocalPrefabs.destroy(ctx.get(PLACED));
            ShaderGraphs.unregister(LIT);
            ShaderGraphs.unregister(UNLIT);
            ShaderGraphs.unregister(UNLIT_LATE);
            Integer limit = ctx.get(FPS_LIMIT);
            Boolean vsync = ctx.get(VSYNC);
            if (limit != null) {
                ctx.mc().options.framerateLimit().set(limit);
            }
            if (vsync != null) {
                ctx.mc().options.enableVsync().set(vsync);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR).server("in the air in the morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 3000");
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, 0f);
        });
        s.settleMs(3000).step("the graphs; the frame cap off", ctx -> {
            IrisGraphSurfaceScenario.registerTextures();
            ShaderGraphs.register(LIT, graph(ShadingModel.LIT, true));
            ShaderGraphs.register(UNLIT, graph(ShadingModel.UNLIT, true));
            ShaderGraphs.register(UNLIT_LATE, graph(ShadingModel.UNLIT, false));
            var options = ctx.mc().options;
            ctx.put(FPS_LIMIT, options.framerateLimit().get());
            ctx.put(VSYNC, options.enableVsync().get());
            options.framerateLimit().set(260);
            options.enableVsync().set(false);
            NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, listener);
            frames.start(Thread.currentThread());
        });
        for (Case what : CASES) {
            place(s, what)
                    .step(
                            "the longest frame until it was",
                            ctx -> ctx.log(what.name() + ", until it was drawn as it will be: " + frames.longest()));
        }
        for (int round = 0; round < ROUNDS; round++) {
            CASES.forEach(what -> measure(s, what));
        }
        s.step(
                "all of them",
                ctx -> measured.forEach((name, rounds) -> {
                    Measured last = rounds.get(rounds.size() - 1);
                    ctx.log(String.format(
                            "[%s] %s: %.2f ms a frame at best (%s); ours %.3f ms; %d draws, %d late",
                            IrisCompat.packName(),
                            name,
                            rounds.stream().mapToDouble(Measured::frameMs).min().orElse(0),
                            rounds.stream()
                                    .map(one -> String.format("%.2f", one.frameMs()))
                                    .collect(Collectors.joining(", ")),
                            rounds.stream().mapToDouble(Measured::oursMs).min().orElse(0),
                            last.draws(),
                            last.late()));
                }));
    }

    private ScenarioBuilder place(ScenarioBuilder s, Case what) {
        return s.step(what.name(), ctx -> {
                    LocalPrefabs.destroy(ctx.get(PLACED));
                    if (what.shader() != null) {
                        ctx.put(PLACED, place(ctx, what.shader()));
                    }
                    frames.clear();
                })
                .timeoutMs(60_000)
                .waitUntil(
                        "drawn as it will be",
                        ctx -> ctx.elapsedMs() > 1500
                                && LatePass.drawsLastFrame() > 0 == what.late()
                                && (what.shader() == null || RenderPaths.drawCallsLastFrame() > 0));
    }

    private void measure(ScenarioBuilder s, Case what) {
        place(s, what)
                .step("start", ctx -> {
                    frames.clear();
                    StudioProfiler.start();
                })
                .settleMs(2000)
                .step("read", ctx -> {
                    StudioProfiler.Sample sample = StudioProfiler.sampleAndReset();
                    StudioProfiler.stop();
                    measured.computeIfAbsent(what.name(), name -> new ArrayList<>())
                            .add(new Measured(
                                    frames.median(),
                                    sample.totalMsPerFrame(),
                                    RenderPaths.drawCallsLastFrame(),
                                    LatePass.drawsLastFrame()));
                });
    }

    /** Its base colour a colour of its material's, times a constant no run before had. */
    private static ESShaderGraph graph(ShadingModel shading, boolean depthWrite) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(
                settings(BlendMode.OPAQUE, DepthTest.LEQUAL, depthWrite, true).withShadingModel(shading));
        NodeModel color = addNode(graph, MultiplyNode.class);
        wire(graph, color, "a", read(graph, exposed(graph, BuiltinShaders.TINT, TypeHandles.COLOR, 0xFFE09040)));
        ShaderGraphBuilder.constant(color, "b", 1f - System.nanoTime() % 100_000 * 1e-7f);
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(color, "out"));
        return graph;
    }

    private static Object place(TestContext ctx, String shader) {
        String sphere = IrisGraphSurfaceScenario.mesh(
                ctx, "PackBenchSphere", IrisPbrScenario.uvSphere("PackBenchSphere", 0.4f, 32, 20));
        String material = IrisGraphSurfaceScenario.material(
                ctx,
                "PackBench" + shader.substring(shader.indexOf(':') + 1),
                shader.startsWith("es:")
                        ? IrisGraphSurfaceScenario.lit("").withShader(shader)
                        : MaterialData.defaultMaterial("").withShader(shader));
        ESObject root = new ESObject("PackBench");
        for (int i = 0; i < COUNT; i++) {
            ESObject child = new ESObject("Sphere" + i);
            child.transform()
                    .localPosition((i % ACROSS - ACROSS / 2f) * 0.9f, (i / ACROSS - COUNT / ACROSS / 2f) * 0.9f, 0f);
            MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
            renderer.setMeshName(sphere);
            renderer.setMaterials(new String[] {material});
            root.addChild(child);
        }
        var player = ctx.mc().player;
        return LocalPrefabs.spawn(
                ctx.mc().level,
                root,
                new Vec3(player.getX(), player.getEyeY(), player.getZ() + 14),
                new Quaternionf(),
                null);
    }

    /** Every frame's length since the last {@link #clear}, and where the render thread was in the longest. */
    private static final class Frames {

        private static final double LONG_MS = 40;

        private final List<Double> lengths = new ArrayList<>();
        private final Map<String, Integer> here = new HashMap<>();
        private Map<String, Integer> inLongest = Map.of();
        private double longestMs;
        private long began = System.nanoTime();

        @Nullable
        private Thread sampler;

        synchronized void next() {
            long now = System.nanoTime();
            double ms = (now - began) * 1e-6;
            began = now;
            lengths.add(ms);
            if (ms > longestMs) {
                longestMs = ms;
                inLongest = Map.copyOf(here);
            }
            here.clear();
        }

        synchronized void clear() {
            lengths.clear();
            here.clear();
            inLongest = Map.of();
            longestMs = 0;
            began = System.nanoTime();
        }

        synchronized double median() {
            List<Double> sorted = lengths.stream().sorted().toList();
            return sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2);
        }

        synchronized String longest() {
            return String.format("the longest frame %.1f ms", longestMs)
                    + inLongest.entrySet().stream()
                            .sorted(Map.Entry.<String, Integer>comparingByValue()
                                    .reversed())
                            .limit(4)
                            .map(where -> "\n    " + where.getValue() + " samples in " + where.getKey())
                            .collect(Collectors.joining());
        }

        void start(Thread render) {
            sampler = new Thread(() -> sample(render), "bench frame sampler");
            sampler.setDaemon(true);
            sampler.start();
        }

        void stop() {
            if (sampler != null) {
                sampler.interrupt();
            }
        }

        private void sample(Thread render) {
            try {
                while (true) {
                    Thread.sleep(5);
                    if (longSoFar()) {
                        String where = where(render.getStackTrace());
                        synchronized (this) {
                            here.merge(where, 1, Integer::sum);
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private synchronized boolean longSoFar() {
            return (System.nanoTime() - began) * 1e-6 > LONG_MS;
        }

        /** The innermost calls, short names. */
        private static String where(StackTraceElement[] stack) {
            StringBuilder where = new StringBuilder();
            for (int i = 0; i < Math.min(9, stack.length); i++) {
                String type = stack[i].getClassName();
                where.append(i == 0 ? "" : " < ")
                        .append(type.substring(type.lastIndexOf('.') + 1))
                        .append('.')
                        .append(stack[i].getMethodName())
                        .append(':')
                        .append(stack[i].getLineNumber());
            }
            return where.toString();
        }
    }
}
