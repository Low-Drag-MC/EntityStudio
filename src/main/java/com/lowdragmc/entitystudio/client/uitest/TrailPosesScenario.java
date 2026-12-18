package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.fx.VanillaParticleHost;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.aratrail.AraTrailEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.trail.TrailEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TrailHistoryWindow;
import com.lowdragmc.photon.client.gameobject.particle.TrailParticle;
import com.lowdragmc.photon.client.gameobject.particle.TrailPoseSampler;
import com.lowdragmc.photon.client.gameobject.particle.TrailSamplingMode;
import com.lowdragmc.photon.client.gameobject.particle.aratrail.AraTrailParticle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A trail sampling between ticks on a bone swung fast (doc 27 §11), in a running client: the executor answers Photon's
 * {@code sampleRootPose} from the frames it drew, and the trail lies on the arc the blade makes. Each trail is run
 * beside the same one on an executor that only places the effect each frame (what every executor did before), the
 * measure: its points sit on the lines from one frame's pose to the next. An Ara Trail sampling at a fixed rate and by
 * the frame, and a plain Trail at a fixed rate.
 *
 * <p>The arm is posed every frame from the effect host's own clock by functions of it, so where the blade truly was at
 * any moment a sample stands for is known exactly. Each point is held both against the blade's path, whenever along it,
 * and against where the blade was at the point's own time as Photon keeps it (an Ara point's life, a Trail sample's
 * stamp), so a clock of ES's a tick off Photon's would show. Run at 30 and at 60 frames a second.
 */
