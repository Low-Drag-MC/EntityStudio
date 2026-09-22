package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * <b>An option an author may promote to an input pin</b> — Unreal's {@code Pin} dropdown in an anim
 * node's Details (design doc 39 §8).
 *
 * <h2>The rule this implements</h2>
 * Every anim node setting lives in the Inspector. A setting that is <i>worth</i> driving from the
 * graph carries a <b>Pin</b> switch beside it; turning it on gives the node an input port of that
 * setting's own type, and the setting's row goes away because the port has taken over. An unwired
 * port still shows its value — LDLib2 draws an unconnected input's default on the node, which is
 * exactly how Unreal's pinned Sequence and Play Rate Basis read.
 *
 * <p>⚠️⚠️ <b>The pin flag is an option like any other, and that is what makes it survive.</b> It is
 * stored beside the value under {@code <id>$pin} and declared {@code withoutConfigurator} — persisted
 * and undoable through the same path as everything else on the node, with no row of its own. A flag
 * kept anywhere else would be a second table to keep in step with the graph, which is the mistake
 * the framework blackboard was retired for.
 *
 * <p>⚠️⚠️⚠️ <b>The value option is NOT removed when the setting is pinned.</b> It stays, holding the
 * last value the author typed, and it is what the port's default is seeded from — so turning Pin off
 * again returns the setting rather than resetting it, and a graph saved with a pinned-but-unwired
 * port still compiles to the same thing it did before. Deleting the option on pin would make the two
 * states lossy in one direction only, which is the kind of asymmetry nobody discovers until they
 * have lost a value.
 */
public final class PinnableOptions {

    private PinnableOptions() {
    }

    /** The option id the pin flag for {@code optionId} is stored under. */
    public static String pinId(String optionId) {
        return optionId + "$pin";
    }

    /**
     * Declares the pin flag beside a promotable option. Call it right after the option itself.
     *
     * <p>⚠️ {@code withoutConfigurator}: the switch is drawn beside the value by
     * {@link #withPin}, not as a row of its own — a bare "Clip$pin" checkbox in the Details would
     * be a second control for the same idea, in a different place, named after a field.
     */
    public static void definePin(IOptionDefinitionContext context, String optionId) {
        context.addOption(pinId(optionId), TypeHandles.BOOL)
                .withDefaultValue(false)
                .withoutConfigurator()
                .build();
    }

    /** Whether the author promoted this setting to a pin. */
    public static boolean isPinned(AnimEditorNode node, String optionId) {
        return node.readBoolOption(pinId(optionId), false);
    }

    /**
     * Wraps a setting's own editor so the Details row carries the Pin switch.
     *
     * <p>When the setting is pinned the value editor is left out entirely: the port is the control
     * now, and showing both would be two places to set one thing — the exact confusion the
     * Inspector's second variables list was just removed for.
     */
    public static IConfigurable withPin(AnimEditorNode node, String optionId,
                                        IConfigurable valueEditor) {
        return IConfigurable.create(group -> {
            boolean pinned = isPinned(node, optionId);
            if (!pinned && valueEditor != null) {
                valueEditor.buildConfigurator(group);
            }
            group.addConfigurator(pinSwitch(node, optionId, pinned));
        });
    }

    private static BooleanConfigurator pinSwitch(AnimEditorNode node, String optionId,
                                                 boolean pinned) {
        var toggle = new BooleanConfigurator("es.node.option.pin",
                () -> isPinned(node, optionId),
                value -> {
                    // ⚠️ writeOption re-defines the node for us, which is exactly what this needs:
                    // the port set is a function of this flag, and the Details row for the value
                    // appears or disappears with it.
                    if (node.getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit
                            .model.node.NodeModel model) {
                        AnimEditorNode.writeOption(model, pinId(optionId), value);
                    }
                },
                false, false);
        toggle.setTips(Component.translatable("es.node.option.pin.tip"));
        return toggle;
    }

    /**
     * Adds the input port a pinned setting turns into, seeded with the value the option holds.
     *
     * <p>Call from {@code onDefinePorts}, before the node's own ports, so a pinned setting reads
     * top-down in the same order the Details lists it.
     *
     * @return whether a port was added, which is the same question as "is this pinned"
     */
    public static boolean definePort(IPortDefinitionContext context, AnimEditorNode node,
                                     String optionId, TypeHandle handle, Object fallback,
                                     Component displayName) {
        if (!isPinned(node, optionId)) {
            return false;
        }
        Object current = node.rawOption(optionId);
        var builder = context.addInputPort(optionId, handle)
                .withDisplayName(displayName);
        // ⚠️ The option's value, not the type's zero. A pinned-but-unwired port is the same setting
        // it was a moment ago, and an author who pins one to see what it looks like must not find
        // their clip replaced by nothing.
        builder.withDefaultValue(current != null ? current : fallback);
        builder.build();
        return true;
    }
}
