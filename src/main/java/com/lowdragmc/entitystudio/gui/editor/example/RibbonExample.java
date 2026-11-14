package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector2f;

/**
 * A six-segment ribbon that is moved by nothing but the body carrying it.
 *
 * <p>{@link FoxExample} answers "does a physics chain work on a real imported rig". It cannot answer what the body's
 * own movement contributes, which is the question an author asks: the fox's walk clip animates the tail itself, and
 * animation always wins (doc 29: "走路时如果 Walk 片段本身把尾巴画得很活，模拟就只是在动画上加一层滞后"), so anything
 * measured on the fox while it walks is the clip plus the solver, with no way to separate them.
 *
 * <p>So this rig has no animation at all. The blueprint is one Anim Dynamics node with its {@code source} pose pin
 * left unwired, which the compiler substitutes with a {@code BindPoseNode} — Unreal's reference-pose semantics. The
 * reference pose hangs straight down, so every departure from straight down is the solver's, and the only things that
 * can produce one are gravity (along the ribbon, so it bends nothing) and the two injections that carry the body's
 * motion into the simulation space.
 *
 * <pre>
 * Skeleton   Ribbon_Anchor            at (0, 1.4, 0) — roughly an upper back
 *              └ Ribbon_1 … Ribbon_6  six 0.2-block segments, straight down
 *                  └ Ribbon_Tip       so the last segment HAS a length (a leaf bone has none)
 * Mesh       two perpendicular strips through the same joints — a "+" cross-section, so the
 *            ribbon reads as bent from any camera angle instead of vanishing edge-on
 * Blueprint  [Anim Dynamics: Ribbon_1] → Output Pose      (source unwired ⇒ bind pose)
 * Prefab     the rig + a mover + Walk Forward, so `/es walk 4` sends it somewhere
 * </pre>
 *
 * <p>Authored in blocks: one model unit is one block, so the simulation's {@code modelUnitsPerBlock} is 1 and every
 * number on the node means exactly what it says.
 *
 * <p>The checkerboard is not a bug. A mesh built from code has no image, and an empty base colour resolves to
 * Minecraft's missing texture ({@code TextureSourceResolvers.resolve}). Left that way on purpose: the pattern is what
 * makes a twist or a fold legible on a flat strip.
 *
 * <p>The numbers. The injection is {@code −(acc × componentLinearAccScale + vel × componentLinearVelScale)} in the
 * simulation's space, clamped ({@code AnimDynamicsSim.sampleMotion}); gravity is 32 blocks/s²
 * ({@code AnimationBlueprintComponent.gravityOf}: Minecraft's 0.08 per tick squared). So a hanging chain leans by
 * {@code atan(injected / 32)}:
 *
 * <ul>
 *   <li>{@link #VEL_SCALE} = 3: walking at 4 blocks/s injects 12 blocks/s² and the ribbon trails at about 20°. The fox
 *       leaves this at Unreal's zero, which is why it looks inert at a steady speed: a constant-speed walk has no
 *       acceleration in it, so with velocity contributing nothing it injects nothing at all.
 *   <li>{@code componentLinearAccScale} stays at its default 1, which throws the ribbon on the step you start and the
 *       step you stop.
 *   <li>{@link #SWING_ANGLE} = 40° on each of the two swing axes, measured against where the animation puts that bone
 *       (doc 29 §2.1, deviation 1): every segment is bounded against straight down rather than against the one above
 *       it, so the ribbon cannot fold up however hard it is thrown. Per axis, so a rounded box rather than a cone: 40°
 *       along either axis and {@code 2·asin(sin(20°)·√2)} ≈ 58° on the diagonal.
 *   <li>No angular spring. The fox's tail has one — it is what makes a tail a tail rather than a rope — but a ribbon has no
 *       stiffness of its own, so it is left at Unreal's zero.
 *   <li>{@code simSpaceAngularAlpha} stays at 0, Unreal's default and ours, so turning on the spot does not throw the
 *       ribbon. Deliberate, and documented on the field: a Minecraft body's yaw moves tens of degrees in one tick and
 *       the centrifugal term squares it.
 * </ul>
 */
