package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintReading;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.LinkedClipSequence;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceClipBake;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * A rig laid over a body's animation (doc 70 §13.13), on each source that poses a body: a blueprint, a clip player
 * (held still too) and a Control Rig component (lazy too). Layers in their order, the pose given back when one is
 * taken off, and the pose read as the animation's the layered one.
 *
 * <p>The entity is a server's and its frames are run by hand, as {@code ControlRigComponentGameTest} says; the track
 * that lays these on in the game is a client's, and is played in {@code SequenceControlRigScenario}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControlRigLayerGameTest {

    private static final float EPS = 1e-3f;
    private static final int SPINE = 1;
    private static final float NAN = Float.NaN;
    private static final float DT = 1f / 60f;

    private ControlRigLayerGameTest() {}

    /** The blueprint's frame, as the driver runs it: this component is on a tree of its own (see the helper). */
    private static void frame(AnimationBlueprintComponent blueprint) {
        blueprint.updateFrame(DT);
        blueprint.evaluateFrame();
        blueprint.afterFrame(DT);
    }

    private static float spineX(PoseSourceComponent source) {
        return source.modelPose().matrix(SPINE).m30();
    }

    private static float[] spineAt(float x) {
        return new float[] {x, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN};
    }

    private static ControlRigLayer fk(PoseSourceComponent source, ControlRigLayer.Blend blend, int priority) {
        Skeleton skeleton = source.poseSkeleton();
        return new ControlRigLayer(FkRig.definition(skeleton), skeleton, blend, priority);
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerOverABlueprintKeysItsPoseAndTakenOffGivesItBack(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = giveBlueprintReading(pig);
        frame(blueprint);
        assertEq(helper, "the animation has the spine a block aside", 1f, spineX(blueprint), EPS);

        ControlRigLayer layer = fk(blueprint, ControlRigLayer.Blend.OVERRIDE, 0);
        blueprint.addRigLayer(layer);
        layer.frame(new Trs(), RigWorld.NONE, DT, 1f);
        layer.key("spine", spineAt(3f));
        frame(blueprint);
        assertEq(helper, "⭐ keyed over the animation", 3f, spineX(blueprint), EPS);
        assertEq(
                helper,
                "and read as the animation's pose",
                3f,
                blueprint.animationPose().tx(SPINE),
                EPS);

        frame(blueprint);
        assertEq(helper, "the graph went on from its own pose, not the layered one", 3f, spineX(blueprint), EPS);

        blueprint.removeRigLayer(layer);
        frame(blueprint);
        assertEq(helper, "⭐ taken off, the animation's again", 1f, spineX(blueprint), EPS);
        assertEq(
                helper,
                "and so is the pose read as it",
                1f,
                blueprint.animationPose().tx(SPINE),
                EPS);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layersRunInTheirOrderWhateverOrderTheyWereLaidOn(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = giveBlueprintReading(pig);
        frame(blueprint);

        ControlRigLayer adds = fk(blueprint, ControlRigLayer.Blend.ADDITIVE, 1_000_000);
        ControlRigLayer sets = fk(blueprint, ControlRigLayer.Blend.ABSOLUTE, 0);
        blueprint.addRigLayer(adds);
        blueprint.addRigLayer(sets);
        adds.frame(new Trs(), RigWorld.NONE, DT, 1f);
        adds.key("spine", spineAt(0.5f));
        sets.frame(new Trs(), RigWorld.NONE, DT, 1f);
        sets.key("spine", spineAt(4f));
        frame(blueprint);
        assertEq(helper, "set to 4, then half a block added", 4.5f, spineX(blueprint), EPS);

        adds.frame(new Trs(), RigWorld.NONE, DT, 0.5f);
        adds.key("spine", spineAt(1f));
        frame(blueprint);
        assertEq(helper, "the added one at half its weight", 4.5f, spineX(blueprint), EPS);

        blueprint.removeRigLayer(sets);
        frame(blueprint);
        assertEq(helper, "the setting one off: added to the animation's", 1.5f, spineX(blueprint), EPS);
        helper.succeed();
    }

    /** A clip player with the spine a block aside, on a pig. */
    private static AnimationComponent clipPlayer(GameTestHelper helper, Pig pig) {
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, clipLibrary(), () -> {
            ESObject root = new ESObject();
            root.setName("prefab");
            AnimationComponent clip = new AnimationComponent();
            clip.setClipName("a");
            clip.setSkeletonRef("s");
            root.addComponent(clip);
            return root;
        });
        return tree.root().getComponent(AnimationComponent.class);
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerOverAClipHeldStillIsPosedAndTakenOff(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationComponent clip = clipPlayer(helper, pig);
        clip.play();
        frameThenTick(pig);
        assertTrue(helper, "the clip posed", clip.modelPose() != null);
        assertEq(helper, "the spine a block aside", 1f, spineX(clip), EPS);
        clip.pause();
        frameThenTick(pig);

        ControlRigLayer layer = fk(clip, ControlRigLayer.Blend.ADDITIVE, 0);
        clip.addRigLayer(layer);
        layer.frame(new Trs(), RigWorld.NONE, DT, 1f);
        layer.key("spine", spineAt(2f));
        frameThenTick(pig);
        assertEq(helper, "⭐ held still, and the layer is in its pose", 3f, spineX(clip), EPS);
        layer.frame(new Trs(), RigWorld.NONE, DT, 1f);
        layer.key("spine", spineAt(1f));
        frameThenTick(pig);
        assertEq(helper, "and goes on following the keys", 2f, spineX(clip), EPS);

        clip.removeRigLayer(layer);
        frameThenTick(pig);
        assertEq(helper, "⭐ taken off while held still, the clip's pose again", 1f, spineX(clip), EPS);
        helper.succeed();
    }

    /**
     * Review H1: a clip playing through frames with no time in them (the game paused, a body a paused sequence holds
     * still) still shows the keys of the layer over it as they change.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerOverAClipInFramesWithNoTimeFollowsItsKeys(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationComponent clip = clipPlayer(helper, pig);
        clip.play();
        frameThenTick(pig);
        ControlRigLayer layer = fk(clip, ControlRigLayer.Blend.ADDITIVE, 0);
        clip.addRigLayer(layer);
        for (int frame = 1; frame <= 3; frame++) {
            layer.frame(new Trs(), RigWorld.NONE, 0f, 1f);
            layer.key("spine", spineAt(frame));
            clip.updateFrame(0f);
            clip.evaluateFrame();
            clip.afterFrame(0f);
            assertEq(helper, "⭐ the keys of this frame, the clip standing still", 1f + frame, spineX(clip), EPS);
        }
        helper.succeed();
    }

    /** A layer that throws is left out; the layers after it, and the body's frame, go on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerThatBreaksIsLeftOutAndTheRestGoOn(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = giveBlueprintReading(pig);
        frame(blueprint);
        PoseSourceComponent.RigLayer broken = new PoseSourceComponent.RigLayer() {
            @Override
            public long priority() {
                return 0;
            }

            @Override
            public void apply(Skeleton skeleton, LocalPose pose) {
                throw new IllegalStateException("broken on purpose, by ControlRigLayerGameTest");
            }
        };
        ControlRigLayer after = fk(blueprint, ControlRigLayer.Blend.OVERRIDE, 1);
        blueprint.addRigLayer(broken);
        blueprint.addRigLayer(after);
        after.frame(new Trs(), RigWorld.NONE, DT, 1f);
        after.key("spine", spineAt(3f));
        int before = blueprint.poseVersion();
        frame(blueprint);
        assertTrue(helper, "⭐ the body's frame went on", blueprint.poseVersion() > before);
        assertEq(helper, "⭐ and the layer after the broken one ran", 3f, spineX(blueprint), EPS);
        helper.succeed();
    }

    /** A layer taken off on a frame the update rate skips is off what the body shows that frame. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerTakenOffOnASkippedFrameIsOffWhatShows(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = giveBlueprintReading(pig);
        frame(blueprint);
        ControlRigLayer layer = fk(blueprint, ControlRigLayer.Blend.OVERRIDE, 0);
        blueprint.addRigLayer(layer);
        layer.frame(new Trs(), RigWorld.NONE, DT, 1f);
        layer.key("spine", spineAt(3f));
        frame(blueprint);
        assertEq(helper, "laid on", 3f, spineX(blueprint), EPS);

        // the slowest tier, past interpolation (as FramePassGameTest has it): most frames are not evaluated
        blueprint.setUpdateRateOptimization(true);
        ESUpdateRate rate = blueprint.owner().tree().updateRate();
        rate.setThresholds(0.24f, 0.12f, 0.06f, 0.03f);
        boolean skipped = false;
        for (int frame = 1; frame <= 20 && !skipped; frame++) {
            rate.advance(frame, 0.016f, true, 0.001f);
            skipped = frame > 2 && !rate.shouldEvaluate() && !rate.interpolating();
            if (skipped) {
                blueprint.removeRigLayer(layer);
            }
            frame(blueprint);
        }
        assertTrue(helper, "a frame the rate skipped", skipped);
        assertEq(helper, "⭐ taken off that frame: what shows is the animation's", 1f, spineX(blueprint), EPS);
        helper.succeed();
    }

    /**
     * What a sequence's rigs lay over a body is what baking that sequence into a clip gives (doc 70 §13.14): the
     * tracks' layers made and keyed by the tracks' own code, laid on a clip player frame by frame, against
     * {@code SequenceClipBake} reading the same sequence from the rest pose. An absolute FK track holding a clip, an
     * added one weighed in over the second and an overriding one ordered before it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatASequenceLaysOverABodyIsWhatItsBakeHas(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationComponent body = clipPlayer(helper, pig);
        body.play();
        frameThenTick(pig);
        Skeleton skeleton = body.poseSkeleton();
        Track lift = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 1f, 0f, 0.5f, 2f, 0f
        });
        Quaternionf bent = new Quaternionf().rotationZ((float) Math.toRadians(70));
        Track bend = new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, bent.x, bent.y, bent.z, bent.w
        });
        Clip clip = new Clip("authored", 1f, false, new Track[] {lift, bend}, Clip.NO_NOTIFIES, null);
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role(LinkedClipSequence.ROLE, keys -> keys.controlRig(fk -> fk.fk()
                                .blend(ControlRigLayer.Blend.ABSOLUTE)
                                .loadClip(clip, skeleton, 0f, Sequence.DEFAULT_FRAME_RATE, true))
                        .controlRig(added -> added.fk()
                                .blend(ControlRigLayer.Blend.ADDITIVE)
                                .key("spine", RigControlType.EULER_TRANSFORM, 1, 0f, 0.75f)
                                .weight(0f, 0f)
                                .weight(1f, 1f))
                        .controlRig(over -> over.fk()
                                .blend(ControlRigLayer.Blend.OVERRIDE)
                                .order(-3)
                                .key("arm", RigControlType.EULER_TRANSFORM, 3, 0f, 0f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 3, 1f, 45f)))
                .build();
        UUID role = SequenceBinding.idOf(LinkedClipSequence.ROLE);
        List<LocalPose> baked = SequenceClipBake.poses(
                sequence, role, skeleton, body.owner().tree().assets(), Sequence.DEFAULT_FRAME_RATE);

        List<ControlRigTrack> tracks = new ArrayList<>();
        List<ControlRigLayer> layers = new ArrayList<>();
        List<SequenceTrack> all = sequence.binding(role).tracks();
        for (int serial = 0; serial < all.size(); serial++) {
            ControlRigTrack track = (ControlRigTrack) all.get(serial);
            ControlRigLayer layer =
                    track.layerFor(track.rigFor(skeleton, body.owner().tree().assets()), skeleton, serial);
            tracks.add(track);
            layers.add(layer);
            body.addRigLayer(layer);
        }
        float previous = -1f;
        for (int frame = 0; frame < baked.size(); frame++) {
            float time = ClipFrames.time(frame, 1f, Sequence.DEFAULT_FRAME_RATE);
            for (int i = 0; i < tracks.size(); i++) {
                tracks.get(i).keyAt(layers.get(i), time, new Trs(), ControlRigTrack.stepOf(time, previous));
            }
            previous = time;
            frameThenTick(pig);
            LocalPose live = body.animationPose();
            LocalPose bake = baked.get(frame);
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                assertEq(helper, "frame " + frame + " joint " + joint + " x", bake.tx(joint), live.tx(joint), 1e-5f);
                assertEq(helper, "frame " + frame + " joint " + joint + " y", bake.ty(joint), live.ty(joint), 1e-5f);
                assertEq(helper, "frame " + frame + " joint " + joint + " z", bake.tz(joint), live.tz(joint), 1e-5f);
                float dot = bake.rx(joint) * live.rx(joint)
                        + bake.ry(joint) * live.ry(joint)
                        + bake.rz(joint) * live.rz(joint)
                        + bake.rw(joint) * live.rw(joint);
                assertEq(helper, "frame " + frame + " joint " + joint + " turn", 1f, Math.abs(dot), 1e-5f);
            }
        }
        assertEq(
                helper,
                "the weight all in at the end: lifted 2 and added 0.75",
                2.75f,
                baked.getLast().ty(1),
                1e-4f);
        helper.succeed();
    }

    /** A body with a skeleton and no clip, as a clip's stand-in in a sequence is made. */
    private static AnimationComponent restPlayer(Pig pig) {
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, clipLibrary(), () -> {
            ESObject root = new ESObject();
            root.setName("prefab");
            AnimationComponent body = new AnimationComponent();
            body.setSkeletonRef("s");
            root.addComponent(body);
            return root;
        });
        return tree.root().getComponent(AnimationComponent.class);
    }

    /**
     * A clip player with no clip poses nothing, as it always has, until rigs are laid over it: then it stands at its
     * rest pose with them over it, as a sequence's bake has each frame, and poses nothing again once they are off. A
     * stand-in that named its clip and held it still showed the clip's first frame under the rigs (the bake starts from
     * the rest pose), and lost the rigs altogether once the clip was renamed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoClipIsPosedByTheRigsOverItsRestPose(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationComponent body = restPlayer(pig);
        frameThenTick(pig);
        assertTrue(
                helper,
                "⭐ nothing laid over it: it poses nothing, as a clip player with no clip",
                body.modelPose() == null);
        Skeleton skeleton = body.poseSkeleton();
        assertTrue(helper, "and knows its skeleton", skeleton != null);
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role(LinkedClipSequence.ROLE, keys -> keys.controlRig(added -> added.fk()
                                .blend(ControlRigLayer.Blend.ADDITIVE)
                                .key("spine", RigControlType.EULER_TRANSFORM, 1, 0f, 0.25f)
                                .key("spine", RigControlType.EULER_TRANSFORM, 1, 1f, 0.75f))
                        .controlRig(over -> over.fk()
                                .blend(ControlRigLayer.Blend.OVERRIDE)
                                .key("arm", RigControlType.EULER_TRANSFORM, 3, 0f, 0f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 3, 1f, 45f)))
                .build();
        UUID role = SequenceBinding.idOf(LinkedClipSequence.ROLE);
        List<LocalPose> baked = SequenceClipBake.poses(
                sequence, role, skeleton, body.owner().tree().assets(), Sequence.DEFAULT_FRAME_RATE);
        List<ControlRigTrack> tracks = new ArrayList<>();
        List<ControlRigLayer> layers = new ArrayList<>();
        List<SequenceTrack> all = sequence.binding(role).tracks();
        for (int serial = 0; serial < all.size(); serial++) {
            ControlRigTrack track = (ControlRigTrack) all.get(serial);
            ControlRigLayer layer =
                    track.layerFor(track.rigFor(skeleton, body.owner().tree().assets()), skeleton, serial);
            tracks.add(track);
            layers.add(layer);
            body.addRigLayer(layer);
        }
        float previous = -1f;
        for (int frame = 0; frame < baked.size(); frame++) {
            float time = ClipFrames.time(frame, 1f, Sequence.DEFAULT_FRAME_RATE);
            for (int i = 0; i < tracks.size(); i++) {
                tracks.get(i).keyAt(layers.get(i), time, new Trs(), ControlRigTrack.stepOf(time, previous));
            }
            previous = time;
            frameThenTick(pig);
            LocalPose live = body.animationPose();
            assertTrue(helper, "⭐ posed with the rigs over it, frame " + frame, live != null);
            LocalPose bake = baked.get(frame);
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                assertEq(helper, "frame " + frame + " joint " + joint + " x", bake.tx(joint), live.tx(joint), 1e-5f);
                assertEq(helper, "frame " + frame + " joint " + joint + " y", bake.ty(joint), live.ty(joint), 1e-5f);
                assertEq(helper, "frame " + frame + " joint " + joint + " z", bake.tz(joint), live.tz(joint), 1e-5f);
                float dot = bake.rx(joint) * live.rx(joint)
                        + bake.ry(joint) * live.ry(joint)
                        + bake.rz(joint) * live.rz(joint)
                        + bake.rw(joint) * live.rw(joint);
                assertEq(helper, "frame " + frame + " joint " + joint + " turn", 1f, Math.abs(dot), 1e-5f);
            }
        }
        for (ControlRigLayer layer : layers) {
            body.removeRigLayer(layer);
        }
        frameThenTick(pig);
        assertTrue(helper, "⭐ the rigs taken off: it poses nothing again", body.modelPose() == null);
        helper.succeed();
    }

    /** Review M4: a layer laid on again does not read as the last pose an earlier layer made, before it has run. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerLaidOnAgainIsNotReadAsAnEarliersPose(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = giveBlueprintReading(pig);
        frame(blueprint);
        ControlRigLayer first = fk(blueprint, ControlRigLayer.Blend.OVERRIDE, 0);
        blueprint.addRigLayer(first);
        first.frame(new Trs(), RigWorld.NONE, DT, 1f);
        first.key("spine", spineAt(3f));
        frame(blueprint);
        assertEq(helper, "the first layer's pose", 3f, blueprint.animationPose().tx(SPINE), EPS);
        blueprint.removeRigLayer(first);
        ControlRigLayer second = fk(blueprint, ControlRigLayer.Blend.OVERRIDE, 0);
        blueprint.addRigLayer(second);
        assertEq(
                helper,
                "⭐ laid on, not yet run: the animation's pose, not the first layer's",
                1f,
                blueprint.animationPose().tx(SPINE),
                EPS);
        helper.succeed();
    }

    private static final ResourceLocation ADDED = ResourceLocation.fromNamespaceAndPath("estest", "layer_added");
    private static final ResourceLocation DRIVING = ResourceLocation.fromNamespaceAndPath("estest", "layer_driving");

    /**
     * Review B1: a track laid over a body's pose goes on the pose of the mount that drives the body, as anything that
     * asks the body for one component does, though an added mount with a skeleton of its own was mounted first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTrackLaysItsRigOnTheDrivingMountsPose(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Map<String, ESObject> templates = new HashMap<>();
        ESAssets.installServer(ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.PREFAB,
                        ref -> ADDED.toString().equals(ref)
                                        || DRIVING.toString().equals(ref)
                                ? templates.computeIfAbsent(ref, named -> {
                                    ESObject root = new ESObject(named);
                                    AnimationComponent body = new AnimationComponent();
                                    body.setSkeletonRef("s");
                                    root.addComponent(body);
                                    return root;
                                })
                                : null))
                .source(ESGameTestHelpers.asSource(clipLibrary()))
                .build());
        IESEntity.of(pig).addESMount(new ESMount("added", ADDED, ESMountFlags.ADDITIVE));
        IESEntity.of(pig).addESMount(new ESMount("driving", DRIVING, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(pig);
        frameThenTick(pig);
        PoseSourceComponent added =
                ESEntityRuntime.instance(pig, "added").root().getComponent(AnimationComponent.class);
        PoseSourceComponent driving =
                ESEntityRuntime.instance(pig, "driving").root().getComponent(AnimationComponent.class);
        assertTrue(helper, "both pose a skeleton", added.poseSkeleton() != null && driving.poseSkeleton() != null);
        assertTrue(
                helper,
                "⭐ the driving mount's pose, not the one mounted first",
                ControlRigTrack.poseSourceOf(SequenceTarget.of(pig)) == driving);
        helper.succeed();
    }
}
