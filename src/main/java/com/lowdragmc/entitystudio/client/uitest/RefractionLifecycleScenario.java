package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.client.render.Refraction;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Lens;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL45;

/**
 * <b>What refracting holds of the graphics card is made when something refracts, follows the window, and is given
 * back</b>: through another size of the window, every render cache freed, the graphs registered again, the resources
 * read again and another dimension, the surfaces move what is behind them as before, and with none on screen there is as
 * much of everything as there was before the first. Counted by the driver.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_refraction_lifecycle verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_refraction_lifecycle",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RefractionLifecycleScenario implements UIScenario {

    private static final String BARE = "es.refraction_lifecycle.bare";
    private static final String HELD = "es.refraction_lifecycle.held";
    private static final String WINDOW = "es.refraction_lifecycle.window";
    private static final String RELOAD = "es.refraction_lifecycle.reload";
    private static final String HOME = "es.refraction_lifecycle.home";

    /** Names the driver hands out are looked at up to here. */
    private static final int NAMES = 1 << 16;

    /**
     * What there is on the graphics card.
     *
     * @param textures of the picture's size, or of any other size it has had
     */
    record Held(int textures, int framebuffers, int programs) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        RefractionScenes.fixFov(s);
        s.teardown("the wall and the graphs gone, the window its size again", ctx -> {
            RefractionScenes.clear(ctx);
            RefractionScenes.unregisterGraphs();
            sizeWindow(ctx, 1f, 1f);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 60, player.getZ(), 0f, 0f);
                    sc.put(HOME, player.position().add(0, 60, 0));
                })
                .settleMs(1500)
                .step("the graphs, and the wall alone", ctx -> {
                    // what the scenarios before this one left in them would be gone at a later count
                    ESRenderCaches.releaseAll();
                    rememberWindow(ctx);
                    RefractionScenes.registerGraphs();
                    place(ctx);
                });
        frames(s, "the wall alone").step("photograph it, and count", ctx -> {
            ctx.put(BARE, EsUiTest.screenSnapshot());
            ctx.put(HELD, held(ctx));
        });
        shown(s, "at first");
        s.check("one texture for the offsets and one for the picture, and no more", ctx -> {
            Held before = ctx.get(HELD);
            Held now = held(ctx);
            ctx.log(now + ", without " + before);
            return now.textures == before.textures + 2;
        });
        givenBack(s, "with none on screen", true);

        // from here on every program there is to make is made
        shown(s, "again").step("count with them", ctx -> ctx.put(HELD, held(ctx)));
        s.step("the graphs registered again", ctx -> RefractionScenes.registerGraphs());
        frames(s, "drawn by programs made anew");
        s.check("they move what is behind them as before", RefractionLifecycleScenario::eachMoved)
                .check("as many programs as before, and as much of the rest", ctx -> asBefore(ctx, held(ctx)));

        s.step("every render cache freed, as on leaving a world", ctx -> ESRenderCaches.releaseAll());
        frames(s, "with its caches made anew");
        s.check("they move what is behind them with them", RefractionLifecycleScenario::eachMoved)
                .check("as much as before of everything", ctx -> asBefore(ctx, held(ctx)));

        // not in step with the first size, nor of its shape
        s.step("another size of the window", ctx -> sizeWindow(ctx, 0.62f, 0.8f))
                .timeoutMs(20_000)
                .waitUntil("drawn at that size", ctx -> !atFirstSize(ctx));
        frames(s, "a few frames of that size");
        s.check("as much of everything, none of the old size kept", ctx -> asBefore(ctx, held(ctx)))
                .screenshot("20_another_size")
                .step("without them", ctx -> RefractionScenes.show(ctx, false));
        frames(s, "the wall alone at that size")
                .step("photograph that", ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()));
        shown(s, "at that size");
        s.step("the window its size again", ctx -> sizeWindow(ctx, 1f, 1f))
                .timeoutMs(20_000)
                .waitUntil("drawn at the first size", RefractionLifecycleScenario::atFirstSize)
                .step("without them", ctx -> RefractionScenes.show(ctx, false));
        frames(s, "the wall alone at the first size")
                .step("photograph the wall again", ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()));
        shown(s, "at the first size");
        s.check("as much of everything as at first", ctx -> asBefore(ctx, held(ctx)));

        s.step("the resources read again", ctx -> ctx.put(RELOAD, ctx.mc().reloadResourcePacks()))
                .timeoutMs(120_000)
                .waitUntil(
                        "read",
                        ctx -> ctx.<CompletableFuture<?>>get(RELOAD).isDone()
                                && ctx.mc().getOverlay() == null);
        frames(s, "with the resources read again");
        s.check("they move what is behind them with those", RefractionLifecycleScenario::eachMoved)
                .check("no more textures for it", ctx -> {
                    Held now = held(ctx);
                    ctx.log(now + ", before " + ctx.get(HELD));
                    return now.textures == ctx.<Held>get(HELD).textures;
                });

        there(s, "the Nether", Level.NETHER);
        there(s, "home", Level.OVERWORLD);
        s.check("as many textures as before the journey", ctx -> {
            Held now = held(ctx);
            ctx.log(now + ", before " + ctx.get(HELD));
            return now.textures == ctx.<Held>get(HELD).textures;
        });
        s.step("count the wall alone as they leave", ctx -> ctx.put(HELD, minusTwo(held(ctx))));
        givenBack(s, "at the end", false);
    }

    /** Shows them, and checks that each moves what is behind it as far as it should at this size of the picture. */
    private static ScenarioBuilder shown(ScenarioBuilder s, String when) {
        s.step("show them " + when, ctx -> RefractionScenes.show(ctx, true));
        frames(s, "a few frames of them " + when);
        return s.check("each moves what is behind it " + when, RefractionLifecycleScenario::eachMoved);
    }

    private static void givenBack(ScenarioBuilder s, String when, boolean framebuffersToo) {
        s.step("hide them " + when, ctx -> RefractionScenes.show(ctx, false))
                .timeoutMs(20_000)
                .waitUntil(
                        "nothing refracts for a while " + when, ctx -> ctx.attempt() > ScratchCapacity.KEEP_FRAMES * 2)
                .check("what it took is given back " + when, ctx -> {
                    Held before = ctx.get(HELD);
                    Held now = held(ctx);
                    ctx.log(now + ", before " + before + ", " + Refraction.bendsLastFrame() + " bent");
                    return Refraction.bendsLastFrame() == 0
                            && now.textures == before.textures
                            && (!framebuffersToo || now.framebuffers == before.framebuffers);
                });
    }

    private static Held minusTwo(Held held) {
        return new Held(held.textures - 2, held.framebuffers, held.programs);
    }

    /** Off to a dimension, and the same there: what stands in a level goes with it. */
    private static void there(ScenarioBuilder s, String where, ResourceKey<Level> dimension) {
        s.server("off to " + where, sc -> travel(sc, dimension))
                .timeoutMs(60_000)
                .waitUntil(
                        "in " + where,
                        ctx -> ctx.mc().level != null && ctx.mc().level.dimension() == dimension)
                .settleMs(2000)
                .step("the wall alone in " + where, RefractionLifecycleScenario::place);
        frames(s, "a few frames of it in " + where)
                .step("photograph the wall in " + where, ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()));
        shown(s, "in " + where);
    }

    private static void travel(ServerContext sc, ResourceKey<Level> dimension) {
        var player = sc.player();
        Vec3 home = sc.get(HOME);
        // over the Nether's roof, in the open air there as well
        Vec3 at = dimension == Level.NETHER ? home.with(Direction.Axis.Y, 160) : home;
        player.teleportTo(player.server.getLevel(dimension), at.x, at.y, at.z, 0f, 0f);
    }

    private static void place(TestContext ctx) {
        RefractionScenes.everyGlass(
                        ctx,
                        RefractionScenes.patches(BuiltinShaders.UNLIT_ID),
                        MaterialData.defaultMaterial("").withShader(RefractionScenes.INVERTED),
                        IrisGraphSurfaceScenario.unlit(0.05f, 0.8f, 0.1f))
                .place();
    }

    private static boolean eachMoved(TestContext ctx) {
        return RefractionScenes.eachMoved(ctx, ctx.get(BARE), EsUiTest.screenSnapshot(), 1, 0.05)
                && Refraction.bendsLastFrame() == 1;
    }

    private static ScenarioBuilder frames(ScenarioBuilder s, String what) {
        return s.timeoutMs(20_000).waitUntil(what, ctx -> ctx.attempt() > 20 && ctx.elapsedMs() > 300);
    }

    /** Before the first {@link #sizeWindow} and {@link #held}. */
    static void rememberWindow(TestContext ctx) {
        var window = ctx.mc().getWindow();
        ctx.put(WINDOW, new int[] {window.getScreenWidth(), window.getScreenHeight()});
        ctx.require("the size of a texture can be asked for", GL.getCapabilities().glGetTextureLevelParameteriv != 0);
    }

    /** To so much of its first size. */
    static void sizeWindow(TestContext ctx, float across, float down) {
        int[] size = ctx.get(WINDOW);
        if (size != null) {
            GLFW.glfwSetWindowSize(
                    ctx.mc().getWindow().getWindow(), Math.round(size[0] * across), Math.round(size[1] * down));
        }
    }

    private static boolean asBefore(TestContext ctx, Held now) {
        Held before = ctx.get(HELD);
        ctx.log(now + ", before " + before);
        return now.equals(before);
    }

    static boolean atFirstSize(TestContext ctx) {
        return ctx.mc().getMainRenderTarget().width == ctx.<int[]>get(WINDOW)[0];
    }

    static Held held(TestContext ctx) {
        Lens lens = Lens.of(ctx);
        int[] first = ctx.get(WINDOW);
        int textures = 0;
        int framebuffers = 0;
        int programs = 0;
        for (int name = 1; name < NAMES; name++) {
            if (GL11.glIsTexture(name)) {
                int width = GL45.glGetTextureLevelParameteri(name, 0, GL11.GL_TEXTURE_WIDTH);
                int height = GL45.glGetTextureLevelParameteri(name, 0, GL11.GL_TEXTURE_HEIGHT);
                if (width == lens.width() && height == lens.height() || width == first[0] && height == first[1]) {
                    textures++;
                }
            }
            if (GL30.glIsFramebuffer(name)) {
                framebuffers++;
            }
            if (GL20.glIsProgram(name)) {
                programs++;
            }
        }
        return new Held(textures, framebuffers, programs);
    }
}
