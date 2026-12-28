package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * A ship the tests sail by hand, as another mod's would be: its blocks in a chunk of their own far from everything, and
 * where a test says.
 *
 * <p>The one {@link Ships.Source} while it is {@link #launch launched}, so a test runs from launch to {@link #close} in
 * one tick and no other meets it.
 */
final class TestShip implements Ship, Ships.Source, AutoCloseable {

    /** How high the deck's blocks are, where they are kept. */
    static final int DECK = 200;

    private final ServerLevel level;
    private final ChunkPos home;
    private ChunkPos known;
    private UUID id = UUID.randomUUID();
    private boolean there = true;
    private At now;
    private At last;

    private TestShip(ServerLevel level, ChunkPos home) {
        this.level = level;
        this.home = home;
        this.known = home;
    }

    /** A deck of stone nine blocks across, the middle of its top at {@code (x, y, z)} of the test. */
    static TestShip launch(GameTestHelper helper, double x, double y, double z) {
        ServerLevel level = helper.getLevel();
        BlockPos corner = helper.absolutePos(BlockPos.ZERO);
        TestShip ship = new TestShip(level, new ChunkPos((corner.getX() >> 4) + 700, (corner.getZ() >> 4) + 700));
        level.setChunkForced(ship.home.x, ship.home.z, true);
        level.getChunk(ship.home.x, ship.home.z);
        for (int bx = -4; bx <= 4; bx++) {
            for (int bz = -4; bz <= 4; bz++) {
                for (int by = 0; by <= 4; by++) {
                    ship.set(bx, by, bz, Blocks.AIR.defaultBlockState()); // another test's, kept here before
                }
                ship.set(bx, -1, bz, Blocks.STONE.defaultBlockState());
            }
        }
        Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
        ship.now = new At(at.x, at.y, at.z, new Quaterniond(), ship.middle());
        ship.last = ship.now;
        Ships.setSource(ship);
        return ship;
    }

    /** A block of it, counted from the one the middle of the deck's top is under: {@code (0, 0, 0)} stands on that. */
    void set(int x, int y, int z, BlockState state) {
        level.setBlock(place(x, y, z), state, 2);
    }

    BlockPos place(int x, int y, int z) {
        return new BlockPos(home.getMinBlockX() + 8 + x, DECK + y, home.getMinBlockZ() + 8 + z);
    }

    /** The point of its deck {@code (x, y, z)} from the middle of its top, as it is among its blocks. */
    Vec3 among(double x, double y, double z) {
        Vector3d middle = middle();
        return new Vec3(middle.x + x, middle.y + y, middle.z + z);
    }

    /** Where that is in the world. */
    Vec3 at(double x, double y, double z) {
        return Ships.toWorld(now, among(x, y, z));
    }

    /** Where on it {@code world} is, from the middle of its deck's top. */
    Vec3 on(Vec3 world) {
        Vector3d middle = middle();
        return Ships.toBlocks(now, world).subtract(middle.x, middle.y, middle.z);
    }

    private Vector3d middle() {
        return new Vector3d(home.getMinBlockX() + 8.5, DECK, home.getMinBlockZ() + 8.5);
    }

    /** A tick of it: moved so far, and turned so much more about its middle. */
    void sail(double dx, double dy, double dz, Quaterniond by) {
        last = now;
        now = new At(now.x + dx, now.y + dy, now.z + dz, new Quaterniond(by).mul(now.turn), now.about);
    }

    void sail(double dx, double dy, double dz) {
        sail(dx, dy, dz, new Quaterniond());
    }

    /** Broken up: its blocks are still where they were kept, and it is nowhere. */
    void sink() {
        there = false;
    }

    /** Taken away for a while: loaded again, it is the same one. */
    void raise() {
        there = true;
    }

    /** Another ship altogether, where this one is. */
    void rename() {
        id = UUID.randomUUID();
    }

    /** Known from now on by the chunk so many over from the one its blocks are in. */
    void knownBy(int dx, int dz) {
        known = new ChunkPos(home.x + dx, home.z + dz);
    }

    @Override
    public void close() {
        Ships.setSource(null);
        level.setChunkForced(home.x, home.z, false);
    }

    // ---- Ships.Source

    @Override
    public void near(Level level, AABB box, Consumer<Ship> out) {
        if (there && level == this.level && bounds().intersects(box)) {
            out.accept(this);
        }
    }

    @Nullable
    @Override
    public Ship holding(Level level, int chunkX, int chunkZ) {
        long chunk = ChunkPos.asLong(chunkX, chunkZ);
        return there && level == this.level && (chunk == home.toLong() || chunk == known.toLong()) ? this : null;
    }

    // ---- Ship

    @Override
    public long key() {
        return known.toLong();
    }

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public boolean isThere() {
        return there;
    }

    @Override
    public Pose pose() {
        return now;
    }

    @Override
    public Pose lastPose() {
        return last;
    }

    @Override
    public Pose drawnPose(float partialTick) {
        return now;
    }

    @Override
    public AABB bounds() {
        Vector3d middle = now.toWorld(middle().add(0, 1.5, 0));
        double[] reach = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            Vector3d along =
                    now.turn.transform(new Vector3d(axis == 0 ? 4.5 : 0, axis == 1 ? 2.5 : 0, axis == 2 ? 4.5 : 0));
            for (int k = 0; k < 3; k++) {
                reach[k] += Math.abs(along.get(k));
            }
        }
        return new AABB(
                middle.x - reach[0],
                middle.y - reach[1],
                middle.z - reach[2],
                middle.x + reach[0],
                middle.y + reach[1],
                middle.z + reach[2]);
    }

    private record At(double x, double y, double z, Quaterniond turn, Vector3d about) implements Pose {

        @Override
        public Vector3d toWorld(Vector3d among) {
            return turn.transform(among.sub(about)).add(x, y, z);
        }

        @Override
        public Vector3d toBlocks(Vector3d world) {
            return turn.transformInverse(world.sub(x, y, z)).add(about);
        }

        @Override
        public Quaterniond rotation(Quaterniond dest) {
            return dest.set(turn);
        }
    }
}
