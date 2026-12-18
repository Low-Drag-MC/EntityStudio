package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.DeadBlendingSettings;
import com.lowdragmc.entitystudio.core.animgraph.InertializationSettings;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.CurveNameRow;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/**
 * Inertialization and Dead Blending — the two nodes that answer a blend request from upstream (a layer switching
 * implementation, design doc 92) — with Unreal's Details for each ({@code FAnimNode_Inertialization},
 * {@code FAnimNode_DeadBlending}): the default blend profile picked off the skeleton, the filtered bones as bone rows
 * and the filtered curves as name rows, and the settings tables' fields.
 */
public final class InertialBlendEditorNodes {

    private InertialBlendEditorNodes() {}

    public static final String DEFAULT_PROFILE = "defaultBlendProfile";
    public static final String FILTERED_BONES = "filteredBones";
    public static final String FILTERED_CURVES = "filteredCurves";
    public static final String EXTRAPOLATION_FILTERED_CURVES = "extrapolationFilteredCurves";

    /** What both nodes share: the pose through them, the profile, and the filter lists. */
    abstract static class Base extends AnimEditorNode {
        final RowListOption<WarpBoneRow> boneRows =
                new RowListOption<>(this, FILTERED_BONES, WarpBoneRow::parse, WarpBoneRow::write);
        final RowListOption<CurveNameRow> curveRows =
                new RowListOption<>(this, FILTERED_CURVES, CurveNameRow::parse, CurveNameRow::write);

        /** The list options this node stores, beyond its settings table. */
        List<String> listOptions() {
            return List.of(FILTERED_BONES, FILTERED_CURVES);
        }

