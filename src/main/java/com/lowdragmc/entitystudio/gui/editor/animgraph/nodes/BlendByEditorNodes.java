package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.BlendListSettings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendPosesByIntNode;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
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
 * Blend Poses by Bool / by Int — Unreal's blend lists ({@code UAnimGraphNode_BlendListBase}), with what Unreal's
 * Details shows for them:
 * <ul>
 *   <li>a blend time per pose (True / False Blend Time, or Blend Time 0…N), shown as pins as Unreal shows them
 *       ({@code PinShownByDefault}), each one a setting again when unpinned;</li>
 *   <li>Blend Type: the shape of the fade, a drawn Custom Blend Curve under {@code Custom}, and a Blend Profile from
 *       the skeleton to make it per bone;</li>
 *   <li>Option: the Child Update Mode, what the poses not shown do.</li>
 * </ul>
 * The values are {@link BlendListSettings}' fields, so panel, option and runtime read one table.
 */
public final class BlendByEditorNodes {

    private BlendByEditorNodes() {}

    static final BlendListSettings DEFAULTS = new BlendListSettings();
    /** Unreal's {@code AddPose}: {@code BlendTime.Add(0.1f)}. */
    static final float DEFAULT_BLEND_TIME = 0.1f;
    /** The Blend Type category's fields, in Unreal's order; the blend profile is drawn after them. */
    static final List<String> BLEND_TYPE_FIELDS = List.of("blendType", "customBlendCurve");

    static final List<String> OPTION_FIELDS = List.of("childUpdateMode");
    public static final String BLEND_PROFILE = "blendProfile";
    public static final String BLEND_TYPE_CATEGORY = "es.blend_list.category.blend_type";
    public static final String OPTION_CATEGORY = "es.blend_list.category.option";

    /** What both nodes share: the blend times they are handed, then the two categories. */
    abstract static class BlendList extends AnimEditorNode {
        private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

        /** The option ids of the blend times, one per pose, in pose order. */
        abstract List<String> blendTimeIds();

        abstract Component blendTimeLabel(int pose);

        void defineBlendList(IOptionDefinitionContext context) {
            List<String> ids = blendTimeIds();
            for (int i = 0; i < ids.size(); i++) {
                PinnableOptions.defineFloat(context, ids.get(i), DEFAULT_BLEND_TIME, blendTimeLabel(i), true);
            }
            for (String field : BLEND_TYPE_FIELDS) {
                rows.defineOptions(context, field);
            }
            for (String field : OPTION_FIELDS) {
                rows.defineOptions(context, field);
            }
            // a table on the skeleton, by name; blank is the whole-skeleton fade
            context.addOption(BLEND_PROFILE, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.blend_list.blend_profile"))
                    .withDefaultValue("")
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
            rows.category(context, "blendTypeCategory", BLEND_TYPE_CATEGORY, this::blendTypeCategory);
            rows.category(
                    context,
                    "optionCategory",
                    OPTION_CATEGORY,
                    () -> rows.group(OPTION_CATEGORY, false, OPTION_FIELDS));
        }

        private Configurator blendTypeCategory() {
            ConfiguratorGroup group = rows.group(BLEND_TYPE_CATEGORY, false, BLEND_TYPE_FIELDS);
            group.addConfigurator(profileSelector(BLEND_PROFILE, "es.blend_list.blend_profile"));
            addProfileRows(group);
            return group;
        }

        /** Rows a list of its own draws after the blend profile — by Bool's profile for false. */
        void addProfileRows(ConfiguratorGroup group) {}

        /** A blend profile picked off the skeleton by name; the tooltip key is the label's plus {@code .tips}. */
        Configurator profileSelector(String optionId, String label) {
            var profile = BlendProfileOptions.selector(
                    label,
                    this,
                    () -> readStringOption(optionId, ""),
                    name -> write(optionId, name),
                    BlendProfileMode.TIME_FACTOR);
            profile.setTips(label + ".tips");
            return profile;
        }

        /** Without re-defining the node: nothing these rows hold changes a port. */
        void write(String optionId, Object value) {
            if (getNodeModel() instanceof NodeModel model) {
                setOptions(model, Map.of(optionId, value));
            }
        }

        void defineBlendTimePorts(IPortDefinitionContext context) {
            List<String> ids = blendTimeIds();
            for (int i = 0; i < ids.size(); i++) {
                PinnableOptions.defineFloatPort(context, this, ids.get(i), DEFAULT_BLEND_TIME, blendTimeLabel(i));
            }
        }

        @Override
        public List<String> exportedOptions() {
            List<String> ids = new ArrayList<>(blendTimeIds());
            ids.addAll(rows.optionIds(BLEND_TYPE_FIELDS));
            ids.addAll(rows.optionIds(OPTION_FIELDS));
            ids.add(BLEND_PROFILE);
            return ids;
        }
    }

