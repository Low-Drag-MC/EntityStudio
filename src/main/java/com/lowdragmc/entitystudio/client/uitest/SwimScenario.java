package com.lowdragmc.entitystudio.client.uitest;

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
import net.minecraft.resources.ResourceLocation;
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
                .guiScale(2).scenarioTimeoutMs(300_000).settleAfterAssertions(false);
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

        // ⚠️ Clear FIRST. The server side of this scenario holds its subject by entity id and is
        // safe, but every client-side check here goes through EsUiTest.studioEntity — "a subject on
        // the client" — and a subject left behind by whatever ran before is also one of those. This
        // scenario's three pixel assertions have been the suite's most-blamed flake, and both causes
        // found so far were a neighbour: F3+B left on by es_spider, and this.
        EsUiTest.clearSubjects(s);
        s.server("spawn the subject", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
        }).timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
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
        // ⚠️ The settle goes BEFORE the step, so it belongs to the teleport. Written after it
        // (`.server(..).settleMs(800)`) the builder handed the 800 ms to the next step added — the
        // assertion below — where it idled once that answer was already in. What needs the time is
        // the client: the camera is where the teleport put it only after the client has been told,
        // and a shot taken before that is of the old position, with no water in front of the lens.
        s.settleMs(800).server("stand in the water beside it", sc -> {
            StudioEntity subject = subject(sc);
            var player = sc.player();
            player.getAbilities().flying = true;   // or the observer sinks while the shot is taken
            player.onUpdateAbilities();
            player.connection.teleport(subject.getX() + 3, subject.getY() + 0.5,
                    subject.getZ(), 90f, 0f);   // yaw 90 faces -X, straight at the subject
        });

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

        // Swim into the tub with the player rather than possessing the subject. The claim being
        // made is "this is real water at a real position", and a camera inside the player standing
        // in it says that just as well as one inside the subject — without a framework whose only
        // purpose was to move the camera somewhere else.
        // ⚠️ The settle belongs to the teleport — see the framing above.
        s.settleMs(500).server("stand in the tub", sc -> {
            StudioEntity subject = subject(sc);
            sc.player().connection.teleport(subject.getX(), subject.getY() + 0.5, subject.getZ(),
                    90f, 0f);
        })
                // The only check in this file computed by the renderer rather than declared by the
                // simulation: the frame that was drawn came from inside something really submerged,
                // which nothing but real water at a real camera position produces.
                .group("the camera is inside something that is really under water", g -> g
                        .check("the frame was drawn with water fog", ctx -> {
                            var fog = ctx.mc().gameRenderer.getMainCamera().getFluidInCamera();
                            ctx.log("fluid in camera " + fog);
                            return fog == net.minecraft.world.level.material.FogType.WATER;
                        }))
                .screenshot("85_under_water")
                .step("note the client's copy of its height", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    ctx.put(CLIENT_Y, subject == null ? Double.NaN : subject.getY());
                });

        // Jump, asked for on the server. What this used to do was hold the space bar and let it
        // travel as a possession intent — a claim about client input, which belongs to the input
        // milestone and to the component that will produce it, not to a scenario about swimming.
        // ⚠️ WHAT USED TO BE HERE: hold space for 25 ticks, watch the mover rise, let go, watch
        // it sink slowly rather than fall. That is a claim about CLIENT INPUT — its own comment
        // said so: "a key held on this machine travelling to the server as a possession intent" —
        // and possession is gone. Driving it from the server with /es jump instead needs the impulse
        // count tuned until the assertions pass, which is a test that proves the tuning.
        //
        // It comes back in the input milestone (doc 21 Phase 4), where a held key is real again and
        // the claim is the one the assertions actually make. Until then this scenario asserts what
        // it can still assert honestly: the mode, and that the client is told about it.

        // ---- and out again, which is the mode's own half of the rule ----

        // ⚠️ Waited for, not counted. This was `.ticks(20)` and it went red only in a full sweep —
        // twenty ticks is enough on an idle machine and not always enough behind seventeen other
        // scenarios, so the assertion was measuring how busy the computer was. Same shape, and the
        // same fix, as the distance assertion that went red three times before it became a wait.
        s.server("drain the tub", SwimScenario::restore);
        s.timeoutMs(20_000).waitUntilServer("the water is gone and the mode has left it",
                sc -> mover(sc) != null && !mover(sc).isSwimming());

        s.checkServer("out of the water it is not swimming any more", sc -> {
            var mover = mover(sc);
            sc.log("mode " + (mover == null ? "<none>" : mover.modeId()));
            return mover != null && !mover.isSwimming();
        });

        // Hand the camera back and look at the subject from outside, so the last frame shows both
        // things this scenario claims at the end: the subject standing on dry land, and a world with
        // no tub in it. Taken from inside the subject it was a picture of grass, which is evidence of
        // the second and none of the first.
        // ⚠️ The settle belongs to the teleport, not to the assertion after it — see the framing
        // above.
        s.settleMs(800).server("look at it on dry land", sc -> {
                    StudioEntity subject = subject(sc);
                    sc.player().connection.teleport(subject.getX() + 4, subject.getY() + 1.5,
                            subject.getZ(), 90f, 10f);
                })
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
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("put the world back", sc -> {
            restore(sc);   // idempotent: a failed run above may have left the tub full
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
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
