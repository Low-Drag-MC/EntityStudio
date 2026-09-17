package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Foot Placement</b> — Unreal's node of the same name: the pelvis and IK root bones, the speed
 * mode, a <b>list of legs</b>, and its four settings structs, each a category of the Inspector as
 * Unreal's details panel shows them. No pins of its own: what it reads is the pose, the ground and
 * the character, and what it writes is the IK foot bones (doc 36 §3.1).
 *
 * <p>The legs travel as one String option of {@code ;}-separated rows, the way Leg IK's do, and a
 * row is titled by its FK foot bone.
 */
@NodeAttribute(name = "es.node.foot_placement", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class FootPlacementEditorNode extends SkeletalControlEditorNode {

    private static final FootPlacementSettings DEFAULTS = new FootPlacementSettings();
    public static final String SETTINGS_CATEGORY = "es.foot_placement.category.settings";
    public static final String LEGS_CATEGORY = "es.foot_placement.category.legs";
    public static final String PLANT_CATEGORY = "es.foot_placement.category.plant";
    public static final String INTERPOLATION_CATEGORY = "es.foot_placement.category.interpolation";
    public static final String TRACE_CATEGORY = "es.foot_placement.category.trace";
    public static final String PELVIS_CATEGORY = "es.foot_placement.category.pelvis";
    static final List<String> SETTINGS_FIELDS = List.of("pelvisBone", "ikFootRootBone", "plantSpeedMode");
    static final List<String> TABLE_FIELDS = List.of("plantSettings", "interpolationSettings", "traceSettings", "pelvisSettings");
    public static final String ROW_SEPARATOR = AnimDynamicsEditorNode.ROW_SEPARATOR;

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.FOOT_PLACEMENT;
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        for (String field : SETTINGS_FIELDS) {
            rows.defineOptions(context, field);
        }
        for (String field : TABLE_FIELDS) {
            rows.defineOptions(context, field);
        }
        context.addOption("legs", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.legs"))
                .withDefaultValue("")
                .showInInspectorOnly().withoutConfigurator().build();
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "settingsCategory", SETTINGS_CATEGORY,
                () -> rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
        SettingsRows.category(context, "legsCategory", LEGS_CATEGORY, () -> new RowListConfigurator<>(
                LEGS_CATEGORY, this::legs, this::setLegs, FootPlacementLegDefinition::new, FootPlacementLegDefinition.class,
                "es.foot_placement.leg", leg -> leg.fkFootBone.name(), this::previewSkeleton, "es_foot_placement_leg"));
        SettingsRows.category(context, "plantCategory", PLANT_CATEGORY,
                () -> rows.nestedGroup(PLANT_CATEGORY, true, "plantSettings"));
        SettingsRows.category(context, "interpolationCategory", INTERPOLATION_CATEGORY,
                () -> rows.nestedGroup(INTERPOLATION_CATEGORY, true, "interpolationSettings"));
        SettingsRows.category(context, "traceCategory", TRACE_CATEGORY,
                () -> rows.nestedGroup(TRACE_CATEGORY, true, "traceSettings"));
        SettingsRows.category(context, "pelvisCategory", PELVIS_CATEGORY,
                () -> rows.nestedGroup(PELVIS_CATEGORY, true, "pelvisSettings"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(SETTINGS_FIELDS));
        ids.addAll(rows.optionIds(TABLE_FIELDS));
        ids.add("legs");
        return ids;
    }

    /** Every {@link FootPlacementSettings} field this node gives a home to — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(SETTINGS_FIELDS);
        fields.addAll(TABLE_FIELDS);
        return fields;
    }

    // ---- the legs, as a list (the same caching as Leg IK's, for the same reason)

    private List<FootPlacementLegDefinition> legsCache = List.of();
    private String legsCacheFor = null;

    public List<FootPlacementLegDefinition> legs() {
        String packed = readStringOption("legs", "");
        if (!packed.equals(legsCacheFor)) {
            List<FootPlacementLegDefinition> parsed = new ArrayList<>();
            for (String part : packed.split(ROW_SEPARATOR)) {
                if (!part.isBlank()) {
                    parsed.add(FootPlacementLegDefinition.parse(part.trim()));
                }
            }
            legsCache = parsed;
            legsCacheFor = packed;
        }
        return legsCache;
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setLegs(List<FootPlacementLegDefinition> legs) {
        StringBuilder packed = new StringBuilder();
        for (FootPlacementLegDefinition leg : legs) {
            if (!packed.isEmpty()) {
                packed.append(ROW_SEPARATOR);
            }
            packed.append(FootPlacementLegDefinition.write(leg));
        }
        legsCache = new ArrayList<>(legs);
        legsCacheFor = packed.toString();
        if (getNodeModel() instanceof NodeModel model) {
            setOptions(model, java.util.Map.of("legs", legsCacheFor));
        }
    }

    private String bone(String optionId) {
        return rawOption(optionId) instanceof BoneName bone ? bone.name() : "";
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        refs.add(new BoneRef("pelvisBone", "es.foot_placement.pelvis_bone", bone("pelvisBone")));
        refs.add(new BoneRef("ikFootRootBone", "es.foot_placement.ik_foot_root_bone", bone("ikFootRootBone")));
        for (FootPlacementLegDefinition leg : legs()) {
            refs.add(new BoneRef("legs", "es.foot_placement.fk_foot_bone", leg.fkFootBone.name()));
            refs.add(new BoneRef("legs", "es.foot_placement.ik_foot_bone", leg.ikFootBone.name()));
            refs.add(new BoneRef("legs", "es.foot_placement.ball_bone", leg.ballBone.name()));
            refs.add(new BoneRef("legs", "es.foot_placement.lower_bone", leg.lowerBone.name()));
        }
        return refs;
    }
}
