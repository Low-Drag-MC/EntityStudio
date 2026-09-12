package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * <b>Anim Dynamics</b> — Unreal's node of the same name: a run of bones that swings behind the pose
 * the graph produced. A braid, a tail, a cape, a skirt.
 *
 * <p>It is a node rather than something switched on somewhere, and that is Unreal's shape as well as
 * the useful one: it sits at a chosen point in the pose flow, its {@code Alpha} is a pin like any
 * other, and a state machine can reach it in some states and not others. Wire it between whatever
 * produces the body's pose and the Output Pose.
 *
 * <h2>The numbers</h2>
 *
 * <p>Only two are about <i>which</i> bones: {@code Root Bone} names the top of the chain, and
 * {@code Tip Bone} is optional — left empty the chain follows the rig down to a leaf, so naming the
 * top of a braid is enough. The rest are the solver's, and every length among them is in
 * <b>blocks</b>, whatever units the model was exported in.
 */
@NodeAttribute(name = "es.node.anim_dynamics", group = "pose", graphTypes = AnimGraph.class)
public class AnimDynamicsEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the solver's own, so the two cannot drift. */
    private static final AnimDynamicsSettings DEFAULTS = new AnimDynamicsSettings();

    @Override
    public String irTypeId() {
        return NodeTypeIds.ANIM_DYNAMICS;
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // ⚠️ Bone fields, not Strings — so a bone can be dragged in off the skeleton tree and a name
        // the previewed rig lacks shows red. See AnimTypeHandles.BONE for the codec.
        context.addOption("rootBone", AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable("es.node.option.root_bone"))
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY).build();
        context.addOption("tipBone", AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable("es.node.option.tip_bone"))
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY).build();
        number(context, "coneAngle", DEFAULTS.coneAngle);
        number(context, "stiffness", DEFAULTS.stiffness);
        number(context, "linearDamping", DEFAULTS.linearDamping);
        number(context, "angularDamping", DEFAULTS.angularDamping);
        number(context, "gravityScale", DEFAULTS.gravityScale);
        number(context, "thickness", DEFAULTS.thickness);
        number(context, "turnResponse", DEFAULTS.turnResponse);
        number(context, "travelResponse", DEFAULTS.travelResponse);
        number(context, "maxAcceleration", DEFAULTS.maxAcceleration);
        number(context, "resetDistance", DEFAULTS.resetDistance);
        // ⚠️ The balls the chain must miss, as ONE string of {@code AnimPhysSphericalLimit} rows separated
        // by {@code ;}. A list option would read better and the toolkit has no type handle for one:
        // its options are the scalars a pin can carry. The row format is already a codec
        // ({@code AnimPhysSphericalLimit.parse}), so this is the same text an author would type.
        context.addOption("limits", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.limits"))
                .withDefaultValue("").build();
    }

    /** The separator between limit rows — {@code ;}, which no bone name and no number contains. */
    public static final String LIMIT_SEPARATOR = ";";

    /** One float option, named by the field it sets so the IR and the solver cannot drift apart. */
    private static void number(IOptionDefinitionContext context, String key, float fallback) {
        context.addOption(key, TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.option." + key))
                .withDefaultValue(fallback).build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source")).build();
        // ⚠️ A pin and not just an option, which is the whole difference between this and the
        // component it replaced: Unreal's FAnimNode_SkeletalControlBase shows Alpha as a pin by
        // default (meta = PinShownByDefault), because "go rigid while this is happening" is a thing
        // the graph knows and the asset does not.
        context.addInputPort("alpha", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.alpha"))
                .withDefaultValue(1f).build();
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose")).build();
    }

    @Override
    public List<String> exportedOptions() {
        return List.of("rootBone", "tipBone", "coneAngle", "stiffness", "linearDamping", "angularDamping",
                "gravityScale", "thickness", "turnResponse", "travelResponse", "maxAcceleration",
                "resetDistance", "limits");
    }
}
