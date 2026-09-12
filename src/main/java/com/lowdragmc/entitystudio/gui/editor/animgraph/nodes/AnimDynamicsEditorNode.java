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
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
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
 * <h2>The properties, and where they are</h2>
 *
 * <p>On the node's body: the two bones — Unreal's {@code BoundBone} and {@code ChainEnd}, and its
 * title reads {@code Chain: A -> B} the same way. Everything else is in the <b>Inspector</b> when
 * the node is selected, under Unreal's property names and in Unreal's order, so a tutorial written
 * for Unreal reads straight across; {@link AnimDynamicsSettings} has the table of what maps to what.
 *
 * <p>⚠️ Those options are <b>defined from the settings class</b>, field by field: the option's id is
 * the field's name, its label and tooltip are the field's {@code @Configurable}, its type is the
 * field's, its default is the field's initialiser and its range and wheel are the field's
 * {@code @ConfigNumber}. Two tables — one here, one there — drifted twice; one cannot.
 *
 * <p>The three lists are lists, the way Unreal's {@code PhysicsBodyDefinitions},
 * {@code SphericalLimits} and {@code PlanarLimits} arrays are: rows with fields, added and removed
 * with buttons. The bodies list is kept to <b>one row per bone of the chain</b> by
 * {@link #syncedBodies}, which is Unreal's {@code UpdateChainPhysicsBodyDefinitions}.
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
     * The node-level properties, each a field of {@link AnimDynamicsSettings}, in the order Unreal's
     * details panel lists them: Setup, then Physics Parameters, then the solver.
     */
    private static final List<String> SETTINGS = List.of(
            "chain", "simulationSpace", "relativeSpaceBone",
            "doUpdate", "doEval",
            "gravityScale", "useGravityOverride", "gravityOverride", "gravityOverrideInSimSpace",
            "linearSpringConstant", "angularSpringConstant", "linearDamping", "angularDamping",
            "angularBiasOverride", "externalForce",
            "componentLinearAccScale", "componentLinearVelScale", "componentAppliedLinearAccClamp",
            "simSpaceAngularAlpha", "externalAngularVelocity", "maxAngularVelocity", "maxAngularAcceleration",
            "numSolverIterationsPreUpdate", "numSolverIterationsPostUpdate", "substepHz", "resetDistance");
    private static final List<String> LISTS = List.of("bodies", "sphericalLimits", "planarLimits");
    private static final List<String> EXPORTED;

    static {
        List<String> exported = new ArrayList<>(List.of("rootBone", "tipBone"));
        exported.addAll(SETTINGS);
        exported.addAll(LISTS);
        EXPORTED = List.copyOf(exported);
    }

    @Override
    public String irTypeId() {
        return NodeTypeIds.ANIM_DYNAMICS;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ---- on the node body: the chain, the way Unreal's title reads "Chain: A -> B" ----
        bone(context, "rootBone", "es.node.option.bound_bone", Tooltips.of("es.anim_dynamics.bound_bone.tips"), false);
        bone(context, "tipBone", "es.node.option.chain_end", Tooltips.of("es.anim_dynamics.chain_end.tips"), false);
        // ---- in the Inspector: every other property, defined from the settings class ----
        for (String field : SETTINGS) {
            setting(context, field);
        }
        // ---- the lists, edited as lists ----
        list(context, "bodies", () -> new BodyListConfigurator(this));
        list(context, "sphericalLimits", () -> LimitListConfigurator.spherical(this));
        list(context, "planarLimits", () -> LimitListConfigurator.planar(this));
    }

    /**
     * A bone option — Unreal's {@code FBoneReference}: typed as a bone
     * ({@link AnimTypeHandles#BONE}), drawn as the bone field — a text box a bone can be dragged
     * onto from the Skeleton panel, red when the previewed rig has no such bone — and persisted
     * through {@code BoneName.CODEC}, without which the toolkit would drop it on save.
     */
    private void bone(IOptionDefinitionContext context, String id, String label, Tooltips tips,
                      boolean inspectorOnly) {
        var builder = context.addOption(id, AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable(label))
                .withTooltips(tips)
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY)
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new BoneNameConfigurator(label,
                                () -> value.getValue() instanceof BoneName bone ? bone.name() : "",
                                name -> value.setValue(BoneName.of(name)), true)
                                .checkAgainst(this::previewSkeleton))));
        if (inspectorOnly) {
            builder.showInInspectorOnly();
        }
        builder.build();
    }

    /**
     * One option, defined from the {@link AnimDynamicsSettings} field of the same name: the field's
     * type picks the option's, the field's initialiser is the default, and its annotations are the
     * label, the tooltip and — for a number — the range and the wheel step.
     */
    private void setting(IOptionDefinitionContext context, String name) {
        Field field = settingsField(name);
        Configurable configurable = field.getAnnotation(Configurable.class);
        if (configurable == null) {
            throw new IllegalStateException("AnimDynamicsSettings." + name + " has no @Configurable to define an option from");
        }
        String label = configurable.name();
        Tooltips tips = Tooltips.of(configurable.tips());
        Object fallback = defaultOf(field);
        Class<?> type = field.getType();
        if (type == BoneName.class) {
            bone(context, name, label, tips, true);
        } else if (type.isEnum()) {
            // stored by name: the IR carries strings and the compiler reads the enum back by it
            List<String> names = Arrays.stream(type.getEnumConstants()).map(c -> ((Enum<?>) c).name()).toList();
            String first = ((Enum<?>) fallback).name();
            context.addOption(name, TypeHandles.STRING)
                    .withDisplayName(Component.translatable(label))
                    .withTooltips(tips)
                    .withDefaultValue(first)
                    .withConfigurable((value, handle) -> IConfigurable.create(group ->
                            group.addConfigurator(new SelectorConfigurator<>(label,
                                    () -> value.getValue() instanceof String s && names.contains(s) ? s : first,
                                    value::setValue, first, value.forceUpdate(), names,
                                    choice -> Component.translatable(label + "." + choice).getString())
                                    .setTips(configurable.tips()))))
                    .showInInspectorOnly().build();
        } else if (type == float.class || type == int.class) {
            boolean integer = type == int.class;
            ConfigNumber number = field.getAnnotation(ConfigNumber.class);
            var builder = context.addOption(name, integer ? TypeHandles.INT : TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable(label))
                    .withTooltips(tips)
                    .withDefaultValue(fallback);
            if (number != null) {
                // the field's own range and wheel, so the Inspector's slider is the settings class's
                builder.withConfigurable((value, handle) -> IConfigurable.create(group ->
                        group.addConfigurator(new NumberConfigurator(label,
                                () -> value.getValue() instanceof Number n ? n : (Number) fallback,
                                v -> value.setValue(integer ? (Object) v.intValue() : (Object) v.floatValue()),
                                (Number) fallback, value.forceUpdate())
                                .setRange(number.range()[0], number.range()[1]).setWheel(number.wheel())
                                .setTips(configurable.tips()))));
            }
            builder.showInInspectorOnly().build();
        } else if (type == boolean.class) {
            context.addOption(name, TypeHandles.BOOL)
                    .withDisplayName(Component.translatable(label))
                    .withTooltips(tips)
                    .withDefaultValue(fallback)
                    .showInInspectorOnly().build();
        } else if (type == Vector3f.class) {
            context.addOption(name, AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable(label))
                    .withTooltips(tips)
                    .withDefaultValue(new Vector3f((Vector3f) fallback))
                    .showInInspectorOnly().build();
        } else {
            throw new IllegalStateException("no option type for AnimDynamicsSettings." + name + ": " + type);
        }
    }

    private static Field settingsField(String name) {
        try {
            return AnimDynamicsSettings.class.getField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("AnimDynamicsSettings has no field " + name, e);
        }
    }

    private static Object defaultOf(Field field) {
        try {
            return field.get(DEFAULTS);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A list option: rows packed into one string, edited by a list editor built when the Inspector asks. */
    private static void list(IOptionDefinitionContext context, String id, Supplier<Configurator> editor) {
        context.addOption(id, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(editor.get())))
                .showInInspectorOnly().build();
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

    private String boneOption(String id) {
        return rawOption(id) instanceof BoneName bone ? bone.name() : "";
    }

    private void write(String option, String packed) {
        if (getNodeModel() instanceof NodeModel model) {
            // setOptions, not writeOptions: a row cannot change the ports, and re-defining the node
            // is what takes the keyboard away from a field being typed in
            setOptions(model, java.util.Map.of(option, packed));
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
