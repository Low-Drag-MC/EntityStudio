package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.RoofSplashes;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A model's roof to the weather (doc 83 §13): no rain under it, on what is under it or in a cauldron there, rain on
 * top of it; no snow settling or water freezing under it; no lightning looking for what is under it; no sun burning the
 * undead under it. A roof is what blocks {@code es:visibility} on an entity, a car's body included. A level's roofs go
 * with it. A batch that needs rain, snow or noon sets it, and clears it after.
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
    private static final String TOO_WIDE_BATCH = "es_weather_roofs_too_wide";
    private static final String SNOW = "es_weather_snow";
    private static final String SANDBOX = "es_weather_roofs_sandbox";

    /**
     * A sandbox closes once its chunk system is idle, and that work is on worker threads, by the clock — while a
     * GameTest server does not sleep between ticks.
     */
    private static final int CLOSE_TICKS = 20_000;

    private static Entity tooWide;

    /** The biome and blocks the snow's test changed, put back; null once done. */
    private static Runnable thaw;

    private static final List<SandboxLevel> opened = new ArrayList<>();
    private static ServerPlayer sandboxOwner;

    /** Four blocks square and half a block thick, its top three blocks over where it stands. */
    private static final ResourceLocation ROOF = ResourceLocation.fromNamespaceAndPath("estest", "weather_roof");

    /** The same roof as a car's body: a shape of a rigid body, of the physics actors' preset, hanging where it is put. */
    private static final ResourceLocation BODY_ROOF =
            ResourceLocation.fromNamespaceAndPath("estest", "weather_body_roof");

    /** The roof, and a block-wide one in the same entity over its column 3, 3 with its top at y 8. */
    private static final ResourceLocation TWO_ROOFS =
            ResourceLocation.fromNamespaceAndPath("estest", "weather_two_roofs");

    /** Three block-wide roofs at {@link #MIDDLE}, over columns 2, 4 and 6 of row 4, tops at y 4.6, 4.4 and 5.0005. */
    private static final ResourceLocation OFF_GRID =
            ResourceLocation.fromNamespaceAndPath("estest", "weather_off_grid");

    /** A block wide and eight long along z, half a block thick, its top three blocks over where it stands. */
    private static final ResourceLocation LONG = ResourceLocation.fromNamespaceAndPath("estest", "weather_long_roof");

    /** Twenty-one blocks square, its top three blocks over where it stands: over two or three chunks each way. */
    private static final ResourceLocation ACROSS = ResourceLocation.fromNamespaceAndPath("estest", "weather_across");

    /** Thirteen hundred blocks square, sixty over where it stands: a size typed wrong. */
    private static final ResourceLocation TOO_WIDE =
            ResourceLocation.fromNamespaceAndPath("estest", "weather_too_wide");

    /** Where the roof stands: over columns 2 to 5 both ways, its top at y 5. */
    private static final Vec3 OVER = new Vec3(4.0, 2.0, 4.0);

    /** The middle of column 4, 4. */
    private static final Vec3 MIDDLE = new Vec3(4.5, 2.0, 4.5);

    static {
        Prefabs.register(ROOF, () -> box("roof", CollisionProfiles.BLOCK_ALL, 2f, 0.25f, 2f, 0f, 2.75f, 0f));
        Prefabs.register(BODY_ROOF, () -> {
            ESObject root = new ESObject("body");
            RigidBodyComponent rigid = new RigidBodyComponent();
            rigid.setEnableGravity(false);
            root.addComponent(rigid);
            root.addChild(box("roof", CollisionProfiles.PHYSICS_ACTOR, 2f, 0.25f, 2f, 0f, 2.75f, 0f));
            return root;
        });
        Prefabs.register(TWO_ROOFS, () -> {
            ESObject root = new ESObject("roofs");
            root.addChild(box("wide", CollisionProfiles.BLOCK_ALL, 2f, 0.25f, 2f, 0f, 2.75f, 0f));
            root.addChild(box("high", CollisionProfiles.BLOCK_ALL, 0.5f, 0.25f, 0.5f, -0.5f, 5.75f, -0.5f));
            return root;
        });
        Prefabs.register(OFF_GRID, () -> {
            ESObject root = new ESObject("roofs");
            root.addChild(box("4.6", CollisionProfiles.BLOCK_ALL, 0.5f, 0.1f, 0.5f, -2f, 2.5f, 0f));
            root.addChild(box("4.4", CollisionProfiles.BLOCK_ALL, 0.5f, 0.1f, 0.5f, 0f, 2.3f, 0f));
            root.addChild(box("5.0005", CollisionProfiles.BLOCK_ALL, 0.5f, 0.1f, 0.5f, 2f, 2.9005f, 0f));
            return root;
        });
        Prefabs.register(LONG, () -> box("long", CollisionProfiles.BLOCK_ALL, 0.5f, 0.25f, 4f, 0f, 2.75f, 0f));
        Prefabs.register(ACROSS, () -> box("across", CollisionProfiles.BLOCK_ALL, 10.5f, 0.25f, 10.5f, 0f, 2.75f, 0f));
        Prefabs.register(TOO_WIDE, () -> box("too_wide", CollisionProfiles.BLOCK_ALL, 650f, 0.25f, 650f, 0f, 60f, 0f));
    }

    private static ESObject box(String name, String profile, float hx, float hy, float hz, float x, float y, float z) {
        ESObject object = new ESObject(name);
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(hx, hy, hz);
        collider.offset().set(x, y, z);
        collider.setProfile(profile);
        object.addComponent(collider);
        return object;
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

    // over the next batches' tests too if a failure left it
    @AfterBatch(batch = TOO_WIDE_BATCH)
    public static void takeTheTooWideAway(ServerLevel level) {
        if (tooWide != null) {
            tooWide.discard();
            tooWide = null;
        }
    }

    @BeforeBatch(batch = SNOW)
    public static void snow(ServerLevel level) {
        startRaining(level);
    }

    @AfterBatch(batch = SNOW)
    public static void stopTheSnow(ServerLevel level) {
        clear(level);
        if (thaw != null) {
            thaw.run();
            thaw = null;
        }
    }

    // a failed test's sandboxes, and the player that owns them
    @AfterBatch(batch = SANDBOX)
    public static void closeTheSandboxes(ServerLevel level) {
        for (SandboxLevel sandbox : opened) {
            if (!sandbox.isClosing()) {
                Sandboxes.close(sandbox);
            }
        }
        opened.clear();
        if (sandboxOwner != null) {
            level.getServer().getPlayerList().remove(sandboxOwner);
            sandboxOwner = null;
        }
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
                    assertTrue(helper, "its own entity is dry too", !body.isInWaterOrRain());
                    BlockPos east = helper.absolutePos(new BlockPos(6, 0, 3));
                    BlockPos west = helper.absolutePos(new BlockPos(1, 0, 3));
                    assertTrue(
                            helper,
                            "its box ends on whole numbers, 2 and 6: no eave's column past either",
                            !WeatherRoofs.edgeAt(level, east.getX(), east.getZ())
                                    && !WeatherRoofs.edgeAt(level, west.getX(), west.getZ())
                                    && WeatherRoofs.above(level, east.getX(), east.getZ()) == WeatherRoofs.NONE);
                    AABB round = new AABB(helper.absoluteVec(MIDDLE), helper.absoluteVec(MIDDLE))
                            .move(0, 3, 0)
                            .inflate(1);
                    assertTrue(
                            helper,
                            "a roof may be in a box round it, not in one over its top nor one two chunks off",
                            WeatherRoofs.anyIn(level, round)
                                    && !WeatherRoofs.anyIn(level, round.move(0, 4, 0))
                                    && !WeatherRoofs.anyIn(level, round.move(40, 0, 0)));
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
                    // a twentieth a time: never a fill in 450 is less than one in ten billion
                    for (int i = 0; i < 450; i++) {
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

    /**
     * Where it snows, no snow settles under the roof and the water there does not freeze; beside it both do, and under
     * it once it lets sight through. The test's ground is made snowy plains, and put back after.
     */
    @GameTest(template = "empty", batch = SNOW, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofKeepsTheSnowAndTheFrostOffWhatIsUnderIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        List<BlockPos> changed = new ArrayList<>();
        // a quarter of a chunk past the test each way: a block's biome may be read from the quarter next to its own
        Runnable biomeBack = snowy(
                level, helper.absolutePos(new BlockPos(-5, -4, -5)), helper.absolutePos(new BlockPos(12, 12, 11)));
        thaw = () -> {
            biomeBack.run();
            changed.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
        };
        // a pool of one, walled in on the floor, under the roof and beside it
        for (BlockPos pool : List.of(new BlockPos(3, 2, 3), new BlockPos(7, 2, 3))) {
            for (BlockPos wall : List.of(pool.east(), pool.west(), pool.north(), pool.south())) {
                helper.setBlock(wall, Blocks.STONE);
                changed.add(helper.absolutePos(wall));
            }
            helper.setBlock(pool, Blocks.WATER);
        }
        BlockPos waterUnder = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos waterBeside = helper.absolutePos(new BlockPos(7, 2, 3));
        BlockPos floorUnder = helper.absolutePos(new BlockPos(5, 2, 5));
        BlockPos floorBeside = helper.absolutePos(new BlockPos(7, 2, 6));
        changed.addAll(List.of(waterUnder, waterBeside, floorUnder, floorBeside));
        ColliderComponent roof = roof(helper, ROOF);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the roof is over the pool and the floor",
                        WeatherRoofs.covers(level, waterUnder) && WeatherRoofs.covers(level, floorUnder)))
                .thenExecute(() -> {
                    for (BlockPos column : List.of(waterUnder, waterBeside, floorUnder, floorBeside)) {
                        level.tickPrecipitation(column);
                    }
                    assertTrue(
                            helper,
                            "snow beside it",
                            level.getBlockState(floorBeside).is(Blocks.SNOW));
                    assertTrue(
                            helper,
                            "the pool beside it froze",
                            level.getBlockState(waterBeside).is(Blocks.ICE));
                    assertTrue(
                            helper,
                            "no snow under it",
                            level.getBlockState(floorUnder).isAir());
                    assertTrue(
                            helper,
                            "the pool under it did not freeze",
                            level.getBlockState(waterUnder).is(Blocks.WATER));
                    roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "one that lets sight through is no roof", !WeatherRoofs.covers(level, floorUnder)))
                .thenExecute(() -> {
                    try {
                        level.tickPrecipitation(waterUnder);
                        level.tickPrecipitation(floorUnder);
                        assertTrue(
                                helper,
                                "then snow there",
                                level.getBlockState(floorUnder).is(Blocks.SNOW));
                        assertTrue(
                                helper,
                                "and the pool froze",
                                level.getBlockState(waterUnder).is(Blocks.ICE));
                    } finally {
                        roof.host().discard();
                        thaw.run();
                        thaw = null;
                    }
                })
                .thenSucceed();
    }

    /** Snowy plains from {@code from} to {@code to}; what puts each quarter of a chunk in it back as it was. */
    private static Runnable snowy(ServerLevel level, BlockPos from, BlockPos to) {
        List<Runnable> back = new ArrayList<>();
        for (int x = QuartPos.fromBlock(Math.min(from.getX(), to.getX()));
                x <= QuartPos.fromBlock(Math.max(from.getX(), to.getX()));
                x++) {
            for (int y = QuartPos.fromBlock(Math.min(from.getY(), to.getY()));
                    y <= QuartPos.fromBlock(Math.max(from.getY(), to.getY()));
                    y++) {
                for (int z = QuartPos.fromBlock(Math.min(from.getZ(), to.getZ()));
                        z <= QuartPos.fromBlock(Math.max(from.getZ(), to.getZ()));
                        z++) {
                    Holder<Biome> was = level.getNoiseBiome(x, y, z);
                    BlockPos quarter = new BlockPos(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
                    back.add(() -> FillBiomeCommand.fill(level, quarter, quarter, was));
                }
            }
        }
        Holder<Biome> snowy =
                level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.SNOWY_PLAINS);
        FillBiomeCommand.fill(level, from, to, snowy).ifRight(failure -> {
            throw new IllegalStateException(failure);
        });
        return () -> back.forEach(Runnable::run);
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
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "the roof is over the rod", WeatherRoofs.covers(level, underRod)))
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "not the rod under the roof but the roof, " + struck, struck.equals(roofTop));
                    assertTrue(helper, "where rain falls", level.isRainingAt(struck));
                    roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "no roof, the rod is what it finds",
                        strikeAround(level, underRod).equals(underRod.above())))
                .thenExecute(() -> {
                    roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.BLOCK);
                    helper.setBlock(new BlockPos(8, 2, 3), Blocks.LIGHTNING_ROD);
                })
                // a rod is known to the level's points of interest from the server's next task run on
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "the rod out in the open, " + struck, struck.equals(besideRod.above()));
                    helper.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
                    helper.setBlock(new BlockPos(8, 2, 3), Blocks.AIR);
                    pig[0] = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    BlockPos struck = strikeAround(level, underRod);
                    assertTrue(helper, "not the pig under the roof, " + struck, struck.equals(roofTop));
                    roof.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "no roof, the pig is what it finds",
                        strikeAround(level, underRod).equals(pig[0].blockPosition())))
                .thenExecute(() -> roof.host().discard())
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

    /** Placed by itself, on no entity — a preview, a reticle: in the world, and no roof. */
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
        ColliderComponent collider = standing.root().getComponentInChildren(ColliderComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its volume is in the world", collider.isInWorld()))
                .thenIdle(2)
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

    /** At noon, the sun burns a zombie beside the roof now and then; one under it never. */
    @GameTest(template = "empty", batch = SUN, timeoutTicks = 200)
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
                .thenExecute(() -> {
                    // a twenty-fifth a call in full sun: either way wrong in 600 calls is less than one in ten billion
                    int burnt = 0;
                    int burntUnder = 0;
                    for (int i = 0; i < 600; i++) {
                        burnt += sunBurns(exposed) ? 1 : 0;
                        burntUnder += sunBurns(sheltered) ? 1 : 0;
                    }
                    assertTrue(helper, "the one beside it burns", burnt > 0);
                    assertTrue(helper, "the one under it never, " + burntUnder + " times", burntUnder == 0);
                    roof.host().discard();
                })
                .thenSucceed();
    }

    /** {@code Mob.isSunBurnTick}: whether the sun sets it on fire this time. */
    private static boolean sunBurns(Zombie zombie) {
        try {
            Method burns = Mob.class.getDeclaredMethod("isSunBurnTick");
            burns.setAccessible(true);
            return (boolean) burns.invoke(zombie);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Two roofs over one chunk: each column answers for the first roof down it, and one roof coming, going or moving
     * asks again only its own columns, the other's answers kept right.
     */
    @GameTest(template = "empty", batch = "es_weather_roofs_shared", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void roofsOverOneChunkEachAnswerForTheirColumns(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        List<ColliderComponent> roofs = spawn(helper, TWO_ROOFS, OVER, new Quaternionf());
        ColliderComponent high = roofs.stream()
                .filter(each -> each.owner().name().equals("high"))
                .findFirst()
                .orElseThrow();
        Entity body = high.host();
        int base = helper.absolutePos(BlockPos.ZERO).getY();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "both in", above(helper, 3, 3) == base + 8))
                .thenExecute(() -> {
                    assertTrue(helper, "the wide one beside the high one", above(helper, 4, 4) == base + 5);
                    assertTrue(helper, "its west edge", above(helper, 2, 3) == base + 5);
                    assertTrue(helper, "nothing east of it", above(helper, 6, 3) == WeatherRoofs.NONE);
                    high.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "the high one let through: the wide one under it", above(helper, 3, 3) == base + 5))
                .thenExecute(() -> {
                    assertTrue(helper, "the wide one's own kept", above(helper, 4, 4) == base + 5);
                    high.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.BLOCK);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "the high one back, over the wide one", above(helper, 3, 3) == base + 8))
                .thenExecute(() -> body.setPos(body.getX() + 1.0, body.getY(), body.getZ()))
                .thenWaitUntil(() -> assertTrue(
                        helper, "moved a block east: its west edge open", above(helper, 2, 3) == WeatherRoofs.NONE))
                .thenExecute(() -> {
                    assertTrue(helper, "east of where it was, under it", above(helper, 6, 3) == base + 5);
                    assertTrue(helper, "the high one a block east too", above(helper, 4, 3) == base + 8);
                    assertTrue(helper, "where the high one was, the wide one", above(helper, 3, 3) == base + 5);
                    assertTrue(
                            helper,
                            "and covered",
                            WeatherRoofs.covers(level, helper.absolutePos(new BlockPos(3, 2, 3))));
                    body.discard();
                })
                .thenSucceed();
    }

    /**
     * A roof off the grid: the cell over it is the whole number nearest its top, as a block put on it would go; the rain
     * is drawn down to the top of the cell it is in, a float's error over a whole number counting as on it.
     */
    @GameTest(template = "empty", batch = "es_weather_roofs_grid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofOffTheGridIsUnderTheNearestCell(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        Entity body = spawn(helper, OFF_GRID, MIDDLE, new Quaternionf()).get(0).host();
        int base = helper.absolutePos(BlockPos.ZERO).getY();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "all three in", above(helper, 6, 4) != WeatherRoofs.NONE))
                .thenExecute(() -> {
                    assertTrue(helper, "4.6: the cell over it is 5", above(helper, 2, 4) == base + 5);
                    assertTrue(helper, "4.4: 4", above(helper, 4, 4) == base + 4);
                    assertTrue(helper, "5.0005: 5", above(helper, 6, 4) == base + 5);
                    for (int x = 2; x <= 6; x += 2) {
                        BlockPos column = helper.absolutePos(new BlockPos(x, 0, 4));
                        int drawn =
                                WeatherRoofs.drawnTo(level, column.getX(), column.getZ(), level.getMinBuildHeight());
                        assertTrue(
                                helper, "column " + x + ": rain drawn down to 5, " + (drawn - base), drawn == base + 5);
                    }
                    assertTrue(
                            helper,
                            "4.4: what stands in its cell stands on it, out in the rain",
                            !WeatherRoofs.covers(level, helper.absolutePos(new BlockPos(4, 4, 4)))
                                    && WeatherRoofs.covers(level, helper.absolutePos(new BlockPos(4, 3, 4))));
                    body.discard();
                })
                .thenSucceed();
    }

    /** A roof turned a quarter round covers the columns it was turned over, not the ones it was long over before. */
    @GameTest(template = "empty", batch = "es_weather_roofs_turned", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aTurnedRoofCoversWhereItWasTurnedTo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Entity body = spawn(helper, LONG, MIDDLE, new Quaternionf().rotateY((float) (Math.PI / 2)))
                .get(0)
                .host();
        int base = helper.absolutePos(BlockPos.ZERO).getY();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "it is in", above(helper, 4, 4) == base + 5))
                .thenExecute(() -> {
                    assertTrue(helper, "turned along x: its west end", above(helper, 1, 4) == base + 5);
                    assertTrue(helper, "and its east end", above(helper, 7, 4) == base + 5);
                    assertTrue(helper, "not along z", above(helper, 4, 1) == WeatherRoofs.NONE);
                    assertTrue(helper, "either way", above(helper, 4, 7) == WeatherRoofs.NONE);
                    body.discard();
                })
                .thenSucceed();
    }

    /**
     * A point's roof is the top of whatever is over that point, not its column middle's: a gable of two {@link #ROOF}s
     * tipped each way, crossing a little off a column's middle (each runs a little past the other, a notch between),
     * the eaves part way into a column and a side part way into one whose middle is past it. Asked at a hundred points
     * a column, each against the boxes' tops worked out here: on a slope, at the crossing, past an eave in a column
     * whose middle is under the roof, under the roof in one whose middle is not. Points near an edge, or over a box's
     * side, are left out. The face met there is the top's, which a splash's drop lands back on.
     */
    @GameTest(template = "empty", batch = "es_weather_roofs_gable", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPointsRoofIsTheTopOverIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        Vec3 ridge = new Vec3(4.8, 2.0, 4.36);
        Quaternionf[] turns = {new Quaternionf().rotateX(0.5f), new Quaternionf().rotateX(-0.5f)};
        List<Entity> bodies = new ArrayList<>();
        Vector3d[] centres = new Vector3d[2];
        for (int i = 0; i < 2; i++) {
            bodies.add(spawn(helper, ROOF, ridge, turns[i]).get(0).host());
            Vec3 at = helper.absoluteVec(ridge);
            centres[i] = new Quaterniond(turns[i])
                    .transform(new Vector3d(0, 2.75, 0))
                    .add(at.x, at.y, at.z);
        }
        BlockPos onlyTheSecond = helper.absolutePos(new BlockPos(4, 0, 2));
        BlockPos onlyTheFirst = helper.absolutePos(new BlockPos(4, 0, 6));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "both are in",
                        WeatherRoofs.roofAt(level, onlyTheFirst.getX(), onlyTheFirst.getZ()) > Double.NEGATIVE_INFINITY
                                && WeatherRoofs.roofAt(level, onlyTheSecond.getX(), onlyTheSecond.getZ())
                                        > Double.NEGATIVE_INFINITY))
                .thenExecute(() -> {
                    int onTop = 0, pastAnEave = 0, offItsColumn = 0, besideAMissedMiddle = 0, alongThePlane = 0;
                    double worst = 0;
                    double planeOff = 0;
                    for (int x = 0; x <= 8; x++) {
                        for (int z = 0; z <= 9; z++) {
                            BlockPos column = helper.absolutePos(new BlockPos(x, 0, z));
                            double columns = WeatherRoofs.roofAt(level, column.getX(), column.getZ());
                            for (int i = 0; i < 10; i++) {
                                for (int k = 0; k < 10; k++) {
                                    double px = column.getX() + (i + 0.5) / 10;
                                    double pz = column.getZ() + (k + 0.5) / 10;
                                    double first = topOf(centres[0], turns[0], px, pz);
                                    double second = topOf(centres[1], turns[1], px, pz);
                                    double expected = Math.max(first, second);
                                    if (Double.isNaN(first) || Double.isNaN(second)) {
                                        continue;
                                    }
                                    Vector3f normal = new Vector3f();
                                    double asked = WeatherRoofs.surfaceAt(level, px, pz, normal);
                                    if (expected == Double.NEGATIVE_INFINITY) {
                                        assertTrue(
                                                helper,
                                                "no roof over " + px + ", " + pz + " but " + asked,
                                                asked == Double.NEGATIVE_INFINITY);
                                        if (columns > Double.NEGATIVE_INFINITY) {
                                            pastAnEave++;
                                        }
                                        continue;
                                    }
                                    onTop++;
                                    worst = Math.max(worst, Math.abs(asked - expected));
                                    if (Math.abs(columns - expected) > 0.2) {
                                        offItsColumn++;
                                    }
                                    if (columns == Double.NEGATIVE_INFINITY) {
                                        besideAMissedMiddle++;
                                    }
                                    Vector3f up = turns[first >= second ? 0 : 1].transform(new Vector3f(0, 1, 0));
                                    assertTrue(
                                            helper,
                                            "the top's face at " + px + ", " + pz + ": " + normal,
                                            normal.dot(up) > 0.9999f);
                                    // a drop handed this face lands on its plane a little way along
                                    double nearFirst = topOf(centres[0], turns[0], px + 0.3, pz + 0.3);
                                    double nearSecond = topOf(centres[1], turns[1], px + 0.3, pz + 0.3);
                                    double near = Math.max(nearFirst, nearSecond);
                                    if (near > Double.NEGATIVE_INFINITY
                                            && !Double.isNaN(near)
                                            && (nearFirst >= nearSecond) == (first >= second)) {
                                        RoofSplashes.Face face = RoofSplashes.Face.of(px, asked, pz, normal);
                                        planeOff =
                                                Math.max(planeOff, Math.abs(face.heightAt(px + 0.3, pz + 0.3) - near));
                                        alongThePlane++;
                                    }
                                }
                            }
                        }
                    }
                    assertTrue(helper, "points on its tops: " + onTop, onTop > 1500);
                    assertTrue(helper, "on them, off by " + worst, worst < 1.0E-3);
                    assertTrue(
                            helper,
                            "the face's plane 0.3 along, " + alongThePlane + " points, off by " + planeOff,
                            alongThePlane > 1000 && planeOff < 1.0E-3);
                    assertTrue(
                            helper,
                            "points past an eave, their column's middle under it: " + pastAnEave,
                            pastAnEave > 50);
                    assertTrue(helper, "points a column's middle is 0.2 off: " + offItsColumn, offItsColumn > 200);
                    assertTrue(
                            helper,
                            "points under it, their column's middle not: " + besideAMissedMiddle,
                            besideAMissedMiddle > 20);
                    bodies.forEach(Entity::discard);
                })
                .thenSucceed();
    }

    /** {@link #topOf}: this near an edge of a top, or over a side, a point is left out. */
    private static final double NEAR_AN_EDGE = 0.05;

    /**
     * Where a ray straight down {@code x}, {@code z} meets a {@link #ROOF} box centred at {@code centre}: the height of
     * its top, negative infinity past it, NaN near an edge or over a side.
     */
    private static double topOf(Vector3d centre, Quaternionf turn, double x, double z) {
        Quaterniond back = new Quaterniond(turn).conjugate();
        Vector3d from = back.transform(new Vector3d(x - centre.x, 20, z - centre.z));
        Vector3d down = back.transform(new Vector3d(0, -1, 0));
        double[] half = {2, 0.25, 2};
        if (Double.isNaN(enter(from, down, half, NEAR_AN_EDGE)[0])) {
            return Double.NEGATIVE_INFINITY;
        }
        double[] met = enter(from, down, half, 0);
        if (Double.isNaN(met[0]) || met[1] != 1) {
            return Double.NaN;
        }
        Vector3d at = new Vector3d(down).mul(met[0]).add(from);
        if (at.y < 0 || Math.abs(at.x) > 2 - NEAR_AN_EDGE || Math.abs(at.z) > 2 - NEAR_AN_EDGE) {
            return Double.NaN;
        }
        return centre.y + 20 - met[0];
    }

    /** Slabs: how far along a ray it enters a box of {@code half} grown by {@code grow}, and through which axis. */
    private static double[] enter(Vector3d from, Vector3d along, double[] half, double grow) {
        double near = Double.NEGATIVE_INFINITY, far = Double.POSITIVE_INFINITY;
        int axis = -1;
        for (int a = 0; a < 3; a++) {
            double o = from.get(a), d = along.get(a), h = half[a] + grow;
            if (Math.abs(d) < 1.0E-12) {
                if (Math.abs(o) > h) {
                    return new double[] {Double.NaN, -1};
                }
                continue;
            }
            double t1 = (-h - o) / d, t2 = (h - o) / d;
            if (Math.min(t1, t2) > near) {
                near = Math.min(t1, t2);
                axis = a;
            }
            far = Math.min(far, Math.max(t1, t2));
        }
        return near > far || far < 0 ? new double[] {Double.NaN, -1} : new double[] {near, axis};
    }

    /**
     * A volume out of the world — its entity no longer ticked, its collision switched off — is out of the roofs at once,
     * not a tick on; back in, a roof again.
     */
    @GameTest(template = "empty", batch = "es_weather_roofs_leave", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofLeavesWithItsVolume(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        ColliderComponent roof = roof(helper, ROOF);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a roof", WeatherRoofs.covers(level, under)))
                .thenExecute(() -> {
                    roof.leaveWorld();
                    assertTrue(helper, "left the world: no roof at once", !WeatherRoofs.covers(level, under));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "ticked again, a roof again", WeatherRoofs.covers(level, under)))
                .thenExecute(() -> {
                    CollisionEnabled was = roof.collisionMode();
                    roof.setCollisionEnabled(CollisionEnabled.NO_COLLISION);
                    assertTrue(helper, "switched off: no roof at once", !WeatherRoofs.covers(level, under));
                    roof.setCollisionEnabled(was);
                })
                .thenWaitUntil(() -> assertTrue(helper, "switched on, a roof again", WeatherRoofs.covers(level, under)))
                .thenExecute(() -> roof.host().discard())
                .thenSucceed();
    }

    /** A crate of the level's physics over a roof is no roof, nor in the way of finding the roof under it. */
    @GameTest(template = "empty", batch = "es_weather_roofs_crate", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateOverARoofIsNoRoof(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        int base = helper.absolutePos(BlockPos.ZERO).getY();
        Vec3 over = helper.absoluteVec(new Vec3(3.5, 7.5, 3.5));
        LevelPhysics physics = LevelPhysics.of(level);
        if (physics == null) {
            helper.fail("no level physics: Box3D did not start");
            return;
        }
        Body crate = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(over.x, over.y, over.z)
                .gravityScale(0f)
                .name("es_test:crate"));
        crate.createShape(new ShapeDef().density(200), Geometry.Box.of(0.5f, 0.5f, 0.5f));
        ColliderComponent roof = roof(helper, ROOF);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the roof under the crate", above(helper, 3, 3) == base + 5))
                .thenExecute(() -> {
                    crate.destroy();
                    roof.host().discard();
                })
                .thenSucceed();
    }

    /**
     * A roof over two or three chunks each way: every column under it answers for it and none past it, on both sides of
     * each chunk's border; moved a block east, the same where it is now.
     */
    @GameTest(template = "empty", batch = "es_weather_roofs_across", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRoofOverSeveralChunksAnswersInEachOfThem(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Entity body = spawn(helper, ACROSS, MIDDLE, new Quaternionf()).get(0).host();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int top = origin.getY() + 5;
        Level level = helper.getLevel();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "it is in", above(helper, 4, 4) == top))
                .thenExecute(() -> {
                    // from -6.0 to 15.0 both ways, on whole numbers: no eave's column
                    coveredOver(helper, level, origin, -6, 14, -6, 14, top, Integer.MIN_VALUE);
                    body.setPos(body.getX() + 0.7, body.getY(), body.getZ());
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "moved east: its west column open", above(helper, -6, 4) == WeatherRoofs.NONE))
                .thenExecute(() -> {
                    // from -5.3 to 15.7: column -6 an eave's, its middle past the edge; 15's under it
                    coveredOver(helper, level, origin, -5, 15, -6, 14, top, -6);
                    body.discard();
                })
                .thenSucceed();
    }

    /**
     * Columns {@code fromX} to {@code toX} by {@code fromZ} to {@code toZ} from {@code origin} under a roof at
     * {@code top}, two round them not; column {@code eaveX} along them the only eave's.
     */
    private static void coveredOver(
            GameTestHelper helper,
            Level level,
            BlockPos origin,
            int fromX,
            int toX,
            int fromZ,
            int toZ,
            int top,
            int eaveX) {
        int bordersX = 0, bordersZ = 0;
        for (int x = fromX - 2; x <= toX + 2; x++) {
            for (int z = fromZ - 2; z <= toZ + 2; z++) {
                boolean under = x >= fromX && x <= toX && z >= fromZ && z <= toZ;
                boolean eave = x == eaveX && z >= fromZ && z <= toZ;
                int above = WeatherRoofs.above(level, origin.getX() + x, origin.getZ() + z);
                assertTrue(
                        helper,
                        "column " + x + ", " + z + ": " + (under ? "under it" : eave ? "an eave's" : "past it") + ", "
                                + above,
                        above == (under ? top : WeatherRoofs.NONE)
                                && WeatherRoofs.edgeAt(level, origin.getX() + x, origin.getZ() + z) == eave);
            }
        }
        for (int x = fromX + 1; x <= toX; x++) {
            bordersX += ((origin.getX() + x) & 15) == 0 ? 1 : 0;
        }
        for (int z = fromZ + 1; z <= toZ; z++) {
            bordersZ += ((origin.getZ() + z) & 15) == 0 ? 1 : 0;
        }
        assertTrue(helper, "a chunk's border under it each way", bordersX > 0 && bordersZ > 0);
    }

    /**
     * Roofs in a level made and unloaded while the server runs — a sandbox — over the world's middle, where columns and
     * chunks go negative: every column under the roof answers, and an eave's on the negative side; moved, the same.
     * Unloaded, the level's roofs go with it; one made again under its name has its own.
     */
    @GameTest(template = "empty", batch = SANDBOX, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void roofsOverALevelsMiddleGoWithTheLevel(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        sandboxOwner = helper.makeMockServerPlayerInLevel();
        SandboxLevel first = sandbox(server);
        ResourceKey<Level> key = first.dimension();
        // the stage's start, (0.5, -60, 0.5): the roof from -10 to 11 both ways, its top at -57
        int top = Mth.floor(first.start().y) + 3;
        AABB round = new AABB(first.start(), first.start()).inflate(4);
        Entity body = roofIn(helper, first);
        SandboxLevel[] again = new SandboxLevel[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "it is in, all it moves into ticking",
                        WeatherRoofs.above(first, 0, 0) == top
                                && first.isPositionEntityTicking(BlockPos.ZERO)
                                && first.isPositionEntityTicking(new BlockPos(-1, 0, 0))))
                .thenExecute(() -> {
                    // chunks -1 and 0 each way, on whole numbers: no eave's column
                    coveredOver(helper, first, BlockPos.ZERO, -10, 10, -10, 10, top, Integer.MIN_VALUE);
                    body.setPos(body.getX() - 0.7, body.getY(), body.getZ());
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "moved west: its east column open",
                        WeatherRoofs.above(first, 10, 0) == WeatherRoofs.NONE))
                .thenExecute(() -> {
                    // from -10.7 to 10.3: column -11 under it, its middle -10.5; 10 an eave's
                    coveredOver(helper, first, BlockPos.ZERO, -11, 9, -10, 10, top, 10);
                    forced(first, false);
                    Sandboxes.close(first);
                })
                .thenWaitUntil(() -> assertTrue(helper, "unloaded", server.getLevel(key) == null))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "its roofs gone with it",
                            WeatherRoofs.above(first, 0, 0) == WeatherRoofs.NONE && !WeatherRoofs.anyIn(first, round));
                    again[0] = sandbox(server);
                    assertTrue(
                            helper,
                            "one made again under its name",
                            again[0].dimension().equals(key) && again[0] != first);
                    roofIn(helper, again[0]);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "with a roof of its own", WeatherRoofs.above(again[0], 0, 0) == top))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "the one before it still has none",
                            WeatherRoofs.above(first, 0, 0) == WeatherRoofs.NONE);
                    forced(again[0], false);
                    Sandboxes.close(again[0]);
                    server.getPlayerList().remove(sandboxOwner);
                    sandboxOwner = null;
                })
                .thenWaitUntil(() -> assertTrue(helper, "it unloaded too", server.getLevel(key) == null))
                .thenExecute(opened::clear)
                .thenSucceed();
    }

    private static SandboxLevel sandbox(MinecraftServer server) {
        SandboxLevel sandbox = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, sandboxOwner);
        opened.add(sandbox);
        // nobody stands in it: forced, the roof's entity ticks, moved into chunk -1 too; one only loaded does not
        forced(sandbox, true);
        sandbox.getChunk(0, 0);
        return sandbox;
    }

    private static void forced(SandboxLevel sandbox, boolean forced) {
        for (int x = -1; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                sandbox.setChunkForced(x, z, forced);
            }
        }
    }

    /** {@link #ACROSS} at the sandbox's start. */
    private static Entity roofIn(GameTestHelper helper, SandboxLevel sandbox) {
        StudioEntity body = StudioEntities.spawn(
                sandbox, ACROSS, sandbox.start(), new Quaternionf(), StudioEntities.Options.DEFAULT, null);
        assertTrue(helper, "the roof is in", body != null);
        return body;
    }

    /**
     * A collider too wide to be a roof — over thousands of chunks, a size typed wrong — keeps nothing off. It still hides
     * from sight, so a blast anywhere in its level looks for it, and one under it meets it.
     */
    @GameTest(template = "empty", batch = TOO_WIDE_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aColliderTooWideIsNoRoofButStillHides(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos under = helper.absolutePos(new BlockPos(3, 2, 3));
        Vec3 from = Vec3.atCenterOf(under);
        Vec3 up = from.add(0, 70, 0);
        AABB far = new AABB(from, from).move(500, 0, 500).inflate(1);
        ColliderComponent wide = roof(helper, TOO_WIDE);
        tooWide = wide.host();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "it is in the world", wide.isInWorld()))
                .thenIdle(1)
                .thenExecute(() -> {
                    try {
                        assertTrue(
                                helper,
                                "no roof to the weather",
                                !WeatherRoofs.covers(level, under) && above(helper, 3, 3) == WeatherRoofs.NONE);
                        assertTrue(helper, "a blast far off may be covered", WeatherRoofs.anyIn(level, far));
                        LineOfSight.Cover cover = LineOfSight.cover(level, new AABB(from, up).inflate(0.5), null, null);
                        assertTrue(
                                helper,
                                "and one under it is",
                                cover != null && cover.hides(from, up, LineOfSight.SLACK));
                    } finally {
                        wide.host().discard();
                    }
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "gone, a blast far off looks for nothing", !WeatherRoofs.anyIn(level, far)))
                .thenSucceed();
    }

    private static int above(GameTestHelper helper, int x, int z) {
        BlockPos column = helper.absolutePos(new BlockPos(x, 0, z));
        return WeatherRoofs.above(helper.getLevel(), column.getX(), column.getZ());
    }

    private static List<ColliderComponent> spawn(
            GameTestHelper helper, ResourceLocation prefab, Vec3 at, Quaternionf turn) {
        List<ColliderComponent> colliders = new ArrayList<>();
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                prefab,
                helper.absoluteVec(at),
                turn,
                StudioEntities.Options.DEFAULT,
                tree -> tree.root().getComponentsInChildren(ColliderComponent.class, colliders));
        assertTrue(helper, "it is in", body != null && !colliders.isEmpty());
        return colliders;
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
