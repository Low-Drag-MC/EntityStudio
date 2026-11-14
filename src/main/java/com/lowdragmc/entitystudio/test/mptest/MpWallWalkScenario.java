package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Walking on a wall, predicted (doc 43), across a real connection: the server pulls the driver at a wall of stone,
 * the driver lands on it and walks along it with the keyboard, and the server never corrects it. The client runs its
 * turned sweep ahead of the server and the server runs the same one when the requests arrive, each against the blocks
 * it has; agreeing on every tick is what a correction count of zero says.
 *
 * <p>And the watcher's copy of the driver stands on the wall too, drawn in its frame.
 */
@LDLRegister(
        name = "es_mp_wall_walk",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWallWalkScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.wallwalk.corrections";
    private static final String START_Z = "es.mp.wallwalk.start_z";
    private static final String SAVED = "es.mp.wallwalk.saved";
    /** The wall's face toward the driver, and the axis the driver will stand along. */
    private static final double WALL_X = Math.floor(EsMpStage.X) + 2;

    private static boolean onTheWall(@Nullable MovementView mover) {
        return mover != null && mover.upDirection(new Vector3f()).x < -0.999f;
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "gravity", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver, the watcher to the south, and a wall two blocks east", sc -> {
            EsMpStage.stand(sc, 0, -6, 0f);
            Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
            // long enough along +z for the walk below, a second and a half (about six and a half blocks), to end on it
            for (int y = 0; y <= 6; y++) {
                for (int z = -3; z <= 12; z++) {
                    BlockPos at = BlockPos.containing(WALL_X, EsMpStage.Y + y, EsMpStage.Z + z);
                    saved.put(at, sc.server().overworld().getBlockState(at));
                    sc.server().overworld().setBlock(at, Blocks.STONE.defaultBlockState(), 3);
                }
            }
            sc.put(SAVED, saved);
        });
        s.serverSettle(20);

        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(1000)
                .step(
                        "note the corrections so far",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));

        s.server(
                "pull the driver at the wall, scheduled so both ends turn on the same frame",
                sc -> sc.check(
                        "scheduled",
                        EsMpStage.driverMover(sc)
                                .scheduleInstantEffectAsAuthority(
                                        SetGravityEffect.of(MoveEnv.VANILLA_GRAVITY, 0f, 0f))));

        // each settle is the idle after the step it precedes: half a second on the wall, W for a second and a half,
        // then a second to come to a stop before anything is read
        s.client(EsMpStage.DRIVER, "the driver lands on the wall and walks along it", b -> b.timeoutMs(10_000)
                .settleMs(500)
                .waitUntil("standing on the wall", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return onTheWall(mover) && MovementModes.WALKING.equals(mover.state().modeId);
                })
                .settleMs(1500)
                .step("hold W", ctx -> {
                    ctx.put(START_Z, ctx.mc().player.getZ());
                    EsMpClient.holdForward(ctx);
                })
                .settleMs(1000)
                .step("let go", EsMpClient::release)
                .check("it walked along the wall", ctx -> {
                    double went = ctx.mc().player.getZ() - ctx.<Double>get(START_Z);
                    ctx.log("went " + went + " along +z, feet at x "
                            + ctx.mc().player.getX());
                    return went > 2.0 && Math.abs(ctx.mc().player.getX() - WALL_X) < 1e-3;
                })
                .check("and the server never corrected it", ctx -> {
                    int before = ctx.get(CORRECTIONS);
                    int now = EsMpClient.ownMover(ctx).correctionsApplied();
                    ctx.log("corrections " + before + " -> " + now);
                    return now == before;
                }));

        s.server(
                "the server has the driver on the wall where the driver says",
                sc -> sc.check(
                        "on the wall",
                        onTheWall(EsMpStage.driverMover(sc))
                                && Math.abs(sc.player(EsMpStage.DRIVER).getX() - WALL_X) < 1e-3));

        s.client(EsMpStage.WATCHER, "the watcher sees the driver on the wall", b -> {
            b.timeoutMs(5_000).waitUntil("the driver's body says so, for the drawing", ctx -> {
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                MovementView frame =
                        driver == null ? null : IESEntity.of(driver).esBodyFrame();
                return onTheWall(frame);
            });
            b.settleMs(600).step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.screenshot("60_wall_walk_the_watcher_sees_the_driver_on_the_wall");
        });

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount, and take the wall down", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            if (mover != null) {
                mover.setGravityOverride(false, new Vector3f());
            }
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            Map<BlockPos, BlockState> saved = sc.get(SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.server().overworld().setBlock(at, was, 3));
            }
            EsMpStage.creative(sc);
        });
    }
}