public final class RibbonExample {

    /** Six, as the report asked for — and enough joints for a fold to be visible rather than inferred. */
    public static final int SEGMENTS = 6;

    /** The joint the chain hangs from. Not simulated: it is what the body carries. */
    public static final String ANCHOR = "Ribbon_Anchor";
    /** The leaf past the last segment, so that segment has a length to be fitted to. */
    public static final String TIP = "Ribbon_Tip";

    /** In blocks. Six of them is 1.2, which hangs from an upper back to a knee. */
    public static final float SEGMENT_LENGTH = 0.2f;
    /** How high the anchor sits above the prefab's root, in blocks — an upper back on a player. */
    public static final float ANCHOR_HEIGHT = 1.4f;
    /**
     * How far behind the body the anchor sits, in blocks. Not decoration: hung on the centre line the ribbon is inside
     * whatever wears it (a player is 0.6 blocks wide) and shows only where it pokes out of the torso. Worn on the back
     * it is a sash, which is also what a ribbon is for.
     *
     * <p>Model {@code +Z} is the body's back: the prefab's own frame is turned 180° from the level's when the wearer
     * faces {@code +Z}. Measured, not assumed — walking toward world {@code +Z} the drag pushed the tip to model
     * {@code +Z} and world {@code −Z} at once — which is why {@code RibbonPhysicsScenario} asserts the direction in the
     * level's axes.
     */
    public static final float ANCHOR_BACK = 0.25f;
    /** Half the width of each strip, in blocks. */
    private static final float HALF_WIDTH = 0.14f;

    /** See the class note: the knob that makes a steady walk visible at all. */
    public static final float VEL_SCALE = 3f;
    /**
     * How far a segment may swing from where the animation puts it, per swing axis, in degrees. Not a cone: the
     * constraint is {@code Angular} (see {@link #blueprint}), which bounds the two swing axes separately, so this is
     * the limit along either axis and about 58° on the diagonal.
     */
    public static final float SWING_ANGLE = 40f;

    private RibbonExample() {}

    /** {@code Ribbon_1} … {@code Ribbon_6}, one-based because the anchor is not one of them. */
    public static String segment(int index) {
        return "Ribbon_" + index;
    }

