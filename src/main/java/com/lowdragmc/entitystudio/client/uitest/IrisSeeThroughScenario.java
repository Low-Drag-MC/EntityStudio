package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.uitest.PackScenes.Seen;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.test.ShaderGraphFixtures;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariants;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.irisshaders.iris.Iris;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.ParticleStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>What is lit and blends shows what is behind it, under every pack</b> (doc 85): spheres of see-through material
 * before a wall of black and white stripes, and how much of the stripes' contrast is left where one is in front. Many
 * packs draw an entity solid whatever its alpha; there the spheres go through the pack's water program, once it has lit
 * what is behind them. On a shader graph and on {@code es:lit}, batched and drawn alone, skinned, with a glint and a
 * glow over them, half a mesh and one behind another; an opaque one beside them shows none of the stripes. Laid over an
 * opaque material they show that; and of one whose texture is clear nothing is seen, not its glow, nor a glint or a
 * decal laid over it. What is ours to draw among them keeps its place: a glow or a see-through one of ours under an
 * opaque overlay is not seen, and a pass of ours under a see-through one is, through it where it left its depth.
 *
 * <p>Then at night, where what glows is told from what does not; under water; and with the pack read again.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_see_through verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_see_through",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisSeeThroughScenario implements UIScenario {

    private static final String GLASS = "es_uitest:pack_glass";
    private static final String SOLID = "es_uitest:pack_lit";
    private static final String GLOWING_GLASS = "es_uitest:pack_glowing_glass";
    private static final String RED = "es_uitest:pack_red_after";
    private static final String BLUE = "es_uitest:pack_blue_after";

    private static final String AT = "es.iris_see_through.at";
    private static final String PLACED = "es.iris_see_through.placed";
    private static final String CLOUDS_WAS = "es.iris_see_through.clouds_was";
    private static final String PARTICLES_WAS = "es.iris_see_through.particles_was";
    private static final String DAYLIGHT_WAS = "es.iris_see_through.daylight_was";
    private static final String BARE = "es.iris_see_through.bare";
    private static final String BEFORE_STRIPES = "es.iris_see_through.before_stripes";
    private static final String AFTER_STRIPES = "es.iris_see_through.after_stripes";

    private static final float RADIUS = 0.75f;
    private static final int AHEAD = 7;
    private static final int WALL = 12;

    /** Those in one draw with others of their kind, and what our own programs draw over them after the pack. */
    private static final int BATCHED = 21;

    private static final int ALONE = 1;
    /**
     * What no pack draws, whatever it does with the rest: five red passes, a glint over one and what is see-through over
     * three others once more, a glow laid over that of one, a section on a blue one, and four of {@code es:unlit}.
     */
    private static final int OURS = 16;
    /** With three glints and five glows: that of one all under an opaque overlay is not drawn, nor is the one it is on. */
    private static final int OVER = OURS + 8;
    /** Of the glows, those of {@code es:lit}, that one's too: the other is a graph's. */
    private static final int LIT_GLOWS = 5;
    /**
     * How much what is in a pack's glowing picture may change with it, and what is only near that. Solas lays twice the
     * bloom over it under water, and what is of ours is off by some of that, as the pack is measured next to a light
     * stripe or a dark one. Where they show, it is 40 and more.
     */
    private static final double GLOW_UNDER_WATER = 30;

    private static final double GLOW_OF_OTHERS = 3;

    private static final String BEHIND = "Behind";
    private static final String OPAQUE = "Opaque";
    private static final String CLEAR = "Clear";
    /** Clear as that one, with a glint over it, and with a see-through decal under one. */
    private static final List<String> CLEAR_UNDER = List.of("ClearGlint", "ClearDecal");
    /** The decal over the same with nothing cut out. */
    private static final String DECAL = "Decal";
    /** A glowing one all under an opaque overlay. */
    private static final String COVERED = "Covered";
    /** A dark one under a red pass of ours that writes no depth, under a see-through one. */
    private static final String STACK = "Stack";
    /** The same with one that does, so the see-through one goes over it. */
    private static final String ON_OURS = "OnOurs";
    /** That once more with {@code es:lit} see-through and glowing, and with the glow an unlit pass over it instead. */
    private static final String GLOW_ON_OURS = "GlowOnOurs";

    private static final String GLOW_LAID_ON_OURS = "LaidOnOurs";
    /** A dark one under such a pass under a glint. */
    private static final String GLINT_ON_OURS = "GlintOnOurs";
    /** A see-through one no pack draws, all under an opaque overlay. */
    private static final String WRAPPED = "Wrapped";
    /** {@code es:unlit}, see-through, before another such one, and opaque on the same half clear texture. */
    private static final String UNLIT = "Unlit";

    private static final String UNLIT_TWICE = "UnlitTwice";
    private static final String UNLIT_OPAQUE = "UnlitOpaque";
    /** The see-through graph and {@code es:lit} laid over a light material and over a dark one. */
    private static final List<String> LAID = List.of("OnLight", "OnDark", "LitOnLight", "LitOnDark");

    private static final ResourceLocation CLEAR_MAP =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pack_clear");

    /** Where the middle of what is measured of each is, from the camera, its row and column in the picture. */
    private final Map<String, Vector3f> places = new LinkedHashMap<>();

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
        s.teardown("the spheres, the graphs and the clouds gone back", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            IrisGraphSurfaceScenario.uninstall();
            ShaderGraphs.unregister(GLOWING_GLASS);
            ShaderGraphs.unregister(RED);
            ShaderGraphs.unregister(BLUE);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
                ctx.mc().options.particles().set(ctx.get(PARTICLES_WAS));
            }
        });
        s.teardownServer("the wall and the water gone", sc -> {
            if (sc.get(AT) != null) {
                water(sc, false);
                wall(sc, null);
                daylight(sc).set(sc.<Boolean>get(DAYLIGHT_WAS), sc.server());
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR)
                .server("in the air in the morning, before a striped wall", sc -> {
                    var player = sc.player();
                    if (sc.get(PackScenes.DAY_TIME) == null) {
                        sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
                    }
                    PackScenes.command(sc, "time set 3000");
                    // under water the sun's rays would move from one sphere to the next
                    sc.put(DAYLIGHT_WAS, daylight(sc).get());
                    daylight(sc).set(false, sc.server());
                    BlockPos at = BlockPos.containing(player.getX() + 400, player.getY() + 60, player.getZ());
                    sc.put(AT, at);
                    player.connection.teleport(at.getX() + 0.5, at.getY() + 0.5 - 1.62, at.getZ() + 0.5, 0f, 0f);
                    wall(sc, Blocks.WHITE_CONCRETE);
                })
                .settleMs(3000)
                .step("the spheres, hidden", ctx -> {
                    ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
                    ctx.put(PARTICLES_WAS, ctx.mc().options.particles().get());
                    ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
                    // the specks in the water drift by before the camera
                    ctx.mc().options.particles().set(ParticleStatus.MINIMAL);
                    IrisGraphSurfaceScenario.install();
                    ShaderGraphs.register(GLOWING_GLASS, glowing());
                    ShaderGraphs.register(
                            RED, unlit(RenderTypeGraph.Settings.BlendMode.OPAQUE, new Vector3f(1f, 0.05f, 0.05f)));
                    ShaderGraphs.register(
                            BLUE, unlit(RenderTypeGraph.Settings.BlendMode.TRANSLUCENT, new Vector3f(0.05f, 0.1f, 1f)));
                    place(ctx);
                    show(ctx, false);
                });
        bareThenWith(s, "by day", "10_day");
        s.check("each shows the stripes by day", this::showsThrough)
                .check("laid over an opaque one it shows that", this::showsWhatItIsOn)
                .check("one of es:unlit shows them, two at once less", ctx -> {
                    Seen one = seen(ctx, UNLIT);
                    Seen two = seen(ctx, UNLIT_TWICE);
                    ctx.log("one " + one + ", two " + two);
                    return one.through() > 0.03 && two.through() < one.through() * 0.75;
                })
                .check("its glow over a pass of ours is there once", this::glowsOnce)
                .check("a glow adds its own colour, not the surface's again", ctx -> {
                    Seen lit = seen(ctx, "Lit");
                    Seen glowing = seen(ctx, "LitGlow");
                    ctx.log("es:lit " + lit + ", glowing orange " + glowing);
                    return glowing.red() - lit.red() > Math.max(5, glowing.green() - lit.green());
                });

        s.server("night", sc -> PackScenes.command(sc, "time set 18000"));
        bareThenWith(s, "at night", "20_night");
        s.check("what glows does", ctx -> glows(ctx));

        s.server("noon, under water", sc -> {
            PackScenes.command(sc, "time set 6000");
            // twelve blocks of water leave next to nothing of what only the sun lights
            wall(sc, Blocks.SEA_LANTERN);
            water(sc, true);
        });
        bareThenWith(s, "under water", "30_under_water");
        PackScenes.average(s, "the spheres before the stripes", BEFORE_STRIPES)
                .server(
                        "the stripes the other way round",
                        sc -> stripes(sc, sc.get(AT), Blocks.BLACK_CONCRETE, Blocks.SEA_LANTERN));
        PackScenes.waitUntilStill(s, "the spheres before those");
        PackScenes.average(s, "the spheres before those", AFTER_STRIPES)
                .check("each changes with them", this::changesWithThem);

        s.server("out of it, the morning again", sc -> {
                    PackScenes.command(sc, "time set 3000");
                    water(sc, false);
                    wall(sc, Blocks.WHITE_CONCRETE);
                })
                .step("the pack read again", ctx -> OfIris.reload());
        bareThenWith(s, "in the pack read again", "40_read_again");
        s.check("each shows the stripes as before", this::showsThrough);
    }

    /** The wall alone, then with the spheres before it, each drawn by the program it is to be drawn by. */
    private void bareThenWith(ScenarioBuilder s, String when, String screenshot) {
        PackScenes.change(s, "the wall alone " + when, ctx -> show(ctx, false));
        PackScenes.waitUntilStill(s, "the wall " + when)
                .step("photograph it", ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()))
                .step("the spheres before it", ctx -> show(ctx, true))
                .timeoutMs(60_000)
                .waitUntil("the pack's programs for them", ctx -> ctx.attempt() > 10 && OfIris.pending() == 0);
        PackScenes.waitUntilStill(s, "the spheres " + when)
                .screenshot(screenshot)
                .check("each drawn by the pack " + when + ", ours over them alone after it", ctx -> asDrawn(ctx));
    }

    /**
     * All that wait do, the most in batches; or in a pack that blends its entities none, and the glint its. A graph's
     * glow is ours there where the pack cannot be told of it, those of {@code es:lit} the pack's or ours, all of them:
     * whether by the right one is seen in how they look.
     */
    private static boolean asDrawn(TestContext ctx) {
        int waited = IrisDrawCall.waitedDrawsLastFrame();
        int batched = IrisDrawCall.batchedWaitedDrawsLastFrame();
        int late = LatePass.drawsLastFrame();
        int glow = PackScenes.graphGlowIsOurs() ? 1 : 0;
        ctx.log(waited + " drawn once the pack lit what is behind, " + batched + " of them batched, " + late
                + " by ours after the pack, " + glow + " a graph's glow the pack cannot be told of");
        return waited == 0
                ? late == OURS + glow || late == OURS + glow + LIT_GLOWS
                : waited == BATCHED + ALONE && batched == BATCHED && late == OVER;
    }

    /** How much of the stripes a sphere is to show. */
    private enum Shows {
        ALL,
        SOME,
        NONE,
        /** None, and drawn by ours: where that goes into a pack's picture, it glows and is glowed over as all of it. */
        NONE_BY_OURS,
        /**
         * Through two at once a pack may show next to nothing: the front one, and the other before it. And through what
         * no light reaches, where it is laid into a frame yet to be exposed: next to it the wall is dark.
         */
        ANY;

        static Shows of(String name) {
            return switch (name) {
                case BEHIND, UNLIT, UNLIT_TWICE -> ANY;
                case OPAQUE, DECAL, COVERED -> NONE;
                case STACK, ON_OURS, GLOW_ON_OURS, GLOW_LAID_ON_OURS, GLINT_ON_OURS, WRAPPED, UNLIT_OPAQUE ->
                    NONE_BY_OURS;
                case CLEAR -> ALL;
                default -> CLEAR_UNDER.contains(name) ? ALL : LAID.contains(name) ? NONE : SOME;
            };
        }
    }

    private boolean showsThrough(TestContext ctx) {
        boolean all = true;
        Seen graph = seen(ctx, "Graph");
        for (String name : places.keySet()) {
            Seen seen = seen(ctx, name);
            boolean right =
                    switch (Shows.of(name)) {
                        case ALL -> Math.abs(seen.through() - 1) < 0.15 && showsNothing(ctx, name);
                        case SOME -> seen.through() > Seen.SHOWS;
                        case NONE, NONE_BY_OURS -> seen.hidesNextTo(graph);
                        case ANY -> true;
                    };
            ctx.log(String.format(Locale.ROOT, "%s %-10s %s", right ? "  " : "! ", name, seen));
            all &= right;
        }
        return all;
    }

    /**
     * {@link #showsThrough} under water, where packs move light over the wall or bend the whole picture: told by how
     * much each changes as the stripes change places, next to the wall beside it and to those that hide them. The glow
     * changes with them too, which there is up to half of the picture.
     */
    private boolean changesWithThem(TestContext ctx) {
        boolean all = true;
        double graph = changed(ctx, places.get("Graph"));
        double hidden = places.keySet().stream()
                .filter(name -> Shows.of(name) == Shows.NONE)
                .mapToDouble(name -> changed(ctx, places.get(name)))
                .average()
                .orElseThrow();
        for (String name : places.keySet()) {
            Vector3f place = places.get(name);
            double changed = changed(ctx, place);
            // the gap towards the middle of the picture: some packs darken the wall towards the edges
            double wall = changed(
                    ctx,
                    new Vector3f(
                            place.x > 0 ? place.x - 1 : place.x + 1, place.y > 0 ? place.y - 1 : place.y + 1, AHEAD));
            boolean right =
                    switch (Shows.of(name)) {
                        case ALL -> changed > hidden + wall / 4; // rays of light make the wall itself uneven
                        case SOME -> changed > hidden + wall * Seen.SHOWS / 2; // dimmed by the water behind it too
                        case NONE -> changed < Math.max(graph / 2, wall * Seen.SHOWS) + GLOW_OF_OTHERS;
                        case NONE_BY_OURS -> changed < GLOW_UNDER_WATER;
                        case ANY -> true;
                    };
            ctx.log(String.format(
                    Locale.ROOT,
                    "%s %-10s changes by %.1f, the wall by %.1f",
                    right ? "  " : "! ",
                    name,
                    changed,
                    wall));
            all &= right;
        }
        return all;
    }

    /** Of the middle of a sphere: a pack that bends the picture shows it off its place, Potato by most of its radius. */
    private static double changed(TestContext ctx, Vector3f place) {
        return PackScenes.changed(
                ctx, ctx.get(BEFORE_STRIPES), ctx.get(AFTER_STRIPES), inLevel(ctx, place), RADIUS * 0.2);
    }

    /** Whether the wall is as it was, but for what the clear one changes. */
    private boolean showsNothing(TestContext ctx, String name) {
        double changed = PackScenes.changed(ctx, ctx.get(BARE), centre(ctx, name), RADIUS * 0.4);
        double clear = PackScenes.changed(ctx, ctx.get(BARE), centre(ctx, CLEAR), RADIUS * 0.4);
        ctx.log(String.format(Locale.ROOT, "   %s changed the wall by %.1f, %s by %.1f", name, changed, CLEAR, clear));
        return changed < clear + 5;
    }

    /** The light one lighter than the dark one, and both in the colour of what is laid over them. */
    private boolean showsWhatItIsOn(TestContext ctx) {
        Seen decal = seen(ctx, DECAL);
        Seen stack = seen(ctx, STACK);
        Seen wrapped = seen(ctx, WRAPPED);
        Seen onOurs = seen(ctx, ON_OURS);
        Seen onDark = seen(ctx, LAID.get(1));
        ctx.log("a decal " + decal + ", a pass of ours under a see-through one " + stack + ", with depth " + onOurs
                + ", an opaque one over a blue one of ours " + wrapped);
        boolean all = decal.green() > decal.red() + 5
                && stack.red() > stack.green() + 40
                && onOurs.green() > stack.green() + 15
                && onOurs.red() > onDark.red() + 15
                && wrapped.red() > wrapped.blue() + 5;
        for (int i = 0; i < LAID.size(); i += 2) {
            Seen light = seen(ctx, LAID.get(i));
            Seen dark = seen(ctx, LAID.get(i + 1));
            boolean right = light.brightness() > dark.brightness() + 10
                    && light.green() > light.red() + 5
                    && dark.green() > dark.red() + 2; // a pack's glass may only tint what is behind it: here near black
            ctx.log((right ? "   " : "!  ") + LAID.get(i) + " " + light + ", on a dark one " + dark);
            all &= right;
        }
        return all;
    }

    /**
     * What is drawn over a pass of ours once more has its glow in it, unless that is drawn by itself: as light as the
     * same one with no glow under an unlit pass of the glow's colour. By their green, which the red under them leaves
     * room for.
     */
    private boolean glowsOnce(TestContext ctx) {
        Seen without = seen(ctx, ON_OURS);
        Seen glowing = seen(ctx, GLOW_ON_OURS);
        Seen laid = seen(ctx, GLOW_LAID_ON_OURS);
        double added = laid.green() - without.green();
        ctx.log("without a glow " + without + ", glowing " + glowing + ", an unlit glow over it " + laid);
        return added > 8 && Math.abs(glowing.green() - laid.green()) < added / 2;
    }

    private boolean glows(TestContext ctx) {
        Seen graph = seen(ctx, "Graph");
        Seen glow = seen(ctx, "Glow");
        Seen lit = seen(ctx, "Lit");
        Seen litGlow = seen(ctx, "LitGlow");
        ctx.log("on a graph " + graph + ", glowing " + glow);
        ctx.log("on es:lit " + lit + ", glowing " + litGlow);
        Seen opaque = seen(ctx, OPAQUE);
        Seen covered = seen(ctx, COVERED);
        ctx.log("an opaque one " + opaque + ", over a glowing one " + covered);
        return glow.brightness() > graph.brightness() + 5
                && litGlow.brightness() > lit.brightness() + 5
                && covered.red() < opaque.red() + 15;
    }

    private Seen seen(TestContext ctx, String name) {
        return PackScenes.seen(ctx, ctx.get(BARE), centre(ctx, name), RADIUS * 0.4);
    }

    private Vec3 centre(TestContext ctx, String name) {
        return inLevel(ctx, places.get(name));
    }

    private static Vec3 inLevel(TestContext ctx, Vector3f place) {
        return ctx.mc().gameRenderer.getMainCamera().getPosition().add(new Vec3(place));
    }

    // ---- the spheres

    /** The see-through graph, glowing as well. */
    static ESShaderGraph glowing() {
        ESShaderGraph graph = IrisGraphSurfaceScenario.graphs().get(GLASS);
        ShaderGraphBuilder.constant(
                ShaderGraphFixtures.addBlock(graph, ShaderGraphFixtures.fragment(graph), FragmentEmissionBlock.class),
                "color",
                new Vector3f(0.5f, 0.25f, 0.05f));
        return graph;
    }

    private void place(TestContext ctx) {
        MaterialData lit = IrisGraphSurfaceScenario.looks().get("Glass").reference();
        MaterialData graph = lit.withShader(GLASS);
        String glass = material(ctx, "Graph", graph);
        String ball = IrisGraphSurfaceScenario.mesh(
                ctx, "PackSeeThrough", IrisPbrScenario.uvSphere("PackSeeThrough", RADIUS, 32, 20));

        ESObject root = new ESObject("PackSeeThrough");
        sphere(root, "Graph", 0, 0, ball, glass);
        String litGlass = material(ctx, "Lit", lit);
        sphere(root, "Lit", 1, 0, ball, litGlass);
        ((MeshRendererComponent) sphere(root, "Sorted", 2, 0, ball, glass)).setSortMode(MeshSortMode.DISTANCE);
        skinned(root, "Skinned", 3, 0, skinnedMesh(ctx), glass);
        String glint = material(ctx, "Glint", MaterialData.defaultMaterial("").withShader(BuiltinShaders.GLINT_ID));
        over(sphere(root, "Glint", 4, 0, ball, glass), glint);
        sphere(root, "Glow", 0, 1, ball, material(ctx, "Glow", lit.withShader(GLOWING_GLASS)));
        MaterialData glowingLit =
                lit.withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(0.5f, 0.25f, 0.05f, 1f));
        String litGlow = material(ctx, "LitGlow", glowingLit);
        sphere(root, "LitGlow", 1, 1, ball, litGlow);
        String solid = material(ctx, "Solid", opaque());
        sphere(root, "Half", 2, 1, halves(ctx), solid, glass);
        places.get("Half").add(0f, -RADIUS / 2, 0f);
        sphere(root, BEHIND, 3, 1, ball, glass);
        behind(
                root.findByName(BEHIND),
                new Vector3f(0f, 0f, 2f),
                ball,
                material(
                        ctx,
                        "Further",
                        graph.withParam(BuiltinShaders.TINT, MaterialValue.color(0.9f, 0.2f, 0.2f, 1f))));
        MaterialData unlit = lit.withShader(BuiltinShaders.UNLIT_ID);
        String unlitGlass = material(ctx, "Unlit", unlit);
        sphere(root, UNLIT, -1, 3, ball, unlitGlass);
        sphere(root, UNLIT_TWICE, 5, 1, ball, unlitGlass);
        // where the eyes see it right behind the other
        behind(root.findByName(UNLIT_TWICE), places.get(UNLIT_TWICE).mul(2f / AHEAD, new Vector3f()), ball, unlitGlass);
        sphere(root, UNLIT_OPAQUE, -1, 0, ball, material(ctx, "UnlitOpaque", unlit.withBlend(BlendMode.OPAQUE)));
        sphere(root, OPAQUE, 4, 1, ball, solid);
        String light = material(
                ctx, "Light", opaque().withParam(BuiltinShaders.TINT, MaterialValue.color(0.9f, 0.9f, 0.9f, 1f)));
        String dark = material(
                ctx, "Dark", opaque().withParam(BuiltinShaders.TINT, MaterialValue.color(0.05f, 0.05f, 0.05f, 1f)));
        for (int i = 0; i < LAID.size(); i++) {
            over(sphere(root, LAID.get(i), i, 2, ball, i % 2 == 0 ? light : dark), i < 2 ? glass : litGlass);
        }
        PackScenes.registerSolidTexture(CLEAR_MAP, 0x00_FF_FF_FF);
        MaterialValue clear = IrisGraphSurfaceScenario.map(CLEAR_MAP);
        String clearGlow = material(ctx, "Clear", glowingLit.withParam(BuiltinShaders.BASE_COLOR, clear));
        sphere(root, CLEAR, 4, 2, ball, clearGlow);

        MaterialData cut = IrisGraphSurfaceScenario.looks()
                .get("Lit")
                .reference()
                .withBlend(BlendMode.CUTOUT)
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.9f, 0.9f, 0.9f, 1f));
        String decal = material(ctx, "Decal", lit.withShader(BuiltinShaders.LIT_DECAL_ID));
        over(sphere(root, CLEAR_UNDER.get(0), 0, 3, ball, clearGlow), glint);
        over(
                sphere(
                        root,
                        CLEAR_UNDER.get(1),
                        1,
                        3,
                        ball,
                        material(ctx, "ClearCut", cut.withParam(BuiltinShaders.BASE_COLOR, clear))),
                decal,
                glint);
        over(sphere(root, DECAL, 2, 3, ball, material(ctx, "Cut", cut)), decal);
        over(sphere(root, COVERED, 3, 3, ball, litGlow), solid);
        String red = material(ctx, "Red", MaterialData.defaultMaterial("").withShader(RED));
        over(sphere(root, STACK, 4, 3, ball, dark), red, glass);
        String redWithDepth = material(ctx, "RedWithDepth", IrisGraphSurfaceScenario.unlit(1f, 0.05f, 0.05f));
        over(sphere(root, ON_OURS, 5, 0, ball, dark), redWithDepth, glass);
        over(sphere(root, GLOW_ON_OURS, -1, 2, ball, dark), redWithDepth, litGlow);
        String glowAlone = material(
                ctx,
                "GlowAlone",
                MaterialData.defaultMaterial("")
                        .withShader(BuiltinShaders.UNLIT_ID)
                        .withBlend(BlendMode.ADDITIVE)
                        // as clear as what it lies on
                        .withParam(BuiltinShaders.BASE_COLOR, lit.param(BuiltinShaders.BASE_COLOR))
                        .withParam(BuiltinShaders.TINT, glowingLit.param(BuiltinShaders.EMISSION_COLOR)));
        over(sphere(root, GLOW_LAID_ON_OURS, -1, 1, ball, dark), redWithDepth, litGlass, glowAlone);
        over(sphere(root, GLINT_ON_OURS, 5, 2, ball, dark), red, glint);
        String blue = material(ctx, "Blue", MaterialData.defaultMaterial("").withShader(BLUE));
        over(sphere(root, WRAPPED, 5, 3, ball, blue), solid);

        ctx.put(
                PLACED,
                LocalPrefabs.spawn(
                        ctx.mc().level,
                        root,
                        ctx.mc().gameRenderer.getMainCamera().getPosition(),
                        new Quaternionf(),
                        null));
    }

    private static void behind(ESObject front, Vector3f by, String mesh, String material) {
        ESObject further = new ESObject("Further");
        further.transform().localPosition(by.x, by.y, by.z);
        MeshRendererComponent renderer = further.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        front.addChild(further);
    }

    private static void over(MeshRendererBase renderer, String... overlays) {
        renderer.setOverlayMaterials(List.of(overlays), false, 0);
    }

    /** Of that colour, unlit: a pass no pack draws. */
    private static ESShaderGraph unlit(RenderTypeGraph.Settings.BlendMode blend, Vector3f color) {
        ESShaderGraph graph = ShaderGraphFixtures.emptyGraph();
        graph.setSettings(ShaderGraphFixtures.settings(blend, RenderTypeGraph.Settings.DepthTest.LEQUAL, false, true)
                .withShadingModel(RenderTypeGraph.Settings.ShadingModel.UNLIT));
        ShaderGraphBuilder.constant(
                ShaderGraphFixtures.addBlock(graph, ShaderGraphFixtures.fragment(graph), FragmentBaseColorBlock.class),
                "color",
                color);
        ShaderGraphBuilder.constant(
                ShaderGraphFixtures.addBlock(graph, ShaderGraphFixtures.fragment(graph), FragmentAlphaBlock.class),
                "alpha",
                0.6f);
        return graph;
    }

    private static MaterialData opaque() {
        return IrisGraphSurfaceScenario.looks().get("Lit").reference().withShader(SOLID);
    }

    private static String material(TestContext ctx, String name, MaterialData look) {
        return IrisGraphSurfaceScenario.material(ctx, "PackSeeThrough" + name, look);
    }

    private static String skinnedMesh(TestContext ctx) {
        return IrisGraphSurfaceScenario.mesh(
                ctx, "PackSeeThroughSkinned", CustomPrimitiveDataScenario.skinnedSphere("PackSeeThroughSkinned"));
    }

    /** A sphere whose lower half is a section of its own. */
    private static String halves(TestContext ctx) {
        SubMesh sphere =
                IrisPbrScenario.uvSphere("PackSeeThroughHalves", RADIUS, 32, 20).submesh(0);
        int[] indices = sphere.indices();
        int middle = indices.length / 2;
        return IrisGraphSurfaceScenario.mesh(
                ctx,
                "PackSeeThroughHalves",
                new Mesh("PackSeeThroughHalves", new String[0], new Matrix4f[0], new SubMesh[] {
                    half(sphere, 0, Arrays.copyOfRange(indices, 0, middle)),
                    half(sphere, 1, Arrays.copyOfRange(indices, middle, indices.length))
                }));
    }

    private static SubMesh half(SubMesh sphere, int slot, int[] indices) {
        return new SubMesh(slot, sphere.positions(), sphere.normals(), sphere.uv0(), null, null, null, indices);
    }

    private MeshRendererBase sphere(ESObject root, String name, int column, int row, String mesh, String... materials) {
        ESObject child = object(root, name, column, row);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(materials);
        return renderer;
    }

    private void skinned(ESObject root, String name, int column, int row, String mesh, String material) {
        ESObject child = object(root, name, column, row);
        ESObject bone = new ESObject(CustomPrimitiveDataScenario.BONE);
        child.addChild(bone);
        SkinnedMeshRendererComponent renderer = child.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setBones(new ESObject[] {bone});
    }

    /** One of six across, from the picture's left, and four down; one before the first there is room for as well. */
    private ESObject object(ESObject root, String name, int column, int row) {
        ESObject child = new ESObject(name);
        Vector3f place = new Vector3f(4f - 2f * column, 3f - 2f * row, AHEAD);
        places.put(name, place);
        child.transform().localPosition(place.x, place.y, place.z);
        root.addChild(child);
        return child;
    }

    private static void show(TestContext ctx, boolean visible) {
        ctx.<PrefabInstance>get(PLACED).root().setVisible(visible);
    }

    // ---- what is behind them, and what lights it

    private static GameRules.BooleanValue daylight(ServerContext sc) {
        return sc.level().getGameRules().getRule(GameRules.RULE_DAYLIGHT);
    }

    private static void wall(ServerContext sc, @Nullable Block white) {
        stripes(sc, sc.get(AT), white, white == null ? null : Blocks.BLACK_CONCRETE);
    }

    /** Stripes of the two, that of {@code at} of the first, twelve blocks south of it; none for null. */
    static void stripes(ServerContext sc, BlockPos at, @Nullable Block first, @Nullable Block second) {
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-16, -8, WALL), at.offset(16, 8, WALL))) {
            Block block = (pos.getX() - at.getX() & 1) == 0 ? first : second;
            set(sc, pos, block == null ? Blocks.AIR : block);
        }
    }

    /** Water from behind the camera to the wall, held by barriers. */
    private static void water(ServerContext sc, boolean there) {
        BlockPos at = sc.get(AT);
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-12, -8, -3), at.offset(12, 8, WALL - 1))) {
            BlockPos from = pos.subtract(at);
            boolean edge = Math.abs(from.getX()) == 12 || Math.abs(from.getY()) == 8 || from.getZ() == -3;
            set(sc, pos, !there ? Blocks.AIR : edge ? Blocks.BARRIER : Blocks.WATER);
        }
    }

    private static void set(ServerContext sc, BlockPos pos, Block block) {
        BlockState state = block.defaultBlockState();
        // seen by the client, no neighbour told: nothing starts to flow
        sc.level().setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** Everything naming a type that needs Iris, asked only once a pack is known to be in use. */
    private static final class OfIris {

        private static int pending() {
            return PackVariants.pending();
        }

        private static void reload() {
            try {
                Iris.reload();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
