package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>What a body can do, as navigation needs it</b> — Unreal's {@code FNavAgentProperties} plus the
 * movement abilities a voxel world needs spelt out (doc 50 §5.2).
 *
 * <p>Sizes are in sixteenths of a block, the unit cells are stored in, so every comparison the search
 * makes is between integers.
 *
 * @param footprint      the side of the square of columns the body stands over: 1 up to a block wide,
 *                       then rounded up. A node is the square's minimum corner; the body's centre is
 *                       {@code footprint / 2} blocks in from it
 * @param width16        how wide the body itself is — what a straight walk between two points has to fit
 *                       ({@link NavPathSmoother}); at most {@code footprint × 16}
 * @param height16       how tall it is
 * @param step16         the highest rise it walks up without jumping (Minecraft's step height) — and the
 *                       deepest it walks down without it counting as a fall
 * @param jump16         the highest rise it can jump onto; 0 when it cannot jump
 * @param drop16         the deepest drop it will take
 * @param swimExit16     the highest dry ground it climbs out onto, above the floor of the water it swims in — a
 *                       bank level with the water is 16 above it; its mover's climb out of water decides it
 * @param walkSpeed      blocks per second on level ground
 * @param swimSpeed      blocks per second at the surface of deep water
 * @param climbUpSpeed   blocks per second up a ladder
 * @param climbDownSpeed blocks per second down one
 * @param abilities      {@link #OPEN_DOORS} and the rest
 */
public record NavAgent(int footprint, int width16, int height16, int step16, int jump16, int drop16, int swimExit16,
                       float walkSpeed, float swimSpeed, float climbUpSpeed, float climbDownSpeed, int abilities) {

    /** Opens a door a hand can open — not an iron one. With {@link #PASS_DOORS}, as vanilla's {@code canOpenDoors}. */
    public static final int OPEN_DOORS = 1;
    /** Opens a fence gate. */
    public static final int OPEN_GATES = 1 << 1;
    /** Walks through a door that is open. Vanilla's {@code canPassDoors}, on by default there too. */
    public static final int PASS_DOORS = 1 << 2;
    /** Swims across deep water, at its surface. */
    public static final int SWIM = 1 << 3;
    /** Climbs ladders, vines and scaffolding. */
    public static final int CLIMB = 1 << 4;
    /** Walks along the bottom of water too deep to keep its head out. */
    public static final int WALK_UNDERWATER = 1 << 5;

    /**
     * What the default mover climbs out of water onto, in sixteenths above the floor of the water it swims in: a
     * bank level with the water, and a carpet or snow layer on it (doc 50 §4.10 ②; measured,
     * {@code MovementGameTest}).
     */
    public static final int SWIM_EXIT = 18;
    /** What a body with no climb out of water gets out onto: ground about level with where it swims. */
    public static final int NO_SWIM_EXIT = 2;

    /**
     * <b>The body every example character has</b>: 0.8 × 1.9, step 0.6, jump apex 1.32 (doc 50 R5, held to
     * 1.19 so a jump the search plans is one the mover lands), safe fall 3, walking 4.317 blocks a second,
     * swimming 2.2, climbing 2.4 up (a held climb's 4 less a tick of gravity) and 3 down; opens wooden doors,
     * swims, climbs — what {@code NavAgents.of} makes of the default character.
     */
    public static final NavAgent HUMANOID = of(0.8f, 1.9f, 0.6f, 1.32f - 2f / 16f, 3f, 4.317f, 2.2f, 2.4f, 3f,
            OPEN_DOORS | OPEN_GATES | PASS_DOORS | SWIM | CLIMB);

    /**
     * An agent from a body's numbers in blocks. Sizes round so the search never claims more than the body
     * does: its width and height up, what it can step, jump and drop down. It climbs out of water as the default
     * mover does ({@link #SWIM_EXIT}); {@link #withSwimExit} for one that does not.
     */
    public static NavAgent of(float width, float height, float stepHeight, float jumpHeight, float maxDrop,
                              float walkSpeed, float swimSpeed, float climbUpSpeed, float climbDownSpeed,
                              int abilities) {
        return new NavAgent(footprintOf(width), width16Of(width), height16Of(height),
                (int) Math.floor(stepHeight * 16f + 1.0E-3f),
                jumpHeight <= 0f ? 0 : (int) Math.floor(jumpHeight * 16f + 1.0E-3f),
                (int) Math.floor(maxDrop * 16f + 1.0E-3f), SWIM_EXIT,
                walkSpeed, swimSpeed, climbUpSpeed, climbDownSpeed, abilities);
    }

    private static int footprintOf(float width) {
        return width <= 1f ? 1 : (int) Math.ceil(width - 1.0E-4f);
    }

    private static int width16Of(float width) {
        return Math.max(1, (int) Math.ceil(width * 16f - 1.0E-3f));
    }

    private static int height16Of(float height) {
        return (int) Math.ceil(height * 16f - 1.0E-3f);
    }

    public boolean can(int ability) {
        return (abilities & ability) != 0;
    }

    /** The same agent with abilities changed. */
    public NavAgent withAbilities(int abilities) {
        return new NavAgent(footprint, width16, height16, step16, jump16, drop16, swimExit16, walkSpeed, swimSpeed,
                climbUpSpeed, climbDownSpeed, abilities);
    }

    /** The same agent, a different size, in blocks. */
    public NavAgent withSize(float width, float height) {
        return new NavAgent(footprintOf(width), width16Of(width), height16Of(height), step16, jump16, drop16,
                swimExit16, walkSpeed, swimSpeed, climbUpSpeed, climbDownSpeed, abilities);
    }

    /** The same agent with different reach: what it steps, jumps and drops, in sixteenths. */
    public NavAgent withReach(int step16, int jump16, int drop16) {
        return new NavAgent(footprint, width16, height16, step16, jump16, drop16, swimExit16, walkSpeed, swimSpeed,
                climbUpSpeed, climbDownSpeed, abilities);
    }

    /** The same agent climbing out of water onto ground up to {@code swimExit16} above where it swims. */
    public NavAgent withSwimExit(int swimExit16) {
        return new NavAgent(footprint, width16, height16, step16, jump16, drop16, swimExit16, walkSpeed, swimSpeed,
                climbUpSpeed, climbDownSpeed, abilities);
    }

    /** The same agent at different speeds, blocks per second. */
    public NavAgent withSpeeds(float walkSpeed, float swimSpeed, float climbUpSpeed, float climbDownSpeed) {
        return new NavAgent(footprint, width16, height16, step16, jump16, drop16, swimExit16, walkSpeed, swimSpeed,
                climbUpSpeed, climbDownSpeed, abilities);
    }
}
