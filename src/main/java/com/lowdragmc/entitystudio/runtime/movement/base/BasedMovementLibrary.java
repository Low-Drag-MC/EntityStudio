package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>What a body stands on, asked about and measured against</b> — Unreal's {@code UBasedMovementUtils}
 * ({@code BasedMovementUtils.h:66-151}), every function a blueprint can call: whether a base moves, where it is and how
 * fast, and locations, directions and rotations taken onto it and back. A base is what Get Movement Base hands out. Its
 * part (Unreal's bone) comes with it, so nothing here takes a bone name.
 *
 * <p>⚠️ A rotation here is the body's three angles: {@code x} pitch, {@code y} yaw, {@code z} roll, in Minecraft's
 * convention, the way Get Actor Yaw reads them. Set World Rotation uses a different convention, and its yaw turns the
 * other way.
 *
 * <p>Locations are doubles, as Unreal's are. Ten million blocks out, a float can only hold whole blocks.
 */
@ScriptClass(category = "es_movement")
public final class BasedMovementLibrary {

    private BasedMovementLibrary() {
    }

    /**
     * Where a base is and how it is turned.
     *
     * @param location where it is, in the world; zero with no base
     * @param rotation how it is turned; none with no base
     * @param valid    whether there is a base
     */
    @ScriptStruct
    public record BaseTransform(@ScriptProperty Vector3d location, @ScriptProperty Quaternionf rotation,
                                @ScriptProperty boolean valid) {
    }

    /**
     * How fast a base moves, and whether there was one to ask.
     *
     * @param worldVelocity  blocks per second, world space; zero with no base
     * @param didGetVelocity whether there was a base
     */
    @ScriptStruct
    public record BaseVelocity(@ScriptProperty Vector3f worldVelocity, @ScriptProperty boolean didGetVelocity) {
    }

    /**
     * A location taken onto a base or off it.
     *
     * @param location the location; zero with no base
     * @param valid    whether there was a base
     */
    @ScriptStruct
    public record BasedLocation(@ScriptProperty Vector3d location, @ScriptProperty boolean valid) {
    }

    /**
     * A direction taken onto a base or off it.
     *
     * @param direction the direction; zero with no base
     * @param valid     whether there was a base
     */
    @ScriptStruct
    public record BasedDirection(@ScriptProperty Vector3f direction, @ScriptProperty boolean valid) {
    }

    /**
     * A rotation taken onto a base or off it.
     *
     * @param rotation x pitch, y yaw, z roll, degrees; zero with no base
     * @param valid    whether there was a base
     */
    @ScriptStruct
    public record BasedRotation(@ScriptProperty Vector3f rotation, @ScriptProperty boolean valid) {
    }

    // ---- the base itself ----

    /**
     * Whether a base can move — Unreal's {@code IsADynamicBase}. Every base here can: an entity, a rigid body.
     *
     * @param movementBase the base; unwired or gone, false
     */
    @ScriptCallable(keywords = {"movable", "moving platform"})
    public static boolean isADynamicBase(@Nullable MovementBase movementBase) {
        return live(movementBase) && movementBase.isDynamic();
    }

    /**
     * Whether a physics engine moves a base — Unreal's {@code IsBaseSimulatingPhysics}: a MineBox3D dynamic body.
     *
     * <p>⚠️ On a client, a rigid body is a kinematic copy of the server's, so this is false there. Only the server's
     * answer describes the body itself.
     *
     * @param movementBase the base; unwired or gone, false
     */
    @ScriptCallable(keywords = {"physics", "rigid body", "simulated"})
    public static boolean isBaseSimulatingPhysics(@Nullable MovementBase movementBase) {
        return live(movementBase) && movementBase.simulatesPhysics();
    }

    /**
     * Where a base is and how it is turned, now — Unreal's {@code GetMovementBaseTransform}. For an entity, that is
     * where it stands, turned by its yaw. For a rigid body, it is the body's origin.
     *
     * @param movementBase the base
     */
    @ScriptCallable(keywords = {"base location", "base rotation", "platform transform"})
    @ScriptPin(split = true)
    public static BaseTransform getMovementBaseTransform(@Nullable MovementBase movementBase) {
        Vector3d location = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        boolean valid = pose(movementBase, location, rotation);
        return new BaseTransform(location, new Quaternionf(rotation), valid);
    }

    /**
     * How fast a base moves at its own location — Unreal's {@code GetMovementBaseVelocity}. For a base that turns,
     * Get Movement Base Velocity At Point gives the speed where something stands on it.
     *
     * @param movementBase the base
     */
    @ScriptCallable(keywords = {"platform speed", "base speed"})
    @ScriptPin(split = true)
    public static BaseVelocity getMovementBaseVelocity(@Nullable MovementBase movementBase) {
        Vector3d location = new Vector3d();
        if (!pose(movementBase, location, new Quaterniond())) {
            return new BaseVelocity(new Vector3f(), false);
        }
        return velocityAt(movementBase, location);
    }

    /**
     * How fast a base's point at a world location moves, its turn included — Unreal's
     * {@code GetMovementBaseVelocityAtPoint}. This is what a body standing there takes with it when it jumps off. Zero
     * for a kind of base that cannot say, as Unreal's is for a base that is no physics body.
     *
     * @param movementBase the base
     * @param worldPoint   where on it, world space
     */
    @ScriptCallable(keywords = {"platform speed", "base speed", "tangential"})
    @ScriptPin(split = true)
    public static BaseVelocity getMovementBaseVelocityAtPoint(@Nullable MovementBase movementBase,
                                                              Vector3d worldPoint) {
        if (!live(movementBase)) {
            return new BaseVelocity(new Vector3f(), false);
        }
        return velocityAt(movementBase, worldPoint);
    }

    /**
     * The entity a base is, or is part of — a boat, a shulker, a minecart. None for a rigid body.
     *
     * @param movementBase the base
     */
    @Nullable
    @ScriptCallable(keywords = {"base owner", "base actor", "platform entity"})
    public static Entity getMovementBaseEntity(@Nullable MovementBase movementBase) {
        if (!live(movementBase)) {
            return null;
        }
        MovementBaseKind kind = MovementBaseKinds.byIndex(movementBase.kind());
        return kind == null ? null : kind.entityOf(movementBase);
    }

    /**
     * What kind of thing a base is, by its kind's id: {@code entitystudio:entity}, {@code minebox3d:body}, or one
     * another mod adds. Empty with no base.
     *
     * @param movementBase the base
     */
    @ScriptCallable(keywords = {"base type", "rigid body", "entity"})
    public static String getMovementBaseKind(@Nullable MovementBase movementBase) {
        if (!live(movementBase)) {
            return "";
        }
        MovementBaseKind kind = MovementBaseKinds.byIndex(movementBase.kind());
        return kind == null ? "" : kind.id().toString();
    }

    // ---- onto a base and back, by the base ----

    /**
     * A location on a base, in the world — Unreal's {@code TransformBasedLocationToWorld}, read against where the
     * base is now.
     *
     * @param movementBase  the base
     * @param localLocation where on it, in its own frame
     */
    @ScriptCallable(keywords = {"local to world", "base space"})
    @ScriptPin(split = true)
    public static BasedLocation transformBasedLocationToWorld(@Nullable MovementBase movementBase,
                                                              Vector3d localLocation) {
        Vector3d position = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, position, rotation)) {
            return new BasedLocation(new Vector3d(), false);
        }
        return new BasedLocation(rotation.transform(localLocation, new Vector3d()).add(position), true);
    }

    /**
     * A world location, in a base's own frame — Unreal's {@code TransformWorldLocationToBased}.
     *
     * @param movementBase       the base
     * @param worldSpaceLocation where, in the world
     */
    @ScriptCallable(keywords = {"world to local", "base space"})
    @ScriptPin(split = true)
    public static BasedLocation transformWorldLocationToBased(@Nullable MovementBase movementBase,
                                                              Vector3d worldSpaceLocation) {
        Vector3d position = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, position, rotation)) {
            return new BasedLocation(new Vector3d(), false);
        }
        return new BasedLocation(rotation.transformInverse(worldSpaceLocation.sub(position, new Vector3d())), true);
    }

    /**
     * A direction in a base's frame, in the world — Unreal's {@code TransformBasedDirectionToWorld}.
     *
     * @param movementBase   the base
     * @param localDirection the direction, in its own frame
     */
    @ScriptCallable(keywords = {"local to world", "base space"})
    @ScriptPin(split = true)
    public static BasedDirection transformBasedDirectionToWorld(@Nullable MovementBase movementBase,
                                                                Vector3fc localDirection) {
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, new Vector3d(), rotation)) {
            return new BasedDirection(new Vector3f(), false);
        }
        return new BasedDirection(new Quaternionf(rotation).transform(localDirection, new Vector3f()), true);
    }

    /**
     * A world direction, in a base's own frame — Unreal's {@code TransformWorldDirectionToBased}.
     *
     * @param movementBase        the base
     * @param worldSpaceDirection the direction, in the world
     */
    @ScriptCallable(keywords = {"world to local", "base space"})
    @ScriptPin(split = true)
    public static BasedDirection transformWorldDirectionToBased(@Nullable MovementBase movementBase,
                                                                Vector3fc worldSpaceDirection) {
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, new Vector3d(), rotation)) {
            return new BasedDirection(new Vector3f(), false);
        }
        return new BasedDirection(new Quaternionf(rotation).transformInverse(worldSpaceDirection, new Vector3f()),
                true);
    }

    /**
     * A rotation on a base, in the world — Unreal's {@code TransformBasedRotatorToWorld}: facing the base's bow on a
     * boat that has turned is facing where the bow points now.
     *
     * <p>⚠️ The body's angles, as Get Actor Yaw reads them. Set World Rotation's yaw turns the other way.
     *
     * @param movementBase the base
     * @param localRotator x pitch, y yaw, z roll, degrees, against the base
     */
    @ScriptCallable(keywords = {"local to world", "base space", "facing"})
    @ScriptPin(split = true)
    public static BasedRotation transformBasedRotatorToWorld(@Nullable MovementBase movementBase,
                                                             Vector3fc localRotator) {
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, new Vector3d(), rotation)) {
            return new BasedRotation(new Vector3f(), false);
        }
        return new BasedRotation(transformRotatorToWorld(new Quaternionf(rotation), localRotator), true);
    }

    /**
     * A world rotation, against a base — Unreal's {@code TransformWorldRotatorToBased}.
     *
     * <p>⚠️ The body's angles, as Get Actor Yaw reads them. Set World Rotation's yaw turns the other way.
     *
     * @param movementBase      the base
     * @param worldSpaceRotator x pitch, y yaw, z roll, degrees, in the world
     */
    @ScriptCallable(keywords = {"world to local", "base space", "facing"})
    @ScriptPin(split = true)
    public static BasedRotation transformWorldRotatorToBased(@Nullable MovementBase movementBase,
                                                             Vector3fc worldSpaceRotator) {
        Quaterniond rotation = new Quaterniond();
        if (!pose(movementBase, new Vector3d(), rotation)) {
            return new BasedRotation(new Vector3f(), false);
        }
        return new BasedRotation(transformRotatorToLocal(new Quaternionf(rotation), worldSpaceRotator), true);
    }

    // ---- onto a frame and back, by its numbers ----

    /**
     * A location in a frame, in the world — Unreal's {@code TransformLocationToWorld}: rotated by the frame's
     * rotation, then moved by its location.
     *
     * @param basePos       the frame's location
     * @param baseQuat      the frame's rotation
     * @param localLocation where, in the frame
     */
    @ScriptCallable(keywords = {"local to world"})
    public static Vector3d transformLocationToWorld(Vector3d basePos, Quaternionfc baseQuat, Vector3d localLocation) {
        return new Quaterniond(baseQuat.x(), baseQuat.y(), baseQuat.z(), baseQuat.w()).transform(localLocation,
                new Vector3d()).add(basePos);
    }

    /**
     * A world location, in a frame — Unreal's {@code TransformLocationToLocal}.
     *
     * @param basePos            the frame's location
     * @param baseQuat           the frame's rotation
     * @param worldSpaceLocation where, in the world
     */
    @ScriptCallable(keywords = {"world to local"})
    public static Vector3d transformLocationToLocal(Vector3d basePos, Quaternionfc baseQuat,
                                                    Vector3d worldSpaceLocation) {
        return new Quaterniond(baseQuat.x(), baseQuat.y(), baseQuat.z(), baseQuat.w())
                .transformInverse(worldSpaceLocation.sub(basePos, new Vector3d()));
    }

    /**
     * A direction in a frame, in the world — Unreal's {@code TransformDirectionToWorld}.
     *
     * @param baseQuat       the frame's rotation
     * @param localDirection the direction, in the frame
     */
    @ScriptCallable(keywords = {"local to world"})
    public static Vector3f transformDirectionToWorld(Quaternionfc baseQuat, Vector3fc localDirection) {
        return baseQuat.transform(localDirection, new Vector3f());
    }

    /**
     * A world direction, in a frame — Unreal's {@code TransformDirectionToLocal}.
     *
     * @param baseQuat            the frame's rotation
     * @param worldSpaceDirection the direction, in the world
     */
    @ScriptCallable(keywords = {"world to local"})
    public static Vector3f transformDirectionToLocal(Quaternionfc baseQuat, Vector3fc worldSpaceDirection) {
        return baseQuat.transformInverse(worldSpaceDirection, new Vector3f());
    }

    /**
     * A rotation in a frame, in the world — Unreal's {@code TransformRotatorToWorld}: the frame's rotation, then
     * this one.
     *
     * <p>⚠️ The body's angles, as Get Actor Yaw reads them. Set World Rotation's yaw turns the other way.
     *
     * @param baseQuat     the frame's rotation
     * @param localRotator x pitch, y yaw, z roll, degrees, in the frame
     */
    @ScriptCallable(keywords = {"local to world", "facing"})
    public static Vector3f transformRotatorToWorld(Quaternionfc baseQuat, Vector3fc localRotator) {
        return rotator(new Quaternionf(baseQuat).mul(quaternion(localRotator)));
    }

    /**
     * A world rotation, in a frame — Unreal's {@code TransformRotatorToLocal}.
     *
     * <p>⚠️ The body's angles, as Get Actor Yaw reads them. Set World Rotation's yaw turns the other way.
     *
     * @param baseQuat          the frame's rotation
     * @param worldSpaceRotator x pitch, y yaw, z roll, degrees, in the world
     */
    @ScriptCallable(keywords = {"world to local", "facing"})
    public static Vector3f transformRotatorToLocal(Quaternionfc baseQuat, Vector3fc worldSpaceRotator) {
        return rotator(new Quaternionf(baseQuat).conjugate().mul(quaternion(worldSpaceRotator)));
    }

    // ----

    private static boolean live(@Nullable MovementBase base) {
        return base != null && base.isValidBase();
    }

    private static boolean pose(@Nullable MovementBase base, Vector3d position, Quaterniond rotation) {
        if (!live(base)) {
            return false;
        }
        base.pose(position, rotation);
        return true;
    }

    private static BaseVelocity velocityAt(MovementBase base, Vector3d point) {
        Vector3d velocity = new Vector3d();
        if (!base.velocityAt(point.x(), point.y(), point.z(), velocity)) {
            // a kind that cannot tell: Unreal's is zero for a base that is no physics body
            velocity.zero();
        }
        return new BaseVelocity(new Vector3f((float) velocity.x, (float) velocity.y, (float) velocity.z), true);
    }

    /** {@code (x pitch, y yaw, z roll)} as the body's rotation ({@link Orientation}). */
    private static Quaternionf quaternion(Vector3fc rotator) {
        return Orientation.toQuaternion(rotator.y(), rotator.x(), rotator.z(), new Quaternionf());
    }

    private static Vector3f rotator(Quaternionf rotation) {
        Vector3f yawPitchRoll = Orientation.yawPitchRollOf(rotation.normalize(), new Vector3f());
        return yawPitchRoll.set(yawPitchRoll.y, yawPitchRoll.x, yawPitchRoll.z);
    }
}
