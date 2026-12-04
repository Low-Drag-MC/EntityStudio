package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.entitystudio.core.physics.gen.ShapeFitter;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import de.javagl.jgltf.model.AccessorModel;
import de.javagl.jgltf.model.GltfModel;
import de.javagl.jgltf.model.MeshModel;
import de.javagl.jgltf.model.MeshPrimitiveModel;
import de.javagl.jgltf.model.NodeModel;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The physics a glTF file carries (doc 56 §29): {@code KHR_physics_rigid_bodies} with {@code KHR_implicit_shapes}, read
 * into a physics asset on the import's skeleton.
 *
 * <p>A motion is a body on the joint at or above its node. A collider joins the motion at or above it; with none it is
 * a kinematic body on its joint, which the animation moves as the extension has an animated static collider move. A
 * joint is a constraint between the bodies holding its two nodes, the one higher in the skeleton its parent. What a
 * physics asset cannot hold is left out and reported; what it holds only approximately is reported too.
 */
final class KhrPhysics {

    static final String RIGID_BODIES = "KHR_physics_rigid_bodies";
    static final String IMPLICIT_SHAPES = "KHR_implicit_shapes";
    /** Corners of a hull made for a cylinder, a tapered capsule or a mesh */
    private static final int HULL_VERTICES = 32;

    private static final int ROUND = 16;
    private static final float EPSILON = 1e-5f;

    private final GltfImporter.Conversion c;
    private final List<NodeModel> nodes;
    private final List<?> shapes;
    private final List<?> jointDescriptions;
    private final PhysicsAsset asset = new PhysicsAsset();
    /** Each motion node's body; null for one that was left out, so its colliders are not handed to a body above it */
    private final Map<NodeModel, PhysicsBody> motions = new IdentityHashMap<>();

    private KhrPhysics(GltfImporter.Conversion c) {
        this.c = c;
        this.nodes = c.model.getNodeModels();
        Map<?, ?> document = extension(c.model.getExtensions(), RIGID_BODIES);
        Map<?, ?> implicit = extension(c.model.getExtensions(), IMPLICIT_SHAPES);
        this.shapes = list(implicit == null ? null : implicit.get("shapes"));
        this.jointDescriptions = list(document == null ? null : document.get("physicsJoints"));
    }

    /** The nodes carrying a body the file's physics moves. */
    static Set<NodeModel> bodies(GltfModel model) {
        Set<NodeModel> out = new HashSet<>();
        for (NodeModel node : model.getNodeModels()) {
            Map<?, ?> physics = extension(node.getExtensions(), RIGID_BODIES);
            if (physics != null && physics.get("motion") != null) {
                out.add(node);
            }
        }
        return out;
    }

    /** The file's physics as a physics asset; null when it carries none, or none of it lands on the skeleton. */
    @Nullable
    static PhysicsAsset read(GltfImporter.Conversion c) {
        List<NodeModel> carrying = new ArrayList<>();
        for (NodeModel node : c.model.getNodeModels()) {
            if (extension(node.getExtensions(), RIGID_BODIES) != null) {
                carrying.add(node);
            }
        }
        if (carrying.isEmpty()) {
            return null;
        }
        if (c.skeleton == null) {
            c.issues.add(ImportIssue.warning(
                    "physics_no_skeleton",
                    "The file's physics (" + RIGID_BODIES
                            + ") hangs its bodies on a skeleton, and this model has none; it was left out."));
            return null;
        }
        return new KhrPhysics(c).build(carrying);
    }

    @Nullable
    private PhysicsAsset build(List<NodeModel> carrying) {
        for (NodeModel node : carrying) {
            Map<?, ?> motion = map(of(node).get("motion"));
            if (motion != null) {
                addMotion(node, motion);
            }
        }
        for (NodeModel node : carrying) {
            Map<?, ?> collider = map(of(node).get("collider"));
            if (collider != null) {
                addCollider(node, collider);
            }
            if (of(node).get("trigger") != null) {
                info("physics_trigger", "Triggers are not part of a physics asset; " + name(node) + "'s was left out.");
            }
        }
        asset.bodies.removeIf(body -> {
            if (body.shapes.isEmpty()) {
                warn("physics_body_no_shape", "The body on bone " + body.bone + " has no collider; it was left out.");
                return true;
            }
            return false;
        });
        for (NodeModel node : carrying) {
            Map<?, ?> joint = map(of(node).get("joint"));
            if (joint != null) {
                addJoint(node, joint);
            }
        }
        if (asset.bodies.isEmpty()) {
            warn("physics_none_on_skeleton", "None of the file's physics has a body with a collider on the skeleton.");
            return null;
        }
        info(
                "physics_from_file",
                "The physics asset is the file's own: " + asset.bodies.size() + " bodies, " + asset.constraints.size()
                        + " constraints.");
        return asset;
    }

    // ---- bodies -------------------------------------------------------------------------

