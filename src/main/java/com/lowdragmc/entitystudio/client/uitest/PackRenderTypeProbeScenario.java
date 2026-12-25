package com.lowdragmc.entitystudio.client.uitest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import com.lowdragmc.kilagraph.rendertype.iris.PackProgramKey;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariant;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.TiledWorldPositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.ExpressionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.kilagraph.rendertype.runtime.RenderTypeFactory;
import com.lowdragmc.kilagraph.rendertype.runtime.RenderTypeGraphMaterial;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.CustomBlockNodeModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.irisshaders.iris.layer.BlockEntityRenderStateShard;
import net.irisshaders.iris.layer.OuterWrappedRenderType;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL20;

/**
 * Design doc 85, base one, batch 3: KilaGraph's own render type under each pack in turn, drawn as another mod would
 * draw it, into the buffers an entity is drawn into:
 *
 * <pre>
 *   SCENARIO=es_iris_pack_rendertype tools/iris_pack_sweep.sh
 * </pre>
 *
 * A sphere over a stone floor at noon, drawn through {@code RenderTypeGraphMaterial.renderType()} when a hidden armour
 * stand is drawn: in the picture and, as entities are, in the pack's shadow pass. One at a time: a lit graph (a texture
 * times a tint) as it is, with its vertices pushed out along the normal by a material value, and a sphere that size in
 * place of the pushed-out one; an unlit graph; a lit translucent one; the same sphere through vanilla's entity render
 * type, which the pack draws with its own entity program, as the reference; two spheres of one material with its
 * render type asked for again in between, after more types than Iris's batch keeps a buffer each for; the first sphere
 * and its reference as a block entity draws them. Does the render
 * type draw through the pack's programs at all (its own program draws nothing under a pack), with the material's tint
 * and texture, lit by the pack as its own entity is, casting a shadow where its own entity does, pushed out in the shadow
 * as in the picture, the unlit one with its own blend and not the additive one a pack's glowing eyes have, both halves of
 * a batch split in two with the material's texture filter, and does closing a material free its variants.
 *
 * <p>Every number is also written to {@code pack-rendertype/<pack>.json} in the run directory.
 */
