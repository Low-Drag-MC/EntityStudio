package com.lowdragmc.entitystudio.client.uitest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisLateTarget;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariantProbe;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.compat.iris.CompositeCutLayout;
import com.lowdragmc.photon.client.compat.iris.CompositeCutProbe;
import com.lowdragmc.photon.client.compat.iris.CompositeCuts;
import com.lowdragmc.photon.client.compat.iris.IrisFrameTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.minecraft.client.Camera;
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
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * <b>What reading the sources cannot answer</b> (design doc 85, batch 0), under each pack in turn:
 *
 * <pre>
 *   SCENARIO=es_iris_pack_probe tools/iris_pack_sweep.sh
 * </pre>
 *
 * <ul>
 *   <li>A variant of the pack's own entity programs, built at runtime with its albedo read turned magenta: does each
 *       program link, which of the pack's texture reads the rewrite missed, what it costs; and drawn on a sphere beside
 *       an {@code es:lit} one, does the pack light the cut-out variant (darker at night, as {@code es:lit}) and leave the
 *       glowing-eyes one alone (as bright at night).</li>
 *   <li>The pack's composite chain: its passes and buffers; what every colour buffer holds over the lit sphere before
 *       each pass; and a marker painted into the pack's scene buffer before each pass, and what of it reaches the
 *       screen.</li>
 *   <li>What the late pass reads as the scene today, over the same sphere.</li>
 * </ul>
 *
 * Every number is also written to {@code pack-probe/<pack>.json} in the run directory, which the sweep does not clear;
 * the checks judge only what the plan stands on.
 */
