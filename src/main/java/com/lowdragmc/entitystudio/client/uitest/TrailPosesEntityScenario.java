package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.uitest.TrailPosesScenario.Sample;
import com.lowdragmc.entitystudio.client.uitest.TrailPosesScenario.Timed;
import com.lowdragmc.entitystudio.client.uitest.TrailPosesScenario.Variant;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.VanillaParticleHost;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A trail sampling between ticks on a real body (doc 27 §11): the player wearing the built-in player prefab, walking
 * and swinging, its blueprint evaluated with a crowd's on the animation workers, and an Ara Trail on its right hand
 * the way a notify or a script puts one there. Where {@code es_trail_poses} knows the truth between frames, this one
 * holds each frame against itself: the answer for a frame's own moment is where the frame placed the effect, the answer
 * for the frame before is where that frame placed it (the body has moved on since, interpolated between its ticks),
 * and each point of the trail lies between the frames around its own time. What keeping and answering costs is timed
 * on this body.
 */
@LDLRegisterClient(
        name = "es_trail_poses_entity",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TrailPosesEntityScenario implements UIScenario {

    private static final String CROWD = "es_trail_crowd";
    /** Enough bodies that a frame's evaluation is split over the workers: they take 32 and more. */
    private static final int CROWD_SIZE = 40;

    private static final String BONE = "hand_r";
    private static final int FPS = 30;
    /** Ticks after the effect starts before a frame is checked: the first frames have no frame before them. */
    private static final int SETTLE_TICKS = 3;

    private static final String FPS_WAS = "es_trail_poses_entity.fps";
    private static final String VSYNC_WAS = "es_trail_poses_entity.vsync";

    @Nullable
    private static volatile Run current;

    private static final Consumer<RenderFrameEvent.Post> CHECK = event -> {
        Run run = current;
        if (run != null && run.measuring) {
            run.frame();
        }
    };

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render", "fx")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effect stopped, nothing listening, the keys and the frame cap back", ctx -> {
            NeoForge.EVENT_BUS.unregister(CHECK);
            Run run = current;
            current = null;
            if (run != null && run.effect.getRuntime() != null) {
                run.effect.getRuntime().destroy(true);
            }
            if (ctx.mc().player != null) {
                HeldKeys.release(ctx.mc().player);
            }
            StudioProfiler.stop();
            Integer fps = ctx.get(FPS_WAS);
            Boolean vsync = ctx.get(VSYNC_WAS);
            if (fps != null) {
                ctx.mc().options.framerateLimit().set(fps);
            }
            if (vsync != null) {
                ctx.mc().options.enableVsync().set(vsync);
            }
        });
        s.teardownServer("the crowd gone, the player's body off", sc -> {
            List<Entity> crowd = new ArrayList<>();
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity.getTags().contains(CROWD)) {
                    crowd.add(entity);
                }
            }
            crowd.forEach(Entity::discard);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s body");
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.restoreCameraOnTeardown(s);

        s.setGameMode(GameType.CREATIVE)
                .server("the player on the ground facing south at noon, a crowd ahead in view", sc -> {
                    var player = sc.player();
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    var commands = sc.server().getCommands();
                    commands.performPrefixedCommand(source, "time set noon");
                    for (int i = 0; i < CROWD_SIZE; i++) {
                        double x = player.getX() - 8.75 + (i % 8) * 2.5;
                        double z = player.getZ() + 26 + (i / 8) * 2.5;
                        commands.performPrefixedCommand(
                                source,
                                String.format(
                                        Locale.ROOT,
                                        "summon minecraft:pig %.2f %.2f %.2f"
                                                + " {NoAI:1b,Silent:1b,Invulnerable:1b,Tags:[\"%s\"]}",
                                        x,
                                        player.getY(),
                                        z,
                                        CROWD));
                    }
                })
                .settleMs(400);
        // behind the player first: a body is animated where it is drawn, and the local player in first person is not
        s.step("behind the player, " + FPS + " frames a second", ctx -> {
            ctx.put(FPS_WAS, ctx.mc().options.framerateLimit().get());
            ctx.put(VSYNC_WAS, ctx.mc().options.enableVsync().get());
            ctx.mc().options.enableVsync().set(false);
            ctx.mc().options.framerateLimit().set(FPS);
            ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
        });
        EsUiTest.esCommand(s, "mount @e[tag=" + CROWD + "] body es:player");
        EsUiTest.esCommand(s, "mount @s body es:player skin");
        s.timeoutMs(15_000)
                .waitUntil("the player's body is built here and its blueprint runs", ctx -> {
                    AnimationBlueprintComponent animator = animator(ctx.mc().player);
                    return animator != null
                            && animator.instance() != null
                            && ctx.mc().player.onGround();
                })
                .timeoutMs(15_000)
                .waitUntil("the crowd's bodies are built here too", ctx -> crowd(ctx) >= CROWD_SIZE - 4)
                .settleMs(1000);

        s.step("a trail on the right hand, the player walking and swinging", ctx -> {
            LocalPlayer player = ctx.mc().player;
            PrefabInstance tree = IESEntity.of(player).esInstance(ESMount.BODY);
            ESObject body = tree.root();
            // as a notify or a script finds the bone: the pose the body is animated by
            PoseSourceComponent source = body.getComponentInParent(PoseSourceComponent.class);
            FxAnchor anchor = new BoneAnchor(new PoseBoneLocator(source), BONE, tree.host(), body);
            ctx.require("the hand is somewhere", anchor.world(new Matrix4f(), ClientFrames.partialTicks()));
            Run run = new Run(player, anchor);
            run.effect = new PhotonFxExecutor(
                    TrailPosesScenario.trail(true, Variant.ARA_FIXED_RATE.mode), ctx.mc().level, anchor, true);
            run.effect.start();
            run.from = player.position();
            run.startTick = VanillaParticleHost.INSTANCE.tickCount();
            HeldKeys.hold(player, 1f, 0f, false);
            StudioProfiler.start();
            current = run;
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderFrameEvent.Post.class, CHECK);
            run.measuring = true;
        });
        s.waitMs(3000);

        s.step("each frame answered as it was drawn, and the trail between the frames", ctx -> {
            Run run = current;
            run.measuring = false;
            StudioProfiler.Sample sample = StudioProfiler.sampleAndReset();
            StudioProfiler.stop();
            HeldKeys.release(ctx.mc().player);
            run.measure(ctx, sample);
        });

        s.step("what keeping a frame and answering a moment cost on this body", ctx -> current.cost(ctx));
    }

    @Nullable
    private static AnimationBlueprintComponent animator(@Nullable LocalPlayer player) {
        PrefabInstance instance = player == null ? null : IESEntity.of(player).esInstance(ESMount.BODY);
        return instance == null ? null : instance.root().getComponent(AnimationBlueprintComponent.class);
    }

    /** The crowd's bodies built on this client, their blueprints running. */
    private static int crowd(TestContext ctx) {
        int count = 0;
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            PrefabInstance instance =
                    entity instanceof Pig ? IESEntity.of(entity).esInstance(ESMount.BODY) : null;
            AnimationBlueprintComponent animator =
                    instance == null ? null : instance.root().getComponent(AnimationBlueprintComponent.class);
            if (animator != null && animator.instance() != null) {
                count++;
            }
        }
        return count;
    }

    private static float turnBetween(Quaternionf a, Quaternionf b) {
        Quaternionf d = a.difference(b, new Quaternionf());
        // not angle(): its acos of w cannot tell a turn below about 0.001 from none
        return (float) (2 * Math.atan2(Math.sqrt(d.x * d.x + d.y * d.y + d.z * d.z), Math.abs(d.w)));
    }

    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    /** A frame drawn: its moment on the host's clock, where it placed the effect, and where the trail's tip was. */
    private record Frame(double time, Vector3f root, Quaternionf turn, Vector3f tip) {}

    private static final class Run {
        final LocalPlayer player;
        final FxAnchor anchor;
        PhotonFxExecutor effect;
        Vec3 from;
        long startTick;
        volatile boolean measuring;

        final List<Frame> frames = new ArrayList<>();
        int checked;
        int nowAnswered;
        float nowOff;
        float nowTurn;
        int backAsked;
        int backAnswered;
        float backOff;
        float backTurn;
        float tolerance = 1e-4f;

        Run(LocalPlayer player, FxAnchor anchor) {
            this.player = player;
            this.anchor = anchor;
        }

        void frame() {
            if (effect.getRuntime() == null) {
                return;
            }
            // a swing lasts six ticks: swung again whenever the last has ended
            if (!player.swinging) {
                player.swing(InteractionHand.MAIN_HAND);
            }
            IFXObject root = effect.getRuntime().root;
            long tick = VanillaParticleHost.INSTANCE.tickCount();
            float partialTicks = ClientFrames.partialTicks();
            Frame frame = new Frame(
                    tick + (double) partialTicks,
                    new Vector3f(root.transform().position()),
                    new Quaternionf(root.transform().rotation()),
                    new Vector3f(TrailPosesScenario.emitter(effect).transform().position()));
            Frame before = frames.isEmpty() ? null : frames.getLast();
            frames.add(frame);
            if (tick - startTick < SETTLE_TICKS) {
                return;
            }
            // a float position this far out is only so precise; the answer is worked out apart from it
            float far = Math.max(Math.abs(frame.root.x), Math.max(Math.abs(frame.root.y), Math.abs(frame.root.z)));
            tolerance = Math.max(tolerance, 1e-4f + 4 * Math.ulp(far));
            checked++;
            Vector3f position = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            if (effect.sampleRootPose(root, partialTicks, position, rotation)) {
                nowAnswered++;
                nowOff = Math.max(nowOff, position.distance(frame.root));
                nowTurn = Math.max(nowTurn, turnBetween(rotation, frame.turn));
            }
            if (before != null && frame.time - before.time > 1e-3) {
                backAsked++;
                if (effect.sampleRootPose(root, (float) (before.time - tick), position, rotation)) {
                    backAnswered++;
                    backOff = Math.max(backOff, position.distance(before.root));
                    backTurn = Math.max(backTurn, turnBetween(rotation, before.turn));
                }
            }
        }

        void measure(TestContext ctx, StudioProfiler.Sample sample) {
            double moved = player.position().distanceTo(from);
            float tipPath = 0f;
            for (int i = 1; i < frames.size(); i++) {
                tipPath += frames.get(i).tip.distance(frames.get(i - 1).tip);
            }
            double span = frames.size() < 2 ? 1 : frames.getLast().time - frames.getFirst().time;
            float tickMotion = (float) (tipPath / span);
            float near = 0.1f * tickMotion;

            // Each point against the frames around its own time, the tip's path between them taken as a line: a clock a
            // tick off misses it by a tick's motion. The trail's arc bulges from that line, by little in most frames;
            // where the arm turns far in one frame (a swing starting again) by up to a third of the line, a turn of
            // 120 degrees: past that the answer is refused and the trail draws the line.
            List<Double> times = new ArrayList<>();
            for (Frame frame : frames) {
                times.add(frame.time);
            }
            List<Sample> samples = TrailPosesScenario.samples(effect, Variant.ARA_FIXED_RATE);
            List<Float> misses = new ArrayList<>();
            StringBuilder far = new StringBuilder();
            int held = 0;
            int outside = 0;
            for (int i = 0; i < samples.size() - 1; i++) {
                Sample point = samples.get(i);
                if (!Timed.takenAtAFrame(point.time(), times)) {
                    held++;
                    continue;
                }
                Vector3f between = between(point.time());
                if (between != null) {
                    float miss = point.position().distance(between);
                    misses.add(miss);
                    if (miss > near) {
                        outside += miss > near + chord / 3 ? 1 : 0;
                        far.append(String.format(
                                " [at %.3f off %.4f, the frames %.3f apart moved %.4f]",
                                point.time(), miss, chordSpan, chord));
                    }
                }
            }
            misses.sort(Float::compare);
            int within = 0;
            for (float miss : misses) {
                within += miss <= near ? 1 : 0;
            }
            float median = misses.isEmpty() ? Float.NaN : misses.get(misses.size() / 2);
            float worst = misses.isEmpty() ? Float.NaN : misses.getLast();

            String line = String.format(
                    "[es_trail_poses_entity] %d frames, %d checked; now answered %d, off %.6f turned %.6f; the frame"
                            + " before answered %d / %d, off %.6f turned %.6f (tolerance %.6f); trail points %d, %d at"
                            + " a frame: off the frames around their time median %.4f worst %.4f, %d within %.4f (the"
                            + " tip moves %.4f a tick); %d taken at the tick; the body walked %.2f; workers %d,"
                            + " %.1f animators a frame, waited %.4f ms a frame; the points further off:%s",
                    frames.size(),
                    checked,
                    nowAnswered,
                    nowOff,
                    nowTurn,
                    backAnswered,
                    backAsked,
                    backOff,
                    backTurn,
                    tolerance,
                    samples.size(),
                    misses.size(),
                    median,
                    worst,
                    within,
                    near,
                    tickMotion,
                    held,
                    moved,
                    ESAnimParallel.workerCount(),
                    sample.animatorsPerFrame(),
                    sample.waitMsPerFrame(),
                    far);
            EntityStudio.LOGGER.info(line);
            ctx.log(line);

            ctx.require("frames were checked", checked > 20);
            ctx.check(
                    "the crowd and the body were evaluated on the workers",
                    ESAnimParallel.workerCount() > 0 && sample.animatorsPerFrame() >= 32 && sample.waitMsPerFrame() > 0,
                    "workers, >= 32 animators, a wait > 0",
                    ESAnimParallel.workerCount() + ", " + sample.animatorsPerFrame() + ", " + sample.waitMsPerFrame());
            ctx.check("the body walked on", moved > 1, "> 1", moved);
            ctx.check("the hand swung", tickMotion > 0.05f, "> 0.05 a tick", tickMotion);
            ctx.check(
                    "a frame's own moment is where it placed the effect",
                    nowAnswered == checked && nowOff < tolerance && nowTurn < 1e-4f,
                    checked + " answered, < " + tolerance + ", < 1e-4 rad",
                    nowAnswered + " answered, " + nowOff + ", " + nowTurn);
            ctx.check(
                    "the frame before's moment is where that frame placed it, the body moved on since",
                    backAnswered == backAsked && backAsked > 20 && backOff < tolerance && backTurn < 1e-4f,
                    backAsked + " answered, < " + tolerance + ", < 1e-4 rad",
                    backAnswered + " answered, " + backOff + ", " + backTurn);
            ctx.check(
                    "the points taken at a frame lie between the frames around their own time",
                    misses.size() > 20 && median <= near && outside == 0,
                    "median <= " + near + ", none past a third of its frames' line",
                    median + ", " + outside + " of " + misses.size() + " past");
        }

        /** The frames around the last {@link #between}: how far apart in ticks, and how far the tip went. */
        private double chordSpan;

        private float chord;

        /** The tip at {@code time} on the line between the frames around it; null outside them. */
        @Nullable
        private Vector3f between(double time) {
            for (int i = 1; i < frames.size(); i++) {
                Frame a = frames.get(i - 1);
                Frame b = frames.get(i);
                if (a.time <= time + 1e-4 && time <= b.time + 1e-4) {
                    double span = b.time - a.time;
                    chordSpan = span;
                    chord = a.tip.distance(b.tip);
                    float f = span < 1e-6 ? 1f : (float) Math.max(0, Math.min(1, (time - a.time) / span));
                    return new Vector3f(a.tip).lerp(b.tip, f);
                }
            }
            return null;
        }

        void cost(TestContext ctx) {
            // warmed well past where the JIT compiles it, as it is in a game that has been running a while
            int warm = 30_000;
            int n = 20_000;
            float partialTicks = ClientFrames.partialTicks();
            TransformChain chain = new TransformChain();
            for (int i = 0; i < warm; i++) {
                anchor.chain(chain, partialTicks);
            }
            long bytes = allocated();
            long started = System.nanoTime();
            for (int i = 0; i < n; i++) {
                anchor.chain(chain, partialTicks);
            }
            double keepUs = (System.nanoTime() - started) / 1000.0 / n;
            double keepBytes = (allocated() - bytes) / (double) n;

            IFXObject root = effect.getRuntime().root;
            Vector3f position = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            // between the two newest frames kept
            float between = partialTicks - 0.3f;
            int answered = 0;
            for (int i = 0; i < warm; i++) {
                effect.sampleRootPose(root, between, position, rotation);
            }
            bytes = allocated();
            started = System.nanoTime();
            for (int i = 0; i < n; i++) {
                answered += effect.sampleRootPose(root, between, position, rotation) ? 1 : 0;
            }
            double answerUs = (System.nanoTime() - started) / 1000.0 / n;
            double answerBytes = (allocated() - bytes) / (double) n;

            String line = String.format(
                    "[es_trail_poses_entity] on the player's body, %d links to the hand: keeping a frame %.3f us,"
                            + " %.1f bytes; answering a moment between frames %.3f us, %.1f bytes (%d / %d answered)",
                    chain.size(), keepUs, keepBytes, answerUs, answerBytes, answered, n);
            EntityStudio.LOGGER.info(line);
            ctx.log(line);
            ctx.check("a moment between frames is answered", answered == n, n, answered);
            ctx.check("keeping a frame allocates nothing", keepBytes < 1, "< 1 byte", keepBytes);
            ctx.check("answering a moment allocates nothing", answerBytes < 1, "< 1 byte", answerBytes);
        }
    }
}
