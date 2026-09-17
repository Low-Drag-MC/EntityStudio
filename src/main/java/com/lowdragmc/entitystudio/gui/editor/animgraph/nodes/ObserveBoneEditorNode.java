package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ObserveBoneNode;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadoutConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

/**
 * <b>Observe Bone</b> — Unreal's node of the same name: reads one bone out of the pose at the point
 * it sits in the graph and shows the numbers. It moves nothing; it is the tool the other skeletal
 * controls are tuned with.
 *
 * <p>On the node body: the bone, and the title reads {@code Observe Bone: Foot_L} the way Unreal's
 * does. In the Inspector: Unreal's {@code SkeletalControl} category (the display space and the
 * ref-pose switch), then an <b>Observed</b> category that is the readout — translation, rotation as
 * Euler degrees, scale — re-read every screen tick from the live preview, which is what Unreal's
 * debugging bubble shows over the node ({@code SGraphNodeObserveBone::GetNodeInfoPopups}). No alpha:
 * a node that writes nothing has no strength ({@link #hasAlpha}).
 *
 * <p>The viewport marks the bone with a small axis triad ({@code ObserveBoneGizmo}); Unreal puts
 * its transform widget there ({@code FObserveBoneEditMode::GetWidgetLocation}).
 */
@NodeAttribute(name = "es.node.observe_bone", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class ObserveBoneEditorNode extends SkeletalControlEditorNode {

    private static final ObserveBoneSettings DEFAULTS = new ObserveBoneSettings();
    static final List<String> SETTINGS_FIELDS = List.of("displaySpace", "relativeToRefPose");

    public static final String SKELETAL_CONTROL_CATEGORY = "es.observe_bone.category.skeletal_control";
    public static final String OBSERVED_CATEGORY = "es.observe_bone.category.observed";
    /** What the readout shows before the preview has evaluated anything, or with no preview open. */
    public static final String NOTHING_OBSERVED = "---";

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.OBSERVE_BONE;
    }

    @Override
    protected boolean hasAlpha() {
        return false;
    }

    @Override
    public Component getDisplayName() {
        String bone = bone();
        return bone.isEmpty()
                ? Component.translatable("es.node.observe_bone")
                : Component.translatable("es.node.observe_bone.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "bone", "es.node.option.bone_to_observe",
                "es.observe_bone.bone_to_observe.tips", false);
        for (String field : SETTINGS_FIELDS) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "skeletalControlCategory", SKELETAL_CONTROL_CATEGORY,
                () -> rows.group(SKELETAL_CONTROL_CATEGORY, false, SETTINGS_FIELDS));
        SettingsRows.category(context, "observedCategory", OBSERVED_CATEGORY, this::observedRows);
    }

    /** The three readouts, each polling the live node. */
    private ConfiguratorGroup observedRows() {
        ConfiguratorGroup group = new ConfiguratorGroup(OBSERVED_CATEGORY, false);
        Vector3f vector = new Vector3f();
        Quaternionf rotation = new Quaternionf();
        var translation = new ReadoutConfigurator("es.observe_bone.translation", () -> {
            var observed = observed();
            return observed == null ? NOTHING_OBSERVED : format(observed.translation(vector));
        });
        translation.value.setId("es_observe_bone_translation");
        translation.setTips("es.observe_bone.translation.tips");
        var euler = new ReadoutConfigurator("es.observe_bone.rotation", () -> {
            var observed = observed();
            if (observed == null) {
                return NOTHING_OBSERVED;
            }
            // Euler degrees, as Unreal's Rotator prints them — the number an animator recognises
            observed.rotation(rotation).getEulerAnglesXYZ(vector);
            return format(vector.mul((float) (180.0 / Math.PI)));
        });
        euler.value.setId("es_observe_bone_rotation");
        euler.setTips("es.observe_bone.rotation.tips");
        var scale = new ReadoutConfigurator("es.observe_bone.scale", () -> {
            var observed = observed();
            return observed == null ? NOTHING_OBSERVED : format(observed.scale(vector));
        });
        scale.value.setId("es_observe_bone_scale");
        scale.setTips("es.observe_bone.scale.tips");
        group.addConfigurators(translation, euler, scale);
        return group;
    }

    /** {@code X=1.23, Y=4.56, Z=7.89} — Unreal's {@code PrettyVectorToString}. */
    static String format(Vector3f v) {
        return String.format(Locale.ROOT, "X=%.3f, Y=%.3f, Z=%.3f", v.x, v.y, v.z);
    }

    /**
     * What the live preview's node last read, or {@code null} when there is no preview, the graph
     * has not been compiled with debug info, or the node has not evaluated since its last reset.
     */
    @Nullable
    public ObserveBoneNode.Observed observed() {
        AnimGraphInstance instance = previewInstance();
        var model = getNodeModel();
        if (instance == null || model == null) {
            return null;
        }
        ObserveBoneNode node = liveNode(instance, model.getUid());
        if (node == null) {
            return null;
        }
        var observed = node.observed(instance);
        return observed.hasObserved() ? observed : null;
    }

    private CompiledAnimGraph liveGraph;
    @Nullable
    private ObserveBoneNode liveNode;

    /**
     * The compiled node this editor node became, found through the debug slot the compiler filed
     * it under — and kept, because this is asked every screen tick and a subtree walk per tick per
     * readout is the kind of cost that never shows up as itself. Re-found when the graph is
     * recompiled, which is when the slot table changes.
     */
    @Nullable
    private ObserveBoneNode liveNode(AnimGraphInstance instance, java.util.UUID uid) {
        CompiledAnimGraph graph = instance.binding().graph();
        if (graph != liveGraph) {
            liveGraph = graph;
            liveNode = null;
            int slot = graph.debugSlot(uid);
            if (slot >= 0) {
                for (ObserveBoneNode candidate : instance.nodesOf(ObserveBoneNode.class)) {
                    if (candidate.debugSlot() == slot) {
                        liveNode = candidate;
                        break;
                    }
                }
            }
        }
        return liveNode;
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new java.util.ArrayList<>(List.of("bone"));
        ids.addAll(rows.optionIds(SETTINGS_FIELDS));
        return ids;
    }

    /** Every {@link com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings} field — for the guard test. */
    public static List<String> settingsFields() {
        return SETTINGS_FIELDS;
    }

    @Override
    public List<BoneRef> boneReferences() {
        return List.of(new BoneRef("bone", "es.node.option.bone_to_observe", bone()));
    }

    /** The bone named on the node body, or {@code ""}. */
    public String bone() {
        return rawOption("bone") instanceof BoneName bone ? bone.name() : "";
    }
}
