package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.*;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.network.chat.Component;

/**
 * Anim Dynamics: Unreal's node of the same name, a run of bones that swings behind the pose the graph produced (a
 * braid, a tail, a cape, a skirt).
 *
 * <p>A node rather than something switched on somewhere, which is Unreal's shape as well as the useful one: it sits at
 * a chosen point in the pose flow, its {@code Alpha} is a pin like any other, and a state machine can reach it in some
 * states and not others. Wire it between whatever produces the body's pose and the Output Pose.
 *
 * <p>The chain's root is in the node's title. The two bones (Unreal's {@code BoundBone} and {@code ChainEnd}) are at
 * the top of the graph's Inspector when the node is selected, and everything else is under them as Unreal's details
 * panel lays it out: named, collapsible categories ({@link #CATEGORIES}) under Unreal's own category and property
 * names, every row with a tooltip.
 *
 * <p>The toolkit draws one row per option and then overwrites that row's label with the option's display name
 * ({@code NodeElement.buildOptionConfigurators}). Two things follow:
 *
 * <ul>
 *   <li>A configurator supplied through {@code withConfigurable} must carry no label of its own: the node body draws
 *       the option's name beside it ({@code FieldValueInspector}), and it showed twice.</li>
 *   <li>A list option whose display name was {@code Component.empty()} had its group title erased, leaving unlabelled
 *       arrays. So a category is an option whose display name is the category's title and whose configurable is the
 *       group under it. The options carrying the values are {@code withoutConfigurator()}: a value has one editor, in
 *       its category, rather than a second nameless row.</li>
 * </ul>
 *
 * <p>Every row is built from the {@link AnimDynamicsSettings} field of the same name ({@link SettingsRows}): the
 * field's type picks the editor, its {@code @Configurable} the label and the tooltip, its {@code @ConfigNumber} the
 * range and wheel step, its initialiser the default. One table, so the panel cannot drift from the solver; a property
 * with no tooltip fails {@code AnimGraphGameTest.everyAnimDynamicsPropertyIsInACategoryWithTips}.
 *
 * <p>Every length is in blocks, whatever units the model was exported in.
 */
