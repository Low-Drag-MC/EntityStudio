package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.CLOAK;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.DISSOLVE;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.ENERGY_SHIELD;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.HOLOGRAM;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.OUTLINE;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.RIM_LIGHT;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.SWEEP;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.XRAY;

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The shader graphs EntityStudio ships, each drawn</b> (doc 77 §8.9): every one registered at client setup, linked
 * for every vertex variant, and on the screen doing what it is named for, each against the same frame without it.
 *
 * <ul>
 *   <li><b>Rim Light</b>: a dark lit sphere with a cyan ring at its silhouette.</li>
 *   <li><b>Outline</b>, an overlay: yellow round the sphere, nothing drawn over the sphere itself.</li>
 *   <li><b>See-Through Highlight</b>, an overlay on a sphere hidden behind another: the hidden one shows, bluer.</li>
 *   <li><b>Hologram</b>: cyan and see-through, its rows striped by the lines, which a line density of 0 takes away.</li>
 *   <li><b>Dissolve</b>: whole at Progress 0, part gone with an orange edge at 0.5, gone at 1, set by a script.</li>
 *   <li><b>Energy Shield</b>, an overlay: bluer over the sphere and standing off it.</li>
 *   <li><b>Cloak</b>: drawn in the late pass, it looks like the striped wall behind it, bent.</li>
 *   <li><b>Sweep</b>: a bright band on a dark lit sphere, moving.</li>
 * </ul>
 */
