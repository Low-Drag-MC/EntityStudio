package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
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
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A six-segment ribbon that is moved by nothing but the body carrying it.</b>
 *
 * <h2>Why this exists beside the fox</h2>
 *
 * <p>{@link FoxExample} answers "does a physics chain work on a real imported rig". It cannot answer
 * <i>what the body's own movement contributes</i>, and that is the question an author actually asks —
 * because the fox's walk clip animates the tail itself, and animation always wins: doc 29 says so in
 * as many words ("走路时如果 Walk 片段本身把尾巴画得很活，模拟就只是在动画上加一层滞后"). Anything
 * measured on the fox while it walks is measuring the clip plus the solver, with no way to separate
 * them.
 *
 * <p>So this rig has <b>no animation at all</b>. The blueprint is one Anim Dynamics node with its
 * {@code source} pose pin <b>left unwired</b>, which the compiler substitutes with a
 * {@code BindPoseNode} — Unreal's reference-pose semantics. The reference pose is a ribbon hanging
 * straight down, so <b>every</b> departure from straight down was produced by the solver, and the only
 * things that can produce one are gravity (which points along the ribbon and therefore bends nothing)
 * and the two injections that carry the body's motion into the simulation space.
 *
 * <h2>What it is</h2>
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
 * <p>⚠️ <b>Authored in blocks</b>: one model unit is one block, so {@code modelUnitsPerBlock} is 1 and
 * every number on the node means exactly what it says. The fox is eighty units to its own height and
 * everything there has to be read as a fraction of a bone; here a threshold can be written in blocks.
 *
 * <p>⚠️ <b>The checkerboard is not a bug.</b> A mesh built from code has no image, and an empty base
 * colour resolves to Minecraft's missing texture ({@code TextureSources.resolve}). It is left that way
 * on purpose: the pattern is what makes a twist or a fold legible on a flat strip, and nobody will
 * mistake this for art.
 *
 * <h2>The numbers, and where they come from</h2>
 *
 * <p>The injection is {@code −(acc × componentLinearAccScale + vel × componentLinearVelScale)} in the
 * simulation's space, clamped ({@code AnimDynamicsSim.sampleMotion}). Gravity is 32 blocks/s²
 * ({@code AnimationBlueprintComponent.gravityOf}: Minecraft's 0.08 per tick squared). So a hanging
 * chain leans by {@code atan(injected / 32)}:
 *
 * <ul>
 *   <li><b>{@link #VEL_SCALE} = 3</b>, so walking at 4 blocks/s injects 12 blocks/s² and the ribbon
 *       trails at about 20°. This is the knob the fox leaves at Unreal's zero, and the reason the fox
 *       looks inert at a steady speed: with velocity contributing nothing, a constant-speed walk has
 *       no acceleration in it and injects <b>nothing at all</b>.</li>
 *   <li><b>{@code componentLinearAccScale} stays at its default 1</b>, which is what throws the ribbon
 *       on the step you start and the step you stop.</li>
 *   <li><b>{@link #SWING_ANGLE} = 40°</b> on each of the two swing axes, measured against where the
 *       <i>animation</i> puts that bone (doc 29 §2.1 deviation 1) — so every segment is bounded against
 *       straight down rather than against the one above it, and the ribbon cannot fold up however hard
 *       it is thrown. ⚠️ Being per axis it is a rounded box rather than a cone: 40° along either axis
 *       and {@code 2·asin(sin(20°)·√2)} ≈ 58° on the diagonal.</li>
 *   <li><b>No angular spring.</b> The fox's tail has one — it is what makes a tail a tail rather than a
 *       rope — and a ribbon is exactly the thing that should not: it has no stiffness of its own, so
 *       stiffness is left at Unreal's zero.</li>
 *   <li><b>{@code simSpaceAngularAlpha} stays at 0</b>, Unreal's default and ours. Turning on the spot
 *       therefore does <i>not</i> throw the ribbon, which is deliberate and documented on the field: a
 *       Minecraft body's yaw moves tens of degrees in one tick and the centrifugal term squares it.</li>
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
     * How far <b>behind</b> the body the anchor sits, in blocks.
     *
     * <p>⚠️ Not decoration: hung on the centre line it is <i>inside</i> whatever is wearing it. A player
     * is 0.6 blocks wide, so the first screenshot of this example was a ribbon drawn through the middle
     * of a torso, visible only where it poked out. Worn on the back it is a sash, which is also what a
     * ribbon is for.
     *
     * <p>⚠️⚠️ <b>Model {@code +Z} is the body's BACK.</b> The prefab's own frame is turned 180° from the
     * level's when the wearer faces {@code +Z} — measured, not assumed: walking toward world {@code +Z}
     * the drag pushed the tip to model {@code +Z} and to world {@code −Z} in the same instant
     * ({@code RibbonPhysicsScenario}, which asserts that direction in the level's axes for this reason).
     */
    public static final float ANCHOR_BACK = 0.25f;
    /** Half the width of each strip, in blocks. */
    private static final float HALF_WIDTH = 0.14f;

    /** See the class note: the knob that makes a steady walk visible at all. */
    public static final float VEL_SCALE = 3f;
    /**
     * How far a segment may swing from where the animation puts it, per swing axis, in degrees.
     *
     * <p>⚠️ Not a cone: the constraint is {@code Angular} (see {@link #blueprint}), which bounds the two
     * swing axes separately — so this is the limit along either axis and about 58° on the diagonal.
     */
    public static final float SWING_ANGLE = 40f;

    private RibbonExample() {
    }

    /** {@code Ribbon_1} … {@code Ribbon_6}, one-based because the anchor is not one of them. */
    public static String segment(int index) {
        return "Ribbon_" + index;
    }

    /**
     * Writes the skeleton, the mesh, the material, the blueprint and the prefab, and hands back the
     * prefab's id.
     *
     * <p>Every one of those is built here rather than imported. The rig is eight joints and the mesh is
     * twenty-eight vertices, so a {@code .glb} to carry them would be a binary blob nobody can read in
     * a diff, for a subject whose whole point is that its geometry is trivial and known.
     *
     * @param name the prefab's name; the assets are named after it
     */
    public static ResourceLocation install(String name) {
        String skeletonRef = CharacterExample.writeAsset(SkeletonResource.INSTANCE, name, skeleton());
        String meshRef = CharacterExample.writeAsset(MeshResource.INSTANCE, name, mesh(name));
        String materialRef = CharacterExample.writeAsset(MaterialResource.INSTANCE, name,
                MaterialData.defaultMaterial(name).withTwoSided(true));

        String blueprintRef = CharacterExample.writeAsset(AnimationBlueprintResource.INSTANCE,
                name + "Ribbon", AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint()));

        // ⚠️ The overload that takes a mesh and a skeleton rather than an imported source: it builds the
        // same tree an import would — one object per joint holding the bind pose, a renderer bound to
        // the mesh's own joint table — which is what the blueprint needs to have something to pose.
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), meshRef, skeletonRef);
        if (root == null) {
            throw new IllegalStateException("PrefabBuilder produced nothing for the ribbon");
        }
        // the model root IS the prefab root, exactly as an import writes it
        root.setParent(null, false);

        // ⚠️ Assigned here and not by the builder: its material lookup reads the import manifest, and a
        // rig that was never imported has none. Unity's sharedMaterials semantics either way — the
        // renderer names its materials, the mesh is pure geometry.
        List<SkinnedMeshRendererComponent> renderers = new ArrayList<>();
        root.getComponentsInChildren(SkinnedMeshRendererComponent.class, renderers);
        for (SkinnedMeshRendererComponent renderer : renderers) {
            renderer.setMaterials(new String[]{materialRef});
        }

        // the builder leaves an AnimationComponent behind, ready to play a clip it does not have; the
        // blueprint takes over, and takes its RIG across first (the skeleton it resolved and the bone
        // objects it bound) or there is nothing to pose — FoxExample carries the same warning
        AnimationComponent clipPlayer = root.getComponent(AnimationComponent.class);
        var graph = new AnimationBlueprintComponent();
        if (clipPlayer != null) {
            graph.setSkeletonRef(clipPlayer.skeletonRef());
            graph.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);

        // and something to be carried BY. Without a mover the simulation space never moves, and a
        // ribbon that is never carried anywhere only hangs.
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new WalkForwardComponent());
        return CharacterExample.writePrefab(name, root);
    }

    /**
     * <b>The rig</b>: an anchor, six segments straight down, and a leaf.
     *
     * <p>⚠️ The leaf is not decoration. A body's box is fitted to the distance to its child
     * ({@code AnimPhysBodyDefinition}'s zero extents mean "fit the bone"), and the last segment of a
     * chain that ended at a leaf would have no length to be fitted to.
     *
     * <p>⚠️ Straight <b>down</b>, which is also the direction of gravity, and that is the whole design
     * of this subject: gravity along a chain produces tension and no bend, so it cannot contribute to
     * the thing being measured. A ribbon sticking out sideways would sag under its own weight and the
     * sag would be mixed into every reading.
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
     * <b>The geometry</b>: two perpendicular strips through the same joints.
     *
     * <p>⚠️ Two, not one. A single flat strip is invisible edge-on, and the camera that matters is the
     * one behind a walking body — exactly the angle at which a strip bent backwards shows nothing. A
     * "+" cross-section reads as bent from anywhere, for fourteen extra vertices.
     *
     * <p>Each cross-section is weighted entirely to the segment it sits on top of, so the seam between
     * two segments is a hinge and the six segments are individually legible. A smooth two-bone blend
     * would look better and would hide which joint had moved.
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

        // ⚠️ The inverse bind matrices live on the MESH, not on the skeleton (Unity's Mesh.bindposes
        // split), and the bind pose here is a pure stack of translations — so each one is just the
        // joint's height, negated.
        String[] skinJoints = new String[SEGMENTS];
        Matrix4f[] inverseBind = new Matrix4f[SEGMENTS];
        for (int i = 0; i < SEGMENTS; i++) {
            skinJoints[i] = segment(i + 1);
            inverseBind[i] = new Matrix4f().translation(0f, -(ANCHOR_HEIGHT - i * SEGMENT_LENGTH),
                    -ANCHOR_BACK);
        }
        return new Mesh(name, skinJoints, inverseBind,
                new SubMesh[]{new SubMesh(0, positions, normals, uv0, null, joints, weights, indices)});
    }

    /**
     * One node, and deliberately nothing else — see the class note on the unwired pose pin.
     *
     * <p>The body row is the prototype: {@code AnimDynamicsChain.definitionFor} hands the first row to
     * every bone that has none of its own, which is Unreal's
     * {@code UpdateChainPhysicsBodyDefinitions}. So one authored row is six identical segments, and
     * opening this blueprint in the editor turns it into six rows.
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
        // ⚠️⚠️⚠️ <b>Angular rather than the default Cone, because a ribbon must not twist.</b> A cone
        // limits where a bone POINTS and says nothing about its rotation about its own axis — Unreal's
        // {@code ConstrainConeAngle} is the same, it is a swing limit and only that — so under a cone
        // the twist is free and nothing pulls it back: the damping slows the spin, it does not undo it,
        // and the angle wanders. On a brush-shaped tail that is invisible; on a flat strip every
        // segment is seen to curl, which is what was reported here ("每个关节会自旋扭曲的严重").
        //
        // {@code Angular} is the type that has a twist axis, and its twist is driven back to zero every
        // substep ({@code AnimPhysLimits.angularRange}: {@code targetTwist = bias·2·−twist/dt}, which is
        // Unreal's unconditional line too). The two remaining axes keep the same forty degrees the cone
        // had, so the shape of the motion is unchanged — only the curling is gone.
        body.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        // ⚠️ Y because that is the axis the BONE runs along in its own frame: the rig's joints are
        // unrotated and each child sits at −Y of its parent, so {@code AnimDynamicsChain} reads the
        // bone direction as (0,−1,0). On an imported rig it is usually X, and it is per rig — the twist
        // axis is the one thing here that cannot be copied between skeletons without looking.
        body.twistAxis = AnimPhysTwistAxis.AxisY;
        body.angularLimitsMin.set(-SWING_ANGLE, 0f, -SWING_ANGLE);
        body.angularLimitsMax.set(SWING_ANGLE, 0f, SWING_ANGLE);
        setOption(ribbon, "bodies", AnimPhysBodyDefinition.write(body));

        wire(model, ribbon, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }
}
