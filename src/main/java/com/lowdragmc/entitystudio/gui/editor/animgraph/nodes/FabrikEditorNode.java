package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.FabrikSettings;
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
 * <b>FABRIK</b> — Unreal's node of the same name: a chain between two bones pulled onto an
 * effector, however many bones that is.
 *
 * <p>The two bones are on the body (the chain's ends), the effector is a vector pin, and the
 * Inspector carries Unreal's two categories — End Effector and Solver.
 */
@NodeAttribute(name = "es.node.fabrik", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class FabrikEditorNode extends SkeletalControlEditorNode {

    private static final FabrikSettings DEFAULTS = new FabrikSettings();
    public static final String EFFECTOR_CATEGORY = "es.fabrik.category.effector";
    public static final String SOLVER_CATEGORY = "es.fabrik.category.solver";
    static final List<String> EFFECTOR_FIELDS =
            List.of("effectorTransformSpace", "effectorTarget", "effectorRotationSource");
    static final List<String> SOLVER_FIELDS = List.of("precision", "maxIterations");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.FABRIK;
    }

    @Override
    public Component getDisplayName() {
        String bone = tipBone();
        return bone.isEmpty()
                ? Component.translatable("es.node.fabrik")
                : Component.translatable("es.node.fabrik.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "tipBone", "es.node.option.tip_bone", "es.fabrik.tip_bone.tips", false);
        alphaRows.boneOption(context, "rootBone", "es.node.option.root_bone", "es.fabrik.root_bone.tips", false);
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

    /** Every {@link FabrikSettings} field, in category order — for the guard test. */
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
        if (needsBone(readStringOption("effectorTransformSpace", DEFAULTS.effectorTransformSpace.name()))) {
            refs.add(new BoneRef("effectorTarget", "es.fabrik.effector_target", boneOption("effectorTarget")));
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
