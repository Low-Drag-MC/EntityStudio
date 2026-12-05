package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.checkerboard;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.lighting.MixLightNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.OneMinusNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneDepthNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.LightMapTextureNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.OverlayTextureNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VaryingCustomVec4Block;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * <b>A material on a shader graph, drawn without a shader pack</b> (design doc 77 §4): every way our meshes are drawn
 * runs the graph's program, and what the graph reads and what a script sets reach the screen.
 *
 * <ul>
 *   <li><b>Every vertex variant links</b>, for every graph here and for the built-in shaders, all on the one vertex
 *       stage ({@code es_vertex.glsl}).</li>
 *   <li><b>Each kind of body draws the graph</b>: two rigid spheres batched into one draw, one drawn alone, a skinned
 *       character on the vertex shader and on the compute pass. The checker's colours are on the screen and no pass
 *       fell back to the plain lit shader. A graph's colour is not lit, so its pixels are its colours exactly.</li>
 *   <li><b>A graph lights itself, or does not</b>: by the level's light (Vertex Color's block mode) it darkens at
 *       midnight and a block's light brings it back; glowing (its colour mode) it stays as it is.</li>
 *   <li><b>A graph registered in code</b> is a shader, named as the editor's picker names it too.</li>
 *   <li><b>A script's parameter values reach a graph</b>: a scalar and a colour, each against the frame before. Set
 *       from the client's ticks, every frame draws the value between its ticks; with the renderer's smoothing off,
 *       what its tick set. An object moved from the client's ticks is drawn between them too, on the screen.</li>
 *   <li><b>A glint lands on a graph's pass</b>. It tests depth EQUAL, so it lands only where the graph put its vertices
 *       exactly where the glint's program does: the same frame with and without it, the glint held still.</li>
 *   <li><b>A graph reading the scene reads what is behind it</b>: one minus the scene's colour, over a wall striped in
 *       two colours, against the same frame without it. Black (nothing copied) or a stretched copy both miss.</li>
 *   <li><b>A graph reading the scene's depth reads the wall's</b>: its distance in blocks, as grey, against the distance
 *       from the camera to the wall.</li>
 *   <li><b>And it shows through stained glass in front of it</b>: it does not blend, so it is drawn before the
 *       translucent terrain, which is laid over it; drawn after, the glass's depth would hide it. So does such a pass
 *       as an overlay on a body drawn with its entity, a translucent overlay over it, and the sphere under
 *       Fabulous!.</li>
 *   <li><b>A graph needing more textures than a draw binds</b> builds no program and says why.</li>
 *   <li><b>The render caches let go</b> (a model imported again): the graphs draw again with the programs they had.</li>
 *   <li><b>A graph registered again</b> under the same id is what its materials draw from then on.</li>
 *   <li><b>And so on a vanilla body</b>: the same props worn by an armor stand, which vanilla's hooks draw one at a time
 *       and without saying which pass they are in.</li>
 *   <li><b>And in the editor's viewport</b>, drawn after the level into a rectangle of the screen: the sphere reading
 *       the scene reads the viewport's.</li>
 * </ul>
 */
