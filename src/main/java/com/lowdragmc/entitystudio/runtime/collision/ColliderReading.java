package com.lowdragmc.entitystudio.runtime.collision;

import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot.Other;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * What the server reads off a collider for the debugger — the collecting half of Unreal's {@code showdebug collision}
 * (the collision section of {@code AActor::DisplayDebug}): its profile and object type, whether it is on and why,
 * whether it is in the world and why not, and what it is overlapping and ignoring. See {@link ColliderDebugSnapshot}
 * for what the reading carries; the client's {@code ColliderDebugger} says it.
 *
 * <p>Here, beside {@link ColliderComponent}, rather than in {@code runtime.debug}, for the reason {@code MoverReading}
 * sits beside its mover: whether the volume is noticing anything ({@link ColliderComponent#reportsOverlaps()}) is not
 * public and should not become public for a diagnosis.
 *
 * <p>The client takes this same reading of its own copy ({@link #of}): a collider is simulated on every machine and
 * nothing of it is replicated, so the two copies are compared rather than one trusted, and a fact said the same way on
 * both sides can only differ where the copies do.
 */
public final class ColliderReading implements ComponentReading<ColliderComponent, ColliderDebugSnapshot> {

    public static final ColliderReading INSTANCE = new ColliderReading();

    /** By entity, then part: the order both sides list a volume's pairs in, so a cap keeps the same ones. */
    private static final Comparator<Other> ORDER =
            Comparator.comparingInt(Other::entityId).thenComparing(Other::part);

    private ColliderReading() {}

    @Override
    public String id() {
        return "es:collider";
    }

    @Override
    public Class<ColliderComponent> target() {
        return ColliderComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, ColliderDebugSnapshot> codec() {
        return ColliderDebugSnapshot.STREAM_CODEC;
    }

    /** Never null: a volume always has a profile, a switch and a place to be or not to be. */
    @Override
    public ColliderDebugSnapshot read(ColliderComponent volume) {
        return of(volume);
    }

    /**
     * A reading of one volume — what {@link #read} takes on the server, and what a client's debugger takes of its own
     * copy to set beside it. A copy: every list is built fresh, so it can cross a thread or a wire while the volume
     * ticks on.
     */
    public static ColliderDebugSnapshot of(ColliderComponent volume) {
        List<Overlap> open = volume.openOverlaps();
        List<Other> overlaps = new ArrayList<>(open.size());
        for (Overlap overlap : open) {
            overlaps.add(other(overlap.other(), overlap.otherVolume()));
        }
        overlaps.sort(ORDER);

        List<Entity> ignoredBodies = volume.ignoredWhenOverlapping();
        List<ColliderComponent> ignoredVolumes = volume.ignoredVolumesWhenOverlapping();
        List<Other> ignored = new ArrayList<>(ignoredBodies.size() + ignoredVolumes.size());
        for (Entity body : ignoredBodies) {
            ignored.add(other(body, null));
        }
        for (ColliderComponent ignoredVolume : ignoredVolumes) {
            ignored.add(other(ignoredVolume.host(), ignoredVolume));
        }
        ignored.sort(ORDER);

        ColliderComponent.OutOfWorld out = volume.outOfWorld();
        return new ColliderDebugSnapshot(
                volume.profile(),
                volume.objectType(),
                volume.bone(),
                shape(volume.placedShape()),
                volume.switchMode().hasQuery(),
                volume.leaseCount(),
                volume.isLeaseOverridden(),
                out == null ? "" : out.why(),
                volume.isGeneratingOverlapEvents(),
                volume.reportsOverlaps(),
                overlaps.size(),
                overlaps,
                ignored.size(),
                ignored,
                beganAgo(volume));
    }

    /**
     * The few facts a one-line summary needs — profile, on, in the world, how many overlaps — and none of the lists,
     * names or shape: what {@code F3 + E} reads of every collider on a body every frame, where a boss carries a dozen.
     * The lists are empty, not null, and the ignored count is 0; the overlap count is true. Not what the server sends:
     * compare with a full {@link #of} only on the facts this fills in.
     */
    public static ColliderDebugSnapshot brief(ColliderComponent volume) {
        ColliderComponent.OutOfWorld out = volume.outOfWorld();
        return new ColliderDebugSnapshot(
                volume.profile(),
                volume.objectType(),
                volume.bone(),
                "",
                volume.switchMode().hasQuery(),
                volume.leaseCount(),
                volume.isLeaseOverridden(),
                out == null ? "" : out.why(),
                volume.isGeneratingOverlapEvents(),
                volume.reportsOverlaps(),
                volume.openOverlapCount(),
                List.of(),
                0,
                List.of(),
                -1);
    }

    /**
     * A shape in the numbers its Inspector rows have — half extents, a radius, a half height — at the size it was
     * last placed: a bone's scale and the body's are in it, which is the size a query actually meets.
     */
    static String shape(EsShape shape) {
        return switch (shape.kind) {
            case BOX ->
                "box, half extents " + number(shape.halfExtents.x) + ", " + number(shape.halfExtents.y) + ", "
                        + number(shape.halfExtents.z);
            case SPHERE -> "sphere, radius " + number(shape.radius);
            case CAPSULE -> "capsule, radius " + number(shape.radius) + ", half height " + number(shape.halfHeight);
            case CONVEX ->
                "convex, " + shape.convexPoints.length / 3 + " corners, reaching " + number(shape.boundingRadius());
            case MESH ->
                shape.collisionMesh == null
                        ? "mesh " + shape.mesh.ref() + ", not readable on this side"
                        : "mesh " + shape.mesh.ref() + ", " + shape.collisionMesh.triangleCount() + " triangles"
                                + (shape.meshTwoSided ? ", two-sided" : "");
        };
    }

    /** Ticks since the volume last began an overlap, by its own level's clock; {@code -1} for never. */
    private static int beganAgo(ColliderComponent volume) {
        long began = volume.overlapBeganAt();
        Level level = volume.level();
        if (began == Long.MIN_VALUE || level == null) {
            return -1;
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, level.getGameTime() - began));
    }

    private static Other other(@Nullable Entity entity, @Nullable ColliderComponent volume) {
        // DebugText.entity: the same text on both sides, so a client's copy and the server's can be set side by side
        return new Other(
                entity == null ? -1 : entity.getId(),
                entity == null ? "" : DebugText.entity(entity),
                volume == null ? "" : part(volume));
    }

    /** A volume by its object's name — an attack window's own shape, which no object carries, by its bone. */
    private static String part(ColliderComponent volume) {
        String name = ColliderComponent.nameOf(volume);
        if (!name.isEmpty()) {
            return name;
        }
        String bone = volume.bone();
        return bone.isEmpty() ? "(window shape)" : "(window shape on " + bone + ")";
    }
}
