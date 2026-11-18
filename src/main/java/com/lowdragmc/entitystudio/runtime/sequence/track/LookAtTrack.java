package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Keeps a binding turned towards another, wherever either goes: a camera that holds a body in the middle of its
 * picture while its transform track only moves it. Played after the binding's other tracks, so it turns its target
 * from where they have just put it; what a transform track keys of the facing is then overridden.
 *
 * <p>A roll the transform track gave a camera is lost with the rest of its facing: lean the picture with the camera's
 * own {@code roll} property instead.
 *
 * @param target what is looked at: another binding
 * @param object the object of it looked at — a name or a path of names, a bone's object included; empty for an entity's
 *               eyes, a prefab's own place
 * @param height blocks above that point
 * @implNote Unreal's {@code FCameraLookatTrackingSettings} on a cine camera, as a track: here the thing looked at is a
 *     slot of the sequence, which a component on the camera could not name.
 */
public record LookAtTrack(UUID target, String object, float height) implements SequenceTrack {

    public static final SequenceTrackType<LookAtTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:look_at", LookAtTrack.class, LookAtTrack::write, LookAtTrack::read)
                    .playedBy(Runtime::start)
                    .playedLate());

    /** Looks at the binding named {@code target}. */
    public static LookAtTrack at(String target) {
        return new LookAtTrack(SequenceBinding.idOf(target), "", 0f);
    }

    public static LookAtTrack at(String target, String object, float height) {
        return new LookAtTrack(SequenceBinding.idOf(target), object, height);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /**
     * The yaw and pitch, as an entity's, of something at {@code from} facing {@code to}; null for two points too close
     * to say.
     */
    @Nullable
    public static float[] facing(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 1e-6 && Math.abs(dy) < 1e-6) {
            return null;
        }
        return new float[] {
            (float) Math.toDegrees(Mth.atan2(-dx, dz)), (float) -Math.toDegrees(Mth.atan2(dy, flat)),
        };
    }

    private static CompoundTag write(LookAtTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("target", track.target);
        if (!track.object.isEmpty()) {
            tag.putString("object", track.object);
        }
        if (track.height != 0f) {
            tag.putFloat("height", track.height);
        }
        return tag;
    }

    private static LookAtTrack read(CompoundTag tag) {
        return new LookAtTrack(
                tag.hasUUID("target") ? tag.getUUID("target") : new UUID(0L, 0L),
                tag.getString("object"),
                tag.getFloat("height"));
    }

    private static final class Runtime implements TrackRuntime {

        private final LookAtTrack track;
        private final TrackContext context;

        private Runtime(LookAtTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(LookAtTrack track, TrackContext context) {
            SequenceTarget own = context.target();
            return own != null && own.isAuthority(context.isClient()) ? new Runtime(track, context) : null;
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
            if (to == null) {
                return;
            }
            to = to.add(0.0, track.height, 0.0);
            PrefabInstance local = own.local();
            if (local != null) {
                if (local.isDestroyed()) {
                    return;
                }
                float[] facing = facing(local.placedPosition(), to);
                if (facing != null) {
                    local.place(
                            local.placedPosition(),
                            Orientation.toQuaternion(facing[0], facing[1], 0f, new Quaternionf()));
                }
                return;
            }
            Entity entity = own.entity();
            if (entity == null) {
                return;
            }
            float[] facing = facing(entity.getEyePosition(), to);
            if (facing != null
                    && (Math.abs(Mth.wrapDegrees(facing[0] - Simulations.yawOf(entity))) > 0.01f
                            || Math.abs(facing[1] - Simulations.pitchOf(entity)) > 0.01f)) {
                Simulations.moveTo(entity, entity.position(), facing[0], facing[1]);
            }
        }
    }
}