        void defineStorage(IOptionDefinitionContext context) {
            context.addOption(DEFAULT_PROFILE, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.inertial_blend.default_blend_profile"))
                    .withDefaultValue("")
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
            for (String id : listOptions()) {
                context.addOption(id, TypeHandles.STRING)
                        .withDisplayName(Component.translatable("es.inertial_blend." + snake(id)))
                        .withDefaultValue("")
                        .showInInspectorOnly()
                        .withoutConfigurator()
                        .build();
            }
        }

        Configurator profileSelector() {
            var profile = BlendProfileOptions.selector(
                    "es.inertial_blend.default_blend_profile",
                    this,
                    () -> readStringOption(DEFAULT_PROFILE, ""),
                    name -> {
                        if (getNodeModel() instanceof NodeModel model) {
                            setOptions(model, Map.of(DEFAULT_PROFILE, name));
                        }
                    },
                    BlendProfileMode.TIME_FACTOR);
            profile.setTips("es.inertial_blend.default_blend_profile.tips");
            return profile;
        }

        Configurator boneList() {
            var list = new RowListConfigurator<>(
                    "es.inertial_blend.filtered_bones",
                    boneRows::get,
                    boneRows::set,
                    WarpBoneRow::new,
                    WarpBoneRow.class,
                    "es.inertial_blend.filtered_bone",
                    row -> row.bone.name(),
                    this::previewSkeleton,
                    "es_inertial_blend_bones");
            list.setTips("es.inertial_blend.filtered_bones.tips");
            return list;
        }

        Configurator curveList(RowListOption<CurveNameRow> rows, String id) {
            String key = "es.inertial_blend." + snake(id);
            var list = new RowListConfigurator<>(
                    key,
                    rows::get,
                    rows::set,
                    CurveNameRow::new,
                    CurveNameRow.class,
                    "es.inertial_blend.filtered_curve",
                    row -> row.curve,
                    this::previewSkeleton,
                    "es_inertial_blend_" + snake(id));
            list.setTips(key + ".tips");
            return list;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.source"))
                    .build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
        }

        @Override
        public List<BoneRef> boneReferences() {
            List<BoneRef> refs = new ArrayList<>();
            for (WarpBoneRow row : boneRows.get()) {
                refs.add(new BoneRef(FILTERED_BONES, "es.inertial_blend.filtered_bone", row.bone.name()));
            }
            return refs;
        }

        static String snake(String camel) {
            StringBuilder out = new StringBuilder();
            for (char c : camel.toCharArray()) {
                if (Character.isUpperCase(c)) {
                    out.append('_').append(Character.toLowerCase(c));
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }
    }

    @NodeAttribute(name = "es.node.inertialization", group = "pose", graphTypes = AnimGraph.class)
    public static class Inertialization extends Base {
        static final InertializationSettings DEFAULTS = new InertializationSettings();
        public static final String PROFILE_CATEGORY = "es.inertialization.category.blend_profile";
        public static final String FILTER_CATEGORY = "es.inertialization.category.filter";
        public static final String BLENDING_CATEGORY = "es.inertialization.category.blending";
        static final List<String> BLENDING_FIELDS = List.of("resetOnBecomingRelevant");

        private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

        @Override
        public String irTypeId() {
            return NodeTypeIds.INERTIALIZATION;
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            defineStorage(context);
            for (String field : BLENDING_FIELDS) {
                rows.defineOptions(context, field);
            }
            rows.category(context, "profileCategory", PROFILE_CATEGORY, () -> {
                ConfiguratorGroup group = new ConfiguratorGroup(PROFILE_CATEGORY, false);
                group.addConfigurator(profileSelector());
                return group;
            });
            rows.category(context, "filterCategory", FILTER_CATEGORY, () -> {
                ConfiguratorGroup group = new ConfiguratorGroup(FILTER_CATEGORY, false);
                group.addConfigurator(curveList(curveRows, FILTERED_CURVES));
                group.addConfigurator(boneList());
                return group;
            });
            rows.category(
                    context,
                    "blendingCategory",
                    BLENDING_CATEGORY,
                    () -> rows.group(BLENDING_CATEGORY, false, BLENDING_FIELDS));
        }

        @Override
        public List<String> exportedOptions() {
            List<String> ids = new ArrayList<>(rows.optionIds(BLENDING_FIELDS));
            ids.add(DEFAULT_PROFILE);
            ids.addAll(listOptions());
            return ids;
        }

        /** Every {@link InertializationSettings} field — for the guard test. */
        public static List<String> settingsFields() {
            return BLENDING_FIELDS;
        }
    }

    @NodeAttribute(name = "es.node.dead_blending", group = "pose", graphTypes = AnimGraph.class)
    public static class DeadBlending extends Base {
        static final DeadBlendingSettings DEFAULTS = new DeadBlendingSettings();
        public static final String BLENDING_CATEGORY = "es.dead_blending.category.blending";
        public static final String FILTER_CATEGORY = "es.dead_blending.category.filter";
        public static final String EXTRAPOLATION_CATEGORY = "es.dead_blending.category.extrapolation";
        /** Unreal's Blending category, in its order; the default blend profile is drawn after the duration. */
        static final List<String> BLENDING_FIELDS = List.of(
                "alwaysUseDefaultBlendSettings",
                "defaultBlendDuration",
                "defaultBlendMode",
                "defaultCustomBlendCurve",
                "blendTimeMultiplier",
                "linearlyInterpolateScales",
                "resetOnBecomingRelevant");

        static final List<String> EXTRAPOLATION_FIELDS = List.of(
                "extrapolationHalfLife",
                "extrapolationHalfLifeMin",
                "extrapolationHalfLifeMax",
                "maximumTranslationVelocity",
                "maximumRotationVelocity",
                "maximumScaleVelocity",
                "maximumCurveVelocity");

        private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
        final RowListOption<CurveNameRow> extrapolationCurveRows =
                new RowListOption<>(this, EXTRAPOLATION_FILTERED_CURVES, CurveNameRow::parse, CurveNameRow::write);

        @Override
        public String irTypeId() {
            return NodeTypeIds.DEAD_BLENDING;
        }

        @Override
        List<String> listOptions() {
            return List.of(FILTERED_BONES, FILTERED_CURVES, EXTRAPOLATION_FILTERED_CURVES);
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            defineStorage(context);
            for (String field : settingsFields()) {
                rows.defineOptions(context, field);
            }
            rows.category(context, "blendingCategory", BLENDING_CATEGORY, this::blendingCategory);
            rows.category(context, "filterCategory", FILTER_CATEGORY, () -> {
                ConfiguratorGroup group = new ConfiguratorGroup(FILTER_CATEGORY, false);
                group.addConfigurator(curveList(curveRows, FILTERED_CURVES));
                group.addConfigurator(curveList(extrapolationCurveRows, EXTRAPOLATION_FILTERED_CURVES));
                group.addConfigurator(boneList());
                return group;
            });
            rows.category(
                    context,
                    "extrapolationCategory",
                    EXTRAPOLATION_CATEGORY,
                    () -> rows.group(EXTRAPOLATION_CATEGORY, true, EXTRAPOLATION_FIELDS));
        }

        private Configurator blendingCategory() {
            ConfiguratorGroup group = new ConfiguratorGroup(BLENDING_CATEGORY, false);
            group.addConfigurator(rows.row("alwaysUseDefaultBlendSettings"));
            group.addConfigurator(rows.row("defaultBlendDuration"));
            group.addConfigurator(profileSelector());
            // the curve is drawn under its blend mode, not as a row of its own
            for (String field : List.of(
                    "defaultBlendMode",
                    "blendTimeMultiplier",
                    "linearlyInterpolateScales",
                    "resetOnBecomingRelevant")) {
                group.addConfigurator(rows.row(field));
            }
            return group;
        }

        @Override
        public List<String> exportedOptions() {
            List<String> ids = new ArrayList<>(rows.optionIds(settingsFields()));
            ids.add(DEFAULT_PROFILE);
            ids.addAll(listOptions());
            return ids;
        }

        /** Every {@link DeadBlendingSettings} field, in category order — for the guard test. */
        public static List<String> settingsFields() {
            List<String> fields = new ArrayList<>(BLENDING_FIELDS);
            fields.addAll(EXTRAPOLATION_FIELDS);
            return fields;
        }
    }
}
