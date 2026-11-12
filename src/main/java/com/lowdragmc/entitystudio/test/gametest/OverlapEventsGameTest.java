package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.Overlap;
import com.lowdragmc.entitystudio.runtime.collision.VolumeOverlapEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Overlaps, from both sides</b> — doc 41 §6.1–§6.2: Unreal's component events on both volumes of a
 * pair, its actor events on both entities for the first and the last pair, and the end sent on the
 * spot when one side leaves.
 *
 * <p>Every reading here is taken on a subscription to <b>one</b> object, never on everything in the
 * world: the tests of a batch share one level, and a log of every overlap in it is a log of the
 * neighbours' too.
 */
@GameTestHolder(EntityStudio.MODID)
public final class OverlapEventsGameTest {

    private OverlapEventsGameTest() {}

    private static final String BATCH = "overlap_events";

    /** What subscribers heard, in order: {@code tag+id} / {@code tag-id}, with {@code /Part} for a volume on the other side. */
    private static final class Log implements AutoCloseable {
        final List<String> events = new ArrayList<>();
        private final List<Subscription> subscriptions = new ArrayList<>();

        Log volume(String tag, ColliderComponent volume) {
            subscriptions.add(volume.onBeginOverlap(overlap -> events.add(tag + "+" + describe(overlap))));
            subscriptions.add(volume.onEndOverlap(overlap -> events.add(tag + "-" + describe(overlap))));
            return this;
        }

        /** The entity-level events of {@code entity}. */
        Log body(String tag, Entity entity) {
            subscriptions.add(Body.of(entity).onBeginOverlap(overlap -> events.add(tag + "+" + describe(overlap))));
            subscriptions.add(Body.of(entity).onEndOverlap(overlap -> events.add(tag + "-" + describe(overlap))));
            return this;
        }

        /** The volume-level events of every volume {@code entity} carries. */
        Log components(String tag, Entity entity) {
            subscriptions.add(
                    Body.of(entity).onComponentBeginOverlap(overlap -> events.add(tag + "+" + describe(overlap))));
            subscriptions.add(
                    Body.of(entity).onComponentEndOverlap(overlap -> events.add(tag + "-" + describe(overlap))));
            return this;
        }

        List<String> of(String tag) {
            List<String> out = new ArrayList<>();
            for (String event : events) {
                if (event.startsWith(tag + "+") || event.startsWith(tag + "-")) {
                    out.add(event);
                }
            }
            return out;
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    /**
     * The entries of a log naming one of {@code scene}.
     *
     * <p>⚠️ The batch's scenes stand a few blocks apart, and a volume of the next one within reach of
     * this one's spheres makes a pair as real as the ones asserted — which it did the day one more test
     * joined the batch and moved its neighbours (2026-09-25).
     */
    private static List<String> naming(List<String> log, Entity... scene) {
        List<String> kept = new ArrayList<>();
        for (String entry : log) {
            String id = entry.substring(2).split("/")[0];
            for (Entity entity : scene) {
                if (id.equals(String.valueOf(entity.getId()))) {
                    kept.add(entry);
                    break;
                }
            }
        }
        return kept;
    }

    private static String describe(Overlap overlap) {
        String part = overlap.otherVolume() == null || overlap.otherVolume().owner() == null
                ? ""
                : "/" + overlap.otherVolume().owner().name();
        return overlap.other().getId() + part;
    }

    /** A pig carrying one volume per name, each an overlap-everything sphere with events on, placed by {@code setup}. */
    private static List<ColliderComponent> carrying(GameTestHelper helper, Pig pig, String... names) {
        return carrying(helper, pig, (name, volume) -> {}, names);
    }

    private static List<ColliderComponent> carrying(
            GameTestHelper helper,
            Pig pig,
            java.util.function.BiConsumer<String, ColliderComponent> setup,
            String... names) {
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            for (String name : names) {
                ESObject carrier = new ESObject(name);
                ColliderComponent volume =
                        ColliderComponent.withProfile(CollisionProfiles.OVERLAP_ALL, EsShape.sphere(1.0f), true);
                volume.offset().set(0f, 1f, 0f);
                setup.accept(name, volume);
                carrier.addComponent(volume);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> live = new ArrayList<>();
        for (String name : names) {
            ESObject carrier = tree.root().findByName(name);
            assertTrue(helper, "the tree carries " + name, carrier != null);
            live.add(carrier.getComponent(ColliderComponent.class));
        }
        return live;
    }

    /**
     * For a test about two volumes: they ignore bodies, so the other entity's body — which a volume
     * meets beside its volumes, as Unreal's meets a capsule beside a weapon — is not a second pair.
     */
    private static void volumesOnly(String name, ColliderComponent volume) {
        volume.setResponse(
                com.lowdragmc.entitystudio.core.collision.CollisionChannels.BODY_ID,
                com.lowdragmc.entitystudio.core.collision.ChannelResponse.IGNORE);
    }

    /** A trigger on {@code pig} — the preset: it notices bodies and lit blades, and reports them. */
    private static ColliderComponent trigger(GameTestHelper helper, Pig pig) {
        return ColliderGameTest.mounted(helper, pig, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 1.5f;
            volume.offset().set(0f, 0f, 0f);
            volume.setProfile(CollisionProfiles.TRIGGER);
            volume.setGenerateOverlapEvents(true);
        });
    }

    private static void ticks(int n, Entity... entities) {
        for (int i = 0; i < n; i++) {
            for (Entity entity : entities) {
                ESGameTestHelpers.tick(entity);
            }
        }
    }

    private static boolean unavailable(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return true;
        }
        return false;
    }

