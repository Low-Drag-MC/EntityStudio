package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.client.runtime.StudioPrefabInstances;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.PrefabResource;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstanceComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import org.joml.Vector3f;

import java.util.List;

/**
 * The in-world vertical slice (design doc 16 §7): a real entity, in a real world, animated.
 *
 * <p>This is the scenario that exists to expose what the editor preview cannot — the server holding
 * no assets, the tick/frame split, entity transform semantics, and the animator's own lifecycle.
 * Everything is driven through the real command path, so nothing here is reachable only from a test.
 *
 * <p>It also covers the three replication tiers of doc 17 §3'.3 in order: the entity <i>is</i> a
 * prefab reference (tier 1), an attachment is a handful of names the server never resolves
 * (tier 2), and the blueprint override arrives as opt-in component state (tier 3).
 */
@LDLRegisterClient(name = "es_world", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class InWorldScenario implements UIScenario {

    private static final String IDLE_POSE = "idle_pose";
    private static final String START_Z = "start_z";
    private static final String PEAK_SPEED = "peak_speed";
    private static final String JOINT = "attached_joint";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the locomotion blueprint", ctx ->
                        ctx.log("blueprint " + ctx.put(EsFixtures.LOCOMOTION_ABP,
                                EsFixtures.createWalkRunBlueprint())))
                .settleMs(1200).step("author the subject prefab", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.SUBJECT_PREFAB,
                                EsFixtures.createSubjectPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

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
            String prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
            String blueprint = sc.get(EsFixtures.LOCOMOTION_ABP);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source,
                    "es spawn \"" + prefab + "\" \"" + blueprint + "\"");
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        frameSubject(s);

        s.group("the entity is a prefab reference and nothing more", g -> g
                .check("it carries a prefab reference, not assets", ctx -> {
                    StudioEntity entity = EsUiTest.studioEntity(ctx);
                    ctx.log("prefab=" + (entity == null ? null : entity.prefabRef())
                            + " blueprint override=" + (entity == null ? null : entity.blueprintOverride()));
                    return entity != null && !entity.prefabRef().isEmpty();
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
                    ctx.log("live prefab instances = " + StudioPrefabInstances.activeCount()
                            + ", bindings cached = " + SharedBindings.size());
                    return handle != null && handle.poseSource() != null;
                })
                .check("resolving the blueprint produced a binding", ctx -> SharedBindings.size() > 0)
                .settleMs(400).step("fingerprint the pose", ctx -> ctx.put(IDLE_POSE, spinePose(ctx)))
                .check("the animation is advancing in world", ctx -> {
                    float now = spinePose(ctx);
                    ctx.log("pose sample " + ctx.<Float>get(IDLE_POSE) + " -> " + now);
                    return Math.abs(now - ctx.<Float>get(IDLE_POSE)) > 1e-5f;
                }));

        // Walking: the command writes an AUTHORED slot, the server moves the entity, and the client
        // derives Speed from the motion that produces (doc 16 §2.1 — both halves at once).
        s.group("an authored walk speed moves it, and the client derives Speed back", g -> {
            g.step("record where it started", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                ctx.put(START_Z, entity == null ? Double.NaN : entity.getZ());
                ctx.put(PEAK_SPEED, 0f);
            });
            EsUiTest.esCommand(g, "walk 4");
            // Verify the COMMAND landed before measuring what it should have caused. Without this
            // the failure reads as "the animation did not follow the speed", which points at the
            // wrong half of the system entirely.
            g.settleMs(400).check("the walk command reached the entity", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                float authored = entity == null ? -1f : entity.authoredFloat(StudioEntity.WALK_SPEED, -1f);
                ctx.log("authored WalkSpeed = " + authored);
                return authored > 3.9f;
            });
            // Sample across a window rather than at one instant: the moment the subject settles
            // shifts between runs, so a single probe is a coin flip.
            g.repeat(5, r -> r.settleMs(400).step("sample the derived speed", ctx -> {
                AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
                var context = blueprint == null ? null : blueprint.animContext();
                if (context != null) {
                    ctx.put(PEAK_SPEED, Math.max(ctx.<Float>get(PEAK_SPEED),
                            context.getFloat(AnimContext.SPEED, 0f)));
                }
            }));
            g.check("the authored walk speed moved the entity", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                double travelled = entity == null ? 0 : Math.abs(entity.getZ() - ctx.<Double>get(START_Z));
                ctx.log("peak derived Speed = " + ctx.<Float>get(PEAK_SPEED) + ", travelled = " + travelled);
                return travelled > 1.0;
            }).check("and the client derived a matching Speed from that motion",
                            ctx -> ctx.<Float>get(PEAK_SPEED) > 1.0f)
                    .check("which was DERIVED, not replicated", ctx -> {
                        StudioEntity entity = EsUiTest.studioEntity(ctx);
                        return entity != null && !entity.authored().contains(AnimContext.SPEED);
                    })
                    .screenshot("51_world_walking")
                    .check("the graph is being driven by that derived speed", ctx -> {
                        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
                        var context = blueprint == null ? null : blueprint.animContext();
                        var instance = blueprint == null ? null : blueprint.instance();
                        if (context == null || instance == null) {
                            return false;
                        }
                        int slot = instance.paramIndex(AnimContext.SPEED);
                        return slot >= 0 && Math.abs(instance.getParam(slot)
                                - context.getFloat(AnimContext.SPEED, -1f)) < 1e-3f;
                    });
        });

        frameSubject(s);
        s.group("clearing the slot brings it back down", g -> {
            EsUiTest.esCommand(g, "walk 0");
            // A wait, not a sleep: Speed is derived from a motion window, so it decays over several
            // ticks rather than dropping the instant the slot is cleared. How many ticks that takes
            // is the window's business, and pinning it here would make this scenario fail the day
            // the window changes for a good reason.
            g.timeoutMs(10_000).waitUntil("the derived speed to come back down",
                            ctx -> derivedSpeed(ctx) < 0.5f)
                    .check("clearing the authored slot brought the derived speed down", ctx -> {
                        ctx.log("Speed after stop = " + derivedSpeed(ctx));
                        return derivedSpeed(ctx) < 0.5f;
                    })
                    .screenshot("52_world_stopped");
        });

        // Tier 2: gameplay gives this entity a prop, and the whole message is "prefab X, under
        // object Y". The server resolves neither.
        frameSubject(s);
        s.group("attaching a prop", g -> {
            g.step("pick a bone and a prefab to hang on it", ctx -> {
                AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
                Skeleton skeleton = blueprint == null ? null : blueprint.poseSkeleton();
                ctx.require("there is a skeleton to mount on", skeleton != null);
                ctx.put(JOINT, skeleton.joint(skeleton.jointCount() / 2).name());
                String prop = EsUiTest.firstRef(PrefabResource.INSTANCE, "amy");
                ctx.require("there is a second prefab to mount", prop != null);
                ctx.put("prop_ref", prop);
            });
            g.server("attach it", sc -> sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es attach prop \"" + sc.<String>get(JOINT) + "\" \"" + sc.<String>get("prop_ref") + "\""));
            g.waitUntil("the client instantiated it into the tree", ctx -> mounts(ctx).size() == 1);
            g.check("the attachment replicated as names, not assets", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                ctx.log("structure = " + (entity == null ? null : entity.structure()));
                return entity != null && entity.structure().contains("prop");
            }).check("and it hangs under the bone object the server named", ctx -> {
                var mount = mounts(ctx).isEmpty() ? null : mounts(ctx).getFirst();
                return mount != null && mount.parent() != null
                        && ctx.<String>get(JOINT).equals(mount.parent().name());
            }).check("the nested prefab expanded under it", ctx -> {
                var mount = mounts(ctx).isEmpty() ? null : mounts(ctx).getFirst();
                return mount != null && mount.getComponent(PrefabInstanceComponent.class) != null
                        && mount.getComponent(PrefabInstanceComponent.class).expanded() != null;
            })
            // doc 17 §4 as revised: the mount rides the bone because the bone is its PARENT, and
            // the bone's own world matrix is the one the pose gave it — no special mounting concept
            .check("and it sits where the pose puts that joint", ctx -> {
                AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
                Skeleton skeleton = blueprint == null ? null : blueprint.poseSkeleton();
                ModelPose pose = blueprint == null ? null : blueprint.modelPose();
                var mount = mounts(ctx).isEmpty() ? null : mounts(ctx).getFirst();
                if (skeleton == null || pose == null || mount == null) {
                    return false;
                }
                Vector3f expected = pose.matrix(skeleton.indexOf(ctx.get(JOINT)))
                        .getTranslation(new Vector3f());
                return mount.worldPosition().distance(expected) < 1e-3f;
            }).screenshot("53_world_attached");

            EsUiTest.esCommand(g, "detach prop");
            g.settleMs(800).check("the server dropped it from the replicated set", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                return entity != null && entity.structure().isEmpty();
            }).check("and the client took it back out of the tree", ctx -> mounts(ctx).isEmpty());
        });

        // Lifecycle: a prefab instance is per-entity client state and nothing else frees it.
        s.group("despawning frees the client state", g -> {
            EsUiTest.esCommand(g, "clear");
            g.waitUntil("the entity is gone", ctx -> EsUiTest.studioEntity(ctx) == null)
                    .check("removing the entity frees its prefab instance", ctx -> {
                        ctx.log("prefab instances after clear = " + StudioPrefabInstances.activeCount());
                        return StudioPrefabInstances.activeCount() == 0;
                    })
                    .check("but the shared binding stays cached", ctx -> SharedBindings.size() > 0);
        });

        s.teardownServer("clear anything left behind", sc -> sc.server().getCommands()
                        .performPrefixedCommand(sc.player().createCommandSourceStack()
                                .withPermission(4).withSuppressedOutput(), "es clear"))
                .teardownServer("put the player back in creative",
                        sc -> sc.player().setGameMode(GameType.CREATIVE));
    }

    /**
     * Puts the camera beside the subject, looking at it.
     *
     * <p>Two reasons, and the second is not cosmetic. The screenshots are half of what this
     * scenario produces, and a spawn only promises the entity is somewhere in front of the caller.
     * More importantly, a prefab instance is only ticked while its entity is being <b>rendered</b> —
     * so an entity that walks out of frame stops deriving its context entirely, and every value read
     * from it afterwards is whatever it froze at. Beside rather than in front, because the subject
     * walks along its own facing and would leave a head-on frame in a second.
     */
    private static void frameSubject(ScenarioBuilder s) {
        s.server("frame the subject", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity studio) {
                    // yaw 90 faces -X, which is back towards the subject from +6
                    sc.player().connection.teleport(studio.getX() + 6, studio.getY() + 1.5,
                            studio.getZ(), 90f, 8f);
                    return;
                }
            }
        });
    }

    /** The Speed the client derived from the subject's own motion — never a replicated value. */
    private static float derivedSpeed(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        var context = blueprint == null ? null : blueprint.animContext();
        return context == null ? -1f : context.getFloat(AnimContext.SPEED, -1f);
    }

    private static List<ESObject> mounts(TestContext ctx) {
        var handle = EsUiTest.studioHandle(ctx);
        return handle == null ? List.of() : handle.instance().attachments();
    }

    /** A cheap fingerprint of "the pose changed" — read through what the renderer resolves to. */
    private static float spinePose(TestContext ctx) {
        var handle = EsUiTest.studioHandle(ctx);
        return handle == null ? Float.NaN : EsUiTest.poseFingerprint(handle.root());
    }
}