    private void addMotion(NodeModel node, Map<?, ?> motion) {
        NodeModel joint = c.jointAtOrAbove(node);
        if (joint == null) {
            warn(
                    "physics_body_off_skeleton",
                    "Body " + name(node) + " is not on or under a joint of the skeleton; " + "it was left out.");
            motions.put(node, null);
            return;
        }
        String bone = c.nodeNames.get(joint);
        PhysicsBody body = asset.body(bone);
        if (body != null) {
            warn("physics_bodies_merged", "More than one body is on bone " + bone + "; they are one body there.");
            motions.put(node, body);
            return;
        }
        body = new PhysicsBody(bone);
        if (bool(motion.get("isKinematic"))) {
            body.physicsType = PhysicsType.KINEMATIC;
        }
        Float mass = number(motion.get("mass"));
        if (mass != null) {
            if (mass > 0) {
                body.overrideMass = true;
                body.massKg = mass;
            } else {
                // the extension's infinite mass
                body.physicsType = PhysicsType.KINEMATIC;
            }
        }
        Float gravity = number(motion.get("gravityFactor"));
        if (gravity != null) {
            body.gravityScale = gravity;
        }
        if (motion.containsKey("centerOfMass")
                || motion.containsKey("inertiaDiagonal")
                || motion.containsKey("inertiaOrientation")) {
            info(
                    "physics_inertia",
                    "A body's centre of mass and inertia come from its shapes; the file's were left out.");
        }
        if (nonZero(motion.get("linearVelocity")) || nonZero(motion.get("angularVelocity"))) {
            info("physics_velocity", "A body starts at rest; the file's starting velocities were left out.");
        }
        asset.bodies.add(body);
        motions.put(node, body);
    }

    private void addCollider(NodeModel node, Map<?, ?> collider) {
        PhysicsBody body;
        NodeModel motion = motionAtOrAbove(node);
        if (motion != null) {
            body = motions.get(motion);
            if (body == null) {
                return;
            }
        } else {
            NodeModel joint = c.jointAtOrAbove(node);
            if (joint == null) {
                warn(
                        "physics_collider_off_skeleton",
                        "Collider " + name(node)
                                + " has no body and is not under a joint of the skeleton; it was left out.");
                return;
            }
            String bone = c.nodeNames.get(joint);
            body = asset.body(bone);
            if (body == null) {
                body = new PhysicsBody(bone);
                body.physicsType = PhysicsType.KINEMATIC;
                asset.bodies.add(body);
            } else if (body.physicsType != PhysicsType.KINEMATIC) {
                warn(
                        "physics_static_merged",
                        "Collider " + name(node) + " has no body; it joined the body on bone " + bone
                                + ", which moves.");
            }
        }
        body.shapes.addAll(shapesOf(node, collider, body.bone));
        if (collider.containsKey("physicsMaterial")) {
            info(
                    "physics_material",
                    "Friction and bounce come from a body's physical material; the file's physics "
                            + "materials were left out.");
        }
        if (collider.containsKey("collisionFilter")) {
            info(
                    "physics_filter",
                    "Which bodies collide is set in the physics asset; the file's collision filters were "
                            + "left out.");
        }
    }

    @Nullable
    private NodeModel motionAtOrAbove(NodeModel node) {
        for (NodeModel walk = node; walk != null; walk = c.parentOf.get(walk)) {
            if (motions.containsKey(walk)) {
                return walk;
            }
        }
        return null;
    }

    // ---- shapes -------------------------------------------------------------------------

    private List<PhysicsShape> shapesOf(NodeModel node, Map<?, ?> collider, String bone) {
        Map<?, ?> geometry = map(collider.get("geometry"));
        // early drafts of the extension put the shape on the collider itself
        Integer shape = integer(geometry != null ? geometry.get("shape") : collider.get("shape"));
        Integer meshNode = geometry == null ? null : integer(geometry.get("node"));
        Matrix4f inBone = boneFromModel(bone).mul(c.staticBakeMatrix(node));
        Vector3f scale = inBone.getScale(new Vector3f());
        if (scale.x < EPSILON && scale.y < EPSILON && scale.z < EPSILON) {
            // the extension: a shape on a node scaled to nothing is switched off
            return List.of();
        }
        if (shape != null) {
            PhysicsShape made = implicit(shape, inBone, node);
            return made == null ? List.of() : List.of(made);
        }
        // the Blender exporter writes an earlier draft's mesh index, in the collider's own node
        Integer mesh = geometry == null ? null : integer(geometry.get("mesh"));
        List<MeshModel> meshes = c.model.getMeshModels();
        boolean byNode = meshNode != null && meshNode >= 0 && meshNode < nodes.size();
        if (byNode || mesh != null && mesh >= 0 && mesh < meshes.size()) {
            if (!bool(geometry.get("convexHull"))) {
                info("physics_mesh_hull", "A physics asset's shapes are convex; mesh colliders were made their hulls.");
            }
            PhysicsShape made = byNode
                    ? meshHull(nodes.get(meshNode), inBone, node)
                    : hullOf(
                            points(List.of(meshes.get(mesh)), inBone, new FloatArrayList())
                                    .toFloatArray(),
                            node);
            return made == null ? List.of() : List.of(made);
        }
        warn("physics_collider_empty", "Collider " + name(node) + " names no shape; it was left out.");
        return List.of();
    }

