package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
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
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.fx.VanillaParticleHost;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.aratrail.AraTrailEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TrailPoseSampler;
import com.lowdragmc.photon.client.gameobject.particle.TrailSamplingMode;
import com.lowdragmc.photon.client.gameobject.particle.aratrail.AraTrailParticle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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

/**
 * A trail sampling between ticks on a bone swung fast (doc 27 §11), in a running client: the executor answers Photon's
 * {@code sampleRootPose} from the frames it drew, and the trail lies on the arc the blade makes. The same trail on an
 * executor that only places the effect each frame (what every executor did before) is run beside it as the measure: its
 * points sit on the lines from one frame's pose to the next.
 *
 * <p>The arm is posed every frame from the effect host's own clock by functions of it, so where the blade truly was at
 * any moment a sample stands for is known exactly. Run at 30 and at 60 frames a second.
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
        }
    };

    /** Once the frame is drawn, the root where it was placed and the answer for a moment a tick back. */
    private static final Consumer<RenderFrameEvent.Post> CHECK = event -> {
        Run run = current;
        if (run != null && run.measuring) {
            run.checkFrame();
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
            s.step(fps + " fps: the same trail on two executors, and one sampling by the tick", ctx -> {
                ctx.mc().options.framerateLimit().set(fps);
                Run run = ctx.get(RUN);
                run.startEffects(ctx.mc().level);
            });
            s.waitMs(2600);
            s.step(fps + " fps: the trail on the arc, the other on the lines between frames", ctx -> {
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
            IFXObject root = run.ours.getRuntime().root;
            Vector3f position = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            IFXObject other = emitter(run.ours);
            ctx.check(
                    "another object of the effect is not answered",
                    !run.ours.sampleRootPose(other, 0f, position, rotation),
                    false,
                    true);
            ctx.check(
                    "another effect's root is not answered",
                    !run.ours.sampleRootPose(run.before.getRuntime().root, 0f, position, rotation),
                    false,
                    true);
            run.ours.setFollow(0.5f);
            ctx.check(
                    "an effect following only in part is not answered",
                    !run.ours.sampleRootPose(root, 0f, position, rotation),
                    false,
                    true);
            run.ours.setFollow(1f);
        });
    }

    private static double clockNow() {
        return VanillaParticleHost.INSTANCE.tickCount() + (double) ClientFrames.partialTicks();
    }

    private static AraTrailEmitter emitter(FXEffectExecutor executor) {
        for (IFXObject object : executor.getRuntime().objects.values()) {
            if (object instanceof AraTrailEmitter trail) {
                return trail;
            }
        }
        throw new IllegalStateException("no trail in the effect");
    }

    /** The trail's points, read off its particle: Photon keeps it to the emitter. */
    private static List<Vector3f> points(FXEffectExecutor executor) {
        try {
            Field field = AraTrailEmitter.class.getDeclaredField("trailParticle");
            field.setAccessible(true);
            AraTrailParticle trail = (AraTrailParticle) field.get(emitter(executor));
            List<Vector3f> out = new ArrayList<>();
            for (AraTrailParticle.Point point : trail.getPoints()) {
                out.add(new Vector3f(point.position));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static FX trail(TrailSamplingMode mode) {
        FX fx = new FX();
        AraTrailEmitter blade = new AraTrailEmitter();
        blade.setName("blade");
        blade.config.samplingMode = mode;
        blade.config.sampleRate = RATE;
        blade.config.minDistance = 0.001f;
        blade.config.thickness = 0.1f;
        blade.config.time = LIFE;
        blade.config.setDuration(1_000_000);
        blade.config.setLooping(true);
        // the trail is drawn by the blade's tip: out along it from the hand
        blade.transform().localPosition(new Vector3f(0f, 0f, -BLADE));
        fx.getFxData().objects().add(blade);
        return fx;
    }

    /** The worst and the mean distance from each point to the path. */
    private record Off(float max, float mean) {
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

    private static float offPath(Vector3f point, Vector3f[] path) {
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

    private static List<Vector3f> midpoints(List<Vector3f> points) {
        List<Vector3f> out = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            out.add(new Vector3f(points.get(i - 1)).add(points.get(i)).mul(0.5f));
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
    private static final class Counting implements FxAnchor {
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
    private static final class FrameOnly extends FXEffectExecutor {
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
    private record Ask(double time, boolean negative, boolean inTick, boolean ahead, @Nullable Vector3f answer) {}

    /** Ticks after the effects start before a frame is checked: the first frames have nothing a tick back. */
    private static final int SETTLE_TICKS = 3;

    private static final class Run {
        final Arm arm;
        PrefabInstance tree;
        Matrix4f placement;
        double lastFrameClock;
        volatile boolean measuring;

        PhotonFxExecutor ours;
        PhotonFxExecutor ticked;
        FrameOnly before;
        Counting oursAnchor;
        Counting tickAnchor;
        final List<Ask> asks = new ArrayList<>();

        int drawn;
        int frames;
        long startTick;
        int frameAnswered;
        float frameOff;
        float frameTurnOff;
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
            asks.clear();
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
            oursAnchor = new Counting(anchor());
            ours = new PhotonFxExecutor(trail(TrailSamplingMode.FixedRate), level, oursAnchor, true);
            ours.start();
            before = new FrameOnly(trail(TrailSamplingMode.FixedRate), level, anchor());
            before.start();
            tickAnchor = new Counting(anchor());
            ticked = new PhotonFxExecutor(trail(TrailSamplingMode.Tick), level, tickAnchor, true);
            ticked.start();
            AraTrailEmitter blade = emitter(ours);
            blade.setPoseSampler((partialTicks, position, rotation) -> {
                boolean answered = TrailPoseSampler.fromRoot(blade, partialTicks, position, rotation);
                double time = VanillaParticleHost.INSTANCE.tickCount() + (double) partialTicks;
                asks.add(new Ask(
                        time,
                        partialTicks < 0f,
                        FrameTime.tickInProgress() != FrameTime.NO_TICK,
                        time > lastFrameClock + 1e-4,
                        answered ? new Vector3f(position) : null));
                return answered;
            });
            startTick = VanillaParticleHost.INSTANCE.tickCount();
            measuring = true;
        }

        void stopEffects() {
            for (FXEffectExecutor executor : new FXEffectExecutor[] {ours, before, ticked}) {
                if (executor != null && executor.getRuntime() != null) {
                    executor.getRuntime().destroy(true);
                }
            }
        }

        void checkFrame() {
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
                frameOff = Math.max(frameOff, position.distance(root.transform().position()));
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
            List<Vector3f> oursPoints = points(ours);
            List<Vector3f> beforePoints = points(before);
            Off oursOff = Off.of(oursPoints, path);
            Off beforeOff = Off.of(beforePoints, path);
            Off oursLines = Off.of(midpoints(oursPoints), path);
            Off beforeLines = Off.of(midpoints(beforePoints), path);

            int answered = 0, ahead = 0, aheadAnswered = 0, tickAsks = 0, negative = 0;
            float askMax = 0f;
            double askSum = 0;
            for (Ask ask : asks) {
                if (ask.inTick) {
                    tickAsks++;
                }
                if (ask.negative) {
                    negative++;
                }
                if (ask.ahead) {
                    ahead++;
                }
                if (ask.answer != null) {
                    answered++;
                    if (ask.ahead) {
                        aheadAnswered++;
                    }
                    float error = ask.answer.distance(arm.tip(placement, ask.time));
                    askMax = Math.max(askMax, error);
                    askSum += error;
                }
            }
            String line = String.format(
                    "[es_trail_poses] %d fps asked, %.1f drawn: trail points off the blade's path %s (frame by frame %s);"
                            + " lines between points %s (%s); %d / %d points; asks %d, answered %d (off the blade at"
                            + " that moment max %.4f mean %.4f), %d at the tick, %d below 0, %d past the newest frame"
                            + " (%d answered);"
                            + " a tick back answered %d / %d, off max %.4f mean %.4f against %.4f moved in a tick;"
                            + " at the frame answered %d / %d, off the root %.6f, turned %.6f",
                    fps,
                    drawn / Math.max(seconds, 1e-6),
                    oursOff,
                    beforeOff,
                    oursLines,
                    beforeLines,
                    oursPoints.size(),
                    beforePoints.size(),
                    asks.size(),
                    answered,
                    askMax,
                    answered == 0 ? 0 : askSum / answered,
                    tickAsks,
                    negative,
                    ahead,
                    aheadAnswered,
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

            ctx.require(
                    "a trail on each, of a second's worth of points",
                    oursPoints.size() > 20 && beforePoints.size() > 20);
            ctx.check(
                    fps + " fps: the trail's points twice as close to the blade's path, at worst",
                    oursOff.max * 2 < beforeOff.max,
                    "< " + beforeOff.max / 2,
                    oursOff.max);
            ctx.check(
                    fps + " fps: and on the whole",
                    oursOff.mean * 2 < beforeOff.mean,
                    "< " + beforeOff.mean / 2,
                    oursOff.mean);
            ctx.check(fps + " fps: Photon asked, and was answered", answered > 0, "> 0", answered);
            ctx.check(
                    fps + " fps: nothing answered past the newest frame drawn",
                    aheadAnswered == 0,
                    0,
                    aheadAnswered + " of " + ahead);
            ctx.check(
                    fps + " fps: a frame's own moment is where the root was placed",
                    frameAnswered == frames && frameOff < 1e-4f && frameTurnOff < 1e-4f,
                    frames + " answered, < 1e-4, < 1e-4 rad",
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
