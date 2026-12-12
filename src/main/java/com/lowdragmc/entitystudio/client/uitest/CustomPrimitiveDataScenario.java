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

import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderVariable;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL20;

/**
 * <b>Custom primitive data, drawn</b> (design doc 77 §9): spheres on one material, each painted and placed by its own
 * renderer's data, still drawn together.
 *
 * <ul>
 *   <li><b>Every vertex variant links</b> for a graph reading it in both stages, for one reading it in the late pass,
 *       and for a plain shader whose parameter Java says reads it.</li>
 *   <li><b>Five spheres on one material, one draw</b>, each its own colour from its renderer's saved defaults; one of
 *       them lifted by its own data in the vertex stage; one with none set, which reads 0 and is black.</li>
 *   <li><b>One drawn alone</b> reads its data from the uniform array, <b>one blended</b> waits for the batches with a
 *       copy of its data, and <b>two reading the scene</b> go through the late pass, together.</li>
 *   <li><b>A material's preview</b> shows its parameters' own values.</li>
 *   <li><b>Skinned spheres</b>, whose instances carry a bone palette before their data: two skinned in the vertex
 *       shader, one draw, and two deformed by the compute stage where there is one, another; each its own colour.</li>
 *   <li><b>A plain shader</b>, es:lit's GLSL with its emission colour the object's, read across two texels: two
 *       spheres one draw, one alone; each its own colour.</li>
 *   <li><b>A script repaints one</b> while the game runs: its colour changes, its neighbours' do not, and the five are
 *       still one draw; reset, it is its default again.</li>
 * </ul>
 */
