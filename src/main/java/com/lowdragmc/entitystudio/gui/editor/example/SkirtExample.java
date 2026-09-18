package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>Cloth authored as bones</b>: eleven four-bone skirt panels and a seven-bone sash, each its own
 * Anim Dynamics chain. {@link FoxExample} is one chain on a tail and {@link RibbonExample} one chain
 * on a code-built rig; this is the shape an author actually meets.
 *
 * <pre>
 * Anim Graph   (nothing) → [Anim Dynamics: Skirt_Front_01_L] → … → [Anim Dynamics: piaodai.000] → Output Pose
 *                           each one's Alpha ← SkirtAlpha
 * Prefab       the rig + a mover + Walk Forward, so `/es walk 3` sends it somewhere
 * </pre>
 *
 * <p>One node per chain is Unreal's shape rather than a limitation we chose:
 * {@code FAnimNode_AnimDynamics} simulates one bone or one bound-bone-to-chain-end run, and a
 * character with a skirt there has one node per panel wired in series. They do not interact, so the
 * order they are wired in does not matter.
 *
 * <p>⚠️ <b>The source has no clips at all</b> (see {@link #IMPORT}), so the first node's
 * {@code source} pin is left unwired and the compiler substitutes the bind pose — Unreal's
 * reference-pose semantics. The bind pose is a skirt hanging in a cone around the hips, so
 * everything that moves is the solver, which is what makes this a demonstration.
 */
public final class SkirtExample {

    /** The managed file this recipe is about, and the name the library entry gets. */
    public static final String SOURCE_FILE = "skirt.glb";
    public static final String SOURCE_NAME = "skirt";

    /**
     * The model's height in its own units, across every <b>skinned</b> mesh: the head reaches
     * {@code y = 2.022} and the feet sit on {@code y = 0}.
     *
     * <p>⚠️ Measured here because Fit Height cannot do it. {@code GltfImporter.fittedScale} brings the
     * <b>tallest single mesh</b> to the target, which is right for a character exported as one piece
     * and wrong for this file: it comes in as thirteen meshes whose tallest is a leg at 0.97 units, so
     * fitting it to 1.9 makes the character 3.9 blocks tall.
     */
    public static final float AUTHORED_UNITS_TALL = 2.0224f;

    /**
     * Three per-file facts a person would answer in the Resources panel, every one of which is
     * <b>silent</b> when it is wrong.
     *
     * <ul>
     *   <li><b>The scale is given, not fitted</b> — {@link #AUTHORED_UNITS_TALL}. The character comes
     *       out {@code ESObject.AUTHORED_HEIGHT} tall, which makes every number below a real number of
     *       blocks.</li>
     *   <li><b>No 180° flip.</b> This export already faces {@code −Z} — {@code Skirt_Front_*} sits at
     *       negative {@code z} and {@code *_L} at negative {@code x} — which is the way Minecraft's own
     *       models face. Flipping it (the default, because most exports need it) simply turns the
     *       character back to front.</li>
     *   <li><b>No animations.</b> The file's one "animation" has a single key on every one of its 354
     *       channels: a pose, not a motion. Importing it would write a zero-length clip and hang an
     *       {@code AnimationComponent} on the prefab to play it.</li>
     * </ul>
     */
    private static final ImportSettings IMPORT = new ImportSettings(
            ESObject.AUTHORED_HEIGHT / AUTHORED_UNITS_TALL,
            false,      // rotateY180 — authored −Z forward
            false,      // importAnimations — its one animation is a single key
            true,       // defaultLoop — moot with no clips
            false,      // extractRootMotion — moot with no clips
            0f);        // fitHeight — 0 means "use the scale above"

    /** Where the chains live on the rig: eleven skirt panels of four bones, plus the front sash. */
    public static final List<Chain> CHAINS = List.of(
            panel("Skirt_Front", "L"), panel("Skirt_Front", "R"),
            panel("Skirt_FrontSide", "L"), panel("Skirt_FrontSide", "R"),
            panel("Skirt_Side", "L"), panel("Skirt_Side", "R"),
            panel("Skirt_BackSide", "L"), panel("Skirt_BackSide", "R"),
            panel("Skirt_Back", "L"), panel("Skirt_Back", "R"),
            panel("Skirt_BackCenter", "C"),
            new Chain(List.of("piaodai.000", "piaodai.001", "piaodai.002", "piaodai.003",
                    "piaodai.004", "piaodai.005", "piaodai.006")));

    /** {@code <base>_01_<side>} … {@code _04_<side>}, which is how this rig names a skirt panel. */
    private static Chain panel(String base, String side) {
        List<String> bones = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            bones.add(base + "_0" + i + "_" + side);
        }
        return new Chain(List.copyOf(bones));
    }

    /**
     * One simulated panel, waist first — every bone rather than the two ends, because {@link #rows}
     * authors a row per bone. A chain whose links are all configured alike is a board with hinges.
     */
    public record Chain(List<String> bones) {

        public String root() {
            return bones.getFirst();
        }

        public String tip() {
            return bones.getLast();
        }
    }

    /** The thighs the panels are not allowed through — the bones the limit balls ride on. */
    public static final String THIGH_L = "Datui_L";
    public static final String THIGH_R = "Datui_R";

    /** How much of each chain's answer is used: 0 is the bind pose untouched, 1 is all of it. */
    public static final String ALPHA = "SkirtAlpha";

    // ---- the numbers ----

    /**
     * Half the thickness of a panel link, in blocks. Also the clearance the limit balls keep —
     * {@code AnimPhysLimits.sphericalOuter} subtracts it, so a panel stops a finger's width off the
     * leg rather than with its centre line on the surface.
     */
    public static final float THICKNESS = 0.04f;

    /**
     * How far the link at the <b>waist</b> may swing from where the bind pose puts it, per swing axis,
     * in degrees — deliberately small.
     *
     * <p>⚠️⚠️ A waistband is sewn to a body and a hem is not, so they are not the same joint. Give
     * every link the same limit and the whole panel hinges at the waist and comes along in one piece:
     * measured at a uniform 25°, the waist link sat 10.7° off the bind pose and the hem link
     * <b>4.0°</b> — the hem moving <i>less</i> is the signature of a rotating board rather than of
     * cloth. Holding the waist and opening the hem ({@link #SWING_AT_HEM}) turns that ratio the right
     * way up (8.8° against 13.8°) and keeps more of the flare, 0.216 blocks of hem radius against
     * 0.202, because the panel can no longer rotate in as a whole.
     */
    public static final float SWING_AT_WAIST = 8f;

    /**
     * And at the hem, where nothing holds it. Per axis rather than a cone (see {@link #rows}), so
     * about 73° on the diagonal — generous on purpose, because this is a limit and not a target: what
     * the hem does is set by the spring and by gravity, and a limit it never reaches costs nothing.
     */
    public static final float SWING_AT_HEM = 50f;

    /**
     * How hard each link is pulled back to the bind pose, per radian of error.
     *
     * <p>⚠️⚠️⚠️ <b>Far lower than the fox's 120 ({@link FoxExample#TAIL_ANGULAR_SPRING}), and not
     * because a skirt is softer than a tail.</b> The spring is an explicit force and a body's inertia
     * goes with the <b>square</b> of its bone, so a constant that is gentle on a fox's tail is violent
     * on a 0.16-block hem: the joint constraint cannot take the velocity back and <b>the chain comes
     * apart</b>. At 60 the skirt hung past the character's feet with panels stretched to five times
     * their own length, which reads as a broken import rather than as a number being too big.
     * {@code AnimDynamicsChainTest} has the measured table.
     *
     * <p>⚠️⚠️ A stiff spring is also what makes cloth read as one rigid piece and as a jelly: it holds
     * every link hard against its own bind direction, so the links barely differ from each other or
     * from one another's phase, and it puts the swing's natural frequency up where the motion reads as
     * a wobble rather than as cloth falling. At 3 the panels move about three times as far
     * ({@code lag} 0.037 → 0.073 blocks); what keeps the flare is {@link #SWING_AT_WAIST}, not this.
     *
     * <p>⚠️ <b>Not zero</b>, which is Unreal's default. The bind pose is a cone and nothing but
     * stiffness holds the panels out from the legs, so at zero gravity wins and the skirt collapses
     * into a tube around the knees, lying against its limits — free one way and a wall the other.
     * Three makes resting a real equilibrium a little inside the limit.
     */
    public static final float SPRING = 3f;

    /**
     * How fast the swing dies down — Unreal's {@code AngularDamping}, at Unreal's own 0.7.
     *
     * <p>⚠️ Raising it does nothing at this spring, measured: after letting go the swing decays to
     * 0.238 of itself in a second and a half at 0.9 and to 0.251 at 0.7. What is left after the first
     * half second is the panels drifting back on a soft spring, which is over-damped either way, so
     * the damping has nothing to damp. Stated as a constant because the recipe writes it onto every
     * node and a reader should not have to work out whether that was on purpose.
     */
    public static final float ANGULAR_DAMPING = 0.7f;

    /**
     * <b>Twice the default rate, because these bones are a sixth of a block.</b> Unreal's
     * {@code MaxSubstepDeltaTime} and ours both default to 60, which is a rate for limbs: at 60 a
     * 0.16-block link is stable to a spring of about 30 and comes apart at 45, while at 120 it is
     * within one percent of its own length all the way to 60. One extra solver pass per frame per
     * chain, about 4 µs each, for a margin an author cannot fall off.
     */
    public static final int SUBSTEP_HZ = 120;

    /**
     * How much the body's own <b>speed</b> streams the skirt backwards — Unreal's
     * {@code ComponentLinearVelScale}, which it ships at zero.
     *
     * <p>⚠️ Zero is right for a tail, which hangs from an animal whose walk cycle already swings it,
     * and wrong for cloth: a steady walk has no acceleration to inject, so at zero the skirt hangs
     * exactly as it does standing still and a player reads that as the physics not being on. Two is a
     * lean of about {@code atan(2 × 4.3 / 32)} ≈ 15° at walking pace.
     */
    public static final float VEL_SCALE = 2f;

    /**
     * How much turning on the spot throws the skirt out — Unreal's
     * {@code SimSpaceSettings.SimSpaceAngularAlpha}, which it also ships at zero.
     *
     * <p>⚠️⚠️ On here, against its own documentation:
     * {@code AnimDynamicsSettings.simSpaceAngularAlpha} says why it is off by default — a Minecraft
     * body's yaw is not a smooth quantity, a mouse flick turns it tens of degrees in one tick, and the
     * centrifugal term goes with the <b>square</b> of the turn rate. A skirt is the one garment that
     * has to do it anyway: spinning on the spot moving the cloth is most of what anybody means by
     * skirt physics.
     *
     * <p>⭐ <b>What makes it safe is {@link #MAX_SPIN}, not this</b>, so this is all the way on and the
     * ceiling does the work. At the clamp a hem sitting a quarter-block off the axis is pushed out by
     * {@code 6² × 0.25} ≈ 9 blocks/s² against 32 of gravity, a lean of about 16°; at an alpha of a
     * half the same clamp gives 3 rad/s and about 4°, which is a rounding error rather than a
     * pirouette. Unreal's own default for that ceiling is ten thousand, which is no ceiling at all —
     * the body being turned there is a smoothly interpolated actor rather than one that jumps 19° in a
     * tick.
     */
    public static final float SPIN_ALPHA = 1f;
    /**
     * Radians per second — about one turn a second, and <b>the whole of the safety</b>, see
     * {@link #SPIN_ALPHA}. A Minecraft body really does turn at 19° a tick (6.7 rad/s) when a mouse is
     * flicked, and without a ceiling the square of that is what threw a fox's tail across the screen.
     */
    public static final float MAX_SPIN = 6f;
    /** And on its derivative, radians per second squared. */
    public static final float MAX_SPIN_ACCELERATION = 60f;

    private SkirtExample() {
    }

    /**
     * Registers the source if the library has not got it, writes the blueprint and the prefab, and
     * hands back the prefab's id.
     *
     * @param name the prefab's name; the blueprint is named after it
     */
    public static ResourceLocation install(String name) {
        Registered registered = source();
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), registered.model());
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + SOURCE_FILE);
        }
        // the model root IS the prefab root, exactly as an import writes it
        root.setParent(null, false);
        // ⚠️ Stated rather than left as PrefabBuilder measured it, which is the tallest single mesh —
        // a leg on this character (see AUTHORED_UNITS_TALL). The import scale was chosen to make this
        // exact, so it is the true drawn height and not a correction.
        root.setUnitHeight(ESObject.AUTHORED_HEIGHT);

        String blueprintRef = CharacterExample.writeAsset(AnimationBlueprintResource.INSTANCE,
                name + "Physics",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint(registered.ref())));

        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);
        bindRig(root, graph, registered.model().uuid());

        // what the injections read: a mover fills in the state of whatever is carrying the prefab even
        // when the mount does not let it drive (see ESMountFlags), which is what a skirt worn by a
        // player needs. Walk Forward stands in for an AI so `/es spawn` + `/es walk 3` is a demo on
        // its own, without anybody having to wear it.
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new WalkForwardComponent());
        return CharacterExample.writePrefab(name, root);
    }

    /**
     * Points the blueprint at the rig the importer just built.
     *
     * <p>⚠️ Every other example takes this over from the {@code AnimationComponent} the import leaves
     * behind ({@code copyRigFrom}), and this one cannot: that component is only written for a source
     * that has clips, and this source deliberately has none ({@link #IMPORT}). ⚠️⚠️ Without the rig
     * the blueprint produces no chain, no pose and <b>no error</b> — the character stands in its bind
     * pose for ever, which is also what this demo with the physics switched off looks like.
     */
    private static void bindRig(ESObject root, AnimationBlueprintComponent graph, String sourceUuid) {
        String skeletonRef = skeletonRef(sourceUuid);
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef);
        if (skeleton == null || skeleton.jointCount() == 0) {
            throw new IllegalStateException("the import of " + SOURCE_FILE + " produced no skeleton");
        }
        graph.setSkeletonRef(skeletonRef);
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        graph.setRootBone(byName.get(skeleton.joint(0).name()));
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = byName.get(skeleton.joint(i).name());
        }
        graph.setBones(bones);
    }

    /**
     * This source's skeleton, scoped to its own cache directory.
     *
     * <p>⚠️ Scoped, like {@code FoxExample.clip}: a rig's display name comes from the exporter, in
     * whatever language the exporter was in, and collides across models — so a bare name lookup would
     * happily hand back another character's skeleton, and the mismatch shows up as a model that
     * collapses into a heap rather than as an error.
     */
    private static String skeletonRef(String sourceUuid) {
        String marker = "/" + sourceUuid + "/";
        for (var entry : AssetLookup.listRefs(SkeletonResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("the import of " + SOURCE_FILE + " produced no skeleton");
    }

    // ---- the blueprint ----

    /**
     * Twelve chains in a row, each taking the one before it, and one alpha behind all of them.
     *
     * <p>The body row authored on each node is the <b>prototype</b>:
     * {@code AnimDynamicsChain.definitionFor} hands the first row to every bone that has none of its
     * own, which is Unreal's {@code UpdateChainPhysicsBodyDefinitions}. So one row is four identical
     * links, and opening this blueprint in the editor turns it into four rows to be tuned separately.
     */
    private static AnimationBlueprint blueprint(String sourceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        // ⚠️ A variable rather than a number typed on each node, which is the whole reason a physics
        // chain is a graph node at all: "go rigid while this is happening" is something the graph
        // knows. It is also the switch to look at this demo with — put it to 0 in the blueprint's
        // variable table and the skirt is the bind pose again, which is the honest before-and-after.
        blueprint.addVariable(VarType.FLOAT).setDefaultValue(1f);
        blueprint.renameVariable(blueprint.variables().getLast(), ALPHA);
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl model = main.graphModel;
        String limits = thighLimits();
        NodeModel previous = null;
        for (int i = 0; i < CHAINS.size(); i++) {
            Chain chain = CHAINS.get(i);
            float x = -260f * (CHAINS.size() - i);
            NodeModel panel = addNode(model, AnimDynamicsEditorNode.class, new Vector2f(x, 0));
            setOption(panel, "rootBone", BoneName.of(chain.root()));
            setOption(panel, "tipBone", BoneName.of(chain.tip()));
            setOption(panel, "angularSpringConstant", SPRING);
            setOption(panel, "angularDamping", ANGULAR_DAMPING);
            setOption(panel, "substepHz", SUBSTEP_HZ);
            setOption(panel, "componentLinearVelScale", VEL_SCALE);
            setOption(panel, "simSpaceAngularAlpha", SPIN_ALPHA);
            setOption(panel, "maxAngularVelocity", MAX_SPIN);
            setOption(panel, "maxAngularAcceleration", MAX_SPIN_ACCELERATION);
            setOption(panel, "bodies", rows(chain).stream()
                    .map(AnimPhysBodyDefinition::write)
                    .collect(java.util.stream.Collectors.joining(
                            AnimDynamicsEditorNode.ROW_SEPARATOR)));
            setOption(panel, "sphericalLimits", limits);

            // ⚠️ One getter per node rather than one fanned out to twelve. An alpha pin that never
            // received its wire is not an error and does not look like one: the node's own default is
            // "all of it", so a dropped link would leave the demo working and the switch dead.
            NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class,
                    new Vector2f(x - 40f, 150f));
            setOption(alpha, "var", ALPHA);
            wire(model, alpha, "out", panel, "alpha");

            // ⚠️ The first node's source pin is left unwired on purpose — the compiler substitutes the
            // bind pose, which is this whole demo's subject. See the class note.
            if (previous != null) {
                wire(model, previous, "pose", panel, "source");
            }
            previous = panel;
        }
        wire(model, previous, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /**
     * <b>One row per bone of the panel, opening up towards the hem</b> — Unreal's
     * {@code PhysicsBodyDefinitions}, which is a list per node for exactly this reason.
     *
     * <p>⚠️⚠️ <b>Not one prototype row copied onto every link.</b>
     * {@code AnimDynamicsChain.definitionFor} hands the first row to any bone that has none of its
     * own, so a single row is a chain of identical joints — and identical joints under a spring they
     * all share move in one piece. The waist is held ({@link #SWING_AT_WAIST}) and the hem is not
     * ({@link #SWING_AT_HEM}); in between the limit is interpolated, so a four-link panel gets 8°,
     * 22°, 36°, 50°.
     *
     * <p>⚠️⚠️ <b>{@code Angular} rather than the default {@code Cone}, because cloth must not curl.</b>
     * A cone limits where a bone <i>points</i> and says nothing about rotation about its own axis —
     * Unreal's {@code ConstrainConeAngle} is the same — so under a cone the twist is free and nothing
     * pulls it back: damping slows the spin, it does not undo it. On a tail that is invisible; on a
     * flat panel every link is seen to curl, which is what {@link RibbonExample} was reported for.
     *
     * <p>⚠️ {@code AxisY} because that is the axis the bone runs along in <b>this</b> rig: every child
     * sits at its parent's local {@code +Y}. It is per rig, and the one thing here that cannot be
     * copied between skeletons without looking.
     *
     * <p>⚠️ Tried and left out: widening the boxes towards the hem. The body's inertia comes from its
     * box, but tripling the cross-section moved the measured bend by 0.1° either way — inertia decides
     * how fast a link answers, not where it comes to rest.
     */
    private static List<AnimPhysBodyDefinition> rows(Chain chain) {
        List<AnimPhysBodyDefinition> rows = new ArrayList<>();
        int count = chain.bones().size();
        for (int i = 0; i < count; i++) {
            float towardsTheHem = count < 2 ? 0f : (float) i / (count - 1);
            float limit = SWING_AT_WAIST + (SWING_AT_HEM - SWING_AT_WAIST) * towardsTheHem;
            var body = new AnimPhysBodyDefinition();
            body.boundBone = BoneName.of(chain.bones().get(i));
            body.angularConstraintType = AnimPhysAngularConstraintType.Angular;
            body.twistAxis = AnimPhysTwistAxis.AxisY;
            body.angularLimitsMin.set(-limit, 0f, -limit);
            body.angularLimitsMax.set(limit, 0f, limit);
            body.sphereCollisionRadius = THICKNESS;
            rows.add(body);
        }
        return rows;
    }

    /**
     * <b>Two balls down each thigh, so the panels swing past the legs instead of through them.</b>
     *
     * <p>This is the whole collision model of secondary motion in Unreal and it is enough: cloth only
     * ever needs to miss the body it hangs on. Both ride on {@code Datui_*} offset down the bone's own
     * {@code +Y}, because a ball on the joint itself would sit at the hip, above almost all of the
     * skirt.
     *
     * <p>⚠️ The radii are measured, not picked: in the bind pose the nearest link passes 0.129 blocks
     * from the upper ball's centre and 0.176 from the lower one, and
     * {@code AnimPhysLimits.sphericalOuter} keeps a body {@code radius + THICKNESS} clear, so these
     * leave about 0.035 blocks of daylight at rest. A ball that already contained a link would shove
     * the skirt out of shape on the first frame and go on doing it, and it would read as a badly
     * authored bind pose rather than as a collision setting.
     */
    private static String thighLimits() {
        List<String> rows = new ArrayList<>();
        for (String thigh : List.of(THIGH_L, THIGH_R)) {
            rows.add(AnimPhysSphericalLimit.write(
                    new AnimPhysSphericalLimit(thigh, 0f, 0.12f, 0f, 0.055f, false)));
            rows.add(AnimPhysSphericalLimit.write(
                    new AnimPhysSphericalLimit(thigh, 0f, 0.28f, 0f, 0.10f, false)));
        }
        return String.join(AnimDynamicsEditorNode.ROW_SEPARATOR, rows);
    }

    // ---- the source ----

    /** A library entry for {@link #SOURCE_FILE}: its reference, its display name and the model. */
    public record Registered(String ref, String name, SourceModel model) {
    }

    /**
     * The library's entry for {@code skirt.glb}, registered with {@link #IMPORT} if it is not there
     * and corrected to it if it is.
     *
     * <p>⚠️ Corrected rather than accepted as found, because two of the three facts in {@link #IMPORT}
     * are <b>silent</b> when they are wrong: a flipped character simply faces backwards and a fitted
     * one is simply the wrong size, and neither reports anything. A demo whose subject is back to
     * front is not a demo of anything. ⚠️⚠️ The uuid is carried across when the settings are rewritten
     * — it keys the cache directory, and a new one would orphan everything already derived from this
     * file and break every reference into it.
     */
    private static Registered source() {
        Registered found = findRegistered();
        SourceModel model;
        String name;
        if (found == null) {
            File file = new File(SourceCache.sourcesDir(), SOURCE_FILE);
            if (!file.isFile()) {
                throw new IllegalStateException("no " + SOURCE_FILE + " in " + SourceCache.sourcesDir()
                        + " — put it there (or import it in the Resources panel) and try again");
            }
            model = new SourceModel(SOURCE_FILE, SourceModel.create(SOURCE_FILE).uuid(), IMPORT);
            name = SOURCE_NAME;
        } else if (found.model().settings().equals(IMPORT)) {
            return found;
        } else {
            model = new SourceModel(found.model().fileName(), found.model().uuid(), IMPORT);
            name = found.name();
        }
        SourceCache.ensureParsed(model);
        String ref = CharacterExample.writeAsset(SourceModelResource.INSTANCE, name, model);
        return new Registered(ref, name, model);
    }

    /**
     * The library entry that points at {@link #SOURCE_FILE}, by <b>file name</b>.
     *
     * <p>⚠️ Not by display name, which is what {@code CharacterExample.findSource} uses: a person may
     * have named this entry anything, and registering a second one for the same file would give it a
     * second uuid and a second copy of the whole cache.
     */
    @Nullable
    private static Registered findRegistered() {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel model = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (model != null && model.fileName().equalsIgnoreCase(SOURCE_FILE)) {
                return new Registered(entry.getKey(), entry.getValue(), model);
            }
        }
        return null;
    }
}
