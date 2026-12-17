package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.lang.reflect.Method;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * A model's roof to the weather (doc 83 §13): no rain under it, on what is under it or in a cauldron there, rain on
 * top of it; no lightning looking for what is under it; no sun burning the undead under it. A roof is what blocks
 * {@code es:visibility} on an entity, a car's body included. Each batch sets its own weather and time, and puts them
 * back.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WeatherRoofsGameTest {

    // a batch each: a batch's tests stand a few blocks apart, and a pig or a roof of one is in reach of another's
    private static final String RAIN = "es_weather_rain";
    private static final String CAULDRON = RAIN + "_cauldron";
    private static final String CAR = RAIN + "_car";
    private static final String LIGHTNING = RAIN + "_lightning";
    private static final String NO_ENTITY = RAIN + "_no_entity";
    private static final String SUN = "es_weather_sun";

    /** Four blocks square and half a block thick, its top three blocks over where it stands. */
    private static final ResourceLocation ROOF = ResourceLocation.fromNamespaceAndPath("estest", "weather_roof");

    /** The same roof as a car's body: a shape of a rigid body, of the physics actors' preset, hanging where it is put. */
    private static final ResourceLocation BODY_ROOF =
            ResourceLocation.fromNamespaceAndPath("estest", "weather_body_roof");

    /** Where the roof stands: over columns 2 to 5 both ways, its top at y 5. */
    private static final Vec3 OVER = new Vec3(4.0, 2.0, 4.0);

    static {
        Prefabs.register(ROOF, () -> roofObject(CollisionProfiles.BLOCK_ALL));
        Prefabs.register(BODY_ROOF, () -> {
            ESObject root = new ESObject("body");
            RigidBodyComponent rigid = new RigidBodyComponent();
            rigid.setEnableGravity(false);
            root.addComponent(rigid);
            root.addChild(roofObject(CollisionProfiles.PHYSICS_ACTOR));
            return root;
        });
    }

    private static ESObject roofObject(String profile) {
        ESObject root = new ESObject("roof");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(2f, 0.25f, 2f);
        collider.offset().set(0f, 2.75f, 0f);
        collider.setProfile(profile);
        root.addComponent(collider);
        return root;
    }

    private static long timeBefore;

    private WeatherRoofsGameTest() {}

    @BeforeBatch(batch = RAIN)
    public static void rain(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = RAIN)
    public static void stopTheRain(ServerLevel level) {
        clear(level);
    }

    @BeforeBatch(batch = CAULDRON)
    public static void rainOnCauldrons(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = CAULDRON)
    public static void stopTheRainOnCauldrons(ServerLevel level) {
        clear(level);
    }

    @BeforeBatch(batch = CAR)
    public static void rainOnACar(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = CAR)
    public static void stopTheRainOnACar(ServerLevel level) {
        clear(level);
    }

    @BeforeBatch(batch = LIGHTNING)
    public static void rainForLightning(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = LIGHTNING)
    public static void stopTheRainForLightning(ServerLevel level) {
        clear(level);
    }

    @BeforeBatch(batch = NO_ENTITY)
    public static void rainOnARoofAlone(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = NO_ENTITY)
    public static void stopTheRainOnARoofAlone(ServerLevel level) {
        clear(level);
    }

    private static void startRaining(ServerLevel level) {
        level.setWeatherParameters(0, 6000, true, false);
        level.setRainLevel(1f);
    }

    @BeforeBatch(batch = SUN)
    public static void noon(ServerLevel level) {
        clear(level);
        timeBefore = level.getDayTime();
        level.setDayTime(6000);
    }

    @AfterBatch(batch = SUN)
    public static void putTheTimeBack(ServerLevel level) {
        level.setDayTime(timeBefore);
    }

    private static void clear(ServerLevel level) {
        level.setWeatherParameters(6000, 0, false, false);
        level.setRainLevel(0f);
    }

    @GameTest(template = "empty", batch = RAIN, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aRoofKeepsTheRainOffWhatIsUnderIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos inIt = helper.absolutePos(new BlockPos(3, 4, 3));
        BlockPos onTop = helper.absolutePos(new BlockPos(3, 5, 3));
        BlockPos beside = helper.absolutePos(new BlockPos(7, 2, 3));
        assertTrue(helper, "it rains here at all", level.isRainingAt(under) && level.isRainingAt(beside));
        Pig sheltered = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
        Pig wet = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(7, 2, 3));
        ColliderComponent roof = roof(helper, ROOF);
        StudioEntity body = (StudioEntity) roof.host();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "no rain under the roof", !level.isRainingAt(under)))
                .thenExecute(() -> {
                    assertTrue(helper, "nor in it", !level.isRainingAt(inIt));
                    assertTrue(helper, "rain on top of it", level.isRainingAt(onTop));
                    assertTrue(helper, "and beside it", level.isRainingAt(beside));
                    assertTrue(
                            helper,
                            "the cell over it is its top's",
                            WeatherRoofs.above(level, under.getX(), under.getZ()) == onTop.getY());
                    assertTrue(helper, "the pig under it is dry", !sheltered.isInWaterOrRain());
                    assertTrue(helper, "the one beside it wet", wet.isInWaterOrRain());
                    roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "one that lets sight through keeps nothing off", level.isRainingAt(under)))
                .thenExecute(() -> roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.BLOCK))
                .thenWaitUntil(() -> assertTrue(helper, "a roof again", !level.isRainingAt(under)))
                .thenExecute(() -> body.setPos(body.getX(), body.getY() + 2.0, body.getZ()))
                .thenWaitUntil(() -> assertTrue(
                        helper, "moved up, it keeps the rain off what was on top", !level.isRainingAt(onTop)))
                .thenExecute(() -> {
                    assertTrue(helper, "and still off what is under it", !level.isRainingAt(under));
                    body.discard();
                })
                .thenWaitUntil(() -> assertTrue(helper, "gone, rain under where it was", level.isRainingAt(under)))
                .thenExecute(() -> assertTrue(helper, "and on what was on top", level.isRainingAt(onTop)))
                .thenSucceed();
    }

    /** Rain fills a cauldron now and then; one under the roof never, however long. */
    @GameTest(template = "empty", batch = CAULDRON, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofKeepsTheRainOutOfACauldron(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.CAULDRON);
        helper.setBlock(new BlockPos(7, 2, 3), Blocks.CAULDRON);
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos beside = helper.absolutePos(new BlockPos(7, 2, 3));
        ColliderComponent roof = roof(helper, ROOF);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the roof is over it", WeatherRoofs.covers(level, under)))
                .thenExecute(() -> {
                    // a twentieth a time: never a fill in 400 is less than one in a billion
                    for (int i = 0; i < 400; i++) {
                        level.tickPrecipitation(under);
                        level.tickPrecipitation(beside);
                    }
                    assertTrue(
                            helper,
                            "the one beside it filled",
                            level.getBlockState(beside).is(Blocks.WATER_CAULDRON));
                    assertTrue(
                            helper,
                            "the one under it did not",
                            level.getBlockState(under).is(Blocks.CAULDRON));
                    roof.host().discard();
                })
                .thenSucceed();
    }

    /** A car's body is a shape of a rigid body, of the crates' object type: a roof all the same. */
    @GameTest(template = "empty", batch = CAR, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCarsBodyKeepsTheRainOff(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos onTop = helper.absolutePos(new BlockPos(3, 5, 3));
        ColliderComponent roof = roof(helper, BODY_ROOF);
        helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "a rigid body's shape", RigidBodyComponent.holding(roof) != null))
                .thenWaitUntil(() -> assertTrue(helper, "no rain under it", !level.isRainingAt(under)))
                .thenExecute(() -> {
                    assertTrue(helper, "rain on top of it", level.isRainingAt(onTop));
                    roof.host().discard();
                })
                .thenWaitUntil(() -> assertTrue(helper, "gone, rain under where it was", level.isRainingAt(under)))
                .thenSucceed();
    }

    /**
     * Lightning looks for a rod at the top of its column and for a body out under the sky: neither is under a roof, as
     * under a block's. Found there, its strike would be called off — no rain falls on it.
     */
    @GameTest(template = "empty", batch = LIGHTNING, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void lightningLooksPastWhatIsUnderARoof(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        BlockPos underRod = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos besideRod = helper.absolutePos(new BlockPos(8, 2, 3));
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.LIGHTNING_ROD);
        ColliderComponent roof = roof(helper, ROOF);
        BlockPos roofTop = helper.absolutePos(new BlockPos(3, 5, 3));
        helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "the roof is over the rod", WeatherRoofs.covers(level, underRod)))
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "not the rod under the roof but the roof, " + struck, struck.equals(roofTop));
                    assertTrue(helper, "where rain falls", level.isRainingAt(struck));
                    helper.setBlock(new BlockPos(8, 2, 3), Blocks.LIGHTNING_ROD);
                })
                // a rod is known to the level's points of interest from the server's next task run on
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "the rod out in the open, " + struck, struck.equals(besideRod.above()));
                    helper.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
                    helper.setBlock(new BlockPos(8, 2, 3), Blocks.AIR);
                    helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "not the pig under the roof, " + struck, struck.equals(roofTop));
                    roof.host().discard();
                })
                .thenSucceed();
    }

    /** {@code ServerLevel.findLightningTargetAround}: where a strike near {@code pos} lands. */
    private static BlockPos strikeAround(ServerLevel level, BlockPos pos) {
        try {
            Method find = ServerLevel.class.getDeclaredMethod("findLightningTargetAround", BlockPos.class);
            find.setAccessible(true);
            return (BlockPos) find.invoke(level, pos);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A roof standing by itself, with no entity under it — a preview, a reticle: no roof. */
    @GameTest(template = "empty", batch = NO_ENTITY, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofWithNoEntityKeepsNothingOff(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        PrefabInstance standing = LocalPrefabs.spawn(level, ROOF, helper.absoluteVec(OVER), new Quaternionf(), null);
        assertTrue(helper, "the roof is in", standing != null);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    try {
                        assertTrue(helper, "rain under it", level.isRainingAt(under));
                        assertTrue(helper, "no roof counted", !WeatherRoofs.covers(level, under));
                    } finally {
                        LocalPrefabs.destroy(standing);
                    }
                })
                .thenSucceed();
    }

    /** In the sun at noon, a zombie beside the roof catches fire; one under it never does. */
    @GameTest(template = "empty", batch = SUN, timeoutTicks = 800)
    @PrefixGameTestTemplate(false)
    public static void theSunDoesNotBurnTheUndeadUnderARoof(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Zombie sheltered = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        Zombie exposed = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(7, 2, 6));
        ColliderComponent roof = roof(helper, ROOF);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the roof is over its eyes",
                        WeatherRoofs.covers(level, BlockPos.containing(sheltered.getEyePosition()))))
                // a twenty-fifth a tick in full sun: none in 600 is less than one in a billion
                .thenWaitUntil(() -> {
                    assertTrue(helper, "the one under the roof never burns", !sheltered.isOnFire());
                    assertTrue(helper, "the one beside it burns", exposed.isOnFire());
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    assertTrue(helper, "still not, a while on", !sheltered.isOnFire());
                    roof.host().discard();
                })
                .thenSucceed();
    }

    private static ColliderComponent roof(GameTestHelper helper, ResourceLocation prefab) {
        ColliderComponent[] roof = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                prefab,
                helper.absoluteVec(OVER),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> roof[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the roof is in", body != null && roof[0] != null);
        return roof[0];
    }
}
