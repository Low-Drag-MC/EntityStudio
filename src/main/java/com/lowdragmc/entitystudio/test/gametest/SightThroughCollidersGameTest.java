package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightTarget;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Sight past colliders (doc 83 §10): what blocks {@code es:visibility} hides a body from vanilla's line of sight and
 * from ES's own alike; what is looked at and what looks hide nothing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SightThroughCollidersGameTest {

    private static final String BATCH = "es_sight_colliders";

    /** Three blocks high and across, half a block thick, standing across x = 4. */
    private static final ResourceLocation WALL = ResourceLocation.fromNamespaceAndPath("estest", "sight_wall");

    static {
        Prefabs.register(WALL, () -> {
            ESObject root = new ESObject("wall");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.BOX;
            collider.shape().halfExtents.set(0.25f, 1.5f, 1.5f);
            collider.offset().set(0f, 1.5f, 0f);
            collider.setProfile(CollisionProfiles.BLOCK_ALL);
            root.addComponent(collider);
            return root;
        });
    }

    private SightThroughCollidersGameTest() {}

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aWallOfCollidersHidesWhatIsBehindIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 4));
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(7, 2, 4));
        assertTrue(helper, "seen with nothing between", zombie.hasLineOfSight(pig) && esSees(zombie, pig));
        ColliderComponent wall = wall(helper, new Vec3(4.0, 2.0, 4.5));
        Entity body = wall.host();
        Vec3 inside = helper.absoluteVec(new Vec3(4.0, 3.5, 4.5));
        helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "a zombie does not see through it", !zombie.hasLineOfSight(pig)))
                .thenExecute(() -> {
                    assertTrue(helper, "nor does ES's sight", !esSees(zombie, pig));
                    SightTarget.Context context = new SightTarget.Context(zombie.getEyePosition(), zombie, false);
                    assertTrue(
                            helper,
                            "nor perception's",
                            !SightSense.defaultCanBeSeenFrom(pig, context, 32).visible());
                    assertTrue(helper, "the wall itself is seen", zombie.hasLineOfSight(body));
                    assertTrue(
                            helper,
                            "from inside it nothing is seen",
                            !LineOfSight.clear(level, inside, pig.getEyePosition(), null, pig, null));
                    assertTrue(
                            helper,
                            "but by the wall itself",
                            LineOfSight.clear(level, inside, pig.getEyePosition(), body, pig, null));
                    wall.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "one that ignores sight hides nothing",
                        zombie.hasLineOfSight(pig) && esSees(zombie, pig)))
                .thenExecute(body::discard)
                .thenSucceed();
    }

    /**
     * The same wall standing by itself, with no body under it — what a targeting reticle or a client's ghost is: in the
     * world, met by a ray on sight's channel, and still in nobody's way.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aWallWithNoBodyHidesNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 4));
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(7, 2, 4));
        PrefabInstance standing =
                LocalPrefabs.spawn(level, WALL, helper.absoluteVec(new Vec3(4.0, 2.0, 4.5)), new Quaternionf(), null);
        assertTrue(helper, "the wall is in", standing != null);
        ColliderComponent wall = standing.root().getComponentInChildren(ColliderComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    HitResult met = Collision.trace(level, zombie.getEyePosition(), pig.getEyePosition())
                            .byChannel(CollisionChannels.VISIBILITY_ID)
                            .world(false)
                            .bodies(false)
                            .single();
                    assertTrue(helper, "a ray on sight's channel meets it", met != null && met.volume() == wall);
                })
                .thenExecute(() -> {
                    try {
                        assertTrue(helper, "a zombie sees past it", zombie.hasLineOfSight(pig));
                        assertTrue(helper, "and so does ES's sight", esSees(zombie, pig));
                    } finally {
                        LocalPrefabs.destroy(standing);
                    }
                })
                .thenSucceed();
    }

    /** {@link #WALL} on a body of its own, its middle at {@code at}; its collider. */
    static ColliderComponent wall(GameTestHelper helper, Vec3 at) {
        ColliderComponent[] wall = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                WALL,
                helper.absoluteVec(at),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> wall[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the wall is in", body != null && wall[0] != null);
        return wall[0];
    }

    private static boolean esSees(LivingEntity looker, Entity looked) {
        return LineOfSight.clear(
                looker.level(), looker.getEyePosition(), looked.getEyePosition(), looker, looked, null);
    }
}
