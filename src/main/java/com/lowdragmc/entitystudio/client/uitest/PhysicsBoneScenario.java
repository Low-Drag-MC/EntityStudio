package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physicsbone.PhysicsBoneChain;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physicsbone.PhysicsBoneComponent;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The fox's tail swings</b> — a physics bone on a real imported rig, in the world.
 *
 * <h2>⚠️ Why this suite and not another</h2>
 *
 * <p>A physics bone is <b>client-only</b> and runs on the <b>frame</b>, inside the animation's own
 * evaluation, on a worker thread. A GameTest is a dedicated server: it has no frames at all, and the
 * component is not even registered there. A JUnit test has the solver and nothing around it —
 * {@code PhysicsBoneChainTest} covers that, and covers it far better than anything here could. What
 * is left, and what only a running client can answer, is whether the chain is <i>wired up</i>: found
 * by the pose source, run after the pose is composed, fed a gravity that has been through the rig's
 * scale, and written back into the matrices the renderer skins from.
 *
 * <h2>What is asserted</h2>
 *
 * <ol>
 *   <li>The chain built on the fox's own bone names, three bones of them.</li>
 *   <li>The tail is <b>somewhere the animation did not put it</b> — measured by switching the
 *       component off and looking again, which is the only comparison that cannot be fooled by the
 *       animation happening to move.</li>
 *   <li>It is still attached: the top of the chain is where its bone is.</li>
 *   <li>A limit sphere on the fox's hip pushes it out.</li>
 * </ol>
 */