@LDLRegisterClient(
        name = "es_iris_pack_rendertype",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PackRenderTypeProbeScenario implements UIScenario {

    /** The armour stand's name: what the spheres are drawn with, and nothing else. */
    private static final String PROBE = "kg_rendertype_probe";

    private static final float RADIUS = 0.85f;
    private static final float DISPLACE = 0.3f;
    private static final float OPACITY = 0.5f;

    private static final long DAY = 6000;
    private static final long NIGHT = 18000;
    /** As a captured pixel (ABGR). */
    private static final int MAGENTA = 0xFFFF00FF;

    // how far over the land the floor is laid, half its side, and how much air is cleared over it
    private static final int FLOOR_UP = 24;
    private static final int HALF = 16;
    private static final int CLEAR = 16;
    // the camera's eye over the floor, looking down: the floor fills the picture
    private static final double EYE_UP = 7;
    private static final float PITCH = 45f;
    // the sphere: ahead of the camera and high enough over the floor for its shadow to fall clear of it on the screen,
    // with a sun forty degrees off overhead (BSL's path) too
    private static final double AHEAD = 6;
    private static final double UP = 3;

    // far from the origin: past 2^24, where a float steps by two, x an odd block; each well inside its tile
    private static final int FAR_X = 20_000_001;
    private static final int FAR_Z = -19_999_999;
    /** The far lit graph's values: the camera's place in its tile, and that tile. */
    private static final String CAMERA_IN_TILE = "CameraInTile";

    private static final String CAMERA_TILE = "CameraTile";

    /** Pixels a sphere seven blocks off covers, at the least. */
    private static final int SEEN = 1500;
    /** Pixels its shadow on the floor covers, at the least, outside the sphere itself; a chunk that is late, fewer. */
    private static final int SHADOW_SEEN = 3000;

    private static final ResourceLocation PAINT =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_rendertype_magenta");
    /**
     * A black and white checkerboard, {@link #CHECKS} squares a side: drawn with a nearest filter, sharp-edged squares
     * across the sphere; with a linear one, smooth ramps between them. Edges, not colours: a pack tints its colours.
     */
    private static final ResourceLocation CHECKER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_rendertype_checker");

    private static final int CHECKS = 8;
    /**
     * A step in brightness between two neighbouring pixels that is an edge, not a ramp across a square: a square is some
     * twenty-five pixels across in the picture, so a ramp from black to white climbs about ten a pixel.
     */
    private static final int EDGE_STEP = 32;
    /**
     * Edges per pixel in the middle of a checker sphere filtered linearly, at the most: 0.01 to 0.04 under the 22 packs,
     * filtered nearest 0.1 and more.
     */
    private static final double SPLIT_EDGES = 0.07;

    /** The two spheres of a split batch: this far to either side of the stand. */
    private static final double SPLIT_OFFSET = 1.3;
    /**
     * Textures of the render types asked for between them, nothing drawn with any: more than the 32 types Iris's batch
     * keeps a buffer each for.
     */
    private static final List<ResourceLocation> OTHER_TYPES = IntStream.range(0, 40)
            .mapToObj(
                    i -> ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_rendertype_other_" + i))
            .toList();

    private static final String STATE = "es.pack_rendertype.state";
    private static final String FLOOR = "es.pack_rendertype.floor";
    private static final String WEATHER_WAS = "es.pack_rendertype.weather_was";
    private static final String FLOOR_BUILT_SINCE = "es.pack_rendertype.floor_built_since";

    /** What the armour stand is drawn with. */
    private enum Draw {
        NONE,
        PLAIN,
        DISPLACED,
        /** A sphere as big as the pushed-out one, nothing pushed out, drawn in its place. */
        STAND_IN,
        UNLIT,
        TRANSLUCENT,
        /** The plain sphere through vanilla's entity render type with the same texture: the pack's own program. */
        VANILLA,
        /**
         * The checker material on two spheres, its render type asked for again after {@link #OTHER_TYPES} others in
         * between: Iris sets the type up once and draws the two buffers it ended up in one after the other.
         */
        SPLIT,
        /** The plain sphere as a block entity draws one, which a pack may light with another program. */
        BLOCK_ENTITY,
        VANILLA_BLOCK_ENTITY
    }

    /** What the entity listener and the steps share. Render thread. */
    private static final class State {
        final boolean far;
        final JsonObject out = new JsonObject();
        Draw draw = Draw.NONE;
        /** Times the armour stand was drawn since {@link #draw} last changed: in the picture, in the shadow pass. */
        int mainDraws;

        int shadowDraws;
        final Map<Draw, int[]> day = new EnumMap<>(Draw.class);
        final Map<Draw, int[]> night = new EnumMap<>(Draw.class);
        final JsonObject passes = new JsonObject();

        @Nullable
        Vec3 at;

        @Nullable
        Materials materials;

        State(boolean far) {
            this.far = far;
        }
    }

    /** Whether the scene is far from the world's origin, see {@link PackRenderTypeFarScenario}. */
    protected boolean far() {
        return false;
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
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        boolean far = far();
        State state = new State(far);
        var listener = listener(state);
        s.teardown("stop drawing the spheres, close the materials", ctx -> {
            NeoForge.EVENT_BUS.unregister(listener);
            if (state.materials != null) {
                state.materials.closeAll();
            }
        });
        s.teardownServer(
                "the armour stand gone", sc -> PackScenes.command(sc, "kill @e[type=armor_stand,name=" + PROBE + "]"));
        s.teardownServer("the floor gone", sc -> {
            int[] floor = sc.get(FLOOR);
            if (floor != null) {
                fill(sc, floor, 0, 0, "air");
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardownServer("the weather as it was", sc -> {
            boolean[] was = sc.get(WEATHER_WAS);
            if (was != null && (was[0] || was[1])) {
                PackScenes.command(sc, was[1] ? "weather thunder" : "weather rain");
            }
        });

        s.step("build the graphs and their materials", ctx -> {
            ctx.put(STATE, state);
            PackScenes.registerSolidTexture(PAINT, MAGENTA);
            registerChecker();
            state.materials = new Materials(ctx, far);
        });

        s.setGameMode(GameType.SPECTATOR).server("a stone floor in the air, clear weather at noon", sc -> {
            var player = sc.player();
            int x = far ? FAR_X : (int) Math.floor(player.getX()) + 400;
            int z = far ? FAR_Z : (int) Math.floor(player.getZ());
            for (int cx = (x - HALF) >> 4; cx <= (x + HALF) >> 4; cx++) {
                for (int cz = (z - HALF) >> 4; cz <= (z + HALF) >> 4; cz++) {
                    sc.level().getChunk(cx, cz);
                }
            }
            int[] floor = {x, sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + FLOOR_UP, z};
            sc.put(FLOOR, floor);
            fill(sc, floor, 0, 0, "stone");
            fill(sc, floor, 1, CLEAR, "air");
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set " + DAY);
            if (sc.get(WEATHER_WAS) == null) {
                sc.put(
                        WEATHER_WAS,
                        new boolean[] {sc.level().isRaining(), sc.level().isThundering()});
            }
            PackScenes.command(sc, "weather clear");
            double ground = floor[1] + 1;
            // facing south, +z: the stand ahead of the camera, the sphere drawn round its feet
            player.connection.teleport(x + 0.5, ground + EYE_UP - 1.62, z + 0.5, 0f, PITCH);
            PackScenes.command(
                    sc,
                    String.format(
                            Locale.ROOT,
                            "summon minecraft:armor_stand %.2f %.2f %.2f {Invisible:1b,NoGravity:1b,Invulnerable:1b,"
                                    + "CustomName:'\"%s\"'}",
                            x + 0.5,
                            ground + UP,
                            z + 0.5 + AHEAD,
                            PROBE));
        });
        s.timeoutMs(20_000)
                .waitUntil("the armour stand reaches the client", ctx -> probe(ctx) != null)
                .step("draw the spheres with it", ctx -> {
                    state.at = probe(ctx).position();
                    NeoForge.EVENT_BUS.addListener(RenderLivingEvent.Post.class, listener);
                    state.draw = Draw.PLAIN;
                })
                // a frame missing some of the floor is no reference: what changes against it reads as ours
                .timeoutMs(60_000)
                .waitUntil("the floor in view is built", ctx -> floorBuilt(ctx, state))
                .timeoutMs(120_000)
                .waitUntil("every variant the render types draw with built or failed", ctx -> state.materials.settled())
                .step("log what each came to", ctx -> {
                    JsonArray variants = state.materials.variants();
                    for (var v : variants) {
                        ctx.log(v.toString());
                    }
                    state.out.addProperty("pack", IrisCompat.packName());
                    state.out.add("variants", variants);
                    state.out.addProperty("packShadowsEntities", PackScenes.packShadowsEntities());
                });

        for (Draw draw : Draw.values()) {
            photograph(s, draw, true);
        }
        s.server("at night", sc -> PackScenes.command(sc, "time set " + NIGHT));
        for (Draw draw : List.of(Draw.NONE, Draw.PLAIN, Draw.VANILLA)) {
            photograph(s, draw, false);
        }

        s.step("close the unlit material: its variant stays while the same graph is asked for elsewhere", ctx -> {
            JsonObject json = state.materials.closeUnlit();
            ctx.log("closed the unlit material: " + json);
            state.out.add("release", json);
        });
        s.step("let the last surface of that graph go", ctx -> state.materials.releaseUnlitStatus())
                .timeoutMs(10_000)
                .waitUntil("a few frames went by", ctx -> ctx.attempt() >= 3)
                .step("see its program gone", ctx -> {
                    JsonObject json = state.out.getAsJsonObject("release");
                    json.addProperty("programFreedAfterLast", state.materials.unlitProgramFreed());
                    ctx.log("after the last release: " + json);
                });

        s.step("measure, and write down everything", ctx -> {
            measure(ctx, state);
            Path dir = Path.of(far ? "pack-rendertype-far" : "pack-rendertype");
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
    }

    private static void photograph(ScenarioBuilder s, Draw draw, boolean day) {
        String when = day ? "day" : "night";
        String what = draw.name().toLowerCase(Locale.ROOT);
        PackScenes.change(s, "draw " + what + " by " + when, ctx -> {
            State state = state(ctx);
            state.draw = draw;
            state.mainDraws = 0;
            state.shadowDraws = 0;
        });
        PackScenes.waitUntilStill(s, what + " by " + when)
                .step("photograph " + what + " by " + when, ctx -> {
                    State state = state(ctx);
                    (day ? state.day : state.night).put(draw, EsUiTest.screenSnapshot());
                    JsonObject passes = new JsonObject();
                    passes.addProperty("main", state.mainDraws);
                    passes.addProperty("shadow", state.shadowDraws);
                    state.passes.add(what + "_" + when, passes);
                })
                .screenshot("rendertype_" + what + "_" + when);
    }

    // ---- the graphs

    /** A graph with its two stages, drawn as entities are: the entity format, triangles. */
    private static RenderTypeGraph graph(boolean lit, RenderTypeGraph.Settings.BlendMode blend) {
        RenderTypeGraph graph = new RenderTypeGraph() {
            @Override
            protected void initializeDefaultEntityShader() {}

            @Override
            public boolean drawnWithShaderPackPrograms() {
                return true;
            }
        };
        // triangles: drawing the level, Iris gives every vertex of a quad the quad's face normal, which would tear the
        // sphere apart along its edges when the graph pushes the vertices out along their normals
        graph.setSettings(new RenderTypeGraph.Settings(
                VertexFormatPresets.ENTITY,
                RenderTypeGraph.Settings.VertexFormatMode.TRIANGLES,
                blend,
                RenderTypeGraph.Settings.DepthTest.LEQUAL,
                true,
                true,
                RenderTypeGraph.Settings.OutputTarget.MAIN,
                false,
                false,
                lit ? RenderTypeGraph.Settings.ShadingModel.LIT : RenderTypeGraph.Settings.ShadingModel.UNLIT));
        return graph;
    }

    /**
     * Lit: the texture times the tint, on vertices pushed out along their normal by the Displace value.
     *
     * @param far also times {@link #tiledIsRight}, colour and push alike: the sphere is black and as it was where the
     *            tiled world position is wrong, in the picture or in the shadow pass
     */
    private static RenderTypeGraph litGraph(boolean far) {
        RenderTypeGraph graph = graph(true, RenderTypeGraph.Settings.BlendMode.OPAQUE);
        VariableDeclarationModelBase cameraInTile =
                far ? exposed(graph, CAMERA_IN_TILE, RenderTypeGraphTypes.VEC3, new Vector3f()) : null;
        VariableDeclarationModelBase cameraTile =
                far ? exposed(graph, CAMERA_TILE, RenderTypeGraphTypes.VEC3, new Vector3f()) : null;
        VariableDeclarationModelBase displace = exposed(graph, "Displace", TypeHandles.FLOAT, 0f);
        NodeModel position = node(graph, PositionNode.class);
        ShaderGraphBuilder.option(position, "space", "object");
        NodeModel normal = node(graph, NormalNode.class);
        ShaderGraphBuilder.option(normal, "space", "object");
        NodeModel push = node(graph, MultiplyNode.class);
        wire(graph, push, "a", ShaderGraphBuilder.out(normal, "out"));
        wire(graph, push, "b", read(graph, displace));
        if (far) {
            push = times(graph, push, tiledIsRight(graph, cameraInTile, cameraTile));
        }
        NodeModel moved = node(graph, AddNode.class);
        wire(graph, moved, "a", ShaderGraphBuilder.out(position, "out"));
        wire(graph, moved, "b", ShaderGraphBuilder.out(push, "out"));
        wire(
                graph,
                block(graph, vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                ShaderGraphBuilder.out(moved, "out"));
        paint(graph, far ? tiledIsRight(graph, cameraInTile, cameraTile) : null);
        return graph;
    }

    /**
     * One where the Tiled World Position node gives the camera's tile, and a place in it no more than a hundredth of a
     * block off the camera's place plus the offset from the camera; zero elsewhere. The two values are the material's,
     * worked out in doubles.
     */
    private static NodeModel tiledIsRight(
            RenderTypeGraph graph, VariableDeclarationModelBase cameraInTile, VariableDeclarationModelBase cameraTile) {
        NodeModel tiled = node(graph, TiledWorldPositionNode.class);
        NodeModel relative = node(graph, PositionNode.class);
        ShaderGraphBuilder.option(relative, "space", "camera_relative");
        NodeModel check = node(graph, ExpressionNode.class);
        ShaderGraphBuilder.option(
                check,
                ExpressionNode.OPTION,
                ExpressionNode.toJson(new ExpressionNode.ExpressionSpec(
                        Stream.of("position", "tile", "relative", "cameraInTile", "cameraTile")
                                .map(name -> new ExpressionNode.PortSpec(name, "VEC3"))
                                .toList(),
                        List.of(new ExpressionNode.PortSpec("right", "VEC3")),
                        "right = vec3(step(length(tile - cameraTile), 0.5)"
                                + " * step(length(position - relative - cameraInTile), 0.01));")));
        wire(graph, check, "position", ShaderGraphBuilder.out(tiled, "position"));
        wire(graph, check, "tile", ShaderGraphBuilder.out(tiled, "tile"));
        wire(graph, check, "relative", ShaderGraphBuilder.out(relative, "out"));
        wire(graph, check, "cameraInTile", read(graph, cameraInTile));
        wire(graph, check, "cameraTile", read(graph, cameraTile));
        return check;
    }

    private static NodeModel times(RenderTypeGraph graph, NodeModel value, NodeModel right) {
        NodeModel product = node(graph, MultiplyNode.class);
        wire(graph, product, "a", ShaderGraphBuilder.out(value, "out"));
        wire(graph, product, "b", ShaderGraphBuilder.out(right, "right"));
        return product;
    }

    private static RenderTypeGraph unlitGraph() {
        RenderTypeGraph graph = graph(false, RenderTypeGraph.Settings.BlendMode.OPAQUE);
        paint(graph, null);
        return graph;
    }

    /** Lit and translucent: the paint, as opaque as the Opacity value. */
    private static RenderTypeGraph translucentGraph() {
        RenderTypeGraph graph = graph(true, RenderTypeGraph.Settings.BlendMode.TRANSLUCENT);
        paint(graph, null);
        VariableDeclarationModelBase opacity = exposed(graph, "Opacity", TypeHandles.FLOAT, 1f);
        wire(graph, block(graph, fragmentStage(graph), FragmentAlphaBlock.class), "alpha", read(graph, opacity));
        return graph;
    }

    /**
     * Base colour = the Albedo texture times the Tint, which is black unless a material sets it.
     *
     * @param right times its {@code right} too, or null
     */
    private static void paint(RenderTypeGraph graph, @Nullable NodeModel right) {
        VariableDeclarationModelBase albedo = exposed(
                graph, "Albedo", RenderTypeGraphTypes.SAMPLER2D, RenderTypeGraphTypes.Sampler2DValue.defaultValue());
        VariableDeclarationModelBase tint = exposed(graph, "Tint", RenderTypeGraphTypes.VEC4, new Vector4f(0, 0, 0, 1));
        NodeModel sample = node(graph, SamplerTexture2DNode.class);
        wire(graph, sample, "sampler", read(graph, albedo));
        NodeModel tinted = node(graph, MultiplyNode.class);
        wire(graph, tinted, "a", ShaderGraphBuilder.out(sample, "color"));
        wire(graph, tinted, "b", read(graph, tint));
        if (right != null) {
            tinted = times(graph, tinted, right);
        }
        wire(
                graph,
                block(graph, fragmentStage(graph), FragmentBaseColorBlock.class),
                "color",
                ShaderGraphBuilder.out(tinted, "out"));
    }

    // what ShaderGraphBuilder does for an entity studio graph, for KilaGraph's own

    private static ContextNodeModel vertexStage(RenderTypeGraph graph) {
        return (ContextNodeModel) graph.getVertexStageModel();
    }

    private static ContextNodeModel fragmentStage(RenderTypeGraph graph) {
        return (ContextNodeModel) graph.getFragmentStageModel();
    }

    private static NodeModel node(RenderTypeGraph graph, Class<? extends Node> type) {
        var data = new GraphNodeCreationData(graph.graphModel, new Vector2f(), SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, type);
    }

    private static NodeModel block(RenderTypeGraph graph, ContextNodeModel stage, Class<? extends BlockNode> type) {
        BlockNode node;
        try {
            node = type.getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        var block = new CustomBlockNodeModelImpl();
        block.setGraphModel(graph.graphModel);
        block.setSpawnFlags(SpawnFlags.DEFAULT);
        block.initCustomNode(node);
        block.setContextNodeModel(stage);
        block.onCreateNode();
        stage.insertBlock(block, -1);
        return block;
    }

    private static VariableDeclarationModelBase exposed(
            RenderTypeGraph graph, String name, TypeHandle type, Object defaultValue) {
        var variable = (VariableDeclarationModelBase)
                graph.graphModel.createVariable(name, type, defaultValue, VariableKind.INPUT);
        variable.setScope(VariableScope.EXPOSED);
        return variable;
    }

    private static PortModel read(RenderTypeGraph graph, VariableDeclarationModelBase variable) {
        return graph.graphModel
                .createVariableNode(variable, new Vector2f(), null, null)
                .getOutputPort();
    }

    private static void wire(RenderTypeGraph graph, NodeModel to, String input, PortModel from) {
        PortModel port = to.getInputsById().get(input);
        if (port == null || from == null) {
            throw new IllegalArgumentException("no input " + input + " or nothing to wire into it");
        }
        graph.graphModel.createWire(port, from);
    }

    // ---- the materials, and the variants they draw with

    /**
     * The four materials, and a surface of each graph's own with the same content, which shares their variants: what
     * they came to, asked without drawing. Made only once a pack is known to be in use: it names Iris's types.
     */
    private static final class Materials {
        final RenderTypeGraphMaterial displaced;
        final RenderTypeGraphMaterial plain;
        final RenderTypeGraphMaterial unlit;
        final RenderTypeGraphMaterial translucent;
        /** The lit graph on the checker texture, filtered linearly: the material's sampler, not the texture's own. */
        final RenderTypeGraphMaterial checker;

        final PackSurface litStatus;
        final PackSurface translucentStatus;

        @Nullable
        PackSurface unlitStatus;

        boolean unlitClosed;
        int unlitProgram;

        /** @param far the lit graph checks the tiled world position, see {@link #litGraph} */
        Materials(TestContext ctx, boolean far) {
            RenderTypeGraph lit = litGraph(far);
            RenderTypeGraph unlitGraph = unlitGraph();
            RenderTypeGraph translucentGraph = translucentGraph();
            displaced = material(ctx, "lit", lit);
            plain = material(ctx, "lit", lit);
            unlit = material(ctx, "unlit", unlitGraph);
            translucent = material(ctx, "translucent", translucentGraph);
            checker = material(ctx, "lit", lit);
            paint(ctx, displaced);
            paint(ctx, plain);
            paint(ctx, unlit);
            paint(ctx, translucent);
            paint(ctx, checker);
            ctx.require(
                    "the material samples the checker linearly",
                    checker.setSampler(
                            "Albedo",
                            new RenderTypeGraphTypes.Sampler2DValue(
                                    CHECKER.toString(),
                                    RenderTypeGraphTypes.SamplerMode.CUSTOM,
                                    RenderTypeGraphTypes.SamplerFilter.LINEAR,
                                    RenderTypeGraphTypes.SamplerAddress.CLAMP,
                                    false)));
            ctx.require("the checker material sets nothing pushed out", checker.setUniform("Displace", 0f));
            // dim: a pack's glowing-eyes program may boost what it draws (BSL: gamma, times 4, tone mapped), and a
            // bright
            // magenta comes out nearly white, green and all, opaque or not
            ctx.require(
                    "the unlit material sets a dim tint", unlit.setUniform("Tint", new Vector4f(0.3f, 0.3f, 0.3f, 1)));
            ctx.require("the material sets how far out", displaced.setUniform("Displace", DISPLACE));
            ctx.require("the material sets nothing pushed out", plain.setUniform("Displace", 0f));
            ctx.require("the material sets its opacity", translucent.setUniform("Opacity", OPACITY));
            // what the materials' render types build their variants from: the same content, so the same variants; an
            // unlit graph's draw with their own blend (PackRenderType)
            litStatus = PackSurface.of(surface(ctx, "lit", lit), false);
            unlitStatus = PackSurface.of(surface(ctx, "unlit", unlitGraph), true);
            translucentStatus = PackSurface.of(surface(ctx, "translucent", translucentGraph), false);
        }

        /** Tells the far lit graph the camera's tile and its place in it, worked out in doubles. */
        void followCamera() {
            Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            int size = TiledWorldPositionNode.DEFAULT_SIZE;
            Vector3f tile =
                    new Vector3f((float) Math.floor(camera.x / size), (float) Math.floor(camera.y / size), (float)
                            Math.floor(camera.z / size));
            Vector3f inTile = new Vector3f(
                    (float) (camera.x - tile.x * (double) size), (float) (camera.y - tile.y * (double) size), (float)
                            (camera.z - tile.z * (double) size));
            for (RenderTypeGraphMaterial material : List.of(displaced, plain, checker)) {
                material.setUniform(CAMERA_TILE, tile);
                material.setUniform(CAMERA_IN_TILE, inTile);
            }
        }

        private static RenderTypeGraphMaterial material(TestContext ctx, String what, RenderTypeGraph graph) {
            RenderTypeGraphMaterial material = RenderTypeFactory.createMaterial(graph);
            ctx.require("the " + what + " graph compiles", material != null);
            return material;
        }

        private static void paint(TestContext ctx, RenderTypeGraphMaterial material) {
            ctx.require("the material sets its tint", material.setUniform("Tint", new Vector4f(1, 1, 1, 1)));
            ctx.require("the material sets its texture", material.setTexture("Albedo", PAINT));
        }

        private static CompiledSurface surface(TestContext ctx, String what, RenderTypeGraph graph) {
            CompiledSurface surface = graph.createCompiler().compileSurface();
            ctx.require(
                    "the " + what + " graph compiles for a pack's program",
                    surface.stageErrors().isEmpty());
            return surface;
        }

        /** Each graph against the keys its render type draws with, in the picture and the shadow pass. */
        private List<Object[]> asked() {
            List<Object[]> asked = new ArrayList<>();
            asked.add(new Object[] {"lit", litStatus, ShaderKey.ENTITIES_SOLID});
            asked.add(new Object[] {"lit", litStatus, ShaderKey.SHADOW_ENTITIES_CUTOUT});
            asked.add(new Object[] {"lit", litStatus, ShaderKey.BLOCK_ENTITY_DIFFUSE});
            asked.add(new Object[] {"lit", litStatus, ShaderKey.SHADOW_BLOCK});
            asked.add(new Object[] {"translucent", translucentStatus, ShaderKey.ENTITIES_TRANSLUCENT});
            asked.add(new Object[] {"translucent", translucentStatus, ShaderKey.SHADOW_ENTITIES_CUTOUT});
            if (unlitStatus != null) {
                asked.add(new Object[] {"unlit", unlitStatus, ShaderKey.ENTITIES_EYES});
                asked.add(new Object[] {"unlit", unlitStatus, ShaderKey.SHADOW_ENTITIES_CUTOUT});
            }
            return asked;
        }

        private static PackVariant variant(Object[] asked) {
            return ((PackSurface) asked[1]).status(PackProgramKey.of((ShaderKey) asked[2]));
        }

        boolean settled() {
            for (Object[] a : asked()) {
                if (variant(a).status() == PackVariant.Status.PENDING) {
                    return false;
                }
            }
            return true;
        }

        JsonArray variants() {
            JsonArray out = new JsonArray();
            for (Object[] a : asked()) {
                PackVariant v = variant(a);
                JsonObject json = new JsonObject();
                json.addProperty("graph", (String) a[0]);
                json.addProperty("key", ((ShaderKey) a[2]).name());
                json.addProperty("status", v.status().name());
                json.addProperty("name", v.name());
                json.addProperty("error", v.error() == null ? "" : v.error());
                json.addProperty("linkedInBackground", v.timings().linkedInBackground());
                out.add(json);
            }
            return out;
        }

        /** Closes the unlit material: its program stays, a surface of the same content still being alive. */
        JsonObject closeUnlit() {
            JsonObject json = new JsonObject();
            PackVariant eyes =
                    unlitStatus == null ? null : unlitStatus.status(PackProgramKey.of(ShaderKey.ENTITIES_EYES));
            unlitProgram = eyes != null && eyes.shader() != null ? eyes.shader().getId() : 0;
            unlitClosed = true;
            unlit.close();
            json.addProperty("program", unlitProgram);
            json.addProperty("programKeptWhileUsed", unlitProgram != 0 && GL20.glIsProgram(unlitProgram));
            return json;
        }

        void releaseUnlitStatus() {
            if (unlitStatus != null) {
                unlitStatus.release();
                unlitStatus = null;
            }
        }

        boolean unlitProgramFreed() {
            return unlitProgram != 0 && !GL20.glIsProgram(unlitProgram);
        }

        void closeAll() {
            displaced.close();
            plain.close();
            unlit.close();
            translucent.close();
            checker.close();
            litStatus.release();
            translucentStatus.release();
            releaseUnlitStatus();
        }

        static boolean inShadowPass() {
            return ShadowRenderer.ACTIVE;
        }

        /** The buffers Iris hands a block entity's renderer. */
        static MultiBufferSource asBlockEntity(MultiBufferSource buffers) {
            return type -> buffers.getBuffer(OuterWrappedRenderType.wrapExactlyOnce(
                    "iris:is_block_entity", type, BlockEntityRenderStateShard.INSTANCE));
        }
    }

    // ---- drawing

    @Nullable
    private static Entity probe(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (isProbe(entity)) {
                return entity;
            }
        }
        return null;
    }

    private static boolean isProbe(Entity entity) {
        Component name = entity.getCustomName();
        return name != null && PROBE.equals(name.getString());
    }

    // the event's class is generic: the bus takes it raw
    @SuppressWarnings("rawtypes")
    private static Consumer<RenderLivingEvent.Post> listener(State state) {
        return event -> onEntity(state, event);
    }

    /** As another mod would: the render type's buffer from the source the entity is drawn into, in either pass. */
    private static void onEntity(State state, RenderLivingEvent.Post<?, ?> event) {
        Materials m = state.materials;
        if (m == null || state.draw == Draw.NONE || !isProbe(event.getEntity())) {
            return;
        }
        if (Materials.inShadowPass()) {
            state.shadowDraws++;
        } else {
            state.mainDraws++;
        }
        if (state.far) {
            m.followCamera();
        }
        int light = state.draw == Draw.UNLIT ? LightTexture.FULL_BRIGHT : event.getPackedLight();
        MultiBufferSource buffers = event.getMultiBufferSource();
        PoseStack pose = event.getPoseStack();
        if (state.draw == Draw.BLOCK_ENTITY || state.draw == Draw.VANILLA_BLOCK_ENTITY) {
            buffers = Materials.asBlockEntity(buffers);
        }
        if (state.draw == Draw.VANILLA || state.draw == Draw.VANILLA_BLOCK_ENTITY) {
            // vanilla's entity render types take quads
            quadSphere(buffers.getBuffer(RenderType.entitySolid(PAINT)), pose.last(), light);
            return;
        }
        if (state.draw == Draw.SPLIT) {
            RenderType checker = m.checker.renderType();
            sphereAt(buffers.getBuffer(checker), pose, -SPLIT_OFFSET, light);
            // Iris's batch keeps a buffer for each of the last 32 types asked for: the checker's goes to one of these,
            // and it gets another when asked for again
            for (ResourceLocation other : OTHER_TYPES) {
                buffers.getBuffer(RenderType.entityCutout(other));
            }
            sphereAt(buffers.getBuffer(checker), pose, SPLIT_OFFSET, light);
            return;
        }
        RenderTypeGraphMaterial material;
        float radius = RADIUS;
        switch (state.draw) {
            case DISPLACED -> material = m.displaced;
            case STAND_IN -> {
                // a sphere that size with nothing pushed out: what the pushed-out one should look like, and shade
                material = m.plain;
                radius = RADIUS + DISPLACE;
            }
            case UNLIT -> material = m.unlitClosed ? null : m.unlit;
            case TRANSLUCENT -> material = m.translucent;
            default -> material = m.plain;
        }
        if (material == null) {
            return;
        }
        sphere(buffers.getBuffer(material.renderType()), pose.last(), radius, light);
    }

    private static void sphereAt(VertexConsumer buffer, PoseStack pose, double dx, int light) {
        pose.pushPose();
        pose.translate(dx, 0, 0);
        sphere(buffer, pose.last(), RADIUS, light);
        pose.popPose();
    }

    /** Its own filter is nearest (a dynamic texture is uploaded unblurred): linear comes from the material only. */
    private static void registerChecker() {
        NativeImage image = new NativeImage(CHECKS, CHECKS, true);
        for (int y = 0; y < CHECKS; y++) {
            for (int x = 0; x < CHECKS; x++) {
                image.setPixelRGBA(x, y, (x + y) % 2 == 0 ? 0xFFFFFFFF : 0xFF000000);
            }
        }
        Minecraft.getInstance().getTextureManager().register(CHECKER, new DynamicTexture(image));
    }

    /**
     * Whether the floor under the sphere is built and nothing more is waiting to be, for a second on end. Sodium builds
     * only the sections in view (the floor behind the camera never is), and its queue can stand empty for a frame
     * before it schedules the next ones.
     */
    private static boolean floorBuilt(TestContext ctx, State state) {
        Vec3 at = state.at;
        var renderer = Minecraft.getInstance().levelRenderer;
        boolean built = at != null
                && renderer.isSectionCompiled(BlockPos.containing(at.x, at.y - UP - 1, at.z))
                && renderer.hasRenderedAllSections();
        long now = System.currentTimeMillis();
        Long since = ctx.get(FLOOR_BUILT_SINCE);
        if (!built) {
            ctx.state().remove(FLOOR_BUILT_SINCE);
            return false;
        }
        if (since == null) {
            ctx.put(FLOOR_BUILT_SINCE, now);
            return false;
        }
        return now - since >= 1000;
    }

    /** Round the entity's feet, counter-clockwise from outside. */
    private static void sphere(VertexConsumer buffer, PoseStack.Pose pose, float radius, int light) {
        int segs = 32;
        int rings = 20;
        for (int r = 0; r < rings; r++) {
            for (int g = 0; g < segs; g++) {
                vertex(buffer, pose, radius, light, r, g, rings, segs);
                vertex(buffer, pose, radius, light, r, g + 1, rings, segs);
                vertex(buffer, pose, radius, light, r + 1, g + 1, rings, segs);
                vertex(buffer, pose, radius, light, r, g, rings, segs);
                vertex(buffer, pose, radius, light, r + 1, g + 1, rings, segs);
                vertex(buffer, pose, radius, light, r + 1, g, rings, segs);
            }
        }
    }

    /** The same sphere as quads, wound the same way. */
    private static void quadSphere(VertexConsumer buffer, PoseStack.Pose pose, int light) {
        int segs = 32;
        int rings = 20;
        for (int r = 0; r < rings; r++) {
            for (int g = 0; g < segs; g++) {
                vertex(buffer, pose, RADIUS, light, r, g, rings, segs);
                vertex(buffer, pose, RADIUS, light, r, g + 1, rings, segs);
                vertex(buffer, pose, RADIUS, light, r + 1, g + 1, rings, segs);
                vertex(buffer, pose, RADIUS, light, r + 1, g, rings, segs);
            }
        }
    }

    private static void vertex(
            VertexConsumer buffer, PoseStack.Pose pose, float radius, int light, int r, int g, int rings, int segs) {
        double theta = Math.PI * r / rings;
        double phi = 2 * Math.PI * g / segs;
        float nx = (float) (Math.sin(theta) * Math.cos(phi));
        float ny = (float) Math.cos(theta);
        float nz = (float) (Math.sin(theta) * Math.sin(phi));
        buffer.addVertex(pose, nx * radius, ny * radius, nz * radius)
                .setColor(0xFFFFFFFF)
                .setUv((float) g / segs, (float) r / rings)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }

    // ---- measuring

    private static void measure(TestContext ctx, State state) {
        Vec3 at = state.at;
        int[] none = state.day.get(Draw.NONE);
        int pixels = none.length;
        JsonObject json = new JsonObject();
        json.add("passes", state.passes);

        boolean[] middle = inside(ctx, pixels, at, RADIUS * 0.6f);
        for (Draw draw : List.of(
                Draw.PLAIN,
                Draw.DISPLACED,
                Draw.STAND_IN,
                Draw.UNLIT,
                Draw.TRANSLUCENT,
                Draw.VANILLA,
                Draw.BLOCK_ENTITY,
                Draw.VANILLA_BLOCK_ENTITY)) {
            String name = draw.name().toLowerCase(Locale.ROOT);
            int[] frame = state.day.get(draw);
            float radius = draw == Draw.STAND_IN || draw == Draw.DISPLACED ? RADIUS + DISPLACE : RADIUS;
            boolean[] seen = PackScenes.within(ctx, PackScenes.mask(frame, none), at, radius);
            json.addProperty(name + "Pixels", PackScenes.count(seen));
            json.addProperty(name + "Magenta", magentaShare(frame, middle));
            json.addProperty(name + "Green", meanGreen(frame, middle));
        }
        json.addProperty("floorGreenBehind", meanGreen(none, middle));

        // lit by the pack: the plain sphere's middle, night against day, as the pack's own entity program has it
        json.addProperty("plainLuminanceDay", PackScenes.luminance(state.day.get(Draw.PLAIN), middle));
        json.addProperty("plainLuminanceNight", PackScenes.luminance(state.night.get(Draw.PLAIN), middle));
        json.addProperty("vanillaLuminanceDay", PackScenes.luminance(state.day.get(Draw.VANILLA), middle));
        json.addProperty("vanillaLuminanceNight", PackScenes.luminance(state.night.get(Draw.VANILLA), middle));
        json.addProperty("blockEntityLuminance", PackScenes.luminance(state.day.get(Draw.BLOCK_ENTITY), middle));
        json.addProperty(
                "vanillaBlockEntityLuminance", PackScenes.luminance(state.day.get(Draw.VANILLA_BLOCK_ENTITY), middle));
        json.addProperty("floorLuminanceDay", PackScenes.luminance(none, middle));
        json.addProperty("floorLuminanceNight", PackScenes.luminance(state.night.get(Draw.NONE), middle));

        // a batch split in two: the checker ramped by the material's linear filter in both, not in the first only
        int[] split = state.day.get(Draw.SPLIT);
        int width = ctx.mc().getMainRenderTarget().width;
        for (int side = 0; side < 2; side++) {
            Vec3 centre = at.add(side == 0 ? -SPLIT_OFFSET : SPLIT_OFFSET, 0, 0);
            String name = side == 0 ? "splitLeft" : "splitRight";
            json.addProperty(
                    name + "Pixels",
                    PackScenes.count(PackScenes.within(ctx, PackScenes.mask(split, none), centre, RADIUS)));
            json.addProperty(name + "Edges", edgeShare(split, width, inside(ctx, pixels, centre, RADIUS)));
        }

        // shadows: what got darker against nothing drawn, away from the biggest sphere's own outline
        boolean[] sphere = inside(ctx, pixels, at, RADIUS + DISPLACE);
        boolean[] outline = PackScenes.within(ctx, all(pixels), at, RADIUS + DISPLACE);
        boolean[] plainShadow = shadow(state.day.get(Draw.PLAIN), none, outline);
        boolean[] displacedShadow = shadow(state.day.get(Draw.DISPLACED), none, outline);
        boolean[] standInShadow = shadow(state.day.get(Draw.STAND_IN), none, outline);
        boolean[] vanillaShadow = shadow(state.day.get(Draw.VANILLA), none, outline);
        json.addProperty("plainShadow", PackScenes.count(plainShadow));
        json.addProperty("vanillaShadow", PackScenes.count(vanillaShadow));
        json.addProperty(
                "plainVanillaShadowOverlap",
                overlap(state.day.get(Draw.PLAIN), state.day.get(Draw.VANILLA), none, plainShadow, vanillaShadow));
        json.addProperty("displacedShadow", PackScenes.count(displacedShadow));
        json.addProperty("standInShadow", PackScenes.count(standInShadow));
        json.addProperty(
                "displacedStandInShadowOverlap",
                overlap(
                        state.day.get(Draw.DISPLACED),
                        state.day.get(Draw.STAND_IN),
                        none,
                        displacedShadow,
                        standInShadow));
        // and the picture: the pushed-out sphere against the one that size, as batch 2 measured the variant itself
        json.addProperty(
                "standInDifference", difference(state.day.get(Draw.DISPLACED), state.day.get(Draw.STAND_IN), sphere));
        ctx.log("measured: " + json);
        state.out.add("measured", json);
    }

    private static boolean[] all(int pixels) {
        boolean[] everywhere = new boolean[pixels];
        Arrays.fill(everywhere, true);
        return everywhere;
    }

    /** Well inside a sphere's outline on the screen ({@link PackScenes#within} reaches 1.25 times the radius). */
    private static boolean[] inside(TestContext ctx, int pixels, Vec3 at, float radius) {
        return PackScenes.within(ctx, all(pixels), at, radius * 0.6);
    }

    /** Darker than without, by more than dithering and drift, and not where the sphere itself is. */
    private static boolean[] shadow(int[] with, int[] without, boolean[] outline) {
        boolean[] shadow = new boolean[Math.min(with.length, without.length)];
        for (int i = 0; i < shadow.length; i++) {
            shadow[i] = !outline[i]
                    && PackScenes.luminance(with[i]) + PackScenes.TOLERANCE < PackScenes.luminance(without[i]);
        }
        return shadow;
    }

    /**
     * Both against either, by how much darker each frame is than nothing drawn, over the pixels either shadow covers:
     * 1 when the two shadows are the same. Weighed so that a faint shadow over a textured floor (Bliss), whose pixels
     * pass and fail the cut from one frame to the next, still compares by where it is dark.
     */
    private static double overlap(int[] a, int[] b, int[] none, boolean[] shadowA, boolean[] shadowB) {
        long both = 0;
        long either = 0;
        for (int i = 0; i < shadowA.length && i < shadowB.length; i++) {
            if (shadowA[i] || shadowB[i]) {
                int base = PackScenes.luminance(none[i]);
                int darkA = Math.max(0, base - PackScenes.luminance(a[i]));
                int darkB = Math.max(0, base - PackScenes.luminance(b[i]));
                both += Math.min(darkA, darkB);
                either += Math.max(darkA, darkB);
            }
        }
        return either == 0 ? 0 : (double) both / either;
    }

    /** The mean luminance difference over the mask, pixel by pixel. */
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

    /**
     * Edges per pixel of the mask: a pixel brighter or darker than the next one across or down by {@link #EDGE_STEP}
     * or more. The checker filtered linearly is ramps with next to none; filtered nearest, a square's every side is one.
     */
    private static double edgeShare(int[] frame, int width, boolean[] mask) {
        int edges = 0;
        int total = 0;
        for (int i = 0; i < mask.length && i < frame.length; i++) {
            if (!mask[i]) {
                continue;
            }
            total++;
            int here = PackScenes.luminance(frame[i]);
            int right = i + 1;
            if (right % width != 0
                    && right < mask.length
                    && mask[right]
                    && Math.abs(here - PackScenes.luminance(frame[right])) >= EDGE_STEP) {
                edges++;
            }
            int below = i + width;
            if (below < mask.length
                    && mask[below]
                    && Math.abs(here - PackScenes.luminance(frame[below])) >= EDGE_STEP) {
                edges++;
            }
        }
        return total == 0 ? 0 : (double) edges / total;
    }

    private static double meanGreen(int[] frame, boolean[] mask) {
        long sum = 0;
        int count = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                sum += PackScenes.green(frame[i]);
                count++;
            }
        }
        return count == 0 ? 0 : (double) sum / count;
    }

    private static void checks(ScenarioBuilder s) {
        s.group("doc 85 base one, KilaGraph's render type under this pack", g -> g.check(
                        "every variant the render types draw with builds, where the pack has the program", ctx -> {
                            List<String> failed = new ArrayList<>();
                            for (var element : state(ctx).out.getAsJsonArray("variants")) {
                                JsonObject v = element.getAsJsonObject();
                                if (!"READY".equals(v.get("status").getAsString())
                                        && !v.get("error").getAsString().startsWith("the pack has no")) {
                                    failed.add(v.toString());
                                }
                            }
                            ctx.log("failed " + failed);
                            return failed.isEmpty();
                        })
                .check("it draws through the pack's program, with the material's tint and texture", ctx -> {
                    JsonObject m = measured(ctx);
                    // the material's own program draws nothing under a pack: seen at all is the variant
                    return m.get("plainPixels").getAsInt() > SEEN
                            && m.get("plainMagenta").getAsDouble() > 0.6;
                })
                .check("the pack lights it as it lights its own entity", ctx -> {
                    JsonObject m = measured(ctx);
                    ctx.log(String.format(
                            Locale.ROOT,
                            "brightness by day / night: the lit sphere %.1f / %.1f, the same sphere drawn as a vanilla"
                                    + " entity %.1f / %.1f, the floor behind %.1f / %.1f",
                            m.get("plainLuminanceDay").getAsDouble(),
                            m.get("plainLuminanceNight").getAsDouble(),
                            m.get("vanillaLuminanceDay").getAsDouble(),
                            m.get("vanillaLuminanceNight").getAsDouble(),
                            m.get("floorLuminanceDay").getAsDouble(),
                            m.get("floorLuminanceNight").getAsDouble()));
                    // a pack lights its entities its own way (Revoxelation's brighter by night than by day): the
                    // reference is its entity program with the same texture, not the floor
                    return m.get("vanillaPixels").getAsInt() > SEEN && litAlike(m, "Day") && litAlike(m, "Night");
                })
                .check("and as its own block entity when it is one", ctx -> {
                    JsonObject m = measured(ctx);
                    double ours = m.get("blockEntityLuminance").getAsDouble();
                    double vanilla = m.get("vanillaBlockEntityLuminance").getAsDouble();
                    ctx.log(String.format(Locale.ROOT, "brightness by day: %.1f, a vanilla one %.1f", ours, vanilla));
                    return m.get("block_entityPixels").getAsInt() > SEEN
                            && m.get("block_entityMagenta").getAsDouble() > 0.6
                            && alike(ours, vanilla);
                })
                .check("its vertices are pushed out, per material", ctx -> {
                    JsonObject m = measured(ctx);
                    double ratio = m.get("displacedPixels").getAsDouble()
                            / Math.max(1, m.get("plainPixels").getAsDouble());
                    ctx.log(String.format(
                            Locale.ROOT,
                            "pushed out / plain area %.2f, expected about %.2f",
                            ratio,
                            Math.pow((RADIUS + DISPLACE) / RADIUS, 2)));
                    return ratio > 1.4;
                })
                .check(
                        "a translucent graph draws too",
                        ctx -> measured(ctx).get("translucentPixels").getAsInt() > SEEN)
                .check("an unlit graph keeps its own blend, not the glowing eyes' additive one", ctx -> {
                    JsonObject m = measured(ctx);
                    double behind = m.get("floorGreenBehind").getAsDouble();
                    double unlit = m.get("unlitGreen").getAsDouble();
                    ctx.log(String.format(
                            Locale.ROOT,
                            "green over the unlit magenta sphere %.1f, over the floor behind it %.1f",
                            unlit,
                            behind));
                    if (m.get("unlitPixels").getAsInt() <= SEEN) {
                        return false;
                    }
                    if (behind < 40) {
                        ctx.log("not judged: the floor behind is too dark to show through");
                        return true;
                    }
                    // added onto the floor, its green would be the floor's: opaque dim magenta has next to none
                    return unlit < behind * 0.5;
                })
                .check("it casts a shadow where the pack's own entity does", ctx -> {
                    JsonObject m = measured(ctx);
                    JsonObject passes = state(ctx).passes.getAsJsonObject("plain_day");
                    int plain = m.get("plainShadow").getAsInt();
                    int vanilla = m.get("vanillaShadow").getAsInt();
                    double overlap = m.get("plainVanillaShadowOverlap").getAsDouble();
                    ctx.log(String.format(
                            Locale.ROOT,
                            "the stand drawn in the shadow pass %s times; shadow pixels: the lit sphere %d, the same"
                                    + " sphere drawn as a vanilla entity %d, overlap %.2f",
                            passes.get("shadow"),
                            plain,
                            vanilla,
                            overlap));
                    if (vanilla <= SHADOW_SEEN) {
                        ctx.log("not judged: the pack shows no shadow of its own entity here");
                        return true;
                    }
                    // light bounced off the sphere may brighten its shadow's edge, and not as much off the other
                    return passes.get("shadow").getAsInt() > 0 && plain > vanilla * 0.6 && overlap > 0.7;
                })
                .check("its shadow is pushed out as the picture is", ctx -> {
                    JsonObject m = measured(ctx);
                    int plain = m.get("plainShadow").getAsInt();
                    int displaced = m.get("displacedShadow").getAsInt();
                    int standIn = m.get("standInShadow").getAsInt();
                    double overlap = m.get("displacedStandInShadowOverlap").getAsDouble();
                    ctx.log(String.format(
                            Locale.ROOT,
                            "shadow pixels: plain %d, pushed out %d, the same size drawn %d; pushed out and that one"
                                    + " overlap %.2f",
                            plain,
                            displaced,
                            standIn,
                            overlap));
                    if (m.get("vanillaShadow").getAsInt() <= SHADOW_SEEN || plain <= SHADOW_SEEN) {
                        ctx.log("not judged: no shadow to compare");
                        return true;
                    }
                    return overlap > 0.7 && displaced > plain * 1.2;
                })
                .check("a batch drawn in two keeps the material's texture filter in both", ctx -> {
                    JsonObject m = measured(ctx);
                    double left = m.get("splitLeftEdges").getAsDouble();
                    double right = m.get("splitRightEdges").getAsDouble();
                    ctx.log(String.format(
                            Locale.ROOT,
                            "edges per pixel over the checker, filtered linearly: left %.3f, right %.3f (%d and %d"
                                    + " pixels)",
                            left,
                            right,
                            m.get("splitLeftPixels").getAsInt(),
                            m.get("splitRightPixels").getAsInt()));
                    // alike, the nearest one having several times the edges; and both few (a pack that sharpens its
                    // picture, Derivative, has the most)
                    return m.get("splitLeftPixels").getAsInt() > SEEN
                            && m.get("splitRightPixels").getAsInt() > SEEN
                            && Math.max(left, right) <= 1.5 * Math.min(left, right) + 0.01
                            && Math.max(left, right) < SPLIT_EDGES;
                })
                .check("closing a material frees its variant once nothing else draws that graph", ctx -> {
                    JsonObject release = state(ctx).out.getAsJsonObject("release");
                    return release.get("programKeptWhileUsed").getAsBoolean()
                            && release.get("programFreedAfterLast").getAsBoolean();
                }));
    }

    /** The lit sphere as bright as the vanilla one, give or take a tenth (six levels in the dark). */
    private static boolean litAlike(JsonObject m, String when) {
        return alike(
                m.get("plainLuminance" + when).getAsDouble(),
                m.get("vanillaLuminance" + when).getAsDouble());
    }

    private static boolean alike(double ours, double vanilla) {
        return Math.abs(ours - vanilla) <= Math.max(6, vanilla * 0.1);
    }

    private static JsonObject measured(TestContext ctx) {
        return state(ctx).out.getAsJsonObject("measured");
    }

    private static State state(TestContext ctx) {
        return ctx.get(STATE);
    }

    private static void fill(ServerContext sc, int[] floor, int from, int to, String block) {
        PackScenes.command(
                sc,
                "fill " + (floor[0] - HALF) + " " + (floor[1] + from) + " " + (floor[2] - HALF) + " "
                        + (floor[0] + HALF) + " " + (floor[1] + to) + " " + (floor[2] + HALF) + " minecraft:"
                        + block);
    }
}
