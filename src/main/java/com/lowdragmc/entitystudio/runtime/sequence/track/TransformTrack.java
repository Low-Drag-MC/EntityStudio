package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceRestores;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a binding stands and which way it faces over the sequence, measured from the playback's origin: blocks along
 * the origin's axes (its facing is +Z, its left +X), and the three angles an entity is turned by (yaw, pitch, roll, in
 * degrees; yaw 0 faces the way the origin does).
 *
 * <p>A part with no keys is left alone: a track of positions only does not turn its target, and one of angles only
 * does not move it. An entity takes the yaw and the pitch; roll is for what stands in the level by itself (a camera).
 *
 * @implNote Unreal's 3D transform track on an Absolute section under a Transform Origin. No scale: nothing here scales
 *     an entity.
 */
public record TransformTrack(
        VectorCurve position, RichCurve yaw, RichCurve pitch, RichCurve roll, WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<TransformTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:transform", TransformTrack.class, TransformTrack::write, TransformTrack::read)
                    .playedBy(Runtime::start));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    public boolean hasPosition() {
        return !position.isEmpty();
    }

    public boolean hasRotation() {
        return !yaw.isEmpty() || !pitch.isEmpty() || !roll.isEmpty();
    }

    private static CompoundTag write(TransformTrack track) {
        CompoundTag tag = new CompoundTag();
        putCurve(tag, "x", track.position.x);
        putCurve(tag, "y", track.position.y);
        putCurve(tag, "z", track.position.z);
        putCurve(tag, "yaw", track.yaw);
        putCurve(tag, "pitch", track.pitch);
        putCurve(tag, "roll", track.roll);
        if (track.whenFinished != WhenFinished.KEEP) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static TransformTrack read(CompoundTag tag) {
        VectorCurve position = new VectorCurve();
        position.x.set(getCurve(tag, "x"));
        position.y.set(getCurve(tag, "y"));
        position.z.set(getCurve(tag, "z"));
        return new TransformTrack(
                position,
                getCurve(tag, "yaw"),
                getCurve(tag, "pitch"),
                getCurve(tag, "roll"),
                "RESTORE".equals(tag.getString("whenFinished")) ? WhenFinished.RESTORE : WhenFinished.KEEP);
    }

    static void putCurve(CompoundTag tag, String key, RichCurve curve) {
        if (!curve.isEmpty()) {
            tag.put(key, RichCurveCodec.writeCurve(curve));
        }
    }

    static RichCurve getCurve(CompoundTag tag, String key) {
        return tag.contains(key) ? RichCurveCodec.readCurve(tag.getCompound(key)) : new RichCurve();
    }

    /** Turns every key of {@code curve} into a smooth one: cubic, its tangents set from its neighbours. */
    public static void smooth(RichCurve curve) {
        for (RichCurveKey key : curve.keys()) {
            curve.setKeyInterpMode(key, RichCurveInterpMode.CUBIC, false);
        }
        curve.autoSetTangents();
    }

    /** Keys written out in code. */
    public static final class Builder {

        private final VectorCurve position = new VectorCurve();
        private final RichCurve yaw = new RichCurve();
        private final RichCurve pitch = new RichCurve();
        private final RichCurve roll = new RichCurve();
        private WhenFinished whenFinished = WhenFinished.KEEP;
        private boolean smooth;

        /** Stands at ({@code x}, {@code y}, {@code z}) from the origin at {@code time}. */
        public Builder at(float time, float x, float y, float z) {
            position.x.addKey(time, x);
            position.y.addKey(time, y);
            position.z.addKey(time, z);
            return this;
        }

        /** Faces {@code yaw}, looking up or down by {@code pitch}, at {@code time}. */
        public Builder facing(float time, float yaw, float pitch) {
            this.yaw.addKey(time, yaw);
            this.pitch.addKey(time, pitch);
            return this;
        }

        /** Both at once. */
        public Builder key(float time, float x, float y, float z, float yaw, float pitch) {
            return at(time, x, y, z).facing(time, yaw, pitch);
        }

        /** Tilted about the way it faces by {@code degrees} at {@code time}: a camera's Dutch angle. */
        public Builder roll(float time, float degrees) {
            roll.addKey(time, degrees);
            return this;
        }

        /** Eased through its keys rather than going straight from one to the next. */
        public Builder smooth() {
            this.smooth = true;
            return this;
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        public TransformTrack build() {
            if (smooth) {
                TransformTrack.smooth(position.x);
                TransformTrack.smooth(position.y);
                TransformTrack.smooth(position.z);
                TransformTrack.smooth(yaw);
                TransformTrack.smooth(pitch);
                TransformTrack.smooth(roll);
            }
            return new TransformTrack(position, yaw, pitch, roll, whenFinished);
        }
    }

    private static final class Runtime implements TrackRuntime {

        /** Less than this from where it was last put, and it is not put again: a body held still is not teleported every tick. */
        private static final double MOVED = 1e-4;

        private final TransformTrack track;
        private final TrackContext context;

        @Nullable
        private Vec3 beforePosition;

        private float beforeYaw;
        private float beforePitch;

        @Nullable
        private Quaternionf beforeRotation;

        /** The entity this is to put back where it stood before any playback moved it ({@link SequenceRestores}). */
        @Nullable
        private Entity restoring;

        @Nullable
        private Vec3 lastPosition;

        private float lastYaw = Float.NaN;
        private float lastPitch = Float.NaN;

        private Runtime(TransformTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(TransformTrack track, TrackContext context) {
            SequenceTarget target = context.target();
            if (target == null) {
                return null;
            }
            return target.isAuthority(context.isClient()) ? new Runtime(track, context) : new Copy(track, context);
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            SequenceTarget target = context.target();
            if (target == null) {
                return;
            }
            PrefabInstance local = target.local();
            if (local != null) {
                place(local, time);
                return;
            }
            Entity entity = target.entity();
            if (entity != null) {
                place(entity, time);
            }
        }

        private void place(PrefabInstance local, float time) {
            if (local.isDestroyed()) {
                return;
            }
            if (beforePosition == null) {
                beforePosition = local.placedPosition();
                beforeRotation = local.placedRotation();
            }
            SequenceOrigin origin = context.origin();
            Vec3 position = local.placedPosition();
            if (track.hasPosition()) {
                Vector3f at = track.position.eval(time, new Vector3f());
                position = origin.toLevel(at.x, at.y, at.z);
            }
            Quaternionf rotation = local.placedRotation();
            if (track.hasRotation()) {
                Quaternionf turned = Orientation.toQuaternion(
                        track.yaw.eval(time, 0f),
                        track.pitch.eval(time, 0f),
                        track.roll.eval(time, 0f),
                        new Quaternionf());
                origin.toLevel(turned, rotation);
            }
            local.place(position, rotation);
        }

        private void place(Entity entity, float time) {
            if (beforePosition == null) {
                beforePosition = entity.position();
                beforeYaw = entity.getYRot();
                beforePitch = entity.getXRot();
                if (track.whenFinished == WhenFinished.RESTORE) {
                    restoring = entity;
                    SequenceRestores.capture(entity, STOOD, () -> Stood.of(entity));
                }
            }
            SequenceOrigin origin = context.origin();
            Vec3 position = entity.position();
            if (track.hasPosition()) {
                Vector3f at = track.position.eval(time, new Vector3f());
                position = origin.toLevel(at.x, at.y, at.z);
            }
            float yaw = entity.getYRot();
            float pitch = entity.getXRot();
            if (track.hasRotation()) {
                Quaternionf turned = Orientation.toQuaternion(
                        track.yaw.eval(time, 0f), track.pitch.eval(time, 0f), 0f, new Quaternionf());
                Vector3f angles = Orientation.yawPitchRollOf(origin.toLevel(turned, turned), new Vector3f());
                yaw = angles.x;
                pitch = angles.y;
            }
            float approach = context.player().approach();
            if (approach > 0f && time < approach) {
                // brought there from where it stood, eased: stepping onto its mark rather than put on it
                float w = time / approach;
                w = w * w * (3f - 2f * w);
                position = beforePosition.lerp(position, w);
                yaw = beforeYaw + Mth.wrapDegrees(yaw - beforeYaw) * w;
                pitch = Mth.lerp(w, beforePitch, pitch);
            }
            put(entity, position, yaw, pitch);
        }

        private void put(Entity entity, Vec3 position, float yaw, float pitch) {
            if (lastPosition != null
                    && lastPosition.distanceToSqr(position) < MOVED * MOVED
                    && Math.abs(Mth.wrapDegrees(yaw - lastYaw)) < MOVED
                    && Math.abs(pitch - lastPitch) < MOVED
                    && entity.position().distanceToSqr(position) < MOVED * MOVED) {
                return;
            }
            lastPosition = position;
            lastYaw = yaw;
            lastPitch = pitch;
            Simulations.moveTo(entity, position, yaw, pitch);
        }

        @Override
        public void finish() {
            Stood stood = restoring == null ? null : SequenceRestores.release(restoring, STOOD);
            restoring = null;
            SequenceTarget target = context.target();
            if (track.whenFinished != WhenFinished.RESTORE || beforePosition == null || target == null) {
                return;
            }
            PrefabInstance local = target.local();
            if (local != null) {
                // a tree of this playback's own: nobody else's to have moved
                if (!local.isDestroyed() && beforeRotation != null) {
                    local.place(beforePosition, beforeRotation);
                }
                return;
            }
            // not there for a player gone to another dimension, where the place it stood is nowhere
            Entity entity = target.entity();
            if (stood != null && entity != null) {
                Simulations.moveTo(entity, stood.position, stood.yaw, stood.pitch);
            }
        }
    }

    private static final String STOOD = "transform";

    /** Where a body stood, and how it was turned, before a sequence moved it. */
    private record Stood(Vec3 position, float yaw, float pitch) {

        static Stood of(Entity entity) {
            return new Stood(entity.position(), entity.getYRot(), entity.getXRot());
        }
    }

    /**
     * A client's copy of an entity its server moves. While the sequence plays the copy follows the server as any
     * entity does; where the sequence jumps (its start, a seek, being put back in step) the copy is put there at once.
     * Left to the server's word alone it would ease across over three ticks, as Minecraft eases every move it is told
     * of: a body brought to its mark at the start would be seen sliding there.
     *
     * <p>Not a body its mover drives (told of a placement by the mover's own correction), nor a player.
     */
    private static final class Copy implements TrackRuntime {

        private final TransformTrack track;
        private final TrackContext context;
        private boolean placed;
        private float last = Float.NaN;

        /** The copy this is to put back where it was before any playback put it anywhere. */
        @Nullable
        private Entity restoring;

        private Copy(TransformTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            boolean jumped = !played && time != last;
            last = time;
            if (placed && !jumped) {
                return;
            }
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            if (entity == null) {
                // not arrived yet: put when it has
                return;
            }
            if (!ours(entity)) {
                placed = true;
                return;
            }
            if (!placed) {
                placed = true;
                if (track.whenFinished == WhenFinished.RESTORE) {
                    restoring = entity;
                    SequenceRestores.capture(entity, STOOD, () -> Stood.of(entity));
                }
            }
            if (time < context.player().approach()) {
                // being brought to its mark over these moments, by the server: followed as any move is
                return;
            }
            SequenceOrigin origin = context.origin();
            Vec3 position = entity.position();
            if (track.hasPosition()) {
                Vector3f at = track.position.eval(time, new Vector3f());
                position = origin.toLevel(at.x, at.y, at.z);
            }
            float yaw = entity.getYRot();
            float pitch = entity.getXRot();
            boolean turned = track.hasRotation() && !lookedElsewhere();
            if (turned) {
                Quaternionf keyed = Orientation.toQuaternion(
                        track.yaw.eval(time, 0f), track.pitch.eval(time, 0f), 0f, new Quaternionf());
                Vector3f angles = Orientation.yawPitchRollOf(origin.toLevel(keyed, keyed), new Vector3f());
                yaw = angles.x;
                pitch = Mth.clamp(angles.y, -90f, 90f);
            }
            put(entity, position, yaw, pitch, turned);
        }

        /** Put back at once too, where the server's track puts its body back. */
        @Override
        public void finish() {
            Stood stood = restoring == null ? null : SequenceRestores.release(restoring, STOOD);
            restoring = null;
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            if (stood != null && entity != null) {
                put(entity, stood.position, stood.yaw, stood.pitch, true);
            }
        }

        private static boolean ours(Entity entity) {
            return !(entity instanceof Player) && ESEntityRuntime.drivingMover(entity) == null;
        }

        /**
         * Whether a look-at turns this binding: what the transform track keys of its facing is then overridden on the
         * server, and putting the copy to the keyed facing would have it seen turning from there to where it looks.
         */
        private boolean lookedElsewhere() {
            SequenceBinding binding = context.binding();
            if (binding != null) {
                for (SequenceTrack other : binding.tracks()) {
                    if (other instanceof LookAtTrack) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static void put(Entity entity, Vec3 position, float yaw, float pitch, boolean turned) {
            entity.moveTo(position.x, position.y, position.z, yaw, pitch);
            // and where it is easing to, or the next tick takes it back towards where the server last said
            entity.lerpTo(position.x, position.y, position.z, yaw, pitch, 1);
            if (turned && entity instanceof LivingEntity living) {
                living.yBodyRot = yaw;
                living.yBodyRotO = yaw;
                living.yHeadRot = yaw;
                living.yHeadRotO = yaw;
            }
        }
    }
}
