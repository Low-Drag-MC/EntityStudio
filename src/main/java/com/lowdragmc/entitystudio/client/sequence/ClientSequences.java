package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;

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

    /** Before anything of the frame is posed or drawn: what a sequence moves is where it is for the whole frame. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            Sequences.frame(minecraft.level);
        }
    }

    /** A camera cut track being played for a viewer. */
    private static final class CameraCut implements TrackRuntime {

        private final CameraCutTrack track;
        private final TrackContext context;

        private CameraCut(CameraCutTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(CameraCutTrack track, TrackContext context) {
            return context.isViewer() && !track.shots().isEmpty() ? new CameraCut(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            CameraCutTrack.Shot shot = track.shotAt(time);
            SequenceTarget target = shot == null ? null : context.target(shot.camera());
            if (target == null) {
                SequenceEye.release(this);
                return;
            }
            PrefabInstance local = target.local();
            if (local != null) {
                SequenceEye.lookThrough(this, local);
                return;
            }
            Entity entity = target.entity();
            if (entity != null) {
                SequenceEye.lookThrough(this, entity);
            }
            // an entity not arrived yet: whatever is looked through stays until it has
        }

        @Override
        public void finish() {
            SequenceEye.release(this);
        }
    }
}
