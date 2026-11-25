package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.gui.editor.physics.BodyLines;
import com.lowdragmc.entitystudio.gui.editor.physics.ShapeTessellation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Shape;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The physics assets' bodies on the bodies in the world, under F3+B (doc 56 §20.13): a pose source's (a ragdoll, a
 * physical animation, an arm let go) where the level's physics has them, and each Rigid Body node's where its
 * simulation has them, as the blueprint editor's gizmo draws them ({@link BodyLines}). The question is "what is
 * simulating, and is it where the body is drawn": the colour says which state each body is in, and a joint drawn as two
 * crosses apart is one pulled open.
 *
 * <p>Not the editor gizmo's orange and blue: the world's F3+B has an amber attack volume and a blue trigger beside these
 * ({@link ColliderOutlines}), and the colours here must not be read as theirs.
 *
 * <p>Read on the render thread. A pose source's bodies are the client level's, stepped on this thread, and drawn where
 * the blend reads them ({@link PhysicsAssetInstance#readBody}, this frame's partial tick). A Rigid Body node's are stepped
 * on a worker and read from its last results, nothing asked of its world, after the pose workers are joined as for the
 * Anim Dynamics chains. But a node with Deferred timing steps on a background task they do not join, so one of its
 * bodies may be drawn half-moved for a frame (the editor's gizmo makes the same trade).
 */
public final class PhysicsBodyOutlines {

    /** Simulating and moving; magenta, which no collider and no chain is */
    public static final int SIMULATING = 0xFFFF4FD8;
    /** Simulating, asleep */
    public static final int ASLEEP = 0xFF9A6A92;
    /** Following the animation (kinematic) */
    public static final int FOLLOWING = 0xFF3FE0E0;
    /** Held where it lies by the level's limit on moving ragdolls */
    public static final int HELD = 0xFFB59CFF;
    /** Out of the simulation (UE's physics disabled) */
    public static final int OFF = 0x60FFFFFF;

    private static final int JOINT = 0xFFFFF27A;

    private static final BodyLines LINES = new BodyLines();

    private PhysicsBodyOutlines() {}

    /** With the bodies kept on the GPU, the rest (joints, anchors, rigid bodies) is written after them, over them */
    private static final FloatArrayList HELD_BACK = new FloatArrayList();

    private static final IntArrayList HELD_BACK_COLOURS = new IntArrayList();

    /**
     * Every tracked entity's, in level space; {@code camera} taken off, as the other outlines are.
     *
     * @param kept where the assets' bodies go, drawn from the GPU after the buffer is, with the rest then held back for
     *             {@link #drawHeldBack}; null writes everything into the buffer
     */
    public static void draw(
            PoseStack poseStack,
            VertexConsumer buffer,
            @Nullable ModelPass.Queue kept,
            Vec3 camera,
            Minecraft minecraft,
            float partialTicks) {
        HELD_BACK.clear();
        HELD_BACK_COLOURS.clear();
        if (minecraft.level == null) {
            return;
        }
        Matrix4f pose = poseStack.last().pose();
        List<PoseSourceComponent> sources = new ArrayList<>();
        List<RigidBodyComponent> rigid = new ArrayList<>();
        List<PhysicsConstraintComponent> constraints = new ArrayList<>();
        Drawing drawing = new Drawing(buffer, pose, kept);
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity host = runtime.entity();
            // a dying one too, unlike a collider: a death ragdoll is on a body that is no longer alive
            if (host == null) {
                continue;
            }
            for (PrefabInstance tree : runtime.all()) {
                rigid.clear();
                tree.root().getComponentsInChildren(RigidBodyComponent.class, rigid);
                for (RigidBodyComponent component : rigid) {
                    drawRigidBody(component, camera, partialTicks, drawing);
                }
                constraints.clear();
                tree.root().getComponentsInChildren(PhysicsConstraintComponent.class, constraints);
                for (PhysicsConstraintComponent constraint : constraints) {
                    drawConstraint(constraint, camera, partialTicks, drawing);
                }
                sources.clear();
                tree.root().getComponentsInChildren(PoseSourceComponent.class, sources);
                for (PoseSourceComponent source : sources) {
                    PhysicsAssetInstance bodies = source.physics().instance();
                    if (bodies != null) {
                        drawPoseSource(bodies, source.physics().isHeld(), camera, partialTicks, drawing);
                    }
                    if (source instanceof AnimationBlueprintComponent graph) {
                        drawRigidBodyNodes(tree, graph, camera, partialTicks, drawing);
                    }
                }
            }
        }
    }

    /** What {@link #draw} held back, into {@code buffer}: after the kept bodies are drawn. */
    public static void drawHeldBack(VertexConsumer buffer, Matrix4f pose) {
        float[] s = HELD_BACK.elements();
        Vector3f a = new Vector3f(), b = new Vector3f();
        for (int i = 0; i < HELD_BACK_COLOURS.size(); i++) {
            int o = i * 6;
            ColliderOutlines.segment(
                    buffer,
                    pose,
                    a.set(s[o], s[o + 1], s[o + 2]),
                    b.set(s[o + 3], s[o + 4], s[o + 5]),
                    HELD_BACK_COLOURS.getInt(i));
        }
        HELD_BACK.clear();
        HELD_BACK_COLOURS.clear();
    }

    private static void drawPoseSource(
            PhysicsAssetInstance bodies, boolean held, Vec3 camera, float partialTicks, Drawing drawing) {
        Matrix4f[] frames = new Matrix4f[bodies.bodyCount()];
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        for (int i = 0; i < frames.length; i++) {
            if (!bodies.isLive(i) || !bodies.body(i).isValid()) {
                continue;
            }
            bodies.readBody(i, partialTicks, at, turn);
            frames[i] = new Matrix4f()
                    .translationRotate(
                            (float) (at.x - camera.x), (float) (at.y - camera.y), (float) (at.z - camera.z), turn);
            drawing.colour = bodies.isDisabled(i)
                    ? OFF
                    : !bodies.isSimulating(i)
                            ? FOLLOWING
                            : held ? HELD : bodies.body(i).isAwake() ? SIMULATING : ASLEEP;
            drawing.body(bodies, i, frames[i]);
        }
        drawing.colour = JOINT;
        LINES.joints(bodies, frames, drawing);
    }

    /**
     * Where the pose has them, as the Anim Dynamics chains are drawn: brought into the rig's space by where it was when
     * the node last evaluated, then out by where the rig is this frame, so a body is drawn where the bone it moves is
     * drawn.
     */
    private static void drawRigidBodyNodes(
            PrefabInstance tree, AnimationBlueprintComponent graph, Vec3 camera, float partialTicks, Drawing drawing) {
        AnimGraphInstance instance = graph.instance();
        ESObject rig = graph.poseRoot();
        if (instance == null || rig == null) {
            return;
        }
        Matrix4f modelToCamera = tree.hostToWorld(new Matrix4f(), partialTicks, camera.x, camera.y, camera.z)
                .mul(rig.transform().localToWorld());
        drawRigidBodyNodes(instance, modelToCamera, drawing);
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            drawRigidBodyNodes(layer, modelToCamera, drawing);
        }
    }

    private static void drawRigidBodyNodes(AnimGraphInstance instance, Matrix4f modelToCamera, Drawing drawing) {
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            if (!(node.solver(instance) instanceof RigidBodySimulation sim) || sim.bodies() == null) {
                continue;
            }
            PhysicsAssetInstance bodies = sim.bodies();
            Matrix4d worldToModel = AffineInverse.invert(sim.modelToWorld(new Matrix4d()));
            Matrix4d place = new Matrix4d();
            Vector3d at = new Vector3d();
            Quaternionf turn = new Quaternionf();
            Matrix4f[] frames = new Matrix4f[bodies.bodyCount()];
            for (int i = 0; i < frames.length; i++) {
                Body body = bodies.body(i);
                if (!body.isValid()) {
                    continue;
                }
                body.position(at);
                body.rotation(turn);
                frames[i] = new Matrix4f(modelToCamera)
                        .mul(new Matrix4f(
                                worldToModel.mul(place.translation(at).rotate(new Quaterniond(turn)), place)));
                // not asked whether it is awake: that is a call into a world only the worker stepping it may hold
                drawing.colour = bodies.isSimulating(i) ? SIMULATING : FOLLOWING;
                drawing.body(bodies, i, frames[i]);
            }
            drawing.colour = JOINT;
            LINES.joints(bodies, frames, drawing);
        }
    }

    /**
     * A rigid body component's body where it is drawn (this client's own, or MineBox3D's copy of the server's), each of
     * its shapes' edges: simulating (on the server, for a copy), asleep, or following its object.
     */
    private static void drawRigidBody(RigidBodyComponent component, Vec3 camera, float partialTicks, Drawing drawing) {
        Body body = component.isActive() ? component.currentBody() : null;
        if (body == null || !body.isValid()) {
            return;
        }
        Vector3d at = body.renderPosition(partialTicks, new Vector3d());
        Quaternionf turn = body.renderRotation(partialTicks, new Quaternionf());
        Matrix4f frame = new Matrix4f()
                .translationRotate(
                        (float) (at.x - camera.x), (float) (at.y - camera.y), (float) (at.z - camera.z), turn);
        boolean simulating =
                SyncedBodies.isReplica(body) ? SyncedBodies.isDynamicOnServer(body) : body.type() == BodyType.DYNAMIC;
        drawing.colour = !simulating ? FOLLOWING : SyncedBodies.isReplica(body) || body.isAwake() ? SIMULATING : ASLEEP;
        for (Shape shape : body.shapes()) {
            if (shape.isValid() && !shape.isSensor()) {
                edges(shape.geometry(), frame, drawing);
            }
        }
    }

    /** A constraint's two anchors as crosses, apart when it is pulled open. */
    private static void drawConstraint(
            PhysicsConstraintComponent constraint, Vec3 camera, float partialTicks, Drawing drawing) {
        ConstraintJoint joint = constraint.isActive() ? constraint.joint() : null;
        if (joint == null) {
            return;
        }
        drawing.colour = JOINT;
        anchor(joint.bodyA(), joint.localPositionA(new Vector3f()), camera, partialTicks, drawing);
        anchor(joint.bodyB(), joint.localPositionB(new Vector3f()), camera, partialTicks, drawing);
    }

    private static void anchor(Body body, Vector3f local, Vec3 camera, float partialTicks, Drawing drawing) {
        if (!body.isValid()) {
            return;
        }
        Vector3d at = body.renderPosition(partialTicks, new Vector3d());
        Vector3f p = body.renderRotation(partialTicks, new Quaternionf())
                .transform(new Vector3f(local))
                .add((float) (at.x - camera.x), (float) (at.y - camera.y), (float) (at.z - camera.z));
        float r = 0.06f;
        drawing.segment(p.x - r, p.y, p.z, p.x + r, p.y, p.z);
        drawing.segment(p.x, p.y - r, p.z, p.x, p.y + r, p.z);
        drawing.segment(p.x, p.y, p.z - r, p.x, p.y, p.z + r);
    }

    /** A shape's edges in {@code frame}: a box's twelve, a sphere's three rings, a capsule's rings and sides. */
    private static void edges(Geometry geometry, Matrix4f frame, Drawing drawing) {
        switch (geometry) {
            case Geometry.Box box -> {
                Matrix4f m = new Matrix4f(frame)
                        .translate(box.cx(), box.cy(), box.cz())
                        .rotate(new Quaternionf(box.qx(), box.qy(), box.qz(), box.qw()));
                float[] s = {-1, 1};
                Vector3f a = new Vector3f(), b = new Vector3f();
                for (int axis = 0; axis < 3; axis++) {
                    for (float u : s) {
                        for (float v : s) {
                            corner(a, axis, -1, u, v, box);
                            corner(b, axis, 1, u, v, box);
                            line(m, a, b, drawing);
                        }
                    }
                }
            }
            case Geometry.Sphere sphere -> {
                Matrix4f m = new Matrix4f(frame).translate(sphere.cx(), sphere.cy(), sphere.cz());
                ring(m, sphere.radius(), 0, drawing);
                ring(m, sphere.radius(), 1, drawing);
                ring(m, sphere.radius(), 2, drawing);
            }
            case Geometry.Capsule capsule -> {
                Vector3f a = new Vector3f(capsule.ax(), capsule.ay(), capsule.az());
                Vector3f b = new Vector3f(capsule.bx(), capsule.by(), capsule.bz());
                Vector3f along = new Vector3f(b).sub(a);
                Quaternionf turn = along.lengthSquared() > 1e-12f
                        ? new Quaternionf().rotationTo(0, 1, 0, along.x, along.y, along.z)
                        : new Quaternionf();
                float r = capsule.radius();
                for (Vector3f end : new Vector3f[] {a, b}) {
                    Matrix4f m = new Matrix4f(frame).translate(end).rotate(turn);
                    ring(m, r, 1, drawing);
                    ring(m, r, 0, drawing);
                    ring(m, r, 2, drawing);
                }
                Matrix4f m = new Matrix4f(frame).translate(a).rotate(turn);
                float h = along.length();
                for (int i = 0; i < 4; i++) {
                    double t = i * Math.PI / 2;
                    float x = (float) Math.cos(t) * r, z = (float) Math.sin(t) * r;
                    line(m, new Vector3f(x, 0, z), new Vector3f(x, h, z), drawing);
                }
            }
            default -> {
                // a hull or a mesh: not made of colliders
            }
        }
    }

    private static void corner(Vector3f out, int axis, float along, float u, float v, Geometry.Box box) {
        float[] c = new float[3];
        c[axis] = along;
        c[(axis + 1) % 3] = u;
        c[(axis + 2) % 3] = v;
        out.set(c[0] * box.hx(), c[1] * box.hy(), c[2] * box.hz());
    }

    /** A ring of {@code radius} about the axis {@code axis} (0 x, 1 y, 2 z). */
    private static void ring(Matrix4f m, float radius, int axis, Drawing drawing) {
        Vector3f last = null;
        for (int i = 0; i <= 16; i++) {
            double t = i * Math.PI / 8;
            float c = (float) Math.cos(t) * radius, s = (float) Math.sin(t) * radius;
            Vector3f p =
                    switch (axis) {
                        case 0 -> new Vector3f(0, c, s);
                        case 1 -> new Vector3f(c, 0, s);
                        default -> new Vector3f(c, s, 0);
                    };
            if (last != null) {
                line(m, last, p, drawing);
            }
            last = p;
        }
    }

    private static void line(Matrix4f m, Vector3f a, Vector3f b, Drawing drawing) {
        Vector3f wa = m.transformPosition(new Vector3f(a));
        Vector3f wb = m.transformPosition(new Vector3f(b));
        drawing.segment(wa.x, wa.y, wa.z, wb.x, wb.y, wb.z);
    }

    /** Segments into the F3+B buffer, in the colour of the body being drawn. */
    private static final class Drawing implements BodyLines.Sink {
        private final VertexConsumer buffer;
        private final Matrix4f pose;

        @Nullable
        private final ModelPass.Queue kept;

        private final Vector3f a = new Vector3f();
        private final Vector3f b = new Vector3f();
        private final Matrix4f placed = new Matrix4f();
        int colour;

        Drawing(VertexConsumer buffer, Matrix4f pose, @Nullable ModelPass.Queue kept) {
            this.buffer = buffer;
            this.pose = pose;
            this.kept = kept;
        }

        /** An asset's body {@code index}, its frame in camera space, in {@link #colour}. */
        void body(PhysicsAssetInstance bodies, int index, Matrix4f frame) {
            if (kept != null) {
                LINES.body(bodies, index, pose.mul(frame, placed), colour, kept);
            } else {
                LINES.body(bodies, index, frame, this);
            }
        }

        @Override
        public void segment(float ax, float ay, float az, float bx, float by, float bz) {
            segment(ax, ay, az, bx, by, bz, colour);
        }

        @Override
        public void faintSegment(float ax, float ay, float az, float bx, float by, float bz) {
            segment(ax, ay, az, bx, by, bz, ShapeTessellation.faint(colour));
        }

        private void segment(float ax, float ay, float az, float bx, float by, float bz, int argb) {
            if (kept == null) {
                ColliderOutlines.segment(buffer, pose, a.set(ax, ay, az), b.set(bx, by, bz), argb);
                return;
            }
            HELD_BACK.add(ax);
            HELD_BACK.add(ay);
            HELD_BACK.add(az);
            HELD_BACK.add(bx);
            HELD_BACK.add(by);
            HELD_BACK.add(bz);
            HELD_BACK_COLOURS.add(argb);
        }
    }
}
