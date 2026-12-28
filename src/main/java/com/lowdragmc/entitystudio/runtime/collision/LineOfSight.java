package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.minebox3d.mc.LevelThreads;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Shape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Whether an eye sees a point: no block's collision shape between them — vanilla's
 * {@code LivingEntity.hasLineOfSight}, {@code ClipContext.Block.COLLIDER} without fluids, so glass and leaves hide and
 * water does not. Blocks not loaded are air ({@link LoadedBlocks}). Nor anything that blocks {@code es:visibility} on
 * its table: a collider (a scene's wall; a body's own capsule ignores it) or a rigid body of the level's physics (a
 * crate, doc 56 §19.4 #4). What looks and what is looked at hide nothing — their own colliders, a crate that is part of
 * them — as Unreal's sight trace leaves out the listener and takes a hit on the target for seeing it
 * ({@code UAISense_Sight}, {@code IsTraceConsideredVisible}).
 *
 * <p>One rule for the attack windows' "the attacker could see what it struck" (doc 32 §7), for perception's sight
 * (doc 50 §6), for vanilla's own ({@code LivingEntityMixin}: a zombie choosing a target, a skeleton aiming) and for a
 * vanilla blast's reach ({@code ExplosionMixin}), so a wall that hides a body from one hides it from the others
 * (doc 83 §10, §14).
 */
public final class LineOfSight {

    /**
     * How far short of the point a wall may be and still not count — a body standing against a wall is seen on its own
     * surface, a hair in front of the block's.
     */
    public static final double SLACK = 0.1;

    private LineOfSight() {}

    /** Whether nothing stands between {@code from} and {@code to}, short of the last {@link #SLACK}. */
    public static boolean clear(Level level, Vec3 from, Vec3 to) {
        return clear(level, from, to, null, null, null);
    }

    /** The same, neither {@code looker}, {@code looked} nor the crate {@code lookedBody} hiding it. */
    public static boolean clear(
            Level level,
            Vec3 from,
            Vec3 to,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody) {
        double length = from.distanceTo(to);
        if (length < 1.0E-6) {
            return true;
        }
        Vec3 wall = ShipLine.firstBlock(level, from, to);
        if (wall != null && from.distanceTo(wall) < length - SLACK) {
            return false;
        }
        return !hiddenBetween(level, from, to, length, looker, looked, lookedBody, SLACK);
    }

    /** Whether no block's collision shape is on the line, the world's own or a ship's: {@link #clear}'s first question. */
    public static boolean noBlockBetween(Level level, Vec3 from, Vec3 to) {
        return ShipLine.firstBlock(level, from, to) == null;
    }

    /** What {@link #clear} asks past the blocks: for vanilla's line of sight, which asked its blocks already. */
    public static boolean nothingBetween(
            Level level, Vec3 from, Vec3 to, @Nullable Entity looker, @Nullable Entity looked) {
        return nothingBetween(level, from, to, looker, looked, SLACK);
    }

    /** The same, anything less than {@code slack} short of {@code to} not counting: a blast's rays, to its middle. */
    public static boolean nothingBetween(
            Level level, Vec3 from, Vec3 to, @Nullable Entity looker, @Nullable Entity looked, double slack) {
        double length = from.distanceTo(to);
        return length < 1.0E-6 || !hiddenBetween(level, from, to, length, looker, looked, null, slack);
    }

    /**
     * What hides from sight, other than {@code looker} and {@code looked}, inside {@code box}: for a caller asking many
     * rays that all stay in it, found once; null when nothing does. With no roof near ({@link WeatherRoofs#anyIn}: the
     * same colliders) and no crate that could hide, null at once; otherwise one overlap of the box.
     */
    @Nullable
    public static Cover cover(Level level, AABB box, @Nullable Entity looker, @Nullable Entity looked) {
        return cover(level, box, null, null, looker, looked);
    }

