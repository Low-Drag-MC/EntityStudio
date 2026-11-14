package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.ChainGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.minebox3d.physics.Body;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3d;

/**
 * A chain preset tried on a test rope — eight short links hanging from a point the author drags (or shakes), made into
 * bodies and joints by the chain generator and simulated by the Rigid Body node's solver, as a chain on a character is:
 * what the numbers do, seen before they are put on anything. In world space, so moving the point is what moves the rope —
 * a character's own simulation space takes some of that away. Drawn from the side, turned a little so a swing toward or
 * away from the eye shows. Obstacles put in are dragged into it to see what it does against them.
 */
final class ChainPresetPreview extends UIElement {

    private static final int LINKS = 8;
    /** A link's length and half its width, blocks: a braid's */
    private static final float LINK = 0.1f, HALF_WIDTH = 0.025f;

    private static final float HEIGHT = 170;
    /** Pixels a block: the rope and room to swing in the height */
    private static final float SCALE = 150;

    private static final float YAW = (float) Math.toRadians(30), PITCH = (float) Math.toRadians(12);
    private static final int ROPE = 0xFFFFA040, FOLLOWING = 0xFF5AB4FF, JOINT = 0xFFFFF27A, OBSTACLE = 0xFFC8C8C8;
    /** A shake: back and forth twice, this far and this long */
    private static final float SHAKE_REACH = 0.35f, SHAKE_SECONDS = 0.8f;

    static final int MAX_OBSTACLES = 6;
    /** Where the next one put in starts, blocks: beside the rope, not in it */
    private static final float[][] SPAWNS = {
        {0.3f, -0.5f}, {-0.3f, -0.5f}, {0.3f, -0.2f}, {-0.3f, -0.2f}, {0.3f, -0.8f}, {-0.3f, -0.8f}
    };

    private static final Rope ROPE_MODEL = Rope.make();

    /**
     * Something to knock the rope against, as the body a chain hangs off is: a body of the rope's own asset, following where
     * it is put — so a chain set not to collide with others goes through it, as it would through that body.
     */
    enum ObstacleKind {
        SPHERE("es.physics.chain.preview.add_sphere", 0.1f),
        BOX("es.physics.chain.preview.add_box", 0.12f),
        WEDGE("es.physics.chain.preview.add_wedge", 0.12f);

        final String key;
        /** Blocks from its centre a click takes it */
        final float reach;

        ObstacleKind(String key, float reach) {
            this.key = key;
            this.reach = reach;
        }

        PhysicsShape shape() {
            return switch (this) {
                case SPHERE -> PhysicsShape.sphere(0.1f);
                case BOX -> PhysicsShape.box(0.08f, 0.08f, 0.08f);
                case WEDGE -> wedge(0.12f, 0.1f, 0.12f);
            };
        }

        /** A ridge along the depth, {@code halfWidth} either side of it and {@code halfHeight} above and below its centre. */
        private static PhysicsShape wedge(float halfWidth, float halfHeight, float halfDepth) {
            float[] points = {
                -halfWidth,
                -halfHeight,
                -halfDepth,
                halfWidth,
                -halfHeight,
                -halfDepth,
                0,
                halfHeight,
                -halfDepth,
                -halfWidth,
                -halfHeight,
                halfDepth,
                halfWidth,
                -halfHeight,
                halfDepth,
                0,
                halfHeight,
                halfDepth
            };
            int[] triangles = {0, 2, 1, 3, 4, 5, 0, 1, 4, 0, 4, 3, 1, 2, 5, 1, 5, 4, 2, 0, 3, 2, 3, 5};
            return PhysicsShape.convex(points, triangles);
        }
    }

    /** One put in: its kind and where it is in the world, blocks */
    private record Obstacle(ObstacleKind kind, Vector3d at) {}

    /**
     * What is put in the rope's scene and where it hangs from: the document's, not this element's — its rows made again
     * (the limit shape changed) make this again, and what was put in stays.
     */
    static final class Scene {
        private final List<Obstacle> obstacles = new ArrayList<>();
        /** Where the rope hangs from, blocks from its rest */
        private final Vector3d at = new Vector3d();
    }

