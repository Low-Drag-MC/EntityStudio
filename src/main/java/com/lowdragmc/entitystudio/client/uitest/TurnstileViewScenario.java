package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3f;

/**
 * <b>A vanilla player standing on a turning body turns with it smoothly</b> (MineBox3D doc 04 §21.2) — the turnstile, as a
 * turntable a block up turning a quarter turn a second: its base turns the player a tick at a time, and Minecraft draws
 * its own player's view at the turn it has, not one between two ticks (a rider's it does), so the view stood still for
 * a tick's frames and jumped at the next. Sampled frame by frame at the middle (turned, not carried along): within one
 * tick the view turns from frame to frame.
 */
@LDLRegisterClient(
        name = "es_turnstile_view",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TurnstileViewScenario implements UIScenario {

    private static final String TABLE = "es.turnstile_view.table";
    private static final String SAMPLES = "es.turnstile_view.samples";
    private static final int FRAMES = 120;
    /** The table's top, blocks above the ground */
    private static final double TOP = 1.2;

    /** One frame: the game tick it fell in, and the view's turn then. */
    private record Sample(long tick, float yaw) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "physics", "rigid_body")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL)
                .server("a turntable on open ground, turning a quarter turn a second, and onto its middle", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 260, z = player.getZ() - 190;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    // kinematic: turned by its velocity, nothing to drive it that could fall asleep or stall
                    Body table = LevelPhysics.of(sc.level())
                            .createBody(new BodyDef()
                                    .type(BodyType.KINEMATIC)
                                    .position(x, y + TOP - 0.1, z)
                                    .enableSleep(false)
                                    .name("es_turnstile_view"));
                    table.createShape(new ShapeDef(), Geometry.Box.of(1.5f, 0.1f, 1.5f));
                    table.setAngularVelocity(0, (float) Math.toRadians(90), 0);
                    LevelBodies.setSynced(table, true);
                    sc.put(TABLE, table);
                    player.connection.teleport(x, y + TOP + 0.3, z, 0f, 10f);
                    player.setDeltaMovement(0, 0, 0);
                });
        s.timeoutMs(20_000).settleMs(500).waitUntil("on this client: standing on it, turned round", ctx -> {
            var player = ctx.mc().player;
            Body base = player == null || !player.onGround() ? null : EntityBases.baseOf(player);
            return base != null && Math.abs(Math.toDegrees(base.angularVelocity(new Vector3f()).y)) > 45;
        });
        s.step("sample from here", ctx -> ctx.put(SAMPLES, new ArrayList<Sample>()));
        // ⚠️ a poll is a frame: each one samples the view as that frame drew it
        s.timeoutMs(30_000).waitUntil(FRAMES + " frames sampled", ctx -> {
            List<Sample> samples = ctx.get(SAMPLES);
            samples.add(new Sample(
                    ctx.mc().level.getGameTime(),
                    ctx.mc().gameRenderer.getMainCamera().getYRot()));
            return samples.size() >= FRAMES;
        });
        s.check("within a tick, the view turns from frame to frame", ctx -> {
            List<Sample> samples = ctx.get(SAMPLES);
            int sameTick = 0, turnedWithin = 0;
            float largest = 0, turned = 0;
            for (int i = 1; i < samples.size(); i++) {
                Sample was = samples.get(i - 1), now = samples.get(i);
                float step = Mth.wrapDegrees(now.yaw() - was.yaw());
                turned += step;
                largest = Math.max(largest, Math.abs(step));
                if (now.tick() == was.tick()) {
                    sameTick++;
                    if (Math.abs(step) > 1.0e-3f) {
                        turnedWithin++;
                    }
                }
            }
            long ticks = samples.getLast().tick() - samples.getFirst().tick();
            ctx.log("frames " + samples.size() + " over " + ticks + " ticks, turned " + turned + "°; of " + sameTick
                    + " frame pairs within one tick, " + turnedWithin + " turned; the largest step " + largest + "°");
            return Math.abs(turned) > 4 * ticks && sameTick > 20 && turnedWithin > 0.8 * sameTick;
        });
        s.teardownServer("take the turntable away", TurnstileViewScenario::removeTable);
    }

    private static void removeTable(ServerContext sc) {
        Body table = sc.get(TABLE);
        if (table != null && table.isValid()) {
            table.destroy();
        }
    }
}