@LDLRegisterClient(
        name = "es_custom_primitive_data",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CustomPrimitiveDataScenario implements UIScenario {

    private static final String PAINTED = "es_uitest:cpd_painted";
    private static final String PAINTED_LATE = "es_uitest:cpd_painted_late";
    private static final List<String> GRAPHS = List.of(PAINTED, PAINTED_LATE);

    /** Floats 0 to 2: how far a sphere's vertices move. */
    private static final int OFFSET_AT = 0;
    /** Floats 4 to 7: its colour. */
    private static final int PAINT_AT = 4;

    /** Floats 6 to 9, across two texels: the plain shader's emission colour. */
    private static final int GLOW_AT = 6;

    /**
     * A plain shader, es:lit's GLSL, its emission colour said in Java to be the object's: on a black tint, all a sphere
     * shows. Registered once, a description being registered for good.
     */
    private static final ShaderDescription PLAIN = new ShaderDescription(
            "es_uitest:cpd_plain",
            List.of(
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR),
                    MaterialParam.color(BuiltinShaders.TINT, 1f, 1f, 1f, 1f),
                    MaterialParam.texture(BuiltinShaders.EMISSION, MaterialParam.UnboundTexture.WHITE),
                    MaterialParam.color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 0f, 1f)
                            .withCustomPrimitiveData(GLOW_AT)),
            new RenderState(BlendMode.CUTOUT, false, 0.5f));

    private static final String PREFAB = "es.cpd.prefab";
    /**
     * The five on one material in a tree of their own: a tree with nothing drawn another way is drawn from what it
     * kept ({@code MeshDrawing.KeptDraw}), which reads their data as it is now.
     */
    private static final String PREFAB_KEPT = "es.cpd.prefab_kept";

    private static final String SPAWN_FROM = "es.cpd.spawn_from";
    private static final String DAY_TIME = "es.cpd.day_time";
    private static final String BLUE_BEFORE = "es.cpd.blue_before";

    private static final String RED = "Red";
    private static final String LIFTED = "Lifted";
    /** The one joint the skinned sphere has, a child of each skinned sphere's object. */
    private static final String BONE = "CpdBone";

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

    private static final IntPredicate IS_RED = abgr -> near(abgr, 255, 0, 0);
    private static final IntPredicate IS_GREEN = abgr -> near(abgr, 0, 255, 0);
    private static final IntPredicate IS_BLUE = abgr -> near(abgr, 0, 0, 255);
    private static final IntPredicate IS_YELLOW = abgr -> near(abgr, 255, 255, 0);
    private static final IntPredicate IS_BLACK = abgr -> near(abgr, 0, 0, 0);
    private static final IntPredicate IS_MAGENTA = abgr -> near(abgr, 255, 0, 255);
    private static final IntPredicate IS_CYAN = abgr -> near(abgr, 0, 255, 255);
    private static final IntPredicate IS_ORANGE = abgr -> near(abgr, 255, 128, 0);
    private static final IntPredicate IS_PURPLE = abgr -> near(abgr, 128, 0, 255);
    private static final IntPredicate IS_PINK = abgr -> near(abgr, 255, 0, 128);
    private static final IntPredicate IS_TEAL = abgr -> near(abgr, 0, 128, 128);
    private static final IntPredicate IS_OLIVE = abgr -> near(abgr, 128, 128, 0);
    private static final IntPredicate IS_BROWN = abgr -> near(abgr, 128, 64, 0);
    private static final IntPredicate IS_NAVY = abgr -> near(abgr, 0, 64, 128);
    private static final IntPredicate IS_MAROON = abgr -> near(abgr, 128, 0, 64);
    private static final IntPredicate IS_LEAF = abgr -> near(abgr, 64, 128, 0);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("unregister the graphs", ctx -> GRAPHS.forEach(ShaderGraphs::unregister));
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefabs", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB_KEPT));
        });
        s.teardownServer("give the day its time back", sc -> {
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });

        s.step(
                "register a graph painting and moving by the object's data, one reading the scene as well, and a plain"
                        + " shader glowing by it",
                ctx -> {
                    ShaderGraphs.register(PAINTED, paintedGraph());
                    ShaderGraphs.register(PAINTED_LATE, paintedLateGraph());
                    Shaders.register(PLAIN);
                    ShaderPrograms.register(
                            PLAIN,
                            ShaderProgram.builder(ResourceLocation.fromNamespaceAndPath("es", "es_lit"))
                                    .build());
                });
        s.check("every vertex variant links", ctx -> {
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> failed = new ArrayList<>();
            for (String id : List.of(PAINTED, PAINTED_LATE, PLAIN.id())) {
                ShaderDescription shader = Shaders.byId(id);
                for (ShaderPrograms.Variant variant : ShaderPrograms.Variant.values()) {
                    if (variant.needsCompute() && !compute) {
                        continue;
                    }
                    if (shader == null || ShaderPrograms.get(shader, variant) == null) {
                        failed.add(id + " " + variant);
                    }
                }
                Component error = ShaderGraphs.errorOf(id);
                if (error != null) {
                    ctx.log(id + ": " + error.getString());
                }
            }
            ctx.log("failed " + failed);
            return failed.isEmpty();
        });
        s.check("and in each, the plain shader's emission colour is the object's, no uniform", ctx -> {
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> uniform = new ArrayList<>();
            for (ShaderPrograms.Variant variant : ShaderPrograms.Variant.values()) {
                ShaderInstance program = variant.needsCompute() && !compute ? null : ShaderPrograms.get(PLAIN, variant);
                if (program == null) {
                    continue;
                }
                // alone, the data is an array the fragment stage reads, so the linker keeps it
                boolean read = variant.instanced() || GL20.glGetUniformLocation(program.getId(), "CustomData") >= 0;
                if (GL20.glGetUniformLocation(program.getId(), BuiltinShaders.EMISSION_COLOR) >= 0 || !read) {
                    uniform.add(variant.name());
                }
            }
            ctx.log("still a uniform in " + uniform);
            return uniform.isEmpty();
        });

        s.step("author the spheres, each with its own defaults", ctx -> {
            String mesh = ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "CpdSphere", IrisPbrScenario.uvSphere("CpdSphere", 0.85f, 32, 20));
            String painted = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "CpdPainted",
                    MaterialData.defaultMaterial("CpdPainted").withShader(PAINTED));
            String late = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "CpdPaintedLate",
                    MaterialData.defaultMaterial("CpdPaintedLate").withShader(PAINTED_LATE));
            String blended = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "CpdPaintedBlended",
                    MaterialData.defaultMaterial("CpdPaintedBlended")
                            .withShader(PAINTED)
                            .withBlend(BlendMode.TRANSLUCENT));
            ESObject kept = new ESObject("CustomPrimitiveDataKept");
            sphere(kept, RED, -3f, 0.9f, mesh, painted, true, new Vector4f(1f, 0f, 0f, 1f), null);
            sphere(kept, "Green", -1.5f, 0.9f, mesh, painted, true, new Vector4f(0f, 1f, 0f, 1f), null);
            sphere(kept, "Blue", 0f, 0.9f, mesh, painted, true, new Vector4f(0f, 0f, 1f, 1f), null);
            sphere(
                    kept,
                    LIFTED,
                    1.5f,
                    0.9f,
                    mesh,
                    painted,
                    true,
                    new Vector4f(1f, 1f, 0f, 1f),
                    new Vector3f(0f, 1.6f, 0f));
            sphere(kept, "Unset", 3f, 0.9f, mesh, painted, true, null, null);
            ctx.put(PREFAB_KEPT, EsFixtures.writePrefab("CustomPrimitiveDataKept", kept));
            ESObject root = new ESObject("CustomPrimitiveDataProps");
            sphere(root, "Alone", -3f, 2.9f, mesh, painted, false, new Vector4f(1f, 0f, 1f, 1f), null);
            // the late pass's: three floats of colour
            sphere(root, "LateCyan", -1f, 2.9f, mesh, late, true, new Vector4f(0f, 1f, 1f, 0f), null);
            sphere(root, "LateOrange", 3.5f, 2.9f, mesh, late, true, new Vector4f(1f, 0.5f, 0f, 0f), null);
            // blended and alone: it waits for the batches to be drawn first, and is drawn with a copy of its data
            sphere(root, "Blended", -5f, 2.9f, mesh, blended, false, new Vector4f(0.5f, 0.25f, 0f, 1f), null);
            String plain = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "CpdPlain",
                    MaterialData.defaultMaterial("CpdPlain")
                            .withShader(PLAIN.id())
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 0f, 0f, 1f)));
            plainSphere(root, "PlainNavy", -5f, 0.9f, mesh, plain, true, new Vector4f(0f, 0.25f, 0.5f, 1f));
            plainSphere(root, "PlainMaroon", 5f, 0.9f, mesh, plain, true, new Vector4f(0.5f, 0f, 0.25f, 1f));
            plainSphere(root, "PlainAlone", 5f, 4.9f, mesh, plain, false, new Vector4f(0.25f, 0.5f, 0f, 1f));
            String skinned = ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "CpdSkinnedSphere", skinnedSphere("CpdSkinnedSphere"));
            skinnedSphere(root, "SkinnedPink", 3f, skinned, painted, DeformCacheUsage.DISABLED, 1f, 0f, 0.5f);
            skinnedSphere(root, "SkinnedPurple", 1f, skinned, painted, DeformCacheUsage.DISABLED, 0.5f, 0f, 1f);
            skinnedSphere(root, "DeformedTeal", -1f, skinned, painted, DeformCacheUsage.ENABLED, 0f, 0.5f, 0.5f);
            skinnedSphere(root, "DeformedOlive", -3f, skinned, painted, DeformCacheUsage.ENABLED, 0.5f, 0.5f, 0f);
            ctx.put(PREFAB, EsFixtures.writePrefab("CustomPrimitiveDataProps", root));
        });
        s.check("a material's preview shows its parameters' own values, nothing in it setting any", ctx -> {
            Preview preview =
                    new Preview(MaterialData.defaultMaterial("CpdPreview").withShader(PAINTED));
            try {
                float[] defaults = preview.renderer().getDefaultCustomPrimitiveData();
                ctx.log("the preview's defaults " + Arrays.toString(defaults));
                // the offset's three zeros, then the paint's white
                return Arrays.equals(defaults, new float[] {0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f});
            } finally {
                preview.release();
            }
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at noon in the air: the spheres, the camera before them", sc -> {
                    var player = sc.player();
                    sc.put(SPAWN_FROM, player.position().add(0, 20, 0));
                    sc.put(DAY_TIME, sc.level().getDayTime());
                    command(sc, "time set 6000");
                    spawnBeforeTheCamera(
                            sc,
                            sc.<ResourceLocation>get(PREFAB_KEPT).toString(),
                            sc.<ResourceLocation>get(PREFAB).toString());
                })
                .timeoutMs(20_000)
                .settleMs(1200)
                .waitUntil("the spheres reach the client", ctx -> renderer(ctx, RED) != null)
                .settleMs(600)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .screenshot("custom_primitive_data");

        s.group("each sphere is drawn with its own data", g -> g.check("each its own colour", ctx -> {
                    Map<String, Integer> counts = colours(EsUiTest.screenSnapshot());
                    ctx.log("colours " + counts);
                    return counts.values().stream().allMatch(count -> count > SEEN);
                })
                .check(
                        "the five on one material one draw, the one alone and the blended one their own, the late two"
                                + " one, each pair of skinned ones one, the plain two one and the plain one alone its own",
                        ctx -> {
                            int sections = RenderPaths.lastFrame(RenderPath.RIGID);
                            int skinned = RenderPaths.lastFrame(RenderPath.VERTEX_SKINNED);
                            int deformed = RenderPaths.lastFrame(RenderPath.COMPUTE_DEFORMED);
                            int calls = RenderPaths.drawCallsLastFrame();
                            // how many are drawn from what their tree kept: it keeps them a frame or so at a time
                            int kept = MeshDrawing.keptDrawnLastFrame();
                            ctx.log("sections " + sections + ", skinned " + skinned + ", deformed " + deformed
                                    + ", draw calls " + calls + ", late " + LatePass.drawsLastFrame()
                                    + ", compute " + GlCaps.canDeformOnGpu() + ", kept " + kept);
                            boolean skins = GlCaps.canDeformOnGpu()
                                    ? skinned == 2 && deformed == 2
                                    : skinned == 4 && deformed == 0;
                            return sections == 12 && skins && calls == drawCalls();
                        })
                .check("the lifted one stands higher, moved by its own data in the vertex stage", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int width = ctx.mc().getMainRenderTarget().width;
                    double yellow = middleRow(screen, width, IS_YELLOW);
                    double red = middleRow(screen, width, IS_RED);
                    int height = screen.length / width;
                    ctx.log("middle row of yellow " + yellow + ", of red " + red + ", of " + height);
                    // the screen's rows run down; 1.6 blocks at seven is about a sixth of the height at this FOV
                    return yellow >= 0 && red >= 0 && red - yellow > height * 0.1;
                })
                .check("and nothing fell back to the plain lit shader", ctx -> {
                    ctx.log(RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
                    return RenderPaths.plainFallbacks() == 0;
                }));

        s.timeoutMs(10_000)
                .waitUntil(
                        "the five drawn from what their tree kept, the way a repaint has to reach",
                        ctx -> MeshDrawing.keptDrawnLastFrame() == 5)
                .step("note the blue", ctx -> ctx.put(BLUE_BEFORE, count(EsUiTest.screenSnapshot(), IS_BLUE)))
                .step("a script repaints the red one blue", ctx -> renderer(ctx, RED)
                        .setCustomPrimitiveDataVector4(PAINT_AT, new Vector4f(0f, 0f, 1f, 1f)))
                .settleMs(300)
                .timeoutMs(5_000)
                // a frame with all five drawn from what their tree kept: a renderer is now and then written down again
                .waitUntil("only it changed, and the five are still one draw, from what their tree kept", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int red = count(screen, IS_RED);
                    int blue = count(screen, IS_BLUE);
                    int before = ctx.get(BLUE_BEFORE);
                    int green = count(screen, IS_GREEN);
                    int calls = RenderPaths.drawCallsLastFrame();
                    int kept = MeshDrawing.keptDrawnLastFrame();
                    ctx.log("red " + red + ", blue " + blue + " (was " + before + "), green " + green + ", calls "
                            + calls + ", kept " + kept);
                    return red < 100 && blue > before * 1.6 && green > SEEN && calls == drawCalls() && kept == 5;
                })
                .step("reset it", ctx -> renderer(ctx, RED).resetCustomPrimitiveData())
                .settleMs(300)
                .check("it is red again", ctx -> {
                    int red = count(EsUiTest.screenSnapshot(), IS_RED);
                    ctx.log("red " + red);
                    return red > SEEN;
                });
    }

    /**
     * Unlit: the colour at {@link #PAINT_AT}, a colour, on vertices moved by the vector at {@link #OFFSET_AT}, in
     * object space.
     */
    private static ESShaderGraph paintedGraph() {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase offset =
                flagged(exposed(graph, "Offset", RenderTypeGraphTypes.VEC3, new Vector3f()), OFFSET_AT);
        VariableDeclarationModelBase paint = flagged(exposed(graph, "Paint", TypeHandles.COLOR, 0xFFFFFFFF), PAINT_AT);
        NodeModel position = addNode(graph, PositionNode.class);
        option(position, "space", "object");
        NodeModel moved = addNode(graph, AddNode.class);
        wire(graph, moved, "a", out(position, "out"));
        wire(graph, moved, "b", read(graph, offset));
        wire(
                graph,
                addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                out(moved, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", read(graph, paint));
        return graph;
    }

    /** Three floats of colour at {@link #PAINT_AT}, plus none of the scene: reading it is what sends it late. */
    private static ESShaderGraph paintedLateGraph() {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase paint =
                flagged(exposed(graph, "Paint", RenderTypeGraphTypes.VEC3, new Vector3f(1f, 1f, 1f)), PAINT_AT);
        NodeModel none = addNode(graph, MultiplyNode.class);
        wire(graph, none, "a", out(addNode(graph, SceneColorNode.class), "out"));
        wire(graph, none, "b", read(graph, exposed(graph, "SceneShare", TypeHandles.FLOAT, 0f)));
        NodeModel sum = addNode(graph, AddNode.class);
        wire(graph, sum, "a", read(graph, paint));
        wire(graph, sum, "b", out(none, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(sum, "out"));
        return graph;
    }

    private static VariableDeclarationModelBase flagged(VariableDeclarationModelBase variable, int index) {
        ESShaderVariable shaderVariable = (ESShaderVariable) variable;
        shaderVariable.setCustomPrimitiveData(true);
        shaderVariable.setPrimitiveDataIndex(index);
        return variable;
    }

    /** A sphere whose renderer's saved defaults hold its colour and how far it is moved; null for none set. */
    private static MeshRendererComponent sphere(
            ESObject root,
            String name,
            float x,
            float y,
            String mesh,
            String material,
            boolean batched,
            @Nullable Vector4f paint,
            @Nullable Vector3f offset) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setGpuInstancing(batched);
        if (offset != null) {
            renderer.setDefaultCustomPrimitiveDataVector3(OFFSET_AT, offset);
        }
        if (paint != null) {
            renderer.setDefaultCustomPrimitiveDataVector4(PAINT_AT, paint);
        }
        root.addChild(child);
        return renderer;
    }

    /** A sphere on the plain shader, its glow in its renderer's defaults. */
    private static void plainSphere(
            ESObject root,
            String name,
            float x,
            float y,
            String mesh,
            String material,
            boolean batched,
            Vector4f glow) {
        sphere(root, name, x, y, mesh, material, batched, null, null)
                .setDefaultCustomPrimitiveDataVector4(GLOW_AT, glow);
    }

    /**
     * The sphere skinned to one joint at the origin, every vertex wholly its: drawn where that joint's object is, through
     * a palette of one bone.
     */
    private static Mesh skinnedSphere(String name) {
        SubMesh rigid = IrisPbrScenario.uvSphere(name, 0.85f, 32, 20).submesh(0);
        int vertices = rigid.positions().length / 3;
        float[] weights = new float[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            weights[v * 4] = 1f;
        }
        SubMesh skinned = new SubMesh(
                0,
                rigid.positions(),
                rigid.normals(),
                rigid.uv0(),
                null,
                new byte[vertices * 4],
                weights,
                rigid.indices());
        return new Mesh(name, new String[] {BONE}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {skinned});
    }

    /** A skinned sphere in the top row, its joint a child of its object, its colour in its renderer's defaults. */
    private static void skinnedSphere(
            ESObject root,
            String name,
            float x,
            String mesh,
            String material,
            DeformCacheUsage usage,
            float r,
            float g,
            float b) {
        ESObject body = new ESObject(name);
        body.transform().localPosition(x, 4.9f, 0f);
        ESObject bone = new ESObject(BONE);
        body.addChild(bone);
        SkinnedMeshRendererComponent renderer = body.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setDeformCacheUsage(usage);
        renderer.setBones(new ESObject[] {bone});
        renderer.setDefaultCustomPrimitiveDataVector4(PAINT_AT, new Vector4f(r, g, b, 1f));
        root.addChild(body);
    }

    /**
     * The batch on the painted material, the sphere alone, the blended one, the late two, the vertex-skinned pair, the
     * pair the compute stage deformed, which without one are skinned in the vertex shader with the others, and the
     * plain shader's batch and its one alone.
     */
    private static int drawCalls() {
        return GlCaps.canDeformOnGpu() ? 8 : 7;
    }

    /** A material's editor, built and taken down without a window around it. */
    private static final class Preview extends MaterialEditorView {

        Preview(MaterialData material) {
            super(MaterialDocument.of(material), false, edited -> false, () -> {});
        }

        void release() {
            closeImmediately();
        }
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }

    /**
     * Spawns the prefabs at one place, from where the scenario lifted the player to, none of them falling, facing south,
     * the camera seven blocks before them.
     */
    private static void spawnBeforeTheCamera(ServerContext sc, String... prefabs) {
        var player = sc.player();
        Vec3 from = sc.get(SPAWN_FROM);
        player.connection.teleport(from.x, from.y, from.z, 0f, 0f);
        for (String prefab : prefabs) {
            command(sc, "es spawn " + prefab);
        }
        StudioEntity spawned = null;
        int count = 0;
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity studio && studio.distanceToSqr(player) < 16 * 16) {
                // /es gravity takes the nearest only, and these are all as near
                studio.setNoGravity(true);
                count++;
                if (spawned == null || studio.distanceToSqr(player) < spawned.distanceToSqr(player)) {
                    spawned = studio;
                }
            }
        }
        if (spawned == null || count != prefabs.length) {
            throw new IllegalStateException("/es spawn of " + String.join(", ", prefabs) + " spawned " + count);
        }
        Vec3 at = spawned.position();
        // a spectator's eye is 1.62 over its feet
        player.connection.teleport(at.x, at.y + 1.9 - 1.62, at.z - 7.0, 0f, 0f);
    }

    /** This client's renderer on the object of that name, or null while the spheres have not arrived. */
    @Nullable
    private static MeshRendererBase renderer(TestContext ctx, String object) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            PrefabInstance tree = entity == ctx.mc().player ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
            MeshRendererBase found = tree == null
                    ? null
                    : tree.root()
                            .getComponentInChildren(
                                    MeshRendererBase.class,
                                    renderer -> object.equals(renderer.owner().name()));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Map<String, Integer> colours(int[] screen) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("red", count(screen, IS_RED));
        counts.put("green", count(screen, IS_GREEN));
        counts.put("blue", count(screen, IS_BLUE));
        counts.put("yellow (lifted)", count(screen, IS_YELLOW));
        counts.put("black (unset)", count(screen, IS_BLACK));
        counts.put("magenta (alone)", count(screen, IS_MAGENTA));
        counts.put("cyan (late)", count(screen, IS_CYAN));
        counts.put("orange (late)", count(screen, IS_ORANGE));
        counts.put("brown (blended)", count(screen, IS_BROWN));
        counts.put("pink (skinned)", count(screen, IS_PINK));
        counts.put("purple (skinned)", count(screen, IS_PURPLE));
        counts.put("teal (deformed)", count(screen, IS_TEAL));
        counts.put("olive (deformed)", count(screen, IS_OLIVE));
        counts.put("navy (plain)", count(screen, IS_NAVY));
        counts.put("maroon (plain)", count(screen, IS_MAROON));
        counts.put("leaf (plain, alone)", count(screen, IS_LEAF));
        return counts;
    }

    /** The mean row of the pixels that match, the screen's top row 0; -1 for none. */
    private static double middleRow(int[] screen, int width, IntPredicate match) {
        long rows = 0;
        int matched = 0;
        for (int i = 0; i < screen.length; i++) {
            if (match.test(screen[i])) {
                rows += i / width;
                matched++;
            }
        }
        return matched == 0 ? -1 : (double) rows / matched;
    }

    // ---- pixels, as NativeImage packs them: ABGR

    private static boolean near(int abgr, int r, int g, int b) {
        return Math.abs((abgr & 0xFF) - r) <= 12
                && Math.abs(((abgr >> 8) & 0xFF) - g) <= 12
                && Math.abs(((abgr >> 16) & 0xFF) - b) <= 12;
    }

    private static int count(int[] screen, IntPredicate match) {
        int count = 0;
        for (int abgr : screen) {
            if (match.test(abgr)) {
                count++;
            }
        }
        return count;
    }
}
