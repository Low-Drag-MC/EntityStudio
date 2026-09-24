package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>A player walking on a wall</b> (doc 43, R9.4) — pulled at a wall of stone, lands on it, and
 * walks along it with the keyboard, the view turned over with the body.
 *
 * <p>What only a real client can say: that the keyboard's forward is the body's forward on the wall,
 * that nothing client-side shoves a turned player off it ({@code LocalPlayerMixin} — vanilla's
 * upright push out of blocks did, every tick), and what it looks like. That the client's prediction
 * and the server agree is {@code es_mp_wall_walk}'s, across a real connection.
 */
@LDLRegisterClient(name = "es_wall_walk", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WallWalkScenario implements UIScenario {

    private static final String MOUNT = "wallwalk";
    private static final String WALL_X = "es.wallwalk.wall_x";
    private static final String START_Z = "es.wallwalk.start_z";
    private static final String SAVED = "es.wallwalk.saved";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("author the prefab that drives a player", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player facing +z, a wall of stone two blocks east", sc -> {
                    ServerPlayer player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                    BlockPos feet = player.blockPosition();
                    Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
                    for (int y = 0; y <= 6; y++) {
                        for (int z = -3; z <= 6; z++) {
                            BlockPos at = feet.offset(2, y, z);
                            saved.put(at, sc.level().getBlockState(at));
                            sc.level().setBlock(at, Blocks.STONE.defaultBlockState(), 3);
                        }
                    }
                    sc.put(SAVED, saved);
                    sc.put(WALL_X, (double) feet.getX() + 2);
                })
                .settleMs(600);

        s.server("mount the prefab on the player", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PLAYER_PREFAB);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @s " + MOUNT + " " + prefab + " control");
        });
        s.group("the client takes the controls", g -> g
                .timeoutMs(15_000)
                .waitUntil("and predicts the body", ctx -> clientMover(ctx) != null
                        && clientMover(ctx).role() == MovementRole.AUTONOMOUS)
                .settleMs(600));

        s.group("pulled at the wall, the player lands on it", g -> {
            g.step("gravity toward +x", ctx -> clientMover(ctx).setGravityOverride(true,
                    new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f)));
            g.timeoutMs(10_000).waitUntil("standing on the wall", ctx -> {
                MovementComponent mover = clientMover(ctx);
                ctx.log("mode " + mover.state().modeId + " at x " + ctx.mc().player.getX());
                return MovementModes.WALKING.equals(mover.state().modeId)
                        && mover.upDirection(new Vector3f()).x < -0.999f;
            });
            g.check("feet on the wall's face", ctx -> {
                double wall = ctx.get(WALL_X);
                ctx.log("feet at x " + ctx.mc().player.getX() + ", the wall's face at " + wall);
                return Math.abs(ctx.mc().player.getX() - wall) < 1e-3;
            });
        });

        s.group("and walks along it with the keyboard", g -> {
            g.step("third person, to see it", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.step("hold W", ctx -> {
                ctx.put(START_Z, ctx.mc().player.getZ());
                HeldKeys.forward(ctx.mc().player);
            });
            g.settleMs(1000).screenshot("wall_walk_walking");
            g.check("its vanilla legs swing as it walks, stepped by the client's own mover", ctx -> {
                float speed = ctx.mc().player.walkAnimation.speed();
                ctx.log("limb swing " + speed);
                return speed > 0.3f;
            });
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.settleMs(600).check("it went along the wall, forward being +z on it as on the floor", ctx -> {
                double went = ctx.mc().player.getZ() - ctx.<Double>get(START_Z);
                ctx.log("went " + went + " along +z");
                return went > 1.0;
            });
            g.check("and is still standing on it", ctx -> {
                MovementComponent mover = clientMover(ctx);
                double wall = ctx.get(WALL_X);
                ctx.log("mode " + mover.state().modeId + ", feet at x " + ctx.mc().player.getX());
                return MovementModes.WALKING.equals(mover.state().modeId)
                        && Math.abs(ctx.mc().player.getX() - wall) < 1e-3;
            });
            // ⚠️ NOT "and the server never corrected it". One process is two clocks here, and the
            // client's catches up in bursts: seven requests arrived in one server tick, the server
            // keeps four (ServerPrediction.MAX_PENDING) and the three it dropped were three ticks of
            // walk the server never ran — a correction of exactly three ticks of travel, with both
            // sides' sweeps agreeing on every tick they did run. That the two sweeps agree is what
            // es_mp_wall_walk measures, across a real connection with a client ticking on its own.
        });

        s.teardown("the keyboard and the camera back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
        });
        s.teardownServer("the mount off, the wall gone", sc -> {
            MovementComponent mover = ESEntityRuntime.drivingMover(sc.player());
            if (mover != null) {
                mover.setGravityOverride(false, new Vector3f());
            }
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            Map<BlockPos, BlockState> saved = sc.get(SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
            }
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityRuntime.drivingMover(sc.player());
    }
}
