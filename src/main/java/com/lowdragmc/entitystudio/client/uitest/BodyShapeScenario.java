package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A player whose body is the prefab's size, not the player's</b> — doc 28 §3–§4, on the one
 * subject the GameTest cannot use.
 *
 * <p>Everything that made a player-sized box was vanilla's own: {@code Player.POSES} for the
 * numbers, the shift key for the crouch, {@code updatePlayerPose} for the choice. This scenario mounts
 * a prefab whose {@code body_shape} disagrees with all three and checks that the disagreement wins —
 * on both sides, since the server's box is the one hits are judged against.
 *
 * <p><b>The bed is the counter-check.</b> Taking the pose over wholesale would take sleeping with
 * it (doc 28 §4.4), so a real bed and a real night are set up and the player put to sleep in it:
 * that pose, and the vanilla box that goes with it, have to survive a driving mover untouched.
 *
 * <p><b>Everything is put back in teardown</b> — keys, mount, bed, daylight — for the same reason
 * {@code es_player} does: this world is shared with every scenario after it.
 */
@LDLRegisterClient(
        name = "es_body_shape",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BodyShapeScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String BED = "es.body.bed";
    private static final float EPS = 1e-3f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "author a prefab whose body is not player-sized",
                        ctx -> ctx.log("prefab " + ctx.put(EsFixtures.BODY_PREFAB, EsFixtures.createBodyShapePrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player on solid ground", sc -> {
                    ServerPlayer player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .settleMs(600);

        s.group(
                "a player is player-sized until something says otherwise",
                g -> g.check("vanilla's standing box", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    return player != null
                            && near(player.getBbHeight(), 1.8f)
                            && ESEntityRuntime.drivingMover(player) == null;
                }));

        s.server("mount the prefab on the player", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.BODY_PREFAB);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + prefab + " control");
        });

        s.group("the body wears the prefab's box", g -> g.timeoutMs(15_000)
                .waitUntil("the mount reaches the client and drives", ctx -> clientMover(ctx) != null)
                .timeoutMs(10_000)
                .waitUntil("and the client's player is the shape's height, eyes included", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player == null) {
                        return false;
                    }
                    ctx.log("client height " + player.getBbHeight() + " eyes " + player.getEyeHeight());
                    return near(player.getBbHeight(), EsFixtures.BODY_STANDING_HEIGHT)
                            && near(player.getEyeHeight(), EsFixtures.BODY_STANDING_EYE);
                })
                .check("and the bounding box agrees with the number", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    return player != null
                            && near(
                                    (float) (player.getBoundingBox().maxY - player.getBoundingBox().minY),
                                    EsFixtures.BODY_STANDING_HEIGHT);
                })
                // the server's box is the one every hit is judged against; a client-only resize
                // would be a picture of a dragon with a player's hitbox
                .checkServer("the server's copy wears the same box", sc -> {
                    ServerPlayer player = sc.player();
                    sc.log("server height " + player.getBbHeight());
                    return near(player.getBbHeight(), EsFixtures.BODY_STANDING_HEIGHT);
                }));

        s.group("shift means the prefab's crouch, not vanilla's", g -> {
            g.step("hold shift", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.descend(player);
                }
            });
            // ⚠️ 2.0, not 1.5. Vanilla's own crouch is 1.5, and it still happens for this player —
            // the shift key sets the pose, the pose refreshes the box — so a box that ended up at 1.5
            // would be vanilla winning, and a wait for "something below 2.6" could not tell.
            g.timeoutMs(5_000).waitUntil("the box is the shape's crouch", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return false;
                }
                ctx.log("crouched height " + player.getBbHeight() + " pose " + player.getPose());
                return near(player.getBbHeight(), EsFixtures.BODY_CROUCH_HEIGHT)
                        && near(player.getEyeHeight(), EsFixtures.BODY_CROUCH_EYE);
            });
            g.check("and the pose the world sees is crouching", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.getPose() == Pose.CROUCHING;
            });
            g.checkServer("the server crouched to the same box", sc -> {
                ServerPlayer player = sc.player();
                sc.log("server crouched height " + player.getBbHeight() + " pose " + player.getPose());
                return near(player.getBbHeight(), EsFixtures.BODY_CROUCH_HEIGHT) && player.getPose() == Pose.CROUCHING;
            });
            g.step("let go", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.timeoutMs(5_000).waitUntil("standing again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null
                        && near(player.getBbHeight(), EsFixtures.BODY_STANDING_HEIGHT)
                        && player.getPose() == Pose.STANDING;
            });
        });

        s.group("a bed is still vanilla's", g -> {
            g.server("night, a bed, and the player in it", sc -> {
                ServerPlayer player = sc.player();
                var level = player.serverLevel();
                level.setDayTime(18_000);
                BlockPos bed = BlockPos.containing(player.position()).east(2);
                level.setBlock(bed, Blocks.RED_BED.defaultBlockState(), 3);
                sc.put(BED, bed);
                player.startSleeping(bed);
            });
            g.settleMs(800).step("sleep a little", ctx -> {});
            // the mover drives this player and it is asleep; a re-assert that owned the whole pose
            // would have stood it up in the bed — and given it a 2.6-block box lying down
            g.checkServer("still asleep, still vanilla's sleeping box", sc -> {
                ServerPlayer player = sc.player();
                sc.log("asleep pose " + player.getPose() + " height " + player.getBbHeight() + " sleeping="
                        + player.isSleeping());
                return player.isSleeping() && player.getPose() == Pose.SLEEPING && player.getBbHeight() < 0.5f;
            });
            g.server("wake up", sc -> {
                ServerPlayer player = sc.player();
                player.stopSleepInBed(true, false);
                player.serverLevel().setDayTime(6_000);
            });
            g.timeoutMs(5_000).waitUntil("and the body is the shape's again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null
                        && !player.isSleeping()
                        && near(player.getBbHeight(), EsFixtures.BODY_STANDING_HEIGHT);
            });
        });

        s.group("taking the mount off gives the player back", g -> {
            g.server("unmount", sc -> sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s " + MOUNT));
            g.timeoutMs(10_000).waitUntil("a player-sized player, on both sides", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null
                        && ESEntityRuntime.drivingMover(player) == null
                        && near(player.getBbHeight(), 1.8f)
                        && near(player.getEyeHeight(), 1.62f);
            });
            g.checkServer("server too", sc -> near(sc.player().getBbHeight(), 1.8f));
        });

        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("and put the world back whatever happened above", sc -> {
            ServerPlayer player = sc.player();
            if (player.isSleeping()) {
                player.stopSleepInBed(true, false);
            }
            var level = player.serverLevel();
            level.setDayTime(6_000);
            BlockPos bed = sc.get(BED);
            if (bed != null) {
                level.setBlock(bed, Blocks.AIR.defaultBlockState(), 3);
            }
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                            "es unmount @s " + MOUNT);
        });
    }

    private static boolean near(float actual, float expected) {
        return Math.abs(actual - expected) < EPS;
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }
}