    @NodeAttribute(name = "es.node.blend_bool", group = "pose", graphTypes = AnimGraph.class)
    public static class ByBool extends BlendList {
        /** True first, as Unreal orders both its poses and its blend times. */
        public static final List<String> BLEND_TIMES = List.of("trueBlendTime", "falseBlendTime");
        /** Unreal's {@code bUseSeperateBlendProfileForFalse} (spelled right). */
        public static final String SEPARATE_FALSE_PROFILE = "useSeparateBlendProfileForFalse";
        /** Unreal's {@code BlendProfileForFalse}: read only when the flag above is ticked. */
        public static final String FALSE_PROFILE = "blendProfileForFalse";

        @Override
        public String irTypeId() {
            return "anim.blend_bool";
        }

        @Override
        List<String> blendTimeIds() {
            return BLEND_TIMES;
        }

        @Override
        Component blendTimeLabel(int pose) {
            return Component.translatable(
                    pose == 0 ? "es.node.option.true_blend_time" : "es.node.option.false_blend_time");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption(SEPARATE_FALSE_PROFILE, TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.blend_list.separate_false_profile"))
                    .withDefaultValue(false)
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
            context.addOption(FALSE_PROFILE, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.blend_list.false_blend_profile"))
                    .withDefaultValue("")
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
            defineBlendList(context);
        }

        /**
         * After the blend profile, as Unreal's {@code DisplayAfter} puts them: the switch, then the profile it turns on.
         * Both always shown (this panel has no {@code EditCondition} greying), and the compiler reads the second only
         * when the first is ticked.
         */
        @Override
        void addProfileRows(ConfiguratorGroup group) {
            group.addConfigurator(new BooleanConfigurator(
                            "es.blend_list.separate_false_profile",
                            () -> readBoolOption(SEPARATE_FALSE_PROFILE, false),
                            on -> write(SEPARATE_FALSE_PROFILE, on),
                            false,
                            true)
                    .setTips("es.blend_list.separate_false_profile.tips"));
            group.addConfigurator(profileSelector(FALSE_PROFILE, "es.blend_list.false_blend_profile"));
        }

        @Override
        public List<String> exportedOptions() {
            List<String> ids = new ArrayList<>(super.exportedOptions());
            ids.add(SEPARATE_FALSE_PROFILE);
            ids.add(FALSE_PROFILE);
            return ids;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            defineBlendTimePorts(context);
            context.addInputPort("true", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.true"))
                    .build();
            context.addInputPort("false", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.false"))
                    .build();
            context.addInputPort("active", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.active"))
                    .withDefaultValue(false)
                    .build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
        }
    }

    @NodeAttribute(name = "es.node.blend_int", group = "pose", graphTypes = AnimGraph.class)
    public static class ByInt extends BlendList {
        /** The compiler's bound: a pin past it would compile to nothing. */
        public static final int MAX_POSES = BlendPosesByIntNode.MAX_POSES;

        @Override
        public String irTypeId() {
            return "anim.blend_int";
        }

        public int poseCount() {
            return Math.max(1, Math.min(MAX_POSES, readIntOption("count", 2)));
        }

        /** Pose {@code i}'s blend time option. */
        public static String blendTimeId(int pose) {
            return "blendTime" + pose;
        }

        @Override
        List<String> blendTimeIds() {
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < poseCount(); i++) {
                ids.add(blendTimeId(i));
            }
            return ids;
        }

        @Override
        Component blendTimeLabel(int pose) {
            return Component.translatable("es.node.option.blend_time_n", pose);
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("count", TypeHandles.INT)
                    .withDefaultValue(2)
                    .withDisplayName(Component.translatable("es.node.option.count"))
                    .withConfigurable(FittedRows.STANDARD)
                    .showInInspectorOnly()
                    .build();
            defineBlendList(context);
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            defineBlendTimePorts(context);
            int count = poseCount();
            for (int i = 0; i < count; i++) {
                context.addInputPort("pose" + i, AnimTypeHandles.POSE_LOCAL)
                        .withDisplayName(Component.translatable("es.node.port.pose_n", i))
                        .build();
            }
            context.addInputPort("index", TypeHandles.INT)
                    .withDisplayName(Component.translatable("es.node.port.index"))
                    .withDefaultValue(0)
                    .build();
            context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.pose"))
                    .build();
        }

        @Override
        public List<String> exportedOptions() {
            List<String> ids = new ArrayList<>(super.exportedOptions());
            ids.add("count");
            return ids;
        }
    }
}
