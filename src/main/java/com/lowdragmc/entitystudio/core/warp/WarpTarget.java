package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A point of alignment in the world — Unreal's {@code FMotionWarpingTarget}, field for field.
 *
 * <p>Named, so a window on an animation can say which one it lands on ({@code "target"},
 * {@code "ledge"}) without knowing where it is. Immutable: a change is a new record put back in
 * the {@link WarpTargetSet} under the same name, which is what lets a set be compared and copied
 * without walking into it.
 *
 * <p>A target made {@link #at} is a place. One made {@link #following} is an entity (and optionally
 * a bone of it, or an object of its prefab — Unreal's scene component and socket), re-read every
 * tick while the warp is active — Unreal's {@code bFollowComponent}, for a lunge at something
 * that is itself moving. Both carry a {@link #locationOffset} read per
 * {@link #offsetDirection} and a {@link #rotationOffset}, so "a block short of the enemy, facing
 * it" is one target rather than arithmetic in a script.
 *
 * <p>The transform held here ({@link #x}/{@link #y}/{@link #z}/{@link #yaw}) is the resolved
 * one: where the target is after the offsets, in world blocks and body yaw. For a fixed target it
 * is what was given; for a following one it is what {@link #resolvedFrom} last computed, which is
 * what a watcher sees and what {@code /es warp} prints.
 *
 * <p>World positions are doubles. A float holds a level position to about a block eleven million blocks out, and a
 * warp is a subtraction of two such positions; every absolute position in this package is a double for that reason,
 * and only the differences — a few blocks — are floats. Unreal went to doubles for its world coordinates in 5.0 for
 * the same reason.
 *
 * <p>The lateral offsets are cached, as Unreal's are. For {@link OffsetDirection#TARGET_TO_OWNER} the "forward" axis is
 * the line from the target to the body, and that line swings as the body closes in. An offset to the side of it would
 * swing too, and a target the body is meant to circle to the left of would slide around it. Unreal computes the right
 * and up offsets once, when the target is made, and keeps them ({@code CacheOffset}); the forward one is cached too
 * only when a side offset exists ({@code bCacheForwardOffset}). This record keeps the same cache.
 *
 * @param name             the name a window's {@code warpTargetName} looks up; never empty
 * @param x                resolved location, world blocks
 * @param y                resolved location, world blocks
 * @param z                resolved location, world blocks
 * @param yaw              resolved facing, body yaw degrees
 * @param follow           whether to re-read the entity every tick
 * @param entityId         the entity followed; 0 for none
 * @param bone             the bone followed; empty for the entity's own position
 * @param mount            the mount of the entity {@link #object} is on; empty for none
 * @param object           the object of the entity's prefab followed ({@code ESObject.uuid()}: the same on every copy of
 *                         the prefab, and in every mount of it, hence {@link #mount}); null for none. Wins over
 *                         {@link #bone}, which is read only while the object has never been found
 * @param offsetDirection  how {@link #locationOffset} is read
 * @param locationOffset   {@code x} forward, {@code y} up, {@code z} right — or world axes; see
 *                         {@link OffsetDirection}
 * @param rotationOffset   degrees added to the resolved yaw
 * @param warpingPaused    a switch-off condition's {@code PauseWarping}: the animation plays as authored
 * @param rootMotionPaused a switch-off condition's {@code PauseRootMotion}: the animation plays in place
 * @param cachedOffset     the lateral (and, when a side offset exists, forward) offset frozen at
 *                         first resolution for {@link OffsetDirection#TARGET_TO_OWNER}; null until then
 */
@ScriptClass(category = "es_motion_warping")
public record WarpTarget(
        String name,
        double x,
        double y,
        double z,
        float yaw,
        boolean follow,
        int entityId,
        String bone,
        String mount,
        @Nullable UUID object,
        OffsetDirection offsetDirection,
        Vector3f locationOffset,
        float rotationOffset,
        boolean warpingPaused,
        boolean rootMotionPaused,
        CachedOffset cachedOffset) {

    /** Below this a side offset counts as none — Unreal's {@code SMALL_NUMBER} on the same test. */
    private static final float SMALL = 1e-8f;

    public WarpTarget {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("a warp target needs a name");
        }
        bone = bone == null ? "" : bone;
        mount = mount == null ? "" : mount;
        offsetDirection = offsetDirection == null ? OffsetDirection.TARGET_FORWARD : offsetDirection;
        locationOffset = locationOffset == null ? new Vector3f() : new Vector3f(locationOffset);
        if (entityId < 0) {
            throw new IllegalArgumentException("warp target '" + name + "' follows entity " + entityId);
        }
    }

    // ---- making one ----

    /** A fixed place — Unreal's {@code AddOrUpdateWarpTargetFromLocationAndRotation}. */
    public static WarpTarget at(String name, double x, double y, double z, float yaw) {
        return new WarpTarget(
                name,
                x,
                y,
                z,
                yaw,
                false,
                0,
                "",
                "",
                null,
                OffsetDirection.TARGET_FORWARD,
                null,
                0f,
                false,
                false,
                null);
    }

    /** A fixed place with no particular facing — Unreal's {@code AddOrUpdateWarpTargetFromLocation}. */
    public static WarpTarget at(String name, double x, double y, double z) {
        return at(name, x, y, z, 0f);
    }

    /**
     * An entity (and optionally a bone of it) — Unreal's {@code AddOrUpdateWarpTargetFromComponent}.
     * Its transform is unknown until {@link #resolvedFrom} runs; a window reading it before then
     * sees the origin, which is why the component resolves every following target before the
     * solver asks.
     *
     * @param follow whether to keep re-reading it; false takes the entity's transform once, at the
     *               first resolution, and stays there
     */
    public static WarpTarget following(
            String name,
            int entityId,
            String bone,
            boolean follow,
            OffsetDirection direction,
            Vector3f offset,
            float rotationOffset) {
        return following(name, entityId, bone, "", null, follow, direction, offset, rotationOffset);
    }

    /**
     * The same, at an object of a mount of the entity's: its place and facing, as Unreal's reads a scene component's.
     *
     * @param mount  the mount the object is on
     * @param object the object's uuid ({@code ESObject.uuid()}); null for none
     */
    public static WarpTarget following(
            String name,
            int entityId,
            String bone,
            String mount,
            @Nullable UUID object,
            boolean follow,
            OffsetDirection direction,
            Vector3f offset,
            float rotationOffset) {
        if (entityId <= 0) {
            throw new IllegalArgumentException("warp target '" + name + "' needs an entity to follow");
        }
        return new WarpTarget(
                name,
                0d,
                0d,
                0d,
                0f,
                follow,
                entityId,
                bone,
                mount,
                object,
                direction,
                offset,
                rotationOffset,
                false,
                false,
                null);
    }

    // ---- changing one ----

    public WarpTarget withTransform(double x, double y, double z, float yaw) {
        return new WarpTarget(
                name,
                x,
                y,
                z,
                yaw,
                follow,
                entityId,
                bone,
                mount,
                object,
                offsetDirection,
                locationOffset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cachedOffset);
    }

    /** {@code CancelFollow}: stays where it was last resolved. */
    public WarpTarget withFollow(boolean follow) {
        return new WarpTarget(
                name,
                x,
                y,
                z,
                yaw,
                follow,
                entityId,
                bone,
                mount,
                object,
                offsetDirection,
                locationOffset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cachedOffset);
    }

    public WarpTarget withPaused(boolean warpingPaused, boolean rootMotionPaused) {
        if (warpingPaused == this.warpingPaused && rootMotionPaused == this.rootMotionPaused) {
            return this;
        }
        return new WarpTarget(
                name,
                x,
                y,
                z,
                yaw,
                follow,
                entityId,
                bone,
                mount,
                object,
                offsetDirection,
                locationOffset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cachedOffset);
    }

    /** Whether this target follows an entity, re-read every tick while the warp runs. */
    @ScriptCallable(name = "isWarpTargetFollowing", pure = true)
    public boolean isFollowing() {
        return follow && entityId > 0;
    }

    /** Where this target is right now, in the level — after its offsets; a following one as it was last read. */
    @ScriptCallable(name = "getWarpTargetLocation", pure = true)
    public Vector3d location() {
        return new Vector3d(x, y, z);
    }

    /**
     * Which way a body warped to this target ends up facing, as an entity's yaw in degrees (0 south, 90 west) — after
     * its offsets.
     */
    @Override
    @ScriptCallable(name = "getWarpTargetYaw", pure = true)
    public float yaw() {
        return yaw;
    }

    /** Whether the entity's transform has ever been read into this target; a fixed one always has. */
    public boolean isResolved() {
        return entityId == 0 || cachedOffset != null || x != 0d || y != 0d || z != 0d || yaw != 0f;
    }

    /**
     * The same target with the entity's transform applied — Unreal's {@code GetTargetTrasform} plus
     * {@code CacheOffset}/{@code RecalculateOffset}.
     *
     * @param rawX     the entity's (or its bone's) position, world
     * @param rawYaw   the entity's facing, body yaw degrees
     * @param ownerX   the body being warped, for {@link OffsetDirection#TARGET_TO_OWNER}
     */
    public WarpTarget resolvedFrom(
            double rawX, double rawY, double rawZ, float rawYaw, double ownerX, double ownerY, double ownerZ) {
        Vector3f offset = new Vector3f();
        CachedOffset cache = cachedOffset;
        switch (offsetDirection) {
            case TARGET_FORWARD -> {
                Vector3f forward = WarpMath.forward(rawYaw, new Vector3f());
                Vector3f right = WarpMath.right(rawYaw, new Vector3f());
                offset.set(forward)
                        .mul(locationOffset.x)
                        .add(0f, locationOffset.y, 0f)
                        .add(right.mul(locationOffset.z));
            }
            case TARGET_TO_OWNER -> {
                // the difference is a few blocks: a float once the doubles have been subtracted
                Vector3f context =
                        new Vector3f((float) (ownerX - rawX), (float) (ownerY - rawY), (float) (ownerZ - rawZ));
                if (context.lengthSquared() < 1e-12f) {
                    context.set(0f, 0f, 1f);
                } else {
                    context.normalize();
                }
                if (cache == null) {
                    // the side offsets once, and the forward one too when a side offset exists
                    // (bCacheForwardOffset): the forward axis alone may keep swinging, because
                    // "a block short of it" means a block short from wherever we come
                    float sideYaw = WarpMath.facingYaw(0f, 0f, context.x, context.z);
                    Vector3f right = WarpMath.right(sideYaw, new Vector3f()).mul(locationOffset.z);
                    Vector3f up = new Vector3f(0f, locationOffset.y, 0f);
                    boolean cacheForward =
                            locationOffset.x > SMALL && (locationOffset.y > SMALL || locationOffset.z > SMALL);
                    Vector3f lateral = right.add(up);
                    Vector3f forward = cacheForward ? new Vector3f(context).mul(locationOffset.x) : null;
                    cache = new CachedOffset(lateral, forward);
                }
                offset.set(cache.lateral);
                if (cache.forward != null) {
                    offset.add(cache.forward);
                } else {
                    offset.add(context.mul(locationOffset.x));
                }
            }
            case WORLD -> offset.set(locationOffset);
        }
        return new WarpTarget(
                name,
                rawX + offset.x,
                rawY + offset.y,
                rawZ + offset.z,
                WarpMath.wrapDeg(rawYaw + rotationOffset),
                follow,
                entityId,
                bone,
                mount,
                object,
                offsetDirection,
                locationOffset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cache);
    }

    /** Whether the resolved transform is the same place and facing — what a modifier re-anchors on. */
    public boolean sameTransform(WarpTarget other) {
        return other != null
                && Math.abs(x - other.x) < 1e-4
                && Math.abs(y - other.y) < 1e-4
                && Math.abs(z - other.z) < 1e-4
                && Math.abs(WarpMath.deltaAngleDeg(yaw, other.yaw)) < 1e-3f;
    }

    // ---- the wire ----

    public void write(ESStateOut out) {
        out.utf(name);
        out.f64(x);
        out.f64(y);
        out.f64(z);
        out.f32(yaw);
        out.bool(follow);
        out.varInt(entityId);
        out.utf(bone);
        out.utf(mount);
        out.utf(object == null ? "" : object.toString());
        out.i8(offsetDirection.ordinal());
        out.f32(locationOffset.x);
        out.f32(locationOffset.y);
        out.f32(locationOffset.z);
        out.f32(rotationOffset);
        out.bool(warpingPaused);
        out.bool(rootMotionPaused);
        out.bool(cachedOffset != null);
        if (cachedOffset != null) {
            cachedOffset.write(out);
        }
    }

    public static WarpTarget read(ESStateIn in) {
        String name = in.utf();
        double x = in.f64();
        double y = in.f64();
        double z = in.f64();
        float yaw = in.f32();
        boolean follow = in.bool();
        int entityId = in.varInt();
        String bone = in.utf();
        String mount = in.utf();
        UUID object = uuidOrNull(in.utf());
        OffsetDirection direction = OffsetDirection.byOrdinal(in.i8());
        Vector3f offset = new Vector3f(in.f32(), in.f32(), in.f32());
        float rotationOffset = in.f32();
        boolean warpingPaused = in.bool();
        boolean rootMotionPaused = in.bool();
        CachedOffset cache = in.bool() ? CachedOffset.read(in) : null;
        return new WarpTarget(
                name.isEmpty() ? "?" : name,
                x,
                y,
                z,
                yaw,
                follow,
                Math.max(0, entityId),
                bone,
                mount,
                object,
                direction,
                offset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cache);
    }

    @Nullable
    private static UUID uuidOrNull(String text) {
        try {
            return text.isEmpty() ? null : UUID.fromString(text);
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof WarpTarget other)) {
            return false;
        }
        return name.equals(other.name)
                && x == other.x
                && y == other.y
                && z == other.z
                && yaw == other.yaw
                && follow == other.follow
                && entityId == other.entityId
                && bone.equals(other.bone)
                && mount.equals(other.mount)
                && Objects.equals(object, other.object)
                && offsetDirection == other.offsetDirection
                && locationOffset.equals(other.locationOffset)
                && rotationOffset == other.rotationOffset
                && warpingPaused == other.warpingPaused
                && rootMotionPaused == other.rootMotionPaused
                && Objects.equals(cachedOffset, other.cachedOffset);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                name,
                x,
                y,
                z,
                yaw,
                follow,
                entityId,
                bone,
                mount,
                object,
                offsetDirection,
                locationOffset,
                rotationOffset,
                warpingPaused,
                rootMotionPaused,
                cachedOffset);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder(name)
                .append('@')
                // ROOT: this text is compared between a server and a client (the debugger), which need not
                // share a locale — one with a decimal comma would disagree with every target
                .append(String.format(Locale.ROOT, "(%.2f, %.2f, %.2f) yaw %.1f", x, y, z, yaw));
        if (entityId > 0) {
            text.append(follow ? " following " : " from ").append('#').append(entityId);
            if (object != null) {
                text.append(" object ").append(mount).append(':').append(object);
            }
            if (!bone.isEmpty()) {
                text.append('/').append(bone);
            }
        }
        if (warpingPaused) {
            text.append(" [warping paused]");
        }
        if (rootMotionPaused) {
            text.append(" [root motion paused]");
        }
        return text.toString();
    }

    /** See the class note on lateral offsets. {@code forward} is null unless it was cached too. */
    public record CachedOffset(Vector3f lateral, Vector3f forward) {

        public CachedOffset {
            lateral = new Vector3f(lateral);
            forward = forward == null ? null : new Vector3f(forward);
        }

        void write(ESStateOut out) {
            out.f32(lateral.x);
            out.f32(lateral.y);
            out.f32(lateral.z);
            out.bool(forward != null);
            if (forward != null) {
                out.f32(forward.x);
                out.f32(forward.y);
                out.f32(forward.z);
            }
        }

        static CachedOffset read(ESStateIn in) {
            Vector3f lateral = new Vector3f(in.f32(), in.f32(), in.f32());
            Vector3f forward = in.bool() ? new Vector3f(in.f32(), in.f32(), in.f32()) : null;
            return new CachedOffset(lateral, forward);
        }
    }
}
