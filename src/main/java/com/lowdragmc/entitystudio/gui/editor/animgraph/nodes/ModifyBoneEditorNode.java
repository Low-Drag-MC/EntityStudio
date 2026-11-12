package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.ModifyBoneSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

/**
 * <b>Modify Bone</b> — Unreal's node of the same name: three vector pins and, for each, a mode and
 * a space in the Inspector, under Unreal's three categories. The bone is a Details row and the
 * title names it.
 *
 * <p>Every mode starts at {@code Ignore}, as Unreal's does: a freshly placed node changes nothing
 * until a channel is switched on, so wiring one in cannot move a bone by accident.
 */
@NodeAttribute(name = "es.node.modify_bone", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class ModifyBoneEditorNode extends SkeletalControlEditorNode {

    private static final ModifyBoneSettings DEFAULTS = new ModifyBoneSettings();
    public static final String TRANSLATION_CATEGORY = "es.modify_bone.category.translation";
    public static final String ROTATION_CATEGORY = "es.modify_bone.category.rotation";
    public static final String SCALE_CATEGORY = "es.modify_bone.category.scale";
    static final List<String> TRANSLATION_FIELDS = List.of("translationMode", "translationSpace");
    static final List<String> ROTATION_FIELDS = List.of("rotationMode", "rotationSpace");
    static final List<String> SCALE_FIELDS = List.of("scaleMode", "scaleSpace");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.MODIFY_BONE;
    }

    @Override
    public Component getDisplayName() {
        String bone = bone();
        return bone.isEmpty()
                ? Component.translatable("es.node.modify_bone")
                : Component.translatable("es.node.modify_bone.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "bone", "es.node.option.bone_to_modify", "es.modify_bone.bone_to_modify.tips");
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "translationCategory",
                TRANSLATION_CATEGORY,
                () -> rows.group(TRANSLATION_CATEGORY, false, TRANSLATION_FIELDS));
        rows.category(
                context,
                "rotationCategory",
                ROTATION_CATEGORY,
                () -> rows.group(ROTATION_CATEGORY, false, ROTATION_FIELDS));
        rows.category(context, "scaleCategory", SCALE_CATEGORY, () -> rows.group(SCALE_CATEGORY, false, SCALE_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        // Unreal shows all three by default (PinShownByDefault); rotation is Euler degrees XYZ
        context.addInputPort("translation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.translation"))
                .withDefaultValue(new Vector3f())
                .build();
        context.addInputPort("rotation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.rotation"))
                .withDefaultValue(new Vector3f())
                .build();
        context.addInputPort("scale", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.scale"))
                .withDefaultValue(new Vector3f(1f))
                .build();
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("bone"));
        ids.addAll(rows.optionIds(settingsFields()));
        return ids;
    }

    /** Every {@link ModifyBoneSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(TRANSLATION_FIELDS);
        fields.addAll(ROTATION_FIELDS);
        fields.addAll(SCALE_FIELDS);
        return fields;
    }

    @Override
    public List<BoneRef> boneReferences() {
        return List.of(new BoneRef("bone", "es.node.option.bone_to_modify", bone()));
    }

    public String bone() {
        return rawOption("bone") instanceof BoneName bone ? bone.name() : "";
    }
}
