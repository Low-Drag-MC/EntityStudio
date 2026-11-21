package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigNodeSettings;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.controlrig.BuiltInControlRigs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Control Rig: runs a rig on the pose flowing through (doc 70 §6.9). The rig is chosen in the Details panel, or
 * promoted to a pin and driven by a Control Rig variable, and the title names it; the rest is how the pose crosses
 * into the rig, what else crosses with it (pins for the rig's variables and controls, curves, the events it runs),
 * then the alpha and LOD rows every node that moves bones has.
 *
 * <p>The rigs offered are the ones registered in Java ({@link BuiltInControlRigs}); rig assets join them when the rig
 * editor exists.
 *
 * @implNote Unreal's {@code UAnimGraphNode_ControlRig}.
 */
@NodeAttribute(name = "es.node.control_rig", group = "pose/control_rig", graphTypes = AnimGraph.class)
public class ControlRigEditorNode extends SkeletalControlEditorNode {

    private static final ControlRigNodeSettings DEFAULTS = new ControlRigNodeSettings();

    public static final String OPTION_RIG = "controlRig";
    public static final String SETTINGS_CATEGORY = "es.control_rig_node.category.settings";

    static final List<String> SETTINGS_FIELDS = List.of(
            "resetInputPoseToInitial", "transferInputPose", "transferInputCurves", "setInitialTransformsFromSkeleton");

    /** The options that hold lists as text ({@link ControlRigBindings}); edited through their categories. */
    static final List<String> BINDING_OPTIONS = List.of(
            ControlRigBindings.OPTION_PINS,
            ControlRigBindings.OPTION_CURVE_INPUTS,
            ControlRigBindings.OPTION_CURVE_OUTPUTS,
            ControlRigBindings.OPTION_EVENT_QUEUE);

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
    private final RowListOption<ControlRigBindingRows.CurveRow> curveInputs = new RowListOption<>(
            this,
            ControlRigBindings.OPTION_CURVE_INPUTS,
            text -> curveRow(text, true),
            row -> row.curve + ">" + row.variable);
    private final RowListOption<ControlRigBindingRows.CurveRow> curveOutputs = new RowListOption<>(
            this,
            ControlRigBindings.OPTION_CURVE_OUTPUTS,
            text -> curveRow(text, false),
            row -> row.variable + ">" + row.curve);
    private final RowListOption<ControlRigBindingRows.EventRow> events = new RowListOption<>(
            this, ControlRigBindings.OPTION_EVENT_QUEUE, ControlRigEditorNode::eventRow, row -> row.event);

    @Override
    public String irTypeId() {
        return NodeTypeIds.CONTROL_RIG;
    }

    @Override
    public Component getDisplayName() {
        // by its name and not by the reference, which for a rig in the library is the whole path of its file and for
        // one registered in Java its namespace and folders
        String rig = AssetLookup.displayName(rig());
        rig = rig.substring(rig.lastIndexOf('/') + 1);
        return rig.isEmpty()
                ? Component.translatable("es.node.control_rig")
                : Component.translatable("es.node.control_rig.named", rig);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        PinnableOptions.define(
                context,
                OPTION_RIG,
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.node.option.control_rig"),
                false,
                (get, set) -> IConfigurable.create(group ->
                        group.addConfigurator(InspectorFields.assetRef("", ESAssetKinds.CONTROL_RIG, get, set))));
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
        for (String option : BINDING_OPTIONS) {
            context.addOption(option, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option." + option))
                    .withDefaultValue("")
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "settingsCategory",
                SETTINGS_CATEGORY,
                () -> rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
        rows.category(context, "pinsCategory", ControlRigBindingRows.PINS, () -> ControlRigBindingRows.pins(this));
        rows.category(
                context, "curvesCategory", ControlRigBindingRows.CURVES, () -> ControlRigBindingRows.curves(this));
        rows.category(
                context, "eventsCategory", ControlRigBindingRows.EVENTS, () -> ControlRigBindingRows.events(this));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        PinnableOptions.definePort(
                context,
                this,
                OPTION_RIG,
                EsAssetTypeHandles.of(ESAssetKinds.CONTROL_RIG),
                "",
                Component.translatable("es.node.option.control_rig"));
        // one port for each variable and control ticked in the Details, named for what it drives
        ControlRigDefinition rig = rigDefinition();
        for (ControlRigBindings.PinSpec pin : pins()) {
            String port = ControlRigBindings.pinPort(pin);
            Component name = Component.literal(pin.name());
            // each starts at what the variable or the control has by itself, so that ticking it changes nothing
            Vector3f starts = ControlRigBindingRows.pinDefault(rig, pin);
            if (pin.vector()) {
                context.addInputPort(port, AnimTypeHandles.VECTOR)
                        .withDisplayName(name)
                        .withDefaultValue(starts)
                        .build();
            } else if (ControlRigBindingRows.isBoolean(rig, pin)) {
                context.addInputPort(port, TypeHandles.BOOL)
                        .withDisplayName(name)
                        .withDefaultValue(starts.x != 0f)
                        .build();
            } else {
                context.addInputPort(port, TypeHandles.FLOAT)
                        .withDisplayName(name)
                        .withDefaultValue(starts.x)
                        .build();
            }
        }
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of(OPTION_RIG));
        ids.addAll(rows.optionIds(settingsFields()));
        ids.addAll(BINDING_OPTIONS);
        return ids;
    }

    /** Every {@link ControlRigNodeSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        return SETTINGS_FIELDS;
    }

    /** The rig this node names in its Details, or empty. */
    public String rig() {
        return readStringOption(OPTION_RIG, "");
    }

    /**
     * The rig the Details name, to list what it offers; null with none named, one that is not there, or one chosen
     * by a pin, which is not known until the graph runs.
     */
    @Nullable
    ControlRigDefinition rigDefinition() {
        String ref = rig();
        if (ref.isEmpty() || PinnableOptions.isPinned(this, OPTION_RIG)) {
            return null;
        }
        return ESAssets.client().get(ESAssetKinds.CONTROL_RIG, ref);
    }

    // ---- what crosses besides the pose

    /** The variables and controls of the rig named in the Details that could be pins: what its Pins rows list. */
    public List<ControlRigBindings.PinSpec> offeredPins() {
        return ControlRigBindingRows.offeredPins(rigDefinition());
    }

    /** The variables and controls that are pins, in the order of their ports. */
    public List<ControlRigBindings.PinSpec> pins() {
        return ControlRigBindings.parsePins(readStringOption(ControlRigBindings.OPTION_PINS, ""));
    }

    /** Makes a variable or a control a pin, or takes its pin away. The node's ports follow. */
    public void setPin(ControlRigBindings.PinSpec pin, boolean exposed) {
        List<ControlRigBindings.PinSpec> pins = new ArrayList<>(pins());
        if (exposed == pins.contains(pin)) {
            return;
        }
        if (exposed) {
            pins.add(pin);
        } else {
            pins.remove(pin);
        }
        if (getNodeModel() instanceof NodeModel model) {
            writeOptions(model, Map.of(ControlRigBindings.OPTION_PINS, ControlRigBindings.writePins(pins)));
        }
    }

    List<ControlRigBindingRows.CurveRow> curveInputRows() {
        return curveInputs.get();
    }

    void setCurveInputRows(List<ControlRigBindingRows.CurveRow> rows) {
        curveInputs.set(rows);
    }

    List<ControlRigBindingRows.CurveRow> curveOutputRows() {
        return curveOutputs.get();
    }

    void setCurveOutputRows(List<ControlRigBindingRows.CurveRow> rows) {
        curveOutputs.set(rows);
    }

    List<ControlRigBindingRows.EventRow> eventRows() {
        return events.get();
    }

    void setEventRows(List<ControlRigBindingRows.EventRow> rows) {
        events.set(rows);
    }

    /** One {@code a>b} entry as a row; a half-typed one comes back as it was left. */
    private static ControlRigBindingRows.CurveRow curveRow(String text, boolean curveFirst) {
        ControlRigBindingRows.CurveRow row = new ControlRigBindingRows.CurveRow();
        int at = text.indexOf('>');
        String first = at < 0 ? text : text.substring(0, at);
        String second = at < 0 ? "" : text.substring(at + 1);
        row.curve = curveFirst ? first : second;
        row.variable = curveFirst ? second : first;
        return row;
    }

    private static ControlRigBindingRows.EventRow eventRow(String text) {
        ControlRigBindingRows.EventRow row = new ControlRigBindingRows.EventRow();
        row.event = text;
        return row;
    }
}
