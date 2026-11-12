package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.AngularRangeLimit;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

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

    private final RowListOption<AngularRangeLimit> limitRows =
            new RowListOption<>(this, "limits", AngularRangeLimit::parse, AngularRangeLimit::write);

    @Override
    public String irTypeId() {
        return NodeTypeIds.APPLY_LIMITS;
    }

    @Override
    public Component getDisplayName() {
        List<AngularRangeLimit> rows = limits();
        return rows.size() == 1 && !rows.getFirst().bone.name().isEmpty()
                ? Component.translatable(
                        "es.node.apply_limits.named", rows.getFirst().bone.name())
                : Component.translatable("es.node.apply_limits");
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        context.addOption("limits", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.limits"))
                .withDefaultValue("")
                .showInInspectorOnly()
                .withoutConfigurator()
                .build();
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        alphaRows.category(
                context,
                "limitsCategory",
                LIMITS_CATEGORY,
                () -> new RowListConfigurator<>(
                        LIMITS_CATEGORY,
                        this::limits,
                        this::setLimits,
                        AngularRangeLimit::new,
                        AngularRangeLimit.class,
                        "es.apply_limits.limit",
                        limit -> limit.bone.name(),
                        this::previewSkeleton,
                        "es_apply_limits_limit"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        return List.of("limits");
    }

    // ---- the limits, as a list

    public List<AngularRangeLimit> limits() {
        return limitRows.get();
    }

    /** Written by the list editor: the rows it now holds, packed back into the option. */
    public void setLimits(List<AngularRangeLimit> limits) {
        limitRows.set(limits);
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