@LDLRegisterClient(
        name = "es_trail_poses",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TrailPosesScenario implements UIScenario {

    private static final float UPPER_ARM = 1.0f;
    private static final float FOREARM = 0.9f;
    private static final float BLADE = 1.2f;
    private static final float SHOULDER = 1.5f;
    /** Photon's own default rate: three samples a tick. */
    private static final float RATE = 60f;
    /** How long a point of the trail lives, in seconds: the stretch of the swing each measurement covers. */
    private static final float LIFE = 1.5f;

    private static final String RUN = "es_trail_poses.run";
    private static final String FPS_WAS = "es_trail_poses.fps";
    private static final String VSYNC_WAS = "es_trail_poses.vsync";

    @Nullable
    private static volatile Run current;

    /** Poses the arm for the frame about to be drawn, after the animation pass and before anything is drawn. */
    private static final Consumer<RenderFrameEvent.Pre> POSE = event -> {
        Run run = current;
        if (run != null) {
            run.lastFrameClock = clockNow();
            run.arm.pose(run.lastFrameClock);
            if (run.measuring) {
                run.frameClocks.add(run.lastFrameClock);
            }
        }
    };

    /** Once the frame is drawn, the root where it was placed and the answer for a moment a tick back. */
    private static final Consumer<RenderFrameEvent.Post> CHECK = event -> {
        Run run = current;
        if (run != null && run.measuring) {
            run.checkFrame();
        }
    };

    /** Which trail, and how it samples. */
    enum Variant {
        ARA_FIXED_RATE("Ara Trail, Fixed Rate", true, TrailSamplingMode.FixedRate),
        ARA_FRAME("Ara Trail, Frame", true, TrailSamplingMode.Frame),
        TRAIL_FIXED_RATE("Trail, Fixed Rate", false, TrailSamplingMode.FixedRate);

        final String label;
        final boolean ara;
        final TrailSamplingMode mode;

        Variant(String label, boolean ara, TrailSamplingMode mode) {
            this.label = label;
            this.ara = ara;
            this.mode = mode;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render", "fx")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effects stopped, the arm taken away, nothing listening", ctx -> {
            NeoForge.EVENT_BUS.unregister(POSE);
            NeoForge.EVENT_BUS.unregister(CHECK);
            Run run = current;
            current = null;
            if (run != null) {
                run.stopEffects();
                LocalPrefabs.destroy(run.tree);
            }
        });
        s.teardown("the frame cap as it was", ctx -> {
            Integer fps = ctx.get(FPS_WAS);
            Boolean vsync = ctx.get(VSYNC_WAS);
            if (fps != null) {
                ctx.mc().options.framerateLimit().set(fps);
            }
            if (vsync != null) {
                ctx.mc().options.enableVsync().set(vsync);
            }
        });

        s.settleMs(1000).step("an arm swinging a blade in front of the camera, posed by the host's clock", ctx -> {
            ctx.put(FPS_WAS, ctx.mc().options.framerateLimit().get());
            ctx.put(VSYNC_WAS, ctx.mc().options.enableVsync().get());
            ctx.mc().options.enableVsync().set(false);
            Run run = new Run(VanillaParticleHost.INSTANCE.tickCount());
            Vec3 eye = ctx.mc().player.getEyePosition();
            Vec3 look = ctx.mc().player.getLookAngle();
            Vec3 ahead = new Vec3(look.x, 0, look.z).normalize();
            // the arm sweeps in its own y-z plane: turned so that plane faces the camera
            Quaternionf facing = new Quaternionf().rotationY((float) Math.atan2(-ahead.z, ahead.x));
            run.tree = LocalPrefabs.spawn(
                    ctx.mc().level, run.arm.rig, eye.add(ahead.scale(9)).subtract(0, SHOULDER, 0), facing, null);
            run.arm.bind();
            run.placement = run.tree.hostToWorld(new Matrix4f(), 1f);
            run.lastFrameClock = clockNow();
            run.arm.pose(run.lastFrameClock);
            current = run;
            ctx.put(RUN, run);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderFrameEvent.Pre.class, POSE);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderFrameEvent.Post.class, CHECK);

            // the arm worked out by hand is the arm the anchor reads
            Matrix4f anchored = new Matrix4f();
            ctx.require("the hand bone is somewhere", run.anchor().world(anchored, ClientFrames.partialTicks()));
            double clock = run.lastFrameClock;
            Vector3f expected = run.arm.hand(run.placement, clock).getTranslation(new Vector3f());
            float off = anchored.getTranslation(new Vector3f()).distance(expected);
            ctx.check("the arm worked out by hand is where the anchor finds the hand", off < 1e-3f, "< 1e-3", off);
        });

        for (int fps : new int[] {30, 60}) {
            s.step(fps + " fps: each trail on two executors, and one sampling by the tick", ctx -> {
                ctx.mc().options.framerateLimit().set(fps);
                Run run = ctx.get(RUN);
                run.startEffects(ctx.mc().level);
            });
            s.waitMs(2600);
            s.step(fps + " fps: the trails on the arc, the others on the lines between frames", ctx -> {
                Run run = ctx.get(RUN);
                run.measuring = false;
                run.measure(ctx, fps);
            });
        }

        s.step("an effect sampling by the tick never asks, and nothing is kept for it", ctx -> {
            Run run = ctx.get(RUN);
            ctx.check(
                    "the Tick effect's anchor was never asked for its links",
                    run.tickAnchor.chains == 0,
                    0,
                    run.tickAnchor.chains);
            ctx.check(
                    "the Fixed Rate effect's was, a frame at a time",
                    run.oursAnchor.chains > 0,
                    "> 0",
                    run.oursAnchor.chains);
        });

        s.step("only its own root, and only while it follows in full", ctx -> {
            Run run = ctx.get(RUN);
            Pair pair = run.pairs.get(Variant.ARA_FIXED_RATE);
            IFXObject root = pair.ours.getRuntime().root;
            Vector3f position = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            IFXObject other = emitter(pair.ours);
            ctx.check(
                    "another object of the effect is not answered",
                    !pair.ours.sampleRootPose(other, 0f, position, rotation),
                    false,
                    true);
            ctx.check(
                    "another effect's root is not answered",
                    !pair.ours.sampleRootPose(pair.before.getRuntime().root, 0f, position, rotation),
                    false,
                    true);
            pair.ours.setFollow(0.5f);
            ctx.check(
                    "an effect following only in part is not answered",
                    !pair.ours.sampleRootPose(root, 0f, position, rotation),
                    false,
                    true);
            pair.ours.setFollow(1f);
        });

        // An editor's preview draws its particles at the tick while it is paused: a frame Photon asks about before the
        // executor's own frame callback is kept at the partial ticks Photon draws with, or the answer for "now" is for
        // a moment that frame is not.
        s.step("in a paused preview, the frame asked about first is kept at the moment it is drawn", ctx -> {
            TrackedDummyWorld level = new TrackedDummyWorld();
            PreviewPhotonFx preview = PreviewPhotonFx.attach(level);
            Matrix4f at = new Matrix4f().translation(1.25f, 2.5f, -3.75f);
            FxAnchor still = new FxAnchor() {
                @Override
                public boolean world(Matrix4f dest, float partialTicks) {
                    dest.set(at);
                    return true;
                }

                @Override
                public boolean alive() {
                    return true;
                }
            };
            PhotonFxExecutor playing = new PhotonFxExecutor(trail(Variant.ARA_FIXED_RATE), level, still, true);
            PhotonFxExecutor paused = new PhotonFxExecutor(trail(Variant.ARA_FIXED_RATE), level, still, true);
            try {
                Vector3f position = new Vector3f();
                Quaternionf rotation = new Quaternionf();
                float partialTicks = ClientFrames.partialTicks();
                playing.start();
                ctx.require(
                        "the effect plays in the preview", playing.getRuntime().getHost() == preview.particles());
                boolean answered = playing.sampleRootPose(playing.getRuntime().root, partialTicks, position, rotation);
                ctx.check(
                        "playing, now at the frame's partial ticks is the frame",
                        answered && position.distance(1.25f, 2.5f, -3.75f) < 1e-5f,
                        "answered, at the anchor",
                        answered + ", " + position);

                preview.particles().pause();
                paused.start();
                answered = paused.sampleRootPose(paused.getRuntime().root, 0f, position, rotation);
                ctx.log("paused preview: the game's partial ticks " + partialTicks + ", answered " + answered + " at "
                        + position);
                ctx.check(
                        "paused, now at the tick the preview draws is the frame",
                        answered && position.distance(1.25f, 2.5f, -3.75f) < 1e-5f,
                        "answered, at the anchor",
                        answered + ", " + position);
            } finally {
                for (PhotonFxExecutor executor : new PhotonFxExecutor[] {playing, paused}) {
                    if (executor.getRuntime() != null) {
                        executor.getRuntime().destroy(true);
                    }
                }
            }
        });
    }

    private static double clockNow() {
        return VanillaParticleHost.INSTANCE.tickCount() + (double) ClientFrames.partialTicks();
    }

    static FXObject emitter(FXEffectExecutor executor) {
        for (IFXObject object : executor.getRuntime().objects.values()) {
            if (object instanceof AraTrailEmitter || object instanceof TrailEmitter) {
                return (FXObject) object;
            }
        }
        throw new IllegalStateException("no trail in the effect");
    }

    private static Object field(Class<?> owner, String name, Object of) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(of);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A point of a trail, and the moment it stands for on the host's clock, as Photon keeps it. */
    record Sample(Vector3f position, double time) {}

    /**
     * The trail's points, read off its particle (Photon keeps it to the emitter), each with its own time: an Ara point's
     * life is its lifetime less its age, a Trail sample is stamped on the trail's clock, whose start of the tick is the
     * host's tick. The newest comes last.
     */
    static List<Sample> samples(FXEffectExecutor executor, Variant variant) {
        long tick = VanillaParticleHost.INSTANCE.tickCount();
        List<Sample> out = new ArrayList<>();
        FXObject emitter = emitter(executor);
        if (variant.ara) {
            AraTrailParticle trail = (AraTrailParticle) field(AraTrailEmitter.class, "trailParticle", emitter);
            float lifetime = (float) field(AraTrailParticle.class, "lifeTime", trail);
            for (AraTrailParticle.Point point : trail.getPoints()) {
                out.add(new Sample(new Vector3f(point.position), tick + 20.0 * (point.life - lifetime)));
            }
        } else {
            TrailParticle trail = (TrailParticle) field(TrailEmitter.class, "trailParticle", emitter);
            TrailHistoryWindow history = trail.getHistory();
            float start = (float) field(TrailParticle.class, "frameStartClock", trail);
            float span = history.clock() - start;
            for (int i = 0; i < history.size(); i++) {
                out.add(new Sample(
                        history.samplePosition(i, new Vector3f()), tick + (history.sampleTime(i) - start) / span));
            }
        }
        return out;
    }

    static FX trail(Variant variant) {
        return trail(variant.ara, variant.mode);
    }

    static FX trail(boolean ara, TrailSamplingMode mode) {
        FX fx = new FX();
        FXObject blade;
        if (ara) {
            AraTrailEmitter emitter = new AraTrailEmitter();
            emitter.config.samplingMode = mode;
            emitter.config.sampleRate = RATE;
            emitter.config.minDistance = 0.001f;
            emitter.config.thickness = 0.1f;
            emitter.config.time = LIFE;
            emitter.config.setDuration(1_000_000);
            emitter.config.setLooping(true);
            blade = emitter;
        } else {
            TrailEmitter emitter = new TrailEmitter();
            emitter.config.setSamplingMode(mode);
            emitter.config.setSampleRate(RATE);
            emitter.config.setMinVertexDistance(0.001f);
            emitter.config.setTime((int) (LIFE * 20));
            emitter.config.setDuration(1_000_000);
            emitter.config.setLooping(true);
            blade = emitter;
        }
        blade.setName("blade");
        // the trail is drawn by the blade's tip: out along it from the hand
        blade.transform().localPosition(new Vector3f(0f, 0f, -BLADE));
        fx.getFxData().objects().add(blade);
        return fx;
    }

    /** Logs the pose sampler's asks: Ara Trail and Trail emitters take one each, falling back to the root. */
    static void logAsks(FXObject emitter, List<Ask> asks, Run run) {
        TrailPoseSampler sampler = (partialTicks, position, rotation) -> {
            boolean answered = TrailPoseSampler.fromRoot(emitter, partialTicks, position, rotation);
            double time = VanillaParticleHost.INSTANCE.tickCount() + (double) partialTicks;
            asks.add(new Ask(
                    time,
                    partialTicks < 0f,
                    FrameTime.tickInProgress() != FrameTime.NO_TICK,
                    time > run.lastFrameClock + 1e-4,
                    answered ? new Vector3f(position) : null));
            return answered;
        };
        if (emitter instanceof AraTrailEmitter ara) {
            ara.setPoseSampler(sampler);
        } else {
            ((TrailEmitter) emitter).setPoseSampler(sampler);
        }
    }

    /** The worst and the mean distance from each point to the path. */
    record Off(float max, float mean) {
        static Off of(List<Vector3f> points, Vector3f[] path) {
            float max = 0f, sum = 0f;
            for (Vector3f point : points) {
                float d = offPath(point, path);
                max = Math.max(max, d);
                sum += d;
            }
            return new Off(max, points.isEmpty() ? 0f : sum / points.size());
        }

        @Override
        public String toString() {
            return String.format("max %.4f mean %.4f", max, mean);
        }
    }

    /**
     * How far the points are from where the blade was at each one's own time: the median, the worst, and how many are
     * within {@code near}; and the same for the points the tick took past the newest frame drawn, which Photon holds at
     * that frame's pose (no frame has reached their moment yet, so nothing answers for it). The newest point is left
     * out, as Photon draws it at the frame's pose.
     */
    record Timed(float median, float max, int within, int of, float heldMedian, int held) {
        static Timed of(List<Sample> samples, DoubleFunction<Vector3f> truth, float near, List<Double> frames) {
            List<Float> misses = new ArrayList<>();
            List<Float> heldMisses = new ArrayList<>();
            for (int i = 0; i < samples.size() - 1; i++) {
                Sample sample = samples.get(i);
                float miss = sample.position.distance(truth.apply(sample.time));
                (takenAtAFrame(sample.time, frames) ? misses : heldMisses).add(miss);
            }
            misses.sort(Float::compare);
            heldMisses.sort(Float::compare);
            int within = 0;
            for (float miss : misses) {
                if (miss <= near) {
                    within++;
                }
            }
            return new Timed(
                    misses.isEmpty() ? Float.NaN : misses.get(misses.size() / 2),
                    misses.isEmpty() ? Float.NaN : misses.getLast(),
                    within,
                    misses.size(),
                    heldMisses.isEmpty() ? Float.NaN : heldMisses.get(heldMisses.size() / 2),
                    heldMisses.size());
        }

        /**
         * A sample is taken at the first frame or tick at or after its moment. Taken at a frame, that frame is the
         * newest and the moment lies before it; taken at the tick (its moment is the tick's start or before it, and no
         * frame came between), no frame has reached it.
         */
        static boolean takenAtAFrame(double time, List<Double> frames) {
            double tick = Math.ceil(time - 1e-3);
            for (double frame : frames) {
                if (frame >= time - 1e-4) {
                    return frame <= tick + 1e-4;
                }
            }
            return false;
        }

        @Override
        public String toString() {
            return String.format(
                    "median %.4f, worst %.4f, %d / %d near; %d taken at the tick past the newest frame, median %.4f",
                    median, max, within, of, held, heldMedian);
        }
    }

    static float offPath(Vector3f point, Vector3f[] path) {
        float nearest = Float.MAX_VALUE;
        Vector3f along = new Vector3f();
        Vector3f from = new Vector3f();
        for (int i = 1; i < path.length; i++) {
            Vector3f a = path[i - 1];
            along.set(path[i]).sub(a);
            float length = along.lengthSquared();
            float f = length < 1e-12f
                    ? 0f
                    : Math.max(0f, Math.min(1f, from.set(point).sub(a).dot(along) / length));
            nearest = Math.min(nearest, from.set(a).fma(f, along).distance(point));
        }
        return nearest;
    }

    static List<Vector3f> midpoints(List<Vector3f> points) {
        List<Vector3f> out = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            out.add(new Vector3f(points.get(i - 1)).add(points.get(i)).mul(0.5f));
        }
        return out;
    }

    static List<Vector3f> positions(List<Sample> samples) {
        List<Vector3f> out = new ArrayList<>();
        for (Sample sample : samples) {
            out.add(sample.position);
        }
        return out;
    }

    /** An arm of three joints, posed at any time by functions of it: the truth of where the hand is then. */
    private static final class Arm implements IPoseSource {
        final Skeleton skeleton = new Skeleton(
                new Joint[] {
                    new Joint("root", -1), new Joint("shoulder", 0), new Joint("elbow", 1), new Joint("hand", 2)
                },
                new LocalPose(4));
        final LocalPose local = new LocalPose(4);
        final ModelPose pose = new ModelPose(4);
        final ESObject rig = new ESObject("TrailRig");
        final ESObject hand = new ESObject("Hand");
        final long start;
        int version;

        Arm(long start) {
            this.start = start;
            rig.addChild(hand);
        }

        void bind() {
            hand.transform().bindToJoint(this, 3);
        }

        // the whole arm back and forth in 16 ticks, the elbow on its own beat, the body turning under it
        static double shoulder(double t) {
            return 2.6 * Math.sin(2 * Math.PI * t / 16);
        }

        static double elbow(double t) {
            return 0.4 + 0.8 * Math.sin(2 * Math.PI * t / 10);
        }

        static double turn(double t) {
            return 0.3 * Math.sin(2 * Math.PI * t / 40);
        }

        void pose(double clock) {
            double t = clock - start;
            rig.transform().localRotation().rotationY((float) turn(t));
            local.identity();
            local.setTranslation(1, 0f, SHOULDER, 0f);
            turn(1, new Quaternionf().rotationX((float) shoulder(t)));
            local.setTranslation(2, 0f, 0f, -UPPER_ARM);
            turn(2, new Quaternionf().rotationX((float) elbow(t)));
            local.setTranslation(3, 0f, 0f, -FOREARM);
            pose.computeFrom(skeleton, local);
            version++;
        }

        private void turn(int joint, Quaternionf q) {
            local.setRotation(joint, q.x, q.y, q.z, q.w);
        }

        /** The hand at {@code clock}, worked out directly: where the arm stands, its turn, then each joint. */
        Matrix4f hand(Matrix4fc placement, double clock) {
            double t = clock - start;
            return new Matrix4f(placement)
                    .rotateY((float) turn(t))
                    .translate(0f, SHOULDER, 0f)
                    .rotateX((float) shoulder(t))
                    .translate(0f, 0f, -UPPER_ARM)
                    .rotateX((float) elbow(t))
                    .translate(0f, 0f, -FOREARM);
        }

        Vector3f tip(Matrix4fc placement, double clock) {
            return hand(placement, clock).transformPosition(new Vector3f(0f, 0f, -BLADE));
        }

        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Override
        public ModelPose modelPose() {
            return pose;
        }

        @Override
        public ESObject poseRoot() {
            return rig;
        }

        @Override
        public int poseVersion() {
            return version;
        }
    }

    /** An anchor counting how often it is asked for its links: what keeping frames for a trail costs. */
    static final class Counting implements FxAnchor {
        final FxAnchor inner;
        int chains;

        Counting(FxAnchor inner) {
            this.inner = inner;
        }

        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            return inner.world(dest, partialTicks);
        }

        @Override
        public boolean chain(TransformChain dest, float partialTicks) {
            chains++;
            return inner.chain(dest, partialTicks);
        }

        @Override
        public boolean alive() {
            return inner.alive();
        }
    }

    /**
     * The executor as every one was before Photon could ask: the root placed at the anchor each frame, no answer
     * between, so the trail interpolates between the poses it saw.
     */
    static final class FrameOnly extends FXEffectExecutor {
        private final FxAnchor anchor;
        private final Matrix4f world = new Matrix4f();

        FrameOnly(FX fx, Level level, FxAnchor anchor) {
            super(fx, level);
            this.anchor = anchor;
        }

        @Override
        public void start() {
            runtime = fx.createRuntime();
            place(runtime.getRoot(), ClientFrames.partialTicks());
            runtime.emit(this, 0);
        }

        @Override
        public void updateFXObjectFrame(IFXObject fxObject, float partialTicks) {
            if (runtime != null && fxObject == runtime.root) {
                place(fxObject, partialTicks);
            }
        }

        private void place(IFXObject root, float partialTicks) {
            if (anchor.world(world, partialTicks)) {
                Vector3f position = new Vector3f();
                Quaternionf orientation = new Quaternionf();
                FxAnchor.place(world, offset, rotation, position, orientation);
                root.updatePos(position);
                root.updateRotation(orientation);
            }
        }
    }

    /** One ask of the trail's: when for, from where, and what it was told. */
    record Ask(double time, boolean negative, boolean inTick, boolean ahead, @Nullable Vector3f answer) {}

    /** One trail on ours and on the frame-only executor. */
    private static final class Pair {
        PhotonFxExecutor ours;
        FrameOnly before;
        final List<Ask> asks = new ArrayList<>();
    }

    /** Ticks after the effects start before a frame is checked: the first frames have nothing a tick back. */
    private static final int SETTLE_TICKS = 3;

    private static final class Run {
        final Arm arm;
        PrefabInstance tree;
        Matrix4f placement;
        double lastFrameClock;
        volatile boolean measuring;

        final Map<Variant, Pair> pairs = new EnumMap<>(Variant.class);
        /** The host's clock at each frame drawn while measuring. */
        final List<Double> frameClocks = new ArrayList<>();

        PhotonFxExecutor ticked;
        Counting oursAnchor;
        Counting tickAnchor;

        int drawn;
        int frames;
        long startTick;
        int frameAnswered;
        float frameOff;
        float frameTurnOff;
        /**
         * How near the answer for a frame is held to where it placed the root: the one is worked out from an origin near
         * the arm and the other from the level's zero, so they part by a float's step out where the arm stands.
         */
        float frameTolerance = 1e-4f;

        int backAsked;
        int backAnswered;
        float backErrMax;
        double backErrSum;
        double backMoveSum;

        Run(long start) {
            arm = new Arm(start);
        }

        FxAnchor anchor() {
            return new BoneAnchor(new PoseBoneLocator(arm), "hand", null, arm.rig);
        }

        void startEffects(Level level) {
            stopEffects();
            pairs.clear();
            frameClocks.clear();
            drawn = 0;
            frames = 0;
            frameAnswered = 0;
            frameOff = 0f;
            frameTurnOff = 0f;
            backAsked = 0;
            backAnswered = 0;
            backErrMax = 0f;
            backErrSum = 0;
            backMoveSum = 0;
            for (Variant variant : Variant.values()) {
                Pair pair = new Pair();
                FxAnchor anchor = anchor();
                if (variant == Variant.ARA_FIXED_RATE) {
                    anchor = oursAnchor = new Counting(anchor);
                }
                pair.ours = new PhotonFxExecutor(trail(variant), level, anchor, true);
                pair.ours.start();
                pair.before = new FrameOnly(trail(variant), level, anchor());
                pair.before.start();
                logAsks(emitter(pair.ours), pair.asks, this);
                pairs.put(variant, pair);
            }
            tickAnchor = new Counting(anchor());
            ticked = new PhotonFxExecutor(trail(true, TrailSamplingMode.Tick), level, tickAnchor, true);
            ticked.start();
            startTick = VanillaParticleHost.INSTANCE.tickCount();
            measuring = true;
        }

        void stopEffects() {
            List<FXEffectExecutor> executors = new ArrayList<>();
            for (Pair pair : pairs.values()) {
                executors.add(pair.ours);
                executors.add(pair.before);
            }
            executors.add(ticked);
            for (FXEffectExecutor executor : executors) {
                if (executor != null && executor.getRuntime() != null) {
                    executor.getRuntime().destroy(true);
                }
            }
        }

        void checkFrame() {
            PhotonFxExecutor ours = pairs.get(Variant.ARA_FIXED_RATE).ours;
            if (ours == null || ours.getRuntime() == null) {
                return;
            }
            drawn++;
            if (VanillaParticleHost.INSTANCE.tickCount() - startTick < SETTLE_TICKS) {
                return;
            }
            frames++;
            IFXObject root = ours.getRuntime().root;
            float partialTicks = ClientFrames.partialTicks();
            Vector3f position = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            if (ours.sampleRootPose(root, partialTicks, position, rotation)) {
                frameAnswered++;
                Vector3fc placed = root.transform().position();
                frameOff = Math.max(frameOff, position.distance(placed));
                float far = Math.max(Math.abs(placed.x()), Math.max(Math.abs(placed.y()), Math.abs(placed.z())));
                frameTolerance = Math.max(frameTolerance, 1e-4f + 4 * Math.ulp(far));
                Quaternionf d =
                        rotation.difference(new Quaternionf(root.transform().rotation()), new Quaternionf());
                // not angle(): its acos of w cannot tell a turn below about 0.001 from none
                double turned = 2 * Math.atan2(Math.sqrt(d.x * d.x + d.y * d.y + d.z * d.z), Math.abs(d.w));
                frameTurnOff = Math.max(frameTurnOff, (float) turned);
            }
            // a tick back from this frame: before the latest tick, partial ticks below 0
            float back = partialTicks - 1f;
            double time = VanillaParticleHost.INSTANCE.tickCount() + (double) back;
            backAsked++;
            if (ours.sampleRootPose(root, back, position, rotation)) {
                backAnswered++;
                Vector3f truth = arm.hand(placement, time).getTranslation(new Vector3f());
                float error = position.distance(truth);
                backErrMax = Math.max(backErrMax, error);
                backErrSum += error;
                backMoveSum += truth.distance(arm.hand(placement, time + 1).getTranslation(new Vector3f()));
            }
        }

        void measure(TestContext ctx, int fps) {
            long now = VanillaParticleHost.INSTANCE.tickCount();
            double seconds = (now - startTick) / 20.0;
            Vector3f[] path = new Vector3f[(int) ((LIFE * 20 + 6) / 0.005)];
            for (int i = 0; i < path.length; i++) {
                path[i] = arm.tip(placement, now + 1 - i * 0.005);
            }
            // how far the tip goes in a tick, on average over what the trails cover: the scale a clock off by part of
            // a tick would miss by
            double tickMotion = 0;
            int ticks = (int) (LIFE * 20);
            for (int i = 0; i < ticks; i++) {
                tickMotion += arm.tip(placement, now - i).distance(arm.tip(placement, now - i - 1));
            }
            tickMotion /= ticks;
            float near = (float) (0.1 * tickMotion);
            DoubleFunction<Vector3f> truth = time -> arm.tip(placement, time);

            for (Variant variant : Variant.values()) {
                Pair pair = pairs.get(variant);
                List<Sample> oursSamples = samples(pair.ours, variant);
                List<Sample> beforeSamples = samples(pair.before, variant);
                List<Vector3f> oursPoints = positions(oursSamples);
                List<Vector3f> beforePoints = positions(beforeSamples);
                Off oursOff = Off.of(oursPoints, path);
                Off beforeOff = Off.of(beforePoints, path);
                Off oursLines = Off.of(midpoints(oursPoints), path);
                Off beforeLines = Off.of(midpoints(beforePoints), path);
                Timed oursTimed = Timed.of(oursSamples, truth, near, frameClocks);
                Timed beforeTimed = Timed.of(beforeSamples, truth, near, frameClocks);

                int answered = 0, ahead = 0, aheadAnswered = 0, tickAsks = 0, negative = 0;
                float askMax = 0f;
                double askSum = 0;
                for (Ask ask : pair.asks) {
                    tickAsks += ask.inTick ? 1 : 0;
                    negative += ask.negative ? 1 : 0;
                    ahead += ask.ahead ? 1 : 0;
                    if (ask.answer != null) {
                        answered++;
                        aheadAnswered += ask.ahead ? 1 : 0;
                        float error = ask.answer.distance(arm.tip(placement, ask.time));
                        askMax = Math.max(askMax, error);
                        askSum += error;
                    }
                }
                String label = fps + " fps, " + variant.label;
                String line = String.format(
                        "[es_trail_poses] %s, %.1f drawn: points off the blade's path %s (frame by frame %s); lines"
                                + " between points %s (%s); off the blade at each point's own time %s (%s), near ="
                                + " %.4f, a tick's motion %.4f; %d / %d points; asks %d, answered %d (off the blade at"
                                + " that moment max %.4f mean %.4f), %d at the tick, %d below 0, %d past the newest"
                                + " frame (%d answered)",
                        label,
                        drawn / Math.max(seconds, 1e-6),
                        oursOff,
                        beforeOff,
                        oursLines,
                        beforeLines,
                        oursTimed,
                        beforeTimed,
                        near,
                        tickMotion,
                        oursPoints.size(),
                        beforePoints.size(),
                        pair.asks.size(),
                        answered,
                        askMax,
                        answered == 0 ? 0 : askSum / answered,
                        tickAsks,
                        negative,
                        ahead,
                        aheadAnswered);
                EntityStudio.LOGGER.info(line);
                ctx.log(line);

                ctx.require(
                        label + ": a trail on each, of a second's worth of points",
                        oursPoints.size() > 20 && beforePoints.size() > 20);
                ctx.check(label + ": Photon asked, and was answered", answered > 0, "> 0", answered);
                ctx.check(
                        label + ": nothing answered past the newest frame drawn",
                        aheadAnswered == 0,
                        0,
                        aheadAnswered + " of " + ahead);
                // a clock of ES's off Photon's by a tenth of a tick and more puts most points that far off the blade
                ctx.check(
                        label + ": the points taken at a frame where the blade was at their own time",
                        oursTimed.of > 10 && oursTimed.median <= near && oursTimed.within * 10 >= oursTimed.of * 9,
                        "median <= " + near + ", nine in ten within",
                        oursTimed.toString());
                if (variant.mode == TrailSamplingMode.FixedRate) {
                    ctx.check(
                            label + ": the trail's points twice as close to the blade's path, at worst",
                            oursOff.max * 2 < beforeOff.max,
                            "< " + beforeOff.max / 2,
                            oursOff.max);
                    ctx.check(
                            label + ": and on the whole",
                            oursOff.mean * 2 < beforeOff.mean,
                            "< " + beforeOff.mean / 2,
                            oursOff.mean);
                } else {
                    // a point a frame, each at a frame's pose: on the path either way, and no further off than before
                    ctx.check(
                            label + ": every point on the blade's path",
                            oursOff.max < 0.01f && oursOff.max <= beforeOff.max + 1e-3f,
                            "< 0.01, <= " + beforeOff.max,
                            oursOff.max);
                }
            }

            String line = String.format(
                    "[es_trail_poses] %d fps: a tick back answered %d / %d, off max %.4f mean %.4f against %.4f moved"
                            + " in a tick; at the frame answered %d / %d, off the root %.6f, turned %.6f",
                    fps,
                    backAnswered,
                    backAsked,
                    backErrMax,
                    backAnswered == 0 ? 0 : backErrSum / backAnswered,
                    backAnswered == 0 ? 0 : backMoveSum / backAnswered,
                    frameAnswered,
                    frames,
                    frameOff,
                    frameTurnOff);
            EntityStudio.LOGGER.info(line);
            ctx.log(line);
            ctx.check(
                    fps + " fps: a frame's own moment is where the root was placed",
                    frameAnswered == frames && frameOff < frameTolerance && frameTurnOff < 1e-4f,
                    frames + " answered, < " + frameTolerance + ", < 1e-4 rad",
                    frameAnswered + " answered, " + frameOff + ", " + frameTurnOff);
            double backMean = backAnswered == 0 ? Double.NaN : backErrSum / backAnswered;
            double moved = backAnswered == 0 ? Double.NaN : backMoveSum / backAnswered;
            ctx.check(
                    fps + " fps: a moment a tick back (partial ticks below 0) is that moment's pose",
                    backAnswered == backAsked && backMean < 0.2 * moved,
                    backAsked + " answered, < " + 0.2 * moved,
                    backAnswered + " answered, " + backMean);
        }
    }
}
