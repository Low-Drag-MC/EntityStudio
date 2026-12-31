package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Lens;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.OneMinusNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneDepthNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.PhotonConfig;
import com.lowdragmc.photon.client.compat.iris.IrisCompat;
import com.lowdragmc.photon.client.compat.iris.IrisCompositeMode;
import com.lowdragmc.photon.client.compat.iris.PackScene;
import com.lowdragmc.photon.client.fx.BlockEffectExecutor;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.MaterialSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.RendererSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.material.kila.KilaMaterial;
import com.lowdragmc.photon.client.gameobject.emitter.data.material.kila.KilaTextures;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

/**
 * <b>What a surface of ours reads of the picture behind it is what shows there, and ours, the effects and the game's
 * particles hide each other as without a pack, in the picture of a pack and over its finished frame alike.</b>
 *
 * <ul>
 *   <li>A surface that puts out what it reads (Scene Color) is not seen, over a wall and over the sky, whether it
 *       blends and whether it writes depth. The same giving one minus that is: it is drawn, and there.</li>
 *   <li>What blends and writes depth shows the sky behind it: some packs leave the sky out behind any depth.</li>
 *   <li>An effect is seen before a surface and not behind one that hides it, whether it is drawn with the opaque world
 *       or after it; so is a particle of the game's.</li>
 *   <li>An overlay lies over a surface that is drawn last of all.</li>
 *   <li>What is drawn last of all hides what reads the depth behind it, is in the depth read before it, and is not bent
 *       by what refracts behind it.</li>
 * </ul>
 *
 * <p>Every pack is told to have ours after its own passes, those too whose particles ours could join.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_scene_color verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_scene_color",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisSceneColorScenario implements UIScenario {

    /** Of what reads the scene, and of the plain colour that lets some of it through. */
    private enum Kind {
        OPAQUE(BlendMode.OPAQUE, true),
        BLENDED(BlendMode.TRANSLUCENT, false),
        SOLID(BlendMode.TRANSLUCENT, true);

        private final BlendMode blend;
        private final boolean depthWrite;

        Kind(BlendMode blend, boolean depthWrite) {
            this.blend = blend;
            this.depthWrite = depthWrite;
        }

        String same() {
            return "es_uitest:scene_same_" + name().toLowerCase(Locale.ROOT);
        }

        String inverted() {
            return "es_uitest:scene_inverted_" + name().toLowerCase(Locale.ROOT);
        }

        String tint() {
            return "es_uitest:scene_tint_" + name().toLowerCase(Locale.ROOT);
        }
    }

    private static final float AT = 5f;
    private static final float UP = 1.6f;
    /** Half of what is measured around a place, inside every surface and effect there. */
    private static final double HALF = 0.3;
    /** To the picture's left, before the wall; before the sky as far to the right. */
    private static final float[] ACROSS = {5f, 3.2f, 1.4f};

    /** What meets a surface at {@link #AT}, before and behind it. */
    private static final float BEFORE = 4f;

    private static final float BEHIND = 6.5f;

    private enum Thing {
        EFFECT,
        /** Drawn with the opaque world, before what of the terrain is translucent. */
        OPAQUE_EFFECT,
        /** One of the game's that writes its depth into the pack's. */
        PARTICLE
    }

    private enum Seen {
        WHOLE,
        NOT,
        THROUGH
    }

    /** A surface, and what is before or behind it. */
    private record Meeting(
            String name, Vector3f at, Supplier<MaterialData> surface, Thing thing, float away, Seen seen) {

        @Override
        public String toString() {
            return thing.name().toLowerCase(Locale.ROOT) + (away < AT ? " before " : " behind ") + name;
        }
    }

    /** Shows how many blocks away what is behind it is, white from {@link #DEPTH_RANGE} on. */
    private static final String DEPTH = "es_uitest:scene_depth";

    private static final float DEPTH_RANGE = 10f;

    private static final Supplier<MaterialData> PLAIN = () -> IrisGraphSurfaceScenario.unlit(0.2f, 0.35f, 0.5f);

    private static final List<Meeting> MEETINGS = List.of(
            new Meeting("Opaque", at(0, false, false), PLAIN, Thing.EFFECT, BEFORE, Seen.WHOLE),
            new Meeting("Opaque", at(0, true, true), PLAIN, Thing.EFFECT, BEHIND, Seen.NOT),
            reading(at(2, false, false), Kind.BLENDED, false, Thing.EFFECT, BEHIND, Seen.WHOLE),
            reading(at(2, true, true), Kind.OPAQUE, false, Thing.EFFECT, BEHIND, Seen.NOT),
            reading(at(1, true, true), Kind.SOLID, false, Thing.EFFECT, BEHIND, Seen.WHOLE),
            new Meeting(
                    "BlendedWithDepth",
                    at(1, true, false),
                    () -> material(Kind.SOLID.tint()),
                    Thing.EFFECT,
                    BEHIND,
                    Seen.NOT),
            // some packs draw nothing of what glows where it is nearly black
            new Meeting(
                    "Dark",
                    new Vector3f(-ACROSS[0], 0f, AT),
                    () -> IrisGraphSurfaceScenario.unlit(0.02f, 0.02f, 0.02f),
                    Thing.EFFECT,
                    BEHIND,
                    Seen.NOT),
            // before the wall: a bright sky glows over what has no surface around it
            new Meeting("Opaque", at(1, false, false), PLAIN, Thing.OPAQUE_EFFECT, BEFORE, Seen.WHOLE),
            new Meeting("Opaque", at(0, true, false), PLAIN, Thing.OPAQUE_EFFECT, BEHIND, Seen.NOT),
            new Meeting("Opaque", at(0, false, true), PLAIN, Thing.PARTICLE, BEFORE, Seen.WHOLE),
            reading(at(1, false, true), Kind.OPAQUE, true, Thing.PARTICLE, BEFORE, Seen.WHOLE),
            new Meeting("Opaque", at(2, false, true), PLAIN, Thing.PARTICLE, BEHIND, Seen.NOT),
            new Meeting(
                    "Tint",
                    at(2, true, false),
                    () -> material(Kind.BLENDED.tint()),
                    Thing.PARTICLE,
                    BEHIND,
                    Seen.THROUGH));

    /**
     * They have the game's particles lit with the world, and show nothing of the translucent ones, drawn after that:
     * their depth alone is there, through which the pack's world is seen.
     */
    private static final List<String> LOSE_PARTICLES = List.of("Derivative", "Revoxelation");

    /** By what goes away with the test: effects and particles. */
    private static final String RUNNING = "es.iris_scene_color.running";

    private static final String INSIDE_WAS = "es.iris_scene_color.inside_was";
    private static final String PROBE = "es.iris_scene_color.probe";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effects and the graphs gone, the pack asked again", ctx -> {
            stop(ctx);
            graphs().forEach(ShaderGraphs::unregister);
            IrisCompat.setModeOverride(null);
            Probe probe = ctx.get(PROBE);
            if (probe != null) {
                NeoForge.EVENT_BUS.unregister(probe);
            }
            Boolean inside = ctx.get(INSIDE_WAS);
            if (inside != null) {
                PhotonConfig.INSTANCE.fxInShaderPack.set(inside);
            }
        });
        IrisRefractionScenario.standBeforeTheWall(s);
        s.step("half a wall, and all that stands before it and the sky", ctx -> {
            ctx.put(INSIDE_WAS, PhotonConfig.INSTANCE.fxInShaderPack.get());
            IrisCompat.setModeOverride(IrisCompositeMode.AFTER_PACK);
            Probe probe = ctx.put(PROBE, new Probe());
            NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, probe);
            registerGraphs();
            place(ctx);
        });
        pass(s, "in the picture", true);
        pass(s, "over the frame", false);
    }

    private static void pass(ScenarioBuilder s, String where, boolean inside) {
        s.step(where + ": every surface once", ctx -> {
                    PhotonConfig.INSTANCE.fxInShaderPack.set(inside);
                    show(ctx, List.of(), false);
                    RefractionScenes.show(ctx, true);
                })
                .timeoutMs(90_000)
                .waitUntil(where + ": the pack's programs, and its picture measured", ctx -> {
                    boolean known = !inside || PackScene.planned() != null || refused();
                    if (known) {
                        ctx.log(where + ": " + IrisCompat.packSceneStatus());
                    }
                    return known;
                });
        picture(s, where, "bare", List.of(), false);
        picture(s, where, "inverted", names("Inverted"), false);
        picture(s, where, "same", names("Same"), false);
        picture(s, where, "clear", List.of("ClearWall", "ClearSky"), false);
        picture(s, where, "solid", List.of("SolidWall", "SolidSky"), false);
        picture(s, where, "surfaces", standing(), false);
        picture(s, where, "both", standing(), true);
        picture(s, where, "things", List.of(), true);
        picture(s, where, "plain", List.of("Plain"), false);
        picture(s, where, "overlay", List.of("Overlaid"), false);
        String left = name("Inverted", Kind.OPAQUE, false);
        String right = name("Inverted", Kind.OPAQUE, true);
        picture(s, where, "hiding", List.of(left, right), false);
        picture(s, where, "hidden", List.of(left, right, "Lens", "DepthBehind"), false);
        picture(s, where, "veiled", List.of(right, "DepthBefore"), false);
        picture(s, where, "again", List.of(), false);

        s.check(where + ": all of it went there", ctx -> {
            Probe probe = ctx.get(PROBE);
            boolean expected = inside && !refused();
            ctx.log(where + ": of " + probe.pictures.size() + " pictures in the pack's own " + probe.pictures);
            return probe.pictures.stream().allMatch(is -> is == expected);
        });
        s.check(where + ": what a surface reads is what shows there", ctx -> {
            boolean fine = true;
            for (Kind kind : Kind.values()) {
                for (boolean sky : new boolean[] {false, true}) {
                    Vector3f at = place(kind, sky);
                    double inverted = moved(ctx, where, "inverted", "bare", at);
                    double same = moved(ctx, where, "same", "bare", at);
                    double drift = moved(ctx, where, "again", "bare", at);
                    fine &= judge(
                            ctx,
                            inverted > 25 && same < drift + 10,
                            "%s, %s before the %s: one minus the scene moves it by %.1f, the scene by %.1f, nothing by"
                                    + " %.1f",
                            where,
                            kind,
                            sky ? "sky" : "wall",
                            inverted,
                            same,
                            drift);
                }
            }
            return fine;
        });
        s.check(where + ": what blends and writes depth lets through what is behind it", ctx -> {
            boolean fine = true;
            for (boolean sky : new boolean[] {false, true}) {
                Vector3f at = place(Kind.BLENDED, sky);
                double tinted = apart(ctx, where, "clear", "bare", at);
                double depth = apart(ctx, where, "solid", "clear", at);
                fine &= judge(
                        ctx,
                        tinted > 10 && depth < apart(ctx, where, "again", "bare", at) + 8,
                        "%s, before the %s: the tint is %.1f from nothing, with its depth %.1f from without",
                        where,
                        sky ? "sky" : "wall",
                        tinted,
                        depth);
            }
            return fine;
        });
        s.check(where + ": what is nearer hides what is farther", ctx -> {
            boolean fine = true;
            for (Meeting meeting : MEETINGS) {
                fine &= met(ctx, where, meeting);
            }
            return fine;
        });
        s.check(where + ": an overlay lies over what is drawn last", ctx -> {
            double plain = apart(ctx, where, "plain", "bare", OVERLAID);
            double overlay = apart(ctx, where, "overlay", "plain", OVERLAID);
            return judge(
                    ctx,
                    plain > 20 && overlay < apart(ctx, where, "again", "bare", OVERLAID) + GLOW,
                    "%s: the colour is %.1f from nothing, laid over another surface %.1f from that",
                    where,
                    plain,
                    overlay);
        });
        s.check(where + ": what is drawn last is in the depth read before it", ctx -> {
            Vector3f at = place(Kind.OPAQUE, true);
            double[] sum = new double[2];
            over(ctx, where, "veiled", "veiled", at, (one, same) -> {
                sum[0] += PackScenes.green(one);
                sum[1]++;
            });
            double shown = sum[0] / sum[1];
            double goal = 255 * AT / DEPTH_RANGE;
            return judge(ctx, Math.abs(shown - goal) < 50, "%s: its depth shows as %.0f, of %.0f", where, shown, goal);
        });
        s.check(where + ": what is drawn last hides a lens and what reads the depth", ctx -> {
            boolean fine = true;
            for (boolean sky : new boolean[] {false, true}) {
                Vector3f at = place(Kind.OPAQUE, sky);
                double moved = moved(ctx, where, "hidden", "hiding", at);
                double drift = moved(ctx, where, "again", "bare", at);
                fine &= judge(
                        ctx,
                        moved < drift + 10,
                        "%s: the %s behind it moves it by %.1f, nothing by %.1f",
                        where,
                        sky ? "surface" : "lens",
                        moved,
                        drift);
            }
            return fine;
        });
    }

    private static boolean refused() {
        return String.valueOf(IrisCompat.packSceneStatus()).startsWith("not possible");
    }

    private static boolean judge(TestContext ctx, boolean right, String format, Object... args) {
        ctx.log(String.format(Locale.ROOT, format, args) + (right ? "" : " <<<"));
        return right;
    }

    /** Whether what meets a surface shows as it does alone, not at all, or some of it. */
    private static boolean met(TestContext ctx, String where, Meeting meeting) {
        double alone = apart(ctx, where, "things", "bare", meeting.at);
        double fromAlone = apart(ctx, where, "both", "things", meeting.at);
        double fromWithout = apart(ctx, where, "both", "surfaces", meeting.at);
        double drift = apart(ctx, where, "again", "bare", meeting.at);
        String pack = String.valueOf(IrisCompat.packName());
        if (meeting.thing == Thing.PARTICLE && LOSE_PARTICLES.stream().anyMatch(pack::startsWith)) {
            return judge(
                    ctx, alone < drift + 10, "%s, %s: %.1f from nothing, as this pack has it", where, meeting, alone);
        }
        boolean right = alone > 20
                && switch (meeting.seen) {
                    // a particle's colour is another by all of what is behind it, where a pack blends them
                    case WHOLE ->
                        fromAlone < Math.max(drift + GLOW, fromWithout / 5)
                                || meeting.thing == Thing.PARTICLE && fromWithout > drift + 40;
                    case NOT -> fromWithout < drift + 10;
                    case THROUGH -> fromAlone > drift + 10 && fromWithout > drift + 10;
                };
        return judge(
                ctx,
                right,
                "%s, %s: %.1f from nothing alone, there %.1f from that and %.1f from without it, to be seen %s",
                where,
                meeting,
                alone,
                fromAlone,
                fromWithout,
                meeting.seen.name().toLowerCase(Locale.ROOT));
    }

    /** Whether what is submitted with a level gets into the pack's picture. */
    private static final class Probe implements Consumer<RenderLevelStageEvent> {

        private boolean inside;
        /** Of the pass being checked, one for each picture. */
        private final List<Boolean> pictures = new ArrayList<>();

        @Override
        public void accept(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                PackScene.planned(); // asked in every frame, or it stops looking
                PackScene.drawInto(PackScene.EFFECTS, picture -> inside = true, () -> inside = false);
            }
        }
    }

    // ---- what stands there

    private static Vector3f at(int across, boolean sky, boolean up) {
        return new Vector3f(sky ? -ACROSS[across] : ACROSS[across], up ? UP : -UP, AT);
    }

    private static Meeting reading(Vector3f at, Kind kind, boolean inverted, Thing thing, float away, Seen seen) {
        String name = (inverted ? "Inverting" : "Reading") + kind;
        return new Meeting(name, at, () -> material(inverted ? kind.inverted() : kind.same()), thing, away, seen);
    }

    /** Of the surface of a meeting. */
    private static String name(int meeting) {
        return "Meeting" + meeting;
    }

    private static List<String> standing() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < MEETINGS.size(); i++) {
            names.add(name(i));
        }
        return names;
    }

    private static final Vector3f OVERLAID = place(Kind.BLENDED, false);
    /** How much another a thing's colour may be before other things, by the pack's glow and exposure. */
    private static final double GLOW = 18;

    private static Vector3f place(Kind kind, boolean sky) {
        return at(kind.ordinal(), sky, true);
    }

    private static String name(String prefix, Kind kind, boolean sky) {
        return prefix + kind + (sky ? "Sky" : "Wall");
    }

    private static List<String> names(String prefix) {
        List<String> names = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            names.add(name(prefix, kind, false));
            names.add(name(prefix, kind, true));
        }
        return names;
    }

    private static void place(TestContext ctx) {
        RefractionScenes.Stage stage = RefractionScenes.stage(ctx)
                .behind(
                        "Wall",
                        8f,
                        0f,
                        RefractionScenes.WALL_AT,
                        16f,
                        15f,
                        RefractionScenes.patches(BuiltinShaders.LIT_ID));
        for (Kind kind : Kind.values()) {
            for (boolean sky : new boolean[] {false, true}) {
                board(stage, name("Same", kind, sky), place(kind, sky), material(kind.same()));
                board(stage, name("Inverted", kind, sky), place(kind, sky), material(kind.inverted()));
            }
        }
        for (boolean sky : new boolean[] {false, true}) {
            String end = sky ? "Sky" : "Wall";
            board(stage, "Clear" + end, place(Kind.BLENDED, sky), material(Kind.BLENDED.tint()));
            board(stage, "Solid" + end, place(Kind.BLENDED, sky), material(Kind.SOLID.tint()));
        }
        for (int i = 0; i < MEETINGS.size(); i++) {
            board(stage, name(i), MEETINGS.get(i).at, MEETINGS.get(i).surface.get());
        }
        MaterialData over = IrisGraphSurfaceScenario.unlit(0.9f, 0.6f, 0.1f);
        board(stage, "Plain", OVERLAID, over);
        board(stage, "Overlaid", OVERLAID, material(Kind.SOLID.inverted()));
        for (float away : new float[] {BEFORE, BEHIND}) {
            String name = away < AT ? "DepthBefore" : "DepthBehind";
            Vector3f at = place(Kind.OPAQUE, true).mul(away / AT);
            // within what it meets on the picture: beside that it would shine with how far the sky is
            stage.glass(name, at.x, at.y, at.z, 1f, 1f, material(DEPTH));
        }
        Vector3f lens = place(Kind.OPAQUE, false).mul(BEHIND / AT);
        stage.glass(
                "Lens", lens.x, lens.y, lens.z, 2f, 2f, RefractionScenes.glass(RefractionScenes.CLEAR, 0f, 0.03f, 0f));
        stage.place();
        RefractionScenes.renderer(ctx, "Overlaid")
                .setOverlayMaterials(List.of(IrisGraphSurfaceScenario.material(ctx, "SceneOverlay", over)), false, 0);
    }

    private static void board(RefractionScenes.Stage stage, String name, Vector3f at, MaterialData look) {
        stage.glass(name, at.x, at.y, at.z, 1.5f, 1.5f, look);
    }

    private static MaterialData material(String graph) {
        return MaterialData.defaultMaterial("").withShader(graph);
    }

    // ---- the graphs

    private static List<String> graphs() {
        List<String> ids = new ArrayList<>(List.of(DEPTH));
        for (Kind kind : Kind.values()) {
            ids.addAll(List.of(kind.same(), kind.inverted(), kind.tint()));
        }
        return ids;
    }

    private static void registerGraphs() {
        for (Kind kind : Kind.values()) {
            ShaderGraphs.register(kind.same(), scene(kind, false));
            ShaderGraphs.register(kind.inverted(), scene(kind, true));
            ESShaderGraph tint = graph(kind, 0.4f);
            ShaderGraphBuilder.constant(
                    addBlock(tint, fragment(tint), FragmentBaseColorBlock.class),
                    "color",
                    new Vector3f(0.9f, 0.3f, 0.1f));
            ShaderGraphs.register(kind.tint(), tint);
        }
        ESShaderGraph depth = graph(Kind.BLENDED, 1f);
        NodeModel away = addNode(depth, SceneDepthNode.class);
        option(away, "sampling", "eye");
        NodeModel shown = addNode(depth, MultiplyNode.class);
        wire(depth, shown, "a", out(away, "out"));
        ShaderGraphBuilder.constant(shown, "b", 1 / DEPTH_RANGE);
        wire(depth, addBlock(depth, fragment(depth), FragmentBaseColorBlock.class), "color", out(shown, "out"));
        ShaderGraphs.register(DEPTH, depth);
    }

    private static ESShaderGraph scene(Kind kind, boolean inverted) {
        ESShaderGraph graph = graph(kind, 1f);
        NodeModel colour = addNode(graph, SceneColorNode.class);
        if (inverted) {
            NodeModel inverse = addNode(graph, OneMinusNode.class);
            wire(graph, inverse, "a", out(colour, "out"));
            colour = inverse;
        }
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(colour, "out"));
        return graph;
    }

    private static ESShaderGraph graph(Kind kind, float alpha) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(settings(kind.blend, DepthTest.LEQUAL, kind.depthWrite, true));
        if (kind.blend != BlendMode.OPAQUE) {
            ShaderGraphBuilder.constant(addBlock(graph, fragment(graph), FragmentAlphaBlock.class), "alpha", alpha);
        }
        return graph;
    }

    // ---- the pictures

    private static void picture(ScenarioBuilder s, String where, String name, List<String> surfaces, boolean things) {
        PackScenes.change(s, where + ": " + name, ctx -> {
            if (name.equals("bare")) {
                ctx.<Probe>get(PROBE).pictures.clear();
            }
            show(ctx, surfaces, things);
        });
        s.screenshot("es_iris_scene_" + where.replace(' ', '_') + "_" + name).step("keep it", ctx -> {
            ctx.put(key(where, name), EsUiTest.screenSnapshot());
            Probe probe = ctx.get(PROBE);
            probe.pictures.add(probe.inside);
            ctx.log(where + ", " + name + ": " + LatePass.drawsLastFrame() + " drawn late in "
                    + LatePass.batchesLastFrame());
        });
    }

    private static String key(String where, String name) {
        return "es.iris_scene_color." + where + "." + name;
    }

    private static void show(TestContext ctx, List<String> surfaces, boolean things) {
        RefractionScenes.show(ctx, true);
        List<String> all = new ArrayList<>(standing());
        all.addAll(names("Same"));
        all.addAll(names("Inverted"));
        all.addAll(List.of(
                "ClearWall",
                "ClearSky",
                "SolidWall",
                "SolidSky",
                "Plain",
                "Overlaid",
                "DepthBefore",
                "DepthBehind",
                "Lens"));
        for (String name : all) {
            RefractionScenes.renderer(ctx, name).owner().setVisible(surfaces.contains(name));
        }
        stop(ctx);
        if (things) {
            for (Meeting meeting : MEETINGS) {
                put(ctx, meeting);
            }
        }
    }

    /** How far apart the pictures are around a place, a pixel from the same one of the other in the worst channel. */
    private static double moved(TestContext ctx, String where, String a, String b, Vector3f at) {
        double[] sum = new double[2];
        over(ctx, where, a, b, at, (one, other) -> {
            int red = Math.abs(PackScenes.red(one) - PackScenes.red(other));
            int green = Math.abs(PackScenes.green(one) - PackScenes.green(other));
            int blue = Math.abs(PackScenes.blue(one) - PackScenes.blue(other));
            sum[0] += Math.max(red, Math.max(green, blue));
            sum[1]++;
        });
        return sum[0] / sum[1];
    }

    /** How far apart their colours are there on the whole, in the channel that differs most. */
    private static double apart(TestContext ctx, String where, String a, String b, Vector3f at) {
        double[] sum = new double[4];
        over(ctx, where, a, b, at, (one, other) -> {
            sum[0] += PackScenes.red(one) - PackScenes.red(other);
            sum[1] += PackScenes.green(one) - PackScenes.green(other);
            sum[2] += PackScenes.blue(one) - PackScenes.blue(other);
            sum[3]++;
        });
        return Math.max(Math.abs(sum[0]), Math.max(Math.abs(sum[1]), Math.abs(sum[2]))) / sum[3];
    }

    @FunctionalInterface
    private interface Pixels {
        void take(int one, int other);
    }

    private static void over(TestContext ctx, String where, String a, String b, Vector3f at, Pixels pixels) {
        int[] one = ctx.get(key(where, a));
        int[] other = ctx.get(key(where, b));
        Lens lens = Lens.of(ctx);
        int half = (int) lens.pixels(HALF, at.z);
        int left = (int) lens.x(at) - half;
        int top = (int) lens.y(at) - half;
        for (int y = top; y < top + 2 * half; y++) {
            for (int x = left; x < left + 2 * half; x++) {
                pixels.take(one[y * lens.width() + x], other[y * lens.width() + x]);
            }
        }
    }

    // ---- what meets the surfaces

    /** A bright still square that takes no light, seen where the surface is and as large. */
    private static void put(TestContext ctx, Meeting meeting) {
        float size = meeting.away / AT;
        Vec3 eye = ctx.mc().gameRenderer.getMainCamera().getPosition();
        Vec3 place = eye.add(meeting.at.x * size, meeting.at.y * size, meeting.away);
        List<Runnable> running = ctx.get(RUNNING);
        if (running == null) {
            running = ctx.put(RUNNING, new ArrayList<>());
        }
        if (meeting.thing == Thing.PARTICLE) {
            Still particle = new Still(ctx.mc().level, place, size / 2);
            ctx.mc().particleEngine.add(particle);
            running.add(particle::remove);
        } else {
            BlockEffectExecutor executor = start(ctx, place, size, meeting.thing == Thing.OPAQUE_EFFECT);
            running.add(() -> {
                if (executor.getRuntime() != null) {
                    executor.getRuntime().destroy(true);
                }
            });
        }
    }

    private static BlockEffectExecutor start(TestContext ctx, Vec3 place, float size, boolean opaque) {
        KilaMaterial material = new KilaMaterial();
        material.worldLight = false;
        material.fog = false;
        material.main.texture.texture = KilaTextures.WHITE;
        ParticleEmitter emitter = new ParticleEmitter();
        var config = emitter.config;
        config.setLooping(true);
        config.setDuration(20_000);
        config.setStartLifetime(NumberFunction.constant(20_000));
        config.setStartSpeed(NumberFunction.constant(0));
        config.setStartSize(new NumberFunction3(size / 2, size / 2, size / 2));
        config.setStartColor(NumberFunction.color(0xFF_CC_1A_1A));
        config.setMaxParticles(1);
        config.shape.setScale(new NumberFunction3(0, 0, 0));
        config.emission.setEmissionRate(NumberFunction.constant(0));
        EmissionSetting.Burst burst = new EmissionSetting.Burst();
        burst.setCount(NumberFunction.constant(1));
        burst.cycles = 1;
        config.emission.getBursts().add(burst);
        if (opaque) {
            config.renderer.setLayer(RendererSetting.Layer.Opaque);
        }
        config.renderer.getMaterials().clear();
        config.renderer.getMaterials().add(new MaterialSetting(material));
        FX fx = new FX();
        fx.getFxData().objects().add(emitter);
        BlockPos block = BlockPos.containing(place);
        BlockEffectExecutor executor = new BlockEffectExecutor(fx, ctx.mc().level, block);
        Vec3 offset = place.subtract(Vec3.atCenterOf(block));
        executor.setOffset(offset.x, offset.y, offset.z);
        executor.setAllowMulti(true);
        executor.start();
        return executor;
    }

    private static void stop(TestContext ctx) {
        List<Runnable> running = ctx.get(RUNNING);
        if (running != null) {
            running.forEach(Runnable::run);
            running.clear();
        }
    }

    private static final class Still extends TextureSheetParticle {

        private Still(ClientLevel level, Vec3 at, float half) {
            super(level, at.x, at.y, at.z);
            quadSize = half;
            lifetime = Integer.MAX_VALUE;
            hasPhysics = false;
            setSprite(Minecraft.getInstance()
                    .getBlockRenderer()
                    .getBlockModelShaper()
                    .getParticleIcon(Blocks.RED_CONCRETE.defaultBlockState()));
        }

        @Override
        public void tick() {}

        @Override
        protected int getLightColor(float partialTick) {
            return LightTexture.FULL_BRIGHT;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.TERRAIN_SHEET;
        }
    }
}