@LDLRegisterClient(
        name = "es_shader_graph",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ShaderGraphScenario implements UIScenario {

    private static final String CHECKER = "es_uitest:checker";
    private static final String TINTED = "es_uitest:tinted";
    private static final String SEE_THROUGH = "es_uitest:see_through";
    private static final String DEPTH = "es_uitest:depth";
    private static final String LIGHTMAPPED = "es_uitest:lightmapped";
    private static final String GLOWING = "es_uitest:glowing";
    private static final String VANILLA_NODES = "es_uitest:vanilla_nodes";
    private static final List<String> GRAPHS =
            List.of(CHECKER, TINTED, SEE_THROUGH, DEPTH, LIGHTMAPPED, GLOWING, VANILLA_NODES);
    private static final String MANY_TEXTURES = "es_uitest:many_textures";

    private static final String ACCENT = "Accent";
    private static final String BRIGHTNESS = "Brightness";
    private static final String GLOW = "Glow";
    /** The depth graph's grey is the scene's depth over this many blocks. */
    private static final float DEPTH_RANGE = 32f;

    private static final String CHECKER_A = "CheckerA";
    private static final String CHECKER_B = "CheckerB";
    private static final String TINTED_SPHERE = "Tinted";
    private static final String SEE_THROUGH_SPHERE = "SeeThrough";
    private static final String DEPTH_SPHERE = "Depth";
    private static final String LIGHTMAPPED_SPHERE = "Lightmapped";
    private static final String GLOWING_SPHERE = "Glowing";

    /** What {@link #write} put in the library, each a way to take it back out. */
    static final String WRITTEN = "es.shader_graph.written";

    private static final String PREFAB = "es.shader_graph.prefab";
    private static final String CHECKER_MATERIAL = "es.shader_graph.checker_material";
    private static final String SEE_THROUGH_MATERIAL = "es.shader_graph.see_through_material";
    private static final String VEIL_MATERIAL = "es.shader_graph.veil_material";
    private static final String GRAPHICS = "es.shader_graph.graphics";
    private static final String SPHERE_MESH = "es.shader_graph.sphere_mesh";
    private static final String IN_EDITOR = "es.shader_graph.in_editor";
    private static final String ORIGIN = "es.shader_graph.origin";
    private static final String SPAWN_FROM = "es.shader_graph.spawn_from";
    private static final String SUBJECT_AT = "es.shader_graph.subject_at";
    private static final String DAY_TIME = "es.shader_graph.day_time";
    private static final String STAND_TAG = "es_uitest_shader_graph";
    private static final String GLINT_SPEED = "es.shader_graph.glint_speed";
    private static final String WITHOUT = "es.shader_graph.without";
    private static final String WITH = "es.shader_graph.with";
    private static final String AGAIN = "es.shader_graph.again";
    private static final String PROGRAM = "es.shader_graph.program";
    private static final String AT_NOON = "es.shader_graph.at_noon";
    private static final String AT_NIGHT = "es.shader_graph.at_night";
    private static final String LIGHT_BLOCKS = "es.shader_graph.light_blocks";
    private static final String RAMP = "es.shader_graph.ramp";
    private static final String UNSMOOTHED = "es.shader_graph.unsmoothed";
    private static final String GLIDE = "es.shader_graph.glide";

    private static final int WALL_HALF_WIDTH = 8;
    private static final int WALL_DEPTH = 3;

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

    private static final IntPredicate MAGENTA = abgr -> near(abgr, 255, 26, 217);
    private static final IntPredicate CYAN = abgr -> near(abgr, 0, 242, 255);
    private static final IntPredicate RED = abgr -> near(abgr, 255, 0, 0);
    private static final IntPredicate GREEN = abgr -> near(abgr, 0, 255, 0);
    private static final IntPredicate HALF_RED = abgr -> near(abgr, 128, 0, 0);
    private static final IntPredicate HALF_BLUE = abgr -> near(abgr, 0, 0, 128);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("give the pool back its own rule, the glint its speed and the graphics their mode", ctx -> {
            DeformPolicy.forceDeform(null);
            Double speed = ctx.get(GLINT_SPEED);
            if (speed != null) {
                ctx.mc().options.glintSpeed().set(speed);
            }
            GraphicsStatus graphics = ctx.get(GRAPHICS);
            if (graphics != null && ctx.mc().options.graphicsMode().get() != graphics) {
                ctx.mc().options.graphicsMode().set(graphics);
                ctx.mc().levelRenderer.allChanged();
            }
        });
        s.teardown("unregister the graphs", ctx -> {
            GRAPHS.forEach(ShaderGraphs::unregister);
            ShaderGraphs.unregister(MANY_TEXTURES);
        });
        takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("take the walls and the stand down, and give the day its time back", sc -> {
            BlockPos origin = sc.get(ORIGIN);
            if (origin != null) {
                wall(sc.level(), origin, true);
                glass(sc.level(), origin, true);
            }
            removeStands(sc);
            lightBlocks(sc, false);
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });

        registerAndLink(s);
        props(s);
        vanillaHost(s);
        characters(s);
        EsUiTest.clearSubjects(s);
        editorViewport(s);
    }

    /**
     * In the editor's viewport, drawn after the level into a rectangle of the screen: the sphere reading the scene reads
     * the viewport, a checker behind it, against the same viewport without it.
     */
    private static void editorViewport(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.settleMs(600)
                .step("a checker before the viewport's camera, and before it the sphere reading the scene", ctx -> {
                    var camera =
                            EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
                    ctx.require("the viewport has a camera", camera != null);
                    Vector3f at = new Vector3f(camera.getLookAt());
                    Vector3f away = new Vector3f(at).sub(camera.getEyePos()).normalize();
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject backdrop = new ESObject("Backdrop");
                    backdrop.transform()
                            .localPosition(new Vector3f(away).mul(3f).add(at));
                    backdrop.transform().localScale(3f, 3f, 3f);
                    MeshRendererComponent behind = backdrop.addComponent(new MeshRendererComponent());
                    behind.setMeshName(ctx.get(SPHERE_MESH));
                    behind.setMaterials(new String[] {ctx.get(CHECKER_MATERIAL)});
                    root.addChild(backdrop);
                    ESObject reader = new ESObject(SEE_THROUGH_SPHERE);
                    reader.transform().localPosition(at);
                    MeshRendererComponent front = reader.addComponent(new MeshRendererComponent());
                    front.setMeshName(ctx.get(SPHERE_MESH));
                    front.setMaterials(new String[] {ctx.get(SEE_THROUGH_MATERIAL)});
                    reader.setVisible(false);
                    root.addChild(reader);
                    ctx.put(IN_EDITOR, reader);
                });
        s.settleMs(800)
                .step(
                        "photograph the viewport without it",
                        ctx -> ctx.put(WITHOUT, EsUiTest.pixelSnapshot(EsUiTest.prefab(ctx).sceneView)))
                .step("show it", ctx -> ctx.<ESObject>get(IN_EDITOR).setVisible(true))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(WITH, EsUiTest.pixelSnapshot(EsUiTest.prefab(ctx).sceneView)))
                .screenshot("shader_graph_see_through_in_the_editor")
                .check("where it is, the viewport is one minus what was behind it, not one minus black", ctx -> {
                    int[] without = ctx.get(WITHOUT);
                    int[] with = ctx.get(WITH);
                    int changed = 0;
                    int inverted = 0;
                    for (int i = 0; i < Math.min(with.length, without.length); i++) {
                        if (distance(with[i], without[i]) <= 24) {
                            continue;
                        }
                        changed++;
                        if (inverse(with[i], without[i]) <= 10) {
                            inverted++;
                        }
                    }
                    ctx.log("viewport " + without.length + " px; changed " + changed + ", of them one minus the scene "
                            + inverted);
                    return changed > SEEN / 5 && inverted > changed * 0.9;
                });
    }

    static void takeBackWhatWasWritten(ScenarioBuilder s) {
        s.teardown("take the meshes and materials back out of the library", ctx -> {
            List<Runnable> written = ctx.get(WRITTEN);
            if (written != null) {
                written.forEach(Runnable::run);
            }
        });
    }

    private static void registerAndLink(ScenarioBuilder s) {
        s.step(
                "register graphs in code: a checker, a tinted colour, one minus what is behind, its depth, a yellow"
                        + " by the level's light and glowing, and one reading vanilla's lights, lightmap and overlay",
                ctx -> {
                    ctx.put(WRITTEN, new ArrayList<Runnable>());
                    ShaderGraphs.register(CHECKER, checkerboard());
                    ShaderGraphs.register(TINTED, tintedGraph());
                    ShaderGraphs.register(SEE_THROUGH, seeThroughGraph());
                    ShaderGraphs.register(DEPTH, depthGraph());
                    ShaderGraphs.register(LIGHTMAPPED, yellowGraph(VertexColorNode.MODE_BLOCK));
                    ShaderGraphs.register(GLOWING, yellowGraph(VertexColorNode.MODE_COLOR));
                    ShaderGraphs.register(VANILLA_NODES, vanillaNodesGraph());
                });
        s.check("a graph registered in code is a shader, by its id and by the picker's spelling of it", ctx -> {
            ShaderDescription byId = Shaders.byId(TINTED);
            ShaderDescription picked = Shaders.byId(RegistryRefs.pickerRef(TINTED));
            ctx.log("by id " + (byId == null ? null : byId.params()) + ", picked "
                    + (picked == null ? null : picked.id()));
            return byId != null
                    && byId.param(ACCENT) != null
                    && byId.param(BRIGHTNESS) != null
                    && picked != null
                    && picked.id().equals(byId.id());
        });
        s.check("every vertex variant links, for the graphs and the built-in shaders alike", ctx -> {
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> failed = new ArrayList<>();
            List<String> shaders = new ArrayList<>(GRAPHS);
            shaders.addAll(List.of(BuiltinShaders.LIT_ID, BuiltinShaders.UNLIT_ID, BuiltinShaders.GLINT_ID));
            for (String id : shaders) {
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
            ctx.log("GL: " + GlCaps.description() + ", compute " + compute + "; failed " + failed);
            return failed.isEmpty();
        });
        s.check("a graph needing more texture units than a draw has builds no program, and says why", ctx -> {
            ShaderGraphs.register(MANY_TEXTURES, manyTexturesGraph());
            ShaderDescription shader = Shaders.byId(MANY_TEXTURES);
            ShaderInstance program = shader == null ? null : ShaderPrograms.get(shader, ShaderPrograms.Variant.RIGID);
            Component error = ShaderGraphs.errorOf(MANY_TEXTURES);
            ctx.log("program " + program + ", error " + (error == null ? null : error.getString()));
            return shader != null
                    && program == null
                    && error != null
                    && error.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals("es.shader_graph.error.samplers");
        });
    }

    /**
     * Spheres: two checkers batched, a tinted one drawn alone, one reading the scene and, above them, one reading its
     * depth, before a striped wall.
     */
    private static void props(ScenarioBuilder s) {
        s.step("author the props", ctx -> {
            String mesh =
                    write(ctx, MeshResource.INSTANCE, "SgSphere", IrisPbrScenario.uvSphere("SgSphere", 0.85f, 32, 20));
            String checker = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgChecker",
                    MaterialData.defaultMaterial("SgChecker").withShader(CHECKER));
            // as the editor's picker stores a registered graph
            String tinted = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgTinted",
                    MaterialData.defaultMaterial("SgTinted").withShader(RegistryRefs.pickerRef(TINTED)));
            String seeThrough = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgSeeThrough",
                    MaterialData.defaultMaterial("SgSeeThrough").withShader(SEE_THROUGH));
            String depth = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgDepth",
                    MaterialData.defaultMaterial("SgDepth").withShader(DEPTH));
            // laid over a pass that reads the scene: blends, reads nothing
            String veil = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgVeil",
                    MaterialData.defaultMaterial("SgVeil")
                            .withShader(BuiltinShaders.UNLIT_ID)
                            .withBlend(BlendMode.TRANSLUCENT)
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 0f, 0f, 0.6f)));
            String lightmapped = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgLightmapped",
                    MaterialData.defaultMaterial("SgLightmapped").withShader(LIGHTMAPPED));
            String glowing = write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SgGlowing",
                    MaterialData.defaultMaterial("SgGlowing").withShader(GLOWING));
            ctx.put(CHECKER_MATERIAL, checker);
            ctx.put(SPHERE_MESH, mesh);
            ctx.put(SEE_THROUGH_MATERIAL, seeThrough);
            ctx.put(VEIL_MATERIAL, veil);
            ESObject root = new ESObject("ShaderGraphProps");
            sphere(root, CHECKER_A, -3f, 0.9f, mesh, checker, true);
            sphere(root, CHECKER_B, -1f, 0.9f, mesh, checker, true);
            sphere(root, TINTED_SPHERE, 1f, 0.9f, mesh, tinted, false);
            sphere(root, SEE_THROUGH_SPHERE, 3f, 0.9f, mesh, seeThrough, true);
            sphere(root, DEPTH_SPHERE, 0f, 2.8f, mesh, depth, true);
            // the camera faces south: +x is the left of the screen
            sphere(root, LIGHTMAPPED_SPHERE, 2f, 2.8f, mesh, lightmapped, true);
            sphere(root, GLOWING_SPHERE, -2f, 2.8f, mesh, glowing, true);
            ctx.put(PREFAB, EsFixtures.writePrefab("ShaderGraphProps", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at noon in the air: the props, a striped wall behind them, the camera before them", sc -> {
                    var player = sc.player();
                    sc.put(SPAWN_FROM, player.position().add(0, 20, 0));
                    sc.put(DAY_TIME, sc.level().getDayTime());
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set 6000");
                    spawnBeforeTheWall(sc, sc.<ResourceLocation>get(PREFAB).toString());
                })
                .timeoutMs(20_000)
                .settleMs(1200)
                .waitUntil("the props reach the client", ctx -> renderer(ctx, SEE_THROUGH_SPHERE) != null)
                .settleMs(600)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .screenshot("shader_graph_props");

        s.group("a rigid body draws the graph, batched and alone", g -> g.check("the checker's two colours", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int magenta = count(screen, MAGENTA);
                    int cyan = count(screen, CYAN);
                    ctx.log("magenta " + magenta + ", cyan " + cyan);
                    return magenta > SEEN && cyan > SEEN;
                })
                .check("the two checkers shared a draw", ctx -> {
                    // seven spheres; the two checkers one draw, every other one its own
                    int sections = RenderPaths.lastFrame(RenderPath.RIGID);
                    int calls = RenderPaths.drawCallsLastFrame();
                    ctx.log("sections " + sections + ", draw calls " + calls);
                    return sections == 7 && calls == 6;
                })
                .check("the graph registered in code, named as the picker names it, alone", ctx -> {
                    int red = count(EsUiTest.screenSnapshot(), RED);
                    ctx.log("red " + red);
                    return red > SEEN;
                })
                .check("the two reading the scene went to the late pass", ctx -> LatePass.drawsLastFrame() == 2)
                .check("and nothing fell back to the plain lit shader", ctx -> {
                    ctx.log(RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
                    return RenderPaths.plainFallbacks() == 0 && RenderPaths.total(RenderPath.RIGID) > 0;
                }));

        lightmap(s);
        seeThrough(s, "shader_graph_see_through");
        s.check("the one reading the depth reads the wall's", ShaderGraphScenario::readsTheWallsDepth);
        throughGlass(s);

        s.settleMs(400)
                .step("a script halves the tinted sphere's brightness", ctx -> renderer(ctx, TINTED_SPHERE)
                        .setScalarParameterValueOnMaterials(BRIGHTNESS, 0.5f))
                .check("the scalar reached the graph", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int half = count(screen, HALF_RED);
                    int full = count(screen, RED);
                    ctx.log("half red " + half + ", red " + full);
                    return half > SEEN && full < 100;
                })
                .settleMs(400)
                .step("and turns its colour blue", ctx -> renderer(ctx, TINTED_SPHERE)
                        .setColorParameterValueOnMaterials(ACCENT, new Vector4f(0f, 0f, 1f, 1f)))
                .check("the colour reached the graph, the scalar still on it", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int blue = count(screen, HALF_BLUE);
                    int red = count(screen, HALF_RED);
                    ctx.log("half blue " + blue + ", half red " + red);
                    return blue > SEEN && red < 100;
                });
        betweenTicks(s);
        withoutSmoothing(s);
        objectBetweenTicks(s);

        // The glint scrolls with the wall clock; speed 0 holds its streak still, so the A/B reads the same every run.
        // A settle runs after the step it is handed to.
        s.settleMs(200)
                .step("hold the glint still", ctx -> {
                    ctx.put(GLINT_SPEED, ctx.mc().options.glintSpeed().get());
                    ctx.mc().options.glintSpeed().set(0.0);
                })
                .step("photograph the checkers without a glint", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()))
                .settleMs(600)
                .step("a glint over both checkers", ctx -> {
                    for (String name : List.of(CHECKER_A, CHECKER_B)) {
                        renderer(ctx, name).setOverlayMaterial(RuntimeMaterials.ENCHANT_GLINT, false, 0);
                    }
                })
                .settleMs(200)
                .step("photograph them with it", ctx -> ctx.put(WITH, EsUiTest.screenSnapshot()))
                .step(
                        "and again: how much a still scene moves on its own",
                        ctx -> ctx.put(AGAIN, EsUiTest.screenSnapshot()))
                .screenshot("shader_graph_glint")
                // the light the glint adds to the checker's pixels; one failing the depth test adds none
                .check("the glint landed on the graph's pass", ctx -> {
                    int[] without = ctx.get(WITHOUT);
                    double[] glint = added(ctx.get(WITH), without);
                    double[] still = added(ctx.get(AGAIN), ctx.get(WITH));
                    ctx.log("checker pixels " + (int) glint[0] + "; light added: mean " + glint[1] + ", share "
                            + glint[2] + "; a frame later, share " + still[2]);
                    return glint[0] > SEEN && glint[1] > 1.0 && glint[2] > 0.2 && still[2] < 0.01;
                });

        s.settleMs(800)
                .step("every render cache let go, as a model imported again lets go", ctx -> {
                    ctx.put(PROGRAM, ShaderPrograms.get(Shaders.byId(CHECKER), ShaderPrograms.Variant.RIGID_INSTANCED));
                    ESRenderCaches.releaseAll();
                    RenderPaths.resetTotals();
                })
                .check("the graphs draw again, with the programs they had", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int checker = count(screen, MAGENTA) + count(screen, CYAN);
                    ShaderInstance now =
                            ShaderPrograms.get(Shaders.byId(CHECKER), ShaderPrograms.Variant.RIGID_INSTANCED);
                    ctx.log("checker " + checker + ", late " + LatePass.drawsLastFrame() + ", the same program "
                            + (now == ctx.get(PROGRAM)) + "; plain " + RenderPaths.plainFallbacks());
                    return checker > SEEN
                            && LatePass.drawsLastFrame() == 2
                            && RenderPaths.plainFallbacks() == 0
                            && now != null
                            && now == ctx.get(PROGRAM);
                });

        s.settleMs(800)
                .step("the tinted graph taken away and registered again, as a plain green one", ctx -> {
                    ShaderGraphs.unregister(TINTED);
                    ShaderGraphs.register(TINTED, greenGraph());
                })
                .check("its sphere draws the new graph, which declares what it declares", ctx -> {
                    ShaderDescription now = Shaders.byId(TINTED);
                    int[] screen = EsUiTest.screenSnapshot();
                    int green = count(screen, GREEN);
                    int blue = count(screen, HALF_BLUE);
                    ctx.log("params " + (now == null ? null : now.params()) + "; green " + green + ", half blue "
                            + blue);
                    return now != null
                            && now.param(GLOW) != null
                            && now.param(ACCENT) == null
                            && green > SEEN
                            && blue < 100;
                });
    }

    /**
     * The tinted sphere's brightness set from the client's own ticks, as an Event Tick sets it: up and back down a step
     * a tick, then three values each set in one tick alone. Every frame is drawn, in its material and on the screen,
     * between what the tick it is in and the tick before it set, by how far into the tick it is; a value set alone shows
     * at once, from a tick or from a frame.
     */
    private static void betweenTicks(ScenarioBuilder s) {
        s.teardown("stop setting the sphere's brightness", ctx -> {
            Ramp ramp = ctx.get(RAMP);
            if (ramp != null) {
                NeoForge.EVENT_BUS.unregister(ramp);
            }
        });
        s.step("set the tinted sphere's brightness tick by tick", ctx -> {
                    MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
                    ctx.require("the props are on this side", renderer != null);
                    Ramp ramp = ctx.put(
                            RAMP,
                            new Ramp(
                                    value -> renderer.setScalarParameterValueOnMaterials(BRIGHTNESS, value),
                                    0.5f,
                                    true));
                    for (int i = 0; i <= 20; i++) {
                        ramp.queued.add(0.1f + 0.04f * i);
                    }
                    for (int i = 1; i <= 20; i++) {
                        ramp.queued.add(0.9f - 0.04f * i);
                    }
                    for (float once : new float[] {0.3f, 0.6f, 0.2f}) {
                        ramp.queued.add(Float.NaN);
                        ramp.queued.add(Float.NaN);
                        ramp.queued.add(once);
                    }
                    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientTickEvent.Post.class, ramp);
                })
                .timeoutMs(20_000)
                .waitUntil("every frame drawn until it stops", ctx -> {
                    Ramp ramp = ctx.get(RAMP);
                    recordBrightness(ctx, ramp);
                    return ramp.done();
                })
                .check("set inside the client's ticks, every one", ctx -> {
                    Ramp ramp = ctx.get(RAMP);
                    ctx.log("set " + ramp.setAt.size() + ", outside a tick " + ramp.outsideTick);
                    return !ramp.outsideTick && ramp.setAt.size() == 44;
                })
                .check("every frame drew, in its material and on the screen, what it is between its ticks", ctx -> {
                    Ramp ramp = ctx.get(RAMP);
                    double worstValue = 0;
                    double worstPixel = 0;
                    int measured = 0;
                    int between = 0;
                    int alone = 0;
                    for (double[] frame : ramp.frames) {
                        long tick = (long) frame[0];
                        float along = (float) frame[1];
                        float expected = ramp.expected(tick, along);
                        worstValue = Math.max(worstValue, Math.abs(frame[2] - expected));
                        if (frame[3] >= 0) {
                            measured++;
                            worstPixel = Math.max(worstPixel, Math.abs(frame[3] - expected * 255.0));
                        }
                        Float now = ramp.setAt.get(tick);
                        Float before = ramp.setAt.get(tick - 1);
                        if (now != null && before != null) {
                            if (Math.min(Math.abs(expected - now), Math.abs(expected - before)) >= 4f / 255f) {
                                between++;
                            }
                        } else if (now != null && tick > ramp.rampEnd) {
                            alone++;
                        }
                    }
                    ctx.log("frames " + ramp.frames.size() + " over " + (ramp.lastTick - ramp.firstTick + 1)
                            + " ticks, measured on screen " + measured + "; between two ticks' values " + between
                            + ", in a tick that set one alone " + alone + "; worst off: value " + worstValue
                            + ", pixel " + worstPixel);
                    return worstValue <= 1e-5
                            && measured >= ramp.frames.size() * 9 / 10
                            && worstPixel <= 3
                            && between >= 5
                            && alone >= 1;
                })
                .step("set during a frame", ctx -> renderer(ctx, TINTED_SPHERE)
                        .setScalarParameterValueOnMaterials(BRIGHTNESS, 0.7f))
                .check("the next frame draws it", ctx -> {
                    MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
                    float drawn = renderer.materialForSlot(0) instanceof MaterialData material
                            ? renderer.withParameterValues(material)
                                    .param(BRIGHTNESS)
                                    .asFloat()
                            : -1f;
                    int blue = pureBlue(EsUiTest.screenSnapshot());
                    ctx.log("value " + drawn + ", blue " + blue);
                    return drawn == 0.7f && Math.abs(blue - 0.7 * 255) <= 3;
                })
                .step("stop, and give it back its half brightness", ctx -> {
                    NeoForge.EVENT_BUS.unregister(ctx.<Ramp>get(RAMP));
                    renderer(ctx, TINTED_SPHERE).setScalarParameterValueOnMaterials(BRIGHTNESS, 0.5f);
                });
    }

    /** One frame of a brightness ramp: its tick, how far into it, the value its material draws, the blue on screen. */
    private static void recordBrightness(TestContext ctx, Ramp ramp) {
        MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
        if (renderer != null && renderer.materialForSlot(0) instanceof MaterialData material) {
            ramp.frames.add(new double[] {
                FrameTime.ticks(),
                FrameTime.partialTicks(),
                renderer.withParameterValues(material).param(BRIGHTNESS).asFloat(),
                pureBlue(EsUiTest.screenSnapshot())
            });
        }
    }

    /**
     * The brightness set tick after tick again, two values in turn, with the renderer's Smooth Parameters off: every
     * frame draws what its own tick set, in its material and on the screen, where a smoothed one would be between.
     */
    private static void withoutSmoothing(ScenarioBuilder s) {
        s.teardown("stop setting the sphere's brightness unsmoothed", ctx -> {
            Ramp ramp = ctx.get(UNSMOOTHED);
            if (ramp != null) {
                NeoForge.EVENT_BUS.unregister(ramp);
            }
            MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
            if (renderer != null) {
                renderer.setSmoothParameters(true);
            }
        });
        s.step("turn the tinted sphere's smoothing off, and set its brightness tick by tick", ctx -> {
                    MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
                    ctx.require("the props are on this side", renderer != null);
                    renderer.setSmoothParameters(false);
                    Ramp ramp = ctx.put(
                            UNSMOOTHED,
                            new Ramp(
                                    value -> renderer.setScalarParameterValueOnMaterials(BRIGHTNESS, value),
                                    0.5f,
                                    false));
                    for (int i = 0; i < 16; i++) {
                        ramp.queued.add(i % 2 == 0 ? 0.2f : 0.8f);
                    }
                    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientTickEvent.Post.class, ramp);
                })
                .timeoutMs(20_000)
                .waitUntil("every frame drawn until it stops", ctx -> {
                    Ramp ramp = ctx.get(UNSMOOTHED);
                    recordBrightness(ctx, ramp);
                    return ramp.done();
                })
                .check("every frame drew what its own tick set, none between", ctx -> {
                    Ramp ramp = ctx.get(UNSMOOTHED);
                    double worstValue = 0;
                    double worstPixel = 0;
                    int measured = 0;
                    int wouldMove = 0;
                    for (double[] frame : ramp.frames) {
                        long tick = (long) frame[0];
                        float along = (float) frame[1];
                        float expected = ramp.expected(tick, along);
                        worstValue = Math.max(worstValue, Math.abs(frame[2] - expected));
                        if (frame[3] >= 0) {
                            measured++;
                            worstPixel = Math.max(worstPixel, Math.abs(frame[3] - expected * 255.0));
                        }
                        Float before = ramp.setAt.get(tick - 1);
                        if (ramp.setAt.containsKey(tick) && before != null && along > 0.2f && along < 0.8f) {
                            wouldMove++;
                        }
                    }
                    ctx.log("set " + ramp.setAt.size() + ", frames " + ramp.frames.size() + ", measured on screen "
                            + measured + "; mid-tick where a smoothed one would move " + wouldMove
                            + "; worst off: value " + worstValue + ", pixel " + worstPixel);
                    return !ramp.outsideTick
                            && ramp.setAt.size() == 16
                            && worstValue <= 1e-5
                            && measured >= ramp.frames.size() * 9 / 10
                            && worstPixel <= 3
                            && wouldMove >= 5;
                })
                .step("smoothing back on, and its half brightness", ctx -> {
                    NeoForge.EVENT_BUS.unregister(ctx.<Ramp>get(UNSMOOTHED));
                    MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
                    renderer.setSmoothParameters(true);
                    renderer.setScalarParameterValueOnMaterials(BRIGHTNESS, 0.5f);
                });
    }

    /**
     * The tinted sphere moved from the client's own ticks, as an Event Tick moves an object: across a little and back
     * a step a tick, then three places each set in one tick alone. Every frame draws it, in its tree and on the screen,
     * between where the tick it is in and the tick before it put it, by how far into the tick it is; one place set alone
     * it is at at once. On the screen, the sphere's middle against where it should be is a straight line.
     */
    private static void objectBetweenTicks(ScenarioBuilder s) {
        s.teardown("stop moving the tinted sphere", ctx -> {
            Ramp glide = ctx.get(GLIDE);
            if (glide != null) {
                NeoForge.EVENT_BUS.unregister(glide);
            }
            MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
            if (renderer != null && renderer.owner() != null) {
                renderer.owner().transform().localPosition(1f, 0.9f, 0f);
            }
        });
        s.step("move the tinted sphere tick by tick", ctx -> {
                    MeshRendererBase renderer = renderer(ctx, TINTED_SPHERE);
                    ctx.require("the props are on this side", renderer != null && renderer.owner() != null);
                    ESObject sphere = renderer.owner();
                    // a fifth of a block either way: a gap's worth, so it never meets its neighbours
                    Ramp glide = ctx.put(GLIDE, new Ramp(x -> sphere.transform().localPosition(x, 0.9f, 0f), 1f, true));
                    for (int i = 0; i <= 10; i++) {
                        glide.queued.add(1f - 0.02f * i);
                    }
                    for (int i = 1; i <= 20; i++) {
                        glide.queued.add(0.8f + 0.02f * i);
                    }
                    for (int i = 1; i <= 10; i++) {
                        glide.queued.add(1.2f - 0.02f * i);
                    }
                    for (float once : new float[] {0.85f, 1.15f, 1f}) {
                        glide.queued.add(Float.NaN);
                        glide.queued.add(Float.NaN);
                        glide.queued.add(once);
                    }
                    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientTickEvent.Post.class, glide);
                })
                .timeoutMs(20_000)
                .waitUntil("every frame drawn until it stops", ctx -> {
                    Ramp glide = ctx.get(GLIDE);
                    ESObject sphere = renderer(ctx, TINTED_SPHERE).owner();
                    glide.frames.add(new double[] {
                        FrameTime.ticks(),
                        FrameTime.partialTicks(),
                        sphere.transform().localMatrix().m30(),
                        blueMiddle(EsUiTest.screenSnapshot(), ctx.mc().getMainRenderTarget().width)
                    });
                    return glide.done();
                })
                .check("set inside the client's ticks, every one", ctx -> {
                    Ramp glide = ctx.get(GLIDE);
                    ctx.log("set " + glide.setAt.size() + ", outside a tick " + glide.outsideTick);
                    return !glide.outsideTick && glide.setAt.size() == 44;
                })
                .check("every frame drew it, in its tree and on the screen, where it is between its ticks", ctx -> {
                    Ramp glide = ctx.get(GLIDE);
                    double worstPlace = 0;
                    int between = 0;
                    int alone = 0;
                    // the sphere's middle on the screen against where it should be: a straight line, fitted
                    double n = 0;
                    double sumX = 0;
                    double sumY = 0;
                    double sumXX = 0;
                    double sumXY = 0;
                    for (double[] frame : glide.frames) {
                        long tick = (long) frame[0];
                        float expected = glide.expected(tick, (float) frame[1]);
                        worstPlace = Math.max(worstPlace, Math.abs(frame[2] - expected));
                        if (frame[3] >= 0) {
                            n++;
                            sumX += expected;
                            sumY += frame[3];
                            sumXX += (double) expected * expected;
                            sumXY += expected * frame[3];
                        }
                        Float now = glide.setAt.get(tick);
                        Float before = glide.setAt.get(tick - 1);
                        if (now != null && before != null) {
                            if (Math.min(Math.abs(expected - now), Math.abs(expected - before)) >= 0.004f) {
                                between++;
                            }
                        } else if (now != null && tick > glide.rampEnd) {
                            alone++;
                        }
                    }
                    double slope = (n * sumXY - sumX * sumY) / (n * sumXX - sumX * sumX);
                    double offset = (sumY - slope * sumX) / n;
                    double worstPixel = 0;
                    // and against where it would be drawn were it not smoothed — at its tick's place all tick — which
                    // the screen must be clearly further from: what tells drawing between ticks from not
                    double worstSnapped = 0;
                    for (double[] frame : glide.frames) {
                        if (frame[3] >= 0) {
                            double expected = glide.expected((long) frame[0], (float) frame[1]);
                            double snapped = glide.expected((long) frame[0], 1f);
                            worstPixel = Math.max(worstPixel, Math.abs(frame[3] - (offset + slope * expected)));
                            worstSnapped = Math.max(worstSnapped, Math.abs(frame[3] - (offset + slope * snapped)));
                        }
                    }
                    double travel = Math.abs(slope) * 0.4;
                    ctx.log("frames " + glide.frames.size() + " over " + (glide.lastTick - glide.firstTick + 1)
                            + " ticks, measured on screen " + (int) n + "; between two ticks' places " + between
                            + ", in a tick that set one alone " + alone + "; worst off: place " + worstPlace
                            + ", screen " + worstPixel + " px off a line crossing " + travel + " px, "
                            + worstSnapped + " px off where unsmoothed would be");
                    return worstPlace <= 1e-5
                            && n >= glide.frames.size() * 9 / 10
                            && travel >= 40
                            && worstPixel <= 1.0
                            && worstSnapped >= 2.0
                            && between >= 5
                            && alone >= 1;
                })
                .step("stop, and put it back", ctx -> {
                    NeoForge.EVENT_BUS.unregister(ctx.<Ramp>get(GLIDE));
                    renderer(ctx, TINTED_SPHERE).owner().transform().localPosition(1f, 0.9f, 0f);
                });
    }

    /** Across the screen, where the middle of the pixels of nothing but blue is — the tinted sphere's — or -1. */
    private static double blueMiddle(int[] screen, int width) {
        long sum = 0;
        int total = 0;
        for (int i = 0; i < screen.length; i++) {
            int abgr = screen[i];
            if ((abgr & 0xFF) <= 8 && ((abgr >> 8) & 0xFF) <= 8 && ((abgr >> 16) & 0xFF) >= 12) {
                sum += i % width;
                total++;
            }
        }
        return total < SEEN / 2 ? -1 : (double) sum / total;
    }

    /**
     * Sets one number from the client's tick — the tinted sphere's brightness, or where it stands — one queued value a
     * tick ({@code NaN} sets nothing that tick), and remembers what each tick set and what a frame in it should draw.
     */
    private static final class Ramp implements Consumer<ClientTickEvent.Post> {
        private final Consumer<Float> set;
        private final float initial;
        /** Whether a value set tick after tick should be drawn between the ticks: the renderer's Smooth Parameters. */
        private final boolean smooth;

        private final ArrayDeque<Float> queued = new ArrayDeque<>();
        private final Map<Long, Float> setAt = new HashMap<>();
        private final List<double[]> frames = new ArrayList<>();
        private long firstTick = -1;
        private long lastTick = -1;
        /** The tick the ramp's last value was set in: after it, every value is set alone. */
        private long rampEnd = Long.MAX_VALUE;

        private boolean outsideTick;

        private Ramp(Consumer<Float> set, float initial, boolean smooth) {
            this.set = set;
            this.initial = initial;
            this.smooth = smooth;
        }

        @Override
        public void accept(ClientTickEvent.Post event) {
            Float next = queued.poll();
            if (next == null) {
                return;
            }
            long tick = FrameTime.ticks();
            if (firstTick < 0) {
                firstTick = tick;
            }
            lastTick = tick;
            if (queued.size() == 9) {
                rampEnd = tick;
            }
            if (next.isNaN()) {
                return;
            }
            outsideTick |= FrameTime.tickInProgress() == FrameTime.NO_TICK;
            set.accept(next);
            setAt.put(tick, next);
        }

        /**
         * What a frame {@code along} into {@code tick} should draw: between the two ticks' values when both set one and
         * it is smoothed, the tick's own when only it did or it is not, else the last one set before it.
         */
        private float expected(long tick, float along) {
            Float now = setAt.get(tick);
            if (now != null) {
                Float before = setAt.get(tick - 1);
                return before == null || !smooth || !(along < 1f) ? now : before + (now - before) * along;
            }
            float last = initial;
            long lastSet = Long.MIN_VALUE;
            for (Map.Entry<Long, Float> set : setAt.entrySet()) {
                if (set.getKey() < tick && set.getKey() > lastSet) {
                    lastSet = set.getKey();
                    last = set.getValue();
                }
            }
            return last;
        }

        /** Every value set, and a whole tick drawn after the last. */
        private boolean done() {
            return queued.isEmpty() && lastTick >= 0 && FrameTime.ticks() > lastTick + 1;
        }
    }

    /** The blue the most pixels of nothing but blue have — the tinted sphere's — or -1 when too few are to be it. */
    private static int pureBlue(int[] screen) {
        int[] counts = new int[256];
        int total = 0;
        for (int abgr : screen) {
            int blue = (abgr >> 16) & 0xFF;
            if ((abgr & 0xFF) <= 8 && ((abgr >> 8) & 0xFF) <= 8 && blue >= 12) {
                counts[blue]++;
                total++;
            }
        }
        if (total < SEEN / 2) {
            return -1;
        }
        int most = 0;
        for (int blue = 1; blue < counts.length; blue++) {
            if (counts[blue] > counts[most]) {
                most = blue;
            }
        }
        return most;
    }

    /**
     * Two graphs alike but for how their Vertex Color is lit: by the level's light (its block mode, the lightmap) and
     * not at all (its colour mode, glowing). At midnight the first darkens and the second does not; a block's light where
     * they stand brings the first back.
     */
    private static void lightmap(ScenarioBuilder s) {
        s.step("measure the two yellows at noon", ctx -> ctx.put(AT_NOON, yellows(ctx)))
                .settleMs(2000)
                .server("midnight", sc -> command(sc, "time set 18000"))
                .check("lit by the level it darkens at night, glowing it does not", ctx -> {
                    double[] noon = ctx.get(AT_NOON);
                    double[] night = ctx.put(AT_NIGHT, yellows(ctx));
                    ctx.log("lit by the level: noon " + describe(noon, 0) + ", midnight " + describe(night, 0)
                            + "; glowing: noon " + describe(noon, 1) + ", midnight " + describe(night, 1));
                    return noon[2] > SEEN
                            && noon[3] > SEEN
                            && (night[2] < SEEN / 4.0 || night[0] < noon[0] * 0.5)
                            && Math.abs(night[1] - noon[1]) < noon[1] * 0.05;
                })
                .settleMs(2000)
                .server("light blocks where the props stand", sc -> lightBlocks(sc, true))
                .check("a block's light brings it back, the glowing one as it was", ctx -> {
                    double[] night = ctx.get(AT_NIGHT);
                    double[] lit = yellows(ctx);
                    ctx.log("lit by the level: by a light block " + describe(lit, 0) + "; glowing " + describe(lit, 1));
                    return lit[2] > SEEN
                            && lit[0] > Math.max(night[0], 8) * 2
                            && Math.abs(lit[1] - night[1]) < night[1] * 0.05;
                })
                .settleMs(1500)
                .server("noon again, the light blocks taken away", sc -> {
                    lightBlocks(sc, false);
                    command(sc, "time set 6000");
                });
    }

    /**
     * How bright the yellow is on each half of the screen, by its brighter channel: the sphere lit by the level on the
     * left, the glowing one on the right; then how many pixels of it each half has.
     */
    private static double[] yellows(TestContext ctx) {
        int width = ctx.mc().getMainRenderTarget().width;
        int[] screen = EsUiTest.screenSnapshot();
        long[] sum = new long[2];
        int[] pixels = new int[2];
        for (int i = 0; i < screen.length; i++) {
            int r = screen[i] & 0xFF;
            int g = (screen[i] >> 8) & 0xFF;
            int b = (screen[i] >> 16) & 0xFF;
            int high = Math.max(r, g);
            if (high < 8 || b * 5 > high || Math.min(r, g) * 4 < high * 3) {
                continue;
            }
            int side = i % width < width / 2 ? 0 : 1;
            sum[side] += high;
            pixels[side]++;
        }
        return new double[] {
            pixels[0] == 0 ? 0 : (double) sum[0] / pixels[0],
            pixels[1] == 0 ? 0 : (double) sum[1] / pixels[1],
            pixels[0],
            pixels[1]
        };
    }

    private static String describe(double[] yellows, int side) {
        return String.format("%.1f over %d pixels", yellows[side], (int) yellows[side + 2]);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }

    /** Light blocks, which nothing sees, where the props stand and above: block light 15 there; or the air again. */
    private static void lightBlocks(ServerContext sc, boolean place) {
        List<BlockPos> placed = sc.get(LIGHT_BLOCKS);
        if (!place) {
            if (placed != null) {
                placed.forEach(pos -> sc.level().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            }
            return;
        }
        BlockPos at = BlockPos.containing(sc.<Vec3>get(SUBJECT_AT));
        List<BlockPos> positions = List.of(at, at.above(), at.above(2));
        positions.forEach(pos -> sc.level().setBlockAndUpdate(pos, Blocks.LIGHT.defaultBlockState()));
        sc.put(LIGHT_BLOCKS, positions);
    }

    /**
     * The sphere reading the scene against the same frame without it: where it is, the screen is one minus what was
     * behind it.
     */
    private static void seeThrough(ScenarioBuilder s, String screenshot) {
        s.settleMs(400)
                .step("hide the sphere reading the scene", ctx -> visible(ctx, SEE_THROUGH_SPHERE, false))
                .step("photograph what is behind it", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()))
                .settleMs(400)
                .step("show it again", ctx -> visible(ctx, SEE_THROUGH_SPHERE, true))
                .step("photograph it", ctx -> ctx.put(WITH, EsUiTest.screenSnapshot()))
                .screenshot(screenshot)
                .check("where it is, the screen is one minus what was behind it", ctx -> {
                    int[] without = ctx.get(WITHOUT);
                    int[] with = ctx.get(WITH);
                    int changed = 0;
                    int inverted = 0;
                    for (int i = 0; i < Math.min(with.length, without.length); i++) {
                        if (distance(with[i], without[i]) <= 24) {
                            continue;
                        }
                        changed++;
                        if (inverse(with[i], without[i]) <= 10) {
                            inverted++;
                        }
                    }
                    ctx.log("changed " + changed + ", of them one minus the scene " + inverted);
                    return changed > SEEN && inverted > changed * 0.9;
                });
    }

    /**
     * What reads the scene and does not blend, behind stained glass: drawn after the translucent terrain it would fail
     * the depth test against the glass's depth and not be there at all; drawn before it, the glass is laid over it as
     * over any opaque surface. Its colour through the glass is the glass's to decide, so only that it shows. The sphere
     * reading the scene; such a pass as an overlay on a checker drawn with its entity; a translucent veil over the
     * sphere, which goes where the pass under it goes; and the sphere again under Fabulous!, whose translucent terrain
     * has a target of its own.
     */
    private static void throughGlass(ScenarioBuilder s) {
        s.settleMs(1000)
                .server(
                        "a wall of stained glass between the camera and the props",
                        sc -> glass(sc.level(), sc.get(ORIGIN), false));
        showsThroughGlass(
                s,
                "the sphere reading the scene",
                ctx -> visible(ctx, SEE_THROUGH_SPHERE, false),
                ctx -> visible(ctx, SEE_THROUGH_SPHERE, true));
        s.screenshot("shader_graph_see_through_glass");
        showsThroughGlass(
                s,
                "an overlay reading the scene on a checker",
                ctx -> renderer(ctx, CHECKER_A).setOverlayMaterial("", false, 0),
                ctx -> renderer(ctx, CHECKER_A).setOverlayMaterial(ctx.get(SEE_THROUGH_MATERIAL), false, 0));
        showsThroughGlass(
                s,
                "a veil over the sphere reading the scene",
                ctx -> renderer(ctx, CHECKER_A).setOverlayMaterial("", false, 0),
                ctx -> renderer(ctx, SEE_THROUGH_SPHERE).setOverlayMaterial(ctx.get(VEIL_MATERIAL), false, 0));
        s.step("the veil taken off", ctx -> renderer(ctx, SEE_THROUGH_SPHERE).setOverlayMaterial("", false, 0))
                .settleMs(2500)
                .step("Fabulous! graphics", ctx -> {
                    ctx.put(GRAPHICS, ctx.mc().options.graphicsMode().get());
                    ctx.mc().options.graphicsMode().set(GraphicsStatus.FABULOUS);
                    // the option alone does not make the targets the level is drawn into under it
                    ctx.mc().levelRenderer.allChanged();
                });
        showsThroughGlass(
                s,
                "the sphere reading the scene, under Fabulous!",
                ctx -> visible(ctx, SEE_THROUGH_SPHERE, false),
                ctx -> visible(ctx, SEE_THROUGH_SPHERE, true));
        s.settleMs(2500)
                .step("the graphics as they were", ctx -> {
                    ctx.mc().options.graphicsMode().set(ctx.get(GRAPHICS));
                    ctx.mc().levelRenderer.allChanged();
                })
                .settleMs(1000)
                .server("the glass taken down", sc -> glass(sc.level(), sc.get(ORIGIN), true));
    }

    /** The frame before {@code show} and after it: what it shows has to be there behind the glass. */
    private static void showsThroughGlass(
            ScenarioBuilder s, String what, Consumer<TestContext> before, Consumer<TestContext> show) {
        s.settleMs(400)
                .step("without " + what, before::accept)
                .step("photograph the glass", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()))
                .settleMs(400)
                .step("with " + what, show::accept)
                .check(what + " shows through the glass in front of it", ctx -> {
                    int changed = EsUiTest.pixelsDiffering(EsUiTest.screenSnapshot(), ctx.get(WITHOUT), 24);
                    ctx.log(what + ": changed behind the glass " + changed);
                    return changed > SEEN;
                });
    }

    /**
     * The same props worn by a vanilla armor stand: drawn by vanilla's living-entity hooks, which say nothing of which
     * pass they draw in, one draw at a time. The sphere reading the scene still waits for the late pass, or it would
     * read nothing.
     */
    private static void vanillaHost(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.server("an armor stand where the props stood, wearing them", sc -> {
                    Vec3 at = sc.get(SUBJECT_AT);
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sc.level());
                    if (stand == null) {
                        throw new IllegalStateException("could not create an armor stand");
                    }
                    stand.moveTo(at.x, at.y, at.z, 0f, 0f);
                    stand.setNoGravity(true);
                    stand.setNoBasePlate(true);
                    stand.addTag(STAND_TAG);
                    sc.level().addFreshEntity(stand);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source,
                                    "es mount @e[tag=" + STAND_TAG + ",limit=1] " + ESMount.BODY + " "
                                            + sc.<ResourceLocation>get(PREFAB));
                })
                .timeoutMs(20_000)
                .settleMs(800)
                .waitUntil("the props reach the client on the stand", ctx -> renderer(ctx, SEE_THROUGH_SPHERE) != null)
                .settleMs(400)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .screenshot("shader_graph_on_a_stand")
                .check(
                        "on a vanilla body: the graphs drawn, the scene readers in the late pass, nothing plain",
                        ctx -> {
                            int[] screen = EsUiTest.screenSnapshot();
                            int checker = count(screen, MAGENTA) + count(screen, CYAN);
                            ctx.log("checker " + checker + ", late " + LatePass.drawsLastFrame() + "; "
                                    + RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
                            return checker > SEEN
                                    && LatePass.drawsLastFrame() == 2
                                    && RenderPaths.plainFallbacks() == 0;
                        });
        seeThrough(s, "shader_graph_see_through_on_a_stand");
        s.server("take the stand away", ShaderGraphScenario::removeStands);
    }

    private static void removeStands(ServerContext sc) {
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity.getTags().contains(STAND_TAG)) {
                entity.discard();
            }
        }
    }

    /** The built-in player model, the checker on every mesh: skinned by the vertex shader, then by the compute pass. */
    private static void characters(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.settleMs(400).step("photograph the wall alone", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()));
        s.server("the built-in player model where the props were", sc -> spawnBeforeTheWall(sc, PlayerPrefab.ID_STRING))
                .timeoutMs(20_000)
                .waitUntil("its tree reaches the client", ctx -> tree(ctx) != null)
                .settleMs(800)
                .step("let it draw in its own materials", ctx -> {})
                .screenshot("shader_graph_character")
                // the control for the two below: a body that does not draw in its own materials says nothing of graphs
                .check("it is on the screen in its own materials", ctx -> {
                    int[] without = ctx.get(WITHOUT);
                    int[] now = EsUiTest.screenSnapshot();
                    int changed = 0;
                    for (int i = 0; i < Math.min(now.length, without.length); i++) {
                        if (distance(now[i], without[i]) > 24) {
                            changed++;
                        }
                    }
                    StudioEntity body = EsUiTest.nearestStudioEntity(ctx);
                    ctx.log("pixels it changed " + changed + "; it stands at " + body.position() + ", the camera at "
                            + ctx.mc().gameRenderer.getMainCamera().getPosition() + "; " + RenderPaths.summary());
                    return changed > SEEN / 2;
                })
                .step("the checker on every mesh it has", ctx -> {
                    String checker = ctx.get(CHECKER_MATERIAL);
                    List<MeshRendererBase> renderers =
                            tree(ctx).root().getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
                    ctx.require("it has meshes", !renderers.isEmpty());
                    for (MeshRendererBase renderer : renderers) {
                        String[] materials = new String[Math.max(1, renderer.materials().length)];
                        Arrays.fill(materials, checker);
                        renderer.setMaterials(materials);
                    }
                });

        for (boolean deform : new boolean[] {false, true}) {
            String how = deform ? "the compute pass" : "the vertex shader";
            s.settleMs(800)
                    .step("skinned by " + how, ctx -> DeformPolicy.forceDeform(deform))
                    .settleMs(600)
                    .step("count from here", ctx -> RenderPaths.resetTotals())
                    .screenshot(deform ? "shader_graph_deformed" : "shader_graph_skinned")
                    .check("a skinned body draws the graph, skinned by " + how, ctx -> {
                        if (deform && !GlCaps.canDeformOnGpu()) {
                            ctx.log("this context has no compute stage: " + GlCaps.description());
                            return RenderPaths.total(RenderPath.COMPUTE_DEFORMED) == 0;
                        }
                        int[] screen = EsUiTest.screenSnapshot();
                        int checker = count(screen, MAGENTA) + count(screen, CYAN);
                        RenderPath path = deform ? RenderPath.COMPUTE_DEFORMED : RenderPath.VERTEX_SKINNED;
                        RenderPath other = deform ? RenderPath.VERTEX_SKINNED : RenderPath.COMPUTE_DEFORMED;
                        ctx.log("checker pixels " + checker + "; " + RenderPaths.summary() + ", plain "
                                + RenderPaths.plainFallbacks());
                        return checker > SEEN / 2
                                && RenderPaths.total(path) > 0
                                && RenderPaths.total(other) == 0
                                && RenderPaths.plainFallbacks() == 0;
                    });
        }
    }

    // ---- the graphs

    /** {@code Accent × Brightness}, both a material's to set: red at full brightness unless set. */
    private static ESShaderGraph tintedGraph() {
        ESShaderGraph graph = emptyGraph();
        NodeModel multiply = addNode(graph, MultiplyNode.class);
        wire(graph, multiply, "a", read(graph, exposed(graph, ACCENT, TypeHandles.COLOR, 0xFFFF0000)));
        wire(graph, multiply, "b", read(graph, exposed(graph, BRIGHTNESS, TypeHandles.FLOAT, 1f)));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(multiply, "out"));
        return graph;
    }

    /**
     * One minus the scene's colour where the surface is. Opaque, writing depth: reading the scene takes no translucent
     * blend (doc 77 §8.7), and the translucent case draws the same way but for its place in the queue.
     */
    static ESShaderGraph seeThroughGraph() {
        ESShaderGraph graph = emptyGraph();
        NodeModel scene = addNode(graph, SceneColorNode.class);
        NodeModel inverse = addNode(graph, OneMinusNode.class);
        wire(graph, inverse, "a", out(scene, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(inverse, "out"));
        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.OPAQUE, RenderTypeGraph.Settings.DepthTest.LEQUAL, true, true));
        return graph;
    }

    /** One more texture than {@link ShaderPrograms#MAX_SAMPLERS}, each sampled and summed into the colour. */
    private static ESShaderGraph manyTexturesGraph() {
        ESShaderGraph graph = emptyGraph();
        PortModel sum = null;
        for (int i = 0; i <= ShaderPrograms.MAX_SAMPLERS; i++) {
            NodeModel sample = addNode(graph, SamplerTexture2DNode.class);
            wire(
                    graph,
                    sample,
                    "sampler",
                    read(
                            graph,
                            exposed(
                                    graph,
                                    "Texture" + i,
                                    RenderTypeGraphTypes.SAMPLER2D,
                                    RenderTypeGraphTypes.Sampler2DValue.defaultValue()
                                            .withLocation("minecraft:textures/block/stone.png"))));
            if (sum == null) {
                sum = out(sample, "color");
            } else {
                NodeModel add = addNode(graph, AddNode.class);
                wire(graph, add, "a", sum);
                wire(graph, add, "b", out(sample, "color"));
                sum = out(add, "out");
            }
        }
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", sum);
        return graph;
    }

    /** Yellow times the mesh's colour as {@code mode} lights it: by the level's light, or not at all. */
    private static ESShaderGraph yellowGraph(String mode) {
        ESShaderGraph graph = emptyGraph();
        NodeModel vertexColor = addNode(graph, VertexColorNode.class);
        option(vertexColor, "mode", mode);
        NodeModel multiply = addNode(graph, MultiplyNode.class);
        wire(graph, multiply, "a", out(vertexColor, "out"));
        wire(graph, multiply, "b", read(graph, exposed(graph, "Base", TypeHandles.COLOR, 0xFFFFFF00)));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(multiply, "out"));
        return graph;
    }

    /**
     * Vanilla's two lights mixed in the vertex stage, times its lightmap and overlay textures: the nodes reading what
     * vanilla binds, which until KilaGraph 21.1.0.17.3 compiled without declaring it and so never linked.
     */
    private static ESShaderGraph vanillaNodesGraph() {
        ESShaderGraph graph = emptyGraph();
        NodeModel lit = addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VaryingCustomVec4Block.class);
        wire(graph, lit, "value", out(addNode(graph, MixLightNode.class), "litColor"));
        NodeModel lightmap = addNode(graph, SamplerTexture2DNode.class);
        wire(graph, lightmap, "sampler", out(addNode(graph, LightMapTextureNode.class), "sampler"));
        NodeModel overlay = addNode(graph, SamplerTexture2DNode.class);
        wire(graph, overlay, "sampler", out(addNode(graph, OverlayTextureNode.class), "sampler"));
        NodeModel lightmapped = addNode(graph, MultiplyNode.class);
        wire(graph, lightmapped, "a", out(lit, "value"));
        wire(graph, lightmapped, "b", out(lightmap, "color"));
        NodeModel overlaid = addNode(graph, MultiplyNode.class);
        wire(graph, overlaid, "a", out(lightmapped, "out"));
        wire(graph, overlaid, "b", out(overlay, "color"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(overlaid, "out"));
        return graph;
    }

    /** A colour a material can set, green unless set: what the tinted graph is registered again as. */
    private static ESShaderGraph greenGraph() {
        ESShaderGraph graph = emptyGraph();
        wire(
                graph,
                addBlock(graph, fragment(graph), FragmentBaseColorBlock.class),
                "color",
                read(graph, exposed(graph, GLOW, TypeHandles.COLOR, 0xFF00FF00)));
        return graph;
    }

    /** The scene's eye depth over {@link #DEPTH_RANGE} blocks, as grey. */
    private static ESShaderGraph depthGraph() {
        ESShaderGraph graph = emptyGraph();
        NodeModel depth = addNode(graph, SceneDepthNode.class);
        option(depth, "sampling", "eye");
        NodeModel scale = addNode(graph, MultiplyNode.class);
        wire(graph, scale, "a", out(depth, "out"));
        wire(graph, scale, "b", read(graph, exposed(graph, "Scale", TypeHandles.FLOAT, 1f / DEPTH_RANGE)));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(scale, "out"));
        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.TRANSLUCENT,
                RenderTypeGraph.Settings.DepthTest.LEQUAL,
                false,
                true));
        return graph;
    }

    /**
     * The depth sphere's grey against the wall's distance from the camera: the wall faces it square, so its eye depth
     * is the same behind every pixel.
     */
    private static boolean readsTheWallsDepth(TestContext ctx) {
        BlockPos origin = ctx.get(ORIGIN);
        double camera = ctx.mc().gameRenderer.getMainCamera().getPosition().z;
        double wall = origin.getZ() + WALL_DEPTH - camera;
        int expected = (int) Math.round(255 * wall / DEPTH_RANGE);
        int grey = 0;
        for (int abgr : EsUiTest.screenSnapshot()) {
            if (near(abgr, expected, expected, expected)) {
                grey++;
            }
        }
        ctx.log("the wall " + wall + " blocks away, grey " + expected + " expected; pixels that grey " + grey);
        return grey > SEEN;
    }

    // ---- the world

    /**
     * Spawns the prefab from where the scenario lifted the player to, facing south, and stands the camera six blocks
     * before it, eye level with 0.9 up. The wall goes three blocks behind the first subject. Where a subject stands is
     * read back: {@code /es spawn} puts it a few blocks ahead of whoever runs it.
     */
    private static void spawnBeforeTheWall(ServerContext sc, String prefab) {
        var player = sc.player();
        Vec3 from = sc.get(SPAWN_FROM);
        player.connection.teleport(from.x, from.y, from.z, 0f, 0f);
        var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
        // it turns off the nearest subject's gravity only, so once per spawn
        sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        StudioEntity spawned = null;
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity studio
                    && (spawned == null || studio.distanceToSqr(player) < spawned.distanceToSqr(player))) {
                spawned = studio;
            }
        }
        if (spawned == null) {
            throw new IllegalStateException("/es spawn " + prefab + " spawned nothing");
        }
        Vec3 at = spawned.position();
        sc.put(SUBJECT_AT, at);
        if (sc.get(ORIGIN) == null) {
            BlockPos origin = BlockPos.containing(at);
            sc.put(ORIGIN, origin);
            wall(sc.level(), origin, false);
        }
        // a spectator's eye is 1.62 over its feet
        player.connection.teleport(at.x, at.y + 0.9 - 1.62, at.z - 6.0, 0f, 0f);
    }

    /**
     * A wall behind the props in columns of lime and blue, so a copy of the scene read at the wrong place reads the
     * other colour; or air again.
     */
    private static void wall(ServerLevel level, BlockPos origin, boolean remove) {
        for (int dx = -WALL_HALF_WIDTH; dx <= WALL_HALF_WIDTH; dx++) {
            var block = remove
                    ? Blocks.AIR.defaultBlockState()
                    : ((dx & 1) == 0 ? Blocks.LIME_CONCRETE : Blocks.BLUE_CONCRETE).defaultBlockState();
            for (int dy = -3; dy <= 5; dy++) {
                level.setBlockAndUpdate(origin.offset(dx, dy, WALL_DEPTH), block);
            }
        }
    }

    /** A wall of stained glass two blocks before the props, between them and the camera; or air again. */
    private static void glass(ServerLevel level, BlockPos origin, boolean remove) {
        var block = (remove ? Blocks.AIR : Blocks.WHITE_STAINED_GLASS).defaultBlockState();
        for (int dx = -WALL_HALF_WIDTH; dx <= WALL_HALF_WIDTH; dx++) {
            for (int dy = -3; dy <= 5; dy++) {
                level.setBlockAndUpdate(origin.offset(dx, dy, -2), block);
            }
        }
    }

    private static void sphere(
            ESObject root, String name, float x, float y, String mesh, String material, boolean batched) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setGpuInstancing(batched);
        root.addChild(child);
    }

    /** Into the library, to be taken back out by {@link #takeBackWhatWasWritten}; the reference a material names. */
    static <T> String write(TestContext ctx, Resource<T> resource, String name, T value) {
        var provider = ResourceFolders.library(resource);
        ctx.require("the library has a folder for " + resource.getName(), provider != null);
        IResourcePath path = provider.createSubPath(name);
        ctx.require("it took " + name, provider.addResource(path, value));
        List<Runnable> written = ctx.get(WRITTEN);
        if (written == null) {
            written = ctx.put(WRITTEN, new ArrayList<>());
        }
        written.add(() -> provider.removeResource(path));
        return path.getPathWithType();
    }

    /** The body tree of the nearest entity wearing one, a studio entity or a vanilla one; null while none has arrived. */
    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        PrefabInstance nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entity : level.entitiesForRendering()) {
            PrefabInstance tree = entity == ctx.mc().player ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
            double distance = entity.distanceToSqr(ctx.mc().player);
            if (tree != null && distance < best) {
                nearest = tree;
                best = distance;
            }
        }
        return nearest;
    }

    /** This client's renderer on the object of that name, or null while the props have not arrived. */
    @Nullable
    private static MeshRendererBase renderer(TestContext ctx, String object) {
        PrefabInstance tree = tree(ctx);
        return tree == null
                ? null
                : tree.root()
                        .getComponentInChildren(
                                MeshRendererBase.class,
                                renderer -> object.equals(renderer.owner().name()));
    }

    private static void visible(TestContext ctx, String object, boolean visible) {
        MeshRendererBase renderer = renderer(ctx, object);
        ctx.require("the props are on this side", renderer != null);
        renderer.owner().setVisible(visible);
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

    private static int distance(int a, int b) {
        int most = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            most = Math.max(most, Math.abs(((a >> shift) & 0xFF) - ((b >> shift) & 0xFF)));
        }
        return most;
    }

    /** How far {@code pixel} is from one minus {@code behind}, by its worst channel. */
    private static int inverse(int pixel, int behind) {
        int most = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            most = Math.max(most, Math.abs(((pixel >> shift) & 0xFF) - (255 - ((behind >> shift) & 0xFF))));
        }
        return most;
    }

    /**
     * Over the pixels that are the checker's colours in {@code base}: their count, the light {@code frame} has on top of
     * them on average (the three channels summed), and the share of them with at least 2 more.
     */
    private static double[] added(int[] frame, int[] base) {
        long added = 0;
        int checker = 0;
        int raised = 0;
        for (int i = 0; i < Math.min(frame.length, base.length); i++) {
            if (MAGENTA.test(base[i]) || CYAN.test(base[i])) {
                checker++;
                int delta = 0;
                for (int shift = 0; shift <= 16; shift += 8) {
                    delta += ((frame[i] >> shift) & 0xFF) - ((base[i] >> shift) & 0xFF);
                }
                added += delta;
                if (delta >= 2) {
                    raised++;
                }
            }
        }
        return checker == 0
                ? new double[] {0, 0, 0}
                : new double[] {checker, (double) added / checker, (double) raised / checker};
    }
}
