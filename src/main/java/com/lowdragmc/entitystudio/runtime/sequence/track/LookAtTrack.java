package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Keeps a binding turned towards another wherever either goes, e.g. a camera holding a body in frame while its
 * transform track only moves it. Played after the binding's other tracks, so it turns from where they have just put
 * it; any facing a transform track keys is overridden.
 *
 * <p>A roll keyed on a camera's transform is lost with the rest of its facing; lean the picture with the camera's own
 * {@code roll} property instead.
 *
 * @param target another binding, looked at
 * @param object the object on it looked at, a name or a path of names (a bone's object included); empty for an
 *               entity's eyes or a prefab's own place
 * @param height blocks above that point
 * @implNote Unreal's {@code FCameraLookatTrackingSettings} on a cine camera, as a track: here the thing looked at is a
 *     slot of the sequence, which a component on the camera could not name.
 */
public record LookAtTrack(UUID target, String object, float height) implements SequenceTrack {

    public static final SequenceTrackType<LookAtTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:look_at", LookAtTrack.class, LookAtTrack::write, LookAtTrack::read)
                    .playedBy(Runtime::start)
                    .playedLate());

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

    /** {yaw, pitch} in entity degrees for something at {@code from} facing {@code to}; null if the points coincide. */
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
            if (own == null) {
                return null;
            }
            if (own.isAuthority(context.isClient())) {
                return new Runtime(track, context);
            }
            return context.isClient() ? new Turned(track, context) : null;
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
                            || Math.abs(facing[1] - Simulations.pitchOf(entity)) > 0.01f
                            || bodyElsewhere(entity, facing[0]))) {
                Simulations.moveTo(entity, entity.position(), facing[0], facing[1]);
            }
        }

        /**
         * A living body its mover does not drive is drawn by its body's turn, which follows its look only while it has
         * an AI to turn it: one already looking the right way with its body another way (a mob its sequence switched
         * off, set looking at the blade) is turned all the same.
         *
         * <p>Not a player: its body is turned by its own client, a teleport never sets the server's, and a body that can
         * never match would be teleported every tick for as long as the sequence plays.
         */
        private static boolean bodyElsewhere(Entity entity, float yaw) {
            return entity instanceof LivingEntity living
                    && !(entity instanceof Player)
                    && ESEntityRuntime.drivingMover(entity) == null
                    && Math.abs(Mth.wrapDegrees(yaw - living.yBodyRot)) > 0.01f;
        }
    }

    /**
     * A client's copy of a living body its server turns: turned here too, every frame, body and head with the look. A
     * client is sent only the look and the head; its body it turns by itself, and a body with no AI turns it no more
     * than vanilla lets a neck twist, so a mob turned round to face a blade stood with its back half to it.
     *
     * <p>Not a body its mover drives (drawn from the mover's own facing), nor this client's own player (its look is its
     * own).
     */
    private static final class Turned implements TrackRuntime {

        private final LookAtTrack track;
        private final TrackContext context;

        private Turned(LookAtTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            SequenceTarget own = context.target();
            SequenceTarget looked = context.target(track.target);
            if (own == null
                    || looked == null
                    || !(own.entity() instanceof LivingEntity living)
                    || living.isControlledByLocalInstance()
                    || ESEntityRuntime.drivingMover(living) != null) {
                return;
            }
            float partialTicks = context.partialTicks();
            Vec3 to = looked.point(track.object, partialTicks);
            float[] facing =
                    to == null ? null : facing(living.getEyePosition(partialTicks), to.add(0.0, track.height, 0.0));
            if (facing == null) {
                return;
            }
            float yaw = facing[0];
            float pitch = Mth.clamp(facing[1], -90f, 90f);
            living.setYRot(yaw);
            living.yRotO = yaw;
            living.setXRot(pitch);
            living.xRotO = pitch;
            living.yHeadRot = yaw;
            living.yHeadRotO = yaw;
            living.yBodyRot = yaw;
            living.yBodyRotO = yaw;
        }
    }
}
