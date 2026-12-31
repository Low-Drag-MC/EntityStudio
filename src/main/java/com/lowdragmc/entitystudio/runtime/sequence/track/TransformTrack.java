package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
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
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a binding stands and which way it faces over the sequence, relative to the playback's origin: blocks along the
 * origin's axes (its facing +Z, its left +X), and yaw, pitch, roll in degrees as an entity is turned (yaw 0 faces the
 * origin's way).
 *
 * <p>A part with no keys is left alone: a position-only track does not turn its target, an angle-only one does not
 * move it. An entity takes yaw and pitch; roll is for what stands in the level by itself (a camera).
 *
 * <p>Measured from the playback's origin, or ({@link From#START}) from where the binding's body stands and faces as the
 * playback begins (doc 69 §34): a step back from wherever it is. A playback can give a binding an origin of its own
 * either way ({@link com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback#roleOrigin}).
 *
 * @implNote Unreal's 3D transform track on an Absolute section under a Transform Origin; {@link From#START} its
 *     Relative blend type, the keys added to the value before the section. No scale: nothing here scales an entity.
 */
public record TransformTrack(
        VectorCurve position, RichCurve yaw, RichCurve pitch, RichCurve roll, WhenFinished whenFinished, From from)
        implements SequenceTrack {

    /** What the keys are measured from. */
    public enum From {
        /** Where the playback is laid out. */
        ORIGIN,
        /** Where the binding's body stands and the way it faces as the playback begins. */
        START
    }

    public TransformTrack(
            VectorCurve position, RichCurve yaw, RichCurve pitch, RichCurve roll, WhenFinished whenFinished) {
        this(position, yaw, pitch, roll, whenFinished, From.ORIGIN);
    }

    public static final SequenceTrackType<TransformTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:transform", TransformTrack.class, TransformTrack::write, TransformTrack::read)
                    .playedBy(Runtime::start));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** The transform track of {@code binding}, if it has one. */
    @Nullable
    public static TransformTrack of(SequenceBinding binding) {
        for (SequenceTrack track : binding.tracks()) {
            if (track instanceof TransformTrack transform) {
                return transform;
            }
        }
        return null;
    }

    /** What moves a binding that follows another and has no transform track: a transform with no keys, on its mark. */
    @Nullable
    static TrackRuntime unkeyed(TrackContext context) {
        return Runtime.start(
                new TransformTrack(
                        new VectorCurve(), new RichCurve(), new RichCurve(), new RichCurve(), WhenFinished.KEEP),
                context);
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
        if (track.from != From.ORIGIN) {
            tag.putString("from", track.from.name());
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
                "RESTORE".equals(tag.getString("whenFinished")) ? WhenFinished.RESTORE : WhenFinished.KEEP,
                From.START.name().equals(tag.getString("from")) ? From.START : From.ORIGIN);
    }

    static void putCurve(CompoundTag tag, String key, RichCurve curve) {
        if (!curve.isEmpty()) {
            tag.put(key, RichCurveCodec.writeCurve(curve));
        }
    }

    static RichCurve getCurve(CompoundTag tag, String key) {
        return tag.contains(key) ? RichCurveCodec.readCurve(tag.getCompound(key)) : new RichCurve();
    }

    public static void smooth(RichCurve curve) {
        for (RichCurveKey key : curve.keys()) {
            curve.setKeyInterpMode(key, RichCurveInterpMode.CUBIC, false);
        }
        curve.autoSetTangents();
    }

    public static final class Builder {

        private final VectorCurve position = new VectorCurve();
        private final RichCurve yaw = new RichCurve();
        private final RichCurve pitch = new RichCurve();
        private final RichCurve roll = new RichCurve();
        private WhenFinished whenFinished = WhenFinished.KEEP;
        private From from = From.ORIGIN;
        private boolean smooth;

        public Builder at(float time, float x, float y, float z) {
            position.x.addKey(time, x);
            position.y.addKey(time, y);
            position.z.addKey(time, z);
            return this;
        }

        public Builder facing(float time, float yaw, float pitch) {
            this.yaw.addKey(time, yaw);
            this.pitch.addKey(time, pitch);
            return this;
        }

        public Builder key(float time, float x, float y, float z, float yaw, float pitch) {
            return at(time, x, y, z).facing(time, yaw, pitch);
        }

        /** A camera's Dutch angle. */
        public Builder roll(float time, float degrees) {
            roll.addKey(time, degrees);
            return this;
        }

        /** Eased through its keys instead of linear. */
        public Builder smooth() {
            this.smooth = true;
            return this;
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        /** Measured from where the body stands and faces as the playback begins, not the origin. */
        public Builder fromStart() {
            this.from = From.START;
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
            return new TransformTrack(position, yaw, pitch, roll, whenFinished, from);
        }
    }

    private static final class Runtime implements TrackRuntime {

        /** Below this change it is not put again, so a body held still is not teleported every tick. */
        private static final double MOVED = 1e-4;

        private final TransformTrack track;
        private final TrackContext context;

        @Nullable
        private Vec3 beforePosition;

        private float beforeYaw;
        private float beforePitch;

        @Nullable
        private Quaternionf beforeRotation;

        /** Put back where it stood before any playback moved it ({@link SequenceRestores}). */
        @Nullable
        private Entity restoring;

        @Nullable
        private Vec3 lastPosition;

        private float lastYaw = Float.NaN;
        private float lastPitch = Float.NaN;

        /** What it was put by: the one of a prefab saved meanwhile stands there level, whatever pitch is keyed. */
        @Nullable
        private MovementComponent lastMover;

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

        /** Whoever seeks may have moved the body first (an editor's preview stands it back where it starts). */
        @Override
        public void sought(float time) {
            lastPosition = null;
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
            TrackContext.Frame frame = context.frameAt(time);
            if (frame.awaited()) {
                return;
            }
            SequenceOrigin origin = frame.from();
            // following something, what is not keyed is on it and turned as it is: no keys are no offset
            boolean following = frame.following();
            Vec3 position = local.placedPosition();
            if (track.hasPosition() || following) {
                Vector3f at = track.position.eval(time, new Vector3f());
                position = origin.toLevel(at.x, at.y, at.z);
            }
            Quaternionf rotation = local.placedRotation();
            if (track.hasRotation() || frame.turned()) {
                Quaternionf turned = Orientation.toRotation(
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
                // as Simulations.moveTo puts them: a mover's facing, not its controller's look
                beforeYaw = Simulations.yawOf(entity);
                beforePitch = Simulations.pitchOf(entity);
                if (track.whenFinished == WhenFinished.RESTORE) {
                    restoring = entity;
                    SequenceRestores.capture(entity, STOOD, () -> Stood.of(entity));
                }
            }
            TrackContext.Frame frame = context.frameAt(time);
            if (frame.awaited()) {
                return;
            }
            SequenceOrigin origin = frame.from();
            boolean following = frame.following();
            Vec3 position = entity.position();
            if (track.hasPosition() || following) {
                Vector3f at = track.position.eval(time, new Vector3f());
                position = origin.toLevel(at.x, at.y, at.z);
            }
            float yaw = Simulations.yawOf(entity);
            float pitch = Simulations.pitchOf(entity);
            if (track.hasRotation() || frame.turned()) {
                Quaternionf turned = Orientation.toQuaternion(
                        track.yaw.eval(time, 0f), track.pitch.eval(time, 0f), 0f, new Quaternionf());
                Vector3f angles = Orientation.yawPitchRollOf(origin.toLevel(turned, turned), new Vector3f());
                yaw = angles.x;
                pitch = angles.y;
            }
            float approach = context.player().approach();
            if (approach > 0f && time < approach) {
                // eased from where it stood: stepping onto its mark rather than snapped to it
                float w = time / approach;
                w = w * w * (3f - 2f * w);
                position = beforePosition.lerp(position, w);
                yaw = beforeYaw + Mth.wrapDegrees(yaw - beforeYaw) * w;
                pitch = Mth.lerp(w, beforePitch, pitch);
            }
            put(entity, position, yaw, pitch);
        }

        private void put(Entity entity, Vec3 position, float yaw, float pitch) {
            MovementComponent mover = ESEntityRuntime.drivingMover(entity);
            if (lastPosition != null
                    && (mover == null || mover == lastMover)
                    && lastPosition.distanceToSqr(position) < MOVED * MOVED
                    && Math.abs(Mth.wrapDegrees(yaw - lastYaw)) < MOVED
                    && Math.abs(pitch - lastPitch) < MOVED
                    && entity.position().distanceToSqr(position) < MOVED * MOVED) {
                return;
            }
            lastMover = mover;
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
                // a tree of this playback's own: nobody else can have moved it
                if (!local.isDestroyed() && beforeRotation != null) {
                    local.place(beforePosition, beforeRotation);
                }
                return;
            }
            // skipped for a player gone to another dimension, where the place it stood means nothing
            Entity entity = target.entity();
            if (stood != null && entity != null) {
                Simulations.moveTo(entity, stood.position, stood.yaw, stood.pitch);
            }
        }
    }

    private static final String STOOD = "transform";

    private record Stood(Vec3 position, float yaw, float pitch) {

        static Stood of(Entity entity) {
            return new Stood(entity.position(), Simulations.yawOf(entity), Simulations.pitchOf(entity));
        }
    }

    /**
     * A client's copy of an entity its server moves, put where the keys have it on every evaluation — each frame, on the
     * client's clock, as the sequence's camera is: what the server sends comes a tick at a time and a few ticks late, so
     * a body followed from the server would step, or trail the camera filming it (doc 69 §22.3). The server still moves
     * the entity itself (what collides, what is hit, what other systems see), and the two agree to within the client's
     * drift from its server.
     *
     * <p>Not for a body its mover drives (the mover's own correction places it).
     *
     * @implNote Unreal evaluates a sequence on every machine, and each puts its own copy of the actors.
     */
    private static final class Copy implements TrackRuntime {

        private final TransformTrack track;
        private final TrackContext context;
        private boolean placed;

        /** Where it stood when first seen here: what an approach eases it from, as the server's track does. */
        private Vec3 stood = Vec3.ZERO;

        private float stoodYaw;
        private float stoodPitch;

        @Nullable
        private Entity restoring;

        private Copy(TransformTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            if (entity == null) {
                // not arrived yet: placed when it does
                return;
            }
            if (!ours(entity)) {
                placed = true;
                return;
            }
            TrackContext.Frame frame = context.frameAt(time);
            if (frame.awaited()) {
                // what it follows has not arrived either: placed when that has
                return;
            }
            if (!placed) {
                placed = true;
                stood = entity.position();
                stoodYaw = Simulations.yawOf(entity);
                stoodPitch = Simulations.pitchOf(entity);
                if (track.whenFinished == WhenFinished.RESTORE) {
                    restoring = entity;
                    SequenceRestores.capture(entity, STOOD, () -> Stood.of(entity));
                }
            }
            SequenceOrigin origin = frame.from();
            boolean positioned = track.hasPosition() || frame.following();
            // what is not keyed is the server's: a look-at turns it there, and the turn arrives as any turn does
            boolean turned = (track.hasRotation() || frame.turned()) && !lookedElsewhere();
            if (!positioned && !turned) {
                return;
            }
            float yaw = 0f;
            float pitch = 0f;
            if (turned) {
                Quaternionf keyed = Orientation.toQuaternion(
                        track.yaw.eval(time, 0f), track.pitch.eval(time, 0f), 0f, new Quaternionf());
                Vector3f angles = Orientation.yawPitchRollOf(origin.toLevel(keyed, keyed), new Vector3f());
                yaw = angles.x;
                pitch = Mth.clamp(angles.y, -90f, 90f);
                float w = approached(time);
                if (w < 1f) {
                    yaw = stoodYaw + Mth.wrapDegrees(yaw - stoodYaw) * w;
                    pitch = Mth.lerp(w, stoodPitch, pitch);
                }
            }
            // A living body is eased towards a target each tick. Aimed where the keys have it a tick on, it walks the
            // way the keys go and its legs swing; the next frame puts it exact again. Reached in the one tick: aimed
            // anew every frame, an ease over more would start over each time and never arrive, the server's turns
            // (which share the target) included
            Vec3 position = positioned ? keyedAt(origin, time) : null;
            Vec3 ahead = positioned ? keyedAt(origin, time + context.player().rate() / 20f) : null;
            put(entity, position, ahead, yaw, pitch, turned);
        }

        /** Where the keys have it at {@code time}, eased from where it stood over an approach. */
        private Vec3 keyedAt(SequenceOrigin origin, float time) {
            Vector3f at = track.position.eval(time, new Vector3f());
            Vec3 keyed = origin.toLevel(at.x, at.y, at.z);
            float w = approached(time);
            return w < 1f ? stood.lerp(keyed, w) : keyed;
        }

        /** How far onto its mark an approach has brought it: the server track's smoothstep, on this clock. */
        private float approached(float time) {
            float approach = context.player().approach();
            if (approach <= 0f || time >= approach) {
                return 1f;
            }
            float w = Math.max(0f, time / approach);
            return w * w * (3f - 2f * w);
        }

        /** Snapped back too, where the server's track restores its body. */
        @Override
        public void finish() {
            Stood back = restoring == null ? null : SequenceRestores.release(restoring, STOOD);
            restoring = null;
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            if (back != null && entity != null) {
                put(entity, back.position, back.position, back.yaw, back.pitch, true);
            }
        }

        /**
         * Any body but one its mover drives: that copy is drawn from the mover's own state — the server's frames, or
         * this client's prediction — which a frame's placing would fight. A player included: another's is eased as any
         * living body is, and this client's own is put there outright (its client says where it is, so a target to ease
         * to is never read; the server's teleport each tick lands between frames and is put right before the next is
         * drawn).
         */
        private static boolean ours(Entity entity) {
            return ESEntityRuntime.drivingMover(entity) == null;
        }

        /**
         * Whether a look-at turns this binding. The server then overrides the keyed facing, so putting the copy at it
         * would show it turning from there to where it looks.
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

        /**
         * Puts what is keyed — the place when {@code position} is given, the facing when {@code turned} — and leaves the
         * rest as the server last said it.
         *
         * @param ahead where a living body's next tick puts it
         */
        private static void put(
                Entity entity, @Nullable Vec3 position, @Nullable Vec3 ahead, float yaw, float pitch, boolean turned) {
            if (position != null) {
                entity.setPos(position.x, position.y, position.z);
                // drawn exactly there this frame, not eased from where the last tick left it
                entity.xo = entity.xOld = position.x;
                entity.yo = entity.yOld = position.y;
                entity.zo = entity.zOld = position.z;
            }
            if (turned) {
                entity.setYRot(yaw);
                entity.setXRot(pitch);
                entity.yRotO = yaw;
                entity.xRotO = pitch;
            }
            if (entity instanceof LivingEntity living) {
                // its lerp target, which is where the server's moves and turns land: what is keyed from here, the rest
                // as the server sent it. A body of no life is put where a packet says at once, before this each frame;
                // so is this client's own player, which never eases toward a target
                if (!living.isControlledByLocalInstance()) {
                    living.lerpTo(
                            ahead != null ? ahead.x : living.lerpTargetX(),
                            ahead != null ? ahead.y : living.lerpTargetY(),
                            ahead != null ? ahead.z : living.lerpTargetZ(),
                            turned ? yaw : living.lerpTargetYRot(),
                            turned ? pitch : living.lerpTargetXRot(),
                            1);
                }
                if (turned) {
                    living.yBodyRot = yaw;
                    living.yBodyRotO = yaw;
                    living.yHeadRot = yaw;
                    living.yHeadRotO = yaw;
                }
            }
        }
    }
}
