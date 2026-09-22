package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Declares a node setting an author may promote to an input pin</b> — Unreal's {@code Pin}
 * switch on an anim node property (design doc 39 §8).
 *
 * <h2>One option, one row</h2>
 * A pinnable setting is a single {@code addOption} whose value is a {@link PinnableValue} and whose
 * editor is the setting's ordinary row with a toggle on the end of it — {@code Clip [picker] [•]}.
 * It is deliberately <b>not</b> a second option: two options meant two Details rows, two things to
 * keep in step, and a stray checkbox on the node header.
 *
 * <h2>Where the value can be typed</h2>
 * Not pinned, the Details row is the editor. Pinned, the node grows an input port of the setting's
 * own type and <i>that</i> is the editor — an unwired port draws its own value, which is how
 * Unreal's pinned Sequence and Play Rate Basis read — so the row's editor is hidden while the
 * toggle stays, because two places to set one thing is the confusion this exists to remove.
 *
 * <p>⚠️⚠️ <b>Inspector only, always.</b> Every anim node setting belongs in the Details panel; the
 * node header is for pins. {@code showInInspectorOnly()} is applied here so no node that uses this
 * can forget it, which is exactly how a stray Pin checkbox ended up on the Sequence Player's header.
 */
public final class PinnableOptions {

    /** Id prefix of the toggle element, so a test can press the one belonging to a given setting. */
    public static final String TOGGLE_ID = "es_node_pin_";

    private PinnableOptions() {
    }

    /**
     * Declares a pinnable setting.
     *
     * @param valueHandle the setting's own type — also the type the port takes when it is pinned
     * @param displayName the Details row's label; the inspector overwrites whatever label the
     *                    editor gave itself with this, so a blank one erases the row's name
     * @param editor      builds the setting's ordinary row, given a getter and a setter for the
     *                    value INSIDE the wrapper; the toggle is appended to the row it produces
     */
    public static <T> void define(IOptionDefinitionContext context, String id,
                                  TypeHandle valueHandle, T fallback, Codec<T> valueCodec,
                                  Component displayName,
                                  BiFunction<Supplier<T>, Consumer<T>, IConfigurable> editor) {
        context.addOption(id, valueHandle)
                .withDisplayName(displayName)
                .withCodec(PinnableValue.codec(valueCodec))
                .withDefaultValue(PinnableValue.of(fallback))
                .withConfigurable((value, type) ->
                        IConfigurable.create(group -> buildRow(group, id, value, fallback, editor)))
                .showInInspectorOnly()
                .build();
    }

    /**
     * A number an author may promote to a pin — the common case, so it is one call.
     *
     * <p>⚠️ Every one of these must be read by the compiler through {@code pinnableValuePin}, not
     * through {@code floatOption}: a setting that grows a port whose wire nothing reads is worse
     * than a setting that could not be promoted at all.
     */
    public static void defineFloat(IOptionDefinitionContext context, String id, float fallback,
                                   Component displayName) {
        define(context, id, TypeHandles.FLOAT, fallback, Codec.FLOAT, displayName,
                (get, set) -> IConfigurable.create(group -> group.addConfigurator(
                        new NumberConfigurator(displayName.getString(), get::get,
                                v -> set.accept(v.floatValue()), fallback, true))));
    }

    /** The port a pinned number turns into. Call beside the node's own ports. */
    public static void defineFloatPort(IPortDefinitionContext context, AnimEditorNode node,
                                       String id, float fallback, Component displayName) {
        definePort(context, node, id, TypeHandles.FLOAT, fallback, displayName);
    }

