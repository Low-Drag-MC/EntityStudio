package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * <b>Anim Dynamics</b> — Unreal's node of the same name: a run of bones that swings behind the pose
 * the graph produced. A braid, a tail, a cape, a skirt.
 *
 * <p>It is a node rather than something switched on somewhere, and that is Unreal's shape as well as
 * the useful one: it sits at a chosen point in the pose flow, its {@code Alpha} is a pin like any
 * other, and a state machine can reach it in some states and not others. Wire it between whatever
 * produces the body's pose and the Output Pose.
 *
 * <h2>Where the properties are</h2>
 *
 * <p>On the node's body: the two bones — Unreal's {@code BoundBone} and {@code ChainEnd}. Everything
 * else is in the graph's <b>Inspector</b> when the node is selected, laid out as Unreal's details
 * panel lays it out: <b>named, collapsible categories</b> ({@link #CATEGORIES}), under Unreal's own
 * category and property names, every row with a tooltip saying what it does.
 *
 * <h2>⚠️ How a category is drawn, and why it looks like this</h2>
 *
 * <p>The toolkit draws <b>one row per option</b> and then <b>overwrites that row's label</b> with the
 * option's display name ({@code NodeElement.buildOptionConfigurators}). Two things follow, and both
 * were reported as bugs before they were understood:
 *
 * <ul>
 *   <li>A configurator supplied through {@code withConfigurable} must carry <b>no label of its
 *       own</b> — the node body draws the option's name beside it ({@code FieldValueInspector}) and
 *       showed it twice: {@code Bound Bone Bound Bone}.</li>
 *   <li>A list option whose display name was {@code Component.empty()} had its group title
 *       <i>erased</i>: three unlabelled arrays in the Inspector with no way to tell which was which.
 *       So a category is an option whose display name <b>is</b> the category's title and whose
 *       configurable is the group under it. The options that carry the actual values are declared
 *       {@code withoutConfigurator()} — a value has one editor, in its category, rather than a
 *       second nameless row of its own.</li>
 * </ul>
 *
 * <p>Every row is built from the {@link AnimDynamicsSettings} field of the same name
 * ({@link SettingsRows}): the field's type picks the editor, its {@code @Configurable} the label
 * and the tooltip, its {@code @ConfigNumber} the range and wheel step, its initialiser the default.
 * One table, so the panel cannot drift from the solver — and a property with no tooltip is a build
 * failure, not a row an author has to guess at
 * ({@code AnimGraphGameTest.everyAnimDynamicsPropertyIsInACategoryWithTips}).
 *
 * <p>Every length is in <b>blocks</b>, whatever units the model was exported in.
 */
@NodeAttribute(name = "es.node.anim_dynamics", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class AnimDynamicsEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the solver's own, so the two cannot drift. */
    private static final AnimDynamicsSettings DEFAULTS = new AnimDynamicsSettings();

    /**
     * The rows of a list travel as ONE string option, separated by {@code ;} — which no bone name
     * and no number contains. A list option would read better and the toolkit has no type handle for
     * one: its options are the scalars a pin can carry. The row format is already a codec
     * ({@code AnimPhysSphericalLimit.write}), so this is the same text the compiler reads.
     */
    public static final String ROW_SEPARATOR = ";";

    /**
     * <b>One category of the Inspector</b> — Unreal's details-panel categories, in Unreal's order.
     *
     * @param optionId the option that hosts the group; it carries no value of its own
     * @param label    the category's title, and the tooltip key is this + {@code .tips}
     * @param collapsed whether it starts closed — the ones an author rarely opens do
     * @param fields   the {@link AnimDynamicsSettings} fields under it, in Unreal's order, or empty
     *                 for a category that is a list
     */
    private record Category(String optionId, String label, boolean collapsed, List<String> fields) {
    }

    /** Unreal's {@code Setup}: which bones, in which space. */
    private static final Category SETUP = new Category("setupCategory", "es.anim_dynamics.category.setup",
            false, List.of("chain", "simulationSpace", "relativeSpaceBone"));
    /** Unreal's {@code PhysicsParameters} → {@code Body Definitions}: one row per bone of the chain. */
    private static final Category BODIES = new Category("bodiesCategory", "es.anim_dynamics.category.bodies",
            false, List.of());
    /** Unreal's {@code PhysicsParameters}, minus what it marks {@code AdvancedDisplay}. */
    private static final Category PHYSICS = new Category("physicsCategory", "es.anim_dynamics.category.physics",
            false, List.of("gravityScale", "useGravityOverride", "gravityOverride", "gravityOverrideInSimSpace",
            "angularSpringConstant", "linearSpringConstant",
            "componentLinearAccScale", "componentLinearVelScale", "componentAppliedLinearAccClamp"));
    /** Unreal's {@code Forces}. */
    private static final Category FORCES = new Category("forcesCategory", "es.anim_dynamics.category.forces",
            false, List.of("externalForce"));
    /** Unreal's {@code SimSpaceSettings} struct — how much of the body's own turning reaches the chain. */
    private static final Category SIM_SPACE = new Category("simSpaceCategory", "es.anim_dynamics.category.sim_space",
            true, List.of("simSpaceAngularAlpha", "externalAngularVelocity",
            "maxAngularVelocity", "maxAngularAcceleration"));
    /** Unreal's {@code SphericalLimits}. */
    private static final Category SPHERICAL = new Category("sphericalCategory", "es.anim_dynamics.category.spherical",
            false, List.of());
    /** Unreal's {@code PlanarLimits}. */
    private static final Category PLANAR = new Category("planarCategory", "es.anim_dynamics.category.planar",
            false, List.of());
    /** What Unreal marks {@code AdvancedDisplay} on {@code PhysicsParameters}, plus our reset distance. */
    private static final Category ADVANCED = new Category("advancedCategory", "es.anim_dynamics.category.advanced",
            true, List.of("linearDamping", "angularDamping", "angularBiasOverride",
            "numSolverIterationsPreUpdate", "numSolverIterationsPostUpdate", "substepHz", "resetDistance",
            "doUpdate", "doEval"));

    /**
     * Every category, in the order the Inspector shows them — which is the order Unreal's own
     * details panel pins them to ({@code UAnimGraphNode_AnimDynamics::CustomizeDetails}:
     * {@code Setup, PhysicsParameters, Settings, SphericalLimit, PlanarLimit, Forces}). Body
     * Definitions is hoisted out of Physics Parameters, which is the one deviation: it is an array
     * with its own rows, and Unreal's panel is four times as wide as this one.
     */
    public static final List<Category> CATEGORIES =
            List.of(SETUP, BODIES, PHYSICS, SIM_SPACE, SPHERICAL, PLANAR, FORCES, ADVANCED);

    /** The three list options, each edited by the category of the same name. */
    private static final List<String> LISTS = List.of("bodies", "sphericalLimits", "planarLimits");

    private static final List<String> EXPORTED;

    static {
        List<String> exported = new ArrayList<>(List.of("rootBone", "tipBone"));
        for (Category category : CATEGORIES) {
            exported.addAll(category.fields());
        }
        exported.addAll(LISTS);
        EXPORTED = List.copyOf(exported);
    }

    /** Every {@link AnimDynamicsSettings} field the Inspector has a row for — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>();
        for (Category category : CATEGORIES) {
            fields.addAll(category.fields());
        }
        return fields;
    }

    /** The label keys of the categories — for the guard test. */
    public static List<String> categoryLabels() {
        return CATEGORIES.stream().map(Category::label).toList();
    }

    @Override
    public String irTypeId() {
        return NodeTypeIds.ANIM_DYNAMICS;
    }

    /**
     * <b>The node says which chain it is</b> — Unreal's title reads {@code Chain: A -> B} for the
     * same reason: a rig with a tail, two ears and a cape has four of these, and four nodes all
     * called "Anim Dynamics" have to be clicked one at a time to tell apart.
     */
    @Override
    public Component getDisplayName() {
        String bound = boneOption("rootBone");
        return bound.isEmpty()
                ? Component.translatable("es.node.anim_dynamics")
                : Component.translatable("es.node.anim_dynamics.named", bound);
    }

    /** The rows and options of {@link AnimDynamicsSettings} — the machinery every settings table shares. */
    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ---- the chain: Details rows like every other setting, with the root in the node's title ----
        rows.boneOption(context, "rootBone", "es.node.option.bound_bone", "es.anim_dynamics.bound_bone.tips", true);
        rows.boneOption(context, "tipBone", "es.node.option.chain_end", "es.anim_dynamics.chain_end.tips", true);
        // ---- the values: one option per property, edited by its category rather than by a row of its own ----
        for (Category category : CATEGORIES) {
            for (String field : category.fields()) {
                rows.defineOptions(context, field);
            }
        }
        for (String list : LISTS) {
            context.addOption(list, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option." + list))
                    .withDefaultValue("")
                    .showInInspectorOnly().withoutConfigurator().build();
        }
        // ---- what the Inspector draws: Unreal's categories, titled and collapsible ----
        // ⚠️ Driven by the list, not by a second hand-written sequence: the Inspector shows options
        // in the order they were added, so a call order beside CATEGORIES is a second source of
        // truth — and it drifted the moment the list was re-ordered to match Unreal's.
        for (Category category : CATEGORIES) {
            SettingsRows.category(context, category.optionId(), category.label(), () -> content(category));
        }
    }

    /** What a category draws: its own rows, or the list it is the title of. */
    private Configurator content(Category category) {
        if (category == BODIES) {
            return new BodyListConfigurator(this);
        }
        if (category == SPHERICAL) {
            return LimitListConfigurator.spherical(this);
        }
        if (category == PLANAR) {
            return LimitListConfigurator.planar(this);
        }
        // the group under a category: one row per field, in the order the category lists them
        ConfiguratorGroup group = rows.group(category.label(), category.collapsed(), category.fields());
        group.addClass("es-anim-dynamics-category");
        return group;
    }

    /**
     * Every bone typed on this node, for the rig check: the chain's two ends, the space bone when
     * the chain rides one, and the bones the limits are placed on. Not the body rows' — those are
     * kept in step with the chain by {@link #syncedBodies} rather than typed.
     */
    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        refs.add(new BoneRef("rootBone", "es.node.option.bound_bone", boneOption("rootBone")));
        refs.add(new BoneRef("tipBone", "es.node.option.chain_end", boneOption("tipBone")));
        if (com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSimSpaceType.BoneRelative.name()
                .equals(readStringOption("simulationSpace", DEFAULTS.simulationSpace.name()))) {
            refs.add(new BoneRef("relativeSpaceBone", "es.anim_dynamics.relative_space_bone",
                    boneOption("relativeSpaceBone")));
        }
        for (AnimPhysSphericalLimit limit : sphericalLimits()) {
            refs.add(new BoneRef("sphericalLimits", "es.node.option.sphericalLimits", limit.bone.name()));
        }
        for (AnimPhysPlanarLimit limit : planarLimits()) {
            refs.add(new BoneRef("planarLimits", "es.node.option.planarLimits", limit.bone.name()));
        }
        return refs;
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source")).build();
        // ⚠️ A pin and not just an option, which is the whole difference between this and the
        // component it replaced: Unreal's FAnimNode_SkeletalControlBase shows Alpha as a pin by
        // default (meta = PinShownByDefault), because "go rigid while this is happening" is a thing
        // the graph knows and the asset does not.
        context.addInputPort("alpha", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.alpha"))
                .withDefaultValue(1f).build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose")).build();
        refreshTitle();
    }

    @Override
    public List<String> exportedOptions() {
        return EXPORTED;
    }

    // ---- the lists, as lists ----

    /**
     * ⚠️ The SAME objects for as long as the option has not changed underneath them. The list
     * editor rebuilds its rows whenever the list it is handed differs from the one it has, and a
     * fresh parse of an unchanged string is a list of new objects that differ by identity — which
     * rebuilt every row on every tick and took the keyboard away after each character typed.
     */
    private List<AnimPhysBodyDefinition> bodiesCache = List.of();
    private String bodiesCacheFor = null;
    private List<AnimPhysSphericalLimit> sphericalCache = List.of();
    private String sphericalCacheFor = null;
    private List<AnimPhysPlanarLimit> planarCache = List.of();
    private String planarCacheFor = null;

    /** The per-body rows as saved — Unreal's {@code PhysicsBodyDefinitions}, root first. */
    public List<AnimPhysBodyDefinition> bodies() {
        String packed = readStringOption("bodies", "");
        if (!packed.equals(bodiesCacheFor)) {
            bodiesCache = parse(packed, AnimPhysBodyDefinition::parse);
            bodiesCacheFor = packed;
        }
        return bodiesCache;
    }

    /**
     * <b>The rows, kept to the chain</b> — Unreal's {@code UpdateChainPhysicsBodyDefinitions}: one
     * row per bone from the bound bone to the chain end (or the bound bone alone with the chain
     * off), in chain order. A bone that keeps its place keeps its row; a bone that joins gets a
     * <b>copy of the first row</b>, which is the prototype — author the root once and the whole
     * chain has it; a bone that leaves loses its row.
     *
     * <p>Needs the rig the blueprint is being previewed on to know the chain's bones, so it does
     * nothing outside an open blueprint editor — which is where the list is edited. A blueprint
     * authored by code carries whatever rows it wrote, and the compiler lends the first row to any
     * bone without one.
     */
    public List<AnimPhysBodyDefinition> syncedBodies() {
        List<AnimPhysBodyDefinition> rows = bodies();
        Skeleton skeleton = previewSkeleton();
        if (skeleton == null) {
            return rows;
        }
        int[] joints = AnimDynamicsChain.chainJoints(skeleton, boneOption("rootBone"),
                boneOption("tipBone"), readBoolOption("chain", DEFAULTS.chain));
        if (joints == null) {
            return rows;   // no such chain on this rig: nothing to key the rows by, so nothing is touched
        }
        boolean inStep = joints.length == rows.size();
        for (int i = 0; inStep && i < joints.length; i++) {
            inStep = skeleton.joint(joints[i]).name().equals(rows.get(i).boundBone.name());
        }
        if (inStep) {
            return rows;
        }
        AnimPhysBodyDefinition prototype = rows.isEmpty() ? new AnimPhysBodyDefinition() : rows.get(0);
        List<AnimPhysBodyDefinition> next = new ArrayList<>(joints.length);
        for (int joint : joints) {
            String bone = skeleton.joint(joint).name();
            AnimPhysBodyDefinition row = null;
            for (AnimPhysBodyDefinition candidate : rows) {
                if (candidate.boundBone.name().equals(bone)) {
                    row = candidate;
                    break;
                }
            }
            if (row == null) {
                row = prototype.copy();
                row.boundBone = BoneName.of(bone);
            }
            next.add(row);
        }
        setBodies(next);
        return bodiesCache;
    }

    public List<AnimPhysSphericalLimit> sphericalLimits() {
        String packed = readStringOption("sphericalLimits", "");
        if (!packed.equals(sphericalCacheFor)) {
            sphericalCache = parse(packed, AnimPhysSphericalLimit::parse);
            sphericalCacheFor = packed;
        }
        return sphericalCache;
    }

    public List<AnimPhysPlanarLimit> planarLimits() {
        String packed = readStringOption("planarLimits", "");
        if (!packed.equals(planarCacheFor)) {
            planarCache = parse(packed, AnimPhysPlanarLimit::parse);
            planarCacheFor = packed;
        }
        return planarCache;
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setBodies(List<AnimPhysBodyDefinition> rows) {
        bodiesCache = new ArrayList<>(rows);
        bodiesCacheFor = pack(rows, AnimPhysBodyDefinition::write);
        write("bodies", bodiesCacheFor);
    }

    public void setSphericalLimits(List<AnimPhysSphericalLimit> rows) {
        sphericalCache = new ArrayList<>(rows);
        sphericalCacheFor = pack(rows, AnimPhysSphericalLimit::write);
        write("sphericalLimits", sphericalCacheFor);
    }

    public void setPlanarLimits(List<AnimPhysPlanarLimit> rows) {
        planarCache = new ArrayList<>(rows);
        planarCacheFor = pack(rows, AnimPhysPlanarLimit::write);
        write("planarLimits", planarCacheFor);
    }

    /**
     * The bone this chain hangs from — Unreal's {@code BoundBone}, and the name a chain is known by.
     * Public because it is this node's identity to the viewport, which asks which chain is selected
     * so it can draw that one; the runtime node answers to the same name
     * ({@code AnimDynamicsNode.rootBone}).
     */
    public String boundBone() {
        return boneOption("rootBone");
    }

    private String boneOption(String id) {
        return rawOption(id) instanceof BoneName bone ? bone.name() : "";
    }

    /**
     * Writes one option's value.
     *
     * <p>setOptions, not writeOptions: nothing here can change the ports, and re-defining the node
     * is what rebuilds its element — which takes the keyboard away from the field being typed in.
     */
    private void write(String option, Object value) {
        if (getNodeModel() instanceof NodeModel model) {
            setOptions(model, java.util.Map.of(option, value));
        }
    }

    private static <T> List<T> parse(String packed, Function<String, T> row) {
        List<T> rows = new ArrayList<>();
        for (String part : packed.split(ROW_SEPARATOR)) {
            if (!part.isBlank()) {
                rows.add(row.apply(part.trim()));
            }
        }
        return rows;
    }

    private static <T> String pack(List<T> rows, Function<T, String> row) {
        StringBuilder packed = new StringBuilder();
        for (T item : rows) {
            if (!packed.isEmpty()) {
                packed.append(ROW_SEPARATOR);
            }
            packed.append(row.apply(item));
        }
        return packed.toString();
    }
}