    @Nullable
    private PhysicsShape implicit(int index, Matrix4f inBone, NodeModel node) {
        Map<?, ?> shape = index >= 0 && index < shapes.size() ? map(shapes.get(index)) : null;
        String type = shape == null ? null : string(shape.get("type"));
        if (type == null) {
            warn(
                    "physics_shape_missing",
                    "Collider " + name(node) + " names shape " + index + ", which the file's " + IMPLICIT_SHAPES
                            + " does not have; it was left out.");
            return null;
        }
        Map<?, ?> p = map(shape.get(type));
        if (p == null) {
            p = Map.of();
        }
        Vector3f t = inBone.getTranslation(new Vector3f());
        Quaternionf r = turnOf(inBone);
        Vector3f s = inBone.getScale(new Vector3f());
        if (r == null) {
            warn(
                    "physics_shape_flat",
                    "Collider " + name(node) + " is scaled to nothing along an axis; it was left out.");
            return null;
        }
        switch (type) {
            case "sphere" -> {
                if (Math.abs(s.x - s.y) > EPSILON * 10 || Math.abs(s.y - s.z) > EPSILON * 10) {
                    warn(
                            "physics_sphere_scaled",
                            "A sphere scaled unevenly is an ellipsoid; it was made a sphere as wide "
                                    + "as its widest.");
                }
                return PhysicsShape.sphere(size(numberOr(p.get("radius"), 0.5f) * Math.max(s.x, Math.max(s.y, s.z))))
                        .at(t.x, t.y, t.z);
            }
            case "box" -> {
                List<?> size = list(p.get("size"));
                float x = size.size() == 3 ? numberOr(size.get(0), 1) : 1;
                float y = size.size() == 3 ? numberOr(size.get(1), 1) : 1;
                float z = size.size() == 3 ? numberOr(size.get(2), 1) : 1;
                return PhysicsShape.box(size(x / 2 * s.x), size(y / 2 * s.y), size(z / 2 * s.z))
                        .at(t.x, t.y, t.z)
                        .turned(r);
            }
            case "capsule" -> {
                float height = numberOr(p.get("height"), 0.5f);
                float top = numberOr(p.get("radiusTop"), 0.25f), bottom = numberOr(p.get("radiusBottom"), 0.25f);
                boolean round = Math.abs(s.x - s.z) <= EPSILON * 10;
                if (Math.abs(top - bottom) <= EPSILON && round) {
                    return PhysicsShape.capsule(size(top * s.x), height / 2 * s.y)
                            .at(t.x, t.y, t.z)
                            .turned(r);
                }
                info("physics_shape_hull", "Tapered capsules and cylinders were made hulls.");
                return hull(capsulePoints(height, top, bottom), inBone, node);
            }
            case "cylinder" -> {
                info("physics_shape_hull", "Tapered capsules and cylinders were made hulls.");
                return hull(
                        cylinderPoints(
                                numberOr(p.get("height"), 0.5f),
                                numberOr(p.get("radiusTop"), 0.25f),
                                numberOr(p.get("radiusBottom"), 0.25f)),
                        inBone,
                        node);
            }
            case "plane" -> {
                warn("physics_plane", "A plane is not a body's shape; " + name(node) + "'s was left out.");
                return null;
            }
            default -> {
                warn(
                        "physics_shape_unknown",
                        "Shape type " + type + " is not one this import knows; " + name(node) + "'s was left out.");
                return null;
            }
        }
    }

    /** Along local Y, the top sphere's centre at +height / 2, each sphere sampled */
    private static float[] capsulePoints(float height, float top, float bottom) {
        FloatArrayList points = new FloatArrayList();
        for (int end = 0; end < 2; end++) {
            float radius = end == 0 ? top : bottom, y = end == 0 ? height / 2 : -height / 2;
            for (int ring = 0; ring <= ROUND / 2; ring++) {
                double latitude = Math.PI * ring / (ROUND / 2) - Math.PI / 2;
                for (int i = 0; i < ROUND; i++) {
                    double longitude = 2 * Math.PI * i / ROUND;
                    points.add((float) (radius * Math.cos(latitude) * Math.cos(longitude)));
                    points.add((float) (y + radius * Math.sin(latitude)));
                    points.add((float) (radius * Math.cos(latitude) * Math.sin(longitude)));
                }
            }
        }
        return points.toFloatArray();
    }

