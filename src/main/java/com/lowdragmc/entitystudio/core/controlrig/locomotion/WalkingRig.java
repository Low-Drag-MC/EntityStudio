package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.units.RigDebugUnits;
import com.lowdragmc.entitystudio.core.controlrig.units.RigDynamicHierarchyUnits;
import com.lowdragmc.entitystudio.core.controlrig.units.RigHierarchyUnits;
import com.lowdragmc.entitystudio.core.controlrig.units.RigItemUnits;
import com.lowdragmc.entitystudio.core.controlrig.units.RigSolveUnits;
import com.lowdragmc.entitystudio.core.controlrig.units.RigSpringIkUnits;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigMathUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigQuatUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigTransformUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigVectorUnits;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A rig that walks: legs with no walking animation at all, stepping after the body wherever it is carried.
 *
 * <p>It is told which bones are legs ({@link Config}) and works on any skeleton that has them, with any number of
 * legs. What it does each frame: takes where the rig stands in the world as the place the body is meant to be, lets
 * a walk step the feet after it ({@link RigWalkUnits#locomotor}), tilts and bobs the body by what the feet are doing,
 * and reaches each leg for its foot in three steps: the leg as the pose has it is turned at the hip to point at the
 * foot, Spring IK bends it, in the upright plane through its two ends, its knees to the side {@link Config#kneePole}
 * says, and FABRIK, starting from that bend, takes the foot the rest of the way. FABRIK alone folded a leg whichever
 * way got it there, backwards included; Spring IK alone left planted feet short by up to a fifth of a block, which
 * slid; and the two without the first step, while the body turned over its planted feet, started from a leg pointing
 * far from its foot and folded it into a zigzag every frame a different way.
 *
 * <p>Written twice, and that is the point of it as an example. {@link #definition} is the rig written in Java: its
 * logic is this class, and what it does each frame is a list of calls to the methods that are a graph's nodes.
 * {@link #graphDefinition} is the same rig as a graph of those nodes, built in Java ({@link #graph}) as an editor
 * would save it. The two do the same thing to the bit, frame after frame, because they are the same calls in the same
 * order: one made by this class, the other by a compiled program.
 *
 * <p>A foot's home, where it stands when the body is at rest, is where its marker bone is in the pose that comes in
 * when the rig first solves: the stance of whatever animation is under the rig, or the rig's initial pose when no
 * pose comes in. Not always the initial pose, which is where a character was modelled and for many is not a pose it
 * could stand in (arms out, legs straight).
 */
public final class WalkingRig implements RigLogic {

    /**
     * One leg.
     *
     * @param firstBone  the bone at the hip
     * @param lastBone   the last bone of the leg, whose far end is the foot
     * @param footMarker a bone standing where the foot is: in the initial pose it says how far past
     *                   {@code lastBone} the leg ends, and in the pose that comes in, where the foot stands at rest.
     *                   An IK target bone beside the leg, or a foot bone at its end
     * @param footSet    which group of feet it steps with ({@link Config#footSetPhaseOffsets})
     */
    public record Leg(String firstBone, String lastBone, String footMarker, int footSet) {}

    /** What the rig is told about the character it is on. */
    public static final class Config {
        /** The bone the body hangs from, tilted and bobbed by the walk; empty for none. */
        public String pelvisBone = "";

        public final List<Leg> legs = new ArrayList<>();
        /**
         * One entry per group of feet: how far into the stride the group runs behind the first, 0 to 1. Feet of one
         * group alternate, so a pair of legs is a group, and for six legs the middle pair half a stride behind the
         * other two gives the two tripods an insect walks on.
         */
        public float[] footSetPhaseOffsets = {0f};

        public final RigLocomotor.Settings settings = new RigLocomotor.Settings();
        /** The radius a foot is cast at the ground with, in world units. */
        public float footRadius = 0.05f;
        /**
         * On, the default: a planted foot's marker rides as high over the ground as it is over where the rig stands
         * in the pose it starts from, an ankle's height in a pose that stands on the ground. Off, every one rides at
         * {@link #footHeight}.
         */
        public boolean markerFootHeight = true;
        /**
         * How high over the ground a planted foot's marker rides with {@link #markerFootHeight} off, in world units:
         * for a pose whose feet are not all on the ground, and zero for a leg ending in a point.
         */
        public float footHeight = 0f;
        /**
         * How far in front of its home a foot comes down, as a part of the ground the body covers while that foot
         * is planted. A half spreads a planted foot's travel evenly before and behind its home; nothing has every
         * foot trailing a body that is carried.
         */
        public float stepAhead = 0.5f;
        /** A move of the body further than this in one frame is a teleport: the feet are put down, not walked. */
        public float teleportDistance = 8f;
        /** Which way the knees bend, in the rig's space; up for a spider's. */
        public final Vector3f kneePole = new Vector3f(0f, 1f, 0f);
        /** The axis of a leg bone's own that runs along it. */
        public final Vector3f boneAxis = new Vector3f(0f, 1f, 0f);
        /** The axis of a leg bone's own that faces the way its knee bends: what keeps a leg from twisting. */
        public final Vector3f kneeAxis = new Vector3f(0f, 0f, 1f);
        /** How many steps a leg's bend is settled in each frame, up to 32. */
        public int bendSteps = 32;
        /** How near the foot a leg has to get, in rig units. */
        public float reachPrecision = 0.001f;

        public int reachIterations = 16;
    }

    /** The input variable for how high a foot is lifted in a step, in world units: the configured height to begin with. */
    public static final String STEP_HEIGHT = "Step Height";
    /** The input variable for how far the body is raised over where the pose has it, in world units; negative lowers. */
    public static final String BODY_HEIGHT = "Body Height";

    private static final RigElementKey NONE = new RigElementKey(RigElementType.BONE, "");
    // read and never written
    private static final RigColor SWINGING_COLOR = new RigColor().setArgb(0xFFFFC040);
    private static final RigColor PLANTED_COLOR = new RigColor().setArgb(0xFF40FF80);
    private static final Trs NO_OFFSET = new Trs();

    /**
     * A rig definition that walks {@code config}'s legs on whatever skeleton it is bound to, written in Java. It has
     * two input variables, {@link #STEP_HEIGHT} and {@link #BODY_HEIGHT}, for whoever hosts it to set as the walk
     * goes.
     */
    public static ControlRigDefinition definition(Config config) {
        return base(config).logic(() -> new WalkingRig(config)).build();
    }

    /**
     * The same rig with its logic a compiled graph ({@link #graph}): the same two variables for a host, the same
     * walk. It has four more of its own: what its construction found, and a leg's transforms before and after it is
     * bent, which a graph keeps in variables where the Java keeps them in fields.
     */
    public static ControlRigDefinition graphDefinition(Config config) {
        return graphAsset(config).define();
    }

    /**
     * That rig as something to save and to open in an editor: the graph, its variables, and the setting that has it
     * take its bones from whatever it is put on.
     */
    public static ControlRigAsset graphAsset(Config config) {
        ControlRigAsset asset = new ControlRigAsset().setImportBonesOnBind(true).setGraph(graph(config));
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .input(STEP_HEIGHT, RigType.FLOAT, config.settings.stepping.stepHeight)
                        .input(BODY_HEIGHT, RigType.FLOAT, 0f)
                        .local(MARKERS, RigType.arrayOf(RigElementKey.TYPE), null)
                        .local(LEGS, RigType.INT, 0)
                        .local(LEG_UNBENT, RigType.arrayOf(RigType.TRANSFORM), null)
                        .local(LEG_BENT, RigType.arrayOf(RigType.TRANSFORM), null)
                        .build()
                        .variables());
        return asset;
    }

    /** The graph's own: for each leg, its foot marker, or a key that names nothing for a leg that is not all there. */
    private static final String MARKERS = "Walking Markers";
    /** The graph's own: how many legs are all there. */
    private static final String LEGS = "Walking Legs";
    /** The graph's own: the leg being reached, its chain and foot null, as the pose had it before it was bent. */
    private static final String LEG_UNBENT = "Walking Leg Unbent";
    /** The graph's own: the same as Spring IK bent it. */
    private static final String LEG_BENT = "Walking Leg Bent";

    private static ControlRigDefinition.Builder base(Config config) {
        float stepHeight = config.settings.stepping.stepHeight;
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input(STEP_HEIGHT, RigType.FLOAT, stepHeight).input(BODY_HEIGHT, RigType.FLOAT, 0f));
    }

    private static RigElementKey pelvisKey(Config config) {
        return config.pelvisBone.isEmpty() ? NONE : RigElementKey.bone(config.pelvisBone);
    }

    private static String footName(Leg leg) {
        return leg.lastBone() + "_foot";
    }

    /**
     * The walk of {@code walk}'s rig, whichever way its logic is written: for a debugger or a test to read. Null for
     * a rig that is not this one, or has not been constructed.
     */
    @Nullable
    public static RigWalkUnits.Walk walkOf(ControlRig rig) {
        if (rig.logic() instanceof WalkingRig walking) {
            return walking.walk;
        }
        if (rig.logic() instanceof RigGraphLogic graph) {
            for (Object value : graph.memory().o) {
                if (value instanceof RigWalkUnits.Walk walk) {
                    return walk;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------ as a graph

    /**
     * The rig as a graph, as an author would wire it. A construction that stands a null at each foot; and a
     * forwards solve that walks, moves the body, and for each leg takes its chain of bones, adds the foot's null to
     * the end of it, and reaches the chain for where the walk has that foot.
     */
    public static RigGraph graph(Config config) {
        RigGraphBuilder g = new RigGraphBuilder();
        int count = config.legs.size();
        RigElementKey[] first = new RigElementKey[count];
        RigElementKey[] last = new RigElementKey[count];
        RigElementKey[] marker = new RigElementKey[count];
        RigElementKey[] foot = new RigElementKey[count];
        String[] footNames = new String[count];
        String[] leftOut = new String[count];
        Integer[] sets = new Integer[count];
        for (int i = 0; i < count; i++) {
            Leg leg = config.legs.get(i);
            first[i] = RigElementKey.bone(leg.firstBone());
            last[i] = RigElementKey.bone(leg.lastBone());
            marker[i] = RigElementKey.bone(leg.footMarker());
            foot[i] = RigElementKey.nul(footName(leg));
            footNames[i] = footName(leg);
            leftOut[i] = leftOut(leg);
            sets[i] = leg.footSet();
        }
        Float[] offsets = new Float[config.footSetPhaseOffsets.length];
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = config.footSetPhaseOffsets[i];
        }
        var firstBones = g.arrayOf(RigElementKey.TYPE, first);
        var lastBones = g.arrayOf(RigElementKey.TYPE, last);
        var markers = g.arrayOf(RigElementKey.TYPE, marker);
        var feetNulls = g.arrayOf(RigElementKey.TYPE, foot);
        var names = g.arrayOf(RigType.STRING, footNames);
        RigElementKey pelvis = pelvisKey(config);

        // ---- construction: each leg that is all there gets a null at its foot, hung from the leg's last bone where
        // the marker starts out, and its marker is kept for the walk. A leg that is missing a bone gets neither: its
        // place among the markers is a key that names nothing, so that the feet still line up with the legs.
        var build = g.forLoop().set("count", count);
        g.event(RigEvents.CONSTRUCTION)
                .then(g.setVariable(MARKERS)
                        .in("value", g.makeArray(RigElementKey.TYPE, 0).out("array")))
                .then(g.setVariable(LEGS).set("value", 0))
                .then(build);
        var markerAt = at(g, RigElementKey.TYPE, markers, build);
        var lastAt = at(g, RigElementKey.TYPE, lastBones, build);
        var bones = g.unit("hierarchy.get_chain")
                .in("first", at(g, RigElementKey.TYPE, firstBones, build))
                .in("last", lastAt);
        var hasBones = g.unit("math.int.greater")
                .in(
                        "a",
                        g.unit(RigArrayUnits.NUM, RigElementKey.TYPE)
                                .in("array", bones.out("items"))
                                .out("result"))
                .set("b", 0);
        var hasMarker = g.unit("hierarchy.item_exists").in("item", markerAt);
        var whole = g.branch()
                .in(
                        "condition",
                        g.unit("math.bool.and")
                                .in("a", hasBones.out("result"))
                                .in("b", hasMarker.out("exists"))
                                .out("result"));
        build.on("body", whole);
        var rest = g.unit("hierarchy.get_transform").in("item", markerAt).set("initial", true);
        var keep = g.unit(RigArrayUnits.ADD, RigElementKey.TYPE)
                .in("array", g.getVariable(MARKERS).out("value"))
                .in("element", markerAt);
        whole.on(
                        "true",
                        g.unit("hierarchy.spawn_null")
                                .in("name", at(g, RigType.STRING, names, build))
                                .in("parent", lastAt)
                                .in("transform", rest.out("transform"))
                                .set("space", RigSpace.GLOBAL))
                .then(keep)
                .then(g.setVariable(MARKERS).in("value", keep.out("array")))
                .then(g.setVariable(LEGS)
                        .in(
                                "value",
                                g.unit("math.int.add")
                                        .in("a", g.getVariable(LEGS).out("value"))
                                        .set("b", 1)
                                        .out("result")));
        var leaveOut = g.unit(RigArrayUnits.ADD, RigElementKey.TYPE)
                .in("array", g.getVariable(MARKERS).out("value"))
                .set("element", NONE);
        whole.on("false", leaveOut)
                .then(g.setVariable(MARKERS).in("value", leaveOut.out("array")))
                .then(g.unit("debug.report")
                        .in("text", at(g, RigType.STRING, g.arrayOf(RigType.STRING, leftOut), build)));

        // ---- forwards solve: walk
        RigLocomotor.Settings s = config.settings;
        var movement = g.unit("walk.movement_settings")
                .set("minimumStepLength", s.movement.minimumStepLength)
                .set("speedMax", s.movement.speedMax)
                .set("speedMin", s.movement.speedMin)
                .set("phaseSpeedMax", s.movement.phaseSpeedMax)
                .set("phaseSpeedMin", s.movement.phaseSpeedMin)
                .set("acceleration", s.movement.acceleration)
                .set("deceleration", s.movement.deceleration)
                .set("teleport", s.movement.teleport);
        var stepping = g.unit("walk.step_settings")
                .set("percentOfStrideInAir", s.stepping.percentOfStrideInAir)
                .set("airExtensionAtMaxSpeed", s.stepping.airExtensionAtMaxSpeed)
                .set("stepHeight", s.stepping.stepHeight)
                .set("stepEaseIn", s.stepping.stepEaseIn)
                .set("stepEaseOut", s.stepping.stepEaseOut)
                .set("enableFootCollision", s.stepping.enableFootCollision)
                .set("footCollisionGlobalScale", s.stepping.footCollisionGlobalScale)
                .set("enableGroundCollision", s.stepping.enableGroundCollision)
                .set("maxCollisionHeight", s.stepping.maxCollisionHeight)
                .set("orientFootToGroundPitch", s.stepping.orientFootToGroundPitch)
                .set("orientFootToGroundRoll", s.stepping.orientFootToGroundRoll);
        var body = g.unit("walk.pelvis_settings")
                .set("rotationStiffness", s.pelvis.rotationStiffness)
                .set("rotationDamping", s.pelvis.rotationDamping)
                .set("leadAmount", s.pelvis.leadAmount)
                .set("leadDampingHalfLife", s.pelvis.leadDampingHalfLife)
                .set("bobOffset", s.pelvis.bobOffset)
                .set("bobStiffness", s.pelvis.bobStiffness)
                .set("bobDamping", s.pelvis.bobDamping)
                .set("orientToGroundPitch", s.pelvis.orientToGroundPitch)
                .set("orientToGroundRoll", s.pelvis.orientToGroundRoll);
        // a step is never lifted by less than nothing, whatever the variable is set to
        var stepHeight = g.unit("math.float.max")
                .in("a", g.getVariable(STEP_HEIGHT).out("value"))
                .set("b", 0f);
        var walk = g.unit("walk.locomotor")
                .set("pelvis", pelvis)
                .in("footMarkers", g.getVariable(MARKERS).out("value"))
                .in("footSets", g.arrayOf(RigType.INT, sets).out("array"))
                .in("setPhaseOffsets", g.arrayOf(RigType.FLOAT, offsets).out("array"))
                .in("movement", movement.out("settings"))
                .in("stepping", stepping.out("settings"))
                .in("pelvisSettings", body.out("settings"))
                .set("footRadius", config.footRadius)
                .set("markerFootHeight", config.markerFootHeight)
                .set("footHeight", config.footHeight)
                .set("stepAhead", config.stepAhead)
                .set("teleportDistance", config.teleportDistance)
                .in("stepHeight", stepHeight.out("result"))
                .in("bodyHeight", g.getVariable(BODY_HEIGHT).out("value"));

        // ---- the body: where the pose has it, lifted and tilted by the walk
        var pose = g.unit("hierarchy.get_transform").set("item", pelvis);
        var parts = g.unit("math.transform.break").in("transform", pose.out("transform"));
        var raise = g.unit("math.vector.make").in("y", walk.out("lift"));
        var raised = g.unit("math.vector.add").in("a", parts.out("translation")).in("b", raise.out("result"));
        var tilted = g.unit("math.quat.multiply").in("a", walk.out("tilt")).in("b", parts.out("rotation"));
        var turned = g.unit("math.quat.normalize").in("value", tilted.out("result"));
        var carried = g.unit("math.transform.make")
                .in("translation", raised.out("result"))
                .in("rotation", turned.out("result"))
                .in("scale", parts.out("scale"));
        var moveBody = g.unit("hierarchy.set_transform").set("item", pelvis).in("transform", carried.out("result"));

        // ---- each leg: the null at its foot put where the walk has the foot, and the leg bent from its first bone
        // to it
        var legs = g.forLoop().set("count", count);
        var footNull = at(g, RigElementKey.TYPE, feetNulls, legs);
        var footAt = g.unit(RigArrayUnits.GET, RigType.TRANSFORM)
                .in("array", walk.out("feet"))
                .in("index", legs.out("index"));
        var footNow = g.unit("math.transform.break")
                .in(
                        "transform",
                        g.unit("hierarchy.get_transform").in("item", footNull).out("transform"));
        var placed = g.unit("math.transform.make")
                .in(
                        "translation",
                        g.unit("math.transform.break")
                                .in("transform", footAt.out("element"))
                                .out("translation"))
                .in("rotation", footNow.out("rotation"))
                .in("scale", footNow.out("scale"));
        var putFoot = g.unit("hierarchy.set_transform")
                .in("item", footNull)
                .in("transform", placed.out("result"))
                .set("propagateToChildren", false);
        var firstBone = at(g, RigElementKey.TYPE, firstBones, legs);
        var chain = g.unit("hierarchy.get_chain")
                .in("first", firstBone)
                .in("last", at(g, RigElementKey.TYPE, lastBones, legs));
        var withFoot = g.unit(RigArrayUnits.ADD, RigElementKey.TYPE)
                .in("array", chain.out("items"))
                .in("element", footNull);
        var footIndex = g.unit("math.int.subtract")
                .in(
                        "a",
                        g.unit(RigArrayUnits.NUM, RigElementKey.TYPE)
                                .in("array", withFoot.out("array"))
                                .out("result"))
                .set("b", 1);
        // the leg as the pose has it, turned at the hip by the least turn that points it at its foot, which may be far
        // round from where the pose has it while the body turns over its planted feet
        var asPosed = g.setVariable(LEG_UNBENT).in("value", legPose(g, withFoot));
        var hipWas = g.unit("math.transform.break").in("transform", element(g, LEG_UNBENT, 0));
        var pointed = g.unit("math.vector.subtract")
                .in(
                        "a",
                        g.unit("math.transform.break")
                                .in("transform", element(g, LEG_UNBENT, footIndex.out("result")))
                                .out("translation"))
                .in("b", hipWas.out("translation"));
        var pointTo = g.unit("math.vector.subtract")
                .in(
                        "a",
                        g.unit("math.transform.break")
                                .in("transform", footAt.out("element"))
                                .out("translation"))
                .in("b", hipWas.out("translation"));
        var aim = g.unit("math.quat.from_two_vectors")
                .in("a", pointed.out("result"))
                .in("b", pointTo.out("result"));
        var aimed = g.unit("math.quat.multiply").in("a", aim.out("result")).in("b", hipWas.out("rotation"));
        var turnHip = g.unit("hierarchy.set_transform")
                .in("item", firstBone)
                .in(
                        "transform",
                        g.unit("math.transform.make")
                                .in("translation", hipWas.out("translation"))
                                .in(
                                        "rotation",
                                        g.unit("math.quat.normalize")
                                                .in("value", aimed.out("result"))
                                                .out("result"))
                                .in("scale", hipWas.out("scale"))
                                .out("result"));
        var keepUnbent = g.setVariable(LEG_UNBENT).in("value", legPose(g, withFoot));
        var bend = g.unit("ik.spring_ik")
                .in("startBone", firstBone)
                .in("endBone", footNull)
                .set("effectorStrength", 0f)
                .set("rootStrength", 0f)
                .set("poleVector", new Vector3f(config.kneePole))
                .set("primaryAxis", new Vector3f(config.boneAxis))
                .set("secondaryAxis", new Vector3f(config.kneeAxis))
                .set("iterations", config.bendSteps);
        var keepBent = g.setVariable(LEG_BENT).in("value", legPose(g, withFoot));
        // each bone of the leg turned from how the pose had it by the least turn that points it where the bend took
        // its next joint: Spring IK turns its bones to two axes of the rig's, which are not every skeleton's
        var joints = g.forLoop().in("count", footIndex.out("result"));
        var next = g.unit("math.int.add").in("a", joints.out("index")).set("b", 1);
        var unbentAt = g.unit("math.transform.break").in("transform", element(g, LEG_UNBENT, joints.out("index")));
        var bentAt = g.unit("math.transform.break").in("transform", element(g, LEG_BENT, joints.out("index")));
        var wasAlong = g.unit("math.vector.subtract")
                .in(
                        "a",
                        g.unit("math.transform.break")
                                .in("transform", element(g, LEG_UNBENT, next.out("result")))
                                .out("translation"))
                .in("b", unbentAt.out("translation"));
        var nowAlong = g.unit("math.vector.subtract")
                .in(
                        "a",
                        g.unit("math.transform.break")
                                .in("transform", element(g, LEG_BENT, next.out("result")))
                                .out("translation"))
                .in("b", bentAt.out("translation"));
        var swing = g.unit("math.quat.from_two_vectors")
                .in("a", wasAlong.out("result"))
                .in("b", nowAlong.out("result"));
        var swung = g.unit("math.quat.multiply").in("a", swing.out("result")).in("b", unbentAt.out("rotation"));
        var keptTwist = g.unit("math.transform.make")
                .in("translation", bentAt.out("translation"))
                .in(
                        "rotation",
                        g.unit("math.quat.normalize")
                                .in("value", swung.out("result"))
                                .out("result"))
                .in("scale", unbentAt.out("scale"));
        joints.on(
                "body",
                g.unit("hierarchy.set_transform")
                        .in(
                                "item",
                                g.unit(RigArrayUnits.GET, RigElementKey.TYPE)
                                        .in("array", withFoot.out("array"))
                                        .in("index", joints.out("index"))
                                        .out("element"))
                        .in("transform", keptTwist.out("result")));
        // and the null at the foot back where the bend left it, which its bone, turned again, carried off
        var footBack = g.unit("hierarchy.set_transform")
                .in("item", footNull)
                .in("transform", element(g, LEG_BENT, footIndex.out("result")));
        var reach = g.unit("ik.fabrik")
                .in("items", withFoot.out("array"))
                .in("effector", footAt.out("element"))
                .set("precision", config.reachPrecision)
                .set("maxIterations", config.reachIterations)
                .set("setEffectorTransform", false);
        var inAir = g.unit(RigArrayUnits.GET, RigType.BOOL)
                .in("array", walk.out("swinging"))
                .in("index", legs.out("index"));
        var color = g.ifElse(RigType.COLOR)
                .in("condition", inAir.out("element"))
                .set("true", SWINGING_COLOR)
                .set("false", PLANTED_COLOR);
        var mark = g.unit("debug.draw_point")
                .in(
                        "position",
                        g.unit("math.transform.break")
                                .in("transform", footAt.out("element"))
                                .out("translation"))
                .in("color", color.out("result"));
        // with no leg to walk on, nothing is touched; and a leg left out at construction kept no marker. Its marker is
        // what says so: the null at its foot is named for its last bone, which another leg may end on too
        var anyLegs = g.branch()
                .in(
                        "condition",
                        g.unit("math.int.greater")
                                .in("a", g.getVariable(LEGS).out("value"))
                                .set("b", 0)
                                .out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(anyLegs);
        anyLegs.on("true", walk).then(moveBody).then(legs);
        var legIsThere = g.branch()
                .in(
                        "condition",
                        g.unit("hierarchy.item_exists")
                                .in(
                                        "item",
                                        g.unit(RigArrayUnits.GET, RigElementKey.TYPE)
                                                .in(
                                                        "array",
                                                        g.getVariable(MARKERS).out("value"))
                                                .in("index", legs.out("index"))
                                                .out("element"))
                                .out("exists"));
        legs.on("body", legIsThere);
        // the leg as it is before the null at its foot is moved: where the null is then is where the last bone ends
        legIsThere
                .on("true", withFoot)
                .then(asPosed)
                .then(turnHip)
                .then(keepUnbent)
                .then(putFoot)
                .then(bend)
                .then(keepBent)
                .then(joints)
                .on("completed", footBack)
                .then(reach)
                .then(mark);
        return g.build();
    }

    /** Where each element of a leg is now, in the rig's space: the leg's chain with the null at its foot. */
    private static RigGraphBuilder.Pin legPose(RigGraphBuilder g, RigGraphBuilder.Node withFoot) {
        return g.unit("hierarchy.get_transform_array")
                .in("items", withFoot.out("array"))
                .set("space", RigSpace.GLOBAL)
                .out("transforms");
    }

    private static RigGraphBuilder.Pin element(RigGraphBuilder g, String variable, RigGraphBuilder.Pin index) {
        return g.unit(RigArrayUnits.GET, RigType.TRANSFORM)
                .in("array", g.getVariable(variable).out("value"))
                .in("index", index)
                .out("element");
    }

    private static RigGraphBuilder.Pin element(RigGraphBuilder g, String variable, int index) {
        return g.unit(RigArrayUnits.GET, RigType.TRANSFORM)
                .in("array", g.getVariable(variable).out("value"))
                .set("index", index)
                .out("element");
    }

    /** What either form of the rig says of a leg it leaves out. */
    private static String leftOut(Leg leg) {
        return "leg " + leg.firstBone() + " to " + leg.lastBone() + " will not walk: it needs its bones in one chain"
                + " and its foot marker " + leg.footMarker();
    }

    /** The element of an array at a loop's index. */
    private static RigGraphBuilder.Pin at(
            RigGraphBuilder g, RigType<?> type, RigGraphBuilder.Node array, RigGraphBuilder.Node loop) {
        return g.unit(RigArrayUnits.GET, type)
                .in("array", array.out("array"))
                .in("index", loop.out("index"))
                .out("element");
    }

    // -------------------------------------------------------------------------------------------- as Java

    /** One leg as the Java logic holds it: what its nodes are handed, and what each of them remembers. */
    private static final class LegState {
        final RigArray items = new RigArray(RigElementKey.TYPE);
        final RigSpringIkUnits.Springs bend = new RigSpringIkUnits.Springs();
        final RigSolveUnits.FabrikState reach = new RigSolveUnits.FabrikState();
        final RigHierarchyUnits.Item readFoot = new RigHierarchyUnits.Item();
        final RigHierarchyUnits.Item writeFoot = new RigHierarchyUnits.Item();
        final RigArray unbent = new RigArray(RigType.TRANSFORM);
        final RigArray bent = new RigArray(RigType.TRANSFORM);
        final RigHierarchyUnits.Items readUnbent = new RigHierarchyUnits.Items();
        final RigHierarchyUnits.Items readBent = new RigHierarchyUnits.Items();
        final RigHierarchyUnits.Item writeJoint = new RigHierarchyUnits.Item();
        final RigHierarchyUnits.Item writeHip = new RigHierarchyUnits.Item();
        RigElementKey first;
        RigElementKey foot;
        RigTransformElement end;
        float reachError;
    }

    private final Config config;
    private final RigElementKey pelvis;
    private final List<LegState> legs = new ArrayList<>();
    private final RigWalkUnits.Walk walk = new RigWalkUnits.Walk();

    // what the nodes are handed
    private final RigArray markers = new RigArray(RigElementKey.TYPE);
    private final RigArray footSets = new RigArray(RigType.INT);
    private final RigArray phaseOffsets = new RigArray(RigType.FLOAT);

    // what the nodes give
    private final RigArray feet = new RigArray(RigType.TRANSFORM);
    private final RigArray swinging = new RigArray(RigType.BOOL);
    private final FloatRef lift = new FloatRef();
    private final Quaternionf tilt = new Quaternionf();
    private final Trs pose = new Trs();
    private final Vector3f translation = new Vector3f();
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f scale = new Vector3f();
    private final Vector3f raise = new Vector3f();
    private final Vector3f raised = new Vector3f();
    private final Quaternionf tilted = new Quaternionf();
    private final Quaternionf turned = new Quaternionf();
    private final Trs carried = new Trs();
    private final Trs footNow = new Trs();
    private final Vector3f footAt = new Vector3f();
    private final Quaternionf footTurn = new Quaternionf();
    private final Vector3f footScale = new Vector3f();
    private final Quaternionf footWanted = new Quaternionf();
    private final Vector3f footWantedScale = new Vector3f();
    private final Trs footPlaced = new Trs();
    private final Vector3f wasAlong = new Vector3f();
    private final Vector3f nowAlong = new Vector3f();
    private final Quaternionf swing = new Quaternionf();
    private final Quaternionf swung = new Quaternionf();
    private final Quaternionf upright = new Quaternionf();
    private final Trs keptTwist = new Trs();
    private final Trs scratch = new Trs();

    // what the nodes remember
    private final RigHierarchyUnits.Item readBody = new RigHierarchyUnits.Item();
    private final RigHierarchyUnits.Item writeBody = new RigHierarchyUnits.Item();
    private final RigHierarchyUnits.Item readMarker = new RigHierarchyUnits.Item();
    private final RigDebugUnits.Pen pen = new RigDebugUnits.Pen();

    private int stepHeightVariable = -1;
    private int bodyHeightVariable = -1;

    /**
     * The settings as they were when this instance was made: what a graph of this rig has as constants. The
     * configured ones are every instance's and anybody's to change later, and a walk does not change under a rig
     * that is running.
     */
    private final RigLocomotor.Settings settings = new RigLocomotor.Settings();

    public WalkingRig(Config config) {
        this.config = config;
        this.pelvis = pelvisKey(config);
        settings.set(config.settings);
        for (float offset : config.footSetPhaseOffsets) {
            phaseOffsets.addFloat(offset);
        }
    }

    /** The simulation, for a debugger or a test. */
    public RigLocomotor locomotor() {
        return walk.locomotor();
    }

    /** How fast it takes the body to be carried over the ground, in world units a second: what it steps ahead by. */
    public Vector3f bodyVelocity() {
        return walk.bodyVelocity();
    }

    /** How many of the legs it was told about it found; foot {@code i} of the simulation is leg {@code i}. */
    public int legCount() {
        return legs.size();
    }

    /**
     * How far the end of leg {@code i} was from its foot on the last solve, in rig units: nothing while the leg
     * reaches, and the shortfall when the foot is further off than the leg is long.
     */
    public float reachError(int leg) {
        return legs.get(leg).reachError;
    }

    @Override
    public boolean supports(String event) {
        return event.equals(RigEvents.CONSTRUCTION) || event.equals(RigEvents.FORWARDS_SOLVE);
    }

    /** Finds the legs' bones and stands a null at each foot, for the leg to be reached to. */
    @Override
    public void construction(RigContext context) {
        RigHierarchy h = context.hierarchy();
        legs.clear();
        markers.clear();
        footSets.clear();
        // -1 on a definition made some other way than definition(), which then walks as configured
        stepHeightVariable = floatVariable(context, STEP_HEIGHT);
        bodyHeightVariable = floatVariable(context, BODY_HEIGHT);
        for (Leg leg : config.legs) {
            RigElementKey last = RigElementKey.bone(leg.lastBone());
            RigElementKey marker = RigElementKey.bone(leg.footMarker());
            LegState state = new LegState();
            RigItemUnits.getChain(
                    RigElementKey.bone(leg.firstBone()),
                    last,
                    true,
                    true,
                    false,
                    state.items,
                    new RigItemUnits.Listed(),
                    context);
            boolean hasMarker = RigItemUnits.itemExists(marker, new CachedRigElement(), context);
            if (state.items.isEmpty() || !hasMarker) {
                // where it is the chain, the node has said what is wrong with it
                RigDebugUnits.report(leftOut(leg), RigContext.Severity.WARNING, context);
                continue;
            }
            RigHierarchyUnits.getTransform(marker, RigSpace.GLOBAL, true, scratch, readMarker, context);
            RigElementKey foot =
                    RigDynamicHierarchyUnits.spawnNull(last, footName(leg), scratch, RigSpace.GLOBAL, context);
            state.first = state.items.get(0);
            state.items.add(foot);
            state.foot = foot;
            state.end = (RigTransformElement) h.find(foot);
            markers.add(marker);
            footSets.addInt(leg.footSet());
            legs.add(state);
        }
    }

    /**
     * Each frame, as a list of the calls a graph of this rig makes ({@link #graph}): walk, move the body, reach each
     * leg.
     */
    @Override
    public void forwardsSolve(RigContext context) {
        if (legs.isEmpty()) {
            return;
        }
        float stepHeight = stepHeightVariable < 0
                ? -1f
                : RigMathUnits.max(context.variables().getFloat(stepHeightVariable), 0f);
        float bodyHeight = bodyHeightVariable < 0 ? 0f : context.variables().getFloat(bodyHeightVariable);
        RigWalkUnits.locomotor(
                pelvis,
                markers,
                footSets,
                phaseOffsets,
                settings.movement,
                settings.stepping,
                settings.pelvis,
                config.footRadius,
                config.markerFootHeight,
                config.footHeight,
                config.stepAhead,
                config.teleportDistance,
                stepHeight,
                bodyHeight,
                feet,
                swinging,
                lift,
                tilt,
                walk,
                context);

        RigHierarchyUnits.getTransform(pelvis, RigSpace.GLOBAL, false, pose, readBody, context);
        RigTransformUnits.breakTransform(pose, translation, rotation, scale);
        RigVectorUnits.makeVector(0f, lift.value, 0f, raise);
        RigVectorUnits.addVectors(translation, raise, raised);
        RigQuatUnits.multiplyRotations(tilt, rotation, tilted);
        RigQuatUnits.normalizeRotation(tilted, turned);
        RigTransformUnits.makeTransform(raised, turned, scale, carried);
        RigHierarchyUnits.setTransform(pelvis, RigSpace.GLOBAL, false, carried, 1f, true, writeBody, context);

        RigHierarchy h = context.hierarchy();
        for (int i = 0, n = legs.size(); i < n; i++) {
            LegState leg = legs.get(i);
            Trs target = feet.get(i);
            int last = leg.items.size() - 1;
            // the leg as the pose has it, turned at the hip by the least turn that points it at its foot, which may be
            // far round from where the pose has it while the body turns over its planted feet
            RigHierarchyUnits.getTransformArray(leg.items, RigSpace.GLOBAL, false, leg.unbent, leg.readUnbent, context);
            Trs hip = leg.unbent.get(0);
            RigVectorUnits.subtractVectors(leg.unbent.<Trs>get(last).translation, hip.translation, wasAlong);
            RigVectorUnits.subtractVectors(target.translation, hip.translation, nowAlong);
            RigQuatUnits.fromTwoVectors(wasAlong, nowAlong, swing);
            RigQuatUnits.multiplyRotations(swing, hip.rotation, swung);
            RigQuatUnits.normalizeRotation(swung, upright);
            RigTransformUnits.makeTransform(hip.translation, upright, hip.scale, keptTwist);
            RigHierarchyUnits.setTransform(
                    leg.first, RigSpace.GLOBAL, false, keptTwist, 1f, true, leg.writeHip, context);
            // before the null at the foot is moved: where it is then is where the leg's last bone ends
            RigHierarchyUnits.getTransformArray(leg.items, RigSpace.GLOBAL, false, leg.unbent, leg.readUnbent, context);
            RigHierarchyUnits.getTransform(leg.foot, RigSpace.GLOBAL, false, footNow, leg.readFoot, context);
            RigTransformUnits.breakTransform(footNow, footAt, footTurn, footScale);
            RigTransformUnits.breakTransform(target, footAt, footWanted, footWantedScale);
            RigTransformUnits.makeTransform(footAt, footTurn, footScale, footPlaced);
            RigHierarchyUnits.setTransform(
                    leg.foot, RigSpace.GLOBAL, false, footPlaced, 1f, false, leg.writeFoot, context);
            RigSpringIkUnits.springIk(
                    leg.first,
                    leg.foot,
                    256f,
                    0f,
                    0.5f,
                    0f,
                    0.5f,
                    0.4f,
                    config.kneePole,
                    false,
                    RigVectorKind.DIRECTION,
                    RigElementKey.NONE,
                    config.boneAxis,
                    config.kneeAxis,
                    false,
                    config.bendSteps,
                    true,
                    true,
                    leg.bend,
                    context);
            RigHierarchyUnits.getTransformArray(leg.items, RigSpace.GLOBAL, false, leg.bent, leg.readBent, context);
            // each bone turned from how the pose had it by the least turn that points it where the bend took its next
            // joint: Spring IK turns its bones to two axes of the rig's, which are not every skeleton's
            for (int joint = 0; joint < last; joint++) {
                Trs unbentAt = leg.unbent.get(joint);
                Trs bentAt = leg.bent.get(joint);
                RigVectorUnits.subtractVectors(
                        leg.unbent.<Trs>get(joint + 1).translation, unbentAt.translation, wasAlong);
                RigVectorUnits.subtractVectors(leg.bent.<Trs>get(joint + 1).translation, bentAt.translation, nowAlong);
                RigQuatUnits.fromTwoVectors(wasAlong, nowAlong, swing);
                RigQuatUnits.multiplyRotations(swing, unbentAt.rotation, swung);
                RigQuatUnits.normalizeRotation(swung, upright);
                RigTransformUnits.makeTransform(bentAt.translation, upright, unbentAt.scale, keptTwist);
                RigHierarchyUnits.setTransform(
                        leg.items.get(joint), RigSpace.GLOBAL, false, keptTwist, 1f, true, leg.writeJoint, context);
            }
            // and the null at the foot back where the bend left it, which its bone, turned again, carried off
            RigHierarchyUnits.setTransform(
                    leg.foot, RigSpace.GLOBAL, false, leg.bent.get(last), 1f, true, leg.writeFoot, context);
            RigSolveUnits.fabrik(
                    leg.items,
                    target,
                    config.reachPrecision,
                    1f,
                    true,
                    config.reachIterations,
                    false,
                    leg.reach,
                    context);
            RigDebugUnits.drawPoint(
                    target.translation,
                    swinging.getInt(i) != 0 ? SWINGING_COLOR : PLANTED_COLOR,
                    6f,
                    NO_OFFSET,
                    true,
                    pen,
                    context);
            // read only, for a test or a debugger: how near the leg got
            h.getGlobalTransform(leg.end, scratch);
            leg.reachError = scratch.translation.distance(target.translation);
        }
    }

    private static int floatVariable(RigContext context, String name) {
        int index = context.variables().index(name);
        return index >= 0 && context.variables().type(index) == RigType.FLOAT ? index : -1;
    }
}
