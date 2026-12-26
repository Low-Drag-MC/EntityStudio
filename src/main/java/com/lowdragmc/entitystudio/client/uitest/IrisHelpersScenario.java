package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * <b>What we draw besides meshes, under a shader pack</b>: the lines drawn through everything (collider outlines, and
 * with them a rig's controls and the viewport's gizmos, which are drawn the same way), a line drawn where it is
 * visible (a query's debug draw, the navigation cells and the scene's boxes are drawn so), and the editor's viewport.
 *
 * <p>Each is an A/B, the frame with it against the frame without, as {@code es_iris} measures its subjects: a pack
 * colours a line its own way, so no colour can be asked for. The lines through everything are framed against the sky
 * on purpose. They write no depth, and a deferred pack that tells sky from geometry by depth paints over what it takes
 * for sky — which is how a world UI drawn the same way vanished under Bliss (doc 40).
 *
 * <p>The editor's viewport is not the level: a pack draws nothing there, and our meshes are drawn there with our own
 * programs, so its colours are ours and the prop's missing-texture magenta can be counted.
 *
 * <p>In the {@code entitystudio_iris} group, with {@code es_iris} and for the same reasons: run on the Iris client
 * ({@code runClientIris -PesIris}), and for every pack by {@code tools/iris_pack_sweep.sh} with
 * {@code SCENARIO=es_iris_helpers}.
 */
