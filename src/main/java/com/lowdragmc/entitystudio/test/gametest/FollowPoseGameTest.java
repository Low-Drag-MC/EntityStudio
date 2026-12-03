package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageOf;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.noBlend;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BindPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimBlueprints;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FollowPoseComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Follow Pose (doc 76 §10.4) on a server, where a body poses only while a montage plays and its pose is set to
 * evaluate there: a weapon whose skeleton is the body's three joints and a {@code tip} on the arm.
 *
 * <p>The body's {@code slash} montage holds the spine at x = 2, turns the arm 90° about z and carries a track for
 * {@code tip} at (0, 3, 0) — a bone the body does not have. Followed, the weapon's spine and arm are the body's and its
 * tip is three blocks along the turned arm: model (-1, 0, 0). At rest the tip stands on its own transform, (0, 0, 1)
 * from the arm.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FollowPoseGameTest {

    private static final float EPS = 1e-4f;
    private static final String WEAPON = "weapon";
    private static final ResourceLocation BODY_REF = id("follow_body");
    private static final ResourceLocation WEAPON_REF = id("follow_weapon");
    private static final ResourceLocation LOOSE_REF = id("follow_loose");
    private static final ResourceLocation ON_ARM_REF = id("follow_on_arm");
    private static final String SLASH = "slash_m";
    private static final Vector3f REST_TIP = new Vector3f(0f, 0f, 1f);
    private static final Vector3f FOLLOWED_TIP = new Vector3f(-1f, 0f, 0f);

    private FollowPoseGameTest() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static Skeleton blade() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1), new Joint("tip", 2)};
        LocalPose bind = new LocalPose(4);
        bind.setTranslation(3, REST_TIP.x, REST_TIP.y, REST_TIP.z);
        return new Skeleton(joints, bind);
    }

    /** The weapon's own bone alone, hanging from the rig's object. */
    private static Skeleton tipOnly() {
        LocalPose bind = new LocalPose(1);
        bind.setTranslation(0, REST_TIP.x, REST_TIP.y, REST_TIP.z);
        return new Skeleton(new Joint[] {new Joint("tip", -1)}, bind);
    }

    private static Clip slash() {
        Quaternionf turned = new Quaternionf().rotationZ((float) Math.toRadians(90));
        Track spine =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    2f, 0f, 0f, 2f, 0f, 0f
                });
        Track arm = new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            turned.x, turned.y, turned.z, turned.w, turned.x, turned.y, turned.z, turned.w
        });
        Track tip = new Track("tip", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 3f, 0f, 0f, 3f, 0f
        });
        return new Clip("slash", 1f, false, new Track[] {spine, arm, tip}, Clip.NO_NOTIFIES, null);
    }

    private static final Clip SLASH_CLIP = slash();
    private static final Montage SLASH_MONTAGE =
            montageOf(SLASH, SLASH_CLIP, Montage.defaultSections(), noBlend(), true);

    /** The slash's arm turning from 0° to 90° over its second, a window open from 0.1 s: a pose that moves each tick. */
    private static Clip swing() {
        Quaternionf turned = new Quaternionf().rotationZ((float) Math.toRadians(90));
        Track arm = new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, turned.x, turned.y, turned.z, turned.w
        });
        Track tip = new Track("tip", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 3f, 0f, 0f, 3f, 0f
        });
        return new Clip("swing", 1f, false, new Track[] {arm, tip}, Clip.NO_NOTIFIES, null);
    }

    private static final String SWING = "swing_m";
    private static final Clip SWING_CLIP = swing();
    private static final Montage SWING_MONTAGE = montageOf(
            SWING,
            SWING_CLIP,
            Montage.defaultSections(),
            noBlend(),
            true,
            NotifyEvent.state(1, 0.1f, 0.2f, 0, new MontageNotifyWindow("Hit")));

    /** A blueprint showing nothing but the main blueprint's montages, over the reference pose. */
    private static final String FROM_MAIN_BP = "estest:follow_from_main_bp";

    private static final ResourceLocation FROM_MAIN_REF = id("follow_from_main");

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
        abp.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        return root;
    }

    /** The weapon's rig: its root on the body's root, the bones under it named as the skeleton's joints. */
    private static ESObject weapon(boolean attached) {
        ESObject root = new ESObject("Weapon");
        if (attached) {
            root.setAttachment(ESMount.BODY, "");
        }
        ESObject spine = new ESObject("spine");
        root.addChild(spine);
        ESObject arm = new ESObject("arm");
        spine.addChild(arm);
        ESObject tip = new ESObject("tip");
        tip.transform().localPosition(REST_TIP);
        arm.addChild(tip);
        FollowPoseComponent follow = new FollowPoseComponent();
        root.addComponent(follow);
        follow.setBones(new ESObject[] {null, spine, arm, tip});
        follow.setSkeletonRef("blade");
        return root;
    }

    /** The weapon with only its own bone: its rig on the body's arm. */
    private static ESObject weaponOnArm() {
        ESObject root = new ESObject("Weapon");
        root.setAttachment(ESMount.BODY, "arm");
        ESObject tip = new ESObject("tip");
        tip.transform().localPosition(REST_TIP);
        root.addChild(tip);
        FollowPoseComponent follow = new FollowPoseComponent();
        root.addComponent(follow);
        follow.setBones(new ESObject[] {tip});
        follow.setSkeletonRef("tip_only");
        return root;
    }

    /** A weapon with a blueprint of its own on the body's skeleton, attached as the following one is. */
    private static ESObject weaponWithBlueprint() {
        ESObject root = new ESObject("Weapon");
        root.setAttachment(ESMount.BODY, "");
        ESObject spine = new ESObject("spine");
        root.addChild(spine);
        ESObject arm = new ESObject("arm");
        spine.addChild(arm);
        AnimationBlueprintComponent abp = new AnimationBlueprintComponent();
        root.addComponent(abp);
        abp.setBones(new ESObject[] {null, spine, arm});
        abp.setSkeletonRef("rig");
        abp.setBlueprintRef(FROM_MAIN_BP);
        return root;
    }

    private static void registerFromMain() {
        AnimBlueprints.register(FROM_MAIN_BP, new AnimBlueprintSource() {
            @Override
            public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
                AnimGraphBuilder builder = new AnimGraphBuilder();
                builder.mainRoot(new OutputPoseNode(
                        new SlotNode(MontageSlotTrack.DEFAULT_SLOT, new BindPoseNode(), true, builder.nextStateSlot()),
                        builder.nextStateSlot()));
                return builder.build();
            }

            @Override
            public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
                return null;
            }
        });
    }

    private static ESAssets library() {
        Map<String, Supplier<ESObject>> prefabs = Map.of(
                BODY_REF.toString(),
                FollowPoseGameTest::body,
                WEAPON_REF.toString(),
                () -> weapon(true),
                LOOSE_REF.toString(),
                () -> weapon(false),
                ON_ARM_REF.toString(),
                FollowPoseGameTest::weaponOnArm,
                FROM_MAIN_REF.toString(),
                FollowPoseGameTest::weaponWithBlueprint);
        Map<String, Supplier<Skeleton>> skeletons =
                Map.of("blade", FollowPoseGameTest::blade, "tip_only", FollowPoseGameTest::tipOnly);
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.PREFAB, ref -> {
                    Supplier<ESObject> build = prefabs.get(ref);
                    return build == null ? null : build.get();
                }))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> skeletons
                        .getOrDefault(ref, ESGameTestHelpers::skeleton3)
                        .get()))
                .source(AssetSource.of(
                        ESAssetKinds.CLIP,
                        ref -> "slash".equals(ref) ? SLASH_CLIP : "swing".equals(ref) ? SWING_CLIP : null))
                .source(AssetSource.of(
                        ESAssetKinds.MONTAGE,
                        ref -> SLASH.equals(ref) ? SLASH_MONTAGE : SWING.equals(ref) ? SWING_MONTAGE : null))
                .build();
    }

    private static Pig scene(GameTestHelper helper, ResourceLocation weapon) {
        buildFloor(helper);
        Pig host = pig(helper, new BlockPos(2, 2, 2));
        ESAssets.installServer(library());
        IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY_REF, ESMountFlags.SKIN));
        IESEntity.of(host).addESMount(new ESMount(WEAPON, weapon, ESMountFlags.ADDITIVE));
        tick(host);
        return host;
    }

    private static PrefabInstance tree(Entity host, String mount) {
        PrefabInstance tree = ESEntityRuntime.instance(host, mount);
        if (tree == null) {
            throw new IllegalStateException("no tree on " + mount);
        }
        return tree;
    }

    private static ESObject part(Entity host, String mount, String name) {
        return tree(host, mount).root().findByName(name);
    }

    /** Where {@code object} is in its rig's root space: what its model matrix says, read off the drawn transforms. */
    private static Vector3f inRig(ESObject object) {
        return inRig(object.transform().worldPosition(), object.root());
    }

    private static Vector3f inRig(Vector3f world, ESObject rig) {
        return AffineInverse.invert(new Matrix4f(rig.transform().localToWorld()))
                .transformPosition(world);
    }

    /** The tip measured from the arm, in the rig's root space. */
    private static Vector3f tipFromArm(Entity host) {
        return inRig(part(host, WEAPON, "tip")).sub(inRig(part(host, WEAPON, "arm")));
    }

    private static void assertNear(GameTestHelper helper, String label, Vector3f expected, Vector3f actual) {
        assertTrue(helper, label + ": expected " + expected + ", was " + actual, expected.distance(actual) < EPS);
    }

    private static void ticks(Entity host, int count) {
        for (int i = 0; i < count; i++) {
            tick(host);
        }
    }

    /**
     * The case the component is for: one montage on the body moves the body's bones on the weapon and the weapon's own
     * bone by its track; over, the weapon stands at rest; the body's mount replaced, the new body leads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWeaponOnTheBodysSkeletonTakesItsBonesAndItsOwnFromTheBodysMontage(GameTestHelper helper) {
        Pig host = scene(helper, WEAPON_REF);
        var abp = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        var follow = tree(host, WEAPON).root().getComponent(FollowPoseComponent.class);
        assertTrue(
                helper,
                "the body's blueprint leads, found through the attachment",
                follow.getLeaderPoseComponent() == abp);
        assertTrue(
                helper, "no montage: the body has no pose on the server, so none is followed", !follow.isFollowing());
        assertNear(helper, "and the tip stands on its own transform", REST_TIP, tipFromArm(host));

        int id = abp.montages().play(SLASH_MONTAGE, SLASH, 1f, 0f, true);
        assertTrue(helper, "the slash started", id > 0);
        tick(host);
        assertTrue(helper, "the body posed", abp.modelPose() != null);
        assertTrue(helper, "⭐ the weapon follows it", follow.isFollowing());
        for (String bone : List.of("spine", "arm")) {
            assertNear(
                    helper,
                    "⭐ the weapon's " + bone + " is the body's",
                    part(host, ESMount.BODY, bone).transform().worldPosition(),
                    part(host, WEAPON, bone).transform().worldPosition());
        }
        assertNear(
                helper,
                "the spine where the slash holds it",
                new Vector3f(2f, 0f, 0f),
                inRig(part(host, WEAPON, "spine")));
        assertNear(
                helper,
                "⭐ the tip, which the body lacks, by the slash's track along the turned arm",
                FOLLOWED_TIP,
                inRig(part(host, WEAPON, "tip")));

        ticks(host, 30);
        assertTrue(helper, "the slash is over", abp.montages().instances().isEmpty());
        assertTrue(helper, "nothing to follow", !follow.isFollowing());
        assertNear(helper, "the tip back on its own transform", REST_TIP, tipFromArm(host));

        IESEntity.of(host).removeESMount(ESMount.BODY);
        tick(host);
        assertTrue(helper, "the body gone, no leader", follow.getLeaderPoseComponent() == null);
        IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY_REF, ESMountFlags.SKIN));
        tick(host);
        var again = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        assertTrue(helper, "a new body", again != null && again != abp);
        assertTrue(helper, "⭐ which leads", follow.getLeaderPoseComponent() == again);
        again.montages().play(SLASH_MONTAGE, SLASH, 1f, 0f, true);
        tick(host);
        assertTrue(helper, "and is followed", follow.isFollowing());
        assertNear(helper, "tip by the new body's slash", FOLLOWED_TIP, inRig(part(host, WEAPON, "tip")));
        helper.succeed();
    }

    /** A rig attached to nothing follows nothing, until a script names a leader; naming none goes back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNothingAttachedTheBonesStandAtRestUntilAScriptSetsALeader(GameTestHelper helper) {
        Pig host = scene(helper, LOOSE_REF);
        var abp = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        var follow = tree(host, WEAPON).root().getComponent(FollowPoseComponent.class);
        abp.montages().play(SLASH_MONTAGE, SLASH, 1f, 0f, true);
        tick(host);
        assertTrue(helper, "the body posed", abp.modelPose() != null);
        assertTrue(helper, "not attached: no leader", follow.getLeaderPoseComponent() == null);
        assertTrue(helper, "so nothing is followed", !follow.isFollowing());
        assertNear(helper, "the tip at rest", REST_TIP, tipFromArm(host));

        follow.setLeaderPoseComponent(abp);
        tick(host);
        assertTrue(helper, "⭐ the leader the script set", follow.getLeaderPoseComponent() == abp);
        assertTrue(helper, "followed", follow.isFollowing());
        assertNear(helper, "the tip by the slash", FOLLOWED_TIP, inRig(part(host, WEAPON, "tip")));

        follow.setLeaderPoseComponent(null);
        tick(host);
        assertTrue(
                helper, "none set: back to the attachment, which is nothing", follow.getLeaderPoseComponent() == null);
        assertTrue(helper, "nothing followed", !follow.isFollowing());
        assertNear(helper, "the tip at rest again", REST_TIP, tipFromArm(host));
        helper.succeed();
    }

    /**
     * A weapon carrying only its own bone, its rig on the body's arm: the leader is the source driving the arm, and the
     * tip hangs from the rig by the slash's track, so it lands where the one-skeleton weapon's does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWeaponWithOnlyItsOwnBoneOnTheBodysArmTakesItFromTheMontage(GameTestHelper helper) {
        Pig host = scene(helper, ON_ARM_REF);
        var abp = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        var follow = tree(host, WEAPON).root().getComponent(FollowPoseComponent.class);
        ESObject arm = part(host, ESMount.BODY, "arm");
        ESObject tip = part(host, WEAPON, "tip");
        assertTrue(helper, "⭐ the leader is what drives the arm", follow.getLeaderPoseComponent() == abp);
        abp.montages().play(SLASH_MONTAGE, SLASH, 1f, 0f, true);
        tick(host);
        assertTrue(helper, "followed", follow.isFollowing());
        assertTrue(helper, "the arm posed by the slash", arm.transform().jointSource() == abp);
        assertNear(
                helper,
                "⭐ the tip three blocks along the turned arm, in the body's rig",
                FOLLOWED_TIP,
                inRig(tip.transform().worldPosition(), arm.root()));
        helper.succeed();
    }

    /**
     * On a server the body's notifies find the weapon posed this tick, though the weapon's tree ticks after the body's:
     * a window opening mid-swing reads the tip where the body's arm is now, not where it was a tick before. What a hit
     * sweeping the weapon's blade depends on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyOnTheServerFindsTheWeaponPosedThisTick(GameTestHelper helper) {
        Pig host = scene(helper, WEAPON_REF);
        var abp = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        List<Float> gaps = new ArrayList<>();
        abp.montages().addListener(new MontageListener() {
            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                Vector3f arm = part(host, ESMount.BODY, "arm")
                        .transform()
                        .localToWorld()
                        .transformPosition(new Vector3f(0f, 3f, 0f));
                gaps.add(arm.distance(part(host, WEAPON, "tip").transform().worldPosition()));
            }
        });
        abp.montages().play(SWING_MONTAGE, SWING, 1f, 0f, true);
        ticks(host, 6);
        assertTrue(helper, "the window opened once: " + gaps, gaps.size() == 1);
        assertTrue(helper, "⭐ the tip three blocks along the arm as it is this tick: " + gaps, gaps.get(0) < EPS);
        helper.succeed();
    }

    /**
     * A Slot showing the main blueprint's montages: with the body's blueprint switched off it has none to show, and
     * switched back on, the body's again — the entity's shape is the same throughout, so nothing else says so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSlotShowingTheMainsMontagesFindsTheBodyAgainOnceItIsBackOn(GameTestHelper helper) {
        registerFromMain();
        Pig host = scene(helper, FROM_MAIN_REF);
        var body = tree(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
        var weapon = tree(host, WEAPON).root().getComponent(AnimationBlueprintComponent.class);
        frameThenTick(host);
        assertTrue(helper, "the weapon's graph built", weapon.instance() != null);
        assertTrue(helper, "the body's montages", weapon.instance().mainMontages() == body.montages());

        body.setEnabled(false);
        frameThenTick(host);
        assertTrue(
                helper,
                "the body off: no other main, its own",
                weapon.instance().mainMontages() == weapon.montages());

        body.setEnabled(true);
        frameThenTick(host);
        assertTrue(
                helper,
                "⭐ the body on again: the body's montages again",
                weapon.instance().mainMontages() == body.montages());
        helper.succeed();
    }
}