@LDLRegisterClient(
        name = "es_iris_pack_probe",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisPackProbeScenario implements UIScenario {

    private static final String CONTROL = "ProbeControl";
    private static final float RADIUS = 0.85f;
    /** The control's place in the prefab; the variants are drawn at the same height, to its right on the screen. */
    private static final float CONTROL_X = 2.2f;

    private static final long DAY = 6000;
    private static final long NIGHT = 18000;
    private static final int SEEN = 1500;

    /** Frames a marker is held before the screen is read: a pack's TAA blends it in over the frames before. */
    private static final int MARK_FRAMES = 40;
    /** Linear, in whatever space the pack keeps its scene buffer. */
    private static final float[] MARK_COLOUR = {0.8f, 0.2f, 0.05f};
    /** The colour the variants' rewritten albedo read returns, as a captured pixel (ABGR). */
    private static final int MAGENTA = 0xFFFF00FF;
    /** Two places, used in turn: each marker's "before" is the frame that held the other. Bottom-left origin. */
    private static final float[][] MARK_RECTS = {{0.04f, 0.04f, 0.12f, 0.12f}, {0.30f, 0.04f, 0.38f, 0.12f}};

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_probe_white");

    private static final String PREFAB = "es.pack_probe.prefab";
    private static final String STATE = "es.pack_probe.state";
    private static final String ALL = "es.pack_probe.all";
    private static final String NO_VARIANTS = "es.pack_probe.no_variants";
    private static final String NO_CONTROL = "es.pack_probe.no_control";
    private static final String READBACKS = "es.pack_probe.readbacks";
    private static final String SWEEP = "es.pack_probe.sweep";

    /** Where doc 85 plans to cut each pack, by the start of the pack's file name (Photon design doc §2). */
    private record Plan(String pass, int colortex) {}

    private static final Map<String, Plan> PLANS = plans();

    private static Map<String, Plan> plans() {
        // longer prefixes first: Kappa_ must not take KappaPT
        Map<String, Plan> plans = new LinkedHashMap<>();
        plans.put("KappaPT", new Plan("composite8", 0));
        plans.put("Kappa_", new Plan("composite7", 0));
        plans.put("NostalgiaVX", new Plan("composite8", 0));
        plans.put("Nostalgia_", new Plan("composite7", 0));
        plans.put("RRe36", new Plan("composite3", 0));
        plans.put("Potato", new Plan("composite4", 0));
        plans.put("SEUS", new Plan("composite10", 1));
        plans.put("iterationRP", new Plan("composite70", 6));
        plans.put("iterationT", new Plan("composite9", 1));
        plans.put("BSL", new Plan("composite1", 0));
        plans.put("Complementary", new Plan("composite2", 0));
        plans.put("rethinking", new Plan("composite2", 0));
        plans.put("Solas", new Plan("composite13", 0));
        plans.put("Bliss", new Plan("composite5", 3));
        plans.put("Derivative", new Plan("composite2", 4));
        plans.put("photon_", new Plan("composite2", 0));
        plans.put("Revoxelation", new Plan("composite3", 0));
        plans.put("Sundial", new Plan("composite7", 5));
        plans.put("Robobo", new Plan("final", 0));
        plans.put("miniature", new Plan("final", 0));
        return plans;
    }

    @Nullable
    private static Plan plan(String pack) {
        for (var entry : PLANS.entrySet()) {
            if (pack.startsWith(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** What the render-stage listener and the steps share. Render thread. */
    private static final class State {
        final JsonObject out = new JsonObject();
        boolean drawVariants = true;

        @Nullable
        Vec3 cutoutAt;

        @Nullable
        Vec3 eyesAt;

        @Nullable
        List<VariantResult> variants;

        boolean readScene;

        @Nullable
        JsonObject sceneRead;

        /** The control sphere's inner half on the screen, bottom-left origin, normalised. */
        float @Nullable [] controlRect;
    }

    private record VariantResult(
            String key,
            boolean linked,
            String status,
            String error,
            String sites,
            String residual,
            String live,
            int samplerUnits,
            int maxUnits,
            double totalMs,
            double compileMs) {

        JsonObject json() {
            JsonObject json = new JsonObject();
            json.addProperty("key", key);
            json.addProperty("linked", linked);
            json.addProperty("status", status);
            json.addProperty("error", error);
            json.addProperty("sites", sites);
            json.addProperty("residual", residual);
            json.addProperty("live", live);
            json.addProperty("samplerUnits", samplerUnits);
            json.addProperty("maxUnits", maxUnits);
            json.addProperty("totalMs", totalMs);
            json.addProperty("compileMs", compileMs);
            return json;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(1_500_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardown("take every marker away", ctx -> CompositeCutProbe.disarmAll());
        PackScenes.requirePack(s);

        State state = new State();
        Consumer<RenderLevelStageEvent> listener = event -> onStage(state, event);
        s.teardown("stop drawing the variants", ctx -> NeoForge.EVENT_BUS.unregister(listener));

        s.step("author an es:lit white sphere", ctx -> {
            ctx.put(STATE, state);
            PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
            var white = MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE, false)));
            String mesh = ShaderGraphScenario.write(
                    ctx,
                    MeshResource.INSTANCE,
                    "PackProbeSphere",
                    IrisPbrScenario.uvSphere("PackProbeSphere", RADIUS, 32, 20));
            String lit = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "PackProbeLit",
                    MaterialData.defaultMaterial("PackProbeLit").withParam(BuiltinShaders.BASE_COLOR, white));
            ESObject root = new ESObject("PackProbe");
            ESObject child = new ESObject(CONTROL);
            child.transform().localPosition(CONTROL_X, 0.9f, 0f);
            MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
            renderer.setMeshName(mesh);
            renderer.setMaterials(new String[] {lit});
            root.addChild(child);
            ctx.put(PREFAB, EsFixtures.writePrefab("PackProbe", root));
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
                .step("build the variants and draw them beside it", ctx -> {
                    Vec3 control = PackScenes.renderer(ctx, CONTROL).owner().levelPosition(1f);
                    state.eyesAt = control.add(-CONTROL_X, 0, 0);
                    state.cutoutAt = control.add(-2 * CONTROL_X, 0, 0);
                    state.controlRect = screenRect(ctx, control, RADIUS * 0.5);
                    NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
                })
                .timeoutMs(20_000)
                .waitUntil("a frame built them", ctx -> state.variants != null)
                .step("log what each variant came to", ctx -> {
                    JsonArray variants = new JsonArray();
                    for (VariantResult result : state.variants) {
                        ctx.log(result.toString());
                        variants.add(result.json());
                    }
                    state.out.addProperty("pack", IrisCompat.packName());
                    state.out.add("variants", variants);
                });

        s.server("by day", sc -> PackScenes.command(sc, "time set " + DAY));
        PackScenes.waitUntilStill(s, "the pack by day");
        measureVariants(s, true);

        compositeChain(s);

        s.server("at night", sc -> PackScenes.command(sc, "time set " + NIGHT));
        PackScenes.waitUntilStill(s, "the pack at night");
        measureVariants(s, false);

        s.step("write down everything", ctx -> {
            Path dir = Path.of("pack-probe");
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

    // ---- the variants

    private static void onStage(State state, RenderLevelStageEvent event) {
        if (!IrisCompat.isUsingShaderPack()) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            if (state.variants == null) {
                state.variants = IrisSide.probeAll();
            }
            if (state.drawVariants && state.cutoutAt != null && state.eyesAt != null) {
                ShaderInstance cutout = IrisSide.shader("ENTITIES_CUTOUT");
                ShaderInstance eyes = IrisSide.shader("ENTITIES_EYES_TRANS");
                if (cutout != null) {
                    drawSphere(event, cutout, state.cutoutAt, false);
                }
                if (eyes != null) {
                    drawSphere(event, eyes, state.eyesAt, true);
                }
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && state.readScene) {
            state.readScene = false;
            state.sceneRead = readScene(state.controlRect);
        }
    }

    /** Everything naming Iris's own types, loaded only once a pack is known to be in use. */
    private static final class IrisSide {

        static List<VariantResult> probeAll() {
            List<VariantResult> out = new ArrayList<>();
            for (PackVariantProbe.Result result : PackVariantProbe.probeAll()) {
                out.add(new VariantResult(
                        result.key().name(),
                        result.linked(),
                        result.status().name(),
                        result.error() == null ? "" : result.error(),
                        result.rewrittenSites().toString(),
                        result.residual(),
                        String.join(",", result.liveSamplers()),
                        result.activeSamplerUnits(),
                        result.maxTextureImageUnits(),
                        result.timings().blockingNanos() / 1e6,
                        result.timings().linkNanos() / 1e6));
            }
            return out;
        }

        @Nullable
        static ShaderInstance shader(String key) {
            return PackVariantProbe.shader(ShaderKey.valueOf(key));
        }
    }

    /**
     * A sphere drawn with the variant as an entity is drawn: entity vertices, the level's light where it stands. An unlit
     * one as {@code IrisDrawCall} draws {@code es:unlit}: full bright, and without the blend the pack gives glowing eyes.
     */
    private static void drawSphere(RenderLevelStageEvent event, ShaderInstance shader, Vec3 at, boolean unlit) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 camera = event.getCamera().getPosition();
        int light = unlit ? LightTexture.FULL_BRIGHT : LevelRenderer.getLightColor(mc.level, BlockPos.containing(at));
        int segs = 32;
        int rings = 20;
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        for (int r = 0; r < rings; r++) {
            for (int g = 0; g < segs; g++) {
                // counter-clockwise from outside
                vertex(buffer, at, camera, light, r, g, rings, segs);
                vertex(buffer, at, camera, light, r, g + 1, rings, segs);
                vertex(buffer, at, camera, light, r + 1, g + 1, rings, segs);
                vertex(buffer, at, camera, light, r + 1, g, rings, segs);
            }
        }
        MeshData mesh = buffer.build();
        if (mesh == null) {
            return;
        }
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setProjectionMatrix(new Matrix4f(event.getProjectionMatrix()), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.setShaderTexture(0, WHITE);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        mc.gameRenderer.overlayTexture().setupOverlayColor();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        // as IrisDrawCall: a lock Iris left from a shader it does not manage would make the draw write nothing
        IrisCompat.unlockDepthColorIfLocked();
        try {
            shader.setDefaultUniforms(
                    VertexFormat.Mode.QUADS,
                    RenderSystem.getModelViewMatrix(),
                    RenderSystem.getProjectionMatrix(),
                    mc.getWindow());
            shader.apply();
            if (unlit) {
                IrisCompat.releaseProgramBlend();
            }
            BufferUploader.draw(mesh);
            shader.clear();
        } finally {
            mc.gameRenderer.lightTexture().turnOffLightLayer();
            mc.gameRenderer.overlayTexture().teardownOverlayColor();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void vertex(
            BufferBuilder buffer, Vec3 at, Vec3 camera, int light, int r, int g, int rings, int segs) {
        double theta = Math.PI * r / rings;
        double phi = 2 * Math.PI * g / segs;
        float nx = (float) (Math.sin(theta) * Math.cos(phi));
        float ny = (float) Math.cos(theta);
        float nz = (float) (Math.sin(theta) * Math.sin(phi));
        buffer.addVertex(
                (float) (at.x - camera.x + nx * RADIUS),
                (float) (at.y - camera.y + ny * RADIUS),
                (float) (at.z - camera.z + nz * RADIUS),
                0xFFFFFFFF,
                (float) g / segs,
                (float) r / rings,
                OverlayTexture.NO_OVERLAY,
                light,
                nx,
                ny,
                nz);
    }

    /**
     * Day or night: all three, then the variants taken away, then the control: what each covered, how bright, and the
     * cut-out variant's share of magenta.
     */
    private static void measureVariants(ScenarioBuilder s, boolean day) {
        String when = day ? "day" : "night";
        s.step("photograph all three by " + when, ctx -> ctx.put(ALL, EsUiTest.screenSnapshot()))
                .screenshot("probe_" + when);
        PackScenes.change(s, "stop drawing the variants", ctx -> state(ctx).drawVariants = false)
                .step("photograph without them", ctx -> ctx.put(NO_VARIANTS, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "draw them again, take the control away", ctx -> {
                    state(ctx).drawVariants = true;
                    PackScenes.visible(ctx, CONTROL, false);
                })
                .step("photograph without the control, and measure", ctx -> {
                    ctx.put(NO_CONTROL, EsUiTest.screenSnapshot());
                    PackScenes.visible(ctx, CONTROL, true);
                    State state = state(ctx);
                    int[] all = ctx.get(ALL);
                    boolean[] gone = PackScenes.mask(all, ctx.get(NO_VARIANTS));
                    boolean[] cutout = PackScenes.within(ctx, gone, state.cutoutAt, RADIUS);
                    boolean[] eyes = PackScenes.within(ctx, gone, state.eyesAt, RADIUS);
                    boolean[] control = PackScenes.mask(ctx, all, ctx.get(NO_CONTROL), CONTROL, RADIUS);
                    boolean[] cutoutCore = PackScenes.core(all, cutout);
                    JsonObject json = new JsonObject();
                    json.addProperty("controlPixels", PackScenes.count(control));
                    json.addProperty("controlLuminance", PackScenes.luminance(all, PackScenes.core(all, control)));
                    json.addProperty("cutoutPixels", PackScenes.count(cutout));
                    json.addProperty("cutoutLuminance", PackScenes.luminance(all, cutoutCore));
                    json.addProperty("cutoutMagenta", magentaShare(all, cutoutCore));
                    json.addProperty("eyesPixels", PackScenes.count(eyes));
                    json.addProperty("eyesLuminance", PackScenes.luminance(all, PackScenes.core(all, eyes)));
                    json.addProperty("eyesMagenta", magentaShare(all, PackScenes.core(all, eyes)));
                    ctx.log(when + ": " + json);
                    state.out.add("variants_" + when, json);
                });
        PackScenes.waitUntilStill(s, "all three back by " + when);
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

    // ---- the composite chain

    private static void compositeChain(ScenarioBuilder s) {
        s.step("lay out the chain, and ask every colour buffer over the lit sphere before every pass", ctx -> {
                    State state = state(ctx);
                    CompositeCutLayout layout = CompositeCutProbe.dump();
                    ctx.require("Photon sees the pack's chain", layout != null);
                    layout.toLines().forEach(ctx::log);
                    state.out.add("layout", layout.toJson());
                    float scale = com.lowdragmc.photon.client.compat.iris.IrisCompat.gbufferRenderScale();
                    state.out.addProperty("gbufferRenderScale", scale);
                    float[] rect = state.controlRect;
                    List<CompletableFuture<CompositeCutProbe.Readback>> reads = new ArrayList<>();
                    for (CompositeCutLayout.Pass pass : layout.passes()) {
                        for (CompositeCutLayout.Target target : layout.colortex()) {
                            if (!target.exists() || target.integerFormat()) {
                                continue;
                            }
                            reads.add(CompositeCutProbe.readback(
                                    pass.name(), target.colortex(), rect[0], rect[1], rect[2], rect[3]));
                            if (scale < 0.999f) {
                                reads.add(CompositeCutProbe.readback(
                                        pass.name(),
                                        target.colortex(),
                                        rect[0] * scale,
                                        rect[1] * scale,
                                        rect[2] * scale,
                                        rect[3] * scale));
                            }
                        }
                    }
                    ctx.put(READBACKS, reads);
                })
                .timeoutMs(60_000)
                .waitUntil(
                        "they all came back",
                        ctx -> ctx.<List<CompletableFuture<CompositeCutProbe.Readback>>>get(READBACKS).stream()
                                .allMatch(CompletableFuture::isDone))
                .step("keep them", ctx -> {
                    JsonArray reads = new JsonArray();
                    int found = 0;
                    for (var future : ctx.<List<CompletableFuture<CompositeCutProbe.Readback>>>get(READBACKS)) {
                        CompositeCutProbe.Readback read = future.join();
                        found += read.found() ? 1 : 0;
                        reads.add(read.toJson());
                    }
                    ctx.log("readbacks " + reads.size() + ", found " + found);
                    state(ctx).out.add("readbacks", reads);
                })
                .step("and what the late pass reads as the scene", ctx -> state(ctx).readScene = true)
                .timeoutMs(10_000)
                .waitUntil("a frame read it", ctx -> state(ctx).sceneRead != null)
                .step("keep it", ctx -> {
                    ctx.log("the late pass reads " + state(ctx).sceneRead);
                    state(ctx).out.add("lateSceneRead", state(ctx).sceneRead);
                });

        s.step("a marker before each pass in turn", ctx -> {
                    CompositeCutLayout layout = CompositeCuts.layout();
                    ctx.require("the layout is still there", layout != null);
                    Plan plan = plan(IrisCompat.packName());
                    int colortex = plan == null ? 0 : plan.colortex();
                    List<String> passes = new ArrayList<>();
                    for (CompositeCutLayout.Pass pass : layout.passes()) {
                        passes.add(pass.name());
                    }
                    ctx.put(SWEEP, new MarkerSweep(passes, colortex));
                })
                .timeoutMs(1_200_000)
                .waitUntil(
                        "every cut marked", ctx -> ctx.<MarkerSweep>get(SWEEP).tick(ctx))
                .step("keep what reached the screen", ctx -> {
                    MarkerSweep sweep = ctx.get(SWEEP);
                    state(ctx).out.addProperty("markerColortex", sweep.colortex);
                    state(ctx).out.add("markers", sweep.results);
                    for (var result : sweep.results) {
                        ctx.log(result.toString());
                    }
                });
    }

    /**
     * Marks one pass at a time into the pack's scene buffer, holds it {@link #MARK_FRAMES} frames, and compares the
     * screen against the frame before it, which held the previous marker in the other place.
     */
    private static final class MarkerSweep {
        final List<String> passes;
        final int colortex;
        final JsonArray results = new JsonArray();
        int index = -1;
        int frames;
        long armedAt;

        @Nullable
        CompositeCutProbe.ArmedMarker armed;

        int @Nullable [] previous;

        MarkerSweep(List<String> passes, int colortex) {
            this.passes = passes;
            this.colortex = colortex;
        }

        boolean tick(TestContext ctx) {
            frames++;
            if (index < 0) {
                if (frames < MARK_FRAMES) {
                    return false;
                }
                previous = EsUiTest.screenSnapshot();
                arm(0);
                return false;
            }
            if (frames < MARK_FRAMES || System.currentTimeMillis() - armedAt < 1000) {
                return false;
            }
            int[] now = EsUiTest.screenSnapshot();
            results.add(measure(ctx, now));
            armed.disarm();
            previous = now;
            if (index + 1 >= passes.size()) {
                return true;
            }
            arm(index + 1);
            return false;
        }

        private void arm(int next) {
            index = next;
            frames = 0;
            armedAt = System.currentTimeMillis();
            float[] rect = MARK_RECTS[next % 2];
            armed = CompositeCutProbe.arm(
                    CompositeCutProbe.Marker.rgb(
                            passes.get(next),
                            colortex,
                            MARK_COLOUR[0],
                            MARK_COLOUR[1],
                            MARK_COLOUR[2],
                            rect[0],
                            rect[1],
                            rect[2],
                            rect[3]),
                    0);
        }

        /**
         * Pixels that changed where the marker would land drawn at full size or stretched out of a pack's scaled corner,
         * with their colour before and after, and how far they spread.
         */
        private JsonObject measure(TestContext ctx, int[] now) {
            float[] rect = MARK_RECTS[index % 2];
            float scale = com.lowdragmc.photon.client.compat.iris.IrisCompat.gbufferRenderScale();
            float minX = Math.min(rect[0], rect[0] / scale) - 0.01f;
            float minY = Math.min(rect[1], rect[1] / scale) - 0.01f;
            float maxX = Math.max(rect[2], rect[2] / scale) + 0.01f;
            float maxY = Math.max(rect[3], rect[3] / scale) + 0.01f;
            int width = ctx.mc().getMainRenderTarget().width;
            int height = now.length / width;
            int changed = 0;
            long[] after = new long[3];
            long[] before = new long[3];
            int x0 = width;
            int y0 = height;
            int x1 = -1;
            int y1 = -1;
            for (int y = 0; y < height; y++) {
                float v = 1f - (y + 0.5f) / height;
                if (v < minY || v > maxY) {
                    continue;
                }
                for (int x = 0; x < width; x++) {
                    float u = (x + 0.5f) / width;
                    if (u < minX || u > maxX) {
                        continue;
                    }
                    int i = y * width + x;
                    if (!PackScenes.differs(now[i], previous[i])) {
                        continue;
                    }
                    changed++;
                    after[0] += PackScenes.red(now[i]);
                    after[1] += PackScenes.green(now[i]);
                    after[2] += PackScenes.blue(now[i]);
                    before[0] += PackScenes.red(previous[i]);
                    before[1] += PackScenes.green(previous[i]);
                    before[2] += PackScenes.blue(previous[i]);
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x);
                    y1 = Math.max(y1, y);
                }
            }
            JsonObject json = new JsonObject();
            json.addProperty("pass", passes.get(index));
            json.addProperty("draws", armed.draws());
            if (armed.problem() != null) {
                json.addProperty("problem", armed.problem());
            }
            json.addProperty("changed", changed);
            if (changed > 0) {
                json.addProperty(
                        "after",
                        String.format(
                                Locale.ROOT, "%d,%d,%d", after[0] / changed, after[1] / changed, after[2] / changed));
                json.addProperty(
                        "before",
                        String.format(
                                Locale.ROOT,
                                "%d,%d,%d",
                                before[0] / changed,
                                before[1] / changed,
                                before[2] / changed));
                json.addProperty(
                        "box",
                        String.format(
                                Locale.ROOT,
                                "%.3f,%.3f,%.3f,%.3f",
                                (float) x0 / width,
                                1f - (float) (y1 + 1) / height,
                                (float) (x1 + 1) / width,
                                1f - (float) y0 / height));
            }
            return json;
        }
    }

    // ---- what the late pass reads

    /** The scene colour the late pass is handed, averaged over the control: which texture, and what is in it. */
    private static JsonObject readScene(float @Nullable [] rect) {
        JsonObject json = new JsonObject();
        IrisFrameTarget target = IrisLateTarget.resolve();
        if (target == null || rect == null) {
            json.addProperty("problem", target == null ? "no frame target" : "no rect");
            return json;
        }
        float scale = com.lowdragmc.photon.client.compat.iris.IrisCompat.gbufferRenderScale();
        int width = target.bufferWidth();
        int height = target.bufferHeight();
        json.addProperty("sceneColorTexture", target.sceneColorTexture());
        json.addProperty("primaryTexture", target.primaryTexture());
        json.addProperty("primaryColortex", target.primaryColortexIndex());
        json.addProperty("primaryIsSceneColor", target.primaryIsSceneColor());
        json.addProperty("compositeMode", target.compositeMode().name());
        json.addProperty("programName", target.programName());
        json.addProperty("bufferSize", width + "x" + height);
        json.addProperty("full", format(average(target.sceneColorTexture(), rect, 1f, width, height)));
        if (scale < 0.999f) {
            json.addProperty("scaled", format(average(target.sceneColorTexture(), rect, scale, width, height)));
        }
        return json;
    }

    private static float[] average(int texture, float[] rect, float scale, int width, int height) {
        int x = Math.round(rect[0] * scale * width);
        int y = Math.round(rect[1] * scale * height);
        int w = Math.max(1, Math.round((rect[2] - rect[0]) * scale * width));
        int h = Math.max(1, Math.round((rect[3] - rect[1]) * scale * height));
        int previous = GlStateManager._getInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int framebuffer = GlStateManager.glGenFramebuffers();
        FloatBuffer pixels = MemoryUtil.memAllocFloat(w * h * 4);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(
                    GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glReadPixels(x, y, w, h, GL11.GL_RGBA, GL11.GL_FLOAT, pixels);
            float[] sum = new float[4];
            for (int i = 0; i < w * h; i++) {
                for (int c = 0; c < 4; c++) {
                    sum[c] += pixels.get(i * 4 + c);
                }
            }
            for (int c = 0; c < 4; c++) {
                sum[c] /= w * h;
            }
            return sum;
        } finally {
            MemoryUtil.memFree(pixels);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
            GlStateManager._glDeleteFramebuffers(framebuffer);
        }
    }

    private static String format(float[] rgba) {
        return String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", rgba[0], rgba[1], rgba[2], rgba[3]);
    }

    // ---- judged

    private static void checks(ScenarioBuilder s) {
        s.group("doc 85 batch 0 under this pack", g -> g.check("Photon's cut points fire every frame", ctx -> {
                    CompositeCutLayout layout = CompositeCuts.layout();
                    ctx.log("fired last frame " + CompositeCuts.firedLastFrame() + ", passes "
                            + CompositeCuts.passesLastFrame());
                    return layout != null && CompositeCuts.firedLastFrame();
                })
                .check("every variant links, where the pack has the program", ctx -> {
                    List<String> failed = new ArrayList<>();
                    for (VariantResult result : state(ctx).variants) {
                        if (!result.linked() && !result.error().startsWith("the pack has no")) {
                            failed.add(result.key() + ": " + result.error());
                        }
                    }
                    ctx.log("failed " + failed);
                    return failed.isEmpty();
                })
                .check("the cut-out variant is drawn, in its own colour", ctx -> {
                    JsonObject day = state(ctx).out.getAsJsonObject("variants_day");
                    return day.get("cutoutPixels").getAsInt() > SEEN
                            && day.get("cutoutMagenta").getAsDouble() > 0.6;
                })
                .check("the pack lights the cut-out variant and not the glowing-eyes one", ctx -> {
                    JsonObject day = state(ctx).out.getAsJsonObject("variants_day");
                    JsonObject night = state(ctx).out.getAsJsonObject("variants_night");
                    double control = ratio(night, day, "controlLuminance");
                    double cutout = ratio(night, day, "cutoutLuminance");
                    double eyes = ratio(night, day, "eyesLuminance");
                    // a pack can lift the day reading above the sphere's own colour (haze, exposure) and leave the
                    // night
                    // at it: at night as bright as its own colour, still magenta, is unlit too
                    double eyesOwn = night.get("eyesLuminance").getAsDouble() / PackScenes.luminance(MAGENTA);
                    boolean eyesUnlit = eyes > 0.7
                            || eyesOwn > 0.9 && night.get("eyesMagenta").getAsDouble() > 0.6;
                    ctx.log(String.format(
                            Locale.ROOT,
                            "night / day: es:lit %.2f, cut-out %.2f, eyes %.2f; eyes at night / its own colour %.2f",
                            control,
                            cutout,
                            eyes,
                            eyesOwn));
                    if (control > 0.7) {
                        ctx.log("not judged: this pack shows es:lit as bright at night too");
                        return true;
                    }
                    return cutout < Math.max(0.7, control * 2) && eyesUnlit;
                })
                // whether the planned pass is the right one, or there at all under the pack's options, is what the
                // numbers are for: only that a marker can be put on the screen through the chain is judged
                .check("a marker painted before some pass reaches the screen", ctx -> {
                    Plan plan = plan(IrisCompat.packName());
                    String last = null;
                    boolean planned = false;
                    for (var result : ctx.<MarkerSweep>get(SWEEP).results) {
                        JsonObject json = result.getAsJsonObject();
                        String pass = json.get("pass").getAsString();
                        boolean reached = json.get("changed").getAsInt() > 200;
                        if (reached) {
                            last = pass;
                        }
                        if (plan != null && pass.equals(plan.pass())) {
                            planned = true;
                            ctx.log("planned " + plan + ": " + json);
                        }
                    }
                    if (plan != null && !planned) {
                        ctx.log("planned " + plan + ": the pack has no such pass under its options");
                    }
                    ctx.log("the last pass a marker before reaches the screen: " + last);
                    return last != null;
                }));
    }

    private static double ratio(JsonObject night, JsonObject day, String key) {
        return night.get(key).getAsDouble() / Math.max(day.get(key).getAsDouble(), 0.01);
    }

    // ---- helpers

    private static State state(TestContext ctx) {
        return ctx.get(STATE);
    }

    /** A sphere's middle on the screen, {@code radius} around its centre: bottom-left origin, normalised. */
    private static float[] screenRect(TestContext ctx, Vec3 centre, double radius) {
        Camera camera = ctx.mc().gameRenderer.getMainCamera();
        Vec3 to = centre.subtract(camera.getPosition());
        double depth = dot(to, camera.getLookVector());
        var target = ctx.mc().getMainRenderTarget();
        double focal = target.height
                / 2.0
                / Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
        double x = target.width / 2.0 - dot(to, camera.getLeftVector()) / depth * focal;
        double yFromTop = target.height / 2.0 - dot(to, camera.getUpVector()) / depth * focal;
        double r = radius / depth * focal;
        return new float[] {
            (float) ((x - r) / target.width),
            (float) (1 - (yFromTop + r) / target.height),
            (float) ((x + r) / target.width),
            (float) (1 - (yFromTop - r) / target.height)
        };
    }

    private static double dot(Vec3 v, Vector3f axis) {
        return v.x * axis.x() + v.y * axis.y() + v.z * axis.z();
    }
}
