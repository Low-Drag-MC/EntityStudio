package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.SplineControlPoint;
import com.lowdragmc.entitystudio.core.animgraph.control.SplineIkSettings;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>Spline IK</b> — Unreal's node of the same name: the chain's two ends, the curve's settings,
 * and a list of control points, each an <b>offset from the bind pose</b>.
 *
 * <p>No pins: the shape is authored, not aimed. That is the difference between this and every
 * other chain solver in the menu.
 */
@NodeAttribute(name = "es.node.spline_ik", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class SplineIkEditorNode extends SkeletalControlEditorNode {

    private static final SplineIkSettings DEFAULTS = new SplineIkSettings();
    public static final String CURVE_CATEGORY = "es.spline_ik.category.curve";
    public static final String TWIST_CATEGORY = "es.spline_ik.category.twist";
    public static final String POINTS_CATEGORY = "es.spline_ik.category.points";
    static final List<String> CURVE_FIELDS =
            List.of("boneAxis", "autoCalculateSpline", "pointCount", "stretch", "offset");
    /** The twist blend's curve is drawn under its option's Custom ({@link SettingsRows}), not as a row of its own. */
    static final List<String> TWIST_FIELDS = List.of("roll", "twistStart", "twistEnd", "twistBlend", "twistBlendCurve");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
    private final RowListOption<SplineControlPoint> points =
            new RowListOption<>(this, "controlPoints", SplineControlPoint::parse, SplineControlPoint::write);

    @Override
    public String irTypeId() {
        return NodeTypeIds.SPLINE_IK;
    }

    @Override
    public Component getDisplayName() {
        String bone = startBone();
        return bone.isEmpty()
                ? Component.translatable("es.node.spline_ik")
                : Component.translatable("es.node.spline_ik.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "startBone", "es.node.option.start_bone", "es.spline_ik.start_bone.tips");
        alphaRows.boneOption(context, "endBone", "es.node.option.end_bone", "es.spline_ik.end_bone.tips");
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
        context.addOption("controlPoints", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.control_points"))
                .withDefaultValue("")
                .showInInspectorOnly()
                .withoutConfigurator()
                .build();
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(context, "curveCategory", CURVE_CATEGORY, () -> rows.group(CURVE_CATEGORY, false, CURVE_FIELDS));
        rows.category(context, "twistCategory", TWIST_CATEGORY, () -> rows.group(TWIST_CATEGORY, false, TWIST_FIELDS));
        rows.category(
                context,
                "pointsCategory",
                POINTS_CATEGORY,
                () -> new RowListConfigurator<>(
                        POINTS_CATEGORY,
                        this::controlPoints,
                        this::setControlPoints,
                        SplineControlPoint::new,
                        SplineControlPoint.class,
                        "es.spline_ik.point",
                        point -> "",
                        this::previewSkeleton,
                        "es_spline_ik_point"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("startBone", "endBone", "controlPoints"));
        ids.addAll(rows.optionIds(settingsFields()));
        return ids;
    }

    /** Every {@link SplineIkSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(CURVE_FIELDS);
        fields.addAll(TWIST_FIELDS);
        return fields;
    }

    // ---- the control points, as a list

    public List<SplineControlPoint> controlPoints() {
        return points.get();
    }

    public void setControlPoints(List<SplineControlPoint> replacement) {
        points.set(replacement);
    }

    @Override
    public List<BoneRef> boneReferences() {
        return List.of(
                new BoneRef("startBone", "es.node.option.start_bone", startBone()),
                new BoneRef("endBone", "es.node.option.end_bone", boneOption("endBone")));
    }

    public String startBone() {
        return boneOption("startBone");
    }
}