@LDLRegisterClient(name = "es_physics_bone", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsBoneScenario implements UIScenario {

    private static final String PREFAB = "es.physbone.prefab";
    private static final String SIMULATED = "es.physbone.simulated";
    private static final String ANIMATED = "es.physbone.animated";
    private static final String BONE_LENGTH = "es.physbone.bone_length";
    private static final String BLOCKED = "es.physbone.blocked";
    private static final String BALL_RADIUS = "es.physbone.ball_radius";
    private static final String PASSES_BEFORE = "es.physbone.passes_before";
    private static final String SETTLING = "es.physbone.settling";
    private static final String LINK_BEFORE = "es.physbone.link_before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "animation").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author a fox with a physics bone on its tail", ctx ->
                        ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createPhysicsBoneFoxPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR);
        s.server("spawn the fox and hold it still", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).timeoutMs(20_000).waitUntil("the entity reaches the client",
                ctx -> EsUiTest.studioEntity(ctx) != null);

        s.settleMs(400).server("stand the camera beside it", sc -> {
            var player = sc.player();
            Entity subject = null;
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio) {
                    subject = studio;
                }
            }
            if (subject != null) {
                // ⚠️⚠️ Yaw 90 looks along −X, and the camera stands at +X of the subject. Getting it
                // backwards does not merely take a bad screenshot: an entity behind the camera is
                // culled, nothing draws it, and the whole tree's FRAME pass stops — `pollFrame` is
                // gated on the owner having been seen. Every counter then freezes and the pose keeps
                // whatever was last written, which reads as the simulation being broken. Cost an
                // afternoon, and it is the sibling of "first person cannot photograph itself".
                player.connection.teleport(subject.getX() + 3.5, subject.getY() + 1.0,
                        subject.getZ(), 90f, 0f);
            }
        }).settleMs(1500);

        s.group("the chain found the fox's own tail", g -> {
            g.check("three bones, named as the exporter named them", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                PhysicsBoneChain chain = bone == null ? null : bone.chain();
                Skeleton skeleton = skeleton(ctx);
                if (chain == null || skeleton == null || !chain.isBuilt()) {
                    ctx.log("no chain: component=" + bone + " built="
                            + (chain != null && chain.isBuilt()));
                    return false;
                }
                List<String> names = new ArrayList<>();
                for (int i = 0; i < chain.bodyCount(); i++) {
                    names.add(skeleton.joint(chain.jointOf(i)).name());
                }
                ctx.log("chain = " + names);
                return chain.bodyCount() == 3
                        && names.get(0).equals(EsFixtures.TAIL_ROOT)
                        && names.get(2).equals(EsFixtures.TAIL_TIP);
            });
            // ⚠️ The rig's scale really did reach the component. The fox's model space is about a
            // hundred units tall, so this is a long way from 1 — and if it were 1, every length in
            // the settings would be a hundred times too small and the chain would look frozen.
            g.check("and the rig's scale was measured", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                float scale = bone == null ? 1f : bone.modelUnitsPerBlock();
                ctx.log("model units per block = " + scale);
                return bone != null && scale > 2f;
            });
            // ⚠️ "Wired up but never called" is what this feature is most exposed to, and it looks
            // exactly like a tail that is not moving much: the component has to be found by a pose
            // source, that source has to evaluate, and the frame must not have been skipped.
            g.check("the post-pass is actually being run", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                IPoseSource source = poseSource(ctx);
                ctx.log("pose source = " + (source == null ? null : source.getClass().getSimpleName())
                        + ", passes = " + (bone == null ? -1 : bone.posesApplied())
                        + ", substeps = " + (bone == null ? -1 : bone.substepsRun()));
                return bone != null && bone.posesApplied() > 10 && bone.substepsRun() > 10;
            });
            g.step("note where the simulated tail is, and how long a tail bone is", ctx -> {
                ctx.put(SIMULATED, tipPosition(ctx));
                ctx.put(BONE_LENGTH, boneLength(ctx));
                ctx.log("simulated tip " + ctx.get(SIMULATED) + ", bone " + ctx.get(BONE_LENGTH));
            });
            g.screenshot("10_tail_simulated");
        });

        // ⚠️⚠️ THE assertion, and the control took three attempts to get honest.
        //
        // Switching the component off is not enough on its own: the fox's imported clip does not
        // loop, so once the playhead reaches the end nothing re-poses and the model pose simply keeps
        // whatever was last written — which is the simulated tail. Both readings then come back
        // identical and the test "passes" by comparing a number with itself.
        //
        // `setTime` re-poses immediately, from the clip, at a stated playhead. So the control is: read
        // the simulated tail, note the playhead it was at, switch the solver off, and ask the clip for
        // that exact frame. Two readings of the same instant of the same animation, differing only by
        // whether the solver ran.
        s.group("the tail is not where the animation put it", g -> {
            g.step("switch the physics bone off and re-pose from the clip alone", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                var clip = animation(ctx);
                if (bone != null) {
                    bone.setEnabled(false);
                }
                if (clip != null) {
                    float at = clip.getTime();
                    clip.pause();
                    clip.setTime(at);   // applies the pose there and then, straight from the clip
                    ctx.log("re-posed from the clip at t=" + at);
                }
            });
            g.step("note where the plain animated tail is", ctx -> {
                ctx.put(ANIMATED, tipPosition(ctx));
                ctx.log("animated tip " + ctx.get(ANIMATED));
            });
            g.screenshot("11_tail_animated");
            g.check("the two are a good part of a bone apart", ctx -> {
                Vector3f simulated = ctx.get(SIMULATED);
                Vector3f animated = ctx.get(ANIMATED);
                float bone = ctx.get(BONE_LENGTH);
                if (simulated == null || animated == null || !(bone > 0f)) {
                    return false;
                }
                float apart = simulated.distance(animated);
                ctx.log("simulated " + simulated + " vs animated " + animated
                        + " = " + apart + ", bone length " + bone);
                return apart > bone * 0.25f;
            });
            g.step("switch it back on", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                var clip = animation(ctx);
                if (bone != null) {
                    bone.setEnabled(true);
                }
                if (clip != null) {
                    clip.play();
                }
            }).settleMs(1200);
        });

        s.group("and it is still attached", g -> {
            // the top of the chain is nailed to its own bone, so a chain that had come off would
            // pass every check above and this one is what says it has not
            g.check("the first link is at the bone the animation has it at", ctx -> {
                PhysicsBoneComponent component = component(ctx);
                PhysicsBoneChain chain = component == null ? null : component.chain();
                ModelPose pose = pose(ctx);
                if (chain == null || pose == null || !chain.isBuilt()) {
                    return false;
                }
                Vector3f body = new Vector3f(chain.body(0).position);
                Vector3f bone = pose.matrix(chain.jointOf(0)).getTranslation(new Vector3f());
                float length = ctx.get(BONE_LENGTH);
                ctx.log("first link at " + body + ", its bone at " + bone
                        + " = " + body.distance(bone) + " apart");
                return body.distance(bone) < length;
            });
        });

        // ⚠️ P2. A limit is authored on the component, not taken from the collider layer: a collider
        // lives in the level's collision world, which the editor preview does not have — and the
        // preview is where this is tuned by eye.
        s.group("a limit sphere pushes the tail out of the fox", g -> {
            // ⚠️ The ball is placed where the tail was ALREADY resting, and sized from the tail's own
            // bones. A radius picked by hand does not survive the fox: it is authored in blocks and
            // used in model units, so 0.55 "blocks" is 23 units on this rig — wider than the whole
            // tail is long, centred on a bone the tail's root is nailed to. The chain then cannot
            // escape it however hard the solver pushes, and the test fails while the feature works.
            // ⚠️⚠️ The animation is paused first, and a mutation sweep is what said so. With the clip
            // still playing the tail moves every frame anyway, so "the ball is what moved it" passes
            // whether or not the ball did anything — a sphere placed in the wrong units survived the
            // whole group. Paused, the pose is re-composed from the same frame every time and the
            // ONLY thing that can move the chain is the limit.
            g.step("pause the animation, so only the ball can move the tail", ctx -> {
                var clip = animation(ctx);
                if (clip != null) {
                    clip.pause();
                }
            });
            g.step("note the frame count to settle from", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                ctx.put(SETTLING, bone == null ? 0 : bone.posesApplied());
            });
            // ⚠️⚠️ Counted frames, not "two readings that were close". A sweep caught the loose
            // version: with gravity at over a thousand model units per second squared this chain can
            // pass through a slow patch and look settled for one poll, and everything downstream then
            // measures a tail that was still falling. Three hundred frames is several seconds of
            // simulation against a pose that is not moving, which is settled by any definition.
            g.timeoutMs(60_000).waitUntil("and the tail has settled against the still pose", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                Integer from = ctx.get(SETTLING);
                return bone != null && from != null && bone.posesApplied() > from + 300;
            });
            // ⚠️ Bone-relative, like every threshold here. Written as a flat 0.05 it was calibrated
            // for the unit test's half-block rig and asked this fox — whose bones are eighteen model
            // units long — to hold still to a third of a percent of a bone.
            g.check("it has more or less stopped moving", ctx -> {
                Vector3f before = tipPosition(ctx);
                ctx.put(SIMULATED, before);
                Vector3f now = tipPosition(ctx);
                float bone = ctx.get(BONE_LENGTH);
                ctx.log("settled tip " + before + ", drifting " + (before == null ? -1
                        : before.distance(now)) + " per reading against a bone of " + bone);
                return before != null && now != null && before.distance(now) < bone * 0.2f;
            });
            // ⚠️⚠️ Centred on the MIDDLE LINK itself, not on the tail's tip bone — and this is what
            // finally made the group bite. Centred on the tip, the middle link is already most of a
            // radius away and stays outside whatever the ball does; a sweep found a sphere placed in
            // entirely the wrong units passing every assertion here for that reason. On the link, the
            // link starts at distance zero: it is either pushed out or it is not, and no amount of
            // residual swing gets it eleven units clear by accident.
            g.step("put a ball exactly on the middle link", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                ModelPose pose = pose(ctx);
                Skeleton skeleton = skeleton(ctx);
                PhysicsBoneChain chain = bone == null ? null : bone.chain();
                if (bone == null || pose == null || skeleton == null || chain == null
                        || !chain.isBuilt() || chain.bodyCount() < 2) {
                    return;
                }
                Vector3f resting = new Vector3f(chain.body(1).position);
                ctx.put(LINK_BEFORE, resting);
                int hip = skeleton.indexOf(EsFixtures.TAIL_BLOCKER);
                if (hip < 0) {
                    return;
                }
                float perBlock = bone.modelUnitsPerBlock();
                // into the bone's own space, then out of model units and into the blocks the field is in
                Vector3f offset = new org.joml.Matrix4f(pose.matrix(hip)).invert()
                        .transformPosition(new Vector3f(resting)).mul(1f / perBlock);
                float radius = ctx.<Float>get(BONE_LENGTH) * 0.6f / perBlock;
                bone.limits().clear();
                bone.addLimit(EsFixtures.TAIL_BLOCKER, offset.x, offset.y, offset.z, radius);
                ctx.put(BALL_RADIUS, radius);
                ctx.put(PASSES_BEFORE, bone.posesApplied());
                ctx.log("ball of " + radius + " blocks (" + radius * perBlock + " units) at "
                        + offset + " on " + EsFixtures.TAIL_BLOCKER);
            });
            // ⚠️⚠️ Asked again, and this is the check that caught the whole group passing for the
            // wrong reason. With the camera facing away the fox was culled, the tree's frame pass
            // stopped, the pose froze at the animated values — and every assertion below went green
            // against a chain that had not been simulated since before the ball was placed.
            // ⚠️⚠️ Waited for by <b>counting frames</b>, not by settling for a number of milliseconds.
            // Which side of a step a settle falls on is not obvious from reading it — written one way
            // this waited a second and a half, written the other it waited a single frame, and the
            // difference is invisible until an assertion downstream reads a chain that has not moved
            // yet. Polling until the simulation has had sixty frames says exactly what it means and
            // does not care.
            g.timeoutMs(20_000).waitUntil("the chain has had time to react to the ball", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                Integer before = ctx.get(PASSES_BEFORE);
                return bone != null && before != null && bone.posesApplied() > before + 60;
            });
            g.check("the frame pass is still running", ctx -> {
                PhysicsBoneComponent bone = component(ctx);
                int passes = bone == null ? -1 : bone.posesApplied();
                int frames = bone == null ? -1 : bone.framesMeasured();
                Integer before = ctx.get(PASSES_BEFORE);
                ctx.log("passes " + before + " -> " + passes + ", frames " + frames + ", active "
                        + (bone != null && bone.isActive()));
                // ⚠️ Five, not fifty. What this is for is telling "frozen" from "running" — the
                // failure it exists to catch left the counter at exactly the number it started on.
                // Asking for a particular frame rate would just make it a flake on a busy machine.
                return bone != null && before != null && passes > before + 5;
            });
            g.step("note where it ended up", ctx -> {
                ctx.put(BLOCKED, tipPosition(ctx));
                ctx.log("blocked tip " + ctx.get(BLOCKED));
            });
            g.screenshot("12_tail_pushed_out");
            g.check("every link is outside the ball", ctx -> {
                PhysicsBoneComponent component = component(ctx);
                PhysicsBoneChain chain = component == null ? null : component.chain();
                ModelPose pose = pose(ctx);
                Skeleton skeleton = skeleton(ctx);
                if (chain == null || pose == null || skeleton == null || !chain.isBuilt()) {
                    return false;
                }
                int hip = skeleton.indexOf(EsFixtures.TAIL_BLOCKER);
                if (hip < 0) {
                    ctx.log("the fox has no " + EsFixtures.TAIL_BLOCKER);
                    return false;
                }
                Vector3f centre = pose.matrix(hip).transformPosition(
                        new Vector3f(component.limits().get(0).offset)
                                .mul(component.modelUnitsPerBlock()));
                float radius = ctx.<Float>get(BALL_RADIUS) * component.modelUnitsPerBlock();
                for (int i = 0; i < chain.bodyCount(); i++) {
                    float distance = chain.body(i).position.distance(centre);
                    ctx.log("link " + i + " is " + distance + " from the ball of " + radius);
                    // a twentieth of the radius of slack: the solver reaches its limits over a few
                    // iterations rather than exactly, which is what every impulse solver does
                    if (distance < radius * 0.95f) {
                        return false;
                    }
                }
                return true;
            });
            // ...and the link the ball was dropped on really was thrown clear of it. It began at the
            // centre, so it has to travel most of a radius; residual swing on a paused animation is a
            // couple of units and cannot fake that.
            g.check("and the link it was dropped on was thrown clear", ctx -> {
                PhysicsBoneComponent component = component(ctx);
                PhysicsBoneChain chain = component == null ? null : component.chain();
                Vector3f before = ctx.get(LINK_BEFORE);
                Float radius = ctx.get(BALL_RADIUS);
                if (chain == null || !chain.isBuilt() || chain.bodyCount() < 2
                        || before == null || radius == null) {
                    return false;
                }
                float moved = before.distance(chain.body(1).position);
                float inUnits = radius * component.modelUnitsPerBlock();
                ctx.log("the middle link moved " + moved + " from the centre of a ball of " + inUnits);
                return moved > inUnits * 0.5f;
            });
        });
    }

    // ---- reading the client's copy ----

    @Nullable
    private static PhysicsBoneComponent component(TestContext ctx) {
        StudioEntity subject = EsUiTest.studioEntity(ctx);
        ESEntityRuntime runtime = subject == null ? null : ESEntityRuntime.of(subject);
        if (runtime == null) {
            return null;
        }
        List<PhysicsBoneComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(PhysicsBoneComponent.class, found);
        }
        return found.isEmpty() ? null : found.get(0);
    }

    @Nullable
    private static IPoseSource poseSource(TestContext ctx) {
        PhysicsBoneComponent bone = component(ctx);
        return bone == null || bone.owner() == null ? null : bone.owner().findPoseSource();
    }

    /** The clip driving the rig, when the pose source is a plain animation — which for the fox it is. */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent animation(
            TestContext ctx) {
        IPoseSource source = poseSource(ctx);
        return source instanceof com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent clip
                ? clip : null;
    }

    @Nullable
    private static ModelPose pose(TestContext ctx) {
        IPoseSource source = poseSource(ctx);
        return source == null ? null : source.modelPose();
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        IPoseSource source = poseSource(ctx);
        return source == null ? null : source.poseSkeleton();
    }

    /** Where the last bone of the tail is, in the rig's own space. */
    @Nullable
    private static Vector3f tipPosition(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return null;
        }
        int tip = skeleton.indexOf(EsFixtures.TAIL_TIP);
        return tip < 0 ? null : pose.matrix(tip).getTranslation(new Vector3f());
    }

    /**
     * How long one tail bone is, in model units.
     *
     * <p>Every distance in this scenario is expressed as a fraction of it, because the fox's model
     * space is about a hundred units tall and a threshold written in blocks would mean nothing here.
     */
    private static float boneLength(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return 0f;
        }
        int root = skeleton.indexOf(EsFixtures.TAIL_ROOT);
        int tip = skeleton.indexOf(EsFixtures.TAIL_TIP);
        if (root < 0 || tip < 0) {
            return 0f;
        }
        Vector3f a = pose.matrix(root).getTranslation(new Vector3f());
        Vector3f b = pose.matrix(tip).getTranslation(new Vector3f());
        return a.distance(b) * 0.5f;
    }
}
