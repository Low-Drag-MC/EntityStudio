package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.AngularRangeLimit;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Apply Limits</b> — Unreal's node of the same name: a <b>list of bones</b> with a range of
 * angles each. No settings besides the list, and no pins of its own.
 *
 * <p>The rows travel as one String option of {@code ;}-separated {@link AngularRangeLimit}s, the
 * way Leg IK's legs do, and are edited by the list in the Limits category. A row is titled by the
 * bone it holds.
 */
@NodeAttribute(name = "es.node.apply_limits", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class ApplyLimitsEditorNode extends SkeletalControlEditorNode {

    public static final String LIMITS_CATEGORY = "es.apply_limits.category.limits";
    /** The rows of a list travel as ONE string option, separated by {@code ;}. */
    public static final String ROW_SEPARATOR = AnimDynamicsEditorNode.ROW_SEPARATOR;

    @Override
    public String irTypeId() {
        return NodeTypeIds.APPLY_LIMITS;
    }

    @Override
    public Component getDisplayName() {
        List<AngularRangeLimit> rows = limits();
        return rows.size() == 1 && !rows.getFirst().bone.name().isEmpty()
                ? Component.translatable("es.node.apply_limits.named", rows.getFirst().bone.name())
                : Component.translatable("es.node.apply_limits");
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        context.addOption("limits", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.limits"))
                .withDefaultValue("")
                .showInInspectorOnly().withoutConfigurator().build();
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "limitsCategory", LIMITS_CATEGORY, () -> new RowListConfigurator<>(
                LIMITS_CATEGORY, this::limits, this::setLimits, AngularRangeLimit::new,
                AngularRangeLimit.class, "es.apply_limits.limit", limit -> limit.bone.name(),
                this::previewSkeleton, "es_apply_limits_limit"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        return List.of("limits");
    }

    // ---- the limits, as a list

    /** ⚠️ The same objects while the option has not changed — see {@code LegIKEditorNode.legs}. */
    private List<AngularRangeLimit> limitsCache = List.of();
    private String limitsCacheFor = null;

    public List<AngularRangeLimit> limits() {
        String packed = readStringOption("limits", "");
        if (!packed.equals(limitsCacheFor)) {
            List<AngularRangeLimit> parsed = new ArrayList<>();
            for (String part : packed.split(ROW_SEPARATOR)) {
                if (!part.isBlank()) {
                    parsed.add(AngularRangeLimit.parse(part.trim()));
                }
            }
            limitsCache = parsed;
            limitsCacheFor = packed;
        }
        return limitsCache;
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setLimits(List<AngularRangeLimit> limits) {
        StringBuilder packed = new StringBuilder();
        for (AngularRangeLimit limit : limits) {
            if (!packed.isEmpty()) {
                packed.append(ROW_SEPARATOR);
            }
            packed.append(AngularRangeLimit.write(limit));
        }
        limitsCache = new ArrayList<>(limits);
        limitsCacheFor = packed.toString();
        if (getNodeModel() instanceof NodeModel model) {
            setOptions(model, java.util.Map.of("limits", limitsCacheFor));
        }
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        for (AngularRangeLimit limit : limits()) {
            refs.add(new BoneRef("limits", "es.apply_limits.bone", limit.bone.name()));
        }
        return refs;
    }
}
