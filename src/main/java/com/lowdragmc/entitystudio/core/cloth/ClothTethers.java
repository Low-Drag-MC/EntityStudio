package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The long range attachments of a cloth — UE's {@code FClothTetherData::GenerateTethers}
 * ({@code ClothTetherData.cpp}): every free particle tied to its nearest anchor in each island of anchors, at most four,
 * nearest first, with the length between them in the rest pose as the most the tie lets out.
 *
 * <p>Built once with the cloth. Stored slot-major — every particle's nearest tether, then every second-nearest — which is
 * the order UE runs them in.
 */
final class ClothTethers {

    /** UE's {@code MaxNumAttachments} */
    static final int MAX_ATTACHMENTS = 4;

    record Tethers(int[] start, int[] end, float[] length) {
        int count() {
            return start.length;
        }
    }

    private static final Tethers NONE = new Tethers(new int[0], new int[0], new float[0]);

    private ClothTethers() {}

    /**
     * @param anchor   the particles tethers hang from (UE's {@code IsKinematic}: max distance, or the tether-ends mask,
     *                 below its threshold); every other particle gets tethers
     * @param geodesic measure along the surface, never crossing an anchor (UE's default), instead of in a straight line
     */
    static Tethers build(float[] positions, int[] triangles, int count, boolean[] anchor, boolean geodesic) {
        int[][] neighbours = neighbours(triangles, count);
        int[] island = islands(neighbours, anchor, count);
        int islandCount = 0;
        for (int i = 0; i < count; i++) {
            islandCount = Math.max(islandCount, island[i] + 1);
        }
        if (islandCount == 0) {
            return NONE;
        }
        List<long[]>[] perNode = geodesic
                ? geodesic(positions, neighbours, anchor, island, islandCount, count)
                : euclidean(positions, anchor, island, islandCount, count);
        IntArrayList start = new IntArrayList(), end = new IntArrayList();
        it.unimi.dsi.fastutil.floats.FloatArrayList length = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        for (int slot = 0; slot < MAX_ATTACHMENTS; slot++) {
            for (int node = 0; node < count; node++) {
                List<long[]> ties = perNode[node];
                if (ties != null && slot < ties.size()) {
                    long[] tie = ties.get(slot);
                    start.add((int) tie[1]);
                    end.add(node);
                    length.add(Float.intBitsToFloat((int) tie[0]));
                }
            }
        }
        return new Tethers(start.toIntArray(), end.toIntArray(), length.toFloatArray());
    }