@NodeAttribute(name = "es.node.anim_dynamics", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class AnimDynamicsEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the solver's own, so the two cannot drift. */
    private static final AnimDynamicsSettings DEFAULTS = new AnimDynamicsSettings();

    /** @see RowListOption#SEPARATOR */
    public static final String ROW_SEPARATOR = RowListOption.SEPARATOR;

    /**
     * One category of the Inspector: Unreal's details-panel categories, in Unreal's order.
     *
     * @param optionId the option that hosts the group; it carries no value of its own
     * @param label    the category's title, and the tooltip key is this + {@code .tips}
     * @param collapsed whether it starts closed — the ones an author rarely opens do
     * @param fields   the {@link AnimDynamicsSettings} fields under it, in Unreal's order, or empty
     *                 for a category that is a list
     */
    private record Category(String optionId, String label, boolean collapsed, List<String> fields) {}

    /** Unreal's {@code Setup}: which bones, in which space. */
    private static final Category SETUP = new Category(
            "setupCategory",
            "es.anim_dynamics.category.setup",
            false,
            List.of("chain", "simulationSpace", "relativeSpaceBone"));
    /** Unreal's {@code PhysicsParameters} → {@code Body Definitions}: one row per bone of the chain. */
    private static final Category BODIES =
            new Category("bodiesCategory", "es.anim_dynamics.category.bodies", false, List.of());
    /**
     * Unreal's {@code PhysicsParameters}, minus what it marks {@code AdvancedDisplay}, plus the three component
     * linear-motion rows Unreal files under Settings.
     */
    private static final Category PHYSICS = new Category(
            "physicsCategory",
            "es.anim_dynamics.category.physics",
            false,
            List.of(
                    "gravityScale",
                    "useGravityOverride",
                    "gravityOverride",
                    "gravityOverrideInSimSpace",
                    "angularSpringConstant",
                    "linearSpringConstant",
                    "componentLinearAccScale",
                    "componentLinearVelScale",
                    "componentAppliedLinearAccClamp"));
    /** Unreal's {@code Forces}. */
    private static final Category FORCES =
            new Category("forcesCategory", "es.anim_dynamics.category.forces", false, List.of("externalForce"));
    /** Unreal's {@code Wind}: whether the level's wind sources blow the chain, and how hard. */
    private static final Category WIND =
            new Category("windCategory", "es.anim_dynamics.category.wind", false, List.of("enableWind", "windScale"));
    /** Unreal's {@code SimSpaceSettings} struct — how much of the body's own turning reaches the chain. */
    private static final Category SIM_SPACE = new Category(
            "simSpaceCategory",
            "es.anim_dynamics.category.sim_space",
            true,
            List.of("simSpaceAngularAlpha", "externalAngularVelocity", "maxAngularVelocity", "maxAngularAcceleration"));
    /** Unreal's {@code SphericalLimits}. */
    private static final Category SPHERICAL =
            new Category("sphericalCategory", "es.anim_dynamics.category.spherical", false, List.of());
    /** Unreal's {@code PlanarLimits}. */
    private static final Category PLANAR =
            new Category("planarCategory", "es.anim_dynamics.category.planar", false, List.of());
    /** What Unreal marks {@code AdvancedDisplay} on {@code PhysicsParameters}, plus our reset distance. */
    private static final Category ADVANCED = new Category(
            "advancedCategory",
            "es.anim_dynamics.category.advanced",
            true,
            List.of(
                    "linearDamping",
                    "angularDamping",
                    "angularBiasOverride",
                    "numSolverIterationsPreUpdate",
                    "numSolverIterationsPostUpdate",
                    "substepHz",
                    "resetDistance",
                    "doUpdate",
                    "doEval"));

    /**
     * Every category, in the order the Inspector shows them: the order Unreal's details panel pins them to
     * ({@code UAnimGraphNode_AnimDynamics::CustomizeDetails}: {@code Setup, PhysicsParameters, Settings,
     * SphericalLimit, PlanarLimit, Forces}). The main deviation: Body Definitions is hoisted out of Physics Parameters,
     * because it is an array with its own rows and Unreal's panel is four times as wide as this one. Smaller ones:
     * Unreal's Settings category becomes Sim Space, its AdvancedDisplay rows a closed Advanced category at the end, and
     * Preview and Retargetting are not here.
     */
    public static final List<Category> CATEGORIES =
            List.of(SETUP, BODIES, PHYSICS, SIM_SPACE, SPHERICAL, PLANAR, FORCES, WIND, ADVANCED);

    /** The three list options, each edited by the category of the same name. */
    private static final List<String> LISTS = List.of("bodies", "sphericalLimits", "planarLimits");

    private static final List<String> EXPORTED;

    static {
        List<String> exported = new ArrayList<>(List.of("rootBone", "tipBone"));
        for (Category category : CATEGORIES) {
            exported.addAll(category.fields());
        }
        exported.addAll(LISTS);
        exported.addAll(SkeletalControlEditorNode.sharedOptionIds());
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
     * The node says which chain it is (Unreal's title reads {@code Chain: A -> B} for the same reason): a rig with a
     * tail, two ears and
     * a cape has four of these, and four nodes all called "Anim Dynamics" have to be clicked one at a time to tell
     * apart.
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
    /**
     * The Alpha and Performance categories every skeletal control has ({@link SkeletalControlEditorNode}), which this
     * node does not extend because its own categories are laid out differently: the alpha input type with its rows,
     * and the LOD threshold.
     */
    private final SettingsRows alphaRows = new SettingsRows(this, SkeletalControlEditorNode.ALPHA_DEFAULTS);

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ---- the chain: Details rows like every other setting, with the root in the node's title ----
        rows.boneOption(context, "rootBone", "es.node.option.bound_bone", "es.anim_dynamics.bound_bone.tips");
        rows.boneOption(context, "tipBone", "es.node.option.chain_end", "es.anim_dynamics.chain_end.tips");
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
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
        }
        // ---- what the Inspector draws: Unreal's categories, titled and collapsible ----
        // Driven by the list, not by a second hand-written sequence: the Inspector shows options in the order they
        // were added, so a call order beside CATEGORIES is a second source of truth (it drifted the moment the list
        // was re-ordered to match Unreal's).
        for (Category category : CATEGORIES) {
            rows.category(context, category.optionId(), category.label(), () -> content(category));
        }
        for (String field : SkeletalControlEditorNode.ALPHA_FIELDS) {
            alphaRows.defineOptions(context, field);
        }
        for (String field : SkeletalControlEditorNode.PERFORMANCE_FIELDS) {
            alphaRows.defineOptions(context, field);
        }
        alphaRows.category(context, "alphaCategory", SkeletalControlEditorNode.ALPHA_CATEGORY, this::alphaCategory);
        alphaRows.category(
                context,
                "performanceCategory",
                SkeletalControlEditorNode.PERFORMANCE_CATEGORY,
                () -> alphaRows.group(
                        SkeletalControlEditorNode.PERFORMANCE_CATEGORY,
                        true,
                        SkeletalControlEditorNode.PERFORMANCE_FIELDS));
    }

    /** The alpha input type's selector, and under it the rows of whichever recipe is chosen. */
    private Configurator alphaCategory() {
        ConfiguratorGroup group = new ConfiguratorGroup(SkeletalControlEditorNode.ALPHA_CATEGORY, false);
        var selector = AlphaRows.selector(this, alphaRows);
        selector.selector.setId("es_skeletal_control_alpha_input_type");
        group.addConfigurator(selector);
        return group;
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
        if (AnimPhysSimSpaceType.BoneRelative.name()
                .equals(readStringOption("simulationSpace", DEFAULTS.simulationSpace.name()))) {
            refs.add(new BoneRef(
                    "relativeSpaceBone", "es.anim_dynamics.relative_space_bone", boneOption("relativeSpaceBone")));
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
                .withDisplayName(Component.translatable("es.node.port.source"))
                .build();
        // A pin and not just an option: Unreal's FAnimNode_SkeletalControlBase shows Alpha as a pin by default
        // (meta = PinShownByDefault), because "go rigid while this is happening" is a thing the graph knows and the
        // asset does not. Which pin follows the alpha input type, as on every skeletal control.
        AlphaRows.definePin(context, AlphaRows.inputType(this), 1f);
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
        refreshTitle();
    }

    @Override
    public List<String> exportedOptions() {
        return EXPORTED;
    }

    // ---- the lists, as lists ----

    /**
     * The SAME objects for as long as the option has not changed underneath them. The list editor rebuilds its rows
     * whenever the list it is handed differs from the one it has, and a fresh parse of an unchanged string differs by
     * identity, which rebuilt every row on every tick and took the keyboard away after each character typed.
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
     * The rows, kept to the chain: Unreal's {@code UpdateChainPhysicsBodyDefinitions}. One row per bone from the bound
     * bone to the chain end (or the bound bone alone with the chain off), in chain order. A bone that keeps its place
     * keeps its row; a bone that joins gets a copy of the first row, which is the prototype (author the root once and
     * the whole chain has it); a bone that leaves loses its row.
     *
     * <p>Needs the rig the blueprint is being previewed on to know the chain's bones, so it does nothing outside an
     * open blueprint editor, which is where the list is edited. A blueprint authored by code carries whatever rows it
     * wrote, and the compiler lends the first row to any bone without one.
     */
    public List<AnimPhysBodyDefinition> syncedBodies() {
        List<AnimPhysBodyDefinition> rows = bodies();
        Skeleton skeleton = previewSkeleton();
        if (skeleton == null) {
            return rows;
        }
        int[] joints = AnimDynamicsChain.chainJoints(
                skeleton, boneOption("rootBone"), boneOption("tipBone"), readBoolOption("chain", DEFAULTS.chain));
        if (joints == null) {
            return rows; // no such chain on this rig: nothing to key the rows by, so nothing is touched
        }
        boolean inStep = joints.length == rows.size();
        for (int i = 0; inStep && i < joints.length; i++) {
            inStep = skeleton.joint(joints[i])
                    .name()
                    .equals(rows.get(i).boundBone.name());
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

    /**
     * Writes one option's value.
     *
     * <p>setOptions, not writeOptions: nothing here can change the ports, and re-defining the node
     * is what rebuilds its element — which takes the keyboard away from the field being typed in.
     */
    private void write(String option, Object value) {
        if (getNodeModel() instanceof NodeModel model) {
            setOptions(model, Map.of(option, value));
        }
    }

    private static <T> List<T> parse(String packed, Function<String, T> row) {
        return RowListOption.parse(packed, row);
    }

    private static <T> String pack(List<T> rows, Function<T, String> row) {
        return RowListOption.pack(rows, row);
    }
}
