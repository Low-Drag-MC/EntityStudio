package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigTypeRow;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the rig editor's Details pane shows for the things chosen at its left: the rig's own settings, a variable, a
 * function. Each row has a tip saying what it is for, and each change goes through the document, which redraws the
 * nodes that depend on what changed and compiles the rig again.
 */
final class RigDetails {

    private RigDetails() {}

    static final String KEY = "es.control_rig.";

    /** What an edit is called in the history: {@code es.control_rig.edit.<what>}. */
    static final String EDIT = KEY + "edit.";

    /** Who a variable is for. */
    enum VariableUse {
        /** The host sets it: a pin on the Control Rig node, a script. */
        INPUT,
        /** The rig sets it for the host to read. */
        OUTPUT,
        /** The rig's own: nothing outside sees it. */
        LOCAL;

        static VariableUse of(RigVariables.Variable variable) {
            return !variable.isPublic() ? LOCAL : variable.readOnly() ? OUTPUT : INPUT;
        }
    }

    static <T extends Configurator> T tipped(T row, String key) {
        row.setTips(KEY + key + ".tips");
        return row;
    }

    // ---------------------------------------------------------------------------------------------- the rig

    static IConfigurable settings(ControlRigEditorView host) {
        ControlRigAsset asset = host.document().asset();
        return IConfigurable.create(group -> {
            ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "settings", false);
            // what the viewport runs the rig on: the same row every animation editor has for it
            Configurator preview = PreviewRows.subjectRow(
                    "es.preview.subject",
                    host.document()::previewSubject,
                    subject -> host.edit(EDIT + "settings", "settings.preview", () -> host.document()
                            .setPreviewSubject(subject)));
            preview.setTips("es.preview.subject.tips");
            rows.addConfigurator(preview);
            // and what it plays under the rig there: picked from the library, or none for the reference pose
            rows.addConfigurator(tipped(
                    InspectorFields.assetRef(
                            KEY + "settings.preview_animation",
                            ESAssetKinds.CLIP,
                            host.document()::previewAnimation,
                            ref -> host.edit(EDIT + "settings", "settings.preview_animation", () -> host.document()
                                    .setPreviewAnimation(ref))),
                    "settings.preview_animation"));
            rows.addConfigurator(tipped(
                    new BooleanConfigurator(
                            KEY + "settings.import_bones",
                            asset::importBonesOnBind,
                            value -> host.edit(
                                    EDIT + "settings",
                                    "settings.import_bones",
                                    () -> asset.setImportBonesOnBind(value)),
                            true,
                            true),
                    "settings.import_bones"));
            rows.addConfigurator(tipped(
                    new NumberConfigurator(
                                    KEY + "settings.element_limit",
                                    asset::proceduralElementLimit,
                                    value -> host.edit(
                                            EDIT + "settings",
                                            "settings.element_limit",
                                            () -> asset.setProceduralElementLimit(Math.max(0, value.intValue()))),
                                    2000,
                                    true)
                            .setRange(0, 100000)
                            .setType(ConfigNumber.Type.INTEGER),
                    "settings.element_limit"));
            group.addConfigurator(rows);
        });
    }

    // ---------------------------------------------------------------------------------------------- variables

    static IConfigurable variable(ControlRigEditorView host, int index) {
        ControlRigDocument document = host.document();
        // A row may be asked once more after its variable is gone (an undo took it back, and the pane is brought in
        // line a moment later): it then reads a variable of no name rather than off the end of the list.
        Supplier<RigVariables.Variable> now = () -> index < document.variables().size()
                ? document.variables().get(index)
                : new RigVariables.Variable("", RigType.FLOAT, false, false, null);
        // one edit for as long as the same variable is being changed: a number typed is not an undo a digit
        Consumer<RigVariables.Variable> change = changed ->
                host.edit(EDIT + "variable", "variable#" + index, () -> document.setVariable(index, changed));
        return IConfigurable.create(group -> {
            ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "variable", false);
            rows.addConfigurator(tipped(
                    CommitTextRow.row(KEY + "variable.name", () -> now.get().name(), name -> {
                        RigVariables.Variable v = now.get();
                        change.accept(new RigVariables.Variable(
                                name.strip(), v.type(), v.isPublic(), v.readOnly(), v.defaultValue()));
                    }),
                    "variable.name"));
            rows.addConfigurator(tipped(
                    typeRow(
                            KEY + "variable.type",
                            () -> elementOf(now.get().type()).id(),
                            id -> {
                                RigVariables.Variable v = now.get();
                                RigType<?> element = RigType.byId(id);
                                if (element == null || element == elementOf(v.type())) {
                                    return;
                                }
                                RigType<?> type = v.type().isArray() ? RigType.arrayOf(element) : element;
                                // what it started at was a value of the old type
                                change.accept(
                                        new RigVariables.Variable(v.name(), type, v.isPublic(), v.readOnly(), null));
                                host.inspectLater(() -> host.inspect(variable(host, index)));
                            }),
                    "variable.type"));
            rows.addConfigurator(tipped(
                    new BooleanConfigurator(
                            KEY + "variable.array",
                            () -> now.get().type().isArray(),
                            array -> {
                                RigVariables.Variable v = now.get();
                                if (array == v.type().isArray()) {
                                    return;
                                }
                                RigType<?> element = elementOf(v.type());
                                change.accept(new RigVariables.Variable(
                                        v.name(),
                                        array ? RigType.arrayOf(element) : element,
                                        v.isPublic(),
                                        v.readOnly(),
                                        null));
                                host.inspectLater(() -> host.inspect(variable(host, index)));
                            },
                            false,
                            true),
                    "variable.array"));
            rows.addConfigurator(tipped(
                    new SelectorConfigurator<>(
                            KEY + "variable.use",
                            () -> VariableUse.of(now.get()),
                            use -> {
                                RigVariables.Variable v = now.get();
                                change.accept(new RigVariables.Variable(
                                        v.name(),
                                        v.type(),
                                        use != VariableUse.LOCAL,
                                        use == VariableUse.OUTPUT,
                                        v.defaultValue()));
                            },
                            VariableUse.INPUT,
                            true,
                            List.of(VariableUse.values()),
                            use -> KEY + "variable.use." + use.name().toLowerCase(java.util.Locale.ROOT)),
                    "variable.use"));
            Consumer<Object> start0 = value -> {
                RigVariables.Variable v = now.get();
                change.accept(new RigVariables.Variable(v.name(), v.type(), v.isPublic(), v.readOnly(), value));
            };
            // an element is picked from the rig, as it is on a pin: its name is not something to type
            Configurator start = now.get().type() == RigElementKey.TYPE
                    ? new RigElementRefConfigurator(
                            KEY + "variable.default",
                            () -> now.get().defaultValue() instanceof RigElementKey key ? key : RigElementKey.NONE,
                            start0::accept,
                            document::hierarchy)
                    : RigValueRows.row(
                            KEY + "variable.default",
                            now.get().type(),
                            () -> now.get().defaultValue(),
                            start0);
            if (start != null) {
                rows.addConfigurator(tipped(start, "variable.default"));
            }
            group.addConfigurator(rows);
        });
    }

    /** The types a variable or a parameter can be of, by id: every type that is not itself an array. */
    static List<String> elementTypes() {
        List<String> ids = new ArrayList<>();
        for (RigType<?> type : RigType.all()) {
            if (!type.isArray()) {
                ids.add(type.id());
            }
        }
        return ids;
    }

    /** The row a variable's or a parameter's type is chosen on ({@link RigTypeRow}). */
    static Configurator typeRow(String name, Supplier<String> get, Consumer<String> set) {
        return RigTypeRow.of(name, get, set, RigDetails::elementTypes);
    }

    private static RigType<?> elementOf(RigType<?> type) {
        return type.isArray() ? type.elementType() : type;
    }

    // ---------------------------------------------------------------------------------------------- functions

    static IConfigurable function(ControlRigEditorView host, ControlRigDocument.FunctionDocument function) {
        ControlRigDocument document = host.document();
        return IConfigurable.create(group -> {
            ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "function", false);
            rows.addConfigurator(tipped(
                    CommitTextRow.row(
                            KEY + "function.name",
                            function::name,
                            name -> host.edit(EDIT + "function", null, () -> document.renameFunction(function, name))),
                    "function.name"));
            rows.addConfigurator(tipped(
                    new BooleanConfigurator(
                            KEY + "function.pure",
                            function::pure,
                            pure -> host.edit(EDIT + "function", null, () -> document.setFunctionPure(function, pure)),
                            false,
                            true),
                    "function.pure"));
            rows.addConfigurator(parameters(host, function, true));
            rows.addConfigurator(parameters(host, function, false));
            group.addConfigurator(rows);
        });
    }

    /** What a function takes or gives: a list of names and types, added to, taken from and put in order. */
    private static Configurator parameters(
            ControlRigEditorView host, ControlRigDocument.FunctionDocument function, boolean input) {
        List<RigGraph.Parameter> list = input ? function.inputs() : function.outputs();
        String title = KEY + (input ? "function.inputs" : "function.outputs");
        ArrayConfiguratorGroup<RigGraph.Parameter> rows = new ArrayConfiguratorGroup<>(
                title,
                false,
                () -> list,
                (get, set) -> {
                    ConfiguratorGroup row = new ConfiguratorGroup(get.get().name(), false);
                    // Renamed when the name is done, and by the document: a pin is found by its name, so the wires
                    // on it have to be carried over to the new one, and a name another pin has is refused.
                    row.addConfigurator(tipped(
                            CommitTextRow.row(
                                    KEY + "function.parameter.name",
                                    () -> get.get().name(),
                                    name -> host.edit(EDIT + "function", null, () -> host.document()
                                            .renameParameter(function, input, list.indexOf(get.get()), name))),
                            "function.parameter.name"));
                    row.addConfigurator(tipped(
                            typeRow(
                                    KEY + "function.parameter.type",
                                    () -> get.get().type(),
                                    type -> set.accept(
                                            new RigGraph.Parameter(get.get().name(), type))),
                            "function.parameter.type"));
                    return row;
                },
                true);
        rows.setAddDefault(() -> new RigGraph.Parameter(unused(host.document(), function), RigType.FLOAT.id()));
        rows.setCanAdd(true);
        rows.setCanRemove(row -> true);
        rows.setCanReorder(true);
        // written back, or a row added here is gone on the next tick: the list is read again every tick
        rows.setOnUpdate(changed -> host.edit(EDIT + "function", function.name() + "/" + title, () -> {
            if (changed != list) {
                List<RigGraph.Parameter> copy = List.copyOf(changed);
                list.clear();
                list.addAll(copy);
            }
            host.document().redefineNodes();
        }));
        return tipped(rows, title.substring(KEY.length()));
    }

    /** A name for a new pin of a function that none of its pins has. */
    private static String unused(ControlRigDocument document, ControlRigDocument.FunctionDocument function) {
        String name = "value";
        for (int n = 2; !document.isFreePinName(function, name); n++) {
            name = "value" + n;
        }
        return name;
    }
}
