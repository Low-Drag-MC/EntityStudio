package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.preload.PreloadHandle;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariants;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.gl.program.ComputeProgram;
import net.irisshaders.iris.gl.program.Program;
import net.irisshaders.iris.pipeline.CompositeRenderer;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;

/**
 * <b>A graph's programs in a shader pack, from the first one made to the last one freed</b> (doc 85): the graph saved
 * again, taken away, preloaded, its file deleted; the window resized; the pack turned off, on, changed for another and
 * back; the resources read again; another dimension, which the pack draws with other programs, and back.
 *
 * <p>Through all of it the sphere is drawn in every frame, by our own program while the pack's is on its way, and comes
 * out looking as it did. What is freed is counted by the driver: as many programs exist after a round trip as before.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_graph_lifecycle verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_graph_lifecycle",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphLifecycleScenario implements UIScenario {

    private static final float RADIUS = 0.85f;
    private static final long DAY = 3000;

    /** Names the driver hands out are looked at up to here. */
    private static final int NAMES = 1 << 16;

    private static final String PLACED = "es.iris_lifecycle.placed";
    private static final String PREFAB = "es.iris_lifecycle.prefab";
    private static final String HANDLE = "es.iris_lifecycle.handle";
    private static final String PACK_WAS = "es.iris_lifecycle.pack_was";
    private static final String BASE = "es.iris_lifecycle.base";
    private static final String RESTING = "es.iris_lifecycle.resting";
    private static final String PROGRAMS = "es.iris_lifecycle.programs";
    private static final String CENSUS = "es.iris_lifecycle.census";
    private static final String RELEASES = "es.iris_lifecycle.releases";
    private static final String HOME = "es.iris_lifecycle.home";
    private static final String RELOAD = "es.iris_lifecycle.reload";
    private static final String WINDOW = "es.iris_lifecycle.window";

    private static final String SAVED_GRAPH = "PackLifecycleGraph";

    /** Counted at every frame's start for the one before it, since {@link #watch}. */
    private int frames;

    private int lateFrames;
    private int emptyFrames;

    /** Whether what is {@linkplain #place placed} is the graph that glows. */
    private boolean glowing;

    /** Of the packs seen so far, the programs of {@code setup} and {@code begin}, which Iris never frees: not counted. */
    private final Set<Integer> setups = new HashSet<>();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(
                        900_000) // in a pack whose picture is never still each wait for that runs its 20 s out
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        String lit = IrisGraphSurfaceScenario.looks().get("Lit").graph().shaderRef();
        String halves = IrisGraphSurfaceScenario.looks().get("ByHeight").graph().shaderRef();

        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        Consumer<RenderFrameEvent.Pre> listener = event -> {
            frames++;
            lateFrames += LatePass.drawsLastFrame() > 0 ? 1 : 0;
            // the late pass draws after the count of draw calls is closed
            emptyFrames += RenderPaths.drawCallsLastFrame() == 0 && LatePass.drawsLastFrame() == 0 ? 1 : 0;
        };
        s.teardown("the sphere, the graphs and the prefab gone, the pack back", ctx -> {
            NeoForge.EVENT_BUS.unregister(listener);
            LocalPrefabs.destroy(ctx.get(PLACED));
            IrisGraphSurfaceScenario.uninstall();
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                ESPreload.client().unload(prefab);
                EsFixtures.deletePrefab(ctx, prefab);
            }
            String pack = ctx.get(PACK_WAS);
            if (pack != null && !pack.equals(IrisCompat.packName())) {
                OfIris.use(pack);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air in the morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set " + DAY);
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, 0f);
            sc.put(HOME, player.position());
        });
        PackScenes.waitUntilThere(s).settleMs(2000).step("a sphere on a graph never drawn before", ctx -> {
            ctx.put(PACK_WAS, IrisCompat.packName());
            IrisGraphSurfaceScenario.install();
            NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, listener);
            place(ctx, "Lit");
        });
        drawnByThePack(s, "at first")
                .check("drawn by our own program until the pack's was built", ctx -> {
                    ctx.log(watched());
                    return lateFrames > 0;
                })
                .timeoutMs(30_000)
                .waitUntil("the light on it at rest", ctx -> atRest(ctx))
                .step("how it looks, and the programs there are", ctx -> {
                    ctx.put(BASE, mean(ctx));
                    remember(ctx);
                })
                .screenshot("10_first");

        s.step("the graph saved again: white above, black below", ctx -> {
            ShaderGraphs.unregister(lit);
            ShaderGraphs.register(lit, IrisGraphSurfaceScenario.graphs().get(halves));
            watch();
        });
        drawnByThePack(s, "saved again")
                .check("no frame without it", ctx -> neverEmpty(ctx))
                .check("it is the new graph", ctx -> !same(ctx))
                .check("the old one's programs are gone", ctx -> released(ctx, true))
                .screenshot("20_saved_again");

        s.step("the graph gone: es:lit takes its place", ctx -> {
            ShaderGraphs.unregister(lit);
            watch();
        });
        drawnByThePack(s, "without its graph")
                .check("no frame without it", ctx -> neverEmpty(ctx))
                .check("as es:lit with the same colour", ctx -> same(ctx))
                .check("the programs are gone with it", ctx -> released(ctx, false))
                .step("the graph back", ctx -> {
                    ShaderGraphs.register(lit, IrisGraphSurfaceScenario.graphs().get(lit));
                    watch();
                });
        drawnByThePack(s, "with its graph again").check("as it was", ctx -> same(ctx));

        s.step("a prefab on a graph never drawn, preloaded", ctx -> {
                    // a glow can take a program of its own; ours adding it would be taken for the whole sphere's
                    String look = PackScenes.graphGlowIsOurs() ? "Metal" : IrisGraphSurfaceScenario.GLOW;
                    ResourceLocation prefab = EsFixtures.writePrefab("PackLifecycle", sphere(ctx, look));
                    ctx.put(PREFAB, prefab);
                    ctx.put(HANDLE, ESPreload.client().preload(prefab));
                })
                .timeoutMs(60_000)
                .waitUntil(
                        "loaded, and its programs built",
                        ctx -> ctx.<PreloadHandle>get(HANDLE).isDone() && ctx.attempt() > 10 && OfIris.pending() == 0)
                .step("placed", ctx -> {
                    LocalPrefabs.destroy(ctx.get(PLACED));
                    ctx.put(
                            PLACED,
                            LocalPrefabs.spawn(
                                    ctx.mc().level,
                                    ctx.<ResourceLocation>get(PREFAB),
                                    before(ctx),
                                    new Quaternionf(),
                                    null));
                    watch();
                })
                .waitUntil("a few frames of it", ctx -> frames > 30)
                .check("the pack drew it from its first frame", ctx -> {
                    ctx.log(watched());
                    return lateFrames == 0;
                })
                .screenshot("30_preloaded")
                .step("the first sphere again", ctx -> place(ctx, "Lit"));

        drawnByThePack(s, "again").step("every render cache freed, as on leaving a world", ctx -> {
            ESRenderCaches.releaseAll();
            watch();
        });
        drawnByThePack(s, "with its caches made anew")
                .check("no frame without it", ctx -> neverEmpty(ctx))
                .check("as it was", ctx -> same(ctx));
        deletedFromTheLibrary(s);
        resized(s);

        // the second time round everything any of it takes was made once already: a program more is one left behind
        roundTrip(s, "once", false);
        roundTrip(s, "twice", true);

        // over the Nether's roof, in the open air there as well
        s.server(
                        "off to the Nether",
                        sc -> travel(
                                sc.player(), Level.NETHER, sc.<Vec3>get(HOME).with(Direction.Axis.Y, 160)))
                .timeoutMs(60_000)
                .waitUntil(
                        "there", ctx -> ctx.mc().level != null && ctx.mc().level.dimension() == Level.NETHER)
                .settleMs(3000)
                .step("a sphere there", ctx -> place(ctx, "Lit"));
        drawnByThePack(s, "in the Nether").screenshot("60_nether");
        // nothing casts a shadow there: a pack that lights as it draws reads no shadow map to be told by
        asEsLit(s, "in the Nether").step("one that glows there", ctx -> {
            ctx.put(BASE, mean(ctx));
            place(ctx, IrisGraphSurfaceScenario.GLOW);
        });
        drawnByThePack(s, "glowing in the Nether")
                .screenshot("61_nether_glow")
                .check("it glows there", ctx -> {
                    float[] glow = mean(ctx);
                    float[] unlike = ctx.get(BASE);
                    ctx.log("mean " + Arrays.toString(glow) + ", without " + Arrays.toString(unlike));
                    // not in which colour: some packs expose the dark there until its orange is white
                    return glow[0] - unlike[0] > 15;
                })
                .server("and home", sc -> travel(sc.player(), Level.OVERWORLD, sc.get(HOME)))
                .timeoutMs(60_000)
                .waitUntil(
                        "home", ctx -> ctx.mc().level != null && ctx.mc().level.dimension() == Level.OVERWORLD)
                .settleMs(3000)
                .step("a sphere here", ctx -> place(ctx, "Lit"));
        drawnByThePack(s, "home again").screenshot("70_home");
        asEsLit(s, "home again");
    }

    /** Nothing is on the graph any more when its file is deleted: only looking for what is gone can notice. */
    private void deletedFromTheLibrary(ScenarioBuilder s) {
        s.step("one on a graph saved in the library", ctx -> {
            var halves = IrisGraphSurfaceScenario.looks().get("ByHeight").graph();
            String saved = ShaderGraphScenario.write(
                    ctx,
                    ESShaderGraphResource.INSTANCE,
                    SAVED_GRAPH,
                    ESShaderGraphResource.INSTANCE.serializeGraph(
                            IrisGraphSurfaceScenario.graphs().get(halves.shaderRef())));
            place(ctx, sphere(ctx, "Saved", halves.withShader(saved)));
        });
        drawnByThePack(s, "saved in the library")
                .check("it is that graph", ctx -> !same(ctx))
                .step("the first sphere in its place", ctx -> place(ctx, "Lit"));
        drawnByThePack(s, "in its place")
                .step("the graph's file deleted", ctx -> {
                    remember(ctx);
                    var library = ResourceFolders.library(ESShaderGraphResource.INSTANCE);
                    library.removeResource(library.createSubPath(SAVED_GRAPH));
                })
                .timeoutMs(40_000)
                .waitUntil("its programs freed", ctx -> OfIris.releases() > ctx.<Integer>get(RELEASES))
                .check("none of them left", ctx -> released(ctx, false));
    }

    /** The late pass draws into a target of its own the size of the pack's, over the pack's depth. */
    private void resized(ScenarioBuilder s) {
        s.teardown("the window its size again", IrisGraphLifecycleScenario::restoreWindow)
                .step("one drawn after the pack", ctx -> place(ctx, "Unlit"));
        drawnLate(s, "at first").step("the window halved", ctx -> {
            ctx.put(BASE, mean(ctx));
            var window = ctx.mc().getWindow();
            ctx.put(WINDOW, new int[] {window.getScreenWidth(), window.getScreenHeight()});
            GLFW.glfwSetWindowSize(window.getWindow(), window.getScreenWidth() / 2, window.getScreenHeight() / 2);
        });
        s.waitUntil(
                "drawn at half the size", ctx -> ctx.mc().getMainRenderTarget().width == ctx.<int[]>get(WINDOW)[0] / 2);
        drawnLate(s, "at half the size")
                .check("as before", ctx -> aboutTheSame(ctx))
                .screenshot("35_half_the_size")
                .step("the window its size again", IrisGraphLifecycleScenario::restoreWindow)
                .waitUntil(
                        "drawn at the whole size",
                        ctx -> ctx.mc().getMainRenderTarget().width == ctx.<int[]>get(WINDOW)[0]);
        drawnLate(s, "at the whole size again")
                .check("as before", ctx -> aboutTheSame(ctx))
                .step("the first sphere again", ctx -> place(ctx, "Lit"));
    }

    private static void restoreWindow(TestContext ctx) {
        int[] size = ctx.get(WINDOW);
        if (size != null) {
            GLFW.glfwSetWindowSize(ctx.mc().getWindow().getWindow(), size[0], size[1]);
        }
    }

    private static ScenarioBuilder drawnLate(ScenarioBuilder s, String when) {
        s.timeoutMs(60_000)
                .waitUntil("drawn after the pack " + when, ctx -> ctx.attempt() > 20 && LatePass.drawsLastFrame() == 1);
        return PackScenes.waitUntilStill(s, "after the pack " + when);
    }

    /** The pack off and on, another pack and back, the resources read again. */
    private void roundTrip(ScenarioBuilder s, String time, boolean counted) {
        s.step("the pack off, " + time, ctx -> {
                    OfIris.use(null);
                    watch();
                })
                .timeoutMs(60_000)
                .waitUntil("frames without one", ctx -> frames > 30)
                .check("ours draws it", ctx -> {
                    ctx.log(watched() + "; pack in use " + IrisCompat.isUsingShaderPack() + ", " + programs()
                            + " programs");
                    return !IrisCompat.isUsingShaderPack() && emptyFrames == 0;
                })
                .screenshot("40_no_pack_" + time)
                .step("the pack on again", ctx -> {
                    OfIris.use(ctx.get(PACK_WAS));
                    watch();
                });
        drawnByThePack(s, "with the pack back");
        // kept from one pack to the next, which may be told of it another way
        asEsLit(s, "with the pack back").step("one that glows", ctx -> place(ctx, IrisGraphSurfaceScenario.GLOW));
        drawnByThePack(s, "glowing").step("another pack", ctx -> {
            String other = OfIris.another(ctx.get(PACK_WAS));
            ctx.log("the other pack: " + other);
            if (other != null) {
                OfIris.use(other);
            }
            watch();
        });
        drawnByThePack(s, "glowing in the other pack")
                .screenshot("50_other_pack_" + time)
                .step("the first pack again", ctx -> {
                    OfIris.use(ctx.get(PACK_WAS));
                    watch();
                });
        drawnByThePack(s, "glowing in the first pack again").step("the first sphere again", ctx -> place(ctx, "Lit"));
        drawnByThePack(s, "in the first pack again");
        asEsLit(s, "in the first pack again")
                .step(
                        "the resources read again",
                        ctx -> ctx.put(RELOAD, ctx.mc().reloadResourcePacks()))
                .timeoutMs(120_000)
                .waitUntil(
                        "read",
                        ctx -> ctx.<CompletableFuture<?>>get(RELOAD).isDone()
                                && ctx.mc().getOverlay() == null)
                .step("from here", ctx -> watch());
        drawnByThePack(s, "with the resources read again");
        asEsLit(s, "with the resources read again");
        if (counted) {
            s.check("as many programs as the time before", ctx -> {
                Map<String, Integer> more = more(ctx.get(CENSUS), census());
                int left = more.size();
                more.keySet().removeIf(IrisGraphLifecycleScenario::leftByIris);
                ctx.log((left - more.size()) + " kinds more of Iris's own, " + more.size() + " of anybody else's");
                more.forEach((kind, count) -> ctx.log(count + " more reading " + kind));
                return more.isEmpty();
            });
        } else {
            s.step("the programs there are", ctx -> ctx.put(CENSUS, census()));
        }
    }

    /**
     * Until the pack has drawn it for a while with nothing left to build, and what the pack blends has settled: all but
     * the glow of the one that glows, where the pack cannot be told of it.
     */
    private ScenarioBuilder drawnByThePack(ScenarioBuilder s, String what) {
        s.timeoutMs(60_000).waitUntil("drawn by the pack " + what, ctx -> {
            boolean drawn = IrisCompat.isUsingShaderPack()
                    && ctx.attempt() > 20
                    && LatePass.drawsLastFrame() == (glowing && PackScenes.graphGlowIsOurs() ? 1 : 0)
                    && RenderPaths.drawCallsLastFrame() > 0
                    && OfIris.pending() == 0;
            if (drawn) {
                ctx.log(what + ": " + watched() + (glowing ? ", told of its glow " + PackScenes.graphGlow() : ""));
                OfIris.addSetups(setups);
            }
            return drawn;
        });
        return PackScenes.waitUntilStill(s, what);
    }

    /**
     * That {@code es:lit} looks the same in its place, the sphere on the graph back after it. Not against how it looked
     * at first: a pack read again may light everything anew, as one gathering bounced light in voxels does.
     */
    private ScenarioBuilder asEsLit(ScenarioBuilder s, String what) {
        s.timeoutMs(30_000)
                .waitUntil("the light on it at rest " + what, ctx -> atRest(ctx))
                .step("es:lit in its place", ctx -> {
                    ctx.put(BASE, mean(ctx));
                    place(ctx, sphere(ctx, "Reference", IrisGraphSurfaceScenario.litByTexture()));
                });
        return PackScenes.waitUntilStill(s, "es:lit " + what)
                .check("as es:lit " + what, ctx -> same(ctx))
                .step("the graph's again", ctx -> place(ctx, "Lit"))
                .waitUntil("a few frames of it", ctx -> frames > 5);
    }

    private void watch() {
        frames = 0;
        lateFrames = 0;
        emptyFrames = 0;
    }

    private String watched() {
        return frames + " frames, " + lateFrames + " with it drawn late, " + emptyFrames + " without it";
    }

    /** The frame a change falls in may count for the one before it. */
    private boolean neverEmpty(TestContext ctx) {
        ctx.log(watched());
        return emptyFrames == 0;
    }

    private void remember(TestContext ctx) {
        ctx.put(PROGRAMS, programs());
        ctx.put(RELEASES, OfIris.releases());
        ctx.log(programs() + " programs, " + OfIris.releases() + " freed so far");
    }

    /** Whether programs of a graph's were freed since {@link #remember}, and none left over; then remembers anew. */
    private boolean released(TestContext ctx, boolean replaced) {
        int before = ctx.<Integer>get(PROGRAMS);
        int freed = OfIris.releases() - ctx.<Integer>get(RELEASES);
        int now = programs();
        ctx.log(before + " programs before, " + now + " now, " + freed + " of graphs in packs freed");
        remember(ctx);
        return freed > 0 && (replaced ? now == before : now < before);
    }

    private int programs() {
        return census().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** How many programs there are of each kind, told apart by the uniforms they read. */
    private Map<String, Integer> census() {
        Map<String, Integer> kinds = new TreeMap<>();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer size = stack.mallocInt(1);
            IntBuffer type = stack.mallocInt(1);
            for (int name = 1; name < NAMES; name++) {
                if (!GL20.glIsProgram(name) || setups.contains(name)) {
                    continue;
                }
                TreeSet<String> uniforms = new TreeSet<>();
                int count = GL20.glGetProgrami(name, GL20.GL_ACTIVE_UNIFORMS);
                for (int i = 0; i < count; i++) {
                    uniforms.add(GL20.glGetActiveUniform(name, i, size, type));
                }
                kinds.merge(String.join(" ", uniforms), 1, Integer::sum);
            }
        }
        return kinds;
    }

    /**
     * The programs Iris itself never frees when it reads a pack again: Sodium's terrain, and its colour space pass.
     * {@link #setups} are the others.
     */
    private static boolean leftByIris(String kind) {
        return kind.contains("u_RegionOffset") || kind.equals("projection");
    }

    private static Map<String, Integer> more(Map<String, Integer> before, Map<String, Integer> now) {
        Map<String, Integer> more = new TreeMap<>();
        now.forEach((kind, count) -> {
            int added = count - before.getOrDefault(kind, 0);
            if (added > 0) {
                more.put(kind, added);
            }
        });
        return more;
    }

    private void place(TestContext ctx, String look) {
        place(ctx, sphere(ctx, look));
        glowing = look.equals(IrisGraphSurfaceScenario.GLOW);
    }

    private void place(TestContext ctx, ESObject sphere) {
        glowing = false;
        LocalPrefabs.destroy(ctx.get(PLACED));
        ctx.put(PLACED, LocalPrefabs.spawn(ctx.mc().level, sphere, before(ctx), new Quaternionf(), null));
        watch();
    }

    private static Vec3 before(TestContext ctx) {
        Vec3 eye = ctx.mc().player.getEyePosition();
        return new Vec3(eye.x, eye.y, eye.z + 4);
    }

    private static ESObject sphere(TestContext ctx, String look) {
        return sphere(ctx, look, IrisGraphSurfaceScenario.looks().get(look).graph());
    }

    private static ESObject sphere(TestContext ctx, String look, MaterialData material) {
        ESObject root = new ESObject("PackLifecycle" + look);
        MeshRendererComponent renderer = root.addComponent(new MeshRendererComponent());
        renderer.setMeshName(IrisGraphSurfaceScenario.mesh(
                ctx, "PackLifecycleSphere", IrisPbrScenario.uvSphere("PackLifecycleSphere", RADIUS, 32, 20)));
        renderer.setMaterials(new String[] {IrisGraphSurfaceScenario.material(ctx, "PackLifecycle" + look, material)});
        return root;
    }

    private static float[] mean(TestContext ctx) {
        int[] frame = EsUiTest.screenSnapshot();
        boolean[] all = new boolean[frame.length];
        Arrays.fill(all, true);
        boolean[] disc = PackScenes.within(
                ctx, all, ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f), RADIUS / 2);
        float[] sum = new float[3];
        int count = 0;
        for (int i = 0; i < frame.length; i++) {
            if (disc[i]) {
                sum[0] += PackScenes.red(frame[i]);
                sum[1] += PackScenes.green(frame[i]);
                sum[2] += PackScenes.blue(frame[i]);
                count++;
            }
        }
        for (int c = 0; c < 3 && count > 0; c++) {
            sum[c] /= count;
        }
        return sum;
    }

    private static boolean same(TestContext ctx) {
        return apart(ctx) < 6;
    }

    /** A pack exposes and blooms by what is in the frame, which another size of it changes a little. */
    private static boolean aboutTheSame(TestContext ctx) {
        return apart(ctx) < 25;
    }

    private static float apart(TestContext ctx) {
        float[] base = ctx.get(BASE);
        float[] now = mean(ctx);
        ctx.log("mean " + Arrays.toString(now) + ", before " + Arrays.toString(base));
        return apart(now, base);
    }

    /**
     * Whether the sphere looks as it did a second ago: just come to a dimension, a pack may take five to bring the light
     * there to rest, too slowly for the whole frame to show it. After twenty it is as still as it gets.
     */
    private static boolean atRest(TestContext ctx) {
        long now = System.currentTimeMillis();
        Object[] last = ctx.get(RESTING);
        if (last != null && now - (long) last[1] < 1000) {
            return false;
        }
        float[] mean = mean(ctx);
        long since = last == null ? now : (long) last[2];
        if (last != null && (apart(mean, (float[]) last[0]) < 0.5f || now - since > 20_000)) {
            ctx.state().remove(RESTING);
            return true;
        }
        ctx.put(RESTING, new Object[] {mean, now, since});
        return false;
    }

    private static float apart(float[] a, float[] b) {
        float most = 0;
        for (int c = 0; c < 3; c++) {
            most = Math.max(most, Math.abs(a[c] - b[c]));
        }
        return most;
    }

    private static void travel(ServerPlayer player, ResourceKey<Level> to, Vec3 at) {
        player.teleportTo(player.server.getLevel(to), at.x, at.y, at.z, 0f, 0f);
    }

    /** Everything naming Iris's own types, asked only once a pack is known to be in use. */
    private static final class OfIris {

        private static int pending() {
            return PackVariants.pending();
        }

        private static int releases() {
            return PackSurface.releases();
        }

        private static void addSetups(Set<Integer> programs) {
            if (!(Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline pipeline)) {
                return;
            }
            try {
                add(programs, field(IrisRenderingPipeline.class, "setup", pipeline));
                Object begin = field(IrisRenderingPipeline.class, "beginRenderer", pipeline);
                Class<?> type = Class.forName(CompositeRenderer.class.getName() + "$Pass");
                for (Object pass : (Iterable<?>) field(CompositeRenderer.class, "passes", begin)) {
                    add(programs, field(type, "computes", pass));
                    if (field(type, "program", pass) instanceof Program program) {
                        programs.add(program.getProgramId());
                    }
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void add(Set<Integer> programs, @Nullable Object computes) {
            if (computes == null) {
                return;
            }
            for (ComputeProgram program : (ComputeProgram[]) computes) {
                if (program != null) {
                    programs.add(program.getProgramId());
                }
            }
        }

        @Nullable
        private static Object field(Class<?> type, String name, Object of) throws ReflectiveOperationException {
            var field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(of);
        }

        /** Turns to that pack, or off for null, as Iris's own screen does. */
        private static void use(@Nullable String pack) {
            var config = Iris.getIrisConfig();
            config.setShadersEnabled(pack != null);
            if (pack != null) {
                config.setShaderPackName(pack);
            }
            try {
                config.save();
                Iris.reload();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** The smallest other pack there is, or null when this is the only one. */
        @Nullable
        private static String another(String pack) {
            try (var files = Files.list(Iris.getShaderpacksDirectory())) {
                return files.filter(file -> file.toString().endsWith(".zip")
                                && !file.getFileName().toString().equals(pack))
                        .min(Comparator.comparingLong(IrisGraphLifecycleScenario::size))
                        .map(file -> file.getFileName().toString())
                        .orElse(null);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }
}