@LDLRegisterClient(
        name = "es_builtin_shader_graphs",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BuiltinShaderGraphsScenario implements UIScenario {

    private static final String RIM = "Rim";
    private static final String OUTLINED = "Outlined";
    private static final String BEHIND = "Behind";
    private static final String BLOCKER = "Blocker";
    private static final String HOLO = "Hologram";
    private static final String DISSOLVING = "Dissolving";
    private static final String SHIELDED = "Shielded";
    private static final String CLOAKED = "Cloaked";
    private static final String SWEPT = "Swept";
    private static final List<String> SPHERES =
            List.of(RIM, OUTLINED, BEHIND, BLOCKER, HOLO, DISSOLVING, SHIELDED, CLOAKED, SWEPT);

    private static final String PREFAB = "es.builtin_graphs.prefab";
    private static final String LIT = "es.builtin_graphs.lit";
    private static final String CLOAK_MATERIAL = "es.builtin_graphs.cloak";
    private static final String OVERLAY = "es.builtin_graphs.overlay";
    private static final String ORIGIN = "es.builtin_graphs.origin";
    private static final String DAY_TIME = "es.builtin_graphs.day_time";
    private static final String HIDDEN = "es.builtin_graphs.hidden";
    private static final String SHOWN = "es.builtin_graphs.shown";
    private static final String BARE = "es.builtin_graphs.bare";
    private static final String HALF = "es.builtin_graphs.half";
    private static final String GONE = "es.builtin_graphs.gone";
    private static final String FLAT = "es.builtin_graphs.flat";
    private static final String LATER = "es.builtin_graphs.later";
    private static final String LATEST = "es.builtin_graphs.latest";
    private static final String LATE_DRAWS = "es.builtin_graphs.late_draws";

    /** Wide and tall enough to fill the frame behind the props: nothing of the sky, whose clouds move, in it. */
    private static final int WALL_HALF_WIDTH = 14;

    private static final int WALL_TOP = 10;
    private static final int WALL_DEPTH = 3;

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

    /** A pixel counts as drawn over when a channel moved by more than this. */
    private static final int MOVED = 24;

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
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("take the wall down and give the day its time back", sc -> {
            BlockPos origin = sc.get(ORIGIN);
            if (origin != null) {
                wall(sc.level(), origin, true);
            }
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });

        s.check("every built-in graph is registered, and every vertex variant of it links", ctx -> {
            boolean compute = GlCaps.canDeformOnGpu();
            List<String> failed = new ArrayList<>();
            for (String id : BuiltinShaderGraphs.all().keySet()) {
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
                    failed.add(id + ": " + error.getString());
                }
            }
            ctx.log("GL: " + GlCaps.description() + ", compute " + compute + "; failed " + failed);
            return failed.isEmpty();
        });

        props(s);
        rimLight(s);
        outline(s);
        xray(s);
        hologram(s);
        dissolve(s);
        energyShield(s);
        cloak(s);
        sweep(s);
        s.check("and nothing fell back to the plain lit shader", ctx -> {
            ctx.log(RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
            return RenderPaths.plainFallbacks() == 0 && RenderPaths.total(RenderPath.RIGID) > 0;
        });
        EsUiTest.clearSubjects(s);
    }

    /**
     * Two rows of spheres before a wall striped lime and blue, the camera six blocks before them facing south (+x is
     * the left of the screen). Each material is made on its graph as Create Material makes one, a parameter or two
     * changed where the default would be hard to see.
     */
    private static void props(ScenarioBuilder s) {
        s.step("author the props", ctx -> {
            String mesh = ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "BsgSphere", IrisPbrScenario.uvSphere("BsgSphere", 0.85f, 32, 20));
            String lit = material(
                    ctx,
                    "BsgLit",
                    MaterialData.defaultMaterial("BsgLit")
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(0.5f, 0.5f, 0.5f, 1f)));
            String rim = material(ctx, "BsgRim", on(RIM_LIGHT, "BsgRim").withParam("Tint", grey(0.25f)));
            String outline = material(
                    ctx, "BsgOutline", on(OUTLINE, "BsgOutline").withParam("OutlineWidth", MaterialValue.scalar(0.1f)));
            String xray = material(ctx, "BsgXray", on(XRAY, "BsgXray"));
            String hologram = material(
                    ctx,
                    "BsgHologram",
                    on(HOLOGRAM, "BsgHologram")
                            .withParam("ScanlineDensity", MaterialValue.scalar(4f))
                            .withParam("ScanlineSpeed", MaterialValue.scalar(0f)));
            String dissolve =
                    material(ctx, "BsgDissolve", on(DISSOLVE, "BsgDissolve").withParam("Tint", grey(0.15f)));
            String shield = material(
                    ctx, "BsgShield", on(ENERGY_SHIELD, "BsgShield").withParam("Inflate", MaterialValue.scalar(0.15f)));
            String cloak = material(ctx, "BsgCloak", on(CLOAK, "BsgCloak"));
            String sweep = material(ctx, "BsgSweep", on(SWEEP, "BsgSweep").withParam("Tint", grey(0.3f)));
            ctx.put(LIT, lit);
            ctx.put(CLOAK_MATERIAL, cloak);

            ESObject root = new ESObject("BuiltinGraphProps");
            sphere(root, RIM, 4.2f, 0.4f, 0f, mesh, rim, null);
            sphere(root, OUTLINED, 1.4f, 0.4f, 0f, mesh, lit, outline);
            sphere(root, BEHIND, -1.4f, 0.4f, 0f, mesh, lit, xray);
            sphere(root, BLOCKER, -1.4f, 0.4f, -1f, mesh, lit, null).transform().localScale(1.15f, 1.15f, 1.15f);
            sphere(root, HOLO, -4.2f, 0.4f, 0f, mesh, hologram, null);
            sphere(root, DISSOLVING, 4.2f, 2.9f, 0f, mesh, dissolve, null);
            sphere(root, SHIELDED, 1.4f, 2.9f, 0f, mesh, lit, shield);
            sphere(root, CLOAKED, -1.4f, 2.9f, 0f, mesh, cloak, null);
            sphere(root, SWEPT, -4.2f, 2.9f, 0f, mesh, sweep, null);
            ctx.put(PREFAB, EsFixtures.writePrefab("BuiltinGraphProps", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at noon in the air: the props, the wall behind them, the camera before them", sc -> {
                    var player = sc.player();
                    sc.put(DAY_TIME, sc.level().getDayTime());
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set 6000");
                    spawn(
                            sc,
                            player.position().add(0, 20, 0),
                            sc.<ResourceLocation>get(PREFAB).toString());
                })
                .timeoutMs(20_000)
                .settleMs(1200)
                .waitUntil("the props reach the client", ctx -> renderer(ctx, SWEPT) != null)
                .settleMs(600)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .screenshot("builtin_shader_graphs");
    }

    private static void rimLight(ScenarioBuilder s) {
        hiddenThenShown(s, RIM);
        s.check("Rim Light: a dark lit sphere, cyan at its silhouette", ctx -> {
            int[] without = ctx.get(HIDDEN);
            int[] with = ctx.get(SHOWN);
            int drawn = 0;
            int rim = 0;
            int grey = 0;
            for (int i = 0; i < with.length; i++) {
                if (distance(without[i], with[i]) > MOVED) {
                    drawn++;
                    if (b(with[i]) - r(with[i]) > 60) {
                        rim++;
                    } else if (Math.abs(r(with[i]) - b(with[i])) < 25) {
                        grey++;
                    }
                }
            }
            ctx.log("drawn " + drawn + ", rim " + rim + ", grey " + grey);
            return drawn > SEEN && rim > 150 && grey > SEEN / 2;
        });
    }

    private static void outline(ScenarioBuilder s) {
        overlaidBareHidden(s, OUTLINED);
        s.check("Outline: yellow round the sphere, nothing over the sphere itself", ctx -> {
            int[] hidden = ctx.get(HIDDEN);
            int[] bare = ctx.get(BARE);
            int[] with = ctx.get(SHOWN);
            int added = 0;
            int yellow = 0;
            int over = 0;
            for (int i = 0; i < with.length; i++) {
                if (distance(bare[i], with[i]) > MOVED) {
                    added++;
                    if (near(with[i], 255, 225, 77, 40)) {
                        yellow++;
                    }
                    if (distance(hidden[i], bare[i]) > MOVED) {
                        over++;
                    }
                }
            }
            ctx.log("added " + added + ", yellow " + yellow + ", over the sphere " + over);
            return yellow > 300 && yellow > added * 0.8 && over < added * 0.15;
        });
    }

    private static void xray(ScenarioBuilder s) {
        overlaidBareHidden(s, BEHIND, BLOCKER);
        s.check("See-Through Highlight: the sphere behind the other shows, bluer, and without it does not", ctx -> {
            int[] hidden = ctx.get(HIDDEN);
            int[] bare = ctx.get(BARE);
            int[] with = ctx.get(SHOWN);
            int behind = 0;
            int added = 0;
            long blue = 0;
            long red = 0;
            for (int i = 0; i < with.length; i++) {
                if (distance(hidden[i], bare[i]) > MOVED) {
                    behind++;
                }
                if (distance(bare[i], with[i]) > 16) {
                    added++;
                    blue += b(with[i]) - b(bare[i]);
                    red += r(with[i]) - r(bare[i]);
                }
            }
            double addedBlue = added == 0 ? 0 : (double) blue / added;
            double addedRed = added == 0 ? 0 : (double) red / added;
            ctx.log("seen without it " + behind + ", added " + added + ", blue +" + addedBlue + ", red +" + addedRed);
            return behind < 100 && added > SEEN && addedBlue > 20 && addedBlue > addedRed + 10;
        });
    }

    private static void hologram(ScenarioBuilder s) {
        hiddenThenShown(s, HOLO);
        s.step("no lines: a line density of 0", ctx -> renderer(ctx, HOLO)
                        .setScalarParameterValueOnMaterials("ScanlineDensity", 0f))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(FLAT, EsUiTest.screenSnapshot()));
        s.check("Hologram: cyan, see-through, its rows striped by the lines", ctx -> {
            int[] without = ctx.get(HIDDEN);
            int[] with = ctx.get(SHOWN);
            int[] flat = ctx.get(FLAT);
            boolean[] drawn = new boolean[with.length];
            int count = 0;
            long cyan = 0;
            // see-through: over the lime columns it is greener than over the blue ones
            long overLime = 0;
            int lime = 0;
            long overBlue = 0;
            int blue = 0;
            for (int i = 0; i < with.length; i++) {
                if (distance(without[i], with[i]) > 16) {
                    drawn[i] = true;
                    count++;
                    cyan += (g(with[i]) + b(with[i])) / 2 - r(with[i]);
                    if (g(without[i]) > b(without[i])) {
                        overLime += g(with[i]) - b(with[i]);
                        lime++;
                    } else {
                        overBlue += g(with[i]) - b(with[i]);
                        blue++;
                    }
                }
            }
            double lines = rowVariation(with, drawn);
            double none = rowVariation(flat, drawn);
            double throughLime = lime == 0 ? 0 : (double) overLime / lime;
            double throughBlue = blue == 0 ? 0 : (double) overBlue / blue;
            ctx.log("drawn " + count + ", cyan " + (count == 0 ? 0 : cyan / count) + ", green over the lime "
                    + throughLime + " and the blue " + throughBlue + ", rows vary " + lines + " with lines, " + none
                    + " without");
            return count > SEEN
                    && cyan > (long) count * 30
                    && lime > 100
                    && blue > 100
                    && throughLime > throughBlue + 20
                    && lines > 0.08
                    && lines > none * 2;
        });
    }

    private static void dissolve(ScenarioBuilder s) {
        hiddenThenShown(s, DISSOLVING);
        s.step("a script sets Progress to 0.5", ctx -> renderer(ctx, DISSOLVING)
                        .setScalarParameterValueOnMaterials("Progress", 0.5f))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(HALF, EsUiTest.screenSnapshot()))
                .step("and to 1", ctx -> renderer(ctx, DISSOLVING).setScalarParameterValueOnMaterials("Progress", 1f))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(GONE, EsUiTest.screenSnapshot()));
        s.check("Dissolve: whole at 0, part gone with an orange edge at 0.5, gone at 1", ctx -> {
            int[] without = ctx.get(HIDDEN);
            int whole = drawnOver(without, ctx.get(SHOWN));
            int[] half = ctx.get(HALF);
            int part = drawnOver(without, half);
            int gone = drawnOver(without, ctx.get(GONE));
            int edge = 0;
            for (int i = 0; i < half.length; i++) {
                int px = half[i];
                if (r(px) > 200 && g(px) > 100 && g(px) < 215 && b(px) < 130 && distance(without[i], px) > MOVED) {
                    edge++;
                }
            }
            ctx.log("whole " + whole + ", half " + part + ", gone " + gone + ", orange edge " + edge);
            return whole > SEEN && part > whole * 0.15 && part < whole * 0.85 && edge > 40 && gone < whole * 0.03;
        });
    }

    private static void energyShield(ScenarioBuilder s) {
        overlaidBareHidden(s, SHIELDED);
        s.check("Energy Shield: bluer over the sphere, and standing off it", ctx -> {
            int[] hidden = ctx.get(HIDDEN);
            int[] bare = ctx.get(BARE);
            int[] with = ctx.get(SHOWN);
            int added = 0;
            int outside = 0;
            long blue = 0;
            long red = 0;
            for (int i = 0; i < with.length; i++) {
                if (distance(bare[i], with[i]) > 12) {
                    added++;
                    blue += b(with[i]) - b(bare[i]);
                    red += r(with[i]) - r(bare[i]);
                    if (distance(hidden[i], bare[i]) <= MOVED) {
                        outside++;
                    }
                }
            }
            double addedBlue = added == 0 ? 0 : (double) blue / added;
            double addedRed = added == 0 ? 0 : (double) red / added;
            ctx.log("added " + added + ", off the sphere " + outside + ", blue +" + addedBlue + ", red +" + addedRed);
            return added > SEEN / 2 && outside > 150 && addedBlue > addedRed + 10;
        });
    }

    private static void cloak(ScenarioBuilder s) {
        hiddenThenShown(s, CLOAKED);
        s.step("how many draws the late pass made with it", ctx -> ctx.put(LATE_DRAWS, LatePass.drawsLastFrame()))
                .step("where it stands: drawn plainly lit instead", ctx -> renderer(ctx, CLOAKED)
                        .setMaterials(new String[] {ctx.get(LIT)}))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()))
                .step("and cloaked again", ctx -> renderer(ctx, CLOAKED)
                        .setMaterials(new String[] {ctx.get(CLOAK_MATERIAL)}));
        s.check("Cloak: in the late pass, looking like the wall behind it, bent", ctx -> {
            int[] without = ctx.get(HIDDEN);
            int[] cloaked = ctx.get(SHOWN);
            int[] plain = ctx.get(BARE);
            int width = Minecraft.getInstance().getMainRenderTarget().width;
            int where = 0;
            int wallLike = 0;
            int plainWallLike = 0;
            int bent = 0;
            for (int i = 0; i < cloaked.length; i++) {
                if (distance(without[i], plain[i]) > MOVED) {
                    where++;
                    if (likeTheWall(cloaked[i], without, i, width)) {
                        wallLike++;
                    }
                    if (likeTheWall(plain[i], without, i, width)) {
                        plainWallLike++;
                    }
                    if (distance(without[i], cloaked[i]) > 40) {
                        bent++;
                    }
                }
            }
            int late = ctx.get(LATE_DRAWS);
            ctx.log("late draws " + late + ", where it stands " + where + ", like the wall " + wallLike
                    + " (lit plainly " + plainWallLike + "), bent " + bent);
            return late >= 1
                    && where > SEEN
                    && wallLike > where * 0.6
                    && plainWallLike < where * 0.3
                    && bent > where * 0.03;
        });
    }

    private static void sweep(ScenarioBuilder s) {
        hiddenThenShown(s, SWEPT);
        s.settleMs(700)
                .step("photograph it later", ctx -> ctx.put(LATER, EsUiTest.screenSnapshot()))
                .settleMs(700)
                .step("and later still", ctx -> ctx.put(LATEST, EsUiTest.screenSnapshot()));
        s.check("Sweep: a bright band on a dark sphere, moving", ctx -> {
            int[] without = ctx.get(HIDDEN);
            List<int[]> frames = List.of(ctx.get(SHOWN), ctx.get(LATER), ctx.get(LATEST));
            int drawn = drawnOver(without, frames.get(0));
            int band = 0;
            int moved = 0;
            for (int[] frame : frames) {
                int bright = 0;
                int changed = 0;
                for (int i = 0; i < frame.length; i++) {
                    if (distance(without[i], frame[i]) <= MOVED) {
                        continue;
                    }
                    if (r(frame[i]) > 200 && g(frame[i]) > 190) {
                        bright++;
                    }
                    if (distance(frames.get(0)[i], frame[i]) > MOVED) {
                        changed++;
                    }
                }
                band = Math.max(band, bright);
                moved = Math.max(moved, changed);
            }
            ctx.log("drawn " + drawn + ", brightest band " + band + ", moved " + moved);
            return drawn > SEEN && band > 60 && moved > 100;
        });
    }

    // ---- photographing

    /**
     * Nothing shown, photographed, then the object alone, photographed: {@link #HIDDEN} and {@link #SHOWN}. Alone, so
     * what the others animate is not in the difference.
     */
    private static void hiddenThenShown(ScenarioBuilder s, String object) {
        s.step("hide every sphere", ctx -> only(ctx))
                .settleMs(400)
                .step("photograph the frame without them", ctx -> ctx.put(HIDDEN, EsUiTest.screenSnapshot()))
                .step("show " + object + " alone", ctx -> only(ctx, object))
                .settleMs(400)
                .step("photograph it", ctx -> ctx.put(SHOWN, EsUiTest.screenSnapshot()));
    }

    /**
     * The object alone (beside {@code with}) with its overlay ({@link #SHOWN}), without it ({@link #BARE}) and hidden
     * ({@link #HIDDEN}), then its overlay back.
     */
    private static void overlaidBareHidden(ScenarioBuilder s, String object, String... with) {
        String[] shown = new String[with.length + 1];
        shown[0] = object;
        System.arraycopy(with, 0, shown, 1, with.length);
        s.step("show " + object + " alone", ctx -> only(ctx, shown))
                .settleMs(400)
                .step("photograph it with its overlay", ctx -> ctx.put(SHOWN, EsUiTest.screenSnapshot()))
                .step("take the overlay off", ctx -> {
                    MeshRendererBase renderer = renderer(ctx, object);
                    ctx.put(OVERLAY, renderer.getOverlayMaterials(false, 0));
                    renderer.setOverlayMaterials(List.of(), false, 0);
                })
                .settleMs(400)
                .step("photograph it bare", ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()))
                .step("hide it", ctx -> only(ctx, with))
                .settleMs(400)
                .step("photograph the frame without it", ctx -> ctx.put(HIDDEN, EsUiTest.screenSnapshot()))
                .step("put its overlay back", ctx -> renderer(ctx, object)
                        .setOverlayMaterials(ctx.get(OVERLAY), false, 0));
    }

    /** These objects shown, every other sphere hidden. */
    private static void only(TestContext ctx, String... shown) {
        List<String> keep = List.of(shown);
        for (String object : SPHERES) {
            visible(ctx, object, keep.contains(object));
        }
    }

    // ---- the props

    private static MaterialData on(String graph, String name) {
        return MaterialData.defaultMaterial(name).withShader(RegistryRefs.pickerRef(graph));
    }

    private static MaterialValue grey(float value) {
        return MaterialValue.color(value, value, value, 1f);
    }

    private static String material(TestContext ctx, String name, MaterialData material) {
        return ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, name, material);
    }

    private static ESObject sphere(
            ESObject root,
            String name,
            float x,
            float y,
            float z,
            String mesh,
            String material,
            @Nullable String overlay) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        if (overlay != null) {
            renderer.setOverlayMaterials(List.of(overlay), false, 0);
        }
        root.addChild(child);
        return child;
    }

    /** The prefab spawned in the air, its gravity off, a wall behind it and the camera six blocks before it. */
    private static void spawn(ServerContext sc, Vec3 from, String prefab) {
        var player = sc.player();
        player.connection.teleport(from.x, from.y, from.z, 0f, 0f);
        var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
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
        BlockPos origin = BlockPos.containing(at);
        sc.put(ORIGIN, origin);
        wall(sc.level(), origin, false);
        // a spectator's eye is 1.62 over its feet
        player.connection.teleport(at.x, at.y + 0.9 - 1.62, at.z - 6.0, 0f, 0f);
    }

    /** Columns of lime and blue behind the props, or air again. */
    private static void wall(ServerLevel level, BlockPos origin, boolean remove) {
        for (int dx = -WALL_HALF_WIDTH; dx <= WALL_HALF_WIDTH; dx++) {
            var block = remove
                    ? Blocks.AIR.defaultBlockState()
                    : ((dx & 1) == 0 ? Blocks.LIME_CONCRETE : Blocks.BLUE_CONCRETE).defaultBlockState();
            for (int dy = -6; dy <= WALL_TOP; dy++) {
                level.setBlockAndUpdate(origin.offset(dx, dy, WALL_DEPTH), block);
            }
        }
    }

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

    private static int r(int abgr) {
        return abgr & 0xFF;
    }

    private static int g(int abgr) {
        return (abgr >> 8) & 0xFF;
    }

    private static int b(int abgr) {
        return (abgr >> 16) & 0xFF;
    }

    private static boolean near(int abgr, int red, int green, int blue, int tolerance) {
        return Math.abs(r(abgr) - red) <= tolerance
                && Math.abs(g(abgr) - green) <= tolerance
                && Math.abs(b(abgr) - blue) <= tolerance;
    }

    /** By the channel that moved most. */
    private static int distance(int a, int b) {
        return Math.max(Math.abs(r(a) - r(b)), Math.max(Math.abs(g(a) - g(b)), Math.abs(b(a) - b(b))));
    }

    private static int drawnOver(int[] before, int[] after) {
        int count = 0;
        for (int i = 0; i < Math.min(before.length, after.length); i++) {
            if (distance(before[i], after[i]) > MOVED) {
                count++;
            }
        }
        return count;
    }

    /**
     * Whether the pixel is a colour the frame without it has near it on its row: the wall's, moved a little. Near is a
     * twentieth of the frame's width, wider than a column of the wall and narrower than the gap to the next sphere.
     */
    private static boolean likeTheWall(int pixel, int[] without, int index, int width) {
        int row = index / width;
        int column = index % width;
        int near = width / 20;
        for (int x = Math.max(0, column - near); x <= Math.min(width - 1, column + near); x++) {
            if (distance(pixel, without[row * width + x]) <= 30) {
                return true;
            }
        }
        return false;
    }

    /**
     * How much the drawn pixels' brightness changes from row to row across the middle of what was drawn — its middle
     * three fifths down and middle half across, clear of the silhouette's glow: the spread of the rows' means over
     * their mean.
     */
    private static double rowVariation(int[] frame, boolean[] drawn) {
        int width = Minecraft.getInstance().getMainRenderTarget().width;
        int top = Integer.MAX_VALUE;
        int bottom = -1;
        int left = Integer.MAX_VALUE;
        int right = -1;
        for (int i = 0; i < drawn.length; i++) {
            if (drawn[i]) {
                top = Math.min(top, i / width);
                bottom = Math.max(bottom, i / width);
                left = Math.min(left, i % width);
                right = Math.max(right, i % width);
            }
        }
        if (bottom < 0) {
            return 0;
        }
        int height = bottom - top;
        int across = right - left;
        List<Double> means = new ArrayList<>();
        for (int row = top + height / 5; row <= bottom - height / 5; row++) {
            long sum = 0;
            int n = 0;
            for (int column = left + across / 4; column <= right - across / 4; column++) {
                int i = row * width + column;
                if (drawn[i]) {
                    sum += r(frame[i]) + g(frame[i]) + b(frame[i]);
                    n++;
                }
            }
            if (n > 0) {
                means.add((double) sum / n);
            }
        }
        if (means.size() < 2) {
            return 0;
        }
        double mean = means.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = means.stream()
                .mapToDouble(m -> (m - mean) * (m - mean))
                .average()
                .orElse(0);
        return mean <= 0 ? 0 : Math.sqrt(variance) / mean;
    }
}
