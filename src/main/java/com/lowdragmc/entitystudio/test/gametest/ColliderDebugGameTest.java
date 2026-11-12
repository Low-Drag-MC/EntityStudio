package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot.Other;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.OutOfWorld;
import com.lowdragmc.entitystudio.runtime.collision.ColliderReading;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The debugger's collider reading</b> — {@link ColliderReading}, taken off a volume on a real body in a real
 * level: whether it is on and why, whether it is in the world and why not, what it overlaps and ignores.
 *
 * <p>A GameTest for the reason {@code ColliderGameTest} is one: the reasons a volume is out of the world are
 * decided by its tick against a pose, a body and a collision world, and a unit test would be testing stubs of
 * all three. What the debugger then says of a reading is {@code ColliderDebuggerTest}'s.
 *
 * <p>⚠️ The ones that need a query skip without the natives, as {@code ColliderGameTest}'s do — except the first,
 * because "no backend" is itself a reason a reading has to give.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ColliderDebugGameTest {

    private static final String BATCH = "collider_debug";

    private ColliderDebugGameTest() {}

    private static void ticks(int n, Entity... entities) {
        for (int i = 0; i < n; i++) {
            for (Entity entity : entities) {
                ESGameTestHelpers.tick(entity);
            }
        }
    }

    private static ColliderDebugSnapshot reading(ColliderComponent volume) {
        return ColliderReading.INSTANCE.read(volume);
    }

    /**
     * What a list says of one entity — the batch's scenes stand a few blocks apart, and a volume of the next one
     * in reach is listed as truly as the ones asserted ({@code OverlapEventsGameTest.naming}).
     */
    private static List<Other> of(List<Other> listed, Entity entity) {
        List<Other> kept = new ArrayList<>();
        for (Other other : listed) {
            if (other.entityId() == entity.getId()) {
                kept.add(other);
            }
        }
        return kept;
    }

    private static boolean lists(List<Other> listed, Entity entity, String part) {
        for (Other other : listed) {
            if (other.entityId() == entity.getId() && other.part().equals(part)) {
                return true;
            }
        }
        return false;
    }

    /** An overlap-everything sphere that reports — so it pairs with a body and with another one of itself. */
    private static void overlapsEverything(ColliderComponent volume) {
        volume.setProfile(CollisionProfiles.OVERLAP_ALL);
        volume.setGenerateOverlapEvents(true);
        volume.shape().radius = 1.0f;
    }

    /**
     * ⭐ A hurt box as authored: its profile and type, on by its own switch, reporting nothing, in the world —
     * or, on a machine with no collision backend (a supported state, doc 41 §3.4), out of it and saying so.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReadingNamesTheProfileAndSaysItIsOn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = ColliderGameTest.mounted(helper, pig, c -> {});
        ticks(2, pig);

        ColliderDebugSnapshot read = reading(collider);
        assertEq(helper, "its profile", CollisionProfiles.HURT_BOX, read.profile());
        assertEq(helper, "its type", CollisionChannels.HURT_ID, read.objectType());
        assertTrue(
                helper,
                "its shape and size, as placed: " + read.shape(),
                read.shape().startsWith("sphere, radius "));
        assertTrue(helper, "on, by its own switch", read.on() && read.switchedOn() && !read.borrowed());
        assertEq(helper, "nothing borrows it", 0, read.leases());
        assertTrue(
                helper, "a hurt box reports no overlaps, so notices none", !read.overlapEvents() && !read.noticing());
        assertEq(helper, "and has never begun one", -1, read.beganAgo());
        if (!CollisionWorld.isAvailable()) {
            assertEq(helper, "no backend here, and it says so", OutOfWorld.NO_BACKEND.why(), read.outOfWorld());
            helper.succeed();
            return;
        }
        assertTrue(helper, "in the world: " + read.outOfWorld(), read.inWorld());
        assertTrue(helper, "as the component says", collider.isInWorld() && collider.outOfWorld() == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A blade an attack window borrows reads as borrowed</b> — on, with its switch still off and its
     * profile untouched — and a write during the borrow reads as overruling it. "On" alone is what a blade that
     * hits outside its window would say too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBorrowedBladeIsReadAsBorrowed(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent blade =
                ColliderGameTest.mounted(helper, pig, c -> c.setProfile(CollisionProfiles.ATTACK_VOLUME));
        ticks(2, pig);

        ColliderDebugSnapshot off = reading(blade);
        assertTrue(helper, "a blade's profile leaves it off", !off.on() && !off.switchedOn());
        assertTrue(helper, "and so out of the world", !off.inWorld());
        if (CollisionWorld.isAvailable()) {
            assertEq(helper, "because it is switched off", OutOfWorld.SWITCHED_OFF.why(), off.outOfWorld());
        }

        CollisionLease lease = blade.lease();
        try {
            ticks(1, pig);
            ColliderDebugSnapshot lit = reading(blade);
            assertTrue(helper, "borrowed, it is on", lit.on());
            assertTrue(helper, "and on only because it is borrowed", lit.borrowed());
            assertEq(helper, "by one lease", 1, lit.leases());
            assertTrue(helper, "its switch untouched", !lit.switchedOn() && !lit.overridden());
            assertEq(
                    helper,
                    "and still on its profile — borrowing writes nothing",
                    CollisionProfiles.ATTACK_VOLUME,
                    lit.profile());
            if (CollisionWorld.isAvailable()) {
                assertTrue(helper, "in the world while it is lit: " + lit.outOfWorld(), lit.inWorld());
            }

            blade.setCollisionEnabled(false);
            ColliderDebugSnapshot overruled = reading(blade);
            assertTrue(
                    helper,
                    "a write during the borrow overrules it",
                    !overruled.on() && overruled.overridden() && overruled.leases() == 1);
            assertEq(
                    helper,
                    "and takes it out at once, saying why",
                    OutOfWorld.SWITCHED_OFF.why(),
                    overruled.outOfWorld());
        } finally {
            lease.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>What a volume holds is listed</b>: another entity's body and that entity's volume, each by what it
     * is — and an entity it is told to ignore leaves the first list for the second.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAVolumeOverlapsAndIgnoresIsListed(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig carrier = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent watcher =
                ColliderGameTest.mounted(helper, carrier, ColliderDebugGameTest::overlapsEverything);
        ColliderComponent carried = ColliderGameTest.mounted(helper, walker, ColliderDebugGameTest::overlapsEverything);
        String part = ColliderComponent.nameOf(carried);
        ticks(3, carrier, walker);
        assertTrue(
                helper,
                "apart, nothing of the walker's",
                of(reading(watcher).overlaps(), walker).isEmpty());

        walker.moveTo(carrier.getX(), carrier.getY(), carrier.getZ() + 0.5);
        ticks(3, carrier, walker);
        ColliderDebugSnapshot inside = reading(watcher);
        assertTrue(helper, "it is noticing", inside.noticing());
        List<Other> walkers = of(inside.overlaps(), walker);
        assertTrue(helper, "the walker's body is listed: " + inside.overlaps(), lists(walkers, walker, ""));
        assertTrue(
                helper,
                "and its volume, by the object carrying it: " + inside.overlaps(),
                lists(walkers, walker, part));
        assertTrue(helper, "each named: " + walkers, walkers.stream().noneMatch(other -> other.entity()
                .isEmpty()));
        assertTrue(helper, "and all counted: " + inside.overlapCount(), inside.overlapCount() >= walkers.size());
        assertTrue(helper, "the begin was noted: " + inside.beganAgo(), inside.beganAgo() >= 0);

        watcher.ignoreWhenOverlapping(walker, true);
        ColliderDebugSnapshot ignoring = reading(watcher);
        assertTrue(
                helper,
                "ignoring the walker ends its pairs at once: " + ignoring.overlaps(),
                of(ignoring.overlaps(), walker).isEmpty());
        assertTrue(helper, "and lists it as ignored: " + ignoring.ignored(), lists(ignoring.ignored(), walker, ""));
        assertEq(helper, "the one thing ignored", 1, ignoring.ignoredCount());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Out of the world, and why</b> — switched off, on a bone nothing poses (a dedicated server's every
     * joint outside a montage window), its body taking no part — and back in, with nothing to say, when the
     * reason goes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeOutOfTheWorldSaysWhy(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = ColliderGameTest.mounted(helper, pig, c -> {});
        ticks(2, pig);
        assertEq(helper, "in the world to begin with", "", reading(collider).outOfWorld());

        collider.setCollisionEnabled(false);
        assertEq(
                helper,
                "switched off, out at once — and why",
                OutOfWorld.SWITCHED_OFF.why(),
                reading(collider).outOfWorld());
        ticks(1, pig);
        assertEq(
                helper,
                "and still why a tick later",
                OutOfWorld.SWITCHED_OFF.why(),
                reading(collider).outOfWorld());
        collider.setCollisionEnabled(true);
        ticks(1, pig);
        assertEq(helper, "on again, in again", "", reading(collider).outOfWorld());

        ESObject carrier = collider.owner();
        carrier.transform().bindToJoint(new UnposedRig(), 0);
        try {
            ticks(1, pig);
            ColliderDebugSnapshot unposed = reading(collider);
            assertEq(helper, "on a bone with no pose: out, and why", OutOfWorld.NO_POSE.why(), unposed.outOfWorld());
            assertTrue(helper, "while it is on — which is what makes that worth a colour", unposed.on());
            assertEq(helper, "riding the joint it is bound to", carrier.name(), unposed.bone());
            assertEq(helper, "as the component says", OutOfWorld.NO_POSE, collider.outOfWorld());
        } finally {
            carrier.transform().bindToJoint(null, -1);
        }
        ticks(1, pig);
        assertEq(helper, "unbound, in again", "", reading(collider).outOfWorld());

        Body.of(pig).setCollisionEnabled(false);
        try {
            ticks(1, pig);
            assertEq(
                    helper,
                    "its body taking no part: out, and why",
                    OutOfWorld.BODY_OFF.why(),
                    reading(collider).outOfWorld());
        } finally {
            Body.of(pig).setCollisionEnabled(true);
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>Fifteen fields written by hand</b> — {@code StreamCodec.composite} stops at six — through the
     * envelope the server sends, found by the address the client watches. A borrowed blade ignoring a pig, so the
     * lists and the counts have something in them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReadingSurvivesTheWire(GameTestHelper helper) {
        // ⚠️ asked, not done here: registering it in the test passed with the bootstrap line gone
        assertTrue(
                helper,
                "the common setup registers the collider's reading",
                ComponentReadings.byId(ColliderReading.INSTANCE.id()) == ColliderReading.INSTANCE);
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig ignored = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 4));
        ColliderComponent blade =
                ColliderGameTest.mounted(helper, pig, c -> c.setProfile(CollisionProfiles.ATTACK_VOLUME));
        CollisionLease lease = blade.lease();
        try {
            blade.ignoreWhenOverlapping(ignored, true);
            ticks(2, pig);
            ComponentAddress address = ComponentAddress.of(blade);
            assertTrue(helper, "the blade has an address", address != null);
            List<ComponentReport> read = DebugNetwork.read(helper.getLevel(), List.of(address));
            ColliderDebugSnapshot sent = read.getFirst().get(ColliderReading.INSTANCE);
            assertTrue(
                    helper,
                    "the address reads the collider: "
                            + read.getFirst().readings().keySet(),
                    sent != null);
            assertTrue(
                    helper,
                    "with something in its lists to carry",
                    sent.leases() == 1
                            && sent.ignored().size() == 1
                            && sent.ignored().getFirst().entityId() == ignored.getId());

            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            ComponentReport.STREAM_CODEC.encode(buffer, read.getFirst());
            ComponentReport back = ComponentReport.STREAM_CODEC.decode(buffer);
            assertEq(helper, "the whole reading came back", sent, back.get(ColliderReading.INSTANCE));
            assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        } finally {
            lease.close();
        }
        helper.succeed();
    }

    /** A rig that never poses anything — a dedicated server with {@code ServerPoseEvaluation.NEVER}. */
    private static final class UnposedRig implements IPoseSource {

        @Nullable
        @Override
        public Skeleton poseSkeleton() {
            return null;
        }

        @Nullable
        @Override
        public ModelPose modelPose() {
            return null;
        }

        @Nullable
        @Override
        public ESObject poseRoot() {
            return null;
        }

        @Override
        public int poseVersion() {
            return 0;
        }
    }
}