    private final Supplier<PhysicsChain> settings;
    /** Made on the first frame drawn and let go when taken off the screen: a tab docked elsewhere is taken off and put back */
    @Nullable
    private RigidBodySolver solver;

    private final RigidBodySolver.Feed feed = new RigidBodySolver.Feed();
    private final RigidBodySettings node = new RigidBodySettings();
    private final ModelPose pose = new ModelPose(ROPE_MODEL.skeleton.jointCount());
    private final BoneTransforms out = new BoneTransforms(ROPE_MODEL.skeleton.jointCount());
    private final BodyLines lines = new BodyLines();
    /** What the bodies were made from, to tell an edit by */
    @Nullable
    private PhysicsChain built;

    private List<ObstacleKind> builtObstacles = List.of();
    /** The scene's */
    private final List<Obstacle> obstacles;

    private final Vector3d at;
    /** The obstacle being dragged; null when it is the point */
    @Nullable
    private Obstacle moving;

    private final Vector3d dragged = new Vector3d();
    private long lastNanos;
    private double time;
    /** Seconds into a shake, or below zero for none */
    private float shaking = -1;
    // scratch
    private final Matrix4d worldToModel = new Matrix4d(), place = new Matrix4d();
    private final Vector3d position = new Vector3d();
    private final Quaternionf turn = new Quaternionf();
    private final Quaterniond turnD = new Quaterniond();
    private final Matrix4f frame = new Matrix4f();