    /**
     * The Details row: the setting's own editor, then the toggle.
     *
     * <p>⚠️⚠️ <b>The toggle rewrites the row it is standing in rather than asking for a new one.</b>
     * {@code GraphView} builds the inspector once, when the selection changes, and never again — so
     * a row that wanted to look different after a click had to be a row that could <i>change</i>.
     * Hiding the editor and leaving the toggle is that; rebuilding the panel is not available from
     * here and would take the keyboard away from whatever else is being typed into.
     */
    private static <T> void buildRow(ConfiguratorGroup group, String id,
                                     IFieldValueConfigurable value, T fallback,
                                     BiFunction<Supplier<T>, Consumer<T>, IConfigurable> editor) {
        Supplier<PinnableValue<T>> held = () -> holdOf(value, fallback);
        // built into a scratch group so the toggle can be attached to the row itself: the caller's
        // group is flat, and adding the toggle to it would make the setting two rows again
        var scratch = new ConfiguratorGroup();
        editor.apply(() -> held.get().value(), v -> value.setValue(held.get().withValue(v)))
                .buildConfigurator(scratch);
        List<Configurator> rows = scratch.getConfigurators();
        if (rows.isEmpty()) {
            return;
        }
        Configurator row = rows.getFirst();
        Toggle toggle = new Toggle();
        toggle.noText();
        toggle.setId(TOGGLE_ID + id);
        toggle.layout(layout -> {
            layout.width(14);
            layout.height(14);
        });
        toggle.style(style -> style.appendTooltips(Component.translatable("es.node.option.pin"),
                Component.translatable("es.node.option.pin.tip")));
        toggle.setOn(held.get().pin(), false);
        // in the line, between the editor and the help icon — the editor is what gets hidden, so it
        // has to be a sibling of it rather than a child
        row.lineContainer.addChildAt(toggle, row.lineContainer.getChildren().indexOf(row.tip));

        Runnable syncRow = () -> {
            boolean pinned = held.get().pin();
            for (Configurator configurator : rows) {
                configurator.inlineContainer.setDisplay(!pinned);
            }
        };
        toggle.setOnToggleChanged(pinned -> {
            value.setValue(held.get().withPin(pinned));
            // ⚠️ The toggle is a raw element, not a Configurator, so nothing fires the change event
            // the option's own listener hangs off. Without this the value moves and the node never
            // re-defines — the port the author just asked for does not appear until something else
            // happens to rebuild the node.
            value.notifyValueChanged();
            syncRow.run();
        });
        syncRow.run();
        rows.forEach(group::addConfigurator);
    }

    @SuppressWarnings("unchecked")
    private static <T> PinnableValue<T> holdOf(IFieldValueConfigurable value, T fallback) {
        return value.getValue() instanceof PinnableValue<?> pinnable
                ? (PinnableValue<T>) pinnable : PinnableValue.of(fallback);
    }

    /** Whether the author promoted this setting to a pin. */
    public static boolean isPinned(AnimEditorNode node, String id) {
        return PinnableValue.isPinned(node.rawPinnableOption(id));
    }

    /**
     * Adds the input port a pinned setting turns into, seeded with the value the setting holds.
     *
     * <p>Call from {@code onDefinePorts}, before the node's own ports, so a pinned setting reads
     * top-down in the same order the Details lists it.
     */
    public static void definePort(IPortDefinitionContext context, AnimEditorNode node, String id,
                                  TypeHandle handle, Object fallback, Component displayName) {
        if (!isPinned(node, id)) {
            return;
        }
        Object current = PinnableValue.unwrap(node.rawPinnableOption(id));
        context.addInputPort(id, handle)
                .withDisplayName(displayName)
                // the value it had a moment ago, not the type's zero: pinning a setting to see what
                // it looks like must not replace the clip that was in it
                .withDefaultValue(current != null ? current : fallback)
                .build();
    }

    /**
     * Writes a pinnable setting's value, keeping whatever mode it is in.
     *
     * <p>⚠️ Pinnable settings are written through this rather than {@code AnimEditorNode.setOption}:
     * their stored value is the {@link PinnableValue}, so handing the generic writer a bare string
     * stores something the option's codec cannot encode and the setting is gone on the next load.
     * Everything that authors one of these — fixtures, examples, the asset-drop node factory, the
     * blend space editor — goes through here.
     */
    public static void write(NodeModel model, String id, Object value) {
        if (model == null) {
            return;
        }
        boolean pinned = false;
        for (var option : model.getNodeOptions()) {
            if (option.id.equals(id)) {
                var constant = model.getInputConstantsById().get(option.portModel.getUniqueName());
                Object current = constant == null ? null
                        : constant.tryGetValue(Object.class).result().orElse(null);
                pinned = PinnableValue.isPinned(current);
                break;
            }
        }
        AnimEditorNode.writeOption(model, id, new PinnableValue<>(pinned, value));
    }
}
