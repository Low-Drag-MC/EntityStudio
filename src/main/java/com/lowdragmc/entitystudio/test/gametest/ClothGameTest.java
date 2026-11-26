package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.ClothBlockGatherer;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBlockBoxes;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBlocks;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBuilds;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceType;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A renderer's cloth run by the pose source that drives it (doc 72 §4.3), on a code-built body on a pig, frame by frame
 * as the client's frame pass would: it falls and swings, its pinned row stays on its bone, a capsule on the body's
 * physics asset pushes it out, a long teleport carries it over without flinging it, a body nobody looked at for a while
 * starts again from rest, and a cloth made for another mesh is left off and said once. Each test watches the log too:
 * an error written while the cloth ran fails it, as a recovered failure would otherwise pass.
 *
 * <p>The body: {@code Root} at the feet, {@code Body} a block up; a 7 × 9 sheet of 0.6 × 0.8 blocks off it at
 * {@code (0, 1.4, 0.2)} — sticking straight out backwards, or hanging, as the test needs — its top row pinned.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ClothGameTest {

    private static final float DT = 1 / 60f;
    private static final int COLUMNS = 7;
    private static final int ROWS = 9;
    private static final float TOP = 1.4f;
    private static final float BACK = 0.2f;
    /** The Body joint at rest. */
    private static final float BODY_HEIGHT = 1f;

    /** Each fixture's references are new, so a warning said once per reference is said for it. */
    private static int fixtures;

    private ClothGameTest() {}

    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aClothFallsAndItsPinnedRowStays(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(true);
            Body body = fixture.give(helper, null, null);
            body.frames(60);
            ClothInstance cloth = body.cloth();
            assertTrue(helper, "⭐ the cloth ran and left something to draw", cloth != null && cloth.hasResult());
            float[] at = cloth.positions();
            float[] rest = fixture.restInTree(body);
            float farDrop = rest[3 * vertex(ROWS - 1, 3) + 1] - at[3 * vertex(ROWS - 1, 3) + 1];
            assertTrue(helper, "⭐ the free edge fell under gravity: " + farDrop, farDrop > 0.4f);
            assertTrue(helper, "and every particle is a number", finite(at));
            assertEq(helper, "the pinned row stayed where its bone holds it", 0f, worstRow(at, rest, 0), 1e-4f);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void thePinnedRowFollowsItsBoneAndTheRestTrailsIt(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, fixture.walkClip, null);
            body.frame();
            int pinned = 3 * vertex(0, 3);
            int tail = 3 * vertex(ROWS - 1, 3);
            float pinnedStart = body.cloth().positions()[pinned];
            float tailStart = body.cloth().positions()[tail];
            // the clip carries Body half a block along +X and a fifth up in a quarter of a second: the pose moves, the
            // pig does not
            float worst = 0;
            float lag = 0;
            for (int frame = 0; frame < 40; frame++) {
                body.frame();
                float[] at = body.cloth().positions();
                worst = Math.max(worst, worstRow(at, fixture.restInTree(body), 0));
                lag = Math.max(lag, (at[pinned] - pinnedStart) - (at[tail] - tailStart));
            }
            assertEq(helper, "⭐ every frame the pinned row is where the bone's skin puts it", 0f, worst, 1e-4f);
            assertTrue(helper, "⭐ the free edge is left behind while the body goes: " + lag, lag > 0.03f);
            body.frames(300);
            float caughtUp = body.cloth().positions()[tail] - tailStart;
            assertEq(helper, "and comes along once the body has stopped", 0.5f, caughtUp, 0.08f);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aCapsuleOnTheBodyPushesTheCapeOut(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body bare = fixture.give(helper, null, null);
            // on the pose source, not the cloth: a cloth naming no physics asset of its own takes its body's
            Body worn = fixture.give(helper, null, fixture.capsule);
            bare.frames(45);
            worn.frames(45);
            float bareMiddle = middleZ(bare.cloth().positions(), 3);
            float wornMiddle = middleZ(worn.cloth().positions(), 3);
            assertTrue(
                    helper,
                    "the control hangs where it was made, inside the capsule: " + bareMiddle,
                    bareMiddle < 0.25f);
            assertTrue(
                    helper,
                    "⭐ the capsule (radius 0.3) pushed the middle of the cape out of it below the top: " + wornMiddle,
                    wornMiddle > 0.29f);
            assertTrue(
                    helper,
                    "and every particle is a number",
                    finite(worn.cloth().positions()));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * A tick's move of ten blocks, which the body itself counts as a teleport, is past the cloth's teleport distance (3)
     * too: as Unreal checks the distance before it takes the body's teleport, the cloth is put back to rest where the
     * body now is (Reset After Teleport is on as it comes). With Reset After Teleport off the same move carries it over
     * mid-swing, swinging on exactly as the same cloth on a body that stayed.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aLongTeleportResetsTheClothOrCarriesItOverAsItHangs(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(true);
            Body reset = fixture.give(helper, null, null);
            Body carried = fixture.give(helper, null, null);
            // the same cloth on a body that stays: the carried one must go on exactly as it does
            Body control = fixture.give(helper, null, null);
            try {
                assertTrue(
                        helper,
                        "Reset After Teleport is on as it comes",
                        reset.renderer().resetAfterTeleport());
                carried.renderer().setResetAfterTeleport(false);
                reset.frames(30);
                carried.frames(30);
                control.frames(30);
                int far = vertex(ROWS - 1, 3);
                float[] rest = fixture.restInTree(control);
                assertTrue(
                        helper,
                        "mid-swing before the move",
                        rest[3 * far + 1] - control.cloth().positions()[3 * far + 1] > 0.2f);
                jump(reset.pig(), 10);
                jump(carried.pig(), 10);
                control.pig().tickCount++;
                reset.frame();
                carried.frame();
                control.frame();
                assertEq(
                        helper,
                        "⭐ ten blocks in a tick is past the distance: put back to rest",
                        ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                        reset.cloth().simulation().lastTeleportMode());
                float drop =
                        fixture.restInTree(reset)[3 * far + 1] - reset.cloth().positions()[3 * far + 1];
                assertTrue(helper, "⭐ hanging from rest, one frame's fall from it: " + drop, drop < 0.05f);
                assertEq(
                        helper,
                        "⭐ with Reset After Teleport off it is carried over",
                        ClothSimulation.TeleportMode.TELEPORT,
                        carried.cloth().simulation().lastTeleportMode());
                float apart = worst(carried.cloth().positions(), control.cloth().positions());
                for (int frame = 0; frame < 30; frame++) {
                    carried.frame();
                    control.frame();
                    apart = Math.max(
                            apart,
                            worst(carried.cloth().positions(), control.cloth().positions()));
                }
                assertEq(
                        helper, "⭐ mid-swing, and swinging on as if nothing had happened, not flung", 0f, apart, 0.01f);
                log.assertNoErrors(helper);
            } finally {
                reset.pig().discard();
                carried.pig().discard();
            }
        }
        helper.succeed();
    }

    /** {@code blocks} along +X in one tick, the old place set with the new one as a teleport does. */
    private static void jump(Pig pig, double blocks) {
        pig.setPos(pig.getX() + blocks, pig.getY(), pig.getZ());
        pig.xo = pig.getX();
        pig.yo = pig.getY();
        pig.zo = pig.getZ();
        pig.tickCount++;
    }

    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aBodyNobodyLookedAtStartsAgainFromRest(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(true);
            Body body = fixture.give(helper, null, null);
            body.frames(60);
            float[] rest = fixture.restInTree(body);
            int far = vertex(ROWS - 1, 3);
            assertTrue(helper, "fallen first", rest[3 * far + 1] - body.cloth().positions()[3 * far + 1] > 0.4f);
            body.frame();
            assertEq(
                    helper,
                    "an ordinary frame is not a reset",
                    ClothSimulation.TeleportMode.NONE,
                    body.cloth().simulation().lastTeleportMode());
            // drawn by nobody: the frame pass skips the source and only ends its frames
            for (int frame = 0; frame < 10; frame++) {
                body.source().afterFrame(DT);
            }
            body.frame();
            assertEq(
                    helper,
                    "⭐ back in sight, it was reset",
                    ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                    body.cloth().simulation().lastTeleportMode());
            float drop = rest[3 * far + 1] - body.cloth().positions()[3 * far + 1];
            assertTrue(helper, "⭐ from where it hangs at rest, one frame's fall from it: " + drop, drop < 0.05f);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aClothMadeForAnotherMeshIsLeftOffAndSaidOnce(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(true);
            Body other = fixture.give(helper, null, null, fixture.otherCloth);
            Body stale = fixture.give(helper, null, null, fixture.staleCloth);
            other.frames(10);
            stale.frames(10);
            assertTrue(
                    helper,
                    "⭐ a cloth made for another mesh is left off",
                    other.cloth() == null || !other.cloth().hasResult());
            assertTrue(
                    helper,
                    "⭐ so is one made for this mesh before it changed",
                    stale.cloth() == null || !stale.cloth().hasResult());
            assertEq(helper, "each said once, not every frame", 2, log.warnings("is left off the mesh"));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * On a body — the frame read off its entity, its bones posed by a clip — the cloth's part of a frame allocates
     * nothing: a thousand frames of the body wearing it allocate no more than a thousand of the same body without it
     * (what the clip and the rest of the frame cost is in both). Under one of the smallest objects a frame.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aClothOnABodyAllocatesNothingAFrame(GameTestHelper helper) {
        if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean threads)
                || !threads.isThreadAllocatedMemoryEnabled()) {
            helper.succeed(); // this JVM cannot measure per-thread allocation
            return;
        }
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body worn = fixture.give(helper, fixture.swayClip, null);
            Body bare = fixture.give(helper, fixture.swayClip, null, "");
            assertTrue(
                    helper,
                    "the cloth runs on the body",
                    worn.cloth() != null && worn.cloth().hasResult());
            assertTrue(helper, "posed by its clip", worn.source().modelPose() != null);
            long wornBytes = allocated(threads, worn), bareBytes = allocated(threads, bare);
            assertTrue(
                    helper,
                    "⭐ a thousand frames with the cloth allocated " + wornBytes + " bytes, without " + bareBytes,
                    wornBytes - bareBytes < 8_000);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * Colliding with blocks (doc 72 §4.8): the sheet sticking out behind the body falls onto stone laid under its free
     * end and rests on it, UE's 2 cm and its own thickness off the top; the same body with the setting as it comes (off)
     * falls through the stone. The blocks are read off the level as the client reads them, and that reading allocates
     * nothing a frame.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aClothSetToCollideWithBlocksRestsOnThem(GameTestHelper helper) {
        ClothBlocks.Gatherer installed = ClothBlocks.current();
        ClothBlocks.install(ClothBlockGatherer.INSTANCE);
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(true);
            Body on = fixture.give(helper, null, null);
            Body off = fixture.give(helper, null, null);
            assertTrue(helper, "⭐ off as it comes", !off.renderer().clothCollidesWithBlocks());
            on.renderer().setClothCollidesWithBlocks(true);
            // the free end before it has fallen, in the level; stone under it, its top 0.4 below the sheet
            ClothSimulation sim = on.cloth().simulation();
            int tail = 3 * vertex(ROWS - 1, COLUMNS / 2);
            double tailX = sim.originX() + sim.positions()[tail];
            double tailZ = sim.originZ() + sim.positions()[tail + 2];
            // a whole layer under the sheet, the pig's own place too: with that left open the sheet slid off the
            // stone's edge into it and hung there, as cloth on a ledge does. Nothing ticks the pig in this call.
            int stoneY = Mth.floor(on.pig().getY());
            double stoneTop = stoneY + 1;
            double pigX = on.pig().getX(), pigZ = on.pig().getZ();
            for (int x = Mth.floor(Math.min(pigX, tailX)) - 1; x <= Mth.floor(Math.max(pigX, tailX)) + 1; x++) {
                for (int z = Mth.floor(Math.min(pigZ, tailZ)) - 1; z <= Mth.floor(Math.max(pigZ, tailZ)) + 1; z++) {
                    helper.getLevel().setBlockAndUpdate(new BlockPos(x, stoneY, z), Blocks.STONE.defaultBlockState());
                }
            }
            int mostBoxes = 0;
            for (int frame = 0; frame < 90; frame++) {
                on.frame();
                mostBoxes = Math.max(mostBoxes, sim.blocks().count());
            }
            off.frames(90);
            ClothSimulation offSim = off.cloth().simulation();
            double onTail = sim.originY() + sim.positions()[tail + 1];
            double offTail = offSim.originY() + offSim.positions()[tail + 1];
            double resting = stoneTop + ClothBlockBoxes.THICKNESS + sim.collisionThickness();
            assertTrue(helper, "the blocks round it were gathered: at most " + mostBoxes + " a frame", mostBoxes > 0);
            assertTrue(
                    helper,
                    "⭐ the free end rests on the stone: " + (onTail - stoneTop) + " over its top",
                    onTail >= resting - 0.005 && onTail < stoneTop + 0.1);
            assertTrue(
                    helper,
                    "⭐ and the one left off falls through it: " + (offTail - stoneTop),
                    offTail < stoneTop - 0.2);
            assertTrue(helper, "every particle is a number", finite(sim.positions()));

            // what the render thread does for it each frame finds the stone from where the cloth lies (what gathering
            // stone allocates is blocksOfAFreshShapeEachTimeAreNotKept's)
            double[] region = new double[6];
            ClothBlockBoxes boxes = new ClothBlockBoxes();
            sim.prepare(
                    DT, sim.modelToSim(), sim.originX(), sim.originY(), sim.originZ(), new Vector3f(), new Vector3f());
            assertTrue(helper, "it has somewhere to look", sim.blockReach(DT, region));
            ClothBlockGatherer.INSTANCE.gather(
                    helper.getLevel(), region, sim.originX(), sim.originY(), sim.originZ(), boxes);
            assertTrue(helper, "it found the stone: " + boxes.count(), boxes.count() > 0);
            log.assertNoErrors(helper);
        } finally {
            ClothBlocks.install(installed);
        }
        helper.succeed();
    }

    /**
     * Blocks whose shape is made afresh each time it is asked for (bamboo, offset at random per place — vanilla's
     * {@code dynamicShape}) are read straight into the boxes, not kept: gathering among them allocates only what vanilla
     * does to hand their shapes over, and the stone's kept shape is not thrown out to make room for them.
     */
    // a batch of its own: the template is one block, and a test beside it in a batch is a few blocks off, its own
    // blocks
    // in this one's region
    @GameTest(template = "empty", batch = "es_cloth_fresh_shapes")
    @PrefixGameTestTemplate(false)
    public static void blocksOfAFreshShapeEachTimeAreNotKept(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        int stalks = 0;
        for (int x = 3; x <= 5; x++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.DIRT);
                helper.setBlock(new BlockPos(x, 2, z), Blocks.BAMBOO);
                stalks++;
            }
        }
        assertTrue(
                helper,
                "bamboo stood",
                helper.getBlockState(new BlockPos(4, 2, 2)).is(Blocks.BAMBOO));
        BlockPos stone = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos bamboo = helper.absolutePos(new BlockPos(3, 2, 1));
        double[] stoneRegion = {
            stone.getX() + 0.2,
            stone.getY() + 0.9,
            stone.getZ() + 0.2,
            stone.getX() + 0.8,
            stone.getY() + 1.1,
            stone.getZ() + 0.8
        };
        // the three by three stalks and nothing round them
        double[] bambooRegion = {
            bamboo.getX() + 0.05,
            bamboo.getY() + 0.4,
            bamboo.getZ() + 0.05,
            bamboo.getX() + 2.95,
            bamboo.getY() + 0.6,
            bamboo.getZ() + 2.95
        };
        ClothBlockBoxes boxes = new ClothBlockBoxes();
        ClothBlockGatherer gatherer = ClothBlockGatherer.INSTANCE;
        for (int i = 0; i < 100; i++) {
            boxes.clear();
            gatherer.gather(helper.getLevel(), stoneRegion, 0, 0, 0, boxes);
            boxes.clear();
            gatherer.gather(helper.getLevel(), bambooRegion, 0, 0, 0, boxes);
        }
        assertTrue(helper, "every stalk was found: " + boxes.count(), boxes.count() == stalks);
        if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean threads
                && threads.isThreadAllocatedMemoryEnabled()) {
            long id = Thread.currentThread().threadId();
            long bambooBytes = 0, stoneBytes = 0;
            for (int round = 0; round < 100; round++) {
                // more fresh shapes each round than a table of kept ones holds
                long before = threads.getThreadAllocatedBytes(id);
                for (int i = 0; i < 60; i++) {
                    boxes.clear();
                    gatherer.gather(helper.getLevel(), bambooRegion, 0, 0, 0, boxes);
                }
                long between = threads.getThreadAllocatedBytes(id);
                boxes.clear();
                gatherer.gather(helper.getLevel(), stoneRegion, 0, 0, 0, boxes);
                stoneBytes += threads.getThreadAllocatedBytes(id) - between;
                bambooBytes += between - before;
            }
            long perStalk = bambooBytes / (100L * 60 * stalks);
            EntityStudio.LOGGER.info(
                    "[cloth] gathering bamboo: {} bytes a stalk a frame (vanilla's fresh shape); stone after it: {} bytes"
                            + " in 100 gatherings",
                    perStalk,
                    stoneBytes);
            assertTrue(helper, "⭐ a bamboo stalk costs " + perStalk + " bytes a gathering", perStalk < 1024);
            assertTrue(helper, "⭐ the stone's kept shape stayed kept: " + stoneBytes + " bytes", stoneBytes < 1000);
        }
        helper.succeed();
    }

    /**
     * A cloth blown apart hands over a region no cloth could fill: hundreds of millions of blocks wide, or out at the
     * edge of what a float holds. The gatherer looks at no more than it would for a sane one and returns at once, rather
     * than counting cells past the end of an int.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void anAbsurdRegionIsLookedAtNoFurther(GameTestHelper helper) {
        double huge = 1.0e30, far = 3.0e9;
        double[][] regions = {
            {-huge, -huge, -huge, huge, huge, huge},
            {huge, huge, huge, huge, huge, huge},
            {far, 64, far, far + 2, 66, far + 2},
            {-far, 0, -far, far, 100, far},
            {0, 1.0e6, 0, 2, 1.0e6 + 2, 2},
            {Integer.MAX_VALUE - 1.5, 64, 0, Integer.MAX_VALUE + 0.5, 66, 2}
        };
        ClothBlockBoxes boxes = new ClothBlockBoxes();
        long start = System.nanoTime();
        for (double[] region : regions) {
            boxes.clear();
            ClothBlockGatherer.INSTANCE.gather(helper.getLevel(), region, 0, 0, 0, boxes);
        }
        long took = (System.nanoTime() - start) / 1_000_000;
        assertTrue(helper, "⭐ returned in " + took + " ms", took < 2000);
        helper.succeed();
    }

    // ---- the wind (doc 72 §4.8) ----

    /**
     * A point wind standing in the level by itself, a block and a half behind a hanging sheet, blows it back — the wind
     * its cloth is given is the source's, worked by hand: outward, at {@code 8 · (1 − (1.5 / 6)²)} — while the same
     * sheet thirty blocks off, past the radius, hangs in still air. The source is in its level's list while it stands
     * and out of it once taken down, when the sheet near it is in still air again.
     *
     * <p>A batch of its own: a wind blows every cloth near it in the level, and the other tests' cloths share it.
     */
    @GameTest(template = "empty", batch = "es_cloth_point_wind")
    @PrefixGameTestTemplate(false)
    public static void aPointWindBlowsTheClothNearItAndNotOneFarOff(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body near = fixture.give(helper, null, null);
            Body far = fixture.give(helper, null, null);
            Pig farPig = far.pig();
            farPig.setPos(farPig.getX() + 30, farPig.getY(), farPig.getZ());
            farPig.xo = farPig.getX();
            farPig.yo = farPig.getY();
            farPig.zo = farPig.getZ();
            farPig.tickCount++;
            Pig nearPig = near.pig();
            Vector3f back = backOf(near);
            Vec3 at = new Vec3(
                    nearPig.getX() - back.x * 1.5, nearPig.getY() - back.y * 1.5, nearPig.getZ() - back.z * 1.5);
            ESObject windTree = new ESObject("wind");
            WindSourceComponent gust = windTree.addComponent(new WindSourceComponent());
            gust.setWindType(WindSourceType.POINT);
            gust.setRadius(6);
            gust.setSpeed(8);
            int before = WindSources.count(helper.getLevel());
            PrefabInstance placed = LocalPrefabs.spawn(helper.getLevel(), windTree, at, new Quaternionf(), null);
            boolean standing = true;
            try {
                assertTrue(helper, "⭐ standing in the level, it is in the level's sources", gust.isRegistered());
                assertEq(helper, "one more of them", before + 1, WindSources.count(helper.getLevel()));

                near.frames(90);
                far.frames(90);
                Vector3f wind = new Vector3f(near.cloth().simulation().wind());
                Vector3f expected = new Vector3f(back).mul(8 * (1 - (1.5f / 6) * (1.5f / 6)));
                assertEq(
                        helper,
                        "⭐ the sheet near it is blown outward, as hard as worked out",
                        0f,
                        wind.distance(expected),
                        1e-3f);
                assertEq(
                        helper,
                        "the one far off is in still air",
                        0f,
                        far.cloth().simulation().wind().length(),
                        1e-6f);
                float nearBack = meanAlong(near.cloth().positions(), 2),
                        farBack = meanAlong(far.cloth().positions(), 2);
                assertTrue(
                        helper,
                        "⭐ blown back off the body: " + nearBack + " behind it, the still one " + farBack,
                        nearBack > farBack + 0.05f);
                assertTrue(
                        helper,
                        "every particle is a number",
                        finite(near.cloth().positions()));

                LocalPrefabs.destroy(placed);
                standing = false;
                assertTrue(helper, "⭐ taken down, it is out of the level's sources", !gust.isRegistered());
                assertEq(helper, "none more than before", before, WindSources.count(helper.getLevel()));
                near.frame();
                assertEq(
                        helper,
                        "and the sheet is in still air",
                        0f,
                        near.cloth().simulation().wind().length(),
                        1e-6f);
                log.assertNoErrors(helper);
            } finally {
                // taken down whatever failed: a wind left standing would blow the tests after this one
                if (standing) {
                    LocalPrefabs.destroy(placed);
                }
                farPig.discard();
            }
        }
        helper.succeed();
    }

    /**
     * The cloth is blown where its renderer's own object is, not where its tree stands: a sheet whose renderer is on an
     * object eight blocks up its tree, with a point wind a block and a half from that object and reaching three, is
     * blown as hard as the wind is there — {@code 8 · (1 − (1.5 / 3)²)} outward — though the tree's root, at the pig's
     * feet, is far past the wind's reach.
     */
    @GameTest(template = "empty", batch = "es_cloth_wind_object")
    @PrefixGameTestTemplate(false)
    public static void aClothIsBlownWhereItsRendererIsNotAtTheFeet(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body high = fixture.give(helper, null, null, fixture.cloth, new Vector3f(0, 8, 0));
            Pig pig = high.pig();
            Vector3f back = backOf(high);
            Vec3 at = new Vec3(pig.getX() - back.x * 1.5, pig.getY() + 8 - back.y * 1.5, pig.getZ() - back.z * 1.5);
            ESObject windTree = new ESObject("wind");
            WindSourceComponent gust = windTree.addComponent(new WindSourceComponent());
            gust.setWindType(WindSourceType.POINT);
            gust.setRadius(3);
            gust.setSpeed(8);
            PrefabInstance placed = LocalPrefabs.spawn(helper.getLevel(), windTree, at, new Quaternionf(), null);
            try {
                high.frames(3);
                Vector3f expected = new Vector3f(back).mul(8 * (1 - (1.5f / 3) * (1.5f / 3)));
                Vector3f wind = new Vector3f(high.cloth().simulation().wind());
                assertEq(
                        helper,
                        "⭐ blown where the renderer's object is: " + wind + ", worked out " + expected,
                        0f,
                        wind.distance(expected),
                        1e-3f);
                log.assertNoErrors(helper);
            } finally {
                LocalPrefabs.destroy(placed);
            }
        }
        helper.succeed();
    }

    /**
     * A cloth's own wind (Set Aerodynamics' Wind Velocity) is blown on top of the level's: under a directional wind of
     * 4 along the placed source's forward the sheet with its own (1, 0, 0) is given their sum; the same sheet without
     * one, the level's alone.
     */
    @GameTest(template = "empty", batch = "es_cloth_own_wind")
    @PrefixGameTestTemplate(false)
    public static void aClothsOwnWindIsBlownOnTopOfTheLevels(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body own = fixture.give(helper, null, null);
            Body plain = fixture.give(helper, null, null);
            ESObject windTree = new ESObject("level wind");
            windTree.addComponent(new WindSourceComponent()).setSpeed(4);
            Vec3 at = new Vec3(own.pig().getX(), own.pig().getY(), own.pig().getZ());
            PrefabInstance placed = LocalPrefabs.spawn(helper.getLevel(), windTree, at, new Quaternionf(), null);
            try {
                // the level's: along where the placed tree's +Z ends up in the level, at 4
                Vector3f level = placed.hostToWorld(new Matrix4f(), 1f)
                        .transformDirection(new Vector3f(0, 0, 1))
                        .normalize()
                        .mul(4);
                own.renderer().clothInteractor().setAerodynamics(0.07f, 0.035f, new Vector3f(1, 0, 0));
                own.frames(3);
                plain.frames(3);
                Vector3f sum = new Vector3f(level).add(1, 0, 0);
                assertEq(
                        helper,
                        "⭐ the level's " + level + " and its own (1, 0, 0), summed: "
                                + own.cloth().simulation().wind(),
                        0f,
                        own.cloth().simulation().wind().distance(sum),
                        1e-4f);
                assertEq(
                        helper,
                        "the other has the level's alone",
                        0f,
                        plain.cloth().simulation().wind().distance(level),
                        1e-4f);
                log.assertNoErrors(helper);
            } finally {
                LocalPrefabs.destroy(placed);
            }
        }
        helper.succeed();
    }

    /**
     * Everything the cloth's interactor sets on its material and the air reaches the running simulation, and is set
     * again on a cloth built anew (taken off and put back on): the material's three stiffnesses, buckling, the tethers,
     * the backstop switch, the wind's drag, lift, air and own wind, pressure, the velocity clamps and the linear pull to
     * the animation.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void theInteractorsMaterialAndAirReachTheClothAndOutliveARebuild(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, null, null);
            var controls = body.renderer().clothInteractor();
            controls.setMaterial(0.5f, 0.6f, 0.4f, 0.45f, 0.3f, 0.35f);
            controls.setMaterialBuckling(0.3f, 0.2f, 0.25f);
            controls.setLongRangeAttachment(0.9f, 0.95f, 1.05f, 1.1f);
            controls.setBackstop(false);
            controls.setWind(0.2f, 0.6f, 0.1f, 0.4f, 1f, new Vector3f(1, 0, 0), 0.05f, 0.3f, 0.06f, 0.35f);
            controls.setPressure(0.5f, 1.5f);
            controls.setVelocityClamps(true, new Vector3f(5), true, new Vector3f(300), true, 10f, true, 500f);
            controls.setAnimDriveLinear(1f);
            for (int round = 0; round < 2; round++) {
                body.frame();
                ClothSimulation simulation = body.cloth().simulation();
                String when = round == 0 ? "" : "built anew: ";
                var config = simulation.config();
                assertEq(helper, when + "⭐ edge stiffness", 0.6f, config.edgeStiffness.high, 0f);
                assertEq(helper, when + "bending", 0.4f, config.bendingStiffness.low, 0f);
                assertEq(helper, when + "area", 0.35f, config.areaStiffness.high, 0f);
                assertEq(helper, when + "buckling ratio", 0.3f, config.bucklingRatio, 0f);
                assertEq(helper, when + "buckling stiffness", 0.25f, config.bucklingStiffness.high, 0f);
                assertEq(helper, when + "tether stiffness", 0.9f, config.tetherStiffness.low, 0f);
                assertEq(helper, when + "tether scale", 1.1f, config.tetherScale.high, 0f);
                assertTrue(helper, when + "⭐ the backstop off", !simulation.backstopEnabled());
                assertEq(helper, when + "⭐ drag", 0.6f, config.drag.high, 0f);
                assertEq(helper, when + "lift", 0.1f, config.lift.low, 0f);
                assertEq(helper, when + "outer drag", 0.3f, config.outerDrag.high, 0f);
                assertEq(helper, when + "outer lift", 0.06f, config.outerLift.low, 0f);
                assertEq(helper, when + "⭐ the air's density", 1f, simulation.airDensity(), 0f);
                assertEq(helper, when + "its own wind", 0f, simulation.ownWind().distance(1, 0, 0), 0f);
                assertEq(helper, when + "pressure", 1.5f, config.pressure.high, 0f);
                assertTrue(
                        helper,
                        when + "⭐ the clamps on",
                        config.enableLinearVelocityClamping
                                && config.enableLinearAccelerationClamping
                                && config.enableAngularVelocityClamping
                                && config.enableAngularAccelerationClamping);
                assertEq(helper, when + "their limits", 300f, config.maxLinearAcceleration.y, 0f);
                assertEq(helper, when + "angular", 10f, config.maxAngularVelocity, 0f);
                assertEq(helper, when + "⭐ the linear pull: full at 1", 1f, config.animDriveStiffness.high, 0f);
                assertEq(helper, when + "none where unpainted", 0f, config.animDriveStiffness.low, 0f);
                // taken off and put back on: a new simulation, built from the asset
                ClothSimulation before = simulation;
                body.rebuilt(fixture.cloth);
                assertTrue(helper, "a new simulation", body.cloth().simulation() != before);
            }
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * A number that is no number, or an infinite one, set on the interactor or the renderer — a script's division by
     * nothing — is taken as 0, as a wind source takes one: the cloth goes on as numbers, where one such value would turn
     * every point of it into none for as long as it runs. Finite numbers beside them are kept as set.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void noNumberSetOnTheClothIsTakenAsZero(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, null, null);
            var controls = body.renderer().clothInteractor();
            controls.setDamping(Float.NaN, Float.POSITIVE_INFINITY);
            controls.setGravity(Float.NaN, true, new Vector3f(Float.NaN, -9.81f, Float.NEGATIVE_INFINITY));
            controls.setAerodynamics(Float.NaN, 0.5f, new Vector3f(Float.POSITIVE_INFINITY, 2, 0));
            controls.setMaterial(Float.NaN, 1, 1, 1, 1, Float.NEGATIVE_INFINITY);
            controls.setVelocityClamps(
                    true, new Vector3f(Float.NaN, 4, 4), false, new Vector3f(600), true, Float.NaN, false, 12000);
            body.renderer().setClothMaxDistanceScale(Float.POSITIVE_INFINITY);
            body.renderer().setClothBlendWeight(Float.NaN);
            body.frames(30);
            ClothSimulation simulation = body.cloth().simulation();
            var config = simulation.config();
            assertEq(helper, "⭐ damping", 0f, config.damping, 0f);
            assertEq(helper, "and local damping", 0f, config.localDamping, 0f);
            assertEq(helper, "⭐ the gravity scale", 0f, config.gravityScale, 0f);
            assertEq(helper, "its own gravity, axis by axis", 0f, config.gravity.distance(0, -9.81f, 0), 0f);
            assertEq(helper, "⭐ drag", 0f, config.drag.high, 0f);
            assertEq(helper, "lift as set", 0.5f, config.lift.low, 0f);
            assertEq(
                    helper,
                    "its own wind, axis by axis",
                    0f,
                    simulation.ownWind().distance(0, 2, 0),
                    0f);
            assertEq(helper, "edge stiffness", 0f, config.edgeStiffness.low, 0f);
            assertEq(helper, "area stiffness", 0f, config.areaStiffness.high, 0f);
            assertEq(helper, "a clamp's limit", 0f, config.maxLinearVelocity.x, 0f);
            assertEq(helper, "beside one as set", 4f, config.maxLinearVelocity.y, 0f);
            assertEq(helper, "the turning limit", 0f, config.maxAngularVelocity, 0f);
            assertEq(helper, "⭐ the max distance scale", 0f, simulation.maxDistanceScale(), 0f);
            assertEq(helper, "the blend weight", 0f, body.renderer().clothBlendWeight(), 0f);
            assertTrue(
                    helper, "⭐ every particle is a number", finite(body.cloth().positions()));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * The solver's counts set through the interactor reach the cloth and outlive a rebuild; what it reads back is the
     * last frame's — one cloth, its pinned and moving points, its iterations and substeps, a time — and the two
     * refreshes take an asset changed in place: Cloth Config Updated its settings, Physics Asset Updated its shapes.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void theSolversCountsReadBacksAndRefreshesWork(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, null, fixture.capsule);
            var controls = body.renderer().clothInteractor();
            controls.setNumIterations(3);
            controls.setMaxNumIterations(4);
            controls.setNumSubsteps(2);
            // long enough for the smoothed frame time to settle on the frames' 1/60 s (it starts at 1/30)
            body.frames(60);
            ClothSimulation simulation = body.cloth().simulation();
            assertEq(helper, "⭐ iterations", 3, simulation.config().iterationCount);
            assertEq(helper, "the most", 4, simulation.config().maxIterationCount);
            assertEq(helper, "substeps", 2, simulation.config().subdivisionCount);
            assertEq(helper, "⭐ one cloth ran", 1, controls.numCloths());
            assertEq(helper, "its pinned points: the top row", COLUMNS, controls.numKinematicParticles());
            assertEq(helper, "the rest move", COLUMNS * ROWS - COLUMNS, controls.numDynamicParticles());
            // three a sixtieth of a second, the frames sixtieths: three, under the most
            assertEq(helper, "the iterations it ran", 3, controls.numIterations());
            assertEq(helper, "two substeps", 2, controls.numSubsteps());
            assertTrue(helper, "and it took some time: " + controls.simulationTime(), controls.simulationTime() > 0);

            ClothAsset asset = fixture.library.get(ESAssetKinds.CLOTH, fixture.cloth);
            asset.config.damping = 0.3f;
            body.frame();
            assertEq(helper, "an asset changed in place is not seen by itself", 0.01f, simulation.config().damping, 0f);
            controls.clothConfigUpdated();
            body.frame();
            assertEq(helper, "⭐ Cloth Config Updated takes it", 0.3f, simulation.config().damping, 0f);
            assertEq(helper, "what was set on top stays", 3, simulation.config().iterationCount);
            assertTrue(helper, "without starting over", body.cloth().simulation() == simulation);

            // the asset's own body given a fatter capsule, the asset object the same
            fixture.library
                    .get(ESAssetKinds.PHYSICS_ASSET, fixture.capsule)
                    .bodies
                    .get(0)
                    .shapes
                    .set(0, PhysicsShape.capsule(0.5f, 0.5f));
            body.frame();
            assertEq(helper, "a shape changed in place is not seen by itself", 0.3f, colliderRadius(body), 1e-5f);
            controls.physicsAssetUpdated();
            body.frame();
            assertEq(helper, "⭐ Physics Asset Updated takes it", 0.5f, colliderRadius(body), 1e-5f);

            body.rebuilt(fixture.cloth);
            assertEq(
                    helper,
                    "⭐ built anew, the counts set again",
                    3,
                    body.cloth().simulation().config().iterationCount);
            assertEq(helper, "substeps too", 2, body.cloth().simulation().config().subdivisionCount);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    private static float colliderRadius(Body body) {
        return body.cloth().simulation().colliders().size(0, 0);
    }

    /**
     * What the renderer itself offers: the teleport thresholds and Reset After Teleport reach the simulation and outlive
     * a rebuild; a teleport asked for is taken back by Reset Cloth Teleport Mode; Disable Cloth Simulation draws the part
     * skinned and lets it go from rest again; Allow Cloth Actors off keeps a recreated cloth from being made, and on
     * again makes it; Recreate Clothing Actors makes a new simulation.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void theRenderersClothSwitchesReachTheCloth(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, null, null);
            SkinnedMeshRendererComponent renderer = body.renderer();
            renderer.setTeleportDistanceThreshold(5);
            renderer.setTeleportRotationThreshold(45);
            renderer.setResetAfterTeleport(false);
            renderer.setClothVelocityScale(0.5f);
            for (int round = 0; round < 2; round++) {
                body.frame();
                ClothSimulation simulation = body.cloth().simulation();
                String when = round == 0 ? "" : "built anew: ";
                assertEq(helper, when + "⭐ the distance threshold", 5f, simulation.teleportDistanceThreshold(), 0f);
                assertEq(helper, when + "the rotation threshold", 45f, simulation.teleportRotationThreshold(), 0f);
                assertTrue(helper, when + "no reset after a teleport", !simulation.resetAfterTeleport());
                assertEq(helper, when + "the velocity scale", 0.5f, simulation.clothVelocityScale(), 0f);
                assertEq(helper, when + "and read back", 0.5f, renderer.clothVelocityScale(), 0f);
                body.rebuilt(fixture.cloth);
            }

            // what a teleport asked for does when it is left alone: the next frame is one
            renderer.forceClothNextUpdateTeleport();
            body.frame();
            assertEq(
                    helper,
                    "a teleport asked for and left: the frame is one",
                    ClothSimulation.TeleportMode.TELEPORT,
                    body.cloth().simulation().lastTeleportMode());
            body.frame();
            assertEq(
                    helper,
                    "and only that frame",
                    ClothSimulation.TeleportMode.NONE,
                    body.cloth().simulation().lastTeleportMode());
            renderer.forceClothNextUpdateTeleport();
            assertEq(
                    helper,
                    "⭐ a teleport asked for",
                    ClothSimulation.TeleportMode.TELEPORT,
                    renderer.clothTeleportMode());
            renderer.resetClothTeleportMode();
            assertEq(helper, "and taken back", ClothSimulation.TeleportMode.NONE, renderer.clothTeleportMode());
            body.frame();
            assertEq(
                    helper,
                    "⭐ so the frame is not one",
                    ClothSimulation.TeleportMode.NONE,
                    body.cloth().simulation().lastTeleportMode());

            renderer.setDisableClothSimulation(true);
            body.frame();
            assertTrue(
                    helper,
                    "⭐ held still, its part drawn as skinned",
                    !body.cloth().hasResult());
            renderer.setDisableClothSimulation(false);
            body.frame();
            assertTrue(helper, "simulated again", body.cloth().hasResult());
            assertEq(
                    helper,
                    "from rest",
                    ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                    body.cloth().simulation().lastTeleportMode());

            ClothSimulation first = body.cloth().simulation();
            renderer.recreateClothingActors();
            body.frame();
            ClothSimulation second = body.cloth().simulation();
            assertTrue(helper, "⭐ recreated: a new simulation", second != null && second != first);
            assertEq(helper, "with what is set on it", 5f, second.teleportDistanceThreshold(), 0f);

            renderer.setAllowClothActors(false);
            body.frame();
            assertTrue(
                    helper,
                    "not allowed, one already made goes on",
                    body.cloth().simulation() == second);
            renderer.recreateClothingActors();
            body.frames(2);
            assertTrue(
                    helper,
                    "⭐ recreated while not allowed: none made",
                    body.cloth().simulation() == null && !body.cloth().hasResult());
            renderer.setAllowClothActors(true);
            body.frames(2);
            assertTrue(helper, "allowed again, it is made", body.cloth().hasResult());
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * Another renderer's physics asset as colliders too: a sheet on a body with none of its own, given a second body's
     * renderer standing in the same place with the capsule asset, is pushed out of the capsule as the body wearing the
     * capsule itself is (see {@link #aCapsuleOnTheBodyPushesTheCapeOut}); the source outlives a rebuild, and once
     * removed there is nothing to push it.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void anotherRenderersPhysicsAssetPushesTheClothToo(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body worn = fixture.give(helper, null, null);
            Body armour = fixture.give(helper, null, null);
            worn.renderer().addClothCollisionSource(armour.renderer(), fixture.capsule);
            worn.renderer().addClothCollisionSource(armour.renderer(), fixture.capsule);
            assertEq(helper, "the same pair once", 1, worn.renderer().clothCollisionSourceCount());
            worn.frames(45);
            assertEq(
                    helper,
                    "⭐ its capsule is one of the cloth's colliders",
                    1,
                    worn.cloth().simulation().colliders().count());
            float pushed = middleZ(worn.cloth().positions(), 3);
            assertTrue(helper, "⭐ and pushes the sheet out of it (radius 0.3): " + pushed, pushed > 0.29f);

            worn.rebuilt(fixture.cloth);
            worn.frames(2);
            assertEq(
                    helper,
                    "built anew, it is still there",
                    1,
                    worn.cloth().simulation().colliders().count());

            worn.renderer().removeClothCollisionSources(armour.renderer());
            worn.frame();
            assertEq(
                    helper,
                    "⭐ removed, no colliders",
                    0,
                    worn.cloth().simulation().colliders().count());
            worn.renderer().addClothCollisionSource(armour.renderer(), fixture.capsule);
            worn.renderer().resetClothCollisionSources();
            assertEq(helper, "reset: none", 0, worn.renderer().clothCollisionSourceCount());
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * A collision source whose body is gone is not collided with where its bones were left, and is let go of — as
     * Unreal's weak pointer to the other component does: the second body's renderer, its capsule pushing the sheet, is
     * taken down with its pig, and the next frame the cloth has no colliders and the source is gone from the list.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aCollisionSourceWhoseBodyIsGoneIsLetGoOf(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body worn = fixture.give(helper, null, null);
            Body armour = fixture.give(helper, null, null);
            worn.renderer().addClothCollisionSource(armour.renderer(), fixture.capsule);
            worn.frames(3);
            assertEq(
                    helper,
                    "its capsule is one of the cloth's colliders while its body stands",
                    1,
                    worn.cloth().simulation().colliders().count());
            armour.pig().discard();
            ESLevelRuntime.prune(helper.getLevel());
            assertTrue(
                    helper,
                    "its renderer was taken down with its body",
                    armour.renderer().isDestroyed());
            worn.frame();
            assertEq(
                    helper,
                    "⭐ nothing collided with of a body that is gone",
                    0,
                    worn.cloth().simulation().colliders().count());
            assertEq(helper, "⭐ and the source let go of", 0, worn.renderer().clothCollisionSourceCount());
            assertTrue(helper, "every particle is a number", finite(worn.cloth().positions()));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * Leaving a world or importing a mesh over lets go of every cloth build kept for sharing; a build on its way then is
     * let go of as it finishes, nothing of it kept, and the body that asked for it asks again and runs — not taken for a
     * cloth refused. The build is held from finishing until the clear has happened, so the order is the same every run.
     */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aBuildLetGoOfAsItFinishesIsAskedForAgain(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            Fixture fixture = new Fixture(false);
            Body body = fixture.give(helper, null, null);
            assertTrue(helper, "running to start with", body.cloth().hasResult());
            assertTrue(helper, "its build kept for sharing", ClothBuilds.keptCount() > 0);
            ClothBuilds.clear();
            assertEq(helper, "⭐ cleared, none kept", 0, ClothBuilds.keptCount());
            body.renderer().setCloth("");
            body.renderer().setCloth(fixture.cloth);
            // the frame asks for the build anew; it cannot finish before the clear while this is held
            synchronized (ClothBuilds.class) {
                body.source().updateFrame(DT);
                ClothBuilds.clear();
            }
            ClothBuilds.awaitIdle();
            body.source().evaluateFrame();
            body.source().afterFrame(DT);
            assertEq(helper, "⭐ the late build was not kept", 0, ClothBuilds.keptCount());
            assertTrue(
                    helper,
                    "nothing of it to draw",
                    body.cloth() == null || !body.cloth().hasResult());
            body.started();
            assertTrue(
                    helper,
                    "⭐ asked for again, and running",
                    body.cloth() != null && body.cloth().hasResult());
            assertEq(helper, "not taken for a refused cloth", 0, log.warnings("is left off the mesh"));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * The wind source's Inspector notes a directional wind on a body's prefab — one that blows the whole world and turns
     * with the body: on a pig's tree, and in a document whose prefab has a movement component. Not on a prop carried by
     * a studio body, which is no living one, nor in a document without a mover; and never for a point wind. The sources
     * are switched off, so none blows the level.
     */
    @GameTest(template = "empty", batch = "es_wind_on_a_body")
    @PrefixGameTestTemplate(false)
    public static void aDirectionalWindIsNotedOnABodyOnly(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        StudioEntity carrier = ESEntities.STUDIO_ENTITY.get().create(helper.getLevel());
        PrefabInstance onPig = null, onProp = null;
        try {
            assertTrue(helper, "a studio body to carry the prop", carrier != null);
            WindSourceComponent bodyWind = switchedOff();
            onPig = PrefabInstance.in(ESAssets.NONE).host(pig).adopt(bodyWind.owner());
            WindSourceComponent propWind = switchedOff();
            onProp = PrefabInstance.in(ESAssets.NONE).host(carrier).adopt(propWind.owner());
            assertTrue(helper, "the prop's tree has its carrier, as a scene prop's does", onProp.host() == carrier);
            assertTrue(helper, "and neither is in the level's sources", !bodyWind.isRegistered());
            assertTrue(helper, "⭐ directional on a living body: noted", bodyWind.isDirectionalOnABody());
            assertTrue(helper, "⭐ on a prop: not", !propWind.isDirectionalOnABody());
            bodyWind.setWindType(WindSourceType.POINT);
            assertTrue(helper, "⭐ a point wind on the body: not", !bodyWind.isDirectionalOnABody());

            // documents, on no entity: a prefab that moves by itself is a body
            ESObject character = new ESObject("character");
            character.addComponent(new CharacterMovementComponent());
            WindSourceComponent carried = switchedOff();
            character.addChild(carried.owner());
            assertTrue(helper, "⭐ in a document with a mover: noted", carried.isDirectionalOnABody());
            WindSourceComponent standing = switchedOff();
            ESObject prop = new ESObject("prop");
            prop.addChild(standing.owner());
            assertTrue(helper, "⭐ in one without: not", !standing.isDirectionalOnABody());
        } finally {
            if (onPig != null) {
                onPig.destroy();
            }
            if (onProp != null) {
                onProp.destroy();
            }
            pig.discard();
            if (carrier != null) {
                carrier.discard();
            }
        }
        helper.succeed();
    }

    /** A directional wind source, switched off, on an object of its own. */
    private static WindSourceComponent switchedOff() {
        ESObject object = new ESObject("wind");
        WindSourceComponent wind = object.addComponent(new WindSourceComponent());
        wind.setEnabled(false);
        return wind;
    }

    /**
     * A directional wind carried by a body (a pig wearing it) blows every cloth in the level along its forward: switched
     * off it blows nothing and is out of the level's sources, switched on the sheet streams back as hard as its speed,
     * and once the body carrying it is gone the source is gone with it.
     *
     * <p>The carrier faces west (yaw 90): its tree's forward, +Z, is the body's back, so the wind blows east, along the
     * level's +X — written out here rather than worked out the way the wind is, so a turn the wind got wrong would show.
     * The sheet's body faces west too, so the wind meets the sheet face on.
     */
    @GameTest(template = "empty", batch = "es_cloth_directional_wind")
    @PrefixGameTestTemplate(false)
    public static void aDirectionalWindOnABodyBlowsWhileItIsOnAndGoesWithTheBody(GameTestHelper helper) {
        try (LogWatch log = new LogWatch()) {
            buildFloor(helper);
            Pig carrier = pig(helper, new BlockPos(4, 2, 4));
            face(carrier, 90f);
            int levelHad = WindSources.count(helper.getLevel());
            // First: giving a body installs the side's library, and the sheet's is the one that must stand after. The
            // prefab is served and instantiated from what it is saved as: its speed comes with it.
            PrefabInstance carried = MoverPrefabs.giveBody(carrier, ESMountFlags.CONTROL_ONLY, ESAssets.NONE, () -> {
                ESObject root = new ESObject("breeze");
                root.addComponent(new WindSourceComponent()).setSpeed(8);
                return root;
            });
            try {
                WindSourceComponent[] breeze = {
                    carried == null ? null : carried.root().getComponent(WindSourceComponent.class)
                };
                assertTrue(helper, "the carrier got its tree, its wind in it", breeze[0] != null);
                assertEq(helper, "as it was made", 8f, breeze[0].speed(), 0f);
                Fixture fixture = new Fixture(false);
                Body body = fixture.give(helper, null, null);
                face(body.pig(), 90f);
                body.frames(30);
                assertEq(
                        helper,
                        "the sheet's body faces west too: its back, the way the sheet hangs, is east",
                        0f,
                        backOf(body).distance(1, 0, 0),
                        1e-4f);
                int before = levelHad;
                assertTrue(helper, "⭐ on a body, it is in the level's sources", breeze[0].isRegistered());
                assertEq(helper, "one more of them", levelHad + 1, WindSources.count(helper.getLevel()));

                breeze[0].setEnabled(false);
                assertTrue(helper, "⭐ switched off, it is not", !breeze[0].isRegistered());
                assertEq(
                        helper,
                        "and the level holds as many as before it",
                        before,
                        WindSources.count(helper.getLevel()));
                body.frames(90);
                assertEq(
                        helper,
                        "the sheet is in still air",
                        0f,
                        body.cloth().simulation().wind().length(),
                        1e-6f);
                float still = meanAlong(body.cloth().positions(), 2);

                breeze[0].setEnabled(true);
                body.frames(90);
                // a body facing west has its back to the east: the carrier's forward, at 8 blocks a second
                Vector3f expected = new Vector3f(8, 0, 0);
                assertEq(
                        helper,
                        "⭐ switched on, the wind is along its forward at its speed, whatever its strength: "
                                + body.cloth().simulation().wind(),
                        0f,
                        body.cloth().simulation().wind().distance(expected),
                        1e-3f);
                float blown = meanAlong(body.cloth().positions(), 2);
                assertTrue(
                        helper,
                        "⭐ the sheet streams back: " + blown + " behind, " + still + " in still air",
                        blown > still + 0.05f);

                carrier.discard();
                ESLevelRuntime.prune(helper.getLevel());
                assertTrue(
                        helper, "⭐ its body gone, the source is out of the level's sources", !breeze[0].isRegistered());
                assertEq(helper, "as many as before it", before, WindSources.count(helper.getLevel()));
                body.frame();
                assertEq(
                        helper,
                        "and the air is still again",
                        0f,
                        body.cloth().simulation().wind().length(),
                        1e-6f);
                log.assertNoErrors(helper);
            } finally {
                // taken away whatever failed: an 8 blocks a second wind left in the level blows every later test
                if (!carrier.isRemoved()) {
                    carrier.discard();
                    ESLevelRuntime.prune(helper.getLevel());
                }
            }
        }
        helper.succeed();
    }

    /** A wind source's settings are saved with its prefab and read back as they were. */
    @GameTest(template = "empty", batch = "es_cloth")
    @PrefixGameTestTemplate(false)
    public static void aWindSourceSavesItsSettings(GameTestHelper helper) {
        assertTrue(helper, "the kind is registered", ESComponents.of(WindSourceComponent.TYPE) != null);
        WindSourceComponent made = (WindSourceComponent) ESComponents.create(WindSourceComponent.TYPE);
        assertEq(helper, "UE's strength to start with", 0.1f, made.strength(), 0f);
        assertEq(helper, "and speed", 0.1f, made.speed(), 0f);
        assertEq(helper, "and gusts", 0.2f, made.maximumGustAmount(), 0f);
        made.setWindType(WindSourceType.POINT);
        made.setStrength(0.7f);
        made.setSpeed(3.5f);
        made.setMinimumGustAmount(0.25f);
        made.setMaximumGustAmount(0.5f);
        made.setRadius(12);
        WindSourceComponent read = (WindSourceComponent) ESComponents.create(WindSourceComponent.TYPE);
        read.deserialize(made.serialize());
        assertEq(helper, "⭐ the type", WindSourceType.POINT, read.windType());
        assertEq(helper, "the strength", 0.7f, read.strength(), 0f);
        assertEq(helper, "the speed", 3.5f, read.speed(), 0f);
        assertEq(helper, "the gusts", 0.25f, read.minimumGustAmount(), 0f);
        assertEq(helper, "and", 0.5f, read.maximumGustAmount(), 0f);
        assertEq(helper, "the radius", 12f, read.radius(), 0f);

        // read back into the fields as saved, past the setters: what they keep out is kept out of a saved one too
        CompoundTag bad = made.serialize();
        assertTrue(
                helper,
                "the settings are saved under their names",
                bad.contains("strength")
                        && bad.contains("speed")
                        && bad.contains("minGustAmount")
                        && bad.contains("maxGustAmount"));
        bad.putFloat("strength", -2f);
        bad.putFloat("speed", Float.NaN);
        bad.putFloat("minGustAmount", Float.POSITIVE_INFINITY);
        bad.putFloat("maxGustAmount", Float.NaN);
        WindSourceComponent kept = (WindSourceComponent) ESComponents.create(WindSourceComponent.TYPE);
        kept.deserialize(bad);
        assertEq(helper, "⭐ a strength saved below 0 is read as 0", 0f, kept.strength(), 0f);
        assertEq(helper, "⭐ a speed saved as no number is read as 0", 0f, kept.speed(), 0f);
        assertEq(helper, "and the gusts", 0f, kept.minimumGustAmount() + kept.maximumGustAmount(), 0f);
        assertEq(helper, "the rest as saved", 12f, kept.radius(), 0f);
        helper.succeed();
    }

    /** Turns a pig to face {@code yaw}, head and body, with nothing to interpolate from. */
    private static void face(Pig pig, float yaw) {
        pig.setYRot(yaw);
        pig.setYBodyRot(yaw);
        pig.setYHeadRot(yaw);
        pig.yBodyRotO = yaw;
        pig.yRotO = yaw;
        pig.yHeadRotO = yaw;
    }

    /** The tree's +Z in the level: the way the sheet hangs off the body. */
    private static Vector3f backOf(Body body) {
        return body.renderer()
                .owner()
                .tree()
                .hostToWorld(new Matrix4f(), 1f)
                .transformDirection(new Vector3f(0, 0, 1))
                .normalize();
    }

    private static float meanAlong(float[] at, int axis) {
        float sum = 0;
        for (int i = axis; i < at.length; i += 3) {
            sum += at[i];
        }
        return sum / (at.length / 3f);
    }

    /** Bytes a thousand frames of a body allocate on this thread, after three hundred to warm up. */
    private static long allocated(com.sun.management.ThreadMXBean threads, Body body) {
        body.frames(300);
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        body.frames(1000);
        return threads.getThreadAllocatedBytes(id) - before;
    }

    // ---- the body ----

    record Body(Pig pig, AnimationComponent source, SkinnedMeshRendererComponent renderer) {

        @Nullable
        ClothInstance cloth() {
            return renderer.clothInstance();
        }

        /**
         * One drawn frame: the render thread's half, the worker's, the frame's end. A cloth build it asked for is
         * waited out, so the next frame starts the cloth, every run alike.
         */
        void frame() {
            source.updateFrame(DT);
            ClothBuilds.awaitIdle();
            source.evaluateFrame();
            source.afterFrame(DT);
        }

        /** Frames until the cloth runs — the first asks for its build, the next starts it — or a few, if it never does. */
        Body started() {
            for (int i = 0; i < 4 && (cloth() == null || !cloth().hasResult()); i++) {
                frame();
            }
            return this;
        }

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                frame();
            }
        }

        /** Its cloth taken off and put back on: a new simulation, built from the asset, running. */
        Body rebuilt(String clothRef) {
            renderer.setCloth("");
            renderer.setCloth(clothRef);
            return started();
        }
    }

    static final class Fixture {

        final String prefix = "cloth_test_" + fixtures++ + "_";
        final String skeleton = prefix + "skeleton";
        final String mesh = prefix + "mesh";
        final String cloth = prefix + "cloth";
        final String otherMesh = prefix + "other_mesh";
        final String otherCloth = prefix + "other_cloth";
        final String staleCloth = prefix + "stale_cloth";
        final String capsule = prefix + "capsule";
        final String walkClip = prefix + "walk";
        final String swayClip = prefix + "sway";
        final Mesh sheet;
        final ESAssets library;

        Fixture(boolean horizontal) {
            sheet = sheet(mesh, horizontal, 0.6f);
            Mesh other = sheet(otherMesh, horizontal, 0.6f);
            Mesh narrower = sheet(mesh, horizontal, 0.5f);
            library = ESAssets.builder()
                    .put(ESAssetKinds.SKELETON, skeleton, skeleton())
                    .put(ESAssetKinds.MESH, mesh, sheet)
                    .put(ESAssetKinds.MESH, otherMesh, other)
                    .put(ESAssetKinds.CLOTH, cloth, pinnedTopRow(mesh, sheet))
                    .put(ESAssetKinds.CLOTH, otherCloth, pinnedTopRow(otherMesh, other))
                    // named for this mesh, painted on one a little narrower: what an import that changed it leaves
                    .put(ESAssetKinds.CLOTH, staleCloth, pinnedTopRow(mesh, narrower))
                    .put(ESAssetKinds.PHYSICS_ASSET, capsule, capsule())
                    .put(ESAssetKinds.CLIP, walkClip, walk())
                    .put(ESAssetKinds.CLIP, swayClip, sway())
                    .build();
        }

        Body give(GameTestHelper helper, @Nullable String clip, @Nullable String physics) {
            return give(helper, clip, physics, cloth);
        }

        Body give(GameTestHelper helper, @Nullable String clip, @Nullable String physics, String clothRef) {
            return give(helper, clip, physics, clothRef, new Vector3f());
        }

        /** @param drawnAt where the renderer's object stands under the root: the skinned mesh is drawn from the root */
        Body give(
                GameTestHelper helper,
                @Nullable String clip,
                @Nullable String physics,
                String clothRef,
                Vector3f drawnAt) {
            buildFloor(helper);
            Pig pig = pig(helper, new BlockPos(1 + fixtures % 3, 2, 1));
            // facing one way, so two bodies of one fixture are the same body
            pig.setYRot(0f);
            pig.setYBodyRot(0f);
            pig.yBodyRotO = 0f;
            pig.yRotO = 0f;
            PrefabInstance tree = MoverPrefabs.giveBody(
                    pig, ESMountFlags.CONTROL_ONLY, library, () -> tree(clip, physics, clothRef, drawnAt));
            if (tree == null) {
                throw new IllegalStateException("the pig got no body");
            }
            AnimationComponent source = tree.root().getComponent(AnimationComponent.class);
            SkinnedMeshRendererComponent renderer =
                    tree.root().getComponentInChildren(SkinnedMeshRendererComponent.class);
            return new Body(pig, source, renderer).started();
        }

        private ESObject tree(@Nullable String clip, @Nullable String physics, String clothRef, Vector3f drawnAt) {
            Skeleton rig = skeleton();
            ESObject root = new ESObject("cloth_body");
            ESObject[] bones = new ESObject[rig.jointCount()];
            LocalPose bind = new LocalPose(rig.jointCount());
            rig.copyBindPoseTo(bind);
            for (int i = 0; i < bones.length; i++) {
                bones[i] = new ESObject(rig.joint(i).name());
                bones[i].transform().localPosition(bind.getTranslation(i, new Vector3f()));
                int parent = rig.joint(i).parent();
                (parent < 0 ? root : bones[parent]).addChild(bones[i]);
            }
            ESObject drawn = new ESObject("cape");
            drawn.transform().localPosition(new Vector3f(drawnAt));
            root.addChild(drawn);
            SkinnedMeshRendererComponent renderer = drawn.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(mesh);
            renderer.setRootBone(bones[0]);
            renderer.setBones(bones);
            renderer.setCloth(clothRef);
            AnimationComponent source = new AnimationComponent();
            source.setSkeletonRef(skeleton);
            if (clip != null) {
                source.setClipName(clip);
            }
            if (physics != null) {
                source.setPhysicsAssetRef(AssetRef.of(physics));
            }
            source.setRootBone(bones[0]);
            source.setBones(bones);
            root.addComponent(source);
            return root;
        }

        /** Where the animation puts every particle: its rest place skinned by the Body bone as the renderer has it. */
        float[] restInTree(Body body) {
            Matrix4f[] bones = body.renderer().boneMatrices();
            Matrix4f skin = new Matrix4f(bones[1]).mul(sheet.inverseBind(1));
            float[] positions = sheet.submesh(0).positions();
            float[] out = new float[positions.length];
            Vector3f at = new Vector3f();
            for (int i = 0; i < positions.length; i += 3) {
                skin.transformPosition(positions[i], positions[i + 1], positions[i + 2], at);
                out[i] = at.x;
                out[i + 1] = at.y;
                out[i + 2] = at.z;
            }
            return out;
        }
    }

    // ---- the assets ----

    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(2);
        for (int i = 0; i < 2; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setTranslation(1, 0f, BODY_HEIGHT, 0f);
        return new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Body", 0)}, bind);
    }

    /** Sticking straight out backwards from the body, front up; or hanging down its back, front out. */
    private static Mesh sheet(String name, boolean horizontal, float width) {
        Matrix4f place = new Matrix4f().translation(0, TOP, BACK);
        if (horizontal) {
            place.rotateX((float) Math.toRadians(-90));
        }
        SubMesh sheet = GridSheet.build(0, COLUMNS, ROWS, width, 0.8f, place, 1);
        return new Mesh(
                name,
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -BODY_HEIGHT, 0)},
                new SubMesh[] {sheet});
    }

    /** Through the asset API, as an author's code would: the top row held, the rest free a block and a half. */
    private static ClothAsset pinnedTopRow(String meshRef, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(meshRef, mesh, 0, -1);
        asset.config.maxDistance.set(0, 1.5f);
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < maxDistance.length; i++) {
            maxDistance[i] = i < COLUMNS ? 0 : 1;
        }
        return asset;
    }

    /** A capsule of radius 0.3 standing up the Body bone: the hanging sheet, 0.2 behind it, starts inside. */
    private static PhysicsAsset capsule() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = "Body";
        body.shapes.add(PhysicsShape.capsule(0.3f, 0.5f));
        asset.bodies.add(body);
        return asset;
    }

    /** Body half a block along +X and a fifth of one up, over a second, once. */
    private static Clip walk() {
        Track move =
                new Track("Body", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.25f}, new float[] {
                    0f, BODY_HEIGHT, 0f, 0.5f, BODY_HEIGHT + 0.2f, 0f
                });
        return new Clip("walk", 0.25f, false, new Track[] {move}, Clip.NO_NOTIFIES, null);
    }

    /** Body to and fro a third of a block, once a second, for good. */
    private static Clip sway() {
        Track move =
                new Track("Body", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.5f, 1f}, new float[] {
                    0f, BODY_HEIGHT, 0f, 0.3f, BODY_HEIGHT, 0f, 0f, BODY_HEIGHT, 0f
                });
        return new Clip("sway", 1f, true, new Track[] {move}, Clip.NO_NOTIFIES, null);
    }

    // ---- reading it ----

    private static int vertex(int row, int column) {
        return GridSheet.vertex(COLUMNS, row, column);
    }

    /** The furthest a row's particles are from where they should be. */
    private static float worstRow(float[] at, float[] expected, int row) {
        float worst = 0;
        for (int column = 0; column < COLUMNS; column++) {
            int i = 3 * vertex(row, column);
            worst = Math.max(worst, distance(at, expected, i));
        }
        return worst;
    }

    private static float worst(float[] at, float[] expected) {
        float worst = 0;
        for (int i = 0; i < at.length; i += 3) {
            worst = Math.max(worst, distance(at, expected, i));
        }
        return worst;
    }

    private static float distance(float[] a, float[] b, int i) {
        float x = a[i] - b[i], y = a[i + 1] - b[i + 1], z = a[i + 2] - b[i + 2];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * The nearest the middle column comes to the body along +Z, from {@code fromRow} down: the edges stand off the
     * capsule's round side and are never inside it.
     */
    private static float middleZ(float[] at, int fromRow) {
        float min = Float.MAX_VALUE;
        for (int row = fromRow; row < ROWS; row++) {
            min = Math.min(min, at[3 * vertex(row, COLUMNS / 2) + 2]);
        }
        return min;
    }

    private static boolean finite(float[] values) {
        for (float value : values) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    /**
     * What was logged while a test ran: its errors fail it, its warnings it may count. The tests here run their frames
     * inside one call, so what was written in between is theirs.
     */
    static final class LogWatch implements AutoCloseable {

        private final List<String> errors = new CopyOnWriteArrayList<>();
        private final List<String> warnings = new CopyOnWriteArrayList<>();
        private final AbstractAppender appender;

        LogWatch() {
            appender = new AbstractAppender("EsClothLogWatch", null, null, true, Property.EMPTY_ARRAY) {
                @Override
                public void append(LogEvent event) {
                    String message = event.getMessage().getFormattedMessage();
                    if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                        errors.add(event.getLoggerName() + ": " + message);
                    } else if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                        warnings.add(message);
                    }
                }
            };
            appender.start();
            LoggerContext context = (LoggerContext) LogManager.getContext(false);
            Configuration configuration = context.getConfiguration();
            configuration.addAppender(appender);
            configuration.getRootLogger().addAppender(appender, Level.WARN, null);
            context.updateLoggers();
        }

        int warnings(String containing) {
            int count = 0;
            for (String warning : warnings) {
                if (warning.contains(containing)) {
                    count++;
                }
            }
            return count;
        }

        void assertNoErrors(GameTestHelper helper) {
            assertTrue(helper, "no error was logged while the cloth ran: " + errors, errors.isEmpty());
        }

        @Override
        public void close() {
            LoggerContext context = (LoggerContext) LogManager.getContext(false);
            Configuration configuration = context.getConfiguration();
            configuration.getRootLogger().removeAppender(appender.getName());
            configuration.getAppenders().remove(appender.getName());
            context.updateLoggers();
            appender.stop();
        }
    }
}