    /**
     * Writes the skeleton, the mesh, the material, the blueprint and the prefab, and hands back the prefab's id.
     *
     * <p>All built here rather than imported: the rig is eight joints and the mesh twenty-eight vertices, and a
     * {@code .glb} carrying them would be a binary blob nobody can read in a diff, for a subject whose point is that
     * its geometry is trivial and known.
     *
     * @param name the prefab's name; the assets are named after it
     */
    public static ResourceLocation install(String name) {
        String skeletonRef = CharacterExample.writeAsset(SkeletonResource.INSTANCE, name, skeleton());
        String meshRef = CharacterExample.writeAsset(MeshResource.INSTANCE, name, mesh(name));
        String materialRef = CharacterExample.writeAsset(
                MaterialResource.INSTANCE,
                name,
                MaterialData.defaultMaterial(name).withTwoSided(true));

        String blueprintRef = CharacterExample.writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Ribbon",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint()));

        // the overload taking a mesh and a skeleton rather than an imported source builds the same tree an import
        // would — an object per joint holding the bind pose, a renderer bound to the mesh's own joint table — which
        // the blueprint needs to have something to pose
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), meshRef, skeletonRef);
        if (root == null) {
            throw new IllegalStateException("PrefabBuilder produced nothing for the ribbon");
        }
        // the model root is the prefab root, as an import writes it
        root.setParent(null, false);

        // assigned here, not by the builder: its material lookup reads the import manifest, which a rig never
        // imported does not have. Unity's sharedMaterials either way: the renderer names its materials, the mesh is
        // pure geometry
        List<SkinnedMeshRendererComponent> renderers = new ArrayList<>();
        root.getComponentsInChildren(SkinnedMeshRendererComponent.class, renderers);
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.setMaterials(new String[] {materialRef});
        }

        // the builder leaves an AnimationComponent with no clip to play; the blueprint replaces it, taking its rig
        // across first (the skeleton it resolved and the bone objects it bound) or there is nothing to pose
        AnimationComponent clipPlayer = root.getComponent(AnimationComponent.class);
        var graph = new AnimationBlueprintComponent();
        if (clipPlayer != null) {
            graph.setSkeletonRef(clipPlayer.skeletonRef());
            graph.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);

        // and something to be carried by: without a mover the simulation space never moves, and the ribbon only hangs
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new WalkForwardComponent());
        return CharacterExample.writePrefab(name, root);
    }

    /**
     * The rig: an anchor, six segments straight down, and a leaf.
     *
     * <p>The leaf is not decoration: a body's box is fitted to the distance to its child
     * ({@code AnimPhysBodyDefinition}'s zero extents mean "fit the bone"), and without it the last segment would be a
     * leaf with no length to be fitted to.
     *
     * <p>Straight down, along gravity, is the whole design of this subject: gravity along a chain produces tension and
     * no bend, so it cannot contribute to what is measured. A ribbon sticking out sideways would sag under its own
     * weight, and the sag would be mixed into every reading.
     */
    public static Skeleton skeleton() {
        Joint[] joints = new Joint[SEGMENTS + 2];
        joints[0] = new Joint(ANCHOR, -1);
        for (int i = 1; i <= SEGMENTS; i++) {
            joints[i] = new Joint(segment(i), i - 1);
        }
        joints[SEGMENTS + 1] = new Joint(TIP, SEGMENTS);

        LocalPose bind = new LocalPose(joints.length);
        for (int i = 0; i < joints.length; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
            // the anchor carries the height and the offset to the back; the first segment starts at it,
            // so only the ones after it step down
            float y = i == 0 ? ANCHOR_HEIGHT : (i == 1 ? 0f : -SEGMENT_LENGTH);
            bind.setTranslation(i, 0f, y, i == 0 ? ANCHOR_BACK : 0f);
        }
        return new Skeleton(joints, bind);
    }

    /**
     * The geometry: two perpendicular strips through the same joints. Two, because a single flat strip is invisible
     * edge-on, and the camera that matters — behind a walking body — is exactly the angle at which a strip bent
     * backwards shows nothing. A "+" cross-section reads as bent from anywhere, for fourteen extra vertices.
     *
     * <p>Each cross-section is weighted entirely to the segment it sits on, so the seam between two segments is a
     * hinge and each segment is legible on its own. A smooth two-bone blend would look better and hide which joint had
     * moved.
     */
    public static Mesh mesh(String name) {
        int sections = SEGMENTS + 1;
        int blades = 2;
        int vertices = sections * 2 * blades;

        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] joints = new byte[vertices * 4];
        float[] weights = new float[vertices * 4];
        int[] indices = new int[SEGMENTS * blades * 6];

        int vertex = 0;
        int index = 0;
        for (int blade = 0; blade < blades; blade++) {
            boolean alongX = blade == 0;
            int first = vertex;
            for (int section = 0; section < sections; section++) {
                float y = ANCHOR_HEIGHT - section * SEGMENT_LENGTH;
                for (int side = 0; side < 2; side++) {
                    float offset = side == 0 ? -HALF_WIDTH : HALF_WIDTH;
                    positions[vertex * 3] = alongX ? offset : 0f;
                    positions[vertex * 3 + 1] = y;
                    positions[vertex * 3 + 2] = ANCHOR_BACK + (alongX ? 0f : offset);
                    // the face normal of the blade's own plane; the material is two-sided, so which way
                    // it points only decides which side is the lit one
                    normals[vertex * 3] = alongX ? 0f : 1f;
                    normals[vertex * 3 + 2] = alongX ? 1f : 0f;
                    uv0[vertex * 2] = side;
                    uv0[vertex * 2 + 1] = (float) section / SEGMENTS;
                    // the segment this cross-section stands on, and the tip borrows the last one
                    joints[vertex * 4] = (byte) Math.min(section, SEGMENTS - 1);
                    weights[vertex * 4] = 1f;
                    vertex++;
                }
            }
            for (int segment = 0; segment < SEGMENTS; segment++) {
                int a = first + segment * 2;
                indices[index++] = a;
                indices[index++] = a + 2;
                indices[index++] = a + 1;
                indices[index++] = a + 1;
                indices[index++] = a + 2;
                indices[index++] = a + 3;
            }
        }

        // the inverse bind matrices live on the mesh, not the skeleton (Unity's Mesh.bindposes split), and the bind
        // pose here is a pure stack of translations, so each is just the joint's position (height and offset to the
        // back), negated
        String[] skinJoints = new String[SEGMENTS];
        Matrix4f[] inverseBind = new Matrix4f[SEGMENTS];
        for (int i = 0; i < SEGMENTS; i++) {
            skinJoints[i] = segment(i + 1);
            inverseBind[i] = new Matrix4f().translation(0f, -(ANCHOR_HEIGHT - i * SEGMENT_LENGTH), -ANCHOR_BACK);
        }
        return new Mesh(name, skinJoints, inverseBind, new SubMesh[] {
            new SubMesh(0, positions, normals, uv0, null, joints, weights, indices)
        });
    }

    /**
     * One node, and deliberately nothing else — see the class note on the unwired pose pin.
     *
     * <p>The body row is the prototype: {@code AnimDynamicsChain.definitionFor} hands the first row to every bone that
     * has none of its own, as Unreal's {@code UpdateChainPhysicsBodyDefinitions} does. So one authored row is six
     * identical segments, and opening this blueprint in the editor turns it into six rows.
     */
    private static AnimationBlueprint blueprint() {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        CustomGraphModelImpl model = main.graphModel;

        NodeModel ribbon = addNode(model, AnimDynamicsEditorNode.class, new Vector2f(-260, 0));
        setOption(ribbon, "rootBone", BoneName.of(segment(1)));
        setOption(ribbon, "tipBone", BoneName.of(segment(SEGMENTS)));
        setOption(ribbon, "componentLinearVelScale", VEL_SCALE);
        // stated rather than left implicit: a ribbon has no stiffness of its own, and this is the one
        // number that separates it from the fox's tail
        setOption(ribbon, "angularSpringConstant", 0f);

        var body = new AnimPhysBodyDefinition();
        body.boundBone = BoneName.of(segment(1));
        // Angular rather than the default Cone, because a ribbon must not twist. A cone limits where a bone points and
        // says nothing about its rotation about its own axis (Unreal's ConstrainConeAngle is likewise a swing limit
        // only), so under a cone the twist is free and nothing pulls it back: damping slows the spin, it does not undo
        // it, and the angle wanders. Invisible on a brush-shaped tail; on a flat strip every segment is seen to curl,
        // which is what was reported here ("每个关节会自旋扭曲的严重").
        //
        // Angular has a twist axis, and its twist is driven back to zero every substep (AnimPhysLimits.angularRange:
        // targetTwist = bias·2·−twist/dt, unconditionally, as Unreal's). The other two axes keep the forty degrees the
        // cone had, so the shape of the motion is unchanged; only the curling is gone.
        body.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        // Y because the bone runs along it in its own frame: the joints are unrotated and each child sits at −Y of its
        // parent, so AnimDynamicsChain reads the bone direction as (0,−1,0). On an imported rig it is usually X. It is
        // per rig: the one thing here that cannot be copied between skeletons without looking.
        body.twistAxis = AnimPhysTwistAxis.AxisY;
        body.angularLimitsMin.set(-SWING_ANGLE, 0f, -SWING_ANGLE);
        body.angularLimitsMax.set(SWING_ANGLE, 0f, SWING_ANGLE);
        setOption(ribbon, "bodies", AnimPhysBodyDefinition.write(body));

        wire(model, ribbon, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }
}