    private static float[] cylinderPoints(float height, float top, float bottom) {
        float[] points = new float[2 * ROUND * 3];
        for (int i = 0; i < ROUND; i++) {
            double angle = 2 * Math.PI * i / ROUND;
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            int at = 6 * i;
            points[at] = top * cos;
            points[at + 1] = height / 2;
            points[at + 2] = top * sin;
            points[at + 3] = bottom * cos;
            points[at + 4] = -height / 2;
            points[at + 5] = bottom * sin;
        }
        return points;
    }

    /**
     * The hull of the meshes on {@code geometry} and under it, as the collider's node holds them. A skinned mesh's vertices
     * are in its skin's space rather than its node's, so one is left out.
     */
    @Nullable
    private PhysicsShape meshHull(NodeModel geometry, Matrix4f inBone, NodeModel node) {
        FloatArrayList points = new FloatArrayList();
        if (Math.abs(c.globalOf(geometry).determinant3x3()) < EPSILON * EPSILON * EPSILON) {
            warn(
                    "physics_shape_flat",
                    "Collider " + name(node) + " is scaled to nothing along an axis; it was left out.");
            return null;
        }
        Matrix4f fromGeometry = AffineInverse.of(c.globalOf(geometry), new Matrix4f());
        List<NodeModel> pending = new ArrayList<>(List.of(geometry));
        while (!pending.isEmpty()) {
            NodeModel at = pending.removeLast();
            pending.addAll(at.getChildren());
            if (at.getMeshModels().isEmpty()) {
                continue;
            }
            if (at.getSkinModel() != null) {
                warn("physics_mesh_skinned", "Mesh collider " + name(node) + " is a skinned mesh; it was left out.");
                return null;
            }
            points(at.getMeshModels(), new Matrix4f(inBone).mul(fromGeometry).mul(c.globalOf(at)), points);
        }
        return hullOf(points.toFloatArray(), node);
    }

    private FloatArrayList points(List<MeshModel> meshes, Matrix4f toPoint, FloatArrayList points) {
        Vector3f v = new Vector3f();
        for (MeshModel mesh : meshes) {
            for (MeshPrimitiveModel primitive : mesh.getMeshPrimitiveModels()) {
                AccessorModel positions = primitive.getAttributes().get("POSITION");
                if (positions == null) {
                    continue;
                }
                float[] read = c.readFloats(positions, 3);
                for (int i = 0; i + 2 < read.length; i += 3) {
                    toPoint.transformPosition(v.set(read[i], read[i + 1], read[i + 2]));
                    points.add(v.x);
                    points.add(v.y);
                    points.add(v.z);
                }
            }
        }
        return points;
    }

    /** The hull of {@code local} points in the collider's node, in the bone's space. */
    @Nullable
    private PhysicsShape hull(float[] local, Matrix4f inBone, NodeModel node) {
        Vector3f v = new Vector3f();
        float[] points = new float[local.length];
        for (int i = 0; i + 2 < local.length; i += 3) {
            inBone.transformPosition(v.set(local[i], local[i + 1], local[i + 2]));
            points[i] = v.x;
            points[i + 1] = v.y;
            points[i + 2] = v.z;
        }
        return hullOf(points, node);
    }

    @Nullable
    private PhysicsShape hullOf(float[] points, NodeModel node) {
        PhysicsShape hull = points.length < 12 ? null : ShapeFitter.hull(points, points.length / 3, HULL_VERTICES);
        if (hull == null) {
            warn("physics_hull_flat", "Collider " + name(node) + " encloses no volume; it was left out.");
        }
        return hull;
    }

    private static float size(float value) {
        return Math.max(value, (float) PhysicsShape.MIN_SIZE);
    }

    // ---- joints -------------------------------------------------------------------------

