package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.nodes.RootMotionSupport;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Import-time root motion extraction (design doc 05 §4) on a hand-built glTF whose ROOT walks two
 * units along +Z while climbing and turning, so every part of the split is visible: the travel that
 * ends up in the {@link RootMotionTrack}, the height that goes with it by default or stays in the
 * pose when the source says so, and the lean that always stays.
 */
class RootMotionImportTest {
    private static final float EPS = 1e-4f;

    @TempDir
    Path tempDir;

    /** Root translates (0,0,0) → (0,1,2) and yaws 0 → 90° over one second; Child just hangs off it. */
    private Path writeWalkingGltf() throws IOException {
        return writeWalkingGltf(0f);
    }

    /**
     * The same walk, with the root's rotation starting at {@code restYaw} radians instead of at
     * identity — a rig whose root carries a rest heading, which is what almost every real one does
     * and what the identity-rooted fixture cannot tell apart from a split that throws that heading
     * away.
     */
    private Path writeWalkingGltf(float restYaw) throws IOException {
        return writeWalkingGltf(restYaw, 0f);
    }

    /** The same walk, starting {@code startHeight} above the model's zero and climbing one from there. */
    private Path writeWalkingGltf(float restYaw, float startHeight) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(296).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36
        buffer.put(new byte[] {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (+2 bytes padding)
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: identity, translate(0,-1,0) — column-major
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(-1).putFloat(0).putFloat(1);
        // times @232
        buffer.putFloat(0).putFloat(1);
        // root translation @240: the walk, climbing one unit on the way
        buffer.putFloat(0).putFloat(startHeight).putFloat(0);
        buffer.putFloat(0).putFloat(startHeight + 1f).putFloat(2);
        // root rotation @264: restYaw -> restYaw + 90°
        float from = restYaw * 0.5f, to = (restYaw + (float) Math.PI / 2f) * 0.5f;
        buffer.putFloat(0).putFloat((float) Math.sin(from)).putFloat(0).putFloat((float) Math.cos(from));
        buffer.putFloat(0).putFloat((float) Math.sin(to)).putFloat(0).putFloat((float) Math.cos(to));

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 2]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "walk",
                    "channels": [
                      {"sampler": 0, "target": {"node": 0, "path": "translation"}},
                      {"sampler": 1, "target": {"node": 0, "path": "rotation"}}
                    ],
                    "samplers": [
                      {"input": 5, "interpolation": "LINEAR", "output": 6},
                      {"input": 5, "interpolation": "LINEAR", "output": 7}
                    ]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 2, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 264, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 296, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("walk.gltf");
        Files.writeString(file, json);
        return file;
    }

    private ImportResult importWith(boolean extract) throws IOException {
        return importWith(extract, 0f);
    }

    /** The horizontal split — the height left in the pose — which is what most of this file is about. */
    private ImportResult importWith(boolean extract, float restYaw) throws IOException {
        // no bake (keeps the math readable) and no loop: a looping clip sampled at exactly
        // its duration wraps back to key 0, which would silently read as "no travel"
        return importWith(new ImportSettings(1f, false, false, extract, 0f).withVerticalRootMotion(false), restYaw);
    }

    /** The default split: the height lifted as well. */
    private ImportResult lifted() throws IOException {
        ImportSettings settings = new ImportSettings(1f, false, false, true, 0f);
        assertTrue(settings.extractVerticalRootMotion(), "the height is lifted unless a source says not");
        return importWith(settings, 0f);
    }

    private ImportResult importWith(ImportSettings settings, float restYaw) throws IOException {
        return importWith(settings, restYaw, 0f);
    }

