package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKSettings;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>Leg IK</b> — Unreal's node of the same name: its Settings, and a <b>list of legs</b>, each a
 * row of {@link LegIKDefinition}'s fields. No pins of its own: every leg's goal is a bone in the
 * pose, which is the whole point of the node (doc 36 §3.1).
 *
 * <p>The legs travel as one String option of {@code ;}-separated rows, the way the Anim Dynamics
 * lists do, and are edited by the list in the Legs category. A row is titled by its FK foot bone.
 */
@NodeAttribute(name = "es.node.leg_ik", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class LegIKEditorNode extends SkeletalControlEditorNode {

    private static final LegIKSettings DEFAULTS = new LegIKSettings();
    public static final String SETTINGS_CATEGORY = "es.leg_ik.category.settings";
    public static final String LEGS_CATEGORY = "es.leg_ik.category.legs";
    static final List<String> SETTINGS_FIELDS =
            List.of("reachPrecision", "maxIterations", "softPercentLength", "softAlpha");
    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
    private final RowListOption<LegIKDefinition> legRows =
            new RowListOption<>(this, "legs", LegIKDefinition::parse, LegIKDefinition::write);

    @Override
    public String irTypeId() {
        return NodeTypeIds.LEG_IK;
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        for (String field : SETTINGS_FIELDS) {
            rows.defineOptions(context, field);
        }
        context.addOption("legs", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.legs"))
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
                "legsCategory",
                LEGS_CATEGORY,
                () -> new RowListConfigurator<>(
                        LEGS_CATEGORY,
                        this::legs,
                        this::setLegs,
                        LegIKDefinition::new,
                        LegIKDefinition.class,
                        "es.leg_ik.leg",
                        leg -> leg.fkFootBone.name(),
                        this::previewSkeleton,
                        "es_leg_ik_leg"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(SETTINGS_FIELDS));
        ids.add("legs");
        return ids;
    }

    /** Every {@link com.lowdragmc.entitystudio.core.animgraph.control.LegIKSettings} field — for the guard test. */
    public static List<String> settingsFields() {
        return SETTINGS_FIELDS;
    }

    // ---- the legs, as a list

    public List<LegIKDefinition> legs() {
        return legRows.get();
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setLegs(List<LegIKDefinition> legs) {
        legRows.set(legs);
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        for (LegIKDefinition leg : legs()) {
            refs.add(new BoneRef("legs", "es.leg_ik.ik_foot_bone", leg.ikFootBone.name()));
            refs.add(new BoneRef("legs", "es.leg_ik.fk_foot_bone", leg.fkFootBone.name()));
            refs.add(new BoneRef("legs", "es.leg_ik.lower_bone", leg.lowerBone.name()));
        }
        return refs;
    }
}
