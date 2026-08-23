package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPRoles;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A real character, with a body, walking on somebody else's screen.</b>
 *
 * <p>{@code es_mp_orientation} proves the angle crosses the wire, and it does so on a prefab with no
 * geometry at all — deliberately, so that it runs on a fresh clone and so that an orientation
 * failure can never be blamed on a rig. What it does not do is <b>show</b> anything: the only body in
 * those screenshots is the vanilla player model, turned by {@code yBodyRot}. That is real evidence
 * and it is not a picture of EntityStudio drawing a character.
 *
 * <p>This is that picture. It mounts {@code entitystudio:character} — the example character built by
 * {@code CharacterExample}: a skinned {@code mc_man} rig, an Animation Blueprint, three blend spaces
 * and a mover — on one client, has them walk, and looks at them from the other.
 *
 * <h2>⚠️ This one needs a seeded library, and says so</h2>
 *
 * <p>Geometry comes from a {@code .glb}, and no {@code .glb} is in the repository. So all three
 * processes are seeded from {@code runs/client/ldlib2} by the {@code syncMpAssets} Gradle task, and
 * this scenario is <b>machine-dependent by construction</b> — exactly as the whole solo UI suite
 * already is. It checks its own precondition first and fails with something actionable rather than
 * passing quietly, because a scenario that silently skips is worse than one that is absent.
 *
 * <p><b>Seeding the dedicated server matters as much as seeding the clients.</b> It resolves the
 * {@code .esprefab} through {@code PrefabLoader} against its own game directory, and without the file
 * it holds an entity with no tree and no mover — which is the exact failure
 * {@code es_mp_missing_prefab} measures on the client side, and it is worth knowing that the two ends
 * fail the same way.
 *
 * <p><b>Both clients are in third person.</b> Minecraft draws no local player in first person, and
 * neither does {@code ESMountRenderer} — {@code PrefabAnimators.updateSubtree} is reached only from
 * {@code drawMounts}, so a first-person driver's own tree does not even advance. Two views of one
 * instant is the point: what the person pressing the key sees, and what everyone else sees.
 */
