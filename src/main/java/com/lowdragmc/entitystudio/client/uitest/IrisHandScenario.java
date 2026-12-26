package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.ShadingModel;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariants;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pathways.HandRenderer;
import net.irisshaders.iris.pipeline.ShaderRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A body's first-person layer under a shader pack</b> (doc 67 §6.4, doc 85): drawn among Minecraft's hands, so with
 * the pack's program for hands, which knows how near the eye their depth is squeezed. Graphs there look as the {@code
 * es:} shader each repeats; world space there is the world's, whichever way the eyes look; and the body is drawn once,
 * also in a frame that draws the hands twice, as Iris does with a see-through block in one.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_hand verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_hand",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisHandScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String REFERENCES = "References";
    private static final String GRAPHS = "Graphs";
    /** Two blocks before the eyes that show their world normal as a colour, the left one lit, the right one not. */
    private static final String WORLD = "World";
    /** The same in the colour they should have, looking south and looking west. */
    private static final String SOUTH = "South";

    private static final String WEST = "West";
    private static final String THROUGH = "Through";
    private static final List<String> GROUPS = List.of(REFERENCES, GRAPHS, WORLD, SOUTH, WEST, THROUGH);

    /** The opaque ones {@link #THROUGH} holds, on graphs. */
    private static final List<String> OPAQUE = List.of("Opaque", "OpaqueGlow");
    /** What {@link #THROUGH} holds: all but the last two see-through. */
    private static final List<String> SEE_THROUGH =
            List.of("Graph", "Lit", "Glint", "Glow", "LitGlow", OPAQUE.get(0), OPAQUE.get(1));

    private static final String GLOWING_GLASS = "es_uitest:pack_hand_glowing_glass";

    /** Show their world normal as a colour, lit and not. */
    private static final String WORLD_NORMAL = "es_uitest:pack_hand_world_normal";

    private static final String WORLD_NORMAL_UNLIT = "es_uitest:pack_hand_world_normal_unlit";

    /** Those of {@link IrisGraphSurfaceScenario#looks} worn, three to a row. */
    private static final List<String> WORN = List.of("Lit", "Metal", "Bent", "Unlit", "Glass");

    private static final String PREFAB = "es.iris_hand.prefab";
    private static final String PLATFORM = "es.iris_hand.platform";
    private static final String NONE = "es.iris_hand.none";
    private static final String REFERENCE = "es.iris_hand.reference";
    private static final String GRAPH = "es.iris_hand.graph";
    private static final String AGAIN = "es.iris_hand.again";
    private static final String DRAWS = "es.iris_hand.draws";
    private static final String BEFORE_STRIPES = "es.iris_hand.before_stripes";

    private static final int DAY = 3000;

    /** What the spheres cover between them at the least, at the smallest window a run uses. */
    private static final int SEEN = 6000;

    /** The program {@code es:lit} drew with among the hands, by its key's name; and the lit graphs without one there yet. */
    private final Map<String, String> drawnWith = new TreeMap<>();

    private volatile int waiting = Integer.MAX_VALUE;

    /** Whether what blends among the solid hands waits until the pack has lit what is behind it. */
    private volatile boolean blendedWait;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.restoreCameraOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        Consumer<RenderHandEvent> listener = event -> OfIris.look(this);
        s.teardown("the graphs and the prefab gone, the GUI hidden for everybody else", ctx -> {
            NeoForge.EVENT_BUS.unregister(listener);
            IrisGraphSurfaceScenario.uninstall();
            ShaderGraphs.unregister(WORLD_NORMAL);
            ShaderGraphs.unregister(WORLD_NORMAL_UNLIT);
            ShaderGraphs.unregister(GLOWING_GLASS);
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            ctx.mc().options.hideGui = true;
        });
        s.teardownServer("take it off, the hands empty, the platform gone", sc -> {
            PackScenes.command(sc, "es unmount @s " + MOUNT);
            sc.player().getInventory().clearContent();
            platform(sc.get(PLATFORM), sc.level(), true);
            if (sc.get(PLATFORM) != null) {
                stripes(sc, null, null);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.step("a body of five spheres before the eyes, and the same on graphs", ctx -> {
            IrisGraphSurfaceScenario.install();
            ShaderGraphs.register(WORLD_NORMAL, worldNormal(ShadingModel.LIT));
            ShaderGraphs.register(WORLD_NORMAL_UNLIT, worldNormal(ShadingModel.UNLIT));
            ShaderGraphs.register(GLOWING_GLASS, IrisSeeThroughScenario.glowing());
            ctx.put(PREFAB, body(ctx));
        });
        s.setGameMode(GameType.CREATIVE)
                .server("on a platform in the air, empty-handed, wearing it", sc -> {
                    var player = sc.player();
                    if (sc.get(PackScenes.DAY_TIME) == null) {
                        sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
                    }
                    PackScenes.command(sc, "time set " + DAY);
                    BlockPos at = BlockPos.containing(player.getX() + 400, player.getY() + 40, player.getZ());
                    sc.level().getChunkAt(at);
                    sc.put(PLATFORM, at);
                    platform(at, sc.level(), false);
                    player.connection.teleport(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 0f, 10f);
                    player.setDeltaMovement(0, 0, 0);
                    player.getInventory().clearContent();
                    PackScenes.command(
                            sc, "es mount @s " + MOUNT + " " + sc.<ResourceLocation>get(PREFAB) + " replace");
                })
                .timeoutMs(15_000)
                .waitUntil("the body reaches this client", ctx -> worn(ctx) != null)
                .step("look out of it, the GUI up: no hands are drawn without", ctx -> {
                    ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
                    ctx.mc().options.hideGui = false;
                    ctx.mc().getTutorial().setStep(TutorialSteps.NONE);
                    ctx.mc().getToasts().clear();
                    show(ctx, null);
                    NeoForge.EVENT_BUS.addListener(RenderHandEvent.class, listener);
                });

        PackScenes.waitUntilStill(s, "Minecraft's hand alone")
                .step("photograph it", ctx -> ctx.put(NONE, EsUiTest.screenSnapshot()))
                .step("the references", ctx -> show(ctx, REFERENCES));
        PackScenes.waitUntilStill(s, "the references")
                .step("photograph them", ctx -> ctx.put(REFERENCE, EsUiTest.screenSnapshot()))
                .screenshot("10_references")
                .check("es:lit is drawn with the pack's program for hands", ctx -> {
                    ctx.log("drawn with " + drawnWith);
                    return drawnWith.equals(Map.of("solid", "HAND_CUTOUT_DIFFUSE"));
                })
                .step("the graphs", ctx -> show(ctx, GRAPHS))
                .timeoutMs(60_000)
                .waitUntil("each lit one has its program for hands", ctx -> ctx.attempt() > 10 && waiting == 0);
        PackScenes.waitUntilStill(s, "the graphs")
                .step("photograph them", ctx -> ctx.put(GRAPH, EsUiTest.screenSnapshot()))
                .screenshot("20_graphs")
                .step("the references again", ctx -> show(ctx, REFERENCES));
        PackScenes.waitUntilStill(s, "the references again")
                .step("photograph them again", ctx -> ctx.put(AGAIN, EsUiTest.screenSnapshot()))
                .check("the graphs look as what they repeat", IrisHandScenario::same);
        worldSpace(s, SOUTH, 0f);
        worldSpace(s, WEST, 90f);
        seeThrough(s);

        PackScenes.change(s, "the graphs again", ctx -> show(ctx, GRAPHS))
                .step("count the draws", ctx -> ctx.put(DRAWS, RenderPaths.drawCallsLastFrame()))
                .server("a see-through block in the hand", sc -> sc.player()
                        .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RED_STAINED_GLASS)));
        PackScenes.change(s, "the hands drawn twice", ctx -> drawnWith.clear())
                .screenshot("30_glass_in_hand")
                .check("and the body once", ctx -> {
                    int once = ctx.<Integer>get(DRAWS);
                    int now = RenderPaths.drawCallsLastFrame();
                    ctx.log(now + " draws, " + once + " with empty hands; hands drawn " + drawnWith);
                    ctx.require("Iris drew see-through hands", drawnWith.containsKey("translucent"));
                    return once > 0 && now == once;
                });
    }

    /** Looking that way, a graph's world normal is the world's: the face before the eyes looks back at them. */
    private static void worldSpace(ScenarioBuilder s, String towards, float yaw) {
        s.step("look " + towards, ctx -> {
            look(ctx, yaw);
            show(ctx, towards);
        });
        PackScenes.waitUntilStill(s, "the colour looking " + towards)
                .step("photograph it", ctx -> ctx.put(REFERENCE, EsUiTest.screenSnapshot()))
                .step("the graph", ctx -> show(ctx, WORLD));
        PackScenes.waitUntilStill(s, "the graph looking " + towards)
                .screenshot("25_world_normal_" + towards.toLowerCase(Locale.ROOT))
                .step("photograph the graph", ctx -> ctx.put(GRAPH, EsUiTest.screenSnapshot()))
                .step("the colour again", ctx -> show(ctx, towards));
        PackScenes.waitUntilStill(s, "the colour looking " + towards + " again")
                .check("a world normal is the world's looking " + towards, ctx -> {
                    int[] after = EsUiTest.screenSnapshot();
                    boolean all = true;
                    for (boolean lit : new boolean[] {true, false}) {
                        Vector3f drawn = block(ctx, ctx.get(GRAPH), lit);
                        // a pack's exposure may still move, from the one to the other
                        Vector3f before = block(ctx, ctx.get(REFERENCE), lit);
                        Vector3f later = block(ctx, after, lit);
                        ctx.log("looking " + towards + (lit ? ", lit" : ", unlit") + ": drawn " + drawn + ", expected "
                                + before + ", later " + later);
                        for (int c = 0; c < 3; c++) {
                            float least = Math.min(before.get(c), later.get(c)),
                                    most = Math.max(before.get(c), later.get(c));
                            // a normal of another space is off by a hundred
                            all &= drawn.get(c) > least - 15 && drawn.get(c) < most + 15;
                        }
                    }
                    return all;
                });
    }

    private static void look(TestContext ctx, float yaw) {
        LocalPlayer player = ctx.mc().player;
        player.setXRot(0f);
        player.xRotO = 0f;
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.setYBodyRot(yaw);
        player.yBodyRotO = yaw;
    }

    /**
     * What blends shows the stripes behind it, as in the level ({@link IrisSeeThroughScenario}): drawn once the pack has
     * lit them where its program for hands is solid, a glint and the glows then ours, over it after the pack. Told by its
     * changing with them: so near the eyes, a pack that bends what is seen through glass bends it a lot.
     */
    private void seeThrough(ScenarioBuilder s) {
        s.server("a striped wall", sc -> stripes(sc, Blocks.WHITE_CONCRETE, Blocks.BLACK_CONCRETE))
                .step("look at it, nothing before the eyes", ctx -> {
                    look(ctx, 0f);
                    show(ctx, null);
                });
        PackScenes.waitUntilStill(s, "the wall")
                .step("photograph it", ctx -> ctx.put(NONE, EsUiTest.screenSnapshot()))
                .step("what is see-through before it", ctx -> show(ctx, THROUGH))
                .timeoutMs(60_000)
                .waitUntil("the pack's programs for them", ctx -> ctx.attempt() > 10 && OfIris.pending() == 0);
        PackScenes.waitUntilStill(s, "what is see-through")
                .screenshot("27_see_through")
                .step("photograph it", ctx -> ctx.put(BEFORE_STRIPES, EsUiTest.screenSnapshot()))
                .check("each drawn by the pack, ours over them alone after it", ctx -> {
                    boolean waits = blendedWait;
                    int late = LatePass.drawsLastFrame();
                    boolean glowIsOurs = PackScenes.graphGlowIsOurs();
                    ctx.log("what blends is drawn " + (waits ? "once the pack lit what is behind" : "with the hands")
                            + ", " + late + " by ours after the pack, a graph's glow by "
                            + (glowIsOurs ? "ours" : "the pack"));
                    // the opaque graph's glow where it is ours; where the pack blends them the other's then too, and
                    // maybe es:lit's; where they wait, both of those and a glint
                    int glows = glowIsOurs ? 1 : 0;
                    boolean right = waits ? late == 3 + glows : late == 2 * glows || late == 2 * glows + 1;
                    for (String name : SEE_THROUGH) {
                        ctx.log(name + " " + seen(ctx, name));
                    }
                    return right
                            && glows(ctx, "Glow", "Graph")
                            && glows(ctx, "OpaqueGlow", "Opaque")
                            && (!waits || glows(ctx, "LitGlow", "Lit"));
                })
                .server("the stripes the other way round", sc -> {
                    stripes(sc, Blocks.BLACK_CONCRETE, Blocks.WHITE_CONCRETE);
                });
        PackScenes.waitUntilStill(s, "what is see-through before those")
                .check("each shows the stripes, the opaque ones none", ctx -> {
                    boolean right = true;
                    double graph = changed(ctx, "Graph");
                    for (String name : SEE_THROUGH) {
                        double changed = changed(ctx, name);
                        boolean shows = OPAQUE.contains(name) ? changed < graph / 3 : changed > 4;
                        ctx.log(String.format(
                                Locale.ROOT, "%s %s changes by %.1f with them", shows ? "  " : "! ", name, changed));
                        right &= shows;
                    }
                    return right;
                })
                .server("the wall gone", sc -> stripes(sc, null, null));
    }

    private static void stripes(ServerContext sc, @Nullable Block first, @Nullable Block second) {
        IrisSeeThroughScenario.stripes(sc, sc.get(PLATFORM), first, second);
    }

    private static PackScenes.Seen seen(TestContext ctx, String name) {
        return PackScenes.seen(ctx, ctx.get(NONE), inLevel(ctx, name), 0.2 * 0.4);
    }

    /**
     * Whether it is lighter than the same with no glow, or as orange as that is: a pack told of the glow with its surface
     * may have it take the place of the surface's own colour, which by day is as light.
     */
    private static boolean glows(TestContext ctx, String name, String without) {
        PackScenes.Seen glowing = seen(ctx, name);
        PackScenes.Seen plain = seen(ctx, without);
        return glowing.brightness() > plain.brightness() + 5
                || glowing.red() - glowing.blue() > plain.red() - plain.blue() + 25;
    }

    private static double changed(TestContext ctx, String name) {
        return PackScenes.changed(ctx, ctx.get(BEFORE_STRIPES), inLevel(ctx, name), 0.2 * 0.4);
    }

    private static Vec3 inLevel(TestContext ctx, String name) {
        Vector3f at = seeThroughAt(SEE_THROUGH.indexOf(name));
        // looking south, the tree's back is the world's front
        return ctx.mc().gameRenderer.getMainCamera().getPosition().add(-at.x, at.y - 1.62, -at.z);
    }

    /** Three to a row before the eyes, clear of Minecraft's own hand. */
    private static Vector3f seeThroughAt(int i) {
        return new Vector3f((i % 3 - 1) * 0.55f, 1.9f - i / 3 * 0.45f, -1.5f);
    }

    /** The mean colour of the middle of the left one of two blocks before the eyes, or of the right one, of 255. */
    private static Vector3f block(TestContext ctx, int[] frame, boolean left) {
        int width = ctx.mc().getMainRenderTarget().width;
        int height = frame.length / width;
        int reach = height / 20;
        int middle = width / 2 + (left ? -height / 4 : height / 4);
        Vector3f sum = new Vector3f();
        for (int y = height / 2 - reach; y < height / 2 + reach; y++) {
            for (int x = middle - reach; x < middle + reach; x++) {
                int pixel = frame[y * width + x];
                sum.add(PackScenes.red(pixel), PackScenes.green(pixel), PackScenes.blue(pixel));
            }
        }
        return sum.div(4f * reach * reach);
    }

    private static ESShaderGraph worldNormal(ShadingModel shading) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(
                settings(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true).withShadingModel(shading));
        NodeModel normal = addNode(graph, NormalNode.class);
        option(normal, "space", "world");
        NodeModel half = addNode(graph, MultiplyNode.class);
        wire(graph, half, "a", out(normal, "out"));
        ShaderGraphBuilder.constant(half, "b", 0.5f);
        NodeModel color = addNode(graph, AddNode.class);
        wire(graph, color, "a", out(half, "out"));
        ShaderGraphBuilder.constant(color, "b", 0.5f);
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(color, "out"));
        return graph;
    }

    private static boolean same(TestContext ctx) {
        int[] reference = ctx.get(REFERENCE);
        boolean[] seen = PackScenes.mask(reference, ctx.get(NONE));
        int covered = PackScenes.count(seen);
        int changed = PackScenes.count(PackScenes.mask(ctx.<int[]>get(GRAPH), reference));
        int noise = PackScenes.count(PackScenes.mask(ctx.<int[]>get(AGAIN), reference));
        ctx.log("the spheres cover " + covered + " px, " + changed + " px differ in all, " + noise
                + " between two references");
        return covered > SEEN && changed <= 2 * noise + covered / 50;
    }

    /** Every group before the eyes, where nothing but the hands' pass draws them. */
    private static ResourceLocation body(TestContext ctx) {
        String sphere = IrisGraphSurfaceScenario.mesh(
                ctx, "PackHandSphere", IrisPbrScenario.uvSphere("PackHandSphere", 0.2f, 32, 20));
        String cube = IrisGraphSurfaceScenario.mesh(ctx, "PackHandCube", EsFixtures.propCube());
        ESObject root = new ESObject("PackHand");
        Map<String, ESObject> groups = new HashMap<>();
        for (String name : GROUPS) {
            ESObject group = new ESObject(name);
            groups.put(name, group);
            root.addChild(group);
        }
        Map<String, IrisGraphSurfaceScenario.Look> looks = IrisGraphSurfaceScenario.looks();
        for (int i = 0; i < WORN.size(); i++) {
            String name = WORN.get(i);
            // a tree faces -z
            Vector3f at = new Vector3f((i % 3 - 1) * 0.55f, 1.75f - i / 3 * 0.55f, -1.5f);
            add(
                    ctx,
                    groups.get(REFERENCES),
                    name + "Reference",
                    at,
                    sphere,
                    looks.get(name).reference());
            add(ctx, groups.get(GRAPHS), name, at, sphere, looks.get(name).graph());
        }
        // the ways back, north and east
        MaterialData south = IrisGraphSurfaceScenario.unlit(0.5f, 0.5f, 0f);
        MaterialData west = IrisGraphSurfaceScenario.unlit(1f, 0.5f, 0.5f);
        MaterialData normal = MaterialData.defaultMaterial("");
        for (boolean isLit : new boolean[] {true, false}) {
            Vector3f at = new Vector3f(isLit ? -0.5f : 0.5f, 1.62f, -2f);
            String shader = isLit ? BuiltinShaders.LIT_ID : BuiltinShaders.UNLIT_ID;
            String name = isLit ? "LitBlock" : "UnlitBlock";
            MaterialData shown = normal.withShader(isLit ? WORLD_NORMAL : WORLD_NORMAL_UNLIT);
            add(ctx, groups.get(WORLD), WORLD + name, at, cube, shown);
            add(ctx, groups.get(SOUTH), SOUTH + name, at, cube, south.withShader(shader));
            add(ctx, groups.get(WEST), WEST + name, at, cube, west.withShader(shader));
        }
        MaterialData lit = looks.get("Glass").reference();
        Map<String, MaterialData> through = Map.of(
                "Graph", looks.get("Glass").graph(),
                "Lit", lit,
                "Glow", lit.withShader(GLOWING_GLASS),
                "LitGlow", lit.withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(0.5f, 0.25f, 0.05f, 1f)),
                "Glint", looks.get("Glass").graph(),
                "Opaque", looks.get("Lit").graph(),
                "OpaqueGlow", looks.get(IrisGraphSurfaceScenario.GLOW).graph());
        for (String name : SEE_THROUGH) {
            Vector3f at = seeThroughAt(SEE_THROUGH.indexOf(name));
            MeshRendererComponent renderer =
                    add(ctx, groups.get(THROUGH), THROUGH + name, at, sphere, through.get(name));
            if (name.equals("Glint")) {
                MaterialData glint = MaterialData.defaultMaterial("").withShader(BuiltinShaders.GLINT_ID);
                renderer.setOverlayMaterials(
                        List.of(IrisGraphSurfaceScenario.material(ctx, "PackHandGlint", glint)), false, 0);
            }
        }
        return EsFixtures.writePrefab("PackHand", root);
    }

    private static MeshRendererComponent add(
            TestContext ctx, ESObject parent, String name, Vector3f at, String mesh, MaterialData material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(at.x, at.y, at.z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {IrisGraphSurfaceScenario.material(ctx, "PackHand" + name, material)});
        renderer.perspectiveSettings().firstPerson = FirstPersonRender.LAYER;
        parent.addChild(child);
        return renderer;
    }

    private static void platform(@Nullable BlockPos at, ServerLevel level, boolean clear) {
        if (at == null) {
            return;
        }
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-2, 0, -2), at.offset(2, 0, 2))) {
            level.setBlockAndUpdate(pos, (clear ? Blocks.AIR : Blocks.STONE).defaultBlockState());
        }
    }

    @Nullable
    private static PrefabInstance worn(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        return runtime == null ? null : runtime.instance(MOUNT);
    }

    private static void show(TestContext ctx, @Nullable String group) {
        ESObject root = worn(ctx).root();
        for (String name : GROUPS) {
            root.findByName(name).setVisible(name.equals(group));
        }
    }

    /** Everything naming Iris's own types, asked only once a pack is known to be in use. */
    private static final class OfIris {

        private static int pending() {
            return PackVariants.pending();
        }

        private static void look(IrisHandScenario scenario) {
            if (!HandRenderer.INSTANCE.isActive()
                    || !(Iris.getPipelineManager().getPipelineNullable() instanceof ShaderRenderingPipeline pipeline)) {
                return;
            }
            ShaderInstance entity = IrisCompat.entityShader(false);
            String name = "none of the pack's";
            for (ShaderKey key : ShaderKey.values()) {
                if (entity != null && pipeline.getShaderMap().getShader(key) == entity) {
                    name = key.name();
                }
            }
            scenario.drawnWith.put(HandRenderer.INSTANCE.isRenderingSolid() ? "solid" : "translucent", name);
            if (HandRenderer.INSTANCE.isRenderingSolid()) {
                scenario.blendedWait = IrisCompat.blendedEntitiesWait();
            }
            int waiting = 0;
            Map<String, IrisGraphSurfaceScenario.Look> looks = IrisGraphSurfaceScenario.looks();
            List<MaterialData> graphs = new ArrayList<>();
            WORN.forEach(worn -> graphs.add(looks.get(worn).graph()));
            graphs.add(looks.get(IrisGraphSurfaceScenario.GLOW).graph());
            graphs.add(MaterialData.defaultMaterial("").withShader(WORLD_NORMAL));
            for (MaterialData graph : graphs) {
                GraphSurface surface = ShaderPrograms.program(graph.shader()).packSurface();
                if (surface == null || surface.lit() && surface.program(DrawMaterial.blends(graph.blend())) == null) {
                    waiting++;
                }
            }
            scenario.waiting = waiting;
        }
    }
}
