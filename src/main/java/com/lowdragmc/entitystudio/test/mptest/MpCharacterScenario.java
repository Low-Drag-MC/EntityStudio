package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * A real character, with a body, walking on somebody else's screen.
 *
 * <p>{@code es_mp_orientation} proves the angle crosses the wire on a prefab with no geometry, deliberately, so it
 * runs on a fresh clone and an orientation failure can never be blamed on a rig. It shows nothing but the vanilla
 * player model turned by {@code yBodyRot}: real evidence, and not a picture of EntityStudio drawing a character.
 *
 * <p>This is that picture: {@code entitystudio:character}, the example character {@code CharacterExample} builds (a
 * skinned {@code mc_man} rig, an Animation Blueprint, three blend spaces and a mover), mounted on one client, walking,
 * and looked at from the other.
 *
 * <p>It needs a seeded library. Geometry comes from a {@code .glb}, and none is in the repository: all three
 * processes are seeded from the private dev-assets library by the {@code syncMpAssets} Gradle task, and without it the
 * scenario is reported as skipped. dev-assets holds the models only; the prefab itself comes from a run of
 * {@code es_character}, seeded from its shard ({@code MISSING} says how). The scenario checks that precondition first
 * and fails with something actionable rather than passing quietly.
 *
 * <p>Seeding the dedicated server matters as much as seeding the clients: it resolves the {@code .esprefab} through
 * {@code PrefabLoader} against its own game directory, and without the file it holds an entity with no tree and no
 * mover, the same failure {@code es_mp_missing_prefab} measures on the client side.
 *
 * <p>The driver is in third person: Minecraft draws no local player in first person, and neither does
 * {@code ESMountRenderer}, so nothing calls {@code noteDrawn()} for a first-person driver's own tree and
 * {@code ESFrameDriver} leaves its pose alone (the default {@code FrameVisibility.WHEN_DRAWN}). Two views of one
 * instant is the point: what the person pressing the key sees, and what everyone else sees.
 */