    private void addJoint(NodeModel node, Map<?, ?> joint) {
        Integer connectedIndex = integer(joint.get("connectedNode"));
        Integer description = integer(joint.get("joint"));
        NodeModel connected = connectedIndex != null && connectedIndex >= 0 && connectedIndex < nodes.size()
                ? nodes.get(connectedIndex)
                : null;
        Map<?, ?> limitsAndDrives = description != null && description >= 0 && description < jointDescriptions.size()
                ? map(jointDescriptions.get(description))
                : null;
        if (connected == null || limitsAndDrives == null) {
            warn(
                    "physics_joint_broken",
                    "Joint " + name(node) + " names no connected node or no joint description; " + "it was left out.");
            return;
        }
        PhysicsBody a = holder(node), b = holder(connected);
        if (a == null || b == null) {
            warn(
                    "physics_joint_to_world",
                    "Joint " + name(node) + " does not join two bodies of the physics asset (an "
                            + "end held by the world, or by a body left out); it was left out.");
            return;
        }
        if (a == b) {
            warn("physics_joint_self", "Joint " + name(node) + " joins a body to itself; it was left out.");
            return;
        }
        int indexA = c.skeleton.indexOf(a.bone), indexB = c.skeleton.indexOf(b.bone);
        // the extension's frame a is the joint's node; the parent is whichever body is higher in the skeleton
        boolean swapped = descends(indexA, indexB);
        PhysicsBody parent = swapped ? b : a, child = swapped ? a : b;
        if (asset.constraintBetween(child.bone, parent.bone) != null) {
            warn(
                    "physics_joint_twice",
                    "Bones " + parent.bone + " and " + child.bone + " are joined twice; the second " + "joint, "
                            + name(node) + ", was left out.");
            return;
        }
        Matrix4f parentFrame = c.staticBakeMatrix(swapped ? connected : node);
        Matrix4f childFrame = c.staticBakeMatrix(swapped ? node : connected);
        Quaternionf parentNodeTurn = turnOf(parentFrame), childNodeTurn = turnOf(childFrame);
        if (parentNodeTurn == null || childNodeTurn == null) {
            warn(
                    "physics_joint_flat",
                    "Joint " + name(node) + " has an end scaled to nothing along an axis; it was " + "left out.");
            return;
        }
        List<?> limits = list(limitsAndDrives.get("limits"));
        List<?> drives = list(limitsAndDrives.get("drives"));
        int twistAxis = twistAxis(limits, drives);
        Quaternionf axes = axesFor(twistAxis);
        PhysicsConstraint constraint = new PhysicsConstraint(child.bone, parent.bone);
        if (asset.constraint(constraint.name) != null) {
            constraint.name = child.bone + "_" + parent.bone;
        }
        ConstraintProfile profile = constraint.profile;
        int parentJoint = swapped ? indexB : indexA;
        float parentScale = scaleOf(c.bindMatrix(parentJoint));
        Vector3f shift = new Vector3f();
        boolean approximated = limits(limits, profile, twistAxis, swapped ? -1 : 1, shift, parentScale);
        approximated |= drives(drives, profile, twistAxis, swapped ? -1 : 1, shift);
        // a mirrored end turns one of its axes around, and the signs measured along it with it
        approximated |= parentFrame.determinant3x3() < 0 || childFrame.determinant3x3() < 0;
        profile.disableCollision = !bool(joint.get("enableCollision"));
        if (approximated) {
            warn(
                    "physics_joint_approximated",
                    "Joint " + name(node) + " limits or drives its bodies in a way a "
                            + "constraint holds only approximately.");
        }

        Quaternionf parentTurn = parentNodeTurn.mul(axes).normalize();
        Quaternionf childTurn = childNodeTurn.mul(axes).normalize();
        Vector3f parentAt = parentFrame.getTranslation(new Vector3f()).add(parentTurn.transform(shift));
        Vector3f childAt = childFrame.getTranslation(new Vector3f());
        inBone(parent.bone, parentAt, parentTurn, constraint.parentPosition, constraint.parentRotation);
        inBone(child.bone, childAt, childTurn, constraint.childPosition, constraint.childRotation);
        asset.constraints.add(constraint);
    }

    /** The body holding a joint's end: the motion at or above it, else a body on its joint; null for the world. */
    @Nullable
    private PhysicsBody holder(NodeModel node) {
        NodeModel motion = motionAtOrAbove(node);
        if (motion != null) {
            PhysicsBody body = motions.get(motion);
            return body != null && asset.bodies.contains(body) ? body : null;
        }
        NodeModel joint = c.jointAtOrAbove(node);
        return joint == null ? null : asset.body(c.nodeNames.get(joint));
    }

