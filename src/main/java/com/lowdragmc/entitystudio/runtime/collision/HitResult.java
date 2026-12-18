package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * One thing a trace, a sweep or an overlap met.
 *
 * <p>Four kinds of thing can be met, and this one type says which: a volume (Component set — a part of a body), a
 * body (an entity met as its own box: Actor set, Component none), a block (Block Pos set, Actor none) or a rigid body
 * of the level's physics (Physics Body set, no Actor).
 *
 * @param entity           the entity met; null for a block or a rigid body
 * @param volume           the volume met; null for a body, a block or a rigid body
 * @param blockPos         the block met; null otherwise
 * @param face             the block face met; null otherwise
 * @param objectType       the object channel of what was met — {@code es:hurt}, {@code es:body}, {@code es:world}
 * @param location         where the travelling shape stopped — the centre, for a sweep; the contact
 *                         point for a ray
 * @param impactPoint      where the two touched
 * @param normal           for a sweep, from the contact towards the travelling shape's middle; for a ray, the
 *                         same as Impact Normal
 * @param impactNormal     out of the surface of what was met, back along the query — the one to orient a spark
 *                         or a decal by
 * @param time             how far along the query, 0 to 1
 * @param distance         from the start to {@link #location()}
 * @param traceStart       where the query started
 * @param traceEnd         where it was going
 * @param blocking         whether this one stops the query
 * @param startPenetrating whether the shape started inside it
 * @param myVolume         the volume that asked, for a query made with a volume's own shape
 * @param physicsBody      the rigid body met — a crate, of object type {@code es:physics_body}; null otherwise
 * @implNote Unreal's {@code FHitResult}, its members under the same names ({@code bBlockingHit} is Blocking,
 * {@code BoneName} is Bone). Rigid bodies: doc 56 §19. From a script (doc 47) it is taken apart by one Break node,
 * Unreal's {@code BreakHitResult}: the components a pin can carry as themselves, and the rest — the places, which are
 * doubles here — as the methods below them. It is made by {@link #make}, Unreal's {@code MakeHitResult}, rather than
 * by its constructor: the face and the object type are read off what was met there.
 */
@ScriptStruct
@ScriptClass(category = "es_collision", threadSafe = true)
public record HitResult(
        @ScriptProperty(name = "actor") @Nullable Entity entity,
        @ScriptProperty(name = "component") @Nullable ColliderComponent volume,
        @ScriptProperty @Nullable BlockPos blockPos,
        @Nullable Direction face,
        @ScriptProperty String objectType,
        Vec3 location,
        Vec3 impactPoint,
        @ScriptProperty Vector3f normal,
        @ScriptProperty Vector3f impactNormal,
        @ScriptProperty float time,
        double distance,
        Vec3 traceStart,
        Vec3 traceEnd,
        @ScriptProperty boolean blocking,
        @ScriptProperty boolean startPenetrating,
        @Nullable ColliderComponent myVolume,
        @ScriptProperty @Nullable PhysicsBody physicsBody) {

    /** A meeting with anything but a rigid body. */
    public HitResult(
            @Nullable Entity entity,
            @Nullable ColliderComponent volume,
            @Nullable BlockPos blockPos,
            @Nullable Direction face,
            String objectType,
            Vec3 location,
            Vec3 impactPoint,
            Vector3f normal,
            Vector3f impactNormal,
            float time,
            double distance,
            Vec3 traceStart,
            Vec3 traceEnd,
            boolean blocking,
            boolean startPenetrating,
            @Nullable ColliderComponent myVolume) {
        this(
                entity,
                volume,
                blockPos,
                face,
                objectType,
                location,
                impactPoint,
                normal,
                impactNormal,
                time,
                distance,
                traceStart,
                traceEnd,
                blocking,
                startPenetrating,
                myVolume,
                null);
    }

    /** A meeting with no travelling shape — a ray, an overlap: the two normals are one. */
    public HitResult(
            @Nullable Entity entity,
            @Nullable ColliderComponent volume,
            @Nullable BlockPos blockPos,
            @Nullable Direction face,
            String objectType,
            Vec3 location,
            Vec3 impactPoint,
            Vector3f normal,
            float time,
            double distance,
            Vec3 traceStart,
            Vec3 traceEnd,
            boolean blocking,
            boolean startPenetrating,
            @Nullable ColliderComponent myVolume) {
        this(
                entity,
                volume,
                blockPos,
                face,
                objectType,
                location,
                impactPoint,
                normal,
                new Vector3f(normal),
                time,
                distance,
                traceStart,
                traceEnd,
                blocking,
                startPenetrating,
                myVolume);
    }

    /**
     * A hit made up for something that was found without being struck — an overlap, a body picked by area — as
     * Unreal's Targeting AOE task synthesises one ({@code UTargetingSelectionTask_AOE::ProcessOverlapResults}): the
     * location and impact point are where the body stands, the trace starts at {@code from}, and the distance is
     * between the two. There is no normal.
     *
     * <p>The trace ends at the body, where Unreal's is left at the level's zero, so a target datum made of it faces the
     * body rather than the world's centre.
     */
    public static HitResult found(
            Entity entity,
            @Nullable ColliderComponent volume,
            Vec3 from,
            @Nullable ColliderComponent myVolume,
            boolean blocking) {
        Vec3 at = entity.position();
        String type = volume != null ? volume.objectType() : CollisionChannels.BODY_ID;
        return new HitResult(
                entity,
                volume,
                null,
                null,
                type,
                at,
                at,
                new Vector3f(),
                1f,
                at.distanceTo(from),
                from,
                at,
                blocking,
                false,
                myVolume);
    }

    /** The same, for a rigid body of the level's physics found where it is. */
    public static HitResult found(PhysicsBody body, Vec3 from, boolean blocking) {
        Vec3 at = body.position();
        return new HitResult(
                null,
                null,
                null,
                null,
                CollisionChannels.PHYSICS_BODY_ID,
                at,
                at,
                new Vector3f(),
                new Vector3f(),
                1f,
                at.distanceTo(from),
                from,
                at,
                blocking,
                false,
                null,
                body);
    }

    /**
     * A hit put together by a script, for what takes a hit when nothing was struck. A volume given without an actor
     * was met on its body, as a query's hit on it is, and its entity is the Actor. The object type is read off what was
     * met, as a query's is — the volume's, the body's profile's, the world's for a block — and a block's face off the
     * impact normal.
     *
     * @param blocking         whether it stops the query
     * @param startPenetrating whether the shape started inside it
     * @param time             how far along the query, 0 to 1
     * @param distance         from the start to the location, in blocks
     * @param location         where the travelling shape stopped
     * @param impactPoint      where the two touched
     * @param normal           for a sweep, from the contact towards the travelling shape's middle
     * @param impactNormal     out of the surface of what was met
     * @param actor            the entity met; none for a block, and left out for a volume, whose body it is then
     * @param component        the volume met; none for a body or a block
     * @param blockPos         the block met; none otherwise
     * @param traceStart       where the query started
     * @param traceEnd         where it was going
     * @param physicsBody      the rigid body met; none otherwise
     * @implNote Unreal's is {@code UGameplayStatics::MakeHitResult}, the struct's own Make, whose Blocking Hit and
     * Initial Overlap pins are Blocking and Start Penetrating here; given no actor, its {@code FActorInstanceHandle}
     * takes the component's owner. The volume that asked is none.
     */
    @ScriptCallable(name = "makeHitResult", pure = true)
    public static HitResult make(
            boolean blocking,
            boolean startPenetrating,
            float time,
            float distance,
            Vector3d location,
            Vector3d impactPoint,
            @ScriptPin(defaultValue = "0, 1, 0") Vector3f normal,
            @ScriptPin(defaultValue = "0, 1, 0") Vector3f impactNormal,
            @Nullable Entity actor,
            @Nullable ColliderComponent component,
            @Nullable BlockPos blockPos,
            Vector3d traceStart,
            Vector3d traceEnd,
            @Nullable PhysicsBody physicsBody) {
        Entity met = actor != null ? actor : component != null ? component.host() : null;
        String type = component != null
                ? component.objectType()
                : met != null
                        ? Body.profileOf(met).objectType()
                        : blockPos != null
                                ? CollisionChannels.WORLD_ID
                                : physicsBody != null ? CollisionChannels.PHYSICS_BODY_ID : "";
        Direction face = blockPos == null ? null : Direction.getNearest(impactNormal.x, impactNormal.y, impactNormal.z);
        return new HitResult(
                met,
                component,
                blockPos == null ? null : blockPos.immutable(),
                face,
                type,
                place(location),
                place(impactPoint),
                new Vector3f(normal),
                new Vector3f(impactNormal),
                time,
                distance,
                place(traceStart),
                place(traceEnd),
                blocking,
                startPenetrating,
                null,
                met == null && component == null && blockPos == null ? physicsBody : null);
    }

    /** Whether what was met is a rigid body of the level's physics — a crate. */
    @ScriptProperty
    public boolean isPhysicsBody() {
        return physicsBody != null;
    }

    /** Whether what was met is an entity's own box rather than one of its parts. */
    @ScriptProperty
    public boolean isBody() {
        return entity != null && volume == null;
    }

    /** The bone the met volume rides; empty for a volume on no bone, a body or a block. */
    @ScriptProperty
    public String bone() {
        return volume == null ? "" : volume.bone();
    }

    /** Whether what was met is a block. */
    @ScriptProperty
    public boolean isBlock() {
        return blockPos != null;
    }

    /** The name of the object the volume is mounted on — {@code Head}, {@code Chest} — or empty for a body or a block. */
    @ScriptProperty(name = "part")
    public String partName() {
        ESObject owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    /**
     * What the volume is made of — its Surface tag — for sparks and sounds; none for a body or a block.
     *
     * @implNote Unreal's {@code PhysMaterial}'s surface type.
     */
    @ScriptProperty
    public GameplayTag surface() {
        return volume == null ? GameplayTag.NONE : volume.surface();
    }

    // ---- the places, as a graph carries them ----

    /** Where the travelling shape stopped; the contact point, for a ray. */
    @ScriptProperty(name = "location")
    public Vector3d locationVector() {
        return vector(location);
    }

    /** Where the two touched. The place for a spark. */
    @ScriptProperty(name = "impactPoint")
    public Vector3d impactPointVector() {
        return vector(impactPoint);
    }

    /** How far from the start the shape stopped, in blocks. */
    @ScriptProperty(name = "distance")
    public float distanceBlocks() {
        return (float) distance;
    }

    /** Where the query started. */
    @ScriptProperty(name = "traceStart")
    public Vector3d traceStartVector() {
        return vector(traceStart);
    }

    /** Where the query was going. */
    @ScriptProperty(name = "traceEnd")
    public Vector3d traceEndVector() {
        return vector(traceEnd);
    }

    private static Vector3d vector(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    private static Vec3 place(Vector3d v) {
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * The same meeting as the other side sees it — Unreal's {@code GetReversedHit}: the normals point
     * the other way and the two volumes swap places.
     */
    public HitResult reversed() {
        return new HitResult(
                entity,
                myVolume,
                blockPos,
                face,
                objectType,
                location,
                impactPoint,
                new Vector3f(normal).negate(),
                new Vector3f(impactNormal).negate(),
                time,
                distance,
                traceStart,
                traceEnd,
                blocking,
                startPenetrating,
                volume,
                physicsBody);
    }

    // ---- reading a multi answer ----

    /**
     * The first hit in a list that blocks — the single answer, out of the multi one; null when nothing
     * blocked. The last hit of a channel answer, the first of an object-type one (every hit of which
     * blocks).
     */
    @Nullable
    public static HitResult firstBlocking(List<HitResult> hits) {
        for (HitResult each : hits) {
            if (each.blocking()) {
                return each;
            }
        }
        return null;
    }

    /**
     * The nearest hit on each entity, nearest first — one per body, however many of its parts were met: what to damage
     * from when a sweep went through a head and a chest. A vanilla part's hit counts for its owner
     * ({@link Body#ownerOf}): a sweep through a dragon's head and neck is one hit on the dragon.
     *
     * @param hits a trace's hits, nearest first
     */
    @ScriptCallable(name = "firstHitPerActor", pure = true)
    public static List<HitResult> firstPerEntity(List<HitResult> hits) {
        List<HitResult> out = new ArrayList<>(hits.size());
        List<Entity> seen = new ArrayList<>(hits.size());
        for (HitResult each : hits) {
            Entity owner = Body.ownerOf(each.entity());
            if (owner != null && !seen.contains(owner)) {
                seen.add(owner);
                out.add(each);
            }
        }
        return out;
    }

    /**
     * The entities a list of hits met, each once, in the order they were first met — a vanilla part's owner for the part
     * ({@link Body#ownerOf}).
     *
     * @param hits the hits
     */
    @ScriptCallable(name = "getActorsFromHits", pure = true)
    public static List<Entity> entities(List<HitResult> hits) {
        List<Entity> out = new ArrayList<>(hits.size());
        for (HitResult each : hits) {
            Entity owner = Body.ownerOf(each.entity());
            if (owner != null && !out.contains(owner)) {
                out.add(owner);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        String what = blockPos != null
                ? "block " + blockPos.toShortString()
                : physicsBody != null
                        ? physicsBody.toString()
                        : entity == null
                                ? "nothing"
                                : entity.getName().getString() + (volume == null ? " (body)" : "/" + partName());
        return "HitResult[" + what + " at " + time + (blocking ? " blocking" : "")
                + (startPenetrating ? " initial" : "") + "]";
    }
}
