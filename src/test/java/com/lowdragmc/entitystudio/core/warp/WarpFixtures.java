package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.StateNotify;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Montages with travel, warp windows on them, and a body that runs the warp tick by tick. Public,
 * because the move's own tests (another package) drive the same montages through the solver.
 */
public final class WarpFixtures {

    public static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
    public static final float EPS = 1e-3f;

    private WarpFixtures() {}

    /** A clip whose root travels {@code (dx, dy, dz)} over {@code duration} seconds, offering its travel. */
    public static Clip travel(String name, float duration, float dx, float dy, float dz, NotifyEvent... notifies) {
        Track position =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, duration}, new float[] {
                    0f, 0f, 0f, dx, dy, dz
                });
        return new Clip(name, duration, false, new Track[0], notifies, new RootMotionTrack(position, duration))
                .withRootMotionEnabled(true);
    }

    /** The same, turning {@code turnRad} about {@code +Y} over the clip as well. */
    public static Clip turning(String name, float duration, float dx, float turnRad) {
        Track position =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, duration}, new float[] {
                    0f, 0f, 0f, dx, 0f, 0f
                });
        float half = turnRad / 2f;
        Track rotation =
                new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, duration}, new float[] {
                    0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)
                });
        return new Clip(
                        name,
                        duration,
                        false,
                        new Track[0],
                        Clip.NO_NOTIFIES,
                        new RootMotionTrack(position, rotation, duration))
                .withRootMotionEnabled(true);
    }

    /** One slot, the clips end to end, the montage's own notifies as given. */
    public static Montage montage(NotifyEvent[] notifies, Clip... clips) {
        List<MontageSegment> segments = new ArrayList<>();
        float cursor = 0f;
        for (Clip clip : clips) {
            segments.add(new MontageSegment(clip.name(), cursor, clip.duration()));
            cursor += clip.duration();
        }
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", segments)),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                notifies);
    }

    public static MontageRootMotion.SegmentClips clipsOf(Clip... clips) {
        return index -> index >= 0 && index < clips.length ? clips[index] : null;
    }

    public static RootMotionExtractor extractor(Montage montage, MontageRootMotion.SegmentClips clips) {
        Vector3f scratch = new Vector3f();
        return (from, to, out) -> MontageRootMotion.accumulate(montage, clips, from, to, out, scratch);
    }

    /** A warp window from {@code start} for {@code length} seconds carrying {@code modifier}. */
    public static NotifyEvent window(int id, float start, float length, RootMotionModifier modifier) {
        return NotifyEvent.state(id, start, length, 0, new WindowNotify(modifier));
    }

    /** A test notify that is a warp window and nothing else. */
    public static final class WindowNotify extends StateNotify<Void> implements WarpWindowSource {
        public static final NotifyType<WindowNotify> TYPE = NotifyTypes.register(
                NotifyType.builder("test:warp_window", NotifyKind.STATE, () -> new WindowNotify(null))
                        .build());

        @Nullable
        private final RootMotionModifier modifier;

        public WindowNotify(@Nullable RootMotionModifier modifier) {
            this.modifier = modifier;
        }

        @Override
        public RootMotionModifier warpModifier() {
            return modifier == null ? SkewWarpModifier.builder().build() : modifier;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {}

        @Override
        public Void begin(NotifyContext ctx) {
            return null;
        }

        @Override
        public void end(NotifyContext ctx, Void state) {}
    }

    /**
     * A body playing a montage and moving by its warped root motion — what {@code MontageRootMotionMove}
     * plus the solver do, without either: the position advances by the tick's warped travel turned
     * into the world, the yaw by the tick's turn — the montage's, and no stick to compose with it.
     */
    public static final class Body {
        public final Vector3d position = new Vector3d();
        public float yaw;
        public float playRate = 1f;
        public float modelScale = 1f;
        public float trackPosition;
        public final Montage montage;
        public final MontageRootMotion.SegmentClips clips;
        public final WarpTargetSet targets = new WarpTargetSet();
        public final MotionWarping warping = new MotionWarping();
        public final WarpContext ctx = new WarpContext();
        public final float[] delta = new float[4];
        /** The last tick's world step. */
        public final Vector3f lastStep = new Vector3f();

        public Body(Montage montage, Clip... clips) {
            this.montage = montage;
            this.clips = clipsOf(clips);
            ctx.extractor = extractor(montage, this.clips);
            ctx.targets = targets;
            ctx.montageLength = montage.length();
        }

        public void tick(float dt) {
            float from = trackPosition;
            float to = from + dt * playRate;
            ctx.from = from;
            ctx.to = to;
            ctx.dt = dt;
            ctx.playRate = playRate;
            ctx.modelScale = modelScale;
            ctx.body.set(position);
            ctx.bodyYaw = yaw;
            ctx.extract(from, to, delta);
            ctx.yawDeltaDeg = WarpMath.modelYawToBodyDeg(delta[3]);
            warping.bind(montage, clips);
            warping.process(ctx, delta);
            WarpMath.modelToWorld(new Vector3f(delta[0], delta[1], delta[2]), yaw, modelScale, lastStep);
            position.add(lastStep);
            yaw = WarpMath.wrapDeg(yaw + ctx.yawDeltaDeg);
            trackPosition = to;
        }

        /** Ticks of {@code dt} until the track position reaches {@code until}. */
        public void run(float until, float dt) {
            int guard = 0;
            while (trackPosition < until - 1e-6f && guard++ < 10_000) {
                tick(Math.min(dt, until - trackPosition));
            }
        }
    }
}
