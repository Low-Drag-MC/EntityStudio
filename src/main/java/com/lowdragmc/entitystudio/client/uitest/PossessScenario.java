package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.control.PossessionClient;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.GameType;

/**
 * <b>Driving something else with the keyboard.</b>
 *
 * <p>The first thing in this project that crosses the wire in the client-to-server direction, and
 * therefore the first thing a one-sided test cannot cover. Everything else here replicates outward:
 * the server mutates, the client polls until it sees it. This asserts a full loop — a key held on
 * the client, an entity that moved on the server, and a camera that followed — because each half of
 * it passes on its own while the whole does nothing.
 *
 * <p><b>The keys are pressed by replacing {@code LocalPlayer.input}.</b> The harness cannot press a
 * key the world sees: its {@code keyDown} dispatches into {@code Minecraft.screen} and is a silent
 * no-op with no screen open, and in synthetic mode it also cancels the OS keyboard outright. What it
 * does offer is arbitrary client-thread code, and vanilla reads movement through one replaceable
 * object. Swapping it exercises the real path from {@code Input.tick} onward —
 * {@code MovementInputUpdateEvent}, the intent packet, the server's mover — and fakes only the
 * physical keyboard.
 */
@LDLRegisterClient(name = "es_possess", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PossessScenario implements UIScenario {

    private static final String PLAYER_X = "player_x";
    private static final String PLAYER_Z = "player_z";
    private static final String SUBJECT_Z = "subject_z";
    private static final String SERVER_SUBJECT_Z = "server_subject_z";
    private static final String SUBJECT_ID = "subject_id";
    private static final String LOOK_YAW = "look_yaw";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "control")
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
        // Scenarios share one world and run in sequence, so anything an earlier one left standing
        // is in here too. The first version of this took "the first StudioEntity in the level" and
        // in a full-suite run picked up somebody else's — every number it then measured was of an
        // entity it was not driving, and its checks failed for reasons that had nothing to do with
        // possession.
        EsUiTest.esCommand(s, "clear");

        // On the ground and not flying. An earlier scenario leaves the player in spectator, and
        // creative flight survives the switch back — a flying body has no ground friction, so it
        // coasts for tens of blocks after its input stops and the "it stayed put" check below
        // measures gliding rather than the thing it is about.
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
            sc.server().getCommands().performPrefixedCommand(source,
                    "es spawn \"" + prefab + "\"");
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

        EsUiTest.esCommand(s, "movement es:humanoid");
        s.settleMs(400).screenshot("80_before_possession");

        // ---- take the controls ----

        // Hold W BEFORE possessing, and keep holding it. This is what makes the "the player's own
        // body stayed put" check mean anything: a player who was standing still when the controls
        // were taken stays still whatever the code does, so the first version of this scenario
        // passed that check with the whole mechanism removed. Vanilla stops COPYING the keyboard
        // into the body when the camera detaches, but the values already there only decay — fifteen
        // seconds of walking — so the case worth testing is a body that was already moving.
        s.step("start walking, as a player who is about to hand over the controls", ctx ->
                ctx.mc().player.input = new HeldForward()).ticks(10);

        EsUiTest.esCommand(s, "possess @e[type=entitystudio:studio_entity,limit=1,sort=nearest]");

        s.waitUntil("the client learns what it is driving", ctx -> PossessionClient.driving() != null)
                // Client-side, deliberately. The server pins a player it hears nothing from —
                // ServerGamePacketListenerImpl puts them back at firstGoodX/Y/Z every tick — so
                // the server's copy stands still whatever the client body does, and a check there
                // passes with the whole mechanism removed. The body that can run away is this one.
                .step("note where the body was left standing", ctx -> {
                    ctx.put(PLAYER_X, ctx.mc().player.getX());
                    ctx.put(PLAYER_Z, ctx.mc().player.getZ());
                    ctx.put(SUBJECT_Z, PossessionClient.driving().getZ());
                })
                .group("the client took the camera", g -> g
                        .check("and it is the subject, not the player", ctx ->
                                ctx.mc().getCameraEntity() == PossessionClient.driving())
                        .check("which the server agrees about", ctx -> {
                            var driving = PossessionClient.driving();
                            return driving != null && driving instanceof StudioEntity;
                        }))
                .checkServer("the server recorded the relationship", sc ->
                        ESPossession.possessedBy(sc.player()) != null)
                .settleMs(300)
                .screenshot("81_camera_in_the_subject");

        // ---- drive it ----

        s.server("note where the subject starts", sc ->
                sc.put(SERVER_SUBJECT_Z, subject(sc).getZ()));

        // yaw 0 so the travel direction is unambiguous, but pitch deliberately NOT 0 and not equal
        // to it: the rpc takes its arguments positionally, so a yaw/pitch swap is invisible while
        // both are zero — and both were, in the first version of this scenario.
        s.step("face north, looking down; W is still held from before", ctx -> {
            LocalPlayer player = ctx.mc().player;
            player.setYRot(0f);          // yaw 0 is +Z, so the subject should travel +Z
            player.setXRot(-25f);
        }).ticks(40);

        s.group("the keystroke reached the server and moved the subject", g -> g
                        .checkServer("it travelled the way the player was looking", sc -> {
                            double travelled = subject(sc).getZ() - (Double) sc.get(SERVER_SUBJECT_Z);
                            sc.log("subject travelled " + travelled);
                            return travelled > 1.0;
                        })
                        .checkServer("under its own mover, at its own walking speed", sc -> {
                            var mover = subject(sc).movement();
                            sc.log("speed " + (mover == null ? -1 : mover.horizontalSpeed()));
                            return mover != null && mover.horizontalSpeed() > 1f;
                        })
                        .checkServer("steered, and steered by the player's own view", sc -> {
                            var mover = subject(sc).movement();
                            if (mover == null || !mover.hasControlRotation()) {
                                return false;
                            }
                            sc.log("control yaw " + mover.controlYaw()
                                    + " pitch " + mover.controlPitch());
                            // both, and they differ — a swapped pair passes either check alone
                            return Math.abs(mover.controlYaw()) < 1f
                                    && Math.abs(mover.controlPitch() + 25f) < 1f;
                        }))
                .screenshot("82_driving");

        // The checks above are all declared state, and this project has already shipped a scenario
        // whose twelve green checks sat under a screenshot of an empty field. These two are about
        // the camera that actually drew the frame — it is built during rendering, from the camera
        // entity, and its angles pass through the hook this class installs. Nothing but a real
        // possession, really rendered, can satisfy them.
        s.group("the frame was drawn from inside the subject", g -> g
                .check("the render camera is at the subject's eyes, not the player's", ctx -> {
                    var camera = ctx.mc().gameRenderer.getMainCamera();
                    var subject = PossessionClient.driving();
                    if (subject == null) {
                        return false;
                    }
                    double toSubject = camera.getPosition().distanceTo(subject.getEyePosition());
                    double toPlayer = camera.getPosition().distanceTo(ctx.mc().player.getEyePosition());
                    ctx.log("camera is " + toSubject + " from the subject, " + toPlayer + " from the player");
                    return toSubject < 1.0 && toPlayer > 1.0;
                })
                .check("and aimed where the mouse points, not where the subject faces", ctx -> {
                    // without the ComputeCameraAngles override the camera takes the subject's own
                    // rotation, and the view simply ignores the mouse
                    float drift = net.minecraft.util.Mth.wrapDegrees(
                            ctx.mc().gameRenderer.getMainCamera().getYRot() - ctx.mc().player.getYRot());
                    ctx.log("camera yaw drift " + drift);
                    return Math.abs(drift) < 1f;
                }));

        s.group("and the player's own body stopped where it was", g -> g
                .check("it did not walk on with the keys it was already holding", ctx -> {
                    var player = ctx.mc().player;
                    double moved = Math.abs(player.getX() - (Double) ctx.get(PLAYER_X))
                            + Math.abs(player.getZ() - (Double) ctx.get(PLAYER_Z));
                    double subjectTravelled =
                            PossessionClient.driving().getZ() - (Double) ctx.get(SUBJECT_Z);
                    ctx.log("player drifted " + moved + " while the subject travelled "
                            + subjectTravelled);
                    // Against the subject rather than a constant, because a body that stops is not
                    // a body that stops instantly: it still had a walk's worth of momentum, and
                    // friction takes a few ticks to eat it — about two thirds of a block. A body
                    // that was never stopped covers most of what the subject covered, since it is
                    // running the same keys. Anything in between is the bug this is here for.
                    return moved < subjectTravelled / 4;
                })
                .checkServer("and the server's copy of it never moved at all", sc -> {
                    // free, and a different claim: the client stops SENDING position, so the server
                    // pins the player. Worth asserting because it is what makes possession safe on
                    // a real server — an unsent body cannot be rubber-banded or flagged for flying.
                    var player = sc.player();
                    return Math.abs(player.getDeltaMovement().x) < 0.05
                            && Math.abs(player.getDeltaMovement().z) < 0.05;
                }));

        // The camera check above cannot tell "follows the mouse" from "happens to agree", because
        // the subject was spawned facing the same way the player was. Turn the player and require
        // the camera to come along while the subject stays where it was pointed — this is the only
        // thing that distinguishes the ComputeCameraAngles override from doing nothing at all.
        // relative to whatever the subject is facing, not a constant: the spawn yaw depends on
        // where the player happened to be looking, and a fixed 135° landed exactly 45° from it in
        // a full-suite run — right on the boundary this check draws
        // Let go first, and that is not tidying up. The body follows the direction it is being
        // driven now (MoveSettings.rotationMode), so turning the mouse while a key is held turns the
        // subject too — within about five ticks at the default rate — and this check would be
        // comparing the camera against a body that had come round to meet it. With nothing held
        // there is no direction being asked for, the facing is left where it is, and the two really
        // can be told apart.
        s.step("let go, so the body has no reason to turn", ctx ->
                ctx.mc().player.input = new KeyboardInput(ctx.mc().options)).ticks(6);

        s.step("look 120 degrees away from wherever the subject faces", ctx -> {
            float away = net.minecraft.util.Mth.wrapDegrees(
                    PossessionClient.driving().getYRot() + 120f);
            ctx.put(LOOK_YAW, away);
            ctx.mc().player.setYRot(away);
        }).ticks(4)
                .group("the view follows the mouse, not the body it is inside", g -> g
                        .check("the subject really is facing elsewhere", ctx -> {
                            var subject = PossessionClient.driving();
                            float apart = net.minecraft.util.Mth.wrapDegrees(
                                    subject.getYRot() - ctx.mc().player.getYRot());
                            ctx.log("subject yaw " + subject.getYRot()
                                    + ", player yaw " + ctx.mc().player.getYRot());
                            return Math.abs(apart) > 45f;
                        })
                        .check("and the camera took the player's angle, not the subject's", ctx -> {
                            float drift = net.minecraft.util.Mth.wrapDegrees(
                                    ctx.mc().gameRenderer.getMainCamera().getYRot()
                                            - (Float) ctx.get(LOOK_YAW));
                            ctx.log("camera yaw drift from the mouse " + drift);
                            return Math.abs(drift) < 1f;
                        }));

        // ---- give them back ----

        s.step("let go of W", ctx -> ctx.mc().player.input = new KeyboardInput(ctx.mc().options));
        EsUiTest.esCommand(s, "release");

        s.waitUntil("the client hands the camera back", ctx -> PossessionClient.driving() == null)
                .group("released", g -> g
                        .check("the camera is the player again", ctx ->
                                ctx.mc().getCameraEntity() == ctx.mc().player)
                        .checkServer("and the server is not driving anything", sc -> ESPossession.idle())
                        .checkServer("the subject was stopped, not abandoned at speed", sc -> {
                            var mover = subject(sc).movement();
                            return mover != null && mover.horizontalSpeed() < 0.01f;
                        }));

        // stand where the subject can be seen, so the last shot is of the thing that was driven
        // rather than of whatever the released camera happened to be pointing at
        s.server("look back at the subject", sc -> {
            StudioEntity subject = subject(sc);
            sc.player().connection.teleport(subject.getX() + 4, subject.getY() + 1.2,
                    subject.getZ(), 90f, 10f);   // yaw 90 faces -X, back toward the subject
        }).settleMs(600).screenshot("83_released");

        s.teardown("restore the keyboard", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null && !(player.input instanceof KeyboardInput)) {
                player.input = new KeyboardInput(ctx.mc().options);
            }
        });
        // and leave the world as it was found. Scenarios share one, and the next one along counts
        // the entities in it — an abandoned subject of ours is a failure with somebody else's name
        // on it, which is the most expensive kind to diagnose.
        s.teardownServer("hand back the controls and clear the field", sc -> {
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es release");
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
        });
    }

    /** W, and nothing else. {@code tick} is where vanilla samples the keyboard, so this replaces it. */
    private static final class HeldForward extends Input {
        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = true;
            down = false;
            left = false;
            right = false;
            forwardImpulse = 1f;
            leftImpulse = 0f;
            jumping = false;
            shiftKeyDown = false;
        }
    }

    /** By id, not by type: the world may hold other subjects, and this one is ours. */
    private static StudioEntity subject(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        int id = sc.get(SUBJECT_ID);
        if (sc.level().getEntity(id) instanceof StudioEntity studio) {
            return studio;
        }
        throw new IllegalStateException("the subject is gone");
    }
}
