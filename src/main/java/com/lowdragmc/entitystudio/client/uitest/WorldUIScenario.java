package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/**
 * <b>A health bar over a mob's head</b> — the world-UI path end to end (doc 40).
 *
 * <p>A built-in prefab carrying nothing but a {@code WorldUIComponent}, mounted {@code additive} on
 * a plain vanilla villager: the interface is rendered off-screen, sampled as a texture and drawn as a
 * camera-facing quad in the level pass, and it reads the villager's health through LDLib2's data binding.
 *
 * <h2>⚠️ What this has to catch, beyond "something appeared"</h2>
 *
 * <ul>
 *   <li><b>The numbers follow the health.</b> A bar that renders beautifully and never changes is
 *       the failure this whole feature exists to avoid, and a single screenshot cannot tell the
 *       difference. So the fill is measured before and after a hit that takes exactly half, and
 *       the assertion is that it <i>halved</i> - "it got smaller" would pass on a bar that lost
 *       one pixel and on a bar that disappeared.</li>
 *   <li><b>It is in the world, not on the screen.</b> A screen-space overlay anchored to a world
 *       position looks identical from one spot and keeps its size as you walk away. Backing off
 *       has to shrink it, or what got built is the wrong thing wearing the right name — the exact
 *       mistake the first draft of doc 40 made in prose.</li>
 *   <li><b>It is not drawn when it is behind you.</b> Turning round has to take it off the screen
 *       rather than leave it smeared at an edge.</li>
 *   <li><b>It is let go of with its entity.</b> Every interface holds a framebuffer, so one that
 *       outlives the mob it was over is a leak that nothing on screen shows.</li>
 * </ul>
 *
 * <p>⚠️ A <b>villager</b>, and both halves of that matter. Not a zombie, because the test world is
 * peaceful and a hostile mob is removed the tick it spawns — which would present as "the bar never
 * appeared". And not a pig, because {@code HealthBarPrefab} places the bar at a humanoid's name-tag
 * height: on a pig it would float a block clear of it, which is a true picture of a real limitation
 * but a confusing thing for the reference screenshots to show.
 */
@LDLRegisterClient(
        name = "es_world_ui",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIScenario implements UIScenario {

    private static final String RED_NEAR = "es.world_ui.red_near";
    private static final String RED_HURT = "es.world_ui.red_hurt";
    private static final String RED_FAR = "es.world_ui.red_far";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "ui")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    /**
     * Frames seen, and frames that went on into something other than the main target, once every
     * frame hook had run — watched from before the picture is made until after it is let go of.
     */
    private static final AtomicInteger FRAMES = new AtomicInteger();

    private static final AtomicInteger WRONG_TARGET = new AtomicInteger();
    private static volatile boolean watching;
    private static boolean listening;

    /**
     * ⚠️ Making or destroying a target binds framebuffer 0 on its way out, and the frame hook runs
     * with the main target already bound — so a picture coming or going sent that frame's level into
     * the window's own framebuffer, which showed as one frame with half the world missing.
     */
    private static void watchTheFramesTarget() {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RenderFrameEvent.Pre.class, event -> {
                if (watching) {
                    FRAMES.incrementAndGet();
                    if (GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING)
                            != Minecraft.getInstance().getMainRenderTarget().frameBufferId) {
                        WRONG_TARGET.incrementAndGet();
                    }
                }
            });
        }
        FRAMES.set(0);
        WRONG_TARGET.set(0);
        watching = true;
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("watch which target every frame goes on with", ctx -> watchTheFramesTarget());
        WorldUIFixture.spawnSubject(s)
                .check("the client stood up exactly one interface", ctx -> WorldUIs.liveCount() == 1)
                .screenshot("world_ui_health_full")
                .step(
                        "count the bar's red while the subject is unhurt",
                        ctx -> ctx.put(RED_NEAR, WorldUIPixels.countBarRed(ctx)))
                .check("the bar is actually on screen", ctx -> ctx.<Integer>get(RED_NEAR) > 20);

        // ---- the numbers follow the health
        // A villager has twenty hit points, so ten is exactly half and the bar has a number to be wrong
        // about. ⚠️ Enough ticks afterwards for vanilla's ten-tick hurt flash to end — not because
        // the colour match would catch it, but so a screenshot of a failure shows the bar rather
        // than a scarlet villager.
        s.server(
                        "hurt the villager for exactly half its health",
                        sc -> WorldUIFixture.run(sc, "damage @e[type=minecraft:villager,limit=1] 10"))
                .serverTicks(15)
                .settleMs(800)
                .screenshot("world_ui_health_hurt")
                .step("count the red again", ctx -> ctx.put(RED_HURT, WorldUIPixels.countBarRed(ctx)))
                .check("the fill halved, because the health did", ctx -> {
                    int before = ctx.get(RED_NEAR);
                    int after = ctx.get(RED_HURT);
                    double ratio = before == 0 ? 0 : (double) after / before;
                    ctx.log("bar pixels: full=" + before + " hurt=" + after + " ratio=" + String.format("%.3f", ratio));
                    // ⚠️ A ratio, not "smaller". "Smaller" passes on a bar that lost one pixel, and
                    // on a bar that vanished — and both of those are the bug this exists to catch.
                    return ratio > 0.40 && ratio < 0.60;
                });

        // ---- it is in the world: distance shrinks it
        s.server("back the camera away from the subject", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ() - 12, 0f, 0f);
                })
                .serverTicks(5)
                .settleMs(800)
                .screenshot("world_ui_health_far")
                .step("count the red from further off", ctx -> ctx.put(RED_FAR, WorldUIPixels.countBarRed(ctx)))
                .check("it got smaller, so it is world space and not a screen overlay", ctx -> {
                    int near = ctx.get(RED_HURT);
                    int far = ctx.get(RED_FAR);
                    ctx.log("red pixels: near=" + near + " far=" + far);
                    // Only that it shrank. Pinning a ratio would be pinning the projection, and
                    // this assertion is about which of two designs got built.
                    return far > 0 && far < near;
                });

        // ---- and it is not drawn behind the camera
        s.server("turn the camera around", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
                })
                .serverTicks(5)
                .settleMs(800)
                .screenshot("world_ui_health_behind")
                .check("nothing of it is left on screen", ctx -> {
                    int behind = WorldUIPixels.countBarRed(ctx);
                    ctx.log("red pixels with the subject behind the camera: " + behind);
                    return behind == 0;
                });

        // ---- and it lets go of the framebuffer when the entity goes
        // ⚠️ DISABLED first, so the component stopping is the only thing that can free it. Left
        // AUTOMATIC, it would be let go three seconds after the camera turned away whatever became of
        // the entity, and a release that never happened would pass on that timer alone.
        s.step("keep it however long nobody looks at it", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    ctx.require("the client's copy of the component was found", ui != null);
                    ui.setTickMode(WorldUITickMode.DISABLED);
                })
                .server("remove the villager", sc -> WorldUIFixture.run(sc, "kill @e[type=minecraft:villager]"))
                .timeoutMs(5_000)
                .waitUntil("the interface is released with its entity", ctx -> WorldUIs.liveCount() == 0)
                .check(
                        "the level went on into the main target on every frame, the two a picture came and went on too",
                        ctx -> {
                            watching = false;
                            ctx.log("frames watched: " + FRAMES.get() + ", left on another target: "
                                    + WRONG_TARGET.get());
                            return FRAMES.get() > 0 && WRONG_TARGET.get() == 0;
                        });

        WorldUIFixture.cleanUp(s);
    }
}
