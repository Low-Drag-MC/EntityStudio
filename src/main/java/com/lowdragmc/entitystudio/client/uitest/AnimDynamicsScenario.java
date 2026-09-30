package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.FoxExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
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
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The fox's tail swings</b> — an Anim Dynamics chain on a real imported rig, in the world.
 *
 * <h2>⚠️ Why this suite and not another</h2>
 *
 * <p>A physics chain runs on the <b>frame</b>, inside an animation blueprint's own evaluation, on a
 * worker thread, and is client-only. A GameTest is a dedicated server: it has no frames at all. A
 * JUnit test has the solver and nothing around it — {@code AnimDynamicsChainTest} covers that, and
 * covers it far better than anything here could. What is left, and what only a running client can
 * answer, is whether the node is <i>wired up</i>: reached by the graph, fed a rig matrix by the
 * game-thread half, fed a gravity that has been through the rig's scale, gated by its Alpha pin, and
 * written back into the matrices the renderer skins from.
 *
 * <h2>What is asserted</h2>
 *
 * <ol>
 *   <li>The chain built on the fox's own bone names, three bones of them, and the rig's scale
 *       reached it.</li>
 *   <li>The pose the renderer sees <b>is</b> the solver's answer — not near it, at it.</li>
 *   <li><b>Alpha gates the node</b>: at 0 the graph stops reaching it and the pose is the
 *       animation's again; back at 1 it resumes. That is the whole difference between this and the
 *       component it used to be.</li>
 *   <li>A limit sphere pushes a link out, <b>against a control</b> that measures the same link over
 *       the same number of frames with no ball in the way.</li>
 * </ol>
 */
