package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A swing that hits — {@code AttackNotify} on a server, against real bodies in a real level
 * (design doc 32 §5): the window opens, the blade is swept from tick to tick, the body it passes
 * through is hit once, and the part is named.
 *
 * <h2>The fixture</h2>
 *
 * <p>Three pigs in a row along x, a block apart — their boxes are 0.9 wide, so they do not touch
 * and vanilla never pushes them. The middle one attacks: its prefab has a {@code Hand} bound to
 * the rig's {@code spine} joint carrying an {@code es:attack} sphere of {@link #HAND_RADIUS}, and
 * the montage's clip raises that joint straight up by four blocks a second. Vertical on
 * purpose: a spawned pig faces wherever it likes, and nothing here may depend on that.
 *
 * <p>The neighbours carry hurt spheres of {@link #HURT_RADIUS}. Reach is
 * {@code sqrt(1 + dy²) ≤ 1.2}, so a volume is in reach while the hand is within
 * {@code ±0.663} of its height, and the hand passes each at a time this file can name:
 *
 * <table>
 *   <tr><th>volume</th><th>height</th><th>in reach from</th><th>which the hand crosses on</th></tr>
 *   <tr><td>Belly, on the attacker itself</td><td>1.0</td><td>-0.2</td><td>before the window opens</td></tr>
 *   <tr><td>Chest, right pig</td><td>2.06</td><td>1.397</td><td>tick 6</td></tr>
 *   <tr><td>Head, right pig</td><td>3.0</td><td>2.337</td><td>tick 11</td></tr>
 *   <tr><td>High, left pig</td><td>4.0</td><td>3.337</td><td>tick 16 — after the window closed</td></tr>
 * </table>
 *
 * <p>The chest is at 2.06 and not at 2.0: the hand moves 0.2 of a block per tick, and 2.06 puts the moment it comes
 * into reach in the middle of tick six's step (1.3 → 1.5) rather than four centimetres from its edge. Which tick a hit
 * lands on is asserted on purpose (see {@link #aSwingHitsTheBodyOnceNamesThePartAndSeesThisTicksPose}), so the
 * fixture must not leave it near a boundary.
 *
 * <p>Fails when the natives are absent, like every query test — see {@link CollisionBackendGameTest}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AttackWindowGameTest {

    private AttackWindowGameTest() {}

    private static final String BATCH = "collider";
    private static final String MONTAGE_REF = "slash_m";
    private static final float HAND_RADIUS = 0.45f;
    private static final float HURT_RADIUS = 0.75f;
    /** See the class note: mid-step, so "tick six" is a claim about the order and not about rounding. */
    private static final float CHEST_HEIGHT = 2.06f;
    /** A number and a tag an author puts in a window's actions, to be found on its hits. */
    private static final GameplayTag CARRIED = GameplayTag.of("estest.carried");

    private static final GameplayTag HEAVY = GameplayTag.of("attack.heavy");

    /** The attacker: its pig, its animation component and the collider on its hand. */
    private record Attacker(
            Pig pig, AnimationBlueprintComponent animation, ColliderComponent hand, ESObject handObject) {}

    /** The whole scene; {@code left} is null in the scenes that do not need a third pig. */
    private record Scene(Attacker attacker, Pig right, Pig left, Montage montage) {

        /** Whether a body is one this scene put there — see {@link #swing}. */
        boolean owns(@Nullable Entity entity) {
            return entity == attacker.pig() || entity == right || (left != null && entity == left);
        }
    }

    /** The spine rises from 0.3 to 4.3 blocks over one second — 0.2 of a block a tick. */
    private static Clip swing() {
        Track rise = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0.3f, 0f, 0f, 4.3f, 0f
        });
        return new Clip("slash", 1f, false, new Track[] {rise}, Clip.NO_NOTIFIES, null);
    }

    /**
     * The spine stands still and then jumps two blocks in one tick, from below everything
     * the fixture can hit to above it: 0.9 until 0.2 s, 2.9 at 0.25 s, and there for the rest.
     * Two blocks a tick is what a sweep is for — see {@link #aFastBladeTunnelsPastTheBodyUnlessItIsSwept}.
     */
    private static Clip jump() {
        Track rise = new Track(
                "spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.2f, 0.25f, 1f}, new float[] {
                    0f, 0.9f, 0f, 0f, 0.9f, 0f, 0f, 2.9f, 0f, 0f, 2.9f, 0f
                });
        return new Clip("jump", 1f, false, new Track[] {rise}, Clip.NO_NOTIFIES, null);
    }

    /** {@code clip} as a montage with {@code notify} open over {@code [at, at + length]}. */
    private static Montage montage(Clip clip, AttackNotify notify, float at, float length) {
        return ESGameTestHelpers.montageOf("slash_montage", clip, NotifyEvent.state(1, at, length, 0, notify));
    }

    /** A hurt sphere named {@code name}, {@code height} blocks up its body. */
    private static ESObject hurt(String name, float height) {
        ESObject carrier = new ESObject(name);
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.SPHERE;
        collider.shape().radius = HURT_RADIUS;
        collider.offset().set(0f, height, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    /** A pig at {@code at} carrying the given hurt volumes, ticked twice so they are in the world. */
    private static Pig target(GameTestHelper helper, BlockPos at, ESObject... volumes) {
        Pig pig = pig(helper, at);
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            for (ESObject volume : volumes) {
                root.addChild(volume);
            }
            return root;
        });
        assertTrue(helper, "the target's tree built", tree != null);
        tick(pig);
        tick(pig);
        return pig;
    }

    /** One of a body's volumes, by the name of the object it is on. */
    private static ColliderComponent part(Pig pig, String name) {
        return part(ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT).root(), name);
    }

    /** The same, on a tree the caller already has. */
    private static ColliderComponent part(ESObject root, String name) {
        for (ColliderComponent collider : root.getComponentsInChildren(ColliderComponent.class, new ArrayList<>())) {
            if (collider.owner() != null && name.equals(collider.owner().name())) {
                return collider;
            }
        }
        throw new IllegalStateException("no volume on an object called " + name);
    }

    /**
     * The attacker: a graph-less animation component that poses its montage on the server, a hand
     * bound to the spine carrying the attack sphere, and a hurt sphere on its own belly.
     */
    private static Attacker attacker(GameTestHelper helper, BlockPos at, Clip clip, Montage montage) {
        return attacker(helper, at, clip, montage, 1, HAND_RADIUS);
    }

    /** The same, its hand bound to joint {@code handJoint} of the rig and its attack sphere {@code handRadius}. */
    private static Attacker attacker(
            GameTestHelper helper, BlockPos at, Clip clip, Montage montage, int handJoint, float handRadius) {
        Pig pig = pig(helper, at);
        // The rig is wired here, in the template, not on the live tree afterwards, because that is the path a real
        // prefab takes: it is instantiated by copying its template, the bone array is restored through the persisted
        // field (the copy keeps the ids, so it names the copy's own bones), and setBones is never called on the
        // component that ends up running. So binding has to happen where it really happens: when the component is
        // enabled.
        var instance = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("attacker");
            AnimationBlueprintComponent abp = new AnimationBlueprintComponent();
            root.addComponent(abp);
            ESObject hand = new ESObject("Hand");
            // off until the window borrows it, as every blade is (doc 41 §4.3)
            hand.addComponent(ColliderComponent.attackVolume(EsShape.sphere(handRadius)));
            root.addChild(hand);
            root.addChild(hurt("Belly", 1f));
            abp.setSkeletonRef("rig"); // the test library answers every skeleton reference
            ESObject[] bones = new ESObject[3];
            bones[handJoint] = hand; // joint 1 is the spine, 2 the arm on it
            abp.setBones(bones);
            return root;
        });
        assertTrue(helper, "the attacker's tree built", instance != null);
        // Everything from the instance. What the builder returned is a template: it is deep-copied with fresh ids, and
        // the objects it made are never ticked, posed or in the collision world. Held on to by mistake, every sign of
        // life reads false while the body next to it swings perfectly well.
        ColliderComponent blade = part(instance.root(), "Hand");
        var animation = instance.root().getComponent(AnimationBlueprintComponent.class);
        PrefabInstance.in(clipLibrary(
                        ref -> clip.name().equals(ref) ? clip : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null))
                .host(pig)
                .controlledBy(() -> true)
                .adopt(instance.root());
        animation.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        return new Attacker(pig, animation, blade, blade.owner());
    }

    /** The three-pig scene and the four-tenths-of-a-second window of the class note. */
    private static Scene scene(GameTestHelper helper, Consumer<AttackNotify> configure) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig right = target(helper, new BlockPos(5, 2, 4), hurt("Chest", CHEST_HEIGHT), hurt("Head", 3f));
        Pig left = target(helper, new BlockPos(3, 2, 4), hurt("High", 4f));
        AttackNotify notify = new AttackNotify("Slash");
        configure.accept(notify);
        Clip clip = swing();
        Montage montage = montage(clip, notify, 0.2f, 0.4f);
        return new Scene(attacker(helper, new BlockPos(4, 2, 4), clip, montage), right, left, montage);
    }

    /** The attacker and one target carrying only a chest — for the jump, which must pass it. */
    private static Scene jumpScene(GameTestHelper helper, Consumer<AttackNotify> configure) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig right = target(helper, new BlockPos(5, 2, 4), hurt("Chest", CHEST_HEIGHT));
        AttackNotify notify = new AttackNotify("Slash");
        configure.accept(notify);
        Clip clip = jump();
        Montage montage = montage(clip, notify, 0.1f, 0.3f);
        return new Scene(attacker(helper, new BlockPos(4, 2, 4), clip, montage), right, null, montage);
    }

    /** What one swing produced: the hits on the attacker's behalf, and the tick each arrived on. */
    private static final class Swing {
        final List<Hit> hits = new ArrayList<>();
        final List<Integer> onTick = new ArrayList<>();
        final StringBuilder trace = new StringBuilder();
        int ticks;
    }

    /**
     * Plays the montage and ticks the attacker {@code ticks} times, collecting the hits this scene's swing landed on
     * this scene's bodies.
     *
     * <p>Subscribed on the attacker's own body, so the swing in the structure next door — the tests of a batch share
     * one level and run inside one server tick — cannot arrive here. The target filter is still needed: the
     * neighbours' bodies are in the same collision world a few blocks away, carrying {@code es:hurt} volumes of their
     * own, so a blade of ours can meet one of theirs. Measured, not guessed: the shape-on-a-bone test once reported a
     * hit on {@code HurtBox} ({@code ColliderGameTest}'s pig's), a name this file never uses.
     */
    private static Swing swing(GameTestHelper helper, Scene scene, int ticks) {
        Attacker attacker = scene.attacker();
        Montage montage = scene.montage();
        Swing swing = new Swing();
        var listener = Body.of(attacker.pig()).onHit(hit -> {
            if (scene.owns(hit.target())) {
                swing.hits.add(hit);
                swing.onTick.add(swing.ticks);
            }
        });
        try {
            int id = attacker.animation().montages().play(montage, MONTAGE_REF, 1f, 0f, true);
            assertTrue(helper, "the montage started", id > 0);
            for (int i = 0; i < ticks; i++) {
                swing.ticks++;
                tick(attacker.pig());
                // Kept for the failure message: "no hit" says nothing about whether the pose ran, whether the joint
                // is bound, or where the blade was. tick:joints:handY, and a ! for a blade out of the world.
                var transform = attacker.handObject().transform();
                swing.trace
                        .append(swing.ticks)
                        .append(':')
                        .append(attacker.animation().serverPoseJointCount())
                        .append(':')
                        .append(String.format("%.2f", transform.worldPosition().y))
                        .append(attacker.hand().isInWorld() ? " " : "! ");
            }
        } finally {
            listener.close();
        }
        return swing;
    }

    /** What was hit and when, for a failure message that says what actually happened. */
    private static String parts(Swing swing) {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < swing.hits.size(); i++) {
            names.append(i == 0 ? "" : ", ")
                    .append(swing.hits.get(i).targetPartName())
                    .append('@')
                    .append(swing.onTick.get(i));
        }
        return (names.isEmpty() ? "nothing" : names.toString()) + "  [tick:joints:handY " + swing.trace + "]";
    }

    /**
     * The swing hits the body once, names the part, and sees this tick's pose.
     *
     * <p>Twenty ticks of a one-second montage whose window is open from 0.2 s to 0.6 s: the hand passes the right
     * pig's chest and then its head, and the left pig's volume only after the window has closed. One hit, on the chest
     * — the part met first — and nothing on the attacker's own belly, which the hand is inside the whole time.
     *
     * <p>Tick six, not seven. The chest comes into reach at hand height 1.397, and the sweep of tick six runs from the
     * pose of tick five (1.3) to the pose of tick six (1.5). A server that delivered its notifies before evaluating the
     * tick's pose would sweep 1.1 to 1.3 on tick six and find the chest only on tick seven — a blade one tick behind
     * the animation on every swing, which was this component's order until doc 32. {@code advanceMontagesAlone} poses
     * between advancing and dispatching, as Unreal's {@code TickComponent} refreshes bones before it dispatches queued
     * anim events.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSwingHitsTheBodyOnceNamesThePartAndSeesThisTicksPose(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        // What the author put in the window's actions, so that the one link between "typed in the
        // Details pane" and "the hit carries it" is asserted on a real swing — a window that dropped
        // it would land hits that did nothing, and nothing else here would notice
        Scene scene = scene(
                helper, notify -> notify.actions().hitParameter(CARRIED, 3f).attackTag(HEAVY));
        assertTrue(
                helper,
                "before the swing the blade's joint has no pose, so it is out of the world",
                !scene.attacker().hand().isInWorld());

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "one hit for the whole swing: " + parts(swing), 1, swing.hits.size());
        Hit hit = swing.hits.get(0);
        assertEq(helper, "on the right pig", scene.right(), hit.target());
        assertEq(helper, "on its chest, the part the blade met first", "Chest", hit.targetPartName());
        assertEq(helper, "which is that collider", part(scene.right(), "Chest"), hit.targetPart());
        assertEq(helper, "swung by the collider on the hand", scene.attacker().hand(), hit.source());
        assertEq(helper, "not by a shape on a bone", "", hit.sourceBone());
        // Unreal's BoneName, both ways: the hand's object is bound to a joint, the chest's is not
        assertEq(
                helper,
                "the hand rides the joint its object is bound to",
                "Hand",
                hit.source().bone());
        assertEq(helper, "the chest rides none", "", hit.result().bone());
        assertEq(
                helper,
                "and a hit on the hand would say so",
                "Hand",
                Hit.on(scene.attacker().pig(), scene.attacker().hand(), hit.point(), hit.normal(), false, hit.attack())
                        .result()
                        .bone());
        assertEq(helper, "named after the window", "Slash", hit.window());
        assertEq(
                helper,
                "carrying the window's hit parameters",
                3f,
                hit.actions().getHitParameter(CARRIED, -1f),
                1e-6f);
        assertTrue(helper, "and its attack tags", hit.actions().attackTags.hasTag(HEAVY));
        assertTrue(helper, "decided on the server, so damage may be dealt from it", hit.authority());
        assertTrue(helper, "the first hit on that body", hit.firstHitOnTarget());
        assertTrue(helper, "and nothing blocked it", !hit.blocked());
        assertTrue(
                helper,
                "somewhere along the tick's sweep: " + hit.fraction(),
                hit.fraction() >= 0f && hit.fraction() <= 1f);
        var chest = part(scene.right(), "Chest").worldPositionAbsolute();
        assertTrue(
                helper,
                "the point is on the chest, not on the attacker: " + hit.point() + " vs " + chest,
                hit.point().distanceTo(chest) < HURT_RADIUS + 0.05);
        assertEq(
                helper,
                "on tick six — the tick whose own pose brought the blade into reach: " + parts(swing),
                6,
                swing.onTick.get(0));
        assertTrue(
                helper,
                "the attacker's tree came with it",
                hit.attackerTree() != null
                        && hit.attackerTree().host() == scene.attacker().pig());
        assertTrue(
                helper,
                "and the target's",
                hit.targetTree() != null && hit.targetTree().host() == scene.right());
        helper.succeed();
    }

    /**
     * A blade that crosses a body between two ticks still hits it — the reason the sweep exists (doc 32 §3.2). The
     * hand stands at 0.9, below everything this scene can reach, and jumps to 2.9, above it, in the single tick at
     * 0.25 s: it is never at a height from which the chest is in reach, but the segment between the two crosses it.
     *
     * <p>Its other half — the same jump with Sweep off, which must hit nothing — is the test below and not a second
     * swing here: two scenes in one test put two attackers at the same spot in one structure, and the second one's
     * blade hits the first one's belly — a different entity, so no exclusion applies, and the hit is real.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFastBladeIsSweptThroughTheBodyItCrosses(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = jumpScene(helper, notify -> {});

        Swing swing = swing(helper, scene, 10);

        assertEq(helper, "the jump crossed the chest: " + parts(swing), 1, swing.hits.size());
        assertEq(helper, "which is what was hit", "Chest", swing.hits.getFirst().targetPartName());
        assertEq(helper, "on the tick the hand jumped: " + parts(swing), 5, swing.onTick.getFirst());
        helper.succeed();
    }

    /** And with Sweep off it tunnels straight past — see the test above. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFastBladeWithSweepOffTunnelsStraightPast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = jumpScene(helper, notify -> notify.rules().sweep = false);

        Swing swing = swing(helper, scene, 10);

        assertTrue(
                helper,
                "the blade was never at a height that reaches it, and an overlap only " + "ever asks where it stands: "
                        + parts(swing),
                swing.hits.isEmpty());
        helper.succeed();
    }

    /**
     * A re-hit interval hits the same body again as the blade travels on through it, which
     * once per window (the default, asserted above) never does.
     *
     * <p>How many depends on the backend's answer for a cast that starts inside a volume,
     * which this file deliberately does not pin: what is asserted is that there is more than one,
     * that they are all on the body the blade is in, that they are a tick or more apart, and that
     * only the first calls itself the first.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReHitIntervalHitsTheSameBodyAgainAsTheBladeTravelsThroughIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> notify.rules().reHitSeconds = 0.05f);

        Swing swing = swing(helper, scene, 20);

        assertTrue(helper, "more than the one hit a window gives by default: " + parts(swing), swing.hits.size() >= 2);
        for (Hit hit : swing.hits) {
            assertEq(helper, "all on the right pig: " + parts(swing), scene.right(), hit.target());
        }
        assertEq(
                helper,
                "the chest first, which is where the blade entered",
                "Chest",
                swing.hits.get(0).targetPartName());
        assertTrue(
                helper,
                "only the first says it is the first: " + parts(swing),
                swing.hits.get(0).firstHitOnTarget() && !swing.hits.get(1).firstHitOnTarget());
        for (int i = 1; i < swing.onTick.size(); i++) {
            assertTrue(
                    helper,
                    "a tick or more apart, never twice in one: " + parts(swing),
                    swing.onTick.get(i) > swing.onTick.get(i - 1));
        }
        assertEq(helper, "the first is still tick six: " + parts(swing), 6, swing.onTick.getFirst());
        assertTrue(
                helper,
                "and nothing after the window closed on tick twelve: " + parts(swing),
                swing.onTick.getLast() <= 12);
        helper.succeed();
    }

    /**
     * The swinger is left out — its belly is around the hand the whole time — unless the
     * window says Hit Self, and then the belly is hit the moment the window opens: a target
     * the volume is already inside is an overlap at fraction zero, not a sweep that has to travel
     * to it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSwingerIsLeftOutUnlessHitSelfAndThenIsHitTheMomentTheWindowOpens(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> notify.rules().hitSelf = true);

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "the belly and then the chest: " + parts(swing), 2, swing.hits.size());
        Hit self = swing.hits.getFirst();
        assertEq(helper, "the belly first", "Belly", self.targetPartName());
        assertEq(helper, "on the attacker itself", scene.attacker().pig(), self.target());
        assertEq(
                helper,
                "on tick four, the tick the window opened — already inside, nowhere to travel",
                4,
                swing.onTick.getFirst());
        assertEq(helper, "at fraction zero", 0f, self.fraction(), 1e-6f);
        assertEq(helper, "then the chest", "Chest", swing.hits.get(1).targetPartName());
        assertEq(helper, "on tick six", 6, swing.onTick.get(1));
        helper.succeed();
    }

    /** And by default it never does, however often the window is allowed to hit again. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void byDefaultTheSwingerNeverHitsItself(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> notify.rules().reHitSeconds = 0.05f);

        Swing swing = swing(helper, scene, 20);

        assertTrue(helper, "something was hit, so this is not vacuous", !swing.hits.isEmpty());
        for (Hit hit : swing.hits) {
            assertTrue(
                    helper,
                    "and never the attacker: " + parts(swing),
                    hit.target() != scene.attacker().pig());
        }
        helper.succeed();
    }

    /** Max Hits ends the window: the belly is hit at once, and with a cap of one the chest never is. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void maxHitsEndsTheWindowAfterThatMany(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {
            notify.rules().hitSelf = true;
            notify.rules().maxHits = 1;
        });

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "one hit and no more: " + parts(swing), 1, swing.hits.size());
        assertEq(
                helper,
                "the belly, which came first",
                "Belly",
                swing.hits.getFirst().targetPartName());
        helper.succeed();
    }

    /** A part that answers the attack channel with {@code BLOCK} is hit, and the hit says it blocked. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockingPartIsAHitThatSaysItBlocked(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {});
        part(scene.right(), "Chest").setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        tick(scene.right());

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "one hit: " + parts(swing), 1, swing.hits.size());
        assertEq(helper, "the chest", "Chest", swing.hits.getFirst().targetPartName());
        assertTrue(
                helper,
                "which blocked — the shield a script answers with a parry",
                swing.hits.getFirst().blocked());
        helper.succeed();
    }

    /**
     * A window swings only the volumes under the object it names — the answer to the user's "全身上下
     * 所有的 collider 都可以了？至少也要可以指定哪个 bone 下的 collider 吧".
     *
     * <p>Both halves are needed and the second is the one that bites: naming the hand changes nothing (the blade is
     * the only attack volume this body has), so a build that ignored the field would pass that on its own. Naming an
     * object that carries no attack volume must hit nothing, because the search starts there rather than at the
     * prefab's root.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWindowSwingsOnlyTheVolumesUnderTheObjectItNames(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scoped = scene(helper, notify -> notify.setSourceUnder("Hand"));

        Swing hit = swing(helper, scoped, 20);

        assertEq(
                helper,
                "the blade is under the hand, so the swing lands as it always did: " + parts(hit),
                1,
                hit.hits.size());
        assertEq(helper, "on the chest", "Chest", hit.hits.getFirst().targetPartName());
        assertEq(helper, "on tick six", 6, hit.onTick.getFirst());

        // The Belly object is real and carries a volume — a hurt box, on the hurt channel, which is
        // not what this window swings. Naming it must find nothing rather than fall back to the root.
        Scene elsewhere = scene(helper, notify -> {
            notify.setSourceUnder("Belly");
            notify.rules().hitSelf = true;
        });

        Swing nothing = swing(helper, elsewhere, 20);

        assertTrue(
                helper, "nothing under the belly swings, so nothing is hit: " + parts(nothing), nothing.hits.isEmpty());
        helper.succeed();
    }

    /**
     * An open window is findable, with its volume where the blade is, and is gone when it closes.
     *
     * <p>This is what F3+B draws ({@code ColliderOutlines.drawOpenWindows} through {@link OpenAttackWindows}), and the
     * only way to see the volume of a window in Shape mode at all: that shape is on no collider and exists only as long
     * as the window does. A registry that leaked would draw a sword swinging in mid-air forever; one that never
     * registered would look exactly like the feature not existing.
     *
     * <p>The volume is checked against the blade's own height, not merely "somewhere near the pig": the drawing's whole
     * job is to say where, so a volume reported at the body's origin — the bug doc 32 §7.3 found — has to fail here.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOpenWindowIsListedWithItsVolumeAndGoesWhenItCloses(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {});
        Attacker attacker = scene.attacker();
        int id = attacker.animation().montages().play(scene.montage(), MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);

        // the window is open from 0.2 s to 0.6 s: four ticks in, it is somebody's to draw
        AttackWindow open = null;
        for (int i = 0; i < 8 && open == null; i++) {
            tick(attacker.pig());
            open = mine(attacker);
        }
        assertTrue(helper, "an open window is listed while the notify is inside it", open != null);

        List<float[]> volumes = new ArrayList<>();
        open.eachVolume(
                (shape, x, y, z, rotation) -> volumes.add(new float[] {(float) x, (float) y, (float) z, shape.radius}));
        assertEq(helper, "one volume: the blade", 1, volumes.size());
        // The collider's absolute position, not the hand object's transform: a sample is in level space, the space a
        // drawing subtracts the camera from. Compared against the object's own (model space, ~1.1), the whole floor's
        // worth of Y showed up as an error.
        Vec3 blade = attacker.hand().worldPositionAbsolute();
        assertEq(
                helper,
                "reported where the blade is, not at the body's origin",
                (float) blade.y,
                volumes.getFirst()[1],
                0.2f);
        assertEq(helper, "and there horizontally too", (float) blade.x, volumes.getFirst()[0], 0.2f);
        assertEq(helper, "and at the size it is swept at", HAND_RADIUS, volumes.getFirst()[3], 1e-3f);

        // past 0.6 s, so the notify has ended
        for (int i = 0; i < 12; i++) {
            tick(attacker.pig());
        }
        assertTrue(helper, "a closed window is not left in the list", mine(attacker) == null);
        helper.succeed();
    }

    /** This attacker's open window, if it has one — the list is global and a batch shares a level. */
    @Nullable
    private static AttackWindow mine(Attacker attacker) {
        for (AttackWindow window : OpenAttackWindows.view()) {
            if (window.info().attacker() == attacker.pig()) {
                return window;
            }
        }
        return null;
    }

    /**
     * The window's own shape on a bone hits the same as a collider there: the same
     * sphere on the same joint, authored on the montage instead of on the prefab.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeOnABoneHitsTheSameAsAColliderThere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {
            notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
            notify.shape().shape.kind = EsShape.Kind.SPHERE;
            notify.shape().shape.radius = HAND_RADIUS;
            notify.shape().bone = BoneName.of("spine");
        });
        // And the collider on the hand is taken off the attack channel, so a hit can only have
        // come from the window's own shape
        scene.attacker().hand().setObjectType(CollisionChannels.TRIGGER_ID);
        // one tick first, so the prefab's own volumes are registered and only the window's can change
        // the count below
        tick(scene.attacker().pig());
        CollisionWorld world = CollisionWorld.existing(helper.getLevel());
        int volumesBefore = world == null ? -1 : world.volumeCount();

        Swing swing = swing(helper, scene, 20);

        // Counted, not asked of the volume: returning the window's borrow already switches it off
        // and out of isInWorld(), so a window that never discarded it would pass every other reading
        // here — while the level kept one more dead volume for every swing ever made
        assertEq(
                helper,
                "the window's own volume went with it: nothing was left in the collision world",
                volumesBefore,
                world == null ? -1 : world.volumeCount());
        assertEq(helper, "one hit: " + parts(swing), 1, swing.hits.size());
        Hit hit = swing.hits.getFirst();
        assertEq(helper, "the chest", "Chest", hit.targetPartName());
        assertEq(helper, "on tick six, exactly as the collider did: " + parts(swing), 6, swing.onTick.getFirst());
        assertTrue(
                helper,
                "from a volume of the window's own, not the hand's",
                hit.source() != null && hit.source() != scene.attacker().hand());
        assertEq(
                helper,
                "on the attack volume preset",
                CollisionProfiles.ATTACK_VOLUME,
                hit.source().profile());
        assertEq(helper, "from the shape on the spine", "spine", hit.sourceBone());
        assertTrue(
                helper,
                "and that volume left the world when the window closed",
                !hit.source().isInWorld());
        helper.succeed();
    }

    /** A trigger volume named {@code name}, {@code height} blocks up its body. */
    private static ESObject trigger(String name, float height) {
        ESObject carrier = new ESObject(name);
        ColliderComponent collider = ColliderComponent.trigger(EsShape.sphere(HURT_RADIUS));
        collider.offset().set(0f, height, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    /**
     * A Shape is a volume in the world while its window is open (doc 41 §7.2): a trigger on
     * the target hears the window's own shape arrive, exactly as it would a lit blade of the prefab's,
     * and hears it leave when the window ends — which is what lets a shield or a parry zone see a swing
     * authored on the montage at all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeIsAVolumeInTheWorldWhileItsWindowIsOpen(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig right = target(helper, new BlockPos(5, 2, 4), trigger("Ward", CHEST_HEIGHT));
        AttackNotify notify = new AttackNotify("Slash");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.shape().shape.kind = EsShape.Kind.SPHERE;
        notify.shape().shape.radius = HAND_RADIUS;
        notify.shape().bone = BoneName.of("spine");
        Clip clip = swing();
        Montage montage = montage(clip, notify, 0.2f, 0.4f);
        Scene scene = new Scene(attacker(helper, new BlockPos(4, 2, 4), clip, montage), right, null, montage);
        scene.attacker().hand().setObjectType(CollisionChannels.TRIGGER_ID);

        ColliderComponent ward = part(right, "Ward");
        List<String> heard = new ArrayList<>();
        var began = ward.onBeginOverlap(overlap -> {
            if (overlap.other() == scene.attacker().pig()) {
                heard.add("begin "
                        + (overlap.otherVolume() == null
                                ? "body"
                                : overlap.otherVolume().profile()));
            }
        });
        var ended = ward.onEndOverlap(overlap -> {
            if (overlap.other() == scene.attacker().pig()) {
                heard.add("end "
                        + (overlap.otherVolume() == null
                                ? "body"
                                : overlap.otherVolume().profile()));
            }
        });
        try {
            swing(helper, scene, 20);
        } finally {
            began.close();
            ended.close();
        }

        assertEq(
                helper,
                "the window's shape arrived, lit, and left with the window: " + heard,
                List.of("begin " + CollisionProfiles.ATTACK_VOLUME, "end " + CollisionProfiles.ATTACK_VOLUME),
                heard);
        helper.succeed();
    }

    // ---- a wall between (doc 41 §7.3): the blade may be long, the attacker still has to see ----

    /**
     * The attacker and one target two blocks apart, with a wall between them if {@code wall}, and a
     * window whose shape on the spine is long enough to reach the target's chest through it.
     */
    private static Scene throughAWall(GameTestHelper helper, boolean wall, Consumer<AttackNotify> configure) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        if (wall) {
            for (int y = 2; y <= 6; y++) {
                for (int z = 3; z <= 5; z++) {
                    helper.setBlock(new BlockPos(4, y, z), Blocks.STONE);
                }
            }
        }
        Pig right = target(helper, new BlockPos(5, 2, 4), hurt("Chest", CHEST_HEIGHT));
        AttackNotify notify = new AttackNotify("Slash");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.shape().shape.kind = EsShape.Kind.SPHERE;
        // two blocks to the chest's centre and its radius of 0.75: a reach of 2.25 at the same height
        notify.shape().shape.radius = LONG_REACH;
        notify.shape().bone = BoneName.of("spine");
        configure.accept(notify);
        Clip clip = swing();
        Montage montage = montage(clip, notify, 0.2f, 0.4f);
        Scene scene = new Scene(attacker(helper, new BlockPos(3, 2, 4), clip, montage), right, null, montage);
        scene.attacker().hand().setObjectType(CollisionChannels.TRIGGER_ID);
        return scene;
    }

    /** A blade that reaches two blocks. */
    private static final float LONG_REACH = 1.5f;

    /**
     * A blade does not cut through a wall — the C3 gate's "刀不能隔墙打人". The shape is long
     * enough to reach the chest behind the wall, and its centre never crosses the wall, so nothing in
     * the sweep itself stops it; what does is that the attacker cannot see the point it struck.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeDoesNotCutThroughAWall(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = throughAWall(helper, true, notify -> {});

        Swing swing = swing(helper, scene, 20);

        assertTrue(helper, "nothing behind the wall was hit: " + parts(swing), swing.hits.isEmpty());
        helper.succeed();
    }

    /**
     * And the pair that makes the one above mean something: the same blade in the open hits the
     * chest, so the reach is real and it is the wall that stopped it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSameBladeInTheOpenReachesTheChest(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = throughAWall(helper, false, notify -> {});

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "one hit, on the chest: " + parts(swing), 1, swing.hits.size());
        assertEq(helper, "the chest", "Chest", swing.hits.getFirst().targetPartName());
        helper.succeed();
    }

    /**
     * And with {@link com.lowdragmc.entitystudio.runtime.combat.AttackRules#lineOfSight} off the wall
     * is the author's business — a ghost's claw, a sweep through a hedge.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void withLineOfSightOffTheBladeGoesThroughTheWall(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = throughAWall(helper, true, notify -> notify.rules().lineOfSight = false);

        Swing swing = swing(helper, scene, 20);

        assertEq(helper, "the chest behind the wall: " + parts(swing), 1, swing.hits.size());
        helper.succeed();
    }

    /**
     * Nor through a wall of colliders that hides from sight (doc 83 §10). The wall lets blades through, so the sight is
     * all that can stop this one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeDoesNotCutThroughAWallOfColliders(GameTestHelper helper) {
        swingThroughColliders(helper, ChannelResponse.BLOCK, 0);
    }

    /** And the same wall letting sight through as well is no wall: the chest is cut. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWallOfCollidersThatLetsSightThroughIsNoWall(GameTestHelper helper) {
        swingThroughColliders(helper, ChannelResponse.IGNORE, 1);
    }

    private static void swingThroughColliders(GameTestHelper helper, ChannelResponse sight, int hits) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ColliderComponent wall = SightThroughCollidersGameTest.wall(helper, new Vec3(4.5, 2.0, 4.5));
        wall.setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.IGNORE);
        wall.setResponse(CollisionChannels.VISIBILITY_ID, sight);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the wall is in the world", wall.isInWorld()))
                .thenExecute(() -> {
                    try {
                        Swing swing = swing(helper, throughAWall(helper, false, notify -> {}), 20);
                        assertEq(helper, "hits past the wall: " + parts(swing), hits, swing.hits.size());
                    } finally {
                        wall.host().discard();
                    }
                })
                .thenSucceed();
    }

    /** A shape on a bone the pose does not have hits nothing — it does not quietly become the body. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeOnAnUnknownBoneHitsNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {
            notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
            notify.shape().shape.kind = EsShape.Kind.SPHERE;
            notify.shape().shape.radius = 3f; // from the body, this would reach everything there is
            notify.shape().bone = BoneName.of("tail");
            notify.rules().hitSelf = true;
        });

        Swing swing = swing(helper, scene, 20);

        assertTrue(helper, "nothing: " + parts(swing), swing.hits.isEmpty());
        helper.succeed();
    }

    /**
     * A shape on no bone hangs on the body itself, which no pose moves: its window does not hold a body set never to
     * pose posing (doc 93 §7) — that would pay for a pose nothing reads. It swings all the same, from where the body is.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeOnNoBoneDoesNotHoldTheBodyPosing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {
            notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
            notify.shape().shape.kind = EsShape.Kind.SPHERE;
            notify.shape().shape.radius = 1.2f; // the right pig's chest, a block off at the same height
            notify.shape().bone = BoneName.EMPTY;
            notify.shape().offset.set(0f, CHEST_HEIGHT, 0f);
        });
        AnimationBlueprintComponent animation = scene.attacker().animation();
        animation.setServerPoseEvaluation(ServerPoseEvaluation.NEVER);

        Swing swing = swing(helper, scene, 6); // the window opens at 0.2 s, tick four

        assertTrue(helper, "the window swung, from the body: " + parts(swing), !swing.hits.isEmpty());
        assertEq(
                helper,
                "⭐ and held nothing posing while open",
                ServerPoseEvaluation.NEVER,
                animation.effectiveServerPoseEvaluation());
        assertEq(helper, "so nothing was posed: " + swing.trace, -1, animation.serverPoseJointCount());
        helper.succeed();
    }

    /**
     * A body set never to pose on the server still swings: the window holds it posing for as long as it is open (doc 93
     * §1), so the blade is where the animation puts it — the chest on tick six, as with the switch on — and the hold
     * goes with the window. Before, the window swung nothing here, and a player's body (whose switch is off) dealt no
     * damage with anything on a hand.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWindowHoldsABodySetNeverToPosePosingWhileItIsOpen(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper, notify -> {});
        AnimationBlueprintComponent animation = scene.attacker().animation();
        animation.setServerPoseEvaluation(ServerPoseEvaluation.NEVER);

        Swing swing = swing(helper, scene, 8);

        assertEq(helper, "⭐ the chest, on tick six as with the switch on: " + parts(swing), 1, swing.hits.size());
        assertEq(helper, "on the chest", "Chest", swing.hits.getFirst().targetPartName());
        assertEq(helper, "on tick six: " + parts(swing), 6, (int) swing.onTick.getFirst());
        assertEq(
                helper,
                "held by the window while it is open",
                ServerPoseEvaluation.WHILE_MONTAGE_PLAYING,
                animation.effectiveServerPoseEvaluation());
        assertEq(
                helper,
                "and the author's setting is untouched",
                ServerPoseEvaluation.NEVER,
                animation.getServerPoseEvaluation());

        for (int i = 0; i < 6; i++) {
            tick(scene.attacker().pig()); // the window closes at 0.6 s, tick 12; the montage plays on to 1 s
        }
        assertEq(
                helper,
                "⭐ the hold went with the window",
                ServerPoseEvaluation.NEVER,
                animation.effectiveServerPoseEvaluation());
        assertTrue(helper, "the montage still playing", animation.montages().isPlaying(scene.montage()));
        assertEq(helper, "⭐ so the server stopped posing", -1, animation.serverPoseJointCount());
        assertTrue(
                helper,
                "its joint still bound, unposed — what keeps a volume on it out of the world",
                scene.attacker().handObject().transform().isBoundToJoint());
        helper.succeed();
    }

    /**
     * The hold poses the body the moment it is asked, not on the next tick: a window opening with the blade already
     * in the chest hits it on the tick it opens, as with the switch on. Tick six reaches 0.3 s, where the hand is at 1.5
     * and the chest in reach; a hold that waited for the next tick's pose would find no blade on tick six and hit on
     * seven.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHeldPoseIsThereOnTheTickTheWindowOpens(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig right = target(helper, new BlockPos(5, 2, 4), hurt("Chest", CHEST_HEIGHT));
        AttackNotify notify = new AttackNotify("Slash");
        Clip clip = swing();
        // 0.28, not 0.3: tick six's step crosses it whichever way the summed ticks round
        Montage montage = montage(clip, notify, 0.28f, 0.2f);
        Scene scene = new Scene(attacker(helper, new BlockPos(4, 2, 4), clip, montage), right, null, montage);
        scene.attacker().animation().setServerPoseEvaluation(ServerPoseEvaluation.NEVER);

        Swing swing = swing(helper, scene, 10);

        assertEq(helper, "one hit: " + parts(swing), 1, swing.hits.size());
        assertEq(helper, "⭐ on the tick the window opened: " + parts(swing), 6, (int) swing.onTick.getFirst());
        helper.succeed();
    }

    /**
     * A source of Java's own swings as a volume does (doc 41 §14): a bolt's head, a sphere a mod
     * moves itself, carried down through a pig in one tick and swept between the two places it reported.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSourceOfJavasOwnSwingsAsAVolumeDoes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig shooter = pig(helper, new BlockPos(1, 2, 1));
        Pig target = pig(helper, new BlockPos(4, 2, 4));
        double[] height = {target.getY() + 4.0};
        EsShape head = EsShape.sphere(0.2f);
        AttackWindow.Source bolt = new AttackWindow.Source() {
            @Override
            public boolean sample(AttackWindow.Sample dest) {
                dest.x = target.getX();
                dest.y = height[0];
                dest.z = target.getZ();
                dest.rotation.identity();
                head.scaled(1f, dest.shape);
                return true;
            }

            @Override
            public ColliderComponent collider() {
                return null;
            }

            @Override
            public String bone() {
                return "";
            }
        };
        List<Hit> hits = new ArrayList<>();

        AttackWindow window =
                Attacks.by(shooter).named("Bolt").source(bolt).sink(hits::add).open();
        assertTrue(helper, "a window opened on it", window != null);
        try {
            assertTrue(helper, "four blocks up it touches nothing: " + hits, hits.isEmpty());
            height[0] = target.getY() - 0.5;
            window.tick(0.05f);
        } finally {
            window.close();
        }

        assertEq(helper, "one hit for the one pass: " + hits, 1, hits.size());
        assertEq(helper, "on the pig", target, hits.getFirst().target());
        assertTrue(
                helper,
                "with no volume of a prefab's as its source",
                hits.getFirst().source() == null);
        assertEq(helper, "named as the attack was", "Bolt", hits.getFirst().window());
        helper.succeed();
    }

    // ---- a swing round the shoulder (AttackRules.followPose)

    private static final float SHOULDER_HEIGHT = 1.2f;
    private static final float ARM_LENGTH = 1.5f;
    private static final float SWING_DEGREES = 150f;

    /**
     * The spine — a shoulder — standing still until 0.2 s and turned {@value #SWING_DEGREES}° about +Y by 0.25 s, one
     * tick; the arm {@value #ARM_LENGTH} out along it, carrying the blade.
     */
    private static Clip roundTheShoulder() {
        Quaternionf turned = new Quaternionf().rotationY((float) Math.toRadians(SWING_DEGREES));
        Track turn = new Track(
                "spine", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 0.2f, 0.25f, 1f}, new float[] {
                    0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, turned.x, turned.y, turned.z, turned.w, turned.x, turned.y,
                    turned.z, turned.w
                });
        Track up = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, SHOULDER_HEIGHT, 0f, 0f, SHOULDER_HEIGHT, 0f
        });
        Track out = new Track("arm", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, ARM_LENGTH, 0f, 0f, ARM_LENGTH
        });
        return new Clip("round", 1f, false, new Track[] {turn, up, out}, Clip.NO_NOTIFIES, null);
    }

    /**
     * The swing round the shoulder against a body standing on its arc half way round — {@code follow} the window's
     * {@link com.lowdragmc.entitystudio.runtime.combat.AttackRules#followPose}. The body is put down once the window
     * is open and the blade has been sampled where the swing starts, so that "half way round" is measured off the
     * blade itself and not off a guess at the rig's handedness.
     *
     * @return the hits on that body
     */
    private static int halfWayRound(GameTestHelper helper, boolean follow) {
        return halfWayRound(helper, follow, false);
    }

    /**
     * The same, the blade a window's own {@code shape} on the arm's bone when asked — the hand's collider then taken off
     * the attack channel, so a hit can only be the shape's — rather than the collider the hand carries.
     */
    private static int halfWayRound(GameTestHelper helper, boolean follow, boolean shape) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        AttackNotify notify = new AttackNotify("Round");
        notify.rules().followPose = follow;
        if (shape) {
            notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
            notify.shape().shape.kind = EsShape.Kind.SPHERE;
            notify.shape().shape.radius = 0.3f;
            notify.shape().bone = BoneName.of("arm");
        }
        Clip clip = roundTheShoulder();
        Montage montage = montage(clip, notify, 0.1f, 0.4f);
        Attacker attacker = attacker(helper, new BlockPos(4, 2, 4), clip, montage, 2, 0.3f);
        if (shape) {
            attacker.hand().setObjectType(CollisionChannels.TRIGGER_ID);
        }
        List<Hit> hits = new ArrayList<>();
        Pig[] target = new Pig[1];
        var listener = Body.of(attacker.pig()).onHit(hit -> {
            if (target[0] != null && hit.target() == target[0]) {
                hits.add(hit);
            }
        });
        try {
            assertTrue(
                    helper,
                    "the montage started",
                    attacker.animation().montages().play(montage, MONTAGE_REF, 1f, 0f, true) > 0);
            for (int i = 0; i < 3; i++) {
                tick(attacker.pig());
            }
            // the window is open and the blade where the swing starts — the arm's bone, which the hand is — and the
            // body goes half way round from there
            assertTrue(
                    helper,
                    "the arm is posed before the swing",
                    attacker.handObject().transform().isDrivenByPose());
            Vec3 arm = attacker.handObject().levelPosition();
            Vector3d start = new Vector3d(arm.x, arm.y, arm.z);
            double cx = attacker.pig().getX();
            double cz = attacker.pig().getZ();
            Vector3f radius = new Vector3f((float) (start.x - cx), 0f, (float) (start.z - cz));
            assertEq(helper, "the blade an arm's length from the shoulder", ARM_LENGTH, radius.length(), 1e-3f);
            Vector3f half = new Quaternionf()
                    .rotationY((float) Math.toRadians(SWING_DEGREES / 2))
                    .transform(new Vector3f(radius));
            Pig body = pig(helper, new BlockPos(1, 2, 1));
            body.moveTo(cx + half.x, attacker.pig().getY(), cz + half.z, 0f, 0f);
            var tree = MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("body");
                ESObject heart = new ESObject("Heart");
                ColliderComponent collider = new ColliderComponent();
                collider.shape().kind = EsShape.Kind.SPHERE;
                collider.shape().radius = 0.2f;
                collider.offset().set(0f, (float) (start.y - attacker.pig().getY()), 0f);
                heart.addComponent(collider);
                root.addChild(heart);
                return root;
            });
            assertTrue(helper, "the body's tree built", tree != null);
            tick(body);
            tick(body);
            target[0] = body;
            for (int i = 0; i < 6; i++) {
                tick(attacker.pig());
            }
            // the premise: the swing went round the way "half way" was measured
            Vec3 armAfter = attacker.handObject().levelPosition();
            Vector3d end = new Vector3d(armAfter.x, armAfter.y, armAfter.z);
            Vector3f full = new Quaternionf()
                    .rotationY((float) Math.toRadians(SWING_DEGREES))
                    .transform(new Vector3f(radius));
            assertEq(helper, "the blade ended the swing where 150° round puts it (x)", cx + full.x, end.x, 0.01);
            assertEq(helper, "and (z)", cz + full.z, end.z, 0.01);
        } finally {
            listener.close();
        }
        return hits.size();
    }

    /**
     * A blade swung round the shoulder meets the body half way round — 150° in one tick, the body on the arc between:
     * the sweep's pieces follow the pose ({@code followPose}, the default) and go round through it. The snow sword's
     * war art once drew its blade through a man while the straight sweep passed him by.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeSwungRoundTheShoulderMeetsTheBodyHalfWayRound(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        assertEq(helper, "the body on the arc is met once", 1, halfWayRound(helper, true));
        helper.succeed();
    }

    /**
     * And the pair that makes the one above mean something: swept straight, the same swing's chord passes 1.1
     * blocks inside the arc, and the body standing on it is passed by.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void sweptStraightTheSameSwingPassesTheBodyBy(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        assertEq(helper, "the body on the arc is not met", 0, halfWayRound(helper, false));
        helper.succeed();
    }

    /**
     * The same swing with a window's own Shape on the arm's bone — the other way a volume hangs on a pose
     * ({@code PoseBoneLocator}) — met half way round when it follows.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeSwungRoundTheShoulderMeetsTheBodyHalfWayRound(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        assertEq(helper, "the body on the arc is met once", 1, halfWayRound(helper, true, true));
        helper.succeed();
    }

    /** And passed by when it goes straight. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShapeSweptStraightPassesTheBodyBy(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        assertEq(helper, "the body on the arc is not met", 0, halfWayRound(helper, false, true));
        helper.succeed();
    }
}
