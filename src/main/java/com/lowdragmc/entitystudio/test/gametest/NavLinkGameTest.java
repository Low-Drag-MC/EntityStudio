package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavBlockLinks;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavPointLink;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Navigation links in a level</b> (doc 60 §3.2): a {@code nav_link}'s simple link walked down a ledge too high to drop
 * from; its smart link taking a body through a wall — the body standing, its path following doing nothing, until the
 * link is done; the smart link switched off and back on, and gone with its body; a block that makes a link, put down and
 * taken away; a nav link saved and read back. A field of stone at y 1 over x, z 2..29 of the {@code nav_area} template.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavLinkGameTest {

    private static final String BATCH = "navigation_links";

    private NavLinkGameTest() {}

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
    }

    /** The field, and a wall across all of it at x 15, four high. */
    private static void walled(GameTestHelper helper) {
        fill(helper, 2, 1, 2, 29, 1, 29);
        fill(helper, 15, 2, 2, 15, 5, 29);
    }

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        return helper.absoluteVec(new Vec3(x, y, z));
    }

    /** Navigation built round the template's middle until the test's time is up. */
    private static NavigationSystem built(GameTestHelper helper, int ticks) {
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        Vec3 centre = at(helper, 16, 4, 16);
        long deadline = level.getGameTime() + ticks;
        system.addInvoker(NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline));
        return system;
    }

    /** A body at {@code x, y, z} whose root object has the nav link {@code made} sets up — the live copy back. */
    private static NavLinkComponent linkAt(
            GameTestHelper helper, int x, int y, int z, Consumer<NavLinkComponent> made) {
        StudioEntity marker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, y, z));
        MoverPrefabs.giveBody(marker, () -> {
            ESObject root = new ESObject("Link");
            NavLinkComponent template = new NavLinkComponent();
            made.accept(template);
            root.addComponent(template);
            return root;
        });
        // ⚠️ the body's own copy of the prefab's, not the one built above
        return ESEntityRuntime.find(marker, NavLinkComponent.class);
    }

    /**
     * Where {@code world} — a template position — is in {@code link}'s object's space: a body's prefab is turned with
     * it, and half a turn more ({@code PrefabInstance.MODEL_HALF_TURN}), so its axes are not the level's.
     */
    private static Vector3f relative(GameTestHelper helper, NavLinkComponent link, double x, double y, double z) {
        Vec3 origin = link.hostEntity().position();
        Matrix4f toLevel = link.owner().levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Vec3 world = at(helper, x, y, z);
        return toLevel.invert(new Matrix4f())
                .transformPosition(new Vector3f(
                        (float) (world.x - origin.x), (float) (world.y - origin.y), (float) (world.z - origin.z)));
    }

    private static String describe(@Nullable NavPath path) {
        if (path == null) {
            return "none";
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            s.append(i == 0 ? "" : " → ")
                    .append(NavPath.kindName(path.kind(i)))
                    .append(String.format(Locale.ROOT, " (%.1f, %.1f, %.1f)", path.x(i), path.y(i), path.z(i)));
        }
        return s.toString();
    }

    /** A nav link by the wall whose smart link goes from x 13.5 to 17.5 through it, at z 16.5 — and no simple link. */
    private static NavLinkComponent throughWall(GameTestHelper helper) {
        NavLinkComponent link = linkAt(helper, 14, 2, 16, made -> {
            made.pointLinks().clear();
            made.setSmartLinkIsRelevant(true);
        });
        link.setLinkData(
                relative(helper, link, 13.5, 2, 16.5),
                relative(helper, link, 17.5, 2, 16.5),
                NavLink.Direction.BOTH_WAYS);
        return link;
    }

    /** A body that follows paths, and how its moves end. */
    private static final class Walker {
        final StudioLivingEntity body;
        final AIControllerComponent ai;
        final PathFollowingComponent following;
        final List<PathFollowingResult> results = new ArrayList<>();

        @Nullable
        NavPath firstPath;

        Walker(GameTestHelper helper, int x, int y, int z) {
            body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, y, z));
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Walker");
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                root.addComponent(new NavMoverComponent());
                return root;
            });
            ai = ESEntityRuntime.find(body, AIControllerComponent.class);
            following = ESEntityRuntime.find(body, PathFollowingComponent.class);
            ai.addMoveCompletedListener((id, result) -> results.add(result));
            helper.onEachTick(() -> {
                if (firstPath == null && following.path() != null) {
                    firstPath = following.path();
                }
            });
        }

        void ready(GameTestHelper helper, NavigationSystem system) {
            helper.assertTrue(body.onGround(), "not standing yet");
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
        }
    }

    /**
     * ⭐ <b>A simple link down a ledge too high to drop from</b>: a platform five blocks over the field, and no other way
     * down. The body walks to the link's top, straight off the edge at its foot, falls, and goes on to its goal.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSimpleLinkIsWalkedDownALedgeNoBodyDropsFrom(GameTestHelper helper) {
        fill(helper, 2, 1, 2, 29, 1, 29);
        fill(helper, 2, 2, 2, 13, 6, 29);
        NavigationSystem system = built(helper, 580);
        NavLinkComponent link = linkAt(helper, 13, 7, 16, made -> {});
        NavPointLink down = link.pointLinks().getFirst();
        down.left.set(relative(helper, link, 13.5, 7, 16.5));
        down.right.set(relative(helper, link, 16.5, 2, 16.5));
        down.direction = NavLink.Direction.LEFT_TO_RIGHT;
        Walker walker = new Walker(helper, 5, 7, 16);
        Vec3 goal = at(helper, 24.5, 2, 16.5);
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper, system))
                .thenExecute(() -> {
                    NavPathfinder.Result found = system.findPathSync(NavPathQuery.of(
                            NavAgent.HUMANOID,
                            walker.body.getX(),
                            walker.body.getY(),
                            walker.body.getZ(),
                            goal.x,
                            goal.y,
                            goal.z));
                    helper.assertTrue(
                            found.status() == NavPathfinder.Status.SUCCESS
                                    && found.path().count(NavPath.LINK) == 1,
                            "down by the link: " + describe(found.path()));
                    walker.ai.moveToLocation(goal);
                })
                .thenWaitUntil(() -> helper.assertFalse(
                        walker.results.isEmpty(),
                        "on its way at " + walker.body.position() + ", path " + describe(walker.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.results.getFirst().isSuccess(),
                            "ended " + walker.results.getFirst() + " at " + walker.body.position());
                    helper.assertTrue(
                            walker.firstPath != null && walker.firstPath.count(NavPath.LINK) == 1,
                            "its path across the link: " + describe(walker.firstPath));
                })
                .thenSucceed();
    }

    /**
     * ⭐ <b>A smart link through a wall</b>: the body comes to it, Smart Link Reached says who and where to; for a second
     * it stands — its path following asking nothing, judging nothing — and the link has it; then it is put across and
     * the link resumes its path following, and it goes on to its goal.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void aSmartLinkTakesABodyThroughAWallAndHandsItBack(GameTestHelper helper) {
        walled(helper);
        NavigationSystem system = built(helper, 680);
        NavLinkComponent link = throughWall(helper);
        Walker walker = new Walker(helper, 5, 2, 16);
        Vec3 goal = at(helper, 25.5, 2, 16.5);
        List<NavLinkComponent.SmartLinkReached> reached = new ArrayList<>();
        int[] since = {-1};
        double[] stoodAt = new double[1];
        link.smartLinkReached().add(event -> {
            reached.add(event);
            since[0] = 0;
            stoodAt[0] = event.agent().getX();
        });
        helper.onEachTick(() -> {
            if (since[0] < 0 || reached.isEmpty()) {
                return;
            }
            since[0]++;
            if (since[0] < 20) {
                helper.assertTrue(link.hasMovingAgents(), "the link has the body");
                helper.assertTrue(walker.following.currentCustomLink() == link, "its path following knows it");
                helper.assertTrue(
                        Math.abs(walker.body.getX() - stoodAt[0]) < 0.3,
                        "it stands while the link has it: " + walker.body.position());
            } else if (since[0] == 20) {
                Vector3f to = reached.getFirst().destination();
                walker.body.teleportTo(to.x, to.y, to.z);
                link.resumePathFollowing(walker.body);
                helper.assertFalse(link.hasMovingAgents(), "done with it");
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper, system))
                .thenExecute(() -> walker.ai.moveToLocation(goal))
                .thenWaitUntil(() -> helper.assertFalse(
                        walker.results.isEmpty(),
                        "on its way at " + walker.body.position() + ", path " + describe(walker.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.results.getFirst().isSuccess(),
                            "ended " + walker.results.getFirst() + " at " + walker.body.position());
                    helper.assertTrue(
                            reached.size() == 1 && reached.getFirst().agent() == walker.body,
                            "told once, of the body: " + reached);
                    Vec3 end = at(helper, 17.5, 2, 16.5);
                    Vector3f to = reached.getFirst().destination();
                    helper.assertTrue(
                            Math.abs(to.x - end.x) < 0.6 && Math.abs(to.z - end.z) < 0.6,
                            "bound for the far end: " + to);
                    helper.assertTrue(since[0] >= 20, "and it had the body a second");
                })
                .thenSucceed();
    }

    /**
     * <b>A smart link switched off, on, and gone</b>: off, of its disabled area — nobody's — and no way through the wall;
     * on, the way again; its body discarded, gone with it.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSmartLinkSwitchedOffIsNoWayAndGoesWithItsBody(GameTestHelper helper) {
        walled(helper);
        NavigationSystem system = built(helper, 580);
        NavLinkComponent link = throughWall(helper);
        Vec3 west = at(helper, 6.5, 2, 16.5);
        Vec3 east = at(helper, 25.5, 2, 16.5);
        NavPathQuery across = NavPathQuery.of(NavAgent.HUMANOID, west.x, west.y, west.z, east.x, east.y, east.z);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.SUCCESS,
                        "through the link"))
                .thenExecute(() -> {
                    helper.assertTrue(link.isSmartLinkEnabled(), "on to begin with");
                    link.setSmartLinkEnabled(false);
                    helper.assertFalse(link.isSmartLinkEnabled(), "off now");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.PARTIAL,
                        "switched off: no way through"))
                .thenExecute(() -> link.setSmartLinkEnabled(true))
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.SUCCESS,
                        "on again"))
                .thenExecute(() -> link.hostEntity().discard())
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.PARTIAL,
                        "gone with its body"))
                .thenSucceed();
    }

    private static final String LODESTONE_LINK = "entitystudio:gametest_lodestone";

    /**
     * <b>A block that makes a link</b>: a lodestone in the floor makes one four blocks on, through the wall, as an add-on's
     * teleporter might — put down, the way is there; taken away, gone. Registered by the test, for the rest of the run.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBlockThatMakesALinkHasItWhileItIsThere(GameTestHelper helper) {
        NavBlockLinks.register(LODESTONE_LINK, new com.lowdragmc.entitystudio.runtime.navigation.NavBlockLink() {
            @Override
            public boolean matches(net.minecraft.world.level.block.state.BlockState state) {
                return state.is(Blocks.LODESTONE);
            }

            @Override
            public void links(
                    ServerLevel level,
                    BlockPos pos,
                    net.minecraft.world.level.block.state.BlockState state,
                    Consumer<NavLink> out) {
                out.accept(NavLink.between(
                                pos.getX() + 0.5,
                                pos.getY() + 1,
                                pos.getZ() + 0.5,
                                pos.getX() + 4.5,
                                pos.getY() + 1,
                                pos.getZ() + 0.5)
                        .build());
            }
        });
        walled(helper);
        NavigationSystem system = built(helper, 580);
        Vec3 west = at(helper, 6.5, 2, 16.5);
        Vec3 east = at(helper, 25.5, 2, 16.5);
        NavPathQuery across = NavPathQuery.of(NavAgent.HUMANOID, west.x, west.y, west.z, east.x, east.y, east.z);
        BlockPos stone = new BlockPos(13, 1, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.PARTIAL,
                        "no way yet"))
                .thenExecute(() -> helper.setBlock(stone, Blocks.LODESTONE))
                .thenWaitUntil(() -> {
                    NavPathfinder.Result found = system.findPathSync(across);
                    helper.assertTrue(
                            system.isSettled()
                                    && found.status() == NavPathfinder.Status.SUCCESS
                                    && found.path().count(NavPath.LINK) == 1,
                            "through the lodestone's link: " + describe(found.path()));
                })
                .thenExecute(() -> helper.setBlock(stone, Blocks.STONE))
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && system.findPathSync(across).status() == NavPathfinder.Status.PARTIAL,
                        "gone with it"))
                .thenSucceed();
    }

    /** <b>A nav link saved and read back</b>: its simple links' fields, its smart link's. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNavLinkIsSavedWithItsLinks(GameTestHelper helper) {
        NavLinkComponent link = new NavLinkComponent();
        helper.assertTrue(link.pointLinks().size() == 1, "one simple link to begin with, as Unreal's proxy");
        NavPointLink first = link.pointLinks().getFirst();
        first.right.set(4f, -2f, 1f);
        first.direction = NavLink.Direction.RIGHT_TO_LEFT;
        first.areaClass = NavAreaName.of(NavAreas.JUMP);
        first.maxFallDownLength = 3f;
        NavPointLink second = new NavPointLink();
        second.description = "second";
        link.pointLinks().add(second);
        link.setSmartLinkIsRelevant(true);
        link.setSmartLinkEnabled(false);
        CompoundTag saved = link.serialize();
        NavLinkComponent loaded = new NavLinkComponent();
        loaded.deserialize(saved);
        helper.assertTrue(
                loaded.pointLinks().size() == 2,
                "both simple links: " + loaded.pointLinks().size());
        NavPointLink back = loaded.pointLinks().getFirst();
        helper.assertTrue(
                back.right.equals(new Vector3f(4f, -2f, 1f))
                        && back.direction == NavLink.Direction.RIGHT_TO_LEFT
                        && NavAreas.JUMP.id().equals(back.areaClass.id())
                        && back.maxFallDownLength == 3f,
                "the first's fields");
        helper.assertTrue("second".equals(loaded.pointLinks().get(1).description), "the second's");
        helper.assertFalse(loaded.isSmartLinkEnabled(), "the smart link off");
        helper.succeed();
    }
}
