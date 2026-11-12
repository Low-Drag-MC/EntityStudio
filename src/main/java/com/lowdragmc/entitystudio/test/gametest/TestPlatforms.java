package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.base.BaseSearch;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * <b>A kind of movement base the tests drive by hand</b>, as another mod's would be — platforms standing wherever a
 * test says, under the bodies it says, moving and turning when it says.
 *
 * <p>⚠️ Registered while worlds are running, which a real kind must not do (a registration shifts the positions of
 * the kinds sorted after it): its namespace sorts after every real one, so nothing already found changes number. And
 * on the server only — no multi-client scenario may stand on one.
 */
final class TestPlatforms implements MovementBaseKind {

    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("zz_estest", "platform");
    static final TestPlatforms KIND = MovementBaseKinds.register(new TestPlatforms());

    private static final AtomicLong KEYS = new AtomicLong();

    final Map<Entity, List<Platform>> under = new ConcurrentHashMap<>();
    final Map<Long, Platform> byKey = new ConcurrentHashMap<>();

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void find(BaseSearch search) {
        List<Platform> platforms = under.get(search.body());
        if (platforms != null) {
            for (Platform platform : platforms) {
                search.offer(this, platform.key, BaseRef.NO_PART, platform.gap);
            }
        }
    }

    @Nullable
    @Override
    public MovementBase resolve(Level level, long key, int part) {
        Platform platform = byKey.get(key);
        return platform == null || !platform.alive || part != BaseRef.NO_PART
                ? null
                : new Handle(platform, MovementBaseKinds.indexOf(this), platform.generation);
    }

    /** A platform with its middle at {@code (x, y, z)}, {@code gap} under {@code body}'s feet. */
    Platform standOn(Entity body, double x, double y, double z, double gap) {
        Platform platform = new Platform(KEYS.incrementAndGet(), x, y, z, gap);
        byKey.put(platform.key, platform);
        under.computeIfAbsent(body, b -> new CopyOnWriteArrayList<>()).add(platform);
        return platform;
    }

    /** Takes the platform out from under the body, leaving it where it is (another body may still resolve it). */
    void stepOff(Entity body, Platform platform) {
        List<Platform> platforms = under.get(body);
        if (platforms != null) {
            platforms.remove(platform);
        }
    }

    void forget(Entity body) {
        List<Platform> platforms = under.remove(body);
        if (platforms != null) {
            platforms.forEach(platform -> byKey.remove(platform.key));
        }
    }

    /**
     * A body standing on the floor, its mover settled. ⚠️ In the middle of the floor, at (3, 2, 2): GameTest lays tests
     * six blocks apart and a neighbour's blocks may stand at this test's x 0..2 — a body carried there was once stopped
     * by a wall that was not its test's.
     */
    static StudioEntity standingBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 2));
        MoverPrefabs.give(body);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertTrue(helper, "the body is standing", body.movement().isGrounded());
        return body;
    }

    static final class Platform {
        final long key;
        double x;
        double y;
        double z;
        final Quaterniond rotation = new Quaterniond();
        final double gap;
        boolean alive = true;
        /** What the platform says a point on it goes at, blocks per second — null for "cannot tell". */
        Vector3d velocity;
        /** Bumped to stand for the platform re-made under its key: the handles out there stop being valid. */
        int generation;

        Platform(long key, double x, double y, double z, double gap) {
            this.key = key;
            this.x = x;
            this.y = y;
            this.z = z;
            this.gap = gap;
        }
    }

    private record Handle(Platform platform, int kind, int generation) implements MovementBase {
        @Override
        public long key() {
            return platform.key;
        }

        @Override
        public int part() {
            return BaseRef.NO_PART;
        }

        @Override
        public boolean isValidBase() {
            return platform.alive && generation == platform.generation;
        }

        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            position.set(platform.x, platform.y, platform.z);
            rotation.set(platform.rotation);
        }

        @Override
        public boolean velocityAt(double x, double y, double z, Vector3d out) {
            if (platform.velocity == null) {
                return false;
            }
            out.set(platform.velocity);
            return true;
        }
    }
}