    private boolean descends(int joint, int ancestor) {
        for (int walk = c.skeleton.joint(joint).parent();
                walk >= 0;
                walk = c.skeleton.joint(walk).parent()) {
            if (walk == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * The file's axis a constraint's twist turns about (its X, the axis its swing cone is around): the axis a 2D
     * angular limit leaves; else the one a 1D angular limit holds unevenly (only the twist has a lower and an upper);
     * else the one axis an angular drive turns about (the swing drive turns both swings); else the one axis 1D angular
     * limits hold; else X.
     */
    private static int twistAxis(List<?> limits, List<?> drives) {
        int uneven = -1;
        int limited = single(limits, "angularAxes");
        for (Object entry : limits) {
            Map<?, ?> limit = map(entry);
            List<Integer> axes = limit == null ? List.of() : integers(limit.get("angularAxes"));
            if (axes.size() == 2) {
                return 3 - axes.get(0) - axes.get(1);
            }
            if (axes.size() == 1 && uneven < 0) {
                Float min = number(limit.get("min")), max = number(limit.get("max"));
                if (min == null || max == null || Math.abs(min + max) > EPSILON) {
                    uneven = axes.getFirst();
                }
            }
        }
        int driven = single(
                drives.stream()
                        .filter(drive -> map(drive) != null
                                && "angular".equals(string(map(drive).get("type"))))
                        .toList(),
                "axis");
        return uneven >= 0 ? uneven : driven >= 0 ? driven : Math.max(limited, 0);
    }

    /** The one axis {@code entries} name under {@code key} (1D lists or single numbers), or -1 for none or several. */
    private static int single(List<?> entries, String key) {
        int found = -1;
        for (Object entry : entries) {
            Map<?, ?> map = map(entry);
            Object value = map == null ? null : map.get(key);
            List<Integer> axes = value instanceof List<?>
                    ? integers(value)
                    : integer(value) == null ? List.of() : integers(List.of(value));
            if (axes.size() != 1) {
                continue;
            }
            if (found >= 0 && found != axes.getFirst()) {
                return -1;
            }
            found = axes.getFirst();
        }
        return found;
    }

    /** Turns a constraint's axes onto the file's, its X onto {@code twistAxis}: a cyclic turn, so it stays right-handed. */
    private static Quaternionf axesFor(int twistAxis) {
        Matrix3f columns = new Matrix3f();
        for (int ours = 0; ours < 3; ours++) {
            Vector3f column = new Vector3f();
            column.setComponent((twistAxis + ours) % 3, 1);
            columns.setColumn(ours, column);
        }
        return new Quaternionf().setFromNormalized(columns);
    }

    /** A constraint's axis (0 twist / X, 1 swing 2 / Y, 2 swing 1 / Z) for the file's {@code axis} */
    private static int ours(int axis, int twistAxis) {
        return (axis - twistAxis + 3) % 3;
    }

    /**
     * The extension's limits on {@code profile}: everything is free until a limit holds it. A 1D linear range is centred on
     * frame A's anchor, moved by {@code shift}; distances and angles the extension measures from b to a are turned around when
     * the joint's node is the child ({@code sign} -1). Returns whether it holds them only approximately.
     */
    private boolean limits(
            List<?> limits, ConstraintProfile profile, int twistAxis, float sign, Vector3f shift, float parentScale) {
        profile.linearMotion(JointMotion.FREE).angularMotion(JointMotion.FREE, JointMotion.FREE, JointMotion.FREE);
        boolean approximated = false, cone = false, pyramid = false;
        float linear = -1;
        for (Object entry : limits) {
            Map<?, ?> limit = map(entry);
            if (limit == null) {
                continue;
            }
            List<Integer> linearAxes = integers(limit.get("linearAxes"));
            List<Integer> angularAxes = integers(limit.get("angularAxes"));
            Float min = number(limit.get("min")), max = number(limit.get("max"));
            Float stiffness = number(limit.get("stiffness"));
            float damping = numberOr(limit.get("damping"), 0);
            if (!linearAxes.isEmpty()) {
                float half;
                if (linearAxes.size() == 1) {
                    if (min == null || max == null) {
                        approximated |= min != null || max != null;
                        continue;
                    }
                    float low = sign > 0 ? min : -max, high = sign > 0 ? max : -min;
                    int axis = ours(linearAxes.getFirst(), twistAxis);
                    shift.setComponent(axis, shift.get(axis) + (low + high) / 2 * c.bakeScale);
                    half = (high - low) / 2 * c.bakeScale;
                    setLinear(profile, axis, half);
                } else {
                    if (max == null) {
                        continue;
                    }
                    approximated |= min != null && min > EPSILON;
                    half = max * c.bakeScale;
                    for (int axis : linearAxes) {
                        setLinear(profile, ours(axis, twistAxis), half);
                    }
                }
                if (half > EPSILON) {
                    // one distance for all the ranged axes together: two ranges side by side are a box or a cylinder,
                    // which this makes a circle or a sphere
                    approximated |= linear >= 0;
                    linear = Math.max(linear, half);
                }
                if (stiffness != null) {
                    soften(profile.linearLimitSettings, stiffness / c.bakeScale, damping / c.bakeScale);
                }
            } else if (!angularAxes.isEmpty()) {
                if (min == null && max == null) {
                    continue;
                }
                if (angularAxes.size() == 1) {
                    float low = min == null ? -180 : (float) Math.toDegrees(min);
                    float high = max == null ? 180 : (float) Math.toDegrees(max);
                    if (sign < 0) {
                        float was = low;
                        low = -high;
                        high = -was;
                    }
                    int axis = ours(angularAxes.getFirst(), twistAxis);
                    if (axis == 0) {
                        boolean locked = Math.abs(low) < EPSILON && Math.abs(high) < EPSILON;
                        profile.twistMotion = locked ? JointMotion.LOCKED : JointMotion.LIMITED;
                        profile.lowerTwistLimit = Math.clamp(low, -180f, 180f);
                        profile.upperTwistLimit = Math.clamp(high, -180f, 180f);
                    } else {
                        approximated |= Math.abs(low + high) > 0.01f;
                        setSwing(profile, axis, Math.max(Math.abs(low), Math.abs(high)));
                        pyramid = true;
                    }
                    if (stiffness != null) {
                        soften(
                                axis == 0 ? profile.twistLimitSettings : profile.swingLimitSettings,
                                stiffness * c.bakeScale,
                                damping * c.bakeScale);
                    }
                } else if (angularAxes.size() == 2) {
                    if (3 - angularAxes.get(0) - angularAxes.get(1) != twistAxis || max == null) {
                        approximated = true;
                        continue;
                    }
                    approximated |= min != null && min > EPSILON;
                    float angle = (float) Math.toDegrees(max);
                    setSwing(profile, 1, angle);
                    setSwing(profile, 2, angle);
                    cone = true;
                    if (stiffness != null) {
                        soften(profile.swingLimitSettings, stiffness * c.bakeScale, damping * c.bakeScale);
                    }
                } else {
                    if (max == null) {
                        continue;
                    }
                    float angle = (float) Math.toDegrees(max);
                    if (angle < EPSILON) {
                        profile.angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
                    } else {
                        approximated = true;
                        profile.twistMotion = JointMotion.LIMITED;
                        profile.lowerTwistLimit = -Math.min(angle, 180);
                        profile.upperTwistLimit = Math.min(angle, 180);
                        setSwing(profile, 1, angle);
                        setSwing(profile, 2, angle);
                        cone = true;
                    }
                    if (stiffness != null) {
                        soften(profile.twistLimitSettings, stiffness * c.bakeScale, damping * c.bakeScale);
                        soften(profile.swingLimitSettings, stiffness * c.bakeScale, damping * c.bakeScale);
                    }
                }
            }
        }
        profile.linearLimit = Math.max(linear, 0) / parentScale;
        profile.swingShape = pyramid && !cone ? SwingShape.PYRAMID : SwingShape.ELLIPSE;
        approximated |= pyramid && cone;
        return approximated;
    }

    private static void setLinear(ConstraintProfile profile, int axis, float half) {
        JointMotion motion = half > EPSILON ? JointMotion.LIMITED : JointMotion.LOCKED;
        switch (axis) {
            case 0 -> profile.linearXMotion = motion;
            case 1 -> profile.linearYMotion = motion;
            default -> profile.linearZMotion = motion;
        }
    }

    /** Swing 2 turns about frame A's Y (axis 1), swing 1 about its Z (axis 2). */
    private static void setSwing(ConstraintProfile profile, int axis, float degrees) {
        JointMotion motion = degrees > EPSILON ? JointMotion.LIMITED : JointMotion.LOCKED;
        float limit = Math.min(degrees, 180);
        if (axis == 1) {
            profile.swing2Motion = motion;
            profile.swing2Limit = limit;
        } else {
            profile.swing1Motion = motion;
            profile.swing1Limit = limit;
        }
    }

    private static void soften(LimitSettings settings, float stiffness, float damping) {
        settings.soft = true;
        settings.spring.set(SpringSetting.physical(stiffness, damping));
    }

    /**
     * The extension's drives on {@code profile}: a linear drive along its axis, its target from frame A's anchor as it is
     * after {@code shift}; an angular one about the twist axis the twist drive, about either other the swing drive, which
     * turns both swings. Returns whether it holds them only approximately.
     */
    private boolean drives(List<?> drives, ConstraintProfile profile, int twistAxis, float sign, Vector3f shift) {
        boolean approximated = false;
        Vector3f angles = new Vector3f();
        boolean[] swung = new boolean[3];
        for (Object entry : drives) {
            Map<?, ?> drive = map(entry);
            Integer fileAxis = drive == null ? null : integer(drive.get("axis"));
            if (fileAxis == null || fileAxis < 0 || fileAxis > 2) {
                continue;
            }
            int axis = ours(fileAxis, twistAxis);
            boolean linear = "linear".equals(string(drive.get("type")));
            boolean acceleration = "acceleration".equals(string(drive.get("mode")));
            float stiffness = numberOr(drive.get("stiffness"), 0), damping = numberOr(drive.get("damping"), 0);
            // the file's lengths are metres and the import's blocks: N/m is less per block, a torque in N·m more
            float unit = acceleration ? 1 : linear ? 1 / c.bakeScale : c.bakeScale;
            DriveSettings settings;
            if (linear) {
                settings = axis == 0 ? profile.linearDriveX : axis == 1 ? profile.linearDriveY : profile.linearDriveZ;
            } else {
                profile.angularDriveMode = AngularDriveMode.TWIST_AND_SWING;
                settings = axis == 0 ? profile.twistDrive : profile.swingDrive;
                approximated |= axis != 0 && settings.isOn();
                swung[axis] = true;
            }
            settings.positionDrive = stiffness > 0;
            settings.velocityDrive = damping > 0;
            SpringSetting spring = SpringSetting.physical(stiffness * unit, damping * unit);
            if (acceleration && !spring.setPerUnitMass(true)) {
                approximated = true;
            }
            settings.spring.set(spring);
            settings.maxForce = numberOr(drive.get("maxForce"), 0) * (linear ? 1 : c.bakeScale);
            float position = sign * numberOr(drive.get("positionTarget"), 0);
            float velocity = sign * numberOr(drive.get("velocityTarget"), 0);
            if (linear) {
                profile.linearPositionTarget.setComponent(axis, position * c.bakeScale - shift.get(axis));
                profile.linearVelocityTarget.setComponent(axis, velocity * c.bakeScale);
            } else {
                angles.setComponent(axis, position);
                profile.angularVelocityTarget.setComponent(axis, (float) Math.toDegrees(velocity));
            }
        }
        // one swing axis driven: the swing drive pulls the other one too, unless it cannot move
        if (swung[1] != swung[2]) {
            approximated |= (swung[1] ? profile.swing1Motion : profile.swing2Motion) != JointMotion.LOCKED;
        }
        profile.orientationTarget.rotationZ(angles.z).rotateY(angles.y).rotateX(angles.x);
        return approximated;
    }

    // ---- spaces -------------------------------------------------------------------------

    /**
     * Model space into a bone's, as the simulation reads a bone: turned and moved by it, scaled by its largest scale
     * ({@code PhysicsAssetInstance.scaleOf}).
     */
    private Matrix4f boneFromModel(String bone) {
        Matrix4f model = c.bindMatrix(c.skeleton.indexOf(bone));
        Vector3f at = model.getTranslation(new Vector3f());
        Quaternionf turn = Rotations.of(model, new Quaternionf()).conjugate();
        return new Matrix4f().scaling(1 / scaleOf(model)).rotate(turn).translate(-at.x, -at.y, -at.z);
    }

    private void inBone(String bone, Vector3f at, Quaternionf turn, Vector3f position, Quaternionf rotation) {
        Matrix4f model = c.bindMatrix(c.skeleton.indexOf(bone));
        boneFromModel(bone).transformPosition(at, position);
        Rotations.of(model, rotation).conjugate().mul(turn).normalize();
    }

    /**
     * How {@code m} turns, scale taken off; a mirrored one is turned back by flipping its x, which a symmetric shape does
     * not see (the extension takes a negative scale as its size). Null for one scaled to nothing along an axis.
     */
    @Nullable
    private static Quaternionf turnOf(Matrix4f m) {
        Vector3f s = m.getScale(new Vector3f());
        if (s.x < EPSILON || s.y < EPSILON || s.z < EPSILON) {
            return null;
        }
        Matrix3f basis = m.get3x3(new Matrix3f());
        if (basis.determinant() < 0) {
            basis.m00(-basis.m00()).m01(-basis.m01()).m02(-basis.m02());
        }
        return new Quaternionf().setFromUnnormalized(basis).normalize();
    }

    private static float scaleOf(Matrix4f matrix) {
        Vector3f s = matrix.getScale(new Vector3f());
        float scale = Math.max(Math.abs(s.x), Math.max(Math.abs(s.y), Math.abs(s.z)));
        return scale > 0 ? scale : 1;
    }

    // ---- the file's JSON ----------------------------------------------------------------

    private static Map<?, ?> of(NodeModel node) {
        return extension(node.getExtensions(), RIGID_BODIES);
    }

    @Nullable
    private static Map<?, ?> extension(@Nullable Map<String, Object> extensions, String name) {
        return extensions == null ? null : map(extensions.get(name));
    }

    @Nullable
    private static Map<?, ?> map(@Nullable Object value) {
        return value instanceof Map<?, ?> map ? map : null;
    }

    private static List<?> list(@Nullable Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static List<Integer> integers(@Nullable Object value) {
        List<Integer> out = new ArrayList<>();
        for (Object entry : list(value)) {
            Integer axis = integer(entry);
            if (axis != null && axis >= 0 && axis <= 2 && !out.contains(axis)) {
                out.add(axis);
            }
        }
        return out;
    }

    @Nullable
    private static Integer integer(@Nullable Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    @Nullable
    private static Float number(@Nullable Object value) {
        return value instanceof Number number ? number.floatValue() : null;
    }

    private static float numberOr(@Nullable Object value, float otherwise) {
        return value instanceof Number number ? number.floatValue() : otherwise;
    }

    private static boolean bool(@Nullable Object value) {
        return value instanceof Boolean on && on;
    }

    @Nullable
    private static String string(@Nullable Object value) {
        return value instanceof String text ? text : null;
    }

    private static boolean nonZero(@Nullable Object value) {
        for (Object entry : list(value)) {
            if (entry instanceof Number number && number.floatValue() != 0) {
                return true;
            }
        }
        return false;
    }

    private static String name(NodeModel node) {
        String name = node.getName();
        return name == null || name.isBlank() ? "(unnamed node)" : name;
    }

    private void warn(String code, String message) {
        c.issues.add(ImportIssue.warning(code, message));
    }

    private void info(String code, String message) {
        c.issues.add(ImportIssue.info(code, message));
    }
}