    /**
     * The same for rays that all run from a point in {@code from} to {@code apex} — a blast's, from each point of a body
     * to its middle: of what is in the box round both, only what may stand between them is kept. Any other ray is asked
     * of the world.
     */
    @Nullable
    public static Cover coverToward(
            Level level, AABB from, Vec3 apex, @Nullable Entity looker, @Nullable Entity looked) {
        return cover(level, from.minmax(new AABB(apex, apex)), from, apex, looker, looked);
    }

    @Nullable
    private static Cover cover(
            Level level,
            AABB box,
            @Nullable AABB from,
            @Nullable Vec3 apex,
            @Nullable Entity looker,
            @Nullable Entity looked) {
        boolean crates = cratesHide();
        if (!WeatherRoofs.anyIn(level, box)
                && !(crates && CollisionWorld.backend().hasRigidBodies(level))) {
            return null;
        }
        if (!LevelThreads.isLevelThread(level)) {
            return null;
        }
        CollisionWorld world = CollisionWorld.forQuery(level, crates);
        if (world == null) {
            return null;
        }
        Masks masks = masks();
        List<RayShape.Placed> pieces = new ArrayList<>(4);
        List<double[]> near = List.of();
        boolean any = false;
        // the broad phase's candidates only: each is worked out here, and a shape test per candidate cost more than
        // the rays of a small body
        for (Object owner :
                world.overlapBounds(box, masks.visibility, crates ? masks.objects : masks.objects & ~masks.crates)) {
            if (!hides(owner, crates, looker, looked, null)) {
                continue;
            }
            any = true;
            RayShape.Placed piece = owner instanceof ColliderComponent volume ? volume.placedRayShape() : null;
            double[] around = owner instanceof PhysicsBody crate ? aroundShapes(crate) : null;
            if (piece != null) {
                double r = piece.boundRadius();
                if (from == null
                        || mayStandBetween(
                                from,
                                apex,
                                piece.boundX() - r,
                                piece.boundY() - r,
                                piece.boundZ() - r,
                                piece.boundX() + r,
                                piece.boundY() + r,
                                piece.boundZ() + r)) {
                    pieces.add(piece);
                }
            } else if (around != null) {
                if (from == null
                        || mayStandBetween(
                                from, apex, around[0], around[1], around[2], around[3], around[4], around[5])) {
                    near = near.isEmpty() ? new ArrayList<>(2) : near;
                    near.add(around);
                }
            } else {
                // a mesh whose tree is still being built, or no shape here to ask: the world, for every ray
                return new Cover(level, box, from, apex, looker, looked, List.of(), List.of(), true);
            }
        }
        // kept with nothing left between: a ray off the way from and apex is still asked of the world
        return any ? new Cover(level, box, from, apex, looker, looked, pieces, near, false) : null;
    }

    /**
     * Whether a box may meet a segment from a point in {@code from} to {@code apex}, which together sweep the hull of
     * both: that hull's slice at {@code t} (0 at the apex, 1 at {@code from}) is {@code from} shrunk toward the apex, so
     * axis by axis the box overlaps it for an interval of {@code t}; the three must share one.
     */
    static boolean mayStandBetween(
            AABB from, Vec3 apex, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double lo = 0, hi = 1;
        for (int axis = 0; axis < 3; axis++) {
            double a = axis == 0 ? apex.x : axis == 1 ? apex.y : apex.z;
            double fromLo = axis == 0 ? from.minX : axis == 1 ? from.minY : from.minZ;
            double fromHi = axis == 0 ? from.maxX : axis == 1 ? from.maxY : from.maxZ;
            double boxLo = axis == 0 ? minX : axis == 1 ? minY : minZ;
            double boxHi = axis == 0 ? maxX : axis == 1 ? maxY : maxZ;
            // the slice's low side under the box's high, and its high side over the box's low: k t <= m each
            for (int side = 0; side < 2; side++) {
                double k = side == 0 ? fromLo - a : a - fromHi;
                double m = side == 0 ? boxHi - a : a - boxLo;
                if (k > 0) {
                    hi = Math.min(hi, m / k);
                } else if (k < 0) {
                    lo = Math.max(lo, m / k);
                } else if (m < 0) {
                    return false;
                }
            }
            if (lo > hi) {
                return false;
            }
        }
        return true;
    }

