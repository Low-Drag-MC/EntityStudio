package com.lowdragmc.entitystudio.core.navigation;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A search that goes a while without getting to its goal narrowed to the corridor the region graph shows the way in
 * (doc 50 §5.12 G4c-2): long ways found within the budget where the search alone runs out going round elsewhere, how
 * much dearer they are than the cheapest, and a corridor whose way has a step the body cannot take searched for again
 * without one.
 */
class NavCorridorTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final NavAgent WALKER = NavAgent.HUMANOID;
    private static final NavQueryFilter UNLIMITED = NavQueryFilter.defaults().toBuilder().maxSearchNodes(1 << 22).build();

    /**
     * A maze of {@code rooms} × {@code rooms} rooms a block wide on a stone floor, walls three high: a randomized
     * depth-first walk, then {@code braid} of its dead ends knocked through to a neighbour — as the GameTests' mazes.
     * Room (i, j) is column (1 + 2i, 1 + 2j); a body stands at y = 1.
     */
    static NavTestWorld maze(int rooms, long seed, double braid) {
        int size = rooms * 2 + 1;
        boolean[] open = new boolean[size * size];
        SplittableRandom random = new SplittableRandom(seed);
        boolean[] visited = new boolean[rooms * rooms];
        ArrayDeque<Integer> stack = new ArrayDeque<>();
        stack.push(0);
        visited[0] = true;
        open[size + 1] = true;
        int[] next = new int[4];
        while (!stack.isEmpty()) {
            int room = stack.peek();
            int i = room / rooms;
            int j = room % rooms;
            int found = 0;
            for (int side = 0; side < 4; side++) {
                int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (ni >= 0 && nj >= 0 && ni < rooms && nj < rooms && !visited[ni * rooms + nj]) {
                    next[found++] = ni * rooms + nj;
                }
            }
            if (found == 0) {
                stack.pop();
                continue;
            }
            int to = next[random.nextInt(found)];
            visited[to] = true;
            join(open, size, room, to, rooms);
            stack.push(to);
        }
        for (int room = 0; room < rooms * rooms; room++) {
            int i = room / rooms;
            int j = room % rooms;
            List<Integer> closed = new ArrayList<>();
            int exits = 0;
            for (int side = 0; side < 4; side++) {
                int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (ni < 0 || nj < 0 || ni >= rooms || nj >= rooms) {
                    continue;
                }
                if (open[(1 + i + ni) * size + 1 + j + nj]) {
                    exits++;
                } else {
                    closed.add(ni * rooms + nj);
                }
            }
            if (exits == 1 && random.nextDouble() < braid && !closed.isEmpty()) {
                join(open, size, room, closed.get(random.nextInt(closed.size())), rooms);
            }
        }
        NavTestWorld world = new NavTestWorld();
        world.minSx = 0;
        world.minSz = 0;
        world.maxSx = (size - 1) >> 4;
        world.maxSz = (size - 1) >> 4;
        world.fill(0, 0, 0, size - 1, 0, size - 1, STONE);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                if (!open[x * size + z]) {
                    for (int y = 1; y <= 3; y++) {
                        world.blocks.put(pack(x, y, z), STONE);
                    }
                }
            }
        }
        world.built.clear();
        world.version++;
        return world;
    }

    private static void join(boolean[] open, int size, int room, int to, int rooms) {
        int i = room / rooms;
        int j = room % rooms;
        int ti = to / rooms;
        int tj = to % rooms;
        open[(1 + 2 * ti) * size + 1 + 2 * tj] = true;
        open[(1 + i + ti) * size + 1 + j + tj] = true;
    }

    /**
     * Hills over x, z 0..127 — heights from overlapping round bumps, steps of a block or two and now and then a cliff —
     * crossed by a dozen walls three high, each with a gap; {@code columns} every third column, to stand on top of.
     */
    static NavTestWorld hills(long seed, List<int[]> columns) {
        SplittableRandom random = new SplittableRandom(seed);
        int size = 128;
        int[][] height = new int[size][size];
        for (int[] row : height) {
            Arrays.fill(row, 8);
        }
        for (int i = 0; i < 120; i++) {
            int x0 = random.nextInt(size);
            int z0 = random.nextInt(size);
            int r = 3 + random.nextInt(14);
            int by = random.nextInt(5) - 2;
            for (int x = Math.max(0, x0 - r); x < Math.min(size, x0 + r); x++) {
                for (int z = Math.max(0, z0 - r); z < Math.min(size, z0 + r); z++) {
                    if ((x - x0) * (x - x0) + (z - z0) * (z - z0) <= r * r) {
                        height[x][z] = Math.max(2, Math.min(20, height[x][z] + by));
                    }
                }
            }
        }
        NavTestWorld world = new NavTestWorld();
        world.minSx = 0;
        world.minSz = 0;
        world.maxSx = 7;
        world.maxSz = 7;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                for (int y = 0; y <= height[x][z]; y++) {
                    world.blocks.put(pack(x, y, z), STONE);
                }
            }
        }
        for (int i = 0; i < 12; i++) {
            boolean alongX = random.nextBoolean();
            int at = 8 + random.nextInt(size - 16);
            int from = random.nextInt(size / 2);
            int length = 20 + random.nextInt(60);
            int gap = from + random.nextInt(length);
            for (int k = from; k < Math.min(size, from + length); k++) {
                if (Math.abs(k - gap) <= 1) {
                    continue;
                }
                int x = alongX ? k : at;
                int z = alongX ? at : k;
                for (int y = 1; y <= 3; y++) {
                    world.blocks.put(pack(x, height[x][z] + y, z), STONE);
                }
            }
        }
        world.built.clear();
        world.version++;
        for (int x = 0; x < size; x += 3) {
            for (int z = 0; z < size; z += 3) {
                columns.add(new int[]{x, z, topOf(world, x, z) + 1});
            }
        }
        return world;
    }

    private static int topOf(NavTestWorld world, int x, int z) {
        int top = 0;
        for (int y = 0; y < 32; y++) {
            if (world.info(x, y, z) != 0L) {
                top = y;
            }
        }
        return top;
    }

    /** {@code NavTestWorld}'s own packing, for filling its map directly. */
    private static long pack(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    /** Random rooms of a maze, a pair a query. */
    private static List<NavPathQuery> rooms(int rooms, long seed, int count) {
        SplittableRandom random = new SplittableRandom(seed);
        List<NavPathQuery> queries = new ArrayList<>();
        for (int q = 0; q < count; q++) {
            int[] from = {1 + 2 * random.nextInt(rooms), 1 + 2 * random.nextInt(rooms)};
            int[] to = {1 + 2 * random.nextInt(rooms), 1 + 2 * random.nextInt(rooms)};
            queries.add(NavPathQuery.of(WALKER, from[0] + 0.5, 1.0, from[1] + 0.5, to[0] + 0.5, 1.0, to[1] + 0.5));
        }
        return queries;
    }

    /**
     * What a set of queries came to with the region graph and without it: how many each got all the way to, with the
     * filter's own budget; how many the search alone got to and the one with the graph did not; how many the one with
     * the graph went through its corridor short of the goal and had again without one — the very way the search alone
     * finds, with as many nodes, after more than it asks the graph after; and how much dearer each whole way the one
     * with the graph found is than the cheapest there is (found with nodes enough) — mean and worst.
     */
    private record Compared(int found, int foundAlone, int lost, int again, double mean, double worst) {
    }

    /** The nodes a search expands before it narrows itself to a corridor: NavPathfinder's. */
    private static final int CORRIDOR_AFTER = 512;

    private static Compared compare(NavTestWorld world, List<NavPathQuery> queries) {
        NavPathfinder with = new NavPathfinder();
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        int found = 0;
        int foundAlone = 0;
        int lost = 0;
        int again = 0;
        int whole = 0;
        double sum = 0;
        double worst = 0;
        for (NavPathQuery query : queries) {
            NavPathfinder.Result graph = with.find(world, query);
            // ⚠️ one search for every query, as a worker's thread keeps one: what a corridor leaves set must not change
            // the next answer
            NavPathfinder.Result fresh = new NavPathfinder().find(world, query);
            assertTrue(graph.status() == fresh.status() && NavRegionsTest.samePoints(graph.path(), fresh.path())
                    && graph.path().explored() == fresh.path().explored(), "a search used before answers as a new one");
            NavPathfinder.Result searched = alone.find(world, query);
            boolean got = graph.status() == NavPathfinder.Status.SUCCESS;
            boolean gotAlone = searched.status() == NavPathfinder.Status.SUCCESS;
            found += got ? 1 : 0;
            foundAlone += gotAlone ? 1 : 0;
            lost += gotAlone && !got ? 1 : 0;
            again += got && gotAlone && searched.path().explored() > CORRIDOR_AFTER
                    && graph.path().explored() == searched.path().explored()
                    && NavRegionsTest.samePoints(graph.path(), searched.path()) ? 1 : 0;
            if (got) {
                NavPathfinder.Result cheapest = alone.find(world, query.withFilter(UNLIMITED));
                assertEquals(NavPathfinder.Status.SUCCESS, cheapest.status(), "a way found is a way there is");
                double ratio = graph.path().cost() / cheapest.path().cost();
                sum += ratio;
                worst = Math.max(worst, ratio);
                whole++;
            }
        }
        return new Compared(found, foundAlone, lost, again, sum / Math.max(1, whole), worst);
    }

    @Test
    void aLongWayThroughABraidedMazeIsFoundInTheCorridor() {
        // the GameTests' many-at-once bench's maze: 127 a side, three in ten dead ends knocked through. The search alone
        // spends its 4096 nodes in the dead ends between for nearly one query in three
        Compared got = compare(maze(63, 0xBE_0004L, 0.3), rooms(63, 7, 300));
        String what = got.toString();
        assertEquals(300, got.found(), what);
        assertEquals(0, got.again(), "the corridor's way walked: " + what);
        assertTrue(got.foundAlone() < 250, "the search alone runs out: " + what);
        // measured: 1.025 on average, 1.34 at worst — a region is not convex, as Detour's polygons are, and the way
        // across one is measured straight from portal to portal (doc 50 §5.12 G4c-2)
        assertTrue(got.mean() < 1.05 && got.worst() < 1.5, "near the cheapest: " + what);
    }

    @Test
    void aPerfectMazesOneWayIsFoundMoreOftenAndIsTheOnlyOne() {
        // no dead end knocked through: one way between any two rooms, so a way found is the cheapest. Some are longer
        // than the budget goes even within the corridor
        Compared got = compare(maze(63, 0xBE_0004L, 0.0), rooms(63, 7, 300));
        String what = got.toString();
        assertTrue(got.found() >= 280 && got.foundAlone() <= 200, "found more often: " + what);
        assertEquals(0, got.lost(), what);
        assertEquals(1.0, got.worst(), 1e-6, "the one way: " + what);
    }

    @Test
    void aWayOverHillsIsFoundMoreOftenAndNearlyAsCheap() {
        int found = 0;
        int foundAlone = 0;
        for (long seed : new long[]{1, 2, 3}) {
            List<int[]> columns = new ArrayList<>();
            NavTestWorld world = hills(seed, columns);
            SplittableRandom random = new SplittableRandom(seed * 31);
            List<NavPathQuery> queries = new ArrayList<>();
            while (queries.size() < 300) {
                int[] from = columns.get(random.nextInt(columns.size()));
                int[] to = columns.get(random.nextInt(columns.size()));
                if (Math.hypot(from[0] - to[0], from[1] - to[1]) >= 48) {
                    queries.add(NavPathQuery.of(WALKER, from[0] + 0.5, from[2], from[1] + 0.5, to[0] + 0.5, to[2],
                            to[1] + 0.5));
                }
            }
            Compared got = compare(world, queries);
            String what = "hills " + seed + ": " + got;
            assertTrue(got.found() >= got.foundAlone(), what);
            // measured 4, 0 and 1 — some of them the corridor holding all the search alone went through, which comes
            // to the same; a terrace's corner taken for a step across it, every way round the region graph showed in
            // the hills ended there (NavRegionMoves.sideRise), and the search had again some sixty times in 300
            assertTrue(got.again() <= 10, "the corridor's way walked: " + what);
            // measured: 1.006 on average, 1.17 at worst
            assertTrue(got.mean() < 1.02 && got.worst() < 1.3, "near the cheapest: " + what);
            found += got.found();
            foundAlone += got.foundAlone();
        }
        assertTrue(found >= foundAlone + 50, "found more often: " + found + " against " + foundAlone);
    }

    @Test
    void theWayThroughTheRegionsPaysWhatEnteringGroundCosts() {
        // a field 96 by 48 split by a wall three high along z = 21, open at x = 95 and at x = 20, that gap floored with
        // honey; the filter walks honey at plain ground's cost but has entering it cost 2000 ticks — Detour's area entering
        // cost (WITH_FIXED_AREA_ENTERING_COST). Through the gap is a few blocks; round the open end, some 150: the
        // cheaper way, which the search alone finds, and the way through the regions has to as well — weighed by
        // distance alone, the corridor would be the gap's, and the honey all the search had
        long honey = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.HONEY, 15, 0) | NavBlockInfo.COLLIDES, 0.4f);
        NavTestWorld world = new NavTestWorld();
        world.minSx = 0;
        world.maxSx = 5;
        world.minSz = 0;
        world.fill(0, 0, 0, 95, 0, 47, STONE).fill(0, 1, 21, 94, 3, 21, STONE).fill(20, 1, 21, 20, 3, 21, 0L)
                .set(20, 0, 21, honey);
        NavQueryFilter enteringHoney = NavQueryFilter.defaults().toBuilder().cost(NavAreas.STICKY_HONEY, 1f)
                .entering(NavAreas.STICKY_HONEY, 2000f).maxSearchNodes(16384).build();
        NavPathQuery query = NavPathQuery.of(WALKER, 16.5, 1.0, 16.5, 24.5, 1.0, 26.5).withFilter(enteringHoney);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        assertEquals(NavPathfinder.Status.SUCCESS, without.status());
        assertTrue(without.path().length() > 100, "round the open end: " + without.path().length());
        assertTrue(without.path().explored() > CORRIDOR_AFTER, "a while without getting there");
        NavPathfinder.Result with = new NavPathfinder().find(world, query);
        assertEquals(NavPathfinder.Status.SUCCESS, with.status());
        assertTrue(with.path().cost() <= without.path().cost() * 1.01f, "round the open end as well: "
                + with.path().cost() + " against " + without.path().cost());
    }

    @Test
    void aCorridorWhoseWayHasAStepTheBodyCannotTakeIsSearchedForAgainWithoutOne() {
        // a field 96 by 48 split by a wall three high and three thick along z = 20..22, open at x = 95, and a tunnel
        // through it at x = 20 under a ceiling 30 sixteenths over the floor — 24 in its middle. The tunnel's three cells
        // are one region (one band of headroom, NavRegionBuilder.band), into and out of which a body 28 high fits: the
        // way through the regions, and the corridor round it — the sections either side and the ones next to them —
        // has no other, the open end four sections off. The body is too tall for the middle: the corridor is gone
        // through whole, then the search is had again without one, round the wall's open end, as the search alone has it
        long ceiling30 = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 14) | NavBlockInfo.COLLIDES;
        long ceiling24 = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES;
        NavTestWorld world = new NavTestWorld();
        world.minSx = 0;
        world.maxSx = 5;
        world.minSz = 0;
        world.fill(0, 0, 0, 95, 0, 47, STONE).fill(0, 1, 20, 94, 3, 22, STONE).fill(20, 1, 20, 20, 1, 22, 0L)
                .set(20, 2, 20, ceiling30).set(20, 2, 21, ceiling24).set(20, 2, 22, ceiling30);
        NavSection tunnel = world.section(1, 0, 1);
        int middle = tunnel.regions().region(tunnel.find(4, 1, 5));
        assertEquals(middle, tunnel.regions().region(tunnel.find(4, 1, 4)), "the tunnel one region");
        assertEquals(middle, tunnel.regions().region(tunnel.find(4, 1, 6)), "the tunnel one region");
        assertEquals(24, NavCell.headroom(tunnel.cell(tunnel.find(4, 1, 5))));
        NavPathQuery query = NavPathQuery.of(WALKER.withSize(0.6f, 1.75f), 16.5, 1.0, 16.5, 24.5, 1.0, 28.5)
                .withFilter(NavQueryFilter.defaults().toBuilder().maxSearchNodes(16384).build());
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        assertEquals(NavPathfinder.Status.SUCCESS, without.status());
        assertTrue(without.path().explored() > 512, "a while without getting there: " + without.path().explored());
        NavPathfinder.Result with = new NavPathfinder().find(world, query);
        assertEquals(NavPathfinder.Status.SUCCESS, with.status());
        assertTrue(NavRegionsTest.samePoints(with.path(), without.path()), "round the wall's end, as the search alone");
        assertEquals(without.path().explored(), with.path().explored(), "searched for again, all of it");
    }
}