    private ImportResult importWith(ImportSettings settings, float restYaw, float startHeight) throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeWalkingGltf(restYaw, startHeight).toFile(), settings);
        assertTrue(result.success(), "issues: " + result.issues());
        return result;
    }

    /**
     * ⭐ <b>By default the height is lifted as well</b> ({@code extractVerticalRootMotion}): the curve
     * climbs with the root and the pose stays at the height it started from — the root bone an
     * Unreal rig stands on, made at import, which a body that is to rise with its animation needs.
     */
    @Test
    void liftingTheHeightMovesTheClimbFromThePoseToTheCurve() throws IOException {
        ImportResult result = lifted();
        Clip clip = result.clips().get(0);
        RootMotionTrack motion = clip.rootMotion();
        assertNotNull(motion);
        int root = result.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            Vector3f lifted = motion.samplePosition(t, new Vector3f());
            assertEquals(t, lifted.y, EPS, "the climb is travel at t=" + t);
            assertEquals(t * 2f, lifted.z, EPS, "beside the walk at t=" + t);
            assertEquals(
                    0f,
                    poseAt(result, clip, t).ty(root),
                    EPS,
                    "and the pose stays at the height it started from at t=" + t);
        }
        RootMotionTrack level = importWith(true).clips().get(0).rootMotion();
        assertEquals(
                level.startHeight(),
                level.samplePosition(1f, new Vector3f()).y,
                EPS,
                "asked not to, the same file's curve stays level");
    }

    /**
     * ⭐⭐ <b>Put back in the pose, either split is the file's own root.</b> That is what every
     * animation a montage is not moving the body with gets — the default mode's walk cycles, the
     * preview — so a source imported with its height must not lose a walk's bob, and one imported
     * without must not gain anything.
     *
     * <p>⚠️ From a root that starts <b>above</b> the model's zero, which is where a real hips is: at
     * zero, putting back the curve's height and putting back its rise are the same number, and a
     * write-back that forgot the first key's height would pass.
     *
     * <p>The same for the height alone ({@link ClipBinding#addRootRise}), which is what a player that
     * never moves its owner and an additive's delta put back.
     *
     * <p>⚠️⚠️ <b>And the heading</b>, from a rest heading that is not zero. The write-back used to put
     * the travel back and leave the pose at the first key's heading: mc_man's run swings its root
     * ±26° and starts at +26°, so every in-place run was turned 26° the whole way — reported as
     * "按住 w 会边往前边左转". This asserted the position only, which is how it went unseen.
     */
    @Test
    void putBackInThePoseEitherSplitIsTheOriginal() throws IOException {
        float start = 0.5f;
        float restYaw = (float) Math.toRadians(30);
        ImportResult untouched = importWith(new ImportSettings(1f, false, false, false, 0f), restYaw, start);
        ImportResult level = importWith(
                new ImportSettings(1f, false, false, true, 0f).withVerticalRootMotion(false), restYaw, start);
        ImportResult lifted = importWith(new ImportSettings(1f, false, false, true, 0f), restYaw, start);
        int root = untouched.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            LocalPose original = poseAt(untouched, untouched.clips().get(0), t);
            for (ImportResult split : java.util.List.of(level, lifted)) {
                Clip clip = split.clips().get(0);
                ClipBinding binding = ClipBinding.bind(clip, split.skeleton());
                LocalPose pose = poseAt(split, clip, t);
                RootMotionSupport.applyToPose(
                        binding,
                        pose,
                        RootMotionSupport.travelInPose(clip.rootMotion(), t, new Vector3f()),
                        clip.rootMotion().turnAt(t));
                String which = (split == level ? "level" : "lifted") + " at t=" + t;
                assertEquals(original.tx(root), pose.tx(root), EPS, which);
                assertEquals(original.ty(root), pose.ty(root), EPS, "the height, " + which);
                assertEquals(original.tz(root), pose.tz(root), EPS, which);
                assertEquals(
                        1f,
                        Math.abs(original.getRotation(root, new Quaternionf())
                                .dot(pose.getRotation(root, new Quaternionf()))),
                        1e-4f,
                        "the heading, " + which);

                LocalPose asAuthored = poseAt(split, clip, t);
                binding.addRootRise(asAuthored, clip.rootMotion().riseAt(t));
                binding.addRootTurn(asAuthored, clip.rootMotion().turnAt(t));
                assertEquals(original.ty(root), asAuthored.ty(root), EPS, "the height alone, " + which);
                assertEquals(
                        1f,
                        Math.abs(original.getRotation(root, new Quaternionf())
                                .dot(asAuthored.getRotation(root, new Quaternionf()))),
                        1e-4f,
                        "the heading alone, " + which);
                assertEquals(0f, asAuthored.tz(root), EPS, "with the travel left where it was, " + which);
            }
        }
    }

    /** The root joint's pose at clip time {@code t}, as the animation would drive it. */
    private static LocalPose poseAt(ImportResult result, Clip clip, float t) {
        LocalPose pose = new LocalPose(result.skeleton().jointCount());
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(t, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        return pose;
    }

    @Test
    void liftsHorizontalTravelAndYawOutOfThePose() throws IOException {
        ImportResult result = importWith(true);
        Clip clip = result.clips().get(0);

        RootMotionTrack motion = clip.rootMotion();
        assertNotNull(motion, "the walking root must produce a root motion track");
        assertEquals("Root", motion.jointName());

        // the lifted curve carries the travel, at a fixed height
        Vector3f end = motion.samplePosition(1f, new Vector3f());
        assertEquals(2f, end.z, EPS);
        assertEquals(0f, end.y, EPS, "the curve holds exactly what left the pose: horizontal only");
        // and the heading left with it: 90° over the second, as the fixture turns
        assertNotNull(motion.rotation(), "a root that turns must produce a heading curve");
        assertEquals(
                Math.PI / 2, motion.deltaYawBetween(0f, 1f, false), 1e-3, "the whole 90 degrees is travel, not pose");

        // ...and the pose left behind stays on the spot, keeping the vertical bob and losing the turn
        int root = result.skeleton().indexOf("Root");
        LocalPose pose = poseAt(result, clip, 1f);
        assertEquals(0f, pose.tz(root), EPS, "horizontal travel was removed from the pose");
        assertEquals(0f, pose.tx(root), EPS);
        assertEquals(1f, pose.ty(root), EPS, "vertical motion is pose, not travel — it stays");
        assertEquals(0f, pose.ry(root), 1e-3, "and the turn went with the travel, not the pose");
    }

    /** Pose + lifted curve must reconstruct the original, which is what "keep in pose" replays. */
    @Test
    void poseAndMotionTogetherReconstructTheOriginal() throws IOException {
        ImportResult result = importWith(true);
        Clip clip = result.clips().get(0);
        int root = result.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            LocalPose pose = poseAt(result, clip, t);
            Vector3f lifted = clip.rootMotion().samplePosition(t, new Vector3f());
            // the restore rule: horizontal from the curve, vertical from the pose
            assertEquals(t * 2f, lifted.z, EPS, "travel at t=" + t);
            assertEquals(t, pose.ty(root), EPS, "bob at t=" + t);
            assertEquals(0f, pose.tz(root), EPS, "pose never travels at t=" + t);
        }
    }

    /**
     * ⭐⭐⭐ <b>The rotational half of the same rule, and the one the old note said could not be
     * done safely.</b>
     *
     * <p>The split is {@code Q = twist · swing}: the heading leaves, the lean stays, and applying
     * the heading back on top of the pose has to give the original rotation at every key. Getting
     * it wrong in the obvious direction — lifting the <b>absolute</b> twist instead of leaving the
     * rig's rest heading in the pose — passes the "the curve holds 90 degrees" assertion above and
     * breaks every frame of every clip on a rig whose root does not start at identity.
     *
     * <p>⚠️ The pose is asserted to hold <b>no</b> heading of its own at any key, which is what
     * "the heading left" means, and the reconstruction is asserted separately so that a split which
     * threw the lean away as well would still be caught.
     *
     * <p>⚠️⚠️ The original is the <b>same file imported with extraction off</b>, not a formula.
     * The first version of this test computed it as {@code 90° · t} and failed at t=0.25 by four
     * percent — because quaternion keys are sampled by <b>nlerp</b>, which is not constant angular
     * velocity, so the animation's own yaw at a quarter of the way through is 21.6° and not 22.5°.
     * A split can only be checked against what the clip actually does.
     */
    @Test
    void theHeadingLeavesThePoseAndPutsItBackExactly() throws IOException {
        ImportResult lifted = importWith(true);
        ImportResult untouched = importWith(false);
        Clip liftedClip = lifted.clips().get(0);
        Clip originalClip = untouched.clips().get(0);
        RootMotionTrack motion = liftedClip.rootMotion();
        assertNotNull(motion);
        assertNull(originalClip.rootMotion(), "the control must really have kept everything");
        int root = lifted.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            float original = yawOf(poseAt(untouched, originalClip, t), root);
            float left = yawOf(poseAt(lifted, liftedClip, t), root);
            float travelled = motion.deltaYawBetween(0f, t, false);

            assertEquals(0f, left, 1e-3f, "the pose keeps no heading of its own at t=" + t);
            assertEquals(
                    original,
                    travelled + left,
                    1e-3f,
                    "pose and curve together must rebuild the original turn at t=" + t);
        }
    }

    /**
     * ⭐⭐⭐ <b>A rig whose root carries a rest heading keeps it.</b>
     *
     * <p>This is the assertion the identity-rooted fixture above <b>cannot</b> make, and finding
     * that out is the reason it exists: dropping the {@code twist₀} factor — lifting the absolute
     * heading instead of the heading <i>relative to where the rig starts</i> — leaves every other
     * test in this file green, because a root that starts at identity has a {@code twist₀} of
     * identity and multiplying by it changes nothing.
     *
     * <p>On a real rig the same mistake rotates the whole character by its rest heading on frame
     * one, for every clip, for ever. The old note in {@code RootMotionTrack} called that "visibly
     * breaks the pose" and is why the extraction was left undone.
     */
    @Test
    void aRootWithARestHeadingKeepsItInThePose() throws IOException {
        float restYaw = (float) Math.toRadians(30);
        ImportResult lifted = importWith(true, restYaw);
        ImportResult untouched = importWith(false, restYaw);
        Clip liftedClip = lifted.clips().get(0);
        Clip originalClip = untouched.clips().get(0);
        RootMotionTrack motion = liftedClip.rootMotion();
        assertNotNull(motion);
        int root = lifted.skeleton().indexOf("Root");

        assertEquals(
                restYaw,
                yawOf(poseAt(lifted, liftedClip, 0f), root),
                1e-3f,
                "the rig's own rest heading stays in the pose — it is not travel");
        assertEquals(0f, motion.deltaYawBetween(0f, 0f, false), 1e-4f, "and the curve starts from no turn at all");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            float original = yawOf(poseAt(untouched, originalClip, t), root);
            float left = yawOf(poseAt(lifted, liftedClip, t), root);
            assertEquals(restYaw, left, 1e-3f, "the pose holds the rest heading and no more, t=" + t);
            assertEquals(
                    original,
                    motion.deltaYawBetween(0f, t, false) + left,
                    1e-3f,
                    "pose and curve rebuild the original at t=" + t);
        }
    }

    /**
     * ⭐⭐ <b>The turn left in the pose</b> ({@link ImportSettings#extractRootMotionTurn} off, Unity's <i>Root
     * Transform Rotation: Bake Into Pose</i>): the travel still leaves, and the turn does not. The snow sword's hips
     * twist 125° within one swing of a clip drawn in a fixed facing; lifted, that twist turned the body with every
     * swing, and each move of a combo began where the last had turned it.
     */
    @Test
    void theTurnCanStayInThePose() throws IOException {
        float restYaw = (float) Math.toRadians(30);
        ImportResult kept = importWith(
                new ImportSettings(1f, false, false, true, 0f)
                        .withVerticalRootMotion(false)
                        .withRootMotionTurn(false),
                restYaw);
        ImportResult untouched = importWith(false, restYaw);
        Clip keptClip = kept.clips().get(0);
        Clip originalClip = untouched.clips().get(0);
        RootMotionTrack motion = keptClip.rootMotion();
        assertNotNull(motion, "the travel is lifted all the same");
        assertNull(motion.rotation(), "and no heading curve goes with it");
        assertEquals(2f, motion.samplePosition(1f, new Vector3f()).z, EPS);
        int root = kept.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            assertEquals(0f, motion.deltaYawBetween(0f, t, false), 1e-6f, "nothing turns the body, t=" + t);
            LocalPose pose = poseAt(kept, keptClip, t);
            assertEquals(
                    yawOf(poseAt(untouched, originalClip, t), root),
                    yawOf(pose, root),
                    1e-3f,
                    "the pose turns exactly as authored, t=" + t);
            assertEquals(0f, pose.tz(root), EPS, "and stays on the spot, t=" + t);
        }
    }

    /** The yaw a pose's root is holding, through the same extraction the movers use. */
    private static float yawOf(LocalPose pose, int joint) {
        return RootMotionTrack.yawOf(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
    }

    @Test
    void extractionOffLeavesEverythingInThePose() throws IOException {
        ImportResult result = importWith(false);
        Clip clip = result.clips().get(0);

        assertNull(clip.rootMotion(), "nothing lifted");
        int root = result.skeleton().indexOf("Root");
        LocalPose pose = poseAt(result, clip, 1f);
        assertEquals(2f, pose.tz(root), EPS, "the walk is still baked into the pose");
    }

    /**
     * ⭐⭐⭐ <b>One file, one root motion joint — for every clip</b>, as Unreal takes every clip's from
     * the skeleton's root bone.
     *
     * <p>The rig is the wither queen's shape: an unweighted {@code Root} above an unweighted
     * {@code Hips} — the centre of mass — above what the skin hangs on. The walk moves the root. The
     * sway leaves the root where it is and moves and turns the hips, as an in-place idle, a stance or
     * a laser held on the spot does. Chosen clip by clip, the sway's joint was the hips, and its turn
     * and drift were lifted out of the pose as travel: played with root motion, the body kept facing
     * the camera and the pose lost the turn — her block turned right, snapped front at its loop and
     * ended facing left. Chosen for the file, the sway has no root motion and keeps its pose.
     */
    @Test
    void aClipWhoseRootStandsStillHasNoRootMotionAndKeepsItsPose() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeRootAndSwayGltf().toFile(), new ImportSettings(1f, false, false, true, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        Clip walk = result.clips().stream()
                .filter(c -> c.name().equals("walk"))
                .findFirst()
                .orElseThrow();
        Clip sway = result.clips().stream()
                .filter(c -> c.name().equals("sway"))
                .findFirst()
                .orElseThrow();

        assertNotNull(walk.rootMotion(), "the walk's root travels: that is the file's root motion joint");
        assertEquals("Root", walk.rootMotion().jointName());
        assertNull(sway.rootMotion(), "⚠️ a clip whose root stands still has no root motion — not the hips'");

        int hips = result.skeleton().indexOf("Hips");
        LocalPose pose = poseAt(result, sway, 1f);
        assertEquals((float) Math.toRadians(30), yawOf(pose, hips), 1e-3f, "and its turn stays in the pose");
        assertEquals(0.1f, pose.tx(hips), EPS, "as its drift does");
    }

    /**
     * {@code Root → Hips → Leg}, the skin on {@code Leg} alone; "walk" moves the root two units along
     * Z, "sway" moves the hips 0.1 along X and turns them 30° and never touches the root.
     */
    private Path writeRootAndSwayGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(384).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0
        buffer.putFloat(0).putFloat(2).putFloat(0);
        buffer.putFloat(1).putFloat(2).putFloat(0);
        buffer.putFloat(0).putFloat(3).putFloat(0);
        // JOINTS_0 @36: every vertex on Leg (joint 2)
        buffer.put(new byte[] {2, 0, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (+2 bytes padding)
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse binds @104: Root at the origin, Hips at y=1, Leg at y=2 — column-major
        for (float height : new float[] {0f, 1f, 2f}) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(-height).putFloat(0).putFloat(1);
        }
        // times @296
        buffer.putFloat(0).putFloat(1);
        // walk: root translation @304
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(2);
        // sway: hips translation @328, from its rest (0,1,0)
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0.1f).putFloat(1).putFloat(0);
        // sway: hips rotation @352, identity -> 30° about +Y
        float half = (float) Math.toRadians(30) * 0.5f;
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat((float) Math.sin(half)).putFloat(0).putFloat((float) Math.cos(half));

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 3]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Hips", "translation": [0, 1, 0], "children": [2]},
                    {"name": "Leg", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1, 2], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [
                    {"name": "walk",
                     "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}],
                     "samplers": [{"input": 5, "interpolation": "LINEAR", "output": 6}]},
                    {"name": "sway",
                     "channels": [
                       {"sampler": 0, "target": {"node": 1, "path": "translation"}},
                       {"sampler": 1, "target": {"node": 1, "path": "rotation"}}
                     ],
                     "samplers": [
                       {"input": 5, "interpolation": "LINEAR", "output": 7},
                       {"input": 5, "interpolation": "LINEAR", "output": 8}
                     ]}
                  ],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 2, 0], "max": [1, 3, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 3, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 8, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 192},
                    {"buffer": 0, "byteOffset": 296, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 304, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 328, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 352, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 384, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("sway.gltf");
        Files.writeString(file, json);
        return file;
    }

    /**
     * ⚠️ <b>The heading of a root under a Mixamo Armature</b> — Z-up, and scaled 0.01. Its rotation
     * was read off the basis with JOML's {@code getNormalizedRotation}, which does not normalise
     * anything: it assumes unit columns, and on a basis a hundredth the size it answers "about 1° round
     * X" for a quarter turn. The turn about the model's up was then looked for about the joint's own
     * Z-up axes, found to be nothing, and every turning clip of such a rig kept its turn in the pose.
     * The runtime's way back ({@link ClipBinding#addRootTurn}) read the same basis the same way.
     */
    @Test
    void aRootUnderAScaledZUpArmatureHasItsHeadingLiftedAndPutBack() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeArmatureTurnGltf().toFile(), new ImportSettings(1f, false, false, true, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        Clip clip = result.clips().get(0);
        RootMotionTrack motion = clip.rootMotion();
        assertNotNull(motion);
        assertEquals("Hips", motion.jointName());
        assertEquals(2f, motion.deltaBetween(0f, 1f, false, new Vector3f()).z, 1e-3f, "the travel, in blocks");
        assertEquals(
                (float) Math.PI / 2,
                Math.abs(motion.deltaYawBetween(0f, 1f, false)),
                1e-3f,
                "the quarter turn about the model's up is lifted");

        // and put back: turning the pose's root by a quarter about the model's up
        int hips = result.skeleton().indexOf("Hips");
        LocalPose pose = poseAt(result, clip, 0f);
        Quaternionf before = modelRotation(result, pose, hips);
        ClipBinding.bind(clip, result.skeleton()).addRootTurn(pose, (float) Math.PI / 2);
        Quaternionf after = modelRotation(result, pose, hips);
        Quaternionf expected = new Quaternionf().rotationY((float) Math.PI / 2).mul(before);
        assertEquals(
                1f, Math.abs(after.dot(expected)), 1e-4f, "turned about the model's up: " + after + " for " + expected);
    }

    private static Quaternionf modelRotation(ImportResult result, LocalPose pose, int joint) {
        var model = new com.lowdragmc.entitystudio.core.skeleton.ModelPose(
                result.skeleton().jointCount());
        model.computeFrom(result.skeleton(), pose);
        return model.matrix(joint).getUnnormalizedRotation(new Quaternionf());
    }

    /**
     * {@code Armature → Hips}, Mixamo's shape: the Armature turned −90° about X (Z-up to Y-up) and
     * scaled 0.01, the Hips a hundred units up its Z and skinned. The one clip walks the Hips two
     * blocks along the model's +Z (−200 along the Armature's Y) and turns them a quarter about the
     * model's up (the Armature's Z).
     */
    private Path writeArmatureTurnGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(296).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0, around the hips
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0.3f).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(1.3f).putFloat(0);
        // JOINTS_0 @36: every vertex on Hips (joint 1)
        buffer.put(new byte[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (+2 bytes padding)
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse binds @104
        org.joml.Matrix4f armature =
                new org.joml.Matrix4f().rotationX((float) Math.toRadians(-90)).scale(0.01f);
        org.joml.Matrix4f hips = new org.joml.Matrix4f(armature).translate(0, 0, 100);
        for (org.joml.Matrix4f bind : new org.joml.Matrix4f[] {armature, hips}) {
            for (float value : bind.invert(new org.joml.Matrix4f()).get(new float[16])) {
                buffer.putFloat(value);
            }
        }
        // times @232
        buffer.putFloat(0).putFloat(1);
        // hips translation @240
        buffer.putFloat(0).putFloat(0).putFloat(100);
        buffer.putFloat(0).putFloat(-200).putFloat(100);
        // hips rotation @264: identity -> a quarter about the Armature's Z
        float half = (float) Math.PI / 4;
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat((float) Math.sin(half)).putFloat((float) Math.cos(half));

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        float armatureHalf = (float) Math.toRadians(-90) / 2;
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 2]}],
                  "nodes": [
                    {"name": "Armature", "rotation": [$AX$, 0, 0, $AW$], "scale": [0.01, 0.01, 0.01],
                     "children": [1]},
                    {"name": "Hips", "translation": [0, 0, 100]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [
                    {"name": "turn",
                     "channels": [
                       {"sampler": 0, "target": {"node": 1, "path": "translation"}},
                       {"sampler": 1, "target": {"node": 1, "path": "rotation"}}
                     ],
                     "samplers": [
                       {"input": 5, "interpolation": "LINEAR", "output": 6},
                       {"input": 5, "interpolation": "LINEAR", "output": 7}
                     ]}
                  ],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 1, 0], "max": [0.3, 1.3, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 2, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 264, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 296, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64)
                        .replace("$AX$", String.valueOf((float) Math.sin(armatureHalf)))
                        .replace("$AW$", String.valueOf((float) Math.cos(armatureHalf)));
        Path file = tempDir.resolve("armature_turn.gltf");
        Files.writeString(file, json);
        return file;
    }
}