    /** The box round a crate's shapes, six doubles; null when it has none. */
    @Nullable
    private static double[] aroundShapes(PhysicsBody crate) {
        if (!crate.body().isValid()) {
            return null;
        }
        float[] bounds = new float[6];
        double[] around = null;
        for (Shape piece : crate.body().shapes()) {
            if (!piece.isValid()) {
                continue;
            }
            piece.bounds(bounds);
            if (around == null) {
                around = new double[] {bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]};
            }
            for (int k = 0; k < 3; k++) {
                around[k] = Math.min(around[k], bounds[k]);
                around[k + 3] = Math.max(around[k + 3], bounds[k + 3]);
            }
        }
        return around;
    }

    /**
     * What hides inside one box ({@link #cover}), asked ray by ray (doc 83 §14.4): a collider met by working the ray
     * out against its shape here, as Box3D would; a crate by asking the world, only for a ray that comes into the box
     * round it.
     */
    public static final class Cover {
        private final Level level;
        private final AABB box;

        /** With {@link #apex}, the only rays it answers: from a point in this to the apex ({@link #coverToward}) */
        @Nullable
        private final AABB from;

        @Nullable
        private final Vec3 apex;

        @Nullable
        private final Entity looker;

        @Nullable
        private final Entity looked;

        private final List<RayShape.Placed> pieces;
        /** The box round each crate, six doubles */
        private final List<double[]> near;
        /** Something here could not be worked out: every ray the pieces leave is asked of the world */
        private final boolean askEveryRay;

        private Cover(
                Level level,
                AABB box,
                @Nullable AABB from,
                @Nullable Vec3 apex,
                @Nullable Entity looker,
                @Nullable Entity looked,
                List<RayShape.Placed> pieces,
                List<double[]> near,
                boolean askEveryRay) {
            this.level = level;
            this.box = box;
            this.from = from;
            this.apex = apex;
            this.looker = looker;
            this.looked = looked;
            this.pieces = pieces;
            this.near = near;
            this.askEveryRay = askEveryRay;
        }

        /** What {@link LineOfSight#nothingBetween} denies. */
        public boolean hides(Vec3 from, Vec3 to, double slack) {
            return switch (answer(from, to, slack)) {
                case HIDDEN -> true;
                case CLEAR -> false;
                case ASK -> worldHides(from, to, slack);
            };
        }

        /**
         * What the pieces here say of a ray without the world. A ray leaving the box the cover was found in, or not
         * from {@link #from} to the apex it was found for — a mod that moved a blast's points — is to be asked of it.
         */
        public Answer answer(Vec3 from, Vec3 to, double slack) {
            double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (length < 1.0E-6) {
                return Answer.CLEAR;
            }
            double before = (length - slack) / length;
            if (before <= 0) {
                return Answer.CLEAR;
            }
            if (apex != null ? !to.equals(apex) || !inside(this.from, from) : !inside(box, from) || !inside(box, to)) {
                return Answer.ASK;
            }
            for (RayShape.Placed piece : pieces) {
                if (piece.meets(from.x, from.y, from.z, dx, dy, dz, before)) {
                    return Answer.HIDDEN;
                }
            }
            return askEveryRay || comesNear(from, dx, dy, dz, before) ? Answer.ASK : Answer.CLEAR;
        }

        /** The world's answer, for an {@link Answer#ASK}. */
        public boolean worldHides(Vec3 from, Vec3 to, double slack) {
            return hiddenBetween(level, from, to, from.distanceTo(to), looker, looked, null, slack);
        }

        public enum Answer {
            HIDDEN,
            CLEAR,
            ASK
        }

        private static boolean inside(AABB box, Vec3 point) {
            return point.x >= box.minX
                    && point.x <= box.maxX
                    && point.y >= box.minY
                    && point.y <= box.maxY
                    && point.z >= box.minZ
                    && point.z <= box.maxZ;
        }

        private boolean comesNear(Vec3 from, double dx, double dy, double dz, double before) {
            for (double[] b : near) {
                if (TriangleTree.entersBox(
                                b[0], b[1], b[2], b[3], b[4], b[5], from.x, from.y, from.z, dx, dy, dz, before)
                        >= 0) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean hiddenBetween(
            Level level,
            Vec3 from,
            Vec3 to,
            double length,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody,
            double slack) {
        // another mod's worker thread asking vanilla's line of sight: the world would refuse it, and say so in the one
        // line kept for a collider placed from the wrong thread
        if (!LevelThreads.isLevelThread(level)) {
            return false;
        }
        boolean crates = cratesHide();
        CollisionWorld world = CollisionWorld.forQuery(level, crates);
        if (world == null) {
            return false;
        }
        Masks masks = masks();
        double within = length - slack;
        boolean[] hidden = {false};
        world.castAll(
                null,
                from,
                Collision.NO_TURN,
                to,
                masks.visibility,
                crates ? masks.objects : masks.objects & ~masks.crates,
                (owner, point, normal, fraction) -> {
                    if (fraction * length >= within) {
                        return true; // nearest first: the rest are further still
                    }
                    hidden[0] = hides(owner, crates, looker, looked, lookedBody);
                    return hidden[0];
                });
        return hidden[0];
    }

    private static boolean hides(
            Object owner,
            boolean crates,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody) {
        return owner instanceof ColliderComponent volume
                ? hides(volume, looker, looked)
                : owner instanceof PhysicsBody crate
                        && crates
                        && crate != lookedBody
                        && !partOf(crate, looker)
                        && !partOf(crate, looked);
    }

    private static boolean hides(ColliderComponent volume, @Nullable Entity looker, @Nullable Entity looked) {
        if (volume.responses().get(CollisionChannels.VISIBILITY_ID) != ChannelResponse.BLOCK) {
            return false;
        }
        // one with no entity is a preview, a targeting reticle or a client's own ghost: in nobody's way
        Entity host = volume.host();
        return host != null && host != looker && host != looked && host.isAlive() && Body.enabled(host);
    }

    record Masks(int version, long visibility, long objects, long crates) {}

    private static volatile Masks masks = new Masks(-1, 0L, 0L, 0L);

    /** The channel bits, worked out again only when a channel registered since renumbered them. */
    static Masks masks() {
        Masks known = masks;
        int version = CollisionChannels.version();
        if (known.version != version) {
            known = new Masks(
                    version,
                    CollisionChannels.bit(CollisionChannels.VISIBILITY_ID),
                    CollisionChannels.mask(CollisionChannels.Kind.OBJECT),
                    CollisionChannels.bit(CollisionChannels.PHYSICS_BODY_ID));
            masks = known;
        }
        return known;
    }

    /**
     * The crate's own entity only ({@code LevelBodies.setIgnoredEntity}): one that just lets a body through — a car's
     * body a rider climbed into — still hides it, as Unreal's sight takes a hit for seeing only on an actor the target
     * owns, never on what it may move through (doc 83 §10).
     */
    private static boolean partOf(PhysicsBody crate, @Nullable Entity entity) {
        return entity != null && crate.body().ignoredTag() == EntityShapes.tagOf(entity);
    }

    private static boolean cratesHide() {
        CollisionProfile actor = CollisionProfiles.get(CollisionProfiles.PHYSICS_ACTOR);
        return actor != null
                && actor.enabled().hasQuery()
                && actor.responses().get(CollisionChannels.VISIBILITY_ID) == ChannelResponse.BLOCK;
    }
}
