package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigNodeSettings;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.runtime.controlrig.BuiltInControlRigs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Control Rig: runs a rig on the pose flowing through (doc 70 §6.9). The rig is chosen in the Details panel, or
 * promoted to a pin and driven by a Control Rig variable, and the title names it; the rest is how the pose crosses
 * into the rig, then the alpha and LOD rows every node that moves bones has.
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

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.CONTROL_RIG;
    }

    @Override
    public Component getDisplayName() {
        String rig = rig();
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
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "settingsCategory",
                SETTINGS_CATEGORY,
                () -> rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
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
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of(OPTION_RIG));
        ids.addAll(rows.optionIds(settingsFields()));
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
}
