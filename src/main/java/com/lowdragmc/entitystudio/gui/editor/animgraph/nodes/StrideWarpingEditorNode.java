package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingSettings;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

/**
 * <b>Stride Warping</b> — Unreal's node of the same name: the feet made to cover the ground the body
 * covers, at the cadence the animator authored.
 *
 * <p>Three pins, as Unreal shows them: the <b>stride direction</b> (the rig's forward by default),
 * the <b>stride scale</b> that Manual mode uses, and the <b>locomotion speed</b> that Graph mode
 * divides by the animation's own. The feet travel as one String option of {@code ;}-separated rows,
 * the way every list on these nodes does, titled by their IK foot bone.
 */
@NodeAttribute(name = "es.node.stride_warping", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class StrideWarpingEditorNode extends SkeletalControlEditorNode {

    private static final StrideWarpingSettings DEFAULTS = new StrideWarpingSettings();
    public static final String SETTINGS_CATEGORY = "es.stride_warping.category.settings";
    public static final String FEET_CATEGORY = "es.stride_warping.category.feet";
    public static final String ADVANCED_CATEGORY = "es.stride_warping.category.advanced";
    public static final String PELVIS_CATEGORY = "es.stride_warping.category.pelvis";
    static final List<String> SETTINGS_FIELDS = List.of(
            "mode", "pelvisBone", "ikFootRootBone", "minRootMotionSpeedThreshold", "disableIfMissingRootMotion");
    static final List<String> ADVANCED_FIELDS = List.of(
            "orientStrideDirectionUsingFloorNormal", "compensateIkUsingFkThighRotation", "clampIkUsingFkLimits");
    static final List<String> TABLE_FIELDS =
            List.of("floorNormalDirection", "gravityDirection", "strideScaleModifier", "pelvisSolver");
    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
    private final RowListOption<StrideWarpingFootDefinition> footRows =
            new RowListOption<>(this, "feet", StrideWarpingFootDefinition::parse, StrideWarpingFootDefinition::write);

    @Override
    public String irTypeId() {
        return NodeTypeIds.STRIDE_WARPING;
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        // the rig's own forward, which is -Z for every model this project imports
        context.addInputPort("strideDirection", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.stride_direction"))
                .withDefaultValue(new Vector3f(0f, 0f, -1f))
                .build();
        context.addInputPort("strideScale", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.stride_scale"))
                .withDefaultValue(1f)
                .build();
        context.addInputPort("locomotionSpeed", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.locomotion_speed"))
                .withDefaultValue(0f)
                .build();
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        for (String field : SETTINGS_FIELDS) {
            rows.defineOptions(context, field);
        }
        for (String field : ADVANCED_FIELDS) {
            rows.defineOptions(context, field);
        }
        for (String field : TABLE_FIELDS) {
            rows.defineOptions(context, field);
        }
        context.addOption("feet", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.feet"))
                .withDefaultValue("")
                .showInInspectorOnly()
                .withoutConfigurator()
                .build();
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "settingsCategory",
                SETTINGS_CATEGORY,
                () -> rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
        rows.category(
                context,
                "feetCategory",
                FEET_CATEGORY,
                () -> new RowListConfigurator<>(
                        FEET_CATEGORY,
                        this::feet,
                        this::setFeet,
                        StrideWarpingFootDefinition::new,
                        StrideWarpingFootDefinition.class,
                        "es.stride_warping.foot",
                        foot -> foot.ikFootBone.name(),
                        this::previewSkeleton,
                        "es_stride_warping_foot"));
        rows.category(
                context,
                "advancedCategory",
                ADVANCED_CATEGORY,
                () -> rows.group(ADVANCED_CATEGORY, true, ADVANCED_FIELDS));
        rows.category(
                context,
                "floorCategory",
                "es.stride_warping.floor_normal",
                () -> rows.nestedGroup("es.stride_warping.floor_normal", true, "floorNormalDirection"));
        rows.category(
                context,
                "gravityCategory",
                "es.stride_warping.gravity",
                () -> rows.nestedGroup("es.stride_warping.gravity", true, "gravityDirection"));
        rows.category(
                context,
                "scaleModifierCategory",
                "es.stride_warping.stride_scale_modifier",
                () -> rows.nestedGroup("es.stride_warping.stride_scale_modifier", true, "strideScaleModifier"));
        rows.category(
                context,
                "pelvisCategory",
                PELVIS_CATEGORY,
                () -> rows.nestedGroup(PELVIS_CATEGORY, true, "pelvisSolver"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(SETTINGS_FIELDS));
        ids.addAll(rows.optionIds(ADVANCED_FIELDS));
        ids.addAll(rows.optionIds(TABLE_FIELDS));
        ids.add("feet");
        return ids;
    }

    /** Every {@link StrideWarpingSettings} field this node gives a home to — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(SETTINGS_FIELDS);
        fields.addAll(ADVANCED_FIELDS);
        fields.addAll(TABLE_FIELDS);
        return fields;
    }

    // ---- the feet, as a list

    public List<StrideWarpingFootDefinition> feet() {
        return footRows.get();
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setFeet(List<StrideWarpingFootDefinition> feet) {
        footRows.set(feet);
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        // ⚠️ boneOption, not readStringOption: the two are bone-valued settings, and a string read of one answered
        // "" every time, so the rig check never saw either of them
        refs.add(new BoneRef("pelvisBone", "es.stride_warping.pelvis_bone", boneOption("pelvisBone")));
        refs.add(new BoneRef("ikFootRootBone", "es.stride_warping.ik_foot_root_bone", boneOption("ikFootRootBone")));
        for (StrideWarpingFootDefinition foot : feet()) {
            refs.add(new BoneRef("feet", "es.stride_warping.ik_foot_bone", foot.ikFootBone.name()));
            refs.add(new BoneRef("feet", "es.stride_warping.fk_foot_bone", foot.fkFootBone.name()));
            refs.add(new BoneRef("feet", "es.stride_warping.thigh_bone", foot.thighBone.name()));
        }
        return refs;
    }
}
