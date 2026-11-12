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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Observe Bone</b> — Unreal's node of the same name: reads one bone out of the pose at the point
 * it sits in the graph and shows the numbers. It moves nothing; it is the tool the other skeletal
 * controls are tuned with.
 *
 * <p>The title reads {@code Observe Bone: Foot_L} the way Unreal's does. In the Inspector: the
 * bone, then Unreal's {@code SkeletalControl} category (the display space and the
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
        alphaRows.boneOption(context, "bone", "es.node.option.bone_to_observe", "es.observe_bone.bone_to_observe.tips");
        for (String field : SETTINGS_FIELDS) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "skeletalControlCategory",
                SKELETAL_CONTROL_CATEGORY,
                () -> rows.group(SKELETAL_CONTROL_CATEGORY, false, SETTINGS_FIELDS));
        rows.category(context, "observedCategory", OBSERVED_CATEGORY, this::observedRows);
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
     * What the live preview's node last read — or the debugged body's — or {@code null} when there is
     * neither, or the node has not evaluated since its last reset.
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
    private List<ObserveBoneNode> liveNodes = List.of();

    /**
     * The compiled node this editor node became — the graph's own record of it, kept per compile because
     * this is asked every screen tick. ⚠️ Of its copies (a layer called from two places compiles it twice),
     * the one carrying the most weight this frame, as the playhead and the state popup choose: the first
     * copy is frozen whenever its branch is not the one running.
     */
    @Nullable
    private ObserveBoneNode liveNode(AnimGraphInstance instance, UUID uid) {
        CompiledAnimGraph graph = instance.binding().graph();
        if (graph != liveGraph) {
            liveGraph = graph;
            List<ObserveBoneNode> found = new ArrayList<>();
            for (var node : graph.debugNodes(uid)) {
                if (node instanceof ObserveBoneNode observe) {
                    found.add(observe);
                }
            }
            liveNodes = List.copyOf(found);
        }
        ObserveBoneNode best = null;
        float bestWeight = -1f;
        for (ObserveBoneNode candidate : liveNodes) {
            float weight = instance.debugWeightOf(candidate);
            if (weight > bestWeight) {
                best = candidate;
                bestWeight = weight;
            }
        }
        return best;
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("bone"));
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

    /** The bone the node observes, or {@code ""}. */
    public String bone() {
        return rawOption("bone") instanceof BoneName bone ? bone.name() : "";
    }
}
