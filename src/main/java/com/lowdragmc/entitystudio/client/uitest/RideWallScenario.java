package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>A player riding a mount that stands on a wall</b> (doc 43) — seated along the mount's up and
 * standing in its frame, so the view goes over with the mount and the player is drawn on it.
 *
 * <p>What only a real client can say: that the camera a rider looks through turns with a frame the
 * rider only borrows ({@code EntityMixin.esBodyFrame} → {@code GravityView}), on the copy of the
 * mount the client is merely told about. The seat and the frame themselves are
 * {@code TurnedBodyVanillaGameTest.aRiderOnAMountOnAWallSitsAlongItsUp}'s.
 */
@LDLRegisterClient(name = "es_ride_wall", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RideWallScenario implements UIScenario {

    private static final String MOUNT = "ridewall";
    private static final String SAVED = "es.ridewall.saved";
    private static final String PIG = "es.ridewall.pig";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "camera")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("author a prefab with a mover", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL)
                .server("the player on the ground facing +z, a wall of stone three blocks east, a pig by it", sc -> {
                    ServerPlayer player = sc.player();
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    var ground = sc.level().getHeightmapPos(
                            net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            player.blockPosition());
                    player.connection.teleport(player.getX(), ground.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                    BlockPos feet = BlockPos.containing(player.getX(), ground.getY(), player.getZ());
                    Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
                    for (int y = 0; y <= 6; y++) {
                        for (int z = -3; z <= 6; z++) {
                            BlockPos at = feet.offset(3, y, z);
                            saved.put(at, sc.level().getBlockState(at));
                            sc.level().setBlock(at, Blocks.STONE.defaultBlockState(), 3);
                        }
                    }
                    sc.put(SAVED, saved);
                    Pig pig = EntityType.PIG.create(sc.level());
                    pig.moveTo(feet.getX() + 1.5, ground.getY() + 1.0, feet.getZ() + 0.5, 0f, 0f);
                    pig.setNoAi(true);
                    sc.level().addFreshEntity(pig);
                    sc.put(PIG, pig.getUUID().toString());
                })
                .settleMs(600);

        s.server("mount the prefab on the pig, driving it", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PLAYER_PREFAB);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount " + sc.get(PIG) + " " + MOUNT + " " + prefab + " control");
        });
        s.group("its mover reaches the client", g -> g
                .timeoutMs(15_000)
                .waitUntil("the client's copy has one", ctx -> clientPigMover(ctx) != null));
        s.server("gravity toward +x", sc -> ESEntityRuntime.drivingMover(serverPig(sc))
                .setGravityOverride(true, new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f)));
        s.group("the pig is pulled at the wall and stands on it", g -> g
                .timeoutMs(10_000)
                .waitUntil("the client's copy stands on the wall", ctx -> {
                    MovementComponent mover = clientPigMover(ctx);
                    return mover != null && mover.upDirection(new Vector3f()).x < -0.999f
                            && MovementModes.WALKING.equals(mover.state().modeId);
                }));

        s.server("the player gets on", sc -> sc.player().startRiding(serverPig(sc), true));
        s.group("and rides it turned over", g -> {
            g.timeoutMs(10_000).waitUntil("riding, and the view gone over with the mount", ctx -> {
                Vector3f up = ctx.mc().gameRenderer.getMainCamera().getUpVector();
                ctx.log("riding " + ctx.mc().player.isPassenger() + ", camera up " + up);
                return ctx.mc().player.isPassenger() && up.x < -0.99f;
            });
            g.check("the rider stands in the mount's frame", ctx ->
                    IESEntity.of(ctx.mc().player).esBodyFrame() == clientPigMover(ctx));
            g.check("seated along the mount's up, out from the wall", ctx -> {
                Entity pig = ctx.mc().player.getVehicle();
                double out = pig == null ? 0 : pig.getX() - ctx.mc().player.getX();
                double across = pig == null ? 1 : Math.abs(pig.getY() - ctx.mc().player.getY());
                // a pig's seat, 0.86 up, less the rider's own vehicle attachment: a quarter block
                ctx.log("seat " + out + " out from the wall, " + across + " across it");
                return out > 0.2 && across < 1e-3;
            });
            g.step("third person, to see it", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.settleMs(800).screenshot("ride_wall");
        });

        s.teardown("the camera back", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("off the pig, the pig gone, the wall down", sc -> {
            sc.player().stopRiding();
            Entity pig = serverPig(sc);
            if (pig != null) {
                pig.discard();
            }
            Map<BlockPos, BlockState> saved = sc.get(SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
            }
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    @Nullable
    private static Entity serverPig(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        String id = sc.get(PIG);
        return id == null ? null : sc.level().getEntity(java.util.UUID.fromString(id));
    }

    @Nullable
    private static MovementComponent clientPigMover(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof Pig) {
                MovementComponent mover = ESEntityRuntime.drivingMover(entity);
                if (mover != null) {
                    return mover;
                }
            }
        }
        return null;
    }
}
