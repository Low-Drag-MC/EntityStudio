package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavLocation;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.mixin.PathTypeCacheAccessor;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.SurfaceSupports;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ai.util.GoalUtils;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Buildable colliders as ground to path finding (doc 83 §17): a creature on a model's floor finds its way over the
 * floor, as over blocks, rather than to the ground under it or nowhere; a random stroll picks places on it; a wall of
 * one is walked round; and ES navigation builds its ground there. Asked of the surfaces live, nothing written down; off
 * the level's thread, or with the server's switch off, vanilla's answers. A two-sided mesh is solid behind its front,
 * not on both sides of it nor from inside it; a face on the half grid is met; a living body's surface is no ground,
 * and one on the move is followed.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SurfaceNavigationGameTest {

    /**
     * Each test has a batch of its own: the template is one block and a batch's tests stand six apart, so a neighbour's
     * floor would be under this one's creatures.
     */
    private static final String BATCH = "es_surface_nav_";

    /** A box 7 × 1 × 7 standing on its bottom: placed at x, z 2.5, over cells −1 to 5 across. */
    private static final ResourceLocation FLOOR = ResourceLocation.fromNamespaceAndPath("estest", "nav_surface_floor");

    /** An open sheet 7 × 7 facing up, as an imported scene's ground is: no inside, and not on the grid. */
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath("estest", "nav_surface_sheet");

    private static final String SHEET_MESH = "estest:nav_surface_sheet";

    /**
     * A wall a block thick, three high and four long standing on its bottom, from z −1 to 3 when placed at z 1: short
     * enough that a pig's search, 256 nodes, finds the way round it.
     */
    private static final ResourceLocation WALL = ResourceLocation.fromNamespaceAndPath("estest", "nav_surface_wall");

    /** How far over the bottom of its cells a sheet is placed: a floor between the grid's heights. */
    private static final double SHEET_TOP = 0.7;

    /** How finely navigation keeps a cell's top: half of its step either way. */
    private static final double TOP_STEP = 1.0 / 128;

    /**
     * Two-sided meshes, as the collider generator makes every open one (doc 81), three high and six long across x from
     * z −3 to 3: a lone plane facing +x, and one facing −x.
     */
    private static final ResourceLocation PLANE_EAST =
            ResourceLocation.fromNamespaceAndPath("estest", "nav_plane_east");

    private static final ResourceLocation PLANE_WEST =
            ResourceLocation.fromNamespaceAndPath("estest", "nav_plane_west");

    /** A floor 0.8 thick and 5 × 5 across, two-sided, its top and underside only: open at the sides. */
    private static final ResourceLocation THICK_FLOOR =
            ResourceLocation.fromNamespaceAndPath("estest", "nav_thick_floor");

    /**
     * A wall 0.6 thick, three high, two-sided, open at its top and bottom: from z −3 to 3 with a doorway a block wide
     * in its middle, its jambs faced.
     */
    private static final ResourceLocation THICK_WALL =
            ResourceLocation.fromNamespaceAndPath("estest", "nav_thick_wall");

    private static final Map<String, CollisionMesh> MESHES = Map.of(
            SHEET_MESH,
            CollisionMesh.of(
                    new float[] {-3.5f, 0, -3.5f, 3.5f, 0, -3.5f, 3.5f, 0, 3.5f, -3.5f, 0, 3.5f},
                    new int[] {0, 2, 1, 0, 3, 2}),
            PLANE_EAST.toString(),
            new Faces().face(Direction.EAST, 0, 0, -3, 0, 3, 3).mesh(),
            PLANE_WEST.toString(),
            new Faces().face(Direction.WEST, 0, 0, -3, 0, 3, 3).mesh(),
            THICK_FLOOR.toString(),
            new Faces()
                    .face(Direction.UP, -2.5f, -0.4f, -2.5f, 2.5f, 0.4f, 2.5f)
                    .face(Direction.DOWN, -2.5f, -0.4f, -2.5f, 2.5f, 0.4f, 2.5f)
                    .mesh(),
            THICK_WALL.toString(),
            new Faces()
                    .sides(-0.3f, 0, -3, 0.3f, 3, -0.5f)
                    .sides(-0.3f, 0, 0.5f, 0.3f, 3, 3)
                    .mesh());

    static {
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.COLLISION_MESH, MESHES::get));
        Prefabs.register(FLOOR, () -> surface("floor", c -> box(c, 3.5f, 0.5f, 3.5f)));
        Prefabs.register(
                SHEET,
                () -> surface("sheet", c -> {
                    c.shape().kind = EsShape.Kind.MESH;
                    c.shape().mesh = AssetRef.of(SHEET_MESH);
                }));
        Prefabs.register(WALL, () -> surface("wall", c -> box(c, 0.5f, 1.5f, 2f)));
        for (ResourceLocation twoSided : List.of(PLANE_EAST, PLANE_WEST, THICK_FLOOR, THICK_WALL)) {
            Prefabs.register(
                    twoSided,
                    () -> surface(twoSided.getPath(), c -> {
                        c.shape().kind = EsShape.Kind.MESH;
                        c.shape().mesh = AssetRef.of(twoSided.toString());
                        c.shape().meshTwoSided = true;
                    }));
        }
    }

    /** Faces of boxes lined up with the axes, two triangles each, each facing out of its box. */
    private static final class Faces {
        private final List<float[]> corners = new ArrayList<>();

        /** The face on {@code side} of the box from ({@code x0}, {@code y0}, {@code z0}) to the other corner. */
        Faces face(Direction side, float x0, float y0, float z0, float x1, float y1, float z1) {
            float[][] quad =
                    switch (side) {
                        case WEST -> new float[][] {{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
                        case EAST -> new float[][] {{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}};
                        case NORTH -> new float[][] {{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}};
                        case SOUTH -> new float[][] {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
                        case UP -> new float[][] {{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
                        case DOWN -> new float[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}};
                    };
            corners.addAll(List.of(quad));
            return this;
        }

        /** The box's four upright faces, none over or under it. */
        Faces sides(float x0, float y0, float z0, float x1, float y1, float z1) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                face(side, x0, y0, z0, x1, y1, z1);
            }
            return this;
        }

        CollisionMesh mesh() {
            float[] points = new float[corners.size() * 3];
            int[] indices = new int[corners.size() / 4 * 6];
            for (int i = 0; i < corners.size(); i++) {
                System.arraycopy(corners.get(i), 0, points, i * 3, 3);
            }
            for (int quad = 0; quad < corners.size() / 4; quad++) {
                int a = quad * 4;
                System.arraycopy(new int[] {a, a + 1, a + 2, a, a + 2, a + 3}, 0, indices, quad * 6, 6);
            }
            return CollisionMesh.of(points, indices);
        }
    }

    private SurfaceNavigationGameTest() {}

    private static ESObject surface(String name, Consumer<ColliderComponent> shape) {
        ESObject root = new ESObject(name);
        ColliderComponent collider = new ColliderComponent();
        shape.accept(collider);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(true);
        root.addComponent(collider);
        return root;
    }

    private static void box(ColliderComponent collider, float hx, float hy, float hz) {
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(hx, hy, hz);
        collider.offset().set(0f, hy, 0f);
    }

    private record Placed(StudioEntity body, ColliderComponent collider) {}

    /**
     * Air and nothing else from x, z −10 to 13 and y 1 to 17, all a stroll from the floor reaches: a test's blocks and
     * entities stay when it ends, and GameTest lays one-block tests out a few blocks apart, so the ground and the
     * surfaces of the tests before would be places to go and things in the way here. Only this test runs in its batch.
     */
    private static void clearSpace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos from = helper.absolutePos(new BlockPos(-10, 1, -10));
        BlockPos to = helper.absolutePos(new BlockPos(13, 17, 13));
        for (BlockPos at : BlockPos.betweenClosed(from, to)) {
            if (!level.getBlockState(at).isAir()) {
                level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        for (Entity left :
                level.getEntities((Entity) null, AABB.encapsulatingFullBlocks(from, to), e -> !(e instanceof Player))) {
            left.discard();
        }
    }

    /** What this test put in the level, gone: a floor left would be ground and a roof to the tests after. */
    private static void clearUp(Entity... spawned) {
        for (Entity entity : spawned) {
            if (entity != null) {
                entity.discard();
            }
        }
    }

    private static Placed place(GameTestHelper helper, ResourceLocation prefab, double x, double y, double z) {
        ColliderComponent[] found = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                prefab,
                helper.absoluteVec(new Vec3(x, y, z)),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> found[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, prefab + "'s entity is in", body != null && found[0] != null);
        return new Placed(body, found[0]);
    }

    private static boolean collisions(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world");
            return false;
        }
        return true;
    }

    private static BlockPos corner(GameTestHelper helper) {
        return helper.absolutePos(BlockPos.ZERO);
    }

    /** A creature at ({@code x}, {@code y}, {@code z}) from the corner, minding nothing of its own. */
    private static <T extends PathfinderMob> T creature(
            GameTestHelper helper, EntityType<T> type, double x, double y, double z) {
        T mob = helper.spawn(type, new Vec3(x, y, z));
        mob.goalSelector.removeAllGoals(goal -> true);
        mob.getBrain().removeAllBehaviors();
        return mob;
    }

    private static String nodes(GameTestHelper helper, @Nullable Path path) {
        if (path == null) {
            return "no path";
        }
        BlockPos corner = corner(helper);
        StringBuilder out = new StringBuilder("reached " + path.canReach() + ":");
        for (int i = 0; i < path.getNodeCount(); i++) {
            Node node = path.getNode(i);
            out.append(' ')
                    .append(node.x - corner.getX())
                    .append(',')
                    .append(node.y - corner.getY())
                    .append(',')
                    .append(node.z - corner.getZ())
                    .append(' ')
                    .append(node.type);
        }
        return out.toString();
    }

    /**
     * {@code cell}'s path type asked afresh, of the copy of the level a search reads ({@code PathNavigationRegion}): not
     * through the types the level keeps, which a search's context always reads.
     */
    private static PathType asked(ServerLevel level, BlockPos cell) {
        return Fresh.typeOf(new PathNavigationRegion(level, cell.offset(-1, -1, -1), cell.offset(1, 1, 1)), cell);
    }

    /** Vanilla's own question, protected: a subclass may ask it. */
    private static final class Fresh extends WalkNodeEvaluator {
        static PathType typeOf(BlockGetter level, BlockPos cell) {
            return getPathTypeFromState(level, cell);
        }
    }

    /** {@code cell}'s path type as a search reads it: through the types the level keeps. */
    private static PathType kept(ServerLevel level, Mob mob, BlockPos cell) {
        return new PathfindingContext(level, mob).getPathTypeFromState(cell.getX(), cell.getY(), cell.getZ());
    }

    /** A path that reaches {@code target}, every node of it at {@code y} from the corner: over the floor. */
    private static void assertOverFloor(
            GameTestHelper helper, String what, @Nullable Path path, BlockPos target, int y) {
        boolean over = path != null
                && path.canReach()
                && path.getNodeCount() > 0
                && path.getEndNode().asBlockPos().equals(target);
        for (int i = 0; over && i < path.getNodeCount(); i++) {
            over = path.getNode(i).y == corner(helper).getY() + y;
        }
        assertTrue(helper, what + " goes over the floor to its target: " + nodes(helper, path), over);
    }

    /** {@code mob} where {@code path} ends, standing at {@code floor} from the corner: there, on the floor. */
    private static void assertArrived(GameTestHelper helper, Mob mob, @Nullable Path path, double floor) {
        if (path == null || path.getNodeCount() == 0) {
            // a failed step before this one has already failed the test; a wait reads what it left
            helper.fail("no path to walk");
            return;
        }
        Vec3 end = path.getEntityPosAtNode(mob, path.getNodeCount() - 1);
        double off = Math.hypot(mob.getX() - end.x, mob.getZ() - end.z);
        double height = mob.getY() - corner(helper).getY();
        assertTrue(
                helper,
                "walked to " + end + " over the floor, at " + mob.position() + " (" + height + " up)",
                off < 1.0 && Math.abs(height - floor) < 0.1 && mob.onGround());
    }

    /**
     * Random places to go {@code tries} times by {@code pick}: some on the floor, from {@code min} to {@code max} across
     * at {@code y}, none in it or under it, and none anywhere else but over a block.
     */
    private static void assertStrollsOverFloor(
            GameTestHelper helper, String what, Supplier<Vec3> pick, int tries, int y, int min, int max) {
        ServerLevel level = helper.getLevel();
        BlockPos corner = corner(helper);
        int over = 0;
        for (int i = 0; i < tries; i++) {
            Vec3 to = pick.get();
            if (to == null) {
                continue;
            }
            BlockPos picked = BlockPos.containing(to);
            BlockPos at = picked.subtract(corner);
            boolean across = at.getX() >= min && at.getX() <= max && at.getZ() >= min && at.getZ() <= max;
            BlockPos below = picked.below();
            assertTrue(
                    helper,
                    what + " picked " + at.toShortString() + ": over the floor at " + y + ", or over a block",
                    across
                            ? at.getY() == y
                            : !level.getBlockState(below)
                                    .getCollisionShape(level, below)
                                    .isEmpty());
            if (across) {
                over++;
            }
        }
        assertTrue(helper, what + " found somewhere on the floor in " + tries + " tries", over > 0);
    }

    // ---- vanilla's path finding ----

    /**
     * The case reported: a floor of a model over the ground, nothing between. Vanilla took the floor for air, its path
     * went to the ground under the target, and the pig turned on the spot at the first node, under its feet.
     */
    @GameTest(template = "empty", batch = BATCH + "over_ground", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void creatureWalksOnAFloorOverTheGround(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        Placed floor = place(helper, FLOOR, 2.5, 4, 2.5);
        BlockPos target = helper.absolutePos(new BlockPos(4, 5, 4));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 0.5, 5.05, 0.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands on the floor", pig[0].onGround()))
                .thenExecute(() -> {
                    PathNavigation navigation = pig[0].getNavigation();
                    assertTrue(
                            helper, "a place on the floor is somewhere to go", navigation.isStableDestination(target));
                    path[0] = navigation.createPath(target, 0);
                    assertOverFloor(helper, "the path", path[0], target, 5);
                    navigation.moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 5))
                .thenExecute(() -> clearUp(floor.body(), pig[0]))
                .thenSucceed();
    }

    /**
     * An imported scene's ground: a sheet of triangles high in the air, not on the grid. The floor is where the sheet
     * is, not the cell's top, and there is no ground to find under it.
     */
    @GameTest(template = "empty", batch = BATCH + "sheet", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void creatureWalksOnASheetInTheAir(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed sheet = place(helper, SHEET, 2.5, 8 + SHEET_TOP, 2.5);
        ServerLevel level = helper.getLevel();
        BlockPos target = helper.absolutePos(new BlockPos(4, 9, 4));
        BlockPos under = helper.absolutePos(new BlockPos(2, 8, 2));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(sheet.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 0.5, 8 + SHEET_TOP + 0.05, 0.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands on the sheet", pig[0].onGround()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "the sheet's cell is solid up to the sheet",
                            SHEET_TOP,
                            BuildableSurfaces.navTop(level, under.getX(), under.getY(), under.getZ()),
                            TOP_STEP);
                    assertEq(
                            helper,
                            "vanilla's floor over it is the sheet",
                            under.getY() + SHEET_TOP,
                            WalkNodeEvaluator.getFloorLevel(level, under.above()),
                            TOP_STEP);
                    assertTrue(
                            helper,
                            "the cell over the sheet is walked on",
                            WalkNodeEvaluator.getPathTypeStatic(pig[0], under.above()) == PathType.WALKABLE);
                    PathNavigation navigation = pig[0].getNavigation();
                    assertTrue(
                            helper, "a place on the sheet is somewhere to go", navigation.isStableDestination(target));
                    path[0] = navigation.createPath(target, 0);
                    assertOverFloor(helper, "the path", path[0], target, 9);
                    navigation.moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 8 + SHEET_TOP))
                .thenExecute(() -> clearUp(sheet.body(), pig[0]))
                .thenSucceed();
    }

    /**
     * A random stroll's places, both ways vanilla picks them — on the floor, and only there: the cells of the floor are
     * solid to it ({@code GoalUtils.isSolid}), a place over them stable.
     */
    @GameTest(template = "empty", batch = BATCH + "stroll", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void strollsPickPlacesOnTheFloor(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 2.5, 9.05, 2.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands on the floor", pig[0].onGround()))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "the floor's cell is solid to a stroll",
                            GoalUtils.isSolid(pig[0], helper.absolutePos(new BlockPos(2, 8, 2))));
                    assertStrollsOverFloor(
                            helper, "a land stroll", () -> LandRandomPos.getPos(pig[0], 10, 7), 300, 9, -1, 5);
                    assertStrollsOverFloor(
                            helper, "a stroll", () -> DefaultRandomPos.getPos(pig[0], 10, 7), 300, 9, -1, 5);
                })
                .thenExecute(() -> clearUp(floor.body(), pig[0]))
                .thenSucceed();
    }

    /** A turtle — its own navigation, an amphibious one — paths over the floor and strolls on it. */
    @GameTest(template = "empty", batch = BATCH + "turtle", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void turtleWalksOnAFloor(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        BlockPos target = helper.absolutePos(new BlockPos(3, 9, 3));
        Vec3 start = helper.absoluteVec(new Vec3(0.5, 9, 0.5));
        Turtle[] turtle = new Turtle[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> turtle[0] = creature(helper, EntityType.TURTLE, 0.5, 9.05, 0.5))
                .thenWaitUntil(() -> assertTrue(helper, "the turtle stands on the floor", turtle[0].onGround()))
                .thenExecute(() -> {
                    PathNavigation navigation = turtle[0].getNavigation();
                    assertTrue(
                            helper, "a place on the floor is somewhere to go", navigation.isStableDestination(target));
                    assertStrollsOverFloor(
                            helper, "a stroll", () -> DefaultRandomPos.getPos(turtle[0], 10, 7), 300, 9, -1, 5);
                    path[0] = navigation.createPath(target, 0);
                    assertOverFloor(helper, "the path", path[0], target, 9);
                    navigation.moveTo(path[0], 1.0);
                })
                // a turtle is slow on land: on its way along the floor is enough, as far as the path's middle
                .thenWaitUntil(() -> {
                    double gone = Math.hypot(turtle[0].getX() - start.x, turtle[0].getZ() - start.z);
                    double height = turtle[0].getY() - corner(helper).getY();
                    assertTrue(
                            helper,
                            "walked " + gone + " along the floor, " + height + " up",
                            gone > 1.5 && Math.abs(height - 9) < 0.1 && turtle[0].onGround());
                })
                .thenExecute(() -> clearUp(floor.body(), turtle[0]))
                .thenSucceed();
    }

    /** A warden — its own navigation — strolls as its brain would ({@code RandomStroll}) to a place on the floor. */
    @GameTest(template = "empty", batch = BATCH + "warden", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void wardenStrollsOnAFloor(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        Warden[] warden = new Warden[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> warden[0] = creature(helper, EntityType.WARDEN, 2.5, 9.05, 2.5))
                .thenWaitUntil(() -> assertTrue(helper, "the warden stands on the floor", warden[0].onGround()))
                .thenExecute(() -> {
                    Vec3 to = null;
                    // far enough to be a walk
                    for (int i = 0; i < 300 && (to == null || to.distanceToSqr(warden[0].position()) < 4); i++) {
                        to = LandRandomPos.getPos(warden[0], 10, 7);
                    }
                    assertTrue(helper, "somewhere on the floor to stroll to", to != null);
                    BlockPos target = BlockPos.containing(to);
                    assertTrue(
                            helper,
                            "over the floor: " + target.subtract(corner(helper)).toShortString(),
                            target.getY() == corner(helper).getY() + 9);
                    path[0] = warden[0].getNavigation().createPath(target, 0);
                    assertOverFloor(helper, "the path", path[0], target, 9);
                    warden[0].getNavigation().moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, warden[0], path[0], 9))
                .thenExecute(() -> clearUp(floor.body(), warden[0]))
                .thenSucceed();
    }

    /**
     * Not on the ground: a path begins where vanilla looks down from the creature for something to stand on
     * ({@code WalkNodeEvaluator.getStart}) — the floor under it, not the ground far below.
     */
    @GameTest(template = "empty", batch = BATCH + "airborne", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPathStartsOnTheFloorUnderACreatureInTheAir(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        BlockPos target = helper.absolutePos(new BlockPos(4, 9, 4));
        Turtle[] turtle = new Turtle[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> {
                    // amphibious: it may look for a path in the air, where a walker's navigation will not
                    turtle[0] = creature(helper, EntityType.TURTLE, 2.5, 11.5, 2.5);
                    turtle[0].setNoGravity(true);
                    Path path = turtle[0].getNavigation().createPath(target, 0);
                    assertOverFloor(helper, "the path from over the floor", path, target, 9);
                })
                .thenExecute(() -> clearUp(floor.body(), turtle[0]))
                .thenSucceed();
    }

    /** A wall of a model, on the ground: vanilla walks round it, not into it. */
    @GameTest(template = "empty", batch = BATCH + "wall", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void creatureWalksRoundAWall(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        Placed wall = place(helper, WALL, 2.5, 2, 1);
        ServerLevel level = helper.getLevel();
        BlockPos target = helper.absolutePos(new BlockPos(4, 2, 1));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(wall.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 0.5, 2, 1.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands", pig[0].onGround()))
                .thenExecute(() -> {
                    for (int y = 2; y <= 4; y++) {
                        BlockPos inside = helper.absolutePos(new BlockPos(2, y, 1));
                        assertTrue(
                                helper,
                                "the wall's cell at " + y + " is a block to vanilla",
                                asked(level, inside) == PathType.BLOCKED);
                    }
                    path[0] = pig[0].getNavigation().createPath(target, 0);
                    boolean round = path[0] != null
                            && path[0].canReach()
                            && path[0].getEndNode().asBlockPos().equals(target);
                    boolean through = false;
                    boolean past = false;
                    for (int i = 0; round && i < path[0].getNodeCount(); i++) {
                        BlockPos at = path[0].getNode(i).asBlockPos().subtract(corner(helper));
                        through |= at.getX() == 2 && at.getY() >= 2 && at.getY() <= 4 && at.getZ() <= 2;
                        past |= at.getZ() >= 3;
                    }
                    assertTrue(
                            helper,
                            "the path goes round the wall's end: " + nodes(helper, path[0]),
                            round && !through && past);
                    pig[0].getNavigation().moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 2))
                .thenExecute(() -> clearUp(wall.body(), pig[0]))
                .thenSucceed();
    }

    /**
     * The floor taken away: every answer is the ground's again at once — vanilla's path types a level keeps until a
     * block changes too, which would otherwise hold the floor's cells as blocks.
     */
    @GameTest(template = "empty", batch = BATCH + "removed", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aFloorTakenAwayIsNoGround(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        Placed floor = place(helper, FLOOR, 2.5, 4, 2.5);
        ServerLevel level = helper.getLevel();
        BlockPos cell = helper.absolutePos(new BlockPos(2, 4, 2));
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> {
                    pig[0] = creature(helper, EntityType.PIG, 7.5, 2, 6.5);
                    assertTrue(helper, "the floor's cell is a block", kept(level, pig[0], cell) == PathType.BLOCKED);
                    assertTrue(
                            helper,
                            "a place on the floor is somewhere to go",
                            pig[0].getNavigation().isStableDestination(cell.above()));
                    assertEq(
                            helper,
                            "vanilla's floor over it is the floor's top",
                            cell.getY() + 1,
                            WalkNodeEvaluator.getFloorLevel(level, cell.above()),
                            1.0E-6);
                    floor.body().discard();
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the floor's cell is no longer solid",
                        Double.isNaN(BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ()))))
                .thenExecute(() -> {
                    assertTrue(helper, "the level's path types forgot it", kept(level, pig[0], cell) == PathType.OPEN);
                    assertTrue(
                            helper,
                            "a place in the air is nowhere to go",
                            !pig[0].getNavigation().isStableDestination(cell.above()));
                    assertEq(
                            helper,
                            "vanilla's floor there is its own",
                            cell.getY(),
                            WalkNodeEvaluator.getFloorLevel(level, cell.above()),
                            1.0E-6);
                })
                .thenExecute(() -> clearUp(pig[0]))
                .thenSucceed();
    }

    /** Asking writes nothing down: only a face asked as a block's ({@code isFaceSturdy}) is recorded. */
    @GameTest(template = "empty", batch = BATCH + "records", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void navigationWritesNothingDown(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        ServerLevel level = helper.getLevel();
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 2.5, 9.05, 2.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands on the floor", pig[0].onGround()))
                .thenExecute(() -> {
                    int before = records(level);
                    BlockPos corner = corner(helper);
                    for (int y = 6; y <= 11; y++) {
                        for (int z = -3; z <= 7; z++) {
                            for (int x = -3; x <= 7; x++) {
                                BlockPos at = corner.offset(x, y, z);
                                BuildableSurfaces.navTop(level, at.getX(), at.getY(), at.getZ());
                                WalkNodeEvaluator.getPathTypeStatic(pig[0], at);
                            }
                        }
                    }
                    pig[0].getNavigation().createPath(corner.offset(4, 9, 4), 0);
                    for (int i = 0; i < 50; i++) {
                        LandRandomPos.getPos(pig[0], 10, 7);
                    }
                    assertTrue(
                            helper, "nothing recorded: " + before + " → " + records(level), records(level) == before);
                    BlockPos cell = corner.offset(2, 8, 2);
                    assertTrue(
                            helper,
                            "a face asked as a block's is held",
                            BuildableSurfaces.supports(
                                    level, cell, Direction.UP, SupportType.CENTER, Blocks.AIR.defaultBlockState()));
                    assertTrue(helper, "and recorded", records(level) == before + 1);
                })
                .thenExecute(() -> clearUp(floor.body(), pig[0]))
                .thenSucceed();
    }

    private static int records(ServerLevel level) {
        SurfaceSupports supports = BuildableSurfaces.supportsOf(level);
        return supports == null ? 0 : supports.size();
    }

    /** Off the level's thread, and with the server's switch off: no surface is ground, as before them. */
    @GameTest(template = "empty", batch = BATCH + "fallbacks", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void offThreadOrSwitchedOffIsVanilla(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        ServerLevel level = helper.getLevel();
        BlockPos cell = helper.absolutePos(new BlockPos(2, 8, 2));
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> {
                    pig[0] = creature(helper, EntityType.PIG, 2.5, 9.05, 2.5);
                    assertEq(
                            helper,
                            "on the level's thread, solid",
                            1.0,
                            BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ()),
                            1.0E-3);
                    double[] elsewhere = {0};
                    // nothing of the level's read there: its chunks are the server thread's, which waits here
                    Thread other = new Thread(() ->
                            elsewhere[0] = BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ()));
                    other.start();
                    try {
                        other.join();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    assertTrue(helper, "off it, vanilla's: " + elsewhere[0], Double.isNaN(elsewhere[0]));
                    assertTrue(
                            helper, "the floor's cell is a block, kept", kept(level, pig[0], cell) == PathType.BLOCKED);
                    buildableColliders().set(false);
                    assertTrue(
                            helper,
                            "switched off, not solid",
                            Double.isNaN(BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ())));
                    assertTrue(helper, "nor to vanilla asked afresh", asked(level, cell) == PathType.OPEN);
                    assertTrue(
                            helper,
                            "nor a place on it somewhere to go",
                            !pig[0].getNavigation().isStableDestination(cell.above()));
                })
                .thenExecuteAfter(2, () -> {
                    try {
                        assertTrue(
                                helper,
                                "switched off, the level's path types forgot it",
                                kept(level, pig[0], cell) == PathType.OPEN);
                    } finally {
                        buildableColliders().set(true);
                    }
                })
                .thenExecuteAfter(2, () -> {
                    assertEq(
                            helper,
                            "switched on again, solid",
                            1.0,
                            BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ()),
                            1.0E-3);
                    assertTrue(helper, "and to the level's path types", kept(level, pig[0], cell) == PathType.BLOCKED);
                })
                .thenExecute(() -> clearUp(floor.body(), pig[0]))
                .thenSucceed();
    }

    private static ModConfigSpec.BooleanValue buildableColliders() {
        return (ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("colliders.buildableColliders");
    }

    /** The switch back on whatever happened. */
    @AfterBatch(batch = BATCH + "fallbacks")
    public static void switchBackOn(ServerLevel level) {
        buildableColliders().set(true);
    }

    // ---- two-sided meshes ----

    /** {@code cell} from the corner: navigation's top there, NaN where it is not solid. */
    private static double topAt(GameTestHelper helper, int x, int y, int z) {
        BlockPos at = helper.absolutePos(new BlockPos(x, y, z));
        return BuildableSurfaces.navTop(helper.getLevel(), at.getX(), at.getY(), at.getZ());
    }

    /**
     * A corridor two wide between two lone planes facing into it, as an imported scene's walls are. Each plane is solid
     * on the side behind its front only: met from both sides, as Box3D's two-sided mesh is, both cells by each plane
     * were solid and the corridor shut.
     */
    @GameTest(template = "empty", batch = BATCH + "plane_walls", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aCorridorBetweenPlanesIsOpen(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        Placed west = place(helper, PLANE_EAST, 1, 2, 2);
        Placed east = place(helper, PLANE_WEST, 3, 2, 2);
        BlockPos target = helper.absolutePos(new BlockPos(2, 2, 4));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "surfaces",
                        BuildableSurfaces.isSurface(west.collider()) && BuildableSurfaces.isSurface(east.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 2, 2, -0.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands", pig[0].onGround()))
                .thenExecute(() -> {
                    for (int y = 2; y <= 4; y++) {
                        for (int z = 0; z <= 4; z++) {
                            assertTrue(
                                    helper,
                                    "in the corridor at 1, " + y + ", " + z,
                                    Double.isNaN(topAt(helper, 1, y, z)));
                            assertTrue(
                                    helper,
                                    "in the corridor at 2, " + y + ", " + z,
                                    Double.isNaN(topAt(helper, 2, y, z)));
                            assertEq(
                                    helper, "behind the west plane at " + y + ", " + z, 1.0, topAt(helper, 0, y, z), 0);
                            assertEq(
                                    helper, "behind the east plane at " + y + ", " + z, 1.0, topAt(helper, 3, y, z), 0);
                        }
                    }
                    path[0] = pig[0].getNavigation().createPath(target, 0);
                    boolean along = path[0] != null
                            && path[0].canReach()
                            && path[0].getEndNode().asBlockPos().equals(target);
                    for (int i = 0; along && i < path[0].getNodeCount(); i++) {
                        int x = path[0].getNode(i).x - corner(helper).getX();
                        along = x == 1 || x == 2;
                    }
                    assertTrue(helper, "the path goes along the corridor: " + nodes(helper, path[0]), along);
                    pig[0].getNavigation().moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 2))
                .thenExecute(() -> clearUp(west.body(), east.body(), pig[0]))
                .thenSucceed();
    }

    /**
     * A floor with a top and an underside and open sides, a room two high under it. A ray down from inside the floor
     * met its underside from behind and took it for a top: the cells under the floor were solid.
     */
    @GameTest(template = "empty", batch = BATCH + "thick_floor", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void theRoomUnderAThickOpenFloorIsOpen(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        // its underside 4.1, its top 4.9: from x 1 to 6, z 0.5 to 5.5
        Placed floor = place(helper, THICK_FLOOR, 3.5, 4.5, 3);
        ServerLevel level = helper.getLevel();
        BlockPos target = helper.absolutePos(new BlockPos(7, 2, 3));
        Villager[] villager = new Villager[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> villager[0] = creature(helper, EntityType.VILLAGER, 0.5, 2, 3.5))
                .thenWaitUntil(() -> assertTrue(helper, "the villager stands", villager[0].onGround()))
                .thenExecute(() -> {
                    for (int x = 1; x <= 5; x++) {
                        for (int z = 1; z <= 4; z++) {
                            BlockPos under = helper.absolutePos(new BlockPos(x, 3, z));
                            assertTrue(
                                    helper,
                                    "under the floor at " + x + ", 3, " + z,
                                    Double.isNaN(topAt(helper, x, 3, z)));
                            assertTrue(helper, "and at " + x + ", 2, " + z, Double.isNaN(topAt(helper, x, 2, z)));
                            assertTrue(helper, "not a block to vanilla", asked(level, under) != PathType.BLOCKED);
                            assertEq(
                                    helper,
                                    "the floor's top at " + x + ", " + z,
                                    0.9,
                                    topAt(helper, x, 4, z),
                                    TOP_STEP);
                        }
                    }
                    // two high: a villager, 1.95, needs both cells under the floor
                    Path path = villager[0].getNavigation().createPath(target, 0);
                    boolean under = path != null
                            && path.canReach()
                            && path.getEndNode().asBlockPos().equals(target);
                    boolean through = false;
                    for (int i = 0; under && i < path.getNodeCount(); i++) {
                        BlockPos at = path.getNode(i).asBlockPos().subtract(corner(helper));
                        under = at.getY() == 2;
                        through |= at.getX() >= 2 && at.getX() <= 5 && at.getZ() >= 1 && at.getZ() <= 4;
                    }
                    assertTrue(helper, "the path goes under the floor: " + nodes(helper, path), under && through);
                })
                .thenExecute(() -> clearUp(floor.body(), villager[0]))
                .thenSucceed();
    }

    /**
     * A wall with open top and bottom, a doorway through it a block wide, its jambs faced. A ray from inside the wall
     * met a jamb or a face from behind: the doorway was shut, and the cells either side of the wall solid.
     */
    @GameTest(template = "empty", batch = BATCH + "thick_wall", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aDoorwayInAThickOpenWallIsOpen(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ESGameTestHelpers.buildFloor(helper);
        // x 4.2 to 4.8 and y 2 to 5; z 0.5 to 3, the doorway 3 to 4, then 4 to 6.5
        Placed wall = place(helper, THICK_WALL, 4.5, 2, 3.5);
        BlockPos target = helper.absolutePos(new BlockPos(6, 2, 3));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(wall.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 2.5, 2, 3.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands", pig[0].onGround()))
                .thenExecute(() -> {
                    for (int y = 2; y <= 4; y++) {
                        assertTrue(helper, "the doorway at " + y, Double.isNaN(topAt(helper, 4, y, 3)));
                        for (int z : new int[] {1, 2, 4, 5}) {
                            assertEq(helper, "the wall at " + y + ", " + z, 1.0, topAt(helper, 4, y, z), 0);
                            assertTrue(helper, "west of it at " + y + ", " + z, Double.isNaN(topAt(helper, 3, y, z)));
                            assertTrue(helper, "east of it at " + y + ", " + z, Double.isNaN(topAt(helper, 5, y, z)));
                        }
                    }
                    path[0] = pig[0].getNavigation().createPath(target, 0);
                    boolean through = false;
                    for (int i = 0; path[0] != null && i < path[0].getNodeCount(); i++) {
                        through |= path[0].getNode(i)
                                .asBlockPos()
                                .subtract(corner(helper))
                                .equals(new BlockPos(4, 2, 3));
                    }
                    assertTrue(
                            helper,
                            "the path goes through the doorway: " + nodes(helper, path[0]),
                            through
                                    && path[0].canReach()
                                    && path[0].getEndNode().asBlockPos().equals(target));
                    pig[0].getNavigation().moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 2))
                .thenExecute(() -> clearUp(wall.body(), pig[0]))
                .thenSucceed();
    }

    // ---- where a face is, and what carries it ----

    /**
     * Faces on the half grid, at the middle of a cell, as a model built of slabs has: met by the cell under them, its
     * top a block and a half up. Rays started on the face or ended on it: a mesh's was met by neither cell, a box's by
     * the cell over it, the one a creature on it stands in.
     */
    @GameTest(template = "empty", batch = BATCH + "half_grid", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aFloorOnTheHalfGridIsGround(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        // 3.5 to 4.5
        Placed floor = place(helper, FLOOR, 2.5, 3.5, 2.5);
        Placed sheet = place(helper, SHEET, 2.5, 8.5, 2.5);
        BlockPos target = helper.absolutePos(new BlockPos(4, 4, 4));
        Pig[] pig = new Pig[1];
        Path[] path = new Path[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "surfaces",
                        BuildableSurfaces.isSurface(floor.collider()) && BuildableSurfaces.isSurface(sheet.collider())))
                .thenExecute(() -> pig[0] = creature(helper, EntityType.PIG, 0.5, 4.55, 0.5))
                .thenWaitUntil(() -> assertTrue(helper, "the pig stands on the floor", pig[0].onGround()))
                .thenExecute(() -> {
                    assertEq(helper, "the cell under the box's face is solid to it", 1.5, topAt(helper, 2, 3, 2), 0);
                    assertTrue(helper, "the cell over it is not", Double.isNaN(topAt(helper, 2, 4, 2)));
                    assertEq(helper, "the cell under the sheet is solid to it", 1.5, topAt(helper, 2, 7, 2), 0);
                    assertTrue(helper, "the cell over it is not", Double.isNaN(topAt(helper, 2, 8, 2)));
                    path[0] = pig[0].getNavigation().createPath(target, 0);
                    // its first node is where vanilla rounds the pig's height to, up from 4.5 as on a slab
                    // (WalkNodeEvaluator.getStart): the cell over, open
                    boolean over = path[0] != null
                            && path[0].canReach()
                            && path[0].getEndNode().asBlockPos().equals(target);
                    for (int i = 1; over && i < path[0].getNodeCount(); i++) {
                        over = path[0].getNode(i).y == corner(helper).getY() + 4;
                    }
                    assertTrue(helper, "the path goes over the floor: " + nodes(helper, path[0]), over);
                    pig[0].getNavigation().moveTo(path[0], 1.0);
                })
                .thenWaitUntil(() -> assertArrived(helper, pig[0], path[0], 4.5))
                .thenExecute(() -> clearUp(floor.body(), sheet.body(), pig[0]))
                .thenSucceed();
    }

    /**
     * A buildable floor on a body alive: still a surface to blocks, but no ground to navigation — round a creature
     * finding its own way, its own surfaces would be solid, and what is worked out is everyone's.
     */
    @GameTest(template = "empty", batch = BATCH + "carried", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSurfaceOnALivingBodyIsNoGround(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        ServerLevel level = helper.getLevel();
        ColliderComponent[] found = new ColliderComponent[1];
        StudioLivingEntity body = StudioEntities.spawnLiving(
                level,
                FLOOR,
                helper.absoluteVec(new Vec3(2.5, 8, 2.5)),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> found[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the living body is in", body != null && found[0] != null);
        body.setNoGravity(true);
        BlockPos cell = helper.absolutePos(new BlockPos(2, 8, 2));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(found[0])))
                .thenExecute(() -> {
                    assertTrue(helper, "no ground to navigation", Double.isNaN(topAt(helper, 2, 8, 2)));
                    assertTrue(helper, "nor to vanilla", asked(level, cell) == PathType.OPEN);
                })
                .thenExecute(() -> clearUp(body))
                .thenSucceed();
    }

    /**
     * A floor on the move, a block a tick: its own cells follow it at once; vanilla's path types where it was are let
     * go of once it has stopped, those elsewhere kept.
     */
    @GameTest(template = "empty", batch = BATCH + "moving", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aFloorOnTheMoveIsFollowed(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        // x and z −1 to 6, y 8 to 9
        Placed floor = place(helper, FLOOR, 2.5, 8, 2.5);
        ServerLevel level = helper.getLevel();
        BlockPos west = helper.absolutePos(new BlockPos(-1, 8, 2));
        BlockPos far = helper.absolutePos(new BlockPos(2, 8, 70));
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(floor.collider())))
                .thenExecute(() -> {
                    pig[0] = creature(helper, EntityType.PIG, 9, 3, 9);
                    pig[0].setNoGravity(true);
                })
                // still for longer than the 10 ticks a surface put somewhere else within counts as on the move
                .thenExecuteAfter(12, () -> {
                    assertTrue(helper, "its west edge is a block", kept(level, pig[0], west) == PathType.BLOCKED);
                    assertTrue(helper, "the cell far off is open", kept(level, pig[0], far) == PathType.OPEN);
                    moveBy(floor.body(), 2);
                })
                .thenWaitUntil(() -> {
                    assertTrue(helper, "it is not where it was", Double.isNaN(topAt(helper, -1, 8, 2)));
                    assertEq(helper, "it is where it went", 1.0, topAt(helper, 7, 8, 2), 0);
                    assertTrue(helper, "nor to vanilla", kept(level, pig[0], west) == PathType.OPEN);
                    assertTrue(helper, "what vanilla keeps elsewhere is kept", keeps(level, far));
                })
                .thenExecuteAfter(1, () -> moveBy(floor.body(), 1))
                .thenExecuteAfter(1, () -> {
                    // x 2 to 9: kept a block while it moves on
                    assertTrue(helper, "a cell it covers", kept(level, pig[0], passed(helper)) == PathType.BLOCKED);
                    moveBy(floor.body(), 1);
                })
                .thenExecuteAfter(1, () -> moveBy(floor.body(), 1))
                .thenExecuteAfter(1, () -> moveBy(floor.body(), 1))
                .thenExecuteAfter(1, () -> {
                    // x 5 to 12
                    assertEq(helper, "its own cells follow it", 1.0, topAt(helper, 11, 8, 2), 0);
                    assertTrue(helper, "and leave where it was", Double.isNaN(topAt(helper, 3, 8, 2)));
                })
                // told within NAV_SETTLE ticks of the last move
                .thenWaitUntil(() -> assertTrue(
                        helper, "vanilla let go of where it was", kept(level, pig[0], passed(helper)) == PathType.OPEN))
                .thenExecute(() -> clearUp(floor.body(), pig[0]))
                .thenSucceed();
    }

    /** A cell the floor on the move covers on its way, and not where it stops. */
    private static BlockPos passed(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(3, 8, 2));
    }

    private static void moveBy(Entity body, double x) {
        body.setPos(body.getX() + x, body.getY(), body.getZ());
    }

    /** Whether vanilla's path types a level keeps still hold one for {@code pos}. */
    private static boolean keeps(ServerLevel level, BlockPos pos) {
        PathTypeCacheAccessor cache = (PathTypeCacheAccessor) level.getPathTypeCache();
        int slot = (int) HashCommon.mix(pos.asLong()) & 4095;
        return cache.entitystudio$positions()[slot] == pos.asLong() && cache.entitystudio$pathTypes()[slot] != null;
    }

    // ---- ES navigation ----

    /**
     * ES navigation's ground over a sheet in the air, at the sheet's height; gone with it. Its sections are built again
     * when it goes, as when a block does.
     */
    @GameTest(template = "empty", batch = BATCH + "es_navigation", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void navigationBuildsGroundOnASheet(GameTestHelper helper) {
        if (!collisions(helper)) {
            return;
        }
        clearSpace(helper);
        Placed sheet = place(helper, SHEET, 2.5, 8 + SHEET_TOP, 2.5);
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        Vec3 from = helper.absoluteVec(new Vec3(0.5, 8 + SHEET_TOP, 0.5));
        Vec3 to = helper.absoluteVec(new Vec3(4.5, 8 + SHEET_TOP, 4.5));
        double height = from.y;
        long deadline = level.getGameTime() + 580;
        Vec3 centre = helper.absoluteVec(new Vec3(2.5, 9, 2.5));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(sheet.collider())))
                .thenExecute(() -> system.addInvoker(
                        NavInvoker.following(() -> centre, 24, 48, () -> level.getGameTime() < deadline)))
                .thenExecuteAfter(2, () -> {})
                .thenWaitUntil(() -> assertTrue(helper, "built", system.isSettled()))
                .thenExecute(() -> {
                    NavPathfinder.Result found = system.findPathSync(
                            NavPathQuery.of(NavAgent.HUMANOID, from.x, from.y, from.z, to.x, to.y, to.z));
                    assertTrue(
                            helper,
                            "a path over the sheet: " + found.status(),
                            found.status() == NavPathfinder.Status.SUCCESS);
                    NavPath path = found.path();
                    for (int i = 0; i < path.size(); i++) {
                        assertEq(helper, "point " + i + " on the sheet", height, path.y(i), 1.0 / 16);
                    }
                    NavLocation projected = system.projectPoint(
                            NavAgent.HUMANOID,
                            NavQueryFilter.defaults(),
                            helper.absoluteVec(new Vec3(2.3, 9.2, 2.7)),
                            1,
                            1);
                    assertTrue(helper, "a point over the sheet is put on it", projected != null);
                    assertEq(helper, "on the sheet", height, projected.y(), 1.0 / 16);
                    sheet.body().discard();
                })
                .thenWaitUntil(() -> {
                    BlockPos cell = helper.absolutePos(new BlockPos(2, 8, 2));
                    assertTrue(
                            helper,
                            "the sheet's cell no longer solid, and built again",
                            Double.isNaN(BuildableSurfaces.navTop(level, cell.getX(), cell.getY(), cell.getZ()))
                                    && system.isSettled());
                })
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "nowhere to stand where the sheet was",
                            system.projectPoint(
                                            NavAgent.HUMANOID,
                                            NavQueryFilter.defaults(),
                                            helper.absoluteVec(new Vec3(2.3, 9.2, 2.7)),
                                            1,
                                            1)
                                    == null);
                    NavPathfinder.Result none = system.findPathSync(
                            NavPathQuery.of(NavAgent.HUMANOID, from.x, from.y, from.z, to.x, to.y, to.z));
                    assertTrue(
                            helper,
                            "no path where it was: " + none.status(),
                            none.status() != NavPathfinder.Status.SUCCESS);
                })
                .thenSucceed();
    }
}
