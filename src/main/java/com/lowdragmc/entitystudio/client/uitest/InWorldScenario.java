package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;


/**
 * The in-world vertical slice (design doc 16 §7): a real entity, in a real world, animated.
 *
 * <p>This is the scenario that exists to expose what the editor preview cannot — the server holding
 * no assets, the tick/frame split, entity transform semantics, and the animator's own lifecycle.
 * Everything is driven through the real command path, so nothing here is reachable only from a test.
 *
 * <p>It also covers replication: the entity <i>is</i> a prefab reference, and the blueprint override
 * arrives as opt-in component state — neither of which the server resolves.
 */
@LDLRegisterClient(name = "es_world", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class InWorldScenario implements UIScenario {

    /** Live tree count taken before the despawn, so the check can be a decrease and not a total. */
    private static final String TREES_BEFORE = "es.trees_before";
    /** The speed the wait above actually saw, so the check reports it rather than re-sampling. */
    private static final String STOPPED_SPEED = "es.world_stopped_speed";
    private static final String SUBJECT_ID = "es.subject_id";

    private static final String IDLE_POSE = "idle_pose";
    private static final String START_Z = "start_z";
    private static final String PEAK_SPEED = "peak_speed";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the locomotion blueprint", ctx ->
                        ctx.log("blueprint " + ctx.put(EsFixtures.LOCOMOTION_ABP,
                                EsFixtures.createWalkRunBlueprint())))
                .settleMs(1200).step("author the subject prefab", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.SUBJECT_PREFAB,
                                EsFixtures.createSubjectPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ⚠️ Before spawning: every step below reads "the" subject, and a subject somebody else left
        // behind answers to that name just as readily. See EsUiTest.clearSubjects.
        EsUiTest.clearSubjects(s);

        // Spectator, hovering: a survival or creative player teleported into the air just falls back
        // to the ground, taking the camera with it — and the subject has to stay in frame.
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 0f, 0f);
                });

        // Spawn and freeze in ONE step: the server applies them in order within a tick, and any gap
        // at all lets the subject fall out of frame before it can be held.
        s.server("spawn the subject and hold it in the air", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
            String blueprint = sc.get(EsFixtures.LOCOMOTION_ABP);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source,
                    "es spawn " + prefab + " \"" + blueprint + "\"");
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        frameSubject(s);

        s.group("the entity is a prefab reference and nothing more", g -> g
                .check("it carries a prefab reference, not assets", ctx -> {
                    StudioEntity entity = EsUiTest.studioEntity(ctx);
                    ctx.log("prefab=" + (entity == null ? null : entity.prefabRef())
                            + " blueprint override=" + (entity == null ? null : entity.blueprintOverride()));
                    return entity != null && entity.prefabRef() != null;
                })
                .check("and the blueprint override replicated as component state", ctx -> {
                    StudioEntity entity = EsUiTest.studioEntity(ctx);
                    return entity != null && !entity.blueprintOverride().isEmpty();
                }))
                .screenshot("50_world_idle");

        s.group("the client instantiated it and is animating it", g -> g
                .waitUntil("the prefab instance exists", ctx -> EsUiTest.studioHandle(ctx) != null)
                // doc 17 D4: the pose comes from a component, and it is the SAME component the
                // editor drives — there is no second, entity-only animator
                .check("the tree has a pose source", ctx -> {
                    var handle = EsUiTest.studioHandle(ctx);
                    ctx.log("bindings cached = " + SharedBindings.size());
                    return handle != null && handle.root().findPoseSource() != null;
                })
                .check("resolving the blueprint produced a binding", ctx -> SharedBindings.size() > 0)
                .settleMs(400).step("fingerprint the pose", ctx -> ctx.put(IDLE_POSE, spinePose(ctx)))
                .check("the animation is advancing in world", ctx -> {
                    float now = spinePose(ctx);
                    ctx.log("pose sample " + ctx.<Float>get(IDLE_POSE) + " -> " + now);
                    return Math.abs(now - ctx.<Float>get(IDLE_POSE)) > 1e-5f;
                }));

        // Walking: the command sets a walk_forward component, the server moves the entity, and the client's
        // own mover reports the speed that produces — which the Event Graph reads through
        // Get Owning Movement → Get Ground Speed and writes into the variable the blend space uses.
        s.group("an authored walk speed moves it, and the graph reads the speed back", g -> {
            g.step("record where it started", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                ctx.put(START_Z, entity == null ? Double.NaN : entity.getZ());
                ctx.put(PEAK_SPEED, 0f);
            });
            EsUiTest.esCommand(g, "walk 4");
            // Verify the COMMAND landed before measuring what it should have caused. Without this
            // the failure reads as "the animation did not follow the speed", which points at the
            // wrong half of the system entirely.
            // Verify the COMMAND landed before measuring what it should have caused. Without this
            // the failure reads as "the animation did not follow the speed", which points at the
            // wrong half of the system entirely.
            //
            // Checked on the SERVER, on the component the command writes: the walk speed is not
            // replicated, so a client-side probe measures the motion it produced rather than the
            // request — which is the very thing the checks below are for, and which needs time to
            // become true.
            g.settleMs(400).server("the walk command reached the component", sc -> {
                for (var entity : sc.level().getEntities().getAll()) {
                    if (!(entity instanceof StudioEntity)) {
                        continue;
                    }
                    var walker = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(
                            entity, com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.class);
                    sc.log("server walk speed = " + (walker == null ? "no component" : walker.speed()));
                    if (walker == null || walker.speed() < 3.9f) {
                        throw new IllegalStateException("the walk command did not reach the "
                                + "walk_forward component: " + (walker == null ? "no component"
                                : "speed " + walker.speed()));
                    }
                    return;
                }
                throw new IllegalStateException("no studio_entity on the server to walk");
            });
            // Sample across a window rather than at one instant: the moment the subject settles
            // shifts between runs, so a single probe is a coin flip.
            //
            // ⚠️ Waited for, not settled for. This was `repeat(5, settleMs(400))`, which reads as two
            // seconds and is not one: under a full sweep `settleMs` delivers a fraction of what it
            // says — two thousand milliseconds measured as about five hundred of actual ticks — so
            // the distance asserted below was a measurement of how busy the machine was. It went red
            // only in full runs, which is the same shape as the distance assertion that went red
            // three times before it became a wait.
            g.timeoutMs(30_000).waitUntil("it walks a block, sampling the graph on the way", ctx -> {
                ctx.put(PEAK_SPEED, Math.max(ctx.<Float>get(PEAK_SPEED),
                        Math.max(0f, graphSpeed(ctx))));
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                double travelled = entity == null ? 0
                        : Math.abs(entity.getZ() - ctx.<Double>get(START_Z));
                return travelled > 1.0;
            });
            g.check("the authored walk speed moved the entity", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                double travelled = entity == null ? 0 : Math.abs(entity.getZ() - ctx.<Double>get(START_Z));
                ctx.log("peak graph Speed = " + ctx.<Float>get(PEAK_SPEED) + ", travelled = " + travelled);
                return travelled > 1.0;
            }).check("and the graph read a matching Speed back", ctx -> ctx.<Float>get(PEAK_SPEED) > 1.0f)
                    .check("which was never replicated — nothing sent a Speed", ctx -> {
                        // the only channel that could have carried one is the blueprint component's
                        // own state, and nothing writes a Speed into it
                        var blueprint = EsUiTest.studioBlueprint(ctx);
                        var context = blueprint == null ? null : blueprint.animContext();
                        return context != null
                                && context.getFloat(EsFixtures.SPEED_VAR, -1f) == -1f;
                    })
                    .screenshot("51_world_walking")
                    // and it is THIS client's mover the graph read, not a number that happens to be
                    // about right. The one assertion that tells "the wiring works" apart from "a
                    // plausible value arrived from somewhere".
                    .check("the graph is reading the subject's own mover", ctx -> {
                        StudioEntity entity = EsUiTest.studioEntity(ctx);
                        var mover = entity == null ? null : entity.esMovement();
                        if (mover == null) {
                            return false;
                        }
                        ctx.log("mover speed = " + mover.horizontalSpeed()
                                + ", graph Speed = " + graphSpeed(ctx));
                        return Math.abs(graphSpeed(ctx) - mover.horizontalSpeed()) < 1e-3f;
                    });
        });

        frameSubject(s);
        s.group("clearing the slot brings it back down", g -> {
            EsUiTest.esCommand(g, "walk 0");
            // A wait, not a sleep: the intent stops but the body does not, so the speed comes down
            // over however many ticks the mode's friction takes. That is the mover's business, and
            // pinning a tick count here would make this scenario fail the day a friction changes for
            // a good reason.
            // Waiting for a NUMBER, not for the absence of one. {@link #graphSpeed} returns -1 when
            // the graph is not resolved — off camera for a frame, mid re-bind — and -1 satisfies
            // "< 0.5", so this wait used to pass the instant the subject stopped being drawn and the
            // assertion below then measured a body that had had one tick to brake. It passed alone
            // and failed in the suite, which is exactly the shape of a wait that is not waiting.
            // ⚠️⚠️ The wait KEEPS the sample that satisfied it, and the check reports that number
            // rather than taking a fresh one. Asking the same question twice is what made this
            // flake: between the wait succeeding and the check running, the subject can stop being
            // drawn for a frame, {@link #graphSpeed} answers -1, and `stopped` goes false again —
            // the very hazard the comment above describes, one step further down. It only showed up
            // with four clients sharing a machine, where a frame is easier to miss.
            g.timeoutMs(10_000).waitUntil("the speed to come back down", ctx -> {
                        if (!stopped(ctx)) {
                            return false;
                        }
                        ctx.put(STOPPED_SPEED, graphSpeed(ctx));
                        return true;
                    })
                    .check("clearing the authored slot brought the graph's speed down", ctx -> {
                        float seen = ctx.get(STOPPED_SPEED);
                        ctx.log("speed after stop = " + seen);
                        return seen >= 0f && seen < 0.5f;
                    })
                    .screenshot("52_world_stopped");
        });

        // Lifecycle: the half a change-driven channel cannot demonstrate. Everything above asserted
        // that a change reaches the client. This asserts that a client which was not there when the
        // change happened is told anyway — which is a different code path (PlayerEvent.StartTracking
        // -> a full snapshot) and had no test at all.
        s.group("a client that left and came back is told everything again", g -> {
            g.check("the value under test is one only the wire can deliver", ctx -> {
                        // the subject prefab authors NO blueprint reference — /es spawn puts one on
                        // the component — so an empty one here would mean a tree built from the
                        // prefab and never told anything
                        StudioEntity entity = EsUiTest.studioEntity(ctx);
                        ctx.put(SUBJECT_ID, entity == null ? -1 : entity.getId());
                        return entity != null && !entity.blueprintOverride().isEmpty();
                    });

            // Pin the chunk first. Without it, walking far enough to stop being tracked is also
            // far enough for the chunk to unload — and then the entity comes back from DISK with a
            // new id, so the state would have arrived through save/load and this group would be
            // asserting the wrong path while looking exactly the same. Seen: it passed alone and
            // failed in the suite, because how long the chunk survives depends on the run.
            g.server("pin the chunk so the entity cannot be unloaded", sc -> {
                for (var entity : sc.level().getEntities().getAll()) {
                    if (entity instanceof StudioEntity studio) {
                        sc.server().getCommands().performPrefixedCommand(
                                sc.player().createCommandSourceStack().withPermission(4)
                                        .withSuppressedOutput(),
                                "forceload add " + (int) studio.getX() + " " + (int) studio.getZ());
                        return;
                    }
                }
            });

            // studio_entity is registered with clientTrackingRange(12). Far enough that the server
            // stops tracking and the client drops the entity entirely.
            g.server("walk out of tracking range", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ() + 400, 0f, 0f);
            }).timeoutMs(20_000)
                    .waitUntil("the client drops it", ctx -> EsUiTest.studioEntity(ctx) == null);

            g.server("walk back", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ() - 400, 0f, 0f);
            }).timeoutMs(20_000)
                    .waitUntil("the client picks it up again", ctx -> EsUiTest.studioEntity(ctx) != null)
                    .timeoutMs(10_000)
                    // NOTHING changed while the player was away, so a channel that only sends
                    // differences has nothing to send. The only way this can be here is the snapshot
                    // sent when tracking started again — PlayerEvent.StartTracking.
                    .waitUntil("and it is told again what was decided before it left", ctx -> {
                        StudioEntity entity = EsUiTest.studioEntity(ctx);
                        return entity != null && !entity.blueprintOverride().isEmpty();
                    })
                    .check("on the same entity, so this is a re-track and not a respawn", ctx -> {
                        StudioEntity entity = EsUiTest.studioEntity(ctx);
                        ctx.log("entity id " + ctx.<Integer>get(SUBJECT_ID) + " -> "
                                + (entity == null ? null : entity.getId()) + ", blueprint = "
                                + (entity == null ? null : entity.blueprintOverride()));
                        return entity != null && entity.getId() == ctx.<Integer>get(SUBJECT_ID);
                    })
                    // framed again first: a graph resolves on the render frame (doc 16 §3.2), and
                    // the teleport back left the camera pointing away from it. Without this the
                    // assertion below is about where the camera happens to be looking
                    .server("look at it again", sc -> {
                        for (var entity : sc.level().getEntities().getAll()) {
                            if (entity instanceof StudioEntity studio) {
                                sc.player().connection.teleport(studio.getX() + 6,
                                        studio.getY() + 1.5, studio.getZ(), 90f, 8f);
                                return;
                            }
                        }
                    })
                    .timeoutMs(10_000)
                    .waitUntil("and the graph it names is running again",
                            ctx -> EsUiTest.studioBlueprint(ctx) != null
                                    && EsUiTest.studioBlueprint(ctx).instance() != null)
                    .screenshot("53_world_retracked");
        });

        // Lifecycle: a prefab instance is per-entity client state and nothing else frees it.
        s.group("despawning frees the client state", g -> {
            g.step("count the live trees before clearing", ctx -> ctx.put(TREES_BEFORE,
                    com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime
                            .activeCount(ctx.mc().level)));
            EsUiTest.esCommand(g, "clear");
            g.waitUntil("the entity is gone", ctx -> EsUiTest.studioEntity(ctx) == null)
                    // Waited for, not checked. The trees are swept on the level tick, so they are
                    // freed one tick after the entity stops existing — asserting in the same breath
                    // as "the entity is gone" is asserting that the sweep already ran.
                    // Fewer than there were, not zero. The table holds a handle for every entity
                    // carrying anything — the subject's own prefab is one of those now, and so is
                    // anything else in the level that has a mount. Asserting the whole level is
                    // empty asserts something about the other entities, which is not what despawning
                    // one of them is supposed to prove. Waited for, because the sweep is on the
                    // level tick and so lands a tick after the entity stops existing.
                    .waitUntil("removing the entity frees its prefab instance", ctx -> {
                        int live = com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime
                                .activeCount(ctx.mc().level);
                        int before = ctx.<Integer>get(TREES_BEFORE);
                        ctx.log("prefab instances " + before + " -> " + live);
                        return live < before;
                    })
                    .check("but the shared binding stays cached", ctx -> SharedBindings.size() > 0);
        });

        // ⚠️⚠️⚠️ The other kind of studio entity, and the reason this block exists at all: the type
        // was registered, given its attributes and covered by seven world tests, and an author
        // still could not get one — `/es spawn` always built the other kind, and no renderer was
        // registered for this one. Both halves are invisible to a server test: one is a command
        // branch, the other a client registration whose failure mode is a crash the first time one
        // is drawn. This is the reading that says the way in exists (doc 33 §22).
        s.group("and one that is alive", g -> {
            g.server("spawn it", sc -> {
                var source = sc.player().createCommandSourceStack().withPermission(4)
                        .withSuppressedOutput();
                sc.server().getCommands().performPrefixedCommand(source,
                        "es spawn alive " + sc.get(EsFixtures.SUBJECT_PREFAB));
            });
            g.timeoutMs(20_000).waitUntil("the client hears about it", ctx -> living(ctx) != null);

            // ⚠️ The dispatcher is asked rather than the pixels. An unregistered renderer throws
            // inside the render loop, which a screenshot assertion reports as "the frame is wrong"
            // several steps later; this says which thing is missing.
            g.check("and the client has something to draw it with", ctx -> {
                var body = living(ctx);
                var renderer = body == null ? null
                        : ctx.mc().getEntityRenderDispatcher().getRenderer(body);
                ctx.log("renderer " + (renderer == null ? "NONE" : renderer.getClass().getSimpleName()));
                return renderer != null;
            });
            g.check("it came up with the health its type declares", ctx -> {
                var body = living(ctx);
                return body != null && Math.abs(body.getMaxHealth() - 20f) < 1e-3f;
            });

            // ⭐ The whole point of the type: hurt() means something on it, and the client is told.
            // Through Minecraft's own call, so what moves is the health bar rather than a number of
            // ours that happens to be called health.
            g.server("hit it", sc -> {
                for (var body : sc.level().getEntities(
                        com.lowdragmc.entitystudio.runtime.entity.ESEntities.STUDIO_LIVING.get(),
                        e -> true)) {
                    body.hurt(body.damageSources().generic(), 5f);
                }
            });
            g.timeoutMs(10_000).waitUntil("and the health bar moved, on the client", ctx -> {
                var body = living(ctx);
                ctx.log("health " + (body == null ? "?" : body.getHealth()));
                return body != null && body.getHealth() < 20f;
            });
        });

        s.teardownServer("release the pinned chunk", sc -> sc.server().getCommands()
                        .performPrefixedCommand(sc.player().createCommandSourceStack()
                                .withPermission(4).withSuppressedOutput(), "forceload remove all"))
                .teardownServer("clear anything left behind", sc -> sc.server().getCommands()
                        .performPrefixedCommand(sc.player().createCommandSourceStack()
                                .withPermission(4).withSuppressedOutput(), "es clear"))
                .teardownServer("put the player back in creative",
                        sc -> sc.player().setGameMode(GameType.CREATIVE));
    }

    /**
     * Puts the camera <b>beside</b> the subject rather than three-quarters on to it, because this
     * subject walks along its own facing and would leave a head-on frame in a second. Six blocks
     * out along +x, yaw 90 (which faces −x, back towards it), eye height, looking slightly down.
     *
     * <p>See {@link EsUiTest#frameSubject} for why every screenshot is preceded by one of these:
     * a prefab instance is only ticked while its entity is being <b>rendered</b>.
     */
    private static void frameSubject(ScenarioBuilder s) {
        EsUiTest.frameSubject(s, 6, 1.5, 0, 90f, 8f);
    }

    /** The living studio entity the client knows about, or null while it has not arrived. */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity living(
            TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity found) {
                return found;
            }
        }
        return null;
    }

    /**
     * The {@code Speed} the subject's graph is running on.
     *
     * <p>Read out of the graph's own parameter block rather than out of a context beside it, because
     * there is no longer anything beside it: the Event Graph writes this variable itself, from
     * {@code Get Ground Speed} on the mover {@code Get Owning Movement} resolves. So this is the
     * number the blend space is actually using — the strongest place to read it and the only one
     * that cannot agree with the graph while the graph disagrees with the world.
     */
    private static float graphSpeed(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return -1f;
        }
        int slot = instance.paramIndex(EsFixtures.SPEED_VAR);
        return slot < 0 ? -1f : instance.getParam(slot);
    }

    /**
     * The graph is running <b>and</b> says the subject has stopped.
     *
     * <p>Both halves, because {@link #graphSpeed} answers -1 for "there is no graph to ask" and a
     * plain {@code < 0.5} treats that as good news.
     */
    private static boolean stopped(TestContext ctx) {
        float speed = graphSpeed(ctx);
        return speed >= 0f && speed < 0.5f;
    }

    /** A cheap fingerprint of "the pose changed" — read through what the renderer resolves to. */
    private static float spinePose(TestContext ctx) {
        var handle = EsUiTest.studioHandle(ctx);
        return handle == null ? Float.NaN : EsUiTest.poseFingerprint(handle.root());
    }
}
