package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ShakeFunctions;
import com.lowdragmc.entitystudio.client.camera.ViewOverlays;
import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraShakes;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.ViewOffset;
import com.lowdragmc.entitystudio.runtime.movement.MovementHolds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.simulation.HeldStill;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The client side of playing sequences (doc 69): the playback clock, per-frame evaluation, and the camera cut, shake
 * and fade tracks.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSequences {

    private ClientSequences() {}

    /** Ticks the client level has run while neither paused nor frozen. */
    private static long ticks;

    public static void install() {
        Sequences.installClientClock(ClientSequences::clock);
        CameraCutTrack.TYPE.playedOnClientBy(CameraCut::start);
        ShakeTrack.TYPE.playedOnClientBy(Shake::start);
        FadeTrack.TYPE.playedOnClientBy(Fade::start);
        ClientSequenceTracks.install();
        // a body a sequence puts somewhere is not client-predicted: its position is the server's to say. One it only
        // animates is: its animation is played by its client ahead of the server, as an ability's montage
        MovementHolds.register(Sequences::places);
        CameraShakes.installClient(ViewOverlays::shake);
        ShakeFunctions.install();
        HeldStill.installClient(ClientSequences::heldStill, () -> holdsAny);
    }

    /**
     * Client ticks plus the partial tick: what playbacks measure time by between server updates. Not the level's game
     * time: the server sends that again every second and the client snaps to it, so a camera driven by it would jump.
     */
    private static double clock() {
        return ticks + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean ran = minecraft.level != null
                && !minecraft.isPaused()
                && minecraft.level.tickRateManager().runsNormally();
        if (ran) {
            ticks++;
        }
        if (ran || minecraft.level == null) {
            ClientSequenceTracks.removeReplaced();
        }
        notePlayedOn(minecraft);
    }

    static long ticks() {
        return ticks;
    }

    /**
     * The bodies the shown preview plays on, as root vehicles; worked out once a tick, since it is asked on every
     * frozen-or-not question of every body (TickRateManagerMixin). Kept once that playing is over, as the server goes
     * on running them.
     */
    private static final Set<Entity> PLAYED_ON = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * What the editor's preview plays on while it is not playing (doc 69 §33), as root vehicles: held still as the
     * server holds them.
     */
    private static final Set<Entity> PAUSED_ON = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Whether anything at all is held: the scene's objects of a preview's level, or a preview's own bodies. */
    private static boolean holdsAny;

    private static void notePlayedOn(Minecraft minecraft) {
        SequencePlayer preview = minecraft.level == null || SequencePreviews.showing() < 0
                ? null
                : Sequences.byId(minecraft.level, SequencePreviews.showing());
        PAUSED_ON.clear();
        if (preview != null && !preview.isFinished() && preview.isPaused()) {
            preview.bodies().forEach(body -> PAUSED_ON.add(body.getRootVehicle()));
        }
        if (SequencePreviews.stillShown().isEmpty() || minecraft.level == null) {
            PLAYED_ON.clear();
        } else if (preview != null) {
            PLAYED_ON.clear();
            preview.bodies().forEach(body -> PLAYED_ON.add(body.getRootVehicle()));
        }
        holdsAny = !SequencePreviews.stillShown().isEmpty() || !PAUSED_ON.isEmpty();
        PAUSED_ON.forEach(ClientSequences::whereTheServerSays);
    }

    /**
     * This client's half of a scene's preview run for a sequence (doc 69 §31): the scene's own objects the server holds
     * still are held still here too, so they neither tick nor animate, but for those the preview plays on. And what a
     * preview not playing plays on (§33).
     */
    private static boolean heldStill(Entity entity) {
        if (!holdsAny) {
            return false;
        }
        Entity root = entity.getRootVehicle();
        if (PAUSED_ON.contains(root)) {
            return !SequencePreviews.heldOnServerAlone(root);
        }
        Set<UUID> still = SequencePreviews.stillShown();
        return !still.isEmpty() && still.contains(entity.getUUID()) && !PLAYED_ON.contains(root);
    }

    /**
     * A living body held still is eased toward where the server puts it by its ticks, which it does not get: put there
     * outright, as one of no life is. A paused preview still moves what it plays on — a jump of the playhead stands it
     * back where it starts.
     */
    private static void whereTheServerSays(Entity held) {
        for (Entity entity : held.getSelfAndPassengers().toList()) {
            if (!(entity instanceof LivingEntity living) || living.isControlledByLocalInstance()) {
                continue;
            }
            double x = living.lerpTargetX();
            double y = living.lerpTargetY();
            double z = living.lerpTargetZ();
            float yaw = living.lerpTargetYRot();
            float pitch = living.lerpTargetXRot();
            if (x == living.getX()
                    && y == living.getY()
                    && z == living.getZ()
                    && yaw == living.getYRot()
                    && pitch == living.getXRot()) {
                continue;
            }
            living.setPos(x, y, z);
            living.xo = living.xOld = x;
            living.yo = living.yOld = y;
            living.zo = living.zOld = z;
            living.setYRot(yaw);
            living.setXRot(pitch);
            living.yRotO = yaw;
            living.xRotO = pitch;
            living.yBodyRot = living.yBodyRotO = yaw;
            living.yHeadRot = living.yHeadRotO = yaw;
            // its ease spent: unfrozen, it would ease on from where the target was set
            living.lerpTo(x, y, z, yaw, pitch, 0);
        }
    }

    /** Editor previews shown on this server mean nothing on the next one. */
    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        SequencePreviews.forgetShown();
    }

    /** Before anything of the frame is posed or drawn, so what a sequence moves stays put for the whole frame. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            Sequences.frame(minecraft.level);
        }
    }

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
            // a shot that runs to the sequence's end has the view at its last moment too
            this.time = context.within(time);
            CameraCutTrack.View view = track.viewAt(this.time);
            if (view.isGame()) {
                SequenceEye.release(this);
                return;
            }
            SequenceEye.Source from = source(view.from());
            SequenceEye.Source to = source(view.to());
            boolean fromGone = view.from() != null && from == null;
            boolean toGone = view.to() != null && to == null;
            if (toGone && (fromGone || view.from() == null && view.weight() >= 1f)) {
                // the shot's camera has not arrived yet: keep the current view until it does
                return;
            }
            // one end of a blend missing (not arrived, or removed since): show the other end wholly rather than leave
            // the view hanging where the last frame had it
            float weight = toGone ? 0f : fromGone ? 1f : view.weight();
            SequenceEye.show(this, fromGone ? null : from, toGone ? null : to, weight, track.hideHud());
        }

        /** Null for the game's camera, and for a camera that is not here. */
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

        /** Additive shots: each camera's offset from the sequence's origin is applied on top of the current view. */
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

        /** The view is the next one's to take from this, not given back to the game in between. */
        @Override
        public void giveWay(Consumer<Runnable> afterwards) {
            ViewOverlays.remove(this);
            afterwards.accept(() -> SequenceEye.release(this));
        }
    }

    /**
     * A camera's shake is weighted by how much of the view that camera has; the sequence's own shake applies whatever
     * is looked through.
     */
    private static final class Shake implements TrackRuntime, ViewOverlays.Overlay {

        private final ShakeTrack track;
        private final TrackContext context;
        private float time;

        /**
         * What this track's random ranges are picked by. Of the playback's seed, so everybody watching it sees the same
         * shake; and of whose track it is, so two cameras' shakes do not pick alike.
         */
        private final int seed;

        private Shake(ShakeTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
            SequenceBinding camera = context.binding();
            this.seed = context.player().seed() * 31
                    + (camera == null ? 0 : camera.id().hashCode());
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
            track.sample(time, share(), seed, dest);
            return true;
        }

        /** None while shots are suspended: the view is then the author's own, flown around the sequence. */
        private float share() {
            if (SequenceEye.isSuspended()) {
                return 0f;
            }
            SequenceBinding camera = context.binding();
            if (camera == null) {
                return 1f;
            }
            CameraCutTrack cuts = context.player().sequence().cameraCut();
            return cuts == null ? 0f : cuts.shareOf(camera.id(), context.within(time));
        }

        @Override
        public void finish() {
            ViewOverlays.remove(this);
        }
    }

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
