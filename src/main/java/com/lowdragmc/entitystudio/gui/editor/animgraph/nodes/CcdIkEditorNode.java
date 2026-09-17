package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.CcdIkSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>CCDIK</b> — Unreal's node of the same name: a chain turned joint by joint onto an effector,
 * with a per-joint angle limit.
 */
@NodeAttribute(name = "es.node.ccdik", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class CcdIkEditorNode extends SkeletalControlEditorNode {

    private static final CcdIkSettings DEFAULTS = new CcdIkSettings();
    public static final String EFFECTOR_CATEGORY = "es.ccdik.category.effector";
    public static final String SOLVER_CATEGORY = "es.ccdik.category.solver";
    static final List<String> EFFECTOR_FIELDS = List.of("effectorLocationSpace", "effectorTarget");
    static final List<String> SOLVER_FIELDS = List.of("precision", "maxIterations", "startFromTail",
            "enableRotationLimit", "rotationLimits");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.CCDIK;
    }

    @Override
    public Component getDisplayName() {
        String bone = tipBone();
        return bone.isEmpty()
                ? Component.translatable("es.node.ccdik")
                : Component.translatable("es.node.ccdik.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "tipBone", "es.node.option.tip_bone", "es.ccdik.tip_bone.tips", false);
        alphaRows.boneOption(context, "rootBone", "es.node.option.root_bone", "es.ccdik.root_bone.tips", false);
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "effectorCategory", EFFECTOR_CATEGORY,
                () -> rows.group(EFFECTOR_CATEGORY, false, EFFECTOR_FIELDS));
        SettingsRows.category(context, "solverCategory", SOLVER_CATEGORY,
                () -> rows.group(SOLVER_CATEGORY, false, SOLVER_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        context.addInputPort("effectorLocation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.effector_location"))
                .withDefaultValue(new Vector3f()).build();
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("tipBone", "rootBone"));
        ids.addAll(rows.optionIds(settingsFields()));
        return ids;
    }

    /** Every {@link CcdIkSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(EFFECTOR_FIELDS);
        fields.addAll(SOLVER_FIELDS);
        return fields;
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        refs.add(new BoneRef("tipBone", "es.node.option.tip_bone", tipBone()));
        refs.add(new BoneRef("rootBone", "es.node.option.root_bone", boneOption("rootBone")));
        if (needsBone(readStringOption("effectorLocationSpace", DEFAULTS.effectorLocationSpace.name()))) {
            refs.add(new BoneRef("effectorTarget", "es.ccdik.effector_target", boneOption("effectorTarget")));
        }
        return refs;
    }

    private static boolean needsBone(String space) {
        return BoneControlSpace.BoneSpace.name().equals(space) || BoneControlSpace.ParentBoneSpace.name().equals(space);
    }

    public String tipBone() {
        return boneOption("tipBone");
    }

    private String boneOption(String id) {
        return rawOption(id) instanceof BoneName bone ? bone.name() : "";
    }
}
