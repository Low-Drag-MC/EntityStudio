package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One thing a trace, a sweep or an overlap met</b> — Unreal's {@code FHitResult} (doc 41 §5.2).
 *
 * <p>Three kinds of thing can be met, and this one type says which: a <b>volume</b>
 * ({@link #volume()} set — a part of a body), a <b>body</b> (an entity met as its own box:
 * {@link #entity()} set, {@link #volume()} null) or a <b>block</b> ({@link #blockPos()} set,
 * {@link #entity()} null).
 *
 * @param entity           the entity met; null for a block
 * @param volume           the volume met; null for a body or a block
 * @param blockPos         the block met; null otherwise
 * @param face             the block face met; null otherwise
 * @param objectType       the object channel of what was met
 * @param location         where the travelling shape stopped — the centre, for a sweep; the contact
 *                         point for a ray (Unreal's {@code Location})
 * @param impactPoint      where the two touched (Unreal's {@code ImpactPoint})
 * @param normal           Unreal's {@code Normal}: for a sweep, from the contact towards the travelling
 *                         shape's middle; for a ray, the same as {@code impactNormal}
 * @param impactNormal     Unreal's {@code ImpactNormal}: out of the surface of what was met, back along
 *                         the query
 * @param time             how far along the query, {@code [0, 1]}
 * @param distance         from the start to {@link #location()}
 * @param traceStart       where the query started
 * @param traceEnd         where it was going
 * @param blocking         whether this one stops the query (Unreal's {@code bBlockingHit})
 * @param startPenetrating whether the shape started inside it
 * @param myVolume         the volume that asked, for a query made with a volume's own shape
 */
public record HitResult(@Nullable Entity entity, @Nullable ColliderComponent volume,
                        @Nullable BlockPos blockPos, @Nullable Direction face, String objectType,
                        Vec3 location, Vec3 impactPoint, Vector3f normal, Vector3f impactNormal,
                        float time, double distance, Vec3 traceStart, Vec3 traceEnd,
                        boolean blocking, boolean startPenetrating,
                        @Nullable ColliderComponent myVolume) {

    /** A meeting with no travelling shape — a ray, an overlap: the two normals are one. */
    public HitResult(@Nullable Entity entity, @Nullable ColliderComponent volume, @Nullable BlockPos blockPos,
                     @Nullable Direction face, String objectType, Vec3 location, Vec3 impactPoint, Vector3f normal,
                     float time, double distance, Vec3 traceStart, Vec3 traceEnd, boolean blocking,
                     boolean startPenetrating, @Nullable ColliderComponent myVolume) {
        this(entity, volume, blockPos, face, objectType, location, impactPoint, normal, new Vector3f(normal), time,
                distance, traceStart, traceEnd, blocking, startPenetrating, myVolume);
    }

    /**
     * <b>A hit made up for something that was found without being struck</b> — an overlap, a body picked
     * by area: Unreal's Targeting AOE task synthesises one the same way ({@code TargetingSelectionTask_AOE.cpp:241–295}):
     * the location and impact point are where the body stands, the trace starts at {@code from}, and the
     * distance is between the two. There is no normal.
     *
     * <p>⚠️ The trace <b>ends at the body</b>, where Unreal's is left at the level's zero — so a target
     * datum made of it faces the body rather than the world's centre.
     */
    public static HitResult found(Entity entity, @Nullable ColliderComponent volume, Vec3 from,
                                  @Nullable ColliderComponent myVolume, boolean blocking) {
        Vec3 at = entity.position();
        String type = volume != null ? volume.objectType()
                : com.lowdragmc.entitystudio.core.collision.CollisionChannels.BODY_ID;
        return new HitResult(entity, volume, null, null, type, at, at, new Vector3f(), 1f, at.distanceTo(from),
                from, at, blocking, false, myVolume);
    }

    /** Whether what was met is an entity's own box rather than one of its parts. */
    public boolean isBody() {
        return entity != null && volume == null;
    }

    /** The bone the met volume rides — Unreal's {@code BoneName}; empty for a volume on no bone, a body or a block. */
    public String bone() {
        return volume == null ? "" : volume.bone();
    }

    /** Whether what was met is a block. */
    public boolean isBlock() {
        return blockPos != null;
    }

    /** The name of the object the volume is mounted on — {@code Head}, {@code Chest} — or empty for a body or a block. */
    public String partName() {
        ESObject owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    /** The volume's surface, or {@link GameplayTag#NONE}. Unreal's {@code PhysMaterial}'s surface type. */
    public GameplayTag surface() {
        return volume == null ? GameplayTag.NONE : volume.surface();
    }

    /**
     * The same meeting as the other side sees it — Unreal's {@code GetReversedHit}: the normals point
     * the other way and the two volumes swap places.
     */
    public HitResult reversed() {
        return new HitResult(entity, myVolume, blockPos, face, objectType, location, impactPoint,
                new Vector3f(normal).negate(), new Vector3f(impactNormal).negate(), time, distance, traceStart,
                traceEnd, blocking, startPenetrating, volume);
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

    /** The nearest hit on each entity, nearest first — one per body, however many of its parts were met. */
    public static List<HitResult> firstPerEntity(List<HitResult> hits) {
        List<HitResult> out = new ArrayList<>(hits.size());
        List<Entity> seen = new ArrayList<>(hits.size());
        for (HitResult each : hits) {
            if (each.entity() != null && !seen.contains(each.entity())) {
                seen.add(each.entity());
                out.add(each);
            }
        }
        return out;
    }

    /** The entities a list of hits met, each once, in the order they were first met. */
    public static List<Entity> entities(List<HitResult> hits) {
        List<Entity> out = new ArrayList<>(hits.size());
        for (HitResult each : hits) {
            if (each.entity() != null && !out.contains(each.entity())) {
                out.add(each.entity());
            }
        }
        return out;
    }

    @Override
    public String toString() {
        String what = blockPos != null ? "block " + blockPos.toShortString()
                : entity == null ? "nothing"
                : entity.getName().getString() + (volume == null ? " (body)" : "/" + partName());
        return "HitResult[" + what + " at " + time + (blocking ? " blocking" : "")
                + (startPenetrating ? " initial" : "") + "]";
    }
}
