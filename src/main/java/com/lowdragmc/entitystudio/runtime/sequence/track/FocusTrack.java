package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Keeps a camera focused on another binding, wherever either goes: its Focus Distance is how far in front of the lens
 * that one is, every frame. With an Aperture on the camera, the body it follows stays sharp while what is nearer and further
 * blurs.
 *
 * <p>For a camera of the sequence's own (one each client has for itself). Played after every other track, so it
 * measures from where they have just put both; the distance the camera had is put back when the sequence ends.
 *
 * @param target what is kept sharp: another binding
 * @param object the object of it measured to — a name or a path of names; empty for an entity's eyes, a prefab's own
 *               place
 * @param offset blocks added to the distance: below 0 to focus in front of it
 * @implNote Unreal's {@code FCameraTrackingFocusSettings} ({@code ActorToTrack}) on a cine camera, as a track for the
 *     reason {@link LookAtTrack} is one.
 */
public record FocusTrack(UUID target, String object, float offset) implements SequenceTrack {

    public static final SequenceTrackType<FocusTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:focus", FocusTrack.class, FocusTrack::write, FocusTrack::read)
                    .playedBy(Runtime::start)
                    .playedLate());

    /** Focused on the binding named {@code target}. */
    public static FocusTrack on(String target) {
        return new FocusTrack(SequenceBinding.idOf(target), "", 0f);
    }

    public static FocusTrack on(String target, String object, float offset) {
        return new FocusTrack(SequenceBinding.idOf(target), object, offset);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(FocusTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("target", track.target);
        if (!track.object.isEmpty()) {
            tag.putString("object", track.object);
        }
        if (track.offset != 0f) {
            tag.putFloat("offset", track.offset);
        }
        return tag;
    }

    private static FocusTrack read(CompoundTag tag) {
        return new FocusTrack(
                tag.hasUUID("target") ? tag.getUUID("target") : new UUID(0L, 0L),
                tag.getString("object"),
                tag.getFloat("offset"));
    }

    private static final class Runtime implements TrackRuntime {

        private final FocusTrack track;
        private final TrackContext context;
        private final CameraView lens = new CameraView();

        @Nullable
        private CameraComponent focused;

        private float before;

        private Runtime(FocusTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(FocusTrack track, TrackContext context) {
            SequenceTarget own = context.target();
            return own != null && own.local() != null ? new Runtime(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            SequenceTarget own = context.target();
            SequenceTarget looked = context.target(track.target);
            if (own == null || looked == null) {
                return;
            }
            float partialTicks = context.partialTicks();
            Vec3 to = looked.point(track.object, partialTicks);
            CameraComponent camera = own.find(CameraComponent.class);
            if (to == null || camera == null || !CameraComponent.standingView(own.local(), partialTicks, lens)) {
                return;
            }
            if (focused != camera) {
                focused = camera;
                before = camera.focusDistance;
            }
            // how far in front of the lens, along the way it looks: what a lens focuses by, and not how far away —
            // something off to the side of the picture is nearer the film's plane than it is to the camera
            Vector3f forward = lens.forward(new Vector3f());
            double depth = (to.x - lens.position.x) * forward.x
                    + (to.y - lens.position.y) * forward.y
                    + (to.z - lens.position.z) * forward.z;
            camera.focusDistance = (float) Math.max(0.05, depth + track.offset);
        }

        @Override
        public void finish() {
            if (focused != null) {
                focused.focusDistance = before;
            }
        }
    }
}
