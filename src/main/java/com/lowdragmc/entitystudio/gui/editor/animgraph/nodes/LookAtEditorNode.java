package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.LookAtSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Look At</b> — Unreal's node of the same name: the bone on the body, the look-at location as
 * a vector pin, and Unreal's two categories — Target (the bone looked at) and Skeletal Control
 * (the axes, the clamp, the interpolation) — in the Inspector.
 */
@NodeAttribute(name = "es.node.look_at", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class LookAtEditorNode extends SkeletalControlEditorNode {

    private static final LookAtSettings DEFAULTS = new LookAtSettings();
    public static final String TARGET_CATEGORY = "es.look_at.category.target";
    public static final String CONTROL_CATEGORY = "es.look_at.category.skeletal_control";
    static final List<String> TARGET_FIELDS = List.of("lookAtTarget");
    static final List<String> CONTROL_FIELDS = List.of("lookAtAxis", "useLookUpAxis", "lookUpAxis", "interpolationType",
            "lookAtClamp", "interpolationTime", "interpolationTriggerThreshold");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.LOOK_AT;
    }

    @Override
    public Component getDisplayName() {
        String bone = bone();
        return bone.isEmpty()
                ? Component.translatable("es.node.look_at")
                : Component.translatable("es.node.look_at.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "bone", "es.node.option.bone_to_modify", "es.look_at.bone_to_modify.tips", false);
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "targetCategory", TARGET_CATEGORY,
                () -> rows.group(TARGET_CATEGORY, false, TARGET_FIELDS));
        SettingsRows.category(context, "controlCategory", CONTROL_CATEGORY,
                () -> rows.group(CONTROL_CATEGORY, false, CONTROL_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        // Unreal's LookAtLocation: a metre forward by default (100 of its centimetres)
        context.addInputPort("lookAtLocation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.look_at_location"))
                .withDefaultValue(new Vector3f(1f, 0f, 0f)).build();
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("bone"));
        ids.addAll(rows.optionIds(settingsFields()));
        return ids;
    }

    /** Every {@link LookAtSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(TARGET_FIELDS);
        fields.addAll(CONTROL_FIELDS);
        return fields;
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        refs.add(new BoneRef("bone", "es.node.option.bone_to_modify", bone()));
        refs.add(new BoneRef("lookAtTarget", "es.look_at.look_at_target", boneOption("lookAtTarget")));
        return refs;
    }

    public String bone() {
        return boneOption("bone");
    }

    private String boneOption(String id) {
        return rawOption(id) instanceof BoneName bone ? bone.name() : "";
    }
}