    /** Each particle's neighbours across a triangle edge, without repeats. */
    static int[][] neighbours(int[] triangles, int count) {
        IntArrayList[] lists = new IntArrayList[count];
        for (int i = 0; i < count; i++) {
            lists[i] = new IntArrayList(6);
        }
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int a = triangles[t + k], b = triangles[t + (k + 1) % 3];
                if (!lists[a].contains(b)) {
                    lists[a].add(b);
                }
                if (!lists[b].contains(a)) {
                    lists[b].add(a);
                }
            }
        }
        int[][] result = new int[count][];
        for (int i = 0; i < count; i++) {
            result[i] = lists[i].toIntArray();
        }
        return result;
    }

    /** Anchors joined across edges into islands, numbered by their lowest particle; -1 for a free particle. */
    private static int[] islands(int[][] neighbours, boolean[] anchor, int count) {
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < count; i++) {
            if (!anchor[i]) {
                continue;
            }
            for (int n : neighbours[i]) {
                if (anchor[n]) {
                    int ra = find(parent, i), rb = find(parent, n);
                    if (ra != rb) {
                        parent[Math.max(ra, rb)] = Math.min(ra, rb);
                    }
                }
            }
        }
        int[] island = new int[count];
        int[] numbering = new int[count];
        Arrays.fill(numbering, -1);
        int islands = 0;
        for (int i = 0; i < count; i++) {
            if (!anchor[i]) {
                island[i] = -1;
                continue;
            }
            int root = find(parent, i);
            if (numbering[root] < 0) {
                numbering[root] = islands++;
            }
            island[i] = numbering[root];
        }
        return island;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    /** A tie as {length bits, anchor}: comparing the pair compares the length, then the anchor, as UE's TPair sort. */
    private static long[] tie(float length, int anchor) {
        return new long[] {Float.floatToIntBits(length), anchor};
    }

    private static int compare(long[] x, long[] y) {
        int byLength = Float.compare(Float.intBitsToFloat((int) x[0]), Float.intBitsToFloat((int) y[0]));
        return byLength != 0 ? byLength : Long.compare(x[1], y[1]);
    }

    /** UE's {@code GenerateEuclideanTethers}: the straight-line nearest anchor of each island. */
    @SuppressWarnings("unchecked")
    private static List<long[]>[] euclidean(float[] p, boolean[] anchor, int[] island, int islands, int count) {
        List<long[]>[] result = new List[count];
        for (int node = 0; node < count; node++) {
            if (anchor[node]) {
                continue;
            }
            float[] best = new float[islands];
            int[] bestAnchor = new int[islands];
            Arrays.fill(best, Float.MAX_VALUE);
            for (int a = 0; a < count; a++) {
                if (!anchor[a]) {
                    continue;
                }
                float x = p[3 * a] - p[3 * node],
                        y = p[3 * a + 1] - p[3 * node + 1],
                        z = p[3 * a + 2] - p[3 * node + 2];
                float d = x * x + y * y + z * z;
                if (d < best[island[a]]) {
                    best[island[a]] = d;
                    bestAnchor[island[a]] = a;
                }
            }
            List<long[]> ties = new ArrayList<>(islands);
            for (int i = 0; i < islands; i++) {
                ties.add(tie((float) Math.sqrt(best[i]), bestAnchor[i]));
            }
            // UE sorts only when it has to drop some
            if (ties.size() > MAX_ATTACHMENTS) {
                ties.sort(ClothTethers::compare);
                ties = new ArrayList<>(ties.subList(0, MAX_ATTACHMENTS));
            }
            result[node] = ties;
        }
        return result;
    }

    /**
     * UE's {@code GenerateGeodesicTethers}: from every anchor on an island's edge (a seed: one with a free neighbour),
     * the shortest path over free particles only, and for each free particle the nearest seed of each island it can
     * reach.
     *
     * <p>A real Dijkstra. UE marks a particle visited when it first queues it and never queues it again, so a shorter way
     * found later updates the distance but not what was already reached from it; on a regular sheet the two agree.
     */
    @SuppressWarnings("unchecked")
    private static List<long[]>[] geodesic(
            float[] p, int[][] neighbours, boolean[] anchor, int[] island, int islands, int count) {
        IntArrayList seeds = new IntArrayList();
        for (int i = 0; i < count; i++) {
            if (!anchor[i]) {
                continue;
            }
            for (int n : neighbours[i]) {
                if (!anchor[n]) {
                    seeds.add(i);
                    break;
                }
            }
        }
        float[][] distances = new float[seeds.size()][];
        for (int s = 0; s < seeds.size(); s++) {
            distances[s] = dijkstra(p, neighbours, anchor, seeds.getInt(s), count);
        }
        List<long[]>[] result = new List[count];
        for (int node = 0; node < count; node++) {
            if (anchor[node]) {
                continue;
            }
            float[] best = new float[islands];
            int[] bestSeed = new int[islands];
            Arrays.fill(best, Float.MAX_VALUE);
            Arrays.fill(bestSeed, -1);
            for (int s = 0; s < seeds.size(); s++) {
                int seed = seeds.getInt(s);
                float d = distances[s][node];
                if (d < best[island[seed]]) {
                    best[island[seed]] = d;
                    bestSeed[island[seed]] = seed;
                }
            }
            List<long[]> ties = new ArrayList<>();
            for (int i = 0; i < islands; i++) {
                if (bestSeed[i] >= 0) {
                    ties.add(tie(best[i], bestSeed[i]));
                }
            }
            ties.sort(ClothTethers::compare);
            if (ties.size() > MAX_ATTACHMENTS) {
                ties = new ArrayList<>(ties.subList(0, MAX_ATTACHMENTS));
            }
            result[node] = ties;
        }
        return result;
    }

    /** Shortest distances from {@code seed} over free particles; unreachable ones stay at {@code Float.MAX_VALUE}. */
    private static float[] dijkstra(float[] p, int[][] neighbours, boolean[] anchor, int seed, int count) {
        float[] distance = new float[count];
        Arrays.fill(distance, Float.MAX_VALUE);
        distance[seed] = 0;
        boolean[] done = new boolean[count];
        // non-negative floats order like their bits, so one long carries distance and particle
        LongHeapPriorityQueue queue = new LongHeapPriorityQueue();
        queue.enqueue(seed);
        while (!queue.isEmpty()) {
            long entry = queue.dequeueLong();
            int node = (int) entry;
            if (done[node]) {
                continue;
            }
            done[node] = true;
            for (int n : neighbours[node]) {
                if (anchor[n]) {
                    continue; // never onto an anchor, the seed's own island included
                }
                float x = p[3 * n] - p[3 * node],
                        y = p[3 * n + 1] - p[3 * node + 1],
                        z = p[3 * n + 2] - p[3 * node + 2];
                float d = distance[node] + (float) Math.sqrt(x * x + y * y + z * z);
                if (d < distance[n]) {
                    distance[n] = d;
                    queue.enqueue(((long) Float.floatToIntBits(d) << 32) | n);
                }
            }
        }
        return distance;
    }
}