    /**
     * ⭐⭐⭐ <b>Both volumes of a pair hear it, once each</b> — Unreal's {@code BeginComponentOverlap}
     * broadcasting on both components ({@code PrimitiveComponent.cpp:4135/4140}).
     *
     * <p>⚠️⚠️ <b>Once</b> is the half that can go wrong. Both volumes report, so both run the overlap
     * query every tick and both find the other — a pipeline that trusted each volume's own list would
     * send every pair twice, and one that recorded the pair on the noticing side only would have the
     * other side begin it again the next tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void bothVolumesOfAPairHearItOnceEach(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig a = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig b = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent left =
                carrying(helper, a, OverlapEventsGameTest::volumesOnly, "Left").get(0);
        ColliderComponent right =
                carrying(helper, b, OverlapEventsGameTest::volumesOnly, "Right").get(0);
        try (Log log = new Log().volume("L", left).volume("R", right)) {
            ticks(3, a, b);
            assertEq(helper, "apart, nothing", List.of(), log.events);

            b.moveTo(a.getX(), a.getY(), a.getZ() + 0.5);
            ticks(3, a, b);
            assertEq(
                    helper,
                    "the left volume heard the right one, once",
                    List.of("L+" + b.getId() + "/Right"),
                    log.of("L"));
            assertEq(
                    helper,
                    "and the right volume heard the left one, once",
                    List.of("R+" + a.getId() + "/Left"),
                    log.of("R"));

            b.moveTo(a.getX() + 7, a.getY(), a.getZ() + 7);
            ticks(3, a, b);
            assertEq(
                    helper,
                    "and both heard it end, once",
                    List.of("L+" + b.getId() + "/Right", "L-" + b.getId() + "/Right"),
                    log.of("L"));
            assertEq(
                    helper,
                    "on the right as well",
                    List.of("R+" + a.getId() + "/Left", "R-" + a.getId() + "/Left"),
                    log.of("R"));
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Entity level: the first pair begins it and the last pair ends it, on both entities</b> —
     * Unreal's {@code OnActorBeginOverlap} / {@code OnActorEndOverlap}, which it sends only when the two
     * actors were not already overlapping and only when they stop entirely
     * ({@code PrimitiveComponent.cpp:4124, 4160–4165, 4219}).
     *
     * <p>⚠️ Two volumes find the walker at once, so a pipeline that sent the entity event per pair
     * would say "began" twice; one that ended it with the first volume to let go would say "ended"
     * while the second volume still has it. The ending volume below is switched off rather than moved,
     * so nothing else changes at that moment.
     *
     * <p>⚠️ And the carrier's two volumes overlap each other: that is a volume-level pair (Unreal's
     * components on one actor do overlap, {@code PrimitiveComponent.cpp:4528}), and never an
     * entity-level one — an entity does not begin overlapping itself.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theFirstPairBeginsTheEntitiesAndTheLastEndsThem(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig carrier = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        // ⚠️ Subscribed on the ENTITY before it carries anything: mounting places the volumes, and
        // their own pair opens with that — a listener added afterwards would find it already open.
        // That the entity's volume-level delegate hears volumes added after it is the other thing
        // this shows.
        try (Log log = new Log().body("C", carrier).body("W", walker).components("V", carrier)) {
            List<ColliderComponent> volumes = carrying(
                    helper,
                    carrier,
                    (name, volume) -> volume.offset().set("Left".equals(name) ? -0.4f : 0.4f, 1f, 0f),
                    "Left",
                    "Right");
            ticks(3, carrier, walker);
            assertEq(
                    helper,
                    "the carrier's own two volumes overlap, as one volume-level begin on each",
                    2,
                    naming(log.of("V"), carrier).size());
            assertTrue(
                    helper,
                    "one on each, naming the other: " + log.of("V"),
                    log.of("V").contains("V+" + carrier.getId() + "/Right")
                            && log.of("V").contains("V+" + carrier.getId() + "/Left"));
            assertEq(
                    helper,
                    "and never as an entity beginning to overlap itself",
                    List.of(),
                    naming(log.of("C"), carrier, walker));

            walker.moveTo(carrier.getX(), carrier.getY(), carrier.getZ() + 0.5);
            ticks(3, carrier, walker);
            assertEq(
                    helper,
                    "both volumes found the walker, and the carrier heard it begin once",
                    List.of("C+" + walker.getId()),
                    naming(log.of("C"), carrier, walker));
            assertEq(
                    helper,
                    "and so did the walker, of the carrier",
                    List.of("W+" + carrier.getId()),
                    naming(log.of("W"), carrier, walker));

            volumes.get(0).setCollisionEnabled(false);
            assertEq(
                    helper,
                    "one volume letting go ends nothing at entity level — the other still has it",
                    List.of("C+" + walker.getId()),
                    naming(log.of("C"), carrier, walker));

            walker.moveTo(carrier.getX() + 7, carrier.getY(), carrier.getZ() + 7);
            ticks(3, carrier, walker);
            assertEq(
                    helper,
                    "the last pair ending ends it for the carrier",
                    List.of("C+" + walker.getId(), "C-" + walker.getId()),
                    naming(log.of("C"), carrier, walker));
            assertEq(
                    helper,
                    "and for the walker",
                    List.of("W+" + carrier.getId(), "W-" + carrier.getId()),
                    naming(log.of("W"), carrier, walker));
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The gate (doc 41 §17.5 C2): a plain Minecraft pig that walks into a trigger is told it
     * did, and told it left</b> — once each, with no volume of its own and nothing of ours on it.
     *
     * <p>⚠️⚠️ This is the half the volume events never had: the trigger knew, and the thing that walked
     * in had no way to. Subscribed on {@code Body.of(pig)}, which is what an addon does for any mob.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlainPigThatWalksIntoATriggerIsToldItDid(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        try (Log log = new Log().body("P", pig).volume("T", trigger)) {
            ticks(3, cloud, pig);
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
            assertEq(
                    helper,
                    "the pig was told it walked into the cloud, once",
                    List.of("P+" + cloud.getId()),
                    log.of("P"));
            assertEq(
                    helper,
                    "and the trigger that it walked in — at its body, so no part",
                    List.of("T+" + pig.getId()),
                    log.of("T"));

            pig.moveTo(cloud.getX() + 7, cloud.getY(), cloud.getZ() + 7);
            ticks(3, cloud, pig);
            assertEq(
                    helper, "and that it left, once", List.of("P+" + cloud.getId(), "P-" + cloud.getId()), log.of("P"));
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An entity leaving the world ends its overlaps on the spot</b> — both halves, without a
     * tick. Unreal ends a destroyed actor's overlaps in its teardown ({@code Actor.cpp:2357–2384}).
     *
     * <p>⚠️ Without it the volume still holds the pair until its next update, and the entity-level
     * count between the two never comes down — so the next thing to walk in from that entity's side
     * would never be "first".
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityLeavingTheWorldEndsItsOverlapsOnTheSpot(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        try (Log log = new Log().body("C", cloud).volume("T", trigger)) {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
            assertEq(helper, "it is inside", List.of("T+" + pig.getId()), log.of("T"));

            int id = pig.getId();
            pig.discard();
            assertEq(
                    helper,
                    "the trigger heard it leave with no tick in between",
                    List.of("T+" + id, "T-" + id),
                    log.of("T"));
            assertEq(helper, "and so did the cloud, at entity level", List.of("C+" + id, "C-" + id), log.of("C"));
            assertTrue(helper, "and holds nothing", trigger.overlapping().isEmpty());
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Switching a body's collision off ends its overlaps on the spot</b> — Unreal's
     * {@code SetActorEnableCollision(false)} ends its components' overlaps where it is called — and
     * nothing begins again while it stays off.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void switchingABodysCollisionOffEndsItsOverlapsOnTheSpot(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        try (Log log = new Log().body("P", pig).volume("T", trigger)) {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
            assertEq(helper, "it is inside", List.of("P+" + cloud.getId()), log.of("P"));

            Body.of(pig).setCollisionEnabled(false);
            assertEq(
                    helper,
                    "the pig heard it end the moment its collision went off",
                    List.of("P+" + cloud.getId(), "P-" + cloud.getId()),
                    log.of("P"));
            assertEq(helper, "and the trigger too", List.of("T+" + pig.getId(), "T-" + pig.getId()), log.of("T"));

            ticks(3, cloud, pig);
            assertEq(
                    helper,
                    "and it does not begin again while the pig's collision is off",
                    List.of("P+" + cloud.getId(), "P-" + cloud.getId()),
                    log.of("P"));
            Body.of(pig).setCollisionEnabled(true);
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>A closed subscription hears nothing more</b> — the other half of subscribing. Beside one
     * left open on the same body, which does hear it: silence alone is also what a dead pipeline says.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClosedSubscriptionHearsNothingMore(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        trigger(helper, cloud);
        List<String> heard = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        Subscription subscription = Body.of(pig)
                .onBeginOverlap(overlap -> heard.add("+" + overlap.other().getId()));
        Subscription open = Body.of(pig)
                .onBeginOverlap(overlap -> kept.add("+" + overlap.other().getId()));
        subscription.close();
        subscription.close(); // twice is harmless
        try {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
        } finally {
            open.close();
        }
        assertEq(helper, "the one left open heard it", List.of("+" + cloud.getId()), kept);
        assertEq(helper, "nothing reached a listener that was taken out", List.of(), heard);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A handler that removes what touched it leaves nothing open</b> — the pickup: a coin's
     * trigger hears a body walk in and takes the coin away, from inside the begin.
     *
     * <p>⚠️⚠️ The pair ends before the entity-level begin would have gone out, and the two entities
     * must end up where they started — not overlapping, and never told they were. Counting the pair
     * after its handlers ran left it counted for good: the coin's begin went out with no end ever to
     * follow, and the removed coin stayed in the level's ledger.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHandlerThatRemovesWhatTouchedItLeavesNothingOpen(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig coin = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig picker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, coin);
        // the log first, so it hears the begin before the pickup's own handler ends the pair from
        // inside it — a delegate tells its listeners in the order they subscribed
        try (Log log = new Log().body("C", coin).body("P", picker).volume("T", trigger)) {
            Subscription pickUp = trigger.onBeginOverlap(overlap -> coin.discard());
            try {
                picker.moveTo(coin.getX(), coin.getY(), coin.getZ());
                ticks(3, coin, picker);
            } finally {
                pickUp.close();
            }
            assertTrue(helper, "the coin was picked up", coin.isRemoved());
            assertEq(
                    helper,
                    "its trigger heard the picker come in, and the pair end with the coin",
                    List.of("T+" + picker.getId(), "T-" + picker.getId()),
                    log.of("T"));
            assertEq(
                    helper,
                    "the picker was never told it overlapped a coin that was gone before anybody asked",
                    List.of(),
                    log.of("P"));
            assertEq(helper, "nor was the coin", List.of(), log.of("C"));
            assertEq(
                    helper,
                    "and the picker overlaps nothing",
                    List.of(),
                    Body.of(picker).overlappingEntities());
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A pair ended from the side that did not open it ends on both</b> — the other volume holds
     * it too (the mirror), and switching that one off is as good as switching off the one that
     * noticed.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPairEndedFromTheOtherVolumeEndsOnBoth(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig a = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig b = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent left =
                carrying(helper, a, OverlapEventsGameTest::volumesOnly, "Left").get(0);
        ColliderComponent right =
                carrying(helper, b, OverlapEventsGameTest::volumesOnly, "Right").get(0);
        try (Log log = new Log().volume("L", left).volume("R", right).body("A", a)) {
            b.moveTo(a.getX(), a.getY(), a.getZ() + 0.5);
            // a first: its volume notices, and the right one holds the pair as the mirror
            ticks(3, a, b);
            assertEq(helper, "both began", 2, log.of("L").size() + log.of("R").size());

            right.setCollisionEnabled(false);
            assertEq(
                    helper,
                    "the left volume heard it end, though it was the right one that went",
                    List.of("L+" + b.getId() + "/Right", "L-" + b.getId() + "/Right"),
                    log.of("L"));
            assertEq(
                    helper,
                    "and the right one",
                    List.of("R+" + a.getId() + "/Left", "R-" + a.getId() + "/Left"),
                    log.of("R"));
            assertEq(helper, "and the entities with them", List.of("A+" + b.getId(), "A-" + b.getId()), log.of("A"));
            assertTrue(
                    helper,
                    "and the left volume holds nothing",
                    left.overlappingVolumes().isEmpty());

            ticks(3, a, b);
            assertEq(
                    helper,
                    "nor does it begin again with a volume that is off",
                    List.of("L+" + b.getId() + "/Right", "L-" + b.getId() + "/Right"),
                    log.of("L"));
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A blade lighting up does not take its body out of a trigger</b> — the trigger meets the
     * blade as one more thing of that entity's, as Unreal's {@code UpdateOverlaps} meets every
     * component on its own.
     *
     * <p>⚠️⚠️ Precise-first (doc 41 §3.4) is a rule for attacks and traces: a body with a live volume
     * the query would meet is met by the volume instead. Applied to overlap events, the moment the
     * blade lit the body stepped aside — its pair ended and the blade's began, so the entity was told
     * it left the trigger and came back, in the middle of standing still.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLitBladeDoesNotTakeItsBodyOutOfATrigger(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        ColliderComponent blade = carrying(
                        helper,
                        walker,
                        (name, volume) -> {
                            volume.setProfile(CollisionProfiles.ATTACK_VOLUME);
                            volume.shape().radius = 0.3f;
                            volume.offset().set(0f, 0.5f, 0f);
                        },
                        "Blade")
                .get(0);
        assertTrue(helper, "a blade is dark until something borrows it", !blade.isCollisionEnabled());
        try (Log log = new Log().body("C", cloud).volume("T", trigger)) {
            walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, walker);
            assertEq(helper, "the walker is inside, by its body", List.of("C+" + walker.getId()), log.of("C"));

            var lit = blade.lease();
            try {
                ticks(3, walker, cloud);
                assertEq(
                        helper,
                        "the trigger met the lit blade as well — and its body did not leave",
                        List.of("T+" + walker.getId(), "T+" + walker.getId() + "/Blade"),
                        log.of("T"));
                assertEq(
                        helper,
                        "so at entity level nothing happened at all",
                        List.of("C+" + walker.getId()),
                        log.of("C"));
            } finally {
                lit.close();
            }
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The gate (doc 41 §17.5 C2): a shield sees the blade that is lit and not the one in its
     * sheath</b> — the same preset twice on one attacker, one borrowed by a window, both inside the
     * shield; and when the borrow is returned, the lit one is seen to go.
     *
     * <p>⚠️ A shield blocks the attack channel and a blade overlaps hurt boxes: the weaker of the two
     * is Overlap (§1.2), so the pair is an overlap — with events on both sides, as the two presets
     * make them — and the blade hears the shield as the shield hears the blade.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShieldSeesTheLitBladeAndNotTheSheathedOne(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig defender = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent shield = carrying(
                        helper,
                        defender,
                        (name, volume) -> {
                            volume.setProfile(CollisionProfiles.SHIELD);
                            volume.offset().set(0f, 0.5f, 0f);
                        },
                        "Shield")
                .get(0);
        List<ColliderComponent> blades = carrying(
                helper,
                attacker,
                (name, volume) -> {
                    volume.setProfile(CollisionProfiles.ATTACK_VOLUME);
                    volume.shape().radius = 0.3f;
                    volume.offset().set(0f, 0.5f, 0f);
                },
                "Lit",
                "Sheathed");
        var lit = blades.get(0).lease();
        try (Log log = new Log().volume("S", shield).volume("B", blades.get(0)).volume("K", blades.get(1))) {
            attacker.moveTo(defender.getX(), defender.getY(), defender.getZ() + 0.3);
            ticks(3, defender, attacker);
            assertEq(
                    helper,
                    "the shield saw the lit blade, and only it",
                    List.of("S+" + attacker.getId() + "/Lit"),
                    log.of("S"));
            // the blade also meets the defender's body, which a blade is for; the shield is the claim
            assertTrue(
                    helper,
                    "which saw the shield back: " + log.of("B"),
                    log.of("B").contains("B+" + defender.getId() + "/Shield"));
            assertEq(helper, "and the sheathed one saw nothing and was seen by nothing", List.of(), log.of("K"));

            lit.close();
            assertEq(
                    helper,
                    "sheathing it waits for the blade's next placement — see the combo test below",
                    List.of("S+" + attacker.getId() + "/Lit"),
                    log.of("S"));
            ticks(1, attacker);
            assertEq(
                    helper,
                    "which ends what the shield saw",
                    List.of("S+" + attacker.getId() + "/Lit", "S-" + attacker.getId() + "/Lit"),
                    log.of("S"));
        } finally {
            lit.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A blade handed from one window to the next stays lit</b> — a combo's two swings: the old
     * window's end and the new one's begin arrive in one dispatch, the end first, and a shield the blade is
     * in hears nothing of it.
     *
     * <p>⚠️ Switched off the moment its last lease came back, the blade left the world and came straight
     * back, and the shield heard an end and a fresh begin — a parry on begin, twice (doc 41 §7.1).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeHandedFromOneWindowToTheNextStaysLit(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig defender = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent shield = carrying(
                        helper,
                        defender,
                        (name, volume) -> {
                            volume.setProfile(CollisionProfiles.SHIELD);
                            volume.offset().set(0f, 0.5f, 0f);
                        },
                        "Shield")
                .get(0);
        ColliderComponent blade = carrying(
                        helper,
                        attacker,
                        (name, volume) -> {
                            volume.setProfile(CollisionProfiles.ATTACK_VOLUME);
                            volume.shape().radius = 0.3f;
                            volume.offset().set(0f, 0.5f, 0f);
                        },
                        "Lit")
                .get(0);
        var first = blade.lease();
        try (Log log = new Log().volume("S", shield)) {
            // ⚠️ Far enough apart that the two pigs' boxes do not touch, and near enough that the blade is in the
            // shield: pigs inside each other push apart, and across seven ticks that alone ended the pair
            attacker.moveTo(defender.getX(), defender.getY(), defender.getZ() + 1.1);
            ticks(3, defender, attacker);
            assertEq(helper, "the shield saw the blade", List.of("S+" + attacker.getId() + "/Lit"), log.of("S"));

            first.close();
            var second = blade.lease();
            try {
                ticks(3, defender, attacker);
                assertEq(
                        helper,
                        "and saw it stay across the hand-over",
                        List.of("S+" + attacker.getId() + "/Lit"),
                        log.of("S"));
            } finally {
                second.close();
            }
            ticks(1, attacker);
            assertEq(
                    helper,
                    "the last lease back, it goes at the blade's next placement",
                    List.of("S+" + attacker.getId() + "/Lit", "S-" + attacker.getId() + "/Lit"),
                    log.of("S"));
        } finally {
            first.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A begin handler that ends its own pair: every listener hears the begin before the end</b> —
     * the pickup's handler runs first here, so every other listener is told the begin of a pair that is
     * already over.
     *
     * <p>⚠️⚠️ Told on the spot, the end reached them first and the begin after: a listener keeping a count
     * went to −1 and back, and one keeping the last word believed it was inside a coin that was gone.
     * Unreal tells the end on the spot and has that order; ours holds the end until the begin is told.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBeginHandlerThatEndsItsPairIsHeardBeforeTheEnd(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig coin = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig picker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, coin);
        // the pickup FIRST: a delegate tells its listeners in the order they subscribed
        Subscription pickUp = trigger.onBeginOverlap(overlap -> coin.discard());
        try (Log log = new Log().volume("T", trigger).components("V", coin).body("P", picker)) {
            picker.moveTo(coin.getX(), coin.getY(), coin.getZ());
            ticks(3, coin, picker);
            assertTrue(helper, "the coin was picked up", coin.isRemoved());
            // naming this scene only: a body left standing by an earlier batch meets the coin too (2026-09-25,
            // the day the C5 batches changed which batch runs before this one)
            assertEq(
                    helper,
                    "the trigger's other listener heard the begin, then the end",
                    List.of("T+" + picker.getId(), "T-" + picker.getId()),
                    naming(log.of("T"), picker));
            assertEq(
                    helper,
                    "and so did the coin's volume-level delegate, after it",
                    List.of("V+" + picker.getId(), "V-" + picker.getId()),
                    naming(log.of("V"), picker));
            assertEq(
                    helper,
                    "and the picker, whose pair was over before it could be told, heard neither",
                    List.of(),
                    log.of("P"));
        } finally {
            pickUp.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A volume made again in place keeps its pairs</b> — scaled, its shape edited, its answer to some
     * other channel changed: each remakes the native volume, and what it still meets is told nothing. Unreal's
     * {@code UpdateOverlaps} after a settings change keeps what still overlaps
     * ({@code PrimitiveComponentPhysics.cpp:1352–1358}).
     *
     * <p>⚠️⚠️ Released and made again instead, every pair ended and began anew — on every tick of an
     * animation keying a bone's scale.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeMadeAgainInPlaceKeepsItsPairs(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        try (Log log = new Log().volume("T", trigger).body("P", pig)) {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
            assertEq(helper, "it is inside", List.of("T+" + pig.getId()), log.of("T"));

            trigger.owner().transform().localScale(1.2f, 1.2f, 1.2f);
            ticks(2, cloud, pig);
            assertEq(
                    helper, "scaled, the volume is bigger", 1.2f, trigger.worldScale(new org.joml.Vector3f()).x, 1e-3f);
            trigger.shape().radius = 1.4f;
            ticks(2, cloud, pig);
            trigger.setResponse(
                    CollisionChannels.ATTACK_ID,
                    trigger.responseTo(CollisionChannels.ATTACK_ID) == ChannelResponse.IGNORE
                            ? ChannelResponse.OVERLAP
                            : ChannelResponse.IGNORE);
            ticks(2, cloud, pig);
            assertEq(helper, "none of it told the trigger anything", List.of("T+" + pig.getId()), log.of("T"));
            assertEq(helper, "nor the pig", List.of("P+" + cloud.getId()), naming(log.of("P"), cloud));
            assertTrue(helper, "and the pair is still held", trigger.isOverlapping(pig));

            pig.moveTo(cloud.getX() + 7, cloud.getY(), cloud.getZ() + 7);
            ticks(3, cloud, pig);
            assertEq(
                    helper,
                    "leaving still ends it, once",
                    List.of("T+" + pig.getId(), "T-" + pig.getId()),
                    log.of("T"));
        } finally {
            trigger.owner().transform().localScale(1f, 1f, 1f);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>Unreal's component-level ignore</b> — {@code IgnoreComponentWhenMoving}: a volume ignoring one
     * other volume keeps that pair from forming from either side; Clear lets it form, and the list forgets a
     * volume whose entity is gone for good. The actor-level list forgets its gone entities the same way.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeIgnoringAnotherVolumeIsNotPairedWithIt(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig left = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3));
        Pig right = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 3));
        java.util.function.BiConsumer<String, ColliderComponent> onlyEachOther = (name, volume) -> {
            volume.setResponseToAll(ChannelResponse.IGNORE);
            volume.setObjectType(CollisionChannels.TRIGGER_ID);
            volume.setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.OVERLAP);
        };
        ColliderComponent a = carrying(helper, left, onlyEachOther, "A").get(0);
        ColliderComponent b = carrying(helper, right, onlyEachOther, "B").get(0);
        b.ignoreVolumeWhenOverlapping(a, true);
        List<Overlap> begun = new ArrayList<>();
        var listening = a.onBeginOverlap(begun::add);
        try {
            ticks(3, left, right);
        } finally {
            listening.close();
        }
        // ⚠️ Counted, not only looked at: a begins on its own update and b's query, which leaves a out, ends it
        // on b's — a pair that flickers every tick and is closed again by the time anybody asks (the review
        // round's one surviving mutation)
        assertEq(helper, "a never began a pair with b", 0, begun.size());
        assertTrue(helper, "a has not paired with b", !a.isOverlapping(b));
        assertTrue(helper, "nor b with a", !b.isOverlapping(a));
        assertEq(helper, "b lists a", List.of(a), b.ignoredVolumesWhenOverlapping());

        b.clearIgnoredVolumesWhenOverlapping();
        ticks(2, left, right);
        assertTrue(helper, "cleared, they pair", a.isOverlapping(b) && b.isOverlapping(a));

        b.ignoreVolumeWhenOverlapping(a, true);
        assertTrue(helper, "ignored again, the open pair ends on the spot", !a.isOverlapping(b) && !b.isOverlapping(a));

        Pig passer = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        b.ignoreWhenOverlapping(passer, true);
        passer.discard();
        left.discard();
        assertTrue(
                helper,
                "a body gone for good leaves the actor list",
                b.ignoredWhenOverlapping().isEmpty());
        assertTrue(
                helper,
                "and a volume whose body is gone leaves the component list",
                b.ignoredVolumesWhenOverlapping().isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>What one begin handler takes away does not begin afterwards</b> — the query found two bodies
     * at once, and the first one's handler removed the second: the second is asked again before its
     * pair opens, as Unreal's {@code CanComponentsGenerateOverlap} is before every begin.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatABeginHandlerTookAwayDoesNotBegin(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig first = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        Pig second = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 7));
        ColliderComponent trigger = trigger(helper, cloud);
        // whichever of the two is met first takes the other away
        Subscription cull = trigger.onBeginOverlap(overlap -> (overlap.other() == first ? second : first).discard());
        try (Log log = new Log().volume("T", trigger)) {
            first.moveTo(cloud.getX() + 0.3, cloud.getY(), cloud.getZ());
            second.moveTo(cloud.getX() - 0.3, cloud.getY(), cloud.getZ());
            ticks(1, cloud);
            assertTrue(helper, "one of them was taken away", first.isRemoved() != second.isRemoved());
            Pig kept = first.isRemoved() ? second : first;
            assertEq(helper, "and only the one still there began", List.of("T+" + kept.getId()), log.of("T"));
        } finally {
            cull.close();
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>What a begin handler stops answering does not begin afterwards</b> — the query found two bodies
     * at once, and the first one's handler set the trigger to ignore bodies: the second is asked again,
     * responses and all, as Unreal's {@code CanComponentsGenerateOverlap} asks before every begin
     * ({@code PrimitiveComponent.cpp:223–231}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatABeginHandlerStopsAnsweringDoesNotBegin(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig first = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        Pig second = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 7));
        ColliderComponent trigger = trigger(helper, cloud);
        String bodies = Body.profileOf(first).objectType();
        // a one-shot trigger: the first body in makes it stop answering bodies
        Subscription once = trigger.onBeginOverlap(overlap -> trigger.setResponse(bodies, ChannelResponse.IGNORE));
        try (Log log = new Log().volume("T", trigger)) {
            first.moveTo(cloud.getX() + 0.3, cloud.getY(), cloud.getZ());
            second.moveTo(cloud.getX() - 0.3, cloud.getY(), cloud.getZ());
            ticks(1, cloud);
            assertEq(
                    helper,
                    "only the first began: " + log.of("T"),
                    1L,
                    naming(log.of("T"), first, second).stream()
                            .filter(entry -> entry.startsWith("T+"))
                            .count());
        } finally {
            once.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An entity its level stops tracking takes its volumes out with it</b> — untracked is not
     * removed: its trees stay, it stops ticking, and its volumes would stay where it was, for a
     * trigger to find again on its next update and tell everybody it had come back.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityItsLevelStopsTrackingTakesItsVolumesOut(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent trigger = trigger(helper, cloud);
        // a lit blade, which a trigger notices — the overlap-everything default is a trigger's own
        // type, and a trigger ignores triggers
        ColliderComponent part = carrying(
                        helper,
                        walker,
                        (name, volume) -> {
                            volume.setProfile(CollisionProfiles.ATTACK_VOLUME);
                            volume.setCollisionEnabled(true);
                        },
                        "Part")
                .get(0);
        try (Log log = new Log().volume("T", trigger)) {
            walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, walker);
            assertTrue(
                    helper,
                    "the trigger met the walker's volume",
                    log.of("T").contains("T+" + walker.getId() + "/Part"));

            // far enough to leave every loaded section behind, without being removed
            walker.setPos(walker.getX(), walker.getY(), walker.getZ() + 4096.0);
            assertTrue(helper, "it is alive, only untracked", !walker.isRemoved());
            assertTrue(helper, "and its volume went with it", !part.isInWorld());
            ticks(3, cloud);
            assertEq(
                    helper,
                    "so the trigger ended it once and did not find it again where it was",
                    List.of("T+" + walker.getId() + "/Part", "T-" + walker.getId() + "/Part"),
                    log.of("T").stream()
                            .filter(event -> event.endsWith("/Part"))
                            .toList());
        } finally {
            walker.discard();
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>The bus carries every side of it</b> — a volume-level event for the trigger, and an
     * entity-level one for each entity — for the addon that wants everything rather than one object.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBusCarriesEverySideOfAnOverlap(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig cloud = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        trigger(helper, cloud);
        List<String> heard = new ArrayList<>();
        // filtered to this scene: the tests of a batch share one level
        Consumer<VolumeOverlapEvent.Begin> listener = event -> {
            Overlap overlap = event.overlap();
            if (overlap.self() == cloud || overlap.self() == pig) {
                heard.add(
                        (overlap.self() == cloud ? "cloud" : "pig") + (event.isEntityLevel() ? ":entity" : ":volume"));
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
            ticks(3, cloud, pig);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        assertEq(
                helper,
                "the trigger's volume event, then both entities' — Unreal's order",
                List.of("cloud:volume", "cloud:entity", "pig:entity"),
                heard);
        helper.succeed();
    }

    /**
     * ⭐ <b>A pair is both volumes'</b>, so either one ignoring the other's body keeps it from forming —
     * from whichever side the query that would have found it runs. Unreal's {@code IgnoreActorWhenMoving}
     * is on the component that moves; ours is asked of both, because both look every tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeIgnoringABodyIsNotPairedWithItsVolumesEither(GameTestHelper helper) {
        if (unavailable(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig left = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3));
        Pig right = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 3));
        // ⚠️ Seeing only each other: triggers by type that answer triggers alone, which nothing else in
        // this batch is — its other scenes stand a few blocks off, and their spheres answer everything
        java.util.function.BiConsumer<String, ColliderComponent> onlyEachOther = (name, volume) -> {
            volume.setResponseToAll(com.lowdragmc.entitystudio.core.collision.ChannelResponse.IGNORE);
            volume.setObjectType(com.lowdragmc.entitystudio.core.collision.CollisionChannels.TRIGGER_ID);
            volume.setResponse(
                    com.lowdragmc.entitystudio.core.collision.CollisionChannels.TRIGGER_ID,
                    com.lowdragmc.entitystudio.core.collision.ChannelResponse.OVERLAP);
        };
        ColliderComponent a = carrying(helper, left, onlyEachOther, "A").get(0);
        ColliderComponent b = carrying(helper, right, onlyEachOther, "B").get(0);
        // b looks away from the pig carrying a; a, which does not, is the one whose query would find b
        b.ignoreWhenOverlapping(left, true);
        List<Overlap> begun = new ArrayList<>();
        var listening = a.onBeginOverlap(begun::add);

        try {
            ticks(3, left, right);
        } finally {
            listening.close();
        }

        // ⚠️ Counted, not just looked at: without the rule a opens the pair on its update and b's own
        // query, which does not see a, closes it on b's — a pair that flickers every tick and is
        // closed again by the time anybody asks
        assertEq(
                helper,
                "a never began a pair with b: "
                        + begun.stream().map(OverlapEventsGameTest::describe).toList(),
                0,
                begun.size());
        assertTrue(helper, "a has not paired with b", !a.isOverlapping(b));
        assertTrue(helper, "nor b with a", !b.isOverlapping(a));

        b.ignoreWhenOverlapping(left, false);
        ticks(2, left, right);
        assertTrue(helper, "and once b looks again, they pair", a.isOverlapping(b) && b.isOverlapping(a));
        helper.succeed();
    }
}