@LDLRegisterClient(name = "es_anim_dynamics", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AnimDynamicsScenario implements UIScenario {

    private static final String PREFAB = "es.physbone.prefab";
    private static final String BONE_LENGTH = "es.physbone.bone_length";
    private static final String BALL_RADIUS = "es.physbone.ball_radius";
    private static final String PASSES_BEFORE = "es.physbone.passes_before";
    private static final String LINK_BEFORE = "es.physbone.link_before";
    private static final String SIMULATED = "es.physbone.simulated";
    private static final String ANIMATED = "es.physbone.animated";
    private static final String FRAMES_BEFORE = "es.physbone.frames_before";
    private static final String FREE_DRIFT = "es.physbone.free_drift";
    private static final String AT_ALPHA_ZERO = "es.physbone.alpha_zero_passes";

    private static final String SECONDS_BEFORE = "es.physbone.seconds_before";

    /**
     * How much animation each measurement waits for — the control and the ball get the same.
     *
     * <p>⚠️⚠️ Time the sim was handed, not frames. Sixty frames came to anything from under half a second to
     * several, and over half a second of walking the free drift alone reached the ball's own radius: the
     * control measured 0.2386 against a bound of 0.2386, and the group went red on the phase of the walk.
     */
    private static final float WINDOW_SECONDS = 0.2f;

    @Override
    public void configure(ScenarioOptions options) {
        // ⚠️ This one keeps the idle after its assertions, unlike the rest of the suite. Its control
        // is "how far the link drifts on its own over the same span", and how far that is depends
        // on where in the fox's walk cycle that span lands — so every measurement here is phase
        // sensitive, and moving the steps earlier moved the phase. With the idle dropped the control
        // came out at 1.26 ball radii and the group went red without the ball changing at all. The
        // fourteen assertions here are worth about three seconds of idle; not worth re-tuning a
        // physics control for.
        options.tags("entitystudio", "world", "animation").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the fox: a blend space, a blueprint with a physics bone in it,"
                        + " and the prefab that uses them", ctx ->
                        ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createAnimDynamicsFoxPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR);
        s.server("spawn the fox and hold it still", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
            // ⚠️ And it WALKS. A fox standing still only sags under its own gravity, and the
            // difference a chain makes is then a tenth of a bone — small enough that the animation's
            // own idle drift is within a factor of two of it, which is not an assertion. Walking, the
            // rig travels and turns and the tail is thrown about, which is the feature.
            sc.server().getCommands().performPrefixedCommand(source, "es walk 4");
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
                AnimDynamicsChain chain = chain(ctx);
                Skeleton skeleton = skeleton(ctx);
                if (chain == null || skeleton == null || !chain.isBuilt()) {
                    ctx.log("no chain: sim=" + sim(ctx) + " built="
                            + (chain != null && chain.isBuilt()));
                    return false;
                }
                List<String> names = new ArrayList<>();
                for (int i = 0; i < chain.bodyCount(); i++) {
                    names.add(skeleton.joint(chain.jointOf(i)).name());
                }
                ctx.log("chain = " + names);
                return chain.bodyCount() == 3
                        && names.get(0).equals(FoxExample.TAIL_ROOT)
                        && names.get(2).equals(FoxExample.TAIL_TIP);
            });
            // ⚠️⚠️ The rig is IN BLOCKS, and both halves of this say so. The fox is exported at 79
            // units to its own height and the import brings it to 1.9 blocks, so a tail bone is a
            // fifth of a block — if the model pose were still in the exporter's units it would be
            // eighteen. And the factor the simulation is scaling its own lengths by is 1, because
            // there is nothing left to convert.
            //
            // Written the other way round — "the scale is a long way from 1" — this passed while the
            // import's factor was being counted twice, once in the model pose and once in the matrix
            // handed to the game-thread half: the chain was then simulated forty times too fat and
            // written back nowhere near its bones, and every other check here still went green.
            g.check("and the rig is in blocks, not in the exporter's units", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                float scale = sim == null ? 0f : sim.modelUnitsPerBlock();
                float bone = boneLength(ctx);
                ctx.log("model units per block = " + scale + ", a tail bone is " + bone);
                return sim != null && scale > 0.5f && scale < 2f && bone > 0.1f && bone < 1f;
            });
            // ⚠️⚠️ The numbers the ASSET was authored with, read off the node the compiler built.
            // Every one of them arrived as the solver's own default for a while — the editor → IR
            // export copied options through a String reader, so a float landed as "" — and the only
            // visible symptom was a tail that swung in a way nobody had asked for. Nothing else here
            // could see it: motion is motion whatever the numbers are. Asserted in the scenario and
            // not only in the GameTest because this one comes off DISK, through the real asset.
            g.check("and the tail's authored numbers reached the solver", ctx -> {
                AnimDynamicsNode node = node(ctx);
                AnimDynamicsChain chain = chain(ctx);
                if (node == null || chain == null || !chain.isBuilt() || node.bodies().isEmpty()) return false;
                // the cone and the radius are per BODY now: one row authored for the root, and the
                // chain hands it to every bone as the prototype, so the tip's cone is the root's
                var authored = node.bodies().get(0);
                var tip = chain.definition(chain.bodyCount() - 1);
                ctx.log("cone " + authored.coneAngle + " on " + authored.boundBone.name() + " (the tip runs at "
                        + tip.coneAngle + "), stiffness " + node.settings().angularSpringConstant
                        + ", limits " + node.sphericalLimits().size());
                return Math.abs(authored.coneAngle - FoxExample.TAIL_CONE_ANGLE) < 1e-3f
                        && FoxExample.TAIL_ROOT.equals(authored.boundBone.name())
                        && Math.abs(tip.coneAngle - FoxExample.TAIL_CONE_ANGLE) < 1e-3f
                        && Math.abs(node.settings().angularSpringConstant - FoxExample.TAIL_ANGULAR_SPRING) < 1e-3f
                        && node.sphericalLimits().size() == 1
                        && FoxExample.TAIL_BLOCKER.equals(node.sphericalLimits().get(0).bone.name());
            });
            // ⚠️ "Wired up but never called" is what this feature is most exposed to, and it looks
            // exactly like a tail that is not moving much: the node has to be reached by the graph,
            // the graph has to evaluate, and the frame must not have been skipped.
            g.check("the node is actually being evaluated", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                ctx.log("passes = " + (sim == null ? -1 : sim.posesApplied())
                        + ", substeps = " + (sim == null ? -1 : sim.substepsRun())
                        + ", frames measured = " + (sim == null ? -1 : sim.framesMeasured()));
                return sim != null && sim.posesApplied() > 10 && sim.substepsRun() > 10
                        && sim.framesMeasured() > 10;
            });
            g.step("note how long a tail bone is", ctx ->
                    ctx.log("bone " + ctx.put(BONE_LENGTH, boneLength(ctx))));
            g.screenshot("10_tail_simulated");
        });

        // ⚠️⚠️ The Alpha pin, which is the whole reason this is a graph node rather than a component,
        // and the two things it has to do: stop the node being reached, and put the animation's own
        // pose back. Unreal skips a skeletal control whose alpha is irrelevant (FAnimWeight::IsRelevant
        // in FAnimNode_SkeletalControlBase::EvaluateComponentSpace_AnyThread) and so does this, so at
        // 0 the counter stops dead — which is a far stronger statement than "the pose changed".
        s.group("Alpha switches the chain off and on", g -> {
            // ⚠️⚠️ EXACT, and it is what a mutation sweep asked for. `writeInto` sets each chained
            // joint's model matrix to its body's — position offset, rotation verbatim — so the bone
            // the renderer skins from carries the body's orientation to the last bit. Delete the
            // write and every other check here still passes: the solver runs, the counters advance,
            // the tail moves (because the fox is walking), and nothing lands on the model. This is
            // the one assertion that cannot be satisfied by a tail that merely moves.
            g.check("each chained bone carries its body's orientation", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                ModelPose pose = pose(ctx);
                if (chain == null || pose == null || !chain.isBuilt() || chain.bodyCount() == 0) {
                    return false;
                }
                for (int i = 0; i < chain.bodyCount(); i++) {
                    Quaternionf bone = rotationOf(pose.matrix(chain.jointOf(i)));
                    Quaternionf body = chain.body(i).orientation;
                    // |dot|, because q and −q are the same rotation
                    float agreement = Math.abs(bone.x * body.x + bone.y * body.y
                            + bone.z * body.z + bone.w * body.w);
                    ctx.log("bone " + i + " agrees with its body to " + agreement);
                    if (agreement < 0.999f) {
                        return false;
                    }
                }
                return true;
            });
            g.step("note where the simulated tail is, then drive TailAlpha to 0", ctx -> {
                ctx.put(SIMULATED, tipPosition(ctx));
                setAlpha(ctx, 0f);
                AnimDynamicsSim sim = sim(ctx);
                ctx.put(PASSES_BEFORE, sim == null ? 0 : sim.posesApplied());
                ctx.put(FRAMES_BEFORE, sim == null ? 0 : sim.framesMeasured());
            });
            // ⚠️⚠️ TWO FRAMES, counted, and the tightness is the whole point. The fox is animating,
            // so waiting any longer means the animation has moved the tail on its own and "the tail
            // is somewhere else now" stops being about the chain. Over two frames the animation moves
            // it by a hundredth of a bone and the chain's contribution is a fifth of one — and the
            // control below measures exactly that, over the same two frames, to prove it.
            //
            // ⚠️ `framesMeasured` and not `posesApplied`: the node is switched off, so the pass
            // counter is frozen by design. The game-thread half still runs every frame, which is what
            // makes it the clock here.
            g.timeoutMs(20_000).waitUntil("two frames later", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                Integer before = ctx.get(FRAMES_BEFORE);
                return sim != null && before != null && sim.framesMeasured() >= before + 2;
            });
            g.check("the node stopped being evaluated", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                Integer before = ctx.get(PASSES_BEFORE);
                int now = sim == null ? -1 : sim.posesApplied();
                ctx.put(AT_ALPHA_ZERO, now);
                ctx.log("passes " + before + " -> " + now + " over two frames at alpha 0");
                return sim != null && before != null && now == before.intValue();
            });
            g.check("and the pose jumped back to the animation's", ctx -> {
                Vector3f simulated = ctx.get(SIMULATED);
                Vector3f animated = tipPosition(ctx);
                float bone = ctx.get(BONE_LENGTH);
                if (simulated == null || animated == null) {
                    return false;
                }
                ctx.put(ANIMATED, animated);
                float apart = simulated.distance(animated);
                ctx.log("simulated " + simulated + " vs animated " + animated + " = " + apart
                        + " over two frames, bone " + bone);
                return apart > bone * 0.1f;
            });
            // ⚠️⚠️ …against the animation's OWN motion over the same two frames. Without this the
            // check above passes on a build that never writes the solver's answer into the pose at
            // all — a mutation sweep found exactly that, because the tail was moving anyway.
            g.step("note the frame to measure the animation's own drift from", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                ctx.put(FRAMES_BEFORE, sim == null ? 0 : sim.framesMeasured());
            });
            g.timeoutMs(20_000).waitUntil("two more frames", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                Integer before = ctx.get(FRAMES_BEFORE);
                return sim != null && before != null && sim.framesMeasured() >= before + 2;
            });
            g.check("which is far more than the animation moves it on its own", ctx -> {
                Vector3f simulated = ctx.get(SIMULATED);
                Vector3f animated = ctx.get(ANIMATED);
                Vector3f later = tipPosition(ctx);
                if (simulated == null || animated == null || later == null) {
                    return false;
                }
                float drift = animated.distance(later);
                float apart = simulated.distance(animated);
                ctx.log("the chain was worth " + apart + "; the animation alone moves it "
                        + drift + " over the same two frames, bone " + ctx.get(BONE_LENGTH));
                // ⚠️⚠️ Against a fraction of a BONE, not a multiple of the drift. The two are
                // measured over two frames each and the fox is walking, so the drift is wherever in
                // the cycle those frames fell — between 0.01 and 0.07 — which makes a ratio a coin
                // toss rather than an assertion.
                //
                // ⚠️ A SIXTH of a bone and not a quarter, and the reason is worth keeping: how far
                // the chain leaves the animation is a number the demo is TUNED to, not a fact about
                // the feature. Raising the tail's stiffness — which is what stopped it looking like
                // it was hanging off the animal — moved this from 0.19 to 0.13 and failed a test
                // that was quietly asserting the old look. What this check is for is magnitude
                // sanity; the defect it used to be the only guard against — the rig's travel left
                // out of the simulation, leaving pure sag — is caught properly by the next one.
                return apart > ctx.<Float>get(BONE_LENGTH) / 6f && drift < apart;
            });
            // ⚠️⚠️ And SIDEWAYS, which is the part that can only come from the body's own travel.
            // Gravity alone sags a tail straight down; what swings it out behind a walking fox is the
            // rig's motion, injected as the pseudo-force of an accelerating frame. Without the check
            // on the horizontal component, leaving the entity out of the rig's matrix entirely — so
            // the chain never learns the fox is moving — still passed everything above on sag alone.
            g.check("and the displacement is mostly sideways, not just sag", ctx -> {
                Vector3f simulated = ctx.get(SIMULATED);
                Vector3f animated = ctx.get(ANIMATED);
                if (simulated == null || animated == null) {
                    return false;
                }
                Vector3f delta = new Vector3f(simulated).sub(animated);
                float sideways = (float) Math.sqrt(delta.x * delta.x + delta.z * delta.z);
                ctx.log("the chain moved the tail " + sideways + " sideways and "
                        + Math.abs(delta.y) + " down, bone " + ctx.get(BONE_LENGTH));
                // ⚠️ As a FRACTION of the whole displacement rather than as a length, so it says the
                // same thing however the chain is tuned. Pure sag drives this to zero, which is the
                // defect it exists for; measured it sits at 0.78 whether the stiffness is 40 or 120,
                // where a length threshold tracked the tuning and failed on an improvement.
                return sideways > delta.length() * 0.6f;
            });
            g.screenshot("11_alpha_zero");
            g.step("and back to 1", ctx -> setAlpha(ctx, 1f));
            // ⚠️ Counted frames with a timeout, not a settle. A headless client runs at whatever
            // frame rate it manages — this was three frames in 800 ms once — so "wait a moment and
            // expect five" is a threshold about the machine rather than about the feature.
            g.timeoutMs(20_000).waitUntil("it resumed", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                Integer atZero = ctx.get(AT_ALPHA_ZERO);
                return sim != null && atZero != null && sim.posesApplied() > atZero + 5;
            });
            g.check("…which is more than it did while it was off", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                Integer atZero = ctx.get(AT_ALPHA_ZERO);
                ctx.log("passes " + atZero + " -> " + (sim == null ? -1 : sim.posesApplied()));
                return sim != null && atZero != null && sim.posesApplied() > atZero;
            });
        });

        s.group("and it is still attached", g ->
                // the top of the chain is nailed to its own bone, so a chain that had come off would
                // pass every check above and this one is what says it has not
                g.check("the first link is at the bone the animation has it at", ctx -> {
                    AnimDynamicsChain chain = chain(ctx);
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
                }));

        // ⚠️ A limit is authored on the node, not taken from the collider layer: a collider lives in
        // the level's collision world, which the editor preview does not have — and the preview is
        // where this is tuned by eye.
        s.group("a limit sphere pushes the tail out of the fox", g -> {
            // ⚠️⚠️ A CONTROL first, and a mutation sweep is what said so. The fox is animating, so
            // "the link moved" passes whether or not the ball did anything — a sphere placed in
            // entirely the wrong units survived this whole group once. So the same link is watched
            // over the same span of animation with nothing in its way, and the ball has to beat that
            // by a wide margin rather than merely beat zero.
            g.step("watch the middle link move on its own for a while", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                AnimDynamicsSim sim = sim(ctx);
                if (chain == null || sim == null || !chain.isBuilt() || chain.bodyCount() < 2) {
                    return;
                }
                ctx.put(LINK_BEFORE, new Vector3f(chain.body(1).position));
                ctx.put(SECONDS_BEFORE, sim.secondsApplied());
            });
            g.timeoutMs(30_000).waitUntil("…for exactly as long as the ball will get", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                AnimDynamicsChain chain = chain(ctx);
                Float before = ctx.get(SECONDS_BEFORE);
                if (sim == null || before == null) {
                    return false;
                }
                float span = sim.secondsApplied() - before;
                if (span > WINDOW_SECONDS * 1.5f && chain != null && chain.isBuilt() && chain.bodyCount() >= 2) {
                    // ⚠️ one long frame — a hitch on a loaded machine — overshot the window: the drift over it is not
                    // the drift over the ball's 0.2 s, so the control is taken again from here rather than kept
                    ctx.log("the control window came out " + span + " s long; taking it again");
                    ctx.put(LINK_BEFORE, new Vector3f(chain.body(1).position));
                    ctx.put(SECONDS_BEFORE, sim.secondsApplied());
                    return false;
                }
                return span >= WINDOW_SECONDS;
            });
            g.check("note how far that was", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                Vector3f before = ctx.get(LINK_BEFORE);
                if (chain == null || before == null || !chain.isBuilt() || chain.bodyCount() < 2) {
                    return false;
                }
                float drift = before.distance(chain.body(1).position);
                ctx.put(FREE_DRIFT, drift);
                ctx.log("with nothing in its way the middle link moved " + drift);
                return true;
            });
            // ⚠️⚠️ Centred on the MIDDLE LINK itself, not on the tail's tip bone. Centred on the tip
            // the middle link is already most of a radius away and stays outside whatever the ball
            // does; on the link it starts at distance zero, so it is either pushed out or it is not.
            g.step("put a ball exactly on the middle link", ctx -> {
                AnimDynamicsNode node = node(ctx);
                AnimDynamicsSim sim = sim(ctx);
                ModelPose pose = pose(ctx);
                Skeleton skeleton = skeleton(ctx);
                AnimDynamicsChain chain = chain(ctx);
                if (node == null || sim == null || pose == null || skeleton == null || chain == null
                        || !chain.isBuilt() || chain.bodyCount() < 2) {
                    return;
                }
                Vector3f resting = new Vector3f(chain.body(1).position);
                ctx.put(LINK_BEFORE, resting);
                int hip = skeleton.indexOf(FoxExample.TAIL_BLOCKER);
                if (hip < 0) {
                    return;
                }
                float perBlock = sim.modelUnitsPerBlock();
                // into the bone's own space, then out of model units and into the blocks the field is in
                Vector3f offset = new Matrix4f(pose.matrix(hip)).invert()
                        .transformPosition(new Vector3f(resting)).mul(1f / perBlock);
                float radius = ctx.<Float>get(BONE_LENGTH) * 0.6f / perBlock;
                node.setSphericalLimits(List.of(new AnimPhysSphericalLimit(FoxExample.TAIL_BLOCKER,
                        offset.x, offset.y, offset.z, radius, false)));
                ctx.put(BALL_RADIUS, radius);
                ctx.put(SECONDS_BEFORE, sim.secondsApplied());
                ctx.log("ball of " + radius + " blocks (" + radius * perBlock + " units) at "
                        + offset + " on " + FoxExample.TAIL_BLOCKER);
            });
            // ⚠️⚠️ Waited for by the SIM'S OWN TIME, not by settling for a number of milliseconds. Which
            // side of a step a settle falls on is not obvious from reading it — written one way this
            // waited a second and a half, written the other it waited a single frame, and the
            // difference is invisible until an assertion downstream reads a chain that has not moved.
            g.timeoutMs(30_000).waitUntil("the chain has had the same time to react to the ball",
                    ctx -> {
                        AnimDynamicsSim sim = sim(ctx);
                        Float before = ctx.get(SECONDS_BEFORE);
                        return sim != null && before != null && sim.secondsApplied() >= before + WINDOW_SECONDS;
                    });
            g.screenshot("12_tail_pushed_out");
            g.check("every link is outside the ball", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                AnimDynamicsSim sim = sim(ctx);
                ModelPose pose = pose(ctx);
                Skeleton skeleton = skeleton(ctx);
                AnimDynamicsNode node = node(ctx);
                if (chain == null || sim == null || pose == null || skeleton == null || node == null
                        || !chain.isBuilt() || node.sphericalLimits().isEmpty()) {
                    return false;
                }
                int hip = skeleton.indexOf(FoxExample.TAIL_BLOCKER);
                if (hip < 0) {
                    ctx.log("the fox has no " + FoxExample.TAIL_BLOCKER);
                    return false;
                }
                Vector3f centre = pose.matrix(hip).transformPosition(
                        new Vector3f(node.sphericalLimits().get(0).offset).mul(sim.modelUnitsPerBlock()));
                float radius = ctx.<Float>get(BALL_RADIUS) * sim.modelUnitsPerBlock();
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
            g.check("and the link it was dropped on was thrown clear, far beyond its own drift", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                AnimDynamicsSim sim = sim(ctx);
                Vector3f before = ctx.get(LINK_BEFORE);
                Float radius = ctx.get(BALL_RADIUS);
                Float free = ctx.get(FREE_DRIFT);
                if (chain == null || sim == null || !chain.isBuilt() || chain.bodyCount() < 2
                        || before == null || radius == null || free == null) {
                    return false;
                }
                float moved = before.distance(chain.body(1).position);
                float inUnits = radius * sim.modelUnitsPerBlock();
                ctx.log("the middle link moved " + moved + " from the centre of a ball of " + inUnits
                        + "; on its own, over the same span, it moved " + free);
                // ⚠️ Both sides against the BALL'S OWN RADIUS, not against each other. Written as a
                // ratio ("four times its free drift") this said nothing about the ball: how far the
                // chain drifts on its own is how far the ANIMATION carries it, which a stiffer
                // spring makes larger, while what the ball can do is capped at one radius. Turning
                // the stiffness up therefore broke the assertion without touching what it was
                // supposed to be checking — the two quantities do not even scale together.
                return moved > inUnits * 0.9f && free < inUnits * 0.9f;
            });
        });
    }

    // ---- reading the client's copy ----

    @Nullable
    private static AnimationBlueprintComponent abp(TestContext ctx) {
        StudioEntity subject = EsUiTest.studioEntity(ctx);
        ESEntityRuntime runtime = subject == null ? null : ESEntityRuntime.of(subject);
        if (runtime == null) {
            return null;
        }
        List<AnimationBlueprintComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(AnimationBlueprintComponent.class, found);
        }
        return found.isEmpty() ? null : found.get(0);
    }

    @Nullable
    private static AnimDynamicsNode node(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        return instance == null || instance.animDynamicsNodes().isEmpty()
                ? null : instance.animDynamicsNodes().get(0);
    }

    @Nullable
    private static AnimDynamicsSim sim(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        AnimDynamicsNode node = node(ctx);
        return node == null || instance == null ? null : node.sim(instance);
    }

    @Nullable
    private static AnimDynamicsChain chain(TestContext ctx) {
        AnimDynamicsSim sim = sim(ctx);
        return sim == null ? null : sim.chain();
    }

    /** Drives the blueprint's {@code TailAlpha}, the way a graph or a script would. */
    private static void setAlpha(TestContext ctx, float value) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return;
        }
        int slot = instance.binding().graph().params().slotOf(FoxExample.TAIL_ALPHA);
        if (slot >= 0) {
            instance.setFloat(slot, value);
        }
    }

    @Nullable
    private static ModelPose pose(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.modelPose();
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.poseSkeleton();
    }

    /** The rotation of a model matrix that may carry a scale, as a unit quaternion. */
    private static Quaternionf rotationOf(Matrix4f matrix) {
        Quaternionf dest = matrix.getUnnormalizedRotation(new Quaternionf());
        float length = dest.lengthSquared();
        return length > 1.0E-12f && Float.isFinite(length) ? dest.normalize() : dest.identity();
    }

    /** Where the last bone of the tail is, in the rig's own space. */
    @Nullable
    private static Vector3f tipPosition(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return null;
        }
        int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
        return tip < 0 ? null : pose.matrix(tip).getTranslation(new Vector3f());
    }

    /**
     * How long one tail bone is, in model units.
     *
     * <p>Every distance in this scenario is expressed as a fraction of it, because the fox's model
     * space is about eighty units tall and a threshold written in blocks would mean nothing here.
     */
    private static float boneLength(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return 0f;
        }
        int root = skeleton.indexOf(FoxExample.TAIL_ROOT);
        int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
        if (root < 0 || tip < 0) {
            return 0f;
        }
        Vector3f a = pose.matrix(root).getTranslation(new Vector3f());
        Vector3f b = pose.matrix(tip).getTranslation(new Vector3f());
        return a.distance(b) * 0.5f;
    }
}
