package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.function.UnaryOperator;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The physics a glTF file carries ({@code KHR_physics_rigid_bodies} + {@code KHR_implicit_shapes}) read into a physics asset
 * when the import is asked for one — on a hand-written file: Root → Upper → Lower, each a skin joint one up from the last.
 * Upper is a body of 4 kg at half gravity whose box hangs on a child node; Lower a body with a capsule and a hull of a mesh
 * outside the scene; Root has no motion, so its sphere and cylinder make a kinematic body. Lower hangs from Upper by a hinge
 * written on Lower (the extension's frame a on the child), Upper from Root by a slider written on Root.
 */
class KhrPhysicsTest {

    private static final float EPS = 1e-4f;
    private static final ImportSettings ASKED =
            new ImportSettings(1f, false, true, false, 0f).withPhysicsAssetCreated(true);

    @TempDir
    Path folder;

    private static final String NODES =
            """
              "nodes": [
                {"name": "Root", "children": [1, 4],
                 "extensions": {"KHR_physics_rigid_bodies": {"collider": {"geometry": {"shape": 2}}}}},
                {"name": "Upper", "translation": [0, 1, 0], "children": [2, 3, 5],
                 "extensions": {"KHR_physics_rigid_bodies": {"motion": {"mass": 4, "gravityFactor": 0.5}}}},
                {"name": "UpperShape", "translation": [0, 0.5, 0],
                 "extensions": {"KHR_physics_rigid_bodies": {"collider": {"geometry": {"shape": 0}}}}},
                {"name": "UpperPivot", "translation": [0, 1, 0]},
                {"name": "RootPivot", "translation": [0, 1, 0],
                 "extensions": {"KHR_physics_rigid_bodies": {"collider": {"geometry": {"shape": 3}},
                                                             "joint": {"connectedNode": 1, "joint": 1}}}},
                {"name": "Lower", "translation": [0, 1, 0], "children": [7],
                 "extensions": {"KHR_physics_rigid_bodies": {"motion": {}, "collider": {"geometry": {"shape": 1}},
                                                             "joint": {"connectedNode": 3, "joint": 0}}}},
                {"name": "MeshNode", "mesh": 0, "skin": 0},
                {"name": "LowerHull", "translation": [0, 0.2, 0],
                 "extensions": {"KHR_physics_rigid_bodies": {"collider": {"geometry": {"node": 8, "convexHull": true}}}}},
                {"name": "HullSource", "mesh": 1}
              ],
            """;

    private static final String EXTENSIONS =
            """
              "extensionsUsed": ["KHR_physics_rigid_bodies", "KHR_implicit_shapes"],
              "extensions": {
                "KHR_implicit_shapes": {"shapes": [
                  {"type": "box", "box": {"size": [0.2, 1, 0.4]}},
                  {"type": "capsule", "capsule": {"height": 0.6, "radiusTop": 0.1, "radiusBottom": 0.1}},
                  {"type": "sphere", "sphere": {"radius": 0.25}},
                  {"type": "cylinder", "cylinder": {"height": 0.4, "radiusTop": 0.1, "radiusBottom": 0.2}},
                  {"type": "plane", "plane": {}}
                ]},
                "KHR_physics_rigid_bodies": {"physicsJoints": [
                  {"limits": [{"linearAxes": [0, 1, 2], "max": 0},
                              {"angularAxes": [1], "min": -0.5, "max": 1.0},
                              {"angularAxes": [0, 2], "max": 0}],
                   "drives": [{"type": "angular", "mode": "force", "axis": 1, "stiffness": 50, "damping": 5,
                               "positionTarget": 0.2, "velocityTarget": 0}]},
                  {"limits": [{"linearAxes": [0], "min": 0.1, "max": 0.3, "stiffness": 100, "damping": 2},
                              {"linearAxes": [1, 2], "max": 0}]}
                ]}
              },
            """;

    private Path write(UnaryOperator<String> edit) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(344).order(ByteOrder.LITTLE_ENDIAN);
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
        // indices @96
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse binds @104: each joint one up from the last
        for (int joint = 0; joint < 3; joint++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(-joint).putFloat(0).putFloat(1);
        }
        // the hull's tetrahedron @296
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1);
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 6]}],
                $NODES$
                $EXTENSIONS$
                  "skins": [{"joints": [0, 1, 5], "inverseBindMatrices": 4}],
                  "meshes": [
                    {"primitives": [{"attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2}, "indices": 3}]},
                    {"primitives": [{"attributes": {"POSITION": 5}}]}
                  ],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3", "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 3, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 4, "type": "VEC3", "min": [0, 0, 0], "max": [1, 1, 1]}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 192},
                    {"buffer": 0, "byteOffset": 296, "byteLength": 48}
                  ],
                  "buffers": [{"byteLength": 344, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$NODES$", NODES)
                        .replace("$EXTENSIONS$", EXTENSIONS)
                        .replace("$B64$", Base64.getEncoder().encodeToString(buffer.array()));
        Path file = folder.resolve("physics.gltf");
        Files.writeString(file, edit.apply(json));
        return file;
    }

    private static String mustReplace(String json, String from, String to) {
        if (!json.contains(from)) {
            throw new IllegalStateException("fixture edit found nothing to replace: " + from);
        }
        return json.replace(from, to);
    }

    private ImportResult imported(ImportSettings settings) throws IOException {
        return imported(settings, json -> json);
    }

    private ImportResult imported(ImportSettings settings, UnaryOperator<String> edit) throws IOException {
        ImportResult result = new GltfImporter().importModel(write(edit).toFile(), settings);
        assertTrue(result.success(), "issues: " + result.issues());
        return result;
    }

    private static boolean reported(ImportResult result, String code) {
        return result.issues().stream().anyMatch(issue -> issue.code().equals(code));
    }

    @Test
    void notAskedForNothingIsReadOrSaid() throws IOException {
        ImportResult result = imported(new ImportSettings(1f, false, true, false, 0f));
        assertNull(result.physics());
        assertNull(ImportPhysics.withPhysics(result, ImportSettings.DEFAULT).physics());
        assertTrue(
                result.issues().stream().noneMatch(issue -> issue.code().startsWith("physics_")),
                "nothing reported about physics not made: " + result.issues());
    }

    @Test
    void askedTheFilesOwnIsKeptRatherThanFitted() throws IOException {
        ImportResult read = imported(ASKED);
        assertNotNull(read.physics());
        ImportResult kept = ImportPhysics.withPhysics(read, ASKED);
        assertSame(read.physics(), kept.physics(), "the file's, not a fitted one");
        assertTrue(
                reported(kept, "physics_from_file") && !reported(kept, "physics_fitted"), "said so: " + kept.issues());
        assertNull(ImportPhysics.withPhysics(read, ImportSettings.DEFAULT).physics(), "dropped when not asked");
    }

    @Test
    void withNoPhysicsInTheFileTheImporterHasNone() throws IOException {
        // the same data under an extension nobody reads
        ImportResult plain = imported(ASKED, json -> mustReplace(json, "KHR_physics_rigid_bodies", "EXT_unread"));
        assertNull(plain.physics(), "left to the fit");
        assertTrue(
                plain.issues().stream().noneMatch(issue -> issue.code().startsWith("physics_")), "" + plain.issues());
    }

    @Test
    void bodiesAreItsMotionsAndAKinematicOneForColliders() throws IOException {
        PhysicsAsset asset = imported(ASKED).physics();
        assertNotNull(asset);
        assertEquals(
                List.of("Upper", "Lower", "Root"),
                asset.bodies.stream().map(body -> body.bone).toList());

        PhysicsBody upper = asset.body("Upper");
        assertEquals(PhysicsType.DEFAULT, upper.physicsType, "simulated as the asset's other bodies are");
        assertTrue(upper.overrideMass);
        assertEquals(4, upper.massKg, EPS);
        assertEquals(0.5f, upper.gravityScale, EPS);
        assertEquals(1, upper.shapes.size());
        PhysicsShape box = upper.shapes.getFirst();
        assertEquals(PhysicsShape.Kind.BOX, box.kind);
        assertVector(new Vector3f(0.1f, 0.5f, 0.2f), box.halfExtents, "the box's size halved");
        assertVector(new Vector3f(0, 0.5f, 0), box.center, "where its child node holds it");

        PhysicsBody lower = asset.body("Lower");
        assertEquals(PhysicsType.DEFAULT, lower.physicsType);
        assertFalse(lower.overrideMass, "no mass written: from its shapes");
        PhysicsShape capsule = lower.shapes.getFirst();
        assertEquals(PhysicsShape.Kind.CAPSULE, capsule.kind);
        assertEquals(0.1f, capsule.radius, EPS);
        assertEquals(0.3f, capsule.halfHeight, EPS, "between the capping spheres' centres, halved");
        PhysicsShape hull = lower.shapes.get(1);
        assertEquals(PhysicsShape.Kind.CONVEX, hull.kind, "the mesh outside the scene, as a hull");
        assertBounds(hull, new Vector3f(0, 0.2f, 0), new Vector3f(1, 1.2f, 1));

        PhysicsBody root = asset.body("Root");
        assertEquals(PhysicsType.KINEMATIC, root.physicsType, "colliders with no motion follow the animation");
        assertEquals(2, root.shapes.size());
        assertEquals(PhysicsShape.Kind.SPHERE, root.shapes.getFirst().kind);
        assertEquals(0.25f, root.shapes.getFirst().radius, EPS);
        PhysicsShape cylinder = root.shapes.get(1);
        assertEquals(PhysicsShape.Kind.CONVEX, cylinder.kind, "a cylinder is a hull");
        assertBounds(cylinder, new Vector3f(-0.2f, 0.8f, -0.2f), new Vector3f(0.2f, 1.2f, 0.2f));
    }

    @Test
    void aHingeWrittenOnTheChildIsTurnedAround() throws IOException {
        PhysicsAsset asset = imported(ASKED).physics();
        assertNotNull(asset);
        PhysicsConstraint hinge = asset.constraintBetween("Lower", "Upper");
        assertNotNull(hinge);
        assertEquals("Upper", hinge.parentBone, "the parent is the body higher in the skeleton");
        assertEquals("Lower", hinge.childBone);
        assertVector(new Vector3f(0, 1, 0), hinge.parentPosition, "at UpperPivot, in Upper's space");
        assertVector(new Vector3f(), hinge.childPosition, "at Lower");
        // the hinge turns about the file's Y: the constraint's twist axis (its X) is turned onto it
        assertVector(new Vector3f(0, 1, 0), hinge.parentRotation.transform(new Vector3f(1, 0, 0)), "twist axis");
        assertVector(new Vector3f(0, 1, 0), hinge.childRotation.transform(new Vector3f(1, 0, 0)), "twist axis");

        ConstraintProfile p = hinge.profile;
        assertEquals(JointMotion.LOCKED, p.linearXMotion);
        assertEquals(JointMotion.LOCKED, p.linearYMotion);
        assertEquals(JointMotion.LOCKED, p.linearZMotion);
        assertEquals(JointMotion.LIMITED, p.twistMotion);
        // written from Lower to Upper as -0.5 to 1 radian: from Upper to Lower it is -1 to 0.5
        assertEquals((float) Math.toDegrees(-1.0), p.lowerTwistLimit, 1e-3f);
        assertEquals((float) Math.toDegrees(0.5), p.upperTwistLimit, 1e-3f);
        assertEquals(JointMotion.LOCKED, p.swing1Motion, "the cone of nothing around the hinge");
        assertEquals(JointMotion.LOCKED, p.swing2Motion);
        assertEquals(SwingShape.ELLIPSE, p.swingShape);
        assertTrue(p.disableCollision, "joined bodies do not collide unless the file says so");

        assertEquals(AngularDriveMode.TWIST_AND_SWING, p.angularDriveMode);
        assertTrue(p.twistDrive.positionDrive && p.twistDrive.velocityDrive);
        assertEquals(SpringSetting.Mode.PHYSICAL, p.twistDrive.spring.mode, "a force drive is in physical units");
        assertEquals(50, p.twistDrive.spring.stiffness, EPS);
        assertEquals(5, p.twistDrive.spring.damping, EPS);
        Quaternionf target = new Quaternionf().rotationX(-0.2f);
        assertTrue(p.orientationTarget.equals(target, EPS), "turned around too: " + p.orientationTarget);
        assertFalse(p.swingDrive.isOn());
    }

    @Test
    void anUnevenSlideIsCentredOnTheParentsAnchor() throws IOException {
        PhysicsAsset asset = imported(ASKED).physics();
        assertNotNull(asset);
        PhysicsConstraint slider = asset.constraintBetween("Upper", "Root");
        assertNotNull(slider);
        assertEquals("Root", slider.parentBone);
        ConstraintProfile p = slider.profile;
        assertEquals(JointMotion.LIMITED, p.linearXMotion);
        assertEquals(JointMotion.LOCKED, p.linearYMotion);
        assertEquals(JointMotion.LOCKED, p.linearZMotion);
        // 0.1 to 0.3 along X: ±0.1 about an anchor moved 0.2 along X
        assertEquals(0.1f, p.linearLimit, EPS);
        assertVector(new Vector3f(0.2f, 1, 0), slider.parentPosition, "RootPivot, moved to the range's middle");
        assertTrue(p.linearLimitSettings.soft);
        assertEquals(100, p.linearLimitSettings.spring.stiffness, EPS);
        assertEquals(2, p.linearLimitSettings.spring.damping, EPS);
        assertEquals(JointMotion.FREE, p.twistMotion, "no angular limit: free");
        assertEquals(JointMotion.FREE, p.swing1Motion);
        assertEquals(JointMotion.FREE, p.swing2Motion);
    }

    @Test
    void onlyWhatAConstraintHoldsApproximatelyIsSaidToBe() throws IOException {
        assertFalse(reported(imported(ASKED), "physics_joint_approximated"), "the hinge and the slide are exact");
        // the slide's line becomes a cylinder of 0.1 around it: one distance cannot be both
        ImportResult cylinder = imported(
                ASKED,
                json -> mustReplace(
                        json, "{\"linearAxes\": [1, 2], \"max\": 0}", "{\"linearAxes\": [1, 2], \"max\": 0.1}"));
        assertTrue(reported(cylinder, "physics_joint_approximated"), "" + cylinder.issues());
        assertEquals(JointMotion.LIMITED, cylinder.physics().constraintBetween("Upper", "Root").profile.linearYMotion);
    }

    @Test
    void theImportScaleReachesItsSizesAndDistances() throws IOException {
        PhysicsAsset asset = imported(new ImportSettings(2f, false, true, false, 0f).withPhysicsAssetCreated(true))
                .physics();
        assertNotNull(asset);
        PhysicsShape box = asset.body("Upper").shapes.getFirst();
        assertVector(new Vector3f(0.2f, 1, 0.4f), box.halfExtents, "twice the size");
        assertVector(new Vector3f(0, 1, 0), box.center, "twice as far");
        assertEquals(0.5f, asset.body("Root").shapes.getFirst().radius, EPS);
        PhysicsConstraint slider = asset.constraintBetween("Upper", "Root");
        assertEquals(0.2f, slider.profile.linearLimit, EPS);
        assertVector(new Vector3f(0.4f, 2, 0), slider.parentPosition, "anchor and its move both scaled");
        assertEquals(
                50, slider.profile.linearLimitSettings.spring.stiffness, EPS, "N per metre is half that per block");
        assertEquals(
                100,
                asset.constraintBetween("Lower", "Upper").profile.twistDrive.spring.stiffness,
                EPS,
                "N·m twice as many N·blocks");
    }

    @Test
    void aLinearDriveAimsFromTheMovedAnchor() throws IOException {
        UnaryOperator<String> driven = json -> mustReplace(
                json,
                "{\"linearAxes\": [1, 2], \"max\": 0}]}",
                "{\"linearAxes\": [1, 2], \"max\": 0}], \"drives\": [{\"type\": \"linear\", \"mode\": \"force\", "
                        + "\"axis\": 0, \"positionTarget\": 0.25, \"stiffness\": 10, \"maxForce\": 30}]}");
        ConstraintProfile p = imported(ASKED, driven).physics().constraintBetween("Upper", "Root").profile;
        assertTrue(p.linearDriveX.positionDrive && !p.linearDriveX.velocityDrive);
        assertEquals(10, p.linearDriveX.spring.stiffness, EPS);
        assertEquals(30, p.linearDriveX.maxForce, EPS);
        // 0.25 from RootPivot is 0.05 past the anchor, which sits at the range's middle
        assertEquals(0.05f, p.linearPositionTarget.x, EPS);
        ConstraintProfile twice = imported(
                        new ImportSettings(2f, false, true, false, 0f).withPhysicsAssetCreated(true), driven)
                .physics()
                .constraintBetween("Upper", "Root")
                .profile;
        assertEquals(0.1f, twice.linearPositionTarget.x, EPS);
        assertEquals(5, twice.linearDriveX.spring.stiffness, EPS);
    }

    @Test
    void aRangeWrittenOnTheChildIsTurnedAround() throws IOException {
        // UpperPivot sits 0.1 to 0.3 above Lower, so Lower's anchor is 0.1 to 0.3 below Upper's
        PhysicsConstraint hinge = imported(
                        ASKED,
                        json -> mustReplace(
                                json,
                                "{\"linearAxes\": [0, 1, 2], \"max\": 0},",
                                "{\"linearAxes\": [1], \"min\": 0.1, \"max\": 0.3}, {\"linearAxes\": [0, 2], \"max\": 0},"))
                .physics()
                .constraintBetween("Lower", "Upper");
        ConstraintProfile p = hinge.profile;
        assertEquals(JointMotion.LIMITED, p.linearXMotion, "the twist axis is the file's Y");
        assertEquals(JointMotion.LOCKED, p.linearYMotion);
        assertEquals(JointMotion.LOCKED, p.linearZMotion);
        assertEquals(0.1f, p.linearLimit, EPS);
        assertVector(new Vector3f(0, 0.8f, 0), hinge.parentPosition, "moved down to the range's middle");
    }

    @Test
    void aMirroredColliderKeepsItsTurn() throws IOException {
        PhysicsShape box = imported(
                        ASKED,
                        json -> mustReplace(
                                json,
                                "{\"name\": \"UpperShape\", \"translation\": [0, 0.5, 0],",
                                "{\"name\": \"UpperShape\", \"translation\": [0, 0.5, 0], \"rotation\": [0, 0, 0.38268343, 0.92387953], "
                                        + "\"scale\": [-1, 1, 1],"))
                .physics()
                .body("Upper")
                .shapes
                .getFirst();
        assertTrue(new Quaternionf().rotationZ((float) Math.PI / 4).equals(box.rotation, EPS), "" + box.rotation);
        assertVector(new Vector3f(0.1f, 0.5f, 0.2f), box.halfExtents, "the scale's size, as the extension has it");
    }

    @Test
    void aColliderFlatAlongAnAxisIsLeftOut() throws IOException {
        ImportResult result = imported(
                ASKED,
                json -> mustReplace(
                        json,
                        "{\"name\": \"UpperShape\", \"translation\": [0, 0.5, 0],",
                        "{\"name\": \"UpperShape\", \"translation\": [0, 0.5, 0], \"scale\": [1, 0, 1],"));
        assertTrue(reported(result, "physics_shape_flat"), "" + result.issues());
        assertNull(result.physics().body("Upper"), "its one shape gone, the body with it");
    }

    @Test
    void aNodeIndexOutOfRangeFallsBackToTheMesh() throws IOException {
        PhysicsAsset asset = imported(
                        ASKED,
                        json -> mustReplace(
                                json,
                                "{\"node\": 8, \"convexHull\": true}",
                                "{\"node\": 99, \"mesh\": 1, \"convexHull\": true}"))
                .physics();
        PhysicsShape hull = asset.body("Lower").shapes.get(1);
        assertEquals(PhysicsShape.Kind.CONVEX, hull.kind, "the mesh by index, as Blender writes it");
        assertBounds(hull, new Vector3f(0, 0.2f, 0), new Vector3f(1, 1.2f, 1));
    }

    @Test
    void whatAJointCannotJoinIsLeftOutAndSaid() throws IOException {
        ImportResult result = imported(
                ASKED,
                json -> mustReplace(
                        mustReplace(
                                mustReplace(
                                        json,
                                        "{\"collider\": {\"geometry\": {\"shape\": 2}}}",
                                        "{\"collider\": {\"geometry\": {\"shape\": 2}}, \"joint\": {\"connectedNode\": 1, \"joint\": 1}}"),
                                "{\"collider\": {\"geometry\": {\"shape\": 0}}}",
                                "{\"motion\": {\"mass\": 1}, \"collider\": {\"geometry\": {\"shape\": 0}}, "
                                        + "\"joint\": {\"connectedNode\": 8, \"joint\": 1}}"),
                        "{\"collider\": {\"geometry\": {\"node\": 8, \"convexHull\": true}}}",
                        "{\"collider\": {\"geometry\": {\"node\": 8, \"convexHull\": true}}, "
                                + "\"joint\": {\"connectedNode\": 5, \"joint\": 1}}"));
        assertTrue(reported(result, "physics_bodies_merged"), "a second motion on Upper: " + result.issues());
        assertTrue(reported(result, "physics_joint_to_world"), "an end outside the skeleton");
        assertTrue(reported(result, "physics_joint_self"), "Lower to Lower");
        assertTrue(reported(result, "physics_joint_twice"), "Root to Upper twice");
        assertEquals(2, result.physics().constraints.size());
        assertEquals(4, result.physics().body("Upper").massKg, EPS, "the first motion's");
    }

    @Test
    void whatAPhysicsAssetCannotHoldIsLeftOutAndSaid() throws IOException {
        ImportResult result = imported(
                ASKED,
                json -> mustReplace(
                        mustReplace(
                                mustReplace(
                                        json,
                                        "\"scenes\": [{\"nodes\": [0, 6]}]",
                                        "\"scenes\": [{\"nodes\": [0, 6, 9]}]"),
                                "{\"name\": \"UpperPivot\", \"translation\": [0, 1, 0]}",
                                "{\"name\": \"UpperPivot\", \"translation\": [0, 1, 0], \"extensions\": {\"KHR_physics_rigid_bodies\": "
                                        + "{\"collider\": {\"geometry\": {\"shape\": 4}}, \"trigger\": {\"geometry\": {\"shape\": 2}}}}}"),
                        "{\"name\": \"HullSource\", \"mesh\": 1}",
                        "{\"name\": \"HullSource\", \"mesh\": 1},\n"
                                + "{\"name\": \"Ground\", \"extensions\": {\"KHR_physics_rigid_bodies\": "
                                + "{\"collider\": {\"geometry\": {\"shape\": 0}}}}}"));
        assertNotNull(result.physics(), "the rest is still read");
        assertTrue(reported(result, "physics_plane"), "a plane: " + result.issues());
        assertTrue(reported(result, "physics_trigger"), "a trigger");
        assertTrue(reported(result, "physics_collider_off_skeleton"), "a collider beside the skeleton");
        assertEquals(1, result.physics().body("Upper").shapes.size(), "the plane did not land on Upper");
    }

    private static void assertVector(Vector3f expected, Vector3f actual, String what) {
        assertTrue(expected.equals(actual, EPS), what + ": expected " + expected + " but was " + actual);
    }

    /** The hull's corners in its bone's space span {@code min}..{@code max}. */
    private static void assertBounds(PhysicsShape hull, Vector3f min, Vector3f max) {
        Vector3f low = new Vector3f(Float.MAX_VALUE), high = new Vector3f(-Float.MAX_VALUE), v = new Vector3f();
        for (int i = 0; i + 2 < hull.convexPoints.length; i += 3) {
            hull.rotation
                    .transform(v.set(hull.convexPoints[i], hull.convexPoints[i + 1], hull.convexPoints[i + 2]))
                    .add(hull.center);
            low.min(v);
            high.max(v);
        }
        assertVector(min, low, "lowest corner");
        assertVector(max, high, "highest corner");
    }
}
