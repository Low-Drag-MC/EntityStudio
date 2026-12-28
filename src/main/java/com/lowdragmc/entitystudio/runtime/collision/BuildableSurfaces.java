package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import com.lowdragmc.entitystudio.mixin.PathNavigationRegionAccessor;
import com.lowdragmc.entitystudio.mixin.PathTypeCacheAccessor;
import com.lowdragmc.entitystudio.mixin.ProjectileAccessor;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * Colliders Minecraft meets as the faces of blocks (doc 83): a collider ticked Buildable that blocks
 * {@code es:vanilla_aim}, on an entity. The crosshair stops on it as on a block, a block goes in against it, an arrow
 * sticks in it, and what hangs on a wall or stands on a floor (a torch, a ladder, a rail, a sign, an item frame) holds
 * on it.
 *
 * <p>The face is the one of the cell behind it, the cell the surface is nearest the edge of: along the face's axis the
 * nearest whole number, across it the cell the point is in. So a block put on it sits up to half a block into it or
 * off it, and a model built on the grid is met exactly.
 *
 * <p>What holds is asked as vanilla asks a block ({@code BlockState.isFaceSturdy}): a full face, its middle or its rim,
 * each by points across the cell's face, each point a ray from the middle of the cell in front of it straight back,
 * at most a block. Every point has to meet a buildable surface facing that way (nearest of the six, so steeper than
 * 45 degrees is a wall).
 *
 * <p>What hangs on a surface outlives the entity carrying it being away — an unloaded chunk, entities not loaded yet,
 * a model too big for the view distance — through {@link SurfaceSupports}, the server's record of what each surface
 * held. Only a surface that changed or went away takes what it held down, a second later.
 *
 * <p>To path finding, vanilla's and ES navigation's, a cell whose top or side a surface holds is solid ground, its top
 * where the surface is ({@link #navTop}): a creature walks on a model as on blocks. Asked live, never written down. Not
 * a surface on a body that moves itself, a creature's own ({@link Entry#nav}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class BuildableSurfaces {

    private BuildableSurfaces() {}

    /** Across a face, in blocks from its middle: vanilla's rim is the outer eighth of it. */
    static final float EDGE = 7f / 16f;

    /** Vanilla's {@code SupportType.CENTER}: its middle. */
    static final float[][] MIDDLE = {{0f, 0f}};

    /** Vanilla's {@code SupportType.RIGID}: the rim, which a rail and a pressure plate stand on. */
    static final float[][] RIM = {
        {-EDGE, -EDGE}, {0f, -EDGE}, {EDGE, -EDGE}, {-EDGE, 0f}, {EDGE, 0f}, {-EDGE, EDGE}, {0f, EDGE}, {EDGE, EDGE}
    };

    /** Vanilla's {@code SupportType.FULL}: all of it. */
    static final float[][] WHOLE = {
        {0f, 0f},
        {-EDGE, -EDGE},
        {0f, -EDGE},
        {EDGE, -EDGE},
        {-EDGE, 0f},
        {EDGE, 0f},
        {-EDGE, EDGE},
        {0f, EDGE},
        {EDGE, EDGE}
    };

    /** What a ray is asked with where it starts, to leave out what it starts inside. */
    private static final EsShape POINT = EsShape.sphere(1.0E-4f);

    private static final Quaternionf NO_TURN = new Quaternionf();

    /** How far round a surface its cells are looked for: the cell in front of a face is up to a block and a half off. */
    private static final double REACH = 2.0;

    /** How near a click a block's own face counts as under it: one flush with the surface, not one a pixel behind. */
    private static final double TOUCH = 1.0E-3;

    private static final Map<Level, Index> INDEXES = new ConcurrentHashMap<>();

    /**
     * Levels with a surface or a record of one, on this machine. The first thing {@code isFaceSturdy} asks, and in a
     * world without buildable colliders the only thing. Each level adds or takes away its own one from its own thread
     * ({@link Index#counted}): the client's and the integrated server's levels change it at once.
     */
    private static final AtomicInteger LEVELS_IN_USE = new AtomicInteger();

    /** One level's surfaces: where they are, coarsely, and on a server what they held. */
    static final class Index implements SurfaceSupports.Live {

        final Level level;
        /** The level's own thread, the one everything here is asked from. */
        final Thread thread = Thread.currentThread();
        /** Per section, how many surfaces are near enough to hold something in it. */
        final Long2IntOpenHashMap sections = new Long2IntOpenHashMap();

        int surfaces;
        /** Inside a question only blocks answer ({@link BuildableSurfaces#holdVanilla}). */
        int vanillaOnly;

        @Nullable
        SurfaceSupports supports;

        boolean closed;
        boolean counted;

        /**
         * This tick's answers to whether a fluid crosses a boundary near a surface, per axis by the cell on its low side:
         * a fluid's search for a way down asks the same few hundred boundaries over and over within one tick.
         */
        final Long2ByteOpenHashMap[] flows = {
            new Long2ByteOpenHashMap(), new Long2ByteOpenHashMap(), new Long2ByteOpenHashMap()
        };

        long flowsTick = Long.MIN_VALUE;

        /** Per section, how many of the surfaces near it are ground to navigation ({@link Entry#nav}). */
        final Long2IntOpenHashMap navSections = new Long2IntOpenHashMap();

        int navSurfaces;

        /**
         * Per section, its cells as navigation reads them, worked out as they are asked ({@link #navTop}); the one
         * asked longest ago first to go.
         */
        final Long2ObjectLinkedOpenHashMap<NavCells> navCells = new Long2ObjectLinkedOpenHashMap<>();

        /** The server's switch as navigation last saw it: turned, what navigation took from it is asked again. */
        boolean navOn = true;

        /** How many overlap tests and cells navigation has worked out here, counting on: what a deadline is kept by. */
        int navWork;

        /**
         * Sections, as boxes, where surfaces on the move changed what vanilla's path types and ES navigation were told,
         * not told yet ({@link #NAV_SETTLE}).
         */
        final List<int[]> navOwed = new ArrayList<>();

        /**
         * The game time vanilla's path types and ES navigation were last told of what surfaces on the move changed; a
         * game time is never under 0.
         */
        long navTold = -NAV_SETTLE;

        Index(Level level) {
            this.level = level;
        }

        boolean inUse() {
            return surfaces > 0 || supports != null && supports.any();
        }

        @Override
        public boolean holds(Entity owner, BlockPos cell, Direction face, SupportType type) {
            return !closed && held(this, cell, face, type) == owner;
        }
    }

    /** Where one collider stands among its level's surfaces, as it was placed. */
    public static final class Entry {

        final Index index;
        final ColliderComponent volume;
        final Entity owner;
        private final double x;
        private final double y;
        private final double z;
        private final Quaternionf turn;
        private final EsShape shape;
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int maxX;
        private final int maxY;
        private final int maxZ;

        /**
         * Whether navigation takes it for ground: not on a body that moves itself, a living one or one a mover moves,
         * as navigation leaves out such a body's modifier box ({@code NavModifierComponent.boxOf}). Its cells would be
         * solid round it as it finds its own way, and no search can leave out its own: what is worked out is shared.
         */
        final boolean nav;

        /** The game time it was put where it is. */
        final long placed;

        /** Its triangles as navigation's rays ask them, a two-sided mesh's; made on first asking. */
        @Nullable
        private NavMesh navMesh;

        private Entry(
                Index index, ColliderComponent volume, Entity owner, Vector3dc at, Quaternionf turn, EsShape shape) {
            this.index = index;
            this.volume = volume;
            this.owner = owner;
            this.nav = !(owner instanceof LivingEntity) && DrivenEntities.drivingMover(owner) == null;
            this.placed = index.level.getGameTime();
            this.x = at.x();
            this.y = at.y();
            this.z = at.z();
            this.turn = new Quaternionf(turn);
            this.shape = shape.copy();
            float[] box = turnedBox(shape, turn);
            this.minX = SectionPos.blockToSectionCoord(Mth.floor(x + box[0] - REACH));
            this.minY = SectionPos.blockToSectionCoord(Mth.floor(y + box[1] - REACH));
            this.minZ = SectionPos.blockToSectionCoord(Mth.floor(z + box[2] - REACH));
            this.maxX = SectionPos.blockToSectionCoord(Mth.floor(x + box[3] + REACH));
            this.maxY = SectionPos.blockToSectionCoord(Mth.floor(y + box[4] + REACH));
            this.maxZ = SectionPos.blockToSectionCoord(Mth.floor(z + box[5] + REACH));
        }

        /**
         * The box round the shape turned, from where it stands, as min x, y, z then max x, y, z. Its own box turned, not
         * its bounding sphere: a scene's floor a thousand blocks across and one high is a layer of sections, where the
         * sphere's cube would be hundreds of thousands.
         */
        static float[] turnedBox(EsShape shape, Quaternionf turn) {
            float[] box = localBox(shape);
            float[] turned = {
                Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
            };
            Vector3f corner = new Vector3f();
            for (int i = 0; i < 8; i++) {
                corner.set(box[(i & 1) == 0 ? 0 : 3], box[(i & 2) == 0 ? 1 : 4], box[(i & 4) == 0 ? 2 : 5])
                        .rotate(turn);
                turned[0] = Math.min(turned[0], corner.x);
                turned[1] = Math.min(turned[1], corner.y);
                turned[2] = Math.min(turned[2], corner.z);
                turned[3] = Math.max(turned[3], corner.x);
                turned[4] = Math.max(turned[4], corner.y);
                turned[5] = Math.max(turned[5], corner.z);
            }
            return turned;
        }

        /** The shape's box in its own space, as min x, y, z then max x, y, z. */
        private static float[] localBox(EsShape shape) {
            return switch (shape.kind) {
                case BOX -> {
                    Vector3f h = shape.halfExtents;
                    yield new float[] {-h.x, -h.y, -h.z, h.x, h.y, h.z};
                }
                case SPHERE -> {
                    float r = shape.radius;
                    yield new float[] {-r, -r, -r, r, r, r};
                }
                case CAPSULE -> {
                    float r = shape.halfHeight + shape.radius;
                    yield new float[] {-r, -r, -r, r, r, r};
                }
                case CONVEX -> {
                    float[] points = shape.hullPoints();
                    float[] box = {
                        Float.MAX_VALUE,
                        Float.MAX_VALUE,
                        Float.MAX_VALUE,
                        -Float.MAX_VALUE,
                        -Float.MAX_VALUE,
                        -Float.MAX_VALUE
                    };
                    for (int i = 0; i + 2 < points.length; i += 3) {
                        for (int axis = 0; axis < 3; axis++) {
                            box[axis] = Math.min(box[axis], points[i + axis]);
                            box[axis + 3] = Math.max(box[axis + 3], points[i + axis]);
                        }
                    }
                    yield points.length < 3 ? new float[6] : box;
                }
                case MESH -> {
                    CollisionMesh mesh = shape.collisionMesh;
                    if (mesh == null) {
                        yield new float[6];
                    }
                    Vector3f s = shape.meshScale;
                    float ax = mesh.minX() * s.x, bx = mesh.maxX() * s.x;
                    float ay = mesh.minY() * s.y, by = mesh.maxY() * s.y;
                    float az = mesh.minZ() * s.z, bz = mesh.maxZ() * s.z;
                    yield new float[] {
                        Math.min(ax, bx), Math.min(ay, by), Math.min(az, bz),
                        Math.max(ax, bx), Math.max(ay, by), Math.max(az, bz)
                    };
                }
            };
        }

        /**
         * Its triangles as navigation's rays ask them, a two-sided mesh's; null for any other shape, and for one whose
         * triangles could not be put in a tree, which Box3D's answer stands for.
         */
        @Nullable
        NavMesh navMesh() {
            CollisionMesh mesh = shape.collisionMesh;
            if (navMesh == null && shape.kind == EsShape.Kind.MESH && shape.meshTwoSided && mesh != null) {
                // the answer is kept, so the tree is waited for rather than asked again once it is there
                TriangleTree tree = TriangleTree.now(mesh, Util.backgroundExecutor());
                if (tree != null) {
                    navMesh = new NavMesh(this, mesh, tree);
                }
            }
            return navMesh;
        }

        private boolean same(Level level, Entity owner, Vector3dc at, Quaternionf turn, EsShape shape) {
            return index.level == level
                    && this.owner == owner
                    && x == at.x()
                    && y == at.y()
                    && z == at.z()
                    && this.turn.equals(turn)
                    && this.shape.sameAs(shape);
        }

        /** {@code moving}: it moved since a moment ago, and navigation beyond its own cells is told a little later. */
        private void count(int by, boolean moving) {
            for (int sx = minX; sx <= maxX; sx++) {
                for (int sy = minY; sy <= maxY; sy++) {
                    for (int sz = minZ; sz <= maxZ; sz++) {
                        long key = SectionPos.asLong(sx, sy, sz);
                        if (index.sections.addTo(key, by) + by <= 0) {
                            index.sections.remove(key);
                        }
                        if (nav && index.navSections.addTo(key, by) + by <= 0) {
                            index.navSections.remove(key);
                        }
                    }
                }
            }
            index.surfaces += by;
            index.flowsTick = Long.MIN_VALUE;
            if (nav) {
                index.navSurfaces += by;
                navChanged(index, minX, minY, minZ, maxX, maxY, maxZ, moving);
            }
        }
    }

    // ---- the colliders' side ----

    /**
     * {@code volume} among its level's surfaces where it was just put: the same entry when nothing about it changed, a
     * new one otherwise. A surface that moved, turned or changed shape has gone from where it was: what it held there is
     * looked at again.
     */
    static Entry place(
            @Nullable Entry was,
            ColliderComponent volume,
            Level level,
            Entity owner,
            Vector3dc at,
            Quaternionf turn,
            EsShape shape) {
        if (was != null && !was.index.closed && was.same(level, owner, at, turn, shape)) {
            return was;
        }
        // put where it is a moment after it was put where it was: on the move, as an animated or carried one is
        boolean moving = was != null && was.index.level == level && level.getGameTime() - was.placed < NAV_SETTLE;
        if (was != null) {
            remove(was, true, moving);
        }
        Index index = INDEXES.computeIfAbsent(level, Index::new);
        Entry entry = new Entry(index, volume, owner, at, turn, shape);
        entry.count(1, moving);
        recount(index);
        return entry;
    }

    /**
     * Out of its level's surfaces. {@code gone}: the surface is no more, and what it held is looked at again once
     * {@link SurfaceSupports#GRACE} is up; not gone, it is only away (its entity untracked or unloaded) and what it held
     * stays.
     */
    static void remove(Entry entry, boolean gone) {
        remove(entry, gone, false);
    }

    private static void remove(Entry entry, boolean gone, boolean moving) {
        Index index = entry.index;
        if (index.closed) {
            return; // the level is going, and with it everything: nothing went away
        }
        entry.count(-1, moving);
        if (gone && index.supports != null && index.level instanceof ServerLevel server) {
            index.supports.changed(
                    entry.owner.getUUID(),
                    server.getGameTime(),
                    entry.minX,
                    entry.minY,
                    entry.minZ,
                    entry.maxX,
                    entry.maxY,
                    entry.maxZ);
        }
        recount(index);
    }

    /** Whether a surface released with its entity is gone, or only away with it: unloaded with its chunk or rider. */
    static boolean goneWith(Entry entry) {
        Entity.RemovalReason reason = entry.owner.getRemovalReason();
        return reason == null || reason.shouldDestroy() || reason == Entity.RemovalReason.CHANGED_DIMENSION;
    }

    private static void recount(Index index) {
        boolean inUse = !index.closed && index.inUse();
        if (inUse != index.counted) {
            index.counted = inUse;
            LEVELS_IN_USE.addAndGet(inUse ? 1 : -1);
        }
    }

    // ---- what vanilla asks ----

    /** Whether any level on this machine has a surface or a record of one — the gate on every hook. */
    public static boolean anywhere() {
        return LEVELS_IN_USE.get() > 0;
    }

    /** Whether {@code volume} is a buildable surface now, which the crosshair meets as a block's face. */
    public static boolean isSurface(ColliderComponent volume) {
        Entry entry = volume.surfaceEntry();
        return entry != null && !entry.index.closed && enabled();
    }

    /** Whether surfaces are on at all: the server's switch, which a client is sent. */
    public static boolean enabled() {
        return ESServerConfig.buildableColliders();
    }

    /**
     * Whether {@code face} of {@code cell}, which vanilla found holds nothing, is held by a surface — what
     * {@code BlockState.isFaceSturdy} answers on top of vanilla's. Only for a cell nothing stands in ({@code state}'s
     * collision shape empty), on the level's own thread, and not inside a question only blocks answer
     * ({@link #holdVanilla}).
     *
     * <p>On a server, a face held is written down ({@link SurfaceSupports}); one asked again while its surface is away
     * is held as it was.
     */
    public static boolean supports(Level level, BlockPos cell, Direction face, SupportType type, BlockState state) {
        Index index = INDEXES.get(level);
        if (index == null || index.closed || index.vanillaOnly > 0 || Thread.currentThread() != index.thread) {
            return false;
        }
        boolean near = index.surfaces > 0 && index.sections.containsKey(SectionPos.asLong(cell));
        SurfaceSupports supports = index.supports;
        if (!near && (supports == null || !supports.any())) {
            return false;
        }
        if (!enabled() || !state.getCollisionShape(level, cell).isEmpty()) {
            return false;
        }
        if (near) {
            Entity owner = held(index, cell, face, type);
            if (owner != null) {
                if (level instanceof ServerLevel server) {
                    supports(index, server).hold(cell.asLong(), owner.getUUID(), face, type);
                }
                return true;
            }
        }
        return supports != null && supports.holds(cell.asLong(), face, type, level.getGameTime());
    }

    /**
     * Whether a surface stands between {@code from} and {@code to}, the cell beside it along {@code direction}, which a
     * fluid does not cross as it does not a block's face ({@code FlowingFluid.canPassThroughWall}). Facing either cell,
     * as a block's face would stop it either way: water already inside a model stays in. Their middles only, and once
     * a tick per boundary near a surface. A face held, so written down and held while its surface is away, as a torch's
     * is: water on a floor does not pour into the model while the model is unloaded.
     */
    public static boolean stopsFlow(
            Level level, Direction direction, BlockPos from, BlockState fromState, BlockPos to, BlockState toState) {
        Index index = INDEXES.get(level);
        if (index == null || index.closed || Thread.currentThread() != index.thread) {
            return false;
        }
        boolean near = index.surfaces > 0
                && (index.sections.containsKey(SectionPos.asLong(to))
                        || index.sections.containsKey(SectionPos.asLong(from)));
        if (!near) {
            return walled(level, direction, from, fromState, to, toState);
        }
        long now = level.getGameTime();
        if (index.flowsTick != now) {
            for (Long2ByteOpenHashMap flows : index.flows) {
                flows.clear();
                flows.trim(1024);
            }
            index.flowsTick = now;
        }
        Long2ByteOpenHashMap flows = index.flows[direction.getAxis().ordinal()];
        long boundary = (direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? from : to).asLong();
        if (flows.containsKey(boundary)) {
            return flows.get(boundary) != 0;
        }
        boolean stops = walled(level, direction, from, fromState, to, toState);
        flows.put(boundary, (byte) (stops ? 1 : 0));
        return stops;
    }

    private static boolean walled(
            Level level, Direction direction, BlockPos from, BlockState fromState, BlockPos to, BlockState toState) {
        return supports(level, to, direction.getOpposite(), SupportType.CENTER, toState)
                || supports(level, from, direction, SupportType.CENTER, fromState);
    }

    /**
     * Whether the top of the cell under {@code pos} is a surface's, which vanilla asks of that cell's block alone: water
     * between two sources becoming one ({@code FlowingFluid.getNewLiquid}), sand or an anvil staying where it is put or
     * landing as a block rather than an item ({@code FallingBlock.isFree}).
     */
    public static boolean floors(Level level, BlockPos pos, BlockState below) {
        return supports(level, pos.below(), Direction.UP, SupportType.CENTER, below);
    }

    /**
     * Whether a click on {@code face} of {@code cell}, at {@code at}, was a click on a surface: the crosshair's own test
     * again, a block either side of where it landed. What makes a block put against it go in front of it rather than
     * into the cell clicked ({@code BlockPlaceContext}), a spawn egg put its creature there, and a click leave alone
     * whatever is in the cell behind the surface — a lever, a chest against the wall's inner face. Not where a block
     * that stands in the cell reaches the point itself, as a full one flush with the surface does: vanilla's look meets
     * it there as soon, and the click is on it. One nothing stands in — a layer of snow along the wall's foot, a vine on
     * that face — is behind the surface however near: a block put there goes in front rather than replacing it. Live
     * only: a click is on what is there.
     *
     * <p>Where it landed, not the cell's middle: near a surface's edge the middle may be off it, and the block would go
     * into the empty cell behind the surface.
     */
    public static boolean clicked(Level level, BlockPos cell, Direction face, Vec3 at) {
        Index index = INDEXES.get(level);
        if (index == null
                || index.closed
                || index.surfaces == 0
                || Thread.currentThread() != index.thread
                || !index.sections.containsKey(SectionPos.asLong(cell))
                || !enabled()
                || reaches(level, cell, face, at)) {
            return false;
        }
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return false;
        }
        Met met = new Met();
        double dx = face.getStepX() * 0.5;
        double dy = face.getStepY() * 0.5;
        double dz = face.getStepZ() * 0.5;
        return nearest(world, index, at.x + dx, at.y + dy, at.z + dz, at.x - dx, at.y - dy, at.z - dz, met, null, null)
                && met.face == face
                && cellBehind(met.point, face).equals(cell);
    }

    private static boolean reaches(Level level, BlockPos cell, Direction face, Vec3 at) {
        BlockState state = level.getBlockState(cell);
        if (state.getCollisionShape(level, cell).isEmpty()) {
            return false;
        }
        VoxelShape shape = state.getShape(level, cell);
        Vec3 step = new Vec3(face.getStepX() * TOUCH, face.getStepY() * TOUCH, face.getStepZ() * TOUCH);
        return shape.clip(at.add(step), at.subtract(step), cell) != null;
    }

    /**
     * The crosshair's block ({@code GameRenderer.pick}): the first buildable surface along the line, nearer than what
     * vanilla met, is the face of the cell behind it. Vanilla's answer otherwise.
     *
     * <p>A block goes in the cell in front as against any face, even where another part of the model reaches into
     * that cell (an inside corner off the grid): as a block on the grid half sinks into a surface off it.
     */
    public static HitResult aim(Entity viewer, Vec3 from, Vec3 to, HitResult vanilla) {
        Met met = meet(viewer, viewer.getRootVehicle(), from, to, vanilla);
        return met == null ? vanilla : new Aimed(pointOf(met), met.face, cellBehind(met.point, met.face), met.entry);
    }

    /**
     * The crosshair on a surface's face ({@link #aim}), knowing which surface: the outline drawn is the piece of that
     * collider in the cell it was met in ({@code BuildableSurfaceOutline}). Holds where the collider stood rather than
     * its entry, and its shape weakly: the game keeps its last look after leaving the level, and an entry keeps the
     * level, a shape perhaps a large mesh.
     */
    public static final class Aimed extends BlockHitResult {
        private final WeakReference<EsShape> shape;
        private final double x;
        private final double y;
        private final double z;
        private final Quaternionf turn;
        private final BlockPos cellMet;
        private final double toLine;

        Aimed(Vec3 at, Direction face, BlockPos cell, Entry entry) {
            super(at, face, cell, false);
            this.shape = new WeakReference<>(entry.shape);
            this.x = entry.x;
            this.y = entry.y;
            this.z = entry.z;
            this.turn = entry.turn;
            this.cellMet = cellMetIn(at, face, cell);
            this.toLine = BuildableSurfaces.toLine(at, face);
        }

        /**
         * The collider's shape, its entry's own copy — the same object for as long as the surface stays as it is, and
         * not to be written; null once nothing else holds it.
         */
        @Nullable
        public EsShape shape() {
            return shape.get();
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        public Quaternionfc turn() {
            return turn;
        }

        /** The cell the surface was met in ({@link #cellMetIn}). */
        public BlockPos cellMet() {
            return cellMet;
        }

        /** {@link BuildableSurfaces#toLine} where it was met. */
        public double toLine() {
            return toLine;
        }
    }

    /**
     * How near a grid line a surface met is taken to be on it: past any rounding of the point it was met at, and of a
     * model's corners a hair off the grid.
     */
    private static final double ON_LINE = 1.0E-3;

    /**
     * The cell a surface met at {@code at} on {@code face} is in: on a grid line ({@link #ON_LINE}), the cell behind
     * it ({@link #cellBehind}); else the cell the point is in — where the surface stands in the front half of a cell,
     * the one in front of the face: a tuft on the ground lower than half a block is in the cell a block put on it goes
     * into, as vanilla's grass.
     */
    public static BlockPos cellMetIn(Vec3 at, Direction face, BlockPos behind) {
        return Math.abs(fromLine(at, face)) <= ON_LINE ? behind : BlockPos.containing(at);
    }

    /**
     * How far a surface met at {@code at} on {@code face} has to move along the face's axis to lie on the grid line it
     * is taken to be on ({@link #cellMetIn}); zero off a line. Its outline is drawn moved so, that much being nothing to
     * see: it then lies in its cell's side, rather than a hair past it and out of the cell.
     */
    public static double toLine(Vec3 at, Direction face) {
        double move = fromLine(at, face);
        return Math.abs(move) <= ON_LINE ? move : 0;
    }

    /** From {@code at} to the nearest grid line across {@code face}, along its axis. */
    private static double fromLine(Vec3 at, Direction face) {
        double along = face.getAxis().choose(at.x, at.y, at.z);
        return Math.rint(along) - along;
    }

    /**
     * An item's own look ({@code Item.getPlayerPOVHitResult}: a bucket, a bottle, an ender eye), which is not the
     * crosshair's: the face as the crosshair meets it, so water is poured in front of it as against a block. Only where
     * the cell behind holds nothing the item would take for the block's — air, or a fluid for a look that is not after
     * fluids — else the look stops there, a miss: an empty bucket does not scoop the water inside a model, nor a full
     * one fill the chest standing behind a thin wall. A look after any fluid, a boat's, is a miss too: the boat would be
     * put on the face, and a collider holds no entity up.
     */
    public static BlockHitResult look(
            Player player, Vec3 from, Vec3 to, BlockHitResult vanilla, ClipContext.Fluid fluids) {
        Met met = meet(player, player.getRootVehicle(), from, to, vanilla);
        if (met == null) {
            return vanilla;
        }
        Vec3 at = pointOf(met);
        BlockPos cell = cellBehind(met.point, met.face);
        BlockState behind = player.level().getBlockState(cell);
        boolean empty = fluids != ClipContext.Fluid.ANY
                && (behind.isAir() || fluids == ClipContext.Fluid.NONE && behind.getBlock() instanceof LiquidBlock);
        return empty ? new BlockHitResult(at, met.face, cell, false) : BlockHitResult.miss(at, met.face, cell);
    }

    /**
     * What a projectile flying from one point to another meets of a surface — vanilla's own, through
     * {@code ProjectileUtil.getHitResult} and an arrow's flight: the face, as a block's ({@link Struck}). An arrow sticks
     * in it, a snowball breaks on it; the entity the surface is on is not hit ({@link #metAsFace}). Until it has left
     * its shooter, as vanilla hits nothing riding with the shooter, it passes through the surfaces on that ride.
     */
    public static BlockHitResult struck(Entity projectile, Vec3 from, Vec3 to, BlockHitResult vanilla) {
        Entity ridden = projectile instanceof Projectile thrown
                        && thrown.getOwner() instanceof Entity shooter
                        && !((ProjectileAccessor) thrown).entitystudio$leftOwner()
                ? shooter.getRootVehicle()
                : projectile.getRootVehicle();
        Met met = meet(projectile, ridden, from, to, vanilla);
        return met == null ? vanilla : new Struck(pointOf(met), met.face, cellBehind(met.point, met.face));
    }

    /**
     * A projectile's hit on a surface's face. Its cell is the one behind the face, as the crosshair's, but what stands
     * there — a bell, a target, TNT in the room behind a thin wall — is not told it was hit
     * ({@code BlockState.onProjectileHit}). What a projectile does to the cell itself still lands there: a firework, a
     * water potion putting out a fire, a brush.
     */
    public static final class Struck extends BlockHitResult {
        Struck(Vec3 at, Direction face, BlockPos cell) {
            super(at, face, cell, false);
        }
    }

    /**
     * Whether {@code hit}, what a projectile's look for entities found ({@code ProjectileUtil.getEntityHitResult}), is a
     * surface's own collider: met as a face instead, by its look for blocks ({@link #struck}), which stopped there.
     */
    public static boolean metAsFace(Entity projectile, @Nullable EntityHitResult hit) {
        if (hit == null) {
            return false;
        }
        com.lowdragmc.entitystudio.runtime.collision.HitResult met = VanillaHits.aimedHit(projectile, hit.getEntity());
        return met != null && met.volume() != null && isSurface(met.volume());
    }

    /** How near an arrow stuck in a surface the surface has to be still: it rests a twentieth of a block off the face. */
    private static final EsShape ARROW_HOLD = EsShape.sphere(0.1f);

    /** Whether a surface still holds an arrow stuck in one: there is one at its tip. */
    public static boolean holds(Entity arrow) {
        Level level = arrow.level();
        Index index = INDEXES.get(level);
        CollisionWorld world = CollisionWorld.existing(level);
        if (index == null
                || world == null
                || index.closed
                || index.surfaces == 0
                || Thread.currentThread() != index.thread
                || !index.sections.containsKey(SectionPos.asLong(arrow.blockPosition()))
                || !enabled()) {
            return false;
        }
        long channel = CollisionChannels.bit(CollisionChannels.VANILLA_AIM_ID);
        long types = CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
        for (Object owner :
                world.overlap(ARROW_HOLD, arrow.getX(), arrow.getY(), arrow.getZ(), NO_TURN, channel, types)) {
            if (owner instanceof ColliderComponent volume
                    && volume.surfaceEntry() != null
                    && volume.surfaceEntry().index == index) {
                return true;
            }
        }
        return false;
    }

    /**
     * The first buildable surface along vanilla's line of aim, nearer than what vanilla met, not one {@code viewer}
     * carries or anything whose root vehicle is {@code ridden}; or null.
     */
    @Nullable
    private static Met meet(Entity viewer, Entity ridden, Vec3 from, Vec3 to, HitResult vanilla) {
        Level level = viewer.level();
        Index index = INDEXES.get(level);
        if (index == null
                || index.closed
                || index.surfaces == 0
                || Thread.currentThread() != index.thread
                || !enabled()) {
            return null;
        }
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return null;
        }
        Vec3 end = vanilla.getType() == HitResult.Type.MISS ? to : Ships.inWorld(level, vanilla.getLocation());
        if (!mayMeet(index, from, end)) {
            return null;
        }
        Met met = new Met();
        return nearest(world, index, from.x, from.y, from.z, end.x, end.y, end.z, met, viewer, ridden) ? met : null;
    }

    /**
     * Whether a surface can be on the line, by the index alone: every point within {@link #REACH} of a surface's box is
     * in a section it has, and the two ends and the middle are within a quarter of the line of any point on it — so a
     * line up to four times that long that meets a surface has one of the three near enough. A longer one is asked
     * anyway. What keeps a projectile flying nowhere near a model, every tick, off the collision world.
     */
    private static boolean mayMeet(Index index, Vec3 from, Vec3 to) {
        return from.distanceToSqr(to) > 16 * REACH * REACH
                || indexed(index, from.x, from.y, from.z)
                || indexed(index, to.x, to.y, to.z)
                || indexed(index, (from.x + to.x) * 0.5, (from.y + to.y) * 0.5, (from.z + to.z) * 0.5);
    }

    private static boolean indexed(Index index, double x, double y, double z) {
        return index.sections.containsKey(SectionPos.asLong(
                SectionPos.blockToSectionCoord(Mth.floor(x)),
                SectionPos.blockToSectionCoord(Mth.floor(y)),
                SectionPos.blockToSectionCoord(Mth.floor(z))));
    }

    private static Vec3 pointOf(Met met) {
        return new Vec3(met.point.x, met.point.y, met.point.z);
    }

    /**
     * The cell whose {@code face} a surface met at {@code point} is: along the face's axis, the cell on the far side of
     * the nearest grid line; across it, the cell the point is in.
     */
    public static BlockPos cellBehind(Vector3dc point, Direction face) {
        int x = Mth.floor(point.x());
        int y = Mth.floor(point.y());
        int z = Mth.floor(point.z());
        int line = (int) Math.round(along(point, face.getAxis()));
        int behind = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? line - 1 : line;
        return switch (face.getAxis()) {
            case X -> new BlockPos(behind, y, z);
            case Y -> new BlockPos(x, behind, z);
            case Z -> new BlockPos(x, y, behind);
        };
    }

    private static double along(Vector3dc point, Direction.Axis axis) {
        return switch (axis) {
            case X -> point.x();
            case Y -> point.y();
            case Z -> point.z();
        };
    }

    /** The points a face is asked at, for vanilla's support type. */
    static float[][] samples(SupportType type) {
        return switch (type) {
            case FULL -> WHOLE;
            case CENTER -> MIDDLE;
            case RIGID -> RIM;
        };
    }

    /**
     * The entity whose surface holds {@code face} of {@code cell} at every point {@code type} asks, or null: from the
     * middle of the cell in front of the face, along the face's two other axes, straight back a block.
     */
    @Nullable
    private static Entity held(Index index, BlockPos cell, Direction face, SupportType type) {
        CollisionWorld world = CollisionWorld.existing(index.level);
        if (world == null) {
            return null;
        }
        double cx = cell.getX() + 0.5 + face.getStepX();
        double cy = cell.getY() + 0.5 + face.getStepY();
        double cz = cell.getZ() + 0.5 + face.getStepZ();
        Direction.Axis axis = face.getAxis();
        Met met = new Met();
        Entity first = null;
        for (float[] sample : samples(type)) {
            double x = cx + (axis == Direction.Axis.X ? 0 : sample[0]);
            double y = cy + (axis == Direction.Axis.X ? sample[0] : axis == Direction.Axis.Y ? 0 : sample[1]);
            double z = cz + (axis == Direction.Axis.Z ? 0 : sample[1]);
            if (!nearest(
                            world,
                            index,
                            x,
                            y,
                            z,
                            x - face.getStepX(),
                            y - face.getStepY(),
                            z - face.getStepZ(),
                            met,
                            null,
                            null)
                    || met.face != face) {
                return null;
            }
            if (first == null) {
                first = met.entry.owner;
            }
        }
        return first;
    }

    /** The nearest surface a ray met: where, which way its face is, and whose. */
    static final class Met {
        final Vector3d point = new Vector3d();
        /** Its face's normal as met, not yet toward the ray: navigation's rays only. */
        final Vector3f normal = new Vector3f();

        Direction face = Direction.UP;
        Entry entry;
        float fraction;
    }

    /**
     * The nearest buildable surface from one point to another, not one the ray starts inside nor one {@code viewer} or
     * what it rides carries; its face toward the ray, whichever side of a triangle it met.
     */
    private static boolean nearest(
            CollisionWorld world,
            Index index,
            double fromX,
            double fromY,
            double fromZ,
            double toX,
            double toY,
            double toZ,
            Met met,
            @Nullable Entity viewer,
            @Nullable Entity ridden) {
        long channel = CollisionChannels.bit(CollisionChannels.VANILLA_AIM_ID);
        long types = CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
        List<Object> inside = world.overlap(POINT, fromX, fromY, fromZ, NO_TURN, channel, types);
        met.entry = null;
        met.fraction = Float.MAX_VALUE;
        Vector3f normal = new Vector3f();
        world.castAll(
                null, fromX, fromY, fromZ, NO_TURN, toX, toY, toZ, channel, types, (owner, point, n, fraction) -> {
                    if (fraction < met.fraction
                            && owner instanceof ColliderComponent volume
                            && !inside.contains(volume)) {
                        Entry entry = volume.surfaceEntry();
                        if (entry != null
                                && entry.index == index
                                && (viewer == null
                                        || entry.owner != viewer && entry.owner.getRootVehicle() != ridden)) {
                            met.entry = entry;
                            met.fraction = fraction;
                            met.point.set(point);
                            normal.set(n);
                        }
                    }
                    return false;
                });
        if (met.entry == null) {
            return false;
        }
        // a triangle met from behind is faced from the side the ray came from: a floor's underside is a ceiling
        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        if (normal.x * dx + normal.y * dy + normal.z * dz > 0) {
            normal.negate();
        }
        met.face = Direction.getNearest(normal.x, normal.y, normal.z);
        return true;
    }

    // ---- questions only blocks answer ----

    /**
     * Entered around a question no surface answers, the index to hand back, or null:
     *
     * <ul>
     *   <li>{@code BlockState.isValidSpawn}, whose default is a sturdy top: no creature spawns on a surface. Vanilla's
     *       natural spawning only looks below the height map, which a model standing on the ground is above, so letting
     *       it would spawn creatures in some of a model and not the rest.
     *   <li>whether a vine still hangs from the cell above, which vanilla asks as that cell's top face: a surface there
     *       is no ceiling of the vine's ({@code VineCeilingMixin} asks the cell's underside instead).
     * </ul>
     */
    @Nullable
    public static Object holdVanilla(BlockGetter getter) {
        if (!anywhere() || !(getter instanceof Level level)) {
            return null;
        }
        Index index = INDEXES.get(level);
        if (index == null || Thread.currentThread() != index.thread) {
            return null;
        }
        index.vanillaOnly++;
        return index;
    }

    public static void releaseVanilla(@Nullable Object held) {
        if (held instanceof Index index) {
            index.vanillaOnly--;
        }
    }

    // ---- as terrain to navigation (doc 83 §17) ----

    /** A cell in {@link NavCells#tops}: not worked out yet. */
    private static final int UNASKED = 0;

    /** A cell in {@link NavCells#tops}: no surface makes it solid. */
    private static final int OPEN = 1;

    /**
     * How finely a cell's top is kept, in a byte: in 128ths of a block over the cell's bottom, half a block to a block
     * and a half (64 to 192), clear of {@link #UNASKED} and {@link #OPEN}.
     */
    private static final int TOP_STEPS = 128;

    /** A cell held on a side only, a wall's: as high as a block. */
    private static final int WALL = TOP_STEPS;

    /** A block of cells in {@link NavCells#blocks}: no surface within reach of any of them. */
    private static final byte FAR = 1;

    /** A block of cells in {@link NavCells#blocks}: a surface may be within reach of one. */
    private static final byte NEAR = 2;

    /**
     * How many sections a level keeps the cells of, the one asked longest ago going first: under 6 kB each with every
     * cell near a surface, and only those near a surface something asked about.
     */
    private static final int NAV_SECTIONS = 2048;

    /**
     * How many ticks a surface on the move — put somewhere else within this many ticks of being put where it was — waits
     * before vanilla's path types and ES navigation are told: an animated or carried one moves every tick, and each time
     * the sections round it would be built again. Its own cells are asked again at once.
     */
    static final int NAV_SETTLE = 10;

    /**
     * How far past a cell's middle and edge navigation's rays start and end: a face on the middle or the edge, as a
     * model on the grid or the half grid has, is met by one cell's ray, not on the very end of two — which a ray does
     * not count, Box3D's nor {@link TriangleTree}'s (a triangle at fraction 0 or 1 is not met).
     */
    private static final double NUDGE = 1.0E-3;

    /** How much wider than the rays' reach a block is looked round, past the overlap test's own tolerance. */
    private static final float REACH_PAD = 0.05f;

    /**
     * Where the rays of a block of 4 × 4 × 4 cells can go: half a block past it across, from the middle of its bottom
     * row to the middle of the row over its top. Nothing buildable there, none of them is solid.
     */
    private static final EsShape BLOCK_REACH = EsShape.box(2.5f + REACH_PAD, 2f + REACH_PAD, 2.5f + REACH_PAD);

    /**
     * Where one cell's rays can go, from the middle of the cell over it and of the four beside it to its own: one
     * overlap test instead of five rays where a block of cells is near a surface but the cell is not — a little over a
     * floor or under it.
     */
    private static final EsShape CELL_REACH = EsShape.box(1f + REACH_PAD, 0.5f + REACH_PAD, 1f + REACH_PAD);

    /** One section's cells as navigation reads them. Its level's thread only. */
    static final class NavCells {
        /** Per block of 4 × 4 × 4 cells: 0 not looked at, {@link #FAR} or {@link #NEAR}. */
        final byte[] blocks = new byte[64];

        /**
         * Per block once it is near, its 64 cells, each {@link #UNASKED}, {@link #OPEN} or how high its top is over its
         * bottom in {@link #TOP_STEPS}ths, unsigned.
         */
        @Nullable
        byte[][] tops;
    }

    /**
     * How high the top of the cell at ({@code x}, {@code y}, {@code z}) is over its bottom when a buildable surface makes
     * it solid to navigation; NaN when none does. Vanilla's path finding and ES navigation both take it as ground, so a
     * creature walks on a model as on blocks rather than looking for the ground under it.
     *
     * <p>Solid is what a block would be there by the faces it holds ({@link #supports}): its top, which a surface holds
     * up to half a block into the cell above or off it — how high it met is the answer — or one of its four sides, a
     * wall's, as high as a block. Not its bottom: a floor thinner than a block would make the cell under it solid as
     * well, and nothing could stand on it; a thin roof is solid by its own top. Each face asked at its middle, as a torch
     * asks, and live: nothing is written down, and a surface away is no ground.
     *
     * <p>Only on the level's own thread, with the server's switch on, and not inside a question only blocks answer
     * ({@link #holdVanilla}); NaN otherwise. Whether vanilla finds the cell empty is the caller's to ask: a block that
     * stands there is the block.
     */
    public static double navTop(Level level, int x, int y, int z) {
        Index index = navIndex(level);
        if (index == null || !index.navSections.containsKey(SectionPos.asLong(x >> 4, y >> 4, z >> 4))) {
            return Double.NaN;
        }
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return Double.NaN;
        }
        int top = top(index, world, cellsOf(index, x, y, z), x, y, z, null);
        return top == OPEN ? Double.NaN : top / (double) TOP_STEPS;
    }

    /** Whether the cell at {@code pos}, {@code state} in it, is solid to navigation by a surface: empty, and held. */
    public static boolean navSolid(Level level, BlockPos pos, BlockState state) {
        return !Double.isNaN(navTop(level, pos.getX(), pos.getY(), pos.getZ()))
                && state.getCollisionShape(level, pos).isEmpty();
    }

    /** {@link #navSolid(Level, BlockPos, BlockState)} with the block there now. */
    public static boolean navSolid(Level level, BlockPos pos) {
        return !Double.isNaN(navTop(level, pos.getX(), pos.getY(), pos.getZ()))
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /**
     * What vanilla's look down a column for ground, or at what is under a place to go, takes the block at {@code pos} to
     * be: {@code state}, or stone where {@code state} is empty and a surface makes the cell solid — something to stop at
     * and stand on.
     */
    public static BlockState navState(Level level, BlockPos pos, BlockState state) {
        return navSolid(level, pos, state) ? Blocks.STONE.defaultBlockState() : state;
    }

    /**
     * How high the floor of the cell at {@code pos} is when a surface makes the cell under it solid ({@link #navTop})
     * and vanilla finds that one empty; NaN otherwise.
     */
    public static double navFloor(Level level, BlockPos pos) {
        int below = pos.getY() - 1;
        double top = navTop(level, pos.getX(), below, pos.getZ());
        if (Double.isNaN(top)) {
            return Double.NaN;
        }
        BlockPos under = pos.below();
        return level.getBlockState(under).getCollisionShape(level, under).isEmpty() ? below + top : Double.NaN;
    }

    /** The level a path finder's view of blocks is of: the level itself, or the region copied from it; or null. */
    @Nullable
    public static Level levelOf(BlockGetter getter) {
        if (getter instanceof Level level) {
            return level;
        }
        return getter instanceof PathNavigationRegion region
                ? ((PathNavigationRegionAccessor) region).entitystudio$level()
                : null;
    }

    /** Where {@link #navCells} tells the cells a surface makes solid, and how high their tops are over their bottoms. */
    @FunctionalInterface
    public interface SolidCells {
        void solid(int x, int y, int z, float top);
    }

    /**
     * Every cell from ({@code minX}, {@code minY}, {@code minZ}) to ({@code maxX}, {@code maxY}, {@code maxZ}) a surface
     * makes solid ({@link #navTop}), told to {@code sink}: what a section of ES navigation is built over. False when the
     * cells not worked out yet could not all be by {@code deadline} ({@link System#nanoTime}) — what was told is then not
     * all, and what was worked out is kept for the next ask. At least a block of cells is worked out each time.
     */
    public static boolean navCells(
            Level level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, long deadline, SolidCells sink) {
        Index index = navIndex(level);
        CollisionWorld world = index == null ? null : CollisionWorld.existing(level);
        if (world == null) {
            return true;
        }
        Met met = new Met();
        int before = index.navWork;
        for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
            for (int sz = minZ >> 4; sz <= maxZ >> 4; sz++) {
                for (int sx = minX >> 4; sx <= maxX >> 4; sx++) {
                    if (!index.navSections.containsKey(SectionPos.asLong(sx, sy, sz))) {
                        continue;
                    }
                    NavCells cells = cellsOf(index, sx << 4, sy << 4, sz << 4);
                    int x1 = Math.min(maxX, (sx << 4) + 15);
                    int y1 = Math.min(maxY, (sy << 4) + 15);
                    int z1 = Math.min(maxZ, (sz << 4) + 15);
                    for (int y = Math.max(minY, sy << 4); y <= y1; y++) {
                        for (int z = Math.max(minZ, sz << 4); z <= z1; z++) {
                            for (int x = Math.max(minX, sx << 4); x <= x1; x++) {
                                int top = top(index, world, cells, x, y, z, met);
                                if (top != OPEN) {
                                    sink.solid(x, y, z, top / (float) TOP_STEPS);
                                }
                                if (index.navWork - before >= 64 && System.nanoTime() > deadline) {
                                    return false;
                                }
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    @Nullable
    private static Index navIndex(Level level) {
        if (!anywhere()) {
            return null;
        }
        Index index = INDEXES.get(level);
        return index == null
                        || index.closed
                        || index.navSurfaces == 0
                        || index.vanillaOnly > 0
                        || Thread.currentThread() != index.thread
                        || !enabled()
                ? null
                : index;
    }

    /**
     * The cells of the section the cell at ({@code x}, {@code y}, {@code z}) is in, made if there are none yet. One
     * section's cells go when the level keeps too many: the one asked longest ago, not one a build of ES navigation is
     * halfway through.
     */
    private static NavCells cellsOf(Index index, int x, int y, int z) {
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        NavCells cells = index.navCells.getAndMoveToLast(key);
        if (cells == null) {
            if (index.navCells.size() >= NAV_SECTIONS) {
                index.navCells.removeFirst();
            }
            cells = new NavCells();
            index.navCells.putAndMoveToLast(key, cells);
        }
        return cells;
    }

    /**
     * {@link #navTop}'s answer from {@code cells}, worked out there first if it is not yet: {@link #OPEN} or the top in
     * {@link #TOP_STEPS}ths.
     */
    private static int top(
            Index index, CollisionWorld world, NavCells cells, int x, int y, int z, @Nullable Met scratch) {
        int block = ((y & 15) >> 2) << 4 | ((z & 15) >> 2) << 2 | (x & 15) >> 2;
        byte near = cells.blocks[block];
        if (near == 0) {
            near = near(world, index, BLOCK_REACH, (x & ~3) + 2.0, (y & ~3) + 2.5, (z & ~3) + 2.0) ? NEAR : FAR;
            cells.blocks[block] = near;
        }
        if (near == FAR) {
            return OPEN;
        }
        if (cells.tops == null) {
            cells.tops = new byte[64][];
        }
        byte[] tops = cells.tops[block];
        if (tops == null) {
            tops = new byte[64];
            cells.tops[block] = tops;
        }
        int i = (y & 3) << 4 | (z & 3) << 2 | x & 3;
        int top = tops[i] & 0xFF;
        if (top == UNASKED) {
            top = near(world, index, CELL_REACH, x + 0.5, y + 1.0, z + 0.5)
                    ? solidTop(world, index, x, y, z, scratch != null ? scratch : new Met())
                    : OPEN;
            tops[i] = (byte) top;
        }
        return top;
    }

    /**
     * Whether a buildable surface of {@code index}'s overlaps {@code reach} at ({@code x}, {@code y}, {@code z}), where
     * the rays of a cell or of a block of cells go: one overlap test instead of up to five rays a cell, most of the
     * space round a model being nowhere near its faces.
     */
    private static boolean near(CollisionWorld world, Index index, EsShape reach, double x, double y, double z) {
        index.navWork++;
        long channel = CollisionChannels.bit(CollisionChannels.VANILLA_AIM_ID);
        long types = CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
        for (Object owner : world.overlap(reach, x, y, z, NO_TURN, channel, types)) {
            if (owner instanceof ColliderComponent volume) {
                Entry entry = volume.surfaceEntry();
                if (entry != null && entry.index == index && entry.nav) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The cell's top, worked out: its top face held at the middle, else one of its sides; else {@link #OPEN}. Each ray
     * from a whole cell away to its middle or its own, both {@link #NUDGE} on.
     */
    private static int solidTop(CollisionWorld world, Index index, int x, int y, int z, Met met) {
        index.navWork++;
        double cx = x + 0.5;
        double cy = y + 0.5;
        double cz = z + 0.5;
        if (navRay(world, index, cx, cy + 1 + NUDGE, cz, cx, cy + NUDGE, cz, true, met) && met.face == Direction.UP) {
            return (int) Math.round(Mth.clamp(met.point.y - y, 0.5, 1.5) * TOP_STEPS);
        }
        for (Direction face : Direction.Plane.HORIZONTAL) {
            double sx = face.getStepX();
            double sz = face.getStepZ();
            if (navRay(
                            world,
                            index,
                            cx + sx * (1 + NUDGE),
                            cy,
                            cz + sz * (1 + NUDGE),
                            cx + sx * NUDGE,
                            cy,
                            cz + sz * NUDGE,
                            false,
                            met)
                    && met.face == face) {
                return WALL;
            }
        }
        return OPEN;
    }

    /**
     * The nearest surface navigation meets from one point to another, its face toward the ray: not one the ray starts
     * inside, nor one navigation leaves out ({@link Entry#nav}). A two-sided mesh is asked by its own triangles
     * ({@link NavMesh}): from their front, and from behind only by a top's ray ({@code backs}) that does not start
     * between them.
     */
    private static boolean navRay(
            CollisionWorld world,
            Index index,
            double fromX,
            double fromY,
            double fromZ,
            double toX,
            double toY,
            double toZ,
            boolean backs,
            Met met) {
        long channel = CollisionChannels.bit(CollisionChannels.VANILLA_AIM_ID);
        long types = CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
        met.entry = null;
        met.fraction = Float.MAX_VALUE;
        world.castAll(
                null, fromX, fromY, fromZ, NO_TURN, toX, toY, toZ, channel, types, (owner, point, n, fraction) -> {
                    if (!(owner instanceof ColliderComponent volume)) {
                        return false;
                    }
                    Entry entry = volume.surfaceEntry();
                    if (entry == null || entry.index != index || !entry.nav) {
                        return false;
                    }
                    NavMesh mesh = entry.navMesh();
                    if (mesh != null) {
                        mesh.meet(fromX, fromY, fromZ, toX, toY, toZ, backs, met);
                    } else if (fraction > 0 && fraction < met.fraction) {
                        // met at 0: started inside it. Not asked by an overlap at the start, as the aim's rays are:
                        // that reaches a little past the shape, and would leave out a face a ray starts NUDGE off
                        met.entry = entry;
                        met.fraction = fraction;
                        met.point.set(point);
                        met.normal.set(n);
                    }
                    return false;
                });
        if (met.entry == null) {
            return false;
        }
        Vector3f normal = met.normal;
        if (normal.x * (toX - fromX) + normal.y * (toY - fromY) + normal.z * (toZ - fromZ) > 0) {
            normal.negate();
        }
        met.face = Direction.getNearest(normal.x, normal.y, normal.z);
        return true;
    }

    /**
     * A two-sided mesh's own triangles where its entry stands, as navigation's rays ask them. Box3D's two-sided mesh is
     * each triangle twice, the second turned round, and says nothing of which a ray met: a lone plane would make the
     * cells on both sides of it solid, and a thick one with open sides the cells beside it that rays from inside it
     * reach — a corridor between two walls closed, a doorway, the room under a floor. Asked here, a plane is solid on
     * the side behind its front, and a ray starting between a mesh's triangles takes nothing from behind.
     */
    static final class NavMesh {
        private final Entry entry;
        private final TriangleTree tree;
        private final float[] p;
        private final int[] tri;
        private final double sx;
        private final double sy;
        private final double sz;
        /** Level to mesh: the turn's inverse, row by row. */
        private final double m00, m01, m02, m10, m11, m12, m20, m21, m22;
        /** The middle of the mesh's box and half across it, in the mesh's own space. */
        private final double midX, midY, midZ, radius;

        private final int[] stack = new int[TriangleTree.STACK];
        private final double[] along = new double[1];

        NavMesh(Entry entry, CollisionMesh mesh, TriangleTree tree) {
            this.entry = entry;
            this.tree = tree;
            this.p = mesh.positions();
            this.tri = mesh.indices();
            Vector3f scale = entry.shape.meshScale;
            this.sx = ShapeGeometry.size(scale.x);
            this.sy = ShapeGeometry.size(scale.y);
            this.sz = ShapeGeometry.size(scale.z);
            double qx = -entry.turn.x, qy = -entry.turn.y, qz = -entry.turn.z, qw = entry.turn.w;
            m00 = 1 - 2 * (qy * qy + qz * qz);
            m01 = 2 * (qx * qy - qw * qz);
            m02 = 2 * (qx * qz + qw * qy);
            m10 = 2 * (qx * qy + qw * qz);
            m11 = 1 - 2 * (qx * qx + qz * qz);
            m12 = 2 * (qy * qz - qw * qx);
            m20 = 2 * (qx * qz - qw * qy);
            m21 = 2 * (qy * qz + qw * qx);
            m22 = 1 - 2 * (qx * qx + qy * qy);
            midX = (mesh.minX() + mesh.maxX()) / 2.0;
            midY = (mesh.minY() + mesh.maxY()) / 2.0;
            midZ = (mesh.minZ() + mesh.maxZ()) / 2.0;
            radius = Math.sqrt(sq(mesh.maxX() - mesh.minX())
                            + sq(mesh.maxY() - mesh.minY())
                            + sq(mesh.maxZ() - mesh.minZ()))
                    / 2;
        }

        /** The ray from one point to another met here, into {@code met} when nearer than what it holds. */
        void meet(
                double fromX, double fromY, double fromZ, double toX, double toY, double toZ, boolean backs, Met met) {
            double rx = fromX - entry.x, ry = fromY - entry.y, rz = fromZ - entry.z;
            double ox = (m00 * rx + m01 * ry + m02 * rz) / sx;
            double oy = (m10 * rx + m11 * ry + m12 * rz) / sy;
            double oz = (m20 * rx + m21 * ry + m22 * rz) / sz;
            double wx = toX - fromX, wy = toY - fromY, wz = toZ - fromZ;
            double dx = (m00 * wx + m01 * wy + m02 * wz) / sx;
            double dy = (m10 * wx + m11 * wy + m12 * wz) / sy;
            double dz = (m20 * wx + m21 * wy + m22 * wz) / sz;
            double before = Math.min(1, met.fraction);
            int sides = backs ? TriangleTree.FRONT | TriangleTree.BACK : TriangleTree.FRONT;
            int t = tree.first(ox, oy, oz, dx, dy, dz, before, sides, stack, along);
            double at = along[0];
            if (t >= 0 && !facing(t, dx, dy, dz) && enclosed(ox, oy, oz, dx, dy, dz)) {
                // between its triangles, inside a floor with open sides: its underside met from above is no top
                t = tree.first(ox, oy, oz, dx, dy, dz, before, TriangleTree.FRONT, stack, along);
                at = along[0];
            }
            if (t < 0) {
                return;
            }
            met.entry = entry;
            met.fraction = (float) at;
            met.point.set(fromX + wx * at, fromY + wy * at, fromZ + wz * at);
            int a = tri[t * 3] * 3, b = tri[t * 3 + 1] * 3, c = tri[t * 3 + 2] * 3;
            float e1x = p[b] - p[a], e1y = p[b + 1] - p[a + 1], e1z = p[b + 2] - p[a + 2];
            float e2x = p[c] - p[a], e2y = p[c + 1] - p[a + 1], e2z = p[c + 2] - p[a + 2];
            // a normal goes into the level by the scale's inverse, then the turn
            met.normal
                    .set(
                            (e1y * e2z - e1z * e2y) / (float) sx,
                            (e1z * e2x - e1x * e2z) / (float) sy,
                            (e1x * e2y - e1y * e2x) / (float) sz)
                    .rotate(entry.turn);
        }

        /** Whether triangle {@code t} faces a ray along {@code d}, in the mesh's own space. */
        private boolean facing(int t, double dx, double dy, double dz) {
            int a = tri[t * 3] * 3, b = tri[t * 3 + 1] * 3, c = tri[t * 3 + 2] * 3;
            double e1x = p[b] - p[a], e1y = p[b + 1] - p[a + 1], e1z = p[b + 2] - p[a + 2];
            double e2x = p[c] - p[a], e2y = p[c + 1] - p[a + 1], e2z = p[c + 2] - p[a + 2];
            return (e1y * e2z - e1z * e2y) * dx + (e1z * e2x - e1x * e2z) * dy + (e1x * e2y - e1y * e2x) * dz < 0;
        }

        /**
         * Whether a ray starting at {@code o} has the mesh's triangles behind it both ways along its line: inside a
         * thick floor or wall whose sides are open, met from behind looking back as well as ahead.
         */
        private boolean enclosed(double ox, double oy, double oz, double dx, double dy, double dz) {
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (!(length > 0)) {
                return false;
            }
            // back past the far side of the mesh
            double reach = (Math.sqrt(sq(ox - midX) + sq(oy - midY) + sq(oz - midZ)) + radius) / length + 1;
            int t = tree.first(ox, oy, oz, -dx, -dy, -dz, reach, TriangleTree.FRONT | TriangleTree.BACK, stack, along);
            return t >= 0 && !facing(t, -dx, -dy, -dz);
        }
    }

    private static double sq(double value) {
        return value * value;
    }

    /**
     * A surface placed or taken away over sections {@code min} to {@code max}: every cell a ray from it could have been
     * asked about there is asked again — its own at once; vanilla's path types a server level keeps until a block
     * changes ({@code PathTypeCache}) and the ES navigation sections built from them at once too, or with the others
     * owed within {@link #NAV_SETTLE} ticks when the surface is {@code moving}.
     */
    private static void navChanged(
            Index index, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean moving) {
        Long2ObjectLinkedOpenHashMap<NavCells> kept = index.navCells;
        if (!kept.isEmpty()) {
            long box = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
            if (box > kept.size()) {
                for (LongIterator keys = kept.keySet().iterator(); keys.hasNext(); ) {
                    long key = keys.nextLong();
                    int sx = SectionPos.x(key);
                    int sy = SectionPos.y(key);
                    int sz = SectionPos.z(key);
                    if (sx >= minX && sx <= maxX && sy >= minY && sy <= maxY && sz >= minZ && sz <= maxZ) {
                        keys.remove();
                    }
                }
            } else {
                for (int sx = minX; sx <= maxX; sx++) {
                    for (int sy = minY; sy <= maxY; sy++) {
                        for (int sz = minZ; sz <= maxZ; sz++) {
                            kept.remove(SectionPos.asLong(sx, sy, sz));
                        }
                    }
                }
            }
        }
        if (!(index.level instanceof ServerLevel server)) {
            return;
        }
        if (moving) {
            owe(index, minX, minY, minZ, maxX, maxY, maxZ);
            return;
        }
        int[] box = {minX, minY, minZ, maxX, maxY, maxZ};
        forgetPathTypes(server, List.of(box));
        NavigationSystem.surfacesChanged(server, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Sections owed to vanilla's path types and ES navigation, with those already owed: one box where they touch. */
    private static void owe(Index index, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        for (int[] owed : index.navOwed) {
            if (owed[0] <= maxX + 1
                    && owed[3] >= minX - 1
                    && owed[1] <= maxY + 1
                    && owed[4] >= minY - 1
                    && owed[2] <= maxZ + 1
                    && owed[5] >= minZ - 1) {
                // a surface on the move is mostly where it was: what it swept is owed, not a box per tick
                owed[0] = Math.min(owed[0], minX);
                owed[1] = Math.min(owed[1], minY);
                owed[2] = Math.min(owed[2], minZ);
                owed[3] = Math.max(owed[3], maxX);
                owed[4] = Math.max(owed[4], maxY);
                owed[5] = Math.max(owed[5], maxZ);
                return;
            }
        }
        index.navOwed.add(new int[] {minX, minY, minZ, maxX, maxY, maxZ});
    }

    /** What surfaces on the move changed, told once {@link #NAV_SETTLE} ticks have passed since it last was. */
    private static void payOwed(Index index, ServerLevel level) {
        long now = level.getGameTime();
        if (index.navOwed.isEmpty() || now - index.navTold < NAV_SETTLE) {
            return;
        }
        index.navTold = now;
        List<int[]> owed = List.copyOf(index.navOwed);
        index.navOwed.clear();
        forgetPathTypes(level, owed);
        for (int[] box : owed) {
            NavigationSystem.surfacesChanged(level, box[0], box[1], box[2], box[3], box[4], box[5]);
        }
    }

    /**
     * What vanilla's path finding knows of a level's blocks in the sections of {@code boxes}, forgotten: what it keeps
     * of 4096 cells, looked through once.
     */
    private static void forgetPathTypes(ServerLevel level, List<int[]> boxes) {
        PathTypeCacheAccessor cache = (PathTypeCacheAccessor) level.getPathTypeCache();
        long[] positions = cache.entitystudio$positions();
        PathType[] types = cache.entitystudio$pathTypes();
        for (int i = 0; i < types.length; i++) {
            if (types[i] == null) {
                continue;
            }
            long at = positions[i];
            int sx = BlockPos.getX(at) >> 4;
            int sy = BlockPos.getY(at) >> 4;
            int sz = BlockPos.getZ(at) >> 4;
            for (int[] box : boxes) {
                if (sx >= box[0] && sx <= box[3] && sy >= box[1] && sy <= box[4] && sz >= box[2] && sz <= box[5]) {
                    types[i] = null;
                    break;
                }
            }
        }
    }

    /**
     * Where the buildable surfaces over chunk ({@code cx}, {@code cz}) put the sky of ES navigation's flying searches
     * (doc 59 §5.6): two blocks over the top of the highest section one of them is near, as over a block's top;
     * {@link Integer#MIN_VALUE} for none. Worked out again as they come, go and move, so one gone leaves no sky raised.
     * Server thread.
     */
    public static int navSky(Level level, int cx, int cz) {
        Index index = INDEXES.get(level);
        if (index == null
                || index.closed
                || index.navSurfaces == 0
                || Thread.currentThread() != index.thread
                || !enabled()) {
            return Integer.MIN_VALUE;
        }
        for (int sy = level.getMaxSection() - 1; sy >= level.getMinSection(); sy--) {
            if (index.navSections.containsKey(SectionPos.asLong(cx, sy, cz))) {
                return (sy << 4) + 15 + 2;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * The server's switch turned since navigation last asked: every cell near a surface is ground or not ground now
     * all at once. Its own cells are only where surfaces are, whatever the switch says, and stay.
     */
    private static void navSwitched(Index index, ServerLevel level) {
        boolean on = enabled();
        if (on == index.navOn) {
            return;
        }
        index.navOn = on;
        Arrays.fill(((PathTypeCacheAccessor) level.getPathTypeCache()).entitystudio$pathTypes(), null);
        for (LongIterator keys = index.navSections.keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            int sx = SectionPos.x(key);
            int sy = SectionPos.y(key);
            int sz = SectionPos.z(key);
            NavigationSystem.surfacesChanged(level, sx, sy, sz, sx, sy, sz);
        }
    }

    // ---- the level's side ----

    private static SurfaceSupports supports(Index index, ServerLevel level) {
        if (index.supports == null) {
            index.supports = SurfaceSupports.of(level);
            recount(index);
        }
        return index.supports;
    }

    /** A server level's record is read as it loads: what hangs on a surface is held before the surface is back. */
    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            SurfaceSupports found = SurfaceSupports.existing(level);
            if (found != null && found.any()) {
                Index index = INDEXES.computeIfAbsent(level, Index::new);
                index.supports = found;
                recount(index);
            }
        }
    }

    /**
     * A right click on a surface is on the surface, not on what is in the cell behind it ({@link #clicked}): a lever
     * or a chest inside the model, against the inner face of the wall clicked, is not used through it. Nor is the item
     * used on it — bone meal on a crop there, flint and steel on a candle — unless the item only puts what it makes in
     * front of the face, as a block does ({@code BlockPlaceContextMixin}). Both sides, as vanilla asks both.
     */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        BlockHitResult hit = event.getHitVec();
        Level level = event.getLevel();
        BlockPos cell = hit.getBlockPos();
        if (!anywhere() || !clicked(level, cell, hit.getDirection(), hit.getLocation())) {
            return;
        }
        event.setUseBlock(TriState.FALSE);
        if (!placesInFront(event.getItemStack().getItem())
                && !level.getBlockState(cell).getShape(level, cell).isEmpty()) {
            event.setUseItem(TriState.FALSE);
        }
    }

    /** Whether an item used on a face leaves the cell clicked alone and puts what it makes in the one in front. */
    private static boolean placesInFront(Item item) {
        return item instanceof BlockItem
                || item instanceof SpawnEggItem
                || item instanceof ArmorStandItem
                || item instanceof HangingEntityItem;
    }

    /**
     * An entity coming into a server level that held something on its surfaces before it went away is compared with
     * that once its surfaces are back in place ({@link SurfaceSupports#returned}).
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!anywhere() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Index index = INDEXES.get(level);
        if (index != null && index.supports != null) {
            index.supports.returned(event.getEntity().getUUID());
        }
    }

    /**
     * An entity killed, discarded or gone to another dimension: all it held is looked at again, the cells its surfaces
     * never came back to as well — its surfaces' own going only covers where they were.
     */
    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!anywhere() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Entity.RemovalReason reason = event.getEntity().getRemovalReason();
        if (reason == null || !reason.shouldDestroy() && reason != Entity.RemovalReason.CHANGED_DIMENSION) {
            return;
        }
        Index index = INDEXES.get(level);
        if (index != null && index.supports != null) {
            index.supports.changed(event.getEntity().getUUID(), level.getGameTime());
        }
    }

    /**
     * Once a server level tick: owners back compared with what they held, and what surfaces that changed or went away
     * held looked at again; navigation told when the server's switch turned, and what surfaces on the move owe it.
     */
    public static void tick(Level level) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        Index index = INDEXES.get(level);
        if (index != null) {
            // owed by a surface that has since gone too, the level then having none left
            payOwed(index, server);
        }
        if (!anywhere()) {
            return;
        }
        if (index != null) {
            navSwitched(index, server);
        }
        if (index != null && index.supports != null) {
            index.supports.tick(server, index);
            recount(index);
        }
    }

    /**
     * A level going: its surfaces go with it, which is not their going away — before its entities' trees are let go,
     * so their colliders leaving take nothing down.
     */
    public static void unload(Level level) {
        Index index = INDEXES.remove(level);
        if (index != null) {
            index.closed = true;
            recount(index);
        }
    }

    /** How many surfaces a level has, for the tests. */
    public static int count(Level level) {
        Index index = INDEXES.get(level);
        return index == null ? 0 : index.surfaces;
    }

    /** A level's record of what its surfaces hold, or null; for the tests. */
    @Nullable
    public static SurfaceSupports supportsOf(Level level) {
        Index index = INDEXES.get(level);
        return index == null ? null : index.supports;
    }

    /** Whether a collider can be a surface by its responses: vanilla meets only what blocks its aim. */
    static boolean blocksAim(ColliderComponent volume) {
        return volume.responses().get(CollisionChannels.VANILLA_AIM_ID) == ChannelResponse.BLOCK;
    }
}
