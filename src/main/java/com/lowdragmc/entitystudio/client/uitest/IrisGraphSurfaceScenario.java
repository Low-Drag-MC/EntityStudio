package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.ShadingModel;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.iris.PackGlow;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.SplitNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaDiscardBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentMetallicBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentNormalBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentSmoothnessBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.RenderEnvironmentSwitchNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.round.StepNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * <b>Shader graphs drawn by a shader pack's own programs</b> (design doc 85), against the shader that is already right.
 *
 * <p>Each graph here says of a sphere just what an {@code es:lit} or {@code es:unlit} material beside it says, so the
 * two are the same picture: the {@code es:} ones are photographed, then the graphs in their place, then the first ones
 * again for how much the pack moves by itself. Compared are each sphere, and all that lies between them, a slab with
 * their shadows on it. By day, and at night.
 *
 * <p>A colour alone, a metal, a normal map, an emission colour, nothing lighting it; cut out, seen from inside,
 * see-through, pushed out by its vertex stage, coloured by where it is on the object; three with their colours in
 * their renderer's custom data; morphed, skinned; four merged into the static batch; and one under an {@code es:lit}
 * overlay, a glint after that. All of the pack's programs but the one nothing lights, which is ours as {@code
 * es:unlit} is.
 *
 * <p>The glowing one is away while the rest is compared. How bright it is the pack says, which may light all around with
 * it; where the pack cannot be told that it glows ours does it, as light as an {@code es:unlit} of the colour it glows in,
 * and so it is in every pack where the graph wants its emission shown as it is.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_graphs verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_graphs",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphSurfaceScenario implements UIScenario {

    private static final String LIT = "es_uitest:pack_lit";
    private static final String METAL = "es_uitest:pack_metal";
    private static final String BENT = "es_uitest:pack_bent";
    private static final String GLOWING = "es_uitest:pack_glowing";
    private static final String SHOWN_AS_IS = "es_uitest:pack_glowing_as_is";
    private static final String UNLIT = "es_uitest:pack_unlit";
    private static final String CUT = "es_uitest:pack_cut";
    private static final String BOWL = "es_uitest:pack_bowl";
    private static final String GLASS = "es_uitest:pack_glass";
    private static final String PUSHED = "es_uitest:pack_pushed";
    private static final String BY_HEIGHT = "es_uitest:pack_by_height";
    private static final String PAINTED = "es_uitest:pack_painted";

    /** The look with an emission colour. */
    static final String GLOW = "Glowing";

    /** Where {@link #GLOW} is, in its place after it: one whose emission the pack is not to make a glow of. */
    private static final String AS_IS = "AsIs";

    private static final String REFERENCES = "References";
    private static final String GRAPHS = "Graphs";

    private static final String PLACED = "es.iris_graphs.placed";
    private static final String CLOUDS_WAS = "es.iris_graphs.clouds_was";
    private static final String BATCHING_WAS = "es.iris_graphs.batching_was";
    private static final String GLINT_SPEED_WAS = "es.iris_graphs.glint_speed_was";
    private static final String NONE = "es.iris_graphs.none";
    private static final String GLINT = "es.iris_graphs.glint";
    private static final String REFERENCE = "es.iris_graphs.reference";
    private static final String GRAPH = "es.iris_graphs.graph";
    private static final String REFERENCE_AGAIN = "es.iris_graphs.reference_again";
    private static final String COUNTS = "es.iris_graphs.counts";

    private static final float RADIUS = 0.85f;
    /** How much smaller the sphere is that the graph pushes out to {@link #RADIUS}. */
    private static final float PUSH = 0.25f;

    private static final int PAINT_AT = 5;
    private static final long DAY = 3000;
    private static final long NIGHT = 18000;

    /** What a sphere covers at the least, at the smallest window a run uses. */
    private static final int SEEN = 1500;

    private static final ResourceLocation WHITE = texture("white");
    private static final ResourceLocation HALF_CLEAR = texture("half_clear");
    private static final ResourceLocation ORANGE = texture("orange");
    private static final ResourceLocation GLOW_MAP = texture("glow");
    private static final ResourceLocation METAL_MAP = texture("metal");
    private static final ResourceLocation BENT_MAP = texture("bent");
    /** Rows of squares, every other one with no alpha. */
    private static final ResourceLocation CHECKER = texture("checker");
    /** White over black, the halves of a sphere. */
    private static final ResourceLocation HALVES = texture("halves");

    private final Map<String, Vector3f> places = new LinkedHashMap<>();

    /** Where {@link #GLOW} stands, which is not among {@link #places}. */
    private Vector3f glowAt;

    /** Whether they stand far from the world's origin, see {@link IrisGraphSurfaceFarScenario}. */
    protected boolean far() {
        return false;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the tree, the graphs, the clouds and the setting gone back", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            uninstall();
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
            Boolean batching = ctx.get(BATCHING_WAS);
            if (batching != null) {
                ESClientConfig.setStaticBatching(batching);
            }
            Double glintSpeed = ctx.get(GLINT_SPEED_WAS);
            if (glintSpeed != null) {
                ctx.mc().options.glintSpeed().set(glintSpeed);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("high up in the morning, looking down", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set " + DAY);
            // past 2^24 a float steps by two blocks
            double x = far() ? 20_000_001.5 : player.getX() + 400;
            double z = far() ? -19_999_999.5 : player.getZ();
            // below the clouds, which a pack may draw even where the game's are off
            player.connection.teleport(x, far() ? 150 : player.getY() + 60, z, 0f, 50f);
        });
        PackScenes.waitUntilThere(s)
                .settleMs(2000)
                .step("no clouds; the spheres over their slab, the graphs hidden", ctx -> {
                    ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
                    ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
                    ctx.put(BATCHING_WAS, ESClientConfig.staticBatching());
                    ESClientConfig.setStaticBatching(true);
                    install();
                    ctx.put(PLACED, place(ctx));
                    show(ctx, GRAPHS, false);
                    glowAt = places.remove(GLOW);
                    places.remove(AS_IS);
                    showGlow(ctx, false);
                    child(ctx, GRAPHS, AS_IS).setVisible(false);
                });
        for (boolean day : new boolean[] {true, false}) {
            String when = day ? "by day" : "at night";
            if (!day) {
                s.server("night", sc -> PackScenes.command(sc, "time set " + NIGHT));
            }
            compare(s, when, day);
        }
        glow(s);
        batching(s);
        glint(s);
    }

    private void compare(ScenarioBuilder s, String when, boolean day) {
        PackScenes.waitUntilStill(s, "the references " + when)
                .step("photograph them " + when, ctx -> ctx.put(REFERENCE, EsUiTest.screenSnapshot()))
                .screenshot(day ? "10_reference_day" : "30_reference_night")
                .step("the graphs in their place", ctx -> {
                    show(ctx, REFERENCES, false);
                    show(ctx, GRAPHS, true);
                })
                .timeoutMs(60_000)
                .waitUntil(
                        "each drawn by the pack, the unlit one late",
                        ctx -> ctx.attempt() > 10 && LatePass.drawsLastFrame() == 1);
        PackScenes.waitUntilStill(s, "the graphs " + when)
                .step("photograph them", ctx -> {
                    ctx.put(GRAPH, EsUiTest.screenSnapshot());
                    ctx.log(when + ": " + counts());
                })
                .screenshot(day ? "20_graphs_day" : "40_graphs_night")
                .step("the references again", ctx -> {
                    show(ctx, REFERENCES, true);
                    show(ctx, GRAPHS, false);
                });
        PackScenes.waitUntilStill(s, "the references again " + when).step("photograph them again", ctx -> {
            ctx.put(REFERENCE_AGAIN, EsUiTest.screenSnapshot());
            ctx.log(when + ", the references: " + counts());
        });
        PackScenes.change(s, "neither", ctx -> show(ctx, REFERENCES, false))
                .step("photograph the slab alone", ctx -> {
                    ctx.put(NONE, EsUiTest.screenSnapshot());
                    show(ctx, REFERENCES, true);
                })
                .check("each graph looks as what it repeats, " + when, ctx -> same(ctx, when, day));
    }

    /**
     * Every sphere and what lies between them the same picture, but for what the pack moves by itself. By day each is
     * seen, too; at night one of glass may be as dark as what is behind it.
     */
    private boolean same(TestContext ctx, String when, boolean day) {
        int[] reference = ctx.get(REFERENCE);
        int[] graph = ctx.get(GRAPH);
        int[] again = ctx.get(REFERENCE_AGAIN);
        boolean[] seen = PackScenes.mask(reference, ctx.get(NONE));
        boolean[] moved = PackScenes.mask(graph, reference);
        boolean[] noisy = PackScenes.mask(again, reference);
        boolean[] rest = new boolean[seen.length];
        Arrays.fill(rest, true);
        boolean all = true;
        for (var place : places.entrySet()) {
            Vec3 centre = origin(ctx).add(new Vec3(place.getValue()));
            boolean[] disc = PackScenes.within(ctx, rest, centre, RADIUS);
            int covered = overlap(disc, seen);
            int changed = overlap(disc, moved);
            int noise = overlap(disc, noisy);
            int pixels = PackScenes.count(disc);
            // one shows as another only from its rim, where anti-aliasing mixes in what is behind
            boolean ok = (covered > SEEN || !day) && changed <= 2 * noise + pixels / 50;
            ctx.log(String.format(
                    "%s, %-10s %s: covers %d of %d px, %d differ (%d between two references), mean %.1f against %.1f",
                    when,
                    place.getKey(),
                    ok ? "same" : "DIFFERS",
                    covered,
                    pixels,
                    changed,
                    noise,
                    PackScenes.luminance(graph, disc),
                    PackScenes.luminance(reference, disc)));
            all &= ok;
            for (int i = 0; i < rest.length; i++) {
                rest[i] &= !disc[i];
            }
        }
        int changed = overlap(rest, moved);
        int noise = overlap(rest, noisy);
        boolean ok = changed <= 2 * noise + PackScenes.count(rest) / 200;
        ctx.log(when + ", between them: " + changed + " of " + PackScenes.count(rest) + " px differ, " + noise
                + " between two references");
        return all && ok;
    }

    /**
     * At night, the surface under it dark, a graph's glow is light and in its own colour: as light as {@code es:unlit} of
     * it where ours draws it.
     */
    private void glow(ScenarioBuilder s) {
        s.step("the graphs, the glowing one with them", ctx -> {
            showGlow(ctx, true);
            show(ctx, REFERENCES, false);
            show(ctx, GRAPHS, true);
        });
        PackScenes.waitUntilPackLights(s, "at night", GLOWING);
        PackScenes.waitUntilStill(s, "the glowing one")
                .screenshot("45_glow")
                .step("photograph it", ctx -> ctx.put(GRAPH, EsUiTest.screenSnapshot()))
                .check("its glow drawn once, and as the pack can be told of it", ctx -> {
                    PackGlow told = PackScenes.graphGlow();
                    int late = LatePass.drawsLastFrame();
                    int overThePacks = IrisDrawCall.glowDrawsLastFrame();
                    ctx.log(told + ": " + late + " by ours after the pack, the unlit graph among them, " + overThePacks
                            + " by the pack's program for glowing eyes");
                    return late == (told == PackGlow.UNTOLD ? 2 : 1)
                            && overThePacks == (told == PackGlow.OVER_SURFACE ? 1 : 0);
                })
                .step("es:unlit in its place", ctx -> {
                    show(ctx, REFERENCES, true);
                    show(ctx, GRAPHS, false);
                });
        PackScenes.waitUntilStill(s, "es:unlit of that colour")
                .screenshot("46_glow_reference")
                .step("photograph that", ctx -> ctx.put(REFERENCE, EsUiTest.screenSnapshot()))
                .check("a graph glows in its own colour", ctx -> {
                    boolean ours = PackScenes.graphGlowIsOurs();
                    Glow glow = glow(ctx, GRAPH);
                    Glow reference = glow(ctx, REFERENCE);
                    ctx.log("its glow, " + (ours ? "ours" : "the pack's") + ": " + glow + "; es:unlit: " + reference);
                    // a pack may expose the night so far that it burns out to white
                    return ours ? glow.asOurs(reference) : glow.light() > 50 && glow.warm() > 25 || glow.light() > 220;
                })
                .step("one whose emission is to be shown as it is", ctx -> {
                    showGlow(ctx, false);
                    child(ctx, GRAPHS, AS_IS).setVisible(true);
                    show(ctx, REFERENCES, false);
                    show(ctx, GRAPHS, true);
                });
        PackScenes.waitUntilPackLights(s, "as it is", SHOWN_AS_IS);
        PackScenes.waitUntilStill(s, "that one")
                .screenshot("47_glow_as_is")
                .step("photograph it", ctx -> ctx.put(GRAPH, EsUiTest.screenSnapshot()))
                .check("it has that colour, by ours, whatever the pack can be told, and once", ctx -> {
                    int late = LatePass.drawsLastFrame();
                    int overThePacks = IrisDrawCall.glowDrawsLastFrame();
                    Glow glow = glow(ctx, GRAPH);
                    Glow reference = glow(ctx, REFERENCE);
                    ctx.log(late + " by ours, the unlit graph and the one inside it among them, " + overThePacks
                            + " by the pack's program for glowing eyes: " + glow + "; es:unlit: " + reference);
                    return late == 3 && overThePacks == 0 && glow.asOurs(reference);
                })
                .step("and away again", ctx -> child(ctx, GRAPHS, AS_IS).setVisible(false));
    }

    private Glow glow(TestContext ctx, String frame) {
        return Glow.of(ctx, ctx.get(frame), origin(ctx).add(new Vec3(glowAt)));
    }

    /** How light the middle of a sphere is, and how much redder than blue. */
    private record Glow(double light, double warm) {

        static Glow of(TestContext ctx, int[] frame, Vec3 centre) {
            boolean[] all = new boolean[frame.length];
            Arrays.fill(all, true);
            boolean[] middle = PackScenes.within(ctx, all, centre, RADIUS / 2);
            double warm = 0;
            for (int i = 0; i < frame.length; i++) {
                if (middle[i]) {
                    warm += PackScenes.red(frame[i]) - PackScenes.blue(frame[i]);
                }
            }
            return new Glow(PackScenes.luminance(frame, middle), warm / Math.max(1, PackScenes.count(middle)));
        }

        /** As {@code reference}, and no lighter than what is lit of the surface under it makes it: once, not twice. */
        boolean asOurs(Glow reference) {
            return reference.light() > 40
                    && light > reference.light() * 0.8
                    && light < reference.light() * 1.4
                    && warm > reference.warm() * 0.5;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "luminance %.1f, red over blue %.1f", light, warm);
        }
    }

    private static void showGlow(TestContext ctx, boolean visible) {
        child(ctx, REFERENCES, GLOW).setVisible(visible);
        child(ctx, GRAPHS, GLOW).setVisible(visible);
    }

    /** Three spheres of one graph, each its own colour, one draw; in the shadow pass too, where the pack has one. */
    private void batching(ScenarioBuilder s) {
        PackScenes.change(s, "the graphs", ctx -> {
                    show(ctx, REFERENCES, false);
                    show(ctx, GRAPHS, true);
                })
                .step("count their draws", ctx -> ctx.put(COUNTS, counts()));
        PackScenes.change(s, "two of the painted ones away", ctx -> {
                    child(ctx, GRAPHS, "Painted2").setVisible(false);
                    child(ctx, GRAPHS, "Painted3").setVisible(false);
                })
                .check("the painted ones are one draw however many there are", ctx -> {
                    Counts three = ctx.get(COUNTS);
                    Counts one = counts();
                    ctx.log("with three painted: " + three + "; with one: " + one);
                    boolean shadows = !PackScenes.packShadowsEntities() || three.shadows() == one.shadows() + 2;
                    return three.drawCalls() == one.drawCalls() && three.late() == 1 && shadows;
                });
    }

    /**
     * A glint tests depth for equal: on a graph it shows only if the pack's two programs put a vertex at one depth, and
     * over an overlay on a graph only if that one left the depth under it alone.
     */
    private void glint(ScenarioBuilder s) {
        s.step("the glint stands still, the painted ones back", ctx -> {
            ctx.put(GLINT_SPEED_WAS, ctx.mc().options.glintSpeed().get());
            ctx.mc().options.glintSpeed().set(0.0);
            child(ctx, GRAPHS, "Painted2").setVisible(true);
            child(ctx, GRAPHS, "Painted3").setVisible(true);
        });
        for (boolean overlaid : new boolean[] {false, true}) {
            Map<String, Double> seen = new LinkedHashMap<>();
            for (String group : List.of(REFERENCES, GRAPHS)) {
                String picture = (overlaid ? "60_glint_over_overlay_" : "50_glint_") + group.toLowerCase(Locale.ROOT);
                PackScenes.change(s, "no glint, " + picture, ctx -> {
                            show(ctx, REFERENCES, group.equals(REFERENCES));
                            show(ctx, GRAPHS, group.equals(GRAPHS));
                            overlays(ctx, group, overlaid, false);
                        })
                        .step("photograph it", ctx -> ctx.put(NONE, EsUiTest.screenSnapshot()));
                PackScenes.change(s, "a glint", ctx -> overlays(ctx, group, overlaid, true))
                        .step("photograph it as well", ctx -> ctx.put(GLINT, EsUiTest.screenSnapshot()))
                        .screenshot(picture);
                // against before and after: the exposure may still be drifting one way
                PackScenes.change(s, "no glint again", ctx -> overlays(ctx, group, overlaid, false))
                        .step("how much light it added", ctx -> {
                            int[] before = ctx.get(NONE);
                            int[] glint = ctx.get(GLINT);
                            int[] after = EsUiTest.screenSnapshot();
                            boolean[] everywhere = new boolean[glint.length];
                            Arrays.fill(everywhere, true);
                            boolean[] sphere = PackScenes.within(
                                    ctx, everywhere, origin(ctx).add(new Vec3(places.get("Lit"))), RADIUS);
                            double added = 0;
                            for (int i = 0; i < glint.length; i++) {
                                if (sphere[i]) {
                                    int without =
                                            Math.max(PackScenes.luminance(before[i]), PackScenes.luminance(after[i]));
                                    added += Math.max(0, PackScenes.luminance(glint[i]) - without);
                                }
                            }
                            seen.put(group, added / Math.max(1, PackScenes.count(sphere)));
                        })
                        .step("take it all off", ctx -> overlays(ctx, group, false, false));
            }
            s.check("a glint lies on a graph as on es:lit" + (overlaid ? ", an overlay between" : ""), ctx -> {
                ctx.log("light a glint added to a pixel" + (overlaid ? ", over an overlay" : "") + ": " + seen);
                double reference = seen.get(REFERENCES);
                // some packs show next to nothing of one, on either
                return Math.abs(seen.get(GRAPHS) - reference) <= reference / 4 + 0.5;
            });
        }
    }

    /** Over the lit sphere of the group: another colour of the shader it is on, a glint, both or neither. */
    private static void overlays(TestContext ctx, String group, boolean overlaid, boolean glint) {
        List<String> overlays = new ArrayList<>();
        if (overlaid) {
            Look metal = looks().get("Metal");
            overlays.add(
                    material(ctx, "PackGraphOver" + group, group.equals(GRAPHS) ? metal.graph() : metal.reference()));
        }
        if (glint) {
            overlays.add(material(
                    ctx, "PackGraphGlint", MaterialData.defaultMaterial("").withShader(BuiltinShaders.GLINT_ID)));
        }
        child(ctx, group, "Lit").getComponent(MeshRendererComponent.class).setOverlayMaterials(overlays, false, 0);
    }

    /** {@code shadows} counts subjects, however they were drawn. */
    private record Counts(int drawCalls, int late, int shadows) {}

    private static Counts counts() {
        return new Counts(
                RenderPaths.drawCallsLastFrame(), LatePass.drawsLastFrame(), IrisDrawCall.shadowDrawsLastFrame());
    }

    static int overlap(boolean[] a, boolean[] b) {
        int count = 0;
        for (int i = 0; i < a.length && i < b.length; i++) {
            if (a[i] && b[i]) {
                count++;
            }
        }
        return count;
    }

    // ---- the graphs

    /** A material of an {@code es:} shader, and one on a graph saying the same of a sphere. */
    record Look(MaterialData reference, MaterialData graph) {}

    /** By the name of what each shows, the plain lit one first. {@link #install} before any is drawn. */
    static Map<String, Look> looks() {
        MaterialData lit = lit("").withParam(BuiltinShaders.TINT, MaterialValue.color(0.9f, 0.55f, 0.25f, 1f));
        // see-through in its texture: packs drop the alpha of an es:lit material's tint, or take it for occlusion
        MaterialData glass = lit("").withParam(BuiltinShaders.BASE_COLOR, map(HALF_CLEAR))
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.2f, 0.9f, 0.4f, 1f));
        MaterialData cut = lit("").withParam(BuiltinShaders.BASE_COLOR, map(CHECKER));
        Map<String, Look> looks = new LinkedHashMap<>();
        looks.put("Lit", new Look(lit, lit.withShader(LIT)));
        looks.put("Metal", new Look(lit.withParam(BuiltinShaders.SPECULAR, map(METAL_MAP)), lit.withShader(METAL)));
        looks.put("Bent", new Look(lit.withParam(BuiltinShaders.NORMAL, map(BENT_MAP)), lit.withShader(BENT)));
        looks.put(
                GLOW,
                new Look(
                        lit.withParam(BuiltinShaders.EMISSION, map(GLOW_MAP))
                                .withParam(BuiltinShaders.EMISSION_COLOR, grey(1f)),
                        lit.withShader(GLOWING)));
        // under an opaque one the pack draws it too, and may light and shade by it what is around; an unlit graph it
        // never sees
        looks.put(
                "Unlit",
                new Look(
                        unlit(ORANGE).withBlend(com.lowdragmc.entitystudio.core.material.BlendMode.TRANSLUCENT),
                        lit.withShader(UNLIT)));
        looks.put("Cut", new Look(cut, cut.withShader(CUT)));
        looks.put("Bowl", new Look(lit.withTwoSided(true), lit.withShader(BOWL)));
        looks.put(
                "Glass",
                new Look(
                        glass.withBlend(com.lowdragmc.entitystudio.core.material.BlendMode.TRANSLUCENT),
                        glass.withShader(GLASS)));
        looks.put("Pushed", new Look(lit, lit.withShader(PUSHED)));
        looks.put(
                "ByHeight",
                new Look(
                        lit("").withParam(BuiltinShaders.BASE_COLOR, map(HALVES)),
                        MaterialData.defaultMaterial("").withShader(BY_HEIGHT)));
        return looks;
    }

    /** Registers the graphs and the textures {@link #looks} names; {@link #uninstall} takes the graphs back. */
    static void install() {
        graphs().forEach(ShaderGraphs::register);
        registerTextures();
    }

    static void uninstall() {
        graphs().keySet().forEach(ShaderGraphs::unregister);
    }

    /** The graphs {@link #looks} names, by the id each is registered under. */
    static Map<String, ESShaderGraph> graphs() {
        Map<String, ESShaderGraph> graphs = new LinkedHashMap<>();
        graphs.put(LIT, tinted(ShadingModel.LIT, BlendMode.OPAQUE, true));
        ESShaderGraph metal = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        constant(metal, FragmentSmoothnessBlock.class, "smoothness", 1f);
        constant(metal, FragmentMetallicBlock.class, "metallic", 1f);
        graphs.put(METAL, metal);
        ESShaderGraph bent = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        constant(bent, FragmentNormalBlock.class, "normal", BENT_NORMAL);
        graphs.put(BENT, bent);
        ESShaderGraph glowing = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        constant(glowing, FragmentEmissionBlock.class, "color", new Vector3f(1f, 0.5f, 0.1f));
        graphs.put(GLOWING, glowing);
        graphs.put(SHOWN_AS_IS, shownAsIs());
        graphs.put(UNLIT, tinted(ShadingModel.UNLIT, BlendMode.OPAQUE, true));
        ESShaderGraph cut = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        constant(cut, FragmentAlphaDiscardBlock.class, "cutoff", 0.5f);
        graphs.put(CUT, cut);
        graphs.put(BOWL, tinted(ShadingModel.LIT, BlendMode.OPAQUE, false));
        graphs.put(GLASS, tinted(ShadingModel.LIT, BlendMode.TRANSLUCENT, true));
        ESShaderGraph pushed = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        pushOut(pushed);
        graphs.put(PUSHED, pushed);
        graphs.put(BY_HEIGHT, byHeight());
        graphs.put(PAINTED, painted());
        return graphs;
    }

    /** {@code BaseColor} times {@code Tint}, with the alpha of both: what an {@code es:} shader says without its maps. */
    private static ESShaderGraph tinted(ShadingModel shading, BlendMode blend, boolean cull) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(settings(blend, DepthTest.LEQUAL, true, cull).withShadingModel(shading));
        NodeModel sample = addNode(graph, SamplerTexture2DNode.class);
        wire(
                graph,
                sample,
                "sampler",
                read(
                        graph,
                        exposed(
                                graph,
                                BuiltinShaders.BASE_COLOR,
                                RenderTypeGraphTypes.SAMPLER2D,
                                RenderTypeGraphTypes.Sampler2DValue.defaultValue())));
        NodeModel color = addNode(graph, MultiplyNode.class);
        wire(graph, color, "a", out(sample, "color"));
        wire(graph, color, "b", read(graph, exposed(graph, BuiltinShaders.TINT, TypeHandles.COLOR, 0xFFFFFFFF)));
        NodeModel channels = addNode(graph, SplitNode.class);
        wire(graph, channels, "in", out(color, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(color, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentAlphaBlock.class), "alpha", out(channels, "a"));
        return graph;
    }

    /** The emission colour of {@link #GLOWING} for packs, and another without one, which nobody is to see here. */
    private static ESShaderGraph shownAsIs() {
        ESShaderGraph graph = tinted(ShadingModel.LIT, BlendMode.OPAQUE, true);
        NodeModel color = addNode(graph, RenderEnvironmentSwitchNode.class);
        wire(graph, color, "vanilla", read(graph, exposed(graph, "NoPack", TypeHandles.COLOR, 0xFF1A80FF)));
        wire(graph, color, "shaderPack", read(graph, exposed(graph, "InPacks", TypeHandles.COLOR, 0xFFFF801A)));
        NodeModel emission = addBlock(graph, fragment(graph), FragmentEmissionBlock.class);
        option(emission, FragmentEmissionBlock.OPTION, FragmentEmissionBlock.AS_IS);
        wire(graph, emission, "color", out(color, "out"));
        return graph;
    }

    private static void constant(ESShaderGraph graph, Class<? extends BlockNode> block, String input, Object value) {
        ShaderGraphBuilder.constant(addBlock(graph, fragment(graph), block), input, value);
    }

    private static void pushOut(ESShaderGraph graph) {
        NodeModel position = addNode(graph, PositionNode.class);
        option(position, "space", "object");
        NodeModel normal = addNode(graph, NormalNode.class);
        option(normal, "space", "object");
        NodeModel push = addNode(graph, MultiplyNode.class);
        wire(graph, push, "a", out(normal, "out"));
        ShaderGraphBuilder.constant(push, "b", PUSH);
        NodeModel moved = addNode(graph, AddNode.class);
        wire(graph, moved, "a", out(position, "out"));
        wire(graph, moved, "b", out(push, "out"));
        wire(
                graph,
                addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                out(moved, "out"));
    }

    /** White above the object's middle, black below it. */
    private static ESShaderGraph byHeight() {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(
                settings(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true).withShadingModel(ShadingModel.LIT));
        NodeModel position = addNode(graph, PositionNode.class);
        option(position, "space", "object");
        NodeModel axes = addNode(graph, SplitNode.class);
        wire(graph, axes, "in", out(position, "out"));
        NodeModel above = addNode(graph, StepNode.class);
        ShaderGraphBuilder.constant(above, "a", 0f);
        wire(graph, above, "b", out(axes, "g"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(above, "out"));
        return graph;
    }

    /** Its colour the renderer's own. */
    private static ESShaderGraph painted() {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(
                settings(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true).withShadingModel(ShadingModel.LIT));
        var paint =
                CustomPrimitiveDataScenario.flagged(exposed(graph, "Paint", TypeHandles.COLOR, 0xFFFFFFFF), PAINT_AT);
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", read(graph, paint));
        return graph;
    }

    // ---- the spheres

    /** The normal {@link #BENT_MAP} holds: its x and y read back, z what is left of one. */
    private static final Vector3f BENT_NORMAL = new Vector3f(0x80 / 255f * 2 - 1, 0x26 / 255f * 2 - 1, (float)
            Math.sqrt(1 - Math.pow(0x80 / 255f * 2 - 1, 2) - Math.pow(0x26 / 255f * 2 - 1, 2)));

    static void registerTextures() {
        PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
        PackScenes.registerSolidTexture(HALF_CLEAR, 0x80_FF_FF_FF);
        PackScenes.registerSolidTexture(ORANGE, 0xFF_40_8C_E6);
        PackScenes.registerSolidTexture(GLOW_MAP, 0xFF_1A_80_FF);
        // LabPBR, as ABGR: smooth, a metal of the albedo's colour, no emission
        PackScenes.registerSolidTexture(METAL_MAP, 0xFF_00_FF_FF);
        // unoccluded and flat, green low: leaning up the texture
        PackScenes.registerSolidTexture(BENT_MAP, 0xFF_FF_26_80);
        NativeImage checker = new NativeImage(16, 16, true);
        NativeImage halves = new NativeImage(2, 2, true);
        for (int i = 0; i < 256; i++) {
            checker.setPixelRGBA(i % 16, i / 16, (i % 16 / 2 + i / 16 / 2) % 2 == 0 ? 0xFF_40_C0_F0 : 0x00_40_C0_F0);
        }
        for (int x = 0; x < 2; x++) {
            halves.setPixelRGBA(x, 0, 0xFF_FF_FF_FF);
            halves.setPixelRGBA(x, 1, 0xFF_00_00_00);
        }
        var textures = Minecraft.getInstance().getTextureManager();
        textures.register(CHECKER, new DynamicTexture(checker));
        textures.register(HALVES, new DynamicTexture(halves));
    }

    private PrefabInstance place(TestContext ctx) {
        places.clear();
        String cube = mesh(ctx, "PackGraphCube", EsFixtures.propCube());
        String sphere = mesh(ctx, "PackGraphSphere", IrisPbrScenario.uvSphere("PackGraphSphere", RADIUS, 32, 20));
        String small = mesh(ctx, "PackGraphSmall", IrisPbrScenario.uvSphere("PackGraphSmall", RADIUS - PUSH, 32, 20));
        String bowl = mesh(ctx, "PackGraphBowl", bowl());
        String morphed = mesh(ctx, "PackGraphMorphed", IrisLatePassCasesScenario.morphedSphere());
        String skinned = mesh(ctx, "PackGraphSkinned", CustomPrimitiveDataScenario.skinnedSphere("PackGraphSkinned"));

        ESObject root = new ESObject("PackGraphs");
        ESObject slab = new ESObject("Slab");
        slab.transform().localPosition(0f, -1.6f, 0f);
        slab.transform().localScale(40f, 0.5f, 30f);
        MeshRendererComponent floor = slab.addComponent(new MeshRendererComponent());
        floor.setMeshName(cube);
        floor.setMaterials(new String[] {
            material(ctx, "PackGraphSlab", lit("PackGraphSlab").withParam(BuiltinShaders.TINT, grey(0.55f)))
        });
        root.addChild(slab);
        ESObject references = new ESObject(REFERENCES);
        ESObject graphs = new ESObject(GRAPHS);
        root.addChild(references);
        root.addChild(graphs);

        Map<String, Look> looks = looks();
        looks.computeIfPresent(GLOW, (name, look) -> new Look(unlit(GLOW_MAP), look.graph()));
        Look lit = looks.get("Lit");
        int at = 0;
        for (var look : looks.entrySet()) {
            String name = look.getKey();
            String mesh = name.equals("Bowl") ? bowl : sphere;
            String graphMesh = name.equals("Pushed") ? small : mesh;
            pair(ctx, references, graphs, name, at % 5, at / 5, mesh, graphMesh, look.getValue());
            if (name.equals(GLOW)) {
                MaterialData shown = look.getValue().graph().withShader(SHOWN_AS_IS);
                String material = material(ctx, "PackGraph" + AS_IS, shown);
                MeshRendererComponent outer = rigid(graphs, AS_IS, at % 5, at / 5, sphere, material);
                // less than a millimetre under it another, whose glow is not to come through
                ESObject inner = new ESObject("Inner");
                inner.transform().localScale(0.999f, 0.999f, 0.999f);
                MeshRendererComponent hidden = inner.addComponent(new MeshRendererComponent());
                hidden.setMeshName(sphere);
                hidden.setMaterials(new String[] {material});
                outer.owner().addChild(inner);
            }
            at++;
        }

        painted(ctx, references, graphs, "Painted1", 0, 2, sphere, new Vector4f(0.9f, 0.2f, 0.2f, 1f), false);
        painted(ctx, references, graphs, "Painted2", 1, 2, sphere, new Vector4f(0.2f, 0.9f, 0.2f, 1f), false);
        painted(ctx, references, graphs, "Painted3", 2, 2, sphere, new Vector4f(0.2f, 0.3f, 0.9f, 1f), false);
        for (MeshRendererComponent renderer : pair(ctx, references, graphs, "Morphed", 3, 2, morphed, morphed, lit)) {
            renderer.setMorphWeight(IrisLatePassCasesScenario.GROW, -0.5f);
        }
        skinned(references, "Skinned", 4, 2, skinned, material(ctx, "PackGraphSkinnedLit", lit.reference()));
        skinned(graphs, "Skinned", 4, 2, skinned, material(ctx, "PackGraphSkinnedGraph", lit.graph()));

        for (int i = 0; i < 2; i++) {
            for (MeshRendererComponent renderer :
                    pair(ctx, references, graphs, "Static" + (i + 1), i, 3, sphere, sphere, lit)) {
                renderer.setStaticBatching(true);
            }
        }
        painted(ctx, references, graphs, "StaticPainted1", 2, 3, sphere, new Vector4f(0.9f, 0.9f, 0.2f, 1f), true);
        painted(ctx, references, graphs, "StaticPainted2", 3, 3, sphere, new Vector4f(0.8f, 0.2f, 0.9f, 1f), true);
        // over the graph by the pack's plain program, over es:lit by the one under it
        String squares = material(ctx, "PackGraphSquares", looks.get("Cut").reference());
        for (MeshRendererComponent renderer : pair(ctx, references, graphs, "Overlaid", 4, 3, sphere, sphere, lit)) {
            renderer.setOverlayMaterials(List.of(squares), false, 0);
        }

        var player = ctx.mc().player;
        return LocalPrefabs.spawn(
                ctx.mc().level,
                root,
                new Vec3(player.getX(), player.getEyeY() - 7.6, player.getZ() + 6.2),
                new Quaternionf(),
                null);
    }

    private MeshRendererComponent[] pair(
            TestContext ctx,
            ESObject references,
            ESObject graphs,
            String name,
            int column,
            int row,
            String referenceMesh,
            String graphMesh,
            Look look) {
        return new MeshRendererComponent[] {
            rigid(
                    references,
                    name,
                    column,
                    row,
                    referenceMesh,
                    material(ctx, "PackGraph" + name + "Reference", look.reference())),
            rigid(graphs, name, column, row, graphMesh, material(ctx, "PackGraph" + name, look.graph()))
        };
    }

    /** One of the spheres sharing a graph and a material, its colour in its renderer; a material of its own in es:lit. */
    private void painted(
            TestContext ctx,
            ESObject references,
            ESObject graphs,
            String name,
            int column,
            int row,
            String mesh,
            Vector4f paint,
            boolean merged) {
        MeshRendererComponent reference = rigid(
                references,
                name,
                column,
                row,
                mesh,
                material(
                        ctx,
                        "PackGraph" + name + "Reference",
                        lit("").withParam(
                                        BuiltinShaders.TINT, MaterialValue.color(paint.x, paint.y, paint.z, paint.w))));
        MeshRendererComponent graph = rigid(
                graphs,
                name,
                column,
                row,
                mesh,
                material(
                        ctx,
                        "PackGraphPainted",
                        MaterialData.defaultMaterial("").withShader(PAINTED)));
        graph.setDefaultCustomPrimitiveDataVector4(PAINT_AT, paint);
        reference.setStaticBatching(merged);
        graph.setStaticBatching(merged);
    }

    private MeshRendererComponent rigid(
            ESObject parent, String name, int column, int row, String mesh, String material) {
        ESObject child = new ESObject(name);
        at(child, name, column, row);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        parent.addChild(child);
        return renderer;
    }

    private void skinned(ESObject parent, String name, int column, int row, String mesh, String material) {
        ESObject body = new ESObject(name);
        at(body, name, column, row);
        ESObject bone = new ESObject(CustomPrimitiveDataScenario.BONE);
        body.addChild(bone);
        SkinnedMeshRendererComponent renderer = body.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setBones(new ESObject[] {bone});
        parent.addChild(body);
    }

    private void at(ESObject object, String name, int column, int row) {
        Vector3f place = new Vector3f((column - 2) * 2.4f, 0f, (row - 1.5f) * 2.3f);
        places.put(name, place);
        object.transform().localPosition(place.x, place.y, place.z);
        // turned, so no axis of the object is the world's
        object.transform().localRotation(new Quaternionf().rotateYXZ(0.6f, 0.35f, -0.2f));
    }

    /** The lower half of the sphere, open above: seen from above, its inside. */
    private static Mesh bowl() {
        SubMesh sphere =
                IrisPbrScenario.uvSphere("PackGraphBowl", RADIUS, 32, 20).submesh(0);
        int[] indices = sphere.indices();
        return new Mesh("PackGraphBowl", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(
                    0,
                    sphere.positions(),
                    sphere.normals(),
                    sphere.uv0(),
                    null,
                    null,
                    null,
                    Arrays.copyOfRange(indices, indices.length / 2, indices.length))
        });
    }

    /** White {@code es:lit}, once {@link #registerTextures} ran. */
    static MaterialData lit(String name) {
        return MaterialData.defaultMaterial(name).withParam(BuiltinShaders.BASE_COLOR, map(WHITE));
    }

    /**
     * {@code es:lit} in the colour of {@code Lit} above, by its texture: a pack may read no vertex colour in one
     * dimension's entity program while it does in another's.
     */
    static MaterialData litByTexture() {
        return lit("").withParam(BuiltinShaders.BASE_COLOR, map(ORANGE));
    }

    /** {@code es:unlit} in a colour, whose texture this registers: render thread. */
    static MaterialData unlit(float red, float green, float blue) {
        int abgr = FastColor.ABGR32.color(255, channel(blue), channel(green), channel(red));
        ResourceLocation color = texture("unlit_" + Integer.toHexString(abgr));
        PackScenes.registerSolidTexture(color, abgr);
        return unlit(color);
    }

    private static MaterialData unlit(ResourceLocation color) {
        return MaterialData.defaultMaterial("")
                .withShader(BuiltinShaders.UNLIT_ID)
                .withParam(BuiltinShaders.BASE_COLOR, map(color));
    }

    private static int channel(float value) {
        return Math.round(Math.clamp(value, 0f, 1f) * 255);
    }

    static MaterialValue map(ResourceLocation texture) {
        return MaterialValue.texture(TextureBinding.of(new GameTextureSource(texture, false)));
    }

    private static MaterialValue grey(float level) {
        return MaterialValue.color(level, level, level, 1f);
    }

    static String material(TestContext ctx, String name, MaterialData material) {
        return ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, name, material.withName(name));
    }

    static String mesh(TestContext ctx, String name, Mesh mesh) {
        return ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, name, mesh);
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_graph_" + name);
    }

    private static Vec3 origin(TestContext ctx) {
        return ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f);
    }

    private static void show(TestContext ctx, String group, boolean visible) {
        child(ctx, group, null).setVisible(visible);
    }

    private static ESObject child(TestContext ctx, String group, @Nullable String name) {
        ESObject found = ctx.<PrefabInstance>get(PLACED).root().findByName(group);
        return name == null ? found : found.findByName(name);
    }
}
