package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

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
 * neither does {@code ESMountRenderer} — so nothing calls {@code noteDrawn()} for a first-person
 * driver's own tree, and {@code ESFrameDriver} leaves its pose alone (the default
 * {@code FrameVisibility.WHEN_DRAWN}). Two views of one instant is the point: what the person
 * pressing the key sees, and what everyone else sees.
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
    private static final String SERVER_DELTA = "es.mp.character.server_delta";
    private static final String FRAME_BEFORE = "frame_before";
    private static final String POSE_MIN = "es.mp.character.pose_min";
    private static final String POSE_MAX = "es.mp.character.pose_max";

    /** What to say when the library has not been seeded, so nobody has to go and find out. */
    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with "
                    + "`gradlew runClient -PldTest=es_character`, then re-run runMpTest (syncMpAssets "
                    + "copies runs/client/ldlib2 into every multi-process run directory).";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "render", "character", "needs-library")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // The precondition, asked of every process before anything else, because "the watcher sees
        // nothing" has three completely different causes and this rules one of them out by name.
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));

        s.server(
                "stand the driver, and the watcher at the far end of the walk",
                sc -> EsMpStage.stand(sc, 2, WATCHER_AHEAD, 180f));
        s.serverSettle(20);

        // `replace` = CONTROL | HIDE_HOST_RENDER. Without the second bit vanilla goes on drawing its
        // own player model, so the character comes out wearing a Steve inside it — visible in the
        // first version of this scenario's screenshot as a green torso and a bare arm poking out of
        // the coat, and invisible to every assertion, because both models are in the right place.
        s.server("mount the character on the driver", sc -> EsMpStage.mount(sc, MOUNT, CHARACTER, "replace"));
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver wears it and walks", b -> b.step(
                        "get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(WALK_MS)
                .step("hold W", EsMpClient::holdForward)
                // Taken here rather than after the watcher's block: the driver keeps walking through
                // that block, and a shot at the far end of it is of a character several seconds
                // further down the field. The two views are still seconds apart and say so.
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

            // Geometry, not just structure. The server holds this same tree with the renderer on it
            // and resolves no mesh for it at all (ESAssets.forServer), so "the component is there"
            // and "there is something to draw" are different claims and only a client can make the
            // second one.
            b.check(
                    "and it carries something that draws geometry",
                    ctx -> EsMpClient.hasSkinnedMesh(ctx, EsMpStage.DRIVER_NAME));

            b.check("the driver is walking", ctx -> {
                double speed = ctx.get(SERVER_SPEED);
                ctx.log("the server has the driver at " + speed + " b/s");
                return speed > 1.0;
            });

            // ⚠️ Kept, not cleaned up after it did its job. This one line is what turned "the remote
            // client has a model but no animation" into a located bug in about a minute: the server
            // holds a real deltaMovement and the watching client holds zero, so the loss is in
            // transit and not in the graph. Every hand-off in that chain reads as "standing still"
            // when it breaks, so a log that prints only the last one leaves you guessing.
            b.step(
                    "where the speed is, all the way along",
                    ctx -> ctx.log("server entity deltaMovement = " + ctx.get(SERVER_DELTA)
                            + "; here "
                            + EsMpClient.velocityChain(ctx, EsMpStage.DRIVER_NAME, CharacterExample.SPEED)));

            // ⚠️ The two checks that say the graph is RUNNING here, as opposed to a model merely
            // EXISTING here. A rig with no graph draws quite happily in its bind pose, and every
            // other check in this file passes over that: the tree is built, the renderer is present,
            // the mover agrees. The user spotted it in this scenario's first screenshot before any
            // assertion did — which is the reason these two exist.
            b.check("the animation graph ran on this client", ctx -> {
                float speed = EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, CharacterExample.SPEED);
                ctx.log("the graph on this client reads Speed = " + speed);
                // the Event Graph writes this from the mover, so a real value means this client
                // resolved the blueprint, compiled it, ran it, and read its own SIMULATED mover
                return speed > 1f;
            });
            b.step("start watching the pose", ctx -> {
                double first = EsMpClient.poseFingerprint(ctx, EsMpStage.DRIVER_NAME);
                ctx.put(POSE_MIN, first);
                ctx.put(POSE_MAX, first);
                ctx.put(FRAME_BEFORE, com.lowdragmc.entitystudio.client.runtime.ESFrameDriver.frame());
            });
            // ⚠️ Wait for FRAMES, not milliseconds. `settleMs(400)` delivered eight rendered frames
            // — about 90 ms of animation — so the window depended on how fast this client happened
            // to be drawing, and the threshold below would have meant something different on every
            // machine.
            //
            // ⚠️⚠️ And sample on EVERY poll rather than comparing the two ends, which is what this
            // used to do. A walk is a CYCLE — 0.71 s for this rig — so two snapshots sixty frames
            // apart land at whatever relative phase the frame rate happens to produce, and when that
            // is near a whole number of cycles the difference is small however well the animation is
            // playing. It failed at 0.442 against a threshold of 1.0 for exactly that reason, on a
            // client drawing slowly enough for sixty frames to span several cycles. The spread over
            // the window cannot be fooled that way: some pair of samples in it is half a cycle apart.
            b.timeoutMs(30_000).waitUntil("sixty frames of it", ctx -> {
                double sample = EsMpClient.poseFingerprint(ctx, EsMpStage.DRIVER_NAME);
                if (!Double.isNaN(sample)) {
                    ctx.put(POSE_MIN, Math.min(ctx.<Double>get(POSE_MIN), sample));
                    ctx.put(POSE_MAX, Math.max(ctx.<Double>get(POSE_MAX), sample));
                }
                return com.lowdragmc.entitystudio.client.runtime.ESFrameDriver.frame() - (int) ctx.get(FRAME_BEFORE)
                        >= 60;
            });
            b.check("and the pose it is drawn in is moving like a walk", ctx -> {
                double before = ctx.get(POSE_MIN);
                double now = ctx.get(POSE_MAX);
                double moved = Math.abs(now - before);
                ctx.log("bone matrices spanned " + before + " .. " + now + " (moved " + moved + ")");
                // These are the skinning matrices the shader is handed.
                //
                // ⚠️⚠️ The threshold used to be 1e-4, and this comment used to admit it was weak and
                // shrug. A remote body that had silently dropped to its IN-AIR state passed for as
                // long as that was true — which is exactly what a person then reported seeing, "the
                // other client's animation does not play, it is a model drifting", against five
                // green scenarios. The cause was MoveStateBlocks registering by class-load; see its
                // bootstrap. A check that cannot distinguish a walk from a hover was what let it
                // ship.
                //
                // ⚠️ The numbers that set 1.0 (idle 0.08, walk 4.3) were measured with the OLD
                // comparison, which took the two ends of the window. This spans it instead, so both
                // sides scale up: a walk now reads about 16. The threshold is left where it is
                // because it still sits well below a walk and the idle figure was never re-measured
                // — raising it would be guessing at a number nothing has produced.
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

            // ⭐ Unreal Mover's two answers to "is it trying to move", as a watcher has them: Get Movement Intent is in
            // the replicated state, so this client has the driver's; Get Last Input Vector is the input, which is
            // never sent to a watcher, so it has none. The examples' locomotion reads the first for that reason.
            b.check("and it knows the driver is trying to move, from the state and not the input", ctx -> {
                MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                float intent = mover.movementIntent(new org.joml.Vector3f()).length();
                float input = mover.requestedMove(new org.joml.Vector3f()).length();
                ctx.log("movement intent " + intent + ", last input " + input);
                return intent > 0.5f && intent <= 1.0001f && input == 0f;
            });

            // ⚠️ The precondition for the screenshot below, and the only assertion in this file that
            // a renderer has to answer. Everything above is equally true of an entity nobody is
            // looking at, so without this the picture could be an empty field and every check green.
            // Aimed LAST, not first. Where the driver was when this block started is not where they
            // are when the shutter opens.
            b.step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.step(
                    "say how far away they ended up",
                    ctx -> ctx.log(
                            "the driver is " + EsMpClient.distanceTo(ctx, EsMpStage.DRIVER_NAME) + " blocks away"));
            b.timeoutMs(10_000)
                    .waitUntil(
                            "and this client has actually drawn it",
                            ctx -> EsMpClient.drawnRecently(ctx, EsMpStage.DRIVER_NAME, 1_000));
            b.settleMs(300).screenshot("40_character_as_the_watcher_sees_it");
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
