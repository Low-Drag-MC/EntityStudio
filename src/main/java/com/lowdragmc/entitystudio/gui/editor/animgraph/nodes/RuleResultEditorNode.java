package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The fixed result node of a transition-rule graph: the boolean wired into {@code in} decides
 * whether the transition fires; unconnected = the transition relies on exit time alone.
 * The transition's own properties (crossfade duration, exit time, priority) live here as
 * options — the rule graph is the transition's editing surface, so its Result node is their
 * natural home (and the wire itself needs no custom, non-round-trippable model class).
 */
@NodeAttribute(name = "es.node.rule_result", group = "rule", graphTypes = TransitionRuleGraph.class)
public class RuleResultEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "rule.result";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // Every one of these is Inspector-only, like every other anim node setting (doc 39 §8); here it also avoids a
        // duplicate, since the transition panel already draws duration, exit time and priority.
        context.addOption("duration", TypeHandles.FLOAT)
                .withDefaultValue(0.2f)
                .withDisplayName(Component.translatable("es.transition.duration"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("hasExitTime", TypeHandles.BOOL)
                .withDefaultValue(false)
                .withDisplayName(Component.translatable("es.transition.has_exit_time"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("exitTime", TypeHandles.FLOAT)
                .withDefaultValue(0.9f)
                .withDisplayName(Component.translatable("es.transition.exit_time"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("priority", TypeHandles.INT)
                .withDefaultValue(0)
                .withDisplayName(Component.translatable("es.transition.priority"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        // Unreal's UAnimStateTransitionNode::BlendMode. Stored by NAME: an enum ordinal would move if the list grew.
        // withoutConfigurator, unlike the rows above: the generic row for a STRING option is free text, where a typo
        // ("hermite") parses to nothing and falls back silently. The real control is the selector in the transition
        // panel, with a thumbnail per mode.
        context.addOption("blendMode", TypeHandles.STRING)
                .withDefaultValue(AlphaBlendOption.DEFAULT.name())
                .withoutConfigurator()
                .showInInspectorOnly()
                .build();
        // The Custom curve, Unreal's CustomBlendCurve, held here (doc 53) as its text (RichCurveCodec.toText):
        // LDLib2's option types are bool/float/int/String, and a String is also the one type that cannot later
        // change under a saved asset and take the author's curve with it. Empty is no keys, linear. Its rows live
        // on the blend mode selector, which decides whether this is read at all.
        context.addOption("curve", TypeHandles.STRING)
                .withDefaultValue("")
                .withoutConfigurator()
                .showInInspectorOnly()
                .build();
        // Unreal's bDisabled: the transition is not compiled
        context.addOption("disabled", TypeHandles.BOOL)
                .withDefaultValue(false)
                .withDisplayName(Component.translatable("es.transition.disabled"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        // Unreal's MinTimeBeforeReentry; negative = no such rule
        context.addOption("minTimeBeforeReentry", TypeHandles.FLOAT)
                .withDefaultValue(-1f)
                .withDisplayName(Component.translatable("es.transition.min_time_before_reentry"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        // Unreal's TransitionStart / TransitionEnd / TransitionInterrupt notifies: a name, fired at
        // AnimNotify_<Name>. Blank fires nothing.
        context.addOption("startNotify", TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.transition.start_notify"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("endNotify", TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.transition.end_notify"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("interruptNotify", TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.transition.interrupt_notify"))
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        // Unreal's per-bone transition (FAnimationActiveTransitionEntry::BlendProfile): "Specifying this will make
        // the transition evaluate per-bone". Blank is the ordinary whole-skeleton crossfade, and stays the default.
        // The name on the option, which the Inspector labels the row with; none on the selector.
        context.addOption("blendProfile", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.transition.blend_profile"))
                .withDefaultValue("")
                .withConfigurable(FittedRows.of((value, type) ->
                        IConfigurable.create(group -> group.addConfigurator(BlendProfileOptions.selector(
                                "",
                                this,
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue,
                                BlendProfileMode.TIME_FACTOR)))))
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("in", TypeHandles.BOOL)
                .withDisplayName(Component.translatable("es.node.port.can_enter"))
                .build();
    }
}