@LDLRegisterClient(
        name = "es_iris_helpers",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisHelpersScenario implements UIScenario {

    private static final int MISSING_TEXTURE_MAGENTA = 0xF800F8;

    /** Per channel, above which a pixel counts as changed rather than as frame-to-frame noise. */
    private static final int PIXEL_TOLERANCE = 16;

    /** Up to where it is raised for a picture that changes on its own: a line still does by more. */
    private static final int MOST_TOLERANCE = 96;

    /**
     * How many pixels a set of lines has to change to count as drawn. Low, as {@code es_iris}'s: what is caught is
     * nothing at all, and the outlines measure in the thousands at any window size the suite runs at.
     */
    private static final int DRAWN_PIXELS = 300;

    private static final int QUERY_COLOUR = 0xFFFF00FF;

    /** Above the clouds of every pack swept (vanilla's are at 192), under the build limit. */
    private static final double SKY_Y = 300;

    /** Between the control frame and the one before, and between that and the one after. */
    private static final int GAP_MS = 600;

    private static final String COLLIDERS = "iris_helpers_colliders";
    private static final String PROP = "iris_helpers_prop";
    /** A frame {@link #GAP_MS} before {@link #BEFORE}: how much the picture changes on its own in that time. */
    private static final String CONTROL = "iris_helpers_control";

    private static final String BEFORE = "iris_helpers_before";
    private static final String AFTER = "iris_helpers_after";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown(
                "hitboxes off again",
                ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.step("ask what this client is running", ctx -> {
            ctx.log("pack = '" + IrisCompat.packName() + "', in use = " + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run this with runClientIris -PesIris", IrisCompat.isModInstalled());
            ctx.require(
                    "a shader pack is in use — put one in runs/clientIris/shaderpacks and "
                            + "enable it in runs/clientIris/config/iris.properties",
                    IrisCompat.isUsingShaderPack());
        });

        // ----------------------------------------------------------------- lines, against the sky

        s.step("author a body of colliders, and a prop", ctx -> {
            ctx.put(COLLIDERS, EsFixtures.createColliderPrefab());
            ctx.put(PROP, EsFixtures.createPropPrefab());
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .step(
                        "hitboxes off to start",
                        ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false))
                // above every pack's clouds: a sky with nothing moving in it, so the frames differ only by what is
                // switched on between them
                .server("lift the camera into the open sky, above the clouds", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), SKY_Y, player.getZ(), 180f, 0f);
                })
                .server("spawn the colliders there and hold them still", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + sc.get(COLLIDERS));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // in front and a little below, looking up a little: the head's box and the aura's sphere are above the
                // horizon, with nothing but sky behind them
                .step("stand in front of them, a little below, looking up a little", ctx -> {
                    Entity subject = EsUiTest.studioEntity(ctx);
                    ctx.require("the subject reached the client", subject != null);
                    ctx.put("iris_helpers_at", subject.position());
                })
                // ⚠️ settleMs is the wait after the step that follows it: each is put before the step it waits after.
                // The long one lets a pack's exposure settle on the new view, which moves every pixel while it does.
                .settleMs(3000)
                .server("put the camera there", sc -> {
                    Vec3 at = sc.get("iris_helpers_at");
                    sc.player().connection.teleport(at.x, at.y - 0.5, at.z + 5, 180f, -5f);
                })
                .settleMs(GAP_MS)
                .step("a control frame", ctx -> ctx.put(CONTROL, EsUiTest.screenSnapshot()))
                .step("the frame without the outlines", ctx -> ctx.put(BEFORE, EsUiTest.screenSnapshot()))
                .settleMs(GAP_MS)
                .step("hitboxes on", ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true))
                .step("the frame with them", ctx -> ctx.put(AFTER, EsUiTest.screenSnapshot()))
                .screenshot("10_outlines_against_the_sky")
                .settleMs(GAP_MS)
                .step(
                        "hitboxes off",
                        ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
        s.group("lines drawn through everything are on screen", g -> g.check(
                        "the outlines changed the frame", ctx -> drawn(ctx, false))
                .check("and where only sky was behind them too", ctx -> drawn(ctx, true)));

        s.settleMs(GAP_MS)
                .step("a control frame", ctx -> ctx.put(CONTROL, EsUiTest.screenSnapshot()))
                .step("the frame without the query's line", ctx -> ctx.put(BEFORE, EsUiTest.screenSnapshot()))
                .settleMs(GAP_MS)
                .step("ask a query across the view, drawn for five seconds", ctx -> {
                    var player = ctx.mc().player;
                    Vec3 look = player.getLookAngle();
                    Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
                    Vec3 middle = player.getEyePosition().add(look.scale(3));
                    Collision.trace(ctx.mc().level, middle.subtract(right.scale(1.2)), middle.add(right.scale(1.2)))
                            .byChannel(CollisionChannels.VISIBILITY_ID)
                            .world(false)
                            .debug(DrawDebugTrace.FOR_DURATION, 5f, QUERY_COLOUR, QUERY_COLOUR)
                            .test();
                })
                .step("the frame with it", ctx -> ctx.put(AFTER, EsUiTest.screenSnapshot()))
                .screenshot("20_query_line");
        s.group(
                "a line drawn where it is visible is on screen",
                g -> g.check("the query's line changed the frame", ctx -> drawn(ctx, false)));

        EsUiTest.clearSubjects(s);

        // ----------------------------------------------------------------- the editor's viewport

        EsUiTest.openEditor(s);
        s.settleMs(800)
                .step("open the prop as the editor's prefab", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.<ResourceLocation>get(PROP));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prop opened: " + e, false);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("its mesh is resolved", ctx -> {
                    MeshRendererBase renderer =
                            EsUiTest.findRenderer(EsUiTest.editor(ctx).prefabRoot());
                    return renderer != null && renderer.mesh() != null;
                })
                .settleMs(1000)
                .step("let it draw", ctx -> {})
                .screenshot("30_editor_viewport");
        s.group(
                "the editor's viewport draws the prop",
                g -> g.check("its magenta is in the viewport", ctx -> {
                    int magenta = EsUiTest.countPixels(EsUiTest.prefab(ctx).sceneView, MISSING_TEXTURE_MAGENTA, 70);
                    ctx.log("magenta pixels in the viewport = " + magenta + " (needs > " + DRAWN_PIXELS + ")");
                    return magenta > DRAWN_PIXELS;
                }));
    }

    /**
     * Whether {@link #AFTER} differs from {@link #BEFORE} by more than {@link #DRAWN_PIXELS} beyond what the picture
     * changed on its own over the same time ({@link #CONTROL} to {@link #BEFORE}): a pack's exposure still moving, or
     * its dithering, would otherwise pass for something drawn. Where nearly all of it changes (RRe36's dithered clouds),
     * a pixel has to change by more than they do.
     *
     * @param skyOnly only the top half of the frame: above the horizon, where the camera looks up into the sky
     */
    private static boolean drawn(TestContext ctx, boolean skyOnly) {
        int[] control = ctx.get(CONTROL);
        int[] before = ctx.get(BEFORE);
        int[] after = ctx.get(AFTER);
        int width = ctx.mc().getWindow().getWidth();
        int all = Math.min(control.length, Math.min(before.length, after.length));
        int end = skyOnly ? all / width / 2 * width : all;
        int[] was = Arrays.copyOf(before, end);
        int tolerance = PIXEL_TOLERANCE;
        int noise = EsUiTest.pixelsDiffering(was, Arrays.copyOf(control, end), tolerance);
        while (noise > DRAWN_PIXELS && tolerance < MOST_TOLERANCE) {
            tolerance += PIXEL_TOLERANCE;
            noise = EsUiTest.pixelsDiffering(was, Arrays.copyOf(control, end), tolerance);
        }
        int changed = EsUiTest.pixelsDiffering(Arrays.copyOf(after, end), was, tolerance);
        ctx.log((skyOnly ? "top half: " : "") + changed + " pixels changed by more than " + tolerance + ", " + noise
                + " on their own (needs more than " + DRAWN_PIXELS + " beyond those)");
        return changed - noise > DRAWN_PIXELS;
    }
}