@LDLRegister(name = "es_mp_character", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpCharacterScenario implements MPScenario {

    /** The example character {@code CharacterExample} writes, and what {@code /es mount} takes. */
    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");

    private static final String DRIVER = "A";
    private static final String WATCHER = "B";
    private static final String DRIVER_NAME = MPRoles.usernameFor(DRIVER);
    private static final String MOUNT = "body";

    private static final double X = 8.5;
    private static final double Y = -60.0;
    private static final double Z = 8.5;
    private static final int WALK_MS = 2500;
    /**
     * How far down the walk the watcher stands — <b>further than the driver can get</b>.
     *
     * <p>Three framings were tried and two were wrong. Directly ahead and close: the two collide,
     * vanilla shoves them apart, the travel direction changes and the body turns, so the driver's
     * own screenshot came out a three-quarter view of a push filed as a picture of walking. Off to
     * the side: the driver keeps walking through the watcher's checks and is out of frame by the
     * time the shutter opens — an empty field, with every check green.
     *
     * <p>Far down the line is the one that works: the driver walks <i>toward</i> the watcher and
     * never arrives, so the framing gets better as the scenario runs rather than worse, and nothing
     * has to stop moving for the picture to be taken.
     */
    private static final int WATCHER_AHEAD = 45;

    private static final String SERVER_YAW = "es.mp.character.server_yaw";
    private static final String SERVER_SPEED = "es.mp.character.server_speed";
    private static final String POSE_BEFORE = "es.mp.character.pose_before";

    /** What to say when the library has not been seeded, so nobody has to go and find out. */
    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with "
                    + "`gradlew runClient -PldTest=es_character`, then re-run runMpTest (syncMpAssets "
                    + "copies runs/client/ldlib2 into every multi-process run directory).";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(DRIVER, WATCHER)
                .tags("entitystudio", "movement", "render", "character", "needs-library")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // The precondition, asked of every process before anything else, because "the watcher sees
        // nothing" has three completely different causes and this rules one of them out by name.
        s.server("the server has the character prefab", sc ->
                sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients("and so does each client", b -> b
                .step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));

        s.server("stand the driver on the ground, the watcher in front of them", sc -> {
            var level = sc.server().overworld();
            for (ServerPlayer player : sc.players()) {
                player.setGameMode(GameType.SURVIVAL);
            }
            place(sc.player(DRIVER), level, X, Z);
            // ⚠️ Beside the walk, never in it. Standing at +Z ahead of a driver walking +Z reads as
            // the obvious framing and is wrong: the two collide, vanilla shoves them apart, the
            // travel direction changes and a body free to follow it turns. The first version of this
            // scenario did exactly that, and the driver's own screenshot came out as a three-quarter
            // view of a character that should have been dead ahead - a picture of a push, filed as a
            // picture of walking.
            place(sc.player(WATCHER), level, X + 2, Z + WATCHER_AHEAD, 180f);
        });
        s.serverSettle(20);

        // REPLACE_RENDER, not MODIFY. MODIFY drives the body but leaves vanilla drawing its own
        // player model too, so the character comes out wearing a Steve inside it — visible in the
        // first version of this scenario's screenshot as a green torso and a bare arm poking out of
        // the coat, and invisible to every assertion, because both models are in the right place.
        s.server("mount the character on the driver", sc -> command(sc,
                "es mount " + DRIVER_NAME + " " + MOUNT + " " + CHARACTER + " REPLACE_RENDER"));
        s.serverWaitUntil("the server builds its tree and has a mover",
                sc -> serverMover(sc) != null);

        s.client(DRIVER, "the driver wears it and walks", b -> b
                .step("get behind the body",
                        com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here", ctx ->
                        com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient.ownMover(ctx) != null)
                .settleMs(WALK_MS)
                .step("hold W", com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient::holdForward)
                // Taken here rather than after the watcher's block: the driver keeps walking through
                // that block, and a shot at the far end of it is of a character several seconds
                // further down the field. The two views are still seconds apart and say so.
                .step("say where the body and the camera are pointing", ctx -> {
                    var mover = com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient.ownMover(ctx);
                    ctx.log("look " + ctx.mc().player.getYRot() + ", body "
                            + (mover == null ? "none" : mover.yaw()) + ", camera "
                            + ctx.mc().options.getCameraType());
                })
                .screenshot("41_character_driver_own_view"));

        s.fetch(SERVER_YAW, "the body angle the server holds", Double.class,
                sc -> serverMover(sc) == null ? Double.NaN : (double) serverMover(sc).yaw());
        s.fetch(SERVER_SPEED, "and how fast it thinks the driver is going", Double.class,
                sc -> serverMover(sc) == null ? Double.NaN : (double) serverMover(sc).horizontalSpeed());
        s.fetch("es.mp.character.server_delta", "and what the ENTITY's deltaMovement is there",
                String.class, sc -> String.valueOf(sc.player(DRIVER).getDeltaMovement()));

        s.client(WATCHER, "the watcher sees a character, not a player model", b -> {
            b.timeoutMs(25_000).waitUntil("a tree for the driver reaches this client", ctx ->
                    com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                            .hasInstance(ctx, DRIVER_NAME, MOUNT));

            // Geometry, not just structure. The server holds this same tree with the renderer on it
            // and resolves no mesh for it at all (ServerPrefabAssets), so "the component is there"
            // and "there is something to draw" are different claims and only a client can make the
            // second one.
            b.check("and it carries something that draws geometry", ctx ->
                    com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                            .hasSkinnedMesh(ctx, DRIVER_NAME));

            b.check("the driver is walking", ctx -> {
                double speed = ctx.get(SERVER_SPEED);
                ctx.log("the server has the driver at " + speed + " b/s");
                return speed > 1.0;
            });

            // ⚠️ The pair that says the graph is RUNNING here, not that a model exists here. A rig
            // with no graph draws quite happily in its bind pose, and every other check in this file
            // passes over that: the tree is built, the renderer is present, the mover agrees. The
            // user spotted it in the first version of this scenario's screenshot before any
            // assertion did.
            // ⚠️ Kept, not cleaned up. This one line is what turned "the remote client has a model
            // but no animation" into a located bug in about a minute: the server holds a real
            // deltaMovement, the watching client holds zero, so the loss is in transit and not in
            // the graph. Every step of the chain reads as "standing still" when it breaks, so a log
            // that prints only the last one leaves you guessing.
            b.step("where the speed is, all the way along", ctx -> ctx.log(
                    "server entity deltaMovement = " + ctx.get("es.mp.character.server_delta")
                            + "; here " + com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                                    .velocityChain(ctx, DRIVER_NAME,
                                            com.lowdragmc.entitystudio.gui.editor.example
                                                    .CharacterExample.SPEED)));
            b.check("the animation graph ran on this client", ctx -> {
                float speed = com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                        .graphFloat(ctx, DRIVER_NAME, com.lowdragmc.entitystudio.gui.editor.example
                                .CharacterExample.SPEED);
                ctx.log("the graph on this client reads Speed = " + speed);
                // the Event Graph writes this from the mover, so a real value means this client
                // resolved the blueprint, compiled it, ran it, and read its own SIMULATED mover
                return speed > 1f;
            });
            b.step("sample the pose", ctx -> ctx.put(POSE_BEFORE,
                    com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                            .poseFingerprint(ctx, DRIVER_NAME)));
            b.settleMs(400).check("and the pose it is drawn in is moving", ctx -> {
                double before = ctx.get(POSE_BEFORE);
                double now = com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                        .poseFingerprint(ctx, DRIVER_NAME);
                ctx.log("bone matrices " + before + " -> " + now);
                // These are the skinning matrices the shader is handed. Equal means one pose held,
                // which is what a rig with no graph at all looks like.
                //
                // ⚠️ Weaker than the check above and worth being honest about: when the mover read
                // zero, this still PASSED - an idle animation moves, just barely (0.08 against the
                // 4.3 a walk gives). It rules out a frozen bind pose and nothing finer. The check
                // that actually caught "the graph is running on the wrong input" is the Speed one.
                return !Double.isNaN(before) && !Double.isNaN(now) && Math.abs(now - before) > 1e-4;
            });

            b.check("and this copy holds the server's body angle", ctx -> {
                MovementComponent mover = com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                        .moverOf(ctx, DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                double server = ctx.get(SERVER_YAW);
                float apart = Mth.wrapDegrees((float) (server - mover.yaw()));
                ctx.log("server " + server + ", here " + mover.yaw() + ", " + apart + " apart");
                return Math.abs(apart) < 5f;
            });

            // ⚠️ The precondition for the screenshot below, and the only assertion in this file that
            // a renderer has to answer. Everything above is equally true of an entity nobody is
            // looking at, so without this the picture could be an empty field and every check green.
            // Aimed LAST, not first. Where the driver was when this block started is not where they
            // are when the shutter opens.
            b.step("look at the driver", ctx -> com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                    .lookAt(ctx, DRIVER_NAME));
            b.step("say how far away they ended up", ctx -> ctx.log("the driver is "
                    + com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                            .distanceTo(ctx, DRIVER_NAME) + " blocks away"));
            b.timeoutMs(10_000).waitUntil("and this client has actually drawn it", ctx ->
                    com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient
                            .drawnRecently(ctx, DRIVER_NAME, 1_000));
            b.settleMs(300).screenshot("40_character_as_the_watcher_sees_it");
        });

        s.client(DRIVER, "the driver stops", b -> b
                .step("release", com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient::release));

        s.server("unmount", MpCharacterScenario::unmount);

        s.teardownAllClients("give the keyboard and the camera back", b -> b
                .step("release", com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient::release)
                .step("first person", com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            unmount(sc);
            for (ServerPlayer player : sc.players()) {
                player.setGameMode(GameType.CREATIVE);
            }
        });
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityInstances.drivingMover(sc.player(DRIVER));
    }

    private static void place(ServerPlayer player, net.minecraft.server.level.ServerLevel level,
                              double x, double z) {
        place(player, level, x, z, 0f);
    }

    private static void place(ServerPlayer player, net.minecraft.server.level.ServerLevel level,
                              double x, double z, float yaw) {
        player.teleportTo(level, x, Y, z, yaw, 0f);
        player.connection.teleport(x, Y, z, yaw, 0f);
        player.setDeltaMovement(0, 0, 0);
    }

    private static void unmount(ServerContext sc) {
        command(sc, "es unmount " + DRIVER_NAME + " " + MOUNT);
    }

    private static void command(ServerContext sc, String command) {
        sc.server().getCommands().performPrefixedCommand(
                sc.server().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                command);
    }
}
