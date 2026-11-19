package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ViewOverlays;
import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraShakes;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.ViewOffset;
import com.lowdragmc.entitystudio.runtime.movement.MovementHolds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The client's half of playing sequences (doc 69): the clock its playbacks run on, their evaluation once a frame, and
 * the one track only a client plays — the camera cut.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSequences {

    private ClientSequences() {}

    /** The ticks this client's level has run while the game was neither paused nor frozen. */
    private static long ticks;

    /** From the client's setup. */
    public static void install() {
        Sequences.installClientClock(ClientSequences::clock);
        CameraCutTrack.TYPE.playedOnClientBy(CameraCut::start);
        ShakeTrack.TYPE.playedOnClientBy(Shake::start);
        FadeTrack.TYPE.playedOnClientBy(Fade::start);
        ClientSequenceTracks.install();
        // a body this client predicts that a sequence has taken is not predicted: where it is, is the server's to say
        MovementHolds.register(Sequences::holds);
        CameraShakes.installClient(ViewOverlays::shake);
    }

    /**
     * Ticks run, and how far the frame is into the next: what a playback measures time by between two things its
     * server tells it. Not the level's game time — the server sets that every second, and a camera on it would jump.
     */
    private static double clock() {
        return ticks + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null
                && !minecraft.isPaused()
                && minecraft.level.tickRateManager().runsNormally()) {
            ticks++;
        }
    }

    /** Off the server: what its editor was being shown there is nobody's on the next one. */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SequencePreviews.forgetShown();
    }

    /** Before anything of the frame is posed or drawn: what a sequence moves is where it is for the whole frame. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            Sequences.frame(minecraft.level);
        }
    }

    /** A camera cut track being played for a viewer. */
    private static final class CameraCut implements TrackRuntime, ViewOverlays.Overlay {

        private final CameraCutTrack track;
        private final TrackContext context;
        private float time;
        private final CameraView lens = new CameraView();

        private CameraCut(CameraCutTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
            if (track.hasAdditive()) {
                ViewOverlays.add(this);
            }
        }

        @Nullable
        static TrackRuntime start(CameraCutTrack track, TrackContext context) {
            return context.isViewer() && !track.shots().isEmpty() ? new CameraCut(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            this.time = time;
            CameraCutTrack.View view = track.viewAt(time);
            if (view.isGame()) {
                SequenceEye.release(this);
                return;
            }
            SequenceEye.Source from = source(view.from());
            SequenceEye.Source to = source(view.to());
            boolean fromGone = view.from() != null && from == null;
            boolean toGone = view.to() != null && to == null;
            if (toGone && (fromGone || view.from() == null && view.weight() >= 1f)) {
                // nothing of it is here yet: whatever is looked through stays until it is
                return;
            }
            // one end of a blend not here (not arrived, or taken away since): the other, wholly, rather than a view
            // left hanging where the last frame had it
            float weight = toGone ? 0f : fromGone ? 1f : view.weight();
            SequenceEye.show(this, fromGone ? null : from, toGone ? null : to, weight, track.hideHud());
        }

        /** What a shot looks through, here and now; null for the game's camera, and for one that is not here. */
        @Nullable
        private SequenceEye.Source source(@Nullable CameraCutTrack.Shot shot) {
            SequenceTarget target = shot == null ? null : context.target(shot.camera());
            if (target == null) {
                return null;
            }
            PrefabInstance local = target.local();
            if (local != null) {
                return local.isDestroyed() ? null : SequenceEye.Source.of(local);
            }
            Entity entity = target.entity();
            return entity == null ? null : SequenceEye.Source.of(entity);
        }

        /**
         * The additive shots: where each one's camera is from the sequence's origin is where the view is put from
         * wherever it already is.
         */
        @Override
        public boolean add(float partialTicks, ViewOffset dest) {
            SequenceOrigin origin = context.origin();
            // the origin as a lens: a body faces +Z and a lens looks down −Z
            Quaternionf fromOrigin =
                    new Quaternionf(origin.rotation()).rotateY((float) Math.PI).conjugate();
            for (CameraCutTrack.Shot shot : track.shots()) {
                float weight = shot.additive() ? CameraCutTrack.weightAt(shot, time) : 0f;
                SequenceTarget target = weight > 0f ? context.target(shot.camera()) : null;
                if (target == null || !CameraComponent.standingView(target.local(), partialTicks, lens)) {
                    continue;
                }
                Vector3f offset = fromOrigin.transform(new Vector3f(
                        (float) (lens.position.x - origin.position().x),
                        (float) (lens.position.y - origin.position().y),
                        (float) (lens.position.z - origin.position().z)));
                dest.add(offset, new Quaternionf(fromOrigin).mul(lens.rotation), weight);
                dest.fovTowards(lens.fov, weight);
            }
            return true;
        }

        @Override
        public void finish() {
            ViewOverlays.remove(this);
            SequenceEye.release(this);
        }
    }

    /**
     * A shake track being played for a viewer: laid over the view by where the sequence is — a camera's own by as
     * much as the view is that camera's, the sequence's own whatever is looked through.
     */
    private static final class Shake implements TrackRuntime, ViewOverlays.Overlay {

        private final ShakeTrack track;
        private final TrackContext context;
        private float time;

        private Shake(ShakeTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
            ViewOverlays.add(this);
        }

        @Nullable
        static TrackRuntime start(ShakeTrack track, TrackContext context) {
            return context.isViewer() && !track.sections().isEmpty() ? new Shake(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            this.time = time;
        }

        @Override
        public boolean add(float partialTicks, ViewOffset dest) {
            track.sample(time, share(), dest);
            return true;
        }

        /**
         * How much of the view the shakes are seen by: all of it for the sequence's own, a camera's by its shots —
         * and none of either while the shots are kept off the view, which is then its author's own, flown about the
         * sequence to look at it.
         */
        private float share() {
            if (SequenceEye.isSuspended()) {
                return 0f;
            }
            SequenceBinding camera = context.binding();
            if (camera == null) {
                return 1f;
            }
            CameraCutTrack cuts = context.player().sequence().cameraCut();
            return cuts == null ? 0f : cuts.shareOf(camera.id(), time);
        }

        @Override
        public void finish() {
            ViewOverlays.remove(this);
        }
    }

    /** A fade track being played for a viewer. */
    private static final class Fade implements TrackRuntime {

        private final FadeTrack track;

        private Fade(FadeTrack track) {
            this.track = track;
        }

        @Nullable
        static TrackRuntime start(FadeTrack track, TrackContext context) {
            return context.isViewer() && !track.amount().isEmpty() ? new Fade(track) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            ViewScreen.fade(this, track.amountAt(time), track.color());
        }

        @Override
        public void finish() {
            ViewScreen.release(this);
        }
    }
}
