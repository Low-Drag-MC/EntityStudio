package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.control.PossessionClient;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>Swimming, in water a player can see, driven by a key a player is holding.</b>
 *
 * <p>The GameTests already put an entity in water and watch the mode change. What they structurally
 * cannot reach is the half that only exists on a client: {@code SwimmingMode} reads
 * {@code MoveFlags.JUMP} to decide the mover should rise, and the only thing that ever sets that
 * flag in production is a key held on this machine travelling to the server as a possession intent.
 * A GameTest calls {@code tick()} by hand and never sends a packet, so every test above this one
 * passes with the vertical control wired to nothing.
 *
 * <p>The other half is that it is <i>drawn</i>. This project has shipped a scenario whose twelve
 * green checks sat under a screenshot of an empty field, so the mode change is asserted while the
 * subject is on camera and the frame is kept.
 *
 * <p><b>Every block this places is put back.</b> Scenarios share one world and run in sequence, and
 * water is the worst possible thing to leave behind — a later scenario's player standing in a puddle
 * fails for reasons with this file's name nowhere in them. The originals are captured before the
 * pool is dug and restored both in the flow and again in teardown.
 */
@LDLRegisterClient(name = "es_swim", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SwimScenario implements UIScenario {

    private static final String SUBJECT_ID = "subject_id";
    private static final String SAVED = "saved_blocks";
    private static final String CLIENT_Y = "client_y";

    /**
     * Half-width of the tub, in blocks — seven across inside.
     *
     * <p>Wide enough that the observer can stand <i>in</i> the water beside the subject. Peering in
     * over the rim from outside was the first attempt and it photographed the rim: the near wall
     * occludes the interior at every angle that also has the subject in frame.
     */
    private static final int HALF = 4;
    /** How tall the water column is. Tall enough that a second of rising does not reach the surface. */
    private static final int DEPTH = 5;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author something to drive", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.SUBJECT_PREFAB,
                                EsFixtures.createPrefabFromFox())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.CREATIVE);
        // whatever an earlier scenario left standing is in this world too — see PossessScenario
        EsUiTest.esCommand(s, "clear");

        s.server("stand the player on the ground", sc -> {
            var player = sc.player();
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            var ground = sc.level().getHeightmapPos(
                    net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    player.blockPosition());
            player.connection.teleport(player.getX(), ground.getY(), player.getZ(), 0f, 0f);
        }).ticks(5);

        s.server("spawn the subject", sc -> {
            String prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn \"" + prefab + "\"");
        }).waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .server("and hold on to which one it is", sc -> {
                    StudioEntity spawned = null;
                    double nearest = Double.MAX_VALUE;
                    for (var entity : sc.level().getEntities().getAll()) {
                        if (entity instanceof StudioEntity studio
                                && studio.distanceToSqr(sc.player()) < nearest) {
                            nearest = studio.distanceToSqr(sc.player());
                            spawned = studio;
                        }
                    }
                    if (spawned == null) {
                        throw new IllegalStateException("nothing spawned");
                    }
                    sc.put(SUBJECT_ID, spawned.getId());
                });

        s.ticks(10);

        // ---- water ----

        s.server("dig a tub and fill it", SwimScenario::flood).ticks(20);

        // In the water, three blocks from the subject, looking straight at it. Two earlier framings
        // failed here and both were green: from outside at eye level the shot was of the tub's outer
        // wall, and from above the rim the near wall occluded the interior. Neither had the subject
        // in it, and neither had any check that would notice.
        s.server("stand in the water beside it", sc -> {
            StudioEntity subject = subject(sc);
            var player = sc.player();
            player.getAbilities().flying = true;   // or the observer sinks while the shot is taken
            player.onUpdateAbilities();
            player.connection.teleport(subject.getX() + 3, subject.getY() + 0.5,
                    subject.getZ(), 90f, 0f);   // yaw 90 faces -X, straight at the subject
        }).settleMs(800);

        // ⚠️ Every other mode assertion in this file is checkServer, so until this existed the
        // client half of mode replication was never verified at all — and this round replaced how it
        // travels (a SynchedEntityData string on StudioEntity became the component's own bytes in
        // ESStateBlob) with nothing proving the replacement delivered.
        //
        // The client cannot have worked this out for itself: its copy is SIMULATED, and
        // SimulatedBackend never runs the solver and never assigns a mode. The only way this reads
        // "swimming" is that the mover's own state arrived.
        s.check("and the client's copy was told about it", ctx -> {
            var subject = EsUiTest.studioEntity(ctx);
            var mover = subject == null ? null : subject.esMovement();
            ctx.log("client mode = " + (mover == null ? "<no mover>" : mover.modeId()));
            return mover != null && MovementModes.SWIMMING.equals(mover.modeId());
        });
        s.group("real water reached the solver, and through a rule no mode knows about", g -> g
                        .checkServer("the mover is swimming", sc -> {
                            var mover = mover(sc);
                            sc.log("mode " + (mover == null ? "<none>" : mover.modeId()));
                            return mover != null && MovementModes.SWIMMING.equals(mover.modeId());
                        })
                        .checkServer("and says so as a question about the mode, not its id", sc -> {
                            var mover = mover(sc);
                            return mover != null && mover.isSwimming() && !mover.isFalling();
                        })
                        // The shot itself. Aim alone is not enough — the previous version passed an
                        // alignment check at 0.89 with the subject behind a wall — so this also
                        // requires the camera to be in the water, which puts it inside the tub with
                        // the subject rather than outside looking at its lid.
                        .check("the shot is of the subject, from inside the water with it", ctx -> {
                            var subject = EsUiTest.studioEntity(ctx);
                            var camera = ctx.mc().gameRenderer.getMainCamera();
                            if (subject == null) {
                                return false;
                            }
                            double distance = camera.getPosition().distanceTo(subject.position());
                            var toSubject = subject.position()
                                    .subtract(camera.getPosition()).normalize();
                            double alignment = toSubject.dot(new net.minecraft.world.phys.Vec3(
                                    camera.getLookVector()));
                            ctx.log("alignment " + alignment + ", distance " + distance
                                    + ", fluid " + camera.getFluidInCamera());
                            return alignment > 0.8 && distance < 6
                                    && camera.getFluidInCamera()
                                    == net.minecraft.world.level.material.FogType.WATER;
                        }))
                .screenshot("84_in_the_water");

        // ---- a key held here, a mover rising there ----

        EsUiTest.esCommand(s, "possess @e[type=entitystudio:studio_entity,limit=1,sort=nearest]");
        s.waitUntil("the client learns what it is driving", ctx -> PossessionClient.driving() != null)
                .settleMs(500)
                // The only check in this file computed by the renderer rather than declared by the
                // simulation. The camera entity is the subject, so this says the frame that was
                // drawn came from inside something really submerged — which nothing but real water
                // at a real camera position produces, and which no amount of correct state fakes.
                //
                // Taken here, before the rise, and not after: a second of rising lifts the subject's
                // eyes through the surface, which is correct behaviour and would make this check
                // fail for a reason that has nothing to do with what it is asking.
                .group("the camera is inside something that is really under water", g -> g
                        .check("the frame was drawn with water fog", ctx -> {
                            var fog = ctx.mc().gameRenderer.getMainCamera().getFluidInCamera();
                            ctx.log("fluid in camera " + fog);
                            return fog == net.minecraft.world.level.material.FogType.WATER;
                        }))
                .screenshot("85_under_water")
                .step("note the client's copy of its height", ctx ->
                        ctx.put(CLIENT_Y, PossessionClient.driving().getY()));

        // Space, and nothing else. The same trick PossessScenario uses and for the same reason: the
        // harness cannot press a key the world sees, but vanilla reads movement through one
        // replaceable object, so everything from Input.tick onward is the real path.
        s.step("hold space", ctx -> ctx.mc().player.input = new HeldJump()).ticks(25);

        s.group("the key travelled, and the mover rose", g -> g
                        .check("the client sees it higher than it left it", ctx -> {
                            var driving = PossessionClient.driving();
                            double risen = driving == null
                                    ? 0 : driving.getY() - (Double) ctx.get(CLIENT_Y);
                            ctx.log("risen " + risen);
                            return risen > 0.3;
                        })
                        .checkServer("the server's mover is genuinely going up", sc -> {
                            var mover = mover(sc);
                            sc.log("vertical " + (mover == null ? 0 : mover.verticalSpeed()));
                            return mover != null && mover.verticalSpeed() > 0.3f;
                        })
                        .checkServer("and it rose by swimming, not by jumping out", sc -> {
                            var mover = mover(sc);
                            return mover != null && mover.isSwimming();
                        }))
                .screenshot("86_rising");

        s.step("let go of space", ctx -> ctx.mc().player.input = new KeyboardInput(ctx.mc().options))
                .ticks(25);

        s.group("released, it sinks — and the medium is thick", g -> g
                .checkServer("downward", sc -> {
                    var mover = mover(sc);
                    sc.log("vertical " + (mover == null ? 0 : mover.verticalSpeed()));
                    return mover != null && mover.verticalSpeed() < 0f;
                })
                .checkServer("nowhere near falling speed — the whole point of the mode", sc -> {
                    var mover = mover(sc);
                    return mover != null && mover.verticalSpeed() > -2f;
                }));

        // ---- and out again, which is the mode's own half of the rule ----

        s.server("drain the tub", SwimScenario::restore).ticks(20);

        s.checkServer("out of the water it is not swimming any more", sc -> {
            var mover = mover(sc);
            sc.log("mode " + (mover == null ? "<none>" : mover.modeId()));
            return mover != null && !mover.isSwimming();
        });

        // Hand the camera back and look at the subject from outside, so the last frame shows both
        // things this scenario claims at the end: the subject standing on dry land, and a world with
        // no tub in it. Taken from inside the subject it was a picture of grass, which is evidence of
        // the second and none of the first.
        EsUiTest.esCommand(s, "release");
        s.waitUntil("the camera comes back", ctx -> PossessionClient.driving() == null)
                .server("look at it on dry land", sc -> {
                    StudioEntity subject = subject(sc);
                    sc.player().connection.teleport(subject.getX() + 4, subject.getY() + 1.5,
                            subject.getZ(), 90f, 10f);
                })
                .settleMs(800)
                .check("and it is there to be looked at", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    var camera = ctx.mc().gameRenderer.getMainCamera();
                    return subject != null
                            && camera.getPosition().distanceTo(subject.position()) < 8
                            && camera.getFluidInCamera()
                            == net.minecraft.world.level.material.FogType.NONE;
                })
                .screenshot("87_drained");

        s.teardown("restore the keyboard", ctx -> {
            var player = ctx.mc().player;
            if (player != null && !(player.input instanceof KeyboardInput)) {
                player.input = new KeyboardInput(ctx.mc().options);
            }
        });
        s.teardownServer("put the world back", sc -> {
            restore(sc);   // idempotent: a failed run above may have left the tub full
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es release");
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
        });
    }

    /**
     * A stone tub around the subject, filled with water, open at the top.
     *
     * <p>Open on purpose: a sealed lid puts a ceiling within reach of a second of rising, and the
     * check above would then be measuring {@code stopAtCeiling} rather than swimming. Source blocks
     * in a container do not flow, so an open top costs nothing.
     */
    private static void flood(ServerContext sc) {
        StudioEntity subject = subject(sc);
        BlockPos origin = subject.blockPosition();
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        var level = sc.level();

        for (int dx = -HALF; dx <= HALF; dx++) {
            for (int dz = -HALF; dz <= HALF; dz++) {
                for (int dy = -1; dy <= DEPTH; dy++) {
                    BlockPos at = origin.offset(dx, dy, dz);
                    boolean wall = Math.abs(dx) == HALF || Math.abs(dz) == HALF || dy == -1;
                    boolean open = dy == DEPTH;
                    if (open && !wall) {
                        continue;   // leave the surface alone
                    }
                    saved.put(at, level.getBlockState(at));
                    level.setBlockAndUpdate(at, wall ? Blocks.STONE.defaultBlockState()
                            : Blocks.WATER.defaultBlockState());
                }
            }
        }
        sc.put(SAVED, saved);
        // in the water rather than on top of it: dropped in from above, the first ticks are a fall
        // and the checks would race the transition
        subject.teleportTo(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        sc.log("flooded " + saved.size() + " blocks around " + origin);
    }

    @SuppressWarnings("unchecked")
    private static void restore(ServerContext sc) {
        Object saved = sc.get(SAVED);
        if (!(saved instanceof Map<?, ?> map) || map.isEmpty()) {
            return;
        }
        var level = sc.level();
        for (var entry : ((Map<BlockPos, BlockState>) map).entrySet()) {
            level.setBlockAndUpdate(entry.getKey(), entry.getValue());
        }
        sc.put(SAVED, new LinkedHashMap<BlockPos, BlockState>());
        sc.log("restored " + map.size() + " blocks");
    }

    /** Space, and nothing else. {@code tick} is where vanilla samples the keyboard. */
    private static final class HeldJump extends Input {
        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = false;
            down = false;
            left = false;
            right = false;
            forwardImpulse = 0f;
            leftImpulse = 0f;
            jumping = true;
            shiftKeyDown = false;
        }
    }

    /** By id, not by type: the world may hold other subjects, and this one is ours. */
    private static StudioEntity subject(ServerContext sc) {
        int id = sc.get(SUBJECT_ID);
        if (sc.level().getEntity(id) instanceof StudioEntity studio) {
            return studio;
        }
        throw new IllegalStateException("the subject is gone");
    }

    private static CharacterMovementComponent mover(ServerContext sc) {
        return subject(sc).movement();
    }
}
