package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysTwistAxis;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Cloth authored as bones, on a character that walks: eleven four-bone skirt panels and a seven-bone sash, each its own
 * Anim Dynamics chain, hanging off a full locomotion state machine. {@link FoxExample} is one chain on a tail and
 * {@link RibbonExample} one chain on a code-built rig; this is the shape an author actually meets.
 *
 * <pre>
 * Anim Graph   [Locomotion state machine] → [Slot] ──┐
 *                                                    ▼
 *              [Anim Dynamics: Skirt_Front_01_L] → … → [Anim Dynamics: piaodai.000] → Output Pose
 *                each one's Alpha ← SkirtAlpha
 * Prefab       the rig + the blueprint + a mover + the player's controls
 * </pre>
 *
 * <p>One node per chain is Unreal's shape rather than a limitation we chose: {@code FAnimNode_AnimDynamics} simulates
 * one bone or one bound-bone-to-chain-end run, and a character with a skirt there has one node per panel wired in
 * series. They do not interact, so the order they are wired in does not matter.
 *
 * <p>The chains are a {@link CharacterExample.PoseTail}: the whole character is {@link CharacterExample}'s, built from
 * {@link ClipSet#SKIRT}, and this class contributes the twelve nodes between its pose and the output. That is where
 * secondary motion belongs in Unreal too: the state machine says what the body is doing and the chains answer it.
 * Downstream of the montage slot as well, so cloth keeps moving through an attack rather than going still.
 *
 * <p>The subject is what the walk does to the cloth (the export carries seven clips, {@link ClipSet#SKIRT}). Putting
 * {@link #ALPHA} to 0 in the blueprint's variable table is the honest before-and-after: the character then walks with
 * a skirt welded to its legs.
 */
public final class SkirtExample {

    /** The managed file this recipe is about, and the name the library entry gets. */
    public static final String SOURCE_FILE = "skirt.glb";

    public static final String SOURCE_NAME = "skirt";

    /**
     * The model's height in its own units, across every skinned mesh: the head reaches {@code y = 2.022} and the feet
     * sit on {@code y = 0}.
     *
     * <p>Stated because Fit Height cannot measure it: {@code GltfImporter.fittedScale} brings the tallest single mesh
     * to the target, which is right for a character exported as one piece and wrong for this file — thirteen meshes
     * whose tallest is a leg at 0.97 units, so fitting it to 1.9 makes the character 3.9 blocks tall.
     */
    public static final float AUTHORED_UNITS_TALL = 2.0224f;

    /**
     * Three per-file facts a person would answer in the Resources panel, every one of which is silent when it is
     * wrong.
     *
     * <ul>
     *   <li>The scale is given, not fitted ({@link #AUTHORED_UNITS_TALL}): the character comes out
     *       {@code ESObject.AUTHORED_HEIGHT} tall, which makes every number below a real number of blocks.
     *   <li>No 180° flip. This export already faces {@code −Z} ({@code Skirt_Front_*} at negative {@code z},
     *       {@code *_L} at negative {@code x}), the way Minecraft's own models face; flipping it (the default, because
     *       most exports need it) turns the character back to front.
     *   <li>Animations, their travel lifted out. {@code extractRootMotion} moves each clip's root travel into its own
     *       track, leaving the animation walking on the spot; without it a walk cycle walks away from the collision box
     *       the mover is carrying elsewhere, and no {@code RootMotionMode} can take it back out afterwards.
     * </ul>
     */
    private static final ImportSettings IMPORT = new ImportSettings(
            ESObject.AUTHORED_HEIGHT / AUTHORED_UNITS_TALL,
            false, // rotateY180 — authored −Z forward
            true, // defaultLoop — locomotion cycles all loop
            true, // extractRootMotion — walk on the spot, the mover carries the body
            0f); // fitHeight — 0 means "use the scale above"

    /** Where the chains live on the rig: eleven skirt panels of four bones, plus the front sash. */
    public static final List<Chain> CHAINS = List.of(
            panel("Skirt_Front", "L"),
            panel("Skirt_Front", "R"),
            panel("Skirt_FrontSide", "L"),
            panel("Skirt_FrontSide", "R"),
            panel("Skirt_Side", "L"),
            panel("Skirt_Side", "R"),
            panel("Skirt_BackSide", "L"),
            panel("Skirt_BackSide", "R"),
            panel("Skirt_Back", "L"),
            panel("Skirt_Back", "R"),
            panel("Skirt_BackCenter", "C"),
            new Chain(List.of(
                    "piaodai.000",
                    "piaodai.001",
                    "piaodai.002",
                    "piaodai.003",
                    "piaodai.004",
                    "piaodai.005",
                    "piaodai.006")));

    /** {@code <base>_01_<side>} … {@code _04_<side>}, which is how this rig names a skirt panel. */
    private static Chain panel(String base, String side) {
        List<String> bones = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            bones.add(base + "_0" + i + "_" + side);
        }
        return new Chain(List.copyOf(bones));
    }

    /**
     * One simulated panel, waist first — every bone rather than the two ends, because {@link #rows} authors a row per
     * bone. A chain whose links are all configured alike is a board with hinges.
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
     * Half the thickness of a panel link, in blocks. Also the clearance the limit balls keep:
     * {@code AnimPhysLimits.sphericalOuter} subtracts it, so a panel stops a finger's width off the leg rather than
     * with its centre line on the surface.
     */
    public static final float THICKNESS = 0.04f;

    /**
     * How far the link at the waist may swing from where the bind pose puts it, per swing axis, in degrees —
     * deliberately small.
     *
     * <p>A waistband is sewn to a body and a hem is not, so they are not the same joint. With the same limit on every
     * link the whole panel hinges at the waist and comes along in one piece: at a uniform 25° the waist link sat 10.7°
     * off the bind pose and the hem link 4.0°, the hem moving less being the signature of a rotating board rather than
     * of cloth. Holding the waist and opening the hem ({@link #SWING_AT_HEM}) turns that ratio the right way up (8.8°
     * against 13.8°) and keeps more of the flare, 0.216 blocks of hem radius against 0.202, because the panel can no
     * longer rotate in as a whole.
     */
    public static final float SWING_AT_WAIST = 8f;

    /**
     * And at the hem, where nothing holds it. Per axis rather than a cone (see {@link #rows}), so about 73° on the
     * diagonal — generous on purpose, because this is a limit and not a target: what the hem does is set by the spring
     * and gravity, and a limit it never reaches costs nothing.
     */
    public static final float SWING_AT_HEM = 50f;

    /**
     * How hard each link is pulled back to the bind pose, per radian of error.
     *
     * <p>Far lower than the fox's 120 ({@link FoxExample#TAIL_ANGULAR_SPRING}), and not because a skirt is softer
     * than a tail. The spring is an explicit force and a body's inertia goes with the square of its bone, so a
     * constant that is gentle on a fox's tail is violent on a 0.16-block hem: the joint constraint cannot take the
     * velocity back and the chain comes apart. At 60 the skirt hung past the character's feet with panels stretched to
     * five times their length, which reads as a broken import rather than a number too big.
     * {@code AnimDynamicsChainTest} has the measured table.
     *
     * <p>A stiff spring is also what makes cloth read as one rigid piece and as a jelly: it holds every link hard
     * against its own bind direction, so the links barely differ from each other in direction or phase, and it puts
     * the swing's natural frequency where the motion reads as a wobble rather than cloth falling. At 3 the panels move
     * about three times as far ({@code lag} 0.037 → 0.073 blocks); what keeps the flare is {@link #SWING_AT_WAIST},
     * not this.
     *
     * <p>Not zero, Unreal's default: the bind pose is a cone and nothing but stiffness holds the panels out from the
     * legs, so at zero gravity wins and the skirt collapses into a tube around the knees, lying against its limits.
     * Three makes resting a real equilibrium a little inside the limit.
     */
    public static final float SPRING = 3f;

    /**
     * How fast the swing dies down — Unreal's {@code AngularDamping}, at Unreal's own 0.7.
     *
     * <p>Raising it does nothing at this spring, measured: after letting go the swing decays to 0.238 of itself in a
     * second and a half at 0.9 and to 0.251 at 0.7. What is left after the first half second is the panels drifting
     * back on a soft spring, over-damped either way, so the damping has nothing to damp. A constant because the recipe
     * writes it onto every node, so a reader need not work out whether that was on purpose.
     */
    public static final float ANGULAR_DAMPING = 0.7f;

    /**
     * Four times the default rate, because these bones are a sixth of a block and the hips they hang from are
     * animated. Unreal's {@code MaxSubstepDeltaTime} and ours both default to 60, a rate for limbs: at 60 a 0.16-block
     * link is stable to a spring of about 30 and comes apart at 45, while at 120 it is within one percent of its own
     * length all the way to 60 ({@code AnimDynamicsChainTest} has the table).
     *
     * <p>120 was enough while the character stood still and was carried about, and stopped being enough once it had a
     * walk cycle: the chain's root is a skirt bone on the pelvis and the limit balls ride on thighs, so the solver has
     * to keep up with the animation's own joint accelerations, not the body's travel. Over the same scenario, 120 →
     * 240: a resting link goes {@code 1.030× → 1.008×} its own length, and the deepest a panel is driven into a thigh
     * ball {@code −0.039 → −0.029} blocks.
     *
     * <p>What it did not fix: the worst link over a whole run that walks, stops and spins reads {@code 1.219×} at both
     * 120 and 240 — not a step-size problem; see {@link #SOLVER_ITERATIONS}.
     *
     * <p>Costs up to four solver passes a frame per chain at 60 fps, about 4 µs each — also {@code MAX_SUBSTEPS}, so
     * this is the most a frame can be asked for and raising it further buys nothing.
     */
    public static final int SUBSTEP_HZ = 240;

    /**
     * How many times the joint constraints are solved before each integration step — Unreal's
     * {@code NumSolverIterationsPreUpdate}, whose node default is 4.
     *
     * <p>The lever for links separating, which the step size turned out not to be. A link is held on its parent by a
     * constraint the solver relaxes iteratively, so when the bone it hangs from is yanked — a hip inside a walk cycle,
     * a thigh ball arriving — four passes do not get all of the error out and the link is left short of its joint.
     * Doubling the step from 120 to 240 did nothing for it: it is a convergence problem, not an integration one.
     *
     * <p>Measured on shares, not on the worst frame: the worst single frame of a run reads anywhere between 1.09× and
     * 1.22× with nothing changed, and an A/B on that number alone said this setting did nothing. Over a thousand
     * samples of the same scenario, 4 → 8:
     *
     * <ul>
     *   <li>links over 1.10× their own length: {@code 3.8% → 1.4%} of samples
     *   <li>over 1.05×: {@code 9.5% → 6.4%}
     *   <li>a link's centre line past a thigh ball's surface: {@code 0.026 blocks on 5 samples → 0 on none} — solving
     *       the joints properly also keeps the panels out of the legs, being the same relaxation
     *   <li>standing still, {@code 1.0076× → 1.0032×}
     * </ul>
     *
     * <p>Doubles the constraint work, the cheap half of the step: four extra passes over 51 bodies against the
     * {@code MAX_SUBSTEPS} integrations they sit inside.
     */
    public static final int SOLVER_ITERATIONS = 8;

    /**
     * How much the body's own speed streams the skirt backwards — Unreal's {@code ComponentLinearVelScale}, which it
     * ships at zero.
     *
     * <p>Zero is right for a tail, which hangs from an animal whose walk cycle already swings it, and wrong for cloth:
     * a steady walk has no acceleration to inject, so at zero the skirt hangs exactly as it does standing still and a
     * player reads that as the physics not being on. Two is a lean of about {@code atan(2 × 4.3 / 32)} ≈ 15° at
     * walking pace.
     */
    public static final float VEL_SCALE = 2f;

    /**
     * How much turning on the spot throws the skirt out — Unreal's {@code SimSpaceSettings.SimSpaceAngularAlpha},
     * which it also ships at zero.
     *
     * <p>On here, against its own documentation: {@code AnimDynamicsSettings.simSpaceAngularAlpha} says why it is off
     * by default — a Minecraft body's yaw is not smooth, a mouse flick turns it tens of degrees in one tick, and the
     * centrifugal term goes with the square of the turn rate. A skirt has to do it anyway: spinning on the spot moving
     * the cloth is most of what anybody means by skirt physics.
     *
     * <p>What makes it safe is {@link #MAX_SPIN}, not this, so this is all the way on and the ceiling does the work. At
     * the clamp a hem a quarter-block off the axis is pushed out by {@code 6² × 0.25} ≈ 9 blocks/s² against 32 of
     * gravity, a lean of about 16°; at an alpha of a half the same clamp gives 3 rad/s and about 4°, a rounding error
     * rather than a pirouette. Unreal's own default for that ceiling is ten thousand, no ceiling at all: the body
     * turned there is a smoothly interpolated actor, not one that jumps 19° in a tick.
     */
    public static final float SPIN_ALPHA = 1f;
    /**
     * Radians per second — about one turn a second, and the whole of the safety (see {@link #SPIN_ALPHA}). A Minecraft
     * body really does turn 19° a tick (6.7 rad/s) when a mouse is flicked, and without a ceiling the square of that is
     * what threw a fox's tail across the screen.
     */
    public static final float MAX_SPIN = 6f;
    /** And on its derivative, radians per second squared. */
    public static final float MAX_SPIN_ACCELERATION = 60f;

    private SkirtExample() {}

    /**
     * Whether the body faces where it is going rather than where the camera looks — as {@link CharacterExample}'s own
     * default character, and the authoring decision this example is about. It is the feel asked for here: the mouse
     * moves the camera and nothing else, and the character faces wherever it is actually going, so a player can move
     * in any direction and look anywhere while doing it.
     *
     * <p>So turning on the spot is not a thing this character does, and the skirt should not be expected to answer
     * it. Spin the mouse standing still and the camera goes round while the body does not move a degree (the hem
     * measured 0.2082 blocks against a 0.2081 control). That is not {@link #SPIN_ALPHA} failing: a skirt on a body that
     * is not turning is supposed to hang still. What turns this body is changing where it goes: running a circle swings
     * the travel direction and the body with it, and that is when the cloth flares.
     *
     * <p>Leashing the body to the camera (an earlier round did, at vanilla's 50°, because the scenario's pirouette went
     * flat without it) was the test describing a different character: {@code SkirtPhysicsScenario} borrows a
     * {@code LeashedTurnGenerator} of 0 for that one measurement, as it borrows an alpha of 0 for its control, and the
     * flare is there, 0.279 blocks against a 0.210 control. Running the body in a circle instead is a worse experiment:
     * at full travel {@link #VEL_SCALE} streams the hem out by itself and the control alone goes to 0.312, two settings
     * moving one reading.
     */
    public static final boolean ORIENT_TO_MOVEMENT = true;

    /** The blueprint asset's suffix: {@code SkirtPhysics}, which is what the chains make it. */
    public static final String BLUEPRINT_SUFFIX = "Physics";

    /**
     * Registers the source if the library has not got it, writes the blueprint and the prefab, and hands back the
     * prefab's id.
     *
     * <p>The character is {@link CharacterExample}'s, built from {@link ClipSet#SKIRT}: the same locomotion state
     * machine, event graph reading the mover and controls. This class adds {@link #chains}, the twelve Anim Dynamics
     * nodes between that pose and the output. A duplicated state machine to hang cloth off would be two locomotions to
     * keep in step, and the one that drifted would look like a physics bug.
     *
     * <p>No attack and no dodge: {@link InputExample#build(String)} is the controls alone. The subject is what
     * walking, turning and landing do to cloth, and {@link ClipSet#SKIRT} has no attack clip to swing anyway — a
     * three-second looping kneel on the left mouse button would take mining away from anybody wearing this and give
     * nothing back.
     *
     * @param name the prefab's name; the blueprint is named after it
     */
    public static ResourceLocation install(String name) {
        Registered registered = source();
        CharacterExample.Clips clips =
                new CharacterExample.Clips(List.of(registered.model().uuid()), ClipSet.SKIRT);

        // one-dimensional: this set has no strafes, hence ORIENT_TO_MOVEMENT
        String locomotionRef = CharacterExample.writeBlendSpace(
                CharacterExample.locomotionSpace(name, clips, false), name + "Locomotion");
        String crouchRef = CharacterExample.writeBlendSpace(CharacterExample.crouchSpace(name, clips), name + "Crouch");
        String swimRef = clips.hasAll(ClipSet.SKIRT.swimIdle(), ClipSet.SKIRT.swimForward())
                ? CharacterExample.writeBlendSpace(CharacterExample.swimSpace(name, clips), name + "Swim")
                : null;
        // creative flight gets a state of its own, both of whose samples are the idle (see ClipSet.SKIRT): without
        // one a flying body sits in the airborne loop, which here is a kneel
        String flyRef = ClipSet.SKIRT.hasFlight() && clips.hasAll(ClipSet.SKIRT.flyIdle(), ClipSet.SKIRT.flyForward())
                ? CharacterExample.writeBlendSpace(CharacterExample.flySpace(name, clips), name + "Fly")
                : null;

        AnimationBlueprint blueprint = CharacterExample.buildBlueprint(
                registered.ref(), clips, locomotionRef, crouchRef, swimRef, flyRef, false, SkirtExample::chains);
        String blueprintRef = CharacterExample.writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + BLUEPRINT_SUFFIX,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        ESObject root = CharacterExample.buildPrefab(
                name, registered.model(), blueprintRef, ORIENT_TO_MOVEMENT, InputExample.build(name));
        // stated rather than left as PrefabBuilder measured it, from the tallest single mesh — a leg here (see
        // AUTHORED_UNITS_TALL). The import scale makes this exact, so it is the true drawn height, not a correction
        root.setUnitHeight(ESObject.AUTHORED_HEIGHT);
        if (!clips.missing().isEmpty()) {
            EntityStudio.LOGGER.warn(
                    "[es] the skirt example was built without {} — whatever wanted "
                            + "them fell back to a clip that does exist",
                    clips.missing());
        }
        return CharacterExample.writePrefab(name, root);
    }

    // ---- the chains ----

    /**
     * Twelve chains in a row, each taking the one before it, and one alpha behind all of them —
     * {@link CharacterExample.PoseTail}, so they sit between the locomotion pose and Output Pose. Each node carries a
     * body row per bone ({@link #rows}).
     *
     * <p>Laid out on a row of their own below the main line, because Output Pose is fixed at {@code (260, 0)} and
     * twelve nodes stepping right from the slot would be drawn through it.
     */
    private static NodeModel chains(AnimationBlueprint blueprint, CustomGraphModelImpl model, NodeModel pose) {
        // a variable rather than a number typed on each node, which is the whole reason a physics chain is a graph
        // node at all: "go rigid while this is happening" is something the graph knows. Also the demo's
        // before-and-after switch (see the class note)
        EsVariableDefaults.set(blueprint.addVariable(VarType.FLOAT), 1f);
        blueprint.renameVariable(blueprint.variables().getLast(), ALPHA);
        blueprint.refreshVariableTypedNodes();

        String limits = thighLimits();
        NodeModel previous = pose;
        for (int i = 0; i < CHAINS.size(); i++) {
            Chain chain = CHAINS.get(i);
            float x = 60f + 260f * i;
            NodeModel panel = addNode(model, AnimDynamicsEditorNode.class, new Vector2f(x, 260f));
            setOption(panel, "rootBone", BoneName.of(chain.root()));
            setOption(panel, "tipBone", BoneName.of(chain.tip()));
            setOption(panel, "angularSpringConstant", SPRING);
            setOption(panel, "angularDamping", ANGULAR_DAMPING);
            setOption(panel, "substepHz", SUBSTEP_HZ);
            setOption(panel, "numSolverIterationsPreUpdate", SOLVER_ITERATIONS);
            setOption(panel, "componentLinearVelScale", VEL_SCALE);
            setOption(panel, "simSpaceAngularAlpha", SPIN_ALPHA);
            setOption(panel, "maxAngularVelocity", MAX_SPIN);
            setOption(panel, "maxAngularAcceleration", MAX_SPIN_ACCELERATION);
            setOption(
                    panel,
                    "bodies",
                    rows(chain).stream()
                            .map(AnimPhysBodyDefinition::write)
                            .collect(Collectors.joining(AnimDynamicsEditorNode.ROW_SEPARATOR)));
            setOption(panel, "sphericalLimits", limits);

            // one getter per node rather than one fanned out to twelve. An alpha pin that never received its wire is
            // not an error and does not look like one: the node's own default is "all of it", so a dropped link would
            // leave the demo working and the switch dead
            NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(x - 40f, 410f));
            setOption(alpha, "var", ALPHA);
            wire(model, alpha, "out", panel, "alpha");

            // the first one's source is the pose handed in, the locomotion the character is playing: what makes the
            // skirt answer the walk rather than only the body being carried about (left unwired, the compiler would
            // substitute the bind pose)
            wire(model, previous, "pose", panel, "source");
            previous = panel;
        }
        return previous;
    }

    /**
     * One row per bone of the panel, opening up towards the hem — Unreal's {@code PhysicsBodyDefinitions}, which is a
     * list per node for exactly this reason.
     *
     * <p>Not one prototype row copied onto every link: {@code AnimDynamicsChain.definitionFor} hands the first row to
     * any bone that has none of its own, so a single row is a chain of identical joints, and identical joints under a
     * spring they all share move in one piece. The waist is held ({@link #SWING_AT_WAIST}) and the hem is not
     * ({@link #SWING_AT_HEM}); in between the limit is interpolated, so a four-link panel gets 8°, 22°, 36°, 50°.
     *
     * <p>{@code Angular} rather than the default {@code Cone}, because cloth must not curl. A cone limits where a bone
     * points and says nothing about rotation about its own axis (Unreal's {@code ConstrainConeAngle} likewise), so
     * under a cone the twist is free and nothing pulls it back: damping slows the spin, it does not undo it. Invisible
     * on a tail; on a flat panel every link is seen to curl, which is what {@link RibbonExample} was reported for.
     *
     * <p>{@code AxisY} because the bone runs along it in this rig: every child sits at its parent's local {@code +Y}.
     * It is per rig, the one thing here that cannot be copied between skeletons without looking.
     *
     * <p>Tried and left out: widening the boxes towards the hem. A body's inertia comes from its box, but tripling the
     * cross-section moved the measured bend by 0.1° either way — inertia decides how fast a link answers, not where it
     * comes to rest.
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
     * Two balls down each thigh, so the panels swing past the legs instead of through them.
     *
     * <p>This is the whole collision model of secondary motion in Unreal, and it is enough: cloth only ever needs to
     * miss the body it hangs on. Both ride on {@code Datui_*} offset down the bone's own {@code +Y}, because a ball on
     * the joint itself would sit at the hip, above almost all of the skirt.
     *
     * <p>The radii are measured, not picked: in the bind pose the nearest link passes 0.129 blocks from the upper
     * ball's centre and 0.176 from the lower one, and {@code AnimPhysLimits.sphericalOuter} keeps a body
     * {@code radius + THICKNESS} clear, so these leave about 0.035 blocks of daylight at rest. A ball that already
     * contained a link would shove the skirt out of shape from the first frame on, and it would read as a badly
     * authored bind pose rather than a collision setting.
     */
    private static String thighLimits() {
        List<String> rows = new ArrayList<>();
        for (String thigh : List.of(THIGH_L, THIGH_R)) {
            rows.add(AnimPhysSphericalLimit.write(new AnimPhysSphericalLimit(thigh, 0f, 0.12f, 0f, 0.055f, false)));
            rows.add(AnimPhysSphericalLimit.write(new AnimPhysSphericalLimit(thigh, 0f, 0.28f, 0f, 0.10f, false)));
        }
        return String.join(AnimDynamicsEditorNode.ROW_SEPARATOR, rows);
    }

    // ---- the source ----

    /** A library entry for {@link #SOURCE_FILE}: its reference, its display name and the model. */
    public record Registered(String ref, String name, SourceModel model) {}

    /**
     * The library's entry for {@code skirt.glb}, registered with {@link #IMPORT} if it is not there and corrected to it
     * if it is.
     *
     * <p>Corrected rather than accepted as found, because two of the three facts in {@link #IMPORT} are silent when
     * they are wrong: a flipped character simply faces backwards and a fitted one is simply the wrong size, and neither
     * reports anything. A demo whose subject is back to front is not a demo of anything. The uuid is carried across
     * when the settings are rewritten: it keys the cache directory, and a new one would orphan everything already
     * derived from this file and break every reference into it.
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
     * The library entry that points at {@link #SOURCE_FILE}, by file name — not by display name, which is what
     * {@code CharacterExample.findSource} uses: a person may have named this entry anything, and registering a second
     * one for the same file would give it a second uuid and a second copy of the whole cache.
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
