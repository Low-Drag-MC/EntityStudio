package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The questions gameplay asks</b> — {@code CollisionQueries}, against real bodies in a real level.
 *
 * <p>The layer below this one is asserted in {@code CollisionBackendGameTest} (does the native world
 * answer) and {@code ColliderGameTest} (is a volume where its object is). What is left, and what is
 * here, is the part with the actual rules in it: who is left out, what {@code BLOCK} means, and
 * whether a cast that met something in front of a blocker still reports it.
 *
 * <p>⚠️ Skips when the natives are absent, like every other query test — see
 * {@link CollisionBackendGameTest}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionQueryGameTest {

    private CollisionQueryGameTest() {
    }

    private static final String BATCH = "collider";
    private static final Quaternionf UPRIGHT = new Quaternionf();

    /**
     * One body carrying two hurt volumes, stacked — {@code high} at three blocks up and {@code low}
     * at one.
     *
     * <p>⚠️ <b>Stacked, and cast at from above, because game test scenes share one level and the
     * collision world is per level.</b> A horizontal ray is the obvious way to line two volumes up
     * and it runs straight into the neighbouring test's scene: written that way first, three of
     * these reported one contact too many, and every one of the extras belonged to somebody else's
     * pig six blocks along. Nothing is ever above a scene, so a vertical cast can only meet what
     * this test put there.
     */
    private record Stack(Pig body, ColliderComponent high, ColliderComponent low) {
    }

    private static Stack stacked(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("body");
            root.addChild(volume("High", 3f));
            root.addChild(volume("Low", 1f));
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new java.util.ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "two volumes are on it", 2, on.size());
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        // document order: High was added first
        return new Stack(body, on.get(0), on.get(1));
    }

    private static com.lowdragmc.entitystudio.runtime.prefab.ESObject volume(String name, float y) {
        var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject(name);
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.SPHERE;
        collider.shape().radius = 0.4f;
        collider.offset().set(0f, y, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    /** A ray straight down through both volumes — the high one first. */
    private static List<CollisionQueries.Contact> fromAbove(Stack stack, Entity except) {
        Pig body = stack.body();
        return CollisionQueries.cast(body.level(), null,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 5.0, body.getZ()),
                UPRIGHT,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 0.2, body.getZ()),
                CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, except);
    }

    /**
     * ⭐⭐⭐ <b>An overlapping volume does not stop a cast</b>, and the one behind it is still met.
     *
     * <p>The assertion this whole multi-hit path exists for, and the one that a nearest-hit cast
     * cannot pass: with both volumes merely overlapping, a cast through both must report
     * <b>both</b>, in order.
     *
     * <p>⚠️ It is also what <b>verifies Box3D's callback contract</b>, which the bindings do not
     * write down. {@code ReportHit} steers the cast by its return value, and this project is
     * relying on {@code -1} meaning "ignore and carry on unclipped" — read off Box2D v3, which this
     * is a port of, rather than measured. If that is wrong, this test says so instead of a sword
     * quietly stopping at the first thing it grazed.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlappingVolumeDoesNotStopACast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Stack stack = stacked(helper);

        List<CollisionQueries.Contact> contacts = fromAbove(stack, null);

        assertEq(helper, "both volumes were met", 2, contacts.size());
        assertEq(helper, "the high one first", stack.high(), contacts.get(0).collider());
        assertEq(helper, "then the low one", stack.low(), contacts.get(1).collider());
        assertTrue(helper, "and neither stopped the cast",
                !contacts.get(0).blocking() && !contacts.get(1).blocking());
        assertTrue(helper, "the fractions are in order",
                contacts.get(0).fraction() < contacts.get(1).fraction());
        assertTrue(helper, "and nothing blocked", CollisionQueries.blocker(contacts) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>{@code BLOCK} ends the cast where it stands</b> — nothing behind it is met.
     *
     * <p>The other half, and the half that proves the clip actually happens: with the <i>near</i>
     * volume blocking, the far one must be absent. A callback that reported everything regardless
     * would pass the test above and fail this one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockingVolumeEndsTheCast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());

        List<CollisionQueries.Contact> contacts = fromAbove(stack, null);

        assertEq(helper, "only the high one was met", 1, contacts.size());
        assertEq(helper, "and it is the high volume", stack.high(), contacts.get(0).collider());
        assertTrue(helper, "reported as blocking", contacts.get(0).blocking());
        assertEq(helper, "which is what blocker() answers",
                contacts.get(0), CollisionQueries.blocker(contacts));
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
            helper.succeed();
            return;
        }
        Stack stack = stacked(helper);
        stack.low().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());

        List<CollisionQueries.Contact> contacts = fromAbove(stack, null);

        assertEq(helper, "both were met", 2, contacts.size());
        assertTrue(helper, "the high one did not stop it", !contacts.get(0).blocking());
        assertTrue(helper, "the low one did", contacts.get(1).blocking());
        assertEq(helper, "and first() is still the nearest thing met, not the blocker",
                stack.high(), CollisionQueries.first(contacts).collider());
        helper.succeed();
    }

    /**
     * <b>Four volumes the broad phase reports <i>out of order</i>, and the one the cast meets
     * first.</b>
     *
     * <h2>⚠️ The fan is the fixture</h2>
     *
     * <p>Stacked straight up, Box3D happens to report a vertical ray's hits nearest-first — measured
     * here for two through twelve volumes, both insertion orders. Fanned sideways it does not: the
     * tree splits on x, and with four the reported order is
     * {@code [0.787, 0.831, 0.720, 0.922]} — the <b>nearest</b> volume third. That is not a quirk to
     * work around, it is the contract: the walk is a plain stack over the tree with no ordering by
     * distance in it at all.
     *
     * <p>So this arrangement is not decoration; it is the only one in which the difference between
     * "stop when a blocking hit is reported" and "stop at the nearest blocking hit" is visible. The
     * numbers are asserted below, because a fixture that quietly went back to sorted would leave a
     * test that cannot fail.
     *
     * @return the four volumes, <b>nearest first</b>
     */
    private static List<ColliderComponent> fanned(GameTestHelper helper, Pig body) {
        CollisionChannels.bootstrap();
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("fan");
            for (int k = 0; k < 4; k++) {
                var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("V" + k);
                ColliderComponent collider = new ColliderComponent();
                collider.shape().kind = EsShape.Kind.SPHERE;
                collider.shape().radius = 0.4f;
                collider.offset().set((k % 3 - 1) * 0.35f, 0.6f + k * 0.6f, 0f);
                carrier.addComponent(collider);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new java.util.ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "four volumes are on it", 4, on.size());
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        // document order is bottom-up, and the cast comes down from above
        java.util.Collections.reverse(on);
        return on;
    }

    /** The ray the fan is arranged around: straight down, through all four. */
    private static List<CollisionQueries.Contact> throughTheFan(Pig body) {
        return CollisionQueries.cast(body.level(), null,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 9.0, body.getZ()),
                UPRIGHT,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 0.1, body.getZ()),
                CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, null);
    }

    /**
     * ⭐⭐⭐ <b>A blocker hides everything behind it — even when the tree finds it last.</b>
     *
     * <p>The truncation used to be done by returning "stop" from the sink, which happens
     * <b>during</b> the tree walk. That walk is not ordered by distance ({@link #fanned}), so the
     * cast ended at whichever blocking volume the tree reached first and reported, sorted and
     * blameless-looking, a list with things in it that were <i>behind</i> the blocker.
     *
     * <p>Here the nearest volume is the one that blocks and the tree reports it <b>third</b>. The old
     * code let the two it had already seen through — an arrow that stops at a shield, and a list
     * still claiming it grazed two things on the far side of it. Everything is collected and cut by
     * distance now, so the answer is the blocker and nothing else.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockerHidesEverythingBehindItEvenWhenTheTreeFindsItLast(
            GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        List<ColliderComponent> fan = fanned(helper, body);

        // ---- the premise: the broad phase does NOT hand them over nearest first ----
        List<ColliderComponent> reported = new java.util.ArrayList<>();
        CollisionWorld world = CollisionWorld.existing(body.level());
        world.castAll(null,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 9.0, body.getZ()),
                UPRIGHT,
                new net.minecraft.world.phys.Vec3(body.getX(), body.getY() + 0.1, body.getZ()),
                CollisionChannels.bit(CollisionChannels.ATTACK_ID),
                CollisionChannels.bit(CollisionChannels.HURT_ID),
                (owner, point, normal, fraction) -> {
                    reported.add((ColliderComponent) owner);
                    return false;
                });
        EntityStudio.LOGGER.info("[es-test] the nearest volume is reported at index {}, and the "
                        + "second-nearest at index {}",
                reported.indexOf(fan.get(0)), reported.indexOf(fan.get(1)));
        assertEq(helper, "the broad phase saw all four", 4, reported.size());
        assertTrue(helper, "two volumes are reported before the nearest one, which is what makes "
                        + "the difference between the two truncations visible at all",
                reported.indexOf(fan.get(0)) >= 2);
        assertEq(helper, "and the second-nearest is the one it reports first",
                0, reported.indexOf(fan.get(1)));

        assertEq(helper, "with nothing blocking, all four are met", 4, throughTheFan(body).size());

        // ---- (a) the blocker is the nearest: nothing behind it survives ----
        fan.get(0).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(body);

        List<CollisionQueries.Contact> contacts = throughTheFan(body);

        assertEq(helper, "the nearest volume blocks, so it is the only thing in the answer",
                1, contacts.size());
        assertEq(helper, "and it is that volume", fan.get(0), contacts.get(0).collider());
        assertTrue(helper, "reported as blocking", contacts.get(0).blocking());

        // ---- (b) ⭐ the blocker is NOT the nearest, and the tree reaches it first ----
        //
        // This is the half that catches a sink which steers the cast. The second-nearest volume is
        // the first thing the tree reports, so "stop when a blocking hit comes in" ends the walk
        // before the nearest volume is ever visited — and the answer comes back tidy, sorted, and
        // missing the thing the cast actually met first. Doc 28's own example: an arrow that stops
        // at a shield has still passed through the cape in front of it.
        fan.get(0).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.OVERLAP);
        fan.get(1).setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(body);

        List<CollisionQueries.Contact> behind = throughTheFan(body);

        assertEq(helper, "the overlap in front of the blocker is still met, and the two behind "
                        + "are not", 2, behind.size());
        assertEq(helper, "nearest first, and it is the overlap", fan.get(0),
                behind.get(0).collider());
        assertTrue(helper, "which did not stop the cast", !behind.get(0).blocking());
        assertEq(helper, "then the blocker", fan.get(1), behind.get(1).collider());
        assertTrue(helper, "which did", behind.get(1).blocking());
        helper.succeed();
    }

    /**
     * <b>The asker is left out.</b>
     *
     * <p>Not a nicety: an attack volume sweeping from a body's own hand starts inside that body's
     * own hurt volume, so without this the first thing every swing in the game hits is the swinger.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theAskerIsLeftOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Stack stack = stacked(helper);
        assertEq(helper, "without an exclusion both are met", 2, fromAbove(stack, null).size());

        List<CollisionQueries.Contact> contacts = fromAbove(stack, stack.body());

        assertTrue(helper, "excluding the body leaves nothing of it", contacts.isEmpty());

        // ...and an excluded body does not block either: it is not in the answer at all, so a cast
        // that would have stopped at it carries on. Without this, "left out" could be implemented
        // by dropping the contact and still returning true, and a swing would stop dead on itself.
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        ESGameTestHelpers.tick(stack.body());
        assertTrue(helper, "even when its volume blocks",
                fromAbove(stack, stack.body()).isEmpty());
        assertEq(helper, "while an outsider still sees it stop the cast",
                1, fromAbove(stack, null).size());
        helper.succeed();
    }

    /**
     * <b>An overlap answers entities, each once</b>, however many volumes a body carries.
     *
     * <p>Two volumes on one body, so that "distinct" is asserted against a case that would return
     * the same entity twice — which is what a caller about to deal damage per element would then do
     * twice.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlapAnswersEachBodyOnce(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig target = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        var tree = MoverPrefabs.giveBody(target, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("body");
            for (int i = 0; i < 2; i++) {
                var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Volume" + i);
                ColliderComponent collider = new ColliderComponent();
                collider.shape().kind = EsShape.Kind.SPHERE;
                collider.shape().radius = 0.5f;
                collider.offset().set(0f, 1f + i * 0.2f, 0f);
                carrier.addComponent(collider);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> onIt = new java.util.ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, onIt);
        assertEq(helper, "with two volumes on it", 2, onIt.size());
        ESGameTestHelpers.tick(target);
        ESGameTestHelpers.tick(target);

        EsShape window = EsShape.sphere(1.5f);
        var at = new net.minecraft.world.phys.Vec3(target.getX(), target.getY() + 1.1,
                target.getZ());

        List<Entity> hit = CollisionQueries.overlap(target.level(), window, at, UPRIGHT,
                CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, null);
        assertEq(helper, "the body is reported once, not per volume", 1, hit.size());
        assertEq(helper, "and it is the body", target, hit.get(0));

        List<Entity> withoutIt = CollisionQueries.overlap(target.level(), window, at, UPRIGHT,
                CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, target);
        assertTrue(helper, "and excluding it leaves nothing", withoutIt.isEmpty());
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
            helper.succeed();
            return;
        }
        Stack stack = stacked(helper);
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(stack.body());

        List<CollisionQueries.Contact> contacts = fromAbove(stack, null);

        assertEq(helper, "the ignoring volume is not met", 1, contacts.size());
        assertEq(helper, "the cast carried on to the low one", stack.low(),
                contacts.get(0).collider());

        // ⚠️ And back again, which is the half that proves the filter is REBUILT rather than only
        // read: the volume was already in the world when the table changed, and its native filter
        // is fixed at creation. Editing the table and seeing nothing happen is what this catches.
        stack.high().setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.OVERLAP);
        ESGameTestHelpers.tick(stack.body());
        assertEq(helper, "putting it back puts it back in the world", 2, fromAbove(stack, null).size());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A scaled object scales its volume</b> — the size as well as the place.
     *
     * <p>Unity scales a collider by its Transform's lossy scale and Unreal by the component's world
     * scale; this does the same through {@code ColliderComponent.worldScale}. ⚠️ The half that is
     * easy to get wrong is the <b>size</b>: a version of this took the object's position and heading
     * and handed the physics world the authored radius, so a volume on a scaled bone moved with it
     * and stayed the size it was typed at. Nothing said so — the queries all passed, the outline was
     * drawn at the number in the field, and the only symptom was a hurt box that did not match the
     * model it was on.
     *
     * <p>Measured where it can only be the size: a point a quarter of a block outside the authored
     * sphere and a quarter inside the doubled one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScaledObjectScalesItsVolume(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        // ⚠️ The place is on the OBJECT and the offset is ZERO, which is what makes this a test about
        // size. Put the height on the collider's offset instead and scaling the object moves the
        // volume as well as growing it — correctly, since an offset is a distance in the object's own
        // space — and a probe at a fixed point then cannot tell "it grew" from "it moved".
        var tree = MoverPrefabs.giveBody(body, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("body");
            var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Ball");
            carrier.transform().localPosition(0f, 1f, 0f);
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.SPHERE;
            collider.shape().radius = 0.4f;
            carrier.addComponent(collider);
            root.addChild(carrier);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        List<ColliderComponent> on = new java.util.ArrayList<>();
        tree.root().getComponentsInChildren(ColliderComponent.class, on);
        assertEq(helper, "one volume is on it", 1, on.size());
        ColliderComponent ball = on.get(0);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);

        // a quarter of a block outside a sphere of 0.4, and a quarter inside one of 0.8
        net.minecraft.world.phys.Vec3 justOutside = new net.minecraft.world.phys.Vec3(
                body.getX() + 0.6, body.getY() + 1.0, body.getZ());
        EsShape probe = EsShape.sphere(0.05f);
        assertTrue(helper, "nothing is there at the authored radius of 0.4",
                CollisionQueries.overlap(body.level(), probe, justOutside, UPRIGHT,
                        CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, null).isEmpty());

        // ⚠️ Two ticks: the volume is rebuilt at its new size on the tick after the scale changed.
        ball.owner().transform().localScale(2f, 2f, 2f);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        assertEq(helper, "the component knows what it is scaled by", 2f, ball.worldScale(), 1e-3f);
        assertTrue(helper, "and the volume now reaches out there",
                CollisionQueries.overlap(body.level(), probe, justOutside, UPRIGHT,
                        CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, null)
                        .contains(body));

        // …and back, so the scene leaves nothing behind for the next test in this batch
        ball.owner().transform().localScale(1f, 1f, 1f);
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        assertTrue(helper, "and shrinks again when the object does",
                CollisionQueries.overlap(body.level(), probe, justOutside, UPRIGHT,
                        CollisionChannels.ATTACK_ID, CollisionChannels.HURT_ID, null).isEmpty());
        helper.succeed();
    }
}
