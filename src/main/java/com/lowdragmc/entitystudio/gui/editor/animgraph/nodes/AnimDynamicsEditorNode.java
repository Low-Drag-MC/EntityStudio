package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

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
 * <h2>The properties, and where they are</h2>
 *
 * <p>On the node's body: the two bones — Unreal's {@code BoundBone} and {@code ChainEnd}, and its
 * title reads {@code Chain: A -> B} the same way. Everything else is in the <b>Inspector</b> when
 * the node is selected, under Unreal's property names and in Unreal's order, so a tutorial written
 * for Unreal reads straight across; {@link AnimDynamicsSettings} has the table of what maps to what.
 * The two limit lists are lists — rows with a bone field, added and removed with the buttons — the
 * way Unreal's {@code SphericalLimits} and {@code PlanarLimits} arrays are.
 *
 * <p>Every length is in <b>blocks</b>, whatever units the model was exported in.
 */
@NodeAttribute(name = "es.node.anim_dynamics", group = "pose", graphTypes = AnimGraph.class)
public class AnimDynamicsEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the solver's own, so the two cannot drift. */
    private static final AnimDynamicsSettings DEFAULTS = new AnimDynamicsSettings();

    /**
     * The rows of a limit list travel as ONE string option, separated by {@code ;} — which no bone
     * name and no number contains. A list option would read better and the toolkit has no type
     * handle for one: its options are the scalars a pin can carry. The row format is already a codec
     * ({@code AnimPhysSphericalLimit.write}), so this is the same text the compiler reads.
     */
    public static final String ROW_SEPARATOR = ";";

    @Override
    public String irTypeId() {
        return NodeTypeIds.ANIM_DYNAMICS;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ---- Setup: on the node body, the way Unreal's title reads "Chain: A -> B" ----
        bone(context, "rootBone", "es.node.option.bound_bone");
        bone(context, "tipBone", "es.node.option.chain_end");

        // ---- Constraint Setup ----
        number(context, "coneAngle", DEFAULTS.coneAngle);

        // ---- Physics Parameters, Unreal's names and order ----
        number(context, "gravityScale", DEFAULTS.gravityScale);
        number(context, "angularSpringConstant", DEFAULTS.angularSpringConstant);
        number(context, "linearDamping", DEFAULTS.linearDamping);
        number(context, "angularDamping", DEFAULTS.angularDamping);
        context.addOption("externalForce", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.option.externalForce"))
                .withDefaultValue(new Vector3f())
                .showInInspectorOnly().build();
        number(context, "sphereCollisionRadius", DEFAULTS.sphereCollisionRadius);
        number(context, "componentLinearAccScale", DEFAULTS.componentLinearAccScale);
        number(context, "componentAppliedLinearAccClamp", DEFAULTS.componentAppliedLinearAccClamp);
        number(context, "simSpaceAngularAlpha", DEFAULTS.simSpaceAngularAlpha);
        integer(context, "numSolverIterationsPreUpdate", DEFAULTS.numSolverIterationsPreUpdate);
        integer(context, "numSolverIterationsPostUpdate", DEFAULTS.numSolverIterationsPostUpdate);
        number(context, "resetDistance", DEFAULTS.resetDistance);

        // ---- Limits: lists, edited as lists ----
        context.addOption("sphericalLimits", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(LimitListConfigurator.spherical(this))))
                .showInInspectorOnly().build();
        context.addOption("planarLimits", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(LimitListConfigurator.planar(this))))
                .showInInspectorOnly().build();
    }

    /**
     * A bone option: a String, drawn as the bone field — a text box a bone can be dragged onto
     * from the Skeleton panel, red when the previewed rig has no such bone.
     *
     * <p>⚠️ A String and not a bone-typed option. The value's type is what the toolkit persists
     * and checks on load, and a saved graph whose option changed type between builds has that
     * value <b>silently discarded</b> ({@code NodeModel.updateConstantForInput}: "incompatible type,
     * remove constant"). It happened: both bones of every saved blueprint came back empty. The
     * widget is the only thing that needed to change, so the widget is the only thing that does.
     */
    private void bone(IOptionDefinitionContext context, String id, String label) {
        context.addOption(id, TypeHandles.STRING)
                .withDisplayName(Component.translatable(label))
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new BoneNameConfigurator(label,
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue, true)
                                .checkAgainst(this::previewSkeleton))))
                .build();
    }

    /** One float, named by the field it sets so the IR and the solver cannot drift apart. */
    private static void number(IOptionDefinitionContext context, String key, float fallback) {
        context.addOption(key, TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.option." + key))
                .withDefaultValue(fallback)
                .showInInspectorOnly().build();
    }

    private static void integer(IOptionDefinitionContext context, String key, int fallback) {
        context.addOption(key, TypeHandles.INT)
                .withDisplayName(Component.translatable("es.node.option." + key))
                .withDefaultValue(fallback)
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
        return List.of("rootBone", "tipBone", "coneAngle", "gravityScale", "angularSpringConstant",
                "linearDamping", "angularDamping", "externalForce", "sphereCollisionRadius",
                "componentLinearAccScale", "componentAppliedLinearAccClamp", "simSpaceAngularAlpha",
                "numSolverIterationsPreUpdate", "numSolverIterationsPostUpdate", "resetDistance",
                "sphericalLimits", "planarLimits");
    }

    // ---- the limit lists, as lists ----

    /**
     * ⚠️ The SAME objects for as long as the option has not changed underneath them. The list
     * editor rebuilds its rows whenever the list it is handed differs from the one it has, and a
     * fresh parse of an unchanged string is a list of new objects that differ by identity — which
     * rebuilt every row on every tick and took the keyboard away after each character typed.
     */
    private List<AnimPhysSphericalLimit> sphericalCache = List.of();
    private String sphericalCacheFor = null;
    private List<AnimPhysPlanarLimit> planarCache = List.of();
    private String planarCacheFor = null;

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

    private void write(String option, String packed) {
        if (getNodeModel() instanceof NodeModel model) {
            // setOptions, not writeOptions: a limit row cannot change the ports, and re-defining the
            // node is what takes the keyboard away from a field being typed in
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
