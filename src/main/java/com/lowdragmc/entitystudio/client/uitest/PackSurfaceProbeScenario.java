package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariant;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.kilagraph.rendertype.runtime.KGMaterialValues;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.irisshaders.iris.pipeline.programs.ExtendedShader;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Design doc 85, base one, batch 2: shader graphs drawn through the pack's own entity programs, under each pack in turn:
 *
 * <pre>
 *   SCENARIO=es_iris_pack_surface tools/iris_pack_sweep.sh
 * </pre>
 *
 * A lit graph (a texture times a tint, its vertices pushed out along the normal by a material value) on two spheres,
 * one material pushing them out and one not, and an unlit graph on a third, beside an {@code es:lit} sphere: does every
 * variant build without the first request waiting for the compiler, do the material's tint and texture reach the pack
 * (the pack's own albedo texture is green, the material's magenta), is the displacement drawn, is the pushed-out sphere
 * lit as a sphere drawn that size, and does the pack light the lit graph (darker at night, as {@code es:lit}) and not
 * the unlit one. Last, a surface released: its variant freed, and built again when asked.
 *
 * <p>Every number is also written to {@code pack-surface/<pack>.json} in the run directory.
 */
@LDLRegisterClient(
        name = "es_iris_pack_surface",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PackSurfaceProbeScenario implements UIScenario {

    private static final String CONTROL = "SurfaceControl";
    private static final float RADIUS = 0.85f;
    private static final float DISPLACE = 0.3f;
    private static final float SPACING = 2.4f;
    /** The control's place in the prefab: the leftmost of the four on the screen (+x is the screen's left). */
    private static final float CONTROL_X = 1.5f * SPACING;

    private static final long DAY = 6000;
    private static final long NIGHT = 18000;
    private static final int SEEN = 1500;
    /** As a captured pixel (ABGR). */
    private static final int MAGENTA = 0xFFFF00FF;

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_surface_white");
    /** What the draw binds where the pack reads its albedo: seen only if the surface does not stand in for it. */
    private static final ResourceLocation GREEN =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_surface_green");
    /** The material's texture: seen only if the variant reads the material's own unit. */
    private static final ResourceLocation PAINT =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_surface_magenta");

    private static final String PREFAB = "es.pack_surface.prefab";
    private static final String STATE = "es.pack_surface.state";
    private static final String ALL = "es.pack_surface.all";
    private static final String NO_SPHERES = "es.pack_surface.no_spheres";
    private static final String NO_CONTROL = "es.pack_surface.no_control";
    private static final String LIT = "es.pack_surface.lit";
    private static final String STAND_IN = "es.pack_surface.stand_in";

    /** What the render-stage listener and the steps share. Render thread. */
    private static final class State {
        final JsonObject out = new JsonObject();
        boolean draw = true;
        boolean drawUnlit = true;
        /** A sphere as big as the pushed-out one, nothing pushed out, drawn in its place. */
        boolean standIn;
        /** Frames it was drawn in: the two pictures being the same is worth nothing if it never was. */
        int standInFrames;

        @Nullable
        Vec3 displacedAt;

        @Nullable
        Vec3 plainAt;

        @Nullable
        Vec3 unlitAt;

        @Nullable
        IrisSide iris;
    }

    /** One variant asked for, frame by frame until it is no longer pending. */
    private static final class Watched {
        final String graph;
        final String key;

        @Nullable
        String firstStatus;

        double firstCallMs;
        int frames;
        long firstAt;
        double msToSettle;
        /** Garbage collection between the last ask and the one that found it built: the frame it was linked in. */
        long gcMsAround;

        @Nullable
        PackVariant settled;

        Watched(String graph, String key) {
            this.graph = graph;
            this.key = key;
        }

        JsonObject json() {
            JsonObject json = new JsonObject();
            json.addProperty("graph", graph);
            json.addProperty("key", key);
            json.addProperty("firstStatus", firstStatus);
            json.addProperty("firstCallMs", firstCallMs);
            json.addProperty("framesToSettle", frames);
            json.addProperty("msToSettle", msToSettle);
            if (settled != null) {
                json.addProperty("status", settled.status().name());
                json.addProperty("name", settled.name());
                json.addProperty("error", settled.error() == null ? "" : settled.error());
                var t = settled.timings();
                json.addProperty("patchMs", t.patchNanos() / 1e6);
                json.addProperty("rewriteMs", t.rewriteNanos() / 1e6);
                json.addProperty("submitMs", t.submitNanos() / 1e6);
                json.addProperty("waitMs", t.waitNanos() / 1e6);
                json.addProperty("linkMs", t.linkNanos() / 1e6);
                json.addProperty("blockingMs", t.blockingNanos() / 1e6);
                json.addProperty("linkedInBackground", t.linkedInBackground());
                json.addProperty("gcMsAround", gcMsAround);
                json.addProperty("extraStages", extraStages());
            }
            return json;
        }

        /** Whether the pack's program has a geometry or tessellation stage: Iris links those itself. */
        boolean extraStages() {
            return settled != null
                    && settled.shader() instanceof ExtendedShader shader
                    && (shader.getGeometry() != null
                            || shader.getTessControl() != null
                            || shader.getTessEval() != null);
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        PackScenes.requirePack(s);

        State state = new State();
        Consumer<RenderLevelStageEvent> listener = event -> onStage(state, event);
        s.teardown("stop drawing the spheres", ctx -> NeoForge.EVENT_BUS.unregister(listener));
        s.teardown("and free their variants", ctx -> {
            if (state.iris != null) {
                state.iris.releaseAll();
            }
        });

        s.step("author an es:lit white sphere, and compile the two graphs for a pack's programs", ctx -> {
            ctx.put(STATE, state);
            PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
            PackScenes.registerSolidTexture(GREEN, 0xFF_00_FF_00);
            PackScenes.registerSolidTexture(PAINT, MAGENTA);
            var white = MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE, false)));
            String mesh = ShaderGraphScenario.write(
                    ctx,
                    MeshResource.INSTANCE,
                    "PackSurfaceSphere",
                    IrisPbrScenario.uvSphere("PackSurfaceSphere", RADIUS, 32, 20));
            String lit = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "PackSurfaceLit",
                    MaterialData.defaultMaterial("PackSurfaceLit").withParam(BuiltinShaders.BASE_COLOR, white));
            ESObject root = new ESObject("PackSurface");
            ESObject child = new ESObject(CONTROL);
            child.transform().localPosition(CONTROL_X, 0.9f, 0f);
            MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
            renderer.setMeshName(mesh);
            renderer.setMaterials(new String[] {lit});
            root.addChild(child);
            ctx.put(PREFAB, EsFixtures.writePrefab("PackSurface", root));

            CompiledSurface litSurface = compile(ctx, "lit", litGraph());
            CompiledSurface unlitSurface = compile(ctx, "unlit", unlitGraph());
            ctx.require("the lit graph moves its vertices", litSurface.displacesPosition());
            state.iris = new IrisSide(ctx, litSurface, unlitSurface);
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, the sphere before the sky", sc -> {
                    PackScenes.lift(sc, DAY);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 7.0);
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> PackScenes.renderer(ctx, CONTROL) != null)
                .step("ask for the variants from the frame, and draw each sphere once its variant is there", ctx -> {
                    Vec3 control = PackScenes.renderer(ctx, CONTROL).owner().levelPosition(1f);
                    state.displacedAt = control.add(-SPACING, 0, 0);
                    state.plainAt = control.add(-2 * SPACING, 0, 0);
                    state.unlitAt = control.add(-3 * SPACING, 0, 0);
                    NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
                })
                .timeoutMs(120_000)
                .waitUntil("every variant built or failed", ctx -> state.iris.settled())
                .step("log what each variant came to", ctx -> {
                    JsonArray variants = new JsonArray();
                    for (Watched watched : state.iris.watched) {
                        JsonObject json = watched.json();
                        ctx.log(json.toString());
                        variants.add(json);
                    }
                    state.out.addProperty("pack", IrisCompat.packName());
                    state.out.add("variants", variants);
                    state.out.addProperty("textureUnits", state.iris.textureUnits());
                    ctx.log("material texture units: " + state.iris.textureUnits());
                });

        s.server("by day", sc -> PackScenes.command(sc, "time set " + DAY));
        PackScenes.waitUntilStill(s, "the pack by day");
        measure(s, true);

        s.server("at night", sc -> PackScenes.command(sc, "time set " + NIGHT));
        PackScenes.waitUntilStill(s, "the pack at night");
        measure(s, false);

        s.step("release the unlit graph's surface", ctx -> state.iris.releaseUnlit())
                .timeoutMs(10_000)
                .waitUntil("a few frames went by", ctx -> ctx.attempt() >= 3)
                .step("see its program gone, and ask for it again", ctx -> {
                    JsonObject json = state.iris.afterRelease();
                    ctx.log("after the release: " + json);
                    state.out.add("release", json);
                });

        s.step("write down everything", ctx -> {
            Path dir = Path.of("pack-surface");
            String name = IrisCompat.packName().replaceAll("[^A-Za-z0-9._-]", "_");
            try {
                Files.createDirectories(dir);
                Files.writeString(
                        dir.resolve(name + ".json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(state.out),
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            ctx.log("written to " + dir.resolve(name + ".json").toAbsolutePath());
        });

        checks(s);
        EsUiTest.clearSubjects(s);
    }

    // ---- the graphs

    /** Lit: the texture times the tint, on vertices pushed out along their normal by the Displace value. */
    private static ESShaderGraph litGraph() {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(graph.getSettings().withShadingModel(RenderTypeGraph.Settings.ShadingModel.LIT));
        VariableDeclarationModelBase displace = exposed(graph, "Displace", TypeHandles.FLOAT, 0f);
        NodeModel position = addNode(graph, PositionNode.class);
        option(position, "space", "object");
        NodeModel normal = addNode(graph, NormalNode.class);
        option(normal, "space", "object");
        NodeModel push = addNode(graph, MultiplyNode.class);
        wire(graph, push, "a", out(normal, "out"));
        wire(graph, push, "b", read(graph, displace));
        NodeModel moved = addNode(graph, AddNode.class);
        wire(graph, moved, "a", out(position, "out"));
        wire(graph, moved, "b", out(push, "out"));
        wire(
                graph,
                addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                out(moved, "out"));
        paint(graph);
        return graph;
    }

    private static ESShaderGraph unlitGraph() {
        ESShaderGraph graph = emptyGraph();
        paint(graph);
        return graph;
    }

    /** Base colour = the Albedo texture times the Tint, which is black unless a material sets it. */
    private static void paint(ESShaderGraph graph) {
        VariableDeclarationModelBase albedo = exposed(
                graph, "Albedo", RenderTypeGraphTypes.SAMPLER2D, RenderTypeGraphTypes.Sampler2DValue.defaultValue());
        VariableDeclarationModelBase tint = exposed(graph, "Tint", RenderTypeGraphTypes.VEC4, new Vector4f(0, 0, 0, 1));
        NodeModel sample = addNode(graph, SamplerTexture2DNode.class);
        wire(graph, sample, "sampler", read(graph, albedo));
        NodeModel tinted = addNode(graph, MultiplyNode.class);
        wire(graph, tinted, "a", out(sample, "color"));
        wire(graph, tinted, "b", read(graph, tint));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(tinted, "out"));
    }

    private static CompiledSurface compile(TestContext ctx, String what, ESShaderGraph graph) {
        CompiledSurface surface = new ShaderGraphCompiler(graph).compileSurface();
        ctx.log(what + ": drawable " + surface.isDrawable() + ", errors " + surface.stageErrors() + ", missing "
                + surface.missingAttributes() + ", inputs "
                + surface.vertexInputs().keySet() + ", lit "
                + surface.settings().isLit());
        ctx.require("the " + what + " graph compiles for a pack's program", surface.isDrawable());
        return surface;
    }

    // ---- the variants

    private static void onStage(State state, RenderLevelStageEvent event) {
        if (!IrisCompat.isUsingShaderPack() || state.iris == null) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            state.iris.watch();
            if (state.draw) {
                state.iris.draw(event, state);
            }
        }
    }

    /** Everything naming Iris's own types and KilaGraph's pack classes, made only once a pack is known to be in use. */
    private static final class IrisSide {
        final PackSurface lit;
        final PackSurface unlit;
        final KGMaterialValues displaced;
        final KGMaterialValues plain;
        final KGMaterialValues unlitValues;
        final CompiledSurface unlitSurface;
        final List<Watched> watched = new ArrayList<>();
        boolean unlitReleased;
        int releasedProgram;

        @Nullable
        PackSurface unlitAgain;

        IrisSide(TestContext ctx, CompiledSurface litSurface, CompiledSurface unlitSurface) {
            this.unlitSurface = unlitSurface;
            lit = PackSurface.of(litSurface);
            unlit = PackSurface.of(unlitSurface);
            ctx.require("a pack can draw the lit graph: " + lit.unsupportedReason(), lit.unsupportedReason() == null);
            ctx.require(
                    "a pack can draw the unlit graph: " + unlit.unsupportedReason(), unlit.unsupportedReason() == null);
            displaced = values(ctx, litSurface, DISPLACE);
            plain = values(ctx, litSurface, 0f);
            unlitValues = values(ctx, unlitSurface, -1f);
            for (String key :
                    List.of("ENTITIES_SOLID", "ENTITIES_CUTOUT", "ENTITIES_TRANSLUCENT", "SHADOW_ENTITIES_CUTOUT")) {
                watched.add(new Watched("lit", key));
            }
            watched.add(new Watched("unlit", "ENTITIES_EYES_TRANS"));
        }

        private static KGMaterialValues values(TestContext ctx, CompiledSurface surface, float displace) {
            KGMaterialValues values = new KGMaterialValues(surface);
            ctx.require("the material sets its tint", values.setUniform("Tint", new Vector4f(1, 1, 1, 1)));
            ctx.require("the material sets its texture", values.setTexture("Albedo", PAINT));
            if (displace >= 0) {
                ctx.require("the material sets how far out", values.setUniform("Displace", displace));
            }
            return values;
        }

        long lastGcMs;

        /** Asks for every variant not settled yet: the first time, how long the asking took and what it said. */
        void watch() {
            long gcMs = 0;
            for (var gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                gcMs += Math.max(0, gc.getCollectionTime());
            }
            long gcSince = gcMs - lastGcMs;
            lastGcMs = gcMs;
            for (Watched w : watched) {
                if (w.settled != null) {
                    continue;
                }
                PackSurface surface = w.graph.equals("lit") ? lit : unlit;
                long start = System.nanoTime();
                PackVariant variant = surface.status(ShaderKey.valueOf(w.key));
                if (w.firstStatus == null) {
                    w.firstCallMs = (System.nanoTime() - start) / 1e6;
                    w.firstStatus = variant.status().name();
                    w.firstAt = start;
                }
                if (variant.status() == PackVariant.Status.PENDING) {
                    w.frames++;
                } else {
                    w.settled = variant;
                    w.msToSettle = (System.nanoTime() - w.firstAt) / 1e6;
                    w.gcMsAround = gcSince;
                }
            }
        }

        boolean settled() {
            return watched.stream().allMatch(w -> w.settled != null);
        }

        String textureUnits() {
            PackSurfaceProgram program = lit.program(ShaderKey.ENTITIES_SOLID);
            return program == null ? "none" : program.textureUnits().toString();
        }

        void draw(RenderLevelStageEvent event, State state) {
            PackSurfaceProgram solid = lit.program(ShaderKey.ENTITIES_SOLID);
            if (solid != null) {
                if (state.standIn) {
                    // a sphere that size with nothing pushed out: what the pushed-out one should look like
                    drawSphere(event, solid, plain, state.displacedAt, RADIUS + DISPLACE, false);
                    state.standInFrames++;
                } else {
                    drawSphere(event, solid, displaced, state.displacedAt, RADIUS, false);
                }
                drawSphere(event, solid, plain, state.plainAt, RADIUS, false);
            }
            PackSurfaceProgram eyes =
                    unlitReleased || !state.drawUnlit ? null : unlit.program(ShaderKey.ENTITIES_EYES_TRANS);
            if (eyes != null) {
                drawSphere(event, eyes, unlitValues, state.unlitAt, RADIUS, true);
            }
        }

        /** As a host does when the graph was edited or its last material went. Between frames. */
        void releaseUnlit() {
            PackSurfaceProgram eyes = unlit.program(ShaderKey.ENTITIES_EYES_TRANS);
            releasedProgram = eyes == null ? 0 : eyes.shader().getId();
            unlitReleased = true;
            unlit.release();
        }

        /** Whether the program went with the release, and what a new surface for the same graph is told. */
        JsonObject afterRelease() {
            JsonObject json = new JsonObject();
            json.addProperty("program", releasedProgram);
            json.addProperty("programFreed", releasedProgram != 0 && !GL20.glIsProgram(releasedProgram));
            unlitAgain = PackSurface.of(unlitSurface);
            json.addProperty(
                    "askedAgain",
                    unlitAgain.status(ShaderKey.ENTITIES_EYES_TRANS).status().name());
            return json;
        }

        void releaseAll() {
            lit.release();
            unlit.release();
            if (unlitAgain != null) {
                unlitAgain.release();
            }
        }
    }

    /**
     * A sphere drawn with the variant as an entity is drawn: entity vertices, the level's light where it stands, and the
     * pack's albedo texture green. An unlit one as {@code IrisDrawCall} draws {@code es:unlit}: full bright, and without
     * the blend the pack gives glowing eyes.
     */
    private static void drawSphere(
            RenderLevelStageEvent event,
            PackSurfaceProgram program,
            KGMaterialValues values,
            Vec3 at,
            float radius,
            boolean unlit) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 camera = event.getCamera().getPosition();
        int light = unlit ? LightTexture.FULL_BRIGHT : LevelRenderer.getLightColor(mc.level, BlockPos.containing(at));
        int segs = 32;
        int rings = 20;
        // triangles: drawing the level, Iris gives every vertex of a quad the quad's face normal, which would tear the
        // sphere apart along its edges when the graph pushes the vertices out along their normals
        BufferBuilder buffer =
                Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.NEW_ENTITY);
        for (int r = 0; r < rings; r++) {
            for (int g = 0; g < segs; g++) {
                // counter-clockwise from outside
                vertex(buffer, at, camera, radius, light, r, g, rings, segs);
                vertex(buffer, at, camera, radius, light, r, g + 1, rings, segs);
                vertex(buffer, at, camera, radius, light, r + 1, g + 1, rings, segs);
                vertex(buffer, at, camera, radius, light, r, g, rings, segs);
                vertex(buffer, at, camera, radius, light, r + 1, g + 1, rings, segs);
                vertex(buffer, at, camera, radius, light, r + 1, g, rings, segs);
            }
        }
        MeshData mesh = buffer.build();
        if (mesh == null) {
            return;
        }
        ShaderInstance shader = program.shader();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setProjectionMatrix(new Matrix4f(event.getProjectionMatrix()), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.setShaderTexture(0, GREEN);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        mc.gameRenderer.overlayTexture().setupOverlayColor();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        IrisCompat.unlockDepthColorIfLocked();
        try {
            program.bind(values);
            shader.setDefaultUniforms(
                    VertexFormat.Mode.TRIANGLES,
                    RenderSystem.getModelViewMatrix(),
                    RenderSystem.getProjectionMatrix(),
                    mc.getWindow());
            shader.apply();
            if (unlit) {
                IrisCompat.releaseProgramBlend();
            }
            BufferUploader.draw(mesh);
            shader.clear();
            program.unbind();
        } finally {
            mc.gameRenderer.lightTexture().turnOffLightLayer();
            mc.gameRenderer.overlayTexture().teardownOverlayColor();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void vertex(
            BufferBuilder buffer, Vec3 at, Vec3 camera, float radius, int light, int r, int g, int rings, int segs) {
        double theta = Math.PI * r / rings;
        double phi = 2 * Math.PI * g / segs;
        float nx = (float) (Math.sin(theta) * Math.cos(phi));
        float ny = (float) Math.cos(theta);
        float nz = (float) (Math.sin(theta) * Math.sin(phi));
        buffer.addVertex(
                (float) (at.x - camera.x + nx * radius),
                (float) (at.y - camera.y + ny * radius),
                (float) (at.z - camera.z + nz * radius),
                0xFFFFFFFF,
                (float) g / segs,
                (float) r / rings,
                OverlayTexture.NO_OVERLAY,
                light,
                nx,
                ny,
                nz);
    }

    // ---- measuring

    /**
     * Day or night: all four, then the three graph spheres taken away, then the control, then the unlit sphere: what
     * each covered, how bright, and its share of magenta. The lit ones are read with the unlit sphere gone: a pack's
     * bloom spreads its glow over the sphere beside it, and at night that lifted the lit sphere's brightest quarter.
     *
     * <p>Then the pushed-out sphere against a sphere drawn that size in its place, nothing pushed out, and against
     * itself photographed again (what the pack's own noise and temporal blending leave between two frames of the same
     * picture): pushed out in the vertex stage, it should be lit, fogged and shadowed as that sphere is.
     */
    private static void measure(ScenarioBuilder s, boolean day) {
        String when = day ? "day" : "night";
        s.step("photograph all four by " + when, ctx -> ctx.put(ALL, EsUiTest.screenSnapshot()))
                .screenshot("surface_" + when);
        PackScenes.change(s, "stop drawing the graph spheres", ctx -> state(ctx).draw = false)
                .step("photograph without them", ctx -> ctx.put(NO_SPHERES, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "draw them again, take the control away", ctx -> {
                    state(ctx).draw = true;
                    PackScenes.visible(ctx, CONTROL, false);
                })
                .step("photograph without the control", ctx -> ctx.put(NO_CONTROL, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring the control back, take the unlit sphere away", ctx -> {
            PackScenes.visible(ctx, CONTROL, true);
            state(ctx).drawUnlit = false;
        });
        // a pack eases its exposure into the darker picture over seconds: iterationRP's read twice as bright by day
        PackScenes.waitUntilStill(s, "without the unlit sphere by " + when)
                .step("photograph without the unlit sphere", ctx -> ctx.put(LIT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "draw a sphere that size in place of the pushed-out one", ctx -> {
                    state(ctx).standIn = true;
                    state(ctx).standInFrames = 0;
                })
                .step("photograph it", ctx -> ctx.put(STAND_IN, EsUiTest.screenSnapshot()))
                .screenshot("stand_in_" + when);
        PackScenes.change(s, "the pushed-out one again", ctx -> state(ctx).standIn = false)
                .step("photograph it again, and measure", ctx -> {
                    int[] again = EsUiTest.screenSnapshot();
                    State state = state(ctx);
                    state.drawUnlit = true;
                    int[] lit = ctx.get(LIT);
                    int[] standIn = ctx.get(STAND_IN);
                    int[] all = ctx.get(ALL);
                    boolean[] gone = PackScenes.mask(all, ctx.get(NO_SPHERES));
                    boolean[] control = PackScenes.mask(ctx, all, ctx.get(NO_CONTROL), CONTROL, RADIUS);
                    JsonObject json = new JsonObject();
                    json.addProperty("controlPixels", PackScenes.count(control));
                    boolean[] controlInside = inside(
                            ctx,
                            lit.length,
                            PackScenes.renderer(ctx, CONTROL).owner().levelPosition(1f),
                            RADIUS);
                    json.addProperty(
                            "controlLuminance", PackScenes.luminance(lit, PackScenes.core(lit, controlInside)));
                    sphere(ctx, json, "displaced", lit, gone, state.displacedAt, RADIUS + DISPLACE);
                    sphere(ctx, json, "plain", lit, gone, state.plainAt, RADIUS);
                    sphere(ctx, json, "unlit", all, gone, state.unlitAt, RADIUS);
                    boolean[] pushedOut = inside(ctx, lit.length, state.displacedAt, RADIUS + DISPLACE);
                    json.addProperty(
                            "standInLuminance", PackScenes.luminance(standIn, PackScenes.core(standIn, pushedOut)));
                    json.addProperty("standInDifference", difference(lit, standIn, pushedOut));
                    json.addProperty("repeatDifference", difference(lit, again, pushedOut));
                    json.addProperty("standInFrames", state.standInFrames);
                    ctx.log(when + ": " + json);
                    state.out.add("spheres_" + when, json);
                });
        PackScenes.waitUntilStill(s, "all four back by " + when);
    }

    /**
     * What the sphere covered, its brightness (its brightest quarter, as the batch-0 probe), and its colour over its
     * middle: not the brightest quarter, which for a glowing sphere before a bright sky is the glow around it.
     */
    private static void sphere(
            TestContext ctx, JsonObject json, String name, int[] frame, boolean[] gone, Vec3 at, float radius) {
        json.addProperty(name + "Pixels", PackScenes.count(PackScenes.within(ctx, gone, at, radius)));
        boolean[] inside = inside(ctx, frame.length, at, radius);
        json.addProperty(name + "Luminance", PackScenes.luminance(frame, PackScenes.core(frame, inside)));
        boolean[] middle = inside(ctx, frame.length, at, radius * 0.6f);
        json.addProperty(name + "Magenta", magentaShare(frame, middle));
        json.addProperty(name + "Green", greenShare(frame, middle));
    }

    /**
     * Well inside the sphere's outline on the screen, found from where it is and not by taking it away: lit right, a
     * sphere at night can be as dark as the sky behind it, and taking it away then changes nothing, while a glowing
     * neighbour's bloom spreads the change past its outline. Measured from the difference, the sphere beside the control
     * read a third as bright as the same sphere one place over.
     */
    private static boolean[] inside(TestContext ctx, int pixels, Vec3 at, float radius) {
        boolean[] everywhere = new boolean[pixels];
        Arrays.fill(everywhere, true);
        // within() reaches 1.25 times the radius and 4 pixels past it: 0.6 keeps to under 0.8 of the outline
        return PackScenes.within(ctx, everywhere, at, radius * 0.6);
    }

    /** How far apart two frames are over the mask: the mean luminance difference, pixel by pixel. */
    private static double difference(int[] a, int[] b, boolean[] mask) {
        long sum = 0;
        int count = 0;
        for (int i = 0; i < mask.length && i < a.length && i < b.length; i++) {
            if (mask[i]) {
                sum += Math.abs(PackScenes.luminance(a[i]) - PackScenes.luminance(b[i]));
                count++;
            }
        }
        return count == 0 ? 0 : (double) sum / count;
    }

    private static double magentaShare(int[] frame, boolean[] mask) {
        int magenta = 0;
        int total = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                total++;
                int p = frame[i];
                int g = PackScenes.green(p);
                if (PackScenes.red(p) > g + 10 && PackScenes.blue(p) > g + 10) {
                    magenta++;
                }
            }
        }
        return total == 0 ? 0 : (double) magenta / total;
    }

    private static double greenShare(int[] frame, boolean[] mask) {
        int green = 0;
        int total = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                total++;
                int p = frame[i];
                int g = PackScenes.green(p);
                if (g > PackScenes.red(p) + 10 && g > PackScenes.blue(p) + 10) {
                    green++;
                }
            }
        }
        return total == 0 ? 0 : (double) green / total;
    }

    private static void checks(ScenarioBuilder s) {
        s.group("doc 85 base one under this pack", g -> g.check(
                        "every variant builds, where the pack has the program", ctx -> {
                            List<String> failed = new ArrayList<>();
                            for (Watched w : state(ctx).iris.watched) {
                                PackVariant v = w.settled;
                                if (v.status() != PackVariant.Status.READY
                                        && (v.error() == null || !v.error().startsWith("the pack has no"))) {
                                    failed.add(w.graph + " " + w.key + ": " + v.status() + " " + v.error());
                                }
                            }
                            ctx.log("failed " + failed);
                            return failed.isEmpty();
                        })
                .check("the first request does not wait for the compiler", ctx -> {
                    List<String> waited = new ArrayList<>();
                    for (Watched w : state(ctx).iris.watched) {
                        ctx.log(String.format(
                                Locale.ROOT,
                                "%s %s: first %s in %.1f ms, settled after %d frames, %.0f ms",
                                w.graph,
                                w.key,
                                w.firstStatus,
                                w.firstCallMs,
                                w.frames,
                                w.msToSettle));
                        if ("READY".equals(w.firstStatus)) {
                            waited.add(w.graph + " " + w.key);
                        }
                    }
                    return waited.isEmpty();
                })
                .check("Iris takes the program linked in the background", ctx -> {
                    var caps = GL.getCapabilities();
                    if (!caps.GL_ARB_parallel_shader_compile && !caps.GL_KHR_parallel_shader_compile) {
                        ctx.log("not judged: no parallel shader compile, so nothing is linked in the background");
                        return true;
                    }
                    List<String> relinked = new ArrayList<>();
                    for (Watched w : state(ctx).iris.watched) {
                        PackVariant v = w.settled;
                        if (v.status() == PackVariant.Status.READY
                                && !v.timings().linkedInBackground()
                                && !w.extraStages()) {
                            relinked.add(w.graph + " " + w.key);
                        }
                    }
                    ctx.log("linked on the render thread " + relinked);
                    return relinked.isEmpty();
                })
                // the lit graph's: what the pack's glowing-eyes program does with the unlit one is the next check's
                .check("the material's tint and texture reach the pack", ctx -> {
                    JsonObject day = state(ctx).out.getAsJsonObject("spheres_day");
                    return day.get("plainPixels").getAsInt() > SEEN
                            && day.get("plainMagenta").getAsDouble() > 0.6
                            && day.get("displacedMagenta").getAsDouble() > 0.6;
                })
                .check("the graph's displacement is drawn, per material", ctx -> {
                    JsonObject day = state(ctx).out.getAsJsonObject("spheres_day");
                    double ratio = day.get("displacedPixels").getAsDouble()
                            / Math.max(1, day.get("plainPixels").getAsDouble());
                    ctx.log(String.format(
                            Locale.ROOT,
                            "displaced / plain area %.2f, expected about %.2f",
                            ratio,
                            Math.pow((RADIUS + DISPLACE) / RADIUS, 2)));
                    return ratio > 1.4;
                })
                .check("the pack lights the lit graph and not the unlit one", ctx -> {
                    JsonObject day = state(ctx).out.getAsJsonObject("spheres_day");
                    JsonObject night = state(ctx).out.getAsJsonObject("spheres_night");
                    double control = ratio(night, day, "controlLuminance");
                    double plain = ratio(night, day, "plainLuminance");
                    double displaced = ratio(night, day, "displacedLuminance");
                    double unlit = ratio(night, day, "unlitLuminance");
                    // a pack can lift the day reading above the sphere's own colour (haze, exposure) and leave the
                    // night
                    // at it: at night as bright as its own colour, still magenta, is unlit too
                    double unlitOwn = night.get("unlitLuminance").getAsDouble() / PackScenes.luminance(MAGENTA);
                    boolean unlitUnlit = unlit > 0.7
                            || unlitOwn > 0.9 && night.get("unlitMagenta").getAsDouble() > 0.6;
                    ctx.log(String.format(
                            Locale.ROOT,
                            "night / day: es:lit %.2f, lit graph %.2f (pushed out %.2f), unlit graph %.2f; unlit at"
                                    + " night / its own colour %.2f",
                            control,
                            plain,
                            displaced,
                            unlit,
                            unlitOwn));
                    if (control > 0.7) {
                        ctx.log("not judged: this pack shows es:lit as bright at night too");
                        return true;
                    }
                    // the pushed-out sphere is its own check below, against a sphere that size in its place
                    return plain < Math.max(0.7, control * 2) && unlitUnlit;
                })
                .check("pushed-out vertices are lit as a sphere that size would be", ctx -> {
                    boolean same = true;
                    for (String when : List.of("day", "night")) {
                        JsonObject json = state(ctx).out.getAsJsonObject("spheres_" + when);
                        double standIn = json.get("standInDifference").getAsDouble();
                        double repeat = json.get("repeatDifference").getAsDouble();
                        ctx.log(String.format(
                                Locale.ROOT,
                                "%s: pushed out %.1f, the same size drawn %.1f; frame to frame %.1f, against it %.1f",
                                when,
                                json.get("displacedLuminance").getAsDouble(),
                                json.get("standInLuminance").getAsDouble(),
                                repeat,
                                standIn));
                        same &= json.get("standInFrames").getAsInt() > 0 && standIn <= repeat * 2 + 3;
                    }
                    return same;
                })
                .check("a released surface's variant is freed, and built again when asked", ctx -> {
                    JsonObject release = state(ctx).out.getAsJsonObject("release");
                    return release.get("programFreed").getAsBoolean()
                            && "PENDING".equals(release.get("askedAgain").getAsString());
                }));
    }

    private static double ratio(JsonObject night, JsonObject day, String key) {
        return night.get(key).getAsDouble() / Math.max(day.get(key).getAsDouble(), 0.01);
    }

    private static State state(TestContext ctx) {
        return ctx.get(STATE);
    }
}
