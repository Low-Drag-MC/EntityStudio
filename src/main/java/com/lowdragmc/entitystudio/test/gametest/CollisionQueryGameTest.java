package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.collision.TraceQuery;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The questions gameplay asks</b> — {@link Collision}, against real bodies in a real level
 * (doc 41 §5).
 *
 * <p>The layer below this one is asserted in {@code CollisionBackendGameTest} (does the native world
 * answer) and {@code ColliderGameTest} (is a volume where its object is). What is left, and what is
 * here, is the part with the actual rules in it: who is left out, what {@code BLOCK} means, whether a
 * cast that met something in front of a blocker still reports it — and, since doc 41, that a volume,
 * an entity's own box and a block are met through <b>one</b> set of rules: precise first, and the
 * three filters.
 *
 * <p>The volume tests fail when the natives are absent, like every other query test — see
 * {@link CollisionBackendGameTest}. Bodies and blocks do not need them.
 *
 * <p><b>Anything that reaches sideways is filtered to this test's own body.</b> The template is
 * one block and the scenes are laid a few blocks apart, so a pig from the next scene stands a block
 * from this one (a sphere of 1.5 around a pig found it). A filter to the test's own entity still
 * lets a wrong answer about <i>that</i> entity through — its box, a volume too many — which is what
 * is asserted.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionQueryGameTest {

    private CollisionQueryGameTest() {}

    private static final String BATCH = "collider";
    private static final Quaternionf UPRIGHT = new Quaternionf();

    /**
     * One body carrying two hurt volumes, stacked — {@code high} at three blocks up and {@code low}
     * at one.
     *
     * <p><b>Stacked, and cast at from above, because game test scenes share one level and the
     * collision world is per level.</b> A horizontal ray runs into the neighbouring test's scene
     * (written that way first, three of these met another scene's pig six blocks along). Nothing is
     * ever above a scene, so a vertical cast can only meet what this test put there.
     */
    private record Stack(Pig body, ColliderComponent high, ColliderComponent low) {}

    private static Stack stacked(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new ESObject("body");
            root.addChild(volume("High", 3f));
            root.addChild(volume("Low", 1f));
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "two volumes are on it", 2, on.size());
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        // document order: High was added first
        return new Stack(body, on.get(0), on.get(1));
    }

    private static ESObject volume(String name, float y) {
        var carrier = new ESObject(name);
        ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(0.4f));
        collider.offset().set(0f, y, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    /** A ray straight down the body's axis, asking as an attack — blocks and all, unless told otherwise. */
    private static TraceQuery down(Entity body, double fromY, double toY) {
        return Collision.trace(
                        body.level(),
                        new Vec3(body.getX(), body.getY() + fromY, body.getZ()),
                        new Vec3(body.getX(), body.getY() + toY, body.getZ()))
                .byChannel(CollisionChannels.ATTACK_ID);
    }

    /** A ray straight down through both volumes — the high one first. */
    private static List<HitResult> fromAbove(Stack stack, Entity except) {
        return down(stack.body(), 5.0, 0.2).world(false).ignore(except).multi();
    }

    /**
     * <b>An overlapping volume does not stop a cast</b>, and the one behind it is still met.
     *
     * <p>The assertion this whole multi-hit path exists for, and the one that a nearest-hit cast
     * cannot pass: with both volumes merely overlapping, a cast through both must report
     * <b>both</b>, in order. A native cast that stopped at the first thing it grazed fails here
     * rather than as a sword that quietly stops on a cape.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlappingVolumeDoesNotStopACast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);

        List<HitResult> hits = fromAbove(stack, null);

        assertEq(helper, "both volumes were met", 2, hits.size());
        assertEq(helper, "the high one first", stack.high(), hits.get(0).volume());
        assertEq(helper, "then the low one", stack.low(), hits.get(1).volume());
        assertTrue(
                helper,
                "and neither stopped the cast",
                !hits.get(0).blocking() && !hits.get(1).blocking());
        assertTrue(
                helper,
                "the times are in order",
                hits.get(0).time() < hits.get(1).time());
        assertTrue(
                helper,
                "and single(), which only answers blockers, finds nothing",
                down(stack.body(), 5.0, 0.2).world(false).single() == null);
        helper.succeed();
    }

    /**
     * <b>{@code BLOCK} ends the cast where it stands</b> — nothing behind it is met.
     *
     * <p>The other half, and the half that proves the clip actually happens: with the <i>near</i>
     * volume blocking, the far one must be absent. A callback that reported everything regardless
     * would pass the test above and fail this one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockingVolumeEndsTheCast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());

        List<HitResult> hits = fromAbove(stack, null);

        assertEq(helper, "only the high one was met", 1, hits.size());
        assertEq(helper, "and it is the high volume", stack.high(), hits.get(0).volume());
        assertTrue(helper, "reported as blocking", hits.get(0).blocking());
        HitResult single = down(stack.body(), 5.0, 0.2).world(false).single();
        assertEq(helper, "which is what single() answers", stack.high(), single == null ? null : single.volume());
        assertTrue(
                helper,
                "and what test() says yes to",
                down(stack.body(), 5.0, 0.2).world(false).test());
        helper.succeed();
    }

    /**
     * <b>A blocker behind an overlap is reached, and ends it there.</b>
     *
     * <p>The two rules together, which is the arrow-through-a-cape-into-a-shield case doc 28 names.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlapIsPassedThroughToReachABlocker(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.low().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());

        List<HitResult> hits = fromAbove(stack, null);

        assertEq(helper, "both were met", 2, hits.size());
        assertTrue(helper, "the high one did not stop it", !hits.get(0).blocking());
        assertTrue(helper, "the low one did", hits.get(1).blocking());
        assertEq(
                helper,
                "and the first thing met is still the nearest, not the blocker",
                stack.high(),
                hits.get(0).volume());
        helper.succeed();
    }

    /**
     * <b>Four volumes fanned sideways down a vertical ray</b> — an arrangement Box3D's tree walk reports out of
     * order ({@code [0.787, 0.831, 0.720, 0.922]}: the <b>nearest</b> third), which the cast sorts.
     *
     * @return the four volumes, <b>nearest first</b>
     */
    private static List<ColliderComponent> fanned(GameTestHelper helper, Pig body) {
        CollisionProfiles.bootstrap();
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new ESObject("fan");
            for (int k = 0; k < 4; k++) {
                var carrier = new ESObject("V" + k);
                ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(0.4f));
                collider.offset().set((k % 3 - 1) * 0.35f, 0.6f + k * 0.6f, 0f);
                carrier.addComponent(collider);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "four volumes are on it", 4, on.size());
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        // document order is bottom-up, and the cast comes down from above
        Collections.reverse(on);
        return on;
    }

    /** The ray the fan is arranged around: straight down, through all four. */
    private static List<HitResult> throughTheFan(Pig body) {
        return down(body, 9.0, 0.1).world(false).multi();
    }

    /**
     * <b>A blocker hides everything behind it, and the overlaps in front of it stay.</b>
     *
     * <p>The cut was once made by returning "stop" from the sink <b>during</b> Box3D's tree walk, which
     * is not ordered by distance ({@link #fanned}), so the answer held things <i>behind</i> the blocker.
     * The cast reports nearest first now, and the query still collects everything and cuts by time.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockerHidesEverythingBehindIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        List<ColliderComponent> fan = fanned(helper, body);

        // ---- the cast itself: all four, nearest first, however the tree walked them ----
        List<ColliderComponent> reported = new ArrayList<>();
        CollisionWorld world = CollisionWorld.existing(body.level());
        world.castAll(
                null,
                new Vec3(body.getX(), body.getY() + 9.0, body.getZ()),
                UPRIGHT,
                new Vec3(body.getX(), body.getY() + 0.1, body.getZ()),
                CollisionChannels.bit(CollisionChannels.ATTACK_ID),
                CollisionChannels.bit(CollisionChannels.HURT_ID),
                (owner, point, normal, fraction) -> {
                    reported.add((ColliderComponent) owner);
                    return false;
                });
        assertEq(helper, "the cast reports the four nearest first", fan, reported);

        assertEq(
                helper,
                "with nothing blocking, all four are met",
                4,
                throughTheFan(body).size());

        // ---- (a) the blocker is the nearest: nothing behind it survives ----
        fan.get(0).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(body);

        List<HitResult> hits = throughTheFan(body);

        assertEq(helper, "the nearest volume blocks, so it is the only thing in the answer", 1, hits.size());
        assertEq(helper, "and it is that volume", fan.get(0), hits.get(0).volume());
        assertTrue(helper, "reported as blocking", hits.get(0).blocking());

        // ---- (b) the blocker is NOT the nearest ----
        //
        // Doc 28's own example: an arrow that stops at a shield has still passed through the cape in
        // front of it.
        fan.get(0).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.OVERLAP);
        fan.get(1).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(body);

        List<HitResult> behind = throughTheFan(body);

        assertEq(
                helper,
                "the overlap in front of the blocker is still met, and the two behind " + "are not",
                2,
                behind.size());
        assertEq(
                helper,
                "nearest first, and it is the overlap",
                fan.get(0),
                behind.get(0).volume());
        assertTrue(helper, "which did not stop the cast", !behind.get(0).blocking());
        assertEq(helper, "then the blocker", fan.get(1), behind.get(1).volume());
        assertTrue(helper, "which did", behind.get(1).blocking());
        helper.succeed();
    }

    /**
     * <b>An ignored entity is left out</b> — its volumes and its body.
     *
     * <p>Not a nicety: an attack volume sweeping from a body's own hand starts inside that body's
     * own hurt volume, so without this the first thing every swing in the game hits is the swinger.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theAskerIsLeftOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        assertEq(
                helper,
                "without an exclusion both are met",
                2,
                fromAbove(stack, null).size());

        List<HitResult> hits = fromAbove(stack, stack.body());

        assertTrue(helper, "excluding the body leaves nothing of it", hits.isEmpty());

        // ...and an excluded body does not block either: it is not in the answer at all, so a cast
        // that would have stopped at it carries on. Without this, "left out" could be implemented
        // by dropping the hit and still ending the cast, and a swing would stop dead on itself.
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());
        assertTrue(
                helper,
                "even when its volume blocks",
                fromAbove(stack, stack.body()).isEmpty());
        assertEq(
                helper,
                "while an outsider still sees it stop the cast",
                1,
                fromAbove(stack, null).size());
        helper.succeed();
    }

    /**
     * <b>An overlap answers each volume</b> — two volumes on one body are two results naming one
     * entity, as Unreal's {@code OverlapMulti} answers per component. Wanting each entity once is the
     * caller's to say ({@code Sphere Overlap Actors} does), and the per-volume answer is what lets a
     * caller tell a head from a shield.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlapAnswersEachVolumeOfOneBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig target = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(target, () -> {
            var root = new ESObject("body");
            for (int i = 0; i < 2; i++) {
                var carrier = new ESObject("Volume" + i);
                ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(0.5f));
                collider.offset().set(0f, 1f + i * 0.2f, 0f);
                carrier.addComponent(collider);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> onIt = new ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, onIt);
        assertEq(helper, "with two volumes on it", 2, onIt.size());
        ESGameTestHelpers.tick(target);
        ESGameTestHelpers.tick(target);

        EsShape window = EsShape.sphere(1.5f);
        Vec3 at = new Vec3(target.getX(), target.getY() + 1.1, target.getZ());

        List<OverlapResult> found = Collision.overlap(target.level(), window, UPRIGHT, at)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .filter(entity -> entity == target)
                .multi();
        assertEq(helper, "each volume is an answer: " + found, 2, found.size());
        assertTrue(
                helper,
                "both naming the one body, and neither is its box — precise first",
                found.stream().allMatch(r -> r.entity() == target && !r.isBody()));
        assertTrue(
                helper,
                "and they are its two volumes",
                found.stream()
                        .map(OverlapResult::volume)
                        .collect(Collectors.toSet())
                        .equals(new HashSet<>(onIt)));

        assertTrue(
                helper,
                "and excluding it leaves nothing",
                Collision.overlap(target.level(), window, UPRIGHT, at)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .filter(entity -> entity == target)
                        .ignore(target)
                        .multi()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * <b>A volume on a prefab put in the level by itself is in the collision world, where it stands</b> — found
     * by a query there, with no entity behind it. It once took its level from the entity under its tree, and had
     * none: every tick it let go of its volume, and nothing ever found it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVolumeOnAPrefabStandingByItselfIsFoundWhereItStands(GameTestHelper helper) {
        var root = new ESObject("standing");
        var carrier = new ESObject("Volume");
        ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(0.5f));
        carrier.transform().localPosition().set(0f, 1f, 0f);
        carrier.addComponent(collider);
        root.addChild(carrier);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        var tree = LocalPrefabs.spawn(helper.getLevel(), root, at, new Quaternionf(), null);
        try {
            tree.updateTick();
            List<OverlapResult> found = Collision.overlap(
                            helper.getLevel(), EsShape.sphere(0.3f), UPRIGHT, at.add(0, 1, 0))
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .world(false)
                    .multi();
            assertTrue(
                    helper,
                    "⭐ a query where it stands finds the volume: " + found,
                    found.stream().anyMatch(r -> r.volume() == collider));
            assertTrue(
                    helper,
                    "one with no entity behind it",
                    found.stream().filter(r -> r.volume() == collider).allMatch(r -> r.entity() == null));
            assertTrue(
                    helper,
                    "and none a block and a half away does",
                    Collision.overlap(helper.getLevel(), EsShape.sphere(0.3f), UPRIGHT, at.add(0, 2.5, 0))
                            .byChannel(CollisionChannels.ATTACK_ID)
                            .world(false)
                            .multi()
                            .stream()
                            .noneMatch(r -> r.volume() == collider));
        } finally {
            LocalPrefabs.destroy(tree);
        }
        helper.succeed();
    }

    /**
     * <b>A volume that ignores the asking channel is not in the answer at all</b> — not reported,
     * and not blocking either.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anIgnoredQueryFindsNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(stack.body());

        List<HitResult> hits = fromAbove(stack, null);

        assertEq(helper, "the ignoring volume is not met", 1, hits.size());
        assertEq(
                helper,
                "the cast carried on to the low one",
                stack.low(),
                hits.get(0).volume());

        // And back again, the half that proves the filter is REBUILT rather than only read: the
        // volume was already in the world when the table changed, and its native filter is fixed at
        // creation. Editing the table and seeing nothing happen is what this catches.
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.OVERLAP);
        ESGameTestHelpers.tick(stack.body());
        assertEq(
                helper,
                "putting it back puts it back in the world",
                2,
                fromAbove(stack, null).size());
        helper.succeed();
    }

    /**
     * <b>A scaled object scales its volume</b> — the size as well as the place.
     *
     * <p>Unity scales a collider by its Transform's lossy scale and Unreal by the component's world
     * scale; this does the same through {@code ColliderComponent.worldScale}. The half that is easy to
     * get wrong is the <b>size</b>: a version once handed the physics world the authored radius, so a
     * volume on a scaled bone moved with it and stayed the size it was typed at, with nothing to show
     * for it but a hurt box that did not match its model.
     *
     * <p>Measured where it can only be the size: a point a quarter of a block outside the authored
     * sphere and a quarter inside the doubled one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScaledObjectScalesItsVolume(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        // The place is on the OBJECT and the offset is ZERO, which makes this a test about size: an
        // offset is a distance in the object's own space, so scaling would move the volume as well as
        // grow it, and a probe at a fixed point could not tell "it grew" from "it moved".
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new ESObject("body");
            var carrier = new ESObject("Ball");
            carrier.transform().localPosition(0f, 1f, 0f);
            carrier.addComponent(ColliderComponent.hurtBox(EsShape.sphere(0.4f)));
            root.addChild(carrier);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "one volume is on it", 1, on.size());
        ColliderComponent ball = on.get(0);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);

        // a quarter of a block outside a sphere of 0.4, and a quarter inside one of 0.8
        Vec3 justOutside = new Vec3(body.getX() + 0.6, body.getY() + 1.0, body.getZ());
        EsShape probe = EsShape.sphere(0.05f);
        assertTrue(
                helper,
                "nothing is there at the authored radius of 0.4",
                volumesAt(body, probe, justOutside).isEmpty());

        // Two ticks: the volume is rebuilt at its new size on the tick after the scale changed.
        ball.owner().transform().localScale(2f, 2f, 2f);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "the component knows what it is scaled by",
                ball.worldScale(new Vector3f()).distance(2f, 2f, 2f) < 1e-3f);
        assertTrue(
                helper,
                "and the volume now reaches out there",
                volumesAt(body, probe, justOutside).stream().anyMatch(r -> r.volume() == ball));

        // …and back, so the scene leaves nothing behind for the next test in this batch
        ball.owner().transform().localScale(1f, 1f, 1f);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "and shrinks again when the object does",
                volumesAt(body, probe, justOutside).isEmpty());
        helper.succeed();
    }

    /**
     * <b>A scale that differs per axis stretches a box along that axis and nowhere else — and keeps a
     * sphere a sphere</b>, of its smallest axis: Unreal's shape components ({@code GetScaledBoxExtent},
     * {@code USphereComponent::GetShapeScale}).
     *
     * <p>It used to take the largest axis for every shape: a box scaled (1, 3, 1) to make a blade went
     * into the world as a cube as wide as it was long, and F3+B drew the cube while the editor drew the
     * blade.
     *
     * <p>Probed along each collider's own axes, from where the world put it, so the body's heading and
     * the prefab's half turn cannot be what decides.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScaleThatDiffersPerAxisStretchesABoxAndKeepsASphereRound(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new ESObject("body");
            var blade = new ESObject("Blade");
            blade.transform().localPosition(1.5f, 1.5f, 0f);
            blade.transform().localScale(1f, 3f, 1f);
            blade.addComponent(ColliderComponent.hurtBox(EsShape.box(0.25f, 0.25f, 0.25f)));
            root.addChild(blade);
            var ball = new ESObject("Ball");
            ball.transform().localPosition(-1.5f, 1.5f, 0f);
            ball.transform().localScale(1f, 3f, 1f);
            ball.addComponent(ColliderComponent.hurtBox(EsShape.sphere(0.25f)));
            root.addChild(ball);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "two volumes are on it", 2, on.size());
        ColliderComponent blade = on.stream()
                .filter(c -> c.owner().name().equals("Blade"))
                .findFirst()
                .orElseThrow();
        ColliderComponent ball = on.stream()
                .filter(c -> c.owner().name().equals("Ball"))
                .findFirst()
                .orElseThrow();
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "the blade knows it is three times as long as it is wide: " + blade.worldScale(new Vector3f()),
                blade.worldScale(new Vector3f()).distance(1f, 3f, 1f) < 1e-3f);

        EsShape probe = EsShape.sphere(0.05f);
        assertTrue(
                helper,
                "the blade reaches 0.6 along its length (0.75 there)",
                volumesAt(body, probe, along(blade, 0f, 0.6f, 0f)).stream().anyMatch(r -> r.volume() == blade));
        assertTrue(
                helper,
                "and not 0.6 across it (0.25 there) — the largest axis made it a cube that did",
                volumesAt(body, probe, along(blade, 0.6f, 0f, 0f)).stream().noneMatch(r -> r.volume() == blade));
        assertTrue(
                helper,
                "the ball is where it is",
                volumesAt(body, probe, along(ball, 0f, 0.15f, 0f)).stream().anyMatch(r -> r.volume() == ball));
        assertTrue(
                helper,
                "and still a ball of its smallest axis: not 0.6 along the long one",
                volumesAt(body, probe, along(ball, 0f, 0.6f, 0f)).stream().noneMatch(r -> r.volume() == ball));
        helper.succeed();
    }

    /** A point {@code (x, y, z)} out from a volume's centre along its own axes, in the level. */
    private static Vec3 along(ColliderComponent volume, float x, float y, float z) {
        Vector3f offset = new Quaternionf(volume.worldRotation()).transform(new Vector3f(x, y, z));
        return volume.worldPositionAbsolute().add(offset.x, offset.y, offset.z);
    }

    /**
     * <b>A shape edited in place is the shape in the world</b> — {@code shape()} is the component's to be
     * edited, and the volume is made again at the next tick from what it now says.
     *
     * <p>The volume was once keyed on its filter and scale and never on its shape: an edited radius was the
     * one its own queries asked with, while everything else met the old one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEditedShapeIsTheShapeInTheWorld(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new ESObject("body");
            var carrier = new ESObject("Ball");
            carrier.transform().localPosition(0f, 1f, 0f);
            carrier.addComponent(ColliderComponent.hurtBox(EsShape.sphere(0.4f)));
            root.addChild(carrier);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        ColliderComponent ball = tree.root().getComponentInChildren(ColliderComponent.class);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        Vec3 justOutside = new Vec3(body.getX() + 0.6, body.getY() + 1.0, body.getZ());
        EsShape probe = EsShape.sphere(0.05f);
        assertTrue(
                helper,
                "nothing is there at a radius of 0.4",
                volumesAt(body, probe, justOutside).isEmpty());

        ball.shape().radius = 0.8f;
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "edited to 0.8, the volume reaches out there",
                volumesAt(body, probe, justOutside).stream().anyMatch(r -> r.volume() == ball));
        helper.succeed();
    }

    /** Volumes only: this is about the volume's size, and the pig's own box is not the question. */
    private static List<OverlapResult> volumesAt(Entity body, EsShape probe, Vec3 at) {
        return Collision.overlap(body.level(), probe, UPRIGHT, at)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .bodies(false)
                .filter(entity -> entity == body)
                .multi();
    }

    // ---- one set of rules for volumes, bodies and blocks (doc 41 §3.4, §5) ----

    /**
     * <b>Precise first</b>: an entity with a live volume answering the question is met by that
     * volume and never by its box — so a line through the box that misses both spheres meets
     * nothing — and the moment its volumes are gone (switched off here; a server not posing a rig in
     * the game) the box answers instead of nothing.
     *
     * <p>The line is inside the box and outside the spheres by construction, and that is
     * asserted: a line that also grazed a sphere would pass the first half for the wrong reason.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityIsMetByItsVolumesUntilItHasNoneAndThenByItsBox(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        double aside = body.getBbWidth() * 0.5 - 0.02;
        assertTrue(helper, "the line runs inside the box and clear of both spheres, at " + aside, aside > 0.4 + 0.02);
        TraceQuery beside = Collision.trace(
                        body.level(),
                        new Vec3(body.getX() + aside, body.getY() + 5.0, body.getZ()),
                        new Vec3(body.getX() + aside, body.getY() + 0.2, body.getZ()))
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .filter(entity -> entity == body);

        assertTrue(
                helper,
                "with live hurt boxes, the box is not met where the volumes are not",
                beside.multi().isEmpty());

        stack.high().setCollisionEnabled(false);
        stack.low().setCollisionEnabled(false);
        List<HitResult> hits = beside.multi();
        assertEq(
                helper,
                "with its volumes switched off, the entity is met once — at once, not next tick",
                1,
                hits.size());
        assertTrue(helper, "as its own box", hits.get(0).isBody());
        assertEq(helper, "of type body", CollisionChannels.BODY_ID, hits.get(0).objectType());
        assertEq(helper, "and it is the pig", body, hits.get(0).entity());
        assertTrue(
                helper,
                "an attack overlaps a body rather than stopping at it",
                !hits.get(0).blocking());

        // and back: one volume on again is enough for the box to step aside
        stack.low().setCollisionEnabled(true);
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "one live volume is enough to take the box out again",
                beside.multi().isEmpty());
        helper.succeed();
    }

    /**
     * <b>A vanilla entity is a body too</b> — met as its box on the vanilla body profile, which an
     * attack overlaps and a line of sight passes through, as the profile's table says.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVanillaEntityIsMetAsItsBody(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        assertEq(
                helper,
                "a vanilla entity one can aim at is on the vanilla body profile",
                CollisionProfiles.VANILLA_BODY,
                Body.profileOf(pig).id());

        List<HitResult> hits = down(pig, 5.0, 0.2).world(false).multi();
        assertEq(helper, "it is met once", 1, hits.size());
        assertTrue(helper, "as its box", hits.get(0).isBody());
        assertEq(helper, "and it is the pig", pig, hits.get(0).entity());
        assertTrue(
                helper,
                "which an attack overlaps rather than stopping at",
                !hits.get(0).blocking());

        assertTrue(
                helper,
                "a line of sight passes straight through it",
                Collision.trace(
                                pig.level(),
                                new Vec3(pig.getX(), pig.getY() + 5.0, pig.getZ()),
                                new Vec3(pig.getX(), pig.getY() + 0.2, pig.getZ()))
                        .byChannel(CollisionChannels.VISIBILITY_ID)
                        .world(false)
                        .multi()
                        .isEmpty());

        Body.of(pig).setCollisionEnabled(false);
        assertTrue(
                helper,
                "and an entity switched off is not there at all",
                down(pig, 5.0, 0.2).world(false).multi().isEmpty());
        helper.succeed();
    }

    /**
     * <b>A Trace By Channel left on its default meets the mob in front of it</b>: the default is Vanilla Aim, which
     * creatures block, so "what is in front of me" finds the pig rather than the floor behind it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDefaultChannelTraceStopsAtAVanillaMob(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        for (String function :
                List.of("lineTraceByChannel", "sphereTraceByChannel", "boxTraceByChannel", "capsuleTraceByChannel")) {
            String channel = ScriptMembers.of(CollisionLibrary.class).function(function).params().stream()
                    .filter(p -> p.name().equals("traceChannel"))
                    .findFirst()
                    .orElseThrow()
                    .defaultValue();
            assertEq(helper, function + " defaults to Vanilla Aim", CollisionChannels.VANILLA_AIM_ID, channel);
        }
        List<HitResult> hits = Collision.trace(
                        pig.level(),
                        new Vec3(pig.getX(), pig.getY() + 5.0, pig.getZ()),
                        new Vec3(pig.getX(), pig.getY() - 1.0, pig.getZ()))
                .byChannel(CollisionChannels.VANILLA_AIM_ID)
                .multi();
        assertTrue(helper, "a trace by that default is stopped", !hits.isEmpty());
        HitResult first = hits.get(0);
        assertEq(helper, "by the pig, before the floor", pig, first.entity());
        assertTrue(helper, "which blocks it", first.blocking());
        helper.succeed();
    }

    /**
     * <b>A wall stops a blade</b> and nothing behind it is in the answer; leave blocks out and the
     * pig behind it is.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockStopsATraceUnlessBlocksAreLeftOut(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        BlockPos stone = new BlockPos(4, 5, 4);
        helper.setBlock(stone, Blocks.STONE);

        List<HitResult> hits = down(pig, 5.0, 0.2).multi();
        assertEq(helper, "the stone is the only thing met", 1, hits.size());
        assertTrue(helper, "it is a block", hits.get(0).isBlock());
        assertTrue(helper, "which stops an attack", hits.get(0).blocking());
        assertEq(
                helper,
                "and it is that stone",
                helper.absolutePos(stone),
                hits.get(0).blockPos());

        List<HitResult> through = down(pig, 5.0, 0.2).world(false).multi();
        assertEq(helper, "without blocks, the pig below is met", 1, through.size());
        assertEq(helper, "and it is the pig", pig, through.get(0).entity());
        helper.succeed();
    }

    /**
     * <b>An object-type query does not ask responses</b> — Unreal's rule: two volumes that ignore the
     * attack channel are invisible to an attack and still found as what they are, and every hit
     * counts as blocking without cutting the answer short.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectTypeQueryFindsWhatAVolumeIsWhateverItAnswers(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.IGNORE);
        stack.low().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(stack.body());
        Pig body = stack.body();

        assertTrue(
                helper,
                "an attack sees neither",
                fromAbove(stack, null).stream().noneMatch(h -> h.volume() != null));
        List<HitResult> byType = Collision.trace(
                        body.level(),
                        new Vec3(body.getX(), body.getY() + 5.0, body.getZ()),
                        new Vec3(body.getX(), body.getY() + 0.2, body.getZ()))
                .byObjectTypes(CollisionChannels.HURT_ID)
                .world(false)
                .multi();
        assertEq(helper, "both are found as hurt volumes", 2, byType.size());
        assertTrue(
                helper,
                "and every object-type hit counts as blocking",
                byType.stream().allMatch(HitResult::blocking));
        helper.succeed();
    }

    /**
     * <b>A profile query asks as the profile, and both sides are asked</b>: a trigger does not see hurt
     * boxes (neither side answers the other), so precise first does not apply — it finds the entity's
     * own box.
     *
     * <p>Then one hurt box is made to answer triggers. It is still not met — the trigger's own table
     * ignores hurt boxes, and a meeting is the weaker of the two answers — and, the half that is easy
     * to get wrong, the body is <b>still</b> met: precise first yields only to a volume the query would
     * actually meet. Asking only "does a volume answer the channel" would leave this entity invisible
     * to every trigger in the game.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTriggerQueryFindsTheBodyNotItsHurtBoxes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        Vec3 at = new Vec3(body.getX(), body.getY() + 1.0, body.getZ());
        List<OverlapResult> found = Collision.overlap(body.level(), EsShape.sphere(2f), UPRIGHT, at)
                .byProfile(CollisionProfiles.TRIGGER)
                .world(false)
                .filter(entity -> entity == body)
                .multi();
        assertEq(helper, "one thing is found: " + found, 1, found.size());
        assertTrue(helper, "and it is the body, not a part", found.get(0).isBody());
        assertEq(helper, "of the pig", body, found.get(0).entity());

        stack.low().setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.OVERLAP);
        ESGameTestHelpers.tick(body);
        List<OverlapResult> again = Collision.overlap(body.level(), EsShape.sphere(2f), UPRIGHT, at)
                .byProfile(CollisionProfiles.TRIGGER)
                .world(false)
                .filter(entity -> entity == body)
                .multi();
        assertEq(
                helper,
                "a hurt box answering triggers is still not met, because the trigger ignores it",
                1,
                again.size());
        assertTrue(helper, "and the body still is", again.get(0).isBody());
        helper.succeed();
    }

    /**
     * <b>A channel query limited to object types</b> meets only those, still asking responses: an
     * attack that should only ever cut hurt boxes passes a plain pig by (doc 41 §7.3).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onlyObjectTypesLimitsAChannelQuery(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        assertEq(
                helper,
                "unlimited, the pig's box is met",
                1,
                down(pig, 5.0, 0.2).world(false).multi().size());
        assertTrue(
                helper,
                "limited to hurt boxes, it is not",
                down(pig, 5.0, 0.2)
                        .world(false)
                        .onlyObjectTypes(CollisionChannels.HURT_ID)
                        .multi()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * <b>A ray that starts inside a volume meets it first, where it starts</b> — Unreal's initial
     * overlap for a raycast: time zero, starting penetrating, facing back along the ray
     * ({@code ConvertQueryImpactHitImp}). Whatever it was told about initial overlaps: only a sweep's
     * filter ever discards one ({@code FCollisionQueryFilterCallback::PostFilterImp}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRayThatStartsInsideAVolumeMeetsItWhereItStarts(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        Vec3 from = new Vec3(body.getX(), body.getY() + 3.0, body.getZ());

        List<HitResult> hits = down(body, 3.0, 0.2).world(false).multi();

        assertEq(helper, "the volume it starts in, then the one below: " + hits, 2, hits.size());
        HitResult first = hits.get(0);
        assertEq(helper, "first, the one it starts inside", stack.high(), first.volume());
        assertTrue(helper, "at time zero, starting penetrating", first.time() == 0f && first.startPenetrating());
        assertTrue(
                helper,
                "met where the ray starts: " + first.impactPoint(),
                first.impactPoint().distanceTo(from) < 1.0E-6);
        assertTrue(helper, "facing back up the ray: " + first.normal(), first.normal().y > 0.99f);
        assertEq(helper, "then the low one", stack.low(), hits.get(1).volume());
        assertEq(
                helper,
                "and a ray told not to find initial overlaps still finds it",
                stack.high(),
                down(body, 3.0, 0.2)
                        .world(false)
                        .findInitialOverlaps(false)
                        .multi()
                        .get(0)
                        .volume());

        // and slanting, so "back along the ray" is not also "straight up"
        Vec3 aside = from.add(1.0, -1.0, 0.0);
        HitResult slanted = Collision.trace(body.level(), from, aside)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .multi()
                .get(0);
        Vector3f back = new Vector3f(-1f, 1f, 0f).normalize();
        assertEq(helper, "a slanting ray meets it too", stack.high(), slanted.volume());
        assertTrue(
                helper,
                "facing back along itself: " + slanted.normal(),
                slanted.normal().dot(back) > 0.999f);
        helper.succeed();
    }

    /**
     * <b>A sweep told not to find initial overlaps leaves out what it starts in</b> — a volume and a
     * body alike — and still meets what it travels into. Unreal's {@code bFindInitialOverlaps}, which
     * once changed nothing but the volumes, and those only by accident of Box3D's own casts.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSweepToldNotToFindInitialOverlapsLeavesThemOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        Vec3 from = new Vec3(body.getX(), body.getY() + 3.0, body.getZ());
        Vec3 to = new Vec3(body.getX(), body.getY() + 0.2, body.getZ());
        EsShape bead = EsShape.sphere(0.1f);

        List<HitResult> by = Collision.sweep(body.level(), bead, UPRIGHT, from, to)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .multi();
        assertEq(
                helper,
                "by default the volume it starts in is met first: " + by,
                stack.high(),
                by.get(0).volume());
        assertTrue(helper, "at time zero", by.get(0).time() == 0f && by.get(0).startPenetrating());

        List<HitResult> without = Collision.sweep(body.level(), bead, UPRIGHT, from, to)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .findInitialOverlaps(false)
                .multi();
        assertTrue(
                helper,
                "told not to, it is left out: " + without,
                without.stream().noneMatch(hit -> hit.volume() == stack.high()));
        assertTrue(
                helper,
                "and the one it travels into is still met: " + without,
                without.stream().anyMatch(hit -> hit.volume() == stack.low()));

        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Vec3 inside = plain.getBoundingBox().getCenter();
        Vec3 below = inside.add(0.0, -0.3, 0.0);
        assertTrue(
                helper,
                "a sweep starting inside a body meets it at time zero",
                Collision.sweep(plain.level(), bead, UPRIGHT, inside, below)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .filter(entity -> entity == plain)
                        .multi()
                        .stream()
                        .anyMatch(hit -> hit.entity() == plain && hit.isBody() && hit.time() == 0f));
        assertTrue(
                helper,
                "and told not to find initial overlaps, it does not",
                Collision.sweep(plain.level(), bead, UPRIGHT, inside, below)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .filter(entity -> entity == plain)
                        .findInitialOverlaps(false)
                        .multi()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * <b>A sweep meets the blocks with its shape</b> (doc 41 §16.1 #7) — Unreal's sweep against static
     * geometry: a sphere dropped onto the floor stops with its middle a radius above it, one sent at a wall runs
     * into it a radius short of its face, and one skimming the floor from the start is inside the blocks and meets
     * nothing more of them — they are one body to a sweep, as Unreal's level geometry is one mesh.
     *
     * <p>It used to be the centre's path alone: the sphere sank half into the floor and the wall was met by its
     * middle — a ground trace's spot for a shape landed a radius underground.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSweepMeetsTheBlocksWithItsShape(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        BlockPos wall = new BlockPos(5, 2, 3);
        helper.setBlock(wall, Blocks.STONE);
        try {
            var level = helper.getLevel();
            EsShape ball = EsShape.sphere(0.25f);
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();

            Vec3 above = helper.absoluteVec(new Vec3(2.5, 3.0, 3.5));
            HitResult landed = Collision.sweep(level, ball, UPRIGHT, above, above.subtract(0.0, 2.0, 0.0))
                    .byProfile(CollisionProfiles.BLOCK_ALL)
                    .single();
            assertTrue(
                    helper,
                    "a dropped sphere lands on the floor",
                    landed != null && landed.isBlock() && !landed.startPenetrating());
            assertTrue(
                    helper,
                    "⭐ with its middle a radius above it: " + landed.location(),
                    Math.abs(landed.location().y - (floor + 0.25)) < 1e-3);
            assertTrue(
                    helper,
                    "touching it at its bottom: " + landed.impactPoint(),
                    Math.abs(landed.impactPoint().y - floor) < 1e-3);

            // clear of the floor, level with the middle of the wall block's row
            Vec3 ahead = helper.absoluteVec(new Vec3(2.5, 2.5, 3.5));
            HitResult walled = Collision.sweep(level, ball, UPRIGHT, ahead, ahead.add(3.0, 0.0, 0.0))
                    .byProfile(CollisionProfiles.BLOCK_ALL)
                    .single();
            double face = helper.absolutePos(wall).getX();
            assertTrue(
                    helper,
                    "⭐ runs into the wall a radius short of its face: " + (walled == null ? null : walled.location()),
                    walled != null && walled.isBlock() && Math.abs(walled.location().x - (face - 0.25)) < 1e-3);

            Vec3 skimming = helper.absoluteVec(new Vec3(1.5, 2.1, 1.5));
            List<HitResult> skim = Collision.sweep(level, ball, UPRIGHT, skimming, skimming.add(2.0, 0.0, 0.0))
                    .byProfile(CollisionProfiles.BLOCK_ALL)
                    .multi();
            assertTrue(
                    helper,
                    "⭐ skimming the floor meets it where it starts, and no more of it: " + skim,
                    skim.size() == 1 && skim.get(0).isBlock() && skim.get(0).startPenetrating());
            assertTrue(
                    helper,
                    "and told not to find what it starts in, nothing",
                    Collision.sweep(level, ball, UPRIGHT, skimming, skimming.add(2.0, 0.0, 0.0))
                            .byProfile(CollisionProfiles.BLOCK_ALL)
                            .findInitialOverlaps(false)
                            .multi()
                            .isEmpty());
        } finally {
            helper.setBlock(wall, Blocks.AIR);
        }
        helper.succeed();
    }

    /**
     * <b>A sphere grazing a body's top edge</b>: its {@code Impact Normal} is the face it ran into —
     * Unreal's {@code FindGeometryOpposingNormal} for a box ({@code Chaos/AABB.h}) — and its
     * {@code Normal} leans from the edge towards the sphere's middle, as a sweep's does in Unreal. Both
     * were once the direction from the box's middle, which on an edge is neither.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSphereGrazingABodysEdgeFacesTheFaceItRanInto(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var box = pig.getBoundingBox();
        double y = box.maxY + 0.05;
        Vec3 from = new Vec3(box.minX - 1.0, y, (box.minZ + box.maxZ) / 2);
        Vec3 to = new Vec3(box.maxX + 1.0, y, (box.minZ + box.maxZ) / 2);

        List<HitResult> hits = Collision.sweep(pig.level(), EsShape.sphere(0.1f), UPRIGHT, from, to)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .filter(entity -> entity == pig)
                .multi();

        assertEq(helper, "the pig's box was met: " + hits, 1, hits.size());
        HitResult hit = hits.get(0);
        assertTrue(helper, "facing the side it ran into: " + hit.impactNormal(), hit.impactNormal().x < -0.99f);
        assertTrue(
                helper,
                "while its Normal leans up and back, towards the sphere: " + hit.normal(),
                hit.normal().x < -0.5f && hit.normal().y > 0.2f);
        helper.succeed();
    }

    /** The same on a box volume, in the volume's own frame whichever way the body faces. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSphereGrazingABoxVolumesEdgeFacesTheFaceItRanInto(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent crate = ColliderGameTest.mounted(helper, pig, c -> {
            c.shape().kind = EsShape.Kind.BOX;
            c.shape().halfExtents.set(0.3f, 0.3f, 0.3f);
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        Vec3 centre = crate.worldPositionAbsolute();
        Quaternionf turn = new Quaternionf(crate.worldRotation());
        float half = 0.3f * crate.worldScale(new Vector3f()).y;
        Vector3f start = turn.transform(new Vector3f(-1f, half + 0.03f, 0f));
        Vector3f end = turn.transform(new Vector3f(1f, half + 0.03f, 0f));

        List<HitResult> hits = Collision.sweep(
                        pig.level(),
                        EsShape.sphere(0.05f),
                        UPRIGHT,
                        centre.add(start.x, start.y, start.z),
                        centre.add(end.x, end.y, end.z))
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .bodies(false)
                .multi();

        assertTrue(
                helper,
                "the crate was met first: " + hits,
                !hits.isEmpty() && hits.get(0).volume() == crate);
        HitResult hit = hits.get(0);
        Vector3f side = turn.transform(new Vector3f(-1f, 0f, 0f));
        Vector3f up = turn.transform(new Vector3f(0f, 1f, 0f));
        assertTrue(
                helper,
                "facing the side it ran into: " + hit.impactNormal() + " vs " + side,
                hit.impactNormal().dot(side) > 0.99f);
        assertTrue(
                helper,
                "while its Normal leans up and back, towards the sphere: " + hit.normal(),
                hit.normal().dot(side) > 0.5f && hit.normal().dot(up) > 0.2f);
        helper.succeed();
    }

    /**
     * <b>A volume told to ignore a body leaves it out of its own sweeps</b> — Unreal's
     * {@code IgnoreActorWhenMoving}, which counts for the component's moves: {@code Collision.sweepVolume}
     * and an attack swinging that volume alike; and takes it back when told to.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeToldToIgnoreABodyLeavesItOutOfItsSweeps(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig thrower = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        ColliderComponent knife = ColliderGameTest.mounted(helper, thrower, c -> {
            c.setProfile(CollisionProfiles.ATTACK_VOLUME);
            c.setCollisionEnabled(true);
            c.shape().radius = 0.2f;
        });
        Pig target = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ESGameTestHelpers.tick(thrower);
        Vec3 above = new Vec3(target.getX(), target.getY() + 3.0, target.getZ());
        Vec3 through = new Vec3(target.getX(), target.getY() + 0.3, target.getZ());

        assertTrue(
                helper,
                "the knife's sweep meets the target",
                Collision.sweepVolume(knife, above, through).multi().stream().anyMatch(h -> h.entity() == target));
        assertTrue(
                helper,
                "and so does an attack swinging it",
                Attacks.by(thrower).volume(knife).sweep(above, through).stream().anyMatch(h -> h.target() == target));

        knife.ignoreWhenOverlapping(target, true);
        assertTrue(
                helper,
                "told to ignore it, its sweep does not",
                Collision.sweepVolume(knife, above, through).multi().stream().noneMatch(h -> h.entity() == target));
        assertTrue(
                helper,
                "nor does the attack",
                Attacks.by(thrower).volume(knife).sweep(above, through).stream().noneMatch(h -> h.target() == target));

        knife.ignoreWhenOverlapping(target, false);
        assertTrue(
                helper,
                "and told to see it again, it does",
                Collision.sweepVolume(knife, above, through).multi().stream().anyMatch(h -> h.entity() == target));
        helper.succeed();
    }

    // ---- edge cases ----

    /**
     * <b>A ray's normal on a volume is the surface's</b> — Unreal's line trace: {@code Normal} is the
     * {@code ImpactNormal} and {@code Location} the {@code ImpactPoint} (as {@code FHitResult} documents them).
     *
     * <p>It used to be the direction between the location, worked out in doubles, and the backend's
     * point, a float measured from an origin up to a thousand blocks off: the float noise between the two.
     * Straight down onto a sphere, this very scene read (0, ±1, 0) at random.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRaysNormalOnAVolumeIsItsSurfaces(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        HitResult hit = fromAbove(stack, null).get(0);
        assertEq(helper, "the high sphere is met first", stack.high(), hit.volume());
        assertTrue(helper, "facing straight up, off its top: " + hit.normal(), hit.normal().y > 0.9999f);
        assertTrue(helper, "the normal is the impact normal", hit.normal().distance(hit.impactNormal()) < 1.0E-6f);
        assertTrue(helper, "and the location the impact point", hit.location().distanceTo(hit.impactPoint()) < 1.0E-9);
        helper.succeed();
    }

    /**
     * <b>Initial overlaps, as Unreal's three questions treat them</b> ({@code TSQTraits::GetQueryFlags},
     * {@code FCollisionQueryFilterCallback::PostFilterImp}): a sweep's multi goes on past a blocker it starts
     * inside, a sweep's test does not count one, a sweep's single does whatever it was told about initial
     * overlaps — and a ray stops at one, every question.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void initialOverlapsAreAnsweredAsUnrealDoes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());
        Pig body = stack.body();
        Vec3 inside = new Vec3(body.getX(), body.getY() + 3.0, body.getZ());
        Vec3 below = new Vec3(body.getX(), body.getY() + 0.2, body.getZ());
        EsShape bead = EsShape.sphere(0.1f);
        Supplier<TraceQuery> sweep = () -> Collision.sweep(body.level(), bead, UPRIGHT, inside, below)
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .filter(entity -> entity == body);

        List<HitResult> multi = sweep.get().multi();
        assertEq(helper, "a sweep's multi reports the blocker it starts in, and goes on: " + multi, 2, multi.size());
        assertTrue(
                helper,
                "the first, blocking and starting penetrating",
                multi.get(0).volume() == stack.high()
                        && multi.get(0).blocking()
                        && multi.get(0).startPenetrating());
        assertEq(helper, "then the one below", stack.low(), multi.get(1).volume());
        assertTrue(
                helper,
                "its test does not count what it starts in",
                !sweep.get().test());
        assertEq(helper, "its single does", stack.high(), sweep.get().single().volume());
        assertEq(
                helper,
                "even told not to find initial overlaps — Unreal's single never asks",
                stack.high(),
                sweep.get().findInitialOverlaps(false).single().volume());
        assertTrue(
                helper,
                "while its multi, told so, leaves it out",
                sweep.get().findInitialOverlaps(false).multi().stream().noneMatch(hit -> hit.volume() == stack.high()));

        stack.low().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(body);
        assertTrue(
                helper,
                "a blocker it travels into is a test's answer",
                sweep.get().test());

        List<HitResult> ray = down(body, 3.0, 0.2)
                .world(false)
                .filter(entity -> entity == body)
                .multi();
        assertEq(helper, "a ray stops at the blocker it starts in: " + ray, 1, ray.size());
        assertTrue(
                helper,
                "and its test counts it",
                down(body, 3.0, 0.2)
                        .world(false)
                        .filter(entity -> entity == body)
                        .test());
        helper.succeed();
    }

    /**
     * <b>A sweep setting off beside a body has not started inside it</b> — the capsule is half a block
     * from the pig, inside the box grown by its bounding radius and not touching it.
     *
     * <p>That grown box was once answered as "starts inside": moving through the pig, it was an initial
     * overlap and dropped with {@code findInitialOverlaps(false)}; moving away, it hit the pig at time zero.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSweepSettingOffBesideABodyHasNotStartedInIt(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var box = pig.getBoundingBox();
        double y = (box.minY + box.maxY) / 2;
        double z = (box.minZ + box.maxZ) / 2;
        Vec3 beside = new Vec3(box.maxX + 0.5, y, z);
        EsShape capsule = EsShape.capsule(0.1f, 0.8f);
        BiFunction<Vec3, Vec3, TraceQuery> sweep =
                (from, to) -> Collision.sweep(pig.level(), capsule, UPRIGHT, from, to)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .filter(entity -> entity == pig);

        assertTrue(
                helper,
                "moving away, it meets nothing",
                sweep.apply(beside, beside.add(2.0, 0.0, 0.0)).multi().isEmpty());
        List<HitResult> through =
                sweep.apply(beside, beside.add(-3.0, 0.0, 0.0)).multi();
        assertEq(helper, "moving through, it meets the pig: " + through, 1, through.size());
        HitResult hit = through.get(0);
        assertTrue(
                helper,
                "not at the start, and not as starting inside: " + hit.time(),
                hit.time() > 0.05f && !hit.startPenetrating());
        assertEq(helper, "where the capsule's side reaches the box", box.maxX + 0.1, hit.location().x, 0.02);
        assertEq(
                helper,
                "and told not to find initial overlaps, it still meets it",
                1,
                sweep.apply(beside, beside.add(-3.0, 0.0, 0.0))
                        .findInitialOverlaps(false)
                        .multi()
                        .size());
        helper.succeed();
    }

    /**
     * <b>A filter that asks a question of its own does not cut the cast short</b>.
     *
     * <p>The filter used to run inside the native cast. A line of sight asked from it re-aimed the
     * backend's one cast callback, and the outer cast saw no volume after the first it filtered.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFilterThatAsksAQuestionDoesNotCutTheCast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        List<HitResult> hits = down(body, 5.0, 0.2)
                .world(false)
                .filter(entity -> {
                    Collision.trace(
                                    body.level(),
                                    new Vec3(body.getX(), body.getY() + 6.0, body.getZ()),
                                    new Vec3(body.getX(), body.getY() + 0.1, body.getZ()))
                            .byChannel(CollisionChannels.ATTACK_ID)
                            .world(false)
                            .multi();
                    return entity == body;
                })
                .multi();
        assertEq(helper, "both volumes, as without the filter's question: " + hits, 2, hits.size());
        helper.succeed();
    }

    /**
     * <b>Precise first steps aside only for volumes the query would really meet</b> (doc 41 §3.4) — as
     * this query asks them: left out ({@code volumes(false)}, {@code ignoreVolumes}), or the very volume
     * asking, the body is met instead.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyStepsAsideOnlyForVolumesTheQueryMeets(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        assertTrue(
                helper,
                "asked with volumes, the body steps aside",
                fromAbove(stack, null).stream().noneMatch(HitResult::isBody));
        List<HitResult> noVolumes = down(body, 5.0, 0.2)
                .world(false)
                .volumes(false)
                .filter(e -> e == body)
                .multi();
        assertTrue(
                helper,
                "leaving volumes out, the body is met: " + noVolumes,
                noVolumes.size() == 1 && noVolumes.get(0).isBody());
        List<HitResult> ignored = down(body, 5.0, 0.2)
                .world(false)
                .ignoreVolumes(stack.high(), stack.low())
                .filter(e -> e == body)
                .multi();
        assertTrue(
                helper,
                "ignoring both volumes, the body is met: " + ignored,
                ignored.size() == 1 && ignored.get(0).isBody());

        ESGameTestHelpers.buildFloor(helper);
        Pig lone = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        ColliderComponent only =
                ColliderGameTest.mounted(helper, lone, c -> c.setProfile(CollisionProfiles.OVERLAP_ALL));
        ESGameTestHelpers.tick(lone);
        ESGameTestHelpers.tick(lone);
        assertTrue(
                helper,
                "a volume asking about its own body finds it — it is its body's only volume",
                Collision.overlapVolume(only).world(false).filter(e -> e == lone).multi().stream()
                        .anyMatch(found -> found.isBody() && found.entity() == lone));
        helper.succeed();
    }

    /**
     * <b>A query at nowhere meets nothing and moves nothing</b> — a not-a-number point, an infinite end — and
     * one with a shape of no size or a turn of no direction is asked rather than thrown at.
     *
     * <p>MineBox3D refuses all four with an exception, which from a script's zero radius was a failed tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aQueryAtNowhereMeetsNothing(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var level = pig.level();
        Vec3 here = pig.getBoundingBox().getCenter();
        assertTrue(
                helper,
                "an overlap at not-a-number meets nothing",
                Collision.overlap(level, EsShape.sphere(1f), UPRIGHT, new Vec3(Double.NaN, here.y, here.z))
                        .multi()
                        .isEmpty());
        assertTrue(
                helper,
                "nor does a trace to infinity",
                Collision.trace(level, here, new Vec3(Double.POSITIVE_INFINITY, here.y, here.z))
                        .multi()
                        .isEmpty());
        CollisionWorld.of(level);
        Quaternionf none = new Quaternionf(0f, 0f, 0f, 0f);
        Collision.overlap(level, EsShape.sphere(0f), none, here)
                .world(false)
                .bodies(false)
                .multi();
        Collision.sweep(level, EsShape.box(Float.NaN, 0.1f, 0.1f), none, here, here.add(1.0, 0.0, 0.0))
                .world(false)
                .bodies(false)
                .multi();
        Collision.sweep(level, EsShape.capsule(-1f, Float.POSITIVE_INFINITY), UPRIGHT, here, here.add(0.0, 1.0, 0.0))
                .world(false)
                .bodies(false)
                .multi();
        helper.succeed();
    }

    /**
     * <b>Blocks are asked without loading anything, and without end</b>.
     *
     * <p>A trace once used {@code Level.clip}, which on a server loads — and generates — every chunk it
     * crosses; an overlap far outside the world's height ran a loop whose bound had overflowed an
     * {@code int}, forever.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void blocksAreAskedWithoutLoadingAChunk(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var level = helper.getLevel();
        Vec3 here = pig.getBoundingBox().getCenter();
        Vec3 far = here.add(2000.0, 0.0, 0.0);
        int farX = SectionPos.blockToSectionCoord(far.x);
        int farZ = SectionPos.blockToSectionCoord(far.z);
        assertTrue(
                helper,
                "the far chunk is not loaded to begin with",
                !level.getChunkSource().hasChunk(farX, farZ));
        Collision.trace(level, here, far)
                .byChannel(CollisionChannels.VISIBILITY_ID)
                .bodies(false)
                .volumes(false)
                .multi();
        assertTrue(
                helper,
                "and a trace out to it has not loaded it",
                !level.getChunkSource().hasChunk(farX, farZ));

        assertTrue(
                helper,
                "an overlap three billion blocks up answers, and meets nothing",
                Collision.overlap(level, EsShape.sphere(1f), UPRIGHT, new Vec3(here.x, 3.0E9, here.z))
                        .multi()
                        .isEmpty());
        assertTrue(
                helper,
                "nor three billion blocks out",
                Collision.overlap(level, EsShape.sphere(1f), UPRIGHT, new Vec3(3.0E9, here.y, here.z))
                        .multi()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * <b>A name nothing registered finds nothing</b> — not even a body whose table answers every channel.
     *
     * <p>The body's table once answered the unknown name with its {@code *} row, and a typo in a channel found
     * every body on {@code OverlapAll}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUnknownChannelFindsNothing(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Body.of(pig).setProfile(CollisionProfiles.OVERLAP_ALL);
        try {
            assertTrue(
                    helper,
                    "a known channel meets the pig — on " + Body.profileOf(pig).id() + ", alive "
                            + pig.isAlive() + ", at " + pig.position() + ", the ray meeting "
                            + down(pig, 5.0, 0.2).world(false).multi(),
                    !down(pig, 5.0, 0.2)
                            .world(false)
                            .filter(e -> e == pig)
                            .multi()
                            .isEmpty());
            assertTrue(
                    helper,
                    "an unknown channel does not",
                    down(pig, 5.0, 0.2)
                            .byChannel("es:no_such_channel")
                            .filter(e -> e == pig)
                            .multi()
                            .isEmpty());
            assertTrue(
                    helper,
                    "nor an unknown profile",
                    down(pig, 5.0, 0.2)
                            .byProfile("es:no_such_profile")
                            .filter(e -> e == pig)
                            .multi()
                            .isEmpty());
        } finally {
            Body.of(pig).setProfile(null);
        }
        helper.succeed();
    }

    /**
     * <b>An object-type query finds a volume that ignores every channel</b> — it asks what a volume is,
     * never what it answers, as Unreal's does.
     *
     * <p>Such a volume once had no bit in its native mask, and Box3D wants one either way.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectTypeQueryFindsAVolumeThatAnswersNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponseToAll(ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(stack.body());
        Pig body = stack.body();
        List<HitResult> byType = Collision.trace(
                        body.level(),
                        new Vec3(body.getX(), body.getY() + 5.0, body.getZ()),
                        new Vec3(body.getX(), body.getY() + 0.2, body.getZ()))
                .byObjectTypes(CollisionChannels.HURT_ID)
                .world(false)
                .multi();
        assertTrue(
                helper,
                "the volume answering nothing is found as what it is: " + byType,
                byType.stream().anyMatch(hit -> hit.volume() == stack.high()));
        assertTrue(
                helper,
                "while a channel query passes it by",
                fromAbove(stack, null).stream().noneMatch(hit -> hit.volume() == stack.high()));
        helper.succeed();
    }

    /** <b>A box with a negative half extent is the same box</b> — a pin can hand one in; sizes are sizes. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBoxWithANegativeHalfExtentIsTheSameBox(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Vec3 centre = pig.getBoundingBox().getCenter();
        assertTrue(
                helper,
                "a box of -0.5 on every side overlaps the pig it is centred on",
                Collision.overlap(pig.level(), EsShape.box(-0.5f, -0.5f, -0.5f), UPRIGHT, centre)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .filter(e -> e == pig)
                        .multi()
                        .stream()
                        .anyMatch(found -> found.entity() == pig));
        helper.succeed();
    }

    /**
     * <b>A ray that starts inside a block meets it where it starts, facing back</b> — the initial overlap,
     * as for a volume, where vanilla's clip reports it a thousandth of the way along facing an axis. And a ray
     * of no length meets nothing at all, as Unreal traces none ({@code TSceneCastCommonImpWithRetryRequest}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRayStartingInABlockMeetsItWhereItStarts(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        BlockPos stone = new BlockPos(4, 5, 4);
        helper.setBlock(stone, Blocks.STONE);
        Vec3 inside = Vec3.atCenterOf(helper.absolutePos(stone));
        Vec3 out = inside.add(0.0, 3.0, 0.0);
        List<HitResult> hits = Collision.trace(helper.getLevel(), inside, out)
                .byChannel(CollisionChannels.ATTACK_ID)
                .bodies(false)
                .volumes(false)
                .multi();
        assertEq(helper, "the stone is met: " + hits, 1, hits.size());
        HitResult hit = hits.get(0);
        assertTrue(helper, "at time zero, starting inside it", hit.time() == 0f && hit.startPenetrating());
        assertTrue(helper, "where the ray starts", hit.location().distanceTo(inside) < 1.0E-9);
        assertTrue(helper, "facing back down the ray: " + hit.normal(), hit.normal().y < -0.999f);
        assertTrue(
                helper,
                "a ray of no length meets nothing, the block it stands in included",
                Collision.trace(helper.getLevel(), inside, inside)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .multi()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * <b>A dying body's volumes are out of every query</b>, as its box already was.
     *
     * <p>Through the twenty ticks of a death, a mob's hurt boxes once still took a cleave's hits, its grabs and
     * its radial damage.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDyingBodysVolumesAreMetByNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Stack stack = stacked(helper);
        Pig body = stack.body();
        assertEq(
                helper, "alive, both volumes are met", 2, fromAbove(stack, null).size());
        float health = body.getHealth();
        body.setHealth(0f);
        try {
            assertTrue(helper, "dying, neither is", fromAbove(stack, null).isEmpty());
        } finally {
            body.setHealth(health);
        }
        helper.succeed();
    }
}
