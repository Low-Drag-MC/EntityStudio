package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * <b>What a search pays for each kind of ground and each kind of move</b> — Unreal's
 * {@code FNavigationQueryFilter} (doc 50 §4.5, §5.2). Immutable; {@link #toBuilder} to change one.
 *
 * <p>One slot per terrain {@link NavArea} and one per kind of move ({@link #JUMP} … {@link #DOOR}), each
 * with a cost multiplier and an entering cost, Unreal's {@code DefaultCost} and
 * {@code FixedAreaEnteringCost}. A negative multiplier excludes the slot: "this agent does not jump" is
 * {@code exclude(JUMP)}, the way Unreal says it — its pathfinding never reads {@code bCanJump} either.
 *
 * <p>The defaults are vanilla's path type malus: vanilla adds the malus to every node it enters, and a
 * node is a block, so an area with malus {@code m} costs {@code 1 + m} times the time to cross it.
 */
public final class NavQueryFilter {

    /** A jump onto something higher. */
    public static final int JUMP = NavArea.COUNT;
    /** A drop that is fallen rather than walked. */
    public static final int DROP = NavArea.COUNT + 1;
    /** A move up or down a ladder, or off its top. */
    public static final int CLIMB = NavArea.COUNT + 2;
    /** A move through deep water. */
    public static final int SWIM = NavArea.COUNT + 3;
    /** A move through a door or a gate. */
    public static final int DOOR = NavArea.COUNT + 4;
    public static final int SLOTS = NavArea.COUNT + 5;

    private static final NavQueryFilter DEFAULTS = createDefaults();

    private final float[] cost;
    private final float[] entering;
    private final int maxSearchNodes;
    private final float heuristicScale;

    private NavQueryFilter(float[] cost, float[] entering, int maxSearchNodes, float heuristicScale) {
        this.cost = cost;
        this.entering = entering;
        this.maxSearchNodes = maxSearchNodes;
        this.heuristicScale = heuristicScale;
    }

    public static NavQueryFilter defaults() {
        return DEFAULTS;
    }

    private static NavQueryFilter createDefaults() {
        float[] cost = new float[SLOTS];
        Arrays.fill(cost, 1f);
        // vanilla's malus, as 1 + malus
        cost[NavArea.WATER] = 9f;
        cost[NavArea.WATER_BORDER] = 9f;
        cost[NavArea.DANGER_FIRE] = 9f;
        cost[NavArea.DANGER_OTHER] = 9f;
        cost[NavArea.STICKY_HONEY] = 9f;
        cost[NavArea.DAMAGE_FIRE] = 17f;
        cost[NavArea.LAVA] = -1f;
        cost[NavArea.DAMAGE_OTHER] = -1f;
        cost[NavArea.POWDER_SNOW] = -1f;
        return new NavQueryFilter(cost, new float[SLOTS], 4096, 1f);
    }

    /** What crossing slot {@code slot} costs, as a multiple of the time; negative when it is excluded. */
    public float cost(int slot) {
        return cost[slot];
    }

    public boolean excludes(int slot) {
        return cost[slot] < 0f;
    }

    /** What stepping into slot {@code slot} from another costs once, in ticks. */
    public float entering(int slot) {
        return entering[slot];
    }

    /** At most this many nodes are expanded before the search settles for the closest it got. */
    public int maxSearchNodes() {
        return maxSearchNodes;
    }

    /** The estimate's weight: 1 is optimal, above it faster and up to that much longer. */
    public float heuristicScale() {
        return heuristicScale;
    }

    /** The cheapest a terrain area can be: what the estimate may assume every block costs. */
    float cheapestTerrain() {
        float cheapest = Float.MAX_VALUE;
        for (int i = 0; i < NavArea.COUNT; i++) {
            if (cost[i] >= 0f) {
                cheapest = Math.min(cheapest, cost[i]);
            }
        }
        return cheapest == Float.MAX_VALUE ? 1f : cheapest;
    }

    public Builder toBuilder() {
        return new Builder(cost.clone(), entering.clone(), maxSearchNodes, heuristicScale);
    }

    public static final class Builder {
        private final float[] cost;
        private final float[] entering;
        private int maxSearchNodes;
        private float heuristicScale;

        private Builder(float[] cost, float[] entering, int maxSearchNodes, float heuristicScale) {
            this.cost = cost;
            this.entering = entering;
            this.maxSearchNodes = maxSearchNodes;
            this.heuristicScale = heuristicScale;
        }

        public Builder cost(int slot, float multiplier) {
            cost[slot] = multiplier;
            return this;
        }

        public Builder exclude(int slot) {
            cost[slot] = -1f;
            return this;
        }

        public Builder entering(int slot, float ticks) {
            entering[slot] = Math.max(0f, ticks);
            return this;
        }

        public Builder maxSearchNodes(int nodes) {
            this.maxSearchNodes = Math.max(1, nodes);
            return this;
        }

        public Builder heuristicScale(float scale) {
            this.heuristicScale = Math.max(0f, scale);
            return this;
        }

        public NavQueryFilter build() {
            return new NavQueryFilter(cost.clone(), entering.clone(), maxSearchNodes, heuristicScale);
        }
    }
}
