package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.asSource;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageOf;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.noBlend;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FollowPoseComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseRequestComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A body that wears its weapon (doc 93 §1, §4): the body's montage swings a blade that is a prefab of its own, mounted
 * beside the body and following its pose, on a server where the body is set never to pose.
 *
 * <p>The body's clip lifts its spine straight up, 0.3 to 4.3 blocks over a second; the blade follows the body's
 * {@code spine} and {@code arm} and carries an {@code es:attack} sphere on its {@code tip}, which stands on the arm.
 * Straight up, so nothing depends on which way a spawned pig faces. The target is a plain pig a block along x — no
 * ability system, no volumes, met by its box — which the blade is in reach of from the moment it is posed.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WornWeaponGameTest {

    private WornWeaponGameTest() {}

    private static final String MAINHAND = "mainhand";
    private static final String OFFHAND = "offhand";
    private static final String KIT = "kit";
    private static final ResourceLocation BODY_REF = id("worn_body");
    private static final ResourceLocation BLADE_REF = id("worn_blade");
    private static final ResourceLocation GUARD_REF = id("worn_guard");
    private static final ResourceLocation KIT_REF = id("worn_kit");
    private static final String RISE = "worn_rise_m";
    private static final float BLADE_RADIUS = 0.7f;
    private static final String STRIKE = "estest:worn_strike";

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    /** The body's three joints and the blade's tip on the arm, where the arm is. */
    private static Skeleton blade() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1), new Joint("tip", 2)};
        return new Skeleton(joints, new LocalPose(4));
    }

    private static Clip rise() {
        Track spine =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0.3f, 0f, 0f, 4.3f, 0f
                });
        return new Clip("worn_rise", 1f, false, new Track[] {spine}, Clip.NO_NOTIFIES, null);
    }

    /** A body with a graph-less blueprint left at its default: the server never poses it of its own accord. */
    private static ESObject body() {
        ESObject root = new ESObject("Body");
        AnimationBlueprintComponent abp = new AnimationBlueprintComponent();
        root.addComponent(abp);
        ESObject spine = new ESObject("spine");
        root.addChild(spine);
        ESObject arm = new ESObject("arm");
        spine.addChild(arm);
        abp.setBones(new ESObject[] {null, spine, arm});
        abp.setSkeletonRef("rig");
        return root;
    }

    /** The blade: a rig on the body's root following the body, the attack sphere on its tip. */
    private static ESObject bladePrefab() {
        ESObject root = new ESObject("Blade");
        root.setAttachment(ESMount.BODY, "");
        ESObject spine = new ESObject("spine");
        root.addChild(spine);
        ESObject arm = new ESObject("arm");
        spine.addChild(arm);
        ESObject tip = new ESObject("tip");
        arm.addChild(tip);
        tip.addComponent(ColliderComponent.attackVolume(EsShape.sphere(BLADE_RADIUS)));
        FollowPoseComponent follow = new FollowPoseComponent();
        root.addComponent(follow);
        follow.setBones(new ESObject[] {null, spine, arm, tip});
        follow.setSkeletonRef("blade");
        return root;
    }

    /** A guard with no rig of its own, hung on the body's spine object: worn under {@code spine}, not under arm. */
    private static ESObject guardPrefab() {
        ESObject root = new ESObject("Guard");
        root.setAttachment(ESMount.BODY, "spine");
        root.addComponent(ColliderComponent.attackVolume(EsShape.sphere(0.3f)));
        return root;
    }

    private static ESObject kitPrefab() {
        ESObject root = new ESObject("Kit");
        root.addComponent(new ServerPoseRequestComponent());
        return root;
    }

    private static ESAssets library(Montage rise, Clip clip) {
        Map<String, Supplier<ESObject>> prefabs = Map.of(
                BODY_REF.toString(), WornWeaponGameTest::body,
                BLADE_REF.toString(), WornWeaponGameTest::bladePrefab,
                GUARD_REF.toString(), WornWeaponGameTest::guardPrefab,
                KIT_REF.toString(), WornWeaponGameTest::kitPrefab);
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.PREFAB, ref -> {
                    Supplier<ESObject> build = prefabs.get(ref);
                    return build == null ? null : build.get();
                }))
                .source(AssetSource.of(
                        ESAssetKinds.SKELETON, ref -> "blade".equals(ref) ? blade() : ESGameTestHelpers.skeleton3()))
                .source(AssetSource.of(ESAssetKinds.CLIP, ref -> clip.name().equals(ref) ? clip : null))
                .source(AssetSource.of(ESAssetKinds.MONTAGE, ref -> RISE.equals(ref) ? rise : null))
                .build();
    }

    /** The attacker, wearing the body and whatever else is listed, and the plain pig a block along x. */
    private record Scene(Pig attacker, Pig target, AnimationBlueprintComponent body, Montage montage) {}

    private static Scene scene(GameTestHelper helper, AttackNotify notify, ESMount... worn) {
        CollisionChannels.bootstrap();
        buildFloor(helper);
        Clip clip = rise();
        Montage montage = montageOf(RISE, clip, NotifyEvent.state(1, 0.05f, 0.5f, 0, notify));
        ESAssets.installServer(library(montage, clip));
        Pig attacker = pig(helper, new BlockPos(2, 2, 2));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 2)));
        IESEntity.of(attacker).addESMount(new ESMount(ESMount.BODY, BODY_REF, ESMountFlags.SKIN));
        for (ESMount mount : worn) {
            IESEntity.of(attacker).addESMount(mount);
        }
        tick(attacker);
        tick(attacker);
        AnimationBlueprintComponent body =
                ESEntityRuntime.instance(attacker, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        return new Scene(attacker, target, body, montage);
    }

    private static ESMount bladeInHand() {
        return new ESMount(MAINHAND, BLADE_REF, ESMountFlags.ADDITIVE);
    }

    /** Plays the montage and ticks {@code ticks} times; the hits this scene's attacker landed on its target. */
    private static List<Hit> swing(Scene scene, int ticks) {
        List<Hit> hits = new ArrayList<>();
        var listener = Body.of(scene.attacker()).onHit(hit -> {
            if (hit.target() == scene.target()) {
                hits.add(hit);
            }
        });
        try {
            scene.body().montages().play(scene.montage(), RISE, 1f, 0f, true);
            for (int i = 0; i < ticks; i++) {
                tick(scene.attacker());
            }
        } finally {
            listener.close();
        }
        return hits;
    }

    private static ColliderComponent volumeOn(Entity host, String mount, String object) {
        ESObject found = ESEntityRuntime.instance(host, mount).root().findByName(object);
        if (found == null) {
            throw new IllegalStateException("no " + object + " on " + mount);
        }
        return found.getComponent(ColliderComponent.class);
    }

    /**
     * The whole case at once: a window on the body's montage, told to look in what the body wears, swings the blade of
     * the weapon mounted beside it — on a body set never to pose, which the window holds posing while it is open and
     * only then. Before, the window found nothing to swing (it looked in the body's prefab alone), and had it found the
     * blade, the blade was nowhere: its rig follows a body the server did not pose.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodySetNeverToPoseSwingsTheBladeItWears(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        AttackNotify notify = new AttackNotify("Slash");
        notify.setSourceScope(AttackNotify.VolumeScope.WORN);
        Scene scene = scene(helper, notify, bladeInHand());
        assertEq(
                helper,
                "the body is left at its default",
                ServerPoseEvaluation.NEVER,
                scene.body().getServerPoseEvaluation());

        List<Hit> hits = swing(scene, 4);

        assertEq(helper, "⭐ the target, once: " + hits, 1, hits.size());
        assertEq(
                helper,
                "⭐ by the sphere on the blade's tip",
                volumeOn(scene.attacker(), MAINHAND, "tip"),
                hits.getFirst().source());
        assertEq(
                helper,
                "held by the one window while it is open",
                1,
                scene.body().serverPoseHoldCount());

        for (int i = 0; i < 10; i++) {
            tick(scene.attacker()); // the window closes at 0.55 s, tick 11
        }
        assertEq(helper, "⭐ and let go when it closed", 0, scene.body().serverPoseHoldCount());
        assertEq(helper, "so the body is no longer posed", -1, scene.body().serverPoseJointCount());
        helper.succeed();
    }

    /** By default a window looks in the prefab its montage plays on, as before the setting: the blade beside it is not swung. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void byDefaultAWindowSwingsOnlyItsOwnPrefabsVolumes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        AttackNotify notify = new AttackNotify("Slash");
        assertEq(helper, "the default", AttackNotify.VolumeScope.THIS_PREFAB, notify.sourceScope());
        Scene scene = scene(helper, notify, bladeInHand());

        List<Hit> hits = swing(scene, 6);

        assertTrue(helper, "nothing: " + hits, hits.isEmpty());
        assertEq(helper, "and nothing held the body posing", 0, scene.body().serverPoseHoldCount());
        helper.succeed();
    }

    /**
     * Which of the worn volumes a name finds: in each worn prefab the object of that name (a rig following the body has
     * the body's bone names), and whatever is hung on that object of the body or below it. The guard on the spine is
     * under {@code spine} and not under {@code arm}; the blade's tip is under both; by mount, each is its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void wornVolumesAreFoundByWhereTheyHangAndByMount(GameTestHelper helper) {
        Scene scene = scene(
                helper,
                new AttackNotify("Slash"),
                bladeInHand(),
                new ESMount(OFFHAND, GUARD_REF, ESMountFlags.ADDITIVE));
        PrefabInstance bodyTree = ESEntityRuntime.instance(scene.attacker(), ESMount.BODY);
        ColliderComponent tip = volumeOn(scene.attacker(), MAINHAND, "tip");
        ColliderComponent guard =
                ESEntityRuntime.instance(scene.attacker(), OFFHAND).root().getComponent(ColliderComponent.class);
        List<String> attack = List.of(CollisionChannels.ATTACK_ID);

        assertEq(
                helper,
                "this prefab alone: the body carries none",
                List.of(),
                ColliderComponent.find(bodyTree, "", attack));
        assertEq(
                helper,
                "⭐ everything worn, in mount order",
                List.of(tip, guard),
                ColliderComponent.findWorn(bodyTree, "", attack));
        assertEq(
                helper,
                "⭐ under the arm: the blade's tip, not the guard on the spine",
                List.of(tip),
                ColliderComponent.findWorn(bodyTree, "arm", attack));
        assertEq(
                helper,
                "⭐ under the spine: both",
                List.of(tip, guard),
                ColliderComponent.findWorn(bodyTree, "spine", attack));
        assertEq(
                helper,
                "under a name nothing has: none",
                List.of(),
                ColliderComponent.findWorn(bodyTree, "tail", attack));

        assertEq(
                helper,
                "⭐ by mount: the main hand's",
                List.of(tip),
                swung(Attacks.by(bodyTree).volumesOn(MAINHAND, "", "")));
        assertEq(
                helper,
                "⭐ and the off hand's",
                List.of(guard),
                swung(Attacks.by(bodyTree).volumesOn(OFFHAND, "", "")));
        assertEq(
                helper,
                "asked of the entity rather than a prefab, the same",
                List.of(guard),
                swung(Attacks.by(scene.attacker()).volumesOn(OFFHAND, "", "")));
        assertEq(
                helper,
                "a mount not worn: none",
                List.of(),
                swung(Attacks.by(bodyTree).volumesOn("belt", "", "")));
        helper.succeed();
    }

    private static List<ColliderComponent> swung(Attacks.Attack attack) {
        List<ColliderComponent> volumes = new ArrayList<>();
        for (AttackWindow.Source source : attack.sources()) {
            volumes.add(source.collider());
        }
        return volumes;
    }

    /**
     * A prefab worn for as long as it needs the body's bones on the server: while it is on, the body is posed as its
     * montages play, whatever the body's own setting; taken off, the body goes back to that setting, untouched.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWornServerPoseRequestHoldsTheBodyPosingUntilItIsTakenOff(GameTestHelper helper) {
        Scene scene = scene(helper, new AttackNotify("Slash"), new ESMount(KIT, KIT_REF, ESMountFlags.ADDITIVE));
        AnimationBlueprintComponent body = scene.body();
        body.montages().play(scene.montage(), RISE, 1f, 0f, true);
        tick(scene.attacker());
        assertEq(helper, "⭐ worn: the body is posed", 3, body.serverPoseJointCount());
        assertEq(helper, "one request", 1, body.serverPoseHoldCount());

        IESEntity.of(scene.attacker()).removeESMount(KIT);
        tick(scene.attacker());
        tick(scene.attacker());
        assertEq(helper, "⭐ taken off: no longer", -1, body.serverPoseJointCount());
        assertEq(helper, "no request", 0, body.serverPoseHoldCount());
        assertEq(
                helper,
                "and the setting is the body's own, untouched",
                ServerPoseEvaluation.NEVER,
                body.getServerPoseEvaluation());

        IESEntity.of(scene.attacker()).addESMount(new ESMount(KIT, KIT_REF, ESMountFlags.ADDITIVE));
        tick(scene.attacker());
        tick(scene.attacker());
        assertEq(helper, "worn again: posed again", 3, body.serverPoseJointCount());
        helper.succeed();
    }

    /**
     * The case that started it: the built-in player body, every setting at its default, swings a shape on its hand and
     * deals the window's damage. Its blueprint is set never to pose on the server (nothing should pay for a pose
     * nothing reads), so before the window held it posing, a shape on {@code grip_r} was nowhere and every swing of a
     * player's body hit nothing — and every hit its client reported was refused for a hand the server never saw move.
     *
     * <p>The sphere is large on purpose: which way the pig faces, and so where the hand is, is the pig's; the target a
     * block away is within reach of the hand wherever the swing puts it. What is asserted is that the hand is
     * somewhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInPlayerBodyDealsDamageWithAShapeOnItsHand(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        buildFloor(helper);
        String montageRef = "estest:worn_player_swing";
        AttackNotify notify = new AttackNotify("Swing");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.shape().shape.kind = EsShape.Kind.SPHERE;
        notify.shape().shape.radius = 1.6f;
        notify.shape().bone = BoneName.of("grip_r");
        notify.actions().effect(STRIKE).setByCaller(DamageExecution.DAMAGE_CALLER, 7f);
        Montage swing = new Montage(
                montageRef,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        PlayerAnimLayers.SLOT_UPPER_BODY,
                        List.of(new MontageSegment(PlayerModelAssets.clipRef("swing_right"), 0f, 1f)))),
                Montage.defaultSections(),
                noBlend(),
                noBlend(),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[] {NotifyEvent.state(1, 0.05f, 0.5f, 0, notify)});
        EffectDef strike =
                EffectDef.builder(STRIKE).execution(DamageExecution.ID).build();
        ESAssets previous = ESAssets.server();
        try {
            ESAssets.installServer(ESAssets.builder()
                    .source(AssetSource.of(ESAssetKinds.MONTAGE, ref -> montageRef.equals(ref) ? swing : null))
                    .source(AssetSource.of(ESAssetKinds.EFFECT, ref -> STRIKE.equals(ref) ? strike : null))
                    .source(asSource(previous))
                    .build());
            Pig attacker = pig(helper, new BlockPos(2, 2, 2));
            Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 2)));
            IESEntity.of(attacker).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(attacker);
            ESLevelRuntime.tick(attacker);
            AnimationBlueprintComponent body = ESEntityRuntime.instance(attacker, ESMount.BODY)
                    .root()
                    .getComponent(AnimationBlueprintComponent.class);
            assertEq(
                    helper,
                    "the player body's blueprint, at its default",
                    ServerPoseEvaluation.NEVER,
                    body.getServerPoseEvaluation());
            List<Hit> hits = new ArrayList<>();
            var listener = Body.of(attacker).onHit(hit -> {
                if (hit.target() == target) {
                    hits.add(hit);
                }
            });
            float before = target.getHealth();
            try {
                body.montages().play(swing, montageRef, 1f, 0f, true);
                for (int i = 0; i < 6; i++) {
                    tick(attacker);
                }
            } finally {
                listener.close();
            }
            assertEq(helper, "⭐ the swing met the target: " + hits, 1, hits.size());
            assertEq(
                    helper,
                    "with the shape on the hand",
                    "grip_r",
                    hits.getFirst().sourceBone());
            assertEq(helper, "⭐ and dealt the window's seven", 7f, before - target.getHealth(), 1e-3f);
            assertEq(
                    helper,
                    "and the blueprint's setting is still its own",
                    ServerPoseEvaluation.NEVER,
                    body.getServerPoseEvaluation());
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }
}
