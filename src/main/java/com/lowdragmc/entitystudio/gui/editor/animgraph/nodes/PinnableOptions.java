package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * <b>A node setting an author may promote to an input pin</b> — Unreal's {@code Pin} switch on an
 * anim node property (design doc 39 §8).
 *
 * <p>One {@code addOption}, whose value is a {@link PinnableValue} and whose editor is the setting's
 * ordinary row with a toggle on the end: {@code Clip [picker] [•]}. Not pinned, that row is the
 * editor. Pinned, the node grows an input port of the setting's own type and the port is the editor,
 * so the row hides its control and keeps the toggle.
 *
 * <h2>The three rules a pinnable setting has to obey</h2>
 * <ol>
 *   <li><b>Inspector only</b> — applied here, so no node can forget it.</li>
 *   <li><b>The compiler reads it as a pin</b>: {@code AnimGraphCompiler#pinnableValuePin} for a
 *       number, {@code assetReferenceLane} for an asset. A setting that grows a port whose wire
 *       nothing reads is worse than one that could not be promoted at all — that was the first
 *       version of both the clip pin and the start position.</li>
 *   <li><b>The runtime can honour it</b>. A sync group is a compile-time slot, so it is not one of
 *       these however much it looks like one.</li>
 * </ol>
 */
public final class PinnableOptions {

    /** Element id of a setting's toggle: {@code es_node_pin_<option id>}. */
    public static final String TOGGLE_ID = "es_node_pin_";

    private PinnableOptions() {}

    /**
     * Declares a pinnable setting.
     *
     * @param valueHandle the setting's own type — also the type the port takes when it is pinned
     * @param displayName the row's label; the inspector overwrites whatever label the editor gave
     *                    itself with this, so a blank one leaves the row anonymous
     * @param editor      builds the ordinary row from a getter and a setter for the value INSIDE
     *                    the wrapper; the toggle is attached to the row it produces
     */
    public static <T> void define(
            IOptionDefinitionContext context,
            String id,
            TypeHandle valueHandle,
            T fallback,
            Codec<T> valueCodec,
            Component displayName,
            BiFunction<Supplier<T>, Consumer<T>, IConfigurable> editor) {
        define(context, id, valueHandle, fallback, valueCodec, displayName, false, editor);
    }

    /**
     * The same, for a setting that starts <b>pinned</b> — Unreal's {@code PinShownByDefault}, where
     * {@link #define} is its {@code PinHiddenByDefault}.
     */
    public static <T> void define(
            IOptionDefinitionContext context,
            String id,
            TypeHandle valueHandle,
            T fallback,
            Codec<T> valueCodec,
            Component displayName,
            boolean pinnedByDefault,
            BiFunction<Supplier<T>, Consumer<T>, IConfigurable> editor) {
        context.addOption(id, valueHandle)
                .withDisplayName(displayName)
                .withCodec(PinnableValue.codec(valueCodec))
                .withDefaultValue(new PinnableValue<>(pinnedByDefault, fallback))
                .withConfigurable(
                        (value, type) -> IConfigurable.create(group -> buildRow(group, id, value, fallback, editor)))
                .showInInspectorOnly()
                .build();
    }

    /** The common case: a number, with the ordinary number row. */
    public static void defineFloat(IOptionDefinitionContext context, String id, float fallback, Component displayName) {
        defineFloat(context, id, fallback, displayName, false);
    }

    /** The same, starting pinned when {@code pinnedByDefault} — Unreal's {@code PinShownByDefault}. */
    public static void defineFloat(
            IOptionDefinitionContext context,
            String id,
            float fallback,
            Component displayName,
            boolean pinnedByDefault) {
        define(
                context,
                id,
                TypeHandles.FLOAT,
                fallback,
                Codec.FLOAT,
                displayName,
                pinnedByDefault,
                (get, set) -> IConfigurable.create(group -> group.addConfigurator(
                        new NumberConfigurator("", get::get, v -> set.accept(v.floatValue()), fallback, true))));
    }

    /** The port a pinned number turns into. Call beside the node's own ports. */
    public static void defineFloatPort(
            IPortDefinitionContext context, AnimEditorNode node, String id, float fallback, Component displayName) {
        definePort(context, node, id, TypeHandles.FLOAT, fallback, displayName);
    }

    /**
     * The row: the setting's own editor, then the toggle.
     *
     * <p>⚠️⚠️ <b>The toggle rewrites the row it stands in rather than asking for a new one.</b>
     * {@code GraphView} builds the inspector once, when the selection changes, and never again — so
     * a row that has to look different after a click has to be a row that can <i>change</i>.
     */
    private static <T> void buildRow(
            ConfiguratorGroup group,
            String id,
            IFieldValueConfigurable value,
            T fallback,
            BiFunction<Supplier<T>, Consumer<T>, IConfigurable> editor) {
        Supplier<PinnableValue<T>> held = () -> holdOf(value, fallback);
        // a scratch group, so the toggle can go INTO the row the editor makes; adding it to the
        // caller's flat group would make the setting two rows again
        var scratch = new ConfiguratorGroup();
        editor.apply(() -> held.get().value(), v -> value.setValue(held.get().withValue(v)))
                .buildConfigurator(scratch);
        List<Configurator> rows = scratch.getConfigurators();
        if (rows.isEmpty()) {
            return;
        }
        attachToggle(rows, id, held.get().pin(), pinned -> {
            value.setValue(held.get().withPin(pinned));
            // ⚠️ A raw element, not a Configurator, so nothing else fires the change event the
            // option's listener hangs off — and without that the node never re-defines, so the port
            // the author just asked for does not appear.
            value.notifyValueChanged();
        });
        rows.forEach(group::addConfigurator);
    }

    /**
     * The toggle itself, put into the first of {@code rows} — which a settings table's row
     * ({@code SettingsRows}) needs as much as a setting declared here does. Pinned, the rows' editors
     * are hidden and the toggle stays.
     */
    static void attachToggle(List<Configurator> rows, String id, boolean pinned, Consumer<Boolean> onToggle) {
        Configurator row = rows.getFirst();
        Toggle toggle = new Toggle();
        toggle.noText();
        toggle.setId(TOGGLE_ID + id);
        toggle.layout(layout -> {
            layout.width(14);
            layout.height(14);
        });
        toggle.style(style -> style.appendTooltips(
                Component.translatable("es.node.option.pin"), Component.translatable("es.node.option.pin.tip")));
        toggle.setOn(pinned, false);
        // between the editor and the help icon — the editor is what gets hidden, so the toggle has
        // to be its sibling. indexOf is -1 for a row that has no tip, and List#add would throw.
        int before = row.lineContainer.getChildren().indexOf(row.tip);
        if (before < 0) {
            row.lineContainer.addChild(toggle);
        } else {
            row.lineContainer.addChildAt(toggle, before);
        }

        Consumer<Boolean> syncRows = on -> {
            for (Configurator configurator : rows) {
                configurator.inlineContainer.setDisplay(!on);
            }
        };
        toggle.setOnToggleChanged(on -> {
            onToggle.accept(on);
            syncRows.accept(on);
        });
        syncRows.accept(pinned);
    }

    @SuppressWarnings("unchecked")
    private static <T> PinnableValue<T> holdOf(IFieldValueConfigurable value, T fallback) {
        return value.getValue() instanceof PinnableValue<?> pinnable
                ? (PinnableValue<T>) pinnable
                : PinnableValue.of(fallback);
    }

    /** Whether the author promoted this setting to a pin. */
    public static boolean isPinned(AnimEditorNode node, String id) {
        return PinnableValue.isPinned(node.rawPinnableOption(id));
    }

    /**
     * Adds the input port a pinned setting turns into, seeded with the value the setting holds —
     * so promoting one to see what it looks like does not throw the clip away.
     *
     * <p>Call from {@code onDefinePorts} before the node's own ports, so a pinned setting reads
     * top-down in the order the Details lists it.
     */
    public static void definePort(
            IPortDefinitionContext context,
            AnimEditorNode node,
            String id,
            TypeHandle handle,
            Object fallback,
            Component displayName) {
        Object current = PinnableValue.unwrap(node.rawPinnableOption(id));
        definePort(context, node, id, handle, displayName, current != null ? current : fallback);
    }

    /**
     * The same, for a setting whose <b>pin type differs from its own</b> — the caller works out the
     * seed because only it can. The Sequence Player's Loop is the case: a three-way setting
     * (including "follow the clip") that a graph can only answer as a boolean.
     */
    public static void definePort(
            IPortDefinitionContext context,
            AnimEditorNode node,
            String id,
            TypeHandle handle,
            Component displayName,
            Object seed) {
        if (!isPinned(node, id)) {
            return;
        }
        context.addInputPort(id, handle)
                .withDisplayName(displayName)
                .withDefaultValue(seed)
                .build();
    }
}
