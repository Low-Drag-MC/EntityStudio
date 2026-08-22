package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.control.PossessionClient;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.level.GameType;

/**
 * <b>The round trip.</b> A key held here, an entity that moves here on the same tick, a server that
 * agrees, and an animation reading the number the mover computed rather than one recovered from a
 * position.
 *
 * <p>This is the only place the whole of client prediction exists at once. The GameTests cover every
 * decision each end makes alone — which requests the server applies, when it decides the client is
 * wrong, what a proxy reads — because a {@code GameTestServer} has no client. What none of them can
 * reach is the two ends actually agreeing, which is the entire claim.
 *
 * <p><b>On measuring agreement.</b> The obvious test — take the server's position, take the client's,
 * subtract — does not measure it. The two reads are a step apart, a step is a frame plus a settle,
 * and a subject travelling at four blocks a second has moved a quarter of a block in between. The
 * first version of this scenario did exactly that, got 0.86 of a block, and would have been read as
 * prediction diverging. What is measured here instead is the shape of the disagreement: that the
 * client is <i>ahead</i> rather than behind, that the lead is the same size thirty ticks later, that
 * the server has nothing queued, and that once the keys are let go and both ends come to rest — when
 * the moment a position is read stops mattering — they are in the same place.
 */
@LDLRegisterClient(name = "es_predict", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PredictionScenario implements UIScenario {

    private static final String SUBJECT_ID = "subject_id";
    private static final String START_Z = "start_z";
    private static final String SERVER_Z = "server_z";
    private static final String LEAD_EARLY = "lead_early";
    private static final String LEAD_LATE = "lead_late";
    private static final String WORST_OFFSET = "worst_offset";
    private static final String REST_GAP = "rest_gap";
    private static final String SERVER_X = "server_x";
    private static final String CLIENT_X = "client_x";
    private static final String CLIENT_Z = "client_z";
    private static final String DIR_X = "dir_x";
    private static final String DIR_Z = "dir_z";
    private static final String PER_TICK = "per_tick";
    private static final String LAG_A = "lag_a";
    private static final String LAG_B = "lag_b";
    private static final String WORST_PROXY = "worst_proxy";
    private static final String CLIENT_YAW = "client_yaw";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "control", "movement")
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

        // ---- a mover on this side at all, which is what the rest of it rests on ----

        s.group("the client has a mover of its own", g -> g
                .check("which it did not before — everything downstream was estimating", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    return subject != null && subject.esMovement() != null;
                })
                .check("and it is a proxy until somebody drives it", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    if (subject != null) {
                        ctx.log("role " + subject.movementRole());
                    }
                    return subject != null && subject.movementRole() == MovementRole.SIMULATED;
                }));

        // ---- take the controls ----

        EsUiTest.esCommand(s, "possess @e[type=entitystudio:studio_entity,limit=1,sort=nearest]");
        s.waitUntil("the client learns what it is driving", ctx -> PossessionClient.driving() != null)
                .check("and this copy is now the one deciding", ctx ->
                        PossessionClient.driving() instanceof StudioEntity subject
                                && subject.movementRole() == MovementRole.AUTONOMOUS);

        s.step("face north and note where it starts", ctx -> {
            ctx.mc().player.setYRot(0f);      // yaw 0 is +Z
            ctx.mc().player.setXRot(0f);
            // from behind, because the camera is the subject: in first person every screenshot in
            // this file was a photograph of an empty field, and the body being driven — the one
            // thing worth seeing — is the one thing that cannot be in shot
            ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
            ctx.put(START_Z, PossessionClient.driving().getZ());
            ctx.put(WORST_OFFSET, 0.0);
        }).ticks(2);

        // ---- the claim: it moves on this machine, on the tick the key went down ----

        s.step("hold W", ctx -> ctx.mc().player.input = new HeldForward()).ticks(2);

        s.group("it moved here, without waiting for the server", g -> g
                        .check("the client's own copy has already travelled", ctx -> {
                            var driving = PossessionClient.driving();
                            double moved = driving.getZ() - (Double) ctx.get(START_Z);
                            ctx.log("moved " + moved + " after two ticks");
                            // two ticks of accelerating from rest is about a fifth of a block; a
                            // round trip is four to six ticks, so anything at all here is the point
                            return moved > 0.05;
                        })
                        .check("and its velocity is the mover's, not a difference of positions", ctx -> {
                            var driving = (StudioEntity) PossessionClient.driving();
                            var view = driving.esMovement();
                            ctx.log("client mover speed " + view.horizontalSpeed());
                            return view.horizontalSpeed() > 0.5f;
                        })
                        .check("and that mover is a component on the prefab, where a graph finds it",
                                ctx -> {
                            var driving = PossessionClient.driving();
                            var body = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances
                                    .instance(driving,
                                            com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
                            var onTree = body == null ? null : body.root().getComponentInChildren(
                                    com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class);
                            // identity, and that is the whole assertion. An Animation Blueprint on
                            // this tree resolves its mover by walking the same tree
                            // (AnimationBlueprintComponent.bindGraphToTree), and that is now its ONLY
                            // route — there is no fallback to the entity and no estimate behind it.
                            // So if these two were ever different objects, the graph and the
                            // prediction would be about different movers, silently.
                            return onTree != null && onTree == com.lowdragmc.entitystudio.runtime
                                    .entity.ESEntityInstances.mover(driving);
                        })
                        .check("and the body being driven is on screen", ctx -> {
                            var handle = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances
                                    .handle(PossessionClient.driving());
                            if (handle == null || handle.lastDrawnNanos() == 0) {
                                return false;
                            }
                            long agoMs = (System.nanoTime() - handle.lastDrawnNanos()) / 1_000_000;
                            ctx.log("last drawn " + agoMs + " ms ago");
                            // the only assertion here the renderer computes rather than the
                            // simulation. Everything above is equally true of an entity nobody can
                            // see, which is what the first version of this file screenshotted
                            return agoMs < 100;
                        }))
                .screenshot("90_moving_before_the_server_replied");

        // ---- the lead is steady, and nothing is queueing up behind it ----

        s.ticks(10);
        measureLead(s, "early", LEAD_EARLY);
        // sampled every other tick rather than once at the end, because what it is looking for
        // decays: a correction is spent at 0.7 a tick, so one taken twenty ticks after the fact
        // reads as zero however badly the prediction was wrong
        s.repeat(15, g -> g.ticks(2).step("watch the drawn body catch up", ctx -> {
            var driving = (StudioEntity) PossessionClient.driving();
            var m = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.mover(driving);
            double outstanding = m == null ? 0.0 : m.visualOffset(1f).length();
            if (outstanding > (Double) ctx.get(WORST_OFFSET)) {
                ctx.put(WORST_OFFSET, outstanding);
            }
        }));
        measureLead(s, "late", LEAD_LATE);

        s.group("the client leads the server; it does not drift away from it", g -> g
                        .check("with nothing of the driver's queued up unsimulated", ctx -> {
                            int early = ctx.get(LEAD_EARLY + "_backlog");
                            int late = ctx.get(LEAD_LATE + "_backlog");
                            ctx.log("server backlog was " + early + " then " + late);
                            // one in hand is a message that arrived and has not been ticked yet.
                            // A standing queue is the server running the right moves at the wrong
                            // time, for ever — see ESPossession.MAX_CREDIT
                            return early <= 1 && late <= 1;
                        })
                        .check("ahead of the server, which is what predicting means", ctx -> {
                            double early = ctx.get(LEAD_EARLY);
                            return early > 0;
                        })
                        .check("and no further ahead than the two clocks account for", ctx -> {
                            var driving = (StudioEntity) PossessionClient.driving();
                            double perTick = driving.esMovement().horizontalSpeed() / 20.0;
                            double grewTicks =
                                    ((Double) ctx.get(LEAD_LATE) - (Double) ctx.get(LEAD_EARLY)) / perTick;
                            int clockTicks = ((Integer) ctx.get(LEAD_LATE + "_client_tick")
                                    - (Integer) ctx.get(LEAD_EARLY + "_client_tick"))
                                    - ((Integer) ctx.get(LEAD_LATE + "_server_tick")
                                    - (Integer) ctx.get(LEAD_EARLY + "_server_tick"));
                            ctx.log("lead grew " + grewTicks + " ticks while the client ticked "
                                    + clockTicks + " more times than the server");
                            // measured in ticks and against the clocks on purpose. A lead of a tick
                            // or two is a network; a lead that grows without the client having run
                            // more ticks than the server is a queue that never drains, which is what
                            // this is here to catch. One tick of slack for the two samples not being
                            // simultaneous
                            return Math.abs(grewTicks - clockTicks) <= 1.0;
                        })
                        .check("and the body was never dragged back to a place it had left", ctx -> {
                            double worst = ctx.get(WORST_OFFSET);
                            ctx.log("worst catch-up outstanding " + worst);
                            return worst < 0.2;
                        }))
                // Logged, not asserted, and kept because it is a trap worth leaving marked. Taking a
                // screenshot stalls this client for long enough that the messages it owes pile up,
                // and the reading either side of one is 0 and then 4. An earlier version of this
                // scenario asserted on a live reading taken after a screenshot and reported the
                // server as permanently four moves behind — a real fault, in the harness, described
                // as a fault in the thing under test. Anything rate-sensitive gets sampled at a
                // moment the scenario chose.
                .server("the queue after the checks", sc ->
                        sc.log("live backlog " + ESPossession.backlogOf(sc.player())
                                + " at server tick " + sc.player().tickCount))
                .screenshot("91_leading")
                .server("the queue after a screenshot", sc ->
                        sc.log("live backlog " + ESPossession.backlogOf(sc.player())
                                + " at server tick " + sc.player().tickCount));

        // ---- and it faces where it is being sent ----
        //
        // Strafing rather than turning the camera, because the camera is the subject: swinging the
        // view swings the shot with it and the body looks identical in both. Holding A with the view
        // still asks for a direction 90° off where the camera is pointed, so a body that turned is
        // side-on in the picture and a body that did not is still facing away.

        s.step("hold A instead, and leave the view where it is", ctx ->
                ctx.mc().player.input = new HeldLeft()).ticks(12);

        s.group("the body comes round to face the way it is being driven", g -> g
                        .check("this client turned it", ctx -> {
                            var driving = PossessionClient.driving();
                            ctx.put(CLIENT_YAW, (double) driving.getYRot());
                            ctx.log("client yaw " + driving.getYRot());
                            // yaw 0 looks +Z and the left of that is +X, which is −90
                            return Math.abs(MovementUtils.wrapDegrees(driving.getYRot() + 90f)) < 5f;
                        })
                        .checkServer("the server turned it the same way, on its own", sc -> {
                            sc.log("server yaw " + subject(sc).getYRot());
                            return Math.abs(MovementUtils.wrapDegrees(subject(sc).getYRot() + 90f)) < 5f;
                        })
                        .checkServer("and the two agree, which is the facing being predicted", sc -> {
                            float apart = MovementUtils.wrapDegrees(
                                    subject(sc).getYRot() - (float) (double) (Double) sc.get(CLIENT_YAW));
                            sc.log("the two ends are " + apart + " degrees apart");
                            // the facing is state now, so it is predicted here, simulated there and
                            // reconciled like the position. A number near 90 would mean the server
                            // never turned it and vanilla's replicated rotation was doing the work
                            return Math.abs(apart) < 5f;
                        }))
                .screenshot("92_facing_where_it_is_driven");

        // ---- let go, and let the difference between them stop being about when it was read ----

        s.step("let go of A", ctx -> ctx.mc().player.input = new KeyboardInput(ctx.mc().options))
                .ticks(40)
                .server("where the server left it", sc -> sc.put(SERVER_Z, subject(sc).getZ()))
                .step("and where this client left it", ctx -> {
                    double gap = Math.abs(PossessionClient.driving().getZ()
                            - (Double) ctx.get(SERVER_Z));
                    ctx.put(REST_GAP, gap);
                    ctx.log("at rest, " + gap + " apart");
                });

        s.group("and once both are standing still they are in the same place", g -> g
                        .checkServer("the server has stopped it", sc -> {
                            var mover = subject(sc).movement();
                            sc.log("server speed " + mover.horizontalSpeed());
                            return mover.horizontalSpeed() < 0.05f;
                        })
                        .check("this client has too", ctx -> {
                            var driving = (StudioEntity) PossessionClient.driving();
                            ctx.log("client speed " + driving.esMovement().horizontalSpeed());
                            return driving.esMovement().horizontalSpeed() < 0.05f;
                        })
                        .check("in the same place, with no motion left to explain a difference", ctx ->
                                (Double) ctx.get(REST_GAP) < 0.1))
                .screenshot("93_stopped_together");

        // ---- give them back ----

        EsUiTest.esCommand(s, "release");
        s.waitUntil("the client hands the camera back", ctx -> PossessionClient.driving() == null)
                .check("and the copy goes back to being a proxy", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    return subject != null && subject.movementRole() == MovementRole.SIMULATED;
                });

        s.server("look at it from outside", sc -> {
            StudioEntity subject = subject(sc);
            sc.player().connection.teleport(subject.getX() + 4, subject.getY() + 1.5,
                    subject.getZ(), 90f, 10f);
        }).settleMs(600).screenshot("94_released");

        // ---- how far behind a copy nobody is driving runs ----
        //
        // The number that decides what a second player sees, and the one thing about this system
        // that is entirely vanilla: a proxy is not simulated here, it is interpolated toward a
        // position that was sent every updateInterval ticks and is applied over three more. Measured
        // rather than reasoned about, because "it feels laggy" and "it is 250ms behind" are not the
        // same claim and only one of them can be acted on.
        //
        // Sampled in both orders and averaged. A single reading cannot be right: the server step and
        // the client step next to it are a frame and a settle apart, and the subject covers ground in
        // between, so reading the server first understates the lag by exactly as much as reading the
        // client first overstates it. Averaging the two cancels the term.

        EsUiTest.esCommand(s, "walk 4");
        s.ticks(10).step("start watching what the drawn body owes", ctx -> ctx.put(WORST_PROXY, 0.0));
        // every other tick, for the same reason as the driver's: what this is looking for is spent
        // at 0.7 a tick, so a single reading at the end is a reading of nothing
        s.repeat(8, g -> g.ticks(2).step("watch the proxy catch up", ctx -> {
            var proxy = EsUiTest.studioEntity(ctx);
            var pm = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.mover(proxy);
            double outstanding = pm == null ? 0.0 : pm.visualOffset(1f).length();
            if (outstanding > (Double) ctx.get(WORST_PROXY)) {
                ctx.put(WORST_PROXY, outstanding);
            }
        }));

        s.server("the server's own position (proxy lag, first order)", sc -> {
            StudioEntity subject = subject(sc);
            var v = subject.getDeltaMovement();
            double len = Math.sqrt(v.x * v.x + v.z * v.z);
            sc.put(DIR_X, len < 1e-6 ? 0.0 : v.x / len);
            sc.put(DIR_Z, len < 1e-6 ? 1.0 : v.z / len);
            sc.put(SERVER_X, subject.getX());
            sc.put(SERVER_Z, subject.getZ());
            sc.put(PER_TICK, (double) subject.movement().horizontalSpeed() / 20.0);
        }).step("this client's, read after it", ctx -> {
            var proxy = EsUiTest.studioEntity(ctx);
            ctx.put(LAG_A, ((Double) ctx.get(SERVER_X) - proxy.getX()) * (Double) ctx.get(DIR_X)
                    + ((Double) ctx.get(SERVER_Z) - proxy.getZ()) * (Double) ctx.get(DIR_Z));
        });

        s.step("this client's position (proxy lag, other order)", ctx -> {
            var proxy = EsUiTest.studioEntity(ctx);
            ctx.put(CLIENT_X, proxy.getX());
            ctx.put(CLIENT_Z, proxy.getZ());
        }).server("the server's, read after it", sc -> {
            StudioEntity subject = subject(sc);
            sc.put(LAG_B, (subject.getX() - (Double) sc.get(CLIENT_X)) * (Double) sc.get(DIR_X)
                    + (subject.getZ() - (Double) sc.get(CLIENT_Z)) * (Double) sc.get(DIR_Z));
        });

        s.check("a proxy tracks the server within a tick, not a smoothing window behind it", ctx -> {
            double blocks = ((Double) ctx.get(LAG_A) + (Double) ctx.get(LAG_B)) / 2.0;
            double ticks = blocks / (Double) ctx.get(PER_TICK);
            ctx.log(String.format("proxy is %.3f blocks / %.2f ticks / %.0f ms behind the server",
                    blocks, ticks, ticks * 50.0));
            // This measured 3.00 ticks when interpolation was the only thing moving a proxy, and
            // that is the number this bound exists to keep from coming back: a position lands every
            // updateInterval(2) ticks and lerpTo(..., 3) spreads it over three more, so a body that
            // is only ever pulled toward where it was told it was can only sit behind. Carrying the
            // replicated velocity forward leaves the transport delay and nothing else.
            //
            // Either side of the server, which is what a guess looks like. This asserted "behind"
            // to begin with and read −0.50 on a full-suite run: a proxy carrying a velocity forward
            // between two-tick updates is ahead of the last position it was given for most of the
            // cycle and behind it for the rest, so the sign is a function of when the sample lands.
            // The size is the claim; the sign was an assumption left over from interpolating.
            //
            // This one guards the taking; the check below guards the carrying. Neither is redundant
            // and neither is sufficient: with the drift removed this still reads 1.00 tick, because
            // the position is still taken outright — it is the next check that notices the body is
            // now arriving there in jumps.
            return Math.abs(ticks) < 1.6;
        });

        s.check("and it got there without the drawn body being yanked about", ctx -> {
            double worst = ctx.get(WORST_PROXY);
            ctx.log("worst proxy catch-up outstanding " + worst);
            // The half of the change that could have gone wrong. Easing toward the server's position
            // was replaced by taking it outright, so what used to be spread over three ticks is now
            // a step — and the claim is that the step is small, because the drift already covered
            // the ground and only the transport delay is left to take back. A number near a tick of
            // travel (0.216) is that; a number near the old smoothing window is a body popping.
            return worst < 0.3;
        });
        EsUiTest.esCommand(s, "walk 0");

        s.teardown("restore the keyboard and the camera", ctx -> {
            var player = ctx.mc().player;
            if (player != null && !(player.input instanceof KeyboardInput)) {
                player.input = new KeyboardInput(ctx.mc().options);
            }
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
        });
        s.teardownServer("hand back the controls and clear the field", sc -> {
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es release");
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
        });
    }

    /**
     * How far ahead of the server this client's copy is, read the same way both times.
     *
     * <p>Both samples carry the same error — the travel between the server step and the client step
     * that follows it — so it cancels when they are compared, which is the only comparison made of
     * them. Neither number means anything on its own and neither is asserted on directly.
     */
    /**
     * One sample of how far ahead of the server this client's copy is, with the two clocks that
     * reading has to be interpreted against.
     *
     * <p>Both samples carry the same error — the travel between the server step and the client step
     * that follows it — so it cancels when they are compared, which is the only comparison made of
     * them. Neither number means anything on its own and neither is asserted on directly.
     *
     * <p>The tick counts are taken because the two clocks in this harness are not the same clock. A
     * client that ran one more tick than the server really is one tick further along, and that is not
     * a fault in anything: it is the difference between a lead that is bounded and a lead that grows,
     * and only the tick counts can tell them apart.
     */
    private static void measureLead(ScenarioBuilder s, String label, String key) {
        s.server("where the server has it (" + label + ")", sc -> {
            sc.put(SERVER_Z, subject(sc).getZ());
            sc.put(key + "_server_tick", sc.player().tickCount);
            sc.put(key + "_backlog", ESPossession.backlogOf(sc.player()));
            sc.log(label + " server tick " + sc.player().tickCount
                    + ", backlog " + ESPossession.backlogOf(sc.player()));
        }).step("and where this client has it (" + label + ")", ctx -> {
            double lead = PossessionClient.driving().getZ() - (Double) ctx.get(SERVER_Z);
            ctx.put(key, lead);
            ctx.put(key + "_client_tick", ctx.mc().player.tickCount);
            ctx.log(label + " lead " + lead + ", client tick " + ctx.mc().player.tickCount);
        });
    }

    /** A, and nothing else — a direction 90° off where the view is pointed. */
    private static final class HeldLeft extends Input {
        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = false;
            down = false;
            left = true;
            right = false;
            forwardImpulse = 0f;
            leftImpulse = 1f;
            jumping = false;
            shiftKeyDown = false;
        }
    }

    /** W, and nothing else. {@code tick} is where vanilla samples the keyboard. */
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

    private static StudioEntity subject(ServerContext sc) {
        int id = sc.get(SUBJECT_ID);
        if (sc.level().getEntity(id) instanceof StudioEntity studio) {
            return studio;
        }
        throw new IllegalStateException("the subject is gone");
    }
}
