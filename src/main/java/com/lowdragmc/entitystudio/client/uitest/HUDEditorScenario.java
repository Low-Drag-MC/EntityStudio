package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.lowdraglib2.client.GameFrameCapture;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.editor.resource.UIResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.editor.view.UIEditorView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The UI editor's HUD preview, over the game as it is seen</b> — doc 68 §4.2, the half of it that is ours.
 *
 * <p>LDLib2 draws a copy of the game's frame behind a UI previewed as a HUD; we take that copy in our GUI layer over
 * vanilla's HUD, before drawing the HUDs that go there. Otherwise a HUD worn while it is edited would be in the picture
 * as saved, under the preview of it as being changed. es_hud's three test HUDs are worn: magenta and cyan over
 * vanilla's HUD, the yellow strip under it.
 *
 * <ul>
 *   <li>The picture has neither magenta nor cyan, and has the strip, with vanilla's hotbar over it.</li>
 *   <li>The game itself still draws them: only the picture leaves them out.</li>
 *   <li>The picture is live: taking the HUDs off takes the strip out of it.</li>
 * </ul>
 *
 * <p>The template opened is a new HUD, as the resource panel's menu makes one.
 */
@LDLRegisterClient(
        name = "es_hud_editor",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HUDEditorScenario implements UIScenario {

    /** The template's name in the library, taken back out by the teardown. */
    private static final String NAME = "UitestHudPreview";

    private static final String CAMERA_TYPE = "es.hud_editor.camera_type";
    private static final String GAME_MODE = "es.hud_editor.game_mode";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "ui", "hud", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.server(
                        "remember the game mode",
                        sc -> sc.put(GAME_MODE, sc.player().gameMode.getGameModeForPlayer()))
                .step(
                        "remember the camera",
                        ctx -> ctx.put(CAMERA_TYPE, ctx.mc().options.getCameraType()))
                .step("register es_hud's three test HUDs and their prefab", ctx -> HUDScenario.register())
                .step("show the GUI, as a player has it, in first person", ctx -> {
                    ctx.mc().options.hideGui = false;
                    ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
                });
        s.teardownServer("take the HUDs off and the game mode back", sc -> {
                    HUDScenario.run(sc, "es unmount @s " + HUDScenario.MOUNT);
                    if (sc.get(GAME_MODE) instanceof GameType gameMode) {
                        sc.player().setGameMode(gameMode);
                    }
                })
                .teardown("take the template back out of the library", ctx -> {
                    var library = ResourceFolders.library(UIResource.INSTANCE);
                    if (library != null) {
                        library.removeResource(library.createSubPath(NAME));
                    }
                })
                .teardown("hide the GUI again, the camera as it was", ctx -> {
                    ctx.mc().options.hideGui = true;
                    if (ctx.get(CAMERA_TYPE) instanceof CameraType camera) {
                        ctx.mc().options.setCameraType(camera);
                    }
                });

        s.setGameMode(GameType.CREATIVE)
                .server("look a little up, the sky behind the HUDs", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, -20f);
                })
                .server(
                        "wear the HUDs",
                        sc -> HUDScenario.run(
                                sc, "es mount @s " + HUDScenario.MOUNT + " " + HUDScenario.PREFAB + " additive"))
                .timeoutMs(20_000)
                // on the screen at the very pixels the picture is looked at, or their absence from it says nothing
                .waitUntil(
                        "all three are on the screen",
                        ctx -> HUDScenario.is(ctx, HUDScenario.MAGENTA_ONLY, HUDScenario.MAGENTA_RGB)
                                && HUDScenario.is(ctx, HUDScenario.CYAN_ONLY, HUDScenario.CYAN_RGB)
                                && HUDScenario.is(ctx, HUDScenario.bottomLeft(ctx), HUDScenario.YELLOW_RGB));

        EsUiTest.openEditor(s);
        s.step(
                        "open a new HUD",
                        ctx -> EsUiTest.addAndOpen(
                                ctx, UIResource.INSTANCE, NAME, UIResourceProviderContainer.createHud()))
                .timeoutMs(10_000)
                .waitUntil(
                        "opened in HUD mode",
                        ctx -> view(ctx) != null && view(ctx).isHudMode())
                .waitUntil("the game's frame is copied for its background", ctx -> GameFrameCapture.texture() >= 0)
                .frames(5)
                .check(
                        "the picture leaves out the HUDs over vanilla's",
                        ctx -> !picture(ctx, HUDScenario.MAGENTA_ONLY, HUDScenario.MAGENTA_RGB)
                                && !picture(ctx, HUDScenario.CYAN_ONLY, HUDScenario.CYAN_RGB))
                .check(
                        "and has the one under it",
                        ctx -> picture(ctx, HUDScenario.bottomLeft(ctx), HUDScenario.YELLOW_RGB))
                .check(
                        "with vanilla's hotbar over that one",
                        ctx -> !picture(ctx, HUDScenario.hotbarMiddle(ctx), HUDScenario.YELLOW_RGB))
                .check(
                        "the game still draws the HUDs over vanilla's, only the picture leaves them out",
                        ctx -> HUDScenario.hud(ctx, HUDScenario.MAGENTA).isWidgetVisible()
                                && HUDScenario.hud(ctx, HUDScenario.CYAN).isWidgetVisible())
                .server("take the HUDs off", sc -> HUDScenario.run(sc, "es unmount @s " + HUDScenario.MOUNT))
                .waitUntil(
                        "the picture is live: the strip goes from it",
                        ctx -> !picture(ctx, HUDScenario.bottomLeft(ctx), HUDScenario.YELLOW_RGB));
    }

    @Nullable
    private static UIEditorView view(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof UIEditorView editorView) {
                return editorView;
            }
        }
        return null;
    }

    /**
     * Whether the copy of the game's frame is this colour at a gui-pixel point, give or take its rounding — the same
     * point and tolerance es_hud reads the screen with.
     */
    private static boolean picture(TestContext ctx, int[] gui, int rgb) {
        double scale = ctx.mc().getWindow().getGuiScale();
        try (NativeImage picture = new NativeImage(GameFrameCapture.width(), GameFrameCapture.height(), false)) {
            RenderSystem.bindTexture(GameFrameCapture.texture());
            picture.downloadTexture(0, true);
            picture.flipY();
            int x = Math.min(picture.getWidth() - 1, (int) ((gui[0] + 0.5) * scale));
            int y = Math.min(picture.getHeight() - 1, (int) ((gui[1] + 0.5) * scale));
            int abgr = picture.getPixelRGBA(x, y);
            return Math.abs((abgr & 0xFF) - ((rgb >> 16) & 0xFF)) <= 8
                    && Math.abs(((abgr >> 8) & 0xFF) - ((rgb >> 8) & 0xFF)) <= 8
                    && Math.abs(((abgr >> 16) & 0xFF) - (rgb & 0xFF)) <= 8;
        }
    }
}
