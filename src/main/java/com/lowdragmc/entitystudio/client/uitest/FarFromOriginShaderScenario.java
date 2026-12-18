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

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderVariable;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.TiledWorldPositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.ExpressionNode;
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
import java.util.List;
import java.util.function.IntPredicate;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL20;

/**
 * <b>A world pattern stays put far from the origin</b> (design doc 91 §13.3), drawn: the camera twenty million blocks
 * out, on an odd block a float cannot hold, two spheres before it.
 *
 * <ul>
 *   <li><b>Every variant of a graph reading the Tiled World Position node links</b>, and the camera's block reaches it
 *       as whole numbers.</li>
 *   <li><b>On the sphere that reads it</b>, every pixel's tile is the camera's, and its place in the tile is the
 *       camera's plus the pixel's offset from the camera, to a hundredth of a block.</li>
 *   <li><b>On the sphere that wraps the plain world position</b> instead, almost no pixel's is: why the node exists,
 *       and what shows the check before can fail.</li>
 * </ul>
 */
@LDLRegisterClient(
        name = "es_far_from_origin_shader",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FarFromOriginShaderScenario implements UIScenario {

    private static final String TILED = "es_uitest:far_tiled";
    private static final String WRAPPED = "es_uitest:far_wrapped";
    private static final List<String> GRAPHS = List.of(TILED, WRAPPED);

    private static final int SIZE = TiledWorldPositionNode.DEFAULT_SIZE;

    /** Where the player is put: x an odd block past 2^24, where a float steps by two; each axis well inside its tile. */
    private static final double FAR_X = 20_000_001.5;

    private static final double FAR_Y = 100.0;
    private static final double FAR_Z = -19_999_998.5;

    /** Floats 0 to 2: the camera's place in its tile, worked out in doubles. */
    private static final int CAMERA_IN_TILE_AT = 0;
    /** Floats 4 to 6: the camera's tile. */
    private static final int CAMERA_TILE_AT = 4;

    private static final String TILED_OBJECT = "FarTiled";
    private static final String WRAPPED_OBJECT = "FarWrapped";

    private static final String PREFAB = "es.far.prefab";
    private static final String DAY_TIME = "es.far.day_time";

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

    // the sphere reading the node: red its tile right, green its place; yellow both
    private static final IntPredicate IS_YELLOW = abgr -> near(abgr, 255, 255, 0);
    private static final IntPredicate IS_RED = abgr -> near(abgr, 255, 0, 0);
    private static final IntPredicate IS_GREEN = abgr -> near(abgr, 0, 255, 0);
    // the one wrapping the world position: blue always, green its place right; cyan right
    private static final IntPredicate IS_CYAN = abgr -> near(abgr, 0, 255, 255);
    private static final IntPredicate IS_BLUE = abgr -> near(abgr, 0, 0, 255);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("take the spheres away before the player leaves them", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("unregister the graphs", ctx -> GRAPHS.forEach(ShaderGraphs::unregister));
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("give the day its time back", sc -> {
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });

        s.step(
                "register a graph checking the node against the camera, and one checking the plain world position",
                ctx -> {
                    ShaderGraphs.register(TILED, tiledGraph());
                    ShaderGraphs.register(WRAPPED, wrappedGraph());
                });
        s.check("every vertex variant of both links", ctx -> {
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> failed = new ArrayList<>();
            for (String id : GRAPHS) {
                ShaderDescription shader = Shaders.byId(id);
                for (ShaderPrograms.Variant variant : ShaderPrograms.Variant.values()) {
                    if (variant.needsCompute() && !compute) {
                        continue;
                    }
                    if (shader == null || ShaderPrograms.get(shader, variant) == null) {
                        failed.add(id + " " + variant);
                    }
                }
                if (ShaderGraphs.errorOf(id) != null) {
                    ctx.log(id + ": " + ShaderGraphs.errorOf(id).getString());
                }
            }
            ctx.log("failed " + failed);
            return failed.isEmpty();
        });

        s.step("author the two spheres", ctx -> {
            String mesh = ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "FarSphere", IrisPbrScenario.uvSphere("FarSphere", 0.85f, 32, 20));
            String tiled = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "FarTiled",
                    MaterialData.defaultMaterial("FarTiled").withShader(TILED));
            String wrapped = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "FarWrapped",
                    MaterialData.defaultMaterial("FarWrapped").withShader(WRAPPED));
            ESObject root = new ESObject("FarFromOrigin");
            sphere(root, TILED_OBJECT, -1.2f, mesh, tiled);
            sphere(root, WRAPPED_OBJECT, 1.2f, mesh, wrapped);
            ctx.put(PREFAB, EsFixtures.writePrefab("FarFromOrigin", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at noon, twenty million blocks out", sc -> {
                    sc.put(DAY_TIME, sc.level().getDayTime());
                    command(sc, "time set 6000");
                    sc.player().connection.teleport(FAR_X, FAR_Y, FAR_Z, 0f, 0f);
                })
                .timeoutMs(30_000)
                .waitUntil(
                        "the client is out there",
                        ctx -> ctx.mc().player != null
                                && Math.abs(ctx.mc().player.getX() - FAR_X) < 1e-6)
                .settleMs(1000)
                .server(
                        "the spheres, the camera seven blocks before them",
                        FarFromOriginShaderScenario::spawnBeforeTheCamera)
                .timeoutMs(20_000)
                .settleMs(1200)
                .waitUntil(
                        "the spheres reach the client",
                        ctx -> renderer(ctx, TILED_OBJECT) != null && renderer(ctx, WRAPPED_OBJECT) != null)
                .settleMs(600);

        s.check("in every variant the camera's block arrives as whole numbers, x an odd one past 2^24", ctx -> {
            Vec3 camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
            int[] block = {(int) Math.floor(camera.x), (int) Math.floor(camera.y), (int) Math.floor(camera.z)};
            ShaderDescription shader = Shaders.byId(TILED);
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> wrong = new ArrayList<>();
            for (ShaderPrograms.Variant variant : ShaderPrograms.Variant.values()) {
                if (variant.needsCompute() && !compute) {
                    continue;
                }
                ShaderInstance program = ShaderPrograms.get(shader, variant);
                if (program == null) {
                    wrong.add(variant + " not built");
                    continue;
                }
                ShaderPrograms.program(shader).bind(program);
                program.apply();
                int location = GL20.glGetUniformLocation(program.getId(), "kg_CameraBlockPosInt");
                int[] uploaded = new int[3];
                if (location >= 0) {
                    GL20.glGetUniformiv(program.getId(), location, uploaded);
                }
                program.clear();
                if (location < 0 || !Arrays.equals(uploaded, block)) {
                    wrong.add(variant + " at " + location + " holds " + Arrays.toString(uploaded));
                }
            }
            ctx.log("camera " + camera + ", its block " + Arrays.toString(block) + ", wrong " + wrong);
            return block[0] % 2 != 0 && block[0] > 1 << 24 && wrong.isEmpty();
        });

        s.step("tell both spheres the camera's tile and its place in it, worked out in doubles", ctx -> {
            Vec3 camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
            Vector3f tile =
                    new Vector3f((float) Math.floor(camera.x / SIZE), (float) Math.floor(camera.y / SIZE), (float)
                            Math.floor(camera.z / SIZE));
            Vector3f inTile = new Vector3f(
                    (float) (camera.x - tile.x * (double) SIZE), (float) (camera.y - tile.y * (double) SIZE), (float)
                            (camera.z - tile.z * (double) SIZE));
            ctx.log("camera " + camera + ": tile " + tile + ", in it at " + inTile);
            // the spheres are a few blocks off the camera: in its tile only while it is this far inside it
            ctx.require(
                    "the camera is well inside its tile",
                    Math.min(inTile.x, Math.min(inTile.y, inTile.z)) > 16
                            && Math.max(inTile.x, Math.max(inTile.y, inTile.z)) < SIZE - 16);
            for (String object : List.of(TILED_OBJECT, WRAPPED_OBJECT)) {
                MeshRendererBase renderer = renderer(ctx, object);
                renderer.setCustomPrimitiveDataVector3(CAMERA_IN_TILE_AT, inTile);
                renderer.setCustomPrimitiveDataVector3(CAMERA_TILE_AT, tile);
            }
        });
        s.settleMs(300)
                .timeoutMs(10_000)
                .waitUntil(
                        "every pixel of the sphere reading the node is right: its tile, and its place to a hundredth",
                        ctx -> {
                            int[] screen = EsUiTest.screenSnapshot();
                            int yellow = count(screen, IS_YELLOW);
                            int tileOnly = count(screen, IS_RED);
                            int placeOnly = count(screen, IS_GREEN);
                            ctx.log("right " + yellow + ", only the tile " + tileOnly + ", only the place "
                                    + placeOnly);
                            return yellow > SEEN && tileOnly + placeOnly < yellow / 200;
                        })
                .screenshot("far_from_origin_shader")
                .check("and on the sphere wrapping the plain world position, almost none is", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int right = count(screen, IS_CYAN);
                    int off = count(screen, IS_BLUE);
                    ctx.log("right " + right + ", off " + off);
                    return off > SEEN && right < off / 10;
                });
    }

    /**
     * Unlit: red where the node's tile is the camera's, green where its place in the tile is the camera's plus the
     * pixel's offset from the camera.
     */
    private static ESShaderGraph tiledGraph() {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase cameraInTile =
                flagged(exposed(graph, "CameraInTile", RenderTypeGraphTypes.VEC3, new Vector3f()), CAMERA_IN_TILE_AT);
        VariableDeclarationModelBase cameraTile =
                flagged(exposed(graph, "CameraTile", RenderTypeGraphTypes.VEC3, new Vector3f()), CAMERA_TILE_AT);
        NodeModel tiled = addNode(graph, TiledWorldPositionNode.class);
        NodeModel relative = addNode(graph, PositionNode.class);
        option(relative, "space", "camera_relative");
        NodeModel check = expression(
                graph,
                List.of("position", "tile", "relative", "cameraInTile", "cameraTile"),
                "color = vec3(1.0 - clamp(length(tile - cameraTile), 0.0, 1.0),"
                        + " 1.0 - clamp(100.0 * length(position - relative - cameraInTile), 0.0, 1.0), 0.0);");
        wire(graph, check, "position", out(tiled, "position"));
        wire(graph, check, "tile", out(tiled, "tile"));
        wire(graph, check, "relative", out(relative, "out"));
        wire(graph, check, "cameraInTile", read(graph, cameraInTile));
        wire(graph, check, "cameraTile", read(graph, cameraTile));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(check, "color"));
        return graph;
    }

    /** Unlit: blue, and green where the world position wrapped into its tile is where it should be. */
    private static ESShaderGraph wrappedGraph() {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase cameraInTile =
                flagged(exposed(graph, "CameraInTile", RenderTypeGraphTypes.VEC3, new Vector3f()), CAMERA_IN_TILE_AT);
        NodeModel world = addNode(graph, PositionNode.class);
        option(world, "space", "world");
        NodeModel relative = addNode(graph, PositionNode.class);
        option(relative, "space", "camera_relative");
        NodeModel check = expression(
                graph,
                List.of("world", "relative", "cameraInTile"),
                "color = vec3(0.0, 1.0 - clamp(100.0 * length(mod(world, " + SIZE
                        + ".0) - relative - cameraInTile), 0.0, 1.0), 1.0);");
        wire(graph, check, "world", out(world, "out"));
        wire(graph, check, "relative", out(relative, "out"));
        wire(graph, check, "cameraInTile", read(graph, cameraInTile));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(check, "color"));
        return graph;
    }

    /** A GLSL node taking the named three-float inputs and giving a three-float {@code color}. */
    private static NodeModel expression(ESShaderGraph graph, List<String> inputs, String body) {
        NodeModel node = addNode(graph, ExpressionNode.class);
        option(
                node,
                ExpressionNode.OPTION,
                ExpressionNode.toJson(new ExpressionNode.ExpressionSpec(
                        inputs.stream()
                                .map(name -> new ExpressionNode.PortSpec(name, "VEC3"))
                                .toList(),
                        List.of(new ExpressionNode.PortSpec("color", "VEC3")),
                        body)));
        return node;
    }

    private static VariableDeclarationModelBase flagged(VariableDeclarationModelBase variable, int index) {
        ESShaderVariable shaderVariable = (ESShaderVariable) variable;
        shaderVariable.setCustomPrimitiveData(true);
        shaderVariable.setPrimitiveDataIndex(index);
        return variable;
    }

    private static void sphere(ESObject root, String name, float x, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, 0.9f, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }

    /** Spawns the prefab where the player is, not falling, facing south, the camera seven blocks before it. */
    private static void spawnBeforeTheCamera(ServerContext sc) {
        var player = sc.player();
        command(sc, "es spawn " + sc.<ResourceLocation>get(PREFAB));
        StudioEntity spawned = null;
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity studio && studio.distanceToSqr(player) < 16 * 16) {
                studio.setNoGravity(true);
                spawned = studio;
            }
        }
        if (spawned == null) {
            throw new IllegalStateException("/es spawn spawned nothing at " + player.position());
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