    ChainPresetPreview(Supplier<PhysicsChain> settings, Scene scene) {
        this.settings = settings;
        obstacles = scene.obstacles;
        at = scene.at;
        node.simulationSpace = RigidBodySimulationSpace.WorldSpace;
        LocalPose bind = new LocalPose(ROPE_MODEL.skeleton.jointCount());
        ROPE_MODEL.skeleton.copyBindPoseTo(bind);
        pose.computeFrom(ROPE_MODEL.skeleton, bind);
        setId("es_chain_preset_preview");
        // a built-in is tried here too: its tab switches clicks off under everything else
        addClass(InputAssetEditorView.LIVE_WHEN_READ_ONLY);
        layout(l -> l.widthPercent(100).height(HEIGHT));
        style(style -> style.backgroundTexture(new ColorRectTexture(0xFF1E1E1E)).overflowVisible(false));

        UIElement bar = new UIElement();
        bar.layout(l -> l.positionType(TaffyPosition.ABSOLUTE)
                .right(2)
                .top(2)
                .flexDirection(FlexDirection.ROW)
                .gapAll(2));
        Button shake = new Button();
        shake.setText("es.physics.chain.preview.shake")
                .setOnClick(e -> shaking = 0)
                .setId("es_chain_preset_shake");
        Button reset = new Button();
        reset.setText("es.physics.chain.preview.reset").setOnClick(e -> reset()).setId("es_chain_preset_reset");
        bar.addChildren(shake, reset);
        UIElement obstacleBar = new UIElement();
        obstacleBar.layout(l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(2)
                .top(2)
                .flexDirection(FlexDirection.ROW)
                .gapAll(2));
        List<Button> adds = new ArrayList<>();
        for (ObstacleKind kind : ObstacleKind.values()) {
            Button add = new Button();
            add.setText(kind.key)
                    .setOnClick(e -> add(kind))
                    .setId("es_chain_preset_add_" + kind.name().toLowerCase(Locale.ROOT));
            add.style(style -> style.tooltips(Component.translatable("es.physics.chain.preview.obstacle.tips")));
            adds.add(add);
            obstacleBar.addChild(add);
        }
        Button clear = new Button();
        clear.setText("es.physics.chain.preview.clear_obstacles")
                .setOnClick(e -> {
                    obstacles.clear();
                    moving = null;
                })
                .setId("es_chain_preset_clear_obstacles");
        obstacleBar.addChild(clear);
        Label hint = new Label();
        hint.setId("es_chain_preset_hint");
        boolean simulates = RigidBodySolver.Provider.enabled();
        hint.setText(
                Component.translatable(simulates ? "es.physics.chain.preview.hint" : "es.physics.chain.preview.off"));
        hint.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        hint.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(3).bottom(2));
        addChildren(bar, obstacleBar, hint);
        // from here, not the buttons': LDLib2 does not tick an element that is not active
        boolean[] passing = {false};
        addEventListener(UIEvents.TICK, e -> {
            adds.forEach(add -> add.setActive(obstacles.size() < MAX_OBSTACLES));
            clear.setActive(!obstacles.isEmpty());
            boolean through = simulates && !obstacles.isEmpty() && !settings.get().collidesWithOthers;
            if (through != passing[0]) {
                passing[0] = through;
                hint.setText(Component.translatable(
                        through ? "es.physics.chain.preview.passes_through" : "es.physics.chain.preview.hint"));
            }
        });

        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0 && e.target == this) {
                moving = obstacleAt(e.x, e.y);
                if (moving == null) {
                    dragged.set(at);
                    shaking = -1;
                } else {
                    dragged.set(moving.at);
                }
                startDrag(this, null);
            }
        });
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (getModularUI() != null) {
                dragged.add(e.deltaX / SCALE, -e.deltaY / SCALE, 0);
                float reachX = getContentWidth() / 2 / SCALE;
                if (moving != null) {
                    float side = reachX - moving.kind.reach;
                    moving.at.set(
                            Math.max(-side, Math.min(side, dragged.x)),
                            Math.max(-(HEIGHT - 30) / SCALE, Math.min(0.1, dragged.y)),
                            0);
                } else {
                    float reachY = HEIGHT / 3 / SCALE;
                    at.set(
                            Math.max(-reachX, Math.min(reachX, dragged.x)),
                            Math.max(-reachY, Math.min(reachY, dragged.y)),
                            0);
                }
            }
        });
        addEventListener(UIEvents.REMOVED, e -> {
            if (solver != null) {
                solver.close();
                solver = null;
            }
        });
    }

    /** The rope back, hanging still from where it started; what was put in stays, to try again */
    private void reset() {
        at.zero();
        shaking = -1;
        feed.reset = true;
    }

    private void add(ObstacleKind kind) {
        if (obstacles.size() >= MAX_OBSTACLES) {
            return;
        }
        float[] spawn = SPAWNS[obstacles.size()];
        for (float[] free : SPAWNS) {
            if (obstacles.stream().noneMatch(o -> o.at.distance(free[0], free[1], 0) < 0.15)) {
                spawn = free;
                break;
            }
        }
        obstacles.add(new Obstacle(kind, new Vector3d(spawn[0], spawn[1], 0)));
    }

    /** The obstacle drawn under {@code (x, y)}, the last put in first. */
    @Nullable
    private Obstacle obstacleAt(float x, float y) {
        for (int i = obstacles.size() - 1; i >= 0; i--) {
            Obstacle obstacle = obstacles.get(i);
            Vector2f p =
                    project(centreX(), centreY(), (float) obstacle.at.x, (float) obstacle.at.y, (float) obstacle.at.z);
            if (p.distance(x, y) <= obstacle.kind.reach * SCALE) {
                return obstacle;
            }
        }
        return null;
    }

    private float centreX() {
        return getContentX() + getContentWidth() / 2;
    }

    private float centreY() {
        return getContentY() + 24;
    }

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (solver == null) {
            solver = RigidBodySolver.Provider.create();
            feed.reset = true;
            if (solver == null) {
                return;
            }
        }
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 1 / 60f : Math.min(1 / 20f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        step(dt);
        draw(guiContext);
    }

    private void step(float dt) {
        PhysicsChain wanted = settings.get();
        List<ObstacleKind> kinds = obstacles.stream().map(Obstacle::kind).toList();
        if (built == null || !built.settingsEqual(wanted) || !kinds.equals(builtObstacles)) {
            built = new PhysicsChain().setSettings(wanted);
            builtObstacles = kinds;
            feed.asset = ROPE_MODEL.asset(built, kinds);
            feed.reset = true;
        }
        if (shaking >= 0) {
            shaking += dt;
            at.set(shaking >= SHAKE_SECONDS ? 0 : SHAKE_REACH * Math.sin(shaking / SHAKE_SECONDS * 4 * Math.PI), 0, 0);
            if (shaking >= SHAKE_SECONDS) {
                shaking = -1;
            }
        }
        // where they are in the world, in the rig's space: the rig moves with the point
        for (int i = 0; i < obstacles.size(); i++) {
            Vector3d o = obstacles.get(i).at;
            pose.matrix(Rope.obstacleJoint(i))
                    .translation((float) (o.x - at.x), (float) (o.y - at.y), (float) (o.z - at.z));
        }
        time += dt;
        feed.fed = true;
        feed.anchor.zero();
        feed.rigToAnchor.translation((float) at.x, (float) at.y, (float) at.z);
        feed.time = time;
        feed.frameSeconds = dt;
        feed.sample(feed.anchor, feed.rigToAnchor, time);
        solver.evaluate(node, ROPE_MODEL.skeleton, 0, pose, dt, feed, null, out);
    }

    private void draw(GUIContext guiContext) {
        if (!(solver instanceof RigidBodySimulation sim) || sim.bodies() == null) {
            return;
        }
        PhysicsAssetInstance bodies = sim.bodies();
        AffineInverse.invert(sim.modelToWorld(worldToModel));
        float cx = centreX(), cy = centreY();
        for (int i = 0; i < bodies.bodyCount(); i++) {
            Body body = bodies.body(i);
            if (!body.isValid()) {
                continue;
            }
            body.position(position);
            body.rotation(turn);
            worldToModel.mul(place.translation(position).rotate(turnD.set(turn)), place);
            frame.set(place);
            int colour = bodies.bodySource(i).bone.startsWith("obstacle_")
                    ? OBSTACLE
                    : bodies.isSimulating(i) ? ROPE : FOLLOWING;
            lines.body(
                    bodies,
                    i,
                    frame,
                    (ax, ay, az, bx, by, bz) -> line(guiContext, cx, cy, ax, ay, az, bx, by, bz, colour));
        }
        Vector2f p = project(cx, cy, (float) at.x, (float) at.y, (float) at.z);
        DrawerHelper.drawLines(
                guiContext.graphics, List.of(new Vector2f(p.x - 4, p.y), new Vector2f(p.x + 4, p.y)), JOINT, JOINT, 1);
        DrawerHelper.drawLines(
                guiContext.graphics, List.of(new Vector2f(p.x, p.y - 4), new Vector2f(p.x, p.y + 4)), JOINT, JOINT, 1);
    }

    /** A segment in the rig's space, which is where the point is: the drag moves the rig. */
    private void line(
            GUIContext guiContext,
            float cx,
            float cy,
            float ax,
            float ay,
            float az,
            float bx,
            float by,
            float bz,
            int colour) {
        Vector2f a = project(cx, cy, ax + (float) at.x, ay + (float) at.y, az + (float) at.z);
        Vector2f b = project(cx, cy, bx + (float) at.x, by + (float) at.y, bz + (float) at.z);
        DrawerHelper.drawLines(guiContext.graphics, List.of(a, b), colour, colour, 1);
    }

    private static Vector2f project(float cx, float cy, float x, float y, float z) {
        float sx = (float) (x * Math.cos(YAW) + z * Math.sin(YAW));
        float depth = (float) (-x * Math.sin(YAW) + z * Math.cos(YAW));
        float sy = (float) (y * Math.cos(PITCH) - depth * Math.sin(PITCH));
        return new Vector2f(cx + sx * SCALE, cy - sy * SCALE);
    }

    /**
     * The rope: a point to hang from and eight links below it, each a thin box of its own vertices weighted wholly to its
     * bone — what the chain generator fits a body around, as it fits one around a braid on a model. Beside it, roots of their
     * own for the obstacles, modelled far off: as made, nothing of the rope touches them.
     */
    private record Rope(Skeleton skeleton, ChainGenerator.Fits fits) {

        static int obstacleJoint(int index) {
            return LINKS + 1 + index;
        }

        static String obstacleBone(int index) {
            return "obstacle_" + index;
        }

        static Rope make() {
            int n = LINKS + 1;
            Joint[] joints = new Joint[n + MAX_OBSTACLES];
            joints[0] = new Joint("anchor", -1);
            for (int i = 1; i < n; i++) {
                joints[i] = new Joint("link_" + i, i - 1);
            }
            LocalPose bind = new LocalPose(joints.length);
            bind.identity();
            for (int i = 1; i < n; i++) {
                bind.setTranslation(i, 0, i == 1 ? 0 : -LINK, 0);
            }
            for (int i = 0; i < MAX_OBSTACLES; i++) {
                joints[obstacleJoint(i)] = new Joint(obstacleBone(i), -1);
                bind.setTranslation(obstacleJoint(i), i, 100, 0);
            }
            Skeleton skeleton = new Skeleton(joints, bind);
            float[] positions = new float[LINKS * 24 * 3], normals = new float[LINKS * 24 * 3];
            byte[] skin = new byte[LINKS * 24 * 4];
            float[] weights = new float[LINKS * 24 * 4];
            int[] indices = new int[LINKS * 36];
            String[] names = new String[n];
            Matrix4f[] inverseBinds = new Matrix4f[n];
            names[0] = "anchor";
            inverseBinds[0] = new Matrix4f();
            for (int link = 0; link < LINKS; link++) {
                int joint = link + 1;
                names[joint] = joints[joint].name();
                float top = -link * LINK;
                inverseBinds[joint] = new Matrix4f().translation(0, -top, 0);
                box(link, joint, top, positions, normals, skin, weights, indices);
            }
            SubMesh sub = new SubMesh(0, positions, normals, new float[2 * LINKS * 24], null, skin, weights, indices);
            Mesh mesh = new Mesh("es_chain_preset_rope", names, inverseBinds, new SubMesh[] {sub});
            return new Rope(skeleton, new ChainGenerator.Fits(skeleton, List.of(mesh)));
        }

        /** One link's box, six faces of their own four vertices, wound outward. */
        private static void box(
                int link,
                int joint,
                float top,
                float[] positions,
                float[] normals,
                byte[] skin,
                float[] weights,
                int[] indices) {
            float[] lo = {-HALF_WIDTH, top - LINK, -HALF_WIDTH}, hi = {HALF_WIDTH, top, HALF_WIDTH};
            int vertex = link * 24, index = link * 36;
            for (int axis = 0; axis < 3; axis++) {
                for (int side = 0; side < 2; side++) {
                    int u = (axis + 1) % 3, v = (axis + 2) % 3, base = vertex;
                    float[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
                    for (float[] corner : corners) {
                        float[] p = new float[3];
                        p[axis] = side == 0 ? lo[axis] : hi[axis];
                        p[u] = corner[0] == 0 ? lo[u] : hi[u];
                        p[v] = corner[1] == 0 ? lo[v] : hi[v];
                        System.arraycopy(p, 0, positions, vertex * 3, 3);
                        normals[vertex * 3 + axis] = side == 0 ? -1 : 1;
                        skin[vertex * 4] = (byte) joint;
                        weights[vertex * 4] = 1;
                        vertex++;
                    }
                    int[] quad = side == 1 ? new int[] {0, 1, 2, 0, 2, 3} : new int[] {0, 2, 1, 0, 3, 2};
                    for (int q : quad) {
                        indices[index++] = base + q;
                    }
                }
            }
        }

        /**
         * The rope's bodies and joints for {@code settings}: the point it hangs from following, the links a chain, and an
         * obstacle following for each of {@code obstacles} — made before the chain, which writes what it meets of them.
         */
        PhysicsAsset asset(PhysicsChain settings, List<ObstacleKind> obstacles) {
            PhysicsAsset asset = new PhysicsAsset();
            PhysicsBody anchor = PhysicsAssetEdits.bodyFor(asset, "anchor", false);
            anchor.shapes.add(PhysicsShape.sphere(0.03f));
            anchor.physicsType = PhysicsType.KINEMATIC;
            for (int i = 0; i < obstacles.size(); i++) {
                PhysicsBody obstacle = PhysicsAssetEdits.bodyFor(asset, obstacleBone(i), false);
                obstacle.shapes.add(obstacles.get(i).shape());
                obstacle.physicsType = PhysicsType.KINEMATIC;
            }
            PhysicsChain chain = new PhysicsChain().setSettings(settings);
            chain.id = ChainGenerator.newId(asset);
            chain.name = "rope";
            chain.roots.add("link_1");
            asset.chains.add(chain);
            ChainGenerator.makeAll(asset, fits);
            return asset;
        }
    }
}
