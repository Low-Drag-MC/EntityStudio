package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * An {@code es_anim_layer_interface} while an author is editing it: the layers, each a name and the input poses it
 * takes, as one comma-separated row — the way a blueprint's own layer is edited ({@code ABPEditorView.inspectLayer}).
 */
public class AnimLayerInterfaceDocument implements IConfigurable {

    /** One layer. Mutable: a configurator row edits the object it was handed. */
    public static class Row {
        public String name = "";
        /** Comma-separated; blank for a layer that takes no pose. */
        public String inputs = "";

        public Row() {}

        public Row(IRLayer layer) {
            this.name = layer.name();
            this.inputs = String.join(", ", layer.inputs());
        }

        public Row copy() {
            Row copy = new Row();
            copy.name = name;
            copy.inputs = inputs;
            return copy;
        }

        IRLayer toLayer() {
            List<String> parsed = new ArrayList<>();
            for (String input : inputs.split(",")) {
                String trimmed = input.trim();
                if (!trimmed.isEmpty() && !parsed.contains(trimmed)) {
                    parsed.add(trimmed);
                }
            }
            return new IRLayer(name.trim(), parsed);
        }
    }

    private final List<Row> rows = new ArrayList<>();

    public AnimLayerInterfaceDocument() {}

    public static AnimLayerInterfaceDocument of(AnimLayerInterface value) {
        AnimLayerInterfaceDocument document = new AnimLayerInterfaceDocument();
        for (IRLayer layer : value.layers()) {
            document.rows.add(new Row(layer));
        }
        return document;
    }

    public AnimLayerInterfaceDocument copy() {
        AnimLayerInterfaceDocument copy = new AnimLayerInterfaceDocument();
        for (Row row : rows) {
            copy.rows.add(row.copy());
        }
        return copy;
    }

    /** A row with no name, or a name an earlier row has, is left out: no blueprint could declare it. */
    public AnimLayerInterface toInterface() {
        List<IRLayer> layers = new ArrayList<>(rows.size());
        for (Row row : rows) {
            IRLayer layer = row.toLayer();
            if (!layer.name().isEmpty()
                    && layers.stream().noneMatch(each -> each.name().equals(layer.name()))) {
                layers.add(layer);
            }
        }
        return new AnimLayerInterface(layers);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<Row> layers =
                new ArrayConfiguratorGroup<>("es.anim_layer_interface.layers", false, () -> rows, this::layerRow, true);
        layers.setTips("es.anim_layer_interface.layers.tip");
        layers.setAddDefault(Row::new);
        layers.setCanAdd(true);
        layers.setCanRemove(true);
        layers.setCanReorder(true);
        // the list editor works on a copy of the list it was handed: without writing it back, a row added or
        // removed is gone with the next rebuild
        layers.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        father.addConfigurators(layers);
    }

    private Configurator layerRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new StringConfigurator(
                "es.anim_layer_interface.name",
                () -> get.get().name,
                text -> {
                    get.get().name = text == null ? "" : text;
                    set.accept(get.get());
                },
                "",
                true));
        StringConfigurator inputs = new StringConfigurator(
                "es.anim_layer_interface.inputs",
                () -> get.get().inputs,
                text -> {
                    get.get().inputs = text == null ? "" : text;
                    set.accept(get.get());
                },
                "",
                true);
        inputs.setTips(Component.translatable("es.anim_layer_interface.inputs.tip"));
        row.addConfigurators(inputs);
        return row;
    }
}
