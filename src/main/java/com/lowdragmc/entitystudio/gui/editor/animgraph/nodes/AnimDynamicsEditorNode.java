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
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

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
 * <p>Every row is built from the {@link AnimDynamicsSettings} field of the same name: the field's
 * type picks the editor, its {@code @Configurable} the label and the tooltip, its
 * {@code @ConfigNumber} the range and wheel step, its initialiser the default. One table, so the
 * panel cannot drift from the solver — and a property with no tooltip is a build failure, not a row
 * an author has to guess at ({@code AnimGraphGameTest.everyAnimDynamicsPropertyIsInACategoryWithTips}).
 *
 * <p>Every length is in <b>blocks</b>, whatever units the model was exported in.
 */
@NodeAttribute(name = "es.node.anim_dynamics", group = "pose", graphTypes = AnimGraph.class)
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

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ---- on the node body: the chain, the way Unreal's title reads "Chain: A -> B" ----
        bone(context, "rootBone", "es.node.option.bound_bone", "es.anim_dynamics.bound_bone.tips", false);
        bone(context, "tipBone", "es.node.option.chain_end", "es.anim_dynamics.chain_end.tips", false);
        // ---- the values: one option per property, edited by its category rather than by a row of its own ----
        for (Category category : CATEGORIES) {
            for (String field : category.fields()) {
                value(context, field);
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
            category(context, category, () -> content(category));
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
        return fields(category);
    }

    /**
     * A bone option — Unreal's {@code FBoneReference}: typed as a bone
     * ({@link AnimTypeHandles#BONE}), drawn as the bone field — a text box a bone can be dragged
     * onto from the Skeleton panel, red when the previewed rig has no such bone — and persisted
     * through {@code BoneName.CODEC}, without which the toolkit would drop it on save.
     *
     * <p>⚠️ The field carries <b>no label</b>: both places that draw an option write the name
     * beside it, and passing one here is what printed {@code Bound Bone Bound Bone} on the node.
     */
    private void bone(IOptionDefinitionContext context, String id, String label, String tips,
                      boolean inspectorOnly) {
        var builder = context.addOption(id, AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable(label))
                .withTooltips(Tooltips.of(tips))
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY)
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new BoneNameConfigurator("",
                                () -> value.getValue() instanceof BoneName bone ? bone.name() : "",
                                name -> value.setValue(BoneName.of(name)), true)
                                .checkAgainst(this::previewSkeleton))));
        if (inspectorOnly) {
            builder.showInInspectorOnly();
        }
        builder.build();
    }

    /**
     * The option a property's value lives in, defined from the {@link AnimDynamicsSettings} field of
     * the same name: its type picks the option's, its initialiser the default.
     *
     * <p>{@code withoutConfigurator()} — the editor is the row its category builds
     * ({@link #row}). Without it every property would be drawn twice: once in its category and once
     * as a nameless row of its own.
     */
    private void value(IOptionDefinitionContext context, String name) {
        Field field = settingsField(name);
        Class<?> type = field.getType();
        Object fallback = defaultOf(field);
        TypeHandle handle;
        Object initial;
        if (type == BoneName.class) {
            handle = AnimTypeHandles.BONE;
            initial = BoneName.EMPTY;
        } else if (type.isEnum()) {
            // by name: the IR carries strings and the compiler reads the enum back by it
            handle = TypeHandles.STRING;
            initial = ((Enum<?>) fallback).name();
        } else if (type == float.class) {
            handle = TypeHandles.FLOAT;
            initial = fallback;
        } else if (type == int.class) {
            handle = TypeHandles.INT;
            initial = fallback;
        } else if (type == boolean.class) {
            handle = TypeHandles.BOOL;
            initial = fallback;
        } else if (type == Vector3f.class) {
            handle = AnimTypeHandles.VECTOR;
            initial = new Vector3f((Vector3f) fallback);
        } else {
            throw new IllegalStateException("no option type for AnimDynamicsSettings." + name + ": " + type);
        }
        var builder = context.addOption(name, handle)
                .withDisplayName(Component.translatable(configurableOf(field).name()))
                .withDefaultValue(initial)
                .showInInspectorOnly().withoutConfigurator();
        if (type == BoneName.class) {
            builder.withCodec(BoneName.CODEC);
        }
        builder.build();
    }

    /**
     * One category: an option that carries no value, whose display name is the group's title and
     * whose configurable is the group itself.
     */
    private void category(IOptionDefinitionContext context, Category category, Supplier<Configurator> content) {
        context.addOption(category.optionId(), TypeHandles.STRING)
                .withDisplayName(Component.translatable(category.label()))
                .withTooltips(Tooltips.of(category.label() + ".tips"))
                .withDefaultValue("")
                .withoutSerialization()
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(content.get())))
                .showInInspectorOnly().build();
    }

    /** The group under a category: one row per field, in the order the category lists them. */
    private ConfiguratorGroup fields(Category category) {
        ConfiguratorGroup group = new ConfiguratorGroup(category.label(), category.collapsed());
        group.addClass("es-anim-dynamics-category");
        for (String field : category.fields()) {
            group.addConfigurator(row(field));
        }
        return group;
    }

    /**
     * <b>One row</b>, reading and writing the option of the same name.
     *
     * <p>Drawn by the accessor registered for the field's type — a slider with the field's own range
     * for a number, three boxes for a vector, a toggle for a flag — so a property looks the same here
     * as the same property does on a component. The two exceptions are ours: a bone gets the field
     * that takes a drag from the Skeleton panel, and an enum a dropdown of <i>translated</i> names
     * rather than of its constants.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Configurator row(String name) {
        Field field = settingsField(name);
        Configurable configurable = configurableOf(field);
        Class<?> type = field.getType();
        Configurator row;
        if (type == BoneName.class) {
            row = new BoneNameConfigurator(configurable.name(),
                    () -> rawOption(name) instanceof BoneName bone ? bone.name() : "",
                    typed -> write(name, BoneName.of(typed)), configurable.forceUpdate())
                    .checkAgainst(this::previewSkeleton);
        } else if (type.isEnum()) {
            List<String> names = Arrays.stream(type.getEnumConstants())
                    .map(constant -> ((Enum<?>) constant).name()).toList();
            String first = ((Enum<?>) defaultOf(field)).name();
            row = new SelectorConfigurator<>(configurable.name(),
                    () -> rawOption(name) instanceof String saved && names.contains(saved) ? saved : first,
                    chosen -> write(name, chosen), first, configurable.forceUpdate(), names,
                    choice -> Component.translatable(configurable.name() + "." + choice).getString());
        } else {
            IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
            row = accessor.create(configurable.name(), () -> current(name, field),
                    value -> write(name, coerce(field, value)), configurable.forceUpdate(), field, DEFAULTS);
        }
        // ⚠️ Not optional. "Every setting has no tips, so I have no idea what any of them do" is what
        // this panel was reported as, and a property whose @Configurable has none fails the guard test
        // rather than shipping as a row with a number in it.
        return row.setTips(configurable.tips());
    }

    /** The option's value, or the field's default when the option has never been written. */
    private Object current(String name, Field field) {
        Object raw = rawOption(name);
        return raw == null ? defaultOf(field) : raw;
    }

    /** ⚠️ A FLOAT option will not take a Double: the editors hand back a {@link Number}, the constant wants the field's own type. */
    private static Object coerce(Field field, Object value) {
        if (value instanceof Number number) {
            if (field.getType() == float.class) {
                return number.floatValue();
            }
            if (field.getType() == int.class) {
                return number.intValue();
            }
        }
        return value;
    }

    private static Field settingsField(String name) {
        try {
            return AnimDynamicsSettings.class.getField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("AnimDynamicsSettings has no field " + name, e);
        }
    }

    private static Configurable configurableOf(Field field) {
        Configurable configurable = field.getAnnotation(Configurable.class);
        if (configurable == null) {
            throw new IllegalStateException("AnimDynamicsSettings." + field.getName()
                    + " has no @Configurable to name it and say what it does");
        }
        return configurable;
    }

    private static Object defaultOf(Field field) {
        try {
            return field.get(DEFAULTS);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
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