@LDLRegister(
        name = "es_mp_character",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpCharacterScenario implements MPScenario {

    /** The example character {@code CharacterExample} writes, and what {@code /es mount} takes. */
    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");

    private static final String MOUNT = "body";

    private static final int WALK_MS = 2500;
    /**
     * How far down the walk the watcher stands: further than the driver can get.
     *
     * <p>Directly ahead and close, the two collide, vanilla shoves them apart and the body turns, so the driver's own
     * screenshot came out a push filed as a picture of walking. Off to the side, the driver walks out of frame before
     * the shutter opens: an empty field, with every check green. Far down the line the driver walks toward the watcher
     * and never arrives, so the framing gets better as the scenario runs, and nothing has to stop for the picture.
     */
    private static final int WATCHER_AHEAD = 45;

    private static final String SERVER_YAW = "es.mp.character.server_yaw";
    private static final String SERVER_SPEED = "es.mp.character.server_speed";
    private static final String SERVER_DELTA = "es.mp.character.server_delta";
    private static final String FRAME_BEFORE = "frame_before";
    private static final String POSE_MIN = "es.mp.character.pose_min";
    private static final String POSE_MAX = "es.mp.character.pose_max";

    /** What to say when the library has not been seeded, so nobody has to go and find out. */
    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with "
                    + "`gradlew runParTest -PldTest=es_character -PldTestJobs=1`, then re-run runMpTest "
                    + "with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "render", "character", "needs-library")
                .scenarioTimeoutMs(300_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // The precondition, asked of every process first: "the watcher sees nothing" has three different causes and
        // this rules one of them out by name.
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));

        s.server(
                "stand the driver, and the watcher at the far end of the walk",
                sc -> EsMpStage.stand(sc, 2, WATCHER_AHEAD, 180f));
        s.serverSettle(20);

        // `replace` = CONTROL | HIDE_HOST_RENDER. Without the second bit vanilla goes on drawing its own player model,
        // so the character wears a Steve inside it: visible in a screenshot, invisible to every assertion, because both
        // models are in the right place.
        s.server("mount the character on the driver", sc -> EsMpStage.mount(sc, MOUNT, CHARACTER, "replace"));
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver wears it and walks", b -> b.step(
                        "get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(WALK_MS)
                .step("hold W", EsMpClient::holdForward)
                // Taken here rather than after the watcher's block, which the driver keeps walking through; the two
                // views are still seconds apart and say so.
                .step("say where the body and the camera are pointing", ctx -> {
                    var mover = EsMpClient.ownMover(ctx);
                    ctx.log("look " + ctx.mc().player.getYRot() + ", body "
                            + (mover == null ? "none" : mover.yaw()) + ", camera "
                            + ctx.mc().options.getCameraType());
                })
                .screenshot("41_character_driver_own_view"));

        s.fetch(
                SERVER_YAW,
                "the body angle the server holds",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::yaw));
        s.fetch(
                SERVER_SPEED,
                "and how fast it thinks the driver is going",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::horizontalSpeed));
        s.fetch(
                SERVER_DELTA,
                "and what the ENTITY's deltaMovement is there",
                String.class,
                sc -> String.valueOf(sc.player(EsMpStage.DRIVER).getDeltaMovement()));

        s.client(EsMpStage.WATCHER, "the watcher sees a character, not a player model", b -> {
            b.timeoutMs(25_000)
                    .waitUntil(
                            "a tree for the driver reaches this client",
                            ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, MOUNT));

            // Geometry, not just structure: the server holds this same tree with the renderer on it and resolves no
            // mesh for it (ESAssets.forServer), so only a client can say there is something to draw.
            b.check(
                    "and it carries something that draws geometry",
                    ctx -> EsMpClient.hasSkinnedMesh(ctx, EsMpStage.DRIVER_NAME));

            b.check("the driver is walking", ctx -> {
                double speed = ctx.get(SERVER_SPEED);
                ctx.log("the server has the driver at " + speed + " b/s");
                return speed > 1.0;
            });

            // Kept on purpose: this line located "the remote client has a model but no animation" (the server held a
            // real deltaMovement and the watching client zero, so the loss was in transit, not in the graph). Every
            // hand-off in that chain reads as "standing still" when it breaks, so print them all.
            b.step(
                    "where the speed is, all the way along",
                    ctx -> ctx.log("server entity deltaMovement = " + ctx.get(SERVER_DELTA)
                            + "; here "
                            + EsMpClient.velocityChain(ctx, EsMpStage.DRIVER_NAME, CharacterExample.SPEED)));

            // The two checks that say the graph is running here, not merely that a model exists. A rig with no graph
            // draws happily in its bind pose and every other check here passes over that; the user spotted it in a
            // screenshot before any assertion did, which is why these two exist.
            b.check("the animation graph ran on this client", ctx -> {
                float speed = EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, CharacterExample.SPEED);
                ctx.log("the graph on this client reads Speed = " + speed);
                // the Event Graph writes this from the mover, so a real value means this client resolved the
                // blueprint, compiled it, ran it, and read its own SIMULATED mover
                return speed > 1f;
            });
            b.step("start watching the pose", ctx -> {
                double first = EsMpClient.poseFingerprint(ctx, EsMpStage.DRIVER_NAME);
                ctx.put(POSE_MIN, first);
                ctx.put(POSE_MAX, first);
                ctx.put(FRAME_BEFORE, ESFrameDriver.frame());
            });
            // Wait for frames, not milliseconds: settleMs(400) delivered eight rendered frames (about 90 ms of
            // animation), so the window depended on how fast this client happened to draw and the threshold below
            // meant something different on every machine.
            //
            // And take the spread over every poll, not the two ends. A walk is a cycle (0.71 s for this rig), so two
            // snapshots sixty frames apart land at whatever phase the frame rate produces, and near a whole number of
            // cycles the difference is small however well it plays (it failed at 0.442 against 1.0 that way). Some
            // pair of samples in the window is half a cycle apart.
            b.timeoutMs(30_000).waitUntil("sixty frames of it", ctx -> {
                double sample = EsMpClient.poseFingerprint(ctx, EsMpStage.DRIVER_NAME);
                if (!Double.isNaN(sample)) {
                    ctx.put(POSE_MIN, Math.min(ctx.<Double>get(POSE_MIN), sample));
                    ctx.put(POSE_MAX, Math.max(ctx.<Double>get(POSE_MAX), sample));
                }
                return ESFrameDriver.frame() - (int) ctx.get(FRAME_BEFORE) >= 60;
            });
            b.check("and the pose it is drawn in is moving like a walk", ctx -> {
                double before = ctx.get(POSE_MIN);
                double now = ctx.get(POSE_MAX);
                double moved = Math.abs(now - before);
                ctx.log("bone matrices spanned " + before + " .. " + now + " (moved " + moved + ")");
                // These are the skinning matrices the shader is handed.
                //
                // At a threshold of 1e-4 a remote body that had silently dropped to its in-air state passed: what a
                // person then reported as "the other client's animation does not play, it is a model drifting",
                // against five green scenarios (the cause was MoveStateBlocks registering by class-load; see its
                // bootstrap). A check that cannot tell a walk from a hover let it ship.
                //
                // The numbers that set 1.0 (idle 0.08, walk 4.3) were measured with the old two-ends comparison; the
                // spread scales both up (a walk reads about 16). Left at 1.0 because it still sits well below a walk
                // and the idle figure was never re-measured: raising it would be guessing.
                return !Double.isNaN(before) && !Double.isNaN(now) && moved > 1.0;
            });

            b.check("and this copy holds the server's body angle", ctx -> {
                MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                double server = ctx.get(SERVER_YAW);
                float apart = Mth.wrapDegrees((float) (server - mover.yaw()));
                ctx.log("server " + server + ", here " + mover.yaw() + ", " + apart + " apart");
                return Math.abs(apart) < 5f;
            });

            // Unreal Mover's two answers to "is it trying to move", as a watcher has them: Get Movement Intent is in
            // the replicated state, so this client has the driver's; Get Last Input Vector is the input, which is
            // never sent to a watcher, so it has none. The examples' locomotion reads the first for that reason.
            b.check("and it knows the driver is trying to move, from the state and not the input", ctx -> {
                MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                float intent = mover.movementIntent(new Vector3f()).length();
                float input = mover.requestedMove(new Vector3f()).length();
                ctx.log("movement intent " + intent + ", last input " + input);
                return intent > 0.5f && intent <= 1.0001f && input == 0f;
            });

            // The precondition for the screenshot below, and the only assertion here a renderer has to answer:
            // everything above is equally true of an entity nobody is looking at, so without it the picture could be
            // an empty field with every check green. Aimed last, not first: the driver has moved since this block
            // started.
            b.step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.step(
                    "say how far away they ended up",
                    ctx -> ctx.log(
                            "the driver is " + EsMpClient.distanceTo(ctx, EsMpStage.DRIVER_NAME) + " blocks away"));
            b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil(
                            "and this client has actually drawn it",
                            ctx -> EsMpClient.drawnRecently(ctx, EsMpStage.DRIVER_NAME, 1_000));
            b.screenshot("40_character_as_the_watcher_sees_it");
        });

        s.client(EsMpStage.DRIVER, "the driver stops", b -> b.step("release", EsMpClient::release));

        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));

        s.teardownAllClients("give the keyboard and the camera back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
