package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.TwoBoneIKSettings;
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
 * <b>Two Bone IK</b> — Unreal's node of the same name: the IK bone on the body, the effector and
 * joint target as vector pins, and Unreal's three categories — IK, Effector, Joint Target — in the
 * Inspector.
 *
 * <p>Plus one bone of ours, the <b>lower bone</b>: blank for Unreal's rule (the IK bone's two
 * parents are the limb), or the shin when the IK bone is a marker sitting at the shin's tail
 * rather than a joint of the leg — hf_man's {@code Leg_ik_L} with {@code Leg_L} (doc 36 §4).
 */
@NodeAttribute(name = "es.node.two_bone_ik", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class TwoBoneIKEditorNode extends SkeletalControlEditorNode {

    private static final TwoBoneIKSettings DEFAULTS = new TwoBoneIKSettings();
    public static final String IK_CATEGORY = "es.two_bone_ik.category.ik";
    public static final String EFFECTOR_CATEGORY = "es.two_bone_ik.category.effector";
    public static final String JOINT_TARGET_CATEGORY = "es.two_bone_ik.category.joint_target";
    static final List<String> IK_FIELDS = List.of("allowStretching", "startStretchRatio", "maxStretchScale",
            "allowTwist", "twistAxis");
    static final List<String> EFFECTOR_FIELDS = List.of("effectorLocationSpace", "effectorTarget",
            "takeRotationFromEffectorSpace", "maintainEffectorRelRot");
    static final List<String> JOINT_TARGET_FIELDS = List.of("jointTargetLocationSpace", "jointTarget");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.TWO_BONE_IK;
    }

    @Override
    public Component getDisplayName() {
        String bone = ikBone();
        return bone.isEmpty()
                ? Component.translatable("es.node.two_bone_ik")
                : Component.translatable("es.node.two_bone_ik.named", bone);
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        alphaRows.boneOption(context, "ikBone", "es.node.option.ik_bone", "es.two_bone_ik.ik_bone.tips", false);
        alphaRows.boneOption(context, "lowerBone", "es.node.option.lower_bone", "es.two_bone_ik.lower_bone.tips", false);
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        SettingsRows.category(context, "ikCategory", IK_CATEGORY, () -> rows.group(IK_CATEGORY, false, IK_FIELDS));
        SettingsRows.category(context, "effectorCategory", EFFECTOR_CATEGORY,
                () -> rows.group(EFFECTOR_CATEGORY, false, EFFECTOR_FIELDS));
        SettingsRows.category(context, "jointTargetCategory", JOINT_TARGET_CATEGORY,
                () -> rows.group(JOINT_TARGET_CATEGORY, false, JOINT_TARGET_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        context.addInputPort("effectorLocation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.effector_location"))
                .withDefaultValue(new Vector3f()).build();
        context.addInputPort("jointTargetLocation", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.joint_target_location"))
                .withDefaultValue(new Vector3f()).build();
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(List.of("ikBone", "lowerBone"));
        ids.addAll(rows.optionIds(settingsFields()));
        return ids;
    }

    /** Every {@link TwoBoneIKSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(IK_FIELDS);
        fields.addAll(EFFECTOR_FIELDS);
        fields.addAll(JOINT_TARGET_FIELDS);
        return fields;
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        refs.add(new BoneRef("ikBone", "es.node.option.ik_bone", ikBone()));
        refs.add(new BoneRef("lowerBone", "es.node.option.lower_bone", boneOption("lowerBone")));
        // the two target bones are read only for the spaces that need one
        if (needsBone(readStringOption("effectorLocationSpace", DEFAULTS.effectorLocationSpace.name()))) {
            refs.add(new BoneRef("effectorTarget", "es.two_bone_ik.effector_target", boneOption("effectorTarget")));
        }
        if (needsBone(readStringOption("jointTargetLocationSpace", DEFAULTS.jointTargetLocationSpace.name()))) {
            refs.add(new BoneRef("jointTarget", "es.two_bone_ik.joint_target", boneOption("jointTarget")));
        }
        return refs;
    }

    private static boolean needsBone(String space) {
        return BoneControlSpace.BoneSpace.name().equals(space) || BoneControlSpace.ParentBoneSpace.name().equals(space);
    }

    public String ikBone() {
        return boneOption("ikBone");
    }

    private String boneOption(String id) {
        return rawOption(id) instanceof BoneName bone ? bone.name() : "";
    }
}
