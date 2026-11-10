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
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.minebox3d.physics.Body;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3d;

import java.util.List;
import java.util.function.Supplier;

/**
 * <b>A chain preset tried on a test rope</b> — eight short links hanging from a point the author drags (or shakes), made
 * into bodies and joints by the chain generator and simulated by the Rigid Body node's solver, as a chain on a character is:
 * what the numbers do, seen before they are put on anything. In world space, so moving the point is what moves the rope —
 * a character's own simulation space takes some of that away. Drawn from the side, turned a little so a swing toward or
 * away from the eye shows.
 */
final class ChainPresetPreview extends UIElement {

    private static final int LINKS = 8;
    /** A link's length and half its width, blocks: a braid's */
    private static final float LINK = 0.1f, HALF_WIDTH = 0.025f;
    private static final float HEIGHT = 170;
    /** Pixels a block: the rope and room to swing in the height */
    private static final float SCALE = 150;
    private static final float YAW = (float) Math.toRadians(30), PITCH = (float) Math.toRadians(12);
    private static final int ROPE = 0xFFFFA040, FOLLOWING = 0xFF5AB4FF, JOINT = 0xFFFFF27A;
    /** A shake: back and forth twice, this far and this long */
    private static final float SHAKE_REACH = 0.35f, SHAKE_SECONDS = 0.8f;

    /** The test rope's rig and skin, made once */
    private static final Rope ROPE_MODEL = Rope.make();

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
    /** Where the rope hangs from, blocks from its rest */
    private final Vector3d at = new Vector3d(), dragged = new Vector3d();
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

    ChainPresetPreview(Supplier<PhysicsChain> settings) {
        this.settings = settings;
        node.simulationSpace = RigidBodySimulationSpace.WorldSpace;
        LocalPose bind = new LocalPose(ROPE_MODEL.skeleton.jointCount());
        ROPE_MODEL.skeleton.copyBindPoseTo(bind);
        pose.computeFrom(ROPE_MODEL.skeleton, bind);
        setId("es_chain_preset_preview");
        // a built-in is tried here too: its tab switches clicks off under everything else
        addClass(com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView.LIVE_WHEN_READ_ONLY);
        layout(l -> l.widthPercent(100).height(HEIGHT));
        style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0xFF1E1E1E))
                .overflowVisible(false).tooltips(Component.translatable("es.physics.chain.preview.tips")));

        UIElement bar = new UIElement();
        bar.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).right(2).top(2).flexDirection(FlexDirection.ROW).gapAll(2));
        Button shake = new Button();
        shake.setText("es.physics.chain.preview.shake").setOnClick(e -> shaking = 0).setId("es_chain_preset_shake");
        Button reset = new Button();
        reset.setText("es.physics.chain.preview.reset").setOnClick(e -> reset()).setId("es_chain_preset_reset");
        bar.addChildren(shake, reset);
        Label hint = new Label();
        hint.setText(Component.translatable(RigidBodySolver.Provider.enabled() ? "es.physics.chain.preview.hint"
                : "es.physics.chain.preview.off"));
        hint.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        hint.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(3).bottom(2));
        addChildren(bar, hint);

        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0 && e.target == this) {
                dragged.set(at);
                shaking = -1;
                startDrag(this, null);
            }
        });
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (getModularUI() != null) {
                dragged.add(e.deltaX / SCALE, -e.deltaY / SCALE, 0);
                float reachX = getContentWidth() / 2 / SCALE, reachY = HEIGHT / 3 / SCALE;
                at.set(Math.max(-reachX, Math.min(reachX, dragged.x)), Math.max(-reachY, Math.min(reachY, dragged.y)), 0);
            }
        });
        addEventListener(UIEvents.REMOVED, e -> {
            if (solver != null) {
                solver.close();
                solver = null;
            }
        });
    }

    /** The rope back at rest under the point's rest. */
    private void reset() {
        at.zero();
        shaking = -1;
        feed.reset = true;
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
        if (built == null || !built.settingsEqual(wanted)) {
            built = new PhysicsChain().setSettings(wanted);
            feed.asset = ROPE_MODEL.asset(built);
            feed.reset = true;
        }
        if (shaking >= 0) {
            shaking += dt;
            at.set(shaking >= SHAKE_SECONDS ? 0 : SHAKE_REACH * Math.sin(shaking / SHAKE_SECONDS * 4 * Math.PI), 0, 0);
            if (shaking >= SHAKE_SECONDS) {
                shaking = -1;
            }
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
        sim.modelToWorld(worldToModel).invertAffine();
        float cx = getContentX() + getContentWidth() / 2, cy = getContentY() + 24;
        for (int i = 0; i < bodies.bodyCount(); i++) {
            Body body = bodies.body(i);
            if (!body.isValid()) {
                continue;
            }
            body.position(position);
            body.rotation(turn);
            worldToModel.mul(place.translation(position).rotate(turnD.set(turn)), place);
            frame.set(place);
            int colour = bodies.isSimulating(i) ? ROPE : FOLLOWING;
            lines.body(bodies, i, frame, (ax, ay, az, bx, by, bz) -> line(guiContext, cx, cy, ax, ay, az, bx, by, bz, colour));
        }
        // the point it hangs from
        Vector2f p = project(cx, cy, (float) at.x, (float) at.y, (float) at.z);
        DrawerHelper.drawLines(guiContext.graphics, List.of(new Vector2f(p.x - 4, p.y), new Vector2f(p.x + 4, p.y)), JOINT, JOINT, 1);
        DrawerHelper.drawLines(guiContext.graphics, List.of(new Vector2f(p.x, p.y - 4), new Vector2f(p.x, p.y + 4)), JOINT, JOINT, 1);
    }

    /** A segment in the rig's space, which is where the point is: the drag moves the rig. */
    private void line(GUIContext guiContext, float cx, float cy, float ax, float ay, float az, float bx, float by, float bz,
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
     * bone — what the chain generator fits a body around, as it fits one around a braid on a model.
     */
    private record Rope(Skeleton skeleton, ChainGenerator.Fits fits) {

        static Rope make() {
            int n = LINKS + 1;
            Joint[] joints = new Joint[n];
            joints[0] = new Joint("anchor", -1);
            for (int i = 1; i < n; i++) {
                joints[i] = new Joint("link_" + i, i - 1);
            }
            LocalPose bind = new LocalPose(n);
            bind.identity();
            for (int i = 1; i < n; i++) {
                bind.setTranslation(i, 0, i == 1 ? 0 : -LINK, 0);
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
            Mesh mesh = new Mesh("es_chain_preset_rope", names, inverseBinds, new SubMesh[]{sub});
            return new Rope(skeleton, new ChainGenerator.Fits(skeleton, List.of(mesh)));
        }

        /** One link's box, six faces of their own four vertices, wound outward. */
        private static void box(int link, int joint, float top, float[] positions, float[] normals, byte[] skin,
                                float[] weights, int[] indices) {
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
                    int[] quad = side == 1 ? new int[]{0, 1, 2, 0, 2, 3} : new int[]{0, 2, 1, 0, 3, 2};
                    for (int q : quad) {
                        indices[index++] = base + q;
                    }
                }
            }
        }

        /** The rope's bodies and joints for {@code settings}: the point it hangs from following, the links a chain. */
        PhysicsAsset asset(PhysicsChain settings) {
            PhysicsAsset asset = new PhysicsAsset();
            PhysicsBody anchor = PhysicsAssetEdits.bodyFor(asset, "anchor", false);
            anchor.shapes.add(PhysicsShape.sphere(0.03f));
            anchor.physicsType = PhysicsType.KINEMATIC;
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
